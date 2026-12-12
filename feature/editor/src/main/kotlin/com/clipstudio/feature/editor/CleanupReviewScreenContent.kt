package com.clipstudio.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/**
 * The cleanup review surfaces of entries 095 to 107.
 *
 * Every surface here is stateless: it reads a model and sends intents. There is no chip, no
 * pill, no badge and no callout box. State is carried by typography, icons, opacity, inline
 * text, thin lines and direct actions.
 *
 * The platform work is not in this file. No audio engine is started here, no analysis engine
 * runs here and no encode happens here: the screens turn these intents into that work.
 */

// ---- 095: review before cutting ------------------------------------------------------------------

/** Everything the cleanup review renders. */
data class CleanupReviewUiState(
  /** The rule model. Every decision about the proposals belongs to it. */
  val session: CleanupReviewSession = CleanupReviewSession(),
  /** The operation of the audition that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the cleanup review can offer. */
sealed interface CleanupReviewIntent {
  /** The person auditions a proposal in context. */
  data class Audition(val proposalId: String) : CleanupReviewIntent

  /** The person selects a proposal. */
  data class Select(val proposalId: String) : CleanupReviewIntent

  /** The person deselects a proposal. */
  data class Deselect(val proposalId: String) : CleanupReviewIntent

  /** The person dismisses a proposal. */
  data class Dismiss(val proposalId: String) : CleanupReviewIntent

  /** The person opens the review of one pause. */
  data object ReviewPause : CleanupReviewIntent

  /** The person opens the comparison of two takes. */
  data object CompareTakes : CleanupReviewIntent

  /** The person opens the selection of cuts. */
  data object SelectCuts : CleanupReviewIntent

  /** The person keeps everything. The project stays as it is. */
  data object KeepEverything : CleanupReviewIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : CleanupReviewIntent
}

/**
 * Entry 095: review before cutting.
 *
 * The proposals of the project stand beside the manual edits. Nothing starts checked, whatever
 * the confidence of a proposal, and auditioning a proposal changes nothing.
 */
@Composable
fun CleanupReviewScreenContent(
  uiState: CleanupReviewUiState,
  onIntent: (CleanupReviewIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation ?: session.auditionOperation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("cleanup_review"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    // Selecting a proposal applies nothing, so the headline stays true in every state.
    Text(
      text = "No changes yet",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("cleanup_review_headline"),
    )

    session.visibleProposals.forEach { proposal ->
      val selected = proposal.id in session.selectedIds
      CleanupProposalRow(
        proposal = proposal,
        selected = selected,
        auditioned = proposal.id == session.auditionedId,
        onAudition = { onIntent(CleanupReviewIntent.Audition(proposal.id)) },
        onSelect = {
          if (selected) {
            onIntent(CleanupReviewIntent.Deselect(proposal.id))
          } else {
            onIntent(CleanupReviewIntent.Select(proposal.id))
          }
        },
        onDismiss = { onIntent(CleanupReviewIntent.Dismiss(proposal.id)) },
        testTag = "cleanup_review_proposal_" + proposal.id,
      )
      StudioDivider()
    }

    Text(
      text = "Nothing is applied until you apply a selection.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("cleanup_review_note"),
    )

    StudioPrimaryAction(
      label = "Review pause",
      onClick = { onIntent(CleanupReviewIntent.ReviewPause) },
      testTag = "cleanup_review_review_pause",
    )

    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = "Compare takes",
        onClick = { onIntent(CleanupReviewIntent.CompareTakes) },
        testTag = "cleanup_review_compare_takes",
      )
      StudioTextAction(
        label = "Select cuts",
        onClick = { onIntent(CleanupReviewIntent.SelectCuts) },
        testTag = "cleanup_review_select_cuts",
      )
      StudioTextAction(
        label = "Keep everything",
        onClick = { onIntent(CleanupReviewIntent.KeepEverything) },
        testTag = "cleanup_review_keep_everything",
      )
    }

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(CleanupReviewIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "cleanup_review_operation",
      )
    }
  }
}

/**
 * One proposal of the cleanup review.
 *
 * The position, the words and the thin line under a selected proposal carry the state. There is
 * no chip and no box around it.
 */
@Composable
private fun CleanupProposalRow(
  proposal: CleanupProposal,
  selected: Boolean,
  auditioned: Boolean,
  onAudition: () -> Unit,
  onSelect: () -> Unit,
  onDismiss: () -> Unit,
  testTag: String,
) {
  val colors = studioColors()
  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s12),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = positionLabel(proposal.atUs),
        style = StudioType.time,
        color = colors.muted,
        modifier = Modifier.testTag(testTag + "_position"),
      )
      Text(
        text = proposal.title,
        style = StudioType.body,
        color = if (selected || auditioned) colors.ink else colors.muted,
        modifier = Modifier
          .testTag(testTag + "_title")
          .clickable { onAudition() },
      )
    }
    // Selecting a proposal applies nothing: the thin line only says which one is chosen.
    if (!proposal.protectedDifference) {
      StudioTextAction(
        label = if (selected) "Selected" else "Select",
        onClick = onSelect,
        testTag = testTag + "_select",
      )
    }
    // A dismissal is tied to the revision it was made on, so a later revision shows the
    // proposal again.
    StudioTextAction(
      label = "Dismiss",
      onClick = onDismiss,
      testTag = testTag + "_dismiss",
    )
    if (selected) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(StudioSize.progress)
          .background(colors.accent)
          .testTag(testTag + "_selected"),
      )
    }
    if (auditioned) {
      Text(
        text = "Auditioned in context. Nothing is applied.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag(testTag + "_audition"),
      )
    }
  }
}

// ---- 096: leave room to breathe ------------------------------------------------------------------

/** Everything the pause review renders. */
data class PauseTighteningUiState(
  /** The rule model. Every decision about the pause belongs to it. */
  val session: PauseTighteningSession = PauseTighteningSession(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the pause review can offer. */
sealed interface PauseTighteningIntent {
  /** The person opens the join preview. */
  data object PreviewJoin : PauseTighteningIntent

  /** The person keeps the original pause. */
  data object KeepPause : PauseTighteningIntent

  /** The person opens the length control. */
  data object ChangeLength : PauseTighteningIntent

  /** The person checked the picture around the pause. */
  data object CheckVisualMotion : PauseTighteningIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : PauseTighteningIntent
}

/**
 * Entry 096: leave room to breathe.
 *
 * The original length, the proposed length and the time that is saved are named in plain text.
 * The speech on either side of the pause is protected, and the picture has to be checked before
 * the pause is shortened.
 */
@Composable
fun PauseTighteningScreenContent(
  uiState: PauseTighteningUiState,
  onIntent: (PauseTighteningIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val proposal = session.proposal

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("pause_tightening"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Even after dark.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("pause_tightening_line"),
    )

    StudioDivider()

    Text(
      text = "Original " + durationLabel(proposal.originalLengthUs),
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("pause_tightening_original"),
    )
    Text(
      text = "Proposed " + durationLabel(proposal.proposedLengthUs) +
        " · Save " + durationLabel(proposal.savedUs),
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("pause_tightening_proposed"),
    )

    Text(
      text = "The speech on either side of the pause stays as it is.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("pause_tightening_speech_guard"),
    )
    Text(
      text = "These lengths belong to this recording. They are an example, not a threshold.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("pause_tightening_example_timing"),
    )

    if (!session.visualMotionChecked) {
      Text(
        text = "Check the picture around the pause before you shorten it.",
        style = StudioType.helper,
        color = colors.warning,
        modifier = Modifier.testTag("pause_tightening_motion_hint"),
      )
      StudioTextAction(
        label = "Check the picture",
        onClick = { onIntent(PauseTighteningIntent.CheckVisualMotion) },
        testTag = "pause_tightening_check_motion",
      )
    }

    if (proposal.meaningfulQuietFootage) {
      Text(
        text = "The quiet part may still be meaningful. Keeping the pause is a fair choice.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("pause_tightening_meaningful_quiet"),
      )
    }

    StudioPrimaryAction(
      label = "Preview join",
      onClick = { onIntent(PauseTighteningIntent.PreviewJoin) },
      testTag = "pause_tightening_preview_join",
    )

    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = "Keep pause",
        onClick = { onIntent(PauseTighteningIntent.KeepPause) },
        testTag = "pause_tightening_keep_pause",
      )
      StudioTextAction(
        label = "Change length",
        onClick = { onIntent(PauseTighteningIntent.ChangeLength) },
        testTag = "pause_tightening_change_length",
      )
    }

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(PauseTighteningIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "pause_tightening_operation",
      )
    }
  }
}

// ---- 097: listen on both sides ------------------------------------------------------------------

/** Everything the join preview renders. */
data class JoinPreviewUiState(
  /** The rule model. Every decision about the join belongs to it. */
  val session: JoinPreviewSession = JoinPreviewSession(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the join preview can offer. */
sealed interface JoinPreviewIntent {
  /** The person applies the cut. */
  data object ApplyCut : JoinPreviewIntent

  /** The person keeps the original. */
  data object KeepOriginal : JoinPreviewIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : JoinPreviewIntent
}

/**
 * Entry 097: listen on both sides.
 *
 * The preview loops one second before and one second after the edit, and both original
 * boundaries are kept so the change can be restored. Nothing is committed until Apply.
 */
@Composable
fun JoinPreviewScreenContent(
  uiState: JoinPreviewUiState,
  onIntent: (JoinPreviewIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("join_preview"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = positionLabel(session.originalRange.startUs) + " → " +
        positionLabel(session.originalRange.endUs),
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("join_preview_range"),
    )
    Text(
      text = "Pause " + durationLabel(session.originalPauseUs) + " → " +
        durationLabel(session.proposedPauseUs),
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("join_preview_pause"),
    )
    Text(
      text = "Narration after the pause moves " + durationLabel(session.savedUs) + " earlier.",
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("join_preview_narration_shift"),
    )

    StudioDivider()

    Text(
      text = "Loops one second before and after the edit.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("join_preview_loop"),
    )

    StudioPrimaryAction(
      label = "Apply cut",
      onClick = { onIntent(JoinPreviewIntent.ApplyCut) },
      testTag = "join_preview_apply_cut",
    )
    StudioTextAction(
      label = "Keep original",
      onClick = { onIntent(JoinPreviewIntent.KeepOriginal) },
      testTag = "join_preview_keep_original",
    )

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(JoinPreviewIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "join_preview_operation",
      )
    }
  }
}

// ---- 098: see the saved change --------------------------------------------------------------------

/** Everything the saved change renders. */
data class SavedChangeUiState(
  /** The rule model. Every decision about the saved change belongs to it. */
  val session: SavedChangeSession = SavedChangeSession(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the saved change can offer. */
sealed interface SavedChangeIntent {
  /** The person restores the pause. */
  data object RestorePause : SavedChangeIntent

  /** The person opens the project history. */
  data object ViewHistory : SavedChangeIntent

  /** The person keeps editing. */
  data object KeepEditing : SavedChangeIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : SavedChangeIntent
}

/**
 * Entry 098: see the saved change.
 *
 * The confirmation comes from the stored change, which carries the revision and the transaction
 * an Undo targets. Reopening the project never erases that target.
 */
@Composable
fun SavedChangeScreenContent(
  uiState: SavedChangeUiState,
  onIntent: (SavedChangeIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val receipt = uiState.session.receipt

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("saved_change"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = receipt?.confirmation.orEmpty(),
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("saved_change_length"),
    )
    if (receipt != null) {
      Text(
        text = "Removed " + durationLabel(receipt.removedSilenceUs) + " of silence",
        style = StudioType.body,
        color = colors.muted,
        modifier = Modifier.testTag("saved_change_removed"),
      )
      if (receipt.sourceRecordingRetained) {
        Text(
          text = "Source recording retained",
          style = StudioType.body,
          color = colors.muted,
          modifier = Modifier.testTag("saved_change_source_retained"),
        )
      }
    }

    StudioPrimaryAction(
      label = "Restore pause",
      onClick = { onIntent(SavedChangeIntent.RestorePause) },
      testTag = "saved_change_restore_pause",
    )

    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = "View history",
        onClick = { onIntent(SavedChangeIntent.ViewHistory) },
        testTag = "saved_change_view_history",
      )
      StudioTextAction(
        label = "Keep editing",
        onClick = { onIntent(SavedChangeIntent.KeepEditing) },
        testTag = "saved_change_keep_editing",
      )
    }

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(SavedChangeIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "saved_change_operation",
      )
    }
  }
}

// ---- 099: protect a factual change ---------------------------------------------------------------

/** Everything the factual difference renders. */
data class FactualDifferenceUiState(
  /** The rule model. Every decision about the two performances belongs to it. */
  val guard: DifferenceGuard = DifferenceGuard(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the factual difference can offer. */
sealed interface FactualDifferenceIntent {
  /** The person keeps both performances. */
  data object KeepBoth : FactualDifferenceIntent

  /** The person opens another example. */
  data object ReviewAnotherExample : FactualDifferenceIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : FactualDifferenceIntent
}

/**
 * Entry 099: protect a factual change.
 *
 * The numbers of the two statements are compared apart, and the only conclusion is that both
 * performances are kept. The guard never says which statement is true.
 */
@Composable
fun FactualDifferenceScreenContent(
  uiState: FactualDifferenceUiState,
  onIntent: (FactualDifferenceIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val guard = uiState.guard

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("factual_difference"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = guard.left.label + " · " + guard.left.text,
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("factual_difference_left"),
    )
    Text(
      text = guard.right.label + " · " + guard.right.text,
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("factual_difference_right"),
    )

    StudioDivider()

    Text(
      text = differenceSentence(guard) + " Both kept.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("factual_difference_verdict"),
    )

    StudioPrimaryAction(
      label = "Keep both",
      onClick = { onIntent(FactualDifferenceIntent.KeepBoth) },
      testTag = "factual_difference_keep_both",
    )
    StudioTextAction(
      label = "Review another example",
      onClick = { onIntent(FactualDifferenceIntent.ReviewAnotherExample) },
      testTag = "factual_difference_review_another",
    )

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(FactualDifferenceIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "factual_difference_operation",
      )
    }
  }
}

// ---- 100: catch a changed meaning ----------------------------------------------------------------

/** Everything the changed meaning renders. */
data class ChangedMeaningUiState(
  /** The rule model. Every decision about the two performances belongs to it. */
  val guard: DifferenceGuard = DifferenceGuard(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the changed meaning can offer. */
sealed interface ChangedMeaningIntent {
  /** The person keeps both performances. */
  data object KeepBoth : ChangedMeaningIntent

  /** The person opens the comparison of the numbers. */
  data object CompareNumbers : ChangedMeaningIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : ChangedMeaningIntent
}

/**
 * Entry 100: catch a changed meaning.
 *
 * The name and the negation are highlighted apart, and neither performance is ever removed. A
 * second undo of the same target is never needed here: the guard never proposes a removal.
 */
@Composable
fun ChangedMeaningScreenContent(
  uiState: ChangedMeaningUiState,
  onIntent: (ChangedMeaningIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val guard = uiState.guard

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("changed_meaning"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = (guard.left.speakerName ?: guard.left.label) + " · " + guard.left.text,
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("changed_meaning_left"),
    )
    Text(
      text = (guard.right.speakerName ?: guard.right.label) + " · " + guard.right.text,
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("changed_meaning_right"),
    )

    StudioDivider()

    Text(
      text = differenceSentence(guard),
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("changed_meaning_verdict"),
    )

    StudioPrimaryAction(
      label = "Keep both",
      onClick = { onIntent(ChangedMeaningIntent.KeepBoth) },
      testTag = "changed_meaning_keep_both",
    )
    StudioTextAction(
      label = "Compare numbers",
      onClick = { onIntent(ChangedMeaningIntent.CompareNumbers) },
      testTag = "changed_meaning_compare_numbers",
    )

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(ChangedMeaningIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "changed_meaning_operation",
      )
    }
  }
}

// ---- 101: approve selected edits -----------------------------------------------------------------

/** Everything the batch selection renders. */
data class BatchSelectionUiState(
  /** The rule model. Every decision about the selection belongs to it. */
  val session: CleanupBatchSession = CleanupBatchSession(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the batch selection can offer. */
sealed interface BatchSelectionIntent {
  /** The person selects a change. */
  data class Select(val candidateId: String) : BatchSelectionIntent

  /** The person deselects a change. */
  data class Deselect(val candidateId: String) : BatchSelectionIntent

  /** The person reviews the selection. */
  data object ReviewSelection : BatchSelectionIntent

  /** The person cancels. The project stays as it is. */
  data object Cancel : BatchSelectionIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : BatchSelectionIntent
}

/**
 * Entry 101: approve selected edits.
 *
 * Nothing is selected when the surface opens, a protected difference is never offered, and
 * overlapping ranges are resolved before the time savings are summed.
 */
@Composable
fun BatchSelectionScreenContent(
  uiState: BatchSelectionUiState,
  onIntent: (BatchSelectionIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("batch_selection"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Choose a change to preview its impact.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("batch_selection_headline"),
    )

    session.selectableCandidates.forEach { candidate ->
      val selected = candidate.id in session.selectedIds
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(StudioSpace.s12),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = positionLabel(candidate.range.startUs),
            style = StudioType.time,
            color = colors.muted,
            modifier = Modifier.testTag("batch_selection_position_" + candidate.id),
          )
          Text(
            text = candidate.title,
            style = StudioType.body,
            color = if (selected) colors.ink else colors.muted,
            modifier = Modifier
              .testTag("batch_selection_title_" + candidate.id)
              .clickable {
                if (selected) {
                  onIntent(BatchSelectionIntent.Deselect(candidate.id))
                } else {
                  onIntent(BatchSelectionIntent.Select(candidate.id))
                }
              },
          )
        }
        if (selected) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(StudioSize.progress)
              .background(colors.accent)
              .testTag("batch_selection_selected_" + candidate.id),
          )
        }
      }
      StudioDivider()
    }

    Text(
      text = "Protected differences are excluded.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("batch_selection_note"),
    )

    if (session.requiresOverlapResolution) {
      Text(
        text = "Two of these changes overlap. Resolve them before the time savings are summed.",
        style = StudioType.helper,
        color = colors.warning,
        modifier = Modifier.testTag("batch_selection_overlap"),
      )
    }

    StudioPrimaryAction(
      label = "Review selection",
      onClick = { onIntent(BatchSelectionIntent.ReviewSelection) },
      enabled = session.selectedIds.isNotEmpty() && !session.requiresOverlapResolution,
      unavailableReason = when {
        session.selectedIds.isEmpty() -> "Choose a change first."
        session.requiresOverlapResolution -> "Resolve the overlapping changes first."
        else -> null
      },
      testTag = "batch_selection_review_selection",
    )
    StudioTextAction(
      label = "Cancel",
      onClick = { onIntent(BatchSelectionIntent.Cancel) },
      testTag = "batch_selection_cancel",
    )

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(BatchSelectionIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "batch_selection_operation",
      )
    }
  }
}

// ---- 102: read the combined effect ----------------------------------------------------------------

/** Everything the batch review renders. */
data class BatchReviewUiState(
  /** The rule model. Every decision about the batch belongs to it. */
  val session: CleanupBatchSession = CleanupBatchSession(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the batch review can offer. */
sealed interface BatchReviewIntent {
  /** The person applies the accepted set. */
  data object ApplySelected : BatchReviewIntent

  /** The person goes back to the selection. */
  data object AdjustSelection : BatchReviewIntent

  /** The person cancels. The project stays as it is. */
  data object Cancel : BatchReviewIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : BatchReviewIntent
}

/**
 * Entry 102: read the combined effect.
 *
 * The total time that is removed and the media that is preserved are named in plain text. The
 * accepted set lands once, as one reversible transaction, and a project that moved on needs a
 * fresh preview.
 */
@Composable
fun BatchReviewScreenContent(
  uiState: BatchReviewUiState,
  onIntent: (BatchReviewIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val preview = session.preview

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("batch_review"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Selected edits",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("batch_review_headline"),
    )
    Text(
      text = "Sources remain available.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("batch_review_sources"),
    )

    StudioDivider()

    if (preview != null) {
      Text(
        text = "Removed " + durationLabel(preview.totalRemovedUs),
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("batch_review_total_removed"),
      )
      if (preview.preservedAssetIds.isNotEmpty()) {
        Text(
          text = "Preserved: " + preview.preservedAssetIds.joinToString(", "),
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("batch_review_preserved"),
        )
      }
      if (preview.isStaleFor(session.revision)) {
        Text(
          text = "The project changed since this preview. Preview it again before you apply.",
          style = StudioType.helper,
          color = colors.warning,
          modifier = Modifier.testTag("batch_review_stale"),
        )
      }
    } else {
      Text(
        text = "Nothing is selected.",
        style = StudioType.body,
        color = colors.muted,
        modifier = Modifier.testTag("batch_review_empty"),
      )
    }

    StudioPrimaryAction(
      label = "Apply selected",
      onClick = { onIntent(BatchReviewIntent.ApplySelected) },
      enabled = preview != null && !preview.isStaleFor(session.revision),
      unavailableReason = when {
        preview == null -> "Review a selection first."
        preview.isStaleFor(session.revision) -> "The project changed. Preview it again."
        else -> null
      },
      testTag = "batch_review_apply_selected",
    )

    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = "Adjust selection",
        onClick = { onIntent(BatchReviewIntent.AdjustSelection) },
        testTag = "batch_review_adjust_selection",
      )
      StudioTextAction(
        label = "Cancel",
        onClick = { onIntent(BatchReviewIntent.Cancel) },
        testTag = "batch_review_cancel",
      )
    }

    val record = uiState.operation ?: session.commitOperation()
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(BatchReviewIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "batch_review_operation",
      )
    }
  }
}

// ---- 103: keep the batch reversible ----------------------------------------------------------------

/** Everything the applied batch renders. */
data class BatchAppliedUiState(
  /** The rule model. Every decision about the batch belongs to it. */
  val session: CleanupBatchSession = CleanupBatchSession(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the applied batch can offer. */
sealed interface BatchAppliedIntent {
  /** The person undoes the whole group. */
  data object UndoGroup : BatchAppliedIntent

  /** The person opens the project history. */
  data object ViewHistory : BatchAppliedIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : BatchAppliedIntent
}

/**
 * Entry 103: keep the batch reversible.
 *
 * The original recording is kept and one Undo reverses the whole group. A repeated tap reuses
 * the same request, so there is one transaction and one revision change.
 */
@Composable
fun BatchAppliedScreenContent(
  uiState: BatchAppliedUiState,
  onIntent: (BatchAppliedIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("batch_applied"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Original recording kept",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("batch_applied_kept"),
    )
    Text(
      text = "Undo restores the group.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("batch_applied_undo_note"),
    )

    StudioPrimaryAction(
      label = "Undo group",
      onClick = { onIntent(BatchAppliedIntent.UndoGroup) },
      testTag = "batch_applied_undo_group",
    )
    StudioTextAction(
      label = "View history",
      onClick = { onIntent(BatchAppliedIntent.ViewHistory) },
      testTag = "batch_applied_view_history",
    )

    val record = uiState.operation ?: session.commitOperation()
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(BatchAppliedIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "batch_applied_operation",
      )
    }
  }
}

// ---- 104: find a previous decision ----------------------------------------------------------------

/** Everything the project history renders. */
data class ProjectHistoryUiState(
  /** The rule model. Every decision about the history belongs to it. */
  val history: CleanupHistory = CleanupHistory(),
  /** The material the history removed, for the removed-material route. */
  val removedMaterial: List<RemovedMaterial> = emptyList(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the project history can offer. */
sealed interface ProjectHistoryIntent {
  /** The person opens one entry of the history. */
  data class OpenEntry(val entryId: String) : ProjectHistoryIntent

  /** The person goes back to the cleanup review. */
  data object ReviewCleanup : ProjectHistoryIntent

  /** The person opens the removed material. */
  data object RemovedMaterial : ProjectHistoryIntent

  /** The person returns to the editor. The history stays. */
  data object ReturnToEditing : ProjectHistoryIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : ProjectHistoryIntent
}

/**
 * Entry 104: find a previous decision.
 *
 * The history survives leaving the editor. A suggestion and an accepted change are told apart
 * in plain text, and every entry names who proposed it.
 */
@Composable
fun ProjectHistoryScreenContent(
  uiState: ProjectHistoryUiState,
  onIntent: (ProjectHistoryIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val history = uiState.history

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("project_history"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Open an edit to see its effect.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("project_history_headline"),
    )

    history.entries.forEach { entry ->
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
      ) {
        Text(
          text = entry.command,
          style = StudioType.body,
          color = colors.ink,
          modifier = Modifier
            .testTag("project_history_command_" + entry.id)
            .clickable { onIntent(ProjectHistoryIntent.OpenEntry(entry.id)) },
        )
        Text(
          text = historyRevisionLine(entry),
          style = StudioType.time,
          color = colors.muted,
          modifier = Modifier.testTag("project_history_revision_" + entry.id),
        )
        Text(
          text = proposerLabel(entry.proposedBy),
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("project_history_proposer_" + entry.id),
        )
      }
      StudioDivider()
    }

    StudioPrimaryAction(
      label = "Review cleanup",
      onClick = { onIntent(ProjectHistoryIntent.ReviewCleanup) },
      testTag = "project_history_review_cleanup",
    )
    StudioTextAction(
      label = "Removed material",
      onClick = { onIntent(ProjectHistoryIntent.RemovedMaterial) },
      testTag = "project_history_removed_material",
    )
    StudioReturnAction(
      returnLabel = "Return to editing",
      onReturn = { onIntent(ProjectHistoryIntent.ReturnToEditing) },
      testTag = "project_history_return",
    )

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(ProjectHistoryIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "project_history_operation",
      )
    }
  }
}

/** The revisions an entry moved through, or that it was never applied. */
private fun historyRevisionLine(entry: CleanupHistoryEntry): String = when {
  entry.isSuggestion -> "Not applied"
  entry.previousRevision != null && entry.resultingRevision != null ->
    "Revision " + entry.previousRevision + " → " + entry.resultingRevision
  else -> "Applied"
}

/** Who proposed an entry, in plain words. */
private fun proposerLabel(proposedBy: EditActor): String = when (proposedBy) {
  EditActor.CREATOR -> "Changed by you"
  EditActor.ASSISTANT -> "Suggested by the assistant"
}

// ---- 105: inspect the receipt ----------------------------------------------------------------------

/** Everything the receipt renders. */
data class ReceiptDetailUiState(
  /** The stored receipt. */
  val receipt: CleanupReceipt = CleanupReceipt(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the receipt can offer. */
sealed interface ReceiptDetailIntent {
  /** The person undoes this edit. */
  data object UndoThisEdit : ReceiptDetailIntent

  /** The person opens the conflict of the newer edits. */
  data object NewerEditsConflict : ReceiptDetailIntent

  /** The person goes back to the history. */
  data object BackToHistory : ReceiptDetailIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : ReceiptDetailIntent
}

/**
 * Entry 105: inspect the receipt.
 *
 * The receipt names the command, the previous and the resulting revision, the affected ids, the
 * preserved media and the compensating action. When newer edits depend on the target, the
 * conflict is shown before anything is undone.
 */
@Composable
fun ReceiptDetailScreenContent(
  uiState: ReceiptDetailUiState,
  onIntent: (ReceiptDetailIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val receipt = uiState.receipt

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("receipt_detail"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Saved to project",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("receipt_detail_headline"),
    )

    StudioDivider()

    Text(
      text = receipt.command,
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("receipt_detail_command"),
    )
    Text(
      text = "Revision " + receipt.previousRevision + " → " + receipt.resultingRevision,
      style = StudioType.time,
      color = colors.muted,
      modifier = Modifier.testTag("receipt_detail_revisions"),
    )
    if (receipt.affectedIds.isNotEmpty()) {
      Text(
        text = "Affected: " + receipt.affectedIds.joinToString(", "),
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("receipt_detail_affected"),
      )
    }
    if (receipt.preservedMediaIds.isNotEmpty()) {
      Text(
        text = "Preserved: " + receipt.preservedMediaIds.joinToString(", "),
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("receipt_detail_preserved"),
      )
    }
    if (receipt.compensatingActionId.isNotBlank()) {
      Text(
        text = "Compensating action: " + receipt.compensatingActionId,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("receipt_detail_compensating"),
      )
    }

    if (receipt.requiresConflictPreview) {
      Text(
        text = "Newer edits depend on this one. Look at the conflict before you undo it.",
        style = StudioType.helper,
        color = colors.warning,
        modifier = Modifier.testTag("receipt_detail_conflict"),
      )
      StudioTextAction(
        label = "Newer edits conflict",
        onClick = { onIntent(ReceiptDetailIntent.NewerEditsConflict) },
        testTag = "receipt_detail_conflict_action",
      )
    }

    StudioPrimaryAction(
      label = "Undo this edit",
      onClick = { onIntent(ReceiptDetailIntent.UndoThisEdit) },
      enabled = !receipt.requiresConflictPreview,
      unavailableReason = if (receipt.requiresConflictPreview) {
        "Newer edits depend on this one. Look at the conflict first."
      } else {
        null
      },
      testTag = "receipt_detail_undo",
    )
    StudioReturnAction(
      returnLabel = "Back to history",
      onReturn = { onIntent(ReceiptDetailIntent.BackToHistory) },
      testTag = "receipt_detail_back",
    )

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(ReceiptDetailIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "receipt_detail_operation",
      )
    }
  }
}

// ---- 106: recover hidden material ------------------------------------------------------------------

/** Everything the removed material renders. */
data class RemovedMaterialUiState(
  /** The removed range, with the words and the source time it came from. */
  val material: RemovedMaterial = RemovedMaterial(),
  /** The history the removal belongs to. */
  val history: CleanupHistory = CleanupHistory(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the removed material can offer. */
sealed interface RemovedMaterialIntent {
  /** The person goes back to the history. */
  data object BackToHistory : RemovedMaterialIntent

  /** The person restores this removed range. */
  data object Restore : RemovedMaterialIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : RemovedMaterialIntent
}

/**
 * Entry 106: recover hidden material.
 *
 * The removed range keeps the words it held and the time they had in the source, so the speech
 * around it can be previewed. The original media is intact.
 */
@Composable
fun RemovedMaterialScreenContent(
  uiState: RemovedMaterialUiState,
  onIntent: (RemovedMaterialIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val material = uiState.material

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("removed_material"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Original media is intact.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("removed_material_headline"),
    )

    StudioDivider()

    if (material.sourceWords.isNotEmpty()) {
      Text(
        text = material.sourceWords.joinToString(" "),
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("removed_material_words"),
      )
    }
    Text(
      text = "At " + positionLabel(material.sourceTimeUs) + " in the source",
      style = StudioType.time,
      color = colors.muted,
      modifier = Modifier.testTag("removed_material_source_time"),
    )
    Text(
      text = "Preview the speech around it: " +
        positionLabel(material.previewRange.startUs) + " → " +
        positionLabel(material.previewRange.endUs),
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("removed_material_preview"),
    )

    StudioTextAction(
      label = "Restore",
      onClick = { onIntent(RemovedMaterialIntent.Restore) },
      testTag = "removed_material_restore",
    )
    StudioReturnAction(
      returnLabel = "Back to history",
      onReturn = { onIntent(RemovedMaterialIntent.BackToHistory) },
      testTag = "removed_material_back",
    )

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(RemovedMaterialIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "removed_material_operation",
      )
    }
  }
}

// ---- 107: undo without losing history ----------------------------------------------------------------

/** Everything the restored change renders. */
data class UndoRestoredUiState(
  /** What the undo produced. */
  val outcome: CleanupUndoOutcome? = null,
  /** The history after the undo. */
  val history: CleanupHistory = CleanupHistory(),
  /** The operation that is running, when one runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the restored change can offer. */
sealed interface UndoRestoredIntent {
  /** The person opens the project history. */
  data object ViewHistory : UndoRestoredIntent

  /** The person returns to the editor. */
  data object ReturnToEditor : UndoRestoredIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : UndoRestoredIntent
}

/**
 * Entry 107: undo without losing history.
 *
 * The original selection is restored by an inverse edit, the old transaction stays in the
 * history and no source media is deleted. A second undo of the same target reports that it is
 * already restored.
 */
@Composable
fun UndoRestoredScreenContent(
  uiState: UndoRestoredUiState,
  onIntent: (UndoRestoredIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val alreadyRestored = uiState.outcome is CleanupUndoOutcome.AlreadyRestored

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("undo_restored"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Original selection restored",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("undo_restored_headline"),
    )
    Text(
      text = "No source media deleted",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("undo_restored_media"),
    )

    if (alreadyRestored) {
      Text(
        text = "This change was already restored. Nothing was undone twice.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("undo_restored_already"),
      )
    }

    StudioPrimaryAction(
      label = "View history",
      onClick = { onIntent(UndoRestoredIntent.ViewHistory) },
      testTag = "undo_restored_view_history",
    )
    StudioReturnAction(
      returnLabel = "Return to editor",
      onReturn = { onIntent(UndoRestoredIntent.ReturnToEditor) },
      testTag = "undo_restored_return",
    )

    val record = uiState.operation
    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(UndoRestoredIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "undo_restored_operation",
      )
    }
  }
}
