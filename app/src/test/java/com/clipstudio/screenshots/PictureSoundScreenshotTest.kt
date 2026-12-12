package com.clipstudio.screenshots

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.AlignedWord
import com.clipstudio.feature.editor.AspectRatio
import com.clipstudio.feature.editor.CaptionCue
import com.clipstudio.feature.editor.EditActor
import com.clipstudio.feature.editor.Framing
import com.clipstudio.feature.editor.Graphic
import com.clipstudio.feature.editor.GraphicKind
import com.clipstudio.feature.editor.ImportState
import com.clipstudio.feature.editor.ImportPhase
import com.clipstudio.feature.editor.OutfitScope
import com.clipstudio.feature.editor.PictureSoundScreenContent
import com.clipstudio.feature.editor.PictureSoundSession
import com.clipstudio.feature.editor.PictureSoundStep
import com.clipstudio.feature.editor.PictureSoundUiState
import com.clipstudio.feature.editor.PresenterLayout
import com.clipstudio.feature.editor.ProjectState
import com.clipstudio.feature.editor.SourceAsset
import com.clipstudio.feature.editor.SpeechAlignment
import com.clipstudio.feature.editor.SpeechSegment
import com.clipstudio.feature.editor.Timebase
import com.clipstudio.feature.editor.TimeRange
import com.clipstudio.feature.editor.TransitionKind
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the picture and sound section, entries 036 to 061.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class PictureSoundScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun view_036_visual() = capture("view_036_visual.png") {
    PictureSoundUiState(step = PictureSoundStep.VISUAL, session = session().select("sentence-3", 0, 53))
  }

  @Test
  fun view_037_source() = capture("view_037_source.png") {
    PictureSoundUiState(step = PictureSoundStep.SOURCE, session = session().select("sentence-3", 0, 53))
  }

  @Test
  fun view_038_import() = capture("view_038_import.png") {
    PictureSoundUiState(
      step = PictureSoundStep.IMPORT,
      session = session().select("sentence-3", 0, 53).beginImport().beginCopy(fraction = 0.4f),
    )
  }

  @Test
  fun view_039_capture() = capture("view_039_capture.png") {
    PictureSoundUiState(step = PictureSoundStep.CAPTURE, session = session().select("sentence-3", 0, 53))
  }

  @Test
  fun view_040_generate() = capture("view_040_generate.png") {
    PictureSoundUiState(
      step = PictureSoundStep.GENERATE,
      session = session().select("sentence-3", 0, 53).copy(generationAvailable = false),
    )
  }

  @Test
  fun view_041_trim() = capture("view_041_trim.png") {
    PictureSoundUiState(step = PictureSoundStep.TRIM, session = trimmed())
  }

  @Test
  fun view_042_place() = capture("view_042_place.png") {
    PictureSoundUiState(step = PictureSoundStep.PLACE, session = trimmed().previewPlacement("place-017"))
  }

  @Test
  fun view_043_snap() = capture("view_043_snap.png") {
    PictureSoundUiState(step = PictureSoundStep.SNAP, session = trimmed())
  }

  @Test
  fun view_044_presenter() = capture("view_044_presenter.png") {
    PictureSoundUiState(step = PictureSoundStep.PRESENTER, session = placed())
  }

  @Test
  fun view_045_hide() = capture("view_045_hide.png") {
    PictureSoundUiState(step = PictureSoundStep.HIDE, session = placed())
  }

  @Test
  fun view_046_layouts() = capture("view_046_layouts.png") {
    PictureSoundUiState(step = PictureSoundStep.LAYOUTS, session = placed())
  }

  @Test
  fun view_047_position() = capture("view_047_position.png") {
    PictureSoundUiState(step = PictureSoundStep.POSITION, session = placed())
  }

  @Test
  fun view_048_mix() = capture("view_048_mix.png") {
    PictureSoundUiState(step = PictureSoundStep.MIX, session = placed())
  }

  @Test
  fun view_049_sound() = capture("view_049_sound.png") {
    PictureSoundUiState(step = PictureSoundStep.SOUND, session = placed().setSourceGain(0.12f))
  }

  @Test
  fun view_050_transition() = capture("view_050_transition.png") {
    PictureSoundUiState(step = PictureSoundStep.TRANSITION, session = placed())
  }

  @Test
  fun view_051_reviewcut() = capture("view_051_reviewcut.png") {
    PictureSoundUiState(step = PictureSoundStep.REVIEWCUT, session = placed().seek(12_000_000L))
  }

  @Test
  fun view_052_outfit() = capture("view_052_outfit.png") {
    PictureSoundUiState(step = PictureSoundStep.OUTFIT, session = placed())
  }

  @Test
  fun view_053_scope() = capture("view_053_scope.png") {
    PictureSoundUiState(
      step = PictureSoundStep.SCOPE,
      session = placed().chooseOutfit("rust-canvas", OutfitScope.ALL_PRESENTER_SHOTS),
    )
  }

  @Test
  fun view_054_graphic() = capture("view_054_graphic.png") {
    PictureSoundUiState(
      step = PictureSoundStep.GRAPHIC,
      session = placed().writeGraphic("Solar after dark", "Maya Chen · Transit"),
    )
  }

  @Test
  fun view_055_style() = capture("view_055_style.png") {
    PictureSoundUiState(step = PictureSoundStep.STYLE, session = withHeadline())
  }

  @Test
  fun view_056_ticker() = capture("view_056_ticker.png") {
    PictureSoundUiState(step = PictureSoundStep.TICKER, session = placed().writeTicker("Evening service · Solar storage"))
  }

  @Test
  fun view_057_gtime() = capture("view_057_gtime.png") {
    PictureSoundUiState(step = PictureSoundStep.GTIME, session = withHeadline())
  }

  @Test
  fun view_058_linked() = capture("view_058_linked.png") {
    PictureSoundUiState(step = PictureSoundStep.LINKED, session = withHeadline())
  }

  @Test
  fun view_059_captions() = capture("view_059_captions.png") {
    PictureSoundUiState(step = PictureSoundStep.CAPTIONS, session = placed())
  }

  @Test
  fun view_060_captiontext() = capture("view_060_captiontext.png") {
    PictureSoundUiState(
      step = PictureSoundStep.CAPTIONTEXT,
      session = placed().writeCaption("At sunset, the train draws on stored energy."),
    )
  }

  @Test
  fun view_061_frame() = capture("view_061_frame.png") {
    PictureSoundUiState(
      step = PictureSoundStep.FRAME,
      session = placed().setFraming(Framing(AspectRatio.NINE_SIXTEEN, followFace = true)),
    )
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private fun capture(name: String, state: () -> PictureSoundUiState) {
    captureRoboImage("src/test/screenshots/" + name) {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        PictureSoundScreenContent(uiState = state())
      }
    }
  }

  private fun trimmed(): PictureSoundSession =
    session()
      .select("sentence-3", 0, 53)
      .beginImport()
      .completeImport(train, "train.mov")
      .chooseSourceSeconds(23_000_000L, 29_000_000L)

  private fun placed(): PictureSoundSession = trimmed().previewPlacement("place-017").apply()

  private fun withHeadline(): PictureSoundSession =
    placed().writeGraphic("Solar after dark", "Maya Chen · Transit").addLowerThird(2_000_000L, 7_000_000L)

  private val train = SourceAsset("train.mov", 45_000_000L, "sha256:train")

  private fun session(): PictureSoundSession = PictureSoundSession(
    projectId = "solar",
    state = project(),
    actor = EditActor.CREATOR,
  )

  private fun project(): ProjectState {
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
}
