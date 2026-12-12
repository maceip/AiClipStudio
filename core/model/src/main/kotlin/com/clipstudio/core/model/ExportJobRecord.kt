package com.clipstudio.core.model

import kotlinx.serialization.Serializable

/**
 * The durable record of one export job.
 *
 * The rebuilt editor no longer enqueues the legacy render job, so the Render queue reads this
 * record instead. One record exists per version and output configuration, and its identity is the
 * job ID the export session already uses, so a repeated tap can never create a second record.
 *
 * Only stable references are stored: project, version and revision IDs. The measured expectations
 * of a version stay in the session that produced them.
 */
@Serializable
data class ExportJobRecord(
  val id: String,
  val projectId: String,
  val projectTitle: String,
  val versionId: String,
  val versionLabel: String,
  val revision: Int,
  val status: ExportJobStatus = ExportJobStatus.QUEUED,
  val resolution: ExportResolution = ExportResolution.HD_1080_VERTICAL,
  val frameRate: ExportFrameRate = ExportFrameRate.FPS_30,
  val captions: Boolean = true,
  val graphics: Boolean = true,
  val disclosure: Boolean = false,
  /** The file that passed its checks. Null until verification succeeded. */
  val outputPath: String? = null,
  /** The file the encoder produced. It is a candidate until verification passes. */
  val candidatePath: String? = null,
  val failure: String? = null,
  /** The smallest step a retry would re-run, in words. */
  val retryLabel: String? = null,
  val attempt: Int = 1,
  /** Sentences whose media is finished and playable. */
  val completedSentenceIds: List<String> = emptyList(),
  /** The sentence that could not finish, when the job failed on one unit. */
  val failedSentenceId: String? = null,
  /** Sentences that were deliberately skipped. A gap blocks export until it is resolved. */
  val skippedSentenceIds: List<String> = emptyList(),
  val createdAtEpochMs: Long = 0L,
  val updatedAtEpochMs: Long = 0L,
) {
  /** Active means the job still owns work; it belongs in the active group of the queue. */
  val isActive: Boolean
    get() = status == ExportJobStatus.QUEUED ||
      status == ExportJobStatus.RUNNING ||
      status == ExportJobStatus.VERIFYING

  val isFailed: Boolean get() = status == ExportJobStatus.FAILED

  val isCompleted: Boolean get() = status == ExportJobStatus.COMPLETED

  /** A skipped sentence is a visible gap that must be resolved before anything is exported. */
  val hasUnresolvedGap: Boolean get() = skippedSentenceIds.isNotEmpty()

  /** Only a verified file may be watched, saved or shared. */
  val isDeliverable: Boolean get() = isCompleted && !outputPath.isNullOrBlank()
}

@Serializable
enum class ExportJobStatus(val label: String) {
  QUEUED("Queued"),
  RUNNING("Writing the video file"),
  VERIFYING("Checking the file"),
  COMPLETED("Ready"),
  FAILED("Failed"),
  CANCELED("Canceled"),
}
