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
import com.clipstudio.feature.editor.BatchAppliedScreenContent
import com.clipstudio.feature.editor.BatchAppliedUiState
import com.clipstudio.feature.editor.BatchReviewScreenContent
import com.clipstudio.feature.editor.BatchReviewUiState
import com.clipstudio.feature.editor.BatchSelectionScreenContent
import com.clipstudio.feature.editor.BatchSelectionUiState
import com.clipstudio.feature.editor.ChangedMeaningScreenContent
import com.clipstudio.feature.editor.ChangedMeaningUiState
import com.clipstudio.feature.editor.CleanupBatchSession
import com.clipstudio.feature.editor.CleanupCandidate
import com.clipstudio.feature.editor.CleanupHistory
import com.clipstudio.feature.editor.CleanupHistoryEntry
import com.clipstudio.feature.editor.CleanupHistoryKind
import com.clipstudio.feature.editor.CleanupProposal
import com.clipstudio.feature.editor.CleanupProposalKind
import com.clipstudio.feature.editor.CleanupReceipt
import com.clipstudio.feature.editor.CleanupReviewScreenContent
import com.clipstudio.feature.editor.CleanupReviewSession
import com.clipstudio.feature.editor.CleanupReviewUiState
import com.clipstudio.feature.editor.DifferenceGuard
import com.clipstudio.feature.editor.EditActor
import com.clipstudio.feature.editor.FactualDifferenceScreenContent
import com.clipstudio.feature.editor.FactualDifferenceUiState
import com.clipstudio.feature.editor.JoinPreviewScreenContent
import com.clipstudio.feature.editor.JoinPreviewUiState
import com.clipstudio.feature.editor.PauseTighteningScreenContent
import com.clipstudio.feature.editor.PauseTighteningSession
import com.clipstudio.feature.editor.PauseTighteningUiState
import com.clipstudio.feature.editor.ProjectHistoryScreenContent
import com.clipstudio.feature.editor.ProjectHistoryUiState
import com.clipstudio.feature.editor.ReceiptDetailScreenContent
import com.clipstudio.feature.editor.ReceiptDetailUiState
import com.clipstudio.feature.editor.RemovedMaterial
import com.clipstudio.feature.editor.RemovedMaterialScreenContent
import com.clipstudio.feature.editor.RemovedMaterialUiState
import com.clipstudio.feature.editor.SavedChangeReceipt
import com.clipstudio.feature.editor.SavedChangeScreenContent
import com.clipstudio.feature.editor.SavedChangeSession
import com.clipstudio.feature.editor.SavedChangeUiState
import com.clipstudio.feature.editor.TakeStatement
import com.clipstudio.feature.editor.TimeRange
import com.clipstudio.feature.editor.UndoRestoredScreenContent
import com.clipstudio.feature.editor.UndoRestoredUiState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the review and recovery section, entries 095 to 107.
 *
 * Every state is built from the real session object, so the screenshots show the real proposals,
 * the real ranges and the real receipts of the clip. Nothing here is a drawing of a state: the
 * screens render the same sessions the unit tests exercise.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class CleanupReviewScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  /** 095: the proposals of this clip. Nothing starts selected. */
  @Test
  fun view_095_cleanup() = capture("view_095_cleanup.png") {
    surface { CleanupReviewScreenContent(uiState = CleanupReviewUiState(session = review())) }
  }

  /** 096: one pause, with the picture still to be checked. */
  @Test
  fun view_096_tighten() = capture("view_096_tighten.png") {
    surface {
      PauseTighteningScreenContent(
        uiState = PauseTighteningUiState(session = PauseTighteningSession()),
      )
    }
  }

  /** 097: the join, with both original boundaries kept for Restore. */
  @Test
  fun view_097_join() = capture("view_097_join.png") {
    surface { JoinPreviewScreenContent(uiState = JoinPreviewUiState()) }
  }

  /** 098: the stored change, read back from the project. */
  @Test
  fun view_098_cutreceipt() = capture("view_098_cutreceipt.png") {
    surface { SavedChangeScreenContent(uiState = SavedChangeUiState(session = savedChange())) }
  }

  /** 099: two takes that say different numbers. Both are kept. */
  @Test
  fun view_099_difference() = capture("view_099_difference.png") {
    surface { FactualDifferenceScreenContent(uiState = FactualDifferenceUiState(guard = numbers())) }
  }

  /** 100: two takes that differ in name and in negation. Both are kept. */
  @Test
  fun view_100_negation() = capture("view_100_negation.png") {
    surface { ChangedMeaningScreenContent(uiState = ChangedMeaningUiState(guard = negation())) }
  }

  /** 101: the selection, with nothing applied. */
  @Test
  fun view_101_batch() = capture("view_101_batch.png") {
    surface { BatchSelectionScreenContent(uiState = BatchSelectionUiState(session = batch())) }
  }

  /** 102: the combined effect of the accepted set, before anything is applied. */
  @Test
  fun view_102_batchreview() = capture("view_102_batchreview.png") {
    surface { BatchReviewScreenContent(uiState = BatchReviewUiState(session = previewed())) }
  }

  /** 103: the applied group, which one Undo reverses. */
  @Test
  fun view_103_batchdone() = capture("view_103_batchdone.png") {
    surface { BatchAppliedScreenContent(uiState = BatchAppliedUiState(session = committed())) }
  }

  /** 104: the project history, with a suggestion and an accepted change. */
  @Test
  fun view_104_history() = capture("view_104_history.png") {
    surface {
      ProjectHistoryScreenContent(
        uiState = ProjectHistoryUiState(
          history = history(),
          removedMaterial = listOf(removedMaterial()),
        ),
      )
    }
  }

  /** 105: the stored receipt of one edit. */
  @Test
  fun view_105_detail() = capture("view_105_detail.png") {
    surface { ReceiptDetailScreenContent(uiState = ReceiptDetailUiState(receipt = receipt())) }
  }

  /** 106: the material the edit removed, still linked to its source words and time. */
  @Test
  fun view_106_removed() = capture("view_106_removed.png") {
    surface {
      RemovedMaterialScreenContent(
        uiState = RemovedMaterialUiState(material = removedMaterial(), history = history()),
      )
    }
  }

  /** 107: the undo, which appended an inverse edit. */
  @Test
  fun view_107_restored() = capture("view_107_restored.png") {
    surface { UndoRestoredScreenContent(uiState = UndoRestoredUiState(history = history())) }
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

  /** The proposals of entry 095: a pause, two similar takes and a possible false start. */
  private fun review(): CleanupReviewSession = CleanupReviewSession(
    projectId = "solar",
    revision = 12,
    proposals = listOf(
      CleanupProposal(
        id = "pause",
        title = "Pause 0.8 s",
        kind = CleanupProposalKind.PAUSE,
        proposedBy = EditActor.ASSISTANT,
        atUs = 3_200_000L,
        confidence = 0.98f,
        sourceRevision = 12,
      ),
      CleanupProposal(
        id = "takes",
        title = "Two similar takes",
        kind = CleanupProposalKind.SIMILAR_TAKES,
        proposedBy = EditActor.ASSISTANT,
        atUs = 12_000_000L,
        confidence = 0.91f,
        sourceRevision = 12,
        protectedDifference = true,
      ),
      CleanupProposal(
        id = "false-start",
        title = "Possible false start",
        kind = CleanupProposalKind.FALSE_START,
        proposedBy = EditActor.CREATOR,
        atUs = 20_000_000L,
        confidence = 0.42f,
        sourceRevision = 12,
      ),
    ),
  )

  /** The stored change of entry 098. */
  private fun savedChange(): SavedChangeSession = SavedChangeSession(
    receipt = SavedChangeReceipt(
      projectId = "solar",
      previousRevision = 16,
      resultingRevision = 17,
      affectedIds = listOf("sentence-2"),
      preservedMediaIds = listOf("take-1", "source-recording"),
    ),
  )

  /** The two takes of entry 099, which say different numbers. */
  private fun numbers(): DifferenceGuard = DifferenceGuard(
    left = TakeStatement(takeId = "take-1", label = "Take 1", text = "The train runs at 40 mph."),
    right = TakeStatement(takeId = "take-2", label = "Take 2", text = "The train runs at 30 mph."),
  )

  /** The two takes of entry 100, which differ in name and in negation. */
  private fun negation(): DifferenceGuard = DifferenceGuard(
    left = TakeStatement(takeId = "take-1", label = "Maya", text = "The train runs at night."),
    right = TakeStatement(
      takeId = "take-2",
      label = "Mia",
      text = "The train does not run at night.",
    ),
  )

  /** The batch of entry 101: two removable changes and one protected difference. */
  private fun batch(): CleanupBatchSession = CleanupBatchSession(
    projectId = "solar",
    revision = 12,
    candidates = listOf(
      CleanupCandidate(
        id = "pause",
        title = "Pause 0.8 s",
        range = TimeRange(3_200_000L, 4_000_000L),
        savedUs = 500_000L,
        sourceRevision = 12,
        sourceAssetId = "take-1",
        sourceWords = listOf("Even", "after", "dark."),
        sourceTimeUs = 3_200_000L,
      ),
      CleanupCandidate(
        id = "false-start",
        title = "Possible false start",
        range = TimeRange(20_000_000L, 20_600_000L),
        savedUs = 600_000L,
        sourceRevision = 12,
        sourceAssetId = "take-1",
      ),
      CleanupCandidate(
        id = "takes",
        title = "Two similar takes",
        range = TimeRange(12_000_000L, 13_000_000L),
        savedUs = 1_000_000L,
        protectedDifference = true,
        sourceRevision = 12,
      ),
    ),
  )

  /** The batch after the person selected both removable changes and previewed them. */
  private fun previewed(): CleanupBatchSession =
    batch().select("pause").select("false-start").previewSelection()

  /** The batch after the accepted set was applied once. */
  private fun committed(): CleanupBatchSession = previewed().applySelected().completeCommit()

  /** One removed range, still linked to its source words and source time. */
  private fun removedMaterial(): RemovedMaterial = RemovedMaterial(
    id = "removed-1",
    range = TimeRange(3_200_000L, 3_700_000L),
    sourceWords = listOf("Even", "after", "dark."),
    sourceTimeUs = 3_200_000L,
    sourceAssetId = "take-1",
    removedInTransactionId = "tx-cleanup-1",
  )

  /** The history of the project: one suggestion and one accepted change. */
  private fun history(): CleanupHistory = CleanupHistory(
    projectId = "solar",
    entries = listOf(
      CleanupHistoryEntry(
        id = "entry-1",
        kind = CleanupHistoryKind.ACCEPTED_CHANGE,
        proposedBy = EditActor.CREATOR,
        command = "Shorten pause",
        previousRevision = 16,
        resultingRevision = 17,
        affectedIds = listOf("sentence-2"),
        preservedMediaIds = listOf("take-1", "source-recording"),
        undoTargetId = "tx-cleanup-1",
        compensatingActionId = "inverse-tx-cleanup-1",
        removedMaterial = listOf(removedMaterial()),
      ),
      CleanupHistoryEntry(
        id = "entry-2",
        kind = CleanupHistoryKind.SUGGESTION,
        proposedBy = EditActor.ASSISTANT,
        command = "Possible false start",
      ),
    ),
    projectVersions = listOf(1, 2),
  )

  /** The stored receipt of the accepted change. */
  private fun receipt(): CleanupReceipt = CleanupReceipt(
    requestId = "apply-pause",
    transactionId = "tx-cleanup-1",
    projectId = "solar",
    command = "Shorten pause",
    previousRevision = 16,
    resultingRevision = 17,
    affectedIds = listOf("sentence-2"),
    preservedMediaIds = listOf("take-1", "source-recording"),
    compensatingActionId = "inverse-tx-cleanup-1",
  )
}
