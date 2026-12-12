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
import com.clipstudio.feature.editor.BoundaryReviewScreenContent
import com.clipstudio.feature.editor.BoundaryReviewSession
import com.clipstudio.feature.editor.BoundaryReviewUiState
import com.clipstudio.feature.editor.CheckResult
import com.clipstudio.feature.editor.EncodedOutput
import com.clipstudio.feature.editor.ExportExpectation
import com.clipstudio.feature.editor.ExportQuarantineScreenContent
import com.clipstudio.feature.editor.ExportQuarantineSession
import com.clipstudio.feature.editor.ExportQuarantineUiState
import com.clipstudio.feature.editor.ExportReportScreenContent
import com.clipstudio.feature.editor.ExportReportUiState
import com.clipstudio.feature.editor.ExportVerificationCheck
import com.clipstudio.feature.editor.ExportVerificationReport
import com.clipstudio.feature.editor.ExportVerificationScreenContent
import com.clipstudio.feature.editor.ExportVerificationSession
import com.clipstudio.feature.editor.ExportVerificationUiState
import com.clipstudio.feature.editor.GraphicWindowCheck
import com.clipstudio.feature.editor.JoinAudition
import com.clipstudio.feature.editor.LastPerformanceScreenContent
import com.clipstudio.feature.editor.LastPerformanceSession
import com.clipstudio.feature.editor.LastPerformanceUiState
import com.clipstudio.feature.editor.PlannedBoundary
import com.clipstudio.feature.editor.VerificationCheck
import com.clipstudio.feature.editor.VerificationMeasurement
import com.clipstudio.feature.editor.VerificationReport
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the review and recovery section, entries 113 to 117.
 *
 * Every state is built from the real session object, so the screenshots show the real checks, the
 * real samples and the real quarantine of the exported file. Nothing here is a drawing of a state:
 * the screens render the same sessions the unit tests exercise.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class ExportVerificationScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  /** 113: the encoder finished, so the checks run while the previous file stays in place. */
  @Test
  fun view_113_verify() = capture("view_113_verify.png") {
    surface {
      ExportVerificationScreenContent(
        uiState = ExportVerificationUiState(session = checking()),
      )
    }
  }

  /** 114: the report, with the measured facts apart from the judgments a person has to make. */
  @Test
  fun view_114_report() = capture("view_114_report.png") {
    surface {
      ExportReportScreenContent(
        uiState = ExportReportUiState(report = report(), fileName = "Solar after dark.mp4"),
      )
    }
  }

  /** 115: the decoded samples on both sides of every visible cut, against the plan. */
  @Test
  fun view_115_frames() = capture("view_115_frames.png") {
    surface { BoundaryReviewScreenContent(uiState = BoundaryReviewUiState(session = reviewed())) }
  }

  /** 116: the output whose audio ends before the final line. It stays out of the gallery. */
  @Test
  fun view_116_badexport() = capture("view_116_badexport.png") {
    surface {
      ExportQuarantineScreenContent(
        uiState = ExportQuarantineUiState(session = quarantine()),
      )
    }
  }

  /** 117: the last performance, whose source plays to the end. */
  @Test
  fun view_117_lastline() = capture("view_117_lastline.png") {
    surface {
      LastPerformanceScreenContent(
        uiState = LastPerformanceUiState(session = lastPerformance()),
      )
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

  private val boundaries = listOf(0L, 2_000_000L, 6_000_000L, 7_000_000L, 12_000_000L, 24_500_000L)

  private fun expectation() = ExportExpectation(
    versionId = "version-2",
    revision = 17,
    durationUs = 24_500_000L,
    cutBoundariesUs = boundaries,
    finalSpeechEndUs = 24_500_000L,
  )

  private fun output() = EncodedOutput(
    path = "/exports/Solar after dark.mp4",
    versionId = "version-2",
    revision = 17,
    durationUs = 24_500_000L,
    hasVideoTrack = true,
    hasAudioTrack = true,
    cutBoundariesUs = boundaries,
    lastSpeechEndUs = 24_500_000L,
  )

  private fun session() = ExportVerificationSession(
    jobId = "export-version-2",
    projectId = "solar",
    versionId = "version-2",
    revision = 17,
    visibleCutsUs = listOf(6_000_000L, 12_000_000L),
    previousFilePath = "/exports/Solar yesterday.mp4",
    resolutionLabel = "1080 × 1920",
  )

  /** The session after the encoder reported success and the encoded file opened. */
  private fun checking(): ExportVerificationSession {
    val started = session().encoderFinished(output(), expectation())
    return started.applyMeasurement(
      VerificationMeasurement(
        jobId = started.jobId,
        projectId = started.projectId,
        versionId = started.versionId,
        revision = started.revision,
        filePath = started.candidatePath.orEmpty(),
        check = ExportVerificationCheck.OPENS,
        passed = true,
      ),
    )
  }

  /** The report of a file whose measured checks all passed. */
  private fun report(): ExportVerificationReport = ExportVerificationReport(
    projectId = "solar",
    report = VerificationReport(
      filePath = "/exports/Solar after dark.mp4",
      versionId = "version-2",
      revision = 17,
      results = listOf(
        CheckResult(VerificationCheck.TRACKS, true, "Audio and video tracks"),
        CheckResult(VerificationCheck.DURATION, true, "24.5 s"),
        CheckResult(VerificationCheck.CUT_BOUNDARIES, true, "0:06 and 0:12"),
        CheckResult(VerificationCheck.FINAL_SPEECH, true, "Sentence 6"),
      ),
    ),
    fileOpened = true,
    resolutionLabel = "1080 × 1920",
  )

  /** The review after every side of every visible cut was decoded. */
  private fun reviewed(): BoundaryReviewSession = BoundaryReviewSession(
    projectId = "solar",
    versionId = "version-2",
    revision = 17,
    filePath = "/exports/Solar after dark.mp4",
    plan = listOf(
      PlannedBoundary(atUs = 6_000_000L, beforeLabel = "Presenter", afterLabel = "Train and oval"),
      PlannedBoundary(atUs = 12_000_000L, beforeLabel = "Train and oval", afterLabel = "Presenter"),
    ),
    graphics = listOf(GraphicWindowCheck(entryUs = 2_000_000L, exitUs = 7_000_000L)),
    joins = listOf(JoinAudition(atUs = 6_000_000L), JoinAudition(atUs = 12_000_000L)),
  )
    .sampled(5_900_000L, "Presenter", 6_000_000L, before = true)
    .sampled(6_100_000L, "Train and oval", 6_000_000L, before = false)
    .sampled(11_900_000L, "Train and oval", 12_000_000L, before = true)
    .sampled(12_100_000L, "Presenter", 12_000_000L, before = false)

  /** The output whose audio ends before the final line. */
  private fun quarantine(): ExportQuarantineSession = ExportQuarantineSession(
    jobId = "export-version-2",
    projectId = "solar",
    versionId = "version-2",
    revision = 17,
    failedPath = "/exports/Solar after dark.mp4",
    failedCheck = VerificationCheck.FINAL_SPEECH,
    lastGoodPath = "/exports/Solar yesterday.mp4",
    validatedCompositionId = "composition-4",
    cleanPerformances = listOf("beat-1", "beat-2", "beat-3"),
  )

  /** The last performance of a project whose source plays to the end. */
  private fun lastPerformance(): LastPerformanceSession = LastPerformanceSession(
    jobId = "export-version-2",
    projectId = "solar",
    versionId = "version-2",
    revision = 17,
    sentenceId = "sentence-4",
    sentenceText = "Your ride home runs on stored daylight.",
    sourceSpeechEndUs = 24_500_000L,
    expectedSpeechEndUs = 24_500_000L,
    outputSpeechEndUs = 18_000_000L,
  )
}
