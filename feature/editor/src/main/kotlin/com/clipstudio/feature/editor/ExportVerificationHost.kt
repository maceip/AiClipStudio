package com.clipstudio.feature.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.theme.StudioSpace

/**
 * Which verification surface is on screen.
 *
 * The verification flow of entries 113 to 117 is one path: the checks, the report, the decoded
 * boundaries, the quarantined file and the last performance.
 */
enum class ExportVerificationStep {
  VERIFY,
  REPORT,
  FRAMES,
  QUARANTINE,
  LAST_LINE,
}

/**
 * Hosts the export verification surfaces of entries 113 to 117.
 *
 * The encoder finishing begins the checks; it never enables delivery on its own. A file that
 * failed a check stays quarantined here and Watch, Save and Share are never offered for it. No
 * file is decoded and nothing is encoded in this host: the sessions hold the measured facts a
 * host hands to them.
 */
@Composable
fun ExportVerificationHost(
  projectId: String = "",
  onBack: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var step by rememberSaveable { mutableStateOf(ExportVerificationStep.VERIFY) }
  var verification by remember { mutableStateOf(ExportVerificationSession(projectId = projectId)) }
  var boundary by remember { mutableStateOf(BoundaryReviewSession(projectId = projectId)) }

  Column(
    modifier = modifier
      .fillMaxSize()
      .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20)
      .testTag("export_verification_host"),
  ) {
    StudioReturnAction(
      returnLabel = if (step == ExportVerificationStep.VERIFY) {
        "Return to Render"
      } else {
        "Back to the checks"
      },
      onReturn = {
        if (step == ExportVerificationStep.VERIFY) onBack() else step = ExportVerificationStep.VERIFY
      },
      testTag = "export_verification_host_return",
    )

    when (step) {
      ExportVerificationStep.VERIFY -> ExportVerificationScreenContent(
        uiState = ExportVerificationUiState(session = verification),
        onIntent = { intent ->
          when (intent) {
            ExportVerificationIntent.OpenReport -> step = ExportVerificationStep.REPORT
            ExportVerificationIntent.ContinueInBackground -> onBack()
            else -> Unit
          }
        },
      )

      ExportVerificationStep.REPORT -> ExportReportScreenContent(
        uiState = ExportReportUiState(),
        onIntent = { intent ->
          when (intent) {
            ExportReportIntent.ReviewSampledFrames -> step = ExportVerificationStep.FRAMES
            ExportReportIntent.OpenVideo -> onBack()
            else -> Unit
          }
        },
      )

      ExportVerificationStep.FRAMES -> BoundaryReviewScreenContent(
        uiState = BoundaryReviewUiState(session = boundary),
        onIntent = { intent ->
          when (intent) {
            BoundaryReviewIntent.Done -> step = ExportVerificationStep.REPORT
            BoundaryReviewIntent.FixTiming -> onBack()
            else -> Unit
          }
        },
      )

      ExportVerificationStep.QUARANTINE -> ExportQuarantineScreenContent(
        uiState = ExportQuarantineUiState(),
        onIntent = { intent ->
          when (intent) {
            ExportQuarantineIntent.InspectFinalLine -> step = ExportVerificationStep.LAST_LINE
            ExportQuarantineIntent.ReturnToRender -> onBack()
            ExportQuarantineIntent.RetryExport -> step = ExportVerificationStep.VERIFY
            else -> Unit
          }
        },
      )

      ExportVerificationStep.LAST_LINE -> LastPerformanceScreenContent(
        uiState = LastPerformanceUiState(),
        onIntent = { intent ->
          when (intent) {
            LastPerformanceIntent.ReturnToProject -> onBack()
            LastPerformanceIntent.RetryExport -> step = ExportVerificationStep.VERIFY
            else -> Unit
          }
        },
      )
    }
  }
}
