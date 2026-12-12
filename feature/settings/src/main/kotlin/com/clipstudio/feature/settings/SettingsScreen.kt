package com.clipstudio.feature.settings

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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioRow
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabs
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.ml.update.AppUpdateReleaseInfo
import com.clipstudio.core.ml.update.AppUpdateState
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Everything the Settings surface renders.
 *
 * The state is a pure function of the session and of the stored settings: the screen never
 * remembers anything of its own. There is no chip, no pill, no badge and no callout box here.
 * A default is carried by typography, an underline tab, a switch and a plain text action.
 */
data class SettingsUiState(
  val settings: StudioSettings = StudioSettings(),
  val entry: SettingsEntryContext = SettingsEntryContext.standalone(),
  val update: UpdateSummary = UpdateSummary(),
  /** True when the person saved a voice the engines can speak with. */
  val savedVoiceAvailable: Boolean = false,
  /** The performance that is already saved for the clip in front of the person. */
  val savedPerformance: SavedPerformance? = null,
  val operation: OperationRecord? = null,
  val message: String? = null,
  /** The label of the audition link. */
  val testVoiceLabel: String = "Test voice",
  val showTestVoice: Boolean = true,
  /** The link that opens the update entry point. */
  val showAppUpdateLink: Boolean = true,
  /** The named return, when the entry has one. */
  val returnLabel: String? = null,
)

/** Every decision the Settings surface can offer. */
sealed interface SettingsIntent {
  data class SelectSpeechEngine(val engine: SpeechEnginePreference) : SettingsIntent
  data class ApplySpeechEngineToClip(val engine: SpeechEnginePreference) : SettingsIntent
  data class SetCaptions(val on: Boolean) : SettingsIntent
  data class SetAspectRatio(val resolution: ExportResolution) : SettingsIntent
  data object OpenAiModels : SettingsIntent
  data object OpenTestVoice : SettingsIntent
  data object OpenAppUpdate : SettingsIntent
  data object RunUpdateAction : SettingsIntent
  data object Return : SettingsIntent
  data object Done : SettingsIntent
  data class Operation(val action: OperationAction) : SettingsIntent
}

/**
 * The Settings surface, entry 082.
 *
 * The screen shows what the person can change: the speech engine, the AI Models, the captions,
 * the aspect ratio and the app update. Every one of them is a default for future work, and the
 * screen says so.
 */
@Composable
fun SettingsEntryContent(
  uiState: SettingsUiState,
  onIntent: (SettingsIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val settings = uiState.settings
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .testTag("settings_screen"),
  ) {
    // The title and the named return stay outside the list, so the list is the only scroller.
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s12),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
    ) {
      Text(
        text = "Settings",
        style = StudioType.title,
        color = colors.ink,
        modifier = Modifier.testTag("settings_title"),
      )
      uiState.returnLabel?.let { label ->
        StudioReturnAction(
          returnLabel = label,
          onReturn = { onIntent(SettingsIntent.Return) },
          testTag = "settings_named_return",
        )
      }
    }

    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f)
        .testTag("settings_list"),
      contentPadding = PaddingValues(
        start = StudioSize.gutter,
        end = StudioSize.gutter,
        top = StudioSpace.s8,
        bottom = StudioSpace.s48,
      ),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
    ) {
      // ---- the update row -------------------------------------------------------------------
      item {
        Column(
          modifier = Modifier.testTag("settings_direct_app_updates"),
          verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
        ) {
          Text(
            text = "App updates",
            style = StudioType.body,
            color = colors.ink,
            modifier = Modifier.testTag("settings_update_title"),
          )
          Text(
            text = uiState.update.headline,
            style = StudioType.helper,
            color = colors.muted,
            modifier = Modifier.testTag("settings_update_state"),
          )
          StudioTextAction(
            label = uiState.update.actionLabel,
            onClick = { onIntent(SettingsIntent.RunUpdateAction) },
            testTag = "settings_update_action_button",
          )
          // The failure stays until it is resolved or dismissed.
          uiState.update.errorMessage?.let { message ->
            Text(
              text = message,
              style = StudioType.helper,
              color = colors.error,
              modifier = Modifier.testTag("settings_update_error"),
            )
          }
          if (uiState.showAppUpdateLink) {
            StudioTextAction(
              label = "App update",
              onClick = { onIntent(SettingsIntent.OpenAppUpdate) },
              testTag = "settings_open_app_update",
            )
          }
          uiState.update.operation?.let { record ->
            StudioOperationPresenter(
              record = record,
              onAction = { action -> onIntent(SettingsIntent.Operation(action)) },
              placement = OperationPlacement.BELOW_ACTION,
              testTag = "settings_update_operation",
            )
          }
        }
      }

      item { StudioDivider() }

      // ---- the AI Models row ----------------------------------------------------------------
      item {
        SettingsLinkRow(
          title = "AI Models",
          value = settings.speechEngine.label,
          actionLabel = "Open",
          onClick = { onIntent(SettingsIntent.OpenAiModels) },
          testTag = "settings_open_model_manager",
        )
      }

      // ---- the speech engine ----------------------------------------------------------------
      item {
        Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
          Text(
            text = "Speech engine",
            style = StudioType.body,
            color = colors.ink,
            modifier = Modifier.testTag("settings_speech_engine_title"),
          )
          StudioUnderlineTabs(
            options = SPEECH_ENGINE_ORDER,
            selectedOption = settings.speechEngine,
            // The short names of the project: System, Ming 3.0 and Qwen3. They fit the row at a
            // large font scale, where the full names would run off the screen.
            labelProvider = { engine -> speechEngineLabel(engine) },
            onSelect = { engine -> onIntent(SettingsIntent.SelectSpeechEngine(engine)) },
            testTagPrefix = "settings_speech_engine",
          )
          Text(
            text = engineVoiceNotice(settings.speechEngine, uiState.savedVoiceAvailable),
            style = StudioType.helper,
            color = colors.muted,
            modifier = Modifier.testTag("settings_speech_engine_voice"),
          )
          if (uiState.showTestVoice) {
            StudioTextAction(
              label = uiState.testVoiceLabel,
              onClick = { onIntent(SettingsIntent.OpenTestVoice) },
              testTag = "settings_test_voice",
            )
          }
        }
      }

      item { StudioDivider() }

      // ---- the captions ---------------------------------------------------------------------
      item {
        StudioRow(modifier = Modifier.testTag("settings_captions_row")) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Captions",
              style = StudioType.body,
              color = colors.ink,
            )
            Switch(
              checked = settings.autoCaptionsEnabled,
              onCheckedChange = { on -> onIntent(SettingsIntent.SetCaptions(on)) },
              modifier = Modifier.testTag("settings_captions_switch"),
            )
          }
        }
      }

      // ---- the aspect ratio -----------------------------------------------------------------
      item {
        Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
          Text(
            text = "Aspect ratio",
            style = StudioType.body,
            color = colors.ink,
            modifier = Modifier.testTag("settings_export_aspect_title"),
          )
          StudioUnderlineTabs(
            options = ASPECT_ORDER,
            selectedOption = settings.defaultResolution,
            labelProvider = { resolution -> SettingsSession.aspectLabel(resolution) },
            onSelect = { resolution -> onIntent(SettingsIntent.SetAspectRatio(resolution)) },
            testTagPrefix = "settings_export_aspect",
          )
        }
      }

      // ---- applying a default to the clip in front of the person ---------------------------
      if (uiState.entry.isProject) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
            StudioTextAction(
              label = "Apply " + settings.speechEngine.label + " to this clip",
              onClick = { onIntent(SettingsIntent.ApplySpeechEngineToClip(settings.speechEngine)) },
              enabled = uiState.savedPerformance == null,
              testTag = "settings_apply_to_clip",
            )
            if (uiState.savedPerformance != null) {
              Text(
                text = "This clip already has a saved voice. A new default applies to future work only.",
                style = StudioType.helper,
                color = colors.muted,
                modifier = Modifier.testTag("settings_saved_performance_note"),
              )
            }
          }
        }
      }

      // ---- the message and the operation ----------------------------------------------------
      if (uiState.message != null && uiState.operation == null) {
        item {
          Text(
            text = uiState.message,
            style = StudioType.helper,
            color = colors.muted,
            modifier = Modifier.testTag("settings_message"),
          )
        }
      }
      uiState.operation?.let { record ->
        item {
          StudioOperationPresenter(
            record = record,
            onAction = { action -> onIntent(SettingsIntent.Operation(action)) },
            placement = OperationPlacement.BELOW_ACTION,
            testTag = "settings_operation",
          )
        }
      }

      // ---- done ------------------------------------------------------------------------------
      item {
        StudioPrimaryAction(
          label = "Done",
          onClick = { onIntent(SettingsIntent.Done) },
          testTag = "settings_done",
        )
      }
    }
  }
}

/**
 * One row that opens something.
 *
 * The whole row is the target, and the affordance is plain text. There is no box around the
 * name of the destination.
 */
@Composable
private fun SettingsLinkRow(
  title: String,
  value: String?,
  actionLabel: String,
  onClick: () -> Unit,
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
      Text(text = title, style = StudioType.body, color = colors.ink)
      Row(
        horizontalArrangement = Arrangement.spacedBy(StudioSpace.s12),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        value?.let {
          Text(text = it, style = StudioType.helper, color = colors.muted)
        }
        Text(text = actionLabel, style = StudioType.action, color = colors.accent)
      }
    }
  }
}

/** The plain sentence that says which voice the engine speaks with. */
private fun engineVoiceNotice(engine: SpeechEnginePreference, savedVoiceAvailable: Boolean): String =
  when {
    engine == SpeechEnginePreference.MING_3_0 && savedVoiceAvailable ->
      "Ming 3.0 speaks with your saved voice."
    engine == SpeechEnginePreference.MING_3_0 ->
      "Ming 3.0 speaks with its built-in voice. You have no saved voice yet."
    savedVoiceAvailable ->
      engine.label + " uses its built-in voice. Your saved voice is not used here."
    else ->
      engine.label + " uses its built-in voice."
  }

/**
 * The order of the speech engine tabs.
 *
 * Ming 3.0 stays first and System TTS second: the two shipped engines keep their places.
 */
private val SPEECH_ENGINE_ORDER: List<SpeechEnginePreference> = listOf(
  SpeechEnginePreference.MING_3_0,
  SpeechEnginePreference.SYSTEM_TTS,
  SpeechEnginePreference.QWEN3_TTS,
)

/** The short names the project uses for the speech engines. */
private fun speechEngineLabel(engine: SpeechEnginePreference): String = when (engine) {
  SpeechEnginePreference.SYSTEM_TTS -> "System"
  SpeechEnginePreference.MING_3_0 -> "Ming 3.0"
  SpeechEnginePreference.QWEN3_TTS -> "Qwen3"
}

/** The order of the aspect tabs. */
private val ASPECT_ORDER: List<ExportResolution> = listOf(
  ExportResolution.HD_1080_VERTICAL,
  ExportResolution.HD_1080_LANDSCAPE,
  ExportResolution.SQUARE_1080,
)

/**
 * The Settings host.
 *
 * The screen is a pure function of the state the view model holds. Leaving the surface, opening
 * the model list, opening the audition and opening the update entry point are the host's
 * decisions, so they are handed back to the caller.
 */
@HiltViewModel
class SettingsViewModel : ViewModel {
  private val settingsRepository: SettingsRepository
  private val appUpdateManager: AppUpdateManager

  val settings: StateFlow<StudioSettings>
  val voiceRefWavPath: StateFlow<String?>
  val savedVoiceAvailable: StateFlow<Boolean>
  val updateState: StateFlow<AppUpdateState>

  private val entryContext = MutableStateFlow(SettingsEntryContext.standalone())
  private val savedPerformance = MutableStateFlow<SavedPerformance?>(null)

  /** The rule model of the surface. */
  val session: StateFlow<SettingsSession>

  @Inject
  constructor(
    settingsRepository: SettingsRepository,
    appUpdateManager: AppUpdateManager,
    creatorCloneStore: CreatorCloneStore,
  ) : super() {
    this.settingsRepository = settingsRepository
    this.appUpdateManager = appUpdateManager
    this.settings = settingsRepository.settings.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = StudioSettings(),
    )
    this.voiceRefWavPath = creatorCloneStore.profile
      .map { it.voiceRefWavPath }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
      )
    this.savedVoiceAvailable = creatorCloneStore.profile
      .map { it.hasVoiceClone }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
      )
    this.updateState = appUpdateManager.state
    this.session = combine(settingsRepository.settings, entryContext, savedPerformance) {
        settings,
        entry,
        performance,
      ->
      SettingsSession(
        entry = entry,
        choice = SpeechChoice.of(settings),
        captionsEnabled = settings.autoCaptionsEnabled,
        aspectRatio = settings.defaultResolution,
        savedPerformance = performance,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = SettingsSession(),
    )
  }

  constructor(
    settingsRepository: SettingsRepository,
    appUpdateManager: AppUpdateManager,
  ) : super() {
    this.settingsRepository = settingsRepository
    this.appUpdateManager = appUpdateManager
    this.settings = settingsRepository.settings.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = StudioSettings(),
    )
    this.voiceRefWavPath = MutableStateFlow(null)
    this.savedVoiceAvailable = MutableStateFlow(false)
    this.updateState = appUpdateManager.state
    this.session = combine(settingsRepository.settings, entryContext, savedPerformance) {
        settings,
        entry,
        performance,
      ->
      SettingsSession(
        entry = entry,
        choice = SpeechChoice.of(settings),
        captionsEnabled = settings.autoCaptionsEnabled,
        aspectRatio = settings.defaultResolution,
        savedPerformance = performance,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = SettingsSession(),
    )
  }

  val installedBuildLabel: String
    get() = "v" + appUpdateManager.installedVersionName() + " (" + appUpdateManager.installedCommitSha() + ")"

  /** The place this entry has to return to. */
  fun setEntryContext(context: SettingsEntryContext) {
    entryContext.value = context
  }

  /** The performance that is already saved for the clip in front of the person. */
  fun setSavedPerformance(performance: SavedPerformance?) {
    savedPerformance.value = performance
  }

  fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }
  fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
  fun setMotionPreference(pref: MotionPreference) = viewModelScope.launch { settingsRepository.setMotionPreference(pref) }
  fun setPreferredBackend(backend: LlmBackend) = viewModelScope.launch { settingsRepository.setPreferredBackend(backend) }
  fun setDefaultResolution(res: ExportResolution) = viewModelScope.launch { settingsRepository.setDefaultResolution(res) }
  fun setDefaultFrameRate(fps: ExportFrameRate) = viewModelScope.launch { settingsRepository.setDefaultFrameRate(fps) }
  fun setAutoCaptions(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoCaptions(enabled) }
  fun setBurnInLowerThird(enabled: Boolean) = viewModelScope.launch { settingsRepository.setBurnInLowerThird(enabled) }

  /** The shared choice. Settings and AI Models write the same record. */
  fun setSpeechEngine(engine: SpeechEnginePreference) = viewModelScope.launch {
    settingsRepository.setSpeechEngine(engine)
    val bundle = SpeechChoice.of(engine).bundleId
    if (bundle != SpeechChoice.SYSTEM_TTS_BUNDLE_ID) {
      settingsRepository.setSelectedVoiceBundleId(bundle)
    } else {
      settingsRepository.setSelectedVoiceBundleId(SpeechChoice.SYSTEM_TTS_BUNDLE_ID)
    }
  }

  fun checkForUpdates() = viewModelScope.launch { appUpdateManager.checkForUpdates() }
  fun downloadUpdate(release: AppUpdateReleaseInfo) = viewModelScope.launch {
    appUpdateManager.downloadAndPrepareInstall(release)
  }
  fun cancelUpdateDownload() = appUpdateManager.cancelDownload()

  fun refreshInstallPermission() = appUpdateManager.refreshInstallPermissionState()
  fun canInstallPackages(): Boolean = appUpdateManager.canInstallPackages()
  fun buildInstallIntent(apkFile: File) = appUpdateManager.buildInstallIntent(apkFile)
  fun buildInstallIntentResult(apkFile: File) = appUpdateManager.buildInstallIntentResult(apkFile)
  fun reportInstallError(message: String) = appUpdateManager.reportInstallError(message)
  fun buildUnknownSourcesSettingsIntent() = appUpdateManager.buildUnknownSourcesSettingsIntent()
}

/**
 * The Settings screen of the app.
 *
 * The signature is the one the app shell uses. The two new callbacks are optional: when they are
 * absent the entry point opens inside this surface, with its own named return.
 */
@Composable
fun SettingsScreen(
  onOpenModelManager: () -> Unit,
  onBack: (() -> Unit)? = null,
  onOpenTestVoice: (() -> Unit)? = null,
  onOpenAppUpdate: (() -> Unit)? = null,
  viewModel: SettingsViewModel = hiltViewModel(),
) {
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val updateState by viewModel.updateState.collectAsStateWithLifecycle()
  val voiceRefWavPath by viewModel.voiceRefWavPath.collectAsStateWithLifecycle()
  val savedVoiceAvailable by viewModel.savedVoiceAvailable.collectAsStateWithLifecycle()
  val session by viewModel.session.collectAsStateWithLifecycle()

  var entry by remember { mutableStateOf(SettingsEntry.SETTINGS) }

  val context = androidx.compose.ui.platform.LocalContext.current
  val appContext = remember(context) { context.applicationContext }
  var autoLaunchedApkPath by rememberSaveable { mutableStateOf<String?>(null) }
  var ttsInstance by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
  var previewPlayer by remember { mutableStateOf<android.media.MediaPlayer?>(null) }

  androidx.compose.runtime.DisposableEffect(Unit) {
    onDispose {
      runCatching { previewPlayer?.release() }
      runCatching { ttsInstance?.shutdown() }
    }
  }

  val launchApkInstaller: (File) -> Unit = { apkFile ->
    viewModel.buildInstallIntentResult(apkFile).onSuccess { intent ->
      runCatching { context.startActivity(intent) }.onFailure { err ->
        viewModel.reportInstallError(err.message ?: "Unable to launch Android APK installer.")
      }
    }
  }

  val unknownSourcesLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
  ) {
    viewModel.refreshInstallPermission()
    val current = viewModel.updateState.value
    if (current is AppUpdateState.ReadyToInstall) {
      autoLaunchedApkPath = current.apkFile.absolutePath
      launchApkInstaller(current.apkFile)
    }
  }

  LaunchedEffect(Unit) {
    if (updateState is AppUpdateState.Idle) {
      viewModel.checkForUpdates()
    }
  }

  LaunchedEffect(updateState) {
    val ready = updateState as? AppUpdateState.ReadyToInstall ?: return@LaunchedEffect
    if (autoLaunchedApkPath != ready.apkFile.absolutePath) {
      autoLaunchedApkPath = ready.apkFile.absolutePath
      launchApkInstaller(ready.apkFile)
    }
  }

  // The audition of the selected engine. The synthesis itself is a platform boundary: the screen
  // never claims a sample played on its own.
  val auditionSelectedSpeechEngine: () -> Unit = {
    val cloneWav = voiceRefWavPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile }
    if (settings.speechEngine != SpeechEnginePreference.SYSTEM_TTS && cloneWav != null) {
      runCatching {
        previewPlayer?.release()
        previewPlayer = android.media.MediaPlayer().apply {
          setDataSource(cloneWav.absolutePath)
          prepare()
          start()
        }
      }
    } else {
      val phrase = "Clip Studio speech engine " + settings.speechEngine.label + " ready."
      val existing = ttsInstance
      if (existing != null) {
        existing.speak(phrase, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "settings_audition")
      } else {
        var created: android.speech.tts.TextToSpeech? = null
        created = android.speech.tts.TextToSpeech(appContext) { status ->
          if (status == android.speech.tts.TextToSpeech.SUCCESS) {
            created?.language = java.util.Locale.US
            created?.speak(phrase, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "settings_audition")
          }
        }
        ttsInstance = created
      }
    }
  }

  when (entry) {
    SettingsEntry.SETTINGS -> {
      val uiState = SettingsUiState(
        settings = settings,
        entry = session.entry,
        update = updateSummaryOf(updateState, viewModel.installedBuildLabel),
        savedVoiceAvailable = savedVoiceAvailable,
        savedPerformance = session.savedPerformance,
        returnLabel = onBack?.let { session.entry.returnLabel },
      )
      SettingsEntryContent(
        uiState = uiState,
        onIntent = { intent ->
          when (intent) {
            is SettingsIntent.SelectSpeechEngine -> viewModel.setSpeechEngine(intent.engine)
            is SettingsIntent.ApplySpeechEngineToClip -> {
              // The clip itself belongs to another module: the host applies it there.
              viewModel.setSpeechEngine(intent.engine)
            }
            is SettingsIntent.SetCaptions -> viewModel.setAutoCaptions(intent.on)
            is SettingsIntent.SetAspectRatio -> viewModel.setDefaultResolution(intent.resolution)
            SettingsIntent.OpenAiModels -> onOpenModelManager()
            SettingsIntent.OpenTestVoice -> {
              if (onOpenTestVoice != null) onOpenTestVoice() else entry = SettingsEntry.TEST_VOICE
            }
            SettingsIntent.OpenAppUpdate -> {
              if (onOpenAppUpdate != null) onOpenAppUpdate() else entry = SettingsEntry.APP_UPDATE
            }
            SettingsIntent.RunUpdateAction -> {
              when (val st = updateState) {
                is AppUpdateState.UpdateAvailable -> viewModel.downloadUpdate(st.release)
                is AppUpdateState.Downloading -> viewModel.cancelUpdateDownload()
                is AppUpdateState.PermissionRequired ->
                  unknownSourcesLauncher.launch(viewModel.buildUnknownSourcesSettingsIntent())
                is AppUpdateState.ReadyToInstall -> launchApkInstaller(st.apkFile)
                else -> viewModel.checkForUpdates()
              }
            }
            SettingsIntent.Return -> onBack?.invoke()
            SettingsIntent.Done -> onBack?.invoke()
            is SettingsIntent.Operation -> when (intent.action) {
              OperationAction.CANCEL -> viewModel.cancelUpdateDownload()
              OperationAction.RETRY -> viewModel.checkForUpdates()
              OperationAction.DISMISS, OperationAction.LEAVE -> Unit
              else -> Unit
            }
          }
        },
      )
    }
    SettingsEntry.TEST_VOICE -> {
      // The audition is a state-only entry point in this batch: the platform reports the end of
      // the sample through TestVoiceViewModel.sampleFinished().
      TestVoiceScreen(
        onReturn = { entry = SettingsEntry.SETTINGS },
        onChooseModel = { onOpenModelManager() },
      )
    }
    SettingsEntry.APP_UPDATE -> {
      UpdateScreen(
        onReturn = { entry = SettingsEntry.SETTINGS },
      )
    }
  }
}

/** The entry points that live inside the Settings surface. */
private enum class SettingsEntry { SETTINGS, TEST_VOICE, APP_UPDATE }

/**
 * The summary of the update channel for the Settings row.
 *
 * The channel is the project's own direct update channel; the row only shows what it reports.
 */
fun updateSummaryOf(state: AppUpdateState, installedLabel: String): UpdateSummary = when (state) {
  AppUpdateState.Idle -> UpdateSummary(
    phase = UpdatePhase.IDLE,
    headline = installedLabel,
    actionLabel = "Check for updates",
  )
  AppUpdateState.Checking -> UpdateSummary(
    phase = UpdatePhase.CHECKING,
    headline = "Checking for a newer build…",
    actionLabel = "Checking",
  )
  is AppUpdateState.UpToDate -> UpdateSummary(
    phase = UpdatePhase.UP_TO_DATE,
    headline = "Up to date · " + state.release.versionName,
    actionLabel = "Check for updates",
  )
  is AppUpdateState.DevAhead -> UpdateSummary(
    phase = UpdatePhase.UP_TO_DATE,
    headline = "Local build ahead · " + state.installedCommit,
    actionLabel = "Check for updates",
  )
  is AppUpdateState.UpdateAvailable -> UpdateSummary(
    phase = UpdatePhase.AVAILABLE,
    headline = "New build available · " + state.release.versionName,
    actionLabel = "Update",
  )
  is AppUpdateState.Downloading -> UpdateSummary(
    phase = UpdatePhase.DOWNLOADING,
    headline = "Downloading · " + state.progressPercent + "%",
    actionLabel = "Cancel",
    progress = state.progressPercent.coerceIn(0, 100) / 100f,
    // The download is the slow action of this row, so it owns the one operation presenter.
    operation = OperationRecord(
      id = "update-download",
      // A download in progress carries no release of its own, so the installed build names it.
      targetRevision = installedLabel,
      phase = OperationPhase.PENDING,
      verb = "Downloading the update…",
      measuredFraction = state.progressPercent.coerceIn(0, 100) / 100f,
      allowedActions = emptySet(),
    ),
  )
  is AppUpdateState.ReadyToInstall -> UpdateSummary(
    phase = UpdatePhase.READY_TO_INSTALL,
    headline = "Ready to install · " + state.release.versionName,
    actionLabel = "Install",
  )
  is AppUpdateState.PermissionRequired -> UpdateSummary(
    phase = UpdatePhase.PERMISSION_REQUIRED,
    headline = state.message,
    actionLabel = "Allow",
  )
  is AppUpdateState.Error -> UpdateSummary(
    phase = UpdatePhase.FAILED,
    headline = "The update could not be checked.",
    actionLabel = "Check for updates",
    errorMessage = state.message,
  )
}

/**
 * The Settings surface with the parameters the app already used.
 *
 * It is the same screen: the values are mapped onto [SettingsUiState] and every decision is
 * mapped back onto the callback the caller gave.
 */
@Composable
fun SettingsScreenContent(
  settings: StudioSettings = StudioSettings(),
  updateState: AppUpdateState = AppUpdateState.Idle,
  installedBuildLabel: String = "v1.0.0",
  onOpenModelManager: () -> Unit = {},
  onBack: (() -> Unit)? = null,
  onUpdateAction: () -> Unit = {},
  onSelectSpeechEngine: (SpeechEnginePreference) -> Unit = {},
  onSelectDefaultResolution: (ExportResolution) -> Unit = {},
  onToggleAutoCaptions: (Boolean) -> Unit = {},
  showSpeechTestAction: Boolean = false,
  onTestSelectedSpeechEngine: () -> Unit = {},
) {
  val uiState = SettingsUiState(
    settings = settings,
    update = updateSummaryOf(updateState, installedBuildLabel),
    testVoiceLabel = "Test Voice",
    showTestVoice = showSpeechTestAction,
    showAppUpdateLink = false,
    returnLabel = onBack?.let { "Back" },
  )
  SettingsEntryContent(
    uiState = uiState,
    onIntent = { intent ->
      when (intent) {
        is SettingsIntent.SelectSpeechEngine -> onSelectSpeechEngine(intent.engine)
        is SettingsIntent.SetCaptions -> onToggleAutoCaptions(intent.on)
        is SettingsIntent.SetAspectRatio -> onSelectDefaultResolution(intent.resolution)
        SettingsIntent.OpenAiModels -> onOpenModelManager()
        SettingsIntent.OpenTestVoice -> onTestSelectedSpeechEngine()
        SettingsIntent.RunUpdateAction -> onUpdateAction()
        SettingsIntent.Return, SettingsIntent.Done -> onBack?.invoke()
        else -> Unit
      }
    },
  )
}
