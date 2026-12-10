package com.clipstudio.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
  private val settingsRepository: SettingsRepository,
) : ViewModel() {

  val settings: StateFlow<StudioSettings> = settingsRepository.settings.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = StudioSettings(),
  )

  fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }
  fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
  fun setMotionPreference(pref: MotionPreference) = viewModelScope.launch { settingsRepository.setMotionPreference(pref) }
  fun setPreferredBackend(backend: LlmBackend) = viewModelScope.launch { settingsRepository.setPreferredBackend(backend) }
  fun setDefaultResolution(res: ExportResolution) = viewModelScope.launch { settingsRepository.setDefaultResolution(res) }
  fun setDefaultFrameRate(fps: ExportFrameRate) = viewModelScope.launch { settingsRepository.setDefaultFrameRate(fps) }
  fun setAutoCaptions(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoCaptions(enabled) }
  fun setBurnInLowerThird(enabled: Boolean) = viewModelScope.launch { settingsRepository.setBurnInLowerThird(enabled) }
}

@Composable
fun SettingsScreen(
  onOpenModelManager: () -> Unit,
  viewModel: SettingsViewModel = hiltViewModel(),
) {
  val settings by viewModel.settings.collectAsStateWithLifecycle()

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
        Column {
          Text("Studio Settings", style = MaterialTheme.typography.headlineMedium)
          Text(
            text = "Material 3 Expressive, Chartreuse tonal palette, on-device AI, and Media3 exports",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // Model Manager link card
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
              Text("On-Device Model Manager", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Resumable .litertlm downloads & SHA-256 · Backend: ${settings.preferredBackend.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Icon(
              Icons.AutoMirrored.Outlined.KeyboardArrowRight,
              contentDescription = "Open Model Manager",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
            LazyRow(horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs)) {
              items(ExportResolution.entries) { res ->
                FilterChip(
                  selected = settings.defaultResolution == res,
                  onClick = { viewModel.setDefaultResolution(res) },
                  label = { Text(res.label) },
                )
              }
            }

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
