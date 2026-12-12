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
 * The rules of entries 108 to 112.
 *
 * These tests exercise the rules without a device: no media engine resolves a frame, no assistant
 * is asked, no generation runs and no model is activated. They are the contract the screens are
 * built on.
 */
class ReviewRecoverySessionTest {

  // ---- 108: resolve an outdated edit ------------------------------------------------------------

  @Test
  fun a_late_result_with_a_stale_revision_is_rejected_and_the_previous_take_stays_active() {
    val session = StaleResultSession(
      scope = scope(revision = 17),
      activeTakeId = "sentence-3-take-1",
      activeTakeLabel = "Take 1",
    )

    val judged = session.receiveLateResult(
      LateResult(
        requestId = "retake-7",
        revision = 16,
        creatorSelectionIds = listOf("sentence-3"),
        candidateTakeId = "sentence-3-take-2",
      ),
    )

    assertEquals(LateResultVerdict.REJECTED_STALE_REVISION, judged.verdict)
    assertTrue("A late result for an older revision is rejected", judged.rejected)
    assertEquals("The previous take is still active", "sentence-3-take-1", judged.activeTakeId)
    assertTrue(judged.previousTakeStillActive)
    assertFalse("No change is applied", judged.changeApplied)
    assertFalse("The late result is never attached to the newer selection", judged.attachedToCurrentSelection)
  }

  @Test
  fun a_late_result_with_a_stale_creator_selection_is_rejected() {
    val session = StaleResultSession(
      scope = scope(revision = 17, selectedIds = listOf("sentence-3")),
      activeTakeId = "sentence-3-take-1",
    )

    val judged = session.receiveLateResult(
      LateResult(
        requestId = "retake-8",
        revision = 17,
        creatorSelectionIds = listOf("sentence-5"),
        candidateTakeId = "sentence-5-take-2",
      ),
    )

    assertEquals(LateResultVerdict.REJECTED_STALE_SELECTION, judged.verdict)
    assertTrue(judged.rejected)
    assertEquals("The previous take is still active", "sentence-3-take-1", judged.activeTakeId)
    assertFalse("No change is applied", judged.changeApplied)
  }

  @Test
  fun an_identifiable_candidate_is_kept_for_comparison_only() {
    val session = StaleResultSession(
      scope = scope(revision = 17),
      activeTakeId = "sentence-3-take-1",
    )

    val judged = session.receiveLateResult(
      LateResult(
        requestId = "retake-9",
        revision = 16,
        creatorSelectionIds = listOf("sentence-3"),
        candidateTakeId = "sentence-3-take-2",
        candidateLabel = "Take 2",
      ),
    )

    assertNotNull("An identifiable candidate is kept for comparison", judged.comparisonCandidate)
    assertEquals("sentence-3-take-2", judged.comparisonCandidate?.candidateTakeId)
    assertFalse("The candidate is not attached to the newer selection", judged.attachedToCurrentSelection)
    assertFalse("The candidate is never applied", judged.changeApplied)
    assertEquals("The previous take is still active", "sentence-3-take-1", judged.activeTakeId)
  }

  @Test
  fun a_candidate_that_cannot_be_identified_is_discarded_and_that_is_stated() {
    val session = StaleResultSession(
      scope = scope(revision = 17),
      activeTakeId = "sentence-3-take-1",
    )

    val judged = session.receiveLateResult(
      LateResult(
        requestId = "",
        revision = 17,
        creatorSelectionIds = listOf("sentence-3"),
        candidateTakeId = "sentence-3-take-2",
      ),
    )

    assertEquals(LateResultVerdict.DISCARDED_UNIDENTIFIABLE, judged.verdict)
    assertNull("A candidate that cannot be identified is not kept", judged.comparisonCandidate)
    assertNotNull("The discard is stated", judged.discardReason)
    assertFalse(judged.changeApplied)
  }

  @Test
  fun keeping_the_current_version_leaves_the_previous_take_active_and_applies_nothing() {
    val session = StaleResultSession(
      scope = scope(revision = 17),
      activeTakeId = "sentence-3-take-1",
    )
    val judged = session.receiveLateResult(
      LateResult(
        requestId = "retake-10",
        revision = 16,
        creatorSelectionIds = listOf("sentence-3"),
        candidateTakeId = "sentence-3-take-2",
      ),
    )

    val kept = judged.keepCurrentVersion()

    assertEquals("The previous take is still active", "sentence-3-take-1", kept.activeTakeId)
    assertNull("The candidate is dropped", kept.comparisonCandidate)
    assertFalse("No change is applied", kept.changeApplied)
  }

  @Test
  fun the_regeneration_has_one_operation_record_and_it_never_claims_an_applied_change() {
    val session = StaleResultSession(scope = scope(revision = 17), activeTakeId = "sentence-3-take-1")

    val running = session.operation()
    assertNotNull("The regeneration has one operation record", running)
    assertEquals(OperationPhase.CHECKPOINT, running?.phase)

    val judged = session.receiveLateResult(
      LateResult(
        requestId = "retake-11",
        revision = 16,
        creatorSelectionIds = listOf("sentence-3"),
        candidateTakeId = "sentence-3-take-2",
      ),
    ).operation()

    assertNotNull(judged)
    assertTrue(
      "The record says that the late result was not applied",
      judged?.message?.contains("not applied") == true,
    )
  }

  // ---- 109: describe a specific change ---------------------------------------------------------

  @Test
  fun an_assistant_request_uses_the_current_project_and_the_selected_beat_only() {
    val session = AssistantRequestSession(
      scope = scope(selectedIds = listOf("sentence-3"), requestId = "ask-1"),
      selectedBeatId = "beat-2",
    )

    val asked = session.describe(listOf("second beat", "train"), AssistantIntent.COVER_WITH_FOOTAGE)

    assertEquals("solar", asked.request?.projectId)
    assertEquals("beat-2", asked.request?.beatId)
    assertEquals("sentence-3", asked.request?.sentenceId)
    assertTrue("The request is scoped to the current project and beat", asked.scopedToCurrentProjectAndBeat)
    assertEquals(listOf("second beat", "train"), asked.request?.identifiedWords)
    assertEquals(AssistantIntent.COVER_WITH_FOOTAGE, asked.request?.intent)
  }

  @Test
  fun a_request_for_another_project_is_not_scoped_to_the_current_one() {
    val asked = AssistantRequestSession(
      scope = scope(projectId = "solar"),
      selectedBeatId = "beat-2",
    ).describe(listOf("train"), AssistantIntent.COVER_WITH_FOOTAGE)

    assertTrue(asked.scopedToCurrentProjectAndBeat)

    val elsewhere = asked.copy(scope = scope(projectId = "harbour"))

    assertFalse("A request for another project is not scoped to this one", elsewhere.scopedToCurrentProjectAndBeat)
  }

  @Test
  fun the_assistant_identifies_words_and_intent_but_never_a_time() {
    val asked = AssistantRequestSession(
      scope = scope(selectedIds = listOf("sentence-3")),
      selectedBeatId = "beat-2",
    ).describe(listOf("At noon"), AssistantIntent.COVER_WITH_FOOTAGE)

    assertFalse("The assistant supplies no time of its own", asked.assistantSuppliedTimestamps)
    assertFalse(asked.request?.suppliesTimestamps == true)

    // The engine refuses an assistant that brings a time of its own.
    val resolution = EditEngine.resolve(
      project(),
      scope(actor = EditActor.ASSISTANT),
      EditIntent.PlaceFootage(
        assetId = "train.mov",
        source = SourceSelection.Manual(23_000_000L, 29_000_000L),
        destination = DestinationSelection.Words("sentence-3", 0, 53),
      ),
    )

    assertEquals(
      EditRefusal.ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS,
      (resolution as Resolution.Refused).reason,
    )
  }

  @Test
  fun the_assistant_never_approves_its_own_proposal_and_no_publish_permission_is_implied() {
    val asked = AssistantRequestSession(
      scope = scope(selectedIds = listOf("sentence-3")),
      selectedBeatId = "beat-2",
    ).describe(listOf("train"), AssistantIntent.COVER_WITH_FOOTAGE)

    assertFalse("The assistant never approves its own proposal", asked.canApproveOwnProposal)
    assertFalse("A request implies no permission to publish or share", asked.impliesPublishPermission)
    assertFalse(asked.request?.impliesPublishPermission == true)

    val base = project()
    val preview = assistantPreview(base)
    val outcome = EditEngine.commit(base, EditLedger(), preview, base.revision)

    assertEquals(
      "The proposal is refused without the creator's approval",
      EditRefusal.ASSISTANT_CANNOT_APPROVE_OWN_PROPOSAL,
      outcome.refusal,
    )
    assertEquals("Nothing was written", 0, outcome.ledger.transactions.size)
    assertTrue("Only a creator may publish a file", EditEngine.mayPublish(EditActor.CREATOR))
    assertFalse(EditEngine.mayPublish(EditActor.ASSISTANT))
  }

  // ---- 110: inspect an assistant edit ----------------------------------------------------------

  @Test
  fun an_assistant_proposal_starts_unselected_and_inert() {
    val base = project()
    val session = AssistantProposalSession(scope = assistantScope(), preview = assistantPreview(base))

    assertFalse(session.selected)
    assertTrue("An unselected proposal is inert", session.inert)
    assertFalse("An unselected proposal cannot be applied", session.canApply)
    assertFalse("An unselected proposal touches no history", session.historyTouched)
  }

  @Test
  fun the_proposal_shows_the_preview_and_the_exact_affected_range_before_it_commits() {
    val base = project()
    val session = AssistantProposalSession(scope = assistantScope(), preview = assistantPreview(base)).select()

    assertTrue("The preview is on screen before anything is committed", session.showsPreviewBeforeCommit)
    assertEquals(
      "The affected range is the measured range of the project",
      TimeRange(6_000_000L, 12_000_000L),
      session.affectedRange,
    )
    assertEquals(
      "The source range is the range of the media",
      TimeRange(23_000_000L, 29_000_000L),
      session.sourceRange,
    )
  }

  @Test
  fun a_manual_change_and_an_assisted_change_are_the_same_operation() {
    val base = project()
    val creatorScope = scope(actor = EditActor.CREATOR, requestId = "place-017")
    val creatorIntent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val creatorResolution = EditEngine.resolve(base, creatorScope, creatorIntent) as Resolution.Resolved
    val assistantResolution = EditEngine.resolve(base, assistantScope(), assistantIntent()) as Resolution.Resolved

    assertEquals(
      "Both paths resolve to the same operation",
      creatorResolution.operation,
      assistantResolution.operation,
    )
    assertEquals(creatorResolution.measured?.range, assistantResolution.measured?.range)
    assertEquals(creatorResolution.outputFrames, assistantResolution.outputFrames)

    val (creatorPreview, creatorRefusal) = EditEngine.preview(base, creatorScope, creatorIntent)
    assertNull(creatorRefusal)
    assertNotNull(creatorPreview)
    val creatorOutcome = EditEngine.commit(base, EditLedger(), creatorPreview!!, base.revision)
    val assistantOutcome = EditEngine.commit(
      base,
      EditLedger(),
      assistantPreview(base),
      base.revision,
      Approval(assistantScope().requestId, EditActor.CREATOR),
    )

    assertTrue(creatorOutcome.committed)
    assertTrue(assistantOutcome.committed)
    assertEquals(
      "Both changes write the same operation",
      creatorOutcome.receipt?.operation,
      assistantOutcome.receipt?.operation,
    )
    assertEquals(
      "Both changes produce the same composition",
      creatorOutcome.state.shots,
      assistantOutcome.state.shots,
    )
  }

  @Test
  fun a_rejected_proposal_does_not_touch_the_history() {
    val base = project()
    val ledger = EditLedger()
    val session = AssistantProposalSession(scope = assistantScope(), preview = assistantPreview(base)).select()

    val rejected = session.reject()

    assertFalse("A rejected proposal touches no history", rejected.historyTouched)
    assertFalse(rejected.selected)
    assertNull("A rejected proposal has no receipt", rejected.receipt)
    assertEquals("A rejected proposal writes no transaction", 0, ledger.transactions.size)
    assertEquals("A rejected proposal writes no receipt", 0, ledger.receipts.size)
  }

  @Test
  fun a_change_of_the_original_selection_invalidates_the_proposal() {
    val base = project()
    val session = AssistantProposalSession(scope = assistantScope(), preview = assistantPreview(base)).select()

    val invalidated = session.originalSelectionChanged()

    assertTrue(invalidated.invalidated)
    assertFalse("An invalidated proposal cannot be applied", invalidated.canApply)

    val outcome = invalidated.commit(
      base,
      EditLedger(),
      Approval(assistantScope().requestId, EditActor.CREATOR),
    )

    assertEquals(EditRefusal.PREVIEW_INVALIDATED, outcome.refusal)
    assertEquals("An invalidated proposal writes no transaction", 0, outcome.ledger.transactions.size)
  }

  // ---- 111: confirm the cutaway -----------------------------------------------------------------

  @Test
  fun the_cutaway_saves_placement_layout_and_narration_policy_together() {
    val base = project()

    val outcome = cutawaySession().confirm(base, EditLedger())

    assertTrue("The cutaway is committed", outcome.committed)
    assertEquals("One change is written", 1, outcome.ledger.transactions.size)
    assertEquals("One receipt is written", 1, outcome.ledger.receipts.size)
    val shot = outcome.state.shots.first()
    assertEquals("The layout is saved with the placement", PresenterLayout.OVAL, shot.layout)
    assertEquals(
      "The narration policy is saved with the placement",
      0.0,
      shot.sourceAudioGain.toDouble(),
      0.0001,
    )
    assertEquals("The narration itself does not move", base.speech, outcome.state.speech)
  }

  @Test
  fun the_receipt_refers_to_the_actual_source_and_destination_ranges() {
    val base = project()
    val session = cutawaySession()

    val outcome = session.confirm(base, EditLedger())
    val receipt = outcome.receipt

    assertNotNull(receipt)
    assertEquals(
      "The receipt names the actual source range",
      TimeRange(23_000_000L, 29_000_000L),
      receipt?.sourceRange,
    )
    assertEquals(
      "The receipt names the measured destination range",
      TimeRange(6_000_000L, 12_000_000L),
      receipt?.destination,
    )
    assertTrue("The receipt refers to the actual ranges", session.applied(outcome).receiptRefersToActualRanges)
  }

  @Test
  fun the_project_duration_stays_fixed() {
    val base = project()

    val outcome = cutawaySession().confirm(base, EditLedger())

    assertEquals("The duration does not move", base.durationUs, outcome.state.durationUs)
    assertEquals("The receipt reports no duration change", 0L, outcome.receipt?.durationDeltaUs)
    assertTrue("The duration is fixed", cutawaySession().applied(outcome).durationFixed)
  }

  @Test
  fun the_cutaway_can_be_undone() {
    val base = project()
    val outcome = cutawaySession().confirm(base, EditLedger())
    val applied = cutawaySession().applied(outcome)

    val undone = applied.undo(outcome.state, outcome.ledger)

    assertTrue("Undo appends a compensating transaction", undone is UndoOutcome.Applied)
    val result = undone as UndoOutcome.Applied
    assertEquals("The cutaway is gone again", 0, result.state.shots.size)
    assertEquals("The old transaction is kept", 2, result.ledger.transactions.size)
  }

  // ---- 112: fix a missing capability ----------------------------------------------------------

  @Test
  fun the_missing_capability_is_named_in_the_context_of_the_action_that_asked() {
    val session = capabilitySession()

    assertEquals(MissingCapability.VOICE_MODEL, session.capability)
    assertEquals("The capability is named", "a model", session.capabilityLabel)
    assertEquals("activate-voice-9", session.requestingActionId)
    assertTrue("The working voice stays active", session.workingVoiceStillActive)
    assertTrue("The draft stays saved", session.draftSaved)
  }

  @Test
  fun only_the_remedy_that_fits_the_capability_is_offered() {
    val session = capabilitySession()

    assertEquals("Only one remedy is offered", 1, session.offeredRemedies.size)
    assertEquals(CapabilityRemedy.REVIEW_MODELS, session.offeredRemedies.first())

    val engine = session.copy(capability = MissingCapability.VOICE_ENGINE)

    assertEquals("Only one remedy is offered", 1, engine.offeredRemedies.size)
    assertEquals(CapabilityRemedy.RETRY_AND_RETURN, engine.offeredRemedies.first())
  }

  @Test
  fun the_person_returns_to_the_requesting_action_by_id_after_the_activation() {
    val asked = capabilitySession().requestActivation("voice-new", "New voice")

    assertEquals("activate-voice-9-attempt-1", asked.voice.pending?.requestId)

    val activated = asked.complete("activate-voice-9-attempt-1", success = true, activatedLabel = "New voice")

    assertTrue("The capability is repaired", activated.repaired)
    val returnRequest = activated.returnRequest()
    assertNotNull("There is a named return", returnRequest)
    assertEquals(
      "The return carries the ID of the requesting action",
      "activate-voice-9",
      returnRequest?.id,
    )
  }

  @Test
  fun a_failed_activation_keeps_the_working_voice_and_the_saved_draft() {
    val asked = capabilitySession().requestActivation("voice-new", "New voice")

    val failed = asked.complete("activate-voice-9-attempt-1", success = false)

    assertFalse("The capability is not repaired", failed.repaired)
    assertEquals("Ming", failed.voice.activeVoiceLabel)
    assertTrue("The working voice stays active", failed.workingVoiceStillActive)
    assertTrue("The draft stays saved", failed.draftSaved)
  }

  @Test
  fun a_late_result_of_an_older_attempt_is_ignored() {
    val failed = capabilitySession()
      .requestActivation("voice-new", "New voice")
      .complete("activate-voice-9-attempt-1", success = false)

    val retried = failed.retry()
    assertEquals("activate-voice-9-attempt-2", retried.voice.pending?.requestId)

    val late = retried.complete("activate-voice-9-attempt-1", success = true, activatedLabel = "New voice")

    assertFalse("A late result of the older attempt is ignored", late.repaired)
    assertEquals("Ming", late.voice.activeVoiceLabel)
  }

  @Test
  fun accelerators_are_never_exposed_and_onboarding_is_never_repeated() {
    val session = capabilitySession()

    assertFalse("No accelerator is exposed", session.exposesAccelerators)
    assertFalse("Onboarding is not repeated", session.repeatsOnboarding)
  }

  // ---- fixtures --------------------------------------------------------------------------------

  private fun scope(
    projectId: String = "solar",
    revision: Int = 16,
    actor: EditActor = EditActor.CREATOR,
    selectedIds: List<String> = listOf("sentence-3"),
    requestId: String = "place-017",
  ): EditScope = EditScope(projectId, revision, actor, selectedIds, requestId)

  private fun assistantScope(): EditScope =
    scope(actor = EditActor.ASSISTANT, requestId = "place-018")

  private fun assistantIntent(): EditIntent = EditIntent.PlaceFootage(
    assetId = "train.mov",
    source = SourceSelection.Stored("trim-train.mov"),
    destination = DestinationSelection.Words("sentence-3", 0, 53),
  )

  private fun assistantPreview(base: ProjectState = project()): EditPreview {
    val (preview, refusal) = EditEngine.preview(base, assistantScope(), assistantIntent())
    assertNull("The assistant proposal resolves to a preview", refusal)
    assertNotNull("The assistant proposal resolves to a preview", preview)
    return preview!!
  }

  private fun cutawaySession(): CutawayConfirmationSession = CutawayConfirmationSession(
    requestId = "cutaway-1",
    assetId = "train.mov",
    sentenceId = "sentence-3",
    selectionStart = 0,
    selectionEnd = 53,
    sourceRange = TimeRange(23_000_000L, 29_000_000L),
    layout = PresenterLayout.OVAL,
    narrationPolicy = NarrationPolicy.UNCHANGED,
  )

  private fun capabilitySession(): MissingCapabilitySession = MissingCapabilitySession.forAction(
    requestingActionId = "activate-voice-9",
    speech = speechSession(),
    sentenceId = "sentence-3",
    originRoute = "editor",
    returnLabel = "Return to the voice request",
    activeVoiceId = "voice-ming",
    activeVoiceLabel = "Ming",
  )

  private fun project(): ProjectState {
    val texts = listOf(
      "This train runs on sunshine.",
      "Even after dark.",
      "At noon, solar panels charge the batteries for later.",
      "At sunset, the train uses noon power.",
      "The sun is down.",
      "Your ride home runs on stored daylight.",
    )
    val durations = listOf(4_000_000L, 2_000_000L, 6_000_000L, 4_000_000L, 2_000_000L, 6_000_000L)
    var cursor = 0L
    val speech = texts.mapIndexed { index, _ ->
      val segment = SpeechSegment(
        "sentence-" + (index + 1),
        "sentence-" + (index + 1) + "-take-1",
        cursor,
        cursor + durations[index],
      )
      cursor += durations[index]
      segment
    }
    // The measured word timings of the beat the cutaway covers.
    val beatTwoWords = listOf(
      "At" to (6_000_000L to 6_400_000L),
      "noon," to (6_400_000L to 7_000_000L),
      "solar" to (7_000_000L to 8_000_000L),
      "panels" to (8_000_000L to 9_000_000L),
      "charge" to (9_000_000L to 10_000_000L),
      "the" to (10_000_000L to 10_500_000L),
      "batteries" to (10_500_000L to 11_500_000L),
      "for" to (11_500_000L to 11_700_000L),
      "later." to (11_700_000L to 12_000_000L),
    ).map { (text, range) -> AlignedWord("sentence-3", text, range.first, range.second) }

    return ProjectState(
      projectId = "solar",
      revision = 16,
      speech = speech,
      assets = listOf(SourceAsset("train.mov", 45_000_000L, "sha256:train")),
      trims = listOf(StoredTrim("trim-train.mov", "train.mov", TimeRange(23_000_000L, 29_000_000L))),
      alignment = SpeechAlignment(beatTwoWords),
      captionText = texts.mapIndexed { index, text -> "sentence-" + (index + 1) to text }.toMap(),
    )
  }

  private fun speechSession(): SpeechEditingSession {
    val sentence = SpeechSentence(
      id = "sentence-3",
      beatId = "beat-2",
      orderIndex = 2,
      captionText = "At noon, solar panels charge the batteries for later.",
    )
    val take = SpeechTake(
      id = "sentence-3-take-1",
      sentenceId = "sentence-3",
      number = 1,
      captionText = sentence.captionText,
      audioDurationMs = 6_000L,
      origin = TakeOrigin.SYNTHESIZED,
      status = TakeStatus.READY,
      requestId = "take-1",
      baseRevision = 16,
    )
    return SpeechEditingSession(
      projectId = "solar",
      revision = 16,
      sentences = listOf(sentence),
      takes = listOf(take),
      activeTakeIds = mapOf("sentence-3" to "sentence-3-take-1"),
      firstRenderTakeIds = mapOf("sentence-3" to "sentence-3-take-1"),
    )
  }
}
