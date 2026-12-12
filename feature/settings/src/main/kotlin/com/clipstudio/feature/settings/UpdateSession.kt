package com.clipstudio.feature.settings

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord

/**
 * Entry 085 of the view directory: return after an update.
 *
 * The rules this file owns:
 *
 * * the draft is saved before the installation starts, and the save is durable before the
 *   installer is asked for;
 * * the Android installation permission is resolved back to the request that asked for it, and a
 *   result for another request is ignored;
 * * when the system restarts the app, the saved checkpoint is reopened instead of starting over;
 * * Back never cancels the update: leaving keeps the work.
 */

/** The phases of the update flow. */
enum class UpdatePhase {
  /** Nothing was checked yet. */
  IDLE,

  /** The update channel is being asked. */
  CHECKING,

  /** The installed build is the newest one. */
  UP_TO_DATE,

  /** A newer build exists. */
  AVAILABLE,

  /** The build is being downloaded. */
  DOWNLOADING,

  /** Android has to allow installs for this app first. */
  PERMISSION_REQUIRED,

  /** The build is on the device and can be installed. */
  READY_TO_INSTALL,

  /** The system installer was asked to take over. */
  INSTALL_REQUESTED,

  /** The update failed. */
  FAILED,
}

/**
 * The checkpoint of the work in progress.
 *
 * It is written before the installation is requested, so a restart can reopen it.
 */
data class DraftCheckpoint(
  val projectId: String?,
  val revisionId: String?,
  val savedAtMs: Long,
)

/**
 * The update state machine.
 */
data class UpdateSession(
  val phase: UpdatePhase = UpdatePhase.IDLE,
  val installedVersion: String = "",
  val releaseVersion: String? = null,
  val downloadProgress: Float? = null,
  /** The saved draft. It exists before the installer is asked for. */
  val checkpoint: DraftCheckpoint? = null,
  /** The request the installation permission belongs to. */
  val permissionRequestId: String? = null,
  /** What Android answered for that request. */
  val permissionGranted: Boolean? = null,
  /** True when this session was reopened after the system restarted the app. */
  val resumedAfterRestart: Boolean = false,
  val operation: OperationRecord? = null,
  val message: String? = null,
) {
  /** True when the draft is saved. */
  val draftSaved: Boolean get() = checkpoint != null

  /** True when the draft is saved and durable. Only then may the installer be asked for. */
  val draftDurable: Boolean get() = checkpoint != null

  /** The update channel is being used. */
  val isBusy: Boolean get() = phase == UpdatePhase.CHECKING || phase == UpdatePhase.DOWNLOADING

  /** The sentence the screen shows about the state of the update. */
  val statusLine: String
    get() = when (phase) {
      UpdatePhase.IDLE -> "Installed build " + installedVersion
      UpdatePhase.CHECKING -> "Checking for a newer build…"
      UpdatePhase.UP_TO_DATE -> "Installed build " + installedVersion + " is the newest one."
      UpdatePhase.AVAILABLE -> "Build " + (releaseVersion ?: "") + " is available."
      UpdatePhase.DOWNLOADING -> "Downloading build " + (releaseVersion ?: "") + "…"
      UpdatePhase.PERMISSION_REQUIRED -> "Android has to allow installs for this app first."
      UpdatePhase.READY_TO_INSTALL -> "Build " + (releaseVersion ?: "") + " is ready to install."
      UpdatePhase.INSTALL_REQUESTED -> "The system installer is taking over."
      UpdatePhase.FAILED -> message ?: "The update did not finish."
    }

  /** The check starts. */
  fun checkStarted(): UpdateSession = copy(
    phase = UpdatePhase.CHECKING,
    operation = OperationRecord(
      id = "update-check",
      targetRevision = installedVersion,
      phase = OperationPhase.PENDING,
      verb = "Checking for a newer build…",
      allowedActions = emptySet(),
      recoveryDestination = "Settings",
    ),
    message = null,
  )

  /** The channel answered: there is nothing newer. */
  fun upToDate(): UpdateSession = copy(
    phase = UpdatePhase.UP_TO_DATE,
    operation = null,
    message = null,
  )

  /** The channel answered: a newer build exists. */
  fun updateAvailable(version: String): UpdateSession = copy(
    phase = UpdatePhase.AVAILABLE,
    releaseVersion = version,
    operation = null,
    message = null,
  )

  /** The download starts. */
  fun downloadStarted(): UpdateSession = copy(
    phase = UpdatePhase.DOWNLOADING,
    downloadProgress = null,
    operation = OperationRecord(
      id = "update-download",
      targetRevision = releaseVersion ?: installedVersion,
      phase = OperationPhase.PENDING,
      verb = "Downloading the update…",
      allowedActions = emptySet(),
      recoveryDestination = "Settings",
    ),
    message = null,
  )

  /** The download reports progress. The fraction is only used when it is reliable. */
  fun downloadProgress(fraction: Float): UpdateSession = copy(
    phase = UpdatePhase.DOWNLOADING,
    downloadProgress = fraction.coerceIn(0f, 1f),
    operation = operation?.copy(
      phase = OperationPhase.PENDING,
      measuredFraction = fraction.coerceIn(0f, 1f),
    ),
  )

  /**
   * Saves the draft.
   *
   * The save is what makes the update safe to leave: the checkpoint is durable before the
   * installer is asked for.
   */
  fun saveDraft(projectId: String?, revisionId: String?, savedAtMs: Long): UpdateSession = copy(
    checkpoint = DraftCheckpoint(projectId = projectId, revisionId = revisionId, savedAtMs = savedAtMs),
    operation = OperationRecord(
      id = "update-draft",
      targetRevision = revisionId ?: projectId ?: "draft",
      phase = OperationPhase.CHECKPOINT,
      verb = "Saving your draft…",
      allowedActions = setOf(OperationAction.LEAVE),
      checkpointDurable = true,
      recoveryDestination = "Settings",
    ),
    message = "Your draft is saved.",
  )

  /**
   * Asks Android for the installation permission.
   *
   * The draft is saved first. A flow that starts without a saved draft saves it here, so the
   * installation never runs ahead of the save.
   */
  fun requestInstallPermission(
    projectId: String? = null,
    revisionId: String? = null,
    savedAtMs: Long = 0L,
  ): UpdateSession {
    val saved = if (checkpoint != null) this else saveDraft(projectId, revisionId, savedAtMs)
    return saved.copy(
      phase = UpdatePhase.PERMISSION_REQUIRED,
      permissionRequestId = PERMISSION_REQUEST_ID,
      permissionGranted = null,
      message = "Your draft is saved before installation.",
    )
  }

  /**
   * Android answered the permission request.
   *
   * The answer is resolved back to the request that asked for it: an answer for another request
   * is ignored, and the install is only offered when this request was granted.
   */
  fun permissionResolved(requestId: String, granted: Boolean): UpdateSession {
    if (requestId != permissionRequestId) {
      return copy(message = "That permission answer belongs to another request and was ignored.")
    }
    return if (granted) {
      copy(
        phase = UpdatePhase.READY_TO_INSTALL,
        permissionGranted = true,
        operation = null,
        message = "Android allows the installation. The update is ready.",
      )
    } else {
      copy(
        phase = UpdatePhase.FAILED,
        permissionGranted = false,
        operation = OperationRecord(
          id = "update-permission",
          targetRevision = releaseVersion ?: installedVersion,
          phase = OperationPhase.FAILED,
          verb = "Asking Android for install permission…",
          message = "Android did not allow the installation. Your draft is still saved.",
          allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
          recoveryDestination = "Settings",
        ),
        message = "Android did not allow the installation. Your draft is still saved.",
      )
    }
  }

  /** The system installer was asked to take over. The app does not claim the install finished. */
  fun installRequested(): UpdateSession = copy(
    phase = UpdatePhase.INSTALL_REQUESTED,
    operation = null,
    message = "The system installer is taking over. Your draft is saved.",
  )

  /**
   * The system restarted the app.
   *
   * The saved checkpoint is reopened, so the person continues where they left off instead of
   * losing the draft.
   */
  fun restartDetected(): UpdateSession = copy(
    resumedAfterRestart = true,
    phase = if (checkpoint != null) UpdatePhase.READY_TO_INSTALL else UpdatePhase.IDLE,
    message = if (checkpoint != null) {
      "Your draft is saved. Continue where you left off."
    } else {
      null
    },
  )

  /**
   * The download is run again.
   *
   * The saved draft stays, so the retry never loses work.
   */
  fun retryDownload(): UpdateSession = copy(
    phase = UpdatePhase.DOWNLOADING,
    downloadProgress = null,
    operation = OperationRecord(
      id = "update-download",
      targetRevision = releaseVersion ?: installedVersion,
      phase = OperationPhase.PENDING,
      verb = "Downloading the update…",
      allowedActions = emptySet(),
      recoveryDestination = "Settings",
    ),
    message = null,
  )

  /** The update failed. The draft stays saved. */
  fun failed(reason: String): UpdateSession = copy(
    phase = UpdatePhase.FAILED,
    operation = OperationRecord(
      id = "update-download",
      targetRevision = releaseVersion ?: installedVersion,
      phase = OperationPhase.FAILED,
      verb = "Downloading the update…",
      message = reason,
      allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
      recoveryDestination = "Settings",
    ),
    message = reason,
  )

  /**
   * The person leaves.
   *
   * Back never cancels the update: the phase, the progress and the saved draft all stay.
   */
  fun leave(): UpdateSession = this

  /** The operation is dismissed. The values stay. */
  fun dismissOperation(): UpdateSession = copy(operation = null, message = null)

  companion object {
    /** The request the installation permission belongs to. */
    const val PERMISSION_REQUEST_ID = "update-install-permission"
  }
}

/**
 * The update state the Settings row shows.
 *
 * It is a plain summary of the channel, so the row can present the update without knowing how
 * the channel works.
 */
data class UpdateSummary(
  val phase: UpdatePhase = UpdatePhase.IDLE,
  val headline: String = "",
  val actionLabel: String = "Check for updates",
  val errorMessage: String? = null,
  val progress: Float? = null,
  val operation: OperationRecord? = null,
)
