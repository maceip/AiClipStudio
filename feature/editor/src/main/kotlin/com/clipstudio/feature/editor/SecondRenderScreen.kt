package com.clipstudio.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioRow
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.icons.StudioGlyphs
import com.clipstudio.core.designsystem.icons.StudioIcon
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/** Everything the second render surface renders. */
data class SecondRenderUiState(
  val step: SecondRenderStep = SecondRenderStep.REVISION,
  /** The session. It is null until the clip has been read. */
  val session: SecondRenderSession? = null,
  val operation: OperationRecord? = null,
  /** True while the history of the renders is on screen. */
  val historyOpen: Boolean = false,
  /** True once the clip has been read, so a missing clip is not read as loading. */
  val loaded: Boolean = false,
)

/** Every decision the second render surface offers. */
sealed interface SecondRenderIntent {
  /** Moves to another step of this surface. */
  data class OpenStep(val step: SecondRenderStep) : SecondRenderIntent

  /** Starts Render 2 from the working revision. */
  data object RenderVersion2 : SecondRenderIntent

  /** Leaves the surface and goes back to the editor. */
  data object BackToEdit : SecondRenderIntent

  /** Plays a rendered version. */
  data class WatchVersion(val versionId: String) : SecondRenderIntent

  /** Shows or hides the history of the renders. */
  data object ProjectHistory : SecondRenderIntent

  /** Leaves the render running in the background. */
  data object ContinueInBackground : SecondRenderIntent

  /** Stops the render. Render 1 and the editable project stay unchanged. */
  data object CancelRender : SecondRenderIntent

  /** Makes the failed parts again. The parts that passed are kept. */
  data object RetryRender : SecondRenderIntent

  /** Selects the version to keep. Nothing changes until the choice is confirmed. */
  data class ChooseVersion(val versionId: String) : SecondRenderIntent

  /** Keeps the selected version: it confirms the selection, or makes it when there is none. */
  data class KeepVersion(val versionId: String) : SecondRenderIntent

  /** Drops the selection. The active version stays what it was. */
  data object CancelProposal : SecondRenderIntent

  /** Chooses a version for export. Nothing is deleted and nothing is written from here. */
  data class ExportVersion(val versionId: String) : SecondRenderIntent

  /** Opens the revision screen again. */
  data object ReviseAgain : SecondRenderIntent

  /** Starts a copy of the selected revision. */
  data object StartAnother : SecondRenderIntent

  /** Creates the copy. The project it was made from is untouched. */
  data object CreateCopy : SecondRenderIntent

  /** Leaves the copy unsaved. */
  data object CancelCopy : SecondRenderIntent

  /** An action the operation record offers. */
  data class Operation(val action: OperationAction) : SecondRenderIntent
}

/**
 * The second render surface, entries 062 to 067.
 *
 * Every state is a pure function of the session it is given. Nothing is remembered here: the
 * state of the render, the version that is active, the version that is only proposed and the
 * message all come from [SecondRenderSession].
 *
 * There are no labels, pills, badges or callout boxes on this surface. State is carried by
 * typography, colour, thin dividers and direct actions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecondRenderScreenContent(
  uiState: SecondRenderUiState,
  onIntent: (SecondRenderIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  if (session == null) {
    Column(
      modifier = modifier
        .fillMaxSize()
        .background(colors.canvas)
        .statusBarsPadding()
        .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
        .testTag("second_render_screen"),
    ) {
      Text(
        text = if (uiState.loaded) "This clip is not available." else "Loading this clip…",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("second_render_loading"),
      )
    }
    return
  }

  // The session owns the operation of the render in flight, so every step presents the same record.
  val state = uiState.copy(operation = uiState.operation ?: session.operation)
  // While Render 2 is running its message is the heading, so it is not repeated underneath.
  val heading = if (state.step == SecondRenderStep.RENDER2) {
    session.message ?: "Combining the new take and footage"
  } else {
    null
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
      .testTag("second_render_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
  ) {
    when (state.step) {
      SecondRenderStep.REVISION -> RevisionState(state, onIntent)
      SecondRenderStep.RENDER2 -> Render2State(state, onIntent)
      SecondRenderStep.SECOND -> SecondState(state, onIntent)
      SecondRenderStep.COMPARE -> CompareState(state, onIntent)
      SecondRenderStep.ORIGINAL -> OriginalState(state, onIntent)
      SecondRenderStep.ANOTHER -> AnotherState(state, onIntent)
    }

    // A refusal or a confirmation that the step itself does not show.
    if (session.message != null && session.message != heading) {
      Text(
        text = session.message,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("second_render_message"),
      )
    }

    if (state.historyOpen) {
      StudioDivider()
      HistoryBlock(session)
    }
  }
}

// ---- 062: review the difference -----------------------------------------------------------------

@Composable
private fun RevisionState(uiState: SecondRenderUiState, onIntent: (SecondRenderIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session ?: return
  val first = session.render1()
  val facts = session.difference()
  val reused = session.reusedPerformances()

  Text(
    text = "Version 2 is a new render. Render 1 stays exactly as it is.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("second_render_revision_title"),
  )

  MeasuredRow(
    label = "Render 1",
    value = if (first == null) "—" else formatStamp(first.durationUs),
    testTag = "second_render_render1_duration",
  )
  MeasuredRow(
    label = "Working version",
    value = formatStamp(session.workingDurationUs),
    testTag = "second_render_working_duration",
  )

  StudioDivider()

  if (facts.isEmpty()) {
    Text(
      text = "Nothing has changed since Render 1.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("second_render_no_change"),
    )
  } else {
    facts.forEachIndexed { index, fact ->
      Text(
        text = fact,
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("second_render_fact_" + index),
      )
    }
  }

  Text(
    text = reused.size.toString() + " of " + session.working.speech.size.toString() +
      " performances are reused unchanged.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_reused"),
  )
  Text(
    text = "Only the new visual layers are composited again.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_recomposited"),
  )
  Text(
    text = "Export is a separate decision. Nothing is written from this screen.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_export_separate"),
  )

  StudioPrimaryAction(
    label = "Render version 2",
    onClick = { onIntent(SecondRenderIntent.RenderVersion2) },
    testTag = "second_render_render_version_2",
  )

  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction(
      label = "Back to edit",
      onClick = { onIntent(SecondRenderIntent.BackToEdit) },
      testTag = "second_render_back_to_edit",
    )
    StudioTextAction(
      label = "Watch original",
      onClick = { onIntent(SecondRenderIntent.WatchVersion("version-1")) },
      testTag = "second_render_watch_original",
    )
    StudioTextAction(
      label = "Project history",
      onClick = { onIntent(SecondRenderIntent.ProjectHistory) },
      testTag = "second_render_project_history",
    )
  }
}

// ---- 063: Render 2 begins ------------------------------------------------------------------------

@Composable
private fun Render2State(uiState: SecondRenderUiState, onIntent: (SecondRenderIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session ?: return
  val pending = session.pendingVersion()
  val failed = session.versions.firstOrNull { it.status == VersionStatus.FAILED }
  val recomposited = pending?.recomposited ?: emptyList()

  Text(
    text = session.message ?: "Combining the new take and footage",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("second_render_render2_title"),
  )
  Text(
    text = "Version 2 is written as a new revision. Render 1 is never overwritten.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_new_revision"),
  )

  StudioDivider()

  recomposited.forEach { assetId ->
    val check = session.checks.firstOrNull { it.assetId == assetId }
    val state = when {
      check == null -> "waiting"
      check.passed -> "checked"
      else -> "failed"
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = assetLabel(assetId),
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier
          .weight(1f)
          .testTag("second_render_dependency_" + assetId),
      )
      Text(
        text = state,
        style = StudioType.time,
        color = when (state) {
          "checked" -> colors.success
          "failed" -> colors.error
          else -> colors.muted
        },
        modifier = Modifier.testTag("second_render_dependency_state_" + assetId),
      )
    }
  }

  Text(
    text = session.checks.count { it.passed }.toString() + " of " + recomposited.size.toString() +
      " dependencies checked. Render 1 keeps playing until every one of them passes.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_dependencies"),
  )
  Text(
    text = "If the render is interrupted, Render 1 keeps playing and only the failed parts are made again.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_interrupted_rule"),
  )
  if (failed != null) {
    Text(
      text = "Interrupted. Render 1 and this project are unchanged.",
      style = StudioType.body,
      color = colors.error,
      modifier = Modifier.testTag("second_render_interrupted"),
    )
  }

  // The record owns the verb and the progress line. Leaving is offered below as
  // "Continue in background", so the presenter only carries the cancel action.
  StudioOperationPresenter(
    record = uiState.operation?.copy(allowedActions = setOf(OperationAction.CANCEL)),
    onAction = { onIntent(SecondRenderIntent.Operation(it)) },
    placement = OperationPlacement.BELOW_ACTION,
    testTag = "second_render_render2_operation",
  )

  StudioPrimaryAction(
    label = "Watch version 2",
    onClick = { onIntent(SecondRenderIntent.WatchVersion("version-2")) },
    unavailableReason = if (pending?.playable == true) {
      null
    } else {
      "Version 2 plays once every dependency has passed."
    },
    testTag = "second_render_watch_version_2",
  )

  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction(
      label = "Continue in background",
      onClick = { onIntent(SecondRenderIntent.ContinueInBackground) },
      testTag = "second_render_continue_background",
    )
    if (failed != null) {
      StudioTextAction(
        label = "Retry",
        onClick = { onIntent(SecondRenderIntent.RetryRender) },
        testTag = "second_render_retry",
      )
    }
  }
}

// ---- 064: watch the finished change ---------------------------------------------------------------

@Composable
private fun SecondState(uiState: SecondRenderUiState, onIntent: (SecondRenderIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session ?: return
  val active = session.activeVersion()
  val first = session.render1()
  val changed = changedSentence(first, active)

  Text(
    text = "Version 2 · " + (active?.let { formatStamp(it.durationUs) } ?: "—"),
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("second_render_second_title"),
  )

  PreviewBlock(active, "second_render_preview")

  if (changed != null) {
    Text(
      text = active?.state?.captionOf(changed.sentenceId).orEmpty(),
      style = StudioType.script,
      color = colors.ink,
      modifier = Modifier.testTag("second_render_changed_take"),
    )
  }

  TimelineBlock(first, active, session.creatorId)

  Text(
    text = "Export is a separate step. Nothing is written to the gallery from here.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_export_separate"),
  )

  StudioPrimaryAction(
    label = "Compare with original",
    onClick = { onIntent(SecondRenderIntent.OpenStep(SecondRenderStep.COMPARE)) },
    testTag = "second_render_compare",
  )

  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction(
      label = "Export",
      onClick = { onIntent(SecondRenderIntent.ExportVersion(active?.id ?: "version-2")) },
      testTag = "second_render_export",
    )
    StudioTextAction(
      label = "Keep editing",
      onClick = { onIntent(SecondRenderIntent.ReviseAgain) },
      testTag = "second_render_keep_editing",
    )
  }
}

// ---- 065: compare matching moments ----------------------------------------------------------------

@Composable
private fun CompareState(uiState: SecondRenderUiState, onIntent: (SecondRenderIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session ?: return
  val first = session.render1()
  val second = session.version("version-2") ?: session.activeVersion()
  val selectionId = session.proposedActiveVersionId ?: session.activeVersionId

  Text(
    text = "Compared by sentence, not by second",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("second_render_compare_title"),
  )
  Text(
    text = "The duration changed, so a sentence is matched by its own words rather than by a second.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_compare_anchor"),
  )

  MeasuredRow(
    label = "Version " + versionNumber(first?.id),
    value = formatStamp(first?.durationUs ?: 0L),
    testTag = "second_render_compare_first_duration",
  )
  MeasuredRow(
    label = "Version " + versionNumber(second?.id),
    value = formatStamp(second?.durationUs ?: 0L),
    testTag = "second_render_compare_second_duration",
  )

  StudioDivider()

  session.comparisons(first?.id, second?.id).forEach { comparison ->
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
    ) {
      Text(
        text = comparison.secondText,
        style = StudioType.body,
        color = if (comparison.changed) colors.ink else colors.muted,
        modifier = Modifier.testTag("second_render_comparison_" + comparison.sentenceId),
      )
      if (comparison.changed) {
        Text(
          text = comparison.firstText,
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("second_render_comparison_before_" + comparison.sentenceId),
        )
      }
      Text(
        text = "Version " + versionNumber(first?.id) + " at " + formatStamp(comparison.firstStartUs) +
          " · Version " + versionNumber(second?.id) + " at " + formatStamp(comparison.secondStartUs),
        style = StudioType.time,
        color = colors.muted,
        modifier = Modifier.testTag("second_render_comparison_time_" + comparison.sentenceId),
      )
    }
  }

  Text(
    text = "Both renders are kept. Choosing one never deletes the other.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_compare_kept"),
  )

  if (session.proposedActiveVersionId != null) {
    Text(
      text = "Version " + versionNumber(session.proposedActiveVersionId) +
        " is selected. The active version changes only when you confirm.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("second_render_compare_selection"),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = "Confirm",
        onClick = { onIntent(SecondRenderIntent.KeepVersion(selectionId)) },
        testTag = "second_render_confirm_version",
      )
      StudioTextAction(
        label = "Cancel",
        onClick = { onIntent(SecondRenderIntent.CancelProposal) },
        testTag = "second_render_cancel_proposal",
      )
    }
  }

  StudioPrimaryAction(
    label = "Keep version " + versionNumber(selectionId),
    onClick = { onIntent(SecondRenderIntent.KeepVersion(selectionId)) },
    testTag = "second_render_keep_version",
  )

  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction(
      label = "Keep version 1",
      onClick = { onIntent(SecondRenderIntent.ChooseVersion("version-1")) },
      testTag = "second_render_keep_version_1",
    )
    StudioTextAction(
      label = "Watch version 1",
      onClick = { onIntent(SecondRenderIntent.WatchVersion("version-1")) },
      testTag = "second_render_watch_version_1",
    )
    StudioTextAction(
      label = "Revise again",
      onClick = { onIntent(SecondRenderIntent.ReviseAgain) },
      testTag = "second_render_revise_again",
    )
    StudioTextAction(
      label = "Start a second interpretation",
      onClick = { onIntent(SecondRenderIntent.StartAnother) },
      testTag = "second_render_start_another",
    )
  }
}

// ---- 066: revisit the original --------------------------------------------------------------------

@Composable
private fun OriginalState(uiState: SecondRenderUiState, onIntent: (SecondRenderIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session ?: return
  val first = session.render1()
  val active = session.activeVersion()
  val changed = changedSentence(first, active)

  Text(
    text = "Render 1 has not changed",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("second_render_original_title"),
  )
  Text(
    text = "It still plays exactly as it was rendered, " + formatStamp(first?.durationUs ?: 0L) + " long.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_original_duration"),
  )

  PreviewBlock(first, "second_render_original_preview")

  if (changed != null) {
    Text(
      text = first?.state?.captionOf(changed.sentenceId).orEmpty(),
      style = StudioType.script,
      color = colors.ink,
      modifier = Modifier.testTag("second_render_original_take"),
    )
  }

  Text(
    text = "The cutaway and the headline are only in version 2.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_original_only_in_2"),
  )
  Text(
    text = "Choosing the original for export does not delete version 2 or any uncommitted edit.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_original_keeps_2"),
  )

  StudioPrimaryAction(
    label = "Export original",
    onClick = { onIntent(SecondRenderIntent.ExportVersion(first?.id ?: "version-1")) },
    testTag = "second_render_export_original",
  )
  StudioTextAction(
    label = "Return to comparison",
    onClick = { onIntent(SecondRenderIntent.OpenStep(SecondRenderStep.COMPARE)) },
    testTag = "second_render_return_comparison",
  )
}

// ---- 067: start a second interpretation ------------------------------------------------------------

@Composable
private fun AnotherState(uiState: SecondRenderUiState, onIntent: (SecondRenderIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session ?: return
  val candidate = session.forkCandidate()

  Text(
    text = "A copy of the selected revision starts as its own project",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("second_render_another_title"),
  )

  if (candidate == null) {
    Text(
      text = "Choose a version to copy first.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("second_render_another_unavailable"),
    )
    StudioPrimaryAction(
      label = "Create a copy",
      onClick = { onIntent(SecondRenderIntent.CreateCopy) },
      enabled = false,
      unavailableReason = "Choose a version to copy first.",
      testTag = "second_render_create_copy",
    )
  } else {
    MeasuredRow(
      label = "New project",
      value = candidate.projectId,
      testTag = "second_render_copy_project",
    )
    MeasuredRow(
      label = "Creator",
      value = presenterLabel(candidate.creatorId),
      testTag = "second_render_copy_creator",
    )
    MeasuredRow(
      label = "Takes kept",
      value = candidate.takeIds.size.toString(),
      testTag = "second_render_copy_takes",
    )
    MeasuredRow(
      label = "Footage kept",
      value = candidate.sourceAssetIds.joinToString(", "),
      testTag = "second_render_copy_footage",
    )
    Text(
      text = "The copy has its own working state. The project it came from is unchanged.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("second_render_copy_state"),
    )
    StudioPrimaryAction(
      label = "Create a copy",
      onClick = { onIntent(SecondRenderIntent.CreateCopy) },
      testTag = "second_render_create_copy",
    )
  }

  StudioTextAction(
    label = "Cancel",
    onClick = { onIntent(SecondRenderIntent.CancelCopy) },
    testTag = "second_render_cancel_copy",
  )
}

// ---- shared ---------------------------------------------------------------------------------------

/** A hairline row with a measured value on the right. */
@Composable
private fun MeasuredRow(label: String, value: String, testTag: String) {
  val colors = studioColors()
  StudioRow {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(text = label, style = StudioType.body, color = colors.ink)
      Text(
        text = value,
        style = StudioType.time,
        color = colors.muted,
        modifier = Modifier.testTag(testTag),
      )
    }
  }
}

/** The frame that stands for the render being watched. */
@Composable
private fun PreviewBlock(version: RenderVersion?, testTag: String) {
  val colors = studioColors()
  val glyph = StudioGlyphs["picture-in-picture"]
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .testTag(testTag),
    horizontalArrangement = Arrangement.spacedBy(StudioSpace.s12),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (glyph != null) {
      StudioIcon(
        glyph = glyph,
        objectColor = colors.muted,
        operationColor = colors.muted,
        contentDescription = null,
      )
    }
    Text(
      text = version?.let { "Revision " + it.revision.toString() + " · " + formatStamp(it.durationUs) } ?: "—",
      style = StudioType.time,
      color = colors.muted,
    )
  }
}

/**
 * The measured moments of one version: the headline, the cutaway and the end of the corrected
 * take. They are read from the composition, never from a fixed list.
 */
@Composable
private fun TimelineBlock(
  first: RenderVersion?,
  version: RenderVersion?,
  creatorId: String?,
) {
  val colors = studioColors()
  val entries = timelineEntries(first, version, creatorId)
  if (entries.isEmpty()) return
  StudioDivider()
  entries.forEach { entry ->
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = formatStamp(entry.first),
        style = StudioType.time,
        color = colors.muted,
        modifier = Modifier.testTag("second_render_moment_" + entry.first),
      )
      Text(
        text = entry.second,
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("second_render_moment_label_" + entry.first),
      )
    }
  }
}

/** The history of the renders of this project. */
@Composable
private fun HistoryBlock(session: SecondRenderSession) {
  val colors = studioColors()
  Text(
    text = "History",
    style = StudioType.action,
    color = colors.ink,
    modifier = Modifier.testTag("second_render_history_title"),
  )
  session.versions.forEach { version ->
    Text(
      text = "Version " + versionNumber(version.id) + " · revision " + version.revision.toString() +
        " · " + formatStamp(version.durationUs),
      style = StudioType.time,
      color = colors.ink,
      modifier = Modifier.testTag("second_render_history_" + version.id),
    )
    Text(
      text = when (version.status) {
        VersionStatus.PLAYABLE -> "plays"
        VersionStatus.RENDERING -> "is being made"
        VersionStatus.FAILED -> version.failure ?: "failed"
      },
      style = StudioType.helper,
      color = if (version.status == VersionStatus.FAILED) colors.error else colors.muted,
      modifier = Modifier.testTag("second_render_history_state_" + version.id),
    )
  }
  Text(
    text = "Working revision " + session.working.revision.toString() + " · " +
      formatStamp(session.workingDurationUs),
    style = StudioType.time,
    color = colors.muted,
    modifier = Modifier.testTag("second_render_history_working"),
  )
}

/** The sentence whose performance changed between the two versions. */
private fun changedSentence(first: RenderVersion?, version: RenderVersion?): SpeechSegment? {
  val before = first?.state ?: return null
  val after = version?.state ?: return null
  return after.speech.firstOrNull { segment ->
    before.captionOf(segment.sentenceId) != after.captionOf(segment.sentenceId)
  }
}

/** The measured moments of a version, earliest first. */
private fun timelineEntries(
  first: RenderVersion?,
  version: RenderVersion?,
  creatorId: String?,
): List<Pair<Long, String>> {
  val state = version?.state ?: return emptyList()
  val entries = mutableListOf<Pair<Long, String>>()
  state.graphics.forEach { graphic ->
    val noun = when (graphic.kind) {
      GraphicKind.LOWER_THIRD -> "headline"
      GraphicKind.TICKER -> "ticker"
      GraphicKind.LOGO -> "logo"
    }
    entries += graphic.range.startUs to ("The " + noun + " enters")
    entries += graphic.range.endUs to ("The " + noun + " leaves")
  }
  state.shots.forEach { shot ->
    entries += shot.destination.startUs to "The cutaway appears"
    entries += shot.destination.endUs to (presenterLabel(creatorId) + " returns")
  }
  changedSentence(first, version)?.let { segment ->
    entries += segment.endUs to "The corrected take ends"
  }
  return entries.sortedBy { entry -> entry.first }
}

/** The readable name of a rendered asset. */
private fun assetLabel(assetId: String): String = when {
  assetId.startsWith("voice-") -> "the new performance"
  assetId.startsWith("shot-") -> "the cutaway"
  assetId.startsWith("graphic-") -> "the headline"
  assetId.startsWith("source-") -> "the source footage"
  assetId == "composition" -> "the composition"
  else -> assetId
}

/** The number of a version, for example 1 for version-1. */
private fun versionNumber(versionId: String?): String =
  versionId?.removePrefix("version-") ?: ""

/** The creator of the project, as it is written on screen. */
private fun presenterLabel(creatorId: String?): String {
  val raw = creatorId?.trim().orEmpty()
  if (raw.isEmpty()) return "The presenter"
  return raw.replaceFirstChar { first -> first.uppercase() }
}

/**
 * A measured instant, in minutes, seconds and tenths.
 *
 * The tenths matter: Render 1 is 24.0 seconds and the working version is 24.5 seconds, and the
 * difference is only visible with them.
 */
private fun formatStamp(instantUs: Long): String {
  val tenths = instantUs / 100_000L
  val minutes = tenths / 600L
  val seconds = (tenths / 10L) % 60L
  return minutes.toString() + ":" + seconds.toString().padStart(2, '0') + "." + (tenths % 10L).toString()
}
