package com.clipstudio.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The First render rules: snapshot, contiguous playback, targeted invalidation, verdict. */
class FirstRenderSessionTest {

  private val texts = listOf(
    "This train runs on sunshine.",
    "Even after dark.",
    "At noon, solar panels charge the batteries for later.",
    "At sunset, the train uses noon power.",
    "The sun is down.",
    "Your ride home runs on stored daylight.",
  )

  private fun begun(): FirstRenderSession =
    FirstRenderSession(projectId = "solar", revision = 1).begin(
      sentenceTexts = texts,
      creatorId = "creator_default",
      voiceId = "voice-maya",
      measuredTimingsMs = listOf(4_000L, 2_000L, 6_000L, 4_000L, 2_000L, 6_000L),
    )

  private fun withThreeReady(): FirstRenderSession {
    var session = begun()
    listOf(4_000L, 2_000L, 6_000L).forEachIndexed { index, duration ->
      session = session.completeSegment("render1-${index + 1}", "take-${index + 1}", duration).session
    }
    return session
  }

  @Test
  fun beginning_the_render_snapshots_the_script_creator_voice_and_timing() {
    val session = begun()

    assertNotNull(session.plan)
    assertEquals(texts, session.plan!!.sentenceTexts)
    assertEquals("creator_default", session.plan!!.creatorId)
    assertEquals("voice-maya", session.plan!!.voiceId)
    assertEquals(6, session.segments.size)
    assertTrue(session.segments.all { it.status == SegmentStatus.PENDING })
    assertEquals(RenderOnePhase.RENDERING, session.phase)
  }

  @Test
  fun each_completed_segment_is_saved_on_its_own() {
    val session = withThreeReady()

    assertEquals(3, session.readyCount)
    assertEquals(SegmentStatus.READY, session.segments[0].status)
    assertEquals(SegmentStatus.PENDING, session.segments[3].status)
    assertEquals(RenderOnePhase.PARTIAL, session.phase)
    assertEquals("3 of 6 sentences are ready.", session.message)
  }

  @Test
  fun playback_runs_only_through_completed_contiguous_segments() {
    val session = withThreeReady()

    assertEquals(12_000L, session.playableBoundaryMs())
    assertTrue(session.isPlayableAt(11_999L))
    assertFalse(session.isPlayableAt(12_000L))

    // A ready segment after an unfinished one is not playable: the run is contiguous from the start.
    val withGap = session.completeSegment("render1-5", "take-5", 2_000L).session
    assertEquals(12_000L, withGap.playableBoundaryMs())
  }

  @Test
  fun editing_a_ready_line_invalidates_only_the_affected_work() {
    val session = withThreeReady()

    val edited = session.editReadySentence("sentence-2", "Even after dark, the train keeps moving.", "render1-2b")

    assertEquals(SegmentStatus.PENDING, edited.segments[1].status)
    assertEquals("render1-2b", edited.segments[1].requestId)
    assertEquals(SegmentStatus.READY, edited.segments[0].status)
    assertEquals(SegmentStatus.READY, edited.segments[2].status)
    assertEquals(2, edited.readyCount)
  }

  @Test
  fun a_result_for_the_superseded_request_is_ignored() {
    val edited = withThreeReady().editReadySentence("sentence-2", "Even after dark, the train keeps moving.", "render1-2b")

    val stale = edited.completeSegment("render1-2", "take-old", 2_000L)

    assertEquals(SegmentVerdict.IGNORED_STALE_REQUEST, stale.verdict)
    assertEquals(SegmentStatus.PENDING, stale.session.segments[1].status)
    assertEquals(2, stale.session.readyCount)
  }

  @Test
  fun failing_one_sentence_leaves_the_other_outputs_untouched_and_retry_runs_only_that_sentence() {
    val session = withThreeReady().failSegment("render1-4", "Sentence four failed.")

    assertEquals(SegmentStatus.FAILED, session.segments[3].status)
    assertEquals(3, session.readyCount)

    val retried = session.retrySegment("sentence-4", "render1-4b")
    assertEquals(SegmentStatus.PENDING, retried.segments[3].status)
    assertEquals("render1-4b", retried.segments[3].requestId)
    assertEquals(3, retried.readyCount)
  }

  @Test
  fun an_advisory_can_be_ignored_and_a_blocker_stops_only_the_operation_it_names() {
    val session = begun()
      .withNotice(RenderNotice("breath", "sentence-2", "The second line may be hard to say in one breath.", blocking = false))
      .withNotice(
        RenderNotice(
          id = "voice-missing",
          sentenceId = null,
          text = "The voice model is not downloaded.",
          blocking = true,
          blocksOperation = "Generate video",
        ),
      )

    assertEquals(1, session.advisories.size)
    assertFalse(session.blocks("Listen first"))
    assertTrue(session.blocks("Generate video"))

    val dismissed = session.dismissNotice("breath")
    assertEquals(0, dismissed.advisories.size)
    assertEquals(1, dismissed.blockers.size)
  }

  @Test
  fun progress_is_measured_and_never_an_estimate() {
    val empty = begun()
    assertEquals(0f, empty.measuredFraction()!!, 0.0001f)

    val three = withThreeReady()
    assertEquals(0.5f, three.measuredFraction()!!, 0.0001f)

    // An empty render reports nothing rather than an invented number.
    assertNull(FirstRenderSession("solar", 1).measuredFraction())
  }

  @Test
  fun only_the_adjustments_the_chosen_engine_supports_are_offered() {
    val system = begun().copy(engine = SpeechEngineSupport.SYSTEM_TTS)
    assertFalse(system.canPauseBeforeWord())

    val ming = begun()
    assertTrue(ming.canPauseBeforeWord())

    // An unsupported pause is dropped instead of being offered.
    val dropped = system.withDelivery(DeliveryDirective("sentence-2", DeliveryPace.SLOWER, pauseBeforeWord = "dark"))
    assertNull(dropped.directiveFor("sentence-2").pauseBeforeWord)
    assertEquals(DeliveryPace.SLOWER, dropped.directiveFor("sentence-2").pace)
  }

  @Test
  fun a_line_can_override_the_project_default() {
    val session = begun().withDelivery(DeliveryDirective("sentence-2", DeliveryPace.SLOWER, pauseBeforeWord = "dark"))

    assertEquals(DeliveryPace.SLOWER, session.directiveFor("sentence-2").pace)
    assertEquals(DeliveryPace.DEFAULT, session.directiveFor("sentence-1").pace)
  }

  @Test
  fun the_first_render_is_a_playable_draft_and_the_verdict_keeps_it_available() {
    var session = begun()
    listOf(4_000L, 2_000L, 6_000L, 4_000L, 2_000L, 6_000L).forEachIndexed { index, duration ->
      session = session.completeSegment("render1-${index + 1}", "take-${index + 1}", duration).session
    }

    assertTrue(session.isComplete)
    assertEquals(RenderOnePhase.REVEAL, session.phase)
    assertEquals(24_000L, session.totalDurationMs)

    val verdict = session.watched()
    assertEquals(RenderOnePhase.VERDICT, verdict.phase)
    assertTrue(verdict.firstRenderAvailable)

    val editing = verdict.enterEdit()
    assertEquals(2, editing.workingRevision)
    assertTrue(editing.firstRenderAvailable)
    assertEquals(24_000L, editing.totalDurationMs)
  }

  @Test
  fun an_alternate_generation_never_overwrites_the_original() {
    val complete = withThreeReady()

    val another = complete.makeAnotherVersion()

    assertEquals(complete.segments, another.segments)
    assertEquals(3, another.readyCount)
    assertEquals(complete.totalDurationMs, another.totalDurationMs)
    assertTrue(another.firstRenderAvailable)
    assertEquals(2, another.workingRevision)
  }

  @Test
  fun the_look_is_a_project_choice_that_returning_users_inherit() {
    val inherited = begun().withLook(StartingLook("Home studio", "Vertical video", inheritedFromSaved = true))
    assertTrue(inherited.look.inheritedFromSaved)

    val changed = inherited.withLook(StartingLook("Night platform", "Vertical video"))
    assertEquals("Night platform", changed.look.background)
    // The change is project scoped: the other project keeps the saved look.
    val otherProject = FirstRenderSession("other", 1).withLook(StartingLook("Home studio", "Vertical video", true))
    assertEquals("Home studio", otherProject.look.background)
  }
}
