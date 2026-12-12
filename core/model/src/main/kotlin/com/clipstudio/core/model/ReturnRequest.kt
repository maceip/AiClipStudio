package com.clipstudio.core.model

import kotlinx.serialization.Serializable

/**
 * The request ID a detour issues, and the promise it makes.
 *
 * The Android owner of a detour issues one of these before it leaves. It carries the origin route,
 * project and revision IDs, beat and sentence IDs, selected text offsets, playhead, scroll and
 * focus, active sheet, draft checkpoint and pending intent. Durable state is persisted before
 * leaving, so [durable] must be true before any screen claims the person may go.
 *
 * Only stable references belong in navigation arguments. The text, offsets and playhead live here,
 * never in a NavKey.
 */
@Serializable
data class ReturnRequest(
  val id: String,
  val originRoute: String,
  val returnLabel: String,
  val projectId: String? = null,
  val revisionId: String? = null,
  val beatId: String? = null,
  val sentenceId: String? = null,
  val selectionStart: Int? = null,
  val selectionEnd: Int? = null,
  val playheadMs: Long? = null,
  val scrollIndex: Int? = null,
  val scrollOffsetPx: Int? = null,
  val focusId: String? = null,
  val activeSheet: String? = null,
  val draftCheckpointId: String? = null,
  val pendingIntent: String? = null,
  /** Stable references of the entries this request opened, oldest first. */
  val openedRoutes: List<String> = emptyList(),
  /** The request that opened this one, so nested requests resolve in reverse order. */
  val parentRequestId: String? = null,
  val durable: Boolean = false,
  val state: RequestState = RequestState.OPEN,
) {
  val isOpen: Boolean get() = state == RequestState.OPEN

  val hasSelection: Boolean get() = selectionStart != null && selectionEnd != null

  /** A named return is mandatory in a detour, even when a gesture also works. */
  val namesItsReturn: Boolean get() = returnLabel.isNotBlank()

  fun withOpenedRoute(route: String): ReturnRequest =
    if (route in openedRoutes) this else copy(openedRoutes = openedRoutes + route)

  fun durableCopy(): ReturnRequest = copy(durable = true)

  fun resolved(): ReturnRequest = copy(state = RequestState.RESOLVED)

  fun completed(): ReturnRequest = copy(state = RequestState.COMPLETED)
}

@Serializable
enum class RequestState {
  /** The detour is on screen. */
  OPEN,

  /** The person returned through the named return or System Back. */
  RESOLVED,

  /**
   * A task finished after the person had already left. The origin is updated; nothing navigates.
   */
  COMPLETED,
}
