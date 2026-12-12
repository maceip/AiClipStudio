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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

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

    val existingBytes = when {
      targetFile.isFile && expectedSize > 0L && targetFile.length() == expectedSize -> expectedSize
      partFile.isFile -> partFile.length()
      else -> 0L
    }
    val remainingBytes = (expectedSize - existingBytes).coerceAtLeast(0L)

    // Storage quota check with 256 MB safety headroom
    val availableBytes = StatFs(modelsRoot.absolutePath).availableBytes
    val requiredWithHeadroom = remainingBytes + MIN_STORAGE_HEADROOM_BYTES
    if (remainingBytes > 0L && availableBytes < requiredWithHeadroom) {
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

    val outcome = try {
      ResumableFileDownloader(okHttpClient).download(
        url = url,
        targetFile = targetFile,
        expectedSize = expectedSize,
        expectedSha256 = expectedSha256,
        isStopped = { isStopped },
      ) { downloaded, total, resumedFrom, stage ->
        val status = if (stage == STAGE_VERIFYING) LlmModelStatus.VERIFYING else LlmModelStatus.DOWNLOADING
        updateLlmRowIfSingleModel(subdir, modelId, status, downloaded, null, null)
        setProgress(
          workDataOf(
            KEY_MODEL_ID to modelId,
            KEY_DOWNLOADED_BYTES to downloaded,
            KEY_TOTAL_BYTES to total,
            KEY_RESUMED_BYTES to resumedFrom,
            KEY_STAGE to stage,
          ),
        )
      }
    } catch (c: CancellationException) {
      // The worker scope is already cancelled here, so the DB write must be non-cancellable or the
      // row would stay DOWNLOADING forever after the user taps Cancel.
      withContext(NonCancellable) {
        val partBytes = if (partFile.isFile) partFile.length() else 0L
        updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.NOT_DOWNLOADED, partBytes, null, null)
      }
      throw c
    } catch (e: Exception) {
      ResumableFileDownloader.Outcome.Failed(
        message = e.message ?: "Model download failed",
        retryable = false,
        partBytes = if (partFile.isFile) partFile.length() else 0L,
      )
    }

    when (outcome) {
      is ResumableFileDownloader.Outcome.Success -> {
        updateLlmRowIfSingleModel(
          subdir = subdir,
          modelId = modelId,
          status = LlmModelStatus.INSTALLED,
          downloadedBytes = outcome.file.length(),
          localPath = outcome.file.absolutePath,
          verifiedSha256 = outcome.sha256,
        )
        Result.success(
          workDataOf(
            KEY_MODEL_ID to modelId,
            KEY_LOCAL_PATH to outcome.file.absolutePath,
            KEY_VERIFIED_SHA256 to outcome.sha256,
          ),
        )
      }
      is ResumableFileDownloader.Outcome.Stopped -> {
        // Keep .part file intact and return retry() so OS preemption auto-resumes via HTTP Range
        // (WorkManager ignores retry() when the user explicitly cancelled the work).
        withContext(NonCancellable) {
          updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.NOT_DOWNLOADED, outcome.partBytes, null, null)
        }
        Result.retry()
      }
      is ResumableFileDownloader.Outcome.Failed -> {
        if (outcome.retryable && runAttemptCount < MAX_AUTO_RETRIES) {
          // Transient fault: WorkManager re-runs with backoff once the network constraint is met,
          // resuming from the retained .part file.
          updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.DOWNLOADING, outcome.partBytes, null, null)
          Result.retry()
        } else {
          updateLlmRowIfSingleModel(subdir, modelId, LlmModelStatus.ERROR, outcome.partBytes, null, null)
          Result.failure(workDataOf(KEY_ERROR to outcome.message))
        }
      }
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
    const val STAGE_VERIFYING = ResumableFileDownloader.STAGE_VERIFYING
    const val MAX_AUTO_RETRIES = 5
    const val MIN_STORAGE_HEADROOM_BYTES = 256L * 1024L * 1024L

    fun uniqueWorkName(modelId: String): String = "model_download_$modelId"

    fun computeSha256(file: File): String = ResumableFileDownloader.computeSha256(file)
  }
}
