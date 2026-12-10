package com.clipstudio

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.navigation.ClipStudioAppShell
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * Reactive snapshot of Activity [Configuration] state for Android 17's no-recreate
 * configuration-change lifecycle (folding, desktop window resize, density, font scale, night mode).
 */
@Immutable
data class StudioWindowConfiguration(
  val screenWidthDp: Int = 412,
  val screenHeightDp: Int = 915,
  val smallestScreenWidthDp: Int = 412,
  val densityDpi: Int = 420,
  val fontScale: Float = 1f,
  val orientation: Int = Configuration.ORIENTATION_PORTRAIT,
  val isSystemNightMode: Boolean = false,
) {
  val isMediumOrWider: Boolean get() = screenWidthDp >= 600
  val isExpandedDesktopOrTablet: Boolean get() = screenWidthDp >= 840

  companion object {
    fun from(config: Configuration): StudioWindowConfiguration = StudioWindowConfiguration(
      screenWidthDp = config.screenWidthDp,
      screenHeightDp = config.screenHeightDp,
      smallestScreenWidthDp = config.smallestScreenWidthDp,
      densityDpi = config.densityDpi,
      fontScale = config.fontScale,
      orientation = config.orientation,
      isSystemNightMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES,
    )
  }
}

val LocalStudioWindowConfiguration = compositionLocalOf { StudioWindowConfiguration() }

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

  @Inject
  lateinit var settingsRepository: SettingsRepository

  private val _windowConfig = MutableStateFlow(StudioWindowConfiguration())
  val windowConfig: StateFlow<StudioWindowConfiguration> = _windowConfig.asStateFlow()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    _windowConfig.value = StudioWindowConfiguration.from(resources.configuration)
    enableEdgeToEdge()
    setContent {
      val settings by settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = StudioSettings(),
      )
      val activeConfig by windowConfig.collectAsStateWithLifecycle()

      CompositionLocalProvider(LocalStudioWindowConfiguration provides activeConfig) {
        ClipStudioTheme(
          themeMode = settings.themeMode,
          dynamicColor = settings.dynamicColorEnabled,
          motionPreference = settings.motionPreference,
        ) {
          ClipStudioAppShell()
        }
      }
    }
  }

  /**
   * Android 17 avoids recreating Activities across most window/display/orientation/font/keyboard
   * transitions. Refresh edge-to-edge system bars and publish updated layout metrics reactively
   * without dropping Compose state, active Media3 playback, or LiteRT-LM token streams.
   */
  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    _windowConfig.value = StudioWindowConfiguration.from(newConfig)
    enableEdgeToEdge()
  }
}
