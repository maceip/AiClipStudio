package com.clipstudio.feature.render

import com.clipstudio.core.data.repository.InMemoryExportJobStore
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The view model of the Render surface.
 *
 * The store is the only source of truth: every transition writes a durable record and nothing
 * else is invented.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RenderQueueViewModelTest {

  @Test
  fun theRecordsOfTheStoreAreShownInSeparateGroups() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val store = InMemoryExportJobStore(
        listOf(
          record(id = "a", status = ExportJobStatus.RUNNING),
          record(id = "b", status = ExportJobStatus.FAILED, failure = "Sentence 6 could not finish."),
          record(id = "c", status = ExportJobStatus.COMPLETED, outputPath = "/exports/c.mp4"),
        ),
      )
      val viewModel = RenderQueueViewModel(store)
      advanceUntilIdle()

      val state = viewModel.uiState.value

      assertEquals(listOf("a"), state.active.map { it.id })
      assertEquals(listOf("b"), state.failed.map { it.id })
      assertEquals(listOf("c"), state.completed.map { it.id })
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun stoppingAJobKeepsTheRecordAndTheFinishedSentences() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val store = InMemoryExportJobStore(
        listOf(
          record(
            id = "a",
            status = ExportJobStatus.RUNNING,
            candidatePath = "/exports/a.candidate.mp4",
            completedSentenceIds = listOf("sentence-1", "sentence-2"),
          ),
        ),
      )
      val viewModel = RenderQueueViewModel(store)
      advanceUntilIdle()

      viewModel.onIntent(RenderQueueIntent.StopJob("a"))
      advanceUntilIdle()

      val stored = store.get("a")
      assertNotNull("Stopping a job never removes its record", stored)
      assertEquals(ExportJobStatus.CANCELED, stored!!.status)
      assertNull("The unfinished output is removed", stored.candidatePath)
      assertEquals("The checkpoint stays", listOf("sentence-1", "sentence-2"), stored.completedSentenceIds)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun removingARecordLeavesTheOtherJobsAlone() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val store = InMemoryExportJobStore(listOf(record(id = "a"), record(id = "b")))
      val viewModel = RenderQueueViewModel(store)
      advanceUntilIdle()

      viewModel.onIntent(RenderQueueIntent.RemoveRecord("a"))
      advanceUntilIdle()

      assertNull(store.get("a"))
      assertNotNull(store.get("b"))
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun aStaleNotificationOpensRecoveryAndNeverADifferentProject() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val store = InMemoryExportJobStore(listOf(record(id = "other", projectId = "other-project")))
      val viewModel = RenderQueueViewModel(store)
      advanceUntilIdle()

      viewModel.openNotification(RenderQueueNotification("gone", "solar", 16))
      advanceUntilIdle()

      val state = viewModel.uiState.value
      assertEquals(RenderQueueStep.GONE, state.step)
      assertNull(state.selected)
      assertNull(state.closestParent)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun aRetryWritesOnlyTheSmallestIncompleteUnit() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val store = InMemoryExportJobStore(
        listOf(
          record(
            id = "a",
            status = ExportJobStatus.FAILED,
            failure = "Sentence 6 could not finish.",
            completedSentenceIds = listOf("sentence-1", "sentence-2", "sentence-3", "sentence-4", "sentence-5"),
            failedSentenceId = "sentence-6",
          ),
        ),
      )
      val viewModel = RenderQueueViewModel(store)
      advanceUntilIdle()

      viewModel.onIntent(RenderQueueIntent.RetrySentence("a"))
      advanceUntilIdle()

      val stored = store.get("a")!!
      assertEquals(2, stored.attempt)
      assertEquals("sentence-6", stored.failedSentenceId)
      assertEquals(
        "The finished sentences stay untouched",
        listOf("sentence-1", "sentence-2", "sentence-3", "sentence-4", "sentence-5"),
        stored.completedSentenceIds,
      )
      assertEquals(1, store.jobs.first().size)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun aJobThatFinishesAfterLeavingUpdatesTheOriginAndNeverForcesNavigation() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val store = InMemoryExportJobStore(listOf(record(id = "a", status = ExportJobStatus.RUNNING)))
      val viewModel = RenderQueueViewModel(store)
      advanceUntilIdle()

      viewModel.onIntent(RenderQueueIntent.OpenJob("a"))
      viewModel.onIntent(RenderQueueIntent.Back)
      advanceUntilIdle()

      store.upsert(record(id = "a", status = ExportJobStatus.COMPLETED, outputPath = "/exports/a.mp4"))
      advanceUntilIdle()

      val state = viewModel.uiState.value
      assertTrue(state.originUpdatedJobIds.contains("a"))
      // The person is not taken away from where they are.
      assertEquals(RenderQueueStep.JOB, state.step)
    } finally {
      Dispatchers.resetMain()
    }
  }

  private fun record(
    id: String = "export-solar",
    projectId: String = "solar",
    projectTitle: String = "Solar after dark",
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
    versionId = "version-2",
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
