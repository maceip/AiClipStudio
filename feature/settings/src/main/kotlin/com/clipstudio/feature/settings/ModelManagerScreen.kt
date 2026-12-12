package com.clipstudio.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioRadioOptionRow
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.ml.harness.DeviceSocFamily
import com.clipstudio.core.ml.harness.EffectivePackReadiness
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.ModelDownloadManager
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmModelSpec
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.ModelBundleSpec
import com.clipstudio.core.model.ModelDownloadState
import com.clipstudio.core.model.ModelModality
import com.clipstudio.core.model.PlayAiPackState
import com.clipstudio.core.model.PlayAiPackStatus
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StorageQuotaInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ModelManagerUiState(
  val models: List<LlmModelSpec> = emptyList(),
  val selectedBackend: LlmBackend = LlmBackend.GPU,
  val selectedVoiceBundleId: String = ModelHarnessRegistry.BUNDLE_MING_TTS,
  val engineState: LlmEngineState = LlmEngineState(),
  val storageQuota: StorageQuotaInfo = StorageQuotaInfo(0L, 0L),
  val downloadStages: Map<String, String> = emptyMap(),
  val bundleDownloadProgress: Map<String, Float> = emptyMap(),
  val modalityBundles: List<Pair<ModelBundleSpec, BundleDiskStatus>> = emptyList(),
  val playPacks: List<PlayAiPackState> = emptyList(),
  val effectivePacks: List<EffectivePackReadiness> = emptyList(),
  val message: String? = null,
)

@HiltViewModel
class ModelManagerViewModel @Inject constructor(
  private val modelRepository: ModelRepository,
  private val settingsRepository: SettingsRepository,
  private val downloadManager: ModelDownloadManager,
  private val llmEngine: LlmEngine,
  private val audioGenEngine: AudioGenEngine,
  private val harnessRegistry: ModelHarnessRegistry,
  private val playAiPackDeliveryManager: PlayAiPackDeliveryManager,
) : ViewModel() {

  private val messageFlow = MutableStateFlow<String?>(null)
  private val quotaFlow = MutableStateFlow(StorageQuotaInfo(0L, 0L))
  private val stageMapFlow = MutableStateFlow<Map<String, String>>(emptyMap())
  private val bundleProgressFlow = MutableStateFlow<Map<String, Float>>(emptyMap())
  private val bundlesFlow = MutableStateFlow<List<Pair<ModelBundleSpec, BundleDiskStatus>>>(emptyList())
  private val effectivePacksFlow = MutableStateFlow<List<EffectivePackReadiness>>(emptyList())
  private val activeSingleDownloadJobs = mutableMapOf<String, Job>()
  private val activeBundleDownloadJobs = mutableMapOf<String, Job>()
  private val deviceSocFamily: DeviceSocFamily = harnessRegistry.detectDeviceSocFamily()

  val uiState: StateFlow<ModelManagerUiState> = combine(
    modelRepository.observeModels(),
    settingsRepository.settings,
    llmEngine.state,
    quotaFlow,
    combine(
      stageMapFlow,
      bundleProgressFlow,
      messageFlow,
      bundlesFlow,
      combine(playAiPackDeliveryManager.packStates, effectivePacksFlow) { packs, eff ->
        packs.values.toList() to eff
      },
    ) { stages, bundleProgress, msg, bundles, packsPair ->
      listOf(stages, bundleProgress, msg, bundles, packsPair)
    },
  ) { models, settings, engineState, quota, meta ->
    @Suppress("UNCHECKED_CAST")
    val stages = meta[0] as Map<String, String>
    @Suppress("UNCHECKED_CAST")
    val bundleProgress = meta[1] as Map<String, Float>
    val message = meta[2] as String?
    @Suppress("UNCHECKED_CAST")
    val bundles = meta[3] as List<Pair<ModelBundleSpec, BundleDiskStatus>>
    @Suppress("UNCHECKED_CAST")
    val packsPair = meta[4] as Pair<List<PlayAiPackState>, List<EffectivePackReadiness>>
    val packs = packsPair.first
    val effective = packsPair.second
    val visibleModels = models.filter { spec ->
      val isTensorG6Only = spec.id == ModelHarnessRegistry.BUNDLE_GEMMA_4_E2B_G6 ||
        spec.fileName.contains("Tensor_G6", ignoreCase = true)
      val isMediaTekMt6991Only = spec.id == ModelHarnessRegistry.BUNDLE_GEMMA_4_E2B_MT6991 ||
        spec.fileName.contains("MediaTek_MT6991", ignoreCase = true)
      when {
        isTensorG6Only ->
          deviceSocFamily == DeviceSocFamily.TENSOR_G6 ||
            spec.status == LlmModelStatus.INSTALLED ||
            spec.status == LlmModelStatus.LOADED
        isMediaTekMt6991Only ->
          deviceSocFamily == DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991 ||
            spec.status == LlmModelStatus.INSTALLED ||
            spec.status == LlmModelStatus.LOADED
        else -> true
      }
    }
    ModelManagerUiState(
      models = visibleModels,
      selectedBackend = settings.preferredBackend,
      selectedVoiceBundleId = settings.selectedVoiceBundleId,
      engineState = engineState,
      storageQuota = quota,
      downloadStages = stages,
      bundleDownloadProgress = bundleProgress,
      modalityBundles = bundles,
      playPacks = packs,
      effectivePacks = effective,
      message = message ?: engineState.lastError,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = ModelManagerUiState(),
  )

  init {
    viewModelScope.launch {
      modelRepository.ensureSeeded()
      runCatching { downloadManager.syncInstalledSingleModelsFromDisk() }
      runCatching { downloadManager.enqueueRequiredDeviceModelsOnLaunch() }
      playAiPackDeliveryManager.refreshPackStates()
      refreshStorageQuota()
      refreshBundleStatuses()
    }
    viewModelScope.launch {
      playAiPackDeliveryManager.packStates.collect { states ->
        effectivePacksFlow.value = withContext(Dispatchers.IO) {
          states.values.map { harnessRegistry.inspectEffectivePackReadiness(it) }
        }
        refreshBundleStatuses()
        refreshStorageQuota()
      }
    }
    observeActiveBundleWork()
  }

  private fun observeActiveBundleWork() {
    harnessRegistry.bundles()
      .filter { it.modality != ModelModality.TEXT_LLM && it.runnableOnDevice }
      .forEach { spec ->
        if (spec.defaultFiles.none { it.url.startsWith("https://") }) return@forEach
        viewModelScope.launch {
          runCatching {
            downloadManager.observeBundleDownloadStates(spec).collect { states ->
              applyBundleDownloadStates(spec, states, emitCompletionBanner = false)
            }
          }
        }
      }
  }

  private fun applyBundleDownloadStates(
    spec: ModelBundleSpec,
    states: Map<String, ModelDownloadState>,
    emitCompletionBanner: Boolean,
  ) {
    if (states.isEmpty()) return
    val completedCount = states.values.count { it is ModelDownloadState.Completed }
    val active = states.values.filterIsInstance<ModelDownloadState.Progress>()
    val error = states.values.filterIsInstance<ModelDownloadState.Error>().firstOrNull()
    when {
      active.isNotEmpty() -> {
        val totalBytes = spec.defaultTotalBytes.coerceAtLeast(1L)
        val completedBytes = spec.defaultFiles
          .filter { states[it.id] is ModelDownloadState.Completed }
          .sumOf { it.sizeBytes }
        val activeBytes = active.sumOf { it.downloadedBytes }
        val frac = ((completedBytes + activeBytes).toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
        val pct = (frac * 100f).toInt()
        val label = if (pct > 0) {
          "Downloading $completedCount/${states.size} · $pct%"
        } else {
          "Downloading $completedCount/${states.size}…"
        }
        stageMapFlow.value = stageMapFlow.value + (spec.id to label)
        bundleProgressFlow.value = bundleProgressFlow.value + (spec.id to frac)
      }
      error != null -> {
        stageMapFlow.value = stageMapFlow.value - spec.id
        bundleProgressFlow.value = bundleProgressFlow.value - spec.id
        if (emitCompletionBanner) {
          messageFlow.value = error.message
        }
      }
      completedCount == states.size -> {
        stageMapFlow.value = stageMapFlow.value - spec.id
        bundleProgressFlow.value = bundleProgressFlow.value - spec.id
        if (emitCompletionBanner) {
          messageFlow.value = "Verified ${spec.displayName} ($completedCount files)"
        }
      }
      else -> {
        stageMapFlow.value = stageMapFlow.value - spec.id
        bundleProgressFlow.value = bundleProgressFlow.value - spec.id
      }
    }
    refreshBundleStatuses()
    refreshStorageQuota()
  }

  private fun refreshStorageQuota() {
    viewModelScope.launch {
      quotaFlow.value = withContext(Dispatchers.IO) { downloadManager.getStorageQuota() }
    }
  }

  fun refreshBundleStatuses() {
    viewModelScope.launch {
      bundlesFlow.value = withContext(Dispatchers.IO) {
        harnessRegistry.bundles()
          .filter { it.modality != ModelModality.TEXT_LLM && it.id != ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B }
          .map { spec -> spec to harnessRegistry.inspectBundleOnDisk(spec.id) }
          .filter { (spec, status) -> spec.runnableOnDevice || status.presentFiles > 0 }
      }
    }
  }

  fun syncPlayPacks() {
    viewModelScope.launch {
      messageFlow.value = "Checking Google Play Fast-Follow AI Packs & local model storage…"
      playAiPackDeliveryManager.syncAllPacks()
        .onSuccess { states ->
          val readyPlay = states.values.count { it.status == PlayAiPackStatus.COMPLETED }
          val readyLocal = states.values.count {
            harnessRegistry.inspectEffectivePackReadiness(it).effectiveReady
          }
          messageFlow.value = if (readyPlay == states.size) {
            "Play AI Packs synced: $readyPlay/${states.size} installed on device"
          } else {
            "$readyLocal/${states.size} model packs ready on device (Play Store packs: $readyPlay)"
          }
        }
        .onFailure { err ->
          messageFlow.value = PlayAiPackDeliveryManager.formatFriendlyPlayError(err)
        }
      refreshBundleStatuses()
      refreshStorageQuota()
    }
  }

  fun verifyDiskNow() {
    viewModelScope.launch {
      val (bundles, quota, effective) = withContext(Dispatchers.IO) {
        val inspectedBundles = harnessRegistry.bundles()
          .filter { it.modality != ModelModality.TEXT_LLM && it.id != ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B }
          .map { spec -> spec to harnessRegistry.inspectBundleOnDisk(spec.id) }
          .filter { (spec, status) -> spec.runnableOnDevice || status.presentFiles > 0 }
        val q = downloadManager.getStorageQuota()
        val eff = playAiPackDeliveryManager.packStates.value.values.map {
          harnessRegistry.inspectEffectivePackReadiness(it)
        }
        Triple(inspectedBundles, q, eff)
      }
      bundlesFlow.value = bundles
      quotaFlow.value = quota
      effectivePacksFlow.value = effective
      val readyBundles = bundles.count { it.second.ready }
      val readyPacks = effective.count { it.effectiveReady }
      messageFlow.value = "Verified disk storage: $readyBundles/${bundles.size} harnesses · $readyPacks/4 packs ready"
    }
  }

  fun launchPlayConfirmation(launcher: ActivityResultLauncher<IntentSenderRequest>) {
    if (!playAiPackDeliveryManager.launchConfirmationDialog(launcher)) {
      messageFlow.value = "No Play confirmation dialog pending."
    }
  }

  fun downloadAllCoreModels() {
    viewModelScope.launch {
      messageFlow.value =
        "Queueing direct HTTPS downloads for Qwen3-0.6B, Ming-3.0 TTS, and Ditto TalkingHead…"
      val qwen = uiState.value.models.firstOrNull { it.id == ModelHarnessRegistry.BUNDLE_QWEN3_0_6B }
      if (qwen != null && qwen.status != LlmModelStatus.INSTALLED && qwen.status != LlmModelStatus.LOADED) {
        startDownload(qwen)
      }
      harnessRegistry.findBundle(ModelHarnessRegistry.BUNDLE_MING_TTS)?.let { ming ->
        if (!harnessRegistry.inspectBundleOnDisk(ming.id).ready) {
          downloadBundle(ming)
        }
      }
      harnessRegistry.findBundle(ModelHarnessRegistry.BUNDLE_DITTO_LITERT)?.let { ditto ->
        if (!harnessRegistry.inspectBundleOnDisk(ditto.id).ready) {
          downloadBundle(ditto)
        }
      }
    }
  }

  fun downloadBundle(spec: ModelBundleSpec) {
    activeBundleDownloadJobs.remove(spec.id)?.cancel()
    activeBundleDownloadJobs[spec.id] = viewModelScope.launch {
      messageFlow.value = "Enqueuing ${spec.displayName} via LiteRT WorkManager downloader…"
      downloadManager.enqueueBundleDownload(spec).collect { states ->
        applyBundleDownloadStates(spec, states, emitCompletionBanner = true)
      }
    }
  }

  fun selectVoiceBundle(spec: ModelBundleSpec) {
    viewModelScope.launch {
      settingsRepository.setSelectedVoiceBundleId(spec.id)
      val mappedEngine = when (spec.id) {
        ModelHarnessRegistry.BUNDLE_MING_TTS -> SpeechEnginePreference.MING_3_0
        ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
        ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT,
        -> SpeechEnginePreference.QWEN3_TTS
        else -> null
      }
      if (mappedEngine != null) {
        settingsRepository.setSpeechEngine(mappedEngine)
      }
      messageFlow.value = "Loading ${spec.displayName}…"
      audioGenEngine.loadBundle(spec.id, uiState.value.selectedBackend)
        .onSuccess {
          messageFlow.value = "${spec.displayName} is now active"
        }
        .onFailure { err ->
          messageFlow.value = err.message ?: "Saved ${spec.displayName} as preferred voice model"
        }
    }
  }

  fun selectSystemVoice() {
    viewModelScope.launch {
      settingsRepository.setSpeechEngine(SpeechEnginePreference.SYSTEM_TTS)
      settingsRepository.setSelectedVoiceBundleId("system-tts")
      messageFlow.value = "System TTS is now active"
    }
  }

  fun selectBackend(backend: LlmBackend) {
    viewModelScope.launch {
      settingsRepository.setPreferredBackend(backend)
      messageFlow.value = "Preferred LiteRT-LM accelerator set to ${backend.label}"
    }
  }

  fun startDownload(spec: LlmModelSpec) {
    activeSingleDownloadJobs.remove(spec.id)?.cancel()
    activeSingleDownloadJobs[spec.id] = viewModelScope.launch {
      messageFlow.value = "Starting resumable WorkManager download for ${spec.displayName}…"
      downloadManager.enqueueResumableDownload(spec).collect { state ->
        when (state) {
          is ModelDownloadState.Progress -> {
            val resumeNote = if (state.resumedFromBytes > 0L) {
              " (resumed at ${state.resumedFromBytes / (1024L * 1024L)} MB)"
            } else {
              ""
            }
            stageMapFlow.value = stageMapFlow.value + (spec.id to "${state.stage}$resumeNote")
          }
          is ModelDownloadState.Completed -> {
            stageMapFlow.value = stageMapFlow.value - spec.id
            refreshStorageQuota()
            val shaPreview = state.sha256.take(12)
            messageFlow.value = "Verified ${spec.fileName} (SHA-256: $shaPreview…). Tap Load to initialize."
          }
          is ModelDownloadState.Error -> {
            stageMapFlow.value = stageMapFlow.value - spec.id
            refreshStorageQuota()
            messageFlow.value = state.message
          }
          is ModelDownloadState.Cancelled -> {
            stageMapFlow.value = stageMapFlow.value - spec.id
            refreshStorageQuota()
            messageFlow.value = "Download paused/cancelled (.part file retained for resume)"
          }
          ModelDownloadState.Idle -> Unit
        }
      }
    }
  }

  fun cancelDownload(modelId: String) {
    activeSingleDownloadJobs.remove(modelId)?.cancel()
    downloadManager.cancelDownload(modelId)
  }

  fun loadModel(spec: LlmModelSpec) {
    if (llmEngine.state.value.isLoading) return
    val path = spec.localPath ?: harnessRegistry.resolveSingleFileModel(spec.fileName)?.absolutePath ?: return
    val effectiveBackend = if (
      spec.id == ModelHarnessRegistry.BUNDLE_GEMMA_4_E2B_G6 ||
      spec.id == ModelHarnessRegistry.BUNDLE_GEMMA_4_E2B_MT6991 ||
      spec.fileName.contains("Tensor_G6", ignoreCase = true) ||
      spec.fileName.contains("MediaTek_MT6991", ignoreCase = true)
    ) {
      LlmBackend.NPU
    } else {
      uiState.value.selectedBackend
    }
    viewModelScope.launch {
      modelRepository.selectModel(spec.id)
      messageFlow.value = "Initializing ${spec.displayName} on ${effectiveBackend.label}…"
      llmEngine.loadModel(
        modelId = spec.id,
        displayName = spec.displayName,
        modelPath = path,
        backend = effectiveBackend,
      ).onSuccess {
        modelRepository.updateModelDownload(
          modelId = spec.id,
          status = LlmModelStatus.LOADED,
          downloadedBytes = spec.sizeBytes,
          localPath = path,
          verifiedSha256 = spec.verifiedSha256,
        )
        messageFlow.value = "LiteRT-LM ready on ${llmEngine.state.value.backend.label}"
      }.onFailure { err ->
        messageFlow.value = err.message ?: "Failed to load model"
      }
    }
  }

  fun unloadEngine() {
    viewModelScope.launch {
      llmEngine.unload()
      messageFlow.value = "Model unloaded from accelerator memory"
    }
  }

  fun deleteModel(spec: LlmModelSpec) {
    viewModelScope.launch {
      if (uiState.value.engineState.activeModelId == spec.id) {
        llmEngine.unload()
      }
      downloadManager.deleteModelFile(spec)
      refreshStorageQuota()
      messageFlow.value = "Removed ${spec.fileName} from device storage"
    }
  }

  fun importLocalWeights(uri: Uri) {
    viewModelScope.launch {
      messageFlow.value = "Importing & computing SHA-256 for local model weights…"
      downloadManager.importLocalModel(uri)
        .onSuccess { (file, sha256) ->
          val spec = LlmModelSpec(
            id = "custom_${file.nameWithoutExtension}",
            displayName = "Imported (${file.name})",
            repoId = "local/device",
            fileName = file.name,
            sizeBytes = file.length().coerceAtLeast(1L),
            contextLength = 4096,
            quantization = "Local .litertlm",
            supportedBackends = listOf(LlmBackend.GPU, LlmBackend.NPU, LlmBackend.CPU),
            downloadUrl = "",
            localPath = file.absolutePath,
            verifiedSha256 = sha256,
            status = LlmModelStatus.INSTALLED,
            downloadedBytes = file.length(),
            isSelected = true,
          )
          modelRepository.upsertCustomModel(spec)
          refreshStorageQuota()
          messageFlow.value = "Imported ${file.name} (${file.length() / (1024 * 1024)} MB · SHA-256 ${sha256.take(10)}…)"
        }
        .onFailure { err ->
          messageFlow.value = err.message ?: "Unable to import selected file"
        }
    }
  }
}

@Composable
fun ModelManagerScreen(
  onBack: (() -> Unit)? = null,
  viewModel: ModelManagerViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  val openDocLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.importLocalWeights(uri)
  }

  ModelManagerScreenContent(
    uiState = uiState,
    onBack = onBack,
    onScriptModelClick = { spec ->
      when (spec.status) {
        LlmModelStatus.INSTALLED, LlmModelStatus.LOADED -> viewModel.loadModel(spec)
        LlmModelStatus.DOWNLOADING, LlmModelStatus.VERIFYING -> Unit
        else -> viewModel.startDownload(spec)
      }
    },
    onScriptModelTrailingClick = { spec ->
      when (spec.status) {
        LlmModelStatus.DOWNLOADING, LlmModelStatus.VERIFYING -> viewModel.cancelDownload(spec.id)
        else -> viewModel.startDownload(spec)
      }
    },
    onVoiceBundleClick = { spec, status, canDownload ->
      if (status.ready) {
        viewModel.selectVoiceBundle(spec)
      } else if (canDownload) {
        viewModel.downloadBundle(spec)
      }
    },
    onDownloadBundle = viewModel::downloadBundle,
    onSelectSystemVoice = viewModel::selectSystemVoice,
    onImportFile = { openDocLauncher.launch(arrayOf("*/*")) },
  )
}

@Composable
fun ModelManagerScreenContent(
  uiState: ModelManagerUiState,
  onBack: (() -> Unit)? = null,
  onScriptModelClick: (LlmModelSpec) -> Unit = {},
  onScriptModelTrailingClick: (LlmModelSpec) -> Unit = {},
  onVoiceBundleClick: (ModelBundleSpec, BundleDiskStatus, Boolean) -> Unit = { _, _, _ -> },
  onDownloadBundle: (ModelBundleSpec) -> Unit = {},
  onSelectSystemVoice: () -> Unit = {},
  onImportFile: () -> Unit = {},
  cleanFriendlyLabels: Boolean = false,
) {

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
        bottom = 96.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.md),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        ) {
          if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
              Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to settings")
            }
          }
          Column(modifier = Modifier.weight(1f)) {
            Text("AI Models", style = MaterialTheme.typography.headlineMedium)
            Text(
              text = "Switch active on-device Script, Voice & Avatar models",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      uiState.message?.let { msg ->
        val isErrorMsg = msg.contains("error", ignoreCase = true) ||
          msg.contains("fail", ignoreCase = true) ||
          msg.contains("insufficient", ignoreCase = true) ||
          msg.contains("corrupt", ignoreCase = true)
        item {
          Text(
            text = msg,
            style = MaterialTheme.typography.bodySmall,
            color = if (isErrorMsg) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
          )
        }
      }

      // 1. Script Model switcher
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            Text("Script Model", style = MaterialTheme.typography.titleMedium)
            uiState.models.forEach { spec ->
              val isLoaded = uiState.engineState.activeModelId == spec.id && uiState.engineState.isReady
              val isSelected = isLoaded ||
                uiState.engineState.activeModelId == spec.id ||
                (uiState.engineState.activeModelId == null && spec.isSelected)
              val stageLabel = uiState.downloadStages[spec.id]
              val friendlyTitle = if (cleanFriendlyLabels) {
                spec.displayName.substringBefore(" (")
              } else {
                spec.displayName
              }
              val subtitle = when {
                isLoaded && cleanFriendlyLabels -> "Fast & light · Active"
                isLoaded -> "Active · ${spec.sizeMb} MB"
                (spec.status == LlmModelStatus.INSTALLED || spec.status == LlmModelStatus.LOADED) && cleanFriendlyLabels ->
                  "Higher quality · Ready"
                spec.status == LlmModelStatus.INSTALLED || spec.status == LlmModelStatus.LOADED ->
                  "Downloaded · ${spec.sizeMb} MB"
                spec.status == LlmModelStatus.DOWNLOADING || spec.status == LlmModelStatus.VERIFYING ->
                  stageLabel ?: "Downloading ${(spec.downloadProgress * 100).toInt()}%"
                spec.status == LlmModelStatus.ERROR -> "Auto-download failed"
                else -> "Optional · ${spec.sizeMb} MB"
              }
              val trailingText = when (spec.status) {
                LlmModelStatus.DOWNLOADING, LlmModelStatus.VERIFYING -> "Cancel"
                LlmModelStatus.ERROR -> "Retry"
                LlmModelStatus.NOT_DOWNLOADED -> "Get"
                else -> null
              }
              val rowTag = if (spec.status == LlmModelStatus.INSTALLED || spec.status == LlmModelStatus.LOADED) {
                "load_model_${spec.id}"
              } else {
                "download_model_${spec.id}"
              }
              StudioRadioOptionRow(
                title = friendlyTitle,
                subtitle = subtitle,
                selected = isSelected,
                onClick = { onScriptModelClick(spec) },
                trailingActionText = trailingText,
                trailingActionColor = if (spec.status == LlmModelStatus.ERROR) StudioDanger else MaterialTheme.colorScheme.primary,
                onTrailingActionClick = { onScriptModelTrailingClick(spec) },
                modifier = Modifier.testTag(rowTag),
              )
              if (spec.status == LlmModelStatus.DOWNLOADING || spec.status == LlmModelStatus.VERIFYING) {
                ExpressiveWavyProgressBar(
                  progress = if (spec.status == LlmModelStatus.VERIFYING) null else spec.downloadProgress,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }
        }
      }

      // 2. Voice Model switcher
      val voiceBundles = uiState.modalityBundles.filter { (spec, _) -> spec.modality == ModelModality.AUDIO_TTS }
      if (voiceBundles.isNotEmpty()) {
        item {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Text("Voice Model", style = MaterialTheme.typography.titleMedium)
              if (cleanFriendlyLabels) {
                StudioRadioOptionRow(
                  title = "System TTS",
                  subtitle = "Instant built-in Android speech · Zero download",
                  selected = uiState.selectedVoiceBundleId == "system-tts",
                  onClick = onSelectSystemVoice,
                  modifier = Modifier.testTag("voice_model_option_system_tts"),
                )
              }
              voiceBundles.forEach { (spec, status) ->
                val stageLabel = uiState.downloadStages[spec.id]
                val progressFrac = uiState.bundleDownloadProgress[spec.id]
                val isDownloading = progressFrac != null
                val canDownload = !status.ready && !isDownloading && spec.files.any { it.url.startsWith("https://") }
                StudioRadioOptionRow(
                  title = if (cleanFriendlyLabels) spec.displayName.substringBefore(" (") else spec.displayName,
                  subtitle = when {
                    stageLabel != null -> stageLabel
                    status.ready && cleanFriendlyLabels ->
                      if (spec.id == ModelHarnessRegistry.BUNDLE_MING_TTS) "Natural cloned voice · Ready"
                      else "Built-in studio voice · Ready"
                    status.ready -> "Downloaded · ${status.presentFiles}/${status.totalFiles} files"
                    else -> "Not yet downloaded"
                  },
                  selected = uiState.selectedVoiceBundleId == spec.id,
                  onClick = { onVoiceBundleClick(spec, status, canDownload) },
                  trailingActionText = if (canDownload) {
                    if (status.presentFiles > 0) "Retry" else "Get"
                  } else {
                    null
                  },
                  onTrailingActionClick = if (canDownload) ({ onDownloadBundle(spec) }) else null,
                  modifier = Modifier.testTag("voice_model_option_${spec.id}"),
                )
                if (progressFrac != null) {
                  ExpressiveWavyProgressBar(
                    progress = if (progressFrac > 0f) progressFrac else null,
                    modifier = Modifier.fillMaxWidth(),
                  )
                }
              }
            }
          }
        }
      }

      // 3. Avatar Model switcher
      val avatarBundles = uiState.modalityBundles.filter { (spec, _) -> spec.modality == ModelModality.VIDEO_AVATAR }
      if (avatarBundles.isNotEmpty()) {
        item {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Text("Avatar Model", style = MaterialTheme.typography.titleMedium)
              avatarBundles.forEach { (spec, status) ->
                val stageLabel = uiState.downloadStages[spec.id]
                val progressFrac = uiState.bundleDownloadProgress[spec.id]
                val isDownloading = progressFrac != null
                val canDownload = !status.ready && !isDownloading && spec.files.any { it.url.startsWith("https://") }
                StudioRadioOptionRow(
                  title = if (cleanFriendlyLabels) spec.displayName.substringBefore(" (") else spec.displayName,
                  subtitle = when {
                    stageLabel != null -> stageLabel
                    status.ready && cleanFriendlyLabels -> "25 fps talking-head · Ready"
                    status.ready -> "Downloaded · ${status.presentFiles}/${status.totalFiles} subgraphs"
                    else -> "Waiting for launch sync (${status.presentFiles}/${status.totalFiles})"
                  },
                  selected = status.ready,
                  onClick = {
                    if (canDownload) onDownloadBundle(spec)
                  },
                  trailingActionText = if (canDownload) {
                    if (status.presentFiles > 0) "Retry" else "Get"
                  } else {
                    null
                  },
                  onTrailingActionClick = if (canDownload) ({ onDownloadBundle(spec) }) else null,
                )
                if (progressFrac != null) {
                  ExpressiveWavyProgressBar(
                    progress = if (progressFrac > 0f) progressFrac else null,
                    modifier = Modifier.fillMaxWidth(),
                  )
                }
              }
            }
          }
        }
      }

      // Quiet footer: device storage + optional local file import
      item {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = if (cleanFriendlyLabels) {
              val usedGb = java.lang.String.format(java.util.Locale.US, "%.1f", uiState.storageQuota.modelsUsedMb / 1024.0)
              val freeGb = java.lang.String.format(java.util.Locale.US, "%.1f", uiState.storageQuota.availableMb / 1024.0)
              "$usedGb GB used · $freeGb GB free"
            } else {
              "${uiState.storageQuota.availableMb} MB free · ${uiState.storageQuota.modelsUsedMb} MB used"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(
            modifier = Modifier
              .clickable { onImportFile() }
              .padding(vertical = 6.dp, horizontal = 4.dp)
              .testTag("import_litertlm_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.FolderOpen,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "Import file",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }
  }
}
