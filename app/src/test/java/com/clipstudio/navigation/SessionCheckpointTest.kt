package com.clipstudio.navigation

import com.clipstudio.core.data.repository.InMemorySessionCheckpointStore
import com.clipstudio.core.model.RestoreDecision
import com.clipstudio.core.model.SessionCheckpoint
import com.clipstudio.core.model.SessionRestore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Entry 081: what survives an update, a rotation, a process death or an interrupted copy.
 */
class SessionCheckpointTest {

  private fun checkpoint() = SessionCheckpoint(
    projectId = "solar",
    revision = 17,
    unsavedText = "At sunset, the train draws on stored energy.",
    sentenceId = "sentence-4",
    selectionStart = 11,
    selectionEnd = 15,
    playheadMs = 13_200L,
    scrollIndex = 3,
    scrollOffsetPx = 48,
    activeSheet = "export",
    pendingDetourRequestId = "req-1",
    savedJobIds = listOf("export-version-2", "export-version-1"),
    savedAtEpochMs = 1_700_000_000_000L,
  )

  @Test
  fun killAndRestoreKeepsTextTimeRevisionSelectionAndSheet() = runTest {
    val store = InMemorySessionCheckpointStore()
    store.save(checkpoint())

    // The process dies here. Everything that comes back is read from the durable store.
    val restored = SessionRestore.restore(requireNotNull(store.read()))

    assertEquals("At sunset, the train draws on stored energy.", restored.unsavedText)
    assertEquals(13_200L, restored.playheadMs)
    assertEquals(17, restored.revision)
    assertEquals("sentence-4", restored.sentenceId)
    assertEquals(11, restored.selectionStart)
    assertEquals(15, restored.selectionEnd)
    assertEquals("export", restored.activeSheet)
    assertEquals(3, restored.scrollIndex)
    assertEquals(48, restored.scrollOffsetPx)
    assertEquals("req-1", restored.pendingDetourRequestId)
    assertEquals("solar", restored.projectId)
  }

  @Test
  fun jobIdsAreReconciledBeforeAnyWorkIsLaunched() {
    val decision = SessionRestore.decide(
      checkpoint = checkpoint(),
      knownJobIds = setOf("export-version-2"),
    ) as RestoreDecision.Restore

    assertEquals(listOf("export-version-2"), decision.liveJobIds)
    assertEquals(listOf("export-version-1"), decision.staleJobIds)
  }

  @Test
  fun aStaleJobIdNeverStartsWork() {
    val decision = SessionRestore.decide(
      checkpoint = checkpoint().copy(savedJobIds = listOf("job-gone")),
      knownJobIds = emptySet(),
    ) as RestoreDecision.Restore

    assertTrue(decision.liveJobIds.isEmpty())
    assertEquals(listOf("job-gone"), decision.staleJobIds)
  }

  @Test
  fun aDeliberatelyOpenedOtherProjectIsNeverRedirected() {
    val decision = SessionRestore.decide(
      checkpoint = checkpoint(),
      knownJobIds = setOf("export-version-2"),
      deliberatelyOpenedProjectId = "night-markets",
    )

    assertTrue(decision is RestoreDecision.DeliberateOtherProject)
    val other = decision as RestoreDecision.DeliberateOtherProject
    assertEquals("solar", other.checkpointProjectId)
    assertEquals("night-markets", other.openedProjectId)
  }

  @Test
  fun nothingSavedMeansNothingInvented() {
    assertEquals(RestoreDecision.NoCheckpoint, SessionRestore.decide(null, emptySet()))
  }

  @Test
  fun theStoreRoundTripsAndClears() = runTest {
    val store = InMemorySessionCheckpointStore()
    assertNull(store.read())
    store.save(checkpoint())
    assertEquals(checkpoint(), store.read())
    store.clear()
    assertNull(store.read())
    assertFalse(checkpoint().hasSelection.not())
  }
}
