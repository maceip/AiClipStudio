package com.clipstudio.feature.editor

/**
 * Render 1: the first complete talking-head performance.
 *
 * The rules this file owns:
 *
 * * the script, creator, voice and timing are snapshotted when the render begins;
 * * each completed segment is saved on its own, so a later failure never discards finished work;
 * * playback only ever runs through completed contiguous segments and stops at the unfinished
 *   boundary;
 * * editing a ready line invalidates only the affected work, and a result for the superseded
 *   request is ignored;
 * * an advisory can be ignored, a missing voice file or model blocks only the affected operation,
 *   and nothing here ever produces an estimated time, a credit count or a percentage;
 * * Render 1 stays available; going into Edit creates a working revision, and an alternate
 *   generation never overwrites the original.
 */

enum class SegmentStatus {
  PENDING,
  READY,
  FAILED,
}

/** One sentence of Render 1. */
data class RenderSegment(
  val sentenceId: String,
  val status: SegmentStatus,
  val requestId: String,
  val sourceText: String,
  val takeId: String? = null,
  /** Measured from the produced audio. */
  val durationMs: Long = 0L,
  val failure: String? = null,
)

/** The snapshot taken when Render 1 begins. */
data class FirstRenderPlan(
  val sentenceTexts: List<String>,
  val creatorId: String,
  val voiceId: String,
  val measuredTimingsMs: List<Long>,
)

/** An advisory is reviewable and ignorable; a blocker stops only the operation it names. */
data class RenderNotice(
  val id: String,
  val sentenceId: String?,
  val text: String,
  val blocking: Boolean,
  /** The operation a blocker stops, for example "Generate video". */
  val blocksOperation: String? = null,
)

/** The starting look of this project. Changes affect this project only. */
data class StartingLook(
  val background: String,
  val crop: String,
  val inheritedFromSaved: Boolean = false,
)

enum class DeliveryPace {
  DEFAULT,
  SLOWER,
  FASTER,
}

/** A delivery adjustment for one line. A line can override the project default. */
data class DeliveryDirective(
  val sentenceId: String,
  val pace: DeliveryPace = DeliveryPace.DEFAULT,
  val pauseBeforeWord: String? = null,
)

/** The speech engines and the adjustments each one really supports. */
enum class SpeechEngineSupport {
  SYSTEM_TTS,
  MING_3_0,
  QWEN3_TTS;

  val supportedPaces: Set<DeliveryPace>
    get() = when (this) {
      // The system engine exposes rate only, so a pause before a word cannot be offered.
      SYSTEM_TTS -> setOf(DeliveryPace.DEFAULT, DeliveryPace.SLOWER, DeliveryPace.FASTER)
      MING_3_0, QWEN3_TTS -> setOf(DeliveryPace.DEFAULT, DeliveryPace.SLOWER, DeliveryPace.FASTER)
    }

  val supportsPauseBeforeWord: Boolean
    get() = this != SYSTEM_TTS
}

enum class RenderOnePhase {
  /** Nothing has been snapshotted yet. */
  IDLE,

  /** The saved defaults are being confirmed before the render starts. */
  CHECK,

  /** Segments are being produced. */
  RENDERING,

  /** Some contiguous segments are playable and the rest are still being produced. */
  PARTIAL,

  /** Every segment is ready: the first draft can be watched edge to edge. */
  REVEAL,

  /** The draft has been watched and the person chooses what happens next. */
  VERDICT,
}

/** Why a segment completion was applied or ignored. */
enum class SegmentVerdict {
  SAVED,
  IGNORED_STALE_REQUEST,
  IGNORED_TEXT_CHANGED,
}

data class SegmentCompletion(
  val verdict: SegmentVerdict,
  val session: FirstRenderSession,
) {
  val saved: Boolean get() = verdict == SegmentVerdict.SAVED
}

data class FirstRenderSession(
  val projectId: String,
  val revision: Int,
  val segments: List<RenderSegment> = emptyList(),
  val plan: FirstRenderPlan? = null,
  val notices: List<RenderNotice> = emptyList(),
  val look: StartingLook = StartingLook(background = "Home studio", crop = "Vertical video"),
  val delivery: Map<String, DeliveryDirective> = emptyMap(),
  val engine: SpeechEngineSupport = SpeechEngineSupport.MING_3_0,
  val phase: RenderOnePhase = RenderOnePhase.IDLE,
  /** The revision created by going into Edit. Render 1 keeps its own revision. */
  val workingRevision: Int? = null,
  val message: String? = null,
) {

  val readyCount: Int get() = segments.count { it.status == SegmentStatus.READY }

  val totalCount: Int get() = segments.size

  /** True once every segment is ready. */
  val isComplete: Boolean get() = segments.isNotEmpty() && readyCount == segments.size

  /** Render 1 stays available for as long as the project exists. */
  val firstRenderAvailable: Boolean get() = segments.any { it.status == SegmentStatus.READY }

  val advisories: List<RenderNotice> get() = notices.filterNot { it.blocking }

  val blockers: List<RenderNotice> get() = notices.filter { it.blocking }

  /** A blocker stops only the operation it names; everything else stays available. */
  fun blocks(operation: String): Boolean = blockers.any { it.blocksOperation == operation }

  // ---- phase 016-018: audition, pronunciation and delivery --------------------------------------

  /**
   * Only the adjustments the chosen engine supports are offered.
   * A line can override the project default.
   */
  fun supportedPaces(): Set<DeliveryPace> = engine.supportedPaces

  fun canPauseBeforeWord(): Boolean = engine.supportsPauseBeforeWord

  fun withDelivery(directive: DeliveryDirective): FirstRenderSession {
    if (directive.pace !in supportedPaces()) return this
    if (directive.pauseBeforeWord != null && !canPauseBeforeWord()) {
      return copy(delivery = delivery + (directive.sentenceId to directive.copy(pauseBeforeWord = null)))
    }
    return copy(delivery = delivery + (directive.sentenceId to directive))
  }

  fun directiveFor(sentenceId: String): DeliveryDirective =
    delivery[sentenceId] ?: DeliveryDirective(sentenceId)

  // ---- phase 019-021: defaults, look and notices ------------------------------------------------

  fun withLook(look: StartingLook): FirstRenderSession = copy(look = look)

  fun withNotice(notice: RenderNotice): FirstRenderSession =
    copy(notices = notices.filterNot { it.id == notice.id } + notice)

  fun dismissNotice(noticeId: String): FirstRenderSession =
    copy(notices = notices.filterNot { it.id == noticeId })

  // ---- phase 022: Render 1 begins ---------------------------------------------------------------

  /**
   * Snapshots the script, creator, voice and timing, then starts the segments.
   * Each segment carries its own request ID so a superseded result can be recognised.
   */
  fun begin(
    sentenceTexts: List<String>,
    creatorId: String,
    voiceId: String,
    measuredTimingsMs: List<Long>,
    requestIdPrefix: String = "render1",
  ): FirstRenderSession = copy(
    plan = FirstRenderPlan(sentenceTexts, creatorId, voiceId, measuredTimingsMs),
    segments = sentenceTexts.mapIndexed { index, text ->
      RenderSegment(
        sentenceId = "sentence-${index + 1}",
        status = SegmentStatus.PENDING,
        requestId = "${requestIdPrefix}-${index + 1}",
        sourceText = text,
      )
    },
    phase = RenderOnePhase.RENDERING,
    message = "Animating the first sentence",
  )

  /**
   * Saves one completed segment with its measured duration.
   *
   * A result whose request ID is no longer the segment's, or whose source text changed while the
   * job ran, is ignored: editing a ready line invalidates only that line, and the superseded
   * result must not come back.
   */
  fun completeSegment(
    requestId: String,
    takeId: String,
    measuredDurationMs: Long,
  ): SegmentCompletion {
    val segment = segments.firstOrNull { it.requestId == requestId }
      ?: return SegmentCompletion(SegmentVerdict.IGNORED_STALE_REQUEST, this)
    val currentText = plan?.sentenceTexts?.getOrNull(segments.indexOf(segment))
    if (currentText != null && currentText != segment.sourceText) {
      return SegmentCompletion(SegmentVerdict.IGNORED_TEXT_CHANGED, this)
    }
    val updated = segments.map {
      if (it.requestId == requestId) {
        it.copy(
          status = SegmentStatus.READY,
          takeId = takeId,
          durationMs = measuredDurationMs.coerceAtLeast(0L),
          failure = null,
        )
      } else {
        it
      }
    }
    val next = copy(segments = updated)
    return SegmentCompletion(
      SegmentVerdict.SAVED,
      next.copy(
        phase = if (next.isComplete) RenderOnePhase.REVEAL else RenderOnePhase.PARTIAL,
        message = if (next.isComplete) null else "${next.readyCount} of ${next.totalCount} sentences are ready.",
      ),
    )
  }

  /** Fails one segment. The other outputs are untouched. */
  fun failSegment(requestId: String, failure: String): FirstRenderSession = copy(
    segments = segments.map {
      if (it.requestId == requestId) it.copy(status = SegmentStatus.FAILED, failure = failure) else it
    },
    message = failure,
  )

  /** Retry re-runs only the failed sentence. */
  fun retrySegment(sentenceId: String, newRequestId: String): FirstRenderSession = copy(
    segments = segments.map {
      if (it.sentenceId == sentenceId) {
        it.copy(status = SegmentStatus.PENDING, requestId = newRequestId, failure = null)
      } else {
        it
      }
    },
  )

  /**
   * Editing a ready line invalidates only the affected work.
   * The segment gets a new request ID, so the result of the job it replaces is ignored.
   */
  fun editReadySentence(sentenceId: String, newText: String, newRequestId: String): FirstRenderSession {
    val updatedSegments = segments.map {
      if (it.sentenceId == sentenceId) {
        it.copy(
          status = SegmentStatus.PENDING,
          requestId = newRequestId,
          sourceText = newText,
          takeId = null,
          durationMs = 0L,
        )
      } else {
        it
      }
    }
    val updatedPlan = plan?.let { plan ->
      val index = segments.indexOfFirst { it.sentenceId == sentenceId }
      if (index < 0) plan else plan.copy(sentenceTexts = plan.sentenceTexts.toMutableList().also { it[index] = newText })
    }
    val next = copy(segments = updatedSegments, plan = updatedPlan)
    return next.copy(
      phase = if (next.readyCount == 0) RenderOnePhase.RENDERING else RenderOnePhase.PARTIAL,
      message = "Only this sentence is being made again.",
    )
  }

  // ---- phase 023: play only what is finished ----------------------------------------------------

  /**
   * The end of the last completed contiguous segment measured from the start.
   * Playback stops here, at the unfinished boundary, without a black frame.
   */
  fun playableBoundaryMs(): Long {
    var cursor = 0L
    for (segment in segments) {
      if (segment.status != SegmentStatus.READY) break
      cursor += segment.durationMs
    }
    return cursor
  }

  fun isPlayableAt(positionMs: Long): Boolean = positionMs < playableBoundaryMs()

  /** Measured progress only: finished segments over total segments. Never an estimate. */
  fun measuredFraction(): Float? {
    if (segments.isEmpty()) return null
    return readyCount.toFloat() / segments.size.toFloat()
  }

  // ---- phase 024-025: reveal and verdict --------------------------------------------------------

  fun watched(): FirstRenderSession =
    if (isComplete) copy(phase = RenderOnePhase.VERDICT) else this

  /** Going into Edit creates a working revision. Render 1 keeps its own revision and stays playable. */
  fun enterEdit(): FirstRenderSession = copy(
    workingRevision = (workingRevision ?: revision) + 1,
    message = "Render 1 stays available.",
  )

  /**
   * An alternate generation never overwrites the original: it starts a new request chain against
   * the working revision, and the Render 1 segments are untouched.
   */
  fun makeAnotherVersion(): FirstRenderSession {
    if (!firstRenderAvailable) return this
    // An alternate version is a separate concept from Render 1: it runs against its own working
    // revision and never writes over the segments, takes or timing of the first render.
    return copy(
      workingRevision = (workingRevision ?: revision) + 1,
      message = "Another version is being made. Render 1 is unchanged.",
    )
  }

  /** The measured duration of the whole draft, from audio. */
  val totalDurationMs: Long get() = segments.filter { it.status == SegmentStatus.READY }.sumOf { it.durationMs }
}
