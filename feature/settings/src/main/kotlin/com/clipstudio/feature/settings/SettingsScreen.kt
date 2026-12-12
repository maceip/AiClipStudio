package com.clipstudio.feature.settings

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
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioUnderlineTabBar
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
  private val settingsRepository: SettingsRepository,
  private val appUpdateManager: AppUpdateManager,
) : ViewModel() {

  val settings: StateFlow<StudioSettings> = settingsRepository.settings.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = StudioSettings(),
  )

  val updateState: StateFlow<AppUpdateState> = appUpdateManager.state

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
  val context = LocalContext.current
  var autoLaunchedApkPath by remember { mutableStateOf<String?>(null) }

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

  LaunchedEffect(updateState) {
    val ready = updateState as? AppUpdateState.ReadyToInstall ?: return@LaunchedEffect
    if (autoLaunchedApkPath != ready.apkFile.absolutePath) {
      autoLaunchedApkPath = ready.apkFile.absolutePath
      launchApkInstaller(ready.apkFile)
    }
  }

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
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars),
    ) {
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
          Column {
            Text("Studio Settings", style = MaterialTheme.typography.headlineMedium)
            Text(
              text = "On-device AI models, speech engine, theme & Media3 exports",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // Direct App Updates card (zero Drive / zero Play Store)
      item {
        val statusLabel = when (val st = updateState) {
          AppUpdateState.Idle -> "Direct APK"
          AppUpdateState.Checking -> "Checking…"
          is AppUpdateState.UpToDate -> "Up to Date"
          is AppUpdateState.DevAhead -> "Dev Build Ahead"
          is AppUpdateState.UpdateAvailable -> "Update Ready"
          is AppUpdateState.Downloading -> "Downloading ${st.progressPercent}%"
          is AppUpdateState.ReadyToInstall -> "Ready to Install"
          is AppUpdateState.PermissionRequired -> "Allow Install"
          is AppUpdateState.Error -> "Check Failed"
        }
        val statusAccent = when (updateState) {
          is AppUpdateState.UpToDate, is AppUpdateState.DevAhead, is AppUpdateState.ReadyToInstall -> StudioSuccess
          is AppUpdateState.UpdateAvailable -> ChartreuseElectric
          is AppUpdateState.PermissionRequired -> StudioWarning
          else -> StudioInfo
        }
        StudioHairlineCard(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_direct_app_updates"),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                modifier = Modifier.weight(1f),
              ) {
                Icon(
                  Icons.Outlined.SystemUpdate,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                )
                Column {
                  Text("Direct App Updates", style = MaterialTheme.typography.titleMedium)
                  Text(
                    text = "Installed: ${viewModel.installedBuildLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                color = statusAccent,
              )
            }

            Text(
              text = "Downloads verified AiClipStudio-debug.apk directly over HTTPS.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (val st = updateState) {
              AppUpdateState.Idle -> {
                ExpressiveOutlinedPillButton(
                  text = "Check for Updates",
                  icon = Icons.Outlined.Refresh,
                  onClick = { viewModel.checkForUpdates() },
                )
              }
              AppUpdateState.Checking -> {
                ExpressiveWavyProgressBar(progress = null, modifier = Modifier.fillMaxWidth())
              }
              is AppUpdateState.UpdateAvailable -> {
                val mb = String.format(Locale.US, "%.1f", st.release.sizeBytes / (1024.0 * 1024.0))
                Text(
                  text = "${st.release.title} · ${st.release.notes}".trim(),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  ExpressiveOutlinedPillButton(
                    text = "Re-check",
                    icon = Icons.Outlined.Refresh,
                    onClick = { viewModel.checkForUpdates() },
                  )
                  ExpressivePrimaryButton(
                    text = "Download & Install ($mb MB)",
                    icon = Icons.Outlined.Download,
                    onClick = { viewModel.downloadUpdate(st.release) },
                    modifier = Modifier.weight(1f),
                  )
                }
              }
              is AppUpdateState.DevAhead -> {
                Text(
                  text = "Local build (${st.installedCommit}) is newer than published ${st.release.commitSha}",
                  style = MaterialTheme.typography.labelSmall,
                  color = StudioSuccess,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  ExpressiveOutlinedPillButton(
                    text = "Check for Updates",
                    icon = Icons.Outlined.Refresh,
                    onClick = { viewModel.checkForUpdates() },
                  )
                  ExpressiveOutlinedPillButton(
                    text = "Install Published APK",
                    icon = Icons.Outlined.Download,
                    onClick = { viewModel.downloadUpdate(st.release) },
                  )
                }
              }
              is AppUpdateState.UpToDate -> {
                Text(
                  text = "Latest published build ${st.release.commitSha} (${st.release.publishedAtIso})",
                  style = MaterialTheme.typography.labelSmall,
                  color = StudioSuccess,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  ExpressiveOutlinedPillButton(
                    text = "Check for Updates",
                    icon = Icons.Outlined.Refresh,
                    onClick = { viewModel.checkForUpdates() },
                  )
                  ExpressiveOutlinedPillButton(
                    text = "Reinstall Latest APK",
                    icon = Icons.Outlined.Download,
                    onClick = { viewModel.downloadUpdate(st.release) },
                  )
                }
              }
              is AppUpdateState.Downloading -> {
                val gotMb = String.format(Locale.US, "%.1f", st.downloadedBytes / (1024.0 * 1024.0))
                val totalMb = String.format(Locale.US, "%.1f", st.totalBytes / (1024.0 * 1024.0))
                ExpressiveWavyProgressBar(
                  progress = st.progressPercent.coerceIn(0, 100) / 100f,
                  modifier = Modifier.fillMaxWidth(),
                )
                Text(
                  text = "Downloading ${st.progressPercent}% ($gotMb / $totalMb MB)",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              is AppUpdateState.PermissionRequired -> {
                Text(
                  text = st.message,
                  style = MaterialTheme.typography.bodySmall,
                  color = StudioWarning,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  ExpressivePrimaryButton(
                    text = "Allow App Installs",
                    onClick = { unknownSourcesLauncher.launch(viewModel.buildUnknownSourcesSettingsIntent()) },
                    modifier = Modifier.weight(1f),
                  )
                  ExpressiveOutlinedPillButton(
                    text = "Install Update Now",
                    icon = Icons.Outlined.Download,
                    onClick = {
                      viewModel.refreshInstallPermission()
                      if (viewModel.canInstallPackages()) {
                        launchApkInstaller(st.apkFile)
                      }
                    },
                  )
                }
              }
              is AppUpdateState.ReadyToInstall -> {
                Text(
                  text = "Verified ${st.release.assetName} (${st.release.commitSha}) ready to install.",
                  style = MaterialTheme.typography.labelSmall,
                  color = StudioSuccess,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  ExpressiveOutlinedPillButton(
                    text = "Check Again",
                    icon = Icons.Outlined.Refresh,
                    onClick = { viewModel.checkForUpdates() },
                  )
                  ExpressivePrimaryButton(
                    text = "Install Update Now",
                    icon = Icons.Outlined.Download,
                    onClick = {
                      launchApkInstaller(st.apkFile)
                    },
                    modifier = Modifier.weight(1f),
                  )
                }
              }
              is AppUpdateState.Error -> {
                Text(
                  text = st.message,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.error,
                )
                ExpressiveOutlinedPillButton(
                  text = "Check Again",
                  icon = Icons.Outlined.Refresh,
                  onClick = { viewModel.checkForUpdates() },
                )
              }
            }
          }
        }
      }

      // AI Models switcher link card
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
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Icon(
              Icons.Outlined.Memory,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
              Text("AI Models", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Switch downloaded on-device Script, Voice & Avatar models",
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

      // Speech Engine selection (moved from Voice Clone screen per Voice_Profile.png)
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Icon(
                Icons.Outlined.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Text("Speech Engine", style = MaterialTheme.typography.titleMedium)
            }
            StudioUnderlineTabBar(
              options = SpeechEnginePreference.entries,
              selectedOption = settings.speechEngine,
              labelProvider = { it.label },
              onSelect = viewModel::setSpeechEngine,
              testTagPrefix = "settings_speech_engine",
            )
            Text(
              text = when (settings.speechEngine) {
                SpeechEnginePreference.SYSTEM_TTS -> "Built-in Android TTS voice (does not support voice cloning)"
                SpeechEnginePreference.QWEN3_TTS -> "24 kHz built-in female preset voice (does not support voice cloning)"
                SpeechEnginePreference.MING_3_0 -> "44.1 kHz studio speech & on-device voice cloning (used for your cloned voice)"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // Theme & Motion with Expressive ButtonGroups + Dynamic Color Opt-In
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Text("Material 3 Expressive Appearance", style = MaterialTheme.typography.titleMedium)
            ExpressiveButtonGroupSelector(
              options = ThemeMode.entries,
              selectedOption = settings.themeMode,
              labelProvider = { it.label },
              onSelect = viewModel::setThemeMode,
              testTagPrefix = "settings_theme_mode",
            )

            SettingsSwitchRow(
              title = "Dynamic Color (Opt-in)",
              subtitle = "Use Android wallpaper dynamic color instead of the Chartreuse (#C4F82A) tonal palette",
              checked = settings.dynamicColorEnabled,
              onCheckedChange = viewModel::setDynamicColor,
              switchTestTag = "settings_dynamic_color_switch",
            )

            Text("MotionScheme Profile", style = MaterialTheme.typography.labelLarge)
            ExpressiveButtonGroupSelector(
              options = MotionPreference.entries,
              selectedOption = settings.motionPreference,
              labelProvider = { it.label },
              onSelect = viewModel::setMotionPreference,
              testTagPrefix = "settings_motion_profile",
            )
          }
        }
      }

      // Media3 Export Defaults
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Text("Default Media3 Export Preset", style = MaterialTheme.typography.titleMedium)
            StudioUnderlineTabBar(
              options = ExportResolution.entries,
              selectedOption = settings.defaultResolution,
              labelProvider = { it.label },
              onSelect = viewModel::setDefaultResolution,
            )

            ExpressiveButtonGroupSelector(
              options = ExportFrameRate.entries,
              selectedOption = settings.defaultFrameRate,
              labelProvider = { it.label },
              onSelect = viewModel::setDefaultFrameRate,
              testTagPrefix = "settings_fps",
            )

            SettingsSwitchRow(
              title = "Auto-burn beat captions",
              subtitle = "Sync lower-third captions to beat timestamps on render",
              checked = settings.autoCaptionsEnabled,
              onCheckedChange = viewModel::setAutoCaptions,
            )

            SettingsSwitchRow(
              title = "Include desk lower-third overlay",
              subtitle = "Composite newsroom chyron onto exported video frames",
              checked = settings.burnInLowerThird,
              onCheckedChange = viewModel::setBurnInLowerThird,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsSwitchRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  switchTestTag: String? = null,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = StudioSpacing.sm)) {
      Text(text = title, style = MaterialTheme.typography.titleSmall)
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
    )
  }
}
