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
 * Which review surface is on screen.
 *
 * The review flow of entries 095 to 112 is one path: the proposals, the pause, the join, the saved
 * change, the protected differences, the batch, the history, the receipt, the removed material,
 * the undo, and the assistant and repair surfaces that can interrupt it.
 */
enum class ReviewStep {
  CLEANUP,
  TIGHTEN,
  JOIN,
  SAVED_CHANGE,
  DIFFERENCE,
  NEGATION,
  BATCH,
  BATCH_REVIEW,
  BATCH_APPLIED,
  HISTORY,
  RECEIPT,
  REMOVED,
  RESTORED,
  CONFLICT,
  ASSISTANT,
  PROPOSAL,
  PLACED,
  REPAIR,
}

/**
 * Hosts the review and recovery surfaces of entries 095 to 112.
 *
 * The host owns the path between the surfaces and the sessions own every rule. Nothing is applied
 * to a project here and no engine runs: a proposal stays inert until a person commits it, and a
 * dismissal or a rejection leaves the project exactly as it was.
 */
@Composable
fun ReviewHost(
  clipId: String,
  onBack: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var step by rememberSaveable { mutableStateOf(ReviewStep.CLEANUP) }
  var review by remember { mutableStateOf(CleanupReviewSession(projectId = clipId)) }
  var pause by remember { mutableStateOf(PauseTighteningSession()) }
  var join by remember { mutableStateOf(JoinPreviewSession()) }
  var saved by remember { mutableStateOf(SavedChangeSession()) }
  var batch by remember { mutableStateOf(CleanupBatchSession(projectId = clipId)) }
  var history by remember { mutableStateOf(CleanupHistory(projectId = clipId)) }
  var material by remember { mutableStateOf(RemovedMaterial()) }
  var proposal by remember { mutableStateOf(AssistantProposalSession()) }

  Column(
    modifier = modifier
      .fillMaxSize()
      .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20)
      .testTag("review_host"),
  ) {
    StudioReturnAction(
      returnLabel = if (step == ReviewStep.CLEANUP) "Return to editor" else "Back to review",
      onReturn = { if (step == ReviewStep.CLEANUP) onBack() else step = ReviewStep.CLEANUP },
      testTag = "review_host_return",
    )

    when (step) {
      ReviewStep.CLEANUP -> CleanupReviewScreenContent(
        uiState = CleanupReviewUiState(session = review),
        onIntent = { intent ->
          when (intent) {
            is CleanupReviewIntent.Audition -> review = review.audition(intent.proposalId)
            is CleanupReviewIntent.Select -> review = review.select(intent.proposalId)
            is CleanupReviewIntent.Deselect -> review = review.deselect(intent.proposalId)
            is CleanupReviewIntent.Dismiss -> review = review.dismiss(intent.proposalId)
            CleanupReviewIntent.ReviewPause -> step = ReviewStep.TIGHTEN
            else -> step = ReviewStep.BATCH
          }
        },
      )

      ReviewStep.TIGHTEN -> PauseTighteningScreenContent(
        uiState = PauseTighteningUiState(session = pause),
        onIntent = { intent ->
          when (intent) {
            PauseTighteningIntent.CheckVisualMotion -> pause = pause.checkVisualMotion()
            PauseTighteningIntent.PreviewJoin -> {
              pause = pause.previewJoin()
              step = ReviewStep.JOIN
            }
            PauseTighteningIntent.KeepPause -> {
              pause = pause.keepPause()
              step = ReviewStep.CLEANUP
            }
            else -> Unit
          }
        },
      )

      ReviewStep.JOIN -> JoinPreviewScreenContent(
        uiState = JoinPreviewUiState(session = join),
        onIntent = { intent ->
          when (intent) {
            JoinPreviewIntent.ApplyCut -> {
              join = join.applyCut()
              step = ReviewStep.SAVED_CHANGE
            }
            JoinPreviewIntent.KeepOriginal -> {
              join = join.keepOriginal()
              step = ReviewStep.CLEANUP
            }
            else -> Unit
          }
        },
      )

      ReviewStep.SAVED_CHANGE -> SavedChangeScreenContent(
        uiState = SavedChangeUiState(session = saved),
        onIntent = { intent ->
          when (intent) {
            SavedChangeIntent.RestorePause -> {
              saved = saved.requestRestore()
              step = ReviewStep.RESTORED
            }
            SavedChangeIntent.ViewHistory -> step = ReviewStep.HISTORY
            SavedChangeIntent.KeepEditing -> onBack()
            else -> Unit
          }
        },
      )

      ReviewStep.DIFFERENCE -> FactualDifferenceScreenContent(
        uiState = FactualDifferenceUiState(),
        onIntent = { intent ->
          when (intent) {
            FactualDifferenceIntent.KeepBoth -> step = ReviewStep.CLEANUP
            FactualDifferenceIntent.ReviewAnotherExample -> step = ReviewStep.NEGATION
            else -> Unit
          }
        },
      )

      ReviewStep.NEGATION -> ChangedMeaningScreenContent(
        uiState = ChangedMeaningUiState(),
        onIntent = { intent ->
          when (intent) {
            ChangedMeaningIntent.KeepBoth -> step = ReviewStep.CLEANUP
            ChangedMeaningIntent.CompareNumbers -> step = ReviewStep.DIFFERENCE
            else -> Unit
          }
        },
      )

      ReviewStep.BATCH -> BatchSelectionScreenContent(
        uiState = BatchSelectionUiState(session = batch),
        onIntent = { intent ->
          when (intent) {
            is BatchSelectionIntent.Select -> batch = batch.select(intent.candidateId)
            is BatchSelectionIntent.Deselect -> batch = batch.deselect(intent.candidateId)
            BatchSelectionIntent.ReviewSelection -> {
              batch = batch.previewSelection()
              step = ReviewStep.BATCH_REVIEW
            }
            BatchSelectionIntent.Cancel -> step = ReviewStep.CLEANUP
            else -> Unit
          }
        },
      )

      ReviewStep.BATCH_REVIEW -> BatchReviewScreenContent(
        uiState = BatchReviewUiState(session = batch),
        onIntent = { intent ->
          when (intent) {
            BatchReviewIntent.ApplySelected -> {
              batch = batch.applySelected().completeCommit()
              history = batch.history
              step = ReviewStep.BATCH_APPLIED
            }
            BatchReviewIntent.AdjustSelection -> step = ReviewStep.BATCH
            BatchReviewIntent.Cancel -> step = ReviewStep.CLEANUP
            else -> Unit
          }
        },
      )

      ReviewStep.BATCH_APPLIED -> BatchAppliedScreenContent(
        uiState = BatchAppliedUiState(session = batch),
        onIntent = { intent ->
          when (intent) {
            BatchAppliedIntent.UndoGroup -> {
              val undone = batch.undoGroup()
              batch = undone.first
              history = undone.first.history
              step = ReviewStep.RESTORED
            }
            BatchAppliedIntent.ViewHistory -> step = ReviewStep.HISTORY
            else -> Unit
          }
        },
      )

      ReviewStep.HISTORY -> ProjectHistoryScreenContent(
        uiState = ProjectHistoryUiState(history = history),
        onIntent = { intent ->
          when (intent) {
            is ProjectHistoryIntent.OpenEntry -> step = ReviewStep.RECEIPT
            ProjectHistoryIntent.ReviewCleanup -> step = ReviewStep.CLEANUP
            ProjectHistoryIntent.RemovedMaterial -> step = ReviewStep.REMOVED
            ProjectHistoryIntent.ReturnToEditing -> onBack()
            else -> Unit
          }
        },
      )

      ReviewStep.RECEIPT -> ReceiptDetailScreenContent(
        uiState = ReceiptDetailUiState(),
        onIntent = { intent ->
          when (intent) {
            ReceiptDetailIntent.UndoThisEdit -> step = ReviewStep.RESTORED
            ReceiptDetailIntent.NewerEditsConflict -> step = ReviewStep.CONFLICT
            ReceiptDetailIntent.BackToHistory -> step = ReviewStep.HISTORY
            else -> Unit
          }
        },
      )

      ReviewStep.REMOVED -> RemovedMaterialScreenContent(
        uiState = RemovedMaterialUiState(material = material, history = history),
        onIntent = { intent ->
          when (intent) {
            RemovedMaterialIntent.BackToHistory -> step = ReviewStep.HISTORY
            RemovedMaterialIntent.Restore -> step = ReviewStep.RESTORED
            else -> Unit
          }
        },
      )

      ReviewStep.RESTORED -> UndoRestoredScreenContent(
        uiState = UndoRestoredUiState(history = history),
        onIntent = { intent ->
          when (intent) {
            UndoRestoredIntent.ViewHistory -> step = ReviewStep.HISTORY
            UndoRestoredIntent.ReturnToEditor -> onBack()
            else -> Unit
          }
        },
      )

      ReviewStep.CONFLICT -> StaleResultScreenContent(
        uiState = StaleResultUiState(),
        onIntent = { intent ->
          when (intent) {
            StaleResultIntent.KeepCurrentVersion -> onBack()
            else -> Unit
          }
        },
      )

      ReviewStep.ASSISTANT -> AssistantRequestScreenContent(
        uiState = AssistantRequestUiState(),
        onIntent = { intent ->
          when (intent) {
            AssistantRequestIntent.ReviewProposedEdit -> step = ReviewStep.PROPOSAL
            AssistantRequestIntent.EditManually -> onBack()
            else -> Unit
          }
        },
      )

      ReviewStep.PROPOSAL -> AssistantProposalScreenContent(
        uiState = AssistantProposalUiState(session = proposal),
        onIntent = { intent ->
          when (intent) {
            AssistantProposalIntent.Select -> proposal = proposal.select()
            AssistantProposalIntent.Apply -> step = ReviewStep.PLACED
            AssistantProposalIntent.Reject -> {
              proposal = proposal.reject()
              step = ReviewStep.CLEANUP
            }
            else -> Unit
          }
        },
      )

      ReviewStep.PLACED -> CutawayConfirmationScreenContent(
        uiState = CutawayConfirmationUiState(),
        onIntent = { intent ->
          when (intent) {
            CutawayConfirmationIntent.ViewHistory -> step = ReviewStep.HISTORY
            CutawayConfirmationIntent.Undo -> step = ReviewStep.RESTORED
            else -> Unit
          }
        },
      )

      ReviewStep.REPAIR -> MissingCapabilityScreenContent(
        uiState = MissingCapabilityUiState(),
        onIntent = { intent ->
          when (intent) {
            MissingCapabilityIntent.KeepCurrentVoice -> onBack()
            MissingCapabilityIntent.RetryAndReturn -> onBack()
            else -> Unit
          }
        },
      )
    }
  }
}
