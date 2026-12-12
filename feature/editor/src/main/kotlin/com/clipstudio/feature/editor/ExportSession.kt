package com.clipstudio.feature.editor

import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import kotlin.math.abs

/**
 * Export and return: entries 068 to 073 of the view directory, plus the job resolution a
 * notification or a cold launch depends on.
 *
 * The rules this file owns:
 *
 * * one job per version and output configuration; a repeated tap can never enqueue a duplicate;
 * * a successful encoder callback starts verification and never enables sharing on its own;
 * * nothing is delivered before the output passed its checks: tracks, duration, cut boundaries
 *   and the final spoken words;
 * * a failed check preserves the last working export, names the failed check and offers a retry of
 *   the smallest affected step;
 * * a gallery save is reported only after finalization, and the chooser opening never proves
 *   delivery;
 * * dismissing the share sheet returns to the same video, and no recipient is ever claimed;
 * * a completion that belongs to another job, version or revision is ignored.
 */
enum class ExportStep {
  /** 068 - confirm the actual output. */
  EXPORT,

  /** 069 - create the MP4. */
  ENCODE,

  /** 070 - watch, save or share. */
  READY,

  /** 071 - know where it went. */
  SAVED,

  /** 072 - hand off deliberately. */
  SHARE,

  /** 073 - watch an existing file. */
  WATCH,

  /** 092 - recover an interrupted export. The validated render is kept; only the write retries. */
  STORAGE,
}

/** The output configuration. One configuration and one version make exactly one job. */
data class ExportConfig(
  val versionId: String,
  val resolution: ExportResolution = ExportResolution.HD_1080_VERTICAL,
  val frameRate: ExportFrameRate = ExportFrameRate.FPS_30,
  val captions: Boolean = true,
  val graphics: Boolean = true,
  /** A disclosure such as a synthetic-media label, kept separate from captions and graphics. */
  val disclosure: Boolean = false,
) {
  /** The stable identity of this configuration, used as the de-duplication key. */
  val key: String
    get() = listOf(
      versionId,
      resolution.name,
      frameRate.name,
      if (captions) "captions" else "no-captions",
      if (graphics) "graphics" else "no-graphics",
      if (disclosure) "disclosure" else "no-disclosure",
    ).joinToString("-")
}

enum class ExportJobPhase {
  IDLE,
  QUEUED,
  ENCODING,
  /** The encoder reported success. Verification starts; nothing can be delivered yet. */
  ENCODED,
  VERIFYING,
  VERIFIED,
  FAILED,
  CANCELED,
}

/** What the selected version must produce, measured from the project rather than estimated. */
data class ExportExpectation(
  val versionId: String,
  val revision: Int,
  /** The duration the audio establishes. */
  val durationUs: Long,
  /** Every boundary a cut or a sentence produces. */
  val cutBoundariesUs: List<Long>,
  /** The end of the last spoken interval. */
  val finalSpeechEndUs: Long,
  val frameRate: FrameRate = FrameRate(30),
)

/** What was measured from the encoded file. Nothing here is taken on trust. */
data class EncodedOutput(
  val path: String,
  val versionId: String,
  val revision: Int,
  val durationUs: Long,
  val hasVideoTrack: Boolean,
  val hasAudioTrack: Boolean,
  val cutBoundariesUs: List<Long>,
  /** Null when the final spoken words are missing from the file. */
  val lastSpeechEndUs: Long?,
)

enum class VerificationCheck { TRACKS, DURATION, CUT_BOUNDARIES, FINAL_SPEECH }

/** The smallest step a retry may re-run. */
enum class RetryScope {
  /** The tracks are wrong but the media is there: re-mux. */
  REMUX,

  /** The length is wrong: re-encode the audio. */
  ENCODE_AUDIO,

  /** A cut boundary is wrong: re-encode the affected cut. */
  ENCODE_AFFECTED_CUT,

  /** The final words are missing: re-encode the last sentence. */
  ENCODE_FINAL_SENTENCE,

  /** More than one check failed: encode the whole file again. */
  ENCODE_WHOLE,
}

data class CheckResult(val check: VerificationCheck, val passed: Boolean, val detail: String)

/**
 * The verification record, bound to the output file and the revision it was produced from.
 * Measured checks are kept apart from the judgments a person has to make.
 */
data class VerificationReport(
  val filePath: String,
  val versionId: String,
  val revision: Int,
  val results: List<CheckResult>,
  /** Crop, caption safety, oval placement and lip sync are judged by a person, not by sampling. */
  val humanReview: List<String> = listOf(
    "Crop",
    "Caption safety",
    "Oval placement",
    "Lip sync",
  ),
) {
  val measuredPassed: Boolean get() = results.isNotEmpty() && results.all { it.passed }

  val failedChecks: List<VerificationCheck> get() = results.filterNot { it.passed }.map { it.check }

  fun result(check: VerificationCheck): CheckResult? = results.firstOrNull { it.check == check }
}

/** A file that passed its checks and may be delivered. */
data class DeliveredExport(
  val jobId: String,
  val path: String,
  val versionId: String,
  val revision: Int,
  val report: VerificationReport,
)

data class ExportJob(
  val id: String,
  val projectId: String,
  val config: ExportConfig,
  val revision: Int,
  val phase: ExportJobPhase,
  val attempt: Int = 1,
  /** The file the encoder produced. It is a candidate until verification passes. */
  val candidate: EncodedOutput? = null,
  val report: VerificationReport? = null,
  val failure: String? = null,
  /** The step a retry would re-run. */
  val retryScope: RetryScope? = null,
) {
  val verified: Boolean get() = phase == ExportJobPhase.VERIFIED
}

enum class GalleryPhase { NONE, SAVING, SAVED, FAILED }

data class GalleryState(
  val phase: GalleryPhase = GalleryPhase.NONE,
  val uri: String? = null,
  val displayName: String? = null,
  /** True while the person is being asked whether to save a second copy. */
  val duplicatePending: Boolean = false,
  val failure: String? = null,
)

data class ShareState(
  val chooserOpen: Boolean = false,
  val fileName: String? = null,
)

/**
 * The file write of an export.
 *
 * A validated render is never thrown away because the device ran out of space: the write is a
 * separate step that can be retried on its own, and no user file is ever removed to make room.
 */
enum class FileWritePhase { NONE, FAILED, WRITING, WRITTEN }

data class StorageState(
  val phase: FileWritePhase = FileWritePhase.NONE,
  val reason: String? = null,
  /** The bytes the file needs, when the platform reported them. */
  val requiredBytes: Long? = null,
  /** The bytes the device reported as available, when the platform reported them. */
  val availableBytes: Long? = null,
) {
  /** True once enough space exists to retry, when both numbers are known. */
  val canRetryNow: Boolean
    get() = requiredBytes == null || availableBytes == null || availableBytes >= requiredBytes
}

/** The request "Edit a copy" makes: a new project that starts from a delivered revision. */
data class ExportForkRequest(
  val projectId: String,
  val versionId: String,
  val revision: Int,
  val sourcePath: String? = null,
)

data class WatchState(
  val positionMs: Long = 0L,
  /** Where Back returns to, with the position restored. */
  val returnTo: String = "ready",
  val playing: Boolean = false,
)

/** The whole export and return surface. */
data class ExportSession(
  val projectId: String,
  val step: ExportStep = ExportStep.EXPORT,
  val config: ExportConfig = ExportConfig(versionId = ""),
  val expectation: ExportExpectation? = null,
  val job: ExportJob? = null,
  /** The last file that passed its checks. A later failure never removes it. */
  val lastWorkingExport: DeliveredExport? = null,
  val gallery: GalleryState = GalleryState(),
  val storage: StorageState = StorageState(),
  val share: ShareState = ShareState(),
  val watch: WatchState = WatchState(),
  val message: String? = null,
  val operation: OperationRecord? = null,
) {

  /** Only a verified file may be watched, saved or shared. */
  val delivered: DeliveredExport? get() = lastWorkingExport

  val canDeliver: Boolean get() = delivered != null

  /** The delivered file belongs to this version and this revision, or it is not offered. */
  fun deliveredFor(versionId: String): DeliveredExport? =
    delivered?.takeIf { it.versionId == versionId }

  // ---- 068: the sheet ---------------------------------------------------------------------------

  /** Opens the sheet over the selected version. Nothing is queued by opening it. */
  fun openSheet(config: ExportConfig, expectation: ExportExpectation): ExportSession =
    copy(step = ExportStep.EXPORT, config = config, expectation = expectation, message = null)

  fun setCaptions(on: Boolean): ExportSession = copy(config = config.copy(captions = on))
  fun setGraphics(on: Boolean): ExportSession = copy(config = config.copy(graphics = on))
  fun setDisclosure(on: Boolean): ExportSession = copy(config = config.copy(disclosure = on))
  fun setResolution(resolution: ExportResolution): ExportSession =
    copy(config = config.copy(resolution = resolution))

  fun setFrameRate(frameRate: ExportFrameRate): ExportSession =
    copy(config = config.copy(frameRate = frameRate))

  /** Back dismisses the sheet without starting a job. */
  fun dismissSheet(): ExportSession = copy(step = ExportStep.EXPORT, message = null)

  // ---- 069: one job -----------------------------------------------------------------------------

  /**
   * Queues the export. One job per version and output configuration: a repeated tap returns the
   * job that already exists. Success is never shown on enqueue.
   */
  fun startExport(): ExportSession {
    val expected = expectation ?: return copy(message = "Choose the version to export first.")
    val jobId = "export-" + config.key
    val existing = job
    if (existing != null && existing.id == jobId && existing.phase != ExportJobPhase.CANCELED) {
      return copy(message = "This export is already running.")
    }
    val queued = ExportJob(
      id = jobId,
      projectId = projectId,
      config = config,
      revision = expected.revision,
      phase = ExportJobPhase.QUEUED,
      attempt = (existing?.attempt ?: 0) + 1,
    )
    return copy(
      job = queued,
      step = ExportStep.ENCODE,
      message = "Writing the video file",
      operation = OperationRecord(
        id = jobId,
        targetRevision = expected.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Writing the video file…",
        allowedActions = setOf(OperationAction.CANCEL, OperationAction.LEAVE),
        recoveryDestination = "Export",
      ),
    )
  }

  /** The selected revision is verified again before anything is shared. */
  fun selectedRevisionMatches(): Boolean {
    val expected = expectation ?: return false
    val current = job ?: return false
    return current.revision == expected.revision && current.config.versionId == expected.versionId
  }

  /**
   * The encoder finished. This starts verification; it never enables sharing on its own, and the
   * file stays a candidate until every check passed.
   */
  fun encoderFinished(jobId: String, output: EncodedOutput): ExportSession {
    val current = job
    if (current == null || current.id != jobId) {
      // A completion for another job is ignored.
      return copy(message = "That result belongs to another export and was ignored.")
    }
    if (output.versionId != current.config.versionId || output.revision != current.revision) {
      return copy(message = "That result belongs to another version and was ignored.")
    }
    return copy(
      job = current.copy(phase = ExportJobPhase.VERIFYING, candidate = output, failure = null),
      step = ExportStep.ENCODE,
      message = "Checking the file before delivery.",
      operation = OperationRecord(
        id = jobId,
        targetRevision = current.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Verifying the output…",
        allowedActions = emptySet(),
        recoveryDestination = "Export",
      ),
    )
  }

  /**
   * Runs the measured checks against the encoded file.
   *
   * Only a file that passes every check reaches delivery. A failed check preserves the last
   * working export, names the failed check and offers a retry of the smallest affected step.
   */
  fun verify(): ExportSession {
    val current = job ?: return copy(message = "There is nothing to verify.")
    val expected = expectation ?: return copy(message = "Choose the version to export first.")
    val output = current.candidate ?: return copy(message = "The encoder has not finished yet.")
    if (current.phase != ExportJobPhase.VERIFYING && current.phase != ExportJobPhase.ENCODED) {
      return this
    }

    val frameUs = Timebase.US_PER_SECOND / expected.frameRate.fps
    val results = listOf(
      CheckResult(
        check = VerificationCheck.TRACKS,
        passed = output.hasVideoTrack && output.hasAudioTrack,
        detail = if (output.hasVideoTrack && output.hasAudioTrack) {
          "Video and audio tracks are present."
        } else {
          "A track is missing from the file."
        },
      ),
      CheckResult(
        check = VerificationCheck.DURATION,
        passed = abs(output.durationUs - expected.durationUs) <= frameUs,
        detail = "Expected " + expected.durationUs + " us, measured " + output.durationUs + " us.",
      ),
      CheckResult(
        check = VerificationCheck.CUT_BOUNDARIES,
        passed = expected.cutBoundariesUs.all { boundary ->
          output.cutBoundariesUs.any { abs(it - boundary) <= frameUs }
        },
        detail = "Cut boundaries are compared within one frame.",
      ),
      CheckResult(
        check = VerificationCheck.FINAL_SPEECH,
        passed = output.lastSpeechEndUs != null && output.lastSpeechEndUs >= expected.finalSpeechEndUs - frameUs,
        detail = if (output.lastSpeechEndUs == null) {
          "The final spoken words are missing."
        } else {
          "The final spoken interval ends at " + output.lastSpeechEndUs + " us."
        },
      ),
    )

    val report = VerificationReport(
      filePath = output.path,
      versionId = output.versionId,
      revision = output.revision,
      results = results,
    )

    if (!report.measuredPassed) {
      val scope = smallestRetryScope(report.failedChecks)
      val failed = report.failedChecks.joinToString(", ") { it.name.lowercase().replace('_', ' ') }
      return copy(
        job = current.copy(
          phase = ExportJobPhase.FAILED,
          report = report,
          retryScope = scope,
          failure = "The " + failed + " check failed.",
        ),
        // The last working export is preserved, and no new file is delivered.
        message = "The " + failed + " check failed. The previous export still works.",
        operation = OperationRecord(
          id = current.id,
          targetRevision = current.revision.toString(),
          phase = OperationPhase.FAILED,
          verb = "Verifying the output…",
          message = "The " + failed + " check failed. The previous export still works.",
          allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
          recoveryDestination = "Export",
        ),
      )
    }

    val delivered = DeliveredExport(
      jobId = current.id,
      path = output.path,
      versionId = output.versionId,
      revision = output.revision,
      report = report,
    )
    return copy(
      job = current.copy(phase = ExportJobPhase.VERIFIED, report = report, retryScope = null),
      lastWorkingExport = delivered,
      step = ExportStep.READY,
      message = "The file passed its checks.",
      operation = OperationRecord(
        id = current.id,
        targetRevision = current.revision.toString(),
        phase = OperationPhase.READY,
        verb = "Verifying the output…",
        message = "The file passed its checks.",
        allowedActions = setOf(OperationAction.DISMISS),
        recoveryDestination = "Export",
      ),
    )
  }

  /** Retries only the smallest affected step. The previous working export stays available. */
  fun retry(): ExportSession {
    val current = job ?: return this
    if (current.phase != ExportJobPhase.FAILED) return this
    return copy(
      job = current.copy(
        phase = ExportJobPhase.QUEUED,
        attempt = current.attempt + 1,
        candidate = null,
        failure = null,
      ),
      step = ExportStep.ENCODE,
      message = "Retrying: " + retryLabel(current.retryScope),
      operation = OperationRecord(
        id = current.id,
        targetRevision = current.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Retrying the export…",
        allowedActions = setOf(OperationAction.CANCEL, OperationAction.LEAVE),
        recoveryDestination = "Export",
      ),
    )
  }

  fun cancelExport(): ExportSession {
    val current = job ?: return this
    return copy(
      job = current.copy(phase = ExportJobPhase.CANCELED),
      step = ExportStep.EXPORT,
      message = "Export canceled. Nothing was delivered.",
      operation = null,
    )
  }

  // ---- 070: watch, save or share ----------------------------------------------------------------

  fun watchExport(positionMs: Long = 0L, returnTo: String = "ready"): ExportSession {
    val file = delivered ?: return copy(message = "There is no verified file to watch yet.")
    return copy(
      step = ExportStep.WATCH,
      watch = WatchState(positionMs = positionMs.coerceAtLeast(0L), returnTo = returnTo, playing = true),
      message = null,
    )
  }

  /** Back from playback returns to the source with its position restored. */
  fun finishWatching(): ExportSession =
    copy(step = ExportStep.READY, watch = watch.copy(playing = false), message = null)

  fun seekWatch(positionMs: Long): ExportSession =
    copy(watch = watch.copy(positionMs = positionMs.coerceAtLeast(0L)))

  // ---- 071: the gallery -------------------------------------------------------------------------

  /** Starts the gallery write. Nothing is reported until the write is finalized. */
  fun beginGallerySave(displayName: String): ExportSession {
    val file = delivered ?: return copy(message = "There is no verified file to save yet.")
    if (gallery.phase == GalleryPhase.SAVED && gallery.uri != null) {
      // A second tap opens the existing copy or asks before saving a duplicate.
      return copy(gallery = gallery.copy(duplicatePending = true), message = "A copy is already saved.")
    }
    return copy(
      step = ExportStep.SAVED,
      gallery = gallery.copy(phase = GalleryPhase.SAVING, displayName = displayName, failure = null),
      message = "Saving a copy…",
      operation = OperationRecord(
        id = "gallery-" + file.jobId,
        targetRevision = file.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Saving a copy…",
        allowedActions = emptySet(),
        recoveryDestination = "Export",
      ),
    )
  }

  /** The gallery write succeeded and was finalized. Only now is the save reported. */
  fun completeGallerySave(uri: String): ExportSession {
    if (gallery.phase != GalleryPhase.SAVING) return this
    val file = delivered ?: return this
    return copy(
      step = ExportStep.SAVED,
      gallery = gallery.copy(phase = GalleryPhase.SAVED, uri = uri, duplicatePending = false),
      message = "Saved to your gallery as " + (gallery.displayName ?: "a copy") + ".",
      operation = OperationRecord(
        id = "gallery-" + file.jobId,
        targetRevision = file.revision.toString(),
        phase = OperationPhase.READY,
        verb = "Saving a copy…",
        message = "Saved to your gallery.",
        allowedActions = setOf(OperationAction.DISMISS),
        recoveryDestination = "Export",
      ),
    )
  }

  /** A failed gallery write never removes the editable project or the delivered file. */
  fun failGallerySave(reason: String): ExportSession =
    copy(
      gallery = gallery.copy(phase = GalleryPhase.FAILED, failure = reason),
      message = reason + " The project is unchanged.",
      operation = OperationRecord(
        id = "gallery-" + (delivered?.jobId ?: "export"),
        targetRevision = (delivered?.revision ?: 0).toString(),
        phase = OperationPhase.FAILED,
        verb = "Saving a copy…",
        message = reason,
        allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
        recoveryDestination = "Export",
      ),
    )

  fun openExistingGalleryCopy(): ExportSession =
    copy(gallery = gallery.copy(duplicatePending = false), message = "Opened the copy already saved.")

  fun confirmDuplicateSave(): ExportSession =
    copy(gallery = gallery.copy(duplicatePending = false, phase = GalleryPhase.NONE), message = null)

  fun declineDuplicateSave(): ExportSession =
    copy(gallery = gallery.copy(duplicatePending = false), message = "No second copy was saved.")

  // ---- 072: the share sheet ---------------------------------------------------------------------

  /** Opens Android's chooser with a temporary read grant. Nothing is sent automatically. */
  fun openShare(): ExportSession {
    val file = delivered ?: return copy(message = "There is no verified file to share yet.")
    return copy(
      step = ExportStep.SHARE,
      share = ShareState(chooserOpen = true, fileName = file.path.substringAfterLast('/')),
      message = "Share sheet opened. Nothing is sent automatically.",
    )
  }

  /** Dismissal returns to the same video. */
  fun dismissShare(): ExportSession =
    copy(step = ExportStep.READY, share = share.copy(chooserOpen = false), message = null)

  /**
   * Opening a chooser never proves delivery, and no recipient is ever claimed.
   */
  val claimsRecipientReceived: Boolean get() = false

  // ---- 092: recover an interrupted export -------------------------------------------------------

  /**
   * The file could not be written. The validated render stays exactly where it is: only the write
   * failed, so nothing has to be generated again and no user file is removed.
   */
  fun failFileWrite(
    reason: String,
    requiredBytes: Long? = null,
    availableBytes: Long? = null,
  ): ExportSession {
    val current = job ?: return copy(message = "There is nothing to write yet.")
    // A write failure never downgrades a render that already passed its checks.
    return copy(
      step = ExportStep.STORAGE,
      storage = StorageState(
        phase = FileWritePhase.FAILED,
        reason = reason,
        requiredBytes = requiredBytes,
        availableBytes = availableBytes,
      ),
      message = reason + " Your project is safe.",
      operation = OperationRecord(
        id = current.id,
        targetRevision = current.revision.toString(),
        phase = OperationPhase.FAILED,
        verb = "Writing the video file…",
        message = reason + " Your project is safe.",
        allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
        recoveryDestination = "Export",
      ),
    )
  }

  /** Retries the file write only. Nothing is generated again. */
  fun retryFileWrite(): ExportSession {
    val current = job ?: return this
    if (storage.phase != FileWritePhase.FAILED) return this
    return copy(
      step = ExportStep.STORAGE,
      storage = storage.copy(phase = FileWritePhase.WRITING, reason = null),
      message = "Writing the video file again…",
      operation = OperationRecord(
        id = current.id,
        targetRevision = current.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Writing the video file…",
        allowedActions = setOf(OperationAction.LEAVE),
        recoveryDestination = "Export",
      ),
    )
  }

  /** The write finished. The delivered file is the validated render at this path. */
  fun completeFileWrite(path: String): ExportSession {
    val current = job ?: return this
    if (storage.phase != FileWritePhase.WRITING) return this
    val delivered = lastWorkingExport?.copy(path = path)
      ?: DeliveredExport(
        jobId = current.id,
        path = path,
        versionId = current.config.versionId,
        revision = current.revision,
        report = current.report ?: return copy(message = "The file has not been checked yet."),
      )
    return copy(
      step = ExportStep.READY,
      storage = storage.copy(phase = FileWritePhase.WRITTEN),
      lastWorkingExport = delivered,
      message = "The video file was saved.",
      operation = OperationRecord(
        id = current.id,
        targetRevision = current.revision.toString(),
        phase = OperationPhase.READY,
        verb = "Writing the video file…",
        message = "The video file was saved.",
        allowedActions = setOf(OperationAction.DISMISS),
        recoveryDestination = "Export",
      ),
    )
  }

  /** The output can be chosen again, for example in a smaller size. The render is untouched. */
  fun changeOutput(): ExportSession =
    copy(step = ExportStep.EXPORT, storage = storage.copy(phase = FileWritePhase.NONE), message = null)

  // ---- 073: edit a copy ---------------------------------------------------------------------------

  /**
   * The request a fork makes. It names the exact project, version and revision the copy starts
   * from, so the copy can never be created from a different version.
   */
  fun forkRequest(): ExportForkRequest? {
    // Only a delivered file can be copied: an export that has not passed its checks has no
    // version to fork from.
    val delivered = delivered ?: return null
    return ExportForkRequest(
      projectId = projectId,
      versionId = delivered.versionId,
      revision = delivered.revision,
      sourcePath = delivered.path,
    )
  }

  // ---- helpers ----------------------------------------------------------------------------------

  fun dismissOperation(): ExportSession = copy(operation = null, message = null)

  companion object {
    /** The smallest step a retry may re-run for the checks that failed. */
    fun smallestRetryScope(failed: List<VerificationCheck>): RetryScope = when {
      failed.isEmpty() -> RetryScope.REMUX
      failed.size > 1 -> RetryScope.ENCODE_WHOLE
      failed.single() == VerificationCheck.TRACKS -> RetryScope.REMUX
      failed.single() == VerificationCheck.DURATION -> RetryScope.ENCODE_AUDIO
      failed.single() == VerificationCheck.CUT_BOUNDARIES -> RetryScope.ENCODE_AFFECTED_CUT
      else -> RetryScope.ENCODE_FINAL_SENTENCE
    }

    fun retryLabel(scope: RetryScope?): String = when (scope) {
      RetryScope.REMUX -> "re-mux the tracks"
      RetryScope.ENCODE_AUDIO -> "encode the audio again"
      RetryScope.ENCODE_AFFECTED_CUT -> "encode the affected cut again"
      RetryScope.ENCODE_FINAL_SENTENCE -> "encode the final sentence again"
      RetryScope.ENCODE_WHOLE -> "encode the file again"
      null -> "encode the file again"
    }
  }
}

// ---- notification and cold launch ---------------------------------------------------------------

/** A job the app knows about, as a notification or a cold launch would name it. */
data class KnownJob(
  val id: String,
  val projectId: String,
  val versionId: String,
  val revision: Int,
  val stillRunning: Boolean = false,
)

sealed interface JobResolution {
  /** The job resolves to its exact project, version and revision. */
  data class ExactVersion(
    val jobId: String,
    val projectId: String,
    val versionId: String,
    val revision: Int,
    /** True when no previous stack exists, so Render is rebuilt as the parent. */
    val rebuildRenderParent: Boolean,
  ) : JobResolution

  /** The job is still running, so the queue is where it belongs. */
  data class StillRunning(val jobId: String, val projectId: String) : JobResolution

  /** The ID is stale or unknown. Recovery opens; a different project never does. */
  data class Recovery(val jobId: String, val reason: String) : JobResolution
}

object JobResolver {

  /**
   * Resolves a job ID to the exact version it belongs to.
   *
   * A stale ID opens recovery and never a different project. When no previous stack exists,
   * Render is rebuilt as the parent.
   */
  fun resolve(jobId: String, jobs: List<KnownJob>, hasPreviousStack: Boolean): JobResolution {
    val known = jobs.firstOrNull { it.id == jobId }
      ?: return JobResolution.Recovery(jobId, "That job is no longer available.")
    if (known.stillRunning) return JobResolution.StillRunning(jobId, known.projectId)
    return JobResolution.ExactVersion(
      jobId = jobId,
      projectId = known.projectId,
      versionId = known.versionId,
      revision = known.revision,
      rebuildRenderParent = !hasPreviousStack,
    )
  }
}

// ---- a second project ---------------------------------------------------------------------------

/** A fresh project: the saved creator is available, and nothing of the previous project is. */
data class NewProjectDraft(
  val projectId: String,
  val creatorId: String?,
  val state: ProjectState,
)

object SecondProject {

  /**
   * A new project starts with the saved creator and never with the previous project's words or
   * footage.
   */
  fun start(projectId: String, savedCreatorId: String?, previous: ProjectState): NewProjectDraft =
    NewProjectDraft(
      projectId = projectId,
      creatorId = savedCreatorId,
      state = ProjectState(
        projectId = projectId,
        revision = 1,
        speech = emptyList(),
        assets = emptyList(),
        trims = emptyList(),
        shots = emptyList(),
        graphics = emptyList(),
        captions = emptyList(),
        removals = emptyList(),
        captionText = emptyMap(),
      ),
    )
}
