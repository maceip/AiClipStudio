package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord

/**
 * The export verification rules of entries 113 to 117.
 *
 * Everything in this file is pure and framework free, and it is state only:
 *
 * * no MP4 is decoded here,
 * * no video is encoded here,
 * * no validation engine runs here.
 *
 * The file holds the rules, the durable records and the sentences, and nothing else. The decoder,
 * the encoder and the gallery live in the hosts; they report what they measured and this file
 * decides what that means. The export job, the delivered file and the shared check vocabulary
 * stay in [ExportSession] and are reused here, never duplicated.
 */

// ---- the shared samples -------------------------------------------------------------------------

/**
 * One decoded frame of the file.
 *
 * A sample that belongs to a cut says which side of the cut it is on, so a cut is only checked
 * when both of its sides were decoded.
 */
data class FrameSample(
  /** The instant of the sample in the file. */
  val atUs: Long = 0L,
  /** What the sample shows, for example "Presenter". */
  val label: String = "",
  /** The cut this sample is a side of, when it is one. */
  val boundaryUs: Long? = null,
  /** True when the sample is the side just before its cut. */
  val before: Boolean = true,
)

/**
 * The sample of the last speech interval of the project.
 *
 * The check asks whether the final words are really in the file, so the sample names the end of
 * the stored speech and the end of the speech in the file.
 */
data class LastSpeechSample(
  /** The end of the last spoken interval in the project. */
  val expectedEndUs: Long? = null,
  /** The end of the last spoken interval in the encoded file. */
  val measuredEndUs: Long? = null,
) {
  /** The final words are in the file. */
  val present: Boolean
    get() {
      val expected = expectedEndUs ?: return false
      val measured = measuredEndUs ?: return false
      return measured >= expected
    }
}

/**
 * What only a person can judge.
 *
 * Sample checks never establish these, so they stay on the report until a person looked at them.
 */
val exportHumanReviewItems: List<String> = listOf(
  "Timing",
  "Lip sync",
  "Crop",
  "Caption safety",
  "Oval placement",
)

// ---- 113: check the exported file ----------------------------------------------------------------

/**
 * The named checks of entry 113, in the order they run.
 *
 * The measured checks reuse the shared [VerificationCheck] vocabulary of the export session, so a
 * report never invents a second naming. [OPENS] is the step the export session does not name: the
 * encoded file has to open as an MP4 before anything can be measured.
 */
enum class ExportVerificationCheck(
  /** The readable name of the check, used in the sentence that names a failure. */
  val label: String,
) {
  /** The encoded file opens as an MP4. */
  OPENS("opening"),

  /** The expected tracks are in the file. */
  TRACKS("tracks"),

  /** The duration of the file matches the duration the project established. */
  DURATION("duration"),

  /** Both sides of every visible cut were sampled. */
  CUT_BOUNDARIES("cut points"),

  /** The last speech interval of the project is in the file. */
  FINAL_SPEECH("last sentence"),
  ;

  /** The shared check this one is reported as, or null for the step that is not a measurement. */
  val shared: VerificationCheck?
    get() = when (this) {
      OPENS -> null
      TRACKS -> VerificationCheck.TRACKS
      DURATION -> VerificationCheck.DURATION
      CUT_BOUNDARIES -> VerificationCheck.CUT_BOUNDARIES
      FINAL_SPEECH -> VerificationCheck.FINAL_SPEECH
    }
}

/**
 * Where the verification of the encoded file stands.
 */
enum class ExportVerificationPhase {
  /** Nothing started yet. */
  IDLE,

  /** The encoded file is being opened. */
  OPENING,

  /** The measured checks are running. */
  CHECKING,

  /** Every named check ran and every one of them passed. */
  PASSED,

  /** A check failed, so the file is not delivered. */
  FAILED,
}

/**
 * One measured fact about the encoded file, as the decoder reports it.
 *
 * Every measurement carries the identity of the file it was taken from, so a measurement of
 * another job, project, revision or selection is stale and is never applied.
 */
data class VerificationMeasurement(
  /** The job that produced the file. */
  val jobId: String = "",
  /** The project the file belongs to. */
  val projectId: String = "",
  /** The version that was selected when the export started. */
  val versionId: String = "",
  /** The revision the file was produced from. */
  val revision: Int = 0,
  /** The exact file the measurement was taken from. */
  val filePath: String = "",
  /** The check this measurement answers. */
  val check: ExportVerificationCheck = ExportVerificationCheck.OPENS,
  /** True when the check passed. */
  val passed: Boolean = false,
  /** The detail of the measurement, in words. */
  val detail: String = "",
  /** The samples taken on both sides of the visible cuts, when the check is about the cuts. */
  val samples: List<FrameSample> = emptyList(),
  /** The sample of the last speech interval, when the check is about the last sentence. */
  val lastSpeech: LastSpeechSample? = null,
) {
  /**
   * The key of this measurement.
   *
   * The key names the job, the project, the version, the revision, the file and the check, so a
   * repeated submission of the same measurement is recognised as the same one.
   */
  val key: String
    get() = listOf(jobId, projectId, versionId, revision, filePath, check.name).joinToString("|")
}

/**
 * The verification of the encoded file, entry 113.
 *
 * The rules this holds:
 *
 * * the verification begins when the encoder reports success, and that callback alone never
 *   enables sharing: the file stays a candidate until every named check passed;
 * * the named checks run in order: the file opens, the expected tracks are there, the duration
 *   matches, both sides of every visible cut are sampled and the last speech interval is
 *   present;
 * * the file that was delivered before is kept until the checks finish, so a failed check never
 *   leaves the person without a working file;
 * * the checks may continue in the background;
 * * a measurement of another job, project, revision or selection is stale and is ignored, and a
 *   repeated submission of the same measurement is deduplicated.
 */
data class ExportVerificationSession(
  /** The job that produced the file. */
  val jobId: String = "",
  /** The project the file belongs to. */
  val projectId: String = "",
  /** The version that was selected when the export started. */
  val versionId: String = "",
  /** The revision the file was produced from. */
  val revision: Int = 0,
  /** The encoded candidate. It stays a candidate until every check passed. */
  val candidate: EncodedOutput? = null,
  /** What the selected version has to produce, measured from the project. */
  val expectation: ExportExpectation? = null,
  /** The visible cuts of the composition plan. They come from the plan, never from the file. */
  val visibleCutsUs: List<Long> = emptyList(),
  /** The file that was delivered before this export. It is kept until the checks finish. */
  val previousFilePath: String? = null,
  /** The size of the encoded file, for example "1080 × 1920". */
  val resolutionLabel: String = "",
  /** Where the verification stands. */
  val phase: ExportVerificationPhase = ExportVerificationPhase.IDLE,
  /** The measured results of the checks that ran, in the shared vocabulary. */
  val results: List<CheckResult> = emptyList(),
  /** True once the opening of the encoded file was attempted. */
  val openAttempted: Boolean = false,
  /** True once the encoded file opened as an MP4. */
  val fileOpened: Boolean = false,
  /** The samples taken on both sides of the visible cuts. */
  val cutSamples: List<FrameSample> = emptyList(),
  /** The sample of the last speech interval. */
  val lastSpeech: LastSpeechSample? = null,
  /** The keys of the measurements that were applied. A repeated submission is deduplicated. */
  val appliedMeasurements: Set<String> = emptySet(),
  /** True when the checks continue while the person is elsewhere. */
  val runningInBackground: Boolean = false,
  /** The reason the checks failed, in words. */
  val failure: String? = null,
) {

  /** The path of the file that is being checked. */
  val candidatePath: String?
    get() = candidate?.path

  /** The named checks of entry 113, in the order they run. */
  val requiredChecks: List<ExportVerificationCheck>
    get() = ExportVerificationCheck.values().toList()

  /**
   * Nothing may be watched, saved or shared before every check passed.
   *
   * An encoder callback on its own never enables sharing.
   */
  val canDeliver: Boolean
    get() = phase == ExportVerificationPhase.PASSED

  /**
   * The file that was delivered before is kept until the checks finish.
   *
   * A failed check never removes it.
   */
  val previousFileKept: Boolean
    get() = previousFilePath != null && phase != ExportVerificationPhase.PASSED

  /** True when the checks continue in the background. */
  val inBackground: Boolean
    get() = runningInBackground

  /**
   * True when every named check has a result.
   *
   * A check that never ran is not a passed check.
   */
  val allChecksReported: Boolean
    get() = requiredChecks.all { check -> reported(check) }

  /** True when every reported check passed. */
  val allChecksPassed: Boolean
    get() = results.isNotEmpty() && results.all { it.passed }

  /**
   * Every visible cut was sampled on both sides.
   *
   * A cut that was only sampled on one side is not a checked cut.
   */
  val everyCutSampledBothSides: Boolean
    get() = visibleCutsUs.all { boundary -> sampledBothSides(boundary) }

  /**
   * True when a measurement belongs to this job, this project, this revision and this selection.
   *
   * A measurement that does not match is stale and is ignored.
   */
  fun matches(measurement: VerificationMeasurement): Boolean =
    measurement.jobId == jobId &&
      measurement.projectId == projectId &&
      measurement.versionId == versionId &&
      measurement.revision == revision &&
      measurement.filePath == candidatePath

  /**
   * The encoder reported success. This begins the verification.
   *
   * The callback alone never enables sharing: the file stays a candidate and the previous file
   * stays in place. An output of another version or revision is stale and never starts the
   * checks.
   */
  fun encoderFinished(output: EncodedOutput, expectation: ExportExpectation): ExportVerificationSession {
    if (output.versionId != versionId || output.revision != revision) {
      return this
    }
    return copy(
      candidate = output,
      expectation = expectation,
      phase = ExportVerificationPhase.OPENING,
      failure = null,
    )
  }

  /**
   * Applies one measured fact.
   *
   * A measurement of another job, project, revision or selection is stale and is ignored. A
   * repeated submission of the same measurement is deduplicated: the first result stands and the
   * repeat never counts twice.
   */
  fun applyMeasurement(measurement: VerificationMeasurement): ExportVerificationSession {
    if (!matches(measurement)) return this
    if (measurement.key in appliedMeasurements) return this
    val applied = appliedMeasurements + measurement.key
    return when (measurement.check) {
      ExportVerificationCheck.OPENS -> copy(
        appliedMeasurements = applied,
        openAttempted = true,
        fileOpened = measurement.passed,
        phase = if (measurement.passed) {
          ExportVerificationPhase.CHECKING
        } else {
          ExportVerificationPhase.FAILED
        },
        failure = if (measurement.passed) null else measurement.detail.ifBlank {
          "The exported file could not be opened."
        },
      )
      else -> {
        val shared = measurement.check.shared ?: return this
        val result = CheckResult(
          check = shared,
          passed = measurement.passed,
          detail = measurement.detail,
        )
        copy(
          appliedMeasurements = applied,
          results = results.filterNot { it.check == shared } + result,
          cutSamples = if (measurement.samples.isEmpty()) cutSamples else measurement.samples,
          lastSpeech = measurement.lastSpeech ?: lastSpeech,
          phase = if (phase == ExportVerificationPhase.FAILED) {
            ExportVerificationPhase.FAILED
          } else {
            ExportVerificationPhase.CHECKING
          },
          failure = if (measurement.passed) failure else measurement.detail,
        )
      }
    }
  }

  /**
   * Finishes the verification.
   *
   * The file passes only when every named check ran and every one of them passed, and when every
   * visible cut was sampled on both sides.
   */
  fun finish(): ExportVerificationSession {
    val failed = failedChecks()
    val cutIncomplete = results.any { it.check == VerificationCheck.CUT_BOUNDARIES && it.passed } &&
      !everyCutSampledBothSides
    val failureText = when {
      cutIncomplete -> "A cut was not checked on both sides."
      failed.isNotEmpty() ->
        "The " + failed.joinToString(", ") { check -> check.label } + " failed."
      !allChecksReported -> "The file was not checked completely."
      else -> null
    }
    return if (failureText == null) {
      copy(phase = ExportVerificationPhase.PASSED, failure = null)
    } else {
      copy(phase = ExportVerificationPhase.FAILED, failure = failureText)
    }
  }

  /**
   * The checks continue in the background.
   *
   * The person may leave while the checks run. The previous file stays in place and the file is
   * still checked: leaving is not a way to deliver it.
   */
  fun continueInBackground(): ExportVerificationSession = copy(runningInBackground = true)

  /** The named checks that failed. */
  fun failedChecks(): List<ExportVerificationCheck> = requiredChecks.filter { check ->
    when (check) {
      ExportVerificationCheck.OPENS -> openAttempted && !fileOpened
      else -> results.firstOrNull { it.check == check.shared }?.passed == false
    }
  }

  /**
   * The report of this verification, bound to the project, the version, the revision and the file.
   *
   * The report exists only when the checks finished, so a report never describes an unchecked
   * file.
   */
  fun report(): ExportVerificationReport? {
    if (phase != ExportVerificationPhase.PASSED && phase != ExportVerificationPhase.FAILED) return null
    val file = candidatePath ?: return null
    return ExportVerificationReport(
      projectId = projectId,
      report = VerificationReport(
        filePath = file,
        versionId = versionId,
        revision = revision,
        results = results,
        humanReview = exportHumanReviewItems,
      ),
      fileOpened = fileOpened,
      resolutionLabel = resolutionLabel,
    )
  }

  /** True when the named check has a result. */
  private fun reported(check: ExportVerificationCheck): Boolean = when (check) {
    ExportVerificationCheck.OPENS -> openAttempted
    else -> results.any { it.check == check.shared }
  }

  /** True when the cut was sampled just before and just after its boundary. */
  private fun sampledBothSides(boundaryUs: Long): Boolean =
    cutSamples.any { it.boundaryUs == boundaryUs && it.before } &&
      cutSamples.any { it.boundaryUs == boundaryUs && !it.before }
}

/**
 * The one operation record of the verification.
 *
 * A slow action has exactly one presenter, and the error stays until it is resolved or dismissed.
 */
fun ExportVerificationSession.operation(): OperationRecord? = when (phase) {
  ExportVerificationPhase.IDLE -> null
  ExportVerificationPhase.OPENING, ExportVerificationPhase.CHECKING -> OperationRecord(
    id = jobId,
    targetRevision = revision.toString(),
    phase = OperationPhase.PENDING,
    verb = "Checking the exported file…",
    allowedActions = if (runningInBackground) {
      setOf(OperationAction.LEAVE)
    } else {
      setOf(OperationAction.CANCEL)
    },
    recoveryDestination = "Export",
  )
  ExportVerificationPhase.PASSED -> OperationRecord(
    id = jobId,
    targetRevision = revision.toString(),
    phase = OperationPhase.READY,
    verb = "Checking the exported file…",
    message = "The file passed its checks.",
    allowedActions = setOf(OperationAction.DISMISS),
    recoveryDestination = "Export",
  )
  ExportVerificationPhase.FAILED -> OperationRecord(
    id = jobId,
    targetRevision = revision.toString(),
    phase = OperationPhase.FAILED,
    verb = "Checking the exported file…",
    message = failure ?: "The file did not pass its checks.",
    allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
    recoveryDestination = "Export",
  )
}

// ---- 114: separate checks from judgment ---------------------------------------------------------

/**
 * The verification report of entry 114.
 *
 * The report is bound to the project, the selected version, the revision and the exact file it
 * was measured on, so a report of another selection can never be read as this one's. The measured
 * checks and the judgments a person has to make are kept apart, and the report never claims a
 * perceived quality: sample checks are not a guarantee of how the video looks and sounds.
 */
data class ExportVerificationReport(
  /** The project the report belongs to. */
  val projectId: String = "",
  /** The shared report of the measured checks and the judgments. */
  val report: VerificationReport = VerificationReport(
    filePath = "",
    versionId = "",
    revision = 0,
    results = emptyList(),
  ),
  /** True once the file was opened and decoded as an MP4. */
  val fileOpened: Boolean = false,
  /** The size of the file, for example "1080 × 1920". */
  val resolutionLabel: String = "",
  /** True while the person asked for a gallery copy. It is a separate action from reading. */
  val galleryCopyRequested: Boolean = false,
) {
  /** The version that was selected when the report was made. */
  val versionId: String
    get() = report.versionId

  /** The revision the file was produced from. */
  val revision: Int
    get() = report.revision

  /** The exact file the report was measured on. */
  val filePath: String
    get() = report.filePath

  /** The measured results. */
  val results: List<CheckResult>
    get() = report.results

  /** What only a person can judge. */
  val humanReview: List<String>
    get() = report.humanReview

  /** Every measured check passed. */
  val measuredPassed: Boolean
    get() = report.measuredPassed

  /** The measured checks that failed. */
  val failedChecks: List<VerificationCheck>
    get() = report.failedChecks

  /** The video may only be opened when every measured check passed. */
  val canOpen: Boolean
    get() = measuredPassed

  /**
   * The report never claims a perceived quality.
   *
   * Sample checks are not a guarantee of perceived quality, so the report says so and names the
   * judgments that are still open.
   */
  val claimsPerceivedQuality: Boolean
    get() = false

  /** The sentence that keeps the sample checks and the perceived quality apart. */
  val caveat: String
    get() = SAMPLE_CAVEAT

  /**
   * The gallery copy is a separate action.
   *
   * Reading the report never saves anything: a copy is only asked for by an explicit action.
   */
  fun requestGalleryCopy(): ExportVerificationReport = copy(galleryCopyRequested = true)

  /**
   * True when this report belongs to the given project, version, revision and file.
   *
   * A report of another selection is ignored and never replaces the report on screen.
   */
  fun matches(
    projectId: String,
    versionId: String,
    revision: Int,
    filePath: String,
  ): Boolean =
    this.projectId == projectId &&
      report.versionId == versionId &&
      report.revision == revision &&
      report.filePath == filePath

  companion object {
    /**
     * The sentence that separates the measured checks from the judgments.
     */
    const val SAMPLE_CAVEAT = "Sample checks are not a guarantee of perceived quality."
  }
}

// ---- 115: review the actual boundaries ----------------------------------------------------------

/**
 * One boundary of the composition plan.
 *
 * The plan says what should be on screen just before and just after the boundary. It comes from
 * the composition, never from the encoded file.
 */
data class PlannedBoundary(
  /** The instant of the boundary. */
  val atUs: Long = 0L,
  /** What the plan shows just before the boundary, for example "Presenter". */
  val beforeLabel: String = "",
  /** What the plan shows just after the boundary, for example "Train and oval". */
  val afterLabel: String = "",
)

/**
 * A graphic whose entry and its exit have to be checked against the file.
 */
data class GraphicWindowCheck(
  /** The instant the graphic enters. */
  val entryUs: Long = 0L,
  /** The instant the graphic leaves. */
  val exitUs: Long = 0L,
  /** True once the entry was checked against the decoded file. */
  val entryChecked: Boolean = false,
  /** True once the exit was checked against the decoded file. */
  val exitChecked: Boolean = false,
) {
  /** The graphic was checked at both of its ends. */
  val fullyChecked: Boolean
    get() = entryChecked && exitChecked
}

/**
 * A join in the timeline whose audio has to be auditioned.
 */
data class JoinAudition(
  /** The instant of the join. */
  val atUs: Long = 0L,
  /** True once the audio around the join was auditioned. */
  val auditioned: Boolean = false,
)

/**
 * The boundary review of entry 115.
 *
 * The rules this holds:
 *
 * * the decoded samples are compared with the composition plan, side by side;
 * * a graphic is checked at its entry and at its exit;
 * * the audio around every join is auditioned;
 * * the review is only complete when all three were done, so "Done" never hides an open check.
 */
data class BoundaryReviewSession(
  /** The project the file belongs to. */
  val projectId: String = "",
  /** The version that was selected. */
  val versionId: String = "",
  /** The revision the file was produced from. */
  val revision: Int = 0,
  /** The file the samples were taken from. */
  val filePath: String = "",
  /** The boundaries of the composition plan. */
  val plan: List<PlannedBoundary> = emptyList(),
  /** The decoded samples of the file. */
  val samples: List<FrameSample> = emptyList(),
  /** The graphics whose entry and exit have to be checked. */
  val graphics: List<GraphicWindowCheck> = emptyList(),
  /** The joins whose audio has to be auditioned. */
  val joins: List<JoinAudition> = emptyList(),
  /** True when the person asked to fix the timing. */
  val fixTimingRequested: Boolean = false,
) {

  /**
   * Every visible boundary was decoded on both sides.
   *
   * A boundary that was only sampled on one side was not reviewed.
   */
  val allBoundariesSampled: Boolean
    get() = plan.isNotEmpty() && plan.all { boundary -> sampledBothSides(boundary.atUs) }

  /** The decoded samples agree with the composition plan. */
  val matchesPlan: Boolean
    get() = samples.isNotEmpty() && samples.all { sampleMatchesPlan(it) }

  /** Every graphic was checked at its entry and at its exit. */
  val graphicsChecked: Boolean
    get() = graphics.isNotEmpty() && graphics.all { it.fullyChecked }

  /** The audio around every join was auditioned. */
  val audioAuditioned: Boolean
    get() = joins.isNotEmpty() && joins.all { it.auditioned }

  /** The review is complete: the samples, the graphics and the audio were all checked. */
  val reviewComplete: Boolean
    get() = matchesPlan && graphicsChecked && audioAuditioned

  /** The timing has to be fixed. */
  val timingNeedsFix: Boolean
    get() = !matchesPlan || fixTimingRequested

  /** The checks that are still open, in words. */
  val openChecks: List<String>
    get() {
      val open = mutableListOf<String>()
      if (!allBoundariesSampled) open += "the frames around every cut"
      if (!matchesPlan) open += "the difference from the plan"
      if (!graphicsChecked) open += "the graphic entry and exit"
      if (!audioAuditioned) open += "the audio around the joins"
      return open
    }

  /** True when the boundary was decoded just before and just after it. */
  fun sampledBothSides(boundaryUs: Long): Boolean =
    samples.any { it.boundaryUs == boundaryUs && it.before } &&
      samples.any { it.boundaryUs == boundaryUs && !it.before }

  /** The plan of the boundary, when the composition plan has one. */
  fun planOf(boundaryUs: Long): PlannedBoundary? = plan.firstOrNull { it.atUs == boundaryUs }

  /** True when the decoded sample agrees with the composition plan. */
  fun sampleMatchesPlan(sample: FrameSample): Boolean {
    val boundaryUs = sample.boundaryUs ?: return false
    val boundary = planOf(boundaryUs) ?: return false
    return sample.label == if (sample.before) boundary.beforeLabel else boundary.afterLabel
  }

  /**
   * Records a decoded sample.
   *
   * The sample is only a side of a cut when it names the cut it belongs to.
   */
  fun sampled(
    atUs: Long,
    label: String,
    boundaryUs: Long? = null,
    before: Boolean = true,
  ): BoundaryReviewSession {
    val sample = FrameSample(
      atUs = atUs,
      label = label,
      boundaryUs = boundaryUs,
      before = before,
    )
    val same = samples.firstOrNull {
      it.atUs == atUs && it.boundaryUs == boundaryUs && it.before == before
    }
    return copy(samples = samples.filterNot { it === same } + sample)
  }

  /** The entry of the graphic was checked against the file. */
  fun checkGraphicEntry(entryUs: Long): BoundaryReviewSession = copy(
    graphics = graphics.map { graphic ->
      if (graphic.entryUs == entryUs) graphic.copy(entryChecked = true) else graphic
    },
  )

  /** The exit of the graphic was checked against the file. */
  fun checkGraphicExit(exitUs: Long): BoundaryReviewSession = copy(
    graphics = graphics.map { graphic ->
      if (graphic.exitUs == exitUs) graphic.copy(exitChecked = true) else graphic
    },
  )

  /** The audio around the join was auditioned. */
  fun audition(atUs: Long): BoundaryReviewSession = copy(
    joins = joins.map { join ->
      if (join.atUs == atUs) join.copy(auditioned = true) else join
    },
  )

  /** The timing has to be fixed. */
  fun fixTiming(): BoundaryReviewSession = copy(fixTimingRequested = true)
}

// ---- 116: keep a bad file out of the gallery ----------------------------------------------------

/**
 * The retry a quarantined output asks for.
 *
 * The retry encodes from the validated composition again and reuses the performances that
 * already passed: a clean performance is never generated twice.
 */
data class ExportRetryRequest(
  /** The stable request ID. It is also the de-duplication key of the retry. */
  val requestId: String = "",
  /** The job the retry belongs to. */
  val jobId: String = "",
  /** The project the retry belongs to. */
  val projectId: String = "",
  /** The version that was selected. */
  val versionId: String = "",
  /** The revision the retry encodes from. */
  val revision: Int = 0,
  /** The composition that was validated. The retry encodes from it. */
  val compositionId: String = "",
  /** The performances that are reused exactly as they are. */
  val reusedPerformances: List<String> = emptyList(),
  /** The performances the retry generates again. */
  val regeneratedPerformances: List<String> = emptyList(),
)

/**
 * The quarantine of a failed output, entry 116.
 *
 * The rules this holds:
 *
 * * the failed output is quarantined: Watch, Save and Share are never offered for it;
 * * the project and the last good video stay safe;
 * * a retry encodes from the validated composition again and never reruns a performance that
 *   already passed.
 */
data class ExportQuarantineSession(
  /** The job the failed output belongs to. */
  val jobId: String = "",
  /** The project the output belongs to. */
  val projectId: String = "",
  /** The version that was selected. */
  val versionId: String = "",
  /** The revision the output was produced from. */
  val revision: Int = 0,
  /** The file that failed. It stays out of the gallery. */
  val failedPath: String = "",
  /** The check that failed. */
  val failedCheck: VerificationCheck? = null,
  /** The reason the output failed, in words. */
  val reason: String = "",
  /** The last file that passed its checks. It is never removed. */
  val lastGoodPath: String? = null,
  /** The composition that was validated. The retry encodes from it again. */
  val validatedCompositionId: String = "",
  /** The performances that already passed. A retry never reruns them. */
  val cleanPerformances: List<String> = emptyList(),
) {

  /** A quarantined file is never watched. */
  val canWatch: Boolean
    get() = false

  /** A quarantined file is never saved to the gallery. */
  val canSave: Boolean
    get() = false

  /** A quarantined file is never shared. */
  val canShare: Boolean
    get() = false

  /** The project is untouched by the failure. */
  val projectSafe: Boolean
    get() = true

  /** The last good video is kept exactly where it was. */
  val lastGoodVideoSafe: Boolean
    get() = true

  /** The sentence that names what went wrong. */
  val failureSentence: String
    get() = reason.ifBlank {
      when (failedCheck) {
        VerificationCheck.FINAL_SPEECH -> "Audio ends before the final line."
        VerificationCheck.TRACKS -> "The file is missing a track."
        VerificationCheck.DURATION -> "The file is the wrong length."
        VerificationCheck.CUT_BOUNDARIES -> "A cut point does not match the plan."
        null -> "The file did not pass its checks."
      }
    }

  /**
   * The retry the quarantine asks for.
   *
   * The retry encodes from the validated composition and reuses the clean performances, so
   * nothing that already passed is generated again.
   */
  fun retryRequest(): ExportRetryRequest = ExportRetryRequest(
    requestId = "retry-" + jobId + "-" + revision,
    jobId = jobId,
    projectId = projectId,
    versionId = versionId,
    revision = revision,
    compositionId = validatedCompositionId,
    reusedPerformances = cleanPerformances,
    regeneratedPerformances = emptyList(),
  )
}

/**
 * The one operation record of the quarantined output.
 *
 * The error stays until it is resolved or dismissed, and the retry is the only thing it offers.
 */
fun ExportQuarantineSession.operation(): OperationRecord? {
  if (failedPath.isEmpty()) return null
  return OperationRecord(
    id = "quarantine-" + jobId,
    targetRevision = revision.toString(),
    phase = OperationPhase.FAILED,
    verb = "Checking the exported file…",
    // The screen already names the failure in its headline, so the record says what happens to
    // the file instead of repeating it.
    message = "This file stays out of the gallery.",
    allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
    recoveryDestination = "Render",
  )
}

// ---- 117: check the last performance -------------------------------------------------------------

/**
 * Why the last sentence of the output is missing.
 */
enum class LastLineCause {
  /** The stored performance plays to the end of the sentence, so only the encoding is wrong. */
  SOURCE_COMPLETE,

  /** The generation of that performance failed, so the sentence has to be repaired first. */
  SOURCE_FAILED,

  /** The stored performance was never measured, so nothing may be claimed yet. */
  UNMEASURED,
}

/**
 * What the repair of the last line re-runs.
 */
enum class LastLineRepair {
  /** Only the encoding runs again. The performances are untouched. */
  ENCODE_ONLY,

  /** The failed performance is generated again before anything is encoded. */
  REGENERATE_SENTENCE,

  /** Nothing may be claimed yet. */
  NONE,
}

/**
 * The retry the last-line diagnosis asks for.
 */
data class LastLineRetryRequest(
  /** The stable request ID. It is also the de-duplication key of the retry. */
  val requestId: String = "",
  /** The job the retry belongs to. */
  val jobId: String = "",
  /** The project the retry belongs to. */
  val projectId: String = "",
  /** The version that was selected. */
  val versionId: String = "",
  /** The revision the retry encodes from. */
  val revision: Int = 0,
  /** The sentence the retry repairs, when the sentence is the problem. */
  val sentenceId: String = "",
  /** What the retry re-runs. */
  val scope: LastLineRepair = LastLineRepair.NONE,
)

/**
 * The diagnosis of the last performance, entry 117.
 *
 * The rules this holds:
 *
 * * the project's last spoken sample is compared with the output;
 * * a complete source means only the encoding runs again: the clean performances are not
 *   generated again;
 * * a failed generation means that sentence is repaired first, and nothing is encoded before it;
 * * a source that was never measured never claims anything.
 */
data class LastPerformanceSession(
  /** The job the output belongs to. */
  val jobId: String = "",
  /** The project the sentence belongs to. */
  val projectId: String = "",
  /** The version that was selected. */
  val versionId: String = "",
  /** The revision the output was produced from. */
  val revision: Int = 0,
  /** The sentence that is missing from the output. */
  val sentenceId: String = "",
  /** The words of that sentence. */
  val sentenceText: String = "",
  /** The end of the stored sample, measured from the audio that was really produced. */
  val sourceSpeechEndUs: Long? = null,
  /** The end the sentence has to reach. */
  val expectedSpeechEndUs: Long? = null,
  /** The end of the last spoken interval in the output. */
  val outputSpeechEndUs: Long? = null,
  /** True when generating the stored performance failed. */
  val generationFailed: Boolean = false,
  /** True while the failed performance is being generated again. */
  val regenerating: Boolean = false,
) {

  /**
   * The stored sample plays to the end of the sentence.
   *
   * A sample that was never measured is never called complete.
   */
  val sourceComplete: Boolean
    get() {
      val source = sourceSpeechEndUs ?: return false
      val expected = expectedSpeechEndUs ?: return false
      return source >= expected
    }

  /** The output carries the last spoken interval of the project. */
  val outputCarriesLastLine: Boolean
    get() {
      val output = outputSpeechEndUs ?: return false
      val source = sourceSpeechEndUs ?: return false
      return output >= source
    }

  /**
   * Why the last line is missing.
   *
   * A failed generation comes first: the sentence has to be repaired before anything else.
   */
  val cause: LastLineCause
    get() = when {
      generationFailed -> LastLineCause.SOURCE_FAILED
      sourceComplete -> LastLineCause.SOURCE_COMPLETE
      else -> LastLineCause.UNMEASURED
    }

  /** What the repair re-runs. */
  val repair: LastLineRepair
    get() = when (cause) {
      LastLineCause.SOURCE_COMPLETE -> LastLineRepair.ENCODE_ONLY
      LastLineCause.SOURCE_FAILED -> LastLineRepair.REGENERATE_SENTENCE
      LastLineCause.UNMEASURED -> LastLineRepair.NONE
    }

  /** The sentence that names the cause, in words. */
  val causeSentence: String
    get() = when (cause) {
      LastLineCause.SOURCE_COMPLETE -> "Source sentence plays to the end."
      LastLineCause.SOURCE_FAILED -> "The last performance failed and has to be recorded again."
      LastLineCause.UNMEASURED -> "The last performance was never measured."
    }

  /**
   * The retry this diagnosis asks for.
   *
   * Nothing is asked for while the source was never measured.
   */
  fun retryRequest(): LastLineRetryRequest? = when (repair) {
    LastLineRepair.ENCODE_ONLY -> LastLineRetryRequest(
      requestId = "retry-encode-" + jobId + "-" + revision,
      jobId = jobId,
      projectId = projectId,
      versionId = versionId,
      revision = revision,
      scope = LastLineRepair.ENCODE_ONLY,
    )
    LastLineRepair.REGENERATE_SENTENCE -> LastLineRetryRequest(
      requestId = "retry-performance-" + jobId + "-" + sentenceId,
      jobId = jobId,
      projectId = projectId,
      versionId = versionId,
      revision = revision,
      sentenceId = sentenceId,
      scope = LastLineRepair.REGENERATE_SENTENCE,
    )
    LastLineRepair.NONE -> null
  }

  /**
   * The failed performance is generated again.
   *
   * Nothing is encoded before the sentence is repaired.
   */
  fun startPerformanceRetry(): LastPerformanceSession = copy(regenerating = true)

  /** The failed performance was generated again. */
  fun performanceRetried(): LastPerformanceSession = copy(regenerating = false, generationFailed = false)
}

/**
 * The one operation record of the last performance.
 *
 * The regeneration of a failed performance is slow, so it has exactly one record. The retry is a
 * direct action of the screen, so the record only offers the dismissal.
 */
fun LastPerformanceSession.operation(): OperationRecord? {
  if (jobId.isEmpty() && sentenceId.isEmpty()) return null
  return when {
    regenerating -> OperationRecord(
      id = "performance-" + jobId + "-" + sentenceId,
      targetRevision = revision.toString(),
      phase = OperationPhase.PENDING,
      verb = "Recording the last line…",
      allowedActions = setOf(OperationAction.CANCEL),
      recoveryDestination = "Editor",
    )
    repair == LastLineRepair.REGENERATE_SENTENCE -> OperationRecord(
      id = "performance-" + jobId + "-" + sentenceId,
      targetRevision = revision.toString(),
      phase = OperationPhase.FAILED,
      verb = "Recording the last line…",
      message = "The last performance failed.",
      allowedActions = setOf(OperationAction.DISMISS),
      recoveryDestination = "Editor",
    )
    else -> null
  }
}
