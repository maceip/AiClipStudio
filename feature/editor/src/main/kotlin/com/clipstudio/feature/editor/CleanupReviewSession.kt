package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord

/**
 * The cleanup review rules of entries 095 to 107.
 *
 * Everything in this file is pure and framework free. It holds the rules and nothing else:
 *
 * * no audio engine is started here,
 * * no analysis engine runs here,
 * * no encode happens here.
 *
 * The models hold state and durable records only: proposals, the revisions they were resolved
 * against, measured ranges, receipts, transactions and history entries. The screens read these
 * models and turn intents into the real work. That boundary is deliberate: the rules in this
 * file are reviewable on their own, and the real playback, analysis and write paths are still to
 * be wired.
 */

// ---- shared labels ------------------------------------------------------------------------------

/**
 * The position of something in the project, as `m:ss.t`.
 *
 * The label is derived from a measured time, never from a position a model supplied.
 */
fun positionLabel(us: Long): String {
  val tenths = (us.coerceAtLeast(0L)) / 100_000L
  val seconds = (tenths / 10L) % 60L
  val minutes = (tenths / 10L) / 60L
  return minutes.toString() + ":" + seconds.toString().padStart(2, '0') + "." + (tenths % 10L)
}

/**
 * The length of something, as `0.8 s`.
 *
 * The label is derived from a measured length, never from a length a model supplied.
 */
fun durationLabel(us: Long): String {
  val tenths = (us.coerceAtLeast(0L)) / 100_000L
  return (tenths / 10L).toString() + "." + (tenths % 10L) + " s"
}

// ---- 095: review before cutting ------------------------------------------------------------------

/** What kind of change a cleanup proposal suggests. */
enum class CleanupProposalKind {
  /** A pause that could be shorter. */
  PAUSE,

  /** Two takes that may say the same thing. */
  SIMILAR_TAKES,

  /** A moment that may be a false start. */
  FALSE_START,

  /** A change a person made by hand. */
  MANUAL_EDIT,
}

/**
 * One suggestion in the cleanup review.
 *
 * The rules this holds:
 *
 * * a proposal never changes the project by itself: it becomes an accepted change only on
 *   Apply;
 * * the confidence never preselects a proposal;
 * * a proposal knows the revision it was resolved against, so it is resolved again when the
 *   project moves on.
 */
data class CleanupProposal(
  /** The stable id of this proposal. */
  val id: String = "proposal-1",
  /** The words that name the proposal, for example "Pause 0.8 s". */
  val title: String = "",
  /** What kind of change this proposal suggests. */
  val kind: CleanupProposalKind = CleanupProposalKind.PAUSE,
  /** Whether a person or an assistant proposed it. */
  val proposedBy: EditActor = EditActor.ASSISTANT,
  /** Where the proposal sits in the project. */
  val atUs: Long = 0L,
  /** How sure the engine is, from 0f to 1f. It never preselects the proposal. */
  val confidence: Float = 0f,
  /** The project revision this proposal was resolved against. */
  val sourceRevision: Int = 0,
  /** The range the proposal covers, when it covers one. */
  val range: TimeRange? = null,
  /** True when the proposal touches a difference that may never be removed. */
  val protectedDifference: Boolean = false,
)

/** Where the audition of a proposal in context stands. */
enum class CleanupAuditionStage {
  /** Nothing is being auditioned. */
  IDLE,

  /** The preview is being prepared. */
  LOADING,

  /** The proposal can be heard in context. */
  READY,

  /** The preview could not be prepared. */
  FAILED,
}

/**
 * The cleanup review: every proposal of one project revision, and what the person did with it.
 *
 * The rules this holds:
 *
 * * nothing starts selected, whatever the confidence of a proposal;
 * * a protected difference is never selectable;
 * * a dismissal is tied to the revision it was made against and does not survive a revision
 *   change;
 * * auditioning a proposal changes nothing in the project.
 */
data class CleanupReviewSession(
  /** The project this review belongs to. */
  val projectId: String = "",
  /** The project revision the review is showing. */
  val revision: Int = 0,
  /** Every proposal of this revision, proposals and manual edits side by side. */
  val proposals: List<CleanupProposal> = emptyList(),
  /** The proposals the person selected. It starts empty. */
  val selectedIds: Set<String> = emptySet(),
  /** The revision a dismissal was made against, keyed by proposal id. */
  val dismissals: Map<String, Int> = emptyMap(),
  /** The proposal that is being auditioned in context. */
  val auditionedId: String? = null,
  /** Where the audition stands. */
  val auditionStage: CleanupAuditionStage = CleanupAuditionStage.IDLE,
) {

  /** The proposals a person still sees. */
  val visibleProposals: List<CleanupProposal>
    get() = proposals.filter { !isDismissed(it) }

  /**
   * A dismissal is tied to the revision it was made against.
   *
   * When the project moves to another revision the dismissal no longer applies, so the proposal
   * is resolved again instead of staying hidden by an old decision.
   */
  fun isDismissed(proposal: CleanupProposal): Boolean = dismissals[proposal.id] == revision

  /** A proposal from another revision must be resolved again before it is used. */
  fun isStale(proposal: CleanupProposal): Boolean = proposal.sourceRevision != revision

  /** Nothing is selected when the review opens, whatever the confidence. */
  val nothingSelected: Boolean
    get() = selectedIds.isEmpty()

  /** The proposals a person may select. A protected difference is never one of them. */
  val selectableProposals: List<CleanupProposal>
    get() = visibleProposals.filter { !it.protectedDifference && !isStale(it) }

  /** The proposal that is being auditioned in context. */
  val auditionedProposal: CleanupProposal?
    get() = auditionedId?.let { id -> proposals.firstOrNull { it.id == id } }

  /**
   * The review never applies anything.
   *
   * The applied revision lives in the batch session, so a review that is left, dismissed or
   * rejected leaves the project exactly as it was.
   */
  val appliedRevision: Int?
    get() = null

  /**
   * The person selects a proposal.
   *
   * A protected difference, a stale proposal and a dismissed proposal are never selected.
   */
  fun select(id: String): CleanupReviewSession {
    val proposal = proposals.firstOrNull { it.id == id } ?: return this
    if (proposal.protectedDifference || isStale(proposal) || isDismissed(proposal)) return this
    return copy(selectedIds = selectedIds + id)
  }

  /** The person deselects a proposal. */
  fun deselect(id: String): CleanupReviewSession = copy(selectedIds = selectedIds - id)

  /**
   * The person dismisses a proposal.
   *
   * The dismissal is kept with the revision it was made against, so it does not survive a
   * revision change. Dismissing changes nothing in the project.
   */
  fun dismiss(id: String): CleanupReviewSession {
    val proposal = proposals.firstOrNull { it.id == id } ?: return this
    return copy(
      dismissals = dismissals + (id to revision),
      selectedIds = selectedIds - id,
    )
  }

  /**
   * The person auditions a proposal in context.
   *
   * Auditioning never changes the project.
   */
  fun audition(id: String): CleanupReviewSession {
    val proposal = proposals.firstOrNull { it.id == id } ?: return this
    if (isDismissed(proposal)) return this
    return copy(auditionedId = id, auditionStage = CleanupAuditionStage.LOADING)
  }

  /** The preview of the audition is ready. Nothing was applied. */
  fun auditionReady(): CleanupReviewSession = copy(auditionStage = CleanupAuditionStage.READY)

  /** The preview of the audition could not be prepared. Nothing was applied. */
  fun auditionFailed(): CleanupReviewSession = copy(auditionStage = CleanupAuditionStage.FAILED)

  /**
   * The person keeps everything.
   *
   * The selection is dropped and the project stays exactly as it was.
   */
  fun keepEverything(): CleanupReviewSession = copy(selectedIds = emptySet())
}

/**
 * The one operation record of the audition.
 *
 * A slow action has exactly one presenter, and the error stays until it is resolved or dismissed.
 */
fun CleanupReviewSession.auditionOperation(): OperationRecord? {
  val proposal = auditionedProposal ?: return null
  val requestId = "audition-" + proposal.id
  return when (auditionStage) {
    CleanupAuditionStage.IDLE -> null
    CleanupAuditionStage.LOADING -> OperationRecord(
      id = requestId,
      targetRevision = revision.toString(),
      phase = OperationPhase.PENDING,
      verb = "Auditioning the proposal…",
      allowedActions = setOf(OperationAction.CANCEL),
    )
    CleanupAuditionStage.READY -> OperationRecord(
      id = requestId,
      targetRevision = revision.toString(),
      phase = OperationPhase.READY,
      verb = "Auditioning the proposal…",
      message = "The proposal is heard in context. Nothing is applied.",
    )
    CleanupAuditionStage.FAILED -> OperationRecord(
      id = requestId,
      targetRevision = revision.toString(),
      phase = OperationPhase.FAILED,
      verb = "Auditioning the proposal…",
      message = "The preview could not be prepared. Nothing is applied.",
      allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
    )
  }
}

// ---- 096: leave room to breathe ------------------------------------------------------------------

/**
 * A suggestion to shorten one pause.
 *
 * The rules this holds:
 *
 * * the shortening never reaches into the speech on either side of the pause;
 * * the picture has to be checked before a pause is shortened;
 * * quiet footage may still be meaningful, so a long pause is not a fault by itself;
 * * the lengths are the timings of this recording, never a threshold the app applies elsewhere.
 */
data class PauseTighteningProposal(
  /** The stable id of this proposal. */
  val id: String = "pause",
  /** How long the pause is now. */
  val originalLengthUs: Long = 800_000L,
  /** How long the pause would be. */
  val proposedLengthUs: Long = 300_000L,
  /** How much speech comes before the pause. */
  val speechBeforeUs: Long = 0L,
  /** How much speech comes after the pause. */
  val speechAfterUs: Long = 0L,
  /** True when the picture moves while the pause is shortened. */
  val visualMotionNearby: Boolean = false,
  /** True when the quiet part still carries meaning. */
  val meaningfulQuietFootage: Boolean = false,
) {

  /** The time the shortening saves. */
  val savedUs: Long
    get() = (originalLengthUs - proposedLengthUs).coerceAtLeast(0L)

  /** True when the pause really gets shorter. */
  val shortens: Boolean
    get() = proposedLengthUs < originalLengthUs

  /**
   * True when the shortening stays inside the pause.
   *
   * The speech on either side is never touched: a length outside the pause would reach into it.
   */
  val speechOnBothSidesProtected: Boolean
    get() = proposedLengthUs in 0L..originalLengthUs

  /**
   * These numbers are the timings of this recording.
   *
   * They are an example, never a universal threshold the app applies to any other pause.
   */
  val universalThreshold: Boolean
    get() = false

  /** True when the pause may be shortened at all. */
  val mayShorten: Boolean
    get() = !meaningfulQuietFootage && shortens && speechOnBothSidesProtected
}

/**
 * The review of one pause tightening.
 *
 * The rules this holds:
 *
 * * the visual motion is checked before the pause is shortened;
 * * keeping the pause leaves the project untouched;
 * * a chosen length never reaches into the speech on either side.
 */
data class PauseTighteningSession(
  /** The proposal under review. */
  val proposal: PauseTighteningProposal = PauseTighteningProposal(),
  /** True once the picture around the pause has been checked. */
  val visualMotionChecked: Boolean = false,
  /** True once the person kept the original pause. */
  val keptOriginal: Boolean = false,
  /** The join preview is open. Nothing is applied yet. */
  val previewingJoin: Boolean = false,
) {

  /** The time the proposal saves. */
  val savedUs: Long
    get() = proposal.savedUs

  /** The pause may be applied only when the picture was checked and the pause really shortens. */
  val canApply: Boolean
    get() = visualMotionChecked && !keptOriginal && proposal.mayShorten

  /** The person checks the visual motion around the pause. */
  fun checkVisualMotion(): PauseTighteningSession = copy(visualMotionChecked = true)

  /**
   * The person keeps the original pause.
   *
   * The proposal saves nothing then, and the project stays as it was.
   */
  fun keepPause(): PauseTighteningSession = copy(
    keptOriginal = true,
    proposal = proposal.copy(proposedLengthUs = proposal.originalLengthUs),
  )

  /**
   * The person chooses another length.
   *
   * The length stays inside the original pause, so the speech on either side is never touched.
   */
  fun changeLength(lengthUs: Long): PauseTighteningSession = copy(
    keptOriginal = false,
    proposal = proposal.copy(proposedLengthUs = lengthUs.coerceIn(0L, proposal.originalLengthUs)),
  )

  /** The person opens the join preview. Nothing is applied yet. */
  fun previewJoin(): PauseTighteningSession = copy(previewingJoin = true)
}

// ---- 097: listen on both sides ------------------------------------------------------------------

/**
 * The preview of one join: the place where a pause is tightened and the narration moves.
 *
 * The rules this holds:
 *
 * * the preview loops one second before and one second after the edit;
 * * both original boundaries are kept, so the change can be restored;
 * * nothing is committed until Apply.
 */
data class JoinPreviewSession(
  /** The proposal this join belongs to. */
  val proposalId: String = "pause",
  /** The range the join covers before the change. */
  val originalRange: TimeRange = TimeRange(2_200_000L, 5_000_000L),
  /** The range the join covers after the change. */
  val proposedRange: TimeRange = TimeRange(2_200_000L, 4_500_000L),
  /** How long the pause was. */
  val originalPauseUs: Long = 800_000L,
  /** How long the pause becomes. */
  val proposedPauseUs: Long = 300_000L,
  /** The boundary before the change, kept for Restore. */
  val originalStartBoundaryUs: Long = 2_200_000L,
  /** The boundary after the change, kept for Restore. */
  val originalEndBoundaryUs: Long = 5_000_000L,
  /** True once the cut was applied. */
  val committed: Boolean = false,
  /** The request of the applied cut. A repeated Apply reuses it. */
  val appliedRequestId: String? = null,
) {

  /** The loop covers one second before and one second after the edit. */
  val loopRange: TimeRange
    get() = TimeRange(
      proposedRange.startUs - LOOP_MARGIN_US,
      proposedRange.endUs + LOOP_MARGIN_US,
    )

  /** The time the cut saves. */
  val savedUs: Long
    get() = (originalPauseUs - proposedPauseUs).coerceAtLeast(0L)

  /** The narration after the pause moves earlier by the time that was saved. */
  val narrationShiftUs: Long
    get() = -savedUs

  /** Both original boundaries are kept, so the change can be restored. */
  val restoreBoundaries: List<Long>
    get() = listOf(originalStartBoundaryUs, originalEndBoundaryUs)

  /** Nothing is applied until Apply. */
  val applied: Boolean
    get() = committed

  /** The cut is applied. The request is kept, so a repeated Apply reuses it. */
  fun applyCut(): JoinPreviewSession = copy(
    committed = true,
    appliedRequestId = "apply-" + proposalId,
  )

  /** The person keeps the original. Nothing was applied. */
  fun keepOriginal(): JoinPreviewSession = copy(committed = false, appliedRequestId = null)

  companion object {
    /** The preview loops one second before and one second after the edit. */
    const val LOOP_MARGIN_US: Long = 1_000_000L

    /** Builds the join preview of a pause tightening. */
    fun of(
      proposalId: String,
      range: TimeRange,
      originalPauseUs: Long,
      proposedPauseUs: Long,
    ): JoinPreviewSession {
      val saved = (originalPauseUs - proposedPauseUs).coerceAtLeast(0L)
      return JoinPreviewSession(
        proposalId = proposalId,
        originalRange = range,
        proposedRange = TimeRange(
          range.startUs,
          (range.endUs - saved).coerceAtLeast(range.startUs),
        ),
        originalPauseUs = originalPauseUs,
        proposedPauseUs = proposedPauseUs,
        originalStartBoundaryUs = range.startUs,
        originalEndBoundaryUs = range.endUs,
      )
    }
  }
}

// ---- 098: see the saved change ------------------------------------------------------------------

/**
 * The stored record of one saved cleanup change.
 *
 * The rules this holds:
 *
 * * a saved change carries the revision it produced and the transaction an Undo targets;
 * * the undo target is stored with the change, so reopening the project never erases it;
 * * the confirmation the person reads comes from this stored record, not from a message that
 *   happened to be on screen.
 */
data class SavedChangeReceipt(
  /** The request that produced the change. A repeated Apply reuses it. */
  val requestId: String = "apply-pause",
  /** The transaction of the change. */
  val transactionId: String = "tx-cleanup-1",
  /** The project the change belongs to. */
  val projectId: String = "",
  /** The revision before the change. */
  val previousRevision: Int = 0,
  /** The revision the change produced. */
  val resultingRevision: Int = 1,
  /** How long the project was. */
  val durationBeforeUs: Long = 24_000_000L,
  /** How long the project is now. */
  val durationAfterUs: Long = 23_500_000L,
  /** The silence the change removed. */
  val removedSilenceUs: Long = 500_000L,
  /** True when the source recording is still there. */
  val sourceRecordingRetained: Boolean = true,
  /** The transaction an Undo targets. It is stored with the change. */
  val undoTargetId: String = "tx-cleanup-1",
  /** The ids the change affected. */
  val affectedIds: List<String> = emptyList(),
  /** The media the change preserved. */
  val preservedMediaIds: List<String> = emptyList(),
) {

  /** The undo target survives a reopen because it is stored with the change. */
  val undoTargetSurvivesReopen: Boolean
    get() = undoTargetId.isNotBlank()

  /** The confirmation comes from the stored change, not from a transient message. */
  val confirmation: String
    get() = durationLabel(durationBeforeUs) + " → " + durationLabel(durationAfterUs)
}

/**
 * The surface of one saved change.
 *
 * The rules this holds:
 *
 * * reopening the project keeps the stored change and its undo target;
 * * restoring the pause asks for the undo, it is not a second edit.
 */
data class SavedChangeSession(
  /** The stored change. */
  val receipt: SavedChangeReceipt? = null,
  /** True once the person asked to restore the pause. */
  val restoreRequested: Boolean = false,
) {

  /** Reopening the project keeps the stored change and its undo target. */
  fun reopen(): SavedChangeSession = copy(receipt = receipt)

  /** The person asks to restore the pause. */
  fun requestRestore(): SavedChangeSession = copy(restoreRequested = true)
}

// ---- 099 and 100: protect a factual change and catch a changed meaning ---------------------------

/** The kind of difference between two performances. */
enum class CleanupDifferenceKind {
  /** A number the two statements do not share. */
  NUMBER,

  /** A name the two statements do not share. */
  NAME,

  /** A negation one statement has and the other does not. */
  NEGATION,
}

/** One difference between two performances that may never be removed silently. */
data class DifferenceFinding(
  /** What kind of difference this is. */
  val kind: CleanupDifferenceKind,
  /** What the first statement says. */
  val leftValue: String,
  /** What the second statement says. */
  val rightValue: String,
)

/** What the guard concludes about two performances. */
enum class DifferenceVerdict {
  /** Both performances are kept. The guard never says which one is true. */
  BOTH_KEPT,
}

/**
 * One performance of the same sentence.
 *
 * The rules this holds:
 *
 * * the words come from the transcript;
 * * the alignment is only reliable when it was measured from real audio;
 * * the semantic support is only available when the engine can compare the meaning.
 */
data class TakeStatement(
  /** The stable id of this take. */
  val takeId: String = "take-1",
  /** How the take is named on screen, for example "Take 1" or "Maya". */
  val label: String = "Take 1",
  /** The words the take says. */
  val text: String = "",
  /** The name of the speaker, when the take has one. */
  val speakerName: String? = null,
  /** True when the words of this take are aligned to real audio. */
  val alignmentReliable: Boolean = false,
  /** True when the engine can compare the meaning of the two texts. */
  val semanticSupportAvailable: Boolean = false,
)

/**
 * The guard that compares two performances before either one may be called a duplicate.
 *
 * The rules this holds:
 *
 * * numbers, names and negations are compared separately;
 * * the guard never infers which statement is true from timing or order;
 * * the only conclusion it can reach is that both performances are kept;
 * * without reliable alignment on both sides and without semantic support only an exact match
 *   may be called a duplicate;
 * * neither performance is ever removed automatically.
 */
data class DifferenceGuard(
  /** The first performance. */
  val left: TakeStatement = TakeStatement(),
  /** The second performance. */
  val right: TakeStatement = TakeStatement(),
) {

  /** The numbers the first statement says. */
  val leftNumbers: List<String>
    get() = numbersIn(left.text)

  /** The numbers the second statement says. */
  val rightNumbers: List<String>
    get() = numbersIn(right.text)

  /** The names the first statement mentions. */
  val leftNames: List<String>
    get() = namesIn(left)

  /** The names the second statement mentions. */
  val rightNames: List<String>
    get() = namesIn(right)

  /** The difference in numbers, when the two statements do not share their numbers. */
  val numberDifference: DifferenceFinding?
    get() = if (leftNumbers == rightNumbers) {
      null
    } else {
      DifferenceFinding(
        kind = CleanupDifferenceKind.NUMBER,
        leftValue = leftNumbers.joinToString(" "),
        rightValue = rightNumbers.joinToString(" "),
      )
    }

  /** The difference in names, when the two statements do not share their names. */
  val nameDifference: DifferenceFinding?
    get() = if (leftNames == rightNames) {
      null
    } else {
      DifferenceFinding(
        kind = CleanupDifferenceKind.NAME,
        leftValue = leftNames.joinToString(" "),
        rightValue = rightNames.joinToString(" "),
      )
    }

  /** The difference in negation, when one statement negates and the other does not. */
  val negationDifference: DifferenceFinding?
    get() = if (hasNegation(left.text) == hasNegation(right.text)) {
      null
    } else {
      DifferenceFinding(
        kind = CleanupDifferenceKind.NEGATION,
        leftValue = left.text,
        rightValue = right.text,
      )
    }

  /** Every difference, with the numbers, the names and the negation kept apart. */
  val differences: List<DifferenceFinding>
    get() = listOfNotNull(numberDifference, nameDifference, negationDifference)

  /** True when a difference may never be removed silently. */
  val hasProtectedDifference: Boolean
    get() = differences.isNotEmpty()

  /** True when the two statements say exactly the same words. */
  val exactMatch: Boolean
    get() = normalizedText(left.text) == normalizedText(right.text)

  /** True when both sides are aligned to real audio. */
  val alignmentComparable: Boolean
    get() = left.alignmentReliable && right.alignmentReliable

  /** True when the engine can compare the meaning of the two texts. */
  val semanticSupportAvailable: Boolean
    get() = left.semanticSupportAvailable || right.semanticSupportAvailable

  /**
   * True when this pair may be proposed as a duplicate.
   *
   * Without reliable alignment on both sides and without semantic support only an exact match
   * may be called a duplicate. A protected difference always forbids it.
   */
  val maySuggestDuplicate: Boolean
    get() = !hasProtectedDifference && (exactMatch || (alignmentComparable && semanticSupportAvailable))

  /** The only conclusion the guard can reach. */
  val verdict: DifferenceVerdict
    get() = DifferenceVerdict.BOTH_KEPT

  /** Both performances are kept. */
  val bothKept: Boolean
    get() = true

  /** Neither performance is ever removed automatically. */
  val autoDeleteAllowed: Boolean
    get() = false
}

/**
 * The sentence that names the differences the guard found.
 *
 * The numbers, the names and the negation are named apart, so a person sees which part of the
 * statement differs.
 */
fun differenceSentence(guard: DifferenceGuard): String = when {
  guard.nameDifference != null && guard.negationDifference != null -> "Name and negation differ."
  guard.numberDifference != null && guard.nameDifference != null -> "Number and name differ."
  guard.numberDifference != null && guard.negationDifference != null -> "Number and negation differ."
  guard.numberDifference != null -> "Different numbers."
  guard.nameDifference != null -> "Different names."
  guard.negationDifference != null -> "One statement negates."
  else -> "The same words."
}

private val NUMBER_PATTERN = Regex("\\d+(?:[.,]\\d+)?")

/** The numbers a text says, in the order they appear. */
fun numbersIn(text: String): List<String> = NUMBER_PATTERN.findAll(text).map { it.value }.toList()

private val NEGATION_WORDS = setOf("not", "never", "cannot", "no", "none", "neither", "nor")

/** True when a text carries a negation. */
fun hasNegation(text: String): Boolean {
  val words = text.lowercase().split(Regex("[^a-z']+")).filter { it.isNotEmpty() }
  return words.any { word -> word in NEGATION_WORDS || word.endsWith("n't") }
}

/** The names a statement mentions: its speaker and the names inside the words. */
fun namesIn(statement: TakeStatement): List<String> {
  val speaker = statement.speakerName?.let { listOf(it) } ?: emptyList()
  val spoken = statement.text
    .split(Regex("\\s+"))
    .drop(1)
    .map { word -> word.trim('.', ',', '!', '?', '"', '\'') }
    .filter { word -> word.isNotEmpty() && word.first().isLetter() && word.first().isUpperCase() }
  return (speaker + spoken).distinct()
}

private fun normalizedText(text: String): String =
  text.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

// ---- 101, 102 and 103: approve, read and keep a cleanup batch ------------------------------------

/**
 * One change that may be part of a cleanup batch.
 *
 * The rules this holds:
 *
 * * a protected difference is never part of a batch;
 * * the range is measured, never a position a model supplied.
 */
data class CleanupCandidate(
  /** The stable id of this candidate. */
  val id: String = "candidate-1",
  /** The words that name the candidate, for example "Pause 0.8 s". */
  val title: String = "",
  /** What kind of change this candidate is. */
  val kind: CleanupProposalKind = CleanupProposalKind.PAUSE,
  /** The range the candidate removes. */
  val range: TimeRange = TimeRange(0L, 0L),
  /** The time the candidate removes. */
  val savedUs: Long = 0L,
  /** True when the candidate touches a difference that may never be removed. */
  val protectedDifference: Boolean = false,
  /** The project revision this candidate was resolved against. */
  val sourceRevision: Int = 0,
  /** The words the removed range holds, in the source recording. */
  val sourceWords: List<String> = emptyList(),
  /** The time those words have in the source recording. */
  val sourceTimeUs: Long = 0L,
  /** The source the words come from. */
  val sourceAssetId: String? = null,
)

/**
 * The preview of a cleanup batch: what the whole selection does.
 *
 * The rules this holds:
 *
 * * the preview belongs to the revision it was made against;
 * * a project that moved on needs a fresh preview.
 */
data class CleanupBatchPreview(
  /** The request of this preview. A repeated Apply reuses it. */
  val requestId: String = "",
  /** The project the batch belongs to. */
  val projectId: String = "",
  /** The revision the preview was made against. */
  val revision: Int = 0,
  /** The candidates of the batch. */
  val selectedIds: List<String> = emptyList(),
  /** The total time the batch removes. */
  val totalRemovedUs: Long = 0L,
  /** The ranges the batch removes. */
  val removedRanges: List<TimeRange> = emptyList(),
  /** The media the batch preserves. */
  val preservedAssetIds: List<String> = emptyList(),
  /** The ids the batch affects. */
  val affectedIds: List<String> = emptyList(),
) {

  /** True when the project moved on and the preview has to be made again. */
  fun isStaleFor(currentRevision: Int): Boolean = revision != currentRevision
}

/** Where a cleanup batch commit stands. */
enum class CleanupBatchCommitState {
  /** The commit has not started. */
  NOT_STARTED,

  /** The commit is running. */
  COMMITTING,

  /** The whole batch landed. */
  COMMITTED,

  /** The commit was interrupted. Nothing of the batch is applied. */
  INTERRUPTED,
}

/**
 * The commit of a cleanup batch.
 *
 * The rules this holds:
 *
 * * the whole batch lands as one transaction, so one Undo reverses the whole group;
 * * a repeated tap reuses the same request and never writes a second transaction;
 * * an interrupted commit leaves nothing half applied.
 */
data class CleanupBatchCommit(
  /** The request of the commit. A repeated tap reuses it. */
  val requestId: String = "",
  /** The transaction of the group. */
  val transactionId: String = "",
  /** The project the batch belongs to. */
  val projectId: String = "",
  /** The revision before the commit. */
  val baseRevision: Int = 0,
  /** The revision the commit produced. It stays at the base revision until the batch lands. */
  val resultingRevision: Int = 0,
  /** The candidates of the batch. */
  val selectedIds: List<String> = emptyList(),
  /** The ranges the batch removes. */
  val removedRanges: List<TimeRange> = emptyList(),
  /** The total time the batch removes. */
  val totalRemovedUs: Long = 0L,
  /** The media the batch preserves. */
  val preservedAssetIds: List<String> = emptyList(),
  /** The ids the batch affects. */
  val affectedIds: List<String> = emptyList(),
  /** Where the commit stands. */
  val state: CleanupBatchCommitState = CleanupBatchCommitState.NOT_STARTED,
) {

  /** True when the whole batch landed. */
  val committed: Boolean
    get() = state == CleanupBatchCommitState.COMMITTED

  /** True when the commit was interrupted before it landed. */
  val interrupted: Boolean
    get() = state == CleanupBatchCommitState.INTERRUPTED

  /** Nothing of the batch is applied while the commit has not landed. */
  val nothingHalfApplied: Boolean
    get() = state != CleanupBatchCommitState.COMMITTED
}

/**
 * The cleanup batch: the candidates, the selection, the preview and the one commit.
 *
 * The rules this holds:
 *
 * * nothing starts selected;
 * * a protected difference is never selectable;
 * * overlapping ranges are resolved before the time savings are summed;
 * * the accepted set lands once, as one reversible transaction;
 * * a project that moved on needs a fresh preview.
 */
data class CleanupBatchSession(
  /** The project this batch belongs to. */
  val projectId: String = "",
  /** The revision the batch is showing. */
  val revision: Int = 0,
  /** Every candidate of this revision. */
  val candidates: List<CleanupCandidate> = emptyList(),
  /** The candidates the person selected. It starts empty. */
  val selectedIds: Set<String> = emptySet(),
  /** The preview of the selection. */
  val preview: CleanupBatchPreview? = null,
  /** The commit of the batch. */
  val commit: CleanupBatchCommit? = null,
  /** The history the batch writes into. */
  val history: CleanupHistory = CleanupHistory(),
) {

  /** The candidates a person may select. */
  val selectableCandidates: List<CleanupCandidate>
    get() = candidates.filter { !it.protectedDifference && it.sourceRevision == revision }

  /** The selected candidates. A protected difference is never one of them. */
  val selectedCandidates: List<CleanupCandidate>
    get() = candidates.filter { it.id in selectedIds && !it.protectedDifference }

  /** The selected ranges that overlap each other. */
  val overlappingPairs: List<Pair<CleanupCandidate, CleanupCandidate>>
    get() {
      val selected = selectedCandidates
      val pairs = mutableListOf<Pair<CleanupCandidate, CleanupCandidate>>()
      for (first in selected.indices) {
        for (second in first + 1 until selected.size) {
          if (selected[first].range.overlaps(selected[second].range)) {
            pairs += selected[first] to selected[second]
          }
        }
      }
      return pairs
    }

  /** Overlapping ranges must be resolved before the time savings are summed. */
  val requiresOverlapResolution: Boolean
    get() = overlappingPairs.isNotEmpty()

  /**
   * The time the selection removes.
   *
   * It stays unknown while overlapping ranges are unresolved, because the sum would count the
   * same time twice.
   */
  val totalSavedUs: Long?
    get() = if (requiresOverlapResolution) null else selectedCandidates.sumOf { it.savedUs }

  /** The media the batch preserves. The original recording stays available. */
  val preservedAssetIds: List<String>
    get() = candidates.mapNotNull { it.sourceAssetId }.distinct()

  /**
   * The person selects a candidate.
   *
   * A protected difference and a candidate from another revision are never selected. Selecting
   * invalidates the preview, because the preview belongs to the selection it was made for.
   */
  fun select(id: String): CleanupBatchSession {
    val candidate = candidates.firstOrNull { it.id == id } ?: return this
    if (candidate.protectedDifference || candidate.sourceRevision != revision) return this
    return copy(selectedIds = selectedIds + id, preview = null)
  }

  /** The person deselects a candidate. */
  fun deselect(id: String): CleanupBatchSession =
    copy(selectedIds = selectedIds - id, preview = null)

  /**
   * The person reviews the selection.
   *
   * Overlapping ranges are resolved first: until then there is nothing to preview, because the
   * time savings cannot be summed.
   */
  fun previewSelection(): CleanupBatchSession {
    if (requiresOverlapResolution) return copy(preview = null)
    val selected = selectedCandidates
    if (selected.isEmpty()) return copy(preview = null)
    val preview = CleanupBatchPreview(
      requestId = "batch-preview-" + projectId + "-r" + revision + "-" +
        selected.joinToString("-") { it.id },
      projectId = projectId,
      revision = revision,
      selectedIds = selected.map { it.id },
      totalRemovedUs = selected.sumOf { it.savedUs },
      removedRanges = selected.map { it.range },
      preservedAssetIds = preservedAssetIds,
      affectedIds = selected.map { it.id },
    )
    return copy(preview = preview)
  }

  /**
   * The person applies the accepted set.
   *
   * The whole set lands as one transaction. A repeated tap reuses the same request, so there is
   * one transaction and one revision change. A stale preview is refused: the project has to be
   * previewed again.
   */
  fun applySelected(): CleanupBatchSession {
    val current = preview ?: return this
    if (current.isStaleFor(revision)) return this
    if (requiresOverlapResolution) return this
    val running = commit
    if (running != null && running.requestId == current.requestId) return this
    val selected = selectedCandidates
    return copy(
      commit = CleanupBatchCommit(
        requestId = current.requestId,
        transactionId = "tx-cleanup-" + current.requestId,
        projectId = projectId,
        baseRevision = revision,
        resultingRevision = revision,
        selectedIds = current.selectedIds,
        removedRanges = current.removedRanges,
        totalRemovedUs = current.totalRemovedUs,
        preservedAssetIds = current.preservedAssetIds,
        affectedIds = current.affectedIds,
        state = CleanupBatchCommitState.COMMITTING,
      ),
    )
  }

  /**
   * The commit landed.
   *
   * One transaction, one revision change and one history entry. The whole group is recorded, so
   * one Undo reverses all of it.
   */
  fun completeCommit(): CleanupBatchSession {
    val running = commit ?: return this
    if (running.state != CleanupBatchCommitState.COMMITTING) return this
    val landed = running.copy(
      state = CleanupBatchCommitState.COMMITTED,
      resultingRevision = revision + 1,
    )
    val removed = selectedCandidates.map { candidate ->
      RemovedMaterial(
        id = candidate.id,
        range = candidate.range,
        sourceWords = candidate.sourceWords,
        sourceTimeUs = candidate.sourceTimeUs,
        sourceAssetId = candidate.sourceAssetId.orEmpty(),
        removedInTransactionId = landed.transactionId,
      )
    }
    return copy(
      revision = revision + 1,
      commit = landed,
      history = history.withAcceptedChange(
        transactionId = landed.transactionId,
        command = "Cleanup",
        previousRevision = landed.baseRevision,
        resultingRevision = landed.resultingRevision,
        affectedIds = landed.affectedIds,
        preservedMediaIds = landed.preservedAssetIds,
        removedMaterial = removed,
      ),
    )
  }

  /**
   * The commit was interrupted before it landed.
   *
   * Nothing of the batch is applied and nothing was written to the history: the revision stays
   * where it was and the whole group is written again on the next attempt.
   */
  fun interruptCommit(): CleanupBatchSession {
    val running = commit ?: return this
    if (running.state != CleanupBatchCommitState.COMMITTING) return this
    return copy(
      commit = running.copy(
        state = CleanupBatchCommitState.INTERRUPTED,
        resultingRevision = running.baseRevision,
      ),
    )
  }

  /**
   * The person undoes the whole group.
   *
   * One inverse restores every range of the batch, and the transaction of the batch stays in
   * the history.
   */
  fun undoGroup(): Pair<CleanupBatchSession, CleanupUndoOutcome> {
    val landed = commit ?: return this to CleanupUndoOutcome.NothingToUndo(history)
    val outcome = history.undo(landed.transactionId)
    return copy(history = outcome.history) to outcome
  }
}

/**
 * The one operation record of the batch commit.
 *
 * A slow action has exactly one presenter, and the error stays until it is resolved or dismissed.
 */
fun CleanupBatchSession.commitOperation(): OperationRecord? {
  val running = commit ?: return null
  return when (running.state) {
    CleanupBatchCommitState.NOT_STARTED -> null
    CleanupBatchCommitState.COMMITTING -> OperationRecord(
      id = running.requestId,
      targetRevision = running.baseRevision.toString(),
      phase = OperationPhase.PENDING,
      verb = "Applying the cleanup…",
      allowedActions = setOf(OperationAction.CANCEL),
    )
    CleanupBatchCommitState.COMMITTED -> OperationRecord(
      id = running.requestId,
      targetRevision = running.baseRevision.toString(),
      phase = OperationPhase.READY,
      verb = "Applying the cleanup…",
      message = "The cleanup landed as one reversible change.",
    )
    CleanupBatchCommitState.INTERRUPTED -> OperationRecord(
      id = running.requestId,
      targetRevision = running.baseRevision.toString(),
      phase = OperationPhase.FAILED,
      verb = "Applying the cleanup…",
      message = "The cleanup was interrupted. Nothing was applied.",
      allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
    )
  }
}

// ---- 104, 105, 106 and 107: history, receipts, removed material and undo -------------------------

/** What a history entry is. */
enum class CleanupHistoryKind {
  /** A suggestion. It was never applied. */
  SUGGESTION,

  /** An accepted change. It was applied and it can be undone. */
  ACCEPTED_CHANGE,
}

/**
 * A range that was removed from the project, and what it was taken from.
 *
 * The rules this holds:
 *
 * * the removed range keeps the words it held and the time they had in the source;
 * * the source media is never touched.
 */
data class RemovedMaterial(
  /** The stable id of this removed range. */
  val id: String = "removed-1",
  /** The removed range in project time. */
  val range: TimeRange = TimeRange(0L, 0L),
  /** The words the removed range held. */
  val sourceWords: List<String> = emptyList(),
  /** The time those words had in the source recording. */
  val sourceTimeUs: Long = 0L,
  /** The source the words came from. */
  val sourceAssetId: String = "",
  /** The transaction that removed it. */
  val removedInTransactionId: String = "",
) {

  /** The speech around the removed range, to be previewed in context. */
  val previewRange: TimeRange
    get() = TimeRange(sourceTimeUs - PREVIEW_MARGIN_US, sourceTimeUs + PREVIEW_MARGIN_US)

  /** The source recording is intact. */
  val sourceIntact: Boolean
    get() = sourceAssetId.isNotBlank()

  companion object {
    /** The speech around a removed range is previewed with a second on either side. */
    const val PREVIEW_MARGIN_US: Long = 1_000_000L
  }
}

/**
 * One entry of the project history.
 *
 * The rules this holds:
 *
 * * a suggestion and an accepted change are different entries;
 * * the entry names who proposed it;
 * * the entry carries the command, the revisions, the affected ids and the preserved media;
 * * an Undo targets the transaction of this entry, not the screen it was started from.
 */
data class CleanupHistoryEntry(
  /** The stable id of this entry. */
  val id: String = "entry-1",
  /** What this entry is. */
  val kind: CleanupHistoryKind = CleanupHistoryKind.ACCEPTED_CHANGE,
  /** Whether a person or an assistant proposed it. */
  val proposedBy: EditActor = EditActor.CREATOR,
  /** The command that was run. */
  val command: String = "",
  /** The revision before the change. Null for a suggestion. */
  val previousRevision: Int? = null,
  /** The revision the change produced. Null for a suggestion. */
  val resultingRevision: Int? = null,
  /** The ids the change affected. */
  val affectedIds: List<String> = emptyList(),
  /** The media the change preserved. */
  val preservedMediaIds: List<String> = emptyList(),
  /** The transaction an Undo targets. */
  val undoTargetId: String? = null,
  /** The action that compensates this change, for example its inverse edit. */
  val compensatingActionId: String? = null,
  /** The material this change removed. */
  val removedMaterial: List<RemovedMaterial> = emptyList(),
) {

  /** True when this entry is a suggestion that was never applied. */
  val isSuggestion: Boolean
    get() = kind == CleanupHistoryKind.SUGGESTION

  /** True when this entry is an accepted change. */
  val isAcceptedChange: Boolean
    get() = kind == CleanupHistoryKind.ACCEPTED_CHANGE
}

/**
 * The project history. It outlives the editor.
 *
 * The rules this holds:
 *
 * * the history survives leaving the editor;
 * * a suggestion is kept apart from an accepted change;
 * * an Undo appends an inverse edit and never erases the transaction it reverses;
 * * a second Undo of the same target reports that it is already restored;
 * * the project versions stay separate from the edit history.
 */
data class CleanupHistory(
  /** The project this history belongs to. */
  val projectId: String = "",
  /** The entries, oldest first. */
  val entries: List<CleanupHistoryEntry> = emptyList(),
  /** The inverse that was appended for a target, keyed by the transaction it reverses. */
  val inverses: Map<String, String> = emptyMap(),
  /** The versions of the project. They stay separate from the edit history. */
  val projectVersions: List<Int> = emptyList(),
) {

  /** The suggestions of the history. They were never applied. */
  val suggestions: List<CleanupHistoryEntry>
    get() = entries.filter { it.isSuggestion }

  /** The accepted changes of the history. */
  val acceptedChanges: List<CleanupHistoryEntry>
    get() = entries.filter { it.isAcceptedChange }

  /** Leaving the editor keeps the history. */
  fun leaveEditor(): CleanupHistory = this

  /** The entry with this id. */
  fun entry(id: String): CleanupHistoryEntry? = entries.firstOrNull { it.id == id }

  /** The transaction an Undo of this entry targets. */
  fun undoTargetOf(entryId: String): String? = entry(entryId)?.undoTargetId

  /**
   * The later changes that depend on the target.
   *
   * A dependent change is one that was applied after the target and touches the same ids.
   */
  fun dependentsOf(targetId: String): List<CleanupHistoryEntry> {
    val target = entry(targetId) ?: return emptyList()
    val targetRevision = target.resultingRevision ?: return emptyList()
    return acceptedChanges.filter { later ->
      later.id != target.id &&
        (later.resultingRevision ?: -1) > targetRevision &&
        later.affectedIds.any { it in target.affectedIds }
    }
  }

  /**
   * Adds an accepted change to the history.
   *
   * The entry names the command, the revisions, the affected ids and the preserved media, and
   * carries the transaction an Undo targets.
   */
  fun withAcceptedChange(
    transactionId: String,
    command: String,
    previousRevision: Int,
    resultingRevision: Int,
    affectedIds: List<String>,
    preservedMediaIds: List<String>,
    proposedBy: EditActor = EditActor.CREATOR,
    removedMaterial: List<RemovedMaterial> = emptyList(),
  ): CleanupHistory {
    val entry = CleanupHistoryEntry(
      id = transactionId,
      kind = CleanupHistoryKind.ACCEPTED_CHANGE,
      proposedBy = proposedBy,
      command = command,
      previousRevision = previousRevision,
      resultingRevision = resultingRevision,
      affectedIds = affectedIds,
      preservedMediaIds = preservedMediaIds,
      undoTargetId = transactionId,
      compensatingActionId = "undo-" + transactionId,
      removedMaterial = removedMaterial,
    )
    return copy(entries = entries + entry)
  }

  /**
   * Adds a suggestion to the history.
   *
   * A suggestion has no revision and no undo target: it was never applied.
   */
  fun withSuggestion(
    id: String,
    command: String,
    proposedBy: EditActor,
    affectedIds: List<String> = emptyList(),
  ): CleanupHistory = copy(
    entries = entries + CleanupHistoryEntry(
      id = id,
      kind = CleanupHistoryKind.SUGGESTION,
      proposedBy = proposedBy,
      command = command,
      affectedIds = affectedIds,
    ),
  )

  /**
   * The person undoes a change.
   *
   * An inverse edit is appended and the old transaction stays. A target that was already
   * restored is reported as such. A target that later work depends on is not undone before the
   * conflict has been seen.
   */
  fun undo(targetId: String): CleanupUndoOutcome {
    val target = entry(targetId) ?: return CleanupUndoOutcome.NothingToUndo(this)
    val transaction = target.undoTargetId ?: target.id
    inverses[transaction]?.let { inverseId ->
      return CleanupUndoOutcome.AlreadyRestored(inverseId, this)
    }
    val dependents = dependentsOf(target.id)
    if (dependents.isNotEmpty()) {
      return CleanupUndoOutcome.Conflict(dependents, this)
    }
    val inverseId = "undo-" + transaction
    val inverse = CleanupHistoryEntry(
      id = inverseId,
      kind = CleanupHistoryKind.ACCEPTED_CHANGE,
      proposedBy = EditActor.CREATOR,
      command = "Undo " + target.command,
      previousRevision = target.resultingRevision,
      resultingRevision = (target.resultingRevision ?: 0) + 1,
      affectedIds = target.affectedIds,
      preservedMediaIds = target.preservedMediaIds,
      undoTargetId = transaction,
    )
    return CleanupUndoOutcome.Applied(
      inverse = inverse,
      history = copy(
        entries = entries + inverse,
        inverses = inverses + (transaction to inverseId),
      ),
    )
  }

  /**
   * Restores one removed range.
   *
   * A restore is appended to the history. The other entries, including the later changes that
   * have nothing to do with this cut, stay exactly as they were.
   */
  fun restoreRemoved(materialId: String): CleanupUndoOutcome {
    val owner = entries.lastOrNull { entry -> entry.removedMaterial.any { it.id == materialId } }
      ?: return CleanupUndoOutcome.NothingToUndo(this)
    val material = owner.removedMaterial.first { it.id == materialId }
    inverses[material.removedInTransactionId]?.let { inverseId ->
      return CleanupUndoOutcome.AlreadyRestored(inverseId, this)
    }
    val inverseId = "undo-" + material.removedInTransactionId
    val inverse = CleanupHistoryEntry(
      id = inverseId,
      kind = CleanupHistoryKind.ACCEPTED_CHANGE,
      proposedBy = EditActor.CREATOR,
      command = "Restore " + material.sourceWords.joinToString(" "),
      previousRevision = owner.resultingRevision,
      resultingRevision = (owner.resultingRevision ?: 0) + 1,
      affectedIds = listOf(material.id),
      preservedMediaIds = listOf(material.sourceAssetId),
      undoTargetId = material.removedInTransactionId,
    )
    return CleanupUndoOutcome.Applied(
      inverse = inverse,
      history = copy(
        entries = entries + inverse,
        inverses = inverses + (material.removedInTransactionId to inverseId),
      ),
    )
  }
}

/**
 * The receipt of one cleanup change.
 *
 * The rules this holds:
 *
 * * the receipt records the command, the previous and the resulting revision, the affected ids,
 *   the preserved media and the compensating action;
 * * later changes that depend on the target are previewed as a conflict before an Undo.
 */
data class CleanupReceipt(
  /** The request that produced the change. */
  val requestId: String = "",
  /** The transaction of the change. */
  val transactionId: String = "",
  /** The project the change belongs to. */
  val projectId: String = "",
  /** The command that was run. */
  val command: String = "",
  /** The revision before the change. */
  val previousRevision: Int = 0,
  /** The revision the change produced. */
  val resultingRevision: Int = 1,
  /** The ids the change affected. */
  val affectedIds: List<String> = emptyList(),
  /** The media the change preserved. */
  val preservedMediaIds: List<String> = emptyList(),
  /** The action that compensates this change. */
  val compensatingActionId: String = "",
  /** The later transactions that depend on this one. */
  val dependentTransactionIds: List<String> = emptyList(),
) {

  /** True when later work depends on this change. */
  val requiresConflictPreview: Boolean
    get() = dependentTransactionIds.isNotEmpty()

  /** The transaction an Undo targets. */
  val undoTargetId: String
    get() = transactionId
}

/** What an Undo of a cleanup change produced. */
sealed interface CleanupUndoOutcome {

  /** The history as it stands after the undo was tried. */
  val history: CleanupHistory

  /** An inverse edit was appended. The old transaction stays in the history. */
  data class Applied(
    /** The inverse that was appended. */
    val inverse: CleanupHistoryEntry,
    /** The history after the inverse was appended. */
    override val history: CleanupHistory,
  ) : CleanupUndoOutcome

  /** The target was already restored. Nothing is inverted twice. */
  data class AlreadyRestored(
    /** The inverse that was appended the first time. */
    val inverseId: String,
    /** The history, unchanged. */
    override val history: CleanupHistory,
  ) : CleanupUndoOutcome

  /** Later work depends on the target. The conflict is previewed before anything is undone. */
  data class Conflict(
    /** The later changes that depend on the target. */
    val dependents: List<CleanupHistoryEntry>,
    /** The history, unchanged. */
    override val history: CleanupHistory,
  ) : CleanupUndoOutcome

  /** There is nothing to undo. */
  data class NothingToUndo(
    /** The history, unchanged. */
    override val history: CleanupHistory,
  ) : CleanupUndoOutcome
}
