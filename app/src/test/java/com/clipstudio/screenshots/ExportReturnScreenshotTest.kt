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
import com.clipstudio.feature.editor.AlignedWord
import com.clipstudio.feature.editor.CaptionCue
import com.clipstudio.feature.editor.EditEngine
import com.clipstudio.feature.editor.EncodedOutput
import com.clipstudio.feature.editor.ExportConfig
import com.clipstudio.feature.editor.ExportDecisionContent
import com.clipstudio.feature.editor.ExportExpectation
import com.clipstudio.feature.editor.ExportReturnScreenContent
import com.clipstudio.feature.editor.ExportReturnUiState
import com.clipstudio.feature.editor.ExportSession
import com.clipstudio.feature.editor.FrameRate
import com.clipstudio.feature.editor.ProjectState
import com.clipstudio.feature.editor.SpeechAlignment
import com.clipstudio.feature.editor.SpeechSegment
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the export and return section, entries 068 to 073.
 *
 * Every state is built from the real session, so the screenshots show the measured duration,
 * the measured cut boundaries and the real checks of the file.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class ExportReturnScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  // The sheet renders in its own window, so this captures the sheet's content on the sheet
  // surface with the sheet's own padding: what the modal bottom sheet shows above the insets.
  @Test
  fun view_068_export() = capture("view_068_export.png") {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .background(studioColors().surface)
        .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20),
    ) {
      ExportDecisionContent(uiState = state(opened()))
    }
  }

  @Test
  fun view_069_encode() = capture("view_069_encode.png") {
    ExportReturnScreenContent(uiState = state(encoding()))
  }

  @Test
  fun view_069_encode_failed_check() = capture("view_069_encode_failed_check.png") {
    ExportReturnScreenContent(uiState = state(missingFinalSpeech()))
  }

  @Test
  fun view_070_ready() = capture("view_070_ready.png") {
    ExportReturnScreenContent(uiState = state(verified()))
  }

  @Test
  fun view_071_saved() = capture("view_071_saved.png") {
    ExportReturnScreenContent(uiState = state(saved()))
  }

  @Test
  fun view_072_share() = capture("view_072_share.png") {
    ExportReturnScreenContent(uiState = state(sharing()))
  }

  @Test
  fun view_073_watch() = capture("view_073_watch.png") {
    ExportReturnScreenContent(uiState = state(watching()))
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

  private fun state(session: ExportSession): ExportReturnUiState = ExportReturnUiState(
    step = session.step,
    session = session,
    clipTitle = "Solar after dark",
    copyName = "Solar after dark.mp4",
  )

  /** The sheet is open over the selected version. Nothing is queued by opening it. */
  private fun opened(): ExportSession {
    val projectState = project()
    val expectation = ExportExpectation(
      versionId = "solar",
      revision = projectState.revision,
      durationUs = projectState.durationUs,
      cutBoundariesUs = projectState.cutBoundaries,
      finalSpeechEndUs = projectState.durationUs,
      frameRate = FrameRate(30),
    )
    return ExportSession(
      projectId = "solar",
      config = ExportConfig(versionId = "solar"),
      expectation = expectation,
    ).openSheet(ExportConfig(versionId = "solar"), expectation)
  }

  /** The job is queued. Success is never shown on enqueue. */
  private fun encoding(): ExportSession = opened().startExport()

  /** The encoder reported success, the file passed every check. */
  private fun verified(): ExportSession = encode(lastSpeechEnd = true)

  /** The encoder reported success, but the final spoken words are missing from the file. */
  private fun missingFinalSpeech(): ExportSession = encode(lastSpeechEnd = false)

  private fun encode(lastSpeechEnd: Boolean): ExportSession {
    val opened = opened()
    val expectation = opened.expectation ?: return opened
    val output = EncodedOutput(
      path = "exports/solar-r16.mp4",
      versionId = expectation.versionId,
      revision = expectation.revision,
      durationUs = expectation.durationUs,
      hasVideoTrack = true,
      hasAudioTrack = true,
      cutBoundariesUs = expectation.cutBoundariesUs,
      lastSpeechEndUs = if (lastSpeechEnd) expectation.finalSpeechEndUs else null,
    )
    return opened
      .startExport()
      .encoderFinished("export-" + opened.config.key, output)
      .verify()
  }

  /** The gallery write was finalized, so only now is the copy reported. */
  private fun saved(): ExportSession = verified()
    .beginGallerySave("Solar after dark.mp4")
    .completeGallerySave("content://media/external/video/media/42")

  /** The share sheet is open. Nothing was sent. */
  private fun sharing(): ExportSession = verified().openShare()

  /** Playback starts from the exported file. */
  private fun watching(): ExportSession = verified().watchExport(positionMs = 3_000L)

  /**
   * The project of the fixture.
   *
   * The sentences are the six of the story, the word alignment belongs to the third of them and
   * every sentence carries a caption. The retime moves the fifth sentence to 4.5 s, so the
   * version measures 24.5 s and its cut boundaries are 0, 2, 6, 7, 12, 16.5 and 24.5 s.
   */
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
    val words = listOf(
      "At" to (7_000_000L to 7_500_000L),
      "noon," to (7_500_000L to 8_200_000L),
      "solar" to (8_200_000L to 9_100_000L),
      "panels" to (9_100_000L to 9_900_000L),
      "charge" to (9_900_000L to 10_700_000L),
      "the" to (10_700_000L to 11_000_000L),
      "batteries" to (11_000_000L to 11_600_000L),
      "for" to (11_600_000L to 11_800_000L),
      "later." to (11_800_000L to 12_000_000L),
    ).map { (text, range) -> AlignedWord("sentence-3", text, range.first, range.second) }

    val projectState = ProjectState(
      projectId = "solar",
      revision = 16,
      speech = speech,
      assets = emptyList(),
      alignment = SpeechAlignment(words),
      captionText = texts.mapIndexed { index, text -> "sentence-" + index to text }.toMap(),
      captions = speech.map { segment ->
        CaptionCue(
          id = "cue-" + segment.sentenceId,
          sentenceId = segment.sentenceId,
          text = texts[segment.sentenceId.removePrefix("sentence-").toInt()],
          startUs = segment.startUs,
          endUs = segment.endUs,
        )
      },
    )

    // The fifth sentence is the one that is retimed, so the version measures 24.5 s.
    return EditEngine.retime(projectState, "sentence-4", 4_500_000L, "sentence-4-take-2")
  }
}
