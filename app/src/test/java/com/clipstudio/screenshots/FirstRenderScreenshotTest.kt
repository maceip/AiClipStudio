package com.clipstudio.screenshots

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.FirstRenderScreenContent
import com.clipstudio.feature.editor.FirstRenderSession
import com.clipstudio.feature.editor.FirstRenderStep
import com.clipstudio.feature.editor.FirstRenderUiState
import com.clipstudio.feature.editor.PronunciationOverride
import com.clipstudio.feature.editor.RenderNotice
import com.clipstudio.feature.editor.SegmentStatus
import com.clipstudio.feature.editor.SpeechEditingSession
import com.clipstudio.feature.editor.SpeechSentence
import com.clipstudio.feature.editor.SpeechTake
import com.clipstudio.feature.editor.StartingLook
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
 * Roborazzi evidence for the First render section, entries 016 to 025.
 *
 * Every screenshot drives the real [FirstRenderScreenContent] with a state the pure sessions
 * produce, so the images show the screen the app actually renders.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class FirstRenderScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun view_016_listen() = capture("view_016_listen.png") {
    FirstRenderUiState(
      step = FirstRenderStep.LISTEN,
      render = begun(),
      speech = speech(),
      auditioningSentenceId = "sentence-1",
      returnLabel = "Return to your script",
    )
  }

  @Test
  fun view_017_pronounce() = capture("view_017_pronounce.png") {
    FirstRenderUiState(
      step = FirstRenderStep.PRONOUNCE,
      render = begun(),
      speech = speech().withPronunciation(
        PronunciationOverride(id = "pron-1", written = "7 PM", spoken = "seven P M"),
      ),
      writtenForm = "7 PM",
      spokenForm = "seven P M",
    )
  }

  @Test
  fun view_018_delivery() = capture("view_018_delivery.png") {
    FirstRenderUiState(
      step = FirstRenderStep.DELIVERY,
      render = begun().withDelivery(
        com.clipstudio.feature.editor.DeliveryDirective("sentence-2", com.clipstudio.feature.editor.DeliveryPace.SLOWER, pauseBeforeWord = "dark"),
      ),
      speech = speech(),
      deliveryDraft = com.clipstudio.feature.editor.DeliveryDirective(
        "sentence-2",
        com.clipstudio.feature.editor.DeliveryPace.SLOWER,
        pauseBeforeWord = "dark",
      ),
    )
  }

  @Test
  fun view_019_check() = capture("view_019_check.png") {
    FirstRenderUiState(
      step = FirstRenderStep.CHECK,
      render = begun(),
      speech = speech(),
      voice = voiceChoice(),
    )
  }

  @Test
  fun view_020_look() = capture("view_020_look.png") {
    FirstRenderUiState(
      step = FirstRenderStep.LOOK,
      render = begun().withLook(StartingLook("Home studio", "Vertical video", inheritedFromSaved = true)),
      speech = speech(),
      selectedBackground = "Home studio",
    )
  }

  @Test
  fun view_021_warning() = capture("view_021_warning.png") {
    FirstRenderUiState(
      step = FirstRenderStep.WARNING,
      render = begun().withNotice(
        RenderNotice(
          id = "breath",
          sentenceId = "sentence-2",
          text = "The second line may be hard to say in one breath.",
          blocking = false,
        ),
      ),
      speech = speech(),
    )
  }

  @Test
  fun view_022_render1() = capture("view_022_render1.png") {
    FirstRenderUiState(
      step = FirstRenderStep.RENDER1,
      render = begun(),
      speech = speech(),
      operation = OperationRecord(
        id = "render1",
        targetRevision = "1",
        phase = OperationPhase.PENDING,
        verb = "Animating the first sentence",
        measuredFraction = null,
      ),
    )
  }

  @Test
  fun view_023_partial() = capture("view_023_partial.png") {
    FirstRenderUiState(
      step = FirstRenderStep.PARTIAL,
      render = threeReady(),
      speech = speech(),
    )
  }

  @Test
  fun view_024_reveal() = capture("view_024_reveal.png") {
    FirstRenderUiState(
      step = FirstRenderStep.REVEAL,
      render = complete(),
      speech = speech(),
      playheadMs = 1_800L,
      controlsVisible = true,
    )
  }

  @Test
  fun view_025_verdict() = capture("view_025_verdict.png") {
    FirstRenderUiState(
      step = FirstRenderStep.VERDICT,
      render = complete().watched(),
      speech = speech(),
    )
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private fun capture(name: String, state: () -> FirstRenderUiState) {
    captureRoboImage("src/test/screenshots/$name") {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        FirstRenderScreenContent(uiState = state())
      }
    }
  }

  private val texts = listOf(
    "This train runs on sunshine.",
    "Even after dark.",
    "At noon, solar panels charge the batteries for later.",
    "At sunset, the train uses noon power.",
    "The sun is down.",
    "Your ride home runs on stored daylight.",
  )

  private fun begun(): FirstRenderSession =
    FirstRenderSession(projectId = "solar", revision = 1).begin(
      sentenceTexts = texts,
      creatorId = "creator_default",
      voiceId = "voice-maya",
      measuredTimingsMs = listOf(4_000L, 2_000L, 6_000L, 4_000L, 2_000L, 6_000L),
    )

  private fun threeReady(): FirstRenderSession {
    var session = begun()
    listOf(4_000L, 2_000L, 6_000L).forEachIndexed { index, duration ->
      session = session.completeSegment("render1-${index + 1}", "take-${index + 1}", duration).session
    }
    return session
  }

  private fun complete(): FirstRenderSession {
    var session = begun()
    listOf(4_000L, 2_000L, 6_000L, 4_000L, 2_000L, 6_000L).forEachIndexed { index, duration ->
      session = session.completeSegment("render1-${index + 1}", "take-${index + 1}", duration).session
    }
    return session
  }

  private fun speech(): SpeechEditingSession {
    val sentences = texts.mapIndexed { index, text ->
      SpeechSentence("sentence-${index + 1}", "beat-${index / 2 + 1}", index, text)
    }
    val durations = listOf(4_000L, 2_000L, 6_000L, 4_000L, 2_000L, 6_000L)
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
    )
  }

  private fun voiceChoice(): VoiceChoice = VoiceChoice(
    projectId = "solar",
    revision = 1,
    activeVoiceId = "voice-maya",
    activeVoiceLabel = "Maya Chen",
    savedCloneVoiceId = "voice-maya",
    savedCloneLabel = "Maya Chen",
  )

  private fun unused(): SegmentStatus = SegmentStatus.READY
}
