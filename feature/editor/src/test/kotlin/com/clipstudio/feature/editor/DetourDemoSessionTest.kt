package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The detour rules of entry 094.
 *
 * A detour is a promise: the same sentence, the same playhead and the same working text survive
 * it, a visible named return is always offered, Back never cancels an activation, and a task
 * that finishes after the person left updates its origin instead of navigating.
 */
class DetourDemoSessionTest {

  private val sentenceId = "sentence-3"
  private val sentenceText = "At sunset, the train draws on stored energy."

  private fun session(): SpeechEditingSession = SpeechEditingSession(
    projectId = "solar",
    revision = 16,
    sentences = listOf(
      SpeechSentence(
        id = sentenceId,
        beatId = "beat-3",
        orderIndex = 2,
        captionText = sentenceText,
      ),
    ),
    takes = listOf(
      SpeechTake(
        id = "take-3",
        sentenceId = sentenceId,
        number = 1,
        captionText = sentenceText,
        audioDurationMs = 4_000L,
        origin = TakeOrigin.MANUAL,
        status = TakeStatus.READY,
        requestId = "render-solar",
        baseRevision = 16,
      ),
    ),
    activeTakeIds = mapOf(sentenceId to "take-3"),
    firstRenderTakeIds = mapOf(sentenceId to "take-3"),
  )

  private fun checkpoint(): DetourCheckpoint = ModelPickerDetour.checkpoint(
    session = session(),
    sentenceId = sentenceId,
    text = sentenceText,
    caretStart = 10,
    caretEnd = 19,
    playheadMs = 12_000L,
    requestId = "request-1",
  )

  private fun choice(): VoiceChoice = VoiceChoice(
    projectId = "solar",
    revision = 16,
    activeVoiceId = "voice-maya",
    activeVoiceLabel = "Maya",
    savedCloneVoiceId = "voice-maya",
    savedCloneLabel = "Maya",
  )

  private fun demo(): DetourDemoSession = DetourDemoSession(
    requestId = "request-1",
    originRoute = "editor/solar",
    returnLabel = "Return to editor",
    session = session(),
    checkpoint = checkpoint(),
    choice = choice(),
  )

  private fun DetourDemoSession.withPendingVoice(voiceId: String, label: String, requestId: String): DetourDemoSession =
    copy(choice = choice.request(voiceId, label, requestId))

  @Test
  fun a_detour_always_offers_a_visible_named_return() {
    val detour = demo()

    assertTrue(detour.offersNamedReturn)
    assertEquals("Return to editor", detour.returnLabel)
  }

  @Test
  fun back_never_cancels_an_activation() {
    val detour = demo().withPendingVoice("voice-new", "Maya 2", "request-1")
    assertTrue(detour.choice.isActivating)

    val left = detour.back()

    assertFalse("Back never cancels an activation", left.backCancelsActivation)
    assertTrue("The activation survives the gesture", left.choice.isActivating)
    assertTrue(left.personLeft)
  }

  @Test
  fun a_task_that_completes_after_the_person_left_updates_its_origin_and_never_navigates() {
    val detour = demo().withPendingVoice("voice-new", "Maya 2", "request-1").leave()

    val completion = detour.complete("request-1", success = true, activatedLabel = "Maya 2")

    assertTrue("The origin is updated instead", completion.originUpdated)
    assertFalse("A completion never forces a navigation", completion.forcedNavigation)
    assertEquals(ActivationVerdict.ACTIVATED, completion.outcome.verdict)
    assertEquals("Maya 2", completion.session.choice.activeVoiceLabel)
  }

  @Test
  fun the_same_sentence_playhead_and_working_text_survive_a_detour_even_when_it_fails() {
    val detour = demo().withPendingVoice("voice-new", "Maya 2", "request-1").leave()

    val completion = detour.complete("request-1", success = false)

    assertEquals(ActivationVerdict.FAILED, completion.outcome.verdict)
    assertEquals(sentenceText, completion.session.workingText)
    assertEquals(12_000L, completion.session.playheadMs)
    assertEquals(sentenceId, completion.session.sentenceId)
    assertEquals("The working voice is preserved", "Maya", completion.session.choice.activeVoiceLabel)
  }

  @Test
  fun a_newly_selected_default_cannot_rewrite_a_saved_performance() {
    val detour = demo()
    val before = detour.savedPerformance

    val completion = detour
      .withPendingVoice("voice-new", "Maya 2", "request-1")
      .leave()
      .complete("request-1", success = true, activatedLabel = "Maya 2")

    val after = completion.session.savedPerformance

    assertEquals("Maya 2", completion.session.choice.activeVoiceLabel)
    assertEquals(before.sentences, after.sentences)
    assertEquals(before.takes, after.takes)
    assertEquals(before.activeTakeIds, after.activeTakeIds)
    assertEquals(before.firstRenderTakeIds, after.firstRenderTakeIds)
  }

  @Test
  fun a_stale_completion_is_ignored_including_its_success_message() {
    val older = demo().withPendingVoice("voice-a", "Maya 2", "request-a")
    val newer = older.withPendingVoice("voice-b", "Maya 3", "request-b")

    val completion = newer.complete("request-a", success = true, activatedLabel = "Maya 2")

    assertEquals(ActivationVerdict.IGNORED_STALE, completion.outcome.verdict)
    assertEquals("Maya", completion.session.choice.activeVoiceLabel)
  }

  @Test
  fun the_detour_restores_the_checkpointed_sentence_and_caret() {
    val restored = demo().restored()

    assertEquals(sentenceText, restored.scriptText(sentenceId))
    assertNotNull(restored.selection)
    assertEquals(sentenceId, restored.selection!!.sentenceId)
    assertEquals(10, restored.selection!!.start)
    assertEquals(19, restored.selection!!.end)
  }

  @Test
  fun the_running_activation_has_exactly_one_operation_record() {
    val detour = demo().withPendingVoice("voice-new", "Maya 2", "request-1")

    val record = detour.choice.operation()

    assertNotNull(record)
    assertEquals(OperationPhase.CHECKPOINT, record!!.phase)
    assertTrue(record.mayLeave)
    assertTrue(record.allows(OperationAction.LEAVE))
    assertTrue(record.allows(OperationAction.CANCEL))
  }

  @Test
  fun a_requested_voice_is_the_same_request_when_it_is_asked_for_twice() {
    val once = demo().withPendingVoice("voice-new", "Maya 2", "request-1")
    val twice = once.withPendingVoice("voice-new", "Maya 2", "request-2")

    assertEquals(once.choice.pending!!.requestId, twice.choice.pending!!.requestId)
    assertEquals(once.choice.sequence, twice.choice.sequence)
  }
}
