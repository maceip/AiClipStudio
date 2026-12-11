package com.clipstudio.core.ml.llm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.model.LlmModelStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Resumable WorkManager worker that downloads .litertlm weights using OkHttp 5 HTTP Range requests,
 * enforces StatFs storage quota headroom, and verifies SHA-256 integrity before promoting the file.
 */
@HiltWorker
class ModelDownloadWorker @AssistedInject constructor(
  @Assisted appContext: Context,
  @Assisted params: WorkerParameters,
  private val okHttpClient: OkHttpClient,
  private val modelRepository: ModelRepository,
) : CoroutineWorker(appContext, params) {

  override suspend fun getForegroundInfo(): ForegroundInfo {
    val modelId = inputData.getString(KEY_MODEL_ID) ?: "model_download"
    val fileName = inputData.getString(KEY_FILE_NAME) ?: "AI model weights"
    return buildForegroundInfo(modelId, fileName, "Downloading")
  }

  override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
    val modelId = inputData.getString(KEY_MODEL_ID) ?: return@withContext Result.failure()
    val url = inputData.getString(KEY_DOWNLOAD_URL) ?: return@withContext Result.failure()
    val fileName = inputData.getString(KEY_FILE_NAME) ?: return@withContext Result.failure()
    val subdir = inputData.getString(KEY_SUBDIR)?.takeIf { it.isNotBlank() }
    val expectedSize = inputData.getLong(KEY_EXPECTED_SIZE, 0L)
    val expectedSha256 = inputData.getString(KEY_EXPECTED_SHA256)?.takeIf { it.isNotBlank() }

    val modelsRoot = File(applicationContext.filesDir, "models").apply { mkdirs() }
    val baseDir = if (subdir != null) File(modelsRoot, subdir).apply { mkdirs() } else modelsRoot
    val targetFile = File(baseDir, fileName).also { it.parentFile?.mkdirs() }
    val partFile = File(baseDir, "$fileName.part").also { it.parentFile?.mkdirs() }

    // Fast-path: already verified on disk
    if (targetFile.isFile && expectedSize > 0L && targetFile.length() == expectedSize) {
      val actualSha = computeSha256(targetFile)
      if (expectedSha256 == null || actualSha.equals(expectedSha256, ignoreCase = true)) {
        updateLlmRowIfSingleModel(
          subdir = subdir,
          modelId = modelId,
          status = LlmModelStatus.INSTALLED,
          downloadedBytes = targetFile.length(),
          localPath = targetFile.absolutePath,
          verifiedSha256 = actualSha,
        )
        return@withContext Result.success(
          workDataOf(
            KEY_MODEL_ID to modelId,
            KEY_LOCAL_PATH to targetFile.absolutePath,
            KEY_VERIFIED_SHA256 to actualSha,
          ),
        )
      }
    }

    val existingBytes = if (partFile.exists()) partFile.length() else 0L
    val remainingBytes = (expectedSize - existingBytes).coerceAtLeast(0L)

    // Storage quota check with 256 MB safety headroom
    val availableBytes = StatFs(modelsRoot.absolutePath).availableBytes
    val requiredWithHeadroom = remainingBytes + MIN_STORAGE_HEADROOM_BYTES
    if (availableBytes < requiredWithHeadroom) {
      val needMb = requiredWithHeadroom / (1024L * 1024L)
      val availMb = availableBytes / (1024L * 1024L)
      val msg = "Insufficient storage: need $needMb MB (with 256 MB headroom), only $availMb MB free"
      updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.ERROR, existingBytes, null, null)
      return@withContext Result.failure(workDataOf(KEY_ERROR to msg))
    }

    updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.DOWNLOADING, existingBytes, null, null)
    setProgress(
      workDataOf(
        KEY_MODEL_ID to modelId,
        KEY_DOWNLOADED_BYTES to existingBytes,
        KEY_TOTAL_BYTES to expectedSize,
        KEY_RESUMED_BYTES to existingBytes,
        KEY_STAGE to if (existingBytes > 0L) "Resuming from ${existingBytes / (1024 * 1024)} MB" else "Connecting",
      ),
    )

    promoteToForegroundIfPossible(modelId, fileName, if (existingBytes > 0L) "Resuming download" else "Starting download")

    val requestBuilder = Request.Builder().url(url)
    if (existingBytes > 0L) {
      requestBuilder.header("Range", "bytes=$existingBytes-")
    }

    val call = okHttpClient.newCall(requestBuilder.build())
    val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
      if (cause is CancellationException) {
        call.cancel()
      }
    }
    try {
      call.execute().use { response ->
        if (response.code == 416) {
          if (expectedSize > 0L && partFile.isFile && partFile.length() == expectedSize) {
            val actualSha = computeSha256(partFile)
            if (expectedSha256 == null || actualSha.equals(expectedSha256, ignoreCase = true)) {
              if (targetFile.exists()) targetFile.delete()
              if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
              }
              updateLlmRowIfSingleModel(
                subdir = subdir,
                modelId = modelId,
                status = LlmModelStatus.INSTALLED,
                downloadedBytes = targetFile.length(),
                localPath = targetFile.absolutePath,
                verifiedSha256 = actualSha,
              )
              return@withContext Result.success(
                workDataOf(
                  KEY_MODEL_ID to modelId,
                  KEY_LOCAL_PATH to targetFile.absolutePath,
                  KEY_VERIFIED_SHA256 to actualSha,
                ),
              )
            }
          }
          partFile.delete()
          val msg = "Resume offset expired (HTTP 416). Tap retry to download cleanly."
          updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.ERROR, 0L, null, null)
          return@withContext Result.failure(workDataOf(KEY_ERROR to msg))
        }

        if (!response.isSuccessful) {
          val msg = if (response.code == 404) {
            "Remote model asset not found (HTTP 404). Check network connection or retry."
          } else {
            "Download failed (HTTP ${response.code})"
          }
          updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.ERROR, existingBytes, null, null)
          return@withContext Result.failure(workDataOf(KEY_ERROR to msg))
        }

        val isPartialResume = response.code == 206 && existingBytes > 0L
        val body = response.body
        val contentLen = body.contentLength()
        val totalBytes = when {
          isPartialResume && contentLen > 0L -> existingBytes + contentLen
          contentLen > 0L -> contentLen
          else -> expectedSize.coerceAtLeast(1L)
        }

        var downloaded = if (isPartialResume) existingBytes else 0L
        var lastEmit = downloaded
        val buffer = ByteArray(64 * 1024)

        body.byteStream().use { input ->
          FileOutputStream(partFile, isPartialResume).use { output ->
            while (isActive && !isStopped) {
              currentCoroutineContext().ensureActive()
              val read = input.read(buffer)
              if (read == -1) break
              output.write(buffer, 0, read)
              downloaded += read
              if (downloaded - lastEmit >= 512 * 1024L || downloaded >= totalBytes) {
                lastEmit = downloaded
                updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.DOWNLOADING, downloaded, null, null)
                setProgress(
                  workDataOf(
                    KEY_MODEL_ID to modelId,
                    KEY_DOWNLOADED_BYTES to downloaded,
                    KEY_TOTAL_BYTES to totalBytes,
                    KEY_RESUMED_BYTES to if (isPartialResume) existingBytes else 0L,
                    KEY_STAGE to "Downloading",
                  ),
                )
              }
            }
          }
        }

        if (!isActive || isStopped) {
          // Keep .part file intact so next download attempt resumes via HTTP Range
          withContext(NonCancellable) {
            updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.NOT_DOWNLOADED, downloaded, null, null)
          }
          return@withContext Result.failure(workDataOf(KEY_ERROR to "Download paused/cancelled"))
        }

        // SHA-256 verification pass
        updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.VERIFYING, downloaded, null, null)
        setProgress(
          workDataOf(
            KEY_MODEL_ID to modelId,
            KEY_DOWNLOADED_BYTES to downloaded,
            KEY_TOTAL_BYTES to totalBytes,
            KEY_STAGE to "Verifying SHA-256",
          ),
        )
        val actualSha256 = computeSha256(partFile)
        if (expectedSha256 != null && !actualSha256.equals(expectedSha256, ignoreCase = true)) {
          partFile.delete()
          val msg = "SHA-256 verification failed (expected ${expectedSha256.take(12)}…, got ${actualSha256.take(12)}…)"
          updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.ERROR, 0L, null, null)
          return@withContext Result.failure(workDataOf(KEY_ERROR to msg))
        }

        if (targetFile.exists()) targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
          partFile.copyTo(targetFile, overwrite = true)
          partFile.delete()
        }

        updateLlmRowIfSingleModel(
          subdir = subdir,
          modelId = modelId,
          status = LlmModelStatus.INSTALLED,
          downloadedBytes = targetFile.length(),
          localPath = targetFile.absolutePath,
          verifiedSha256 = actualSha256,
        )

        Result.success(
          workDataOf(
            KEY_MODEL_ID to modelId,
            KEY_LOCAL_PATH to targetFile.absolutePath,
            KEY_VERIFIED_SHA256 to actualSha256,
          ),
        )
      }
    } catch (c: CancellationException) {
      call.cancel()
      withContext(NonCancellable) {
        updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.NOT_DOWNLOADED, partFile.length(), null, null)
      }
      throw c
    } catch (e: Exception) {
      updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.ERROR, partFile.length(), null, null)
      Result.failure(workDataOf(KEY_ERROR to (e.message ?: "Network error during model download")))
    } finally {
      cancelHandle?.dispose()
    }
  }

  private suspend fun updateLlmRowIfSingleModel(
    subdir: String?,
    modelId: String,
    status: LlmModelStatus,
    downloadedBytes: Long,
    localPath: String?,
    verifiedSha256: String? = null,
  ) {
    if (subdir == null) {
      modelRepository.updateModelDownload(
        modelId = modelId,
        status = status,
        downloadedBytes = downloadedBytes,
        localPath = localPath,
        verifiedSha256 = verifiedSha256,
      )
    }
  }

  private fun buildForegroundInfo(
    modelId: String,
    fileName: String,
    stage: String,
  ): ForegroundInfo {
    val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    if (manager != null) {
      val channel = NotificationChannel(
        DOWNLOAD_CHANNEL_ID,
        "On-Device AI Model Downloads",
        NotificationManager.IMPORTANCE_LOW,
      )
      manager.createNotificationChannel(channel)
    }
    val notification = NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_download)
      .setContentTitle("Downloading $fileName")
      .setContentText(stage)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setProgress(0, 0, true)
      .build()
    val notificationId = modelId.hashCode().let { if (it == 0) 9001 else it }
    return ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
  }

  private suspend fun promoteToForegroundIfPossible(
    modelId: String,
    fileName: String,
    stage: String,
  ) {
    runCatching {
      setForeground(buildForegroundInfo(modelId, fileName, stage))
    }
  }

  companion object {
    const val KEY_MODEL_ID = "model_id"
    const val KEY_DOWNLOAD_URL = "download_url"
    const val KEY_FILE_NAME = "file_name"
    const val KEY_SUBDIR = "subdir"
    const val KEY_EXPECTED_SIZE = "expected_size"
    const val KEY_EXPECTED_SHA256 = "expected_sha256"
    const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
    const val KEY_TOTAL_BYTES = "total_bytes"
    const val KEY_RESUMED_BYTES = "resumed_bytes"
    const val KEY_STAGE = "stage"
    const val KEY_LOCAL_PATH = "local_path"
    const val KEY_VERIFIED_SHA256 = "verified_sha256"
    const val KEY_ERROR = "error"
    const val TAG_MODEL_DOWNLOAD = "clipstudio_model_download"
    const val DOWNLOAD_CHANNEL_ID = "clipstudio_model_downloads"
    const val MIN_STORAGE_HEADROOM_BYTES = 256L * 1024L * 1024L

    fun uniqueWorkName(modelId: String): String = "model_download_$modelId"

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
