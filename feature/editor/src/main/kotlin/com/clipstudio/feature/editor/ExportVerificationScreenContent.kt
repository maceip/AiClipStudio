package com.clipstudio.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/**
 * The export verification surfaces of entries 113 to 117.
 *
 * Every surface here is stateless: it reads a session and sends intents. There is no chip, no
 * pill, no badge and no callout box. State is carried by typography, opacity, inline text, thin
 * lines and direct actions.
 *
 * The platform work is not in this file. No file is decoded here, no video is encoded here and no
 * gallery is written here: the screens turn these intents into that work.
 */

// ---- 113: check the exported file ----------------------------------------------------------------

/**
 * Everything the verification surface renders.
 */
data class ExportVerificationUiState(
  /** The rule model. Every decision about the checks belongs to it. */
  val session: ExportVerificationSession = ExportVerificationSession(),
  /** The operation of the checks that run. */
  val operation: OperationRecord? = null,
)

/**
 * Every decision the verification surface can offer.
 */
sealed interface ExportVerificationIntent {
  /** The person left the checks running in the background. */
  data object ContinueInBackground : ExportVerificationIntent

  /** The person opened the report of the finished checks. */
  data object OpenReport : ExportVerificationIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : ExportVerificationIntent
}

/**
 * Entry 113: check the exported file.
 *
 * The checks run one after the other and the previous file stays in place until they finish. The
 * screen says in plain words what is being checked.
 */
@Composable
fun ExportVerificationScreenContent(
  uiState: ExportVerificationUiState,
  onIntent: (ExportVerificationIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation ?: session.operation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("export_verification"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = verificationHeadline(session),
      style = StudioType.title,
      color = if (session.phase == ExportVerificationPhase.FAILED) colors.error else colors.ink,
      modifier = Modifier.testTag("export_verification_title"),
    )
    Text(
      text = verificationDetail(session),
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("export_verification_detail"),
    )

    if (session.previousFileKept) {
      Text(
        text = "Previous file kept until checks finish",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_verification_previous_file"),
      )
    }

    if (session.phase == ExportVerificationPhase.OPENING ||
      session.phase == ExportVerificationPhase.CHECKING
    ) {
      StudioTextAction(
        label = "Continue in background",
        onClick = { onIntent(ExportVerificationIntent.ContinueInBackground) },
        testTag = "export_verification_continue_in_background",
      )
    }

    if (session.phase == ExportVerificationPhase.PASSED) {
      StudioPrimaryAction(
        label = "Open the report",
        onClick = { onIntent(ExportVerificationIntent.OpenReport) },
        testTag = "export_verification_open_report",
      )
    }

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(ExportVerificationIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "export_verification_operation",
      )
    }
  }
}

/** The headline of the verification, in the words of the entry. */
private fun verificationHeadline(session: ExportVerificationSession): String = when (session.phase) {
  ExportVerificationPhase.IDLE -> "The export is still encoding."
  ExportVerificationPhase.OPENING -> "Opening encoded MP4"
  ExportVerificationPhase.CHECKING -> "Checking audio, duration and cut points"
  ExportVerificationPhase.PASSED -> "The file passed its checks."
  ExportVerificationPhase.FAILED -> session.failure ?: "The file did not pass its checks."
}

/** The line under the headline, in plain words. */
private fun verificationDetail(session: ExportVerificationSession): String = when (session.phase) {
  ExportVerificationPhase.IDLE -> "Nothing has been checked yet."
  ExportVerificationPhase.OPENING -> "The file is opened and decoded before anything is measured."
  ExportVerificationPhase.CHECKING ->
    "Tracks, duration, both sides of every visible cut and the last speech interval."
  ExportVerificationPhase.PASSED -> "The report lists what was measured and what is yours to judge."
  ExportVerificationPhase.FAILED -> "The file stays out of the gallery."
}

// ---- 114: separate checks from judgment ---------------------------------------------------------

/**
 * Everything the report surface renders.
 */
data class ExportReportUiState(
  /** The rule model. Every decision about the report belongs to it. */
  val report: ExportVerificationReport = ExportVerificationReport(),
  /** The name of the file the report was measured on. */
  val fileName: String = "",
  /** The operation of the work in flight. */
  val operation: OperationRecord? = null,
)

/**
 * Every decision the report surface can offer.
 */
sealed interface ExportReportIntent {
  /** The person opens the video. Only a file that passed its checks may be opened. */
  data object OpenVideo : ExportReportIntent

  /** The person wants to look at the sampled frames. */
  data object ReviewSampledFrames : ExportReportIntent

  /** The person asks for a gallery copy. It is a separate action from reading the report. */
  data object SaveGalleryCopy : ExportReportIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : ExportReportIntent
}

/**
 * Entry 114: separate checks from judgment.
 *
 * The measured facts are plain lines and the judgments a person has to make stay open. The report
 * never claims a perceived quality, and a gallery copy is a separate action.
 */
@Composable
fun ExportReportScreenContent(
  uiState: ExportReportUiState,
  onIntent: (ExportReportIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val report = uiState.report
  val record = uiState.operation

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("export_report"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    if (uiState.fileName.isNotEmpty()) {
      Text(
        text = uiState.fileName,
        style = StudioType.title,
        color = colors.ink,
        modifier = Modifier.testTag("export_report_file"),
      )
    }

    if (report.fileOpened) {
      Text(
        text = "MP4 opens · " + report.resolutionLabel,
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("export_report_opens"),
      )
    }
    if (report.checkPassed(VerificationCheck.TRACKS)) {
      Text(
        text = "Audio and video decoded",
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("export_report_tracks"),
      )
    }
    if (report.checkPassed(VerificationCheck.FINAL_SPEECH)) {
      Text(
        text = "Last sentence present",
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("export_report_final_speech"),
      )
    }

    StudioDivider()

    Text(
      text = "Watch to judge timing and lip sync",
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("export_report_human_header"),
    )
    report.humanReview.forEach { item ->
      Text(
        text = item,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_report_human_" + item.lowercase().replace(' ', '_')),
      )
    }
    Text(
      text = report.caveat,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("export_report_caveat"),
    )

    StudioPrimaryAction(
      label = "Open video",
      onClick = { onIntent(ExportReportIntent.OpenVideo) },
      enabled = report.canOpen,
      unavailableReason = if (report.canOpen) null else "The file has not passed its checks.",
      testTag = "export_report_open_video",
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Review sampled frames",
        onClick = { onIntent(ExportReportIntent.ReviewSampledFrames) },
        testTag = "export_report_review_frames",
      )
      StudioTextAction(
        label = "Save a copy",
        onClick = { onIntent(ExportReportIntent.SaveGalleryCopy) },
        testTag = "export_report_save_copy",
      )
    }

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(ExportReportIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "export_report_operation",
      )
    }
  }
}

/** True when the measured check passed. */
private fun ExportVerificationReport.checkPassed(check: VerificationCheck): Boolean =
  results.firstOrNull { it.check == check }?.passed == true

// ---- 115: review the actual boundaries ----------------------------------------------------------

/**
 * Everything the boundary review renders.
 */
data class BoundaryReviewUiState(
  /** The rule model. Every decision about the review belongs to it. */
  val session: BoundaryReviewSession = BoundaryReviewSession(),
  /** The operation of the work in flight. */
  val operation: OperationRecord? = null,
)

/**
 * Every decision the boundary review can offer.
 */
sealed interface BoundaryReviewIntent {
  /** The person looked at the sampled frames and accepted them. */
  data object Done : BoundaryReviewIntent

  /** The person wants the timing fixed. */
  data object FixTiming : BoundaryReviewIntent

  /** The person auditioned the audio around a join. */
  data class Audition(val atUs: Long) : BoundaryReviewIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : BoundaryReviewIntent
}

/**
 * Entry 115: review the actual boundaries.
 *
 * Every decoded sample is a line of its own, with the instant and what the file shows there.
 * The samples are compared with the composition plan, the graphic is checked at its entry and at
 * its exit, and the audio around the joins is auditioned.
 */
@Composable
fun BoundaryReviewScreenContent(
  uiState: BoundaryReviewUiState,
  onIntent: (BoundaryReviewIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("export_boundary_review"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    Text(
      text = "The sampled frames",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_boundary_review_title"),
    )

    session.samples.forEachIndexed { index, sample ->
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .testTag("export_boundary_sample_" + index),
        horizontalArrangement = Arrangement.spacedBy(StudioSpace.s8),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = formatBoundaryInstant(sample.atUs),
          style = StudioType.time,
          color = colors.muted,
        )
        Text(
          text = "·",
          style = StudioType.time,
          color = colors.divider,
        )
        Text(
          text = sample.label,
          style = StudioType.body,
          color = colors.ink,
        )
      }
    }

    if (session.openChecks.isNotEmpty()) {
      StudioDivider()
      Text(
        text = "Still to check: " + session.openChecks.joinToString(", ") + ".",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_boundary_review_open_checks"),
      )
    }

    StudioPrimaryAction(
      label = "Done",
      onClick = { onIntent(BoundaryReviewIntent.Done) },
      testTag = "export_boundary_review_done",
    )
    StudioTextAction(
      label = "Fix timing",
      onClick = { onIntent(BoundaryReviewIntent.FixTiming) },
      testTag = "export_boundary_review_fix_timing",
    )

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(BoundaryReviewIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "export_boundary_review_operation",
      )
    }
  }
}

/** The instant of a sample, for example "0:05.9". */
private fun formatBoundaryInstant(instantUs: Long): String {
  val tenths = instantUs / 100_000L
  val minutes = tenths / 600L
  val seconds = (tenths % 600L) / 10L
  return minutes.toString() + ":" + seconds.toString().padStart(2, '0') + "." + (tenths % 10L)
}

// ---- 116: keep a bad file out of the gallery ----------------------------------------------------

/**
 * Everything the quarantine surface renders.
 */
data class ExportQuarantineUiState(
  /** The rule model. Every decision about the quarantine belongs to it. */
  val session: ExportQuarantineSession = ExportQuarantineSession(),
  /** The operation of the work in flight. */
  val operation: OperationRecord? = null,
)

/**
 * Every decision the quarantine surface can offer.
 */
sealed interface ExportQuarantineIntent {
  /** The person asks for a new encode from the validated composition. */
  data object RetryExport : ExportQuarantineIntent

  /** The person wants to look at the last spoken line. */
  data object InspectFinalLine : ExportQuarantineIntent

  /** The person goes back to the render queue. */
  data object ReturnToRender : ExportQuarantineIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : ExportQuarantineIntent
}

/**
 * Entry 116: keep a bad file out of the gallery.
 *
 * The failed file is quarantined, so Watch, Save and Share are never offered for it. The project
 * and the last good video stay safe, and the retry encodes from the validated composition again.
 */
@Composable
fun ExportQuarantineScreenContent(
  uiState: ExportQuarantineUiState,
  onIntent: (ExportQuarantineIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val base = uiState.operation ?: session.operation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("export_quarantine"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = session.failureSentence,
      style = StudioType.title,
      color = colors.error,
      modifier = Modifier.testTag("export_quarantine_reason"),
    )
    Text(
      text = "Your project and last good video are safe.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("export_quarantine_reassurance"),
    )
    session.lastGoodPath?.let { path ->
      Text(
        text = "The last good video is kept: " + path.substringAfterLast('/'),
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_quarantine_last_good"),
      )
    }

    StudioPrimaryAction(
      label = "Retry export",
      onClick = { onIntent(ExportQuarantineIntent.RetryExport) },
      testTag = "export_quarantine_retry",
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Inspect final line",
        onClick = { onIntent(ExportQuarantineIntent.InspectFinalLine) },
        testTag = "export_quarantine_inspect_final_line",
      )
      StudioTextAction(
        label = "Return to Render",
        onClick = { onIntent(ExportQuarantineIntent.ReturnToRender) },
        testTag = "export_quarantine_return",
      )
    }

    if (base != null) {
      // The screen owns the primary Retry, so the record never offers a second one.
      StudioOperationPresenter(
        record = base.copy(allowedActions = base.allowedActions - OperationAction.RETRY),
        onAction = { action -> onIntent(ExportQuarantineIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "export_quarantine_operation",
      )
    }
  }
}

// ---- 117: check the last performance -------------------------------------------------------------

/**
 * Everything the last-performance surface renders.
 */
data class LastPerformanceUiState(
  /** The rule model. Every decision about the last line belongs to it. */
  val session: LastPerformanceSession = LastPerformanceSession(),
  /** The operation of the work in flight. */
  val operation: OperationRecord? = null,
)

/**
 * Every decision the last-performance surface can offer.
 */
sealed interface LastPerformanceIntent {
  /** The person asks for a new encode. */
  data object RetryExport : LastPerformanceIntent

  /** The person goes back to the project. */
  data object ReturnToProject : LastPerformanceIntent

  /** The person asks for the failed performance to be recorded again. */
  data object RetryFailedPerformance : LastPerformanceIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : LastPerformanceIntent
}

/**
 * Entry 117: check the last performance.
 *
 * The last spoken sample of the project is compared with the output. A complete source means only
 * the encoding runs again, and a failed generation means that sentence is repaired first.
 */
@Composable
fun LastPerformanceScreenContent(
  uiState: LastPerformanceUiState,
  onIntent: (LastPerformanceIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val base = uiState.operation ?: session.operation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("export_last_performance"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = session.sentenceText.ifEmpty { session.causeSentence },
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_last_performance_sentence"),
    )
    if (session.sentenceText.isNotEmpty()) {
      Text(
        text = session.causeSentence,
        style = StudioType.body,
        color = colors.muted,
        modifier = Modifier.testTag("export_last_performance_cause"),
      )
    }

    StudioPrimaryAction(
      label = "Retry export",
      onClick = { onIntent(LastPerformanceIntent.RetryExport) },
      enabled = session.repair == LastLineRepair.ENCODE_ONLY,
      unavailableReason = if (session.repair == LastLineRepair.ENCODE_ONLY) {
        null
      } else {
        "The last performance has to be recorded again first."
      },
      testTag = "export_last_performance_retry_export",
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Retry failed performance",
        onClick = { onIntent(LastPerformanceIntent.RetryFailedPerformance) },
        enabled = session.repair == LastLineRepair.REGENERATE_SENTENCE,
        testTag = "export_last_performance_retry_performance",
      )
    }

    StudioReturnAction(
      returnLabel = "Return to project",
      onReturn = { onIntent(LastPerformanceIntent.ReturnToProject) },
      testTag = "export_last_performance_return",
    )

    if (base != null) {
      // The screen owns the retry, so the record never offers a second one.
      StudioOperationPresenter(
        record = base.copy(allowedActions = base.allowedActions - OperationAction.RETRY),
        onAction = { action -> onIntent(LastPerformanceIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "export_last_performance_operation",
      )
    }
  }
}
