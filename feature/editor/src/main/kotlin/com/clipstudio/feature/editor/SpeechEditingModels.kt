package com.clipstudio.feature.editor

/**
 * The speech editing model.
 *
 * Everything here is pure data and pure functions so the heaviest interaction rules of the super
 * story can be verified in unit tests without a device: retakes keep the original as an
 * alternative, a take becomes active only on commit, a late completion for an older choice is
 * ignored, timing comes from measured audio and never from a percentage of text length, and a
 * pronunciation override changes what the engine says while the caption keeps its spelling.
 */

/** One sentence of the script. Speech editing works on sentences, never on a whole beat. */
data class SpeechSentence(
  val id: String,
  val beatId: String,
  val orderIndex: Int,
  val captionText: String,
)

/** Where a take came from. A manual take can replace synthesized speech. */
enum class TakeOrigin {
  SYNTHESIZED,
  MANUAL,
}

/** The lifecycle of one take. A candidate is never active before it is committed. */
enum class TakeStatus {
  PENDING,
  READY,
  FAILED,
  CANCELED,
}

/**
 * One performance of one sentence.
 *
 * [audioDurationMs] is measured from the produced audio. Nothing in this file ever derives a
 * duration from text length; the timing ledger in the super story is an example, not a formula.
 */
data class SpeechTake(
  val id: String,
  val sentenceId: String,
  val number: Int,
  val captionText: String,
  val audioDurationMs: Long,
  val origin: TakeOrigin,
  val status: TakeStatus,
  val requestId: String,
  val baseRevision: Int,
  val lipSyncReady: Boolean = true,
)

/**
 * A pronunciation override.
 *
 * [written] is what the caption keeps showing; [spoken] is what the engine is asked to say.
 * Saving a pronunciation for future projects is an explicit choice, never a default.
 */
data class PronunciationOverride(
  val id: String,
  val written: String,
  val spoken: String,
  val rememberForFutureScripts: Boolean = false,
) {
  val applies: Boolean get() = written.isNotBlank() && spoken.isNotBlank()
}

/** Something on the timeline that is positioned by speech, or locked to an absolute time. */
data class TimelineAnchor(
  val id: String,
  val label: String,
  val sentenceId: String?,
  val startMs: Long,
  val endMs: Long,
  /** A time-locked graphic stays where it is when speech moves. */
  val timeLocked: Boolean = false,
)

/** A selection in the transcript: a sentence and a word range inside its caption. */
data class SpeechSelection(
  val sentenceId: String,
  val start: Int,
  val end: Int,
) {
  val isEmpty: Boolean get() = end <= start
}

/** The measured interval one sentence occupies in the project. */
data class SpeechSpan(
  val sentenceId: String,
  val takeId: String,
  val startMs: Long,
  val endMs: Long,
) {
  val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

/** The kinds of difference that must never be removed or bundled silently. */
enum class DifferenceKind {
  NUMBER,
  NAME,
  NEGATION,
  WORDING,
}

/** One difference between two performances of the same sentence. */
data class SpeechDifference(
  val kind: DifferenceKind,
  val before: String,
  val after: String,
) {
  /** Numbers, names and negations carry meaning; wording alone does not. */
  val isProtected: Boolean get() = kind != DifferenceKind.WORDING

  /** Stable key used to acknowledge one difference individually. */
  val key: String get() = "${kind.name}:${before.trim()}->${after.trim()}"
}

/** The in-flight retake. Only one retake runs at a time, against one request ID. */
data class RetakeJob(
  val requestId: String,
  val sentenceId: String,
  /** Snapshot of the caption text the job is synthesizing; a later edit makes the result stale. */
  val sourceText: String,
  val baseRevision: Int,
  val candidateTakeId: String,
  val origin: TakeOrigin,
)

/** Why a retake completion was applied or ignored. */
enum class CompletionVerdict {
  /** The candidate is ready to audition. It is still not active. */
  CANDIDATE_READY,

  /** A newer request replaced this one: the late result, including its success message, is dropped. */
  IGNORED_STALE_REQUEST,

  /** The source text changed while the job ran, so its result can no longer describe this sentence. */
  IGNORED_TEXT_CHANGED,

  /** The project moved on; a completion for another revision never writes here. */
  IGNORED_REVISION,
}

/** The result of completing a retake. */
data class RetakeCompletion(
  val verdict: CompletionVerdict,
  val session: SpeechEditingSession,
) {
  val applied: Boolean get() = verdict == CompletionVerdict.CANDIDATE_READY
}

/** Why a commit was refused. A refused commit writes nothing. */
enum class CommitRefusal {
  /** A protected difference between the active take and the candidate was not acknowledged. */
  UNACKNOWLEDGED_DIFFERENCE,

  /** There is no candidate to commit. */
  NO_CANDIDATE,

  /** The candidate is not ready: a manual take is not accepted until lip sync is ready. */
  CANDIDATE_NOT_READY,
}

/** The result of committing an accepted take. */
data class CommitResult(
  val session: SpeechEditingSession,
  val refusal: CommitRefusal? = null,
) {
  val committed: Boolean get() = refusal == null
}

/** Word level differences between two captions. */
object SpeechDifferences {

  private val NEGATIONS = setOf(
    "not", "never", "no", "none", "cannot", "cant", "wont", "isnt", "doesnt", "didnt",
    "without", "nothing", "neither", "nor",
  )

  /**
   * The differences between [before] and [after], in reading order.
   *
   * A difference is a NUMBER when either side contains a digit, a NAME when both sides are single
   * capitalised words, a NEGATION when one side negates and the other does not, and WORDING
   * otherwise. "40"/"30", "Maya"/"Mia" and "runs"/"does not run" all come back as protected.
   */
  fun between(before: String, after: String): List<SpeechDifference> {
    val left = tokenize(before)
    val right = tokenize(after)
    // Longest common subsequence, so a changed run is reported as one difference rather than as
    // unrelated word moves.
    val table = Array(left.size + 1) { IntArray(right.size + 1) }
    for (i in left.indices.reversed()) {
      for (j in right.indices.reversed()) {
        table[i][j] = if (left[i] == right[j]) {
          table[i + 1][j + 1] + 1
        } else {
          maxOf(table[i + 1][j], table[i][j + 1])
        }
      }
    }

    val out = mutableListOf<SpeechDifference>()
    val leftRun = mutableListOf<String>()
    val rightRun = mutableListOf<String>()

    fun flush() {
      if (leftRun.isEmpty() && rightRun.isEmpty()) return
      val beforeText = leftRun.joinToString(" ")
      val afterText = rightRun.joinToString(" ")
      out += SpeechDifference(classify(beforeText, afterText), beforeText, afterText)
      leftRun.clear()
      rightRun.clear()
    }

    var i = 0
    var j = 0
    while (i < left.size || j < right.size) {
      when {
        i < left.size && j < right.size && left[i] == right[j] -> {
          flush()
          i++
          j++
        }
        j < right.size && (i >= left.size || table[i][j + 1] >= table[i + 1][j]) -> {
          rightRun += right[j]
          j++
        }
        else -> {
          leftRun += left[i]
          i++
        }
      }
    }
    flush()
    return out
  }

  private fun classify(before: String, after: String): DifferenceKind {
    if (before.any { it.isDigit() } || after.any { it.isDigit() }) return DifferenceKind.NUMBER
    val beforeNegates = tokenize(before).any { it in NEGATIONS }
    val afterNegates = tokenize(after).any { it in NEGATIONS }
    if (beforeNegates != afterNegates) return DifferenceKind.NEGATION
    val beforeWords = tokenize(before)
    val afterWords = tokenize(after)
    val bothSingleCapitalised = beforeWords.size == 1 &&
      afterWords.size == 1 &&
      beforeWords[0].firstOrNull()?.isUpperCase() == true &&
      afterWords[0].firstOrNull()?.isUpperCase() == true
    if (bothSingleCapitalised) return DifferenceKind.NAME
    return DifferenceKind.WORDING
  }

  private fun tokenize(text: String): List<String> =
    text.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
}
