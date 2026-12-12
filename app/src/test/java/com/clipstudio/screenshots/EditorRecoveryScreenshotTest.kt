package com.clipstudio.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.DetourDemoScreenContent
import com.clipstudio.feature.editor.DetourDemoSession
import com.clipstudio.feature.editor.DetourDemoUiState
import com.clipstudio.feature.editor.FaceFailureReason
import com.clipstudio.feature.editor.FaceRecoveryScreenContent
import com.clipstudio.feature.editor.FaceRecoverySession
import com.clipstudio.feature.editor.FaceRecoveryUiState
import com.clipstudio.feature.editor.MissingSourceScreenContent
import com.clipstudio.feature.editor.MissingSourceSession
import com.clipstudio.feature.editor.MissingSourceStage
import com.clipstudio.feature.editor.MissingSourceUiState
import com.clipstudio.feature.editor.ModelPickerDetour
import com.clipstudio.feature.editor.PermissionOutcome
import com.clipstudio.feature.editor.PermissionRecoveryScreenContent
import com.clipstudio.feature.editor.PermissionRecoverySession
import com.clipstudio.feature.editor.PermissionRecoveryUiState
import com.clipstudio.feature.editor.RecoveryMediaKind
import com.clipstudio.feature.editor.SourceTrim
import com.clipstudio.feature.editor.SpeechEditingSession
import com.clipstudio.feature.editor.SpeechSelection
import com.clipstudio.feature.editor.SpeechSentence
import com.clipstudio.feature.editor.SpeechTake
import com.clipstudio.feature.editor.TakeOrigin
import com.clipstudio.feature.editor.TakeStatus
import com.clipstudio.feature.editor.VoiceChoice
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the recovery section, entries 089 to 094.
 *
 * Every state is built from the real session object, so the screenshots show the real reason,
 * the real prior asset and the real trim of the clip. Nothing here is a drawing of a state: the
 * screens render the same sessions the unit tests exercise.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class EditorRecoveryScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  /** 089: the microphone was declined for good. The prior take is still in place. */
  @Test
  fun view_089_permissions() = capture("view_089_permissions.png") {
    surface {
      PermissionRecoveryScreenContent(uiState = permissions())
    }
  }

  /** 090: no clear face was found. The previous portrait is safe. */
  @Test
  fun view_090_noface() = capture("view_090_noface.png") {
    surface {
      FaceRecoveryScreenContent(uiState = noFace())
    }
  }

  /** 091: the original train video is unavailable and the trim is still known. */
  @Test
  fun view_091_missing() = capture("view_091_missing.png") {
    surface {
      MissingSourceScreenContent(uiState = missingSource())
    }
  }

  /** 094: the detour, with the sentence, the playhead and the working text on screen. */
  @Test
  fun view_094_demo() = capture("view_094_demo.png") {
    surface {
      DetourDemoScreenContent(uiState = detour())
    }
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

  @Composable
  private fun surface(content: @Composable () -> Unit) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .background(studioColors().canvas)
        .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20),
    ) {
      content()
    }
  }

  /**
   * The permission was declined for good, so only the Android settings page can change it.
   * The take that was recorded before is still in place.
   */
  private fun permissions(): PermissionRecoveryUiState = PermissionRecoveryUiState(
    session = PermissionRecoverySession(
      kind = RecoveryMediaKind.VOICE_WAV,
      outcome = PermissionOutcome.PERMANENTLY_DENIED,
      requested = true,
      canAskAgain = false,
      recheckedOnResume = true,
      idle = true,
      armedByNewTap = false,
      priorAssetPath = "takes/beat-2.wav",
      priorAssetLabel = "Beat 2 voiceover",
    ),
    clipTitle = "Solar after dark",
  )

  /**
   * The enrollment found no clear face. The portrait that was enrolled before is still usable.
   */
  private fun noFace(): FaceRecoveryUiState = FaceRecoveryUiState(
    session = FaceRecoverySession(
      reason = FaceFailureReason.NO_FACE_FOUND,
      previousPortraitPath = "enrollments/avatar/cropped_256.png",
      previousPortraitLabel = "Your saved portrait",
      requestedInClipContext = true,
      clipId = "solar",
    ),
    clipTitle = "Solar after dark",
  )

  /** The source of the clip is gone and the trim it carried is still known. */
  private fun missingSource(): MissingSourceUiState = MissingSourceUiState(
    session = MissingSourceSession(
      stage = MissingSourceStage.MISSING,
      missingUri = "file:///media/train.mp4",
      sourceTrim = SourceTrim(0L, 12_000L),
    ),
    clipTitle = "Solar after dark",
    missingSourceName = "train video",
  )

  /**
   * The detour of entry 094, taken from the third sentence of the story.
   *
   * The checkpoint, the session and the voice choice are the real ones: the sentence, the caret
   * and the playhead are the ones that have to survive the detour.
   */
  private fun detour(): DetourDemoUiState {
    val sentenceId = "sentence-3"
    val text = "At sunset, the train draws on stored energy."
    val editing = SpeechEditingSession(
      projectId = "solar",
      revision = 16,
      sentences = listOf(
        SpeechSentence(
          id = sentenceId,
          beatId = "beat-3",
          orderIndex = 2,
          captionText = text,
        ),
      ),
      takes = listOf(
        SpeechTake(
          id = "take-3",
          sentenceId = sentenceId,
          number = 1,
          captionText = text,
          audioDurationMs = 4_000L,
          origin = TakeOrigin.MANUAL,
          status = TakeStatus.READY,
          requestId = "render-solar",
          baseRevision = 16,
        ),
      ),
      activeTakeIds = mapOf(sentenceId to "take-3"),
      firstRenderTakeIds = mapOf(sentenceId to "take-3"),
      selection = SpeechSelection(sentenceId, 10, 19),
    )
    val checkpoint = ModelPickerDetour.checkpoint(
      session = editing,
      sentenceId = sentenceId,
      text = text,
      caretStart = 10,
      caretEnd = 19,
      playheadMs = 12_000L,
      requestId = "request-1",
    )
    return DetourDemoUiState(
      session = DetourDemoSession(
        requestId = "request-1",
        originRoute = "editor/solar",
        returnLabel = "Return to editor",
        session = editing,
        checkpoint = checkpoint,
        choice = VoiceChoice(
          projectId = "solar",
          revision = 16,
          activeVoiceId = "voice-maya",
          activeVoiceLabel = "Maya",
          savedCloneVoiceId = "voice-maya",
          savedCloneLabel = "Maya",
        ),
      ),
      timeLabel = "0:12.0",
    )
  }
}
