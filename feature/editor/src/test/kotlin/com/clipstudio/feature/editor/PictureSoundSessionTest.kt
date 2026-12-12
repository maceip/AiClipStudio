package com.clipstudio.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picture and sound beats of the super story, exercised on the pure session.
 */
class PictureSoundSessionTest {

  private val train = SourceAsset("train.mov", 45_000_000L, "sha256:train")

  @Test
  fun importingThroughThePickerReturnsToTheSamePlacement() {
    val started = session().select("sentence-3", 0, 53)
    val importing = started.beginImport()
    assertEquals(PictureSoundStep.IMPORT, importing.step)
    // The selection is kept while the picker or the camera is open.
    assertEquals(started.selection, importing.selection)

    val copied = importing.beginCopy(fraction = 0.4f, resumable = true).beginVerify()
    assertTrue(copied.import.resumable)

    val saved = copied.completeImport(train, "train.mov")
    // Importing alone never inserts a shot.
    assertTrue(saved.state.shots.isEmpty())
    assertEquals(PictureSoundStep.TRIM, saved.step)
    assertEquals(started.selection, saved.selection)
    assertNotNull(saved.state.asset("train.mov"))
  }

  @Test
  fun cancellingAnImportPreservesThePreviousAssetAndTheSelection() {
    val cancelled = session().select("sentence-3", 0, 53).beginImport().cancelImport()
    assertEquals(PictureSoundStep.SOURCE, cancelled.step)
    assertTrue(cancelled.state.assets.none { it.id == "train.mov" })
    assertNotNull(cancelled.selection)
  }

  @Test
  fun sourceSeconds23To29CoverTheProjectFrom0To6To0To12() {
    val placed = placedSession()
    val shot = placed.state.shots.single()
    assertEquals(TimeRange(23_000_000L, 29_000_000L), shot.source)
    assertEquals(TimeRange(6_000_000L, 12_000_000L), shot.destination)
    assertEquals("train.mov", shot.assetId)
  }

  @Test
  fun anOvalKeepsTheNarrationContinuousAndTheFootageMuted() {
    val before = session()
    val placed = placedSession()
    val shot = placed.state.shots.single()

    assertEquals(PresenterLayout.OVAL, shot.layout)
    assertEquals(0f, shot.sourceAudioGain, 0.0001f)
    // The narration is untouched: same sentences, same measured intervals, same project length.
    assertEquals(before.state.speech, placed.state.speech)
    assertEquals(before.durationUs, placed.durationUs)
    // The receipt records that the voice track was preserved.
    assertTrue(placed.ledger.receipts.single().preserved.contains("voice-sentence-3"))
  }

  @Test
  fun theHeadlineIsIndependentOfTheCutaway() {
    val placed = placedSession()
      .writeGraphic("Solar after dark", "Maya Chen · Transit")
      .addLowerThird(2_000_000L, 7_000_000L)

    val graphic = placed.state.graphic("graphic-lower-third")!!
    assertEquals("Solar after dark", graphic.text)
    assertEquals(TimeRange(2_000_000L, 7_000_000L), graphic.range)
    assertTrue(graphic.timeLocked)
    assertNull(graphic.linkedShotId)
    // The cutaway moved nothing in the headline, and the headline covers the first second of footage.
    assertTrue(placed.cutawayAt(6_500_000L) != null)
    assertTrue(graphic.range.contains(6_500_000L))
  }

  @Test
  fun theOvalDisappearsWhenTheCutawayEnds() {
    val placed = placedSession()
    assertEquals(PresenterLayout.OVAL, placed.cutawayAt(6_000_000L)?.layout)
    assertTrue(placed.presenterVisibleAt(11_999_000L))
    // At twelve seconds Maya fills the frame again and no cutaway covers the picture.
    assertNull(placed.cutawayAt(12_000_000L))
    assertTrue(placed.presenterVisibleAt(12_000_000L))
  }

  @Test
  fun hidingThePresenterKeepsTheVoiceAndReturnsToThePresenterAtTheOutPoint() {
    val hidden = placedSession().hidePresenter()
    assertFalse(hidden.presenterVisibleAt(7_000_000L))
    assertTrue(hidden.presenterVisibleAt(12_000_000L))
    assertEquals(24_000_000L, hidden.durationUs)
  }

  @Test
  fun cutoutIsOnlyOfferedWhenSegmentationIsAvailable() {
    val withoutSegmentation = placedSession().copy(segmentationAvailable = false)
    val refused = withoutSegmentation.chooseLayout(PresenterLayout.CUTOUT)
    assertEquals(PresenterLayout.OVAL, refused.shot()?.layout)
    assertNotNull(refused.message)

    val withSegmentation = placedSession().chooseLayout(PresenterLayout.CUTOUT)
    assertEquals(PresenterLayout.CUTOUT, withSegmentation.shot()?.layout)
  }

  @Test
  fun theFootageSoundNeverReplacesTheNarration() {
    val mixed = placedSession().setSourceGain(0.12f)
    assertEquals(0.12f, mixed.shot()!!.sourceAudioGain, 0.0001f)
    // The spoken track is untouched by the mix.
    assertEquals(session().state.speech, mixed.state.speech)
  }

  @Test
  fun aStraightCutHasZeroDurationAndOtherJoinsShowOne() {
    val straight = placedSession()
    assertEquals(0L, straight.shot()!!.transition.durationUs)
    val dissolve = straight.chooseTransition(TransitionKind.DISSOLVE)
    assertTrue(dissolve.shot()!!.transition.durationUs > 0L)
    // Spoken time stays fixed.
    assertEquals(straight.durationUs, dissolve.durationUs)
  }

  @Test
  fun confirmationWordingBeforeAndAfterPersistence() {
    val previewed = placedPreview()
    assertNull(previewed.state.shots.firstOrNull())

    val committed = previewed.apply()
    assertEquals("Train added from 0:06 to 0:12. Your voice continues.", committed.message)
    assertNotNull(committed.operation)
    assertEquals("Adding footage…", committed.operation!!.verb)
    assertTrue(committed.operation!!.allowedActions.contains(com.clipstudio.core.model.OperationAction.UNDO))
  }

  @Test
  fun anAssistantProposalNeedsTheCreatorsApproval() {
    val proposed = session()
      .select("sentence-3", 0, 53)
      .beginImport()
      .completeImport(train, "train.mov")
      .chooseSourceSeconds(23_000_000L, 29_000_000L)
      .proposePlacement("place-assistant")

    assertNotNull(proposed.preview)
    assertEquals(EditActor.ASSISTANT, proposed.preview!!.scope.actor)

    val refused = proposed.apply()
    assertTrue(refused.state.shots.isEmpty())
    assertNotNull(refused.message)

    val approved = proposed.apply(Approval("place-assistant", EditActor.CREATOR))
    assertEquals(1, approved.state.shots.size)
    assertEquals(TimeRange(6_000_000L, 12_000_000L), approved.state.shots.single().destination)
  }

  @Test
  fun captionEditsChangeDisplayedTextOnly() {
    val edited = placedSession().writeCaption("At sunset, the train draws on stored energy.").saveCaption("cue-sentence-4")
    assertEquals("At sunset, the train draws on stored energy.", edited.state.caption("cue-sentence-4")!!.text)
    // The spoken performance and its measured interval are untouched.
    assertEquals(session().state.speech, edited.state.speech)
    assertEquals("At sunset, the train uses noon power.", edited.state.captionOf("sentence-4"))
  }

  @Test
  fun replayingBothCutsShowsTheSameReturn() {
    val placed = placedSession()
    val entry = placed.seek(5_900_000L).cutawayAt(placed.playheadUs)
    val exit = placed.seek(12_100_000L).cutawayAt(placed.playheadUs)
    assertNull(entry)
    assertNull(exit)
    assertEquals(placed.shot()!!.destination, TimeRange(6_000_000L, 12_000_000L))
  }

  @Test
  fun switchingTheOutputRatioAsksForASafeAreaCheck() {
    val changed = placedSession().setFraming(Framing(AspectRatio.ONE_ONE, followFace = false))
    assertEquals(AspectRatio.ONE_ONE, changed.state.framing.ratio)
    assertNotNull(changed.message)

    val unchanged = changed.setFraming(Framing(AspectRatio.ONE_ONE, followFace = true))
    assertNull(unchanged.message)
  }

  @Test
  fun aBroadOutfitChangeShowsEveryAffectedShotFirst() {
    val placed = placedSession().chooseOutfit("rust-canvas", OutfitScope.ALL_PRESENTER_SHOTS)
    assertEquals(listOf(placed.shot()!!.id), placed.shotsAffectedByOutfit())

    val applied = placed.applyOutfit()
    assertEquals("rust-canvas", applied.shot()!!.outfitId)
    // A project outfit change touches this project's shots only: the voice, captions and source
    // media are untouched, and the saved global creator is never changed from the project.
    assertEquals(placed.state.speech, applied.state.speech)
    assertEquals(placed.state.assets, applied.state.assets)
    assertEquals(placed.state.captions, applied.state.captions)
  }

  @Test
  fun undoRestoresThePlacementAndRepeatingItDoesNotInvertTwice() {
    val committed = placedPreview().apply()
    val target = committed.ledger.transactions.single().id

    val undone = committed.undo(target)
    assertTrue(undone.state.shots.isEmpty())

    val repeated = undone.undo(target)
    assertEquals(2, repeated.ledger.transactions.size)
    assertNotNull(repeated.message)
  }

  // ---- fixtures ---------------------------------------------------------------------------------

  private fun placedPreview(): PictureSoundSession =
    session()
      .select("sentence-3", 0, 53)
      .beginImport()
      .completeImport(train, "train.mov")
      .chooseSourceSeconds(23_000_000L, 29_000_000L)
      .previewPlacement("place-017")

  private fun placedSession(): PictureSoundSession = placedPreview().apply()

  private fun session(): PictureSoundSession = PictureSoundSession(
    projectId = "solar",
    state = project(),
    actor = EditActor.CREATOR,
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
    val words = listOf(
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
      assets = emptyList(),
      alignment = SpeechAlignment(words),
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
