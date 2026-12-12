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
 * The export verification rules of entries 113 to 117.
 *
 * These tests exercise the rules without a device: no MP4 is decoded, no video is encoded and no
 * validation engine runs. They are the contract the screens are built on.
 */
class ExportVerificationSessionTest {

  private val boundaries = listOf(0L, 2_000_000L, 6_000_000L, 7_000_000L, 12_000_000L, 24_500_000L)

  private fun expectation() = ExportExpectation(
    versionId = "version-2",
    revision = 17,
    durationUs = 24_500_000L,
    cutBoundariesUs = boundaries,
    finalSpeechEndUs = 24_500_000L,
  )

  private fun output() = EncodedOutput(
    path = "/exports/Solar after dark.mp4",
    versionId = "version-2",
    revision = 17,
    durationUs = 24_500_000L,
    hasVideoTrack = true,
    hasAudioTrack = true,
    cutBoundariesUs = boundaries,
    lastSpeechEndUs = 24_500_000L,
  )

  private fun session() = ExportVerificationSession(
    jobId = "export-version-2",
    projectId = "solar",
    versionId = "version-2",
    revision = 17,
    visibleCutsUs = listOf(6_000_000L, 12_000_000L),
    previousFilePath = "/exports/Solar yesterday.mp4",
    resolutionLabel = "1080 × 1920",
  )

  /** The session after the encoder reported success. */
  private fun started(): ExportVerificationSession = session().encoderFinished(output(), expectation())

  private fun cutSamples(): List<FrameSample> = listOf(
    FrameSample(atUs = 5_900_000L, label = "Presenter", boundaryUs = 6_000_000L, before = true),
    FrameSample(atUs = 6_100_000L, label = "Train and oval", boundaryUs = 6_000_000L, before = false),
    FrameSample(atUs = 11_900_000L, label = "Train and oval", boundaryUs = 12_000_000L, before = true),
    FrameSample(atUs = 12_100_000L, label = "Presenter", boundaryUs = 12_000_000L, before = false),
  )

  /** A measurement of the file the session is checking. */
  private fun measurementOf(
    from: ExportVerificationSession,
    check: ExportVerificationCheck,
    passed: Boolean = true,
    detail: String = "",
    samples: List<FrameSample> = emptyList(),
    lastSpeech: LastSpeechSample? = null,
  ) = VerificationMeasurement(
    jobId = from.jobId,
    projectId = from.projectId,
    versionId = from.versionId,
    revision = from.revision,
    filePath = from.candidatePath.orEmpty(),
    check = check,
    passed = passed,
    detail = detail,
    samples = samples,
    lastSpeech = lastSpeech,
  )

  /** The session after every named check passed. */
  private fun allChecksPassed(): ExportVerificationSession {
    val base = started()
    return base
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.OPENS))
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.TRACKS))
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.DURATION))
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.CUT_BOUNDARIES, samples = cutSamples()))
      .applyMeasurement(
        measurementOf(
          base,
          ExportVerificationCheck.FINAL_SPEECH,
          lastSpeech = LastSpeechSample(expectedEndUs = 24_500_000L, measuredEndUs = 24_500_000L),
        ),
      )
      .finish()
  }

  /** The plan of the composition, with its two visible cuts. */
  private fun plan(): List<PlannedBoundary> = listOf(
    PlannedBoundary(atUs = 6_000_000L, beforeLabel = "Presenter", afterLabel = "Train and oval"),
    PlannedBoundary(atUs = 12_000_000L, beforeLabel = "Train and oval", afterLabel = "Presenter"),
  )

  /** The review after every side of every cut was decoded. */
  private fun reviewed(): BoundaryReviewSession = BoundaryReviewSession(
    projectId = "solar",
    versionId = "version-2",
    revision = 17,
    filePath = "/exports/Solar after dark.mp4",
    plan = plan(),
    graphics = listOf(GraphicWindowCheck(entryUs = 2_000_000L, exitUs = 7_000_000L)),
    joins = listOf(JoinAudition(atUs = 6_000_000L), JoinAudition(atUs = 12_000_000L)),
  )
    .sampled(5_900_000L, "Presenter", 6_000_000L, before = true)
    .sampled(6_100_000L, "Train and oval", 6_000_000L, before = false)
    .sampled(11_900_000L, "Train and oval", 12_000_000L, before = true)
    .sampled(12_100_000L, "Presenter", 12_000_000L, before = false)

  /** The quarantine of a file whose last sentence is missing. */
  private fun quarantine() = ExportQuarantineSession(
    jobId = "export-version-2",
    projectId = "solar",
    versionId = "version-2",
    revision = 17,
    failedPath = "/exports/Solar after dark.mp4",
    failedCheck = VerificationCheck.FINAL_SPEECH,
    lastGoodPath = "/exports/Solar yesterday.mp4",
    validatedCompositionId = "composition-4",
    cleanPerformances = listOf("beat-1", "beat-2", "beat-3"),
  )

  /** The last performance of a project whose source plays to the end. */
  private fun lastPerformance() = LastPerformanceSession(
    jobId = "export-version-2",
    projectId = "solar",
    versionId = "version-2",
    revision = 17,
    sentenceId = "sentence-4",
    sentenceText = "Your ride home runs on stored daylight.",
    sourceSpeechEndUs = 24_500_000L,
    expectedSpeechEndUs = 24_500_000L,
    outputSpeechEndUs = 18_000_000L,
  )

  // ---- 113: check the exported file ---------------------------------------------------------------

  @Test
  fun the_encoder_callback_starts_the_checks_and_never_enables_sharing() {
    val encoded = started()

    assertEquals(ExportVerificationPhase.OPENING, encoded.phase)
    assertFalse("An encoder callback alone delivers nothing", encoded.canDeliver)
    assertTrue("The file is still a candidate", encoded.candidate != null)
  }

  @Test
  fun every_named_check_has_to_run_before_the_file_is_judged() {
    val onlyOpened = started()
      .applyMeasurement(measurementOf(started(), ExportVerificationCheck.OPENS))
      .finish()

    assertEquals(ExportVerificationPhase.FAILED, onlyOpened.phase)
    assertFalse("A file that was only opened is never delivered", onlyOpened.canDeliver)
    assertEquals("The file was not checked completely.", onlyOpened.failure)
  }

  @Test
  fun a_file_that_passed_every_named_check_is_delivered() {
    val done = allChecksPassed()

    assertEquals(ExportVerificationPhase.PASSED, done.phase)
    assertTrue("A file that passed its checks may be delivered", done.canDeliver)
    assertEquals(4, done.results.size)
  }

  @Test
  fun the_previous_file_is_kept_until_the_checks_finish() {
    val running = started().applyMeasurement(measurementOf(started(), ExportVerificationCheck.OPENS))

    assertTrue("The previous file stays while the checks run", running.previousFileKept)

    val passed = allChecksPassed()
    assertFalse("A passed file replaces the previous one", passed.previousFileKept)

    val failed = started()
      .applyMeasurement(
        measurementOf(
          started(),
          ExportVerificationCheck.FINAL_SPEECH,
          passed = false,
          detail = "The final spoken words are missing.",
        ),
      )
      .finish()

    assertEquals(ExportVerificationPhase.FAILED, failed.phase)
    assertTrue("A failed check never removes the previous file", failed.previousFileKept)
    assertEquals("/exports/Solar yesterday.mp4", failed.previousFilePath)
  }

  @Test
  fun the_checks_may_continue_in_the_background() {
    val background = started().continueInBackground()

    assertTrue(background.inBackground)
    assertFalse("Leaving the screen never delivers the file", background.canDeliver)
    assertTrue("The previous file stays while the checks run", background.previousFileKept)
  }

  @Test
  fun a_measurement_of_another_job_is_ignored() {
    val base = started()
    val stale = measurementOf(base, ExportVerificationCheck.TRACKS).copy(jobId = "export-other")

    val after = base.applyMeasurement(stale)

    assertTrue("A measurement of another job is ignored", after.results.isEmpty())
  }

  @Test
  fun a_measurement_of_another_project_is_ignored() {
    val base = started()
    val stale = measurementOf(base, ExportVerificationCheck.TRACKS).copy(projectId = "other-project")

    val after = base.applyMeasurement(stale)

    assertTrue("A measurement of another project is ignored", after.results.isEmpty())
  }

  @Test
  fun a_measurement_of_another_revision_is_ignored() {
    val base = started()
    val stale = measurementOf(base, ExportVerificationCheck.TRACKS).copy(revision = 3)

    val after = base.applyMeasurement(stale)

    assertTrue("A measurement of another revision is ignored", after.results.isEmpty())
  }

  @Test
  fun a_measurement_of_another_selection_is_ignored() {
    val base = started()
    val stale = measurementOf(base, ExportVerificationCheck.TRACKS).copy(versionId = "version-3")

    val after = base.applyMeasurement(stale)

    assertTrue("A measurement of another version is ignored", after.results.isEmpty())
  }

  @Test
  fun a_measurement_of_another_file_is_ignored() {
    val base = started()
    val stale = measurementOf(base, ExportVerificationCheck.TRACKS).copy(filePath = "/exports/other.mp4")

    val after = base.applyMeasurement(stale)

    assertTrue("A measurement of another file is ignored", after.results.isEmpty())
  }

  @Test
  fun a_repeated_submission_of_the_same_measurement_is_deduplicated() {
    val base = started()

    val once = base.applyMeasurement(measurementOf(base, ExportVerificationCheck.TRACKS))
    val twice = once.applyMeasurement(measurementOf(base, ExportVerificationCheck.TRACKS))

    assertEquals("The repeat never counts twice", 1, twice.results.size)
    assertEquals("The first result stands", 1, twice.appliedMeasurements.size)
  }

  @Test
  fun a_cut_that_was_only_sampled_on_one_side_never_passes() {
    val base = started()
    val half = listOf(
      FrameSample(atUs = 5_900_000L, label = "Presenter", boundaryUs = 6_000_000L, before = true),
    )

    val done = base
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.OPENS))
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.TRACKS))
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.DURATION))
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.CUT_BOUNDARIES, samples = half))
      .applyMeasurement(measurementOf(base, ExportVerificationCheck.FINAL_SPEECH))
      .finish()

    assertEquals(ExportVerificationPhase.FAILED, done.phase)
    assertEquals("A cut was not checked on both sides.", done.failure)
  }

  @Test
  fun the_verification_has_exactly_one_operation_record() {
    val running = started().operation()

    assertNotNull(running)
    assertEquals(OperationPhase.PENDING, running!!.phase)
    assertEquals("Checking the exported file…", running.verb)

    val failed = started()
      .applyMeasurement(measurementOf(started(), ExportVerificationCheck.TRACKS, passed = false, detail = "A track is missing."))
      .finish()
      .operation()

    assertEquals(OperationPhase.FAILED, failed!!.phase)
    assertTrue(failed.allows(OperationAction.RETRY))
    assertTrue(failed.allows(OperationAction.DISMISS))
  }

  // ---- 114: separate checks from judgment --------------------------------------------------------

  @Test
  fun there_is_no_report_before_the_checks_finish() {
    assertNull("A report never describes an unchecked file", started().report())
  }

  @Test
  fun the_report_is_bound_to_the_project_the_version_the_revision_and_the_file() {
    val report = allChecksPassed().report()

    assertNotNull(report)
    assertEquals("solar", report!!.projectId)
    assertEquals("version-2", report.versionId)
    assertEquals(17, report.revision)
    assertEquals("/exports/Solar after dark.mp4", report.filePath)
  }

  @Test
  fun a_report_of_another_selection_does_not_match() {
    val report = allChecksPassed().report()!!

    assertTrue(report.matches("solar", "version-2", 17, "/exports/Solar after dark.mp4"))
    assertFalse(
      "A report of another version never matches",
      report.matches("solar", "version-3", 17, "/exports/Solar after dark.mp4"),
    )
    assertFalse(
      "A report of another revision never matches",
      report.matches("solar", "version-2", 3, "/exports/Solar after dark.mp4"),
    )
    assertFalse(
      "A report of another file never matches",
      report.matches("solar", "version-2", 17, "/exports/other.mp4"),
    )
    assertFalse(
      "A report of another project never matches",
      report.matches("other-project", "version-2", 17, "/exports/Solar after dark.mp4"),
    )
  }

  @Test
  fun the_report_separates_the_measured_checks_from_the_judgments() {
    val report = allChecksPassed().report()!!

    assertTrue("Every measured check passed", report.measuredPassed)
    assertEquals(4, report.results.size)
    assertTrue("Timing is still yours to judge", report.humanReview.contains("Timing"))
    assertTrue("Lip sync is still yours to judge", report.humanReview.contains("Lip sync"))
  }

  @Test
  fun the_report_never_claims_a_perceived_quality() {
    val report = allChecksPassed().report()!!

    assertFalse("Sample checks never establish a perceived quality", report.claimsPerceivedQuality)
    assertEquals(
      "Sample checks are not a guarantee of perceived quality.",
      report.caveat,
    )
  }

  @Test
  fun the_gallery_copy_is_a_separate_action() {
    val report = allChecksPassed().report()!!

    assertFalse("Reading the report never saves a copy", report.galleryCopyRequested)
    assertTrue("Only an explicit action asks for a copy", report.requestGalleryCopy().galleryCopyRequested)
  }

  @Test
  fun the_video_may_only_be_opened_when_the_measured_checks_passed() {
    val passed = allChecksPassed().report()!!
    assertTrue(passed.canOpen)

    val failed = started()
      .applyMeasurement(measurementOf(started(), ExportVerificationCheck.TRACKS, passed = false, detail = "A track is missing."))
      .finish()
      .report()!!

    assertFalse("A file that failed a check is never opened", failed.canOpen)
  }

  // ---- 115: review the actual boundaries ----------------------------------------------------------

  @Test
  fun the_samples_are_compared_with_the_composition_plan() {
    val review = reviewed()

    assertTrue("Every boundary was decoded on both sides", review.allBoundariesSampled)
    assertTrue("The decoded samples agree with the plan", review.matchesPlan)
  }

  @Test
  fun a_sample_that_differs_from_the_plan_is_not_a_match() {
    val review = reviewed().sampled(6_100_000L, "Presenter", 6_000_000L, before = false)

    assertFalse("A sample that differs from the plan is not a match", review.matchesPlan)
    assertTrue("The timing has to be fixed", review.timingNeedsFix)
  }

  @Test
  fun a_boundary_that_was_only_sampled_on_one_side_is_not_reviewed() {
    val review = BoundaryReviewSession(plan = plan())
      .sampled(5_900_000L, "Presenter", 6_000_000L, before = true)

    assertFalse("A boundary that was sampled on one side is not reviewed", review.allBoundariesSampled)
  }

  @Test
  fun the_graphic_is_checked_at_its_entry_and_at_its_exit() {
    val review = BoundaryReviewSession(
      graphics = listOf(GraphicWindowCheck(entryUs = 2_000_000L, exitUs = 7_000_000L)),
    )

    assertFalse("The graphic was not checked yet", review.graphicsChecked)

    val entered = review.checkGraphicEntry(2_000_000L)
    assertFalse("The exit is still open", entered.graphicsChecked)

    val exited = entered.checkGraphicExit(7_000_000L)
    assertTrue("The graphic was checked at its entry and at its exit", exited.graphicsChecked)
  }

  @Test
  fun the_audio_around_the_joins_is_auditioned() {
    val review = BoundaryReviewSession(joins = listOf(JoinAudition(atUs = 6_000_000L)))

    assertFalse("The audio around the join was not auditioned yet", review.audioAuditioned)
    assertTrue(review.audition(6_000_000L).audioAuditioned)
  }

  @Test
  fun the_review_is_only_complete_when_everything_was_checked() {
    val review = reviewed()

    assertFalse("The graphic and the audio are still open", review.reviewComplete)
    assertTrue(review.openChecks.contains("the graphic entry and exit"))
    assertTrue(review.openChecks.contains("the audio around the joins"))

    val complete = review
      .checkGraphicEntry(2_000_000L)
      .checkGraphicExit(7_000_000L)
      .audition(6_000_000L)
      .audition(12_000_000L)

    assertTrue("The review is complete", complete.reviewComplete)
    assertTrue(complete.openChecks.isEmpty())
  }

  // ---- 116: keep a bad file out of the gallery ---------------------------------------------------

  @Test
  fun the_failed_file_is_quarantined_and_never_offered() {
    val quarantine = quarantine()

    assertFalse("A quarantined file is never watched", quarantine.canWatch)
    assertFalse("A quarantined file is never saved to the gallery", quarantine.canSave)
    assertFalse("A quarantined file is never shared", quarantine.canShare)
  }

  @Test
  fun the_project_and_the_last_good_video_are_safe() {
    val quarantine = quarantine()

    assertTrue("The project is untouched", quarantine.projectSafe)
    assertTrue("The last good video is kept", quarantine.lastGoodVideoSafe)
    assertEquals("/exports/Solar yesterday.mp4", quarantine.lastGoodPath)
  }

  @Test
  fun the_failure_is_named_in_words() {
    assertEquals("Audio ends before the final line.", quarantine().failureSentence)
  }

  @Test
  fun the_retry_re_encodes_from_the_validated_composition_without_rerunning_clean_performances() {
    val request = quarantine().retryRequest()

    assertEquals("composition-4", request.compositionId)
    assertEquals(listOf("beat-1", "beat-2", "beat-3"), request.reusedPerformances)
    assertTrue("A clean performance is never generated again", request.regeneratedPerformances.isEmpty())
  }

  @Test
  fun the_quarantine_has_one_operation_record_that_offers_a_retry() {
    val record = quarantine().operation()

    assertNotNull(record)
    assertEquals(OperationPhase.FAILED, record!!.phase)
    assertTrue(record.allows(OperationAction.RETRY))
    assertTrue(record.allows(OperationAction.DISMISS))
  }

  // ---- 117: check the last performance ------------------------------------------------------------

  @Test
  fun a_complete_source_means_only_the_encoding_runs_again() {
    val session = lastPerformance()

    assertTrue("The stored sample plays to the end", session.sourceComplete)
    assertEquals(LastLineCause.SOURCE_COMPLETE, session.cause)
    assertEquals(LastLineRepair.ENCODE_ONLY, session.repair)

    val request = session.retryRequest()
    assertNotNull(request)
    assertEquals(LastLineRepair.ENCODE_ONLY, request!!.scope)
    assertTrue("A complete source is not recorded again", request.sentenceId.isEmpty())
  }

  @Test
  fun a_failed_generation_repairs_that_sentence_first() {
    val failed = lastPerformance().copy(generationFailed = true)

    assertEquals(LastLineCause.SOURCE_FAILED, failed.cause)
    assertEquals(LastLineRepair.REGENERATE_SENTENCE, failed.repair)

    val request = failed.retryRequest()
    assertNotNull(request)
    assertEquals(LastLineRepair.REGENERATE_SENTENCE, request!!.scope)
    assertEquals("sentence-4", request.sentenceId)
  }

  @Test
  fun an_unmeasured_source_claims_nothing() {
    val unknown = LastPerformanceSession(jobId = "export-version-2", sentenceId = "sentence-4")

    assertFalse("A source that was never measured is never called complete", unknown.sourceComplete)
    assertEquals(LastLineCause.UNMEASURED, unknown.cause)
    assertEquals(LastLineRepair.NONE, unknown.repair)
    assertNull("Nothing is asked for while the source was never measured", unknown.retryRequest())
  }

  @Test
  fun the_output_is_compared_with_the_stored_sample() {
    val session = lastPerformance()

    assertFalse("The output stops before the stored sample", session.outputCarriesLastLine)
    assertTrue(session.copy(outputSpeechEndUs = 24_500_000L).outputCarriesLastLine)
  }

  @Test
  fun the_failed_performance_has_one_operation_record() {
    val failed = lastPerformance().copy(generationFailed = true)

    val record = failed.operation()
    assertNotNull(record)
    assertEquals(OperationPhase.FAILED, record!!.phase)

    val running = failed.startPerformanceRetry().operation()
    assertEquals(OperationPhase.PENDING, running!!.phase)
  }
}
