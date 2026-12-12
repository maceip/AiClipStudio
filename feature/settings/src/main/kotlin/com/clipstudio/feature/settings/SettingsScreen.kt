package com.clipstudio.feature.settings

import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioUnderlineTabBar
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.ml.update.AppUpdateReleaseInfo
import com.clipstudio.core.ml.update.AppUpdateState
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel : ViewModel {
  private val settingsRepository: SettingsRepository
  private val appUpdateManager: AppUpdateManager

  val settings: StateFlow<StudioSettings>
  val voiceRefWavPath: StateFlow<String?>
  val updateState: StateFlow<AppUpdateState>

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
    this.updateState = appUpdateManager.state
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
    this.updateState = appUpdateManager.state
  }

  val installedBuildLabel: String
    get() = "v${appUpdateManager.installedVersionName()} (${appUpdateManager.installedCommitSha()})"

  fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }
  fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
  fun setMotionPreference(pref: MotionPreference) = viewModelScope.launch { settingsRepository.setMotionPreference(pref) }
  fun setPreferredBackend(backend: LlmBackend) = viewModelScope.launch { settingsRepository.setPreferredBackend(backend) }
  fun setDefaultResolution(res: ExportResolution) = viewModelScope.launch { settingsRepository.setDefaultResolution(res) }
  fun setDefaultFrameRate(fps: ExportFrameRate) = viewModelScope.launch { settingsRepository.setDefaultFrameRate(fps) }
  fun setAutoCaptions(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoCaptions(enabled) }
  fun setBurnInLowerThird(enabled: Boolean) = viewModelScope.launch { settingsRepository.setBurnInLowerThird(enabled) }
  fun setSpeechEngine(engine: SpeechEnginePreference) = viewModelScope.launch { settingsRepository.setSpeechEngine(engine) }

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

@Composable
fun SettingsScreen(
  onOpenModelManager: () -> Unit,
  onBack: (() -> Unit)? = null,
  viewModel: SettingsViewModel = hiltViewModel(),
) {
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val updateState by viewModel.updateState.collectAsStateWithLifecycle()
  val voiceRefWavPath by viewModel.voiceRefWavPath.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val appContext = remember(context) { context.applicationContext }
  var autoLaunchedApkPath by rememberSaveable { mutableStateOf<String?>(null) }
  var ttsInstance by remember { mutableStateOf<TextToSpeech?>(null) }
  var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

  DisposableEffect(Unit) {
    onDispose {
      runCatching { previewPlayer?.release() }
      runCatching { ttsInstance?.shutdown() }
    }
  }

  val auditionSelectedSpeechEngine: () -> Unit = {
    val cloneWav = voiceRefWavPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile }
      ?: File(appContext.filesDir, "enrollments/voice/creator_default/ref_44k.wav").takeIf { it.isFile }
    if (settings.speechEngine != SpeechEnginePreference.SYSTEM_TTS && cloneWav != null) {
      runCatching {
        previewPlayer?.release()
        previewPlayer = MediaPlayer().apply {
          setDataSource(cloneWav.absolutePath)
          prepare()
          start()
        }
      }
    } else {
      val phrase = "Clip Studio speech engine ${settings.speechEngine.label} ready."
      val existing = ttsInstance
      if (existing != null) {
        existing.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "settings_audition")
      } else {
        var created: TextToSpeech? = null
        created = TextToSpeech(appContext) { status ->
          if (status == TextToSpeech.SUCCESS) {
            created?.language = Locale.US
            created?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "settings_audition")
          }
        }
        ttsInstance = created
      }
    }
  }

  val launchApkInstaller: (File) -> Unit = { apkFile ->
    viewModel.buildInstallIntentResult(apkFile).onSuccess { intent ->
      runCatching { context.startActivity(intent) }.onFailure { err ->
        viewModel.reportInstallError(err.message ?: "Unable to launch Android APK installer.")
      }
    }
  }

  val unknownSourcesLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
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

  SettingsScreenContent(
    settings = settings,
    updateState = updateState,
    installedBuildLabel = viewModel.installedBuildLabel,
    onOpenModelManager = onOpenModelManager,
    onBack = onBack,
    onUpdateAction = {
      when (val st = updateState) {
        is AppUpdateState.UpdateAvailable -> viewModel.downloadUpdate(st.release)
        is AppUpdateState.Downloading -> viewModel.cancelUpdateDownload()
        is AppUpdateState.PermissionRequired -> {
          unknownSourcesLauncher.launch(viewModel.buildUnknownSourcesSettingsIntent())
        }
        is AppUpdateState.ReadyToInstall -> launchApkInstaller(st.apkFile)
        else -> viewModel.checkForUpdates()
      }
    },
    onSelectSpeechEngine = viewModel::setSpeechEngine,
    onSelectDefaultResolution = viewModel::setDefaultResolution,
    onToggleAutoCaptions = viewModel::setAutoCaptions,
    onTestSelectedSpeechEngine = auditionSelectedSpeechEngine,
  )
}

@Composable
fun SettingsScreenContent(
  settings: StudioSettings,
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
      // Clean header matching 11_settings_after.png: Back + Settings
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
              Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
          }
          Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
          )
        }
      }

      // Card 1: App Updates matching 11_settings_after.png
      item {
        val subtitle = when (val st = updateState) {
          AppUpdateState.Idle -> installedBuildLabel
          AppUpdateState.Checking -> "Checking for new build…"
          is AppUpdateState.UpToDate -> "Up to date · ${st.release.commitSha}"
          is AppUpdateState.DevAhead -> "Local build ahead · ${st.installedCommit}"
          is AppUpdateState.UpdateAvailable -> {
            val mb = String.format(Locale.US, "%.0f", st.release.sizeBytes / (1024.0 * 1024.0))
            "New build available · $mb MB"
          }
          is AppUpdateState.Downloading -> "Downloading · ${st.progressPercent}%"
          is AppUpdateState.ReadyToInstall -> "Ready to install · ${st.release.commitSha}"
          is AppUpdateState.PermissionRequired -> "Allow app installs to continue"
          is AppUpdateState.Error -> st.message
        }
        val buttonLabel = when (updateState) {
          AppUpdateState.Idle, is AppUpdateState.UpToDate, is AppUpdateState.DevAhead, is AppUpdateState.Error -> "Check"
          AppUpdateState.Checking -> "Checking"
          is AppUpdateState.UpdateAvailable -> "Update"
          is AppUpdateState.Downloading -> "Cancel"
          is AppUpdateState.PermissionRequired -> "Allow"
          is AppUpdateState.ReadyToInstall -> "Install"
        }
        val buttonEnabled = updateState !is AppUpdateState.Checking

        StudioHairlineCard(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_direct_app_updates"),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(
                modifier = Modifier
                  .weight(1f)
                  .padding(end = StudioSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                Text(
                  text = "App Updates",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = subtitle,
                  style = MaterialTheme.typography.bodySmall,
                  color = if (updateState is AppUpdateState.Error) {
                    MaterialTheme.colorScheme.error
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                )
              }
              ExpressivePrimaryButton(
                text = buttonLabel,
                enabled = buttonEnabled,
                onClick = onUpdateAction,
                modifier = Modifier.testTag("settings_update_action_button"),
              )
            }

            when (val st = updateState) {
              AppUpdateState.Checking -> {
                ExpressiveWavyProgressBar(progress = null, modifier = Modifier.fillMaxWidth())
              }
              is AppUpdateState.Downloading -> {
                ExpressiveWavyProgressBar(
                  progress = st.progressPercent.coerceIn(0, 100) / 100f,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
              else -> Unit
            }
          }
        }
      }

      // Card 2: AI Models switcher link matching 11_settings_after.png
      item {
        StudioHairlineCard(
          onClick = onOpenModelManager,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_open_model_manager"),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(
                text = "AI Models",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = "Switch active on-device models",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Icon(
              Icons.AutoMirrored.Outlined.KeyboardArrowRight,
              contentDescription = "Open AI Models",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // Card 3: Speech Engine underline tabs matching 11_settings_after.png
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Text(
              text = "Speech Engine",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            StudioUnderlineTabBar(
              options = listOf(SpeechEnginePreference.MING_3_0, SpeechEnginePreference.SYSTEM_TTS),
              selectedOption = if (settings.speechEngine == SpeechEnginePreference.SYSTEM_TTS) {
                SpeechEnginePreference.SYSTEM_TTS
              } else {
                SpeechEnginePreference.MING_3_0
              },
              labelProvider = { it.label },
              onSelect = onSelectSpeechEngine,
              testTagPrefix = "settings_speech_engine",
            )
            if (showSpeechTestAction) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "Audition active engine with your cloned voice",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.TextButton(onClick = onTestSelectedSpeechEngine) {
                  Text("Test Voice")
                }
              }
            }
          }
        }
      }

      // Card 4: Default Export Aspect underline tabs matching 11_settings_after.png
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Text(
              text = "Default Export Aspect",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            StudioUnderlineTabBar(
              options = ExportResolution.entries,
              selectedOption = settings.defaultResolution,
              labelProvider = { res ->
                when (res) {
                  ExportResolution.HD_1080_VERTICAL -> "9:16"
                  ExportResolution.HD_1080_LANDSCAPE -> "16:9"
                  ExportResolution.SQUARE_1080 -> "1:1"
                }
              },
              onSelect = onSelectDefaultResolution,
              testTagPrefix = "settings_export_aspect",
            )
            if (showSpeechTestAction) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "Word-synced auto captions",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                androidx.compose.material3.Switch(
                  checked = settings.autoCaptionsEnabled,
                  onCheckedChange = onToggleAutoCaptions,
                )
              }
            }
          }
        }
      }
    }
  }
}
