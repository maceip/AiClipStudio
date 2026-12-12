package com.clipstudio.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.RestoreDecision
import com.clipstudio.core.model.SessionCheckpoint
import com.clipstudio.core.model.SessionRestore
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.EncodedOutput
import com.clipstudio.feature.editor.ExportConfig
import com.clipstudio.feature.editor.ExportExpectation
import com.clipstudio.feature.editor.ExportReturnScreenContent
import com.clipstudio.feature.editor.ExportReturnUiState
import com.clipstudio.feature.editor.ExportSession
import com.clipstudio.feature.editor.FrameRate
import com.clipstudio.feature.editor.ProjectState
import com.clipstudio.feature.editor.SpeechSegment
import com.clipstudio.navigation.RestoreScreenContent
import com.clipstudio.navigation.RestoreUiState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the recovery states the integrator owns: entry 081 (reopen after an
 * interruption) and entry 092 (recover an interrupted export).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class RestoreAndExportRecoveryScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun view_081_restore() = capture("view_081_restore.png") {
    RestoreScreenContent(uiState = restoreState(stale = false))
  }

  @Test
  fun view_081_restore_stale_job() = capture("view_081_restore_stale_job.png") {
    RestoreScreenContent(uiState = restoreState(stale = true))
  }

  @Test
  fun view_092_storage() = capture("view_092_storage.png") {
    ExportReturnScreenContent(uiState = exportState(storageFailure()))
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

  private fun restoreState(stale: Boolean): RestoreUiState {
    val checkpoint = SessionCheckpoint(
      projectId = "solar",
      revision = 17,
      unsavedText = "At sunset, the train draws on stored energy.",
      sentenceId = "sentence 4",
      selectionStart = 11,
      selectionEnd = 15,
      playheadMs = 13_200L,
      activeSheet = "export",
      savedJobIds = listOf("export-version-2"),
    )
    val decision = SessionRestore.decide(
      checkpoint = checkpoint,
      knownJobIds = if (stale) emptySet() else setOf("export-version-2"),
    )
    return RestoreUiState(decision = decision, busy = false)
  }

  private fun exportState(session: ExportSession): ExportReturnUiState = ExportReturnUiState(
    step = session.step,
    session = session,
    clipTitle = "Solar after dark",
    copyName = "Solar after dark.mp4",
  )

  /** The file passed its checks, then the write failed: the validated render is kept. */
  private fun storageFailure(): ExportSession = verified().failFileWrite(
    reason = "There is not enough space to write the video.",
    requiredBytes = 120_000_000L,
    availableBytes = 10_000_000L,
  )

  private fun verified(): ExportSession {
    val projectState = project()
    val expectation = ExportExpectation(
      versionId = "solar",
      revision = projectState.revision,
      durationUs = projectState.durationUs,
      cutBoundariesUs = projectState.cutBoundaries,
      finalSpeechEndUs = projectState.durationUs,
      frameRate = FrameRate(30),
    )
    val opened = ExportSession(
      projectId = "solar",
      config = ExportConfig(versionId = "solar"),
      expectation = expectation,
    ).openSheet(ExportConfig(versionId = "solar"), expectation)
    val output = EncodedOutput(
      path = "exports/solar-r16.mp4",
      versionId = expectation.versionId,
      revision = expectation.revision,
      durationUs = expectation.durationUs,
      hasVideoTrack = true,
      hasAudioTrack = true,
      cutBoundariesUs = expectation.cutBoundariesUs,
      lastSpeechEndUs = expectation.finalSpeechEndUs,
    )
    return opened.startExport().encoderFinished("export-" + opened.config.key, output).verify()
  }

  private fun project(): ProjectState {
    val texts = listOf(
      "This train runs on sunshine.",
      "Even after dark.",
      "The sun is down.",
      "At noon, solar panels charge the batteries for later.",
      "Your ride home runs on stored daylight.",
      "Solar after dark.",
    )
    val durations = listOf(2_000_000L, 4_000_000L, 1_000_000L, 5_000_000L, 5_000_000L, 8_000_000L)
    var cursor = 0L
    val speech = texts.mapIndexed { index, _ ->
      val segment = SpeechSegment(
        "sentence-" + index,
        "sentence-" + index + "-take-1",
        cursor,
        cursor + durations[index],
      )
      cursor += durations[index]
      segment
    }
    return ProjectState(
      projectId = "solar",
      revision = 16,
      speech = speech,
      assets = emptyList(),
      captionText = texts.mapIndexed { index, text -> "sentence-" + index to text }.toMap(),
    )
  }
}
