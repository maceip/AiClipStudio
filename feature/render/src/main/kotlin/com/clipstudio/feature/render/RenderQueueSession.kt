package com.clipstudio.feature.render

import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.feature.editor.JobResolution
import com.clipstudio.feature.editor.JobResolver
import com.clipstudio.feature.editor.KnownJob

/**
 * The Render surface: entries 078, 079, 086, 087, 088 and 093.
 *
 * This file is the whole rule set and it is free of Android and Compose. The rebuilt editor no
 * longer enqueues the legacy render job, so the queue reads the durable export records of the
 * [ExportJobStore] instead and every rule below works on those records.
 *
 * The rules this file owns:
 *
 * * a stale job ID opens recovery and never a different project;
 * * cancelling a job never deletes the project, and removing a record from the list is a separate,
 *   explicit decision;
 * * resume reattaches by ID, never duplicates the job and never invents progress;
 * * a retry re-runs only the smallest incomplete unit, so completed sentences and earlier versions
 *   stay untouched;
 * * a skipped sentence is a visible gap and blocks the export until it is explicitly resolved;
 * * Back leaves the job alone; only an explicit Stop cancels it;
 * * a task that completes after the person left updates its origin and navigates nowhere;
 * * one operation record per slow action, and an error stays until it is resolved or dismissed.
 *
 * The encoder, the verification measurements, the notification post and the export file write are
 * not wired in this batch: every transition below is a state transition on the durable record.
 */
enum class RenderQueueStep {
  /** 078 - find ongoing work. */
  QUEUE,

  /** 079 - open the exact job. */
  JOB,

  /** 086 - keep the good sentences. */
  FAILED,

  /** 087 - leave without losing work. */
  CANCEL,

  /** 088 - resume safely. */
  RESUME,

  /** 093 - handle a stale link. */
  GONE,
}

/**
 * What a notification carries.
 *
 * The job ID is the identity. The project and the revision are there so a notification that
 * belongs to a project the record no longer matches can be recognised as stale.
 */
data class RenderQueueNotification(
  val jobId: String,
  val projectId: String,
  val revision: Int,
)

/** What the person asked for. */
sealed interface RenderQueueIntent {
  /** 078 - open one exact job and see its project and revision. */
  data class OpenJob(val jobId: String) : RenderQueueIntent

  /** 078 - watch the finished file. */
  data class OpenResult(val jobId: String) : RenderQueueIntent

  /** 088 - open the resume view of one job. */
  data class AskResume(val jobId: String) : RenderQueueIntent

  /** 088 - reattach to the job by its ID. */
  data class ResumeJob(val jobId: String) : RenderQueueIntent

  /** 086 - open the failure of one job. */
  data class ReviewFailure(val jobId: String) : RenderQueueIntent

  /** 086 - re-run the smallest incomplete unit. */
  data class RetrySentence(val jobId: String) : RenderQueueIntent

  /** 086 - open the sentence that could not finish. */
  data class InspectSentence(val jobId: String) : RenderQueueIntent

  /** 086 - leave the failure; the job keeps its work. */
  data object LeaveAndResume : RenderQueueIntent

  /** 087 - ask what stopping keeps before stopping. */
  data class AskStop(val jobId: String) : RenderQueueIntent

  /** 087 - stop the job. */
  data class StopJob(val jobId: String) : RenderQueueIntent

  /** 087 - keep working; the job is left alone. */
  data object KeepWorking : RenderQueueIntent

  /** 078 - remove one record from the list. The project is not touched. */
  data class RemoveRecord(val jobId: String) : RenderQueueIntent

  /** 086 - render one missing sentence, which is the explicit resolution of a gap. */
  data class ResolveGap(val jobId: String, val sentenceId: String) : RenderQueueIntent

  /** 078 - leave for Spark. */
  data object BackToSpark : RenderQueueIntent

  /** 078 - open the export of the selected job. */
  data object CheckTheExport : RenderQueueIntent

  /** 078 - open the history of the selected project. */
  data object ProjectHistory : RenderQueueIntent

  /** 088 - open the editor of the selected project. */
  data object OpenEditor : RenderQueueIntent

  /** 093 - open the Render queue again. */
  data object OpenRender : RenderQueueIntent

  /** 093 - find a project. */
  data object FindProject : RenderQueueIntent

  /** 078 - open the settings of the app. */
  data object OpenSettings : RenderQueueIntent

  /** 079, 086 and 088 - the named return to the Render queue. */
  data object BackToRender : RenderQueueIntent

  /** System Back. The job is left running. */
  data object Back : RenderQueueIntent

  /** The action the one operation presenter of a job offers. */
  data class Operation(val jobId: String, val action: OperationAction) : RenderQueueIntent
}

/**
 * The durable state of the Render surface.
 *
 * The records are the truth; this class only groups them, decides what a tap means and writes
 * the one operation record a slow action owns.
 */
data class RenderQueueSession(
  val step: RenderQueueStep = RenderQueueStep.QUEUE,
  val jobs: List<ExportJobRecord> = emptyList(),
  val selectedJobId: String? = null,
  val notification: RenderQueueNotification? = null,
  /** False after a cold start with no previous stack: Render is rebuilt as the parent. */
  val hasPreviousStack: Boolean = true,
  val resolution: JobResolution? = null,
  /** One operation record per job, so a slow action owns exactly one presenter. */
  val operations: Map<String, OperationRecord> = emptyMap(),
  /** Jobs that finished after the person left. Their origin is updated; nothing navigates. */
  val originUpdatedJobIds: Set<String> = emptySet(),
  /** Jobs the person left behind while they were still running. */
  val detachedJobIds: Set<String> = emptySet(),
  /** One plain sentence about the surface, for example why a job could not be opened. */
  val message: String? = null,
) {

  val activeJobs: List<ExportJobRecord> get() = jobs.filter { it.isActive }.newestFirst()

  val failedJobs: List<ExportJobRecord> get() = jobs.filter { it.isFailed }.newestFirst()

  val completedJobs: List<ExportJobRecord> get() = jobs.filter { it.isCompleted }.newestFirst()

  val stoppedJobs: List<ExportJobRecord>
    get() = jobs.filter { it.status == ExportJobStatus.CANCELED }.newestFirst()

  /** The newest finished job that passed its checks and may be watched. */
  val latestDeliverable: ExportJobRecord?
    get() = completedJobs.filter { it.isDeliverable }.maxByOrNull { it.updatedAtEpochMs }

  fun job(jobId: String?): ExportJobRecord? = jobs.firstOrNull { it.id == jobId }

  /** Replaces the records the store produced and keeps the selection when it still exists. */
  fun withJobs(updated: List<ExportJobRecord>): RenderQueueSession {
    val selection = selectedJobId?.takeIf { id -> updated.any { it.id == id } }
    return copy(jobs = updated, selectedJobId = selection)
  }

  // ---- 079: open the exact job ------------------------------------------------------------------

  /**
   * Opens a notification.
   *
   * The job ID is resolved with the one rule the export session already owns, so there is exactly
   * one resolver in the app. A notification whose project does not match the record is stale: it
   * opens recovery and never a different project.
   */
  fun openNotification(notification: RenderQueueNotification): RenderQueueSession {
    val record = job(notification.jobId)
    if (record == null || notification.projectId.isNotBlank() && notification.projectId != record.projectId) {
      return copy(
        step = RenderQueueStep.GONE,
        notification = notification,
        selectedJobId = null,
        resolution = null,
        message = staleReason(notification),
      )
    }
    val resolution = JobResolver.resolve(notification.jobId, jobs.map { it.knownJob() }, hasPreviousStack)
    return when (resolution) {
      is JobResolution.ExactVersion -> copy(
        step = RenderQueueStep.JOB,
        notification = notification,
        selectedJobId = notification.jobId,
        resolution = resolution,
        message = null,
      )
      // A job that is still running belongs to the queue, not to a result screen.
      is JobResolution.StillRunning -> copy(
        step = RenderQueueStep.QUEUE,
        notification = notification,
        selectedJobId = notification.jobId,
        resolution = resolution,
        message = "That job is still running.",
      )
      is JobResolution.Recovery -> copy(
        step = RenderQueueStep.GONE,
        notification = notification,
        selectedJobId = null,
        resolution = resolution,
        message = resolution.reason,
      )
    }
  }

  /** The closest surviving parent of a stale job: the newest job of the same project, if any. */
  fun closestParent(): ExportJobRecord? {
    val projectId = notification?.projectId ?: return null
    return jobs.filter { it.projectId == projectId }.maxByOrNull { it.updatedAtEpochMs }
  }

  // ---- 078: find ongoing work -------------------------------------------------------------------

  /** Opens one exact job: its project and its revision are shown. */
  fun select(jobId: String): RenderQueueSession =
    if (job(jobId) == null) this else copy(step = RenderQueueStep.JOB, selectedJobId = jobId)

  /** Opens the failure of one job, keeping the finished sentences. */
  fun showFailure(jobId: String): RenderQueueSession =
    if (job(jobId) == null) this else copy(step = RenderQueueStep.FAILED, selectedJobId = jobId)

  /** Opens the view that says what stopping keeps. */
  fun askStop(jobId: String): RenderQueueSession =
    if (job(jobId) == null) this else copy(step = RenderQueueStep.CANCEL, selectedJobId = jobId)

  /** Opens the resume view of one job. */
  fun askResume(jobId: String): RenderQueueSession =
    if (job(jobId) == null) this else copy(step = RenderQueueStep.RESUME, selectedJobId = jobId)

  /**
   * Leaves the failure and comes back later.
   *
   * The job keeps its work: leaving is not a cancellation.
   */
  fun leaveAndResume(): RenderQueueSession = copy(step = RenderQueueStep.QUEUE)

  /** Keeps working. The job is left alone. */
  fun keepWorking(): RenderQueueSession = copy(step = RenderQueueStep.QUEUE)

  /**
   * The named return to the Render queue.
   *
   * The person stays on the Render surface, so the job is not detached and nothing is cancelled.
   */
  fun backToRender(): RenderQueueSession = copy(step = RenderQueueStep.QUEUE)

  /**
   * Leaves the surface.
   *
   * Back never cancels anything; it only records that the person is no longer watching, so a
   * completion that arrives later updates the origin instead of navigating.
   */
  fun leave(jobId: String? = selectedJobId): RenderQueueSession =
    copy(detachedJobIds = detachedJobIds + listOfNotNull(jobId))

  /** Replaces one record and keeps everything else. */
  fun replaceJob(record: ExportJobRecord): RenderQueueSession = copy(jobs = jobs.replace(record))

  /** Marks the operation of a job as cancelled. The error of the job stays until it is resolved. */
  fun cancelOperation(jobId: String, now: Long = System.currentTimeMillis()): RenderQueueSession {
    val operation = operations[jobId] ?: return this
    return copy(
      operations = operations + (jobId to operation.copy(
        phase = OperationPhase.CANCELED,
        verb = "Cancelled",
        message = "Cancelled. The finished sentences are saved.",
        allowedActions = emptySet(),
        updatedAtMs = now,
      )),
    )
  }

  /**
   * Stops the job.
   *
   * Only the current task is cancelled: the unfinished temporary output is dropped and the last
   * durable checkpoint, the finished sentences and the last verified file stay. The project is
   * never touched.
   */
  fun stopJob(jobId: String, now: Long = System.currentTimeMillis()): RenderQueueSession {
    val record = job(jobId) ?: return this
    val stopped = record.copy(
      status = ExportJobStatus.CANCELED,
      candidatePath = null,
      failure = null,
      updatedAtEpochMs = now,
    )
    return copy(
      jobs = jobs.replace(stopped),
      operations = operations + (jobId to OperationRecord(
        id = "stop-" + jobId,
        targetRevision = record.revision.toString(),
        phase = OperationPhase.CANCELED,
        verb = "Stopping the export",
        message = "Stopped. The finished sentences are saved.",
        allowedActions = setOf(OperationAction.DISMISS),
        updatedAtMs = now,
      )),
    )
  }

  /**
   * Removes one record from the list.
   *
   * This is a separate, explicit decision from stopping a job, and it never touches the project:
   * the person keeps the script, the takes and the finished versions.
   */
  fun removeRecord(jobId: String): RenderQueueSession = copy(
    jobs = jobs.filterNot { it.id == jobId },
    selectedJobId = selectedJobId?.takeIf { it != jobId },
    operations = operations - jobId,
  )

  // ---- 086 and 088: the work itself --------------------------------------------------------------

  /**
   * Re-runs the smallest incomplete unit.
   *
   * The finished sentences stay exactly as they are, the attempt counter moves on and the record
   * keeps its identity, so a retry can never create a second job. No progress fraction is set,
   * because the number of sentences is not known here: the presenter shows an indeterminate line
   * instead of a number that would be a lie.
   */
  fun retryMissingWork(jobId: String, now: Long = System.currentTimeMillis()): RenderQueueSession {
    val record = job(jobId) ?: return this
    val target = record.pendingUnit() ?: return this
    val retried = record.copy(
      status = ExportJobStatus.RUNNING,
      attempt = record.attempt + 1,
      failure = null,
      failedSentenceId = target,
      updatedAtEpochMs = now,
    )
    return copy(
      jobs = jobs.replace(retried),
      operations = operations + (jobId to OperationRecord(
        id = "retry-" + jobId + "-" + record.attempt,
        targetRevision = record.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Rendering " + sentenceLabel(target) + "\u2026",
        // The reason of the failure is kept, so a cancelled retry can restore it.
        message = record.failure,
        allowedActions = setOf(OperationAction.CANCEL, OperationAction.LEAVE),
        recoveryDestination = "Render",
        updatedAtMs = now,
      )),
    )
  }

  /**
   * Resolves a gap explicitly by rendering the missing sentence.
   *
   * The sentence stays in the skipped list until it is really finished, so the gap stays visible
   * and keeps the export blocked. The failed sentence is the smaller unit, so a gap is only
   * repaired once that one is done.
   */
  fun resolveGap(jobId: String, sentenceId: String, now: Long = System.currentTimeMillis()): RenderQueueSession {
    val record = job(jobId) ?: return this
    if (sentenceId !in record.skippedSentenceIds) return this
    if (record.failedSentenceId != null) return this
    val retried = record.copy(
      status = ExportJobStatus.RUNNING,
      attempt = record.attempt + 1,
      failure = null,
      failedSentenceId = sentenceId,
      updatedAtEpochMs = now,
    )
    return copy(
      jobs = jobs.replace(retried),
      operations = operations + (jobId to OperationRecord(
        id = "gap-" + jobId + "-" + sentenceId,
        targetRevision = record.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Rendering " + sentenceLabel(sentenceId) + "\u2026",
        message = record.failure,
        allowedActions = setOf(OperationAction.CANCEL, OperationAction.LEAVE),
        recoveryDestination = "Render",
        updatedAtMs = now,
      )),
    )
  }

  /**
   * Reattaches to a job by its ID.
   *
   * The same record is used, so the job is never duplicated, and no progress is invented: the
   * checkpoint of the finished sentences is what the record already holds.
   */
  fun resumeJob(jobId: String, now: Long = System.currentTimeMillis()): RenderQueueSession {
    val record = job(jobId) ?: return this
    val reattached = if (record.isActive) {
      record
    } else {
      record.copy(status = ExportJobStatus.RUNNING, updatedAtEpochMs = now)
    }
    return copy(
      jobs = jobs.replace(reattached),
      operations = operations + (jobId to OperationRecord(
        id = "resume-" + jobId,
        targetRevision = record.revision.toString(),
        phase = OperationPhase.CHECKPOINT,
        verb = "Reattaching to the job",
        message = "Last completed sentence saved",
        checkpointDurable = true,
        allowedActions = setOf(OperationAction.LEAVE),
        recoveryDestination = "Render",
        updatedAtMs = now,
      )),
    )
  }

  /**
   * A task that finished after the person left.
   *
   * The origin is updated and nothing navigates: the person is not taken away from where they
   * are.
   */
  fun completeDetached(jobId: String): RenderQueueSession =
    copy(originUpdatedJobIds = originUpdatedJobIds + jobId)

  // ---- the state the screen renders ---------------------------------------------------------------

  /** The state the screen renders. Everything here comes from the records. */
  fun uiState(): RenderQueueUiState {
    val selected = job(selectedJobId)
    val step = if (step == RenderQueueStep.JOB && selected == null) RenderQueueStep.QUEUE else step
    return RenderQueueUiState(
      step = step,
      active = activeJobs,
      failed = failedJobs,
      completed = completedJobs,
      stopped = stoppedJobs,
      selected = selected,
      closestParent = closestParent(),
      rebuildRenderParent = (resolution as? JobResolution.ExactVersion)?.rebuildRenderParent == true,
      message = message,
      operations = jobs.mapNotNull { record -> operationFor(record)?.let { record.id to it } }.toMap(),
      originUpdatedJobIds = originUpdatedJobIds,
    )
  }

  /**
   * The one operation record of a job.
   *
   * A failed job owns the error of its record, so the presenter keeps it until the person
   * resolves or dismisses it.
   */
  private fun operationFor(record: ExportJobRecord): OperationRecord? =
    operations[record.id] ?: if (record.isFailed) {
      OperationRecord(
        id = "failure-" + record.id,
        targetRevision = record.revision.toString(),
        phase = OperationPhase.FAILED,
        verb = "The export failed",
        message = record.failure,
        allowedActions = setOf(OperationAction.RETRY),
        checkpointDurable = true,
      )
    } else {
      null
    }

  private fun staleReason(notification: RenderQueueNotification): String =
    if (job(notification.jobId) == null) {
      "That job is no longer available."
    } else {
      "That job belongs to another project now."
    }
}

/** Everything the Render screen renders. */
data class RenderQueueUiState(
  val step: RenderQueueStep = RenderQueueStep.QUEUE,
  val active: List<ExportJobRecord> = emptyList(),
  val failed: List<ExportJobRecord> = emptyList(),
  val completed: List<ExportJobRecord> = emptyList(),
  val stopped: List<ExportJobRecord> = emptyList(),
  val selected: ExportJobRecord? = null,
  /** The closest surviving parent of a stale job, never of another project. */
  val closestParent: ExportJobRecord? = null,
  /** True when Render must be rebuilt as the parent of the opened job. */
  val rebuildRenderParent: Boolean = false,
  val message: String? = null,
  /** One operation record per job. */
  val operations: Map<String, OperationRecord> = emptyMap(),
  /** Jobs that finished after the person left. */
  val originUpdatedJobIds: Set<String> = emptySet(),
) {
  /** The export of a job is blocked while a sentence is missing. */
  fun exportBlocked(record: ExportJobRecord?): Boolean = record?.hasUnresolvedGap == true

  /** The one operation record of a job. */
  fun operationFor(jobId: String): OperationRecord? = operations[jobId]

  /** The newest finished job that passed its checks and may be watched. */
  fun latestDeliverable(): ExportJobRecord? =
    completed.filter { it.isDeliverable }.maxByOrNull { it.updatedAtEpochMs }

  /**
   * The job the actions of the queue belong to.
   *
   * The open job wins, then the running one, then the finished one. When there is none, the
   * actions that need a job are not offered at all.
   */
  fun subject(): ExportJobRecord? = selected ?: active.firstOrNull() ?: completed.firstOrNull()
}

/** The job as the one resolver expects it. */
fun ExportJobRecord.knownJob(): KnownJob = KnownJob(
  id = id,
  projectId = projectId,
  versionId = versionId,
  revision = revision,
  stillRunning = isActive,
)

/**
 * The smallest incomplete unit of a job.
 *
 * The sentence that failed comes first, because it is the smallest piece of work that is broken.
 * A missing sentence is the next one.
 */
fun ExportJobRecord.pendingUnit(): String? = failedSentenceId ?: skippedSentenceIds.firstOrNull()

/** "1 sentence is saved" or "5 sentences are saved". */
fun savedSentencesLabel(count: Int): String =
  if (count == 1) "1 sentence is saved" else "$count sentences are saved"

/** "1 sentence is ready" or "5 sentences are ready". */
fun readySentencesLabel(count: Int): String =
  if (count == 1) "1 sentence is ready" else "$count sentences are ready"

/** The readable name of a sentence: "sentence-6" becomes "Sentence 6". */
fun sentenceLabel(sentenceId: String): String {
  val number = sentenceId.substringAfterLast('-')
  return if (number.isNotEmpty() && number.all { it.isDigit() }) "Sentence $number" else sentenceId
}

/** The newest record first. */
private fun List<ExportJobRecord>.newestFirst(): List<ExportJobRecord> =
  sortedByDescending { it.updatedAtEpochMs }

/** Replaces one record and keeps the order of the list. */
private fun List<ExportJobRecord>.replace(record: ExportJobRecord): List<ExportJobRecord> =
  map { if (it.id == record.id) record else it }
