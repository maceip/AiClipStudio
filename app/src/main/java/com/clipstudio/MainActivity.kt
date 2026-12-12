package com.clipstudio

import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.PlayAiPackStatus
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.navigation.ClipStudioAppShell
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

/**
 * Entry 080: the extra an external request uses to ask for one exact saved project.
 *
 * Only the stable project reference travels; the project was already saved by the app function.
 */
private const val EXTRA_OPEN_CLIP_ID = "com.clipstudio.OPEN_CLIP_ID"

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

  @Inject
  lateinit var settingsRepository: SettingsRepository

  @Inject
  lateinit var playAiPackDeliveryManager: PlayAiPackDeliveryManager

  @Inject
  lateinit var llmEngine: LlmEngine

  @Inject
  lateinit var memoryOrchestrator: MemoryBudgetOrchestrator

  private val _windowConfig = MutableStateFlow(StudioWindowConfiguration())
  val windowConfig: StateFlow<StudioWindowConfiguration> = _windowConfig.asStateFlow()

  private var promptedPlayConfirmation = false
  private var observedTextPackReady = false

  private val playConfirmationLauncher = registerForActivityResult(
    ActivityResultContracts.StartIntentSenderForResult(),
  ) {
    playAiPackDeliveryManager.refreshPackStates()
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    _windowConfig.value = StudioWindowConfiguration.from(resources.configuration)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
    )

    playAiPackDeliveryManager.startMonitoringAndFetchFastFollowPacks()
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        playAiPackDeliveryManager.packStates.collect { states ->
          if (!promptedPlayConfirmation && playAiPackDeliveryManager.hasPacksNeedingUserConfirmation()) {
            promptedPlayConfirmation = true
            playAiPackDeliveryManager.launchConfirmationDialog(playConfirmationLauncher)
          }
          val textPackReady = states[PlayAiPackDeliveryManager.PACK_TEXT_QWEN3]?.status ==
            PlayAiPackStatus.COMPLETED
          val textPackJustCompleted = textPackReady && !observedTextPackReady
          observedTextPackReady = textPackReady
          val llmState = llmEngine.state.value
          val phase = memoryOrchestrator.phase.value
          val canWarmLlm = phase == ActivePipelinePhase.IDLE ||
            (phase == ActivePipelinePhase.AUDIO_TTS_SYNTH && memoryOrchestrator.allowCoResidentTextAndVoice)
          // Startup preload runs in ClipStudioApplication with the user's selected model; only
          // react here when the Play AI Pack transitions to COMPLETED after launch.
          if (
            textPackJustCompleted &&
            canWarmLlm &&
            llmState.mode != LlmEngineMode.LITERT_ON_DEVICE &&
            !llmState.isReady &&
            !llmState.isLoading
          ) {
            val preferredBackend = runCatching {
              settingsRepository.settings.first().preferredBackend
            }.getOrDefault(llmState.backend)
            withContext(Dispatchers.IO) {
              if (!llmEngine.state.value.isReady && !llmEngine.state.value.isLoading) {
                llmEngine.autoLoadInstalledModel(preferredBackend)
              }
            }
          }
        }
      }
    }

    setContent {
      val settings by settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = StudioSettings(),
      )
      val activeConfig by windowConfig.collectAsStateWithLifecycle()
      val systemDark = isSystemInDarkTheme()
      val isDark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
      }

      SideEffect {
        val barStyle = if (isDark) {
          SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
          SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(
          statusBarStyle = barStyle,
          navigationBarStyle = barStyle,
        )
      }

      CompositionLocalProvider(LocalStudioWindowConfiguration provides activeConfig) {
        ClipStudioTheme(
          themeMode = settings.themeMode,
          dynamicColor = settings.dynamicColorEnabled,
          motionPreference = settings.motionPreference,
        ) {
          // Entry 080: an external request may ask for one exact saved project.
          ClipStudioAppShell(requestedClipId = intent?.getStringExtra(EXTRA_OPEN_CLIP_ID))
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
  }
}
