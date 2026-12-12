package com.clipstudio.core.ml.harness

import android.content.Context
import android.system.Os
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.clipstudio.core.model.ModelModality
import com.clipstudio.core.model.PlayAiPackState
import com.clipstudio.core.model.PlayAiPackStatus
import com.google.android.play.core.aipacks.AiPackManager
import com.google.android.play.core.aipacks.AiPackManagerFactory
import com.google.android.play.core.aipacks.AiPackState
import com.google.android.play.core.aipacks.AiPackStateUpdateListener
import com.google.android.play.core.aipacks.model.AiPackStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Coordinates Google Play for On-Device AI (`com.android.ai-pack`, `deliveryType = "fast-follow"`)
 * across all four AiClipStudio model packs:
 * - [PACK_TEXT_QWEN3] (Qwen3-0.6B `.litertlm`)
 * - [PACK_AUDIO_MING_LM] + [PACK_AUDIO_MING_VOCODER] (split under Play's 1.5 GB pack cap and
 *   merged zero-copy via symlinks into `filesDir/models/audio-tts-ming`)
 * - [PACK_VIDEO_DITTO] (Ditto TalkingHead 6-subgraph LiteRT weights)
 *
 * All Play AI Delivery calls fail safely inside [runCatching] so sideloaded APK builds, emulators
 * without Play Store, and unit/Roborazzi harnesses never throw.
 */
@Singleton
class PlayAiPackDeliveryManager @Inject constructor(
  @ApplicationContext private val context: Context,
) {

  private val manager: AiPackManager? by lazy {
    runCatching { AiPackManagerFactory.getInstance(context.applicationContext ?: context) }
      .getOrNull()
  }

  private val monitoringStarted = AtomicBoolean(false)

  private val _packStates = MutableStateFlow(initialPackStates())
  val packStates: StateFlow<Map<String, PlayAiPackState>> = _packStates.asStateFlow()

  private val updateListener = AiPackStateUpdateListener { state ->
    updateFromSdkState(state)
    if (state.status() == AiPackStatus.COMPLETED &&
      (state.name() == PACK_AUDIO_MING_LM || state.name() == PACK_AUDIO_MING_VOCODER)
    ) {
      mergeSplitMingPacksIfReady()
    }
  }

  fun startMonitoringAndFetchFastFollowPacks() {
    if (monitoringStarted.compareAndSet(false, true)) {
      runCatching { manager?.registerListener(updateListener) }
    }
    refreshPackLocationsOnly()
    val sdk = manager ?: return
    runCatching {
      sdk.getPackStates(ALL_PACK_NAMES)
        .addOnSuccessListener { packStatesResult ->
          packStatesResult.packStates().values.forEach { state ->
            updateFromSdkState(state)
          }
          mergeSplitMingPacksIfReady()
          val incomplete = packStatesResult.packStates().values
            .filter { state ->
              state.status() == AiPackStatus.NOT_INSTALLED ||
                state.status() == AiPackStatus.UNKNOWN ||
                state.status() == AiPackStatus.FAILED ||
                state.status() == AiPackStatus.CANCELED
            }
            .map { it.name() }
          if (incomplete.isNotEmpty()) {
            runCatching { sdk.fetch(incomplete) }
          }
        }
        .addOnFailureListener {
          // App is likely sideloaded (not installed via Play Store). Try fast-follow fetch anyway
          // only if getPackStates is unavailable, or leave local/HTTPS fallback active.
        }
    }
  }

  fun refreshPackStates() {
    refreshPackLocationsOnly()
    val sdk = manager ?: return
    runCatching {
      sdk.getPackStates(ALL_PACK_NAMES)
        .addOnSuccessListener { result ->
          result.packStates().values.forEach { state -> updateFromSdkState(state) }
          mergeSplitMingPacksIfReady()
        }
    }
  }

  suspend fun syncAllPacks(): Result<Map<String, PlayAiPackState>> = withContext(Dispatchers.IO) {
    refreshPackLocationsOnly()
    val sdk = manager
      ?: return@withContext Result.failure(
        IllegalStateException("Play AI Delivery unavailable on this build — using local and direct HTTPS weights instead."),
      )
    val statesResult = suspendCancellableCoroutine<Result<Map<String, PlayAiPackState>>> { cont ->
      runCatching {
        sdk.fetch(ALL_PACK_NAMES)
          .addOnSuccessListener { result ->
            runCatching {
              result.packStates().values.forEach { state -> updateFromSdkState(state) }
              mergeSplitMingPacksIfReady()
            }.onSuccess {
              if (cont.isActive) cont.resume(Result.success(_packStates.value))
            }.onFailure { err ->
              if (cont.isActive) cont.resume(Result.failure(IllegalStateException(formatFriendlyPlayError(err), err)))
            }
          }
          .addOnFailureListener { err ->
            if (cont.isActive) cont.resume(Result.failure(IllegalStateException(formatFriendlyPlayError(err), err)))
          }
      }.onFailure { err ->
        if (cont.isActive) cont.resume(Result.failure(IllegalStateException(formatFriendlyPlayError(err), err)))
      }
    }
    statesResult
  }

  fun resolvedPackDirectories(): List<File> = ALL_PACK_NAMES.mapNotNull { packName ->
    val location = runCatching { manager?.getPackLocation(packName) }.getOrNull()
    val path = location?.assetsPath() ?: location?.path()
    path?.let(::File)?.takeIf { it.isDirectory }
  }

  fun hasPacksNeedingUserConfirmation(): Boolean = _packStates.value.values.any { state ->
    state.status == PlayAiPackStatus.WAITING_FOR_WIFI ||
      state.status == PlayAiPackStatus.REQUIRES_USER_CONFIRMATION
  }

  fun launchConfirmationDialog(launcher: ActivityResultLauncher<IntentSenderRequest>): Boolean {
    return runCatching {
      manager?.showConfirmationDialog(launcher) ?: false
    }.getOrDefault(false)
  }

  fun resolvePackAssetsDir(packName: String, relativeSubdir: String): File? {
    val location = runCatching { manager?.getPackLocation(packName) }.getOrNull()
    val rootPath = location?.assetsPath() ?: location?.path() ?: return null
    val baseDir = File(rootPath)
    if (!baseDir.isDirectory) return null
    val nested = File(baseDir, relativeSubdir)
    if (nested.isDirectory && (nested.listFiles()?.isNotEmpty() == true)) return nested
    return if (baseDir.listFiles()?.isNotEmpty() == true) baseDir else null
  }

  fun resolveTextModelFromPlayPack(fileName: String): File? {
    val dir = resolvePackAssetsDir(PACK_TEXT_QWEN3, "text-llm") ?: return null
    val candidate = File(dir, fileName)
    return candidate.takeIf { it.isFile && it.length() > 0L }
  }

  fun resolveDittoDirectoryFromPlayPack(): File? =
    resolvePackAssetsDir(PACK_VIDEO_DITTO, ModelHarnessRegistry.BUNDLE_DITTO_LITERT)

  fun resolveAudioMingDirectory(): File? {
    mergeSplitMingPacksIfReady()
    val mergedDir = File(File(context.filesDir, "models"), ModelHarnessRegistry.BUNDLE_MING_TTS)
    return mergedDir.takeIf { it.isDirectory && (it.listFiles()?.isNotEmpty() == true) }
  }

  fun resolveBundleDirectory(bundleId: String): File? = when (bundleId) {
    ModelHarnessRegistry.BUNDLE_QWEN3_0_6B -> resolvePackAssetsDir(PACK_TEXT_QWEN3, "text-llm")
    ModelHarnessRegistry.BUNDLE_MING_TTS -> resolveAudioMingDirectory()
    ModelHarnessRegistry.BUNDLE_DITTO_LITERT -> resolveDittoDirectoryFromPlayPack()
    else -> null
  }

  fun mergeSplitMingPacksIfReady(): Boolean {
    val lmDir = resolvePackAssetsDir(PACK_AUDIO_MING_LM, ModelHarnessRegistry.BUNDLE_MING_TTS) ?: return false
    val vocoderDir = resolvePackAssetsDir(PACK_AUDIO_MING_VOCODER, ModelHarnessRegistry.BUNDLE_MING_TTS)
      ?: return false
    val mergedDir = File(File(context.filesDir, "models"), ModelHarnessRegistry.BUNDLE_MING_TTS)
    return mergeDirectoriesZeroCopy(listOf(lmDir, vocoderDir), mergedDir)
  }

  private fun refreshPackLocationsOnly() {
    val sdk = manager ?: return
    _packStates.update { current ->
      val updated = current.toMutableMap()
      PACK_METADATA.forEach { meta ->
        val loc = runCatching { sdk.getPackLocation(meta.packName) }.getOrNull()
        val assetsPath = loc?.assetsPath() ?: loc?.path()
        if (!assetsPath.isNullOrBlank() && File(assetsPath).isDirectory) {
          val prev = updated[meta.packName] ?: meta.toInitialState()
          updated[meta.packName] = prev.copy(
            status = PlayAiPackStatus.COMPLETED,
            assetsPath = assetsPath,
            transferProgressPercent = 100,
          )
        }
      }
      updated
    }
    mergeSplitMingPacksIfReady()
  }

  private fun updateFromSdkState(sdkState: AiPackState) {
    val packName = sdkState.name()
    val meta = PACK_METADATA.firstOrNull { it.packName == packName } ?: return
    val mappedStatus = mapSdkStatus(sdkState.status())
    val assetsPath = if (mappedStatus == PlayAiPackStatus.COMPLETED) {
      runCatching {
        val loc = manager?.getPackLocation(packName)
        loc?.assetsPath() ?: loc?.path()
      }.getOrNull()
    } else {
      null
    }

    _packStates.update { current ->
      current + (
        packName to PlayAiPackState(
          packName = packName,
          displayName = meta.displayName,
          modality = meta.modality,
          status = mappedStatus,
          bytesDownloaded = sdkState.bytesDownloaded(),
          totalBytesToDownload = sdkState.totalBytesToDownload(),
          transferProgressPercent = sdkState.transferProgressPercentage(),
          assetsPath = assetsPath,
          errorCode = sdkState.errorCode(),
        )
      )
    }
  }

  private data class PackMeta(
    val packName: String,
    val displayName: String,
    val modality: ModelModality,
  ) {
    fun toInitialState(): PlayAiPackState = PlayAiPackState(
      packName = packName,
      displayName = displayName,
      modality = modality,
      status = PlayAiPackStatus.UNKNOWN,
    )
  }

  companion object {
    const val PACK_TEXT_QWEN3 = "ai_pack_text_qwen3"
    const val PACK_AUDIO_MING_LM = "ai_pack_audio_ming_lm"
    const val PACK_AUDIO_MING_VOCODER = "ai_pack_audio_ming_vocoder"
    const val PACK_VIDEO_DITTO = "ai_pack_video_ditto"

    private val PACK_METADATA = listOf(
      PackMeta(PACK_TEXT_QWEN3, "Qwen3-0.6B (Text & Rewriter)", ModelModality.TEXT_LLM),
      PackMeta(PACK_AUDIO_MING_LM, "Ming-3.0 TTS (LM & Tokenizer)", ModelModality.AUDIO_TTS),
      PackMeta(PACK_AUDIO_MING_VOCODER, "Ming-3.0 TTS (Flow & Vocoder)", ModelModality.AUDIO_TTS),
      PackMeta(PACK_VIDEO_DITTO, "Ditto TalkingHead (6 LiteRT Subgraphs)", ModelModality.VIDEO_AVATAR),
    )

    val ALL_PACK_NAMES: List<String> = PACK_METADATA.map { it.packName }

    private fun initialPackStates(): Map<String, PlayAiPackState> =
      PACK_METADATA.associate { it.packName to it.toInitialState() }

    fun mapSdkStatus(@AiPackStatus status: Int): PlayAiPackStatus = when (status) {
      AiPackStatus.NOT_INSTALLED -> PlayAiPackStatus.NOT_INSTALLED
      AiPackStatus.PENDING -> PlayAiPackStatus.PENDING
      AiPackStatus.WAITING_FOR_WIFI -> PlayAiPackStatus.WAITING_FOR_WIFI
      AiPackStatus.REQUIRES_USER_CONFIRMATION -> PlayAiPackStatus.REQUIRES_USER_CONFIRMATION
      AiPackStatus.DOWNLOADING -> PlayAiPackStatus.DOWNLOADING
      AiPackStatus.TRANSFERRING -> PlayAiPackStatus.TRANSFERRING
      AiPackStatus.COMPLETED -> PlayAiPackStatus.COMPLETED
      AiPackStatus.FAILED -> PlayAiPackStatus.FAILED
      AiPackStatus.CANCELED -> PlayAiPackStatus.CANCELED
      else -> PlayAiPackStatus.UNKNOWN
    }

    /**
     * Merges split AI pack directories into [targetDir] using zero-copy symlinks when possible
     * (falling back to copy only on filesystems without symlink support).
     */
    @Synchronized
    fun mergeDirectoriesZeroCopy(sourceDirs: List<File>, targetDir: File): Boolean {
      if (sourceDirs.any { !it.isDirectory }) return false
      if (!targetDir.exists() && !targetDir.mkdirs()) return false
      var copiedAny = false
      sourceDirs.forEach { srcDir ->
        val files = srcDir.listFiles()?.filter { it.isFile && it.name != ".gitkeep" }.orEmpty()
        files.forEach { src ->
          val dst = File(targetDir, src.name)
          val dstPath = dst.toPath()
          val alreadyValid = dst.isFile &&
            dst.length() == src.length() &&
            (!Files.isSymbolicLink(dstPath) || runCatching { dst.canonicalFile == src.canonicalFile }.getOrDefault(false))
          if (!alreadyValid) {
            runCatching { Files.deleteIfExists(dstPath) }.onFailure { dst.delete() }
            val linked = runCatching {
              Os.symlink(src.absolutePath, dst.absolutePath)
              dst.exists() || Files.isSymbolicLink(dstPath)
            }.recoverCatching {
              false
            }.getOrDefault(false) || runCatching {
              Files.createSymbolicLink(dstPath, src.toPath())
              dst.exists() || Files.isSymbolicLink(dstPath)
            }.getOrDefault(false)
            if (!linked) {
              src.copyTo(dst, overwrite = true)
            }
          }
          copiedAny = true
        }
      }
      return copiedAny
    }

    fun formatFriendlyPlayError(error: Throwable?): String {
      val raw = error?.message.orEmpty()
      val isKnownUnavailable = raw.contains("-100") ||
        raw.contains("INTERNAL_ERROR", ignoreCase = true) ||
        raw.contains("APP_UNAVAILABLE", ignoreCase = true) ||
        raw.contains("PACK_UNAVAILABLE", ignoreCase = true) ||
        raw.contains("ACCESS_DENIED", ignoreCase = true) ||
        raw.contains("API_NOT_AVAILABLE", ignoreCase = true) ||
        raw.contains("AssetPackException", ignoreCase = true)
      if (isKnownUnavailable || raw.contains("developer.android.com", ignoreCase = true)) {
        return "Play AI Pack service unavailable on this sideloaded/unregistered build — using local and direct HTTPS weights instead."
      }
      val sanitized = raw.replace(Regex("https?://\\S+"), "").replace(Regex("\\s+"), " ").trim()
      return sanitized.ifBlank {
        "Play AI Pack sync unavailable on this build — using local and direct HTTPS weights."
      }
    }
  }
}
