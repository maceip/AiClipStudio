package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cleanup review rules of entries 095 to 107.
 *
 * These tests exercise the rules without a device: no audio engine is started, no analysis
 * engine runs and nothing is encoded. They are the contract the screens are built on.
 */
class CleanupReviewSessionTest {

  // ---- fixtures ----------------------------------------------------------------------------------

  /** The review of entry 095: a pause, two similar takes and a possible false start. */
  private fun reviewSession(): CleanupReviewSession = CleanupReviewSession(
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

  /** The batch of entry 101: two removable changes and one protected difference. */
  private fun batchSession(): CleanupBatchSession = CleanupBatchSession(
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

  /** The two takes of entry 099, which say different numbers. */
  private fun numberGuard(): DifferenceGuard = DifferenceGuard(
    left = TakeStatement(
      takeId = "take-1",
      label = "Take 1",
      text = "The train runs at 40 mph.",
    ),
    right = TakeStatement(
      takeId = "take-2",
      label = "Take 2",
      text = "The train runs at 30 mph.",
    ),
  )

  /** The two takes of entry 100, which differ in name and in negation. */
  private fun negationGuard(): DifferenceGuard = DifferenceGuard(
    left = TakeStatement(
      takeId = "take-1",
      label = "Maya",
      text = "The train runs at night.",
      speakerName = "Maya",
    ),
    right = TakeStatement(
      takeId = "take-2",
      label = "Mia",
      text = "The train does not run at night.",
      speakerName = "Mia",
    ),
  )

  /** One accepted change in the history. */
  private fun historyWithOneChange(): CleanupHistory = CleanupHistory(
    projectId = "solar",
    projectVersions = listOf(12, 13),
  ).withAcceptedChange(
    transactionId = "tx-1",
    command = "Cleanup",
    previousRevision = 12,
    resultingRevision = 13,
    affectedIds = listOf("composition"),
    preservedMediaIds = listOf("take-1"),
  )

  // ---- 095: review before cutting -----------------------------------------------------------------

  @Test
  fun nothing_starts_selected_even_for_a_high_confidence_match() {
    val session = reviewSession()

    assertTrue("Nothing starts selected", session.nothingSelected)
    assertTrue(session.selectedIds.isEmpty())

    val high = session.proposals.first { it.id == "pause" }
    assertEquals("The match is a high confidence one", 0.98f, high.confidence, 0.001f)
    assertFalse("A high confidence match is never preselected", high.id in session.selectedIds)
  }

  @Test
  fun a_protected_difference_is_never_selectable() {
    val selected = reviewSession().select("takes")

    assertTrue("A protected difference cannot be selected", selected.selectedIds.isEmpty())
    assertTrue("A protected difference is never offered", selected.selectableProposals.none { it.protectedDifference })
  }

  @Test
  fun a_dismissal_is_tied_to_the_revision_and_does_not_survive_a_revision_change() {
    val dismissed = reviewSession().dismiss("pause")

    assertTrue("The dismissal hides the proposal", dismissed.visibleProposals.none { it.id == "pause" })
    assertTrue("The dismissed proposal is not selected either", dismissed.selectedIds.isEmpty())

    val moved = dismissed.copy(revision = 13)
    assertTrue("A dismissal does not survive a revision change", moved.visibleProposals.any { it.id == "pause" })
    assertFalse(
      "A proposal of another revision is resolved again before it is used",
      moved.select("pause").selectedIds.contains("pause"),
    )
  }

  @Test
  fun auditioning_a_proposal_changes_nothing_in_the_project() {
    val auditioned = reviewSession().audition("pause").auditionReady()

    assertEquals("The audition names the proposal", "pause", auditioned.auditionedProposal!!.id)
    assertNull("The review never applies a revision", auditioned.appliedRevision)
    assertTrue("Auditioning selects nothing", auditioned.nothingSelected)
  }

  @Test
  fun keeping_everything_leaves_the_project_unchanged() {
    val kept = reviewSession().select("pause").keepEverything()

    assertTrue("Keeping everything drops the selection", kept.nothingSelected)
    assertNull("Keeping everything applies nothing", kept.appliedRevision)
  }

  @Test
  fun the_audition_has_one_operation_record_that_keeps_its_error() {
    val record = reviewSession().audition("pause").auditionFailed().auditionOperation()

    assertNotNull(record)
    assertEquals(OperationPhase.FAILED, record!!.phase)
    assertTrue("The error stays until it is resolved or dismissed", record.keepsErrorUntilDismissed)
    assertTrue(record.allows(OperationAction.RETRY))
    assertTrue(record.allows(OperationAction.DISMISS))
  }

  // ---- 096: leave room to breathe -----------------------------------------------------------------

  @Test
  fun the_pause_proposal_names_the_original_the_proposed_and_the_saved_time() {
    val proposal = PauseTighteningProposal(originalLengthUs = 800_000L, proposedLengthUs = 300_000L)

    assertEquals("The saved time is the difference", 500_000L, proposal.savedUs)
    assertTrue("The pause really gets shorter", proposal.shortens)
    assertEquals("0.8 s", durationLabel(proposal.originalLengthUs))
    assertEquals("0.3 s", durationLabel(proposal.proposedLengthUs))
  }

  @Test
  fun the_speech_on_either_side_of_the_pause_is_protected() {
    val session = PauseTighteningSession(
      proposal = PauseTighteningProposal(
        originalLengthUs = 800_000L,
        proposedLengthUs = 300_000L,
        speechBeforeUs = 2_000_000L,
        speechAfterUs = 1_500_000L,
      ),
    )

    assertTrue("The shortening stays inside the pause", session.proposal.speechOnBothSidesProtected)

    val changed = session.changeLength(5_000_000L)
    assertTrue("A length beyond the pause never reaches into the speech", changed.proposal.speechOnBothSidesProtected)
    assertEquals("The length never grows past the original pause", 800_000L, changed.proposal.proposedLengthUs)
  }

  @Test
  fun the_visual_motion_must_be_checked_before_the_pause_is_shortened() {
    val session = PauseTighteningSession()

    assertFalse("The pause may not be shortened before the picture is checked", session.canApply)

    val checked = session.checkVisualMotion()
    assertTrue(checked.canApply)
  }

  @Test
  fun quiet_footage_may_still_be_meaningful() {
    val session = PauseTighteningSession(
      proposal = PauseTighteningProposal(meaningfulQuietFootage = true),
    ).checkVisualMotion()

    assertFalse("A meaningful quiet part is not shortened", session.proposal.mayShorten)
    assertFalse(session.canApply)
  }

  @Test
  fun the_timings_are_examples_and_not_universal_thresholds() {
    val first = PauseTighteningProposal(originalLengthUs = 800_000L, proposedLengthUs = 300_000L)
    val second = PauseTighteningProposal(originalLengthUs = 1_200_000L, proposedLengthUs = 900_000L)

    assertFalse("These timings are never a threshold", first.universalThreshold)
    assertFalse("No other pause is measured against them either", second.universalThreshold)
  }

  @Test
  fun keeping_the_pause_saves_nothing_and_leaves_the_project_alone() {
    val kept = PauseTighteningSession().keepPause()

    assertTrue(kept.keptOriginal)
    assertEquals("Keeping the pause saves nothing", 0L, kept.savedUs)
    assertFalse(kept.canApply)
  }

  // ---- 097: listen on both sides -----------------------------------------------------------------

  @Test
  fun the_join_preview_loops_one_second_before_and_after_the_edit() {
    val session = JoinPreviewSession.of(
      proposalId = "pause",
      range = TimeRange(2_200_000L, 5_000_000L),
      originalPauseUs = 800_000L,
      proposedPauseUs = 300_000L,
    )

    assertEquals(
      "The loop covers one second before and one second after the edit",
      TimeRange(1_200_000L, 5_500_000L),
      session.loopRange,
    )
  }

  @Test
  fun both_original_boundaries_are_preserved_for_restore() {
    val session = JoinPreviewSession.of(
      proposalId = "pause",
      range = TimeRange(2_200_000L, 5_000_000L),
      originalPauseUs = 800_000L,
      proposedPauseUs = 300_000L,
    )

    assertEquals(
      "Both original boundaries are kept",
      listOf(2_200_000L, 5_000_000L),
      session.restoreBoundaries,
    )
  }

  @Test
  fun the_narration_after_the_pause_moves_earlier_by_the_saved_time() {
    val session = JoinPreviewSession.of(
      proposalId = "pause",
      range = TimeRange(2_200_000L, 5_000_000L),
      originalPauseUs = 800_000L,
      proposedPauseUs = 300_000L,
    )

    assertEquals("The cut saves half a second", 500_000L, session.savedUs)
    assertEquals("The narration moves half a second earlier", -500_000L, session.narrationShiftUs)
  }

  @Test
  fun nothing_is_committed_until_apply() {
    val session = JoinPreviewSession.of(
      proposalId = "pause",
      range = TimeRange(2_200_000L, 5_000_000L),
      originalPauseUs = 800_000L,
      proposedPauseUs = 300_000L,
    )

    assertFalse("The preview commits nothing", session.applied)

    val applied = session.applyCut()
    assertTrue(applied.applied)
    assertEquals("The applied cut keeps its request", "apply-pause", applied.appliedRequestId)

    assertFalse("Keeping the original applies nothing", session.keepOriginal().applied)
  }

  // ---- 098: see the saved change ------------------------------------------------------------------

  @Test
  fun a_saved_change_carries_a_revision_and_an_undo_target() {
    val receipt = SavedChangeReceipt(
      previousRevision = 12,
      resultingRevision = 13,
      durationBeforeUs = 24_000_000L,
      durationAfterUs = 23_500_000L,
      removedSilenceUs = 500_000L,
      undoTargetId = "tx-cleanup-1",
    )

    assertEquals(13, receipt.resultingRevision)
    assertTrue("The undo target is stored with the change", receipt.undoTargetSurvivesReopen)
    assertEquals("0.5 s", durationLabel(receipt.removedSilenceUs))
  }

  @Test
  fun reopening_the_project_does_not_erase_the_undo_target() {
    val reopened = SavedChangeSession(
      receipt = SavedChangeReceipt(undoTargetId = "tx-cleanup-1"),
    ).reopen()

    assertNotNull("The stored change survives the reopen", reopened.receipt)
    assertEquals("tx-cleanup-1", reopened.receipt!!.undoTargetId)
    assertTrue(reopened.receipt!!.undoTargetSurvivesReopen)
  }

  @Test
  fun the_confirmation_comes_from_the_stored_change() {
    val receipt = SavedChangeReceipt(
      durationBeforeUs = 24_000_000L,
      durationAfterUs = 23_500_000L,
    )

    assertEquals("24.0 s → 23.5 s", receipt.confirmation)
  }

  // ---- 099 and 100: the difference guard ---------------------------------------------------------

  @Test
  fun the_guard_compares_numbers_names_and_negations_separately() {
    val guard = numberGuard()

    assertNotNull("The different numbers are found", guard.numberDifference)
    assertEquals(CleanupDifferenceKind.NUMBER, guard.numberDifference!!.kind)
    assertEquals("40", guard.numberDifference!!.leftValue)
    assertEquals("30", guard.numberDifference!!.rightValue)
    assertNull("The two statements share their names", guard.nameDifference)
    assertNull("Neither statement negates", guard.negationDifference)
  }

  @Test
  fun the_guard_finds_a_name_and_a_negation_apart() {
    val guard = negationGuard()

    assertNotNull("The different names are found", guard.nameDifference)
    assertEquals(CleanupDifferenceKind.NAME, guard.nameDifference!!.kind)
    assertEquals("Maya", guard.nameDifference!!.leftValue)
    assertEquals("Mia", guard.nameDifference!!.rightValue)
    assertNotNull("The negation is found", guard.negationDifference)
    assertEquals(CleanupDifferenceKind.NEGATION, guard.negationDifference!!.kind)
    assertNull("There are no numbers to differ", guard.numberDifference)
  }

  @Test
  fun the_guard_only_concludes_that_both_are_kept() {
    val guard = numberGuard()

    assertEquals(DifferenceVerdict.BOTH_KEPT, guard.verdict)
    assertTrue(guard.bothKept)
    assertFalse("The guard never removes a performance", guard.autoDeleteAllowed)
  }

  @Test
  fun the_guard_never_infers_which_statement_is_true_from_order() {
    val left = TakeStatement(takeId = "a", label = "Take 1", text = "The train runs at 40 mph.", speakerName = "Maya")
    val right = TakeStatement(takeId = "b", label = "Take 2", text = "The train runs at 30 mph.", speakerName = "Mia")

    assertTrue("Both are kept", DifferenceGuard(left = left, right = right).bothKept)
    assertTrue(
      "Both are kept when the order changes",
      DifferenceGuard(left = right, right = left).bothKept,
    )
    assertEquals(
      DifferenceVerdict.BOTH_KEPT,
      DifferenceGuard(left = right, right = left).verdict,
    )
  }

  @Test
  fun without_alignment_or_semantic_support_only_exact_matches_count() {
    val exact = DifferenceGuard(
      left = TakeStatement(text = "The train runs at night."),
      right = TakeStatement(text = "The train runs at  night."),
    )
    assertTrue("The same words are an exact match", exact.exactMatch)
    assertTrue(exact.maySuggestDuplicate)

    val near = DifferenceGuard(
      left = TakeStatement(text = "The train runs at night."),
      right = TakeStatement(text = "The train runs at night, slowly."),
    )
    assertFalse("A near match is not an exact match", near.exactMatch)
    assertFalse(
      "Without support only an exact match may be called a duplicate",
      near.maySuggestDuplicate,
    )
  }

  @Test
  fun a_protected_difference_forbids_a_duplicate_suggestion() {
    val guard = numberGuard()

    assertTrue(guard.hasProtectedDifference)
    assertFalse("A different number never authorises a duplicate", guard.maySuggestDuplicate)
  }

  @Test
  fun a_duplicate_may_be_compared_only_with_reliable_alignment_and_semantic_support() {
    val supported = DifferenceGuard(
      left = TakeStatement(
        text = "The train runs at night.",
        alignmentReliable = true,
        semanticSupportAvailable = true,
      ),
      right = TakeStatement(
        text = "The train runs at night, slowly.",
        alignmentReliable = true,
        semanticSupportAvailable = true,
      ),
    )

    assertTrue(supported.alignmentComparable)
    assertTrue(supported.semanticSupportAvailable)
    assertTrue("With the support a near match may be compared", supported.maySuggestDuplicate)
  }

  @Test
  fun the_difference_sentence_names_the_numbers_apart() {
    assertEquals("Different numbers.", differenceSentence(numberGuard()))
    assertEquals("Name and negation differ.", differenceSentence(negationGuard()))
  }

  // ---- 101 and 102: the batch ---------------------------------------------------------------------

  @Test
  fun nothing_starts_selected_in_the_batch() {
    assertTrue("Nothing starts selected", batchSession().selectedIds.isEmpty())
  }

  @Test
  fun protected_differences_are_excluded_from_the_selection() {
    val selected = batchSession().select("takes")

    assertTrue("A protected difference is never selected", selected.selectedIds.isEmpty())
    assertTrue(selected.selectableCandidates.none { it.protectedDifference })
  }

  @Test
  fun overlapping_ranges_must_be_resolved_before_the_savings_are_summed() {
    val session = CleanupBatchSession(
      projectId = "solar",
      revision = 12,
      candidates = listOf(
        CleanupCandidate(
          id = "a",
          range = TimeRange(1_000_000L, 3_000_000L),
          savedUs = 500_000L,
          sourceRevision = 12,
        ),
        CleanupCandidate(
          id = "b",
          range = TimeRange(2_000_000L, 4_000_000L),
          savedUs = 700_000L,
          sourceRevision = 12,
        ),
      ),
    ).select("a").select("b")

    assertTrue("The overlapping ranges are found", session.requiresOverlapResolution)
    assertNull("The savings are not summed while the ranges overlap", session.totalSavedUs)
    assertNull("There is nothing to preview while the ranges overlap", session.previewSelection().preview)
  }

  @Test
  fun the_combined_effect_reports_the_total_removed_and_the_preserved_media() {
    val preview = batchSession().select("pause").select("false-start").previewSelection().preview

    assertNotNull(preview)
    assertEquals("The total time removed is the sum of the selection", 1_100_000L, preview!!.totalRemovedUs)
    assertEquals("The preserved media is named", listOf("take-1"), preview.preservedAssetIds)
    assertEquals("Both ranges are named", 2, preview.removedRanges.size)
  }

  @Test
  fun a_stale_project_revision_requires_a_fresh_preview() {
    val previewed = batchSession().select("pause").previewSelection()
    assertNotNull(previewed.preview)

    val moved = previewed.copy(revision = 13)
    assertTrue("The preview of another revision is stale", moved.preview!!.isStaleFor(moved.revision))
    assertNull("A stale preview is refused", moved.applySelected().commit)
  }

  @Test
  fun selecting_again_invalidates_the_preview() {
    val previewed = batchSession().select("pause").previewSelection()
    assertNotNull(previewed.preview)

    assertNull(
      "The preview belongs to the selection it was made for",
      previewed.select("false-start").preview,
    )
  }

  // ---- 103: keep the batch reversible -------------------------------------------------------------

  @Test
  fun a_duplicate_tap_reuses_the_same_request() {
    val first = batchSession().select("pause").previewSelection().applySelected()
    assertNotNull(first.commit)

    val second = first.applySelected()
    assertEquals("The repeated tap reuses the same request", first.commit!!.requestId, second.commit!!.requestId)
    assertEquals("There is one transaction", first.commit!!.transactionId, second.commit!!.transactionId)
    assertEquals("The revision did not move twice", first.revision, second.revision)
  }

  @Test
  fun the_batch_lands_as_one_transaction_and_one_revision_change() {
    val landed = batchSession()
      .select("pause")
      .select("false-start")
      .previewSelection()
      .applySelected()
      .completeCommit()

    assertEquals("The revision moved once", 13, landed.revision)
    assertEquals(13, landed.commit!!.resultingRevision)
    assertEquals("The whole group is one transaction", 1, landed.history.acceptedChanges.size)
    assertEquals("Both changes are in the group", 2, landed.commit!!.selectedIds.size)
  }

  @Test
  fun an_interrupted_commit_leaves_nothing_half_applied() {
    val running = batchSession().select("pause").previewSelection().applySelected()
    assertEquals(CleanupBatchCommitState.COMMITTING, running.commit!!.state)

    val interrupted = running.interruptCommit()
    assertTrue(interrupted.commit!!.interrupted)
    assertTrue("Nothing of the batch is applied", interrupted.commit!!.nothingHalfApplied)
    assertEquals("The revision did not move", 12, interrupted.revision)
    assertTrue("Nothing was written to the history", interrupted.history.entries.isEmpty())
  }

  @Test
  fun one_undo_reverses_the_whole_group() {
    val landed = batchSession()
      .select("pause")
      .select("false-start")
      .previewSelection()
      .applySelected()
      .completeCommit()

    val (undone, outcome) = landed.undoGroup()
    assertTrue("The group is undone in one step", outcome is CleanupUndoOutcome.Applied)

    val applied = outcome as CleanupUndoOutcome.Applied
    assertEquals("The inverse covers the whole group", 2, applied.inverse.affectedIds.size)
    assertEquals("The transaction of the batch stays in the history", 2, undone.history.acceptedChanges.size)
  }

  @Test
  fun the_batch_commit_has_one_operation_record() {
    val running = batchSession().select("pause").previewSelection().applySelected()

    val record = running.commitOperation()
    assertNotNull(record)
    assertEquals(OperationPhase.PENDING, record!!.phase)

    val failed = running.interruptCommit().commitOperation()
    assertNotNull(failed)
    assertEquals(OperationPhase.FAILED, failed!!.phase)
    assertTrue("The error stays until it is resolved or dismissed", failed.keepsErrorUntilDismissed)
    assertTrue(failed.allows(OperationAction.RETRY))
  }

  // ---- 104 and 105: the history and the receipt ----------------------------------------------------

  @Test
  fun the_history_survives_leaving_the_editor() {
    val left = historyWithOneChange().leaveEditor()

    assertEquals("The history stays after leaving the editor", 1, left.entries.size)
    assertNotNull(left.entry("tx-1"))
  }

  @Test
  fun a_suggestion_is_kept_apart_from_an_accepted_change() {
    val history = CleanupHistory()
      .withSuggestion(id = "sug-1", command = "Tighten the pause", proposedBy = EditActor.ASSISTANT)
      .withAcceptedChange(
        transactionId = "tx-1",
        command = "Cleanup",
        previousRevision = 12,
        resultingRevision = 13,
        affectedIds = listOf("composition"),
        preservedMediaIds = listOf("take-1"),
      )

    assertEquals(1, history.suggestions.size)
    assertEquals(1, history.acceptedChanges.size)
    assertTrue(history.entry("sug-1")!!.isSuggestion)
    assertNull("A suggestion was never applied", history.entry("sug-1")!!.previousRevision)
    assertNull("A suggestion has no undo target", history.entry("sug-1")!!.undoTargetId)
  }

  @Test
  fun the_history_names_who_proposed_a_change() {
    val history = CleanupHistory()
      .withSuggestion(id = "sug-1", command = "Tighten the pause", proposedBy = EditActor.ASSISTANT)
      .withAcceptedChange(
        transactionId = "tx-1",
        command = "Cleanup",
        previousRevision = 12,
        resultingRevision = 13,
        affectedIds = listOf("composition"),
        preservedMediaIds = listOf("take-1"),
        proposedBy = EditActor.CREATOR,
      )

    assertEquals(EditActor.ASSISTANT, history.entry("sug-1")!!.proposedBy)
    assertEquals(EditActor.CREATOR, history.entry("tx-1")!!.proposedBy)
  }

  @Test
  fun the_receipt_records_the_command_the_revisions_the_ids_the_media_and_the_compensating_action() {
    val receipt = CleanupReceipt(
      requestId = "req-1",
      transactionId = "tx-1",
      projectId = "solar",
      command = "Cleanup",
      previousRevision = 12,
      resultingRevision = 13,
      affectedIds = listOf("composition", "voice-2"),
      preservedMediaIds = listOf("take-1"),
      compensatingActionId = "undo-tx-1",
    )

    assertEquals("Cleanup", receipt.command)
    assertEquals(12, receipt.previousRevision)
    assertEquals(13, receipt.resultingRevision)
    assertEquals(listOf("composition", "voice-2"), receipt.affectedIds)
    assertEquals(listOf("take-1"), receipt.preservedMediaIds)
    assertEquals("undo-tx-1", receipt.compensatingActionId)
    assertEquals("The undo targets the transaction", "tx-1", receipt.undoTargetId)
    assertFalse(receipt.requiresConflictPreview)
  }

  @Test
  fun undo_targets_a_transaction_rather_than_the_screen() {
    assertEquals("tx-1", historyWithOneChange().undoTargetOf("tx-1"))
  }

  @Test
  fun a_dependent_later_edit_is_previewed_as_a_conflict_before_the_undo() {
    val history = historyWithOneChange().withAcceptedChange(
      transactionId = "tx-2",
      command = "Replace the shot",
      previousRevision = 13,
      resultingRevision = 14,
      affectedIds = listOf("composition"),
      preservedMediaIds = listOf("take-1"),
    )

    assertEquals("The dependent change is found", 1, history.dependentsOf("tx-1").size)

    val outcome = history.undo("tx-1")
    assertTrue("The conflict is previewed first", outcome is CleanupUndoOutcome.Conflict)
    assertEquals("Nothing was undone", 2, history.entries.size)
  }

  // ---- 106: recover hidden material ---------------------------------------------------------------

  @Test
  fun the_removed_range_keeps_its_source_words_and_source_time() {
    val material = RemovedMaterial(
      id = "removed-1",
      range = TimeRange(3_200_000L, 3_700_000L),
      sourceWords = listOf("Even", "after", "dark."),
      sourceTimeUs = 3_200_000L,
      sourceAssetId = "take-1",
      removedInTransactionId = "tx-1",
    )

    assertEquals(listOf("Even", "after", "dark."), material.sourceWords)
    assertEquals(3_200_000L, material.sourceTimeUs)
    assertTrue("The source media is intact", material.sourceIntact)
  }

  @Test
  fun the_speech_around_the_removed_range_can_be_previewed() {
    val material = RemovedMaterial(sourceTimeUs = 3_200_000L)

    assertEquals(TimeRange(2_200_000L, 4_200_000L), material.previewRange)
  }

  @Test
  fun restoring_an_earlier_cut_preserves_unrelated_later_changes() {
    val history = CleanupHistory()
      .withAcceptedChange(
        transactionId = "tx-1",
        command = "Cleanup",
        previousRevision = 12,
        resultingRevision = 13,
        affectedIds = listOf("removed-1"),
        preservedMediaIds = listOf("take-1"),
        removedMaterial = listOf(
          RemovedMaterial(
            id = "removed-1",
            sourceWords = listOf("Even", "after", "dark."),
            sourceTimeUs = 3_200_000L,
            sourceAssetId = "take-1",
            removedInTransactionId = "tx-1",
          ),
        ),
      )
      .withAcceptedChange(
        transactionId = "tx-2",
        command = "Replace the shot",
        previousRevision = 13,
        resultingRevision = 14,
        affectedIds = listOf("shot-1"),
        preservedMediaIds = listOf("take-2"),
      )

    val outcome = history.restoreRemoved("removed-1")
    assertTrue(outcome is CleanupUndoOutcome.Applied)

    val restored = (outcome as CleanupUndoOutcome.Applied).history
    assertEquals("The restore is appended", 3, restored.entries.size)
    assertEquals("The later change is untouched", 14, restored.entry("tx-2")!!.resultingRevision)
    assertEquals(listOf("shot-1"), restored.entry("tx-2")!!.affectedIds)
  }

  // ---- 107: undo without losing history ------------------------------------------------------------

  @Test
  fun the_undo_appends_an_inverse_and_keeps_the_old_transaction() {
    val outcome = historyWithOneChange().undo("tx-1")
    assertTrue(outcome is CleanupUndoOutcome.Applied)

    val applied = outcome as CleanupUndoOutcome.Applied
    val after = applied.history
    assertEquals("The inverse is appended", 2, after.entries.size)
    assertNotNull("The old transaction stays", after.entry("tx-1"))
    assertEquals("Undo Cleanup", applied.inverse.command)
    assertEquals("The inverse targets the same transaction", "tx-1", applied.inverse.undoTargetId)
  }

  @Test
  fun a_second_undo_of_the_same_target_reports_already_restored() {
    val first = historyWithOneChange().undo("tx-1")
    val second = (first as CleanupUndoOutcome.Applied).history.undo("tx-1")

    assertTrue(
      "The second undo reports that it is already restored",
      second is CleanupUndoOutcome.AlreadyRestored,
    )
    assertEquals(
      "Nothing was inverted twice",
      2,
      (second as CleanupUndoOutcome.AlreadyRestored).history.entries.size,
    )
  }

  @Test
  fun the_project_versions_stay_separate_from_the_edit_history() {
    val outcome = historyWithOneChange().undo("tx-1")
    val after = (outcome as CleanupUndoOutcome.Applied).history

    assertEquals("The versions are not touched by the undo", listOf(12, 13), after.projectVersions)
    assertEquals("The edit history grew by one", 2, after.entries.size)
  }

  @Test
  fun no_source_media_is_deleted_by_an_undo() {
    val outcome = historyWithOneChange().undo("tx-1")
    val after = (outcome as CleanupUndoOutcome.Applied).history

    assertEquals(
      "The source media is still preserved",
      listOf("take-1"),
      after.entry("undo-tx-1")!!.preservedMediaIds,
    )
  }

  // ---- the labels ---------------------------------------------------------------------------------

  @Test
  fun the_labels_are_derived_from_the_measured_times() {
    assertEquals("0:03.2", positionLabel(3_200_000L))
    assertEquals("0:12.0", positionLabel(12_000_000L))
    assertEquals("0.8 s", durationLabel(800_000L))
    assertEquals("24.0 s", durationLabel(24_000_000L))
  }
}
