package com.clipstudio.core.ml.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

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

    // Fast-path: already verified on disk
    if (targetFile.isFile && expectedSize > 0L && targetFile.length() == expectedSize) {
      val actualSha = computeSha256(targetFile)
      if (expectedSha256 == null || actualSha.equals(expectedSha256, ignoreCase = true)) {
        return Outcome.Success(targetFile, actualSha)
      }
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
