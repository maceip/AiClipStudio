package com.clipstudio.navigation

import androidx.navigation3.runtime.NavKey
import com.clipstudio.core.model.ReturnRequest
import com.clipstudio.core.model.StudioNavKey

/**
 * The three root destinations of the detached dock.
 *
 * There is no Library tab and no Settings tab: Home merges Spark create with search and past
 * clips, and Settings is reached from the gear.
 */
enum class StudioRootTab(val id: String, val label: String) {
  SPARK("SPARK", "Spark"),
  CLONES("CLONES", "Clones"),
  RENDER("RENDER", "Render"),
}

/**
 * Developer-owned Navigation 3 back stack state machine.
 *
 * It operates on any [MutableList] of [NavKey] so the navigation invariants can be verified in unit
 * tests. It owns three things the super story promises:
 *
 * * every root tab keeps its own stack, so switching tabs and returning restores the tab, and
 *   re-tapping the active tab never silently resets it;
 * * a detour is opened through a [ReturnRequest] and only the entries that request opened are
 *   popped when it resolves, in reverse order, including nested requests;
 * * a completion that arrives after the person left never touches the stack.
 */
class ClipStudioBackStackController(
  private val backStack: MutableList<NavKey>,
) {
  var activeTab: StudioRootTab = StudioRootTab.SPARK
    private set

  private val savedStacks = mutableMapOf<StudioRootTab, List<NavKey>>()
  private val openedByRequest = mutableMapOf<String, MutableList<NavKey>>()
  private val parentRequest = mutableMapOf<String, String?>()

  val current: NavKey? get() = backStack.lastOrNull()
  val size: Int get() = backStack.size

  /** System Back pops one caller only while there is more than the tab root on the stack. */
  val canPopCaller: Boolean get() = backStack.size > 1

  fun snapshot(): List<NavKey> = backStack.toList()

  fun rootStackFor(tab: StudioRootTab): List<NavKey> = when (tab) {
    // Home is the unified Spark surface: the create card and beats on top, past clips below.
    StudioRootTab.SPARK -> listOf(StudioNavKey.Home)
    StudioRootTab.CLONES -> listOf(StudioNavKey.CloneStudio())
    StudioRootTab.RENDER -> listOf(StudioNavKey.RenderQueue)
  }

  fun tabFor(key: NavKey?): StudioRootTab = when (key) {
    is StudioNavKey.CloneStudio -> StudioRootTab.CLONES
    is StudioNavKey.RenderQueue -> StudioRootTab.RENDER
    is StudioNavKey.RenderJob -> StudioRootTab.RENDER
    else -> StudioRootTab.SPARK
  }

  /**
   * Switches root tabs. Each tab's stack is saved and restored; re-tapping the active tab does
   * nothing, so a script is never silently reset.
   */
  fun switchTab(tab: StudioRootTab) {
    if (tab == activeTab) return
    savedStacks[activeTab] = backStack.toList()
    activeTab = tab
    backStack.clear()
    backStack.addAll(savedStacks[tab] ?: rootStackFor(tab))
  }

  fun push(destination: NavKey) {
    if (backStack.lastOrNull() != destination) {
      backStack.add(destination)
    }
  }

  fun replaceTop(destination: NavKey) {
    if (backStack.size > 1) {
      backStack.removeAt(backStack.lastIndex)
    }
    push(destination)
  }

  /** Pops exactly one caller. Returns false at the tab root. */
  fun popBack(): Boolean {
    if (backStack.size > 1) {
      backStack.removeAt(backStack.lastIndex)
      return true
    }
    return false
  }

  /** Returns to an existing entry for [destination] already on the stack, or replaces the top. */
  fun returnToOrOpen(destination: NavKey) {
    val existingIndex = backStack.indexOfLast { it == destination }
    if (existingIndex >= 0) {
      while (backStack.lastIndex > existingIndex) {
        backStack.removeAt(backStack.lastIndex)
      }
    } else {
      replaceTop(destination)
    }
  }

  /**
   * Opens a detour for [request]. The caller must already have persisted the request, because a
   * request that is not durable may not claim that the person can leave.
   */
  fun openRequest(request: ReturnRequest, destination: NavKey) {
    push(destination)
    openedByRequest.getOrPut(request.id) { mutableListOf() }.add(destination)
    parentRequest[request.id] = request.parentRequestId
  }

  /** Every request nested under [requestId], deepest last. */
  fun descendantsOf(requestId: String): List<String> {
    val children = parentRequest.filterValues { it == requestId }.keys
    return children.flatMap { listOf(it) + descendantsOf(it) }
  }

  /** The entries this request opened, oldest first. */
  fun entriesOpenedBy(requestId: String): List<NavKey> = openedByRequest[requestId].orEmpty().toList()

  /**
   * Resolves a named return.
   *
   * Only the entries opened by this request and by the requests nested inside it are popped, and
   * they are popped in reverse order. Entries opened by anyone else stay.
   *
   * If an entry opened by nobody sits on top, the return is deferred rather than forced: nothing is
   * popped, the request stays open, and it resolves once its own entries are on top again. The
   * named return bar is only shown on the detour entry, so this is the unreachable-by-tap case.
   */
  fun resolveRequest(requestId: String): Boolean {
    val chain = listOf(requestId) + descendantsOf(requestId)
    val entries = chain.flatMap { openedByRequest[it].orEmpty() }.toSet()
    val popped = mutableListOf<NavKey>()
    while (backStack.size > 1 && backStack.last() in entries) {
      popped += backStack.removeAt(backStack.lastIndex)
    }
    if (popped.isEmpty()) return false
    // Forget only what was actually popped. A request that still owns an entry stays open, so a
    // deferred return still resolves once its own entries are on top again.
    chain.forEach { id ->
      val remaining = openedByRequest[id]?.filterNot { it in popped }.orEmpty()
      if (remaining.isEmpty()) {
        openedByRequest.remove(id)
        parentRequest.remove(id)
      } else {
        openedByRequest[id] = remaining.toMutableList()
      }
    }
    return true
  }

  /** The request that owns the entry currently on top, if any. */
  fun requestForTop(): String? =
    openedByRequest.entries.firstOrNull { (_, entries) -> entries.lastOrNull() == current }?.key

  /**
   * A task completing after the person has left updates its origin and never forces a navigation,
   * so the stack is deliberately untouched here.
   */
  fun onTaskCompletedAfterLeaving(requestId: String): Boolean = false
}
