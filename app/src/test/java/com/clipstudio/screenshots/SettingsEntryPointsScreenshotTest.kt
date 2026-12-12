package com.clipstudio.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.settings.ActivationPhase
import com.clipstudio.feature.settings.AutoDownloadState
import com.clipstudio.feature.settings.ModelChoiceSession
import com.clipstudio.feature.settings.ModelManagerScreenContent
import com.clipstudio.feature.settings.ModelManagerUiState
import com.clipstudio.feature.settings.SettingsEntryContent
import com.clipstudio.feature.settings.SettingsEntryContext
import com.clipstudio.feature.settings.SettingsSession
import com.clipstudio.feature.settings.SettingsUiState
import com.clipstudio.feature.settings.SpeechChoice
import com.clipstudio.feature.settings.TestVoiceScreenContent
import com.clipstudio.feature.settings.TestVoiceSession
import com.clipstudio.feature.settings.TestVoiceUiState
import com.clipstudio.feature.settings.UpdatePhase
import com.clipstudio.feature.settings.UpdateSummary
import com.clipstudio.feature.settings.UpdateScreenContent
import com.clipstudio.feature.settings.UpdateSession
import com.clipstudio.feature.settings.UpdateUiState
import com.clipstudio.feature.settings.VoiceModelOption
import com.clipstudio.feature.settings.VoiceSource
import com.clipstudio.core.model.StorageQuotaInfo
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the settings entry points, entries 082 to 085.
 *
 * Every state is built from the real session objects, so the screenshots show the same rules
 * the unit tests exercise: the named return, the saved choice, the model that is really running
 * and the saved draft of the update flow.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class SettingsEntryPointsScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  /** 082 - change a default. */
  @Test
  fun view_082_settings() = capture("view_082_settings.png") {
    SettingsEntryContent(uiState = settingsState())
  }

  /** 083 - hear the selected engine. */
  @Test
  fun view_083_test_voice() = capture("view_083_test_voice.png") {
    TestVoiceScreenContent(uiState = testVoiceState())
  }

  /** 084 - verify the model choice. */
  @Test
  fun view_084_models() = capture("view_084_models.png") {
    ModelManagerScreenContent(uiState = modelState())
  }

  /** 085 - return after an update. */
  @Test
  fun view_085_update() = capture("view_085_update.png") {
    UpdateScreenContent(uiState = updateState())
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private fun capture(name: String, content: @Composable () -> Unit) {
    captureRoboImage("src/test/screenshots/" + name) {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        content()
      }
    }
  }

  /**
   * The Settings surface.
   *
   * The entry is standalone, so the named return goes back to the tab it came from and no
   * project is invented.
   */
  private fun settingsState(): SettingsUiState {
    val session = SettingsSession(
      entry = SettingsEntryContext.standalone(
        originRoute = "home",
        returnLabel = "Back to Home",
        query = "solar",
        scrollIndex = 2,
      ),
      choice = SpeechChoice.of(SpeechEnginePreference.MING_3_0),
      captionsEnabled = true,
      aspectRatio = ExportResolution.HD_1080_VERTICAL,
    )
    return SettingsUiState(
      settings = StudioSettings(
        themeMode = ThemeMode.DARK,
        speechEngine = SpeechEnginePreference.MING_3_0,
        defaultResolution = ExportResolution.HD_1080_VERTICAL,
        autoCaptionsEnabled = true,
      ),
      entry = session.entry,
      update = UpdateSummary(
        phase = UpdatePhase.UP_TO_DATE,
        headline = "Up to date · 1.0.0",
        actionLabel = "Check for updates",
      ),
      savedVoiceAvailable = true,
      returnLabel = session.entry.returnLabel,
    )
  }

  /**
   * The audition surface.
   *
   * The sample was heard with the saved voice, so the choice may be committed.
   */
  private fun testVoiceState(): TestVoiceUiState {
    val session = TestVoiceSession(
      choice = SpeechChoice.of(SpeechEnginePreference.MING_3_0),
      savedVoiceAvailable = true,
    ).playSample().sampleFinished(SpeechEnginePreference.MING_3_0)
    return TestVoiceUiState(session = session)
  }

  /**
   * The AI Models surface.
   *
   * The last working model is the one that speaks. A model that is not on the device yet is an
   * optional download and never a choice.
   */
  private fun modelState(): ModelManagerUiState {
    val ming = VoiceModelOption(
      id = "audio-tts-ming",
      displayName = "Ming 3.0",
      voiceSource = VoiceSource.SAVED_VOICE,
      usable = true,
      required = true,
      autoDownload = AutoDownloadState.DONE,
    )
    val qwen = VoiceModelOption(
      id = "audio-tts-qwen3-0.6b",
      displayName = "Qwen3 TTS",
      voiceSource = VoiceSource.BUILT_IN,
      usable = true,
      required = true,
      autoDownload = AutoDownloadState.DONE,
    )
    val session = ModelChoiceSession(
      options = listOf(ming, qwen),
      savedChoice = SpeechChoice.of(SpeechEnginePreference.MING_3_0),
      storedOptionId = ming.id,
      activeOptionId = ming.id,
      activation = ActivationPhase.ACTIVE,
      runtimeAcknowledged = true,
    )
    return ModelManagerUiState(
      selectedVoiceBundleId = ming.id,
      // The storage figures are the fixture of this screenshot, not a claim about a device.
      storageQuota = StorageQuotaInfo(
        availableBytes = 46_400L * 1024L * 1024L,
        modelsUsedBytes = 4_920L * 1024L * 1024L,
      ),
      choice = session,
      savedVoiceAvailable = true,
      returnLabel = "Back to Settings",
    )
  }

  /**
   * The update surface.
   *
   * The draft is saved and Android allowed the installation, so the build is ready.
   */
  private fun updateState(): UpdateUiState {
    val session = UpdateSession(
      phase = UpdatePhase.READY_TO_INSTALL,
      installedVersion = "1.0.0",
      releaseVersion = "1.2.0",
    ).saveDraft(projectId = "clip-solar", revisionId = "rev-16", savedAtMs = 1_700_000_000_000L)
      .requestInstallPermission()
      .permissionResolved(UpdateSession.PERMISSION_REQUEST_ID, true)
    return UpdateUiState(session = session)
  }
}
