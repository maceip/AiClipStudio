package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord

/**
 * The recovery rules of the editor: entry 089 (recover from a denial), entry 090 (keep the saved
 * face) and entry 091 (reconnect the source).
 *
 * Everything in this file is pure and framework free. It holds the rules and nothing else:
 *
 * * no camera is opened here,
 * * no recorder is started here,
 * * no file is copied here,
 * * no model is activated here.
 *
 * The platform work happens in the screens and in the hosts; the screens only translate these
 * sessions into intents. That boundary is deliberate: the states in this file are reviewable on
 * their own, and the real capture, import and activation paths are still to be wired.
 */

// ---- 089: recover from a denial ------------------------------------------------------------------

/** What Android currently says about the permission the work needs. */
enum class PermissionOutcome {
  /** Nobody asked yet. */
  NOT_REQUESTED,

  /** The permission is granted. The work still waits for a new tap. */
  GRANTED,

  /** The person said no, and may still be asked again. */
  DENIED,

  /** The person said no for good. Only Android settings can change this now. */
  PERMANENTLY_DENIED,
}

/**
 * Which kind of media a denied permission was protecting.
 *
 * The kind decides what the file route offers: a WAV for the voice, the Photo Picker for the
 * avatar and a video picker for B-roll.
 */
enum class RecoveryMediaKind(
  /** The permission that protects this media, for example "Microphone". */
  val subject: String,
  /** What the media is called in the clip, for example "Voice take". */
  val assetLabel: String,
  /** The direct action that opens the file route. */
  val pickerLabel: String,
  /** The mime type the file route accepts. */
  val mimeType: String,
) {
  VOICE_WAV("Microphone", "Voice take", "Choose a WAV file", "audio/wav"),
  AVATAR_PHOTO("Camera", "Portrait", "Choose a photo", "image/*"),
  BROLL_VIDEO("Camera", "B-roll clip", "Choose a video", "video/*"),
}

/**
 * The state of a permission that did not work out.
 *
 * The rules this holds:
 *
 * * the permission is rechecked when the screen comes back, and the recorder is restored idle;
 * * nothing ever starts on its own: only a new tap may start the work;
 * * a denial, a permanent denial, a cancellation and unusable media all keep the asset that was
 *   usable before;
 * * a file may always be chosen instead, and that file comes back to the control that asked.
 */
data class PermissionRecoverySession(
  /** Which media this recovery protects. */
  val kind: RecoveryMediaKind = RecoveryMediaKind.VOICE_WAV,
  /** The last thing Android said about the permission. */
  val outcome: PermissionOutcome = PermissionOutcome.NOT_REQUESTED,
  /** True once the permission was actually asked for. */
  val requested: Boolean = false,
  /** True when the system may still ask the person. */
  val canAskAgain: Boolean = true,
  /** True once the screen came back and the permission was checked again. */
  val recheckedOnResume: Boolean = false,
  /** The recorder or the camera is idle. Nothing starts on its own. */
  val idle: Boolean = true,
  /** True once the person tapped the control again. Only then may the work start. */
  val armedByNewTap: Boolean = false,
  /** The asset that was usable before this recovery started. No failure path ever drops it. */
  val priorAssetPath: String? = null,
  /** The name of that asset, when it has one. */
  val priorAssetLabel: String? = null,
  /** The import that is running, when the person chose a file instead of granting access. */
  val fileImport: ImportRecoverySession? = null,
) {

  /** True when the screen has to say something about the permission. */
  val needsRecovery: Boolean
    get() = requested &&
      (outcome == PermissionOutcome.DENIED || outcome == PermissionOutcome.PERMANENTLY_DENIED)

  /**
   * True when the recovery surface belongs on screen.
   *
   * It shows while the denial is unresolved, and once more after the permission was rechecked on
   * return, so it is visible that nothing started on its own.
   */
  val visible: Boolean
    get() = needsRecovery || recheckedOnResume

  /** Only a permanent denial can be changed in Android settings. */
  val canOpenSystemSettings: Boolean
    get() = outcome == PermissionOutcome.PERMANENTLY_DENIED

  /** A file may always be chosen instead of granting access. */
  val canChooseFile: Boolean
    get() = true

  /** The asset that was usable before is still the one in place. */
  val priorAssetPreserved: Boolean
    get() = priorAssetPath != null && fileImport?.appliedAssetPath == null

  /** The person asked for the permission. */
  fun requestPermission(): PermissionRecoverySession = copy(
    requested = true,
    outcome = PermissionOutcome.NOT_REQUESTED,
    recheckedOnResume = false,
    idle = true,
    armedByNewTap = false,
  )

  /**
   * Android answered the permission request.
   *
   * A granted permission still leaves the recorder idle: the work starts on a new tap only.
   */
  fun onPermissionResult(granted: Boolean, canAskAgain: Boolean): PermissionRecoverySession = copy(
    requested = true,
    outcome = when {
      granted -> PermissionOutcome.GRANTED
      !canAskAgain -> PermissionOutcome.PERMANENTLY_DENIED
      else -> PermissionOutcome.DENIED
    },
    canAskAgain = granted || canAskAgain,
    recheckedOnResume = false,
    idle = true,
    armedByNewTap = false,
  )

  /**
   * The screen came back and the permission was checked again.
   *
   * The recorder is restored idle and nothing is armed, so the work can only start after a new
   * tap. The prior asset is untouched whatever the answer is.
   */
  fun recheckOnResume(
    granted: Boolean,
    canAskAgain: Boolean = this.canAskAgain,
  ): PermissionRecoverySession {
    // Only a denial is worth rechecking: a permission that was never asked for has no answer to
    // recheck, and the screen must not claim there was one.
    val wasDenied = outcome == PermissionOutcome.DENIED ||
      outcome == PermissionOutcome.PERMANENTLY_DENIED
    return copy(
      outcome = when {
        granted -> PermissionOutcome.GRANTED
        !canAskAgain -> PermissionOutcome.PERMANENTLY_DENIED
        else -> PermissionOutcome.DENIED
      },
      canAskAgain = granted || canAskAgain,
      recheckedOnResume = wasDenied,
      idle = true,
      armedByNewTap = false,
    )
  }

  /** The person tapped the control again. Only now may the work start. */
  fun tapToResume(): PermissionRecoverySession = copy(armedByNewTap = true)

  /**
   * The work starts.
   *
   * Without a new tap this does nothing at all: a recorder never starts by itself.
   */
  fun startOnNewTap(): PermissionRecoverySession =
    if (!armedByNewTap) this else copy(idle = false, armedByNewTap = false)

  /** The work stops. The prior asset stays exactly where it was. */
  fun stop(): PermissionRecoverySession = copy(idle = true, armedByNewTap = false)

  /** Cancels the recovery. The prior asset stays exactly where it was. */
  fun cancel(): PermissionRecoverySession = copy(
    requested = false,
    outcome = PermissionOutcome.NOT_REQUESTED,
    recheckedOnResume = false,
    idle = true,
    armedByNewTap = false,
    fileImport = null,
  )

  /** The person chose a file instead of granting access. */
  fun startImport(requestedBy: String): PermissionRecoverySession = copy(
    fileImport = ImportRecoverySession.started(
      kind = kind,
      requestedBy = requestedBy,
      previousAssetPath = priorAssetPath,
    ),
  )

  /** The person picked a file in the picker. */
  fun importSelected(): PermissionRecoverySession = copy(fileImport = fileImport?.selected())

  /** The file is in the app's own storage. */
  fun importCopied(localPath: String): PermissionRecoverySession =
    copy(fileImport = fileImport?.copied(localPath))

  /** The copy was read back and is usable. */
  fun importVerified(): PermissionRecoverySession = copy(fileImport = fileImport?.verified())

  /** The asset is back at the control that asked for it. */
  fun importApplied(localPath: String? = null): PermissionRecoverySession =
    copy(fileImport = fileImport?.applied(localPath))

  /** The person cancelled the picker. The prior asset is untouched. */
  fun importCancelled(): PermissionRecoverySession = copy(fileImport = fileImport?.cancel())

  /** The file could not be used. The prior asset is untouched. */
  fun importFailed(reason: String): PermissionRecoverySession =
    copy(fileImport = fileImport?.fail(reason))
}

/**
 * The four stages an import moves through, plus the two ways it can end.
 *
 * The stages are deliberately distinct: a file that was copied is not a file that was verified,
 * a file that was verified is not a file that was selected, and only a file that was applied is
 * back at the control that asked for it.
 */
enum class ImportStage {
  /** The picker is open. */
  SELECTING,

  /** The person chose a file. */
  SELECTED,

  /** The file is in the app's own storage. */
  COPIED,

  /** The copy was read back and is usable. */
  VERIFIED,

  /** The asset is back at the control that asked for it. */
  APPLIED,

  /** The person cancelled. The previous asset is untouched. */
  CANCELLED,

  /** The file could not be used. The previous asset is untouched. */
  FAILED,
}

/**
 * One import of a media file.
 *
 * The rules this holds:
 *
 * * the asset always goes back to the control that asked for it;
 * * copied, verified, selected and applied are four different facts;
 * * a cancellation and unusable media both keep the previous asset in place.
 */
data class ImportRecoverySession(
  /** The request ID of this import. It is also the de-duplication key. */
  val requestId: String,
  /** Which kind of media is being imported. */
  val kind: RecoveryMediaKind,
  /** The control that asked for the asset, for example "Beat 2 voiceover". */
  val requestedBy: String,
  /** Where the import is. */
  val stage: ImportStage = ImportStage.SELECTING,
  /** The asset that was usable before the import started. */
  val previousAssetPath: String? = null,
  /** The path of the copy inside the app's own storage, once it was copied. */
  val localCopyPath: String? = null,
  /** The asset that is in place. Only set once the import was applied. */
  val appliedAssetPath: String? = null,
  /** Why the import failed, when it failed. */
  val failureReason: String? = null,
) {

  /** The import goes back to the control that asked for it. */
  val returnsToRequestingControl: Boolean
    get() = stage == ImportStage.APPLIED

  /** Until the import is applied, the previous asset is still the usable one. */
  val previousAssetPreserved: Boolean
    get() = appliedAssetPath == null

  /** True once the import will not move any further. */
  val isFinished: Boolean
    get() = stage == ImportStage.APPLIED ||
      stage == ImportStage.CANCELLED ||
      stage == ImportStage.FAILED

  /** True when the file could not be used. */
  val failed: Boolean
    get() = stage == ImportStage.FAILED

  /** The person chose a file in the picker. */
  fun selected(): ImportRecoverySession = copy(stage = ImportStage.SELECTED)

  /** The file is in the app's own storage. */
  fun copied(localPath: String): ImportRecoverySession = copy(
    stage = ImportStage.COPIED,
    localCopyPath = localPath,
  )

  /** The copy was read back and is usable. */
  fun verified(): ImportRecoverySession = copy(stage = ImportStage.VERIFIED)

  /** The asset is back at the control that asked for it. */
  fun applied(localPath: String? = null): ImportRecoverySession = copy(
    stage = ImportStage.APPLIED,
    appliedAssetPath = localPath ?: localCopyPath,
  )

  /** The person cancelled the picker. The previous asset is untouched. */
  fun cancel(): ImportRecoverySession = copy(
    stage = ImportStage.CANCELLED,
    appliedAssetPath = null,
  )

  /** The file could not be used. The previous asset is untouched. */
  fun fail(reason: String): ImportRecoverySession = copy(
    stage = ImportStage.FAILED,
    failureReason = reason,
    appliedAssetPath = null,
  )

  companion object {
    /** Starts an import for [requestedBy]. */
    fun started(
      kind: RecoveryMediaKind,
      requestedBy: String,
      previousAssetPath: String? = null,
      requestId: String = "import-${kind.name.lowercase()}-$requestedBy",
    ): ImportRecoverySession = ImportRecoverySession(
      requestId = requestId,
      kind = kind,
      requestedBy = requestedBy,
      previousAssetPath = previousAssetPath,
    )
  }
}

/**
 * The one operation record of an import.
 *
 * A slow action has exactly one presenter, and the error stays until it is resolved or dismissed.
 */
fun ImportRecoverySession.operation(): OperationRecord? = when (stage) {
  ImportStage.SELECTING, ImportStage.SELECTED, ImportStage.COPIED, ImportStage.VERIFIED -> OperationRecord(
    id = requestId,
    targetRevision = requestedBy,
    phase = OperationPhase.PENDING,
    verb = "Importing…",
    allowedActions = setOf(OperationAction.CANCEL),
  )
  ImportStage.APPLIED -> OperationRecord(
    id = requestId,
    targetRevision = requestedBy,
    phase = OperationPhase.READY,
    verb = "Importing…",
    message = "The ${requestedBy.lowercase()} is back in place.",
  )
  ImportStage.CANCELLED -> OperationRecord(
    id = requestId,
    targetRevision = requestedBy,
    phase = OperationPhase.CANCELED,
    verb = "Importing…",
    message = "Import canceled. The original is kept.",
  )
  ImportStage.FAILED -> OperationRecord(
    id = requestId,
    targetRevision = requestedBy,
    phase = OperationPhase.FAILED,
    verb = "Importing…",
    message = failureReason ?: "The file could not be used. The original is kept.",
    allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
  )
}

// ---- 090: keep the saved face --------------------------------------------------------------------

/** Why a portrait could not be enrolled. */
enum class FaceFailureReason(
  /** The sentence that names the reason. */
  val sentence: String,
) {
  NO_FACE_FOUND("No clear face was found."),
  MORE_THAN_ONE_FACE("More than one face was found."),
  FACE_TOO_SMALL("The face was too small to enroll."),
  TOO_BLURRED("The portrait was too blurred to enroll."),
}

/** Where the person goes back to after a face could not be enrolled. */
enum class FaceReturnTarget {
  /** The clip the setup was started from. */
  CLIP,

  /** The clones screen, where the saved portrait lives. */
  CLONES,
}

/**
 * The state of a portrait that could not be enrolled.
 *
 * The rules this holds:
 *
 * * the reason is named;
 * * the previous enrollment stays usable and is never cleared by a failure;
 * * the person returns to the same clip when the setup was requested in context.
 */
data class FaceRecoverySession(
  /** Why the enrollment failed. Null while nothing failed. */
  val reason: FaceFailureReason? = null,
  /** The portrait that is still usable. A failed enrollment never clears it. */
  val previousPortraitPath: String? = null,
  /** The name of that portrait, when it has one. */
  val previousPortraitLabel: String? = null,
  /** True when the enrollment was started from inside a clip. */
  val requestedInClipContext: Boolean = false,
  /** The clip the setup was started from. */
  val clipId: String? = null,
  /** A new portrait is being captured. */
  val capturing: Boolean = false,
) {

  /** The previous enrollment stays usable. */
  val previousEnrollmentUsable: Boolean
    get() = previousPortraitPath != null

  /** The recovery belongs on screen while a reason is named. */
  val visible: Boolean
    get() = reason != null

  /** Where the person goes back to. */
  val returnTarget: FaceReturnTarget
    get() = if (requestedInClipContext && clipId != null) FaceReturnTarget.CLIP else FaceReturnTarget.CLONES

  /** The person tries another portrait. The reason stays visible until it is resolved. */
  fun pickAnother(): FaceRecoverySession = copy(capturing = true)

  /** The person stopped the new capture. */
  fun cancelCapture(): FaceRecoverySession = copy(capturing = false)
}

// ---- 091: reconnect the source ------------------------------------------------------------------

/** The trim of the source video inside a clip. */
data class SourceTrim(
  /** The first millisecond of the source that the clip uses. */
  val startMs: Long,
  /** The last millisecond of the source that the clip uses. */
  val endMs: Long,
) {
  /** How long the trim is. */
  val durationMs: Long
    get() = (endMs - startMs).coerceAtLeast(0L)
}

/** Where the reconnecting of a missing source stands. */
enum class MissingSourceStage {
  /** The source is gone and the missing-media state is visible. */
  MISSING,

  /** A replacement is being chosen. */
  PICKING_REPLACEMENT,

  /** The replacement is being previewed. The timing has not changed yet. */
  PREVIEWING_REPLACEMENT,

  /** The clip has a source again. */
  REPAIRED,

  /** The source was removed on purpose. */
  REMOVED,
}

/**
 * The state of a source video that went missing.
 *
 * The rules this holds:
 *
 * * the missing-media state stays visible until the clip is repaired or the source is removed on
 *   purpose;
 * * the source trim is restored when the replacement can carry it;
 * * a replacement that cannot carry the trim is previewed before any timing changes.
 */
data class MissingSourceSession(
  /** Where the reconnecting stands. */
  val stage: MissingSourceStage = MissingSourceStage.MISSING,
  /** The URI that is gone. */
  val missingUri: String? = null,
  /** The trim the original source carried. */
  val sourceTrim: SourceTrim? = null,
  /** The replacement that is being previewed. */
  val replacementUri: String? = null,
  /** How long the replacement is, when that is known. */
  val replacementDurationMs: Long? = null,
  /** True when the replacement can carry the original trim. */
  val replacementCompatible: Boolean = false,
  /** The trim the clip will use once the replacement is accepted. */
  val restoredTrim: SourceTrim? = null,
  /** Why the replacement could not be used. */
  val failureReason: String? = null,
) {

  /**
   * The missing-media state stays visible until the clip is repaired or the source is removed on
   * purpose.
   */
  val missingMediaVisible: Boolean
    get() = !missingUri.isNullOrBlank() && when (stage) {
      MissingSourceStage.MISSING,
      MissingSourceStage.PICKING_REPLACEMENT,
      MissingSourceStage.PREVIEWING_REPLACEMENT -> true
      else -> false
    }

  /** The original trim was restored because the replacement fits it. */
  val trimRestored: Boolean
    get() = stage == MissingSourceStage.REPAIRED &&
      sourceTrim != null &&
      restoredTrim == sourceTrim

  /** The timing changed because the replacement could not carry the original trim. */
  val timingChanged: Boolean
    get() = stage == MissingSourceStage.REPAIRED &&
      restoredTrim != null &&
      restoredTrim != sourceTrim

  /** The replacement has to be previewed before the timing changes. */
  val awaitsPreviewAcceptance: Boolean
    get() = stage == MissingSourceStage.PREVIEWING_REPLACEMENT

  /** The person opens the picker to choose a replacement, in place. */
  fun startPicking(): MissingSourceSession = copy(
    stage = MissingSourceStage.PICKING_REPLACEMENT,
    failureReason = null,
  )

  /**
   * The replacement was chosen. It is previewed before anything changes.
   *
   * The trim is not touched here: a compatible replacement restores the original trim when the
   * preview is accepted, and an incompatible one changes the timing only then.
   */
  fun replacementChosen(
    uri: String,
    durationMs: Long? = null,
    compatible: Boolean = false,
  ): MissingSourceSession = copy(
    stage = MissingSourceStage.PREVIEWING_REPLACEMENT,
    replacementUri = uri,
    replacementDurationMs = durationMs,
    replacementCompatible = compatible,
    failureReason = null,
  )

  /**
   * The person accepted the preview. Only now may the timing change.
   *
   * A duration that was never measured is never invented: when the length of the replacement is
   * unknown, the original trim stays.
   */
  fun acceptPreview(): MissingSourceSession {
    if (stage != MissingSourceStage.PREVIEWING_REPLACEMENT) return this
    val nextTrim = when {
      replacementCompatible -> sourceTrim
      replacementDurationMs != null -> SourceTrim(0L, replacementDurationMs)
      else -> sourceTrim
    }
    return copy(stage = MissingSourceStage.REPAIRED, restoredTrim = nextTrim)
  }

  /** The person keeps editing. The missing-media state stays visible. */
  fun keepEditing(): MissingSourceSession = copy(
    stage = MissingSourceStage.MISSING,
    replacementUri = null,
    restoredTrim = null,
  )

  /** The person removes the source on purpose. The missing-media state ends. */
  fun removeSource(): MissingSourceSession = copy(
    stage = MissingSourceStage.REMOVED,
    replacementUri = null,
    restoredTrim = null,
  )

  /** The replacement could not be used. The missing-media state stays visible. */
  fun fail(reason: String): MissingSourceSession = copy(
    stage = MissingSourceStage.MISSING,
    failureReason = reason,
  )
}
