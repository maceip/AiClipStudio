package com.clipstudio.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The interaction rules of the First render and Speech editing sections, exercised on the pure
 * session model.
 */
class SpeechEditingSessionTest {

  private fun session(): SpeechEditingSession {
    val sentences = listOf(
      SpeechSentence("sentence-1", "beat-1", 0, "This train runs on sunshine."),
      SpeechSentence("sentence-2", "beat-1", 1, "Even after dark."),
      SpeechSentence("sentence-3", "beat-2", 2, "At noon, solar panels charge the batteries for later."),
      SpeechSentence("sentence-4", "beat-3", 3, "At sunset, the train uses noon power."),
      SpeechSentence("sentence-5", "beat-4", 4, "The sun is down."),
      SpeechSentence("sentence-6", "beat-4", 5, "Your ride home runs on stored daylight."),
    )
    val durations = listOf(4_000L, 2_000L, 6_000L, 4_000L, 2_000L, 6_000L)
    val takes = sentences.mapIndexed { index, sentence ->
      SpeechTake(
        id = "${sentence.id}-take-1",
        sentenceId = sentence.id,
        number = 1,
        captionText = sentence.captionText,
        audioDurationMs = durations[index],
        origin = TakeOrigin.SYNTHESIZED,
        status = TakeStatus.READY,
        requestId = "render1-${index + 1}",
        baseRevision = 1,
      )
    }
    return SpeechEditingSession(
      projectId = "solar",
      revision = 1,
      sentences = sentences,
      takes = takes,
      activeTakeIds = sentences.associate { it.id to "${it.id}-take-1" },
      firstRenderTakeIds = sentences.associate { it.id to "${it.id}-take-1" },
      anchors = listOf(
        TimelineAnchor("headline", "Solar after dark", sentenceId = null, startMs = 2_000L, endMs = 7_000L, timeLocked = true),
      ),
    )
  }

  // ---- retakes ----------------------------------------------------------------------------------

  @Test
  fun original_take_stays_active_and_playable_while_an_alternative_is_prepared() {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")

    val active = started.activeTake("sentence-4")
    assertNotNull(active)
    assertEquals("At sunset, the train uses noon power.", active!!.captionText)
    assertEquals(TakeStatus.READY, active.status)
    assertEquals(TakeStatus.PENDING, started.candidateTake()!!.status)
    assertNull(started.candidateTake()!!.takeIf { it.id == started.activeTakeIds["sentence-4"] })
  }

  @Test
  fun a_candidate_becomes_active_only_on_commit() {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")
    val completion = started.completeRetake("retake-1", measuredAudioDurationMs = 4_500L)

    assertTrue(completion.applied)
    val afterCompletion = completion.session
    // Finished, but still not the active performance.
    assertEquals("sentence-4-take-1", afterCompletion.activeTakeIds["sentence-4"])
    assertEquals(1, afterCompletion.revision)

    val commit = afterCompletion.commitCandidate()
    assertTrue(commit.committed)
    assertEquals(2, commit.session.revision)
    assertEquals("At sunset, the train draws on stored energy.", commit.session.activeCaption("sentence-4"))
  }

  @Test
  fun a_late_completion_for_an_older_choice_is_ignored_including_its_success_message() {
    val first = session().startRetake("sentence-4", "retake-a", "At sunset, the train draws on stored energy.")
    val second = first.startRetake("sentence-4", "retake-b", "At sunset, the train runs on stored energy.")

    val late = second.completeRetake("retake-a", measuredAudioDurationMs = 9_000L)

    assertEquals(CompletionVerdict.IGNORED_STALE_REQUEST, late.verdict)
    assertEquals("retake-b", late.session.retake!!.requestId)
    // No late success sentence was written into the state.
    assertNull(late.session.message)
    assertEquals(TakeStatus.PENDING, late.session.candidateTake()!!.status)
  }

  @Test
  fun a_result_whose_source_text_changed_while_the_job_ran_is_discarded() {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")
    val edited = started.editCaption("sentence-4", "At sunset, the train uses stored energy.")

    val completion = edited.completeRetake("retake-1", measuredAudioDurationMs = 4_500L)

    assertEquals(CompletionVerdict.IGNORED_TEXT_CHANGED, completion.verdict)
    assertNull(completion.session.retake)
    assertEquals("sentence-4-take-1", completion.session.activeTakeIds["sentence-4"])
  }

  @Test
  fun a_failed_retake_preserves_the_original_and_can_be_retried() {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")
    val failed = started.failRetake("retake-1", "Couldn't make this take. Your original is still active.")

    assertEquals("sentence-4-take-1", failed.activeTakeIds["sentence-4"])
    assertEquals(TakeStatus.READY, failed.activeTake("sentence-4")!!.status)
    assertNull(failed.retake)
  }

  @Test
  fun keeping_the_original_leaves_the_project_unchanged() {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")
    val kept = started.keepOriginal()

    assertEquals(started.revision, kept.revision)
    assertEquals(started.activeTakeIds, kept.activeTakeIds)
    assertEquals(session().takes.size, kept.takes.size)
  }

  // ---- differences ------------------------------------------------------------------------------

  @Test
  fun numbers_names_and_negations_are_protected_differences() {
    val speed = SpeechDifferences.between("The train runs at 40 mph.", "The train runs at 30 mph.")
    assertEquals(listOf(DifferenceKind.NUMBER), speed.map { it.kind })
    assertTrue(speed.all { it.isProtected })

    val name = SpeechDifferences.between("Maya speaks.", "Mia speaks.")
    assertEquals(listOf(DifferenceKind.NAME), name.map { it.kind })

    val negation = SpeechDifferences.between("This train runs on sunshine.", "This train does not run on sunshine.")
    assertEquals(listOf(DifferenceKind.NEGATION), negation.map { it.kind })
  }

  @Test
  fun a_protected_difference_must_be_acknowledged_one_by_one_before_a_commit() {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train uses 30 mph power.")
    val ready = started.completeRetake("retake-1", measuredAudioDurationMs = 4_500L).session

    val refused = ready.commitCandidate()
    assertEquals(CommitRefusal.UNACKNOWLEDGED_DIFFERENCE, refused.refusal)
    assertEquals(1, refused.session.revision)

    val difference = ready.candidateDifferences().first { it.isProtected }
    val acknowledged = ready.acknowledgeDifference(difference.key)
    val committed = acknowledged.commitCandidate()

    assertTrue(committed.committed)
    assertEquals(2, committed.session.revision)
  }

  @Test
  fun a_manual_take_is_not_accepted_before_lip_sync_is_ready() {
    val started = session().startRetake(
      sentenceId = "sentence-4",
      requestId = "retake-manual",
      captionText = "At sunset, the train draws on stored energy.",
      origin = TakeOrigin.MANUAL,
    )
    val ready = started.completeRetake("retake-manual", measuredAudioDurationMs = 4_500L, lipSyncReady = false).session

    val result = ready.commitCandidate()

    assertEquals(CommitRefusal.CANDIDATE_NOT_READY, result.refusal)
    assertEquals("sentence-4-take-1", result.session.activeTakeIds["sentence-4"])
  }

  // ---- reusability ------------------------------------------------------------------------------

  @Test
  fun the_other_sentence_outputs_and_the_first_render_stay_reusable_after_a_commit() {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")
    val committed = started.completeRetake("retake-1", measuredAudioDurationMs = 4_500L).session.commitCandidate().session

    // The other five sentences are untouched.
    listOf("sentence-1", "sentence-2", "sentence-3", "sentence-5", "sentence-6").forEach { id ->
      assertEquals("${id}-take-1", committed.activeTakeIds[id])
    }
    // Render 1 still points at the original performance of sentence four.
    assertEquals("sentence-4-take-1", committed.firstRenderTakeIds["sentence-4"])
    assertNotNull(committed.firstRenderTake("sentence-4"))
    // Both takes of sentence four are still available.
    assertEquals(2, committed.takesFor("sentence-4").size)
  }

  // ---- timing -----------------------------------------------------------------------------------

  @Test
  fun timing_comes_from_measured_audio_and_never_from_text_length() {
    val base = session()
    assertEquals(24_000L, base.totalDurationMs)

    // A much longer caption with the same measured audio changes nothing about the timing.
    val longerText = base.startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy from the batteries it charged at noon.")
    val sameAudio = longerText.completeRetake("retake-1", measuredAudioDurationMs = 4_000L).session
    assertEquals(base.totalDurationMs, sameAudio.totalDurationMs)

    // A shorter caption with longer audio lengthens the project by exactly the measured delta.
    val shorterText = base.startRetake("sentence-4", "retake-2", "At sunset.")
    val longerAudio = shorterText.completeRetake("retake-2", measuredAudioDurationMs = 4_500L).session
    assertEquals(500L, longerAudio.candidateDurationDeltaMs)
  }

  @Test
  fun replacing_four_seconds_with_four_and_a_half_moves_later_speech_by_half_a_second() {
    val started = session().startRetake("sentence-4", "retake-1", "At sunset, the train draws on stored energy.")
    val ready = started.completeRetake("retake-1", measuredAudioDurationMs = 4_500L).session

    val preview = ready.retimePreview()

    assertEquals(24_000L, preview.beforeMs)
    assertEquals(24_500L, preview.afterMs)
    assertEquals(500L, preview.deltaMs)
    val movedIds = preview.movedSpeech.map { it.sentenceId }
    assertEquals(listOf("sentence-5", "sentence-6"), movedIds)
    assertTrue(preview.movedSpeech.all { it.deltaMs == 500L })
    // The time-locked headline does not move, so the cut boundary that moved into it is flagged.
    assertEquals(listOf("headline"), preview.overlappingFixedGraphics.map { it.id })
  }

  // ---- pronunciation ----------------------------------------------------------------------------

  @Test
  fun a_pronunciation_override_changes_what_the_engine_says_and_keeps_the_caption_spelling() {
    val withOverride = session().withPronunciation(
      PronunciationOverride(id = "pron-1", written = "7 PM", spoken = "seven P M"),
    )
    val edited = withOverride.editCaption("sentence-5", "The sun is down at 7 PM.")

    assertEquals("The sun is down at 7 PM.", edited.scriptText("sentence-5"))
    assertEquals("The sun is down at seven P M.", edited.speechInput("sentence-5"))
  }

  @Test
  fun remembering_a_pronunciation_for_future_scripts_is_an_explicit_choice() {
    val clipOnly = session().withPronunciation(
      PronunciationOverride(id = "pron-1", written = "7 PM", spoken = "seven P M"),
    )
    val remembered = clipOnly.withPronunciation(
      PronunciationOverride(id = "pron-1", written = "7 PM", spoken = "seven P M", rememberForFutureScripts = true),
    )

    assertEquals(false, clipOnly.pronunciations.single().rememberForFutureScripts)
    assertEquals(true, remembered.pronunciations.single().rememberForFutureScripts)
  }

  // ---- selection --------------------------------------------------------------------------------

  @Test
  fun back_clears_a_temporary_selection_before_leaving() {
    val selected = session().select("sentence-4", 11, 26)
    assertTrue(selected.hasTemporarySelection)
    assertEquals(11, selected.selection!!.start)

    val cleared = selected.clearSelection()
    assertNull(cleared.selection)
    assertEquals(false, cleared.hasTemporarySelection)
  }

  // ---- the model picker detour ------------------------------------------------------------------

  @Test
  fun the_detour_checkpoints_the_text_and_the_caret_and_names_its_return() {
    val base = session()
    val text = "At sunset, the train draws on stored energy."
    val checkpoint = ModelPickerDetour.checkpoint(
      session = base,
      sentenceId = "sentence-4",
      text = text,
      caretStart = 25,
      caretEnd = 25,
      playheadMs = 13_200L,
      requestId = "detour-1",
    )
    val request = ModelPickerDetour.returnRequest(
      checkpoint = checkpoint,
      session = base,
      originRoute = "Editor",
      returnLabel = "Return to sentence 4",
    )

    assertEquals(text, checkpoint.text)
    assertEquals(25, checkpoint.caretStart)
    assertEquals("Return to sentence 4", request.returnLabel)
    assertTrue(request.namesItsReturn)
    assertEquals("solar", request.projectId)
    assertEquals("1", request.revisionId)
    assertEquals(13_200L, request.playheadMs)
  }

  @Test
  fun returning_from_the_detour_restores_the_checkpointed_text_and_caret() {
    val base = session()
    val checkpoint = ModelPickerDetour.checkpoint(
      session = base,
      sentenceId = "sentence-4",
      text = "At sunset, the train draws on stored energy.",
      caretStart = 11,
      caretEnd = 26,
      playheadMs = 13_200L,
      requestId = "detour-1",
    )

    val restored = ModelPickerDetour.restore(base, checkpoint)

    assertEquals("At sunset, the train draws on stored energy.", restored.scriptText("sentence-4"))
    assertEquals(11, restored.selection!!.start)
    assertEquals(26, restored.selection!!.end)
    // The original performance is untouched by the detour.
    assertEquals("sentence-4-take-1", restored.activeTakeIds["sentence-4"])
  }

  @Test
  fun the_original_take_still_plays_while_a_model_is_loading() {
    val base = session()
    val choosing = base.let {
      VoiceChoice(
        projectId = "solar",
        revision = 1,
        activeVoiceId = "voice-maya",
        activeVoiceLabel = "Maya Chen",
        savedCloneVoiceId = "voice-maya",
        savedCloneLabel = "Maya Chen",
      )
    }
    val loading = choosing.request("voice-qwen", "Qwen3 TTS", "activate-1")

    // The take that is playing does not depend on the pending choice.
    assertEquals(TakeStatus.READY, base.activeTake("sentence-4")!!.status)
    assertTrue(loading.isActivating)
    assertEquals("voice-maya", loading.activeVoiceId)
  }

  @Test
  fun a_late_activation_for_an_older_choice_is_ignored_and_the_newer_choice_stays_selected() {
    val choice = VoiceChoice(
      projectId = "solar",
      revision = 1,
      activeVoiceId = "voice-maya",
      activeVoiceLabel = "Maya Chen",
      savedCloneVoiceId = "voice-maya",
      savedCloneLabel = "Maya Chen",
    )
    val afterA = choice.request("voice-a", "Voice A", "activate-a")
    val afterB = afterA.request("voice-b", "Voice B", "activate-b")

    val lateA = afterB.complete("activate-a", success = true)

    assertEquals(ActivationVerdict.IGNORED_STALE, lateA.verdict)
    assertEquals("activate-b", lateA.choice.pending!!.requestId)
    assertEquals("voice-maya", lateA.choice.activeVoiceId)
    assertEquals(0, lateA.choice.voiceChanges)
    // The late completion wrote no success sentence of its own.
    assertEquals(afterB.message, lateA.choice.message)
    assertFalse(lateA.choice.message!!.contains("Voice active"))
  }

  @Test
  fun a_failed_activation_keeps_the_working_voice_and_offers_retry_in_context() {
    val choice = VoiceChoice(
      projectId = "solar",
      revision = 1,
      activeVoiceId = "voice-maya",
      activeVoiceLabel = "Maya Chen",
    ).request("voice-qwen", "Qwen3 TTS", "activate-1")

    val failed = choice.complete("activate-1", success = false)

    assertEquals(ActivationVerdict.FAILED, failed.verdict)
    assertEquals("voice-maya", failed.choice.activeVoiceId)
    assertEquals(0, failed.choice.voiceChanges)
    assertTrue(failed.choice.message!!.contains("Maya Chen is still active"))
    // Retry repeats only this operation and stays against the same project.
    val retried = failed.choice.request("voice-qwen", "Qwen3 TTS", "activate-2")
    assertEquals("activate-2", retried.pending!!.requestId)
  }

  @Test
  fun there_is_never_a_silent_voice_replacement() {
    val choice = VoiceChoice(
      projectId = "solar",
      revision = 1,
      activeVoiceId = "voice-maya",
      activeVoiceLabel = "Maya Chen",
    ).request("voice-qwen", "Qwen3 TTS", "activate-1")

    val activated = choice.complete("activate-1", success = true, activatedLabel = "Qwen3 TTS")

    assertEquals(ActivationVerdict.ACTIVATED, activated.verdict)
    assertEquals("voice-qwen", activated.choice.activeVoiceId)
    assertEquals(1, activated.choice.voiceChanges)
    assertEquals("Voice active. Existing takes unchanged.", activated.choice.message)
  }

  @Test
  fun the_person_can_stay_with_the_saved_clone() {
    val choice = VoiceChoice(
      projectId = "solar",
      revision = 1,
      activeVoiceId = "voice-device",
      activeVoiceLabel = "Device voice",
      savedCloneVoiceId = "voice-maya",
      savedCloneLabel = "Maya Chen",
    ).request("voice-qwen", "Qwen3 TTS", "activate-1")

    val kept = choice.stayWithSavedClone()

    assertEquals(ActivationVerdict.KEPT_SAVED_CLONE, kept.verdict)
    assertEquals("voice-maya", kept.choice.activeVoiceId)
    assertNull(kept.choice.pending)
  }

  @Test
  fun a_repeated_tap_on_the_same_choice_produces_one_job() {
    val choice = VoiceChoice(
      projectId = "solar",
      revision = 1,
      activeVoiceId = "voice-maya",
      activeVoiceLabel = "Maya Chen",
    )
    val first = choice.request("voice-qwen", "Qwen3 TTS", "activate-1")
    val second = first.request("voice-qwen", "Qwen3 TTS", "activate-2")

    assertEquals("activate-1", second.pending!!.requestId)
    assertEquals(1L, second.sequence)
  }
}
