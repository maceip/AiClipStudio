package com.clipstudio.core.model

import kotlinx.serialization.Serializable

/**
 * What the app saves before it may be interrupted: an update, a rotation, a process death or a
 * copy that stopped half way.
 *
 * It carries the project and revision IDs, the unsaved text, the selection, the playhead, the
 * scroll position, the active sheet, the pending detour and the job IDs that were saved. Only
 * stable references travel; the text itself lives here, never in a navigation argument.
 */
@Serializable
data class SessionCheckpoint(
  val projectId: String,
  val revision: Int,
  val unsavedText: String = "",
  val sentenceId: String? = null,
  val selectionStart: Int? = null,
  val selectionEnd: Int? = null,
  val playheadMs: Long = 0L,
  val scrollIndex: Int = 0,
  val scrollOffsetPx: Int = 0,
  /** The stable reference of the sheet that was open, for example "export". */
  val activeSheet: String? = null,
  /** The request ID of a detour that was open when the interruption happened. */
  val pendingDetourRequestId: String? = null,
  /** The job IDs the checkpoint was saved with. They are reconciled before any work starts. */
  val savedJobIds: List<String> = emptyList(),
  val savedAtEpochMs: Long = 0L,
) {
  val hasSelection: Boolean get() = selectionStart != null && selectionEnd != null
}

/** What the app does with a checkpoint when it comes back. */
sealed interface RestoreDecision {
  /** Restore exactly this checkpoint. [staleJobIds] must never be used to start work. */
  data class Restore(
    val checkpoint: SessionCheckpoint,
    val liveJobIds: List<String>,
    val staleJobIds: List<String>,
  ) : RestoreDecision

  /** Nothing was saved, so nothing is restored and nothing is invented. */
  data object NoCheckpoint : RestoreDecision

  /**
   * The person deliberately opened another project. The checkpoint stays saved and no redirect
   * is forced.
   */
  data class DeliberateOtherProject(
    val checkpointProjectId: String,
    val openedProjectId: String,
  ) : RestoreDecision
}

object SessionRestore {

  /**
   * Decides what to do with a checkpoint.
   *
   * The job IDs are reconciled here, before any progress is shown and before any work is
   * launched: a saved ID that no longer exists is stale, and a stale ID opens recovery instead of
   * starting anything.
   */
  fun decide(
    checkpoint: SessionCheckpoint?,
    knownJobIds: Set<String>,
    deliberatelyOpenedProjectId: String? = null,
  ): RestoreDecision {
    if (checkpoint == null) return RestoreDecision.NoCheckpoint
    if (deliberatelyOpenedProjectId != null && deliberatelyOpenedProjectId != checkpoint.projectId) {
      return RestoreDecision.DeliberateOtherProject(checkpoint.projectId, deliberatelyOpenedProjectId)
    }
    val live = checkpoint.savedJobIds.filter { it in knownJobIds }
    val stale = checkpoint.savedJobIds.filterNot { it in knownJobIds }
    return RestoreDecision.Restore(checkpoint = checkpoint, liveJobIds = live, staleJobIds = stale)
  }

  /**
   * The state an interruption restores.
   *
   * Text, time, revision, selection and sheet come back exactly as they were saved; nothing is
   * recomputed and nothing is rounded.
   */
  fun restore(checkpoint: SessionCheckpoint): SessionCheckpoint = checkpoint
}
