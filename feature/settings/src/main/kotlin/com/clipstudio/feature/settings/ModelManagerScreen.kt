package com.clipstudio.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioRow
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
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
import com.clipstudio.core.model.OperationAction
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Everything the AI Models surface renders.
 *
 * The legacy fields are the models, the bundles and the storage the app already showed. The
 * [choice] is the rule model of entry 084: the stored selection, the model that is really
 * running and the retry that is only offered after a failed automatic download.
 */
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
  /** The rule model of entry 084. */
  val choice: ModelChoiceSession = ModelChoiceSession(),
  /** True when the person saved a voice the engines can speak with. */
  val savedVoiceAvailable: Boolean = false,
  /** The named return of the detour. */
  val returnLabel: String? = null,
)

/** Every decision the AI Models surface can offer. */
sealed interface ModelChoiceIntent {
  /** Loads a script model. */
  data class SelectScriptModel(val spec: LlmModelSpec) : ModelChoiceIntent
  /** Downloads or cancels a script model. */
  data class DownloadScriptModel(val spec: LlmModelSpec) : ModelChoiceIntent
  /** Chooses a voice model. The runtime has to acknowledge it. */
  data class SelectVoiceOption(val optionId: String) : ModelChoiceIntent
  /** Downloads a voice bundle. */
  data class DownloadBundle(val spec: ModelBundleSpec) : ModelChoiceIntent
  /** Chooses the built-in voice of the phone. */
  data object SelectSystemVoice : ModelChoiceIntent
  /** Imports a model file from the device. */
  data object ImportModel : ModelChoiceIntent
  /** The automatic download failed. Only then is a retry offered. */
  data class RetryAutoDownload(val optionId: String) : ModelChoiceIntent
  /** The saved voice is missing for the selected engine. */
  data object VoiceMissing : ModelChoiceIntent
  /** Opens the return-flow demo. */
  data object OpenReturnFlowDemo : ModelChoiceIntent
  data object Return : ModelChoiceIntent
  data class Operation(val action: OperationAction) : ModelChoiceIntent
}

/**
 * The AI Models surface, entry 084.
 *
 * Only the models that are on the device can be chosen. A model that is not there yet is an
 * optional download, and a failed automatic download offers a quiet retry. The model that is
 * really running keeps running until the runtime acknowledges a new one.
 */
@Composable
fun ModelManagerScreenContent(
  uiState: ModelManagerUiState,
  onIntent: (ModelChoiceIntent) -> Unit = {},
  onBack: (() -> Unit)? = null,
  onScriptModelClick: (LlmModelSpec) -> Unit = {},
  onScriptModelTrailingClick: (LlmModelSpec) -> Unit = {},
  onVoiceBundleClick: (ModelBundleSpec, BundleDiskStatus, Boolean) -> Unit = { _, _, _ -> },
  onDownloadBundle: (ModelBundleSpec) -> Unit = {},
  onSelectSystemVoice: () -> Unit = {},
  onImportFile: () -> Unit = {},
  cleanFriendlyLabels: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.choice
  // The options come from the rule model. A caller that only knows the bundles still sees them.
  val options = if (session.options.isNotEmpty()) session.options else voiceOptionsOf(uiState.modalityBundles)

  // The legacy callbacks and the intents are the same decisions, so both are answered.
  val emit: (ModelChoiceIntent) -> Unit = { intent ->
    onIntent(intent)
    when (intent) {
      is ModelChoiceIntent.SelectScriptModel -> onScriptModelClick(intent.spec)
      is ModelChoiceIntent.DownloadScriptModel -> onScriptModelTrailingClick(intent.spec)
      is ModelChoiceIntent.DownloadBundle -> onDownloadBundle(intent.spec)
      is ModelChoiceIntent.SelectVoiceOption -> {
        if (intent.optionId == SpeechChoice.SYSTEM_TTS_BUNDLE_ID) {
          onSelectSystemVoice()
        } else {
          val pair = uiState.modalityBundles.firstOrNull { it.first.id == intent.optionId }
          if (pair != null) {
            val canDownload = !pair.second.ready &&
              pair.first.files.any { it.url.startsWith("https://") }
            onVoiceBundleClick(pair.first, pair.second, canDownload)
          }
        }
      }
      ModelChoiceIntent.SelectSystemVoice -> onSelectSystemVoice()
      ModelChoiceIntent.ImportModel -> onImportFile()
      else -> Unit
    }
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .testTag("model_manager_screen"),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s12),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
    ) {
      Text(
        text = "AI Models",
        style = StudioType.title,
        color = colors.ink,
        modifier = Modifier.testTag("model_manager_title"),
      )
      uiState.returnLabel?.let { label ->
        StudioReturnAction(
          returnLabel = label,
          onReturn = { emit(ModelChoiceIntent.Return) },
          testTag = "model_manager_return",
        )
      }
    }

    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f)
        .testTag("model_manager_list"),
      contentPadding = PaddingValues(
        start = StudioSize.gutter,
        end = StudioSize.gutter,
        top = StudioSpace.s8,
        bottom = StudioSpace.s48,
      ),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
    ) {
      // ---- the script models ------------------------------------------------------------------
      if (uiState.models.isNotEmpty()) {
        item {
          Text(
            text = "Script model",
            style = StudioType.body,
            color = colors.ink,
            modifier = Modifier.testTag("model_manager_script_title"),
          )
        }
        items(uiState.models.size) { index ->
          val spec = uiState.models[index]
          val isActive = uiState.engineState.activeModelId == spec.id && uiState.engineState.isReady
          val isSelected = isActive ||
            (uiState.engineState.activeModelId == null && spec.isSelected)
          val stage = uiState.downloadStages[spec.id]
          val subtitle = when {
            isActive -> "Active"
            spec.status == LlmModelStatus.INSTALLED || spec.status == LlmModelStatus.LOADED ->
              "Downloaded · " + spec.sizeMb + " MB"
            spec.status == LlmModelStatus.DOWNLOADING || spec.status == LlmModelStatus.VERIFYING ->
              stage ?: "Downloading " + (spec.downloadProgress * 100).toInt() + "%"
            spec.status == LlmModelStatus.ERROR -> "The automatic download failed"
            else -> "Optional · " + spec.sizeMb + " MB"
          }
          val trailing = when (spec.status) {
            LlmModelStatus.DOWNLOADING, LlmModelStatus.VERIFYING -> "Cancel"
            LlmModelStatus.ERROR -> "Retry"
            LlmModelStatus.NOT_DOWNLOADED -> "Get"
            else -> null
          }
          ModelRow(
            title = spec.displayName,
            subtitle = subtitle,
            selected = isSelected,
            trailingLabel = trailing,
            onClick = { emit(ModelChoiceIntent.SelectScriptModel(spec)) },
            onTrailingClick = { emit(ModelChoiceIntent.DownloadScriptModel(spec)) },
            testTag = "script_model_" + spec.id,
          )
        }
      }

      item { StudioDivider() }

      // ---- the voice models -------------------------------------------------------------------
      item {
        Text(
          text = "Voice model",
          style = StudioType.body,
          color = colors.ink,
          modifier = Modifier.testTag("model_manager_voice_title"),
        )
      }

      items(options.size) { index ->
        val option = options[index]
        val active = session.activeOptionId == option.id
        val stored = session.storedOptionId == option.id
        val subtitle = when {
          option.showsRetry -> option.failureReason ?: "The automatic download failed"
          active -> option.voiceDescription + " · Active"
          stored -> option.voiceDescription + " · Waiting for the runtime"
          option.usable -> option.voiceDescription + " · Ready"
          else -> option.voiceDescription + " · Not on this device yet"
        }
        val trailing = when {
          option.showsRetry -> "Retry"
          !option.usable && !option.required -> "Get"
          else -> null
        }
        ModelRow(
          title = option.displayName,
          subtitle = subtitle,
          selected = active,
          trailingLabel = trailing,
          onClick = {
            when {
              option.showsRetry -> emit(ModelChoiceIntent.RetryAutoDownload(option.id))
              option.usable -> emit(ModelChoiceIntent.SelectVoiceOption(option.id))
              else -> Unit
            }
          },
          onTrailingClick = {
            if (option.showsRetry) {
              emit(ModelChoiceIntent.RetryAutoDownload(option.id))
            }
          },
          testTag = "voice_model_option_" + option.id,
        )
      }

      // The quiet retry of a failed automatic download. It is only here when one failed.
      if (options.any { it.showsRetry }) {
        item {
          Text(
            text = "A required model did not download. You can try again.",
            style = StudioType.helper,
            color = colors.muted,
            modifier = Modifier.testTag("model_manager_retry_note"),
          )
        }
      }

      // The saved voice is missing for the chosen engine.
      if (session.voiceMissing) {
        item {
          StudioTextAction(
            label = "Voice missing",
            onClick = { emit(ModelChoiceIntent.VoiceMissing) },
            testTag = "model_manager_voice_missing",
          )
        }
      }

      item { StudioDivider() }

      // ---- the avatar models ------------------------------------------------------------------
      val avatarBundles = uiState.modalityBundles.filter { (spec, _) -> spec.modality == ModelModality.VIDEO_AVATAR }
      if (avatarBundles.isNotEmpty()) {
        item {
          Text(
            text = "Avatar model",
            style = StudioType.body,
            color = colors.ink,
            modifier = Modifier.testTag("model_manager_avatar_title"),
          )
        }
        items(avatarBundles.size) { index ->
          val (spec, status) = avatarBundles[index]
          val progress = uiState.bundleDownloadProgress[spec.id]
          val isDownloading = progress != null
          val canDownload = !status.ready && !isDownloading &&
            spec.files.any { it.url.startsWith("https://") }
          ModelRow(
            title = spec.displayName,
            subtitle = when {
              progress != null -> "Downloading " + (progress * 100).toInt() + "%"
              status.ready -> "Downloaded · " + status.presentFiles + "/" + status.totalFiles + " files"
              else -> "Not on this device yet"
            },
            selected = status.ready,
            trailingLabel = if (canDownload) "Get" else null,
            onClick = { if (canDownload) emit(ModelChoiceIntent.DownloadBundle(spec)) },
            onTrailingClick = { if (canDownload) emit(ModelChoiceIntent.DownloadBundle(spec)) },
            testTag = "avatar_model_option_" + spec.id,
          )
        }
      }

      item { StudioDivider() }

      // ---- the storage and the import ---------------------------------------------------------
      item {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("model_manager_storage"),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "" + uiState.storageQuota.availableMb + " MB free · " +
              uiState.storageQuota.modelsUsedMb + " MB used",
            style = StudioType.helper,
            color = colors.muted,
          )
          StudioTextAction(
            label = "Import model",
            onClick = { emit(ModelChoiceIntent.ImportModel) },
            testTag = "import_litertlm_button",
          )
        }
      }

      // ---- the message and the operation -----------------------------------------------------
      if (uiState.message != null) {
        item {
          Text(
            text = uiState.message,
            style = StudioType.helper,
            color = colors.muted,
            modifier = Modifier.testTag("model_manager_message"),
          )
        }
      }
      session.operation?.let { record ->
        item {
          StudioOperationPresenter(
            record = record,
            onAction = { action -> emit(ModelChoiceIntent.Operation(action)) },
            placement = OperationPlacement.BELOW_ACTION,
            testTag = "model_manager_operation",
          )
        }
      }

      item {
        StudioTextAction(
          label = "Try the return-flow demo",
          onClick = { emit(ModelChoiceIntent.OpenReturnFlowDemo) },
          testTag = "model_manager_return_demo",
        )
      }
    }
  }
}

/**
 * One model row.
 *
 * The state is carried by the colour of the name and by plain text. There is no ring, no chip
 * and no badge.
 */
@Composable
private fun ModelRow(
  title: String,
  subtitle: String,
  selected: Boolean,
  trailingLabel: String?,
  onClick: () -> Unit,
  onTrailingClick: () -> Unit,
  testTag: String,
) {
  val colors = studioColors()
  StudioRow(modifier = Modifier.testTag(testTag + "_row")) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .testTag(testTag),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = title,
          style = StudioType.body,
          color = if (selected) colors.accent else colors.ink,
        )
        Text(
          text = subtitle,
          style = StudioType.helper,
          color = colors.muted,
        )
      }
      if (!trailingLabel.isNullOrBlank()) {
        Text(
          text = trailingLabel,
          style = StudioType.action,
          color = colors.accent,
          modifier = Modifier
            .clickable(onClick = onTrailingClick)
            .padding(horizontal = StudioSpace.s8, vertical = StudioSpace.s8),
        )
      }
    }
  }
}

/**
 * The voice options of the surface.
 *
 * The phone's own voice is always an option. Every on-device voice bundle is an option too, and
 * an option that is not on the device yet is an optional download rather than a choice.
 */
fun voiceOptionsOf(
  bundles: List<Pair<ModelBundleSpec, BundleDiskStatus>>,
): List<VoiceModelOption> {
  val voiceBundles = bundles.filter { (spec, _) -> spec.modality == ModelModality.AUDIO_TTS }
  val onDevice = voiceBundles.map { (spec, status) ->
    VoiceModelOption(
      id = spec.id,
      displayName = voiceDisplayName(spec.id, spec.displayName),
      voiceSource = if (spec.id == ModelHarnessRegistry.BUNDLE_MING_TTS) {
        VoiceSource.SAVED_VOICE
      } else {
        VoiceSource.BUILT_IN
      },
      usable = status.ready,
      required = spec.files.any { it.url.startsWith("https://") },
      autoDownload = if (status.ready) AutoDownloadState.DONE else AutoDownloadState.NOT_STARTED,
    )
  }
  return onDevice + VoiceModelOption(
    id = SpeechChoice.SYSTEM_TTS_BUNDLE_ID,
    displayName = "System TTS",
    voiceSource = VoiceSource.BUILT_IN,
    usable = true,
    required = false,
    autoDownload = AutoDownloadState.DONE,
  )
}

/** The short names the style guide uses for the voice models. */
private fun voiceDisplayName(bundleId: String, fallback: String): String = when (bundleId) {
  ModelHarnessRegistry.BUNDLE_MING_TTS -> "Ming 3.0"
  ModelHarnessRegistry.BUNDLE_MING_TTS_MT6991 -> "Ming 3.0"
  ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B -> "Qwen3 TTS"
  ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT -> "Qwen3 TTS 1.7B"
  else -> fallback.substringBefore(" (")
}

/**
 * The AI Models host.
 *
 * The surface is a pure function of the state the view model holds. Leaving the surface, the
 * voice repair and the return-flow demo are the host's decisions, so they are handed back to
 * the caller.
 */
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

  /** The rule model of entry 084. */
  private val choiceSession = MutableStateFlow(ModelChoiceSession())

  /** True when the person saved a voice the engines can speak with. */
  private val savedVoiceAvailableFlow = MutableStateFlow(false)

  private val baseState = combine(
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
  }

  val uiState: StateFlow<ModelManagerUiState> = combine(
    baseState,
    choiceSession,
    audioGenEngine.state,
    savedVoiceAvailableFlow,
  ) { base, choice, audioState, savedVoice ->
    val options = voiceOptionsOf(base.modalityBundles)
    val stored = base.selectedVoiceBundleId
    base.copy(
      savedVoiceAvailable = savedVoice,
      choice = choice.copy(
        options = options,
        savedChoice = SpeechChoice.ofBundle(base.selectedVoiceBundleId)
          ?: SpeechChoice.of(SpeechEnginePreference.MING_3_0),
        storedOptionId = stored,
        activeOptionId = audioState.activeBundleId ?: choice.activeOptionId,
        voiceMissing = savedVoice.not() &&
          options.any { it.id == stored && it.voiceSource == VoiceSource.SAVED_VOICE },
      ),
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

  /** The bundle of a voice option, when the registry knows it. */
  fun harnessBundle(bundleId: String): ModelBundleSpec? = harnessRegistry.findBundle(bundleId)

  /** The host tells the view model whether a saved voice exists. */
  fun setSavedVoiceAvailable(available: Boolean) {
    savedVoiceAvailableFlow.value = available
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
        val completedBytes = active.sumOf { it.downloadedBytes }
        val frac = ((completedBytes).toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
        val pct = (frac * 100f).toInt()
        val label = if (pct > 0) {
          "Downloading " + completedCount + "/" + states.size + " · " + pct + "%"
        } else {
          "Downloading " + completedCount + "/" + states.size + "…"
        }
        stageMapFlow.value = stageMapFlow.value + (spec.id to label)
        bundleProgressFlow.value = bundleProgressFlow.value + (spec.id to frac)
      }
      error != null -> {
        stageMapFlow.value = stageMapFlow.value - spec.id
        bundleProgressFlow.value = bundleProgressFlow.value - spec.id
        // A failed automatic download is the only place a quiet retry is offered.
        choiceSession.update { it.autoDownloadFailed(spec.id, error.message) }
        if (emitCompletionBanner) {
          messageFlow.value = error.message
        }
      }
      completedCount == states.size -> {
        stageMapFlow.value = stageMapFlow.value - spec.id
        bundleProgressFlow.value = bundleProgressFlow.value - spec.id
        choiceSession.update { it.autoDownloadFinished(spec.id, usable = true) }
        if (emitCompletionBanner) {
          messageFlow.value = "Verified " + spec.displayName + " (" + completedCount + " files)"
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
            "Play AI Packs synced: " + readyPlay + "/" + states.size + " installed on device"
          } else {
            "" + readyLocal + "/" + states.size + " model packs ready on device (Play Store packs: " + readyPlay + ")"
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
      messageFlow.value = "Verified disk storage: " + readyBundles + "/" + bundles.size +
        " harnesses · " + readyPacks + "/" + effective.size + " packs ready"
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
      messageFlow.value = "Enqueuing " + spec.displayName + " via LiteRT WorkManager downloader…"
      downloadManager.enqueueBundleDownload(spec).collect { states ->
        applyBundleDownloadStates(spec, states, emitCompletionBanner = true)
      }
    }
  }

  /** The retry of a bundle whose automatic download failed. */
  fun retryBundleDownload(bundleId: String) {
    val spec = harnessRegistry.findBundle(bundleId) ?: return
    choiceSession.update { it.retryAutoDownload(bundleId) }
    downloadBundle(spec)
  }

  /**
   * Chooses a voice model.
   *
   * The selection is stored right away and the runtime is asked to load it. The model that is
   * really running stays the one that works until the runtime acknowledges the new one.
   */
  fun selectVoiceBundle(spec: ModelBundleSpec) {
    choiceSession.update { it.select(spec.id) }
    viewModelScope.launch {
      settingsRepository.setSelectedVoiceBundleId(spec.id)
      val mappedEngine = engineForBundle(spec.id)
      if (mappedEngine != null) {
        settingsRepository.setSpeechEngine(mappedEngine)
      }
      messageFlow.value = "Loading " + spec.displayName + "…"
      audioGenEngine.loadBundle(spec.id, uiState.value.selectedBackend)
        .onSuccess {
          choiceSession.update { it.activationSucceeded(spec.id) }
          messageFlow.value = spec.displayName + " is now active"
        }
        .onFailure { err ->
          choiceSession.update {
            it.activationFailed(spec.id, err.message ?: "The model could not be activated.")
          }
          messageFlow.value = err.message ?: "Saved " + spec.displayName + " as preferred voice model"
        }
    }
  }

  /** Chooses the phone's own voice. It is the same shared choice. */
  fun selectSystemVoice() {
    choiceSession.update { it.select(SpeechChoice.SYSTEM_TTS_BUNDLE_ID) }
    viewModelScope.launch {
      settingsRepository.setSpeechEngine(SpeechEnginePreference.SYSTEM_TTS)
      settingsRepository.setSelectedVoiceBundleId(SpeechChoice.SYSTEM_TTS_BUNDLE_ID)
      choiceSession.update { it.activationSucceeded(SpeechChoice.SYSTEM_TTS_BUNDLE_ID) }
      messageFlow.value = "System TTS is now active"
    }
  }

  /** The engine a voice bundle belongs to. */
  private fun engineForBundle(bundleId: String): SpeechEnginePreference? = when (bundleId) {
    ModelHarnessRegistry.BUNDLE_MING_TTS -> SpeechEnginePreference.MING_3_0
    ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
    ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT,
    -> SpeechEnginePreference.QWEN3_TTS
    else -> null
  }

  fun selectBackend(backend: LlmBackend) {
    viewModelScope.launch {
      settingsRepository.setPreferredBackend(backend)
      messageFlow.value = "Preferred LiteRT-LM accelerator set to " + backend.label
    }
  }

  fun startDownload(spec: LlmModelSpec) {
    activeSingleDownloadJobs.remove(spec.id)?.cancel()
    activeSingleDownloadJobs[spec.id] = viewModelScope.launch {
      messageFlow.value = "Starting resumable WorkManager download for " + spec.displayName + "…"
      downloadManager.enqueueResumableDownload(spec).collect { state ->
        when (state) {
          is ModelDownloadState.Progress -> {
            val resumeNote = if (state.resumedFromBytes > 0L) {
              " (resumed at " + state.resumedFromBytes / (1024L * 1024L) + " MB)"
            } else {
              ""
            }
            stageMapFlow.value = stageMapFlow.value +
              (spec.id to (state.stage + resumeNote))
          }
          is ModelDownloadState.Completed -> {
            stageMapFlow.value = stageMapFlow.value - spec.id
            refreshStorageQuota()
            val shaPreview = state.sha256.take(12)
            messageFlow.value = "Verified " + spec.fileName + " (SHA-256: " + shaPreview + "…). Tap Load to initialize."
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
      messageFlow.value = "Initializing " + spec.displayName + "…"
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
        messageFlow.value = "LiteRT-LM ready"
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
      messageFlow.value = "Removed " + spec.fileName + " from device storage"
    }
  }

  fun importLocalWeights(uri: Uri) {
    viewModelScope.launch {
      messageFlow.value = "Importing & computing SHA-256 for local model weights…"
      downloadManager.importLocalModel(uri)
        .onSuccess { (file, sha256) ->
          val spec = LlmModelSpec(
            id = "custom_" + file.nameWithoutExtension,
            displayName = "Imported (" + file.name + ")",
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
          messageFlow.value = "Imported " + file.name + " (" +
            file.length() / (1024 * 1024) + " MB · SHA-256 " + sha256.take(10) + "…)"
        }
        .onFailure { err ->
          messageFlow.value = err.message ?: "Unable to import selected file"
        }
    }
  }
}

/**
 * The AI Models screen of the app.
 *
 * The signature is the one the app shell uses. The extra callbacks are optional: the voice
 * repair and the return-flow demo belong to other routes.
 */
@Composable
fun ModelManagerScreen(
  onBack: (() -> Unit)? = null,
  viewModel: ModelManagerViewModel = hiltViewModel(),
  returnLabel: String = "Back to Settings",
  onOpenVoiceRepair: () -> Unit = {},
  onOpenReturnFlowDemo: () -> Unit = {},
  savedVoiceAvailable: Boolean? = null,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  val openDocLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.importLocalWeights(uri)
  }

  LaunchedEffect(savedVoiceAvailable) {
    if (savedVoiceAvailable != null) {
      viewModel.setSavedVoiceAvailable(savedVoiceAvailable)
    }
  }

  ModelManagerScreenContent(
    uiState = uiState.copy(returnLabel = onBack?.let { returnLabel }),
    onIntent = { intent ->
      when (intent) {
        is ModelChoiceIntent.SelectScriptModel -> {
          when (intent.spec.status) {
            LlmModelStatus.INSTALLED, LlmModelStatus.LOADED -> viewModel.loadModel(intent.spec)
            LlmModelStatus.DOWNLOADING, LlmModelStatus.VERIFYING -> Unit
            else -> viewModel.startDownload(intent.spec)
          }
        }
        is ModelChoiceIntent.DownloadScriptModel -> {
          when (intent.spec.status) {
            LlmModelStatus.DOWNLOADING, LlmModelStatus.VERIFYING -> viewModel.cancelDownload(intent.spec.id)
            else -> viewModel.startDownload(intent.spec)
          }
        }
        is ModelChoiceIntent.SelectVoiceOption -> {
          if (intent.optionId == SpeechChoice.SYSTEM_TTS_BUNDLE_ID) {
            viewModel.selectSystemVoice()
          } else {
            viewModel.harnessBundle(intent.optionId)?.let { spec -> viewModel.selectVoiceBundle(spec) }
          }
        }
        is ModelChoiceIntent.DownloadBundle -> viewModel.downloadBundle(intent.spec)
        ModelChoiceIntent.SelectSystemVoice -> viewModel.selectSystemVoice()
        ModelChoiceIntent.ImportModel -> openDocLauncher.launch(arrayOf("*/*"))
        is ModelChoiceIntent.RetryAutoDownload -> viewModel.retryBundleDownload(intent.optionId)
        ModelChoiceIntent.VoiceMissing -> onOpenVoiceRepair()
        ModelChoiceIntent.OpenReturnFlowDemo -> onOpenReturnFlowDemo()
        ModelChoiceIntent.Return -> onBack?.invoke()
        is ModelChoiceIntent.Operation -> Unit
      }
    },
  )
}
