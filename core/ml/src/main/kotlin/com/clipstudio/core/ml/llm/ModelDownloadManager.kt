package com.clipstudio.core.ml.llm

import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.model.LlmModelSpec
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.ModelDownloadState
import com.clipstudio.core.model.StorageQuotaInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModelDownloadManager @Inject constructor(
  @ApplicationContext private val context: Context,
  private val modelRepository: ModelRepository,
) {
  private val modelsDir: File
    get() = File(context.filesDir, "models").apply { mkdirs() }

  private val workManager: WorkManager
    get() = WorkManager.getInstance(context)

  fun getStorageQuota(): StorageQuotaInfo {
    val dir = modelsDir
    val available = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0L)
    val used = dir.listFiles()?.sumOf { it.length() } ?: 0L
    return StorageQuotaInfo(
      availableBytes = available,
      modelsUsedBytes = used,
      minHeadroomBytes = ModelDownloadWorker.MIN_STORAGE_HEADROOM_BYTES,
    )
  }

  /**
   * Enqueues a resumable WorkManager download (with OkHttp Range + SHA-256 verification + quota check)
   * and returns a Flow of live ModelDownloadState updates from WorkManager.
   */
  fun enqueueResumableDownload(spec: LlmModelSpec): Flow<ModelDownloadState> {
    val quota = getStorageQuota()
    val existingPartBytes = File(modelsDir, "${spec.fileName}.part").takeIf { it.exists() }?.length() ?: 0L
    val remainingBytes = (spec.sizeBytes - existingPartBytes).coerceAtLeast(0L)

    if (!quota.hasSpaceFor(remainingBytes)) {
      val needMb = (remainingBytes + quota.minHeadroomBytes) / (1024L * 1024L)
      return kotlinx.coroutines.flow.flowOf(
        ModelDownloadState.Error(
          modelId = spec.id,
          message = "Not enough storage: needs $needMb MB free, available ${quota.availableMb} MB",
        ),
      )
    }

    val input = workDataOf(
      ModelDownloadWorker.KEY_MODEL_ID to spec.id,
      ModelDownloadWorker.KEY_DOWNLOAD_URL to spec.downloadUrl,
      ModelDownloadWorker.KEY_FILE_NAME to spec.fileName,
      ModelDownloadWorker.KEY_EXPECTED_SIZE to spec.sizeBytes,
      ModelDownloadWorker.KEY_EXPECTED_SHA256 to (spec.expectedSha256 ?: ""),
    )

    val constraints = Constraints.Builder()
      .setRequiredNetworkType(NetworkType.CONNECTED)
      .setRequiresStorageNotLow(true)
      .build()

    val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
      .setInputData(input)
      .setConstraints(constraints)
      .addTag(ModelDownloadWorker.TAG_MODEL_DOWNLOAD)
      .addTag("model_${spec.id}")
      .build()

    workManager.enqueueUniqueWork(
      ModelDownloadWorker.uniqueWorkName(spec.id),
      ExistingWorkPolicy.KEEP,
      request,
    )

    return observeDownload(spec.id)
  }

  fun observeDownload(modelId: String): Flow<ModelDownloadState> =
    workManager.getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.uniqueWorkName(modelId))
      .map { infos ->
        val info = infos.firstOrNull() ?: return@map ModelDownloadState.Idle
        when (info.state) {
          WorkInfo.State.ENQUEUED,
          WorkInfo.State.BLOCKED,
          WorkInfo.State.RUNNING,
          -> {
            val downloaded = info.progress.getLong(ModelDownloadWorker.KEY_DOWNLOADED_BYTES, 0L)
            val total = info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, 1L)
            val resumed = info.progress.getLong(ModelDownloadWorker.KEY_RESUMED_BYTES, 0L)
            val stage = info.progress.getString(ModelDownloadWorker.KEY_STAGE) ?: "Downloading"
            ModelDownloadState.Progress(
              modelId = modelId,
              downloadedBytes = downloaded,
              totalBytes = total,
              resumedFromBytes = resumed,
              stage = stage,
            )
          }
          WorkInfo.State.SUCCEEDED -> {
            val path = info.outputData.getString(ModelDownloadWorker.KEY_LOCAL_PATH).orEmpty()
            val sha = info.outputData.getString(ModelDownloadWorker.KEY_VERIFIED_SHA256).orEmpty()
            ModelDownloadState.Completed(modelId, path, sha)
          }
          WorkInfo.State.CANCELLED -> ModelDownloadState.Cancelled(modelId)
          WorkInfo.State.FAILED -> {
            val err = info.outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "Download failed"
            ModelDownloadState.Error(modelId, err)
          }
        }
      }

  fun cancelDownload(modelId: String) {
    workManager.cancelUniqueWork(ModelDownloadWorker.uniqueWorkName(modelId))
  }

  suspend fun deleteModelFile(spec: LlmModelSpec) = withContext(Dispatchers.IO) {
    cancelDownload(spec.id)
    spec.localPath?.let { path -> File(path).delete() }
    File(modelsDir, spec.fileName).delete()
    File(modelsDir, "${spec.fileName}.part").delete()
    if (spec.id.startsWith("custom_")) {
      modelRepository.deleteCustomModel(spec.id)
    } else {
      modelRepository.updateModelDownload(spec.id, LlmModelStatus.NOT_DOWNLOADED, 0L, null, null)
    }
  }

  suspend fun importLocalModel(uri: Uri, fileName: String): Result<Pair<File, String>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val safeName = fileName.ifBlank { "imported_${System.currentTimeMillis()}.litertlm" }
        val destination = File(modelsDir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
          FileOutputStream(destination).use { output ->
            input.copyTo(output, bufferSize = 64 * 1024)
          }
        } ?: error("Cannot read selected file URI")
        val sha256 = ModelDownloadWorker.computeSha256(destination)
        destination to sha256
      }
    }
}
