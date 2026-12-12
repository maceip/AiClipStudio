package com.clipstudio.core.ml.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

/**
 * Downloads one file to `<target>.part` with HTTP Range resume, verifies size / SHA-256, then
 * promotes it to [File] target. Pure JVM (no Android types) so it is covered by host unit tests.
 */
class ResumableFileDownloader(private val client: OkHttpClient) {

  sealed interface Outcome {
    data class Success(val file: File, val sha256: String) : Outcome

    /** [retryable] is true for transient faults where the retained `.part` can be resumed. */
    data class Failed(val message: String, val retryable: Boolean, val partBytes: Long) : Outcome

    /** The caller asked to stop; the `.part` file is retained for a later Range resume. */
    data class Stopped(val partBytes: Long) : Outcome
  }

  fun interface ProgressListener {
    suspend fun onProgress(downloadedBytes: Long, totalBytes: Long, resumedFromBytes: Long, stage: String)
  }

  suspend fun download(
    url: String,
    targetFile: File,
    expectedSize: Long,
    expectedSha256: String?,
    isStopped: () -> Boolean,
    listener: ProgressListener,
  ): Outcome {
    targetFile.parentFile?.mkdirs()
    val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
    val chunkMapFile = File(targetFile.parentFile, "${targetFile.name}.part.map")
    if (chunkMapFile.isFile && !partFile.isFile) chunkMapFile.delete()

    // Fast-path: already verified on disk (must run BEFORE parallel chunked download so
    // an already-complete >= 32 MB model is never re-downloaded).
    if (targetFile.isFile && expectedSize > 0L && targetFile.length() == expectedSize) {
      val actualSha = computeSha256(targetFile)
      if (expectedSha256 == null || actualSha.equals(expectedSha256, ignoreCase = true)) {
        if (partFile.isFile) partFile.delete()
        if (chunkMapFile.isFile) chunkMapFile.delete()
        return Outcome.Success(targetFile, actualSha)
      }
    }

    // Large files go through parallel chunked ranges when the host supports them.
    if (expectedSize >= CHUNKED_MIN_BYTES) {
      val chunked = downloadChunked(
        url, targetFile, partFile, chunkMapFile, expectedSize, expectedSha256, isStopped, listener,
      )
      if (chunked != null) return chunked
    } else if (chunkMapFile.isFile) {
      chunkMapFile.delete()
    }

    // A .part larger than the expected file can never resume into a valid file.
    if (expectedSize > 0L && partFile.isFile && partFile.length() > expectedSize) partFile.delete()

    val existingBytes = if (partFile.isFile) partFile.length() else 0L
    if (expectedSize > 0L && existingBytes == expectedSize) {
      return verifyAndPromote(partFile, targetFile, expectedSize, expectedSha256, wasResumed = true, listener)
    }

    val requestBuilder = Request.Builder().url(url)
    if (existingBytes > 0L) requestBuilder.header("Range", "bytes=$existingBytes-")
    val call = client.newCall(requestBuilder.build())

    var wasResumed = false
    val earlyOutcome: Outcome? = coroutineScope {
      // Abort a blocking socket read immediately when the surrounding coroutine is cancelled.
      val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
          awaitCancellation()
        } finally {
          call.cancel()
        }
      }
      try {
        call.execute().use { response ->
          if (response.code == 416) {
            partFile.delete()
            return@coroutineScope Outcome.Failed("Resume offset rejected (HTTP 416); restarting download cleanly.", retryable = true, partBytes = 0L)
          }
          if (!response.isSuccessful) {
            val code = response.code
            val message = when (code) {
              404 -> "Remote file not found (HTTP 404)."
              401, 403 -> "Access denied by model host (HTTP $code)."
              else -> "Download failed (HTTP $code)"
            }
            val transient = code >= 500 || code == 408 || code == 429
            return@coroutineScope Outcome.Failed(message, retryable = transient, partBytes = existingBytes)
          }

          val contentRange = response.header("Content-Range")
          wasResumed = response.code == 206 &&
            existingBytes > 0L &&
            (contentRange == null || contentRange.startsWith("bytes $existingBytes-"))
          val body = response.body
          val contentLen = body.contentLength()
          val totalBytes = when {
            wasResumed && contentLen > 0L -> existingBytes + contentLen
            contentLen > 0L -> contentLen
            else -> expectedSize.coerceAtLeast(1L)
          }
          val resumedFrom = if (wasResumed) existingBytes else 0L
          var downloaded = resumedFrom
          var lastEmit = downloaded
          val buffer = ByteArray(64 * 1024)

          body.byteStream().use { input ->
            FileOutputStream(partFile, wasResumed).use { output ->
              while (currentCoroutineContext().isActive && !isStopped()) {
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                downloaded += read
                if (downloaded - lastEmit >= PROGRESS_STEP_BYTES || downloaded >= totalBytes) {
                  lastEmit = downloaded
                  listener.onProgress(downloaded, totalBytes, resumedFrom, "Downloading")
                }
              }
            }
          }
          if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled")
          if (isStopped()) return@coroutineScope Outcome.Stopped(partFile.length())
        }
        null
      } catch (c: CancellationException) {
        throw c
      } catch (e: IOException) {
        val partBytes = if (partFile.isFile) partFile.length() else 0L
        if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled", e)
        if (isStopped()) return@coroutineScope Outcome.Stopped(partBytes)
        Outcome.Failed(e.message ?: "Network error during model download", retryable = true, partBytes = partBytes)
      } finally {
        cancelWatcher.cancel()
      }
    }
    if (earlyOutcome != null) return earlyOutcome

    return verifyAndPromote(partFile, targetFile, expectedSize, expectedSha256, wasResumed, listener)
  }

  /**
   * Parallel chunked download: [CHUNK_SIZE]-byte contiguous ranges fetched [MAX_PARALLEL] at a
   * time into a preallocated `.part`, with chunk-granular resume persisted in `.part.map`.
   * Returns null when the host does not honor Range requests, so the caller falls back to the
   * classic single-stream path (a legacy-owned `.part` with no map also returns null untouched).
   */
  private suspend fun downloadChunked(
    url: String,
    targetFile: File,
    partFile: File,
    chunkMapFile: File,
    expectedSize: Long,
    expectedSha256: String?,
    isStopped: () -> Boolean,
    listener: ProgressListener,
  ): Outcome? {
    val partExists = partFile.isFile
    val mapExists = chunkMapFile.isFile
    if (partExists && !mapExists) return null // single-stream resume owns this .part
    val chunkCount = ((expectedSize + CHUNK_SIZE_BYTES - 1) / CHUNK_SIZE_BYTES).toInt()
    if (chunkCount < 2) return null

    val inFlight = Collections.synchronizedSet(mutableSetOf<Call>())
    val completed = BooleanArray(chunkCount)
    var resumedFrom = 0L
    var mapValid = false
    if (partExists && mapExists) {
      val raw = chunkMapFile.readBytes()
      if (raw.size == chunkCount && partFile.length() == expectedSize) {
        mapValid = true
        for (i in 0 until chunkCount) {
          completed[i] = raw[i].toInt() != 0
          if (completed[i]) resumedFrom += chunkLen(i, expectedSize)
        }
      } else {
        partFile.delete()
        chunkMapFile.delete()
      }
    }
    if (!mapValid && !probeRangeSupport(url, expectedSize, inFlight)) {
      return null // single-stream fallback owns the download from here
    }
    if (!partFile.isFile) {
      RandomAccessFile(partFile, "rw").use { it.setLength(expectedSize) }
      chunkMapFile.writeBytes(ByteArray(chunkCount))
    }

    val earlyOutcome: Outcome? = coroutineScope {
      val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
          awaitCancellation()
        } finally {
          synchronized(inFlight) { inFlight.toList() }.forEach { runCatching { it.cancel() } }
        }
      }
      val downloaded = AtomicLong(resumedFrom)
      try {

        val emitMutex = Mutex()
        val lastEmit = AtomicLong(resumedFrom)
        suspend fun emitProgress() {
          val d = downloaded.get()
          if (d - lastEmit.get() >= PROGRESS_STEP_BYTES || d >= expectedSize) {
            lastEmit.set(d)
            emitMutex.lock()
            try {
              listener.onProgress(d, expectedSize, resumedFrom, "Downloading")
            } finally {
              emitMutex.unlock()
            }
          }
        }

        val raf = RandomAccessFile(partFile, "rw")
        val stoppedByUser = java.util.concurrent.atomic.AtomicBoolean(false)
        val firstFailure = java.util.concurrent.atomic.AtomicReference<IOException?>(null)
        val abortAll = {
          synchronized(inFlight) { inFlight.toList() }.forEach { runCatching { it.cancel() } }
        }
        try {
          val permits = Semaphore(MAX_PARALLEL)
          val jobs = (0 until chunkCount).filter { !completed[it] }.map { ci ->
            async {
              if (stoppedByUser.get() || firstFailure.get() != null) return@async
              permits.acquire()
              try {
                if (stoppedByUser.get() || firstFailure.get() != null) return@async
                downloadChunk(
                  url = url,
                  raf = raf,
                  chunkIndex = ci,
                  expectedSize = expectedSize,
                  isStopped = { isStopped() || stoppedByUser.get() || firstFailure.get() != null },
                  downloaded = downloaded,
                  inFlight = inFlight,
                  emitProgress = ::emitProgress,
                )
                synchronized(completed) {
                  completed[ci] = true
                  val raw = ByteArray(chunkCount) { if (completed[it]) 1 else 0 }
                  chunkMapFile.writeBytes(raw)
                }
              } catch (c: CancellationException) {
                throw c
              } catch (_: ChunkStoppedSignal) {
                if (isStopped()) stoppedByUser.set(true)
                abortAll()
              } catch (e: IOException) {
                if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled", e)
                if (isStopped()) {
                  stoppedByUser.set(true)
                } else {
                  firstFailure.compareAndSet(null, e)
                }
                abortAll()
              } finally {
                permits.release()
              }
            }
          }
          // Wait for every chunk coroutine to wind down BEFORE closing raf so no thread writes to a closed FD.
          for (job in jobs) {
            job.await()
          }
        } finally {
          runCatching { raf.close() }
        }
        val failure = firstFailure.get()
        when {
          stoppedByUser.get() || isStopped() -> return@coroutineScope Outcome.Stopped(downloaded.get())
          failure != null -> return@coroutineScope Outcome.Failed(
            failure.message ?: "Network error during model download",
            retryable = true,
            partBytes = downloaded.get(),
          )
        }
        chunkMapFile.delete()
        null
      } catch (c: CancellationException) {
        throw c
      } catch (e: IOException) {
        if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled", e)
        if (isStopped()) return@coroutineScope Outcome.Stopped(downloaded.get())
        Outcome.Failed(e.message ?: "Network error during model download", retryable = true, partBytes = downloaded.get())
      } finally {
        cancelWatcher.cancel()
      }
    }
    if (earlyOutcome != null) return earlyOutcome
    return verifyAndPromote(partFile, targetFile, expectedSize, expectedSha256, wasResumed = true, listener)
  }

  private class ChunkStoppedSignal : RuntimeException()

  private fun chunkLen(index: Int, expectedSize: Long): Long {
    val start = index * CHUNK_SIZE_BYTES
    return minOf(CHUNK_SIZE_BYTES, expectedSize - start)
  }

  /** One cheap `bytes=0-0` probe proves Range support and the true total before parallel chunks. */
  private fun probeRangeSupport(url: String, expectedSize: Long, inFlight: MutableSet<Call>): Boolean {
    val call = client.newCall(Request.Builder().url(url).header("Range", "bytes=0-0").build())
    inFlight.add(call)
    return try {
      call.execute().use { resp ->
        if (resp.code != 206) return false
        val contentRange = resp.header("Content-Range") ?: return false
        val total = contentRange.substringAfterLast('/').trim().toLongOrNull() ?: return false
        total == expectedSize
      }
    } catch (e: IOException) {
      false
    } finally {
      inFlight.remove(call)
    }
  }

  private suspend fun downloadChunk(
    url: String,
    raf: RandomAccessFile,
    chunkIndex: Int,
    expectedSize: Long,
    isStopped: () -> Boolean,
    downloaded: AtomicLong,
    inFlight: MutableSet<Call>,
    emitProgress: suspend () -> Unit,
  ) {
    val start = chunkIndex * CHUNK_SIZE_BYTES
    val endExclusive = minOf(start + CHUNK_SIZE_BYTES, expectedSize)
    var offset = start
    var attempt = 0
    val buffer = ByteArray(64 * 1024)
    while (offset < endExclusive) {
      if (isStopped()) throw ChunkStoppedSignal()
      if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled")
      val call = client.newCall(
        Request.Builder().url(url).header("Range", "bytes=$offset-${endExclusive - 1}").build(),
      )
      inFlight.add(call)
      try {
        call.execute().use { resp ->
          if (resp.code != 206) throw IOException("Range request rejected (HTTP ${resp.code})")
          resp.body.byteStream().use { input ->
            while (offset < endExclusive) {
              val want = minOf(buffer.size, (endExclusive - offset).toInt())
              val read = input.read(buffer, 0, want)
              if (read == -1) break
              synchronized(raf) {
                raf.seek(offset)
                raf.write(buffer, 0, read)
              }
              offset += read
              downloaded.addAndGet(read.toLong())
              emitProgress()
              if (isStopped()) throw ChunkStoppedSignal()
              if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled")
            }
          }
        }
        if (offset < endExclusive) throw IOException("Chunk $chunkIndex truncated at $offset")
      } catch (s: ChunkStoppedSignal) {
        throw s
      } catch (c: CancellationException) {
        throw c
      } catch (e: IOException) {
        attempt++
        if (attempt >= CHUNK_MAX_ATTEMPTS) throw e
      } finally {
        inFlight.remove(call)
      }
    }
  }

  private suspend fun verifyAndPromote(
    partFile: File,
    targetFile: File,
    expectedSize: Long,
    expectedSha256: String?,
    wasResumed: Boolean,
    listener: ProgressListener,
  ): Outcome {
    val partBytes = partFile.length()
    listener.onProgress(partBytes, partBytes.coerceAtLeast(1L), 0L, STAGE_VERIFYING)

    if (expectedSize > 0L && partBytes < expectedSize) {
      // Truncated stream (premature EOF): preserve .part so the next retry resumes via HTTP Range.
      return Outcome.Failed(
        "Download truncated ($partBytes / $expectedSize bytes)",
        retryable = true,
        partBytes = partBytes,
      )
    }
    if (expectedSize > 0L && partBytes > expectedSize) {
      partFile.delete()
      return Outcome.Failed(
        "Size check failed (expected $expectedSize bytes, got $partBytes)",
        retryable = true,
        partBytes = 0L,
      )
    }
    val actualSha256 = computeSha256(partFile)
    if (expectedSha256 != null && !actualSha256.equals(expectedSha256, ignoreCase = true)) {
      partFile.delete()
      // A corrupt resumed .part is worth one clean re-download; a clean download that fails is not.
      return Outcome.Failed(
        "SHA-256 verification failed (expected ${expectedSha256.take(12)}…, got ${actualSha256.take(12)}…)",
        retryable = wasResumed,
        partBytes = 0L,
      )
    }

    if (targetFile.exists()) targetFile.delete()
    if (!partFile.renameTo(targetFile)) {
      partFile.copyTo(targetFile, overwrite = true)
      partFile.delete()
    }
    return Outcome.Success(targetFile, actualSha256)
  }

  companion object {
    const val PROGRESS_STEP_BYTES = 512 * 1024L
    const val STAGE_VERIFYING = "Verifying SHA-256"

    /** Files at least this large use parallel chunked ranges when the host supports them. */
    const val CHUNKED_MIN_BYTES = 32L * 1024 * 1024
    const val CHUNK_SIZE_BYTES = 16L * 1024 * 1024
    const val MAX_PARALLEL = 4
    const val CHUNK_MAX_ATTEMPTS = 3

    fun computeSha256(file: File): String {
      val digest = MessageDigest.getInstance("SHA-256")
      val buffer = ByteArray(64 * 1024)
      FileInputStream(file).use { input ->
        while (true) {
          val read = input.read(buffer)
          if (read == -1) break
          digest.update(buffer, 0, read)
        }
      }
      return digest.digest().joinToString("") { "%02x".format(it) }
    }
  }
}
