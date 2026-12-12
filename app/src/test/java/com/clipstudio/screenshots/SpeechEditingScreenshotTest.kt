package com.clipstudio.screenshots

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.SpeechEditingScreenContent
import com.clipstudio.feature.editor.SpeechEditingSession
import com.clipstudio.feature.editor.SpeechEditingStep
import com.clipstudio.feature.editor.SpeechEditingUiState
import com.clipstudio.feature.editor.SpeechSentence
import com.clipstudio.feature.editor.SpeechTake
import com.clipstudio.feature.editor.TakeOrigin
import com.clipstudio.feature.editor.TakeStatus
import com.clipstudio.feature.editor.TimelineAnchor
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the Speech editing section, entries 026 to 035.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class SpeechEditingScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun view_026_editor() = capture("view_026_editor.png") {
    SpeechEditingUiState(
      step = SpeechEditingStep.EDITOR,
      session = session(),
      playheadMs = 13_200L,
    )
  }

  @Test
  fun view_027_word() = capture("view_027_word.png") {
    SpeechEditingUiState(
      step = SpeechEditingStep.WORD,
      session = session().select("sentence-4", 25, 40),
      playheadMs = 13_200L,
    )
  }

  @Test
  fun view_028_sentence() = capture("view_028_sentence.png") {
    SpeechEditingUiState(
      step = SpeechEditingStep.SENTENCE,
      session = session().select("sentence-4", 0, 38),
      playheadMs = 13_200L,
    )
  }

  @Test
  fun view_029_fix() = capture("view_029_fix.png") {
    SpeechEditingUiState(
      step = SpeechEditingStep.FIX,
      session = session().select("sentence-4", 0, 38),
      draftWording = "At sunset, the train draws on stored energy.",
      playheadMs = 13_200L,
    )
  }

  @Test
  fun view_030_rerender() = capture("view_030_rerender.png") {
    SpeechEditingUiState(
      step = SpeechEditingStep.RERENDER,
      session = session()
        .select("sentence-4", 0, 38)
        .startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy."),
      operation = OperationRecord(
        id = "retake-1",
        targetRevision = "1",
        phase = OperationPhase.CHECKPOINT,
        verb = "Making this sentence…",
        message = "Choice saved. You can leave.",
        checkpointDurable = true,
      ),
      playheadMs = 13_200L,
    )
  }

  @Test
  fun view_031_resay() = capture("view_031_resay.png") {
    SpeechEditingUiState(
      step = SpeechEditingStep.RESAY,
      session = session().select("sentence-4", 0, 38),
      isRecording = true,
      recordingLevel = 0.62f,
      playheadMs = 13_200L,
    )
  }

  @Test
  fun view_032_takes() = capture("view_032_takes.png") {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")
    SpeechEditingUiState(
      step = SpeechEditingStep.TAKES,
      session = started.completeRetake("retake-1", measuredAudioDurationMs = 4_500L).session,
      playheadMs = 13_200L,
    )
  }

  @Test
  fun view_033_retime() = capture("view_033_retime.png") {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")
    SpeechEditingUiState(
      step = SpeechEditingStep.RETIME,
      session = started.completeRetake("retake-1", measuredAudioDurationMs = 4_500L).session,
      playheadMs = 13_200L,
    )
  }

  @Test
  fun view_034_pause() = capture("view_034_pause.png") {
    SpeechEditingUiState(
      step = SpeechEditingStep.PAUSE,
      session = session().select("sentence-2", 0, 17),
      pauseStartMs = 4_000L,
      pauseEndMs = 4_800L,
      playheadMs = 4_200L,
    )
  }

  @Test
  fun view_035_undo() = capture("view_035_undo.png") {
    SpeechEditingUiState(
      step = SpeechEditingStep.UNDO,
      session = session(),
      pauseStartMs = 12_200L,
      pauseEndMs = 14_000L,
      playheadMs = 12_600L,
      removedMaterialLabel = "0.8 seconds removed. The source stays in the project.",
    )
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private fun capture(name: String, state: () -> SpeechEditingUiState) {
    captureRoboImage("src/test/screenshots/$name") {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        SpeechEditingScreenContent(uiState = state())
      }
    }
  }

  private fun session(): SpeechEditingSession {
    val texts = listOf(
      "This train runs on sunshine.",
      "Even after dark.",
      "At noon, solar panels charge the batteries for later.",
      "At sunset, the train uses noon power.",
      "The sun is down.",
      "Your ride home runs on stored daylight.",
    )
    val durations = listOf(4_000L, 2_000L, 6_000L, 4_000L, 2_000L, 6_000L)
    val sentences = texts.mapIndexed { index, text ->
      SpeechSentence("sentence-${index + 1}", "beat-${index / 2 + 1}", index, text)
    }
    val takes = sentences.mapIndexed { index, sentence ->
      SpeechTake(
        id = "${sentence.id}-take-1",
        sentenceId = sentence.id,
        number = 1,
        captionText = sentence.captionText,
        audioDurationMs = durations[index],
        origin = TakeOrigin.SYNTHESIZED,
        status = TakeStatus.READY,
        requestId = "render1-${index + 1}",
        baseRevision = 1,
      )
    }
    return SpeechEditingSession(
      projectId = "solar",
      revision = 1,
      sentences = sentences,
      takes = takes,
      activeTakeIds = sentences.associate { it.id to "${it.id}-take-1" },
      firstRenderTakeIds = sentences.associate { it.id to "${it.id}-take-1" },
      anchors = listOf(
        TimelineAnchor("headline", "Solar after dark", null, 2_000L, 7_000L, timeLocked = true),
      ),
    )
  }
}
