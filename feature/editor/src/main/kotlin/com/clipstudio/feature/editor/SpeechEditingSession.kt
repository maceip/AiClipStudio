package com.clipstudio.feature.editor

/**
 * The speech editing session: one project, one working revision, one selection, at most one
 * in-flight retake.
 *
 * Every function is pure and returns a new session, so the rules the super story fixes can be
 * exercised directly:
 *
 * * the original take keeps playing while an alternative is prepared, and after a failure;
 * * a candidate becomes active only when it is committed, never when it finishes;
 * * a completion for an older request, for changed source text, or for another revision is
 *   ignored together with its success message;
 * * the other sentence outputs and the first render stay reusable;
 * * timing is the sum of measured audio durations;
 * * a protected difference must be acknowledged one by one before a commit is allowed.
 */
data class SpeechEditingSession(
  val projectId: String,
  val revision: Int,
  val sentences: List<SpeechSentence>,
  val takes: List<SpeechTake>,
  val activeTakeIds: Map<String, String>,
  /** The take each sentence used in Render 1. An accepted retake never overwrites this. */
  val firstRenderTakeIds: Map<String, String>,
  val anchors: List<TimelineAnchor> = emptyList(),
  val pronunciations: List<PronunciationOverride> = emptyList(),
  val selection: SpeechSelection? = null,
  val retake: RetakeJob? = null,
  /** Individually acknowledged difference keys for the current candidate. */
  val acknowledgedDifferences: Set<String> = emptySet(),
  /** The last sentence whose caption was edited while a job ran, so its result can be refused. */
  val editedDuringJob: Set<String> = emptySet(),
  val message: String? = null,
) {

  // ---- reading ---------------------------------------------------------------------------------

  fun sentence(sentenceId: String): SpeechSentence? = sentences.firstOrNull { it.id == sentenceId }

  fun take(takeId: String): SpeechTake? = takes.firstOrNull { it.id == takeId }

  fun activeTake(sentenceId: String): SpeechTake? = activeTakeIds[sentenceId]?.let(::take)

  fun takesFor(sentenceId: String): List<SpeechTake> =
    takes.filter { it.sentenceId == sentenceId }.sortedBy { it.number }

  /** The candidate of the in-flight retake, or null. A candidate is never active. */
  fun candidateTake(): SpeechTake? = retake?.let { take(it.candidateTakeId) }

  /** The words the active performance actually says. */
  fun activeCaption(sentenceId: String): String =
    activeTake(sentenceId)?.captionText ?: sentence(sentenceId)?.captionText.orEmpty()

  /** The words the script says now, which is what a new take will be made from. */
  fun scriptText(sentenceId: String): String = sentence(sentenceId)?.captionText.orEmpty()

  /** The take Render 1 used for this sentence. It stays available after a retake is accepted. */
  fun firstRenderTake(sentenceId: String): SpeechTake? = firstRenderTakeIds[sentenceId]?.let(::take)

  /**
   * What the engine is asked to say for [captionText].
   *
   * Pronunciation overrides are applied here and only here, so the caption keeps its spelling.
   */
  fun speechInputFor(captionText: String): String {
    var spoken = captionText
    pronunciations.filter { it.applies }.forEach { override ->
      spoken = spoken.replace(override.written, override.spoken)
    }
    return spoken
  }

  /** What the engine is asked to say for this sentence's current script text. */
  fun speechInput(sentenceId: String): String = speechInputFor(scriptText(sentenceId))

  // ---- selection -------------------------------------------------------------------------------

  fun select(sentenceId: String, start: Int, end: Int): SpeechEditingSession {
    val caption = sentence(sentenceId)?.captionText ?: return this
    val safeStart = start.coerceIn(0, caption.length)
    val safeEnd = end.coerceIn(safeStart, caption.length)
    return copy(selection = SpeechSelection(sentenceId, safeStart, safeEnd))
  }

  /** Back clears a temporary selection before it leaves the project. */
  fun clearSelection(): SpeechEditingSession = copy(selection = null)

  val hasTemporarySelection: Boolean get() = selection != null && !selection!!.isEmpty

  // ---- pronunciation ---------------------------------------------------------------------------

  fun withPronunciation(override: PronunciationOverride): SpeechEditingSession =
    copy(pronunciations = pronunciations.filterNot { it.id == override.id } + override)

  // ---- retakes ---------------------------------------------------------------------------------

  /**
   * Starts a retake for one sentence.
   *
   * The active take is untouched, so the original performance stays playable for the whole job.
   * A second request for the same sentence replaces the first: its late result will be ignored.
   */
  fun startRetake(
    sentenceId: String,
    requestId: String,
    captionText: String,
    origin: TakeOrigin = TakeOrigin.SYNTHESIZED,
    candidateTakeId: String = "${sentenceId}-take-${requestId}",
  ): SpeechEditingSession {
    if (sentence(sentenceId) == null) return this
    val nextNumber = (takesFor(sentenceId).maxOfOrNull { it.number } ?: 0) + 1
    val candidate = SpeechTake(
      id = candidateTakeId,
      sentenceId = sentenceId,
      number = nextNumber,
      captionText = captionText,
      audioDurationMs = 0L,
      origin = origin,
      status = TakeStatus.PENDING,
      requestId = requestId,
      baseRevision = revision,
    )
    return copy(
      sentences = sentences.map {
        if (it.id == sentenceId) it.copy(captionText = captionText) else it
      },
      takes = takes.filterNot { it.id == candidateTakeId } + candidate,
      retake = RetakeJob(
        requestId = requestId,
        sentenceId = sentenceId,
        sourceText = captionText,
        baseRevision = revision,
        candidateTakeId = candidateTakeId,
        origin = origin,
      ),
      acknowledgedDifferences = emptySet(),
      editedDuringJob = emptySet(),
      message = null,
    )
  }

  /**
   * Completes the retake identified by [requestId] with its measured audio duration.
   *
   * The result is a candidate only. It becomes active when [commitCandidate] is called.
   */
  fun completeRetake(
    requestId: String,
    measuredAudioDurationMs: Long,
    lipSyncReady: Boolean = true,
  ): RetakeCompletion {
    val job = retake
    if (job == null || job.requestId != requestId) {
      // A completion for an older choice, including its success message, is ignored.
      return RetakeCompletion(CompletionVerdict.IGNORED_STALE_REQUEST, this)
    }
    if (job.baseRevision != revision) {
      return RetakeCompletion(CompletionVerdict.IGNORED_REVISION, this)
    }
    if (job.sentenceId in editedDuringJob || scriptText(job.sentenceId) != job.sourceText) {
      return RetakeCompletion(
        CompletionVerdict.IGNORED_TEXT_CHANGED,
        copy(
          takes = takes.map { if (it.id == job.candidateTakeId) it.copy(status = TakeStatus.CANCELED) else it },
          retake = null,
          message = "The sentence changed while the take was being made. Nothing was replaced.",
        ),
      )
    }
    val ready = takes.map { take ->
      if (take.id == job.candidateTakeId) {
        take.copy(
          audioDurationMs = measuredAudioDurationMs.coerceAtLeast(0L),
          status = TakeStatus.READY,
          lipSyncReady = lipSyncReady,
        )
      } else {
        take
      }
    }
    return RetakeCompletion(
      CompletionVerdict.CANDIDATE_READY,
      copy(takes = ready, message = "Take ready. Your original is still the active performance."),
    )
  }

  /** The candidate failed. The active take is preserved and only this operation can be retried. */
  fun failRetake(requestId: String, failure: String): SpeechEditingSession {
    val job = retake ?: return this
    if (job.requestId != requestId) return this
    return copy(
      takes = takes.map { if (it.id == job.candidateTakeId) it.copy(status = TakeStatus.FAILED) else it },
      retake = null,
      message = failure,
    )
  }

  /** An explicit cancel. The temporary output is discarded and the project is unchanged. */
  fun cancelRetake(): SpeechEditingSession {
    val job = retake ?: return this
    return copy(
      takes = takes.filterNot { it.id == job.candidateTakeId },
      retake = null,
      acknowledgedDifferences = emptySet(),
      message = "Take canceled. The original is kept.",
    )
  }

  /** Keep take 1: the candidate is discarded and the project is unchanged. */
  fun keepOriginal(): SpeechEditingSession = cancelRetake()

  // ---- differences -----------------------------------------------------------------------------

  /** The differences between the active take and the candidate. */
  fun candidateDifferences(): List<SpeechDifference> {
    val job = retake ?: return emptyList()
    val active = activeCaption(job.sentenceId)
    val candidate = take(job.candidateTakeId)?.captionText ?: return emptyList()
    return SpeechDifferences.between(active, candidate)
  }

  /** Acknowledges one difference by key. Differences are never acknowledged as a bundle. */
  fun acknowledgeDifference(key: String): SpeechEditingSession =
    copy(acknowledgedDifferences = acknowledgedDifferences + key)

  // ---- commit ----------------------------------------------------------------------------------

  /**
   * Commits the candidate as the active take for its sentence and writes the revision entry.
   *
   * Refused when a protected difference was not acknowledged individually, when there is no
   * candidate, or when a manual take has no lip sync yet. A refused commit writes nothing.
   */
  fun commitCandidate(): CommitResult {
    val job = retake ?: return CommitResult(this, CommitRefusal.NO_CANDIDATE)
    val candidate = take(job.candidateTakeId)
      ?: return CommitResult(this, CommitRefusal.NO_CANDIDATE)
    if (candidate.status != TakeStatus.READY || !candidate.lipSyncReady) {
      return CommitResult(this, CommitRefusal.CANDIDATE_NOT_READY)
    }
    val unacknowledged = candidateDifferences().filter { it.isProtected && it.key !in acknowledgedDifferences }
    if (unacknowledged.isNotEmpty()) {
      return CommitResult(this, CommitRefusal.UNACKNOWLEDGED_DIFFERENCE)
    }
    return CommitResult(
      copy(
        revision = revision + 1,
        activeTakeIds = activeTakeIds + (job.sentenceId to candidate.id),
        retake = null,
        acknowledgedDifferences = emptySet(),
        editedDuringJob = emptySet(),
        message = "Take ${candidate.number} is now the performance for this sentence.",
      ),
    )
  }

  // ---- editing the caption ---------------------------------------------------------------------

  /**
   * Edits the caption of one sentence.
   *
   * The active take keeps its audio until a new take is committed, and an in-flight retake for
   * this sentence becomes stale: its late result will be ignored.
   */
  fun editCaption(sentenceId: String, newCaptionText: String): SpeechEditingSession {
    if (sentence(sentenceId) == null) return this
    val trimmed = newCaptionText.trim()
    if (trimmed.isEmpty()) return this
    val updatedSentences = sentences.map {
      if (it.id == sentenceId) it.copy(captionText = trimmed) else it
    }
    // The active take is left alone: it keeps playing the words it was made from until a
    // replacement is committed.
    val job = retake
    return copy(
      sentences = updatedSentences,
      editedDuringJob = if (job != null && job.sentenceId == sentenceId) {
        editedDuringJob + sentenceId
      } else {
        editedDuringJob
      },
    )
  }

  // ---- timing ----------------------------------------------------------------------------------

  /** The measured interval of every sentence, from the active takes' audio. */
  fun timeline(): List<SpeechSpan> = timelineWith(activeTakeIds)

  /** The measured interval of every sentence if [takeId] replaced its sentence's active take. */
  fun timelineWithCandidate(): List<SpeechSpan> {
    val job = retake ?: return timeline()
    return timelineWith(activeTakeIds + (job.sentenceId to job.candidateTakeId))
  }

  private fun timelineWith(takeIds: Map<String, String>): List<SpeechSpan> {
    var cursor = 0L
    return sentences.sortedBy { it.orderIndex }.mapNotNull { sentence ->
      val takeId = takeIds[sentence.id] ?: return@mapNotNull null
      val take = take(takeId) ?: return@mapNotNull null
      val span = SpeechSpan(sentence.id, take.id, cursor, cursor + take.audioDurationMs)
      cursor += take.audioDurationMs
      span
    }
  }

  val totalDurationMs: Long get() = timeline().sumOf { it.durationMs }

  /** The measured delta in project time if the candidate were committed. */
  val candidateDurationDeltaMs: Long
    get() = timelineWithCandidate().sumOf { it.durationMs } - totalDurationMs

  /**
   * The anchors that would move with speech, and the time-locked graphics that now overlap a
   * cut boundary after the retime.
   */
  fun retimePreview(): RetimePreview {
    val before = timeline()
    val after = timelineWithCandidate()
    val beforeById = before.associateBy { it.sentenceId }
    val afterById = after.associateBy { it.sentenceId }
    val movedSpeech = after.mapNotNull { span ->
      val old = beforeById[span.sentenceId] ?: return@mapNotNull null
      val delta = span.startMs - old.startMs
      if (delta == 0L) null else MovedSpeech(span.sentenceId, old.startMs, span.startMs, delta)
    }
    val cutBoundaries = after.map { it.endMs }.toSet()
    val overlapping = anchors.filter { anchor ->
      // A time-locked graphic does not move, so a boundary that moved into it is a real overlap.
      anchor.timeLocked && cutBoundaries.any { it > anchor.startMs && it < anchor.endMs }
    }
    return RetimePreview(
      beforeMs = before.sumOf { it.durationMs },
      afterMs = after.sumOf { it.durationMs },
      movedSpeech = movedSpeech,
      overlappingFixedGraphics = overlapping,
    )
  }
}

/** What the retime would do, measured from audio. */
data class RetimePreview(
  val beforeMs: Long,
  val afterMs: Long,
  val movedSpeech: List<MovedSpeech>,
  val overlappingFixedGraphics: List<TimelineAnchor>,
) {
  val deltaMs: Long get() = afterMs - beforeMs
}

/** One sentence whose start moved because an earlier sentence changed length. */
data class MovedSpeech(
  val sentenceId: String,
  val fromMs: Long,
  val toMs: Long,
  val deltaMs: Long,
)
