package com.clipstudio.core.ml.harness

import android.content.Context
import android.os.Build
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.ModelArtifactFile
import com.clipstudio.core.model.ModelBundleSpec
import com.clipstudio.core.model.ModelLifecycleStage
import com.clipstudio.core.model.ModelModality
import com.clipstudio.core.model.PlayAiPackState
import com.clipstudio.core.model.PlayAiPackStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class EffectivePackSource {
  PLAY_PACK,
  APP_STORAGE,
  SIDELOAD,
  MISSING,
}

data class EffectivePackReadiness(
  val packName: String,
  val displayName: String,
  val modality: ModelModality,
  val playState: PlayAiPackState,
  val effectiveReady: Boolean,
  val source: EffectivePackSource,
  val detail: String,
)

enum class DeviceSocFamily(val label: String) {
  TENSOR_G6("Google Tensor G6"),
  MEDIATEK_DIMENSITY_MT6991("MediaTek Dimensity MT6991"),
  GENERIC_ARM64("ARM64 On-Device"),
}

data class DeviceModelRequirementPlan(
  val socFamily: DeviceSocFamily,
  val requiredSingleModelIds: List<String>,
  val requiredBundleIds: List<String>,
  val missingBundleIds: List<String>,
  val missingArtifactUrls: List<String>,
  val preferredTextModelId: String,
  val preferredAccelerator: LlmBackend,
) {
  val allRequiredReady: Boolean
    get() = missingBundleIds.isEmpty()
}

/**
 * Single source of truth for all curated Text LLM, Audio TTS, and Video Avatar bundles.
 * Matches `tools/model-pipeline/models-manifest.json` 1:1 and resolves both app-private
 * storage (`filesDir/models/<bundleId>`) and adb sideload paths (`/data/local/tmp/clipstudio/models/<bundleId>`).
 */
@Singleton
class ModelHarnessRegistry @Inject constructor(
  @ApplicationContext private val context: Context,
  private val playAiPackDeliveryManager: PlayAiPackDeliveryManager,
) {
  private var sideloadRootOverride: File? = null

  constructor(context: Context) : this(context, PlayAiPackDeliveryManager(context))

  constructor(
    context: Context,
    playAiPackDeliveryManager: PlayAiPackDeliveryManager,
    sideloadRootOverride: File,
  ) : this(context, playAiPackDeliveryManager) {
    this.sideloadRootOverride = sideloadRootOverride
  }

  fun appModelsRoot(): File = File(context.filesDir, "models").apply { mkdirs() }

  fun sideloadModelsRoot(): File = sideloadRootOverride ?: File(SIDELOAD_ROOT)

  fun allModelStorageRoots(): List<File> = buildList {
    add(appModelsRoot())
    add(File(context.filesDir, "avatar_models"))
    val sideload = sideloadModelsRoot()
    if (sideload.isDirectory) add(sideload)
    addAll(playAiPackDeliveryManager.resolvedPackDirectories())
  }.distinctBy { dir -> runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath } }

  fun bundles(): List<ModelBundleSpec> = Companion.allBundles()

  fun findBundle(bundleId: String): ModelBundleSpec? =
    Companion.allBundles().firstOrNull { it.id == bundleId }

  fun detectDeviceSocFamily(
    socManufacturer: String = Build.SOC_MANUFACTURER,
    socModel: String = Build.SOC_MODEL,
    hardware: String = Build.HARDWARE,
    device: String = Build.DEVICE,
    board: String = Build.BOARD,
  ): DeviceSocFamily = classifyDeviceSoc(
    socManufacturer = socManufacturer,
    socModel = socModel,
    hardware = hardware,
    device = device,
    board = board,
  )

  /**
   * Resolves required on-device models for the detected SoC family using only curated Phase-1
   * GPU/CPU LiteRT bundles with `downloadByDefault = true` and `https://` delivery URLs.
   */
  fun resolveDeviceModelRequirementPlan(
    socFamily: DeviceSocFamily = detectDeviceSocFamily(),
  ): DeviceModelRequirementPlan {
    val requiredSingleModelIds = listOf(BUNDLE_QWEN3_0_6B)
    val requiredBundleIds = listOf(
      BUNDLE_QWEN3_0_6B,
      BUNDLE_MING_TTS,
      BUNDLE_DITTO_LITERT,
    )
    val missingBundleIds = mutableListOf<String>()
    val missingArtifactUrls = mutableListOf<String>()
    for (bundleId in requiredBundleIds) {
      val spec = findBundle(bundleId) ?: continue
      val status = inspectBundleOnDisk(bundleId)
      if (!status.ready) {
        missingBundleIds += bundleId
        spec.defaultFiles
          .asSequence()
          .filter { it.url.startsWith("https://") }
          .map { it.url }
          .forEach { missingArtifactUrls += it }
      }
    }
    return DeviceModelRequirementPlan(
      socFamily = socFamily,
      requiredSingleModelIds = requiredSingleModelIds,
      requiredBundleIds = requiredBundleIds,
      missingBundleIds = missingBundleIds,
      missingArtifactUrls = missingArtifactUrls,
      preferredTextModelId = BUNDLE_QWEN3_0_6B,
      preferredAccelerator = LlmBackend.GPU,
    )
  }

  private fun hasNonPartFiles(dir: File?): Boolean =
    dir != null &&
      dir.isDirectory &&
      (dir.listFiles()?.any { !it.name.endsWith(".part") && it.name != ".gitkeep" } == true)

  private fun scoreBundleDir(dir: File?, spec: ModelBundleSpec?): Int {
    if (dir == null || !dir.isDirectory) return -1
    val nonPart = dir.listFiles()?.filter { !it.name.endsWith(".part") && it.name != ".gitkeep" }.orEmpty()
    if (nonPart.isEmpty()) return 0
    if (spec == null) return nonPart.size
    if (spec.id == BUNDLE_DITTO_LITERT) {
      return DittoSubgraphSlot.entries.count { slot ->
        val f = File(dir, slot.fileName)
        f.isFile && f.length() > 0L && hasValidTfliteHeader(f)
      }
    }
    val expected = spec.defaultFiles.ifEmpty { spec.files }
    if (expected.isEmpty()) return nonPart.size
    return expected.count { artifact ->
      val f = File(dir, artifact.localRelPath)
      f.isFile && (artifact.sizeBytes <= 0L || f.length() == artifact.sizeBytes)
    }
  }

  fun resolveBundleDirectory(bundleId: String): File {
    val spec = findBundle(bundleId)
    val appDir = File(appModelsRoot(), bundleId)
    val playDir = playAiPackDeliveryManager.resolveBundleDirectory(bundleId)
    val sideloadDir = File(sideloadModelsRoot(), bundleId)
    val mappedAlias = SIDELOAD_ALIASES[bundleId]?.let { File(sideloadModelsRoot(), it) }
    val candidates = listOfNotNull(appDir, playDir, sideloadDir, mappedAlias)
    val best = candidates.maxByOrNull { scoreBundleDir(it, spec) }
    if (best != null && scoreBundleDir(best, spec) > 0) {
      return best
    }
    return when {
      hasNonPartFiles(appDir) -> appDir
      hasNonPartFiles(playDir) -> playDir!!
      hasNonPartFiles(sideloadDir) -> sideloadDir
      hasNonPartFiles(mappedAlias) -> mappedAlias!!
      else -> appDir
    }
  }

  /**
   * Resolves a single-file `.litertlm` across `filesDir/models/`, `filesDir/models/<bundleId>/`,
   * Play Fast-Follow AI Packs, and `/data/local/tmp/clipstudio/models/text-llm/`.
   */
  fun resolveSingleFileModel(fileName: String): File? {
    val candidates = listOfNotNull(
      File(appModelsRoot(), fileName),
      File(File(appModelsRoot(), "text-llm"), fileName),
      playAiPackDeliveryManager.resolveTextModelFromPlayPack(fileName),
      File(File(sideloadModelsRoot(), "text-llm"), fileName),
      File(sideloadModelsRoot(), fileName),
    )
    return candidates.firstOrNull { it.isFile && it.length() > 0L }
  }

  fun inspectEffectivePackReadiness(packState: PlayAiPackState): EffectivePackReadiness {
    if (packState.status == PlayAiPackStatus.COMPLETED) {
      return EffectivePackReadiness(
        packName = packState.packName,
        displayName = packState.displayName,
        modality = packState.modality,
        playState = packState,
        effectiveReady = true,
        source = EffectivePackSource.PLAY_PACK,
        detail = "Installed via Play AI Pack",
      )
    }

    fun sourceFromPath(path: String?): EffectivePackSource {
      if (path.isNullOrBlank()) return EffectivePackSource.MISSING
      val sideloadPath = sideloadModelsRoot().absolutePath
      return if (path.startsWith(sideloadPath)) {
        EffectivePackSource.SIDELOAD
      } else {
        EffectivePackSource.APP_STORAGE
      }
    }

    when (packState.packName) {
      PlayAiPackDeliveryManager.PACK_TEXT_QWEN3 -> {
        val textFile = listOf(
          "Qwen3-0.6B.litertlm",
          "gemma-4-E2B-it.litertlm",
          "gemma-4-E2B-it_Google_Tensor_G6.litertlm",
          "gemma-4-E2B-it_MediaTek_MT6991.litertlm",
        ).firstNotNullOfOrNull { resolveSingleFileModel(it) }
        if (textFile != null) {
          val src = sourceFromPath(textFile.absolutePath)
          return EffectivePackReadiness(
            packName = packState.packName,
            displayName = packState.displayName,
            modality = packState.modality,
            playState = packState,
            effectiveReady = true,
            source = src,
            detail = "${textFile.name} (${textFile.length() / (1024L * 1024L)} MB)",
          )
        }
      }

      PlayAiPackDeliveryManager.PACK_AUDIO_MING_LM,
      PlayAiPackDeliveryManager.PACK_AUDIO_MING_VOCODER,
      -> {
        val mingStatus = inspectBundleOnDisk(BUNDLE_MING_TTS)
        if (mingStatus.ready) {
          val src = sourceFromPath(mingStatus.rootPath)
          return EffectivePackReadiness(
            packName = packState.packName,
            displayName = packState.displayName,
            modality = packState.modality,
            playState = packState,
            effectiveReady = true,
            source = src,
            detail = "${mingStatus.presentFiles}/${mingStatus.totalFiles} Ming-3.0 files ready",
          )
        }
      }

      PlayAiPackDeliveryManager.PACK_VIDEO_DITTO -> {
        val dittoStatus = inspectBundleOnDisk(BUNDLE_DITTO_LITERT)
        if (dittoStatus.ready) {
          val src = sourceFromPath(dittoStatus.rootPath)
          return EffectivePackReadiness(
            packName = packState.packName,
            displayName = packState.displayName,
            modality = packState.modality,
            playState = packState,
            effectiveReady = true,
            source = src,
            detail = "6/6 Ditto subgraphs ready",
          )
        }
      }
    }

    return EffectivePackReadiness(
      packName = packState.packName,
      displayName = packState.displayName,
      modality = packState.modality,
      playState = packState,
      effectiveReady = false,
      source = EffectivePackSource.MISSING,
      detail = when (packState.status) {
        PlayAiPackStatus.DOWNLOADING -> "Downloading ${packState.transferProgressPercent}%"
        PlayAiPackStatus.TRANSFERRING -> "Unpacking Play pack"
        PlayAiPackStatus.WAITING_FOR_WIFI -> "Waiting for Wi-Fi"
        PlayAiPackStatus.REQUIRES_USER_CONFIRMATION -> "Tap Allow Download"
        else -> "Not installed locally"
      },
    )
  }

  fun inspectBundleOnDisk(bundleId: String): BundleDiskStatus {
    val spec = findBundle(bundleId)
      ?: return BundleDiskStatus(bundleId, "", false, 0, 0, listOf("Unknown bundle: $bundleId"), 0L, 0L)
    val root = resolveBundleDirectory(bundleId)

    // For Ditto LiteRT runtime subgraphs (Play AI Pack, Direct HTTPS, or adb sideload)
    if (bundleId == BUNDLE_DITTO_LITERT) {
      val playDir = playAiPackDeliveryManager.resolveDittoDirectoryFromPlayPack()
      val missing = mutableListOf<String>()
      var present = 0
      var presentBytes = 0L
      DittoSubgraphSlot.entries.forEach { slot ->
        val candidates = listOfNotNull(
          File(root, slot.fileName),
          playDir?.let { File(it, slot.fileName) },
          File(File(context.filesDir, "avatar_models"), slot.fileName),
          File(File(sideloadModelsRoot(), "ditto-talkinghead-litert"), slot.fileName),
        )
        val found = candidates.firstOrNull { it.isFile && it.length() > 0L && hasValidTfliteHeader(it) }
        if (found != null) {
          present += 1
          presentBytes += found.length()
        } else {
          missing += slot.fileName
        }
      }
      return BundleDiskStatus(
        bundleId = bundleId,
        rootPath = (playDir ?: root).absolutePath,
        ready = missing.isEmpty(),
        presentFiles = present,
        totalFiles = DittoSubgraphSlot.entries.size,
        missingFiles = missing,
        presentBytes = presentBytes,
        totalBytes = spec.defaultTotalBytes.coerceAtLeast(presentBytes),
      )
    }

    // For locally exported Qwen3-TTS 1.7B LiteRT subgraphs
    if (bundleId == BUNDLE_QWEN3_TTS_1_7B_LITERT) {
      val missing = mutableListOf<String>()
      var present = 0
      var presentBytes = 0L
      QWEN3_TTS_1_7B_LITERT_FILES.forEach { name ->
        val found = listOf(
          File(root, name),
          File(File(sideloadModelsRoot(), "qwen3-tts-1.7b-litert"), name),
        ).firstOrNull { it.isFile && it.length() > 0L }
        if (found != null) {
          present += 1
          presentBytes += found.length()
        } else {
          missing += name
        }
      }
      return BundleDiskStatus(
        bundleId = bundleId,
        rootPath = root.absolutePath,
        ready = missing.isEmpty(),
        presentFiles = present,
        totalFiles = QWEN3_TTS_1_7B_LITERT_FILES.size,
        missingFiles = missing,
        presentBytes = presentBytes,
        totalBytes = presentBytes,
      )
    }

    val expectedFiles = spec.defaultFiles.ifEmpty { spec.files }
    val missing = mutableListOf<String>()
    var present = 0
    var presentBytes = 0L
    val totalBytes = expectedFiles.sumOf { it.sizeBytes }

    for (artifact in expectedFiles) {
      val resolved = if (spec.modality == ModelModality.TEXT_LLM && expectedFiles.size == 1) {
        resolveSingleFileModel(artifact.localRelPath) ?: File(root, artifact.localRelPath)
      } else {
        File(root, artifact.localRelPath)
      }
      if (resolved.isFile && resolved.length() == artifact.sizeBytes) {
        present += 1
        presentBytes += resolved.length()
      } else {
        missing += artifact.localRelPath
      }
    }

    return BundleDiskStatus(
      bundleId = bundleId,
      rootPath = root.absolutePath,
      ready = missing.isEmpty() && expectedFiles.isNotEmpty(),
      presentFiles = present,
      totalFiles = expectedFiles.size,
      missingFiles = missing,
      presentBytes = presentBytes,
      totalBytes = totalBytes,
    )
  }

  fun resolveDittoSubgraphFile(
    slot: DittoSubgraphSlot,
    socFamily: DeviceSocFamily = detectDeviceSocFamily(),
    allowSocAot: Boolean = true,
  ): File? {
    val playDir = playAiPackDeliveryManager.resolveDittoDirectoryFromPlayPack()
    val baseDirs = listOfNotNull(
      resolveBundleDirectory(BUNDLE_DITTO_LITERT),
      File(appModelsRoot(), BUNDLE_DITTO_LITERT),
      playDir,
      File(context.filesDir, "avatar_models"),
      File(sideloadModelsRoot(), BUNDLE_DITTO_LITERT),
    )
    val socDirs = when {
      !allowSocAot -> emptyList()
      socFamily == DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991 -> listOf(
        resolveBundleDirectory(BUNDLE_DITTO_LITERT_MT6991),
        File(appModelsRoot(), BUNDLE_DITTO_LITERT_MT6991),
        File(sideloadModelsRoot(), BUNDLE_DITTO_LITERT_MT6991),
      )
      else -> emptyList()
    }
    val dirs = (socDirs + baseDirs)
      .distinctBy { dir -> runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath } }

    // MediaTek MT6991 MDLA AOT FP16 compilation of SPADE decoder_stitch corrupts output pixels
    // with severe 16-row horizontal tile stripes (measured on Dimensity 9400+ MT6991:
    // maxDiff=0.887, cos=0.9827 vs generic decoder_stitch.tflite GPU FP32 maxDiff=2.38e-6, cos=1.0000).
    // Always keep DECODER_STITCH on generic GPU FP32 for MT6991 until FP32 MDLA parity is verified.
    val blockSocAotForSlot =
      socFamily == DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991 &&
        slot == DittoSubgraphSlot.DECODER_STITCH
    val useSocAotForSlot = allowSocAot &&
      !blockSocAotForSlot &&
      slot.defaultAccelerator != com.clipstudio.core.model.AvatarAccelerator.CPU

    if (useSocAotForSlot) {
      val baseName = slot.fileName.removeSuffix(".tflite")
      val aotName = when (socFamily) {
        DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991 -> "${baseName}_MediaTek_MT6991.tflite"
        DeviceSocFamily.TENSOR_G6 -> "${baseName}_Google_Tensor_G6.tflite"
        DeviceSocFamily.GENERIC_ARM64 -> null
      }
      if (aotName != null) {
        val aotHit = dirs.asSequence()
          .map { File(it, aotName) }
          .firstOrNull { it.isFile && it.length() > 0L && hasValidTfliteHeader(it) }
        if (aotHit != null) return aotHit
      }
    }

    return baseDirs.distinctBy { dir -> runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath } }
      .asSequence()
      .map { File(it, slot.fileName) }
      .firstOrNull { it.isFile && it.length() > 0L && hasValidTfliteHeader(it) }
  }

  fun resolveMingSubgraphAotFile(
    baseFileName: String,
    baseDir: File,
    socFamily: DeviceSocFamily = detectDeviceSocFamily(),
  ): File? {
    val stem = baseFileName.removeSuffix(".tflite")
    val aotName = when (socFamily) {
      DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991 -> "${stem}_MediaTek_MT6991.tflite"
      DeviceSocFamily.TENSOR_G6 -> "${stem}_Google_Tensor_G6.tflite"
      DeviceSocFamily.GENERIC_ARM64 -> return null
    }
    val dirs = buildList {
      if (socFamily == DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991) {
        add(resolveBundleDirectory(BUNDLE_MING_TTS_MT6991))
        add(File(appModelsRoot(), BUNDLE_MING_TTS_MT6991))
        add(File(sideloadModelsRoot(), BUNDLE_MING_TTS_MT6991))
      }
      add(baseDir)
      add(resolveBundleDirectory(BUNDLE_MING_TTS))
      add(File(sideloadModelsRoot(), BUNDLE_MING_TTS))
    }.distinctBy { dir -> runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath } }
    return dirs.asSequence()
      .map { File(it, aotName) }
      .firstOrNull { it.isFile && it.length() > 0L && hasValidTfliteHeader(it) }
  }

  companion object {
    const val SIDELOAD_ROOT = "/data/local/tmp/clipstudio/models"
    const val BUNDLE_QWEN3_0_6B = "qwen3-0.6b-litertlm"
    const val BUNDLE_GEMMA_4_E2B = "gemma-4-e2b-it-litertlm"
    const val BUNDLE_GEMMA_4_E2B_G6 = "gemma-4-e2b-it-tensor-g6-litertlm"
    const val BUNDLE_GEMMA_4_E2B_MT6991 = "gemma-4-e2b-it-mediatek-mt6991-litertlm"
    const val BUNDLE_MING_TTS = "audio-tts-ming"
    const val BUNDLE_MING_TTS_MT6991 = "audio-tts-ming-mt6991"
    const val BUNDLE_QWEN3_TTS_0_6B = "audio-tts-qwen3-0.6b"
    const val BUNDLE_QWEN3_TTS_1_7B_SOURCE = "audio-tts-qwen3-1.7b"
    const val BUNDLE_QWEN3_TTS_1_7B_LITERT = "qwen3-tts-1.7b-litert"
    const val BUNDLE_DITTO_SOURCE = "video-avatar-ditto"
    const val BUNDLE_DITTO_LITERT = "ditto-talkinghead-litert"
    const val BUNDLE_DITTO_LITERT_MT6991 = "ditto-talkinghead-litert-mt6991"

    private val SIDELOAD_ALIASES = mapOf(
      BUNDLE_QWEN3_0_6B to "text-llm",
      BUNDLE_GEMMA_4_E2B to "text-llm",
      BUNDLE_GEMMA_4_E2B_G6 to "text-llm",
      BUNDLE_GEMMA_4_E2B_MT6991 to "text-llm",
    )

    val QWEN3_TTS_1_7B_LITERT_FILES = listOf(
      "text_projection.tflite",
      "talker_int4.tflite",
      "mtp_drafter_int8.tflite",
      "codec_decoder.tflite",
      "speaker_encoder.tflite",
      "tokenizer.json",
    )

    fun classifyDeviceSoc(
      socManufacturer: String = Build.SOC_MANUFACTURER,
      socModel: String = Build.SOC_MODEL,
      hardware: String = Build.HARDWARE,
      device: String = Build.DEVICE,
      board: String = Build.BOARD,
    ): DeviceSocFamily {
      val combined = listOf(socManufacturer, socModel, hardware, device, board)
        .joinToString(" ")
        .lowercase(Locale.US)
      return when {
        combined.contains("tensor g6") ||
          combined.contains("tensor_g6") ||
          combined.contains("zumapro2") ||
          combined.contains("laguna") ||
          combined.contains("malibu") ||
          combined.contains("kodiak") ||
          (socManufacturer.equals("Google", ignoreCase = true) && combined.contains("g6")) ->
          DeviceSocFamily.TENSOR_G6
        combined.contains("mt6991") ||
          combined.contains("dimensity 9400") ||
          combined.contains("klimt") ->
          DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991
        else -> DeviceSocFamily.GENERIC_ARM64
      }
    }

    fun hasValidTfliteHeader(file: File): Boolean {
      if (!file.isFile || file.length() < 8L) return false
      return runCatching {
        RandomAccessFile(file, "r").use { raf ->
          val header = ByteArray(8)
          raf.readFully(header)
          String(header, 4, 4, Charsets.US_ASCII) == "TFL3"
        }
      }.getOrDefault(false)
    }

    fun allBundles(): List<ModelBundleSpec> = listOf(
      ModelBundleSpec(
        id = BUNDLE_QWEN3_0_6B,
        displayName = "Qwen3 0.6B (Fast Rewriter)",
        modality = ModelModality.TEXT_LLM,
        repoId = "litert-community/Qwen3-0.6B",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.GPU,
        files = listOf(
          ModelArtifactFile(
            id = "qwen3-0.6b-litertlm",
            localRelPath = "Qwen3-0.6B.litertlm",
            url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
            sizeBytes = 613_722_264L,
            sha256 = "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108",
          ),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_GEMMA_4_E2B,
        displayName = "Gemma 4 E2B IT (Studio Pro)",
        modality = ModelModality.TEXT_LLM,
        repoId = "litert-community/gemma-4-E2B-it-litert-lm",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.GPU,
        files = listOf(
          ModelArtifactFile(
            id = "gemma-4-e2b-it-litertlm",
            localRelPath = "gemma-4-E2B-it.litertlm",
            url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            sizeBytes = 2_588_147_712L,
            sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
          ),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_GEMMA_4_E2B_G6,
        displayName = "Gemma 4 E2B IT (Tensor G6 AOT)",
        modality = ModelModality.TEXT_LLM,
        repoId = "litert-community/gemma-4-E2B-it-litert-lm",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.NPU,
        files = listOf(
          ModelArtifactFile(
            id = "gemma-4-e2b-it-tensor-g6-litertlm",
            localRelPath = "gemma-4-E2B-it_Google_Tensor_G6.litertlm",
            url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it_Google_Tensor_G6.litertlm",
            sizeBytes = 3_453_960_202L,
            sha256 = "d6cbe8d625f4965a8c32565f65ae774d19598d0d967a4c2101a7e04988daaf58",
          ),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_GEMMA_4_E2B_MT6991,
        displayName = "Gemma 4 E2B IT (Dimensity MT6991 AOT)",
        modality = ModelModality.TEXT_LLM,
        repoId = "tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/text-llm",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.NPU,
        files = listOf(
          ModelArtifactFile(
            id = "gemma-4-e2b-it-mediatek-mt6991-litertlm",
            localRelPath = "gemma-4-E2B-it_MediaTek_MT6991.litertlm",
            url = "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/text-llm/gemma-4-E2B-it_MediaTek_MT6991.litertlm",
            sizeBytes = 3_365_391_477L,
            sha256 = "3724bbf549413e67c53bc4bdf2a6789ab17b25b19799c711f6d1410eab95a7da",
          ),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_MING_TTS,
        displayName = "Ming-3.0-tts-0.5B (LiteRT 44.1 kHz)",
        modality = ModelModality.AUDIO_TTS,
        repoId = "litert-community/Ming-3.0-tts-0.5B",
        license = "MIT",
        preferredBackend = LlmBackend.GPU,
        files = listOf(
          ModelArtifactFile("ming-lm2", "lm2_wfp16.tflite", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/lm2_wfp16.tflite", 716_899_024L, "e023da757dff2945962eca2e23ff09573376a12220f9b33ba8042448d779d562"),
          ModelArtifactFile("ming-agg", "agg_r4b_wfp16.tflite", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/agg_r4b_wfp16.tflite", 203_752_128L, "5188d360e0c393898b6221e52996c8b06526c45f162ed9a2201573fb4c78c1e0"),
          ModelArtifactFile("ming-flow", "flow_r4b_s10_wfp16.tflite", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/flow_r4b_s10_wfp16.tflite", 204_500_864L, "9b6aed11d7086b54e78ac0282b8354d7843aec565fe3ada9a5ad7eb92bef0868"),
          ModelArtifactFile("ming-dec", "dec_c16_wfp16.tflite", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/dec_c16_wfp16.tflite", 722_909_248L, "4d4a6ef61230451c710ca06fffcf90c2d2c7645bddcc7d69d42c2a1c9af9fa0a"),
          ModelArtifactFile("ming-embed-tokens", "embed_tokens_f16.bin", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/embed_tokens_f16.bin", 272_269_312L, "85f2682f649a94501d9759f5a5053a850d3910a3f02ce28c23771b0a2f15a273"),
          ModelArtifactFile("ming-stop-head", "stop_head.bin", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/stop_head.bin", 7_176L, "c31ad4d6bc42107d6d4e28af210d2b4edce8a9a072637c6d241170b9011d909a"),
          ModelArtifactFile("ming-temb", "temb_epss10.bin", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/temb_epss10.bin", 40_960L, "cb3b832859e22bfa00203fe46a6b9008484c9f115b7096697c3564c1ca9328d2"),
          ModelArtifactFile("ming-istft-window", "istft_window.bin", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/istft_window.bin", 14_112L, "1e1daeb1138f1ff220fc6f1e1e45c377a3ef7de4458105e32934c29ba2b8d5f9"),
          ModelArtifactFile("ming-char-classes", "char_classes.bin", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/char_classes.bin", 13_540L, "b12ac7f70eea66c531bbd89779f8d7af710eadceece190b9ebd1dc7d593f11d3"),
          ModelArtifactFile("ming-tokenizer-json", "tokenizer.json", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/tokenizer.json", 11_431_389L, "87d54ca3b44ea2f822ba39a0a45cb1b61644bd6606d9d3536dea75367bffb06d"),
          ModelArtifactFile("ming-tokenizer-added", "tokenizer_added.txt", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/tokenizer_added.txt", 1_344L, "088313bd84664c79f4bd6e9d3fff5d6020961ff7aa8d409981b0e95b1eca3ff3"),
          ModelArtifactFile("ming-tokenizer-merges", "tokenizer_merges.txt", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/tokenizer_merges.txt", 1_671_839L, "599bab54075088774b1733fde865d5bd747cbcc7a547c5bc12610e874e26f5e3"),
          ModelArtifactFile("ming-tokenizer-vocab", "tokenizer_vocab.txt", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/tokenizer_vocab.txt", 1_521_126L, "479c920073825cc49357a884b9b26adcfd96155beb2ea068666c6d991065859f"),
          ModelArtifactFile("ming-contract", "contract.json", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/contract.json", 17_123L, "1fdd51b55f30a5432c5d8be60dee43558b77d60455701057dac4670f0812bc22"),
          ModelArtifactFile("ming-manifest", "manifest.json", "https://huggingface.co/litert-community/Ming-3.0-tts-0.5B/resolve/main/manifest.json", 9_242L, "46859d9aa118eedbb80f2254503d59e0c8574a1ae9f022e9b2650dea0f122101"),
          ModelArtifactFile("ming-enc-ref", "enc_ref_wfp16.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/enc_ref_wfp16.tflite", 858_110_992L, "21f2e39707430c4f4d91e2fa750994200b6bf1d0d8a6d1605d774da808fb3e4e", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ming-spk-wav44k", "spk_wav44k_fp32.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/spk_wav44k_fp32.tflite", 29_758_068L, "2253beeec4766a1d659970aabf3e318224aaba93bee3c83b19abfd53192879dd", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.CPU),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_QWEN3_TTS_0_6B,
        displayName = "Qwen3-TTS 0.6B (Built-in Female Voice · No Cloning)",
        modality = ModelModality.AUDIO_TTS,
        repoId = "litert-community/Qwen3-TTS-12Hz-0.6B-Base",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.GPU,
        runnableOnDevice = false,
        files = listOf(
          ModelArtifactFile(
            id = "qwen3-tts-0.6b-int4-v2",
            localRelPath = "qwen3_tts_int4_v2.litertlm",
            url = "https://huggingface.co/litert-community/Qwen3-TTS-12Hz-0.6B-Base/resolve/main/qwen3_tts_int4_v2.litertlm",
            sizeBytes = 2_237_911_040L,
            sha256 = "516a09d05911b2a1681e810b24b120a894099f288ddf6db307a8be6be315e49f",
          ),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_QWEN3_TTS_1_7B_SOURCE,
        displayName = "Qwen3-TTS 1.7B Base (Voice Cloning Source)",
        modality = ModelModality.AUDIO_TTS,
        repoId = "Qwen/Qwen3-TTS-12Hz-1.7B-Base",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.CPU,
        runnableOnDevice = false,
        files = listOf(
          ModelArtifactFile("qwen3-tts-1.7b-config", "config.json", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/config.json", 4_494L, "b4f01752d15a488abde3e1ab44723ae4f4b9e68a4037257b098b3737893cc1f9"),
          ModelArtifactFile("qwen3-tts-1.7b-gen-config", "generation_config.json", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/generation_config.json", 245L, "f1b90b4513f3b34c62851049e2492d7b4c5940daf1276f89c82b8ef04127f3aa"),
          ModelArtifactFile("qwen3-tts-1.7b-weights", "model.safetensors", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/model.safetensors", 3_857_413_744L, "38fc7fc51c5e776e840414b6fd443962e9411b9654888fd7913e4da643cb857c"),
          ModelArtifactFile("qwen3-tts-1.7b-vocab", "vocab.json", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/vocab.json", 2_776_833L, "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910"),
          ModelArtifactFile("qwen3-tts-1.7b-merges", "merges.txt", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/merges.txt", 1_671_839L, "599bab54075088774b1733fde865d5bd747cbcc7a547c5bc12610e874e26f5e3"),
          ModelArtifactFile("qwen3-tts-1.7b-tok-config", "tokenizer_config.json", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/tokenizer_config.json", 7_344L, "dc3c31c3bdaedd5016382bb3cbe07323026775ad51f5a4fb564505992ae4a670"),
          ModelArtifactFile("qwen3-tts-1.7b-preproc", "preprocessor_config.json", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/preprocessor_config.json", 127L, "efdde1022ea9d76928bf7a9cd53139138f5ba2e466e837f08f6105ab1af1c119"),
          ModelArtifactFile("qwen3-tts-1.7b-speech-tok-cfg", "speech_tokenizer/config.json", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/speech_tokenizer/config.json", 2_336L, "ee65bb901c876664ab8707c487157aa1a6ee57c65969b28fb5ec9dc211e68167"),
          ModelArtifactFile("qwen3-tts-1.7b-speech-tok-cfg2", "speech_tokenizer/configuration.json", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/speech_tokenizer/configuration.json", 76L, "6bc26d64eb5024b4d1dab5a52371958b429256d6c9d59787f1f5294a54e0cebd"),
          ModelArtifactFile("qwen3-tts-1.7b-speech-tok-preproc", "speech_tokenizer/preprocessor_config.json", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/speech_tokenizer/preprocessor_config.json", 234L, "fcb3805e597e786d4067706e602f6688524640f8d3396790e2e09b5942fcbdfb"),
          ModelArtifactFile("qwen3-tts-1.7b-speech-tok-weights", "speech_tokenizer/model.safetensors", "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/main/speech_tokenizer/model.safetensors", 682_293_092L, "836b7b357f5ea43e889936a3709af68dfe3751881acefe4ecf0dbd30ba571258"),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_QWEN3_TTS_1_7B_LITERT,
        displayName = "Qwen3-TTS 1.7B Base (Converted LiteRT)",
        modality = ModelModality.AUDIO_TTS,
        repoId = "local/tools/model-pipeline/export_qwen3_tts_litert.py",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.GPU,
        runnableOnDevice = false,
        files = emptyList(),
      ),
      ModelBundleSpec(
        id = BUNDLE_DITTO_SOURCE,
        displayName = "Ditto TalkingHead PyTorch Source (InsightFace Stripped)",
        modality = ModelModality.VIDEO_AVATAR,
        repoId = "digital-avatar/ditto-talkinghead",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.GPU,
        runnableOnDevice = false,
        files = listOf(
          ModelArtifactFile("ditto-appearance", "ditto_pytorch/models/appearance_extractor.pth", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_pytorch/models/appearance_extractor.pth", 3_387_959L, "5279bb8654293dbdf327030b397f107237dd9212fb11dd75b83dfb635211ceb5", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-motion", "ditto_pytorch/models/motion_extractor.pth", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_pytorch/models/motion_extractor.pth", 112_545_506L, "251e6a94ad667a1d0c69526d292677165110ef7f0cf0f6d199f0e414e8aa0ca5", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-lmdm", "ditto_pytorch/models/lmdm_v0.4_hubert.pth", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_pytorch/models/lmdm_v0.4_hubert.pth", 191_247_715L, "40ef5aa80b76e9fc45a0f606cdd507bbeb09d3d078b016ac61fc47e369be8c94", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-warp", "ditto_pytorch/models/warp_network.pth", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_pytorch/models/warp_network.pth", 182_180_086L, "2f61a6f265fe344f14132364859a78bdbbc2068577170693da57fb96d636e282", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-decoder", "ditto_pytorch/models/decoder.pth", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_pytorch/models/decoder.pth", 221_813_590L, "4780afc7909a9f84e24c01d73b31a555ef651521a1fe3b2429bd04534d992aee", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-stitch", "ditto_pytorch/models/stitch_network.pth", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_pytorch/models/stitch_network.pth", 2_393_098L, "3652d5a3f95099141a56986aaddec92fadf0a73c87a20fac9a2c07c32b28b611", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-cfg-pytorch", "ditto_cfg/v0.4_hubert_cfg_pytorch.pkl", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_cfg/v0.4_hubert_cfg_pytorch.pkl", 31_002L, "8e4c9ecb8dbb5aa4d22cb3f9b2c6ceabc62499b04af5fe074826d5b1044c4146", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.CPU),
          ModelArtifactFile("ditto-hubert-onnx", "ditto_pytorch/aux_models/hubert_streaming_fix_kv.onnx", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_pytorch/aux_models/hubert_streaming_fix_kv.onnx", 1_460_740_880L, "04cd6c7c388aaf99cdea8d4599cefede9930e60d6051abd5a33c791aeb931697", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.CPU),
          ModelArtifactFile("ditto-face-landmarker", "ditto_pytorch/aux_models/face_landmarker.task", "https://huggingface.co/digital-avatar/ditto-talkinghead/resolve/main/ditto_pytorch/aux_models/face_landmarker.task", 3_758_596L, "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.CPU),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_DITTO_LITERT,
        displayName = "Ditto TalkingHead 6-Subgraph LiteRT (Direct HTTPS / 2D-Sliced)",
        modality = ModelModality.VIDEO_AVATAR,
        repoId = "tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.GPU,
        runnableOnDevice = true,
        files = listOf(
          ModelArtifactFile("ditto-litert-appearance", "appearance_extractor.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/appearance_extractor.tflite", 3_973_220L, "f51db5dd32ecf880db9110b5ad66966085214a0cdbb63cb97c1be6175095d7f5", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-litert-motion", "motion_extractor.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/motion_extractor.tflite", 112_879_928L, "327d9f4a1d037a10bba2420b8488ece8726f24eb384bad46158ce06313dc9cf9", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-litert-hubert", "hubert_streaming.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/hubert_streaming.tflite", 512_074_304L, "eff421fb743a23f5450c58a10c1b66aad9432b316f468cab908cc5dd857e3c46", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.CPU),
          ModelArtifactFile("ditto-litert-lmdm", "lmdm_step.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/lmdm_step.tflite", 192_888_848L, "9dfb570330e89937180e9a7a504177b425c0e9b88e1c09e10e5ce27ada9ecc55", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.GPU),
          ModelArtifactFile("ditto-litert-warp", "warp_network_2d_sliced.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/warp_network_2d_sliced_wi8.tflite", 55_422_624L, "f71a16d515f0388ffb823f7be283d9bdc568881f6bc21be1ddcdbfc2783f5a73", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.CPU),
          ModelArtifactFile("ditto-litert-decoder", "decoder_stitch.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/decoder_stitch.tflite", 221_686_096L, "0d6408f2ebdf7f1dcba3a0211e5c8cb945a29f45eae88ce29bca788e4f06a64d", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.GPU),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_MING_TTS_MT6991,
        displayName = "Ming-3.0-tts-0.5B (Dimensity MT6991 NeuroPilot AOT)",
        modality = ModelModality.AUDIO_TTS,
        repoId = "tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming",
        license = "MIT",
        preferredBackend = LlmBackend.NPU,
        runnableOnDevice = false,
        files = listOf(
          ModelArtifactFile("ming-mt6991-lm2", "lm2_wfp16_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/lm2_wfp16_MediaTek_MT6991.tflite", 1_434_751_524L, "5b6f395ba4225bd54c7177036ced9269bcfcdab4b2c395db4aeaa635017285cd", preferredBackend = LlmBackend.NPU, downloadByDefault = false),
          ModelArtifactFile("ming-mt6991-agg", "agg_r4b_wfp16_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/agg_r4b_wfp16_MediaTek_MT6991.tflite", 204_006_512L, "18ee93cd6fb197ea5bed1895174a48bd29246961395fa9f65b3d4920c85722f2", preferredBackend = LlmBackend.NPU, downloadByDefault = false),
          ModelArtifactFile("ming-mt6991-flow", "flow_r4b_s10_wfp16_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/flow_r4b_s10_wfp16_MediaTek_MT6991.tflite", 209_255_744L, "fc8aba386905f87b83bf7729b829e3d55c9afb246ac222fff4571befff7d5e87", preferredBackend = LlmBackend.NPU, downloadByDefault = false),
          ModelArtifactFile("ming-mt6991-dec", "dec_c16_wfp16_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/dec_c16_wfp16_MediaTek_MT6991.tflite", 723_890_588L, "ed3d074aa34740bec02b734614427d1a41bb8d685aa97266ce9e2026e302b72a", preferredBackend = LlmBackend.NPU, downloadByDefault = false),
          ModelArtifactFile("ming-mt6991-enc-ref", "enc_ref_wfp16_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/enc_ref_wfp16_MediaTek_MT6991.tflite", 863_311_012L, "d1a747e6178cf5b8807bbe3ccb5d839e75970816c991e8f2d0ec981319c5ab33", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.NPU, downloadByDefault = false),
          ModelArtifactFile("ming-mt6991-spk-wav44k", "spk_wav44k_fp32_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/spk_wav44k_fp32_MediaTek_MT6991.tflite", 17_094_992L, "5805f5a65bf95dfa41e34c748b14edf1e8425515b27a3a346bbe347329c44ce7", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.NPU, downloadByDefault = false),
        ),
      ),
      ModelBundleSpec(
        id = BUNDLE_DITTO_LITERT_MT6991,
        displayName = "Ditto TalkingHead LiteRT (Dimensity MT6991 NeuroPilot AOT)",
        modality = ModelModality.VIDEO_AVATAR,
        repoId = "tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert",
        license = "Apache-2.0",
        preferredBackend = LlmBackend.NPU,
        runnableOnDevice = false,
        files = listOf(
          ModelArtifactFile("ditto-mt6991-appearance", "appearance_extractor_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/appearance_extractor_MediaTek_MT6991.tflite", 2_173_788L, "54dd0efa3f84d69edecfc69b409d08f0d8c671ad2a1f089eea372697a78d1d6f", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.NPU, downloadByDefault = false),
          ModelArtifactFile("ditto-mt6991-motion", "motion_extractor_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/motion_extractor_MediaTek_MT6991.tflite", 57_986_080L, "9dd4d041528a17403f0c3a72e2604d3ac56b6f0f1a99c3c8e2209d739d4b67a1", stage = ModelLifecycleStage.ENROLLMENT, preferredBackend = LlmBackend.NPU, downloadByDefault = false),
          ModelArtifactFile("ditto-mt6991-lmdm", "lmdm_step_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/lmdm_step_MediaTek_MT6991.tflite", 178_468_408L, "d70b94ba070dfab2874467b9387d27d04a11988806d80f9e1f9f0fc25326e1cf", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.NPU, downloadByDefault = false),
          ModelArtifactFile("ditto-mt6991-decoder", "decoder_stitch_MediaTek_MT6991.tflite", "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/decoder_stitch_MediaTek_MT6991.tflite", 111_694_928L, "abfbfa63cd1a8d56dd5b908ccd49f5d41daaedeefa3450ddeb21f93a7efd3983", stage = ModelLifecycleStage.RUNTIME, preferredBackend = LlmBackend.NPU, downloadByDefault = false),
        ),
      ),
    )
  }
}
