package com.clipstudio.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Editing contract 02 as tests: scope, resolve, preview, commit, render, recover, and the evidence
 * matrix E01 to E06.
 */
class EditingContractTest {

  private val rate = FrameRate(30)

  // ---- one edit, regardless of who asked --------------------------------------------------------

  @Test
  fun creatorDragAndAssistantProposalResolveToTheSameOperationAndComposition() {
    val base = solarProject()

    val creatorScope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-017")
    val creatorIntent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val creatorResolution = EditEngine.resolve(base, creatorScope, creatorIntent, rate) as Resolution.Resolved

    // The assistant cites the stored trim and the stable words. It supplies no time of its own.
    val withTrim = base.copy(
      trims = listOf(StoredTrim("trim-train.mov", "train.mov", TimeRange(23_000_000L, 29_000_000L))),
    )
    val assistantScope = EditScope("solar", base.revision, EditActor.ASSISTANT, listOf("sentence-3"), "place-018")
    val assistantIntent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Stored("trim-train.mov"),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val assistantResolution = EditEngine.resolve(withTrim, assistantScope, assistantIntent, rate) as Resolution.Resolved

    assertEquals(creatorResolution.operation, assistantResolution.operation)
    assertEquals(creatorResolution.measured?.range, assistantResolution.measured?.range)
    assertEquals(creatorResolution.outputFrames, assistantResolution.outputFrames)

    val creatorComposition = EditEngine.apply(base, creatorResolution.operation).first!!
    val assistantComposition = EditEngine.apply(withTrim, assistantResolution.operation).first!!
    assertEquals(creatorComposition.shots, assistantComposition.shots)
  }

  @Test
  fun assistantCannotSupplyAuthoritativeTimestamps() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.ASSISTANT, listOf("sentence-3"), "place-019")

    val withOwnTrim = EditEngine.resolve(
      base,
      scope,
      EditIntent.PlaceFootage(
        assetId = "train.mov",
        source = SourceSelection.Manual(23_000_000L, 29_000_000L),
        destination = DestinationSelection.Words("sentence-3", 0, 53),
      ),
      rate,
    )
    assertEquals(
      EditRefusal.ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS,
      (withOwnTrim as Resolution.Refused).reason,
    )

    val withOwnFrames = EditEngine.resolve(
      base,
      scope,
      EditIntent.PlaceFootage(
        assetId = "train.mov",
        source = SourceSelection.Stored("trim-train.mov"),
        destination = DestinationSelection.Frames(180L, 360L),
      ),
      rate,
    )
    assertEquals(
      EditRefusal.ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS,
      (withOwnFrames as Resolution.Refused).reason,
    )

    // An operation that carries a caller-supplied range is refused for an assistant as well.
    val direct = EditEngine.resolve(
      base,
      scope,
      EditIntent.Direct(
        EditOperation.SetGraphicTiming("graphic-lower-third", TimeRange(2_000_000L, 7_000_000L), true),
      ),
      rate,
    )
    assertEquals(EditRefusal.ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS, (direct as Resolution.Refused).reason)
  }

  @Test
  fun assistantCannotApproveItsOwnProposalOrPublishAFile() {
    val base = solarProject().copy(
      trims = listOf(StoredTrim("trim-train.mov", "train.mov", TimeRange(23_000_000L, 29_000_000L))),
    )
    val scope = EditScope("solar", base.revision, EditActor.ASSISTANT, listOf("sentence-3"), "place-020")
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Stored("trim-train.mov"),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, refusal) = EditEngine.preview(base, scope, intent, rate)
    assertNull(refusal)
    assertNotNull(preview)

    val selfApproval = EditEngine.commit(
      base,
      EditLedger(),
      preview!!,
      base.revision,
      Approval("place-020", EditActor.ASSISTANT),
    )
    assertEquals(EditRefusal.ASSISTANT_CANNOT_APPROVE_OWN_PROPOSAL, selfApproval.refusal)
    assertEquals(base.revision, selfApproval.state.revision)
    assertTrue(selfApproval.ledger.transactions.isEmpty())

    val creatorApproval = EditEngine.commit(
      base,
      EditLedger(),
      preview,
      base.revision,
      Approval("place-020", EditActor.CREATOR),
    )
    assertTrue(creatorApproval.committed)

    assertFalse(EditEngine.mayPublish(EditActor.ASSISTANT))
    assertTrue(EditEngine.mayPublish(EditActor.CREATOR))
  }

  // ---- E01 --------------------------------------------------------------------------------------

  @Test
  fun e01ApplyTwiceThenRestartGivesOneTransactionOneRevisionAndOneReceipt() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-017")
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, refusal) = EditEngine.preview(base, scope, intent, rate)
    assertNull(refusal)

    val first = EditEngine.commit(base, EditLedger(), preview!!, base.revision)
    assertTrue(first.committed)
    assertEquals(17, first.state.revision)
    assertEquals(1, first.ledger.transactions.size)
    assertEquals(1, first.ledger.receipts.size)

    // Tap Apply twice.
    val second = EditEngine.commit(first.state, first.ledger, preview, first.state.revision)
    assertTrue(second.reusedOriginalResponse)
    assertEquals(first.receipt, second.receipt)
    assertEquals(1, second.ledger.transactions.size)
    assertEquals(1, second.ledger.receipts.size)
    assertEquals(17, second.state.revision)

    // Restart: the durable record is rehydrated and the same request returns the original response.
    val rehydrated = second.ledger.copy(responses = second.ledger.responses)
    val afterRestart = EditEngine.commit(second.state, rehydrated, preview, second.state.revision)
    assertTrue(afterRestart.reusedOriginalResponse)
    assertEquals(1, afterRestart.ledger.transactions.size)
    assertEquals(1, afterRestart.ledger.receipts.size)
    assertEquals(17, afterRestart.state.revision)

    // The receipt describes the actual source and destination ranges and the real frames.
    val receipt = first.receipt!!
    assertEquals("place-017", receipt.requestId)
    assertEquals("InsertBroll", receipt.operation)
    assertEquals(EditActor.CREATOR, receipt.actor)
    assertEquals(16, receipt.baseRevision)
    assertEquals(17, receipt.revision)
    assertEquals(TimeRange(23_000_000L, 29_000_000L), receipt.sourceRange)
    assertEquals(TimeRange(6_000_000L, 12_000_000L), receipt.destination)
    assertEquals(180L..360L, receipt.outputFrames)
    assertEquals(0L, receipt.durationDeltaUs)
    assertTrue(receipt.preserved.contains("voice-sentence-3"))
  }

  @Test
  fun e01CancelledProposalCreatesNoTransaction() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-021")
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, _) = EditEngine.preview(base, scope, intent, rate)
    val (state, ledger) = EditEngine.cancel(base, EditLedger(), "place-021")

    assertEquals(base.revision, state.revision)
    assertTrue(ledger.transactions.isEmpty())
    assertTrue(ledger.receipts.isEmpty())

    val outcome = EditEngine.commit(state, ledger, preview!!, state.revision)
    assertEquals(EditRefusal.CANCELED_REQUEST, outcome.refusal)
    assertTrue(outcome.ledger.transactions.isEmpty())
    assertEquals(base.revision, outcome.state.revision)
  }

  @Test
  fun failedValidationCreatesNoEdit() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-022")
    // A source shorter than the cut would freeze or loop silently, so it is refused.
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 25_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, refusal) = EditEngine.preview(base, scope, intent, rate)
    assertNull(preview)
    assertEquals(EditRefusal.SOURCE_TOO_SHORT, refusal)
  }

  @Test
  fun aChangeOfScopeInvalidatesThePreview() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-023")
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, _) = EditEngine.preview(base, scope, intent, rate)
    assertTrue(preview!!.isValidFor(scope))
    assertFalse(preview.isValidFor(scope.copy(selectedIds = listOf("sentence-4"))))
    assertFalse(preview.isValidFor(scope.copy(requestId = "place-024")))
  }

  // ---- E02 --------------------------------------------------------------------------------------

  @Test
  fun e02UndoAfterReopeningGivesOneInverseAndRepeatDoesNotInvertTwice() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-017")
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, _) = EditEngine.preview(base, scope, intent, rate)
    val committed = EditEngine.commit(base, EditLedger(), preview!!, base.revision)
    val targetId = committed.receipt!!.transactionId

    // Reopen the project: the undo target survives leaving the editor.
    val reopened = committed.state to committed.ledger
    val firstUndo = EditEngine.undo(reopened.first, reopened.second, targetId)
    val applied = firstUndo as UndoOutcome.Applied
    assertEquals(targetId, applied.receipt.undoOf)
    assertTrue(applied.state.shots.isEmpty())
    assertEquals(2, applied.ledger.transactions.size)

    val repeated = EditEngine.undo(applied.state, applied.ledger, targetId)
    val already = repeated as UndoOutcome.AlreadyReversed
    assertEquals(applied.receipt.transactionId, already.reversalTransactionId)
    assertEquals(2, already.ledger.transactions.size)
  }

  @Test
  fun e02DependentWorkIsPreviewedBeforeAnythingIsApplied() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-017")
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, _) = EditEngine.preview(base, scope, intent, rate)
    val placed = EditEngine.commit(base, EditLedger(), preview!!, base.revision)
    val shotId = placed.state.shots.single().id

    // Later work relies on the placement.
    val layoutScope = EditScope("solar", placed.state.revision, EditActor.CREATOR, listOf(shotId), "layout-1")
    val (layoutPreview, _) = EditEngine.preview(
      placed.state,
      layoutScope,
      EditIntent.Direct(EditOperation.SetShotLayout(shotId, PresenterLayout.HIDDEN)),
      rate,
    )
    val laidOut = EditEngine.commit(placed.state, placed.ledger, layoutPreview!!, placed.state.revision)

    val outcome = EditEngine.undo(laidOut.state, laidOut.ledger, placed.receipt!!.transactionId)
    val conflict = outcome as UndoOutcome.Conflict
    assertEquals(1, conflict.dependents.size)
    // Nothing was applied.
    assertEquals(laidOut.state.revision, conflict.state.revision)
    assertEquals(1, conflict.state.shots.size)
    assertEquals(PresenterLayout.HIDDEN, conflict.state.shots.single().layout)
  }

  // ---- E03 --------------------------------------------------------------------------------------

  @Test
  fun e03SourceMediaIsNeverModifiedAndUnrelatedWorkSurvives() {
    val base = solarProject().copy(
      trims = listOf(StoredTrim("trim-train.mov", "train.mov", TimeRange(23_000_000L, 29_000_000L))),
    )
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-017")
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Stored("trim-train.mov"),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, _) = EditEngine.preview(base, scope, intent, rate)
    val placed = EditEngine.commit(base, EditLedger(), preview!!, base.revision)
    val shotId = placed.state.shots.single().id
    val originalHashes = placed.state.assets.associate { it.id to it.contentHash }

    // An unrelated overlay.
    val graphicScope = EditScope("solar", placed.state.revision, EditActor.CREATOR, emptyList(), "graphic-1")
    val (graphicPreview, _) = EditEngine.preview(
      placed.state,
      graphicScope,
      EditIntent.Direct(
        EditOperation.AddGraphic(
          Graphic("graphic-ticker", GraphicKind.TICKER, "Evening service", TimeRange(8_000_000L, 11_000_000L)),
        ),
      ),
      rate,
    )
    val withGraphic = EditEngine.commit(placed.state, placed.ledger, graphicPreview!!, placed.state.revision)

    // Replace the shot with other footage.
    val replaceScope = EditScope("solar", withGraphic.state.revision, EditActor.CREATOR, listOf(shotId), "replace-1")
    val (replacePreview, _) = EditEngine.preview(
      withGraphic.state,
      replaceScope,
      EditIntent.Direct(
        EditOperation.ReplaceShot(shotId, "depot.mov", TimeRange(2_000_000L, 8_000_000L)),
      ),
      rate,
    )
    val replaced = EditEngine.commit(withGraphic.state, withGraphic.ledger, replacePreview!!, withGraphic.state.revision)
    assertEquals("depot.mov", replaced.state.shots.single().assetId)

    // Remove a phrase from the voice track.
    val removeScope = EditScope("solar", replaced.state.revision, EditActor.CREATOR, listOf("sentence-4"), "remove-1")
    val (removePreview, _) = EditEngine.preview(
      replaced.state,
      removeScope,
      EditIntent.Direct(EditOperation.RemoveSpeech("sentence-4", TimeRange(13_000_000L, 14_000_000L))),
      rate,
    )
    val removed = EditEngine.commit(replaced.state, replaced.ledger, removePreview!!, replaced.state.revision)
    assertEquals(23_000_000L, removed.state.durationUs)
    assertEquals(1, removed.state.removals.size)

    // Restore the phrase and reopen the source.
    val restoreScope = EditScope("solar", removed.state.revision, EditActor.CREATOR, listOf("sentence-4"), "restore-1")
    val (restorePreview, _) = EditEngine.preview(
      removed.state,
      restoreScope,
      EditIntent.Direct(EditOperation.RestoreSpeech("sentence-4")),
      rate,
    )
    val restored = EditEngine.commit(removed.state, removed.ledger, restorePreview!!, removed.state.revision)

    assertEquals(originalHashes, restored.state.assets.associate { it.id to it.contentHash })
    assertEquals(24_000_000L, restored.state.durationUs)
    assertTrue(restored.state.removals.isEmpty())
    // The source trim and the unrelated overlay survive.
    assertEquals(
      TimeRange(23_000_000L, 29_000_000L),
      restored.state.trim("trim-train.mov")?.range,
    )
    assertEquals(TimeRange(2_000_000L, 8_000_000L), restored.state.shots.single().source)
    assertNotNull(restored.state.graphic("graphic-ticker"))
  }

  // ---- E05 --------------------------------------------------------------------------------------

  @Test
  fun e05TranscriptAndFilmstripGiveTheSameMeasuredInterval() {
    val base = solarProject()

    val fromTranscript = RangeResolver.fromTranscript(
      selection = TextSelection("sentence-3", 0, 53),
      captionText = base.captionOf("sentence-3"),
      alignment = base.alignment,
      sentenceRange = base.segment("sentence-3")?.range,
      frameRate = rate,
    )!!
    val fromFilmstrip = RangeResolver.fromFrames(180L, 360L, rate)

    assertEquals(fromTranscript.range, fromFilmstrip.range)
    assertEquals(RangeSource.WORD_ALIGNMENT, fromTranscript.source)
    assertEquals(RangeSource.FRAME_SELECTION, fromFilmstrip.source)
    assertEquals(TimeRange(6_000_000L, 12_000_000L), fromTranscript.range)
  }

  @Test
  fun e05WithoutWordTimingsTheFallbackIsTheMeasuredSentenceBoundary() {
    val unaligned = solarProject().copy(alignment = SpeechAlignment())

    val resolved = RangeResolver.fromTranscript(
      selection = TextSelection("sentence-3", 0, 7),
      captionText = unaligned.captionOf("sentence-3"),
      alignment = unaligned.alignment,
      sentenceRange = unaligned.segment("sentence-3")?.range,
      frameRate = rate,
    )!!

    assertEquals(RangeSource.SENTENCE_BOUNDARY, resolved.source)
    assertEquals(TimeRange(6_000_000L, 12_000_000L), resolved.range)
    assertFalse(unaligned.alignment.isAvailable)
  }

  @Test
  fun positionIsNeverInferredFromAPercentageOfTextLength() {
    val base = solarProject()
    val caption = base.captionOf("sentence-3")
    // "At noon," is the first seven characters of a 53-character sentence.
    val measured = RangeResolver.fromTranscript(
      selection = TextSelection("sentence-3", 0, 7),
      captionText = caption,
      alignment = base.alignment,
      sentenceRange = base.segment("sentence-3")?.range,
      frameRate = rate,
    )!!

    // A percentage of the text would put the end near 6.8 seconds; the measured words end at 7.0.
    val sentence = base.segment("sentence-3")!!
    val proportional = sentence.startUs + (sentence.durationUs * 7) / caption.length
    assertEquals(TimeRange(6_000_000L, 7_000_000L), measured.range)
    assertTrue(measured.range.endUs != proportional)
  }

  @Test
  fun outputIsQuantizedToRealFrameBoundaries() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-025")
    // An alignment that does not land on a frame boundary still produces whole frames.
    val shifted = base.copy(
      alignment = SpeechAlignment(
        base.alignment.words.map { word ->
          if (word.sentenceId == "sentence-3" && word.text == "At") word.copy(startUs = 6_010_000L) else word
        },
      ),
    )
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val resolved = EditEngine.resolve(shifted, scope, intent, rate) as Resolution.Resolved
    val destination = (resolved.operation as EditOperation.InsertBroll).destination
    // The measured instant was not on a boundary; the output is a whole number of frames.
    assertEquals(rate.usOfFrame(rate.frameOf(destination.startUs)), destination.startUs)
    assertEquals(rate.usOfFrame(rate.frameOf(destination.endUs)), destination.endUs)
    assertEquals(180L, rate.frameOf(destination.startUs))
    assertEquals(360L, rate.frameOf(destination.endUs))
    assertEquals(180L..360L, resolved.outputFrames)
  }

  // ---- E06 --------------------------------------------------------------------------------------

  @Test
  fun e06RetimeMovesLaterSpeechAndKeepsTheTimeLockedHeadlineFixed() {
    val base = solarProject().copy(
      graphics = listOf(
        Graphic("graphic-lower-third", GraphicKind.LOWER_THIRD, "Solar after dark", TimeRange(2_000_000L, 7_000_000L)),
      ),
    )
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-4"), "retime-1")
    val (preview, refusal) = EditEngine.preview(
      base,
      scope,
      EditIntent.Direct(EditOperation.ReplacePerformance("sentence-4", "sentence-4-take-2", 4_500_000L)),
      rate,
    )
    assertNull(refusal)
    assertEquals(500_000L, preview!!.timeDeltaUs)

    val retimed = EditEngine.apply(base, preview.operation).first!!
    assertEquals(24_500_000L, retimed.durationUs)
    // The next line moves half a second later.
    assertEquals(16_500_000L, retimed.segment("sentence-5")!!.startUs)
    assertEquals(16_000_000L, base.segment("sentence-5")!!.startUs)
    // The time-locked headline stays exactly where it was.
    assertEquals(TimeRange(2_000_000L, 7_000_000L), retimed.graphic("graphic-lower-third")!!.range)
  }

  @Test
  fun e06OverlapsAreRecheckedAfterARetime() {
    val base = solarProject().copy(
      graphics = listOf(
        // A time-locked graphic that the retime pushes a boundary into.
        Graphic("graphic-lower-third", GraphicKind.LOWER_THIRD, "Solar after dark", TimeRange(15_500_000L, 17_500_000L)),
      ),
    )
    val after = EditEngine.apply(
      base,
      EditOperation.ReplacePerformance("sentence-4", "sentence-4-take-2", 4_500_000L),
    ).first!!

    val findings = EditEngine.overlapsAfterRetime(base, after)
    assertTrue(findings.any { it.graphicId == "graphic-lower-third" })
  }

  // ---- render -----------------------------------------------------------------------------------

  @Test
  fun renderInvalidatesOnlyAffectedDependenciesAndKeepsEarlierAssetsPlayable() {
    val base = solarProject()
    val scope = EditScope("solar", base.revision, EditActor.CREATOR, listOf("sentence-3"), "place-017")
    val intent = EditIntent.PlaceFootage(
      assetId = "train.mov",
      source = SourceSelection.Manual(23_000_000L, 29_000_000L),
      destination = DestinationSelection.Words("sentence-3", 0, 53),
    )
    val (preview, _) = EditEngine.preview(base, scope, intent, rate)
    val committed = EditEngine.commit(base, EditLedger(), preview!!, base.revision)

    val plan = EditEngine.renderPlan(base, committed.state)
    assertTrue(plan.invalidated.contains("composition"))
    assertTrue(plan.invalidated.any { it.startsWith("shot-") })
    // No voice performance was touched, so every one of them stays playable.
    assertTrue(plan.preserved.contains("voice-sentence-3"))
    assertTrue(plan.preserved.contains("source-train.mov"))
    assertFalse(plan.invalidated.any { it.startsWith("voice-") })
  }

  // ---- fixture ----------------------------------------------------------------------------------

  private fun solarProject(): ProjectState {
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
      val segment = SpeechSegment("sentence-" + (index + 1), "sentence-" + (index + 1) + "-take-1", cursor, cursor + durations[index])
      cursor += durations[index]
      segment
    }
    // Measured word timings for beat two, the range the cutaway covers.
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
      assets = listOf(
        SourceAsset("train.mov", 45_000_000L, "sha256:train"),
        SourceAsset("depot.mov", 30_000_000L, "sha256:depot"),
      ),
      alignment = SpeechAlignment(beatTwoWords),
      captionText = texts.mapIndexed { index, text -> "sentence-" + (index + 1) to text }.toMap(),
      captions = speech.map { segment ->
        CaptionCue(
          id = "cue-" + segment.sentenceId,
          sentenceId = segment.sentenceId,
          text = texts[segment.sentenceId.removePrefix("sentence-").toInt() - 1],
          startUs = segment.startUs,
          endUs = segment.endUs,
        )
      },
    )
  }
}
