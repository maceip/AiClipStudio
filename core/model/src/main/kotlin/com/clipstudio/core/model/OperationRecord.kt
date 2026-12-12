package com.clipstudio.core.model

import kotlinx.serialization.Serializable

/**
 * The six visible phases of the one operation pattern.
 *
 * Every slow action in the app moves through these phases and is presented by the single shared
 * operation presenter in the design system. No feature implements its own loading gesture.
 */
@Serializable
enum class OperationPhase {
  /** Material pressed feedback, immediate. Repeat submission is blocked from here on. */
  PRESS,

  /** The work has started. After 200 ms the thin chartreuse line appears. */
  PENDING,

  /** The choice and resumable work are durable, so the person may leave. */
  CHECKPOINT,

  /** The stored value was read back and verified. Announced once. */
  READY,

  /** The working value is preserved and only this operation can be retried. */
  FAILED,

  /** Explicit cancellation. Temporary output is discarded, the prior selection is preserved. */
  CANCELED,
}

/** Actions an operation may offer in its current phase. */
@Serializable
enum class OperationAction {
  RETRY,
  CANCEL,
  DISMISS,
  LEAVE,
  UNDO,
  RETURN,
}

/**
 * One durable operation record per request.
 *
 * Screens observe this record; they never invent their own progress or loading state.
 *
 * @param id stable operation ID, also the de-duplication key for repeated submissions.
 * @param targetRevision the project revision this operation writes against; a completion for any
 *   other revision is stale and must be ignored.
 * @param verb readable present-tense verb, for example "Saving voice…".
 * @param measuredFraction a measured fraction in 0f..1f, or null when progress is not reliable.
 *   The presenter never shows a moving line on an unreliable fraction.
 * @param allowedActions the actions the presenter may offer right now.
 * @param recoveryDestination stable route reference the recovery action returns to.
 * @param message the phase sentence, for example "Maya is still active.".
 * @param checkpointDurable true only once the checkpoint and resumable work are durable.
 */
@Serializable
data class OperationRecord(
  val id: String,
  val targetRevision: String,
  val phase: OperationPhase,
  val verb: String,
  val measuredFraction: Float? = null,
  val allowedActions: Set<OperationAction> = emptySet(),
  val recoveryDestination: String? = null,
  val message: String? = null,
  val checkpointDurable: Boolean = false,
  val updatedAtMs: Long = 0L,
) {
  /** True while the operation still owns the initiating control. */
  val isActive: Boolean
    get() = phase == OperationPhase.PRESS ||
      phase == OperationPhase.PENDING ||
      phase == OperationPhase.CHECKPOINT

  val isTerminal: Boolean
    get() = phase == OperationPhase.READY ||
      phase == OperationPhase.FAILED ||
      phase == OperationPhase.CANCELED

  /** Errors stay until they are resolved or dismissed. */
  val keepsErrorUntilDismissed: Boolean
    get() = phase == OperationPhase.FAILED

  /**
   * "You can leave" is only ever shown once the checkpoint and the resumable work are durable.
   */
  val mayLeave: Boolean
    get() = phase == OperationPhase.CHECKPOINT && checkpointDurable

  /**
   * The thin line appears in Pending and Checkpoint. Press has no line: feedback is immediate.
   */
  val showsProgressLine: Boolean
    get() = phase == OperationPhase.PENDING || phase == OperationPhase.CHECKPOINT

  /** Measured progress replaces the moving line only when the fraction is reliable. */
  val hasReliableFraction: Boolean
    get() = measuredFraction != null && measuredFraction in 0f..1f

  fun allows(action: OperationAction): Boolean = action in allowedActions

  companion object {
    /** The first record for a request: press feedback, repeat taps blocked. */
    fun pressed(id: String, targetRevision: String, verb: String, updatedAtMs: Long = 0L) =
      OperationRecord(
        id = id,
        targetRevision = targetRevision,
        phase = OperationPhase.PRESS,
        verb = verb,
        allowedActions = setOf(OperationAction.CANCEL),
        updatedAtMs = updatedAtMs,
      )
  }
}
