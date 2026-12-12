package com.clipstudio.navigation

import androidx.navigation3.runtime.NavKey
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.RequestState
import com.clipstudio.core.model.ReturnRequest
import com.clipstudio.core.model.StudioNavKey
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The navigation contract of the super story: three root tabs, per-tab stacks, a request ID that
 * carries the origin, reverse resolution of nested requests, and a completion that never navigates.
 */
class NavigationContractTest {

  private fun controller(vararg keys: NavKey) =
    ClipStudioBackStackController(mutableListOf(*keys))

  private fun request(
    id: String,
    parent: String? = null,
    revision: String? = "rev-7",
  ) = ReturnRequest(
    id = id,
    originRoute = "Editor",
    returnLabel = "Return to sentence 4",
    projectId = "clip-42",
    revisionId = revision,
    beatId = "beat-3",
    sentenceId = "sentence-4",
    selectionStart = 0,
    selectionEnd = 13,
    playheadMs = 13_200,
    scrollIndex = 4,
    scrollOffsetPx = 12,
    focusId = "sentence-4-body",
    activeSheet = null,
    draftCheckpointId = "draft-9",
    pendingIntent = "choose-model",
    parentRequestId = parent,
  )

  // ---- root tabs -------------------------------------------------------------------------

  @Test
  fun returningFromModelsKeepsTheOriginalCallerAndDoesNotLeakIntoTheNextVisit() {
    val nav = controller(StudioNavKey.Home)
    nav.openRequest(request("from-home"), StudioNavKey.Settings)
    nav.push(StudioNavKey.ModelManager)
    assertEquals(null, nav.requestForTop())
    assertTrue(nav.popBack())
    assertEquals("from-home", nav.requestForTop())
    assertTrue(nav.resolveRequest("from-home"))
    nav.switchTab(StudioRootTab.CLONES)
    nav.openRequest(request("from-clones"), StudioNavKey.Settings)
    assertEquals("from-clones", nav.requestForTop())
    assertTrue(nav.resolveRequest("from-clones"))
    assertEquals(StudioNavKey.CloneStudio(), nav.current)
  }

  @Test
  fun theDockHasExactlyThreeRootTabs() {
    assertEquals(3, StudioRootTab.entries.size)
    assertEquals(
      listOf("Spark", "Clones", "Render"),
      StudioRootTab.entries.map { it.label },
    )
  }

  @Test
  fun eachTabStartsAtItsOwnRoot() {
    val controller = controller(StudioNavKey.Home)
    assertEquals(listOf<NavKey>(StudioNavKey.Home), controller.rootStackFor(StudioRootTab.SPARK))
    assertEquals(
      listOf<NavKey>(StudioNavKey.CloneStudio()),
      controller.rootStackFor(StudioRootTab.CLONES),
    )
    assertEquals(
      listOf<NavKey>(StudioNavKey.RenderQueue),
      controller.rootStackFor(StudioRootTab.RENDER),
    )
  }

  @Test
  fun switchingTabsSavesAndRestoresEachStack() {
    val controller = controller(StudioNavKey.Home)
    controller.push(StudioNavKey.Editor("clip-42"))
    assertEquals(2, controller.size)

    controller.switchTab(StudioRootTab.RENDER)
    assertEquals(listOf<NavKey>(StudioNavKey.RenderQueue), controller.snapshot())

    controller.switchTab(StudioRootTab.SPARK)
    assertEquals(
      listOf<NavKey>(StudioNavKey.Home, StudioNavKey.Editor("clip-42")),
      controller.snapshot(),
    )
  }

  @Test
  fun reTappingTheActiveTabNeverResetsTheStack() {
    val controller = controller(StudioNavKey.Home)
    controller.push(StudioNavKey.Editor("clip-42"))
    controller.switchTab(StudioRootTab.SPARK)
    assertEquals(2, controller.size)
    assertEquals(StudioNavKey.Editor("clip-42"), controller.current)
  }

  @Test
  fun systemBackPopsOneCallerAndStopsAtTheTabRoot() {
    val controller = controller(StudioNavKey.Home)
    assertFalse(controller.canPopCaller)
    assertFalse(controller.popBack())

    controller.push(StudioNavKey.Editor("clip-42"))
    assertTrue(controller.canPopCaller)
    assertTrue(controller.popBack())
    assertEquals(listOf<NavKey>(StudioNavKey.Home), controller.snapshot())
  }

  // ---- the request contract --------------------------------------------------------------

  @Test
  fun aRequestCarriesEveryFieldTheContractNames() {
    val r = request("req-1")
    assertEquals("Editor", r.originRoute)
    assertEquals("clip-42", r.projectId)
    assertEquals("rev-7", r.revisionId)
    assertEquals("beat-3", r.beatId)
    assertEquals("sentence-4", r.sentenceId)
    assertEquals(0, r.selectionStart)
    assertEquals(13, r.selectionEnd)
    assertEquals(13_200L, r.playheadMs)
    assertEquals(4, r.scrollIndex)
    assertEquals(12, r.scrollOffsetPx)
    assertEquals("sentence-4-body", r.focusId)
    assertEquals("draft-9", r.draftCheckpointId)
    assertEquals("choose-model", r.pendingIntent)
    assertTrue(r.namesItsReturn)
  }

  @Test
  fun aRequestPopsEveryEntryItOpenedAndNothingElse() {
    val controller = controller(StudioNavKey.Home, StudioNavKey.Editor("clip-42"))
    controller.openRequest(request("req-1"), StudioNavKey.Settings)
    controller.openRequest(request("req-1"), StudioNavKey.ModelManager)

    assertTrue(controller.resolveRequest("req-1"))
    // Both entries belong to the request; the caller beneath them is untouched.
    assertEquals(
      listOf<NavKey>(StudioNavKey.Home, StudioNavKey.Editor("clip-42")),
      controller.snapshot(),
    )
  }

  @Test
  fun anEntryOpenedByNobodyDefersTheNamedReturnInsteadOfBeingPopped() {
    val controller = controller(StudioNavKey.Home, StudioNavKey.Editor("clip-42"))
    controller.openRequest(request("req-1"), StudioNavKey.Settings)
    controller.push(StudioNavKey.ModelManager) // opened by nobody

    // The named return bar lives on the detour entry, so an entry opened by nobody on top defers
    // the return: nothing is popped and the request stays open for when the detour is on top.
    assertFalse(controller.resolveRequest("req-1"))
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Home,
        StudioNavKey.Editor("clip-42"),
        StudioNavKey.Settings,
        StudioNavKey.ModelManager,
      ),
      controller.snapshot(),
    )

    assertTrue(controller.popBack())
    assertTrue(controller.resolveRequest("req-1"))
    assertEquals(
      listOf<NavKey>(StudioNavKey.Home, StudioNavKey.Editor("clip-42")),
      controller.snapshot(),
    )
  }

  @Test
  fun nestedRequestsResolveInReverseOrder() {
    val controller = controller(StudioNavKey.Home, StudioNavKey.Editor("clip-42"))
    controller.openRequest(request("req-1"), StudioNavKey.Settings)
    controller.openRequest(request("req-2", parent = "req-1"), StudioNavKey.ModelManager)

    assertEquals(listOf("req-2"), controller.descendantsOf("req-1"))

    controller.resolveRequest("req-1")
    assertEquals(
      listOf<NavKey>(StudioNavKey.Home, StudioNavKey.Editor("clip-42")),
      controller.snapshot(),
    )
  }

  @Test
  fun resolvingAChildLeavesTheParentOpen() {
    val controller = controller(StudioNavKey.Home, StudioNavKey.Editor("clip-42"))
    controller.openRequest(request("req-1"), StudioNavKey.Settings)
    controller.openRequest(request("req-2", parent = "req-1"), StudioNavKey.ModelManager)

    controller.resolveRequest("req-2")
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Home,
        StudioNavKey.Editor("clip-42"),
        StudioNavKey.Settings,
      ),
      controller.snapshot(),
    )
  }

  @Test
  fun aTaskCompletingAfterLeavingNeverNavigates() {
    val controller = controller(StudioNavKey.Home, StudioNavKey.Editor("clip-42"))
    val before = controller.snapshot()
    assertFalse(controller.onTaskCompletedAfterLeaving("req-1"))
    assertEquals(before, controller.snapshot())
  }

  // ---- the durable ledger ----------------------------------------------------------------

  @Test
  fun aRequestIsDurableBeforeThePersonLeaves() = runTest {
    val ledger = InMemoryReturnRequestLedger()
    val opened = ledger.open(request("req-1"))
    assertTrue(opened.durable)
    assertEquals(RequestState.OPEN, opened.state)
    assertEquals("req-1", ledger.request("req-1")?.id)
  }

  @Test
  fun openedRoutesAreRecordedAgainstTheirRequest() = runTest {
    val ledger = InMemoryReturnRequestLedger()
    ledger.open(request("req-1"))
    ledger.recordOpenedRoute("req-1", "Settings")
    ledger.recordOpenedRoute("req-1", "ModelManager")
    assertEquals(listOf("Settings", "ModelManager"), ledger.request("req-1")?.openedRoutes)
  }

  @Test
  fun aStaleCompletionForAnotherRevisionIsIgnored() = runTest {
    val ledger = InMemoryReturnRequestLedger()
    ledger.open(request("req-1", revision = "rev-7"))

    val stale = OperationRecord(
      id = "op-1",
      targetRevision = "rev-6",
      phase = OperationPhase.READY,
      verb = "Loading voice…",
    )
    val afterStale = ledger.completeAfterLeaving("req-1", stale)
    assertEquals(RequestState.OPEN, afterStale?.state)

    val current = stale.copy(targetRevision = "rev-7")
    val afterCurrent = ledger.completeAfterLeaving("req-1", current)
    assertEquals(RequestState.COMPLETED, afterCurrent?.state)
  }

  @Test
  fun resolvingARequestClosesIt() = runTest {
    val ledger = InMemoryReturnRequestLedger()
    ledger.open(request("req-1"))
    assertEquals(RequestState.RESOLVED, ledger.resolve("req-1")?.state)
  }

  @Test
  fun anUnknownRequestResolvesToNothing() = runTest {
    val ledger = InMemoryReturnRequestLedger()
    assertNull(ledger.resolve("missing"))
    assertNull(ledger.request("missing"))
    assertNotNull(ledger.requests)
  }

  // ---- System Back order -----------------------------------------------------------------

  @Test
  fun systemBackFollowsTheFixedOrder() {
    assertEquals(
      BackStep.DISMISS_KEYBOARD,
      nextBackStep(BackContext(keyboardOpen = true, temporarySelection = true, sheetOpen = true, canPopCaller = true)),
    )
    assertEquals(
      BackStep.DISMISS_TEMPORARY_SELECTION,
      nextBackStep(BackContext(temporarySelection = true, sheetOpen = true, canPopCaller = true)),
    )
    assertEquals(
      BackStep.DISMISS_SHEET,
      nextBackStep(BackContext(sheetOpen = true, canPopCaller = true)),
    )
    assertEquals(BackStep.POP_ONE_CALLER, nextBackStep(BackContext(canPopCaller = true)))
    assertEquals(BackStep.LEAVE_ROOT, nextBackStep(BackContext()))
  }

  @Test
  fun aDetourAlwaysNamesItsReturn() {
    assertTrue(request("req-1").namesItsReturn)
    assertFalse(request("req-1").copy(returnLabel = " ").namesItsReturn)
  }
}
