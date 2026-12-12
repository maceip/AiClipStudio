package com.clipstudio.feature.editor

import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The export and return beats of the super story, exercised on the pure session.
 */
class ExportSessionTest {

  private val boundaries = listOf(0L, 2_000_000L, 6_000_000L, 7_000_000L, 12_000_000L, 16_500_000L, 24_500_000L)

  private fun expectation() = ExportExpectation(
    versionId = "version-2",
    revision = 17,
    durationUs = 24_500_000L,
    cutBoundariesUs = boundaries,
    finalSpeechEndUs = 24_500_000L,
  )

  private fun session(): ExportSession = ExportSession(projectId = "solar").openSheet(
    config = ExportConfig(versionId = "version-2"),
    expectation = expectation(),
  )

  private fun validOutput() = EncodedOutput(
    path = "Solar after dark.mp4",
    versionId = "version-2",
    revision = 17,
    durationUs = 24_500_000L,
    hasVideoTrack = true,
    hasAudioTrack = true,
    cutBoundariesUs = boundaries,
    lastSpeechEndUs = 24_500_000L,
  )

  private fun verified(): ExportSession =
    session().startExport().encoderFinished("export-version-2-HD_1080_VERTICAL-FPS_30-captions-graphics-no-disclosure", validOutput()).verify()

  private val jobId = "export-version-2-HD_1080_VERTICAL-FPS_30-captions-graphics-no-disclosure"

  @Test
  fun aRepeatedTapCannotEnqueueADuplicateAndEnqueueNeverShowsSuccess() {
    val first = session().startExport()
    val second = first.startExport()
    assertEquals(jobId, first.job!!.id)
    assertEquals(jobId, second.job!!.id)
    assertEquals(1, second.job!!.attempt)
    // Nothing is delivered and nothing is verified on enqueue.
    assertEquals(ExportJobPhase.QUEUED, second.job!!.phase)
    assertNull(second.delivered)
    assertFalse(second.canDeliver)
  }

  @Test
  fun aDifferentOutputConfigurationIsADifferentJob() {
    val other = session().setCaptions(false).startExport()
    assertTrue(other.job!!.id != jobId)
  }

  @Test
  fun aSuccessfulEncoderCallbackStartsVerificationAndNeverEnablesSharing() {
    val encoded = session().startExport().encoderFinished(jobId, validOutput())
    assertEquals(ExportJobPhase.VERIFYING, encoded.job!!.phase)
    // The encoder callback alone delivers nothing.
    assertNull(encoded.delivered)
    assertFalse(encoded.canDeliver)
  }

  @Test
  fun aValidFileReachesDeliveryAfterTracksDurationCutsAndFinalSpeech() {
    val done = verified()
    assertEquals(ExportJobPhase.VERIFIED, done.job!!.phase)
    val report = done.delivered!!.report
    assertTrue(report.measuredPassed)
    assertEquals(
      listOf(
        VerificationCheck.TRACKS,
        VerificationCheck.DURATION,
        VerificationCheck.CUT_BOUNDARIES,
        VerificationCheck.FINAL_SPEECH,
      ),
      report.results.map { it.check },
    )
    // The delivered file points to its exact revision.
    assertEquals(17, done.delivered!!.revision)
    assertEquals("version-2", done.deliveredFor("version-2")!!.versionId)
    assertNull(done.deliveredFor("version-1"))
    // Human judgments stay separate from measured checks.
    assertTrue(report.humanReview.isNotEmpty())
  }

  @Test
  fun aFileWithMissingFinalSpeechNeverReachesDelivery() {
    val good = verified()
    val missingSpeech = good.startExport().encoderFinished(
      jobId,
      validOutput().copy(path = "broken.mp4", lastSpeechEndUs = null),
    ).verify()

    assertEquals(ExportJobPhase.FAILED, missingSpeech.job!!.phase)
    assertFalse(missingSpeech.job!!.report!!.measuredPassed)
    // The failed check is identified.
    assertEquals(listOf(VerificationCheck.FINAL_SPEECH), missingSpeech.job!!.report!!.failedChecks)
    // The last working export is preserved and still offered.
    assertEquals("Solar after dark.mp4", missingSpeech.lastWorkingExport!!.path)
    // The retry is the smallest affected step.
    assertEquals(RetryScope.ENCODE_FINAL_SENTENCE, missingSpeech.job!!.retryScope)
    // Only the valid file reaches delivery.
    assertEquals("Solar after dark.mp4", missingSpeech.delivered!!.path)
  }

  @Test
  fun theSmallestAffectedStepIsOfferedForEachFailedCheck() {
    assertEquals(RetryScope.REMUX, ExportSession.smallestRetryScope(listOf(VerificationCheck.TRACKS)))
    assertEquals(RetryScope.ENCODE_AUDIO, ExportSession.smallestRetryScope(listOf(VerificationCheck.DURATION)))
    assertEquals(
      RetryScope.ENCODE_AFFECTED_CUT,
      ExportSession.smallestRetryScope(listOf(VerificationCheck.CUT_BOUNDARIES)),
    )
    assertEquals(
      RetryScope.ENCODE_FINAL_SENTENCE,
      ExportSession.smallestRetryScope(listOf(VerificationCheck.FINAL_SPEECH)),
    )
    assertEquals(
      RetryScope.ENCODE_WHOLE,
      ExportSession.smallestRetryScope(listOf(VerificationCheck.TRACKS, VerificationCheck.DURATION)),
    )
  }

  @Test
  fun aMissingTrackIsCaughtBeforeDelivery() {
    val noAudio = session().startExport()
      .encoderFinished(jobId, validOutput().copy(hasAudioTrack = false))
      .verify()
    assertEquals(listOf(VerificationCheck.TRACKS), noAudio.job!!.report!!.failedChecks)
    assertNull(noAudio.delivered)
  }

  @Test
  fun aCompletionForAnotherJobOrVersionIsIgnored() {
    val started = session().startExport()
    val otherJob = started.encoderFinished("export-version-1", validOutput())
    assertEquals(ExportJobPhase.QUEUED, otherJob.job!!.phase)

    val otherVersion = started.encoderFinished(jobId, validOutput().copy(versionId = "version-1"))
    assertEquals(ExportJobPhase.QUEUED, otherVersion.job!!.phase)
  }

  @Test
  fun aGallerySaveIsReportedOnlyAfterTheWriteIsFinalized() {
    val saving = verified().beginGallerySave("Solar after dark.mp4")
    assertEquals(GalleryPhase.SAVING, saving.gallery.phase)
    assertFalse(saving.gallery.phase == GalleryPhase.SAVED)

    val saved = saving.completeGallerySave("content://media/external/video/1")
    assertEquals(GalleryPhase.SAVED, saved.gallery.phase)
    assertNotNull(saved.gallery.uri)
  }

  @Test
  fun aSecondTapOpensTheExistingCopyOrAsksBeforeSavingADuplicate() {
    val saved = verified().beginGallerySave("Solar after dark.mp4").completeGallerySave("content://1")
    val again = saved.beginGallerySave("Solar after dark.mp4")
    assertTrue(again.gallery.duplicatePending)
    assertEquals(GalleryPhase.SAVED, again.gallery.phase)
    assertFalse(again.declineDuplicateSave().gallery.duplicatePending)
  }

  @Test
  fun aFailedGalleryWritePreservesTheProject() {
    val failed = verified().beginGallerySave("Solar after dark.mp4").failGallerySave("There is no space left.")
    assertEquals(GalleryPhase.FAILED, failed.gallery.phase)
    assertNotNull(failed.delivered)
  }

  @Test
  fun theChooserOpeningNeverProvesDeliveryAndDismissalReturnsToTheSameVideo() {
    val shared = verified().openShare()
    assertTrue(shared.share.chooserOpen)
    assertFalse(shared.claimsRecipientReceived)
    val dismissed = shared.dismissShare()
    assertFalse(dismissed.share.chooserOpen)
    assertEquals(ExportStep.READY, dismissed.step)
    assertEquals("Solar after dark.mp4", dismissed.delivered!!.path)
  }

  @Test
  fun watchingPlaysTheEncodedFileAndBackRestoresThePosition() {
    val watching = verified().watchExport(positionMs = 6_000L, returnTo = "ready").seekWatch(9_000L)
    assertEquals(ExportStep.WATCH, watching.step)
    assertEquals(9_000L, watching.watch.positionMs)
    assertEquals("ready", watching.finishWatching().watch.returnTo)
  }

  @Test
  fun nothingCanBeWatchedSavedOrSharedBeforeVerification() {
    val queued = session().startExport()
    assertNull(queued.watchExport().delivered)
    assertEquals(GalleryPhase.NONE, queued.beginGallerySave("x.mp4").gallery.phase)
    assertFalse(queued.openShare().share.chooserOpen)
  }

  @Test
  fun aNotificationResolvesTheJobToItsExactVersion() {
    val jobs = listOf(KnownJob("job-2", "solar", "version-2", 17))
    val resolved = JobResolver.resolve("job-2", jobs, hasPreviousStack = true)
    assertTrue(resolved is JobResolution.ExactVersion)
    val exact = resolved as JobResolution.ExactVersion
    assertEquals("solar", exact.projectId)
    assertEquals("version-2", exact.versionId)
    assertEquals(17, exact.revision)
    assertFalse(exact.rebuildRenderParent)
  }

  @Test
  fun aColdLaunchRebuildsRenderAsTheParent() {
    val jobs = listOf(KnownJob("job-2", "solar", "version-2", 17))
    val resolved = JobResolver.resolve("job-2", jobs, hasPreviousStack = false) as JobResolution.ExactVersion
    assertTrue(resolved.rebuildRenderParent)
  }

  @Test
  fun aStaleIdOpensRecoveryAndNeverADifferentProject() {
    val jobs = listOf(KnownJob("job-2", "solar", "version-2", 17))
    val resolved = JobResolver.resolve("job-gone", jobs, hasPreviousStack = true)
    assertTrue(resolved is JobResolution.Recovery)
    assertFalse(resolved is JobResolution.ExactVersion)
  }

  @Test
  fun aJobThatIsStillRunningBelongsToTheQueue() {
    val jobs = listOf(KnownJob("job-3", "solar", "version-2", 17, stillRunning = true))
    assertTrue(JobResolver.resolve("job-3", jobs, hasPreviousStack = true) is JobResolution.StillRunning)
  }

  @Test
  fun aSecondProjectStartsWithTheSavedCreatorAndNoneOfThePreviousWordsOrFootage() {
    val previous = ProjectState(
      projectId = "solar",
      revision = 17,
      speech = listOf(SpeechSegment("sentence-1", "sentence-1-take-1", 0L, 4_000_000L)),
      assets = listOf(SourceAsset("train.mov", 45_000_000L, "sha256:train")),
      shots = listOf(
        Shot("shot-1", "train.mov", TimeRange(23_000_000L, 29_000_000L), TimeRange(6_000_000L, 12_000_000L)),
      ),
      captionText = mapOf("sentence-1" to "This train runs on sunshine."),
    )
    val draft = SecondProject.start("solar-2", "maya", previous)
    assertEquals("maya", draft.creatorId)
    assertTrue(draft.state.speech.isEmpty())
    assertTrue(draft.state.assets.isEmpty())
    assertTrue(draft.state.shots.isEmpty())
    assertTrue(draft.state.captionText.isEmpty())
  }

  // ---- 092: an interrupted export ---------------------------------------------------------------

  @Test
  fun aFailedFileWriteKeepsTheValidatedRenderAndRetriesOnlyTheWrite() {
    val done = verified()
    val failed = done.failFileWrite(
      reason = "There is not enough space to write the video.",
      requiredBytes = 120_000_000L,
      availableBytes = 10_000_000L,
    )

    // The validated render is untouched: nothing has to be generated again.
    assertEquals(ExportJobPhase.VERIFIED, failed.job!!.phase)
    assertEquals("Solar after dark.mp4", failed.lastWorkingExport!!.path)
    assertEquals(ExportStep.STORAGE, failed.step)
    assertEquals(FileWritePhase.FAILED, failed.storage.phase)
    // Not enough space yet, so the retry explains itself instead of failing silently.
    assertFalse(failed.storage.canRetryNow)

    val retried = failed.retryFileWrite()
    assertEquals(FileWritePhase.WRITING, retried.storage.phase)
    // The job is the same job: a retry never starts a second export.
    assertEquals(jobId, retried.job!!.id)
    assertEquals(1, retried.job!!.attempt)

    val written = retried.completeFileWrite("exports/Solar after dark.mp4")
    assertEquals(ExportStep.READY, written.step)
    assertEquals("exports/Solar after dark.mp4", written.delivered!!.path)
    // The project is never touched by a write failure or a retry.
    assertEquals("solar", written.projectId)
  }

  @Test
  fun aWriteFailureWithoutAJobCreatesNothing() {
    val refused = session().failFileWrite("There is not enough space to write the video.")
    assertNull(refused.job)
    assertEquals(ExportStep.EXPORT, refused.step)
  }

  @Test
  fun changingTheOutputAfterAWriteFailureKeepsTheRender() {
    val changed = verified().failFileWrite("There is not enough space to write the video.").changeOutput()
    assertEquals(ExportStep.EXPORT, changed.step)
    assertEquals(FileWritePhase.NONE, changed.storage.phase)
    assertEquals("Solar after dark.mp4", changed.lastWorkingExport!!.path)
  }

  // ---- 073: edit a copy --------------------------------------------------------------------------

  @Test
  fun editACopyNamesTheExactProjectVersionAndRevisionToForkFrom() {
    val request = verified().forkRequest()
    assertNotNull(request)
    assertEquals("solar", request!!.projectId)
    assertEquals("version-2", request.versionId)
    assertEquals(17, request.revision)
  }

  @Test
  fun aCopyCannotBeForkedBeforeAnythingWasDelivered() {
    // Only a queued job exists, so there is no delivered revision to copy.
    val queued = session().startExport()
    assertNull(queued.forkRequest())
  }
}
