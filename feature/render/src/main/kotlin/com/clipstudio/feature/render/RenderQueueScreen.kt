package com.clipstudio.feature.render

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.clipstudio.core.designsystem.components.StudioDestructiveAction
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioRow
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.icons.StudioGlyph
import com.clipstudio.core.designsystem.icons.StudioGlyphs
import com.clipstudio.core.designsystem.icons.StudioIcon
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.ExportJobRecord

/**
 * The Render surface: entries 078, 079, 086, 087, 088 and 093.
 *
 * The screen is a pure function of [RenderQueueUiState]. There is no chip, no badge, no status
 * pill and no callout box: a job shows its title, its version and revision, one line of state
 * and direct actions, and a slow action is shown by the one shared operation presenter.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenderQueueScreenContent(
  uiState: RenderQueueUiState,
  onIntent: (RenderQueueIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
      .testTag("render_queue_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    when (uiState.step) {
      RenderQueueStep.QUEUE -> QueueState(uiState, onIntent)
      RenderQueueStep.JOB -> JobState(uiState, onIntent)
      RenderQueueStep.FAILED -> FailedState(uiState, onIntent)
      RenderQueueStep.CANCEL -> CancelState(uiState, onIntent)
      RenderQueueStep.RESUME -> ResumeState(uiState, onIntent)
      RenderQueueStep.GONE -> GoneState(uiState, onIntent)
    }
  }
}

// ---- 078: find ongoing work ----------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueueState(uiState: RenderQueueUiState, onIntent: (RenderQueueIntent) -> Unit) {
  val colors = studioColors()

  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = "Render",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier
        .weight(1f)
        .testTag("queue_title"),
    )
    StudioIconButton(
      glyph = StudioGlyphs.byName.getValue("settings"),
      label = "Settings",
      onClick = { onIntent(RenderQueueIntent.OpenSettings) },
      testTag = "queue_settings",
    )
  }

  if (uiState.message != null) {
    Text(
      text = uiState.message,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("queue_message"),
    )
  }

  // The latest finished video is the one thing the person came for, so it is the one primary
  // action of this view.
  val latest = uiState.latestDeliverable()
  if (latest != null) {
    StudioPrimaryAction(
      label = "Open the latest playable video",
      onClick = { onIntent(RenderQueueIntent.OpenResult(latest.id)) },
      testTag = "queue_open_latest",
    )
  }

  JobGroup(
    title = "Active",
    records = uiState.active,
    uiState = uiState,
    onIntent = onIntent,
    testTag = "group_active",
  )
  JobGroup(
    title = "Failed",
    records = uiState.failed,
    uiState = uiState,
    onIntent = onIntent,
    testTag = "group_failed",
  )
  JobGroup(
    title = "Completed",
    records = uiState.completed,
    uiState = uiState,
    onIntent = onIntent,
    testTag = "group_completed",
  )
  JobGroup(
    title = "Stopped",
    records = uiState.stopped,
    uiState = uiState,
    onIntent = onIntent,
    testTag = "group_stopped",
  )

  if (uiState.active.isEmpty() && uiState.failed.isEmpty() && uiState.completed.isEmpty() && uiState.stopped.isEmpty()) {
    Text(
      text = "No export has run yet.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("queue_empty"),
    )
  }

  StudioDivider()

  val subject = uiState.subject()
  if (subject != null) {
    // The export waits for a missing sentence, and the reason sits right above the action.
    if (uiState.exportBlocked(subject)) {
      Text(
        text = subject.skippedSentenceIds.joinToString { sentenceLabel(it) } + " is missing. The export waits for it.",
        style = StudioType.helper,
        color = colors.warning,
        modifier = Modifier.testTag("queue_export_blocked"),
      )
    }
    StudioTextAction(
      label = "Check the export",
      onClick = { onIntent(RenderQueueIntent.CheckTheExport) },
      enabled = !uiState.exportBlocked(subject),
      testTag = "queue_check_export",
    )
    StudioTextAction(
      label = "Project history",
      onClick = { onIntent(RenderQueueIntent.ProjectHistory) },
      testTag = "queue_project_history",
    )
  }
  StudioTextAction(
    label = "Back to Spark",
    onClick = { onIntent(RenderQueueIntent.BackToSpark) },
    testTag = "queue_back_to_spark",
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobGroup(
  title: String,
  records: List<ExportJobRecord>,
  uiState: RenderQueueUiState,
  onIntent: (RenderQueueIntent) -> Unit,
  testTag: String,
) {
  val colors = studioColors()
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
    Text(
      text = title,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag(testTag + "_title"),
    )
    records.forEach { record ->
      JobRow(
        record = record,
        operation = uiState.operationFor(record.id),
        onIntent = onIntent,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobRow(
  record: ExportJobRecord,
  operation: com.clipstudio.core.model.OperationRecord?,
  onIntent: (RenderQueueIntent) -> Unit,
) {
  val colors = studioColors()
  StudioRow(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("job_row_" + record.id),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
    ) {
      Text(
        text = record.projectTitle,
        style = StudioType.script,
        color = colors.ink,
        modifier = Modifier
          .clickable { onIntent(RenderQueueIntent.OpenJob(record.id)) }
          .testTag("job_title_" + record.id),
      )
      Text(
        text = record.versionLabel + " \u00b7 revision " + record.revision,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("job_revision_" + record.id),
      )
      Text(
        text = stateLine(record),
        style = StudioType.helper,
        color = stateColor(record),
        modifier = Modifier.testTag("job_state_" + record.id),
      )
      if (record.completedSentenceIds.isNotEmpty()) {
        Text(
          text = savedSentencesLabel(record.completedSentenceIds.size),
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("job_sentences_" + record.id),
        )
      }
      if (record.isCompleted && !record.isDeliverable) {
        Text(
          text = "The file was not written yet.",
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("job_no_file_" + record.id),
        )
      }
      StudioOperationPresenter(
        record = operation,
        onAction = { action -> onIntent(RenderQueueIntent.Operation(record.id, action)) },
        placement = OperationPlacement.BENEATH_QUEUE_ITEM,
        testTag = "job_operation_" + record.id,
      )
      FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
        when {
          record.isActive -> {
            StudioTextAction(
              label = "Resume job",
              onClick = { onIntent(RenderQueueIntent.AskResume(record.id)) },
              testTag = "job_resume_" + record.id,
            )
            StudioTextAction(
              label = "Stop job",
              onClick = { onIntent(RenderQueueIntent.AskStop(record.id)) },
              testTag = "job_stop_" + record.id,
            )
          }
          record.isFailed -> {
            StudioTextAction(
              label = "Review failure",
              onClick = { onIntent(RenderQueueIntent.ReviewFailure(record.id)) },
              testTag = "job_review_" + record.id,
            )
          }
          record.isCompleted -> {
            StudioTextAction(
              label = "Open result",
              onClick = { onIntent(RenderQueueIntent.OpenResult(record.id)) },
              enabled = record.isDeliverable,
              testTag = "job_result_" + record.id,
            )
          }
        }
        // Removing the record from the list is its own decision: the project stays.
        StudioDestructiveAction(
          label = "Remove from this list",
          onClick = { onIntent(RenderQueueIntent.RemoveRecord(record.id)) },
          testTag = "job_remove_" + record.id,
        )
      }
    }
  }
}

// ---- 079: open the exact job ---------------------------------------------------------------------

@Composable
private fun JobState(uiState: RenderQueueUiState, onIntent: (RenderQueueIntent) -> Unit) {
  val colors = studioColors()
  val record = uiState.selected ?: return

  // Back leads to Render.
  StudioReturnAction(
    returnLabel = "Back to Render",
    onReturn = { onIntent(RenderQueueIntent.BackToRender) },
    testTag = "job_back",
  )

  Text(
    text = record.projectTitle,
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("job_detail_title"),
  )
  Text(
    text = record.versionLabel + " \u00b7 revision " + record.revision,
    style = StudioType.body,
    color = colors.muted,
    modifier = Modifier.testTag("job_detail_revision"),
  )
  Text(
    text = stateLine(record),
    style = StudioType.body,
    color = stateColor(record),
    modifier = Modifier.testTag("job_detail_state"),
  )

  when {
    record.isDeliverable -> StudioPrimaryAction(
      label = "Watch result",
      onClick = { onIntent(RenderQueueIntent.OpenResult(record.id)) },
      testTag = "job_detail_watch",
    )
    record.isFailed -> StudioPrimaryAction(
      label = "Review failure",
      onClick = { onIntent(RenderQueueIntent.ReviewFailure(record.id)) },
      testTag = "job_detail_review",
    )
    // A job that is still running belongs to the queue, so it goes back there.
    record.isActive -> StudioPrimaryAction(
      label = "Still running",
      onClick = { onIntent(RenderQueueIntent.BackToRender) },
      testTag = "job_detail_running",
    )
  }

  StudioTextAction(
    label = "Open editor",
    onClick = { onIntent(RenderQueueIntent.OpenEditor) },
    testTag = "job_detail_editor",
  )
}

// ---- 086: keep the good sentences ----------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FailedState(uiState: RenderQueueUiState, onIntent: (RenderQueueIntent) -> Unit) {
  val colors = studioColors()
  val record = uiState.selected ?: return

  StudioReturnAction(
    returnLabel = "Back to Render",
    onReturn = { onIntent(RenderQueueIntent.BackToRender) },
    testTag = "failed_back",
  )

  val failed = record.failedSentenceId
  Text(
    text = if (failed != null) {
      readySentencesLabel(record.completedSentenceIds.size) + ". " + sentenceLabel(failed) + " could not finish."
    } else {
      readySentencesLabel(record.completedSentenceIds.size) + "."
    },
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("failed_summary"),
  )
  Text(
    text = record.projectTitle + " \u00b7 " + record.versionLabel,
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("failed_project"),
  )

  // The finished sentences stay. They are kept, not repeated.
  record.completedSentenceIds.forEach { sentenceId ->
    Text(
      text = sentenceLabel(sentenceId),
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("failed_kept_" + sentenceId),
    )
  }

  // The failed sentence is named once, in the summary above. Repeating it here would say the
  // same thing three times on one screen, because the operation presenter keeps the reason too.

  // A skipped sentence is a visible gap. It stays visible and it blocks the export until it is
  // resolved explicitly.
  record.skippedSentenceIds.forEach { sentenceId ->
    Text(
      text = sentenceLabel(sentenceId) + " is missing. The export waits for it.",
      style = StudioType.body,
      color = colors.warning,
      modifier = Modifier.testTag("failed_gap_" + sentenceId),
    )
    StudioTextAction(
      label = "Render " + sentenceLabel(sentenceId),
      onClick = { onIntent(RenderQueueIntent.ResolveGap(record.id, sentenceId)) },
      testTag = "failed_gap_action_" + sentenceId,
    )
  }

  // The retry owns the one operation record of this view, so the presenter sits under it.
  val pending = record.pendingUnit()
  if (pending != null) {
    StudioPrimaryAction(
      label = "Retry " + sentenceLabel(pending),
      onClick = { onIntent(RenderQueueIntent.RetrySentence(record.id)) },
      operation = uiState.operationFor(record.id),
      onOperationAction = { action -> onIntent(RenderQueueIntent.Operation(record.id, action)) },
      testTag = "failed_retry",
    )
  }
  if (failed != null) {
    StudioTextAction(
      label = "Inspect " + sentenceLabel(failed),
      onClick = { onIntent(RenderQueueIntent.InspectSentence(record.id)) },
      testTag = "failed_inspect",
    )
  }
  StudioTextAction(
    label = "Leave and resume",
    onClick = { onIntent(RenderQueueIntent.LeaveAndResume) },
    testTag = "failed_leave",
  )
}

// ---- 087: leave without losing work --------------------------------------------------------------

@Composable
private fun CancelState(uiState: RenderQueueUiState, onIntent: (RenderQueueIntent) -> Unit) {
  val colors = studioColors()
  val record = uiState.selected ?: return

  StudioReturnAction(
    returnLabel = "Back to Render",
    onReturn = { onIntent(RenderQueueIntent.BackToRender) },
    testTag = "cancel_back",
  )

  Text(
    text = "Your script, saved takes and finished versions will stay.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("cancel_summary"),
  )
  Text(
    text = "Leaving keeps the job running. Stopping cancels the current task only, removes the unfinished output and keeps the last saved sentence.",
    style = StudioType.body,
    color = colors.muted,
    modifier = Modifier.testTag("cancel_explanation"),
  )
  Text(
    text = record.projectTitle + " \u00b7 " + record.versionLabel,
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("cancel_project"),
  )
  Text(
    text = savedSentencesLabel(record.completedSentenceIds.size),
    style = StudioType.body,
    color = colors.ink,
    modifier = Modifier.testTag("cancel_checkpoint"),
  )

  StudioOperationPresenter(
    record = uiState.operationFor(record.id),
    onAction = { action -> onIntent(RenderQueueIntent.Operation(record.id, action)) },
    placement = OperationPlacement.BELOW_ACTION,
    testTag = "cancel_operation",
  )

  StudioPrimaryAction(
    label = "Keep working",
    onClick = { onIntent(RenderQueueIntent.KeepWorking) },
    testTag = "cancel_keep_working",
  )
  StudioDestructiveAction(
    label = "Stop job",
    onClick = { onIntent(RenderQueueIntent.StopJob(record.id)) },
    testTag = "cancel_stop",
  )
}

// ---- 088: resume safely ---------------------------------------------------------------------------

@Composable
private fun ResumeState(uiState: RenderQueueUiState, onIntent: (RenderQueueIntent) -> Unit) {
  val colors = studioColors()
  val record = uiState.selected ?: return

  StudioReturnAction(
    returnLabel = "Back to Render",
    onReturn = { onIntent(RenderQueueIntent.BackToRender) },
    testTag = "resume_back",
  )

  Text(
    text = "Last completed sentence saved",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("resume_summary"),
  )
  Text(
    text = "Check available footage",
    style = StudioType.body,
    color = colors.muted,
    modifier = Modifier.testTag("resume_footage"),
  )
  Text(
    text = record.projectTitle + " \u00b7 " + record.versionLabel + " \u00b7 revision " + record.revision,
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("resume_project"),
  )
  Text(
    text = savedSentencesLabel(record.completedSentenceIds.size),
    style = StudioType.body,
    color = colors.ink,
    modifier = Modifier.testTag("resume_checkpoint"),
  )
  Text(
    text = "The job is reattached by its ID. Only the smallest unfinished sentence runs again.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("resume_explanation"),
  )

  // The resume owns the one operation record of this view, so the presenter sits under it.
  StudioPrimaryAction(
    label = "Resume job",
    onClick = { onIntent(RenderQueueIntent.ResumeJob(record.id)) },
    operation = uiState.operationFor(record.id),
    onOperationAction = { action -> onIntent(RenderQueueIntent.Operation(record.id, action)) },
    testTag = "resume_resume",
  )
  StudioTextAction(
    label = "Open editor",
    onClick = { onIntent(RenderQueueIntent.OpenEditor) },
    testTag = "resume_editor",
  )
}

// ---- 093: handle a stale link ---------------------------------------------------------------------

@Composable
private fun GoneState(uiState: RenderQueueUiState, onIntent: (RenderQueueIntent) -> Unit) {
  val colors = studioColors()

  Text(
    text = "This job was removed.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("gone_summary"),
  )
  Text(
    text = uiState.message ?: "That job is no longer available.",
    style = StudioType.body,
    color = colors.muted,
    modifier = Modifier.testTag("gone_reason"),
  )

  // The closest surviving parent is offered only when it belongs to the same project.
  val parent = uiState.closestParent
  if (parent != null) {
    Text(
      text = parent.projectTitle + " \u00b7 " + parent.versionLabel,
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("gone_parent"),
    )
    StudioTextAction(
      label = "Open " + parent.projectTitle,
      onClick = { onIntent(RenderQueueIntent.OpenJob(parent.id)) },
      testTag = "gone_parent_action",
    )
  }

  StudioPrimaryAction(
    label = "Open Render",
    onClick = { onIntent(RenderQueueIntent.OpenRender) },
    testTag = "gone_render",
  )
  StudioTextAction(
    label = "Find a project",
    onClick = { onIntent(RenderQueueIntent.FindProject) },
    testTag = "gone_find_project",
  )
}

// ---- shared ---------------------------------------------------------------------------------------

/** The one line that says what a job is doing. */
private fun stateLine(record: ExportJobRecord): String = when {
  record.isFailed -> record.failure ?: record.status.label
  else -> record.status.label
}

@Composable
private fun stateColor(record: ExportJobRecord) = studioColors().let { colors ->
  when {
    record.isFailed -> colors.error
    record.isCompleted -> colors.success
    else -> colors.muted
  }
}

/** An icon-only action. The glyph carries its own spoken name. */
@Composable
private fun StudioIconButton(
  glyph: StudioGlyph,
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String? = null,
) {
  val colors = studioColors()
  androidx.compose.foundation.layout.Box(
    modifier = modifier
      .size(StudioSize.minTarget)
      .clickable { onClick() }
      .semantics {
        role = Role.Button
        this.contentDescription = label
      }
      .let { base -> if (testTag != null) base.testTag(testTag) else base },
    contentAlignment = Alignment.Center,
  ) {
    StudioIcon(
      glyph = glyph,
      objectColor = colors.ink,
      operationColor = colors.accent,
      contentDescription = null,
      size = StudioSize.icon,
    )
  }
}
