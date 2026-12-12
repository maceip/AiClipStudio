package com.clipstudio.screenshots

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.AlignedWord
import com.clipstudio.feature.editor.CaptionCue
import com.clipstudio.feature.editor.DependencyCheck
import com.clipstudio.feature.editor.EditEngine
import com.clipstudio.feature.editor.Graphic
import com.clipstudio.feature.editor.GraphicKind
import com.clipstudio.feature.editor.PresenterLayout
import com.clipstudio.feature.editor.ProjectState
import com.clipstudio.feature.editor.RenderVersion
import com.clipstudio.feature.editor.SecondRenderScreenContent
import com.clipstudio.feature.editor.SecondRenderSession
import com.clipstudio.feature.editor.SecondRenderStep
import com.clipstudio.feature.editor.SecondRenderUiState
import com.clipstudio.feature.editor.Shot
import com.clipstudio.feature.editor.SourceAsset
import com.clipstudio.feature.editor.SpeechAlignment
import com.clipstudio.feature.editor.SpeechSegment
import com.clipstudio.feature.editor.TimeRange
import com.clipstudio.feature.editor.VersionStatus
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the second render section, entries 062 to 067.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class SecondRenderScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun view_062_revision() = capture("view_062_revision.png") {
    SecondRenderUiState(step = SecondRenderStep.REVISION, session = session())
  }

  @Test
  fun view_063_render2() = capture("view_063_render2.png") {
    SecondRenderUiState(step = SecondRenderStep.RENDER2, session = session().beginRender2("render2-1"))
  }

  @Test
  fun view_064_second() = capture("view_064_second.png") {
    SecondRenderUiState(step = SecondRenderStep.SECOND, session = rendered())
  }

  // Roborazzi reserves a file name that ends in _compare, so the golden carries the entry's name.
  @Test
  fun view_065_compare_moments() = capture("view_065_compare_versions.png") {
    SecondRenderUiState(step = SecondRenderStep.COMPARE, session = rendered())
  }

  @Test
  fun view_066_original() = capture("view_066_original.png") {
    SecondRenderUiState(step = SecondRenderStep.ORIGINAL, session = rendered())
  }

  @Test
  fun view_067_another() = capture("view_067_another.png") {
    SecondRenderUiState(step = SecondRenderStep.ANOTHER, session = rendered().beginFork("version-2"))
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private fun capture(name: String, state: () -> SecondRenderUiState) {
    captureRoboImage("src/test/screenshots/" + name) {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        SecondRenderScreenContent(uiState = state())
      }
    }
  }

  private val train = SourceAsset("train.mov", 45_000_000L, "sha256:train")

  /** Render 1: six sentences, twenty-four seconds, measured from the audio. */
  private fun render1State(): ProjectState {
    val texts = listOf(
      "This train runs on sunshine.",
      "Even after dark.",
      "At noon, solar panels charge the batteries for later.",
      "At sunset, the train uses noon power.",
      "The sun is down.",
      "Your ride home runs on stored daylight.",
    )
    val durations = listOf(4_000_000L, 2_000_000L, 6_000_000L, 4_000_000L, 2_000_000L, 6_000_000L)
    var cursor = 0L
    val speech = texts.mapIndexed { index, _ ->
      val segment = SpeechSegment(
        "sentence-" + (index + 1),
        "sentence-" + (index + 1) + "-take-1",
        cursor,
        cursor + durations[index],
      )
      cursor += durations[index]
      segment
    }
    val words = listOf(
      "At" to (6_000_000L to 6_400_000L),
      "noon," to (6_400_000L to 7_000_000L),
      "solar" to (7_000_000L to 8_000_000L),
      "panels" to (8_000_000L to 9_000_000L),
      "charge" to (9_000_000L to 10_000_000L),
      "the" to (10_000_000L to 10_500_000L),
      "batteries" to (10_500_000L to 11_500_000L),
      "for" to (11_500_000L to 11_700_000L),
      "later." to (11_700_000L to 12_000_000L),
    ).map { (text, range) -> AlignedWord("sentence-3", text, range.first, range.second) }

    return ProjectState(
      projectId = "solar",
      revision = 16,
      speech = speech,
      assets = emptyList(),
      alignment = SpeechAlignment(words),
      captionText = texts.mapIndexed { index, text -> "sentence-" + (index + 1) to text }.toMap(),
      captions = speech.map { segment ->
        CaptionCue(
          id = "cue-" + segment.sentenceId,
          sentenceId = segment.sentenceId,
          text = texts[segment.sentenceId.removePrefix("sentence-").toInt() - 1],
          startUs = segment.startUs,
          endUs = segment.endUs,
        )
      },
    )
  }

  /** The working version: a new take, one cutaway and one headline. Twenty-four and a half seconds. */
  private fun workingState(): ProjectState {
    val first = render1State()
    val retimed = EditEngine.retime(first, "sentence-4", 4_500_000L, "sentence-4-take-2")
    return retimed.copy(
      revision = 17,
      assets = listOf(train),
      captionText = retimed.captionText + ("sentence-4" to "At sunset, the train draws on stored energy."),
      shots = listOf(
        Shot(
          id = "shot-train",
          assetId = "train.mov",
          source = TimeRange(23_000_000L, 29_000_000L),
          destination = TimeRange(6_000_000L, 12_000_000L),
          layout = PresenterLayout.OVAL,
        ),
      ),
      graphics = listOf(
        Graphic(
          id = "graphic-lower-third",
          kind = GraphicKind.LOWER_THIRD,
          text = "Solar after dark",
          range = TimeRange(2_000_000L, 7_000_000L),
        ),
      ),
    )
  }

  private fun session(): SecondRenderSession = SecondRenderSession(
    projectId = "solar",
    working = workingState(),
    versions = listOf(
      RenderVersion(
        id = "version-1",
        revision = 16,
        requestId = "render1",
        state = render1State(),
        status = VersionStatus.PLAYABLE,
      ),
    ),
    activeVersionId = "version-1",
    creatorId = "maya",
  )

  /** The same project once version 2 has been rendered and every dependency has passed. */
  private fun rendered(): SecondRenderSession {
    val started = session().beginRender2("render2-1")
    val checked = started.version("version-2")!!.recomposited.fold(started) { acc, assetId ->
      acc.recordCheck(DependencyCheck(assetId, true))
    }
    return checked.completeRender2("render2-1")
  }
}
