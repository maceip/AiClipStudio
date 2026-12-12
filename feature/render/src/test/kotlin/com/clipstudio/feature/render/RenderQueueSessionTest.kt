package com.clipstudio.feature.render

import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.feature.editor.JobResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of the Render surface: entries 078, 079, 086, 087, 088 and 093.
 *
 * Every rule of the super story has its own test here, so the screen never has to invent a rule.
 */
class RenderQueueSessionTest {

  // ---- 079: open the exact job ------------------------------------------------------------------

  @Test
  fun exactNotificationOpensThatJobWithItsProjectAndRevision() {
    val record = record(id = "export-solar", status = ExportJobStatus.COMPLETED, outputPath = "/exports/solar.mp4")
    val session = RenderQueueSession(jobs = listOf(record))

    val opened = session.openNotification(RenderQueueNotification("export-solar", "solar", 16))

    assertEquals(RenderQueueStep.JOB, opened.step)
    assertEquals("export-solar", opened.selectedJobId)
    assertEquals("Solar after dark", opened.job("export-solar")?.projectTitle)
    assertEquals(16, opened.job("export-solar")?.revision)
  }

  @Test
  fun staleJobIdOpensRecoveryAndNeverADifferentProject() {
    val other = record(id = "export-other", projectId = "other", projectTitle = "Other clip")
    val session = RenderQueueSession(jobs = listOf(other))

    val opened = session.openNotification(RenderQueueNotification("export-gone", "solar", 16))

    assertEquals(RenderQueueStep.GONE, opened.step)
    // Nothing is selected, so no other project can be opened by mistake.
    assertNull(opened.selectedJobId)
    assertNull(opened.closestParent())
    assertTrue(opened.message!!.contains("no longer available"))
  }

  @Test
  fun notificationThatBelongsToAnotherProjectOpensRecovery() {
    val record = record(id = "export-solar", projectId = "solar")
    val session = RenderQueueSession(jobs = listOf(record))

    val opened = session.openNotification(RenderQueueNotification("export-solar", "another-project", 16))

    assertEquals(RenderQueueStep.GONE, opened.step)
    assertNull(opened.selectedJobId)
  }

  @Test
  fun theClosestSurvivingParentIsOfTheSameProject() {
    val surviving = record(id = "export-solar-2", projectId = "solar", projectTitle = "Solar after dark")
    val other = record(id = "export-other", projectId = "other", projectTitle = "Other clip")
    val session = RenderQueueSession(jobs = listOf(surviving, other))

    val opened = session.openNotification(RenderQueueNotification("export-gone", "solar", 16))

    assertEquals(RenderQueueStep.GONE, opened.step)
    assertEquals("solar", opened.closestParent()?.projectId)
  }

  @Test
  fun coldStartWithoutPreviousStackRebuildsRenderAsTheParent() {
    val record = record(id = "export-solar", status = ExportJobStatus.COMPLETED, outputPath = "/exports/solar.mp4")

    val cold = RenderQueueSession(jobs = listOf(record), hasPreviousStack = false)
      .openNotification(RenderQueueNotification("export-solar", "solar", 16))
    val warm = RenderQueueSession(jobs = listOf(record), hasPreviousStack = true)
      .openNotification(RenderQueueNotification("export-solar", "solar", 16))

    assertTrue(cold.uiState().rebuildRenderParent)
    assertFalse(warm.uiState().rebuildRenderParent)
  }

  @Test
  fun aNotificationForARunningJobOpensTheQueue() {
    val record = record(id = "export-solar", status = ExportJobStatus.RUNNING)
    val session = RenderQueueSession(jobs = listOf(record))

    val opened = session.openNotification(RenderQueueNotification("export-solar", "solar", 16))

    assertEquals(RenderQueueStep.QUEUE, opened.step)
    assertTrue(opened.resolution is JobResolution.StillRunning)
  }

  @Test
  fun noNotificationPermissionIsNeededToFindTheResult() {
    // The queue holds the finished job, so the result is found there without any permission.
    val record = record(id = "export-solar", status = ExportJobStatus.COMPLETED, outputPath = "/exports/solar.mp4")
    val session = RenderQueueSession(jobs = listOf(record))

    val state = session.uiState()

    assertEquals(1, state.completed.size)
    assertEquals("export-solar", state.latestDeliverable()?.id)
  }

  // ---- 078: find ongoing work --------------------------------------------------------------------

  @Test
  fun theJobsAreShownInSeparateGroups() {
    val session = RenderQueueSession(
      jobs = listOf(
        record(id = "a", status = ExportJobStatus.RUNNING),
        record(id = "b", status = ExportJobStatus.FAILED, failure = "Sentence 6 could not finish."),
        record(id = "c", status = ExportJobStatus.COMPLETED, outputPath = "/exports/c.mp4"),
        record(id = "d", status = ExportJobStatus.CANCELED),
      ),
    )

    val state = session.uiState()

    assertEquals(listOf("a"), state.active.map { it.id })
    assertEquals(listOf("b"), state.failed.map { it.id })
    assertEquals(listOf("c"), state.completed.map { it.id })
    assertEquals(listOf("d"), state.stopped.map { it.id })
  }

  @Test
  fun tappingAnExactJobShowsItsProjectAndRevision() {
    val session = RenderQueueSession(jobs = listOf(record(id = "a", revision = 21)))

    val opened = session.select("a")

    assertEquals(RenderQueueStep.JOB, opened.step)
    assertEquals(21, opened.uiState().selected?.revision)
    assertEquals("Solar after dark", opened.uiState().selected?.projectTitle)
  }

  // ---- 087: cancel is not delete ----------------------------------------------------------------

  @Test
  fun cancellingAJobNeverDeletesTheProject() {
    val record = record(
      id = "a",
      status = ExportJobStatus.RUNNING,
      candidatePath = "/exports/a.candidate.mp4",
      completedSentenceIds = listOf("sentence-1", "sentence-2"),
    )
    val session = RenderQueueSession(jobs = listOf(record))

    val stopped = session.stopJob("a", now = 1_000L)

    val after = stopped.job("a")!!
    assertEquals(ExportJobStatus.CANCELED, after.status)
    // The unfinished output is removed and the checkpoint stays.
    assertNull(after.candidatePath)
    assertEquals(listOf("sentence-1", "sentence-2"), after.completedSentenceIds)
    // The record itself is still there: the project and its versions are untouched.
    assertNotNull(stopped.job("a"))
    assertEquals(1, stopped.jobs.size)
  }

  @Test
  fun removingARecordIsASeparateExplicitAction() {
    val session = RenderQueueSession(jobs = listOf(record(id = "a"), record(id = "b")))

    val removed = session.removeRecord("a")

    assertNull(removed.job("a"))
    assertNotNull(removed.job("b"))
  }

  @Test
  fun backLeavesTheJobRunningAndOnlyStopCancels() {
    val session = RenderQueueSession(jobs = listOf(record(id = "a", status = ExportJobStatus.RUNNING)))

    val left = session.leave()
    val stopped = left.stopJob("a")

    assertEquals(ExportJobStatus.RUNNING, left.job("a")?.status)
    assertEquals(ExportJobStatus.CANCELED, stopped.job("a")?.status)
  }

  // ---- 088: resume safely ------------------------------------------------------------------------

  @Test
  fun resumeReattachesByIdWithoutDuplicatingTheJob() {
    val session = RenderQueueSession(jobs = listOf(record(id = "a", status = ExportJobStatus.RUNNING)))

    val resumed = session.resumeJob("a")

    assertEquals(1, resumed.jobs.size)
    assertEquals("a", resumed.job("a")?.id)
    assertEquals(ExportJobStatus.RUNNING, resumed.job("a")?.status)
  }

  @Test
  fun resumeNeverInventsProgress() {
    val session = RenderQueueSession(jobs = listOf(record(id = "a", status = ExportJobStatus.RUNNING)))

    val resumed = session.resumeJob("a")
    val operation = resumed.operations.getValue("a")

    // No measured fraction is claimed: the number of sentences is not known here.
    assertNull(operation.measuredFraction)
    assertFalse(operation.hasReliableFraction)
    assertEquals(OperationPhase.CHECKPOINT, operation.phase)
    assertTrue(operation.checkpointDurable)
  }

  @Test
  fun aTaskThatCompletesAfterLeavingUpdatesTheOriginAndNeverForcesNavigation() {
    val session = RenderQueueSession(jobs = listOf(record(id = "a", status = ExportJobStatus.RUNNING)))
    val left = session.select("a").leave()

    val finished = left.completeDetached("a")

    assertEquals(RenderQueueStep.JOB, finished.step)
    assertEquals("a", finished.selectedJobId)
    assertTrue(finished.originUpdatedJobIds.contains("a"))
  }

  // ---- 086: keep the good sentences ---------------------------------------------------------------

  @Test
  fun retryRerunsOnlyTheSmallestIncompleteUnit() {
    val record = record(
      id = "a",
      status = ExportJobStatus.FAILED,
      failure = "Sentence 6 could not finish.",
      completedSentenceIds = listOf("sentence-1", "sentence-2", "sentence-3", "sentence-4", "sentence-5"),
      failedSentenceId = "sentence-6",
      attempt = 1,
    )
    val session = RenderQueueSession(jobs = listOf(record))

    val retried = session.retryMissingWork("a")

    val after = retried.job("a")!!
    // The finished sentences stay exactly as they are.
    assertEquals(record.completedSentenceIds, after.completedSentenceIds)
    assertEquals("sentence-6", after.failedSentenceId)
    assertEquals(2, after.attempt)
    assertEquals(ExportJobStatus.RUNNING, after.status)
    // One job, not two.
    assertEquals(1, retried.jobs.size)
  }

  @Test
  fun aRetryNeverClaimsAProgressItCannotMeasure() {
    val session = RenderQueueSession(
      jobs = listOf(
        record(id = "a", status = ExportJobStatus.FAILED, failedSentenceId = "sentence-6"),
      ),
    )

    val operation = session.retryMissingWork("a").operations.getValue("a")

    assertNull(operation.measuredFraction)
    assertEquals(OperationPhase.PENDING, operation.phase)
  }

  @Test
  fun aSkippedSentenceIsAVisibleGapAndBlocksTheExport() {
    val record = record(
      id = "a",
      status = ExportJobStatus.FAILED,
      skippedSentenceIds = listOf("sentence-4"),
    )
    val session = RenderQueueSession(jobs = listOf(record))

    val state = session.uiState()

    assertTrue(state.exportBlocked(state.selected ?: session.job("a")))
    assertEquals(listOf("sentence-4"), session.job("a")?.skippedSentenceIds)
  }

  @Test
  fun aGapIsResolvedOnlyExplicitlyAndStaysVisibleUntilItIsFinished() {
    val record = record(id = "a", status = ExportJobStatus.FAILED, skippedSentenceIds = listOf("sentence-4"))
    val session = RenderQueueSession(jobs = listOf(record))

    val resolved = session.resolveGap("a", "sentence-4")

    val after = resolved.job("a")!!
    assertEquals("sentence-4", after.failedSentenceId)
    // The gap is still missing, so it still blocks the export.
    assertTrue(resolved.uiState().exportBlocked(after))
  }

  @Test
  fun theFailedSentenceComesBeforeAMissingOne() {
    val record = record(
      id = "a",
      status = ExportJobStatus.FAILED,
      failedSentenceId = "sentence-6",
      skippedSentenceIds = listOf("sentence-4"),
    )

    assertEquals("sentence-6", record.pendingUnit())
    // While the failed unit is open, a gap is not repaired first.
    val session = RenderQueueSession(jobs = listOf(record))
    val after = session.resolveGap("a", "sentence-4")
    assertEquals("sentence-6", after.job("a")?.failedSentenceId)
    assertEquals(1, after.job("a")?.attempt)
  }

  // ---- the presenter ------------------------------------------------------------------------------

  @Test
  fun oneOperationPresenterPerSlowAction() {
    val session = RenderQueueSession(
      jobs = listOf(
        record(id = "a", status = ExportJobStatus.RUNNING),
        record(id = "b", status = ExportJobStatus.FAILED, failure = "Sentence 6 could not finish."),
      ),
    )

    val state = session.uiState()

    // One presenter per slow action, and only the failed job owns one right now.
    assertEquals(setOf("b"), state.operations.keys)
    assertEquals(OperationPhase.FAILED, state.operations.getValue("b").phase)
    assertEquals("Sentence 6 could not finish.", state.operations.getValue("b").message)
  }

  @Test
  fun anErrorStaysUntilItIsResolvedOrDismissed() {
    val session = RenderQueueSession(
      jobs = listOf(record(id = "a", status = ExportJobStatus.FAILED, failure = "The file could not be written.")),
    )

    val operation = session.uiState().operations.getValue("a")

    assertEquals(OperationPhase.FAILED, operation.phase)
    assertTrue(operation.keepsErrorUntilDismissed)
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private fun record(
    id: String = "export-solar",
    projectId: String = "solar",
    projectTitle: String = "Solar after dark",
    versionId: String = "version-2",
    versionLabel: String = "Version 2",
    revision: Int = 16,
    status: ExportJobStatus = ExportJobStatus.RUNNING,
    outputPath: String? = null,
    candidatePath: String? = null,
    failure: String? = null,
    completedSentenceIds: List<String> = emptyList(),
    failedSentenceId: String? = null,
    skippedSentenceIds: List<String> = emptyList(),
    attempt: Int = 1,
  ): ExportJobRecord = ExportJobRecord(
    id = id,
    projectId = projectId,
    projectTitle = projectTitle,
    versionId = versionId,
    versionLabel = versionLabel,
    revision = revision,
    status = status,
    outputPath = outputPath,
    candidatePath = candidatePath,
    failure = failure,
    completedSentenceIds = completedSentenceIds,
    failedSentenceId = failedSentenceId,
    skippedSentenceIds = skippedSentenceIds,
    attempt = attempt,
    createdAtEpochMs = 1_000L,
    updatedAtEpochMs = 2_000L,
  )
}
