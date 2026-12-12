package com.clipstudio.core.ml.llm

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.ml.harness.DeviceModelRequirementPlan
import com.clipstudio.core.ml.harness.DeviceSocFamily
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.LlmModelSpec
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.ModelArtifactFile
import com.clipstudio.core.model.ModelBundleSpec
import com.clipstudio.core.model.ModelDownloadState
import com.clipstudio.core.model.StorageQuotaInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

sealed interface LaunchAutoDownloadResult {
  data object AlreadyReady : LaunchAutoDownloadResult
  data class Enqueued(
    val plan: DeviceModelRequirementPlan,
    val enqueuedSingleModels: List<String>,
    val enqueuedBundles: List<String>,
    val downloadStates: Map<String, Flow<ModelDownloadState>>,
  ) : LaunchAutoDownloadResult

  data class InsufficientStorage(
    val plan: DeviceModelRequirementPlan,
    val storageCheck: AggregateStorageCheck,
  ) : LaunchAutoDownloadResult
}

data class AggregateStorageCheck(
  val hasSpace: Boolean,
  val requiredRemainingBytes: Long,
  val availableBytes: Long,
  val minHeadroomBytes: Long,
) {
  val requiredWithHeadroomMb: Long
    get() = (requiredRemainingBytes + minHeadroomBytes) / (1024L * 1024L)

  val availableMb: Long
    get() = availableBytes / (1024L * 1024L)
}

@Singleton
class ModelDownloadManager @Inject constructor(
  @ApplicationContext private val context: Context,
  private val modelRepository: ModelRepository,
  private val harnessRegistry: ModelHarnessRegistry,
) {
  private val modelsDir: File
    get() = File(context.filesDir, "models").apply { mkdirs() }

  private val workManager: WorkManager
    get() = WorkManager.getInstance(context)

  fun getStorageQuota(): StorageQuotaInfo {
    val dir = modelsDir
    val available = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0L)
    val seenCanonical = HashSet<String>()
    var used = 0L
    for (root in harnessRegistry.allModelStorageRoots()) {
      if (!root.isDirectory || !root.canRead()) continue
      runCatching {
        root.walkTopDown().forEach { file ->
          if (file.isFile && file.name != ".gitkeep") {
            val key = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            if (seenCanonical.add(key)) {
              used += file.length()
            }
          }
        }
      }
    }
    return StorageQuotaInfo(
      availableBytes = available,
      modelsUsedBytes = used,
      minHeadroomBytes = ModelDownloadWorker.MIN_STORAGE_HEADROOM_BYTES,
    )
  }

  fun remainingBytesForModel(spec: LlmModelSpec): Long {
    if (spec.status == LlmModelStatus.INSTALLED || spec.status == LlmModelStatus.LOADED) {
      return 0L
    }
    val resolved = harnessRegistry.resolveSingleFileModel(spec.fileName)
    if (resolved != null && (spec.sizeBytes <= 0L || resolved.length() == spec.sizeBytes)) {
      return 0L
    }
    val existingPartBytes = File(modelsDir, "${spec.fileName}.part").takeIf { it.isFile }?.length() ?: 0L
    return (spec.sizeBytes - existingPartBytes).coerceAtLeast(0L)
  }

  fun remainingBytesForBundle(bundle: ModelBundleSpec): Long {
    if (harnessRegistry.inspectBundleOnDisk(bundle.id).ready) {
      return 0L
    }
    val files = bundle.defaultFiles.ifEmpty { bundle.files }.filter { it.url.startsWith("https://") }
    if (files.isEmpty()) return 0L
    val bundleDir = File(modelsDir, bundle.id)
    return files.sumOf { artifact ->
      val target = File(bundleDir, artifact.localRelPath)
      if (target.isFile && target.length() == artifact.sizeBytes) {
        0L
      } else {
        val part = File(bundleDir, "${artifact.localRelPath}.part")
        val partBytes = if (part.isFile) part.length() else 0L
        (artifact.sizeBytes - partBytes).coerceAtLeast(0L)
      }
    }
  }

  fun checkAggregateStorage(
    models: List<LlmModelSpec>,
    bundles: List<ModelBundleSpec>,
  ): AggregateStorageCheck {
    val quota = getStorageQuota()
    val remaining = models.sumOf { remainingBytesForModel(it) } +
      bundles.sumOf { remainingBytesForBundle(it) }
    return AggregateStorageCheck(
      hasSpace = quota.hasSpaceFor(remaining),
      requiredRemainingBytes = remaining,
      availableBytes = quota.availableBytes,
      minHeadroomBytes = quota.minHeadroomBytes,
    )
  }

  /**
   * Reconciles Room [LlmModelSpec] rows against real `.litertlm` files already present in
   * app storage, Play AI Packs, or `/data/local/tmp/clipstudio/models/text-llm/`, so sideloaded
   * or pre-installed weights immediately appear as Downloaded/Installed instead of empty.
   */
  suspend fun syncInstalledSingleModelsFromDisk(): List<LlmModelSpec> = withContext(Dispatchers.IO) {
    modelRepository.ensureSeeded()
    val current = modelRepository.observeModels().first()
    current.map { spec ->
      if (spec.status == LlmModelStatus.DOWNLOADING || spec.status == LlmModelStatus.VERIFYING) {
        return@map spec
      }
      val resolved = spec.localPath
        ?.let { File(it) }
        ?.takeIf { it.isFile && it.length() > 0L && (spec.sizeBytes <= 0L || it.length() == spec.sizeBytes) }
        ?: harnessRegistry.resolveSingleFileModel(spec.fileName)
      val validOnDisk = resolved != null &&
        resolved.isFile &&
        resolved.length() > 0L &&
        (spec.sizeBytes <= 0L || resolved.length() == spec.sizeBytes)
      when {
        validOnDisk && (
          spec.status == LlmModelStatus.NOT_DOWNLOADED ||
            spec.status == LlmModelStatus.ERROR ||
            spec.localPath != resolved!!.absolutePath
          ) -> {
          val file = resolved!!
          val nextStatus = if (spec.status == LlmModelStatus.LOADED) {
            LlmModelStatus.LOADED
          } else {
            LlmModelStatus.INSTALLED
          }
          modelRepository.updateModelDownload(
            modelId = spec.id,
            status = nextStatus,
            downloadedBytes = file.length(),
            localPath = file.absolutePath,
            verifiedSha256 = spec.verifiedSha256,
          )
          spec.copy(
            status = nextStatus,
            downloadedBytes = file.length(),
            localPath = file.absolutePath,
          )
        }
        !validOnDisk && (spec.status == LlmModelStatus.INSTALLED || spec.status == LlmModelStatus.LOADED) -> {
          modelRepository.updateModelDownload(
            modelId = spec.id,
            status = LlmModelStatus.NOT_DOWNLOADED,
            downloadedBytes = 0L,
            localPath = null,
            verifiedSha256 = null,
          )
          spec.copy(
            status = LlmModelStatus.NOT_DOWNLOADED,
            downloadedBytes = 0L,
            localPath = null,
            verifiedSha256 = null,
          )
        }
        else -> spec
      }
    }
  }

  /**
   * Silently validates aggregate `StatFs` quota and enqueues all missing required on-device
   * models (`Qwen3-0.6B`, `Ming-3.0 TTS`, `Ditto 6-subgraph LiteRT`) for the device's SoC family
   * using `ExistingWorkPolicy.KEEP` so repeated launches never duplicate WorkManager jobs.
   */
  suspend fun enqueueRequiredDeviceModelsOnLaunch(
    models: List<LlmModelSpec>? = null,
    socFamily: DeviceSocFamily = harnessRegistry.detectDeviceSocFamily(),
  ): LaunchAutoDownloadResult {
    val currentModels = if (models != null) {
      models
    } else {
      syncInstalledSingleModelsFromDisk()
    }
    val plan = harnessRegistry.resolveDeviceModelRequirementPlan(socFamily)
    val singleSet = plan.requiredSingleModelIds.toSet()

    val missingModels = currentModels.filter { spec ->
      if (spec.id !in singleSet || spec.status == LlmModelStatus.INSTALLED || spec.status == LlmModelStatus.LOADED) {
        false
      } else {
        val resolved = harnessRegistry.resolveSingleFileModel(spec.fileName)
        resolved == null || (spec.sizeBytes > 0L && resolved.length() != spec.sizeBytes)
      }
    }

    val missingBundles = plan.requiredBundleIds
      .asSequence()
      .filter { it !in singleSet }
      .mapNotNull { harnessRegistry.findBundle(it) }
      .filter { bundle ->
        !harnessRegistry.inspectBundleOnDisk(bundle.id).ready &&
          bundle.defaultFiles.any { it.url.startsWith("https://") }
      }
      .toList()

    if (missingModels.isEmpty() && missingBundles.isEmpty()) {
      return LaunchAutoDownloadResult.AlreadyReady
    }

    val storageCheck = checkAggregateStorage(missingModels, missingBundles)
    if (!storageCheck.hasSpace) {
      return LaunchAutoDownloadResult.InsufficientStorage(plan, storageCheck)
    }

    val downloadFlows = LinkedHashMap<String, Flow<ModelDownloadState>>()
    missingModels.forEach { spec ->
      downloadFlows[spec.id] = enqueueResumableDownload(spec)
    }
    missingBundles.forEach { bundle ->
      enqueueBundleDownload(bundle)
      downloadFlows[bundle.id] = observeBundleDownloadStates(bundle).map { artifactMap ->
        val err = artifactMap.values.filterIsInstance<ModelDownloadState.Error>().firstOrNull()
        val completed = artifactMap.values.count { it is ModelDownloadState.Completed }
        val active = artifactMap.values.filterIsInstance<ModelDownloadState.Progress>()
        when {
          err != null -> err
          artifactMap.isNotEmpty() && completed == artifactMap.size -> {
            ModelDownloadState.Completed(
              bundle.id,
              harnessRegistry.resolveBundleDirectory(bundle.id).absolutePath,
              "",
            )
          }
          active.isNotEmpty() -> {
            val got = active.sumOf { it.downloadedBytes }
            ModelDownloadState.Progress(
              modelId = bundle.id,
              downloadedBytes = got,
              totalBytes = bundle.defaultTotalBytes.coerceAtLeast(1L),
              stage = "$completed/${artifactMap.size} verified",
            )
          }
          artifactMap.values.any { it is ModelDownloadState.Cancelled } -> ModelDownloadState.Cancelled(bundle.id)
          else -> ModelDownloadState.Idle
        }
      }
    }

    return LaunchAutoDownloadResult.Enqueued(
      plan = plan,
      enqueuedSingleModels = missingModels.map { it.id },
      enqueuedBundles = missingBundles.map { it.id },
      downloadStates = downloadFlows,
    )
  }

  /**
   * Enqueues a resumable WorkManager download (with OkHttp Range + SHA-256 verification + quota check)
   * and returns a Flow of live ModelDownloadState updates from WorkManager.
   */
  fun enqueueResumableDownload(spec: LlmModelSpec): Flow<ModelDownloadState> {
    val quota = getStorageQuota()
    val remainingBytes = remainingBytesForModel(spec)

    if (!quota.hasSpaceFor(remainingBytes)) {
      val needMb = (remainingBytes + quota.minHeadroomBytes) / (1024L * 1024L)
      return flowOf(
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

  /**
   * Enqueues all default artifacts of a multi-file [ModelBundleSpec] (e.g. Ming-3.0-tts-0.5B,
   * Ditto TalkingHead 6-subgraph LiteRT) using the same WorkManager Range + SHA-256 worker.
   */
  fun enqueueBundleDownload(bundle: ModelBundleSpec): Flow<Map<String, ModelDownloadState>> {
    val files = bundle.defaultFiles.ifEmpty { bundle.files }.filter { it.url.startsWith("https://") }
    if (files.isEmpty()) {
      return flowOf(
        mapOf(
          bundle.id to ModelDownloadState.Error(
            modelId = bundle.id,
            message = "Local weight export required for ${bundle.displayName} (${bundle.repoId}).",
          ),
        ),
      )
    }

    val quota = getStorageQuota()
    val remainingBytes = remainingBytesForBundle(bundle)

    if (!quota.hasSpaceFor(remainingBytes)) {
      val needMb = (remainingBytes + quota.minHeadroomBytes) / (1024L * 1024L)
      return flowOf(
        mapOf(
          bundle.id to ModelDownloadState.Error(
            modelId = bundle.id,
            message = "Not enough storage for ${bundle.displayName}: needs $needMb MB free, available ${quota.availableMb} MB",
          ),
        ),
      )
    }

    val constraints = Constraints.Builder()
      .setRequiredNetworkType(NetworkType.CONNECTED)
      .setRequiresStorageNotLow(true)
      .build()

    val flows = files.map { artifact ->
      enqueueSingleBundleArtifact(bundle.id, artifact, constraints)
    }
    return combine(flows) { states ->
      files.mapIndexed { idx, f -> f.id to states[idx] }.toMap()
    }
  }

  private fun enqueueSingleBundleArtifact(
    bundleId: String,
    artifact: ModelArtifactFile,
    constraints: Constraints,
  ): Flow<ModelDownloadState> {
    val uniqueId = "${bundleId}__${artifact.id}"
    val input = workDataOf(
      ModelDownloadWorker.KEY_MODEL_ID to uniqueId,
      ModelDownloadWorker.KEY_DOWNLOAD_URL to artifact.url,
      ModelDownloadWorker.KEY_FILE_NAME to artifact.localRelPath,
      ModelDownloadWorker.KEY_SUBDIR to bundleId,
      ModelDownloadWorker.KEY_EXPECTED_SIZE to artifact.sizeBytes,
      ModelDownloadWorker.KEY_EXPECTED_SHA256 to artifact.sha256,
    )
    val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
      .setInputData(input)
      .setConstraints(constraints)
      .addTag(ModelDownloadWorker.TAG_MODEL_DOWNLOAD)
      .addTag("bundle_$bundleId")
      .build()

    workManager.enqueueUniqueWork(
      ModelDownloadWorker.uniqueWorkName(uniqueId),
      ExistingWorkPolicy.KEEP,
      request,
    )
    return observeDownload(uniqueId)
  }

  fun observeBundleStatus(bundleId: String): Flow<BundleDiskStatus> =
    workManager.getWorkInfosByTagFlow("bundle_$bundleId").map {
      harnessRegistry.inspectBundleOnDisk(bundleId)
    }

  fun observeBundleDownloadStates(bundle: ModelBundleSpec): Flow<Map<String, ModelDownloadState>> {
    val files = bundle.defaultFiles.ifEmpty { bundle.files }.filter { it.url.startsWith("https://") }
    if (files.isEmpty()) return flowOf(emptyMap())
    val flows = files.map { artifact ->
      observeDownload("${bundle.id}__${artifact.id}")
    }
    return combine(flows) { states ->
      files.mapIndexed { idx, f -> f.id to states[idx] }.toMap()
    }
  }

  fun observeBundleDownloadActive(bundleId: String): Flow<Boolean> =
    workManager.getWorkInfosByTagFlow("bundle_$bundleId").map { infos ->
      infos.any {
        it.state == WorkInfo.State.ENQUEUED ||
          it.state == WorkInfo.State.BLOCKED ||
          it.state == WorkInfo.State.RUNNING
      }
    }

  suspend fun isDownloadActive(modelId: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
      val infos = workManager.getWorkInfosForUniqueWork(ModelDownloadWorker.uniqueWorkName(modelId)).get()
      infos.any {
        it.state == WorkInfo.State.ENQUEUED ||
          it.state == WorkInfo.State.BLOCKED ||
          it.state == WorkInfo.State.RUNNING
      }
    }.getOrDefault(false)
  }

  suspend fun isBundleDownloadActive(bundleId: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
      val infos = workManager.getWorkInfosByTag("bundle_$bundleId").get()
      infos.any {
        it.state == WorkInfo.State.ENQUEUED ||
          it.state == WorkInfo.State.BLOCKED ||
          it.state == WorkInfo.State.RUNNING
      }
    }.getOrDefault(false)
  }

  fun cancelBundleDownload(bundleId: String) {
    workManager.cancelAllWorkByTag("bundle_$bundleId")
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
            // Work that is not running yet (waiting on network/storage constraints or retry
            // backoff) has no progress payload; report it as queued rather than "Downloading".
            val stage = info.progress.getString(ModelDownloadWorker.KEY_STAGE)
              ?: if (info.state == WorkInfo.State.RUNNING) "Connecting" else "Queued"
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

  fun resolveImportFileName(uri: Uri): String? {
    val queriedName = runCatching {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
          val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0) cursor.getString(idx) else null
        } else {
          null
        }
      }
    }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
    if (queriedName != null) {
      return queriedName.substringAfterLast('/').substringAfterLast('\\')
    }
    return uri.lastPathSegment
      ?.substringAfterLast('/')
      ?.substringAfterLast('\\')
      ?.trim()
      ?.takeIf { it.isNotBlank() }
  }

  suspend fun importLocalModel(uri: Uri, fileName: String = ""): Result<Pair<File, String>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val uriDisplayName = resolveImportFileName(uri)
        if (uriDisplayName != null) {
          val hasExplicitExtension = uriDisplayName.contains('.')
          val requiresExtensionCheck = uri.scheme == "file" || hasExplicitExtension
          if (requiresExtensionCheck && !uriDisplayName.endsWith(".litertlm", ignoreCase = true)) {
            throw IllegalArgumentException(
              "Unsupported model file '$uriDisplayName'. Please select a valid .litertlm weights file.",
            )
          }
        }

        val sanitizedExplicit = fileName.trim()
          .substringAfterLast('/')
          .substringAfterLast('\\')
        if (sanitizedExplicit.isNotBlank() && !sanitizedExplicit.endsWith(".litertlm", ignoreCase = true)) {
          throw IllegalArgumentException(
            "Unsupported model filename '$sanitizedExplicit'. File must have a .litertlm extension.",
          )
        }

        val safeName = when {
          sanitizedExplicit.isNotBlank() -> sanitizedExplicit
          uriDisplayName != null && uriDisplayName.endsWith(".litertlm", ignoreCase = true) -> uriDisplayName
          else -> "imported_${System.currentTimeMillis()}.litertlm"
        }

        val destination = File(modelsDir, safeName)
        try {
          context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destination).use { output ->
              input.copyTo(output, bufferSize = 64 * 1024)
            }
          } ?: error("Cannot read selected file URI")

          if (!hasValidLitertLmContainerHeader(destination)) {
            destination.delete()
            throw IllegalArgumentException(
              "Invalid .litertlm container '$safeName': file is empty or missing a recognized LiteRT-LM/ZIP/TFL3 header.",
            )
          }

          val sha256 = ModelDownloadWorker.computeSha256(destination)
          destination to sha256
        } catch (t: Throwable) {
          if (destination.exists()) {
            destination.delete()
          }
          throw t
        }
      }
    }

  companion object {
    fun hasValidLitertLmContainerHeader(file: File): Boolean {
      if (!file.isFile || file.length() <= 8L) return false
      return runCatching {
        FileInputStream(file).use { input ->
          val header = ByteArray(8)
          val read = input.read(header)
          if (read < 8) return@use false
          val prefix8 = String(header, 0, 8, Charsets.US_ASCII)
          val isLitertLm = prefix8 == "LITERTLM"
          val isZip = header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
          val isTfl3 = String(header, 4, 4, Charsets.US_ASCII) == "TFL3"
          isLitertLm || isZip || isTfl3
        }
      }.getOrDefault(false)
    }
  }
}
