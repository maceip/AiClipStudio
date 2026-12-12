package com.clipstudio.feature.editor

/**
 * Editing contract 02, implemented as behaviour.
 *
 * Everything here is pure data and pure functions, so the rules the contract fixes can be verified
 * without a device:
 *
 * * one edit regardless of who asked: a creator's drag and an assistant's proposal resolve to the
 *   same operation and produce the same composition;
 * * the assistant cannot supply authoritative timestamps, approve its own proposal or publish a
 *   file;
 * * scope, resolve, preview, commit, render, recover, with a request ID that makes a repeated
 *   Apply return the original response;
 * * position always comes from measured speech alignment or from real frames, never from a
 *   percentage of text length;
 * * source media is never modified.
 */
object Timebase {
  /** The declared timebase is integer microseconds. */
  const val US_PER_MS = 1_000L
  const val US_PER_SECOND = 1_000_000L
}

/** A half-open interval: it includes its first instant and excludes its last. */
data class TimeRange(val startUs: Long, val endUs: Long) {
  val durationUs: Long get() = (endUs - startUs).coerceAtLeast(0L)
  val isEmpty: Boolean get() = endUs <= startUs
  fun contains(instantUs: Long): Boolean = instantUs >= startUs && instantUs < endUs
  fun overlaps(other: TimeRange): Boolean = startUs < other.endUs && other.startUs < endUs
  fun shifted(deltaUs: Long): TimeRange = TimeRange(startUs + deltaUs, endUs + deltaUs)
}

/** Frame quantization at a declared rate. Output is quantized to real frame boundaries. */
data class FrameRate(val fps: Int = 30) {
  init {
    require(fps > 0) { "A frame rate must be positive." }
  }

  /** The frame whose presentation interval contains the instant, rounded to the nearest boundary. */
  fun frameOf(us: Long): Long = (us * fps + Timebase.US_PER_SECOND / 2) / Timebase.US_PER_SECOND

  fun usOfFrame(frame: Long): Long = frame * Timebase.US_PER_SECOND / fps

  fun quantize(us: Long): Long = usOfFrame(frameOf(us))

  fun quantize(range: TimeRange): TimeRange = TimeRange(quantize(range.startUs), quantize(range.endUs))
}

// ---- measured speech alignment ------------------------------------------------------------------

/** One word with the interval measured from the produced speech. */
data class AlignedWord(val sentenceId: String, val text: String, val startUs: Long, val endUs: Long)

/** The measured word alignment of the project transcript. Empty when it was never measured. */
data class SpeechAlignment(val words: List<AlignedWord> = emptyList()) {
  val isAvailable: Boolean get() = words.isNotEmpty()
  fun wordsOf(sentenceId: String): List<AlignedWord> = words.filter { it.sentenceId == sentenceId }
}

/** A selection in the transcript: stable character offsets inside one sentence's caption. */
data class TextSelection(val sentenceId: String, val start: Int, val end: Int)

/** Where a measured interval came from. */
enum class RangeSource {
  /** Measured word timings. */
  WORD_ALIGNMENT,

  /** The measured interval of the whole sentence, used when word timings do not exist. */
  SENTENCE_BOUNDARY,

  /** A person trimmed the range by hand. */
  MANUAL_TRIM,

  /** A selection made on real frames of the filmstrip. */
  FRAME_SELECTION,
}

/** A measured interval and the evidence it came from. */
data class MeasuredRange(
  val range: TimeRange,
  val source: RangeSource,
  val matchedWords: List<String> = emptyList(),
)

/**
 * Turns a selection into a measured interval.
 *
 * A transcript selection is matched against measured word alignment. The position of a word is
 * never inferred from how much text precedes it. Without alignment the caller gets the measured
 * sentence boundary, which the surfaces present as the fallback.
 */
object RangeResolver {

  fun fromTranscript(
    selection: TextSelection,
    captionText: String,
    alignment: SpeechAlignment,
    sentenceRange: TimeRange?,
    frameRate: FrameRate,
  ): MeasuredRange? {
    val words = alignment.wordsOf(selection.sentenceId)
    if (words.isNotEmpty() && captionText.isNotEmpty()) {
      val located = locate(captionText, words)
      val hit = located.filter { it.charStart < selection.end && selection.start < it.charEnd }
      if (hit.isNotEmpty()) {
        val range = TimeRange(hit.first().word.startUs, hit.last().word.endUs)
        return MeasuredRange(
          range = frameRate.quantize(range),
          source = RangeSource.WORD_ALIGNMENT,
          matchedWords = hit.map { it.word.text },
        )
      }
    }
    val fallback = sentenceRange ?: return null
    return MeasuredRange(frameRate.quantize(fallback), RangeSource.SENTENCE_BOUNDARY)
  }

  fun fromFrames(startFrame: Long, endFrame: Long, frameRate: FrameRate): MeasuredRange =
    MeasuredRange(
      range = TimeRange(frameRate.usOfFrame(startFrame), frameRate.usOfFrame(endFrame)),
      source = RangeSource.FRAME_SELECTION,
    )

  private data class LocatedWord(val word: AlignedWord, val charStart: Int, val charEnd: Int)

  /** Matches each measured word to its place in the caption, in reading order. */
  private fun locate(captionText: String, words: List<AlignedWord>): List<LocatedWord> {
    var cursor = 0
    val out = mutableListOf<LocatedWord>()
    for (word in words) {
      val index = captionText.indexOf(word.text, cursor)
      if (index < 0) continue
      out += LocatedWord(word, index, index + word.text.length)
      cursor = index + word.text.length
    }
    return out
  }
}

// ---- the project --------------------------------------------------------------------------------

/** Imported media. The content hash is the hash of the original file and never changes. */
data class SourceAsset(
  val id: String,
  val durationUs: Long,
  val contentHash: String,
  val decoded: Boolean = true,
)

/** A trim the creator chose on a source asset. It is a stable reference an assistant may cite. */
data class StoredTrim(val id: String, val assetId: String, val range: TimeRange)

/** One sentence's measured interval in project time. */
data class SpeechSegment(val sentenceId: String, val takeId: String, val startUs: Long, val endUs: Long) {
  val durationUs: Long get() = (endUs - startUs).coerceAtLeast(0L)
  val range: TimeRange get() = TimeRange(startUs, endUs)
}

/** How the presenter appears while a cutaway covers the narration. */
enum class PresenterLayout {
  /** The presenter is hidden and the footage fills the frame. */
  HIDDEN,

  /** A circle over the footage. */
  OVAL,

  /** The presenter with the background removed. */
  CUTOUT,

  /** Presenter and footage side by side. */
  SIDE_BY_SIDE,
}

/** The join between the presenter and the cutaway. A straight cut has zero duration. */
enum class TransitionKind(val durationUs: Long) {
  STRAIGHT_CUT(0L),
  DISSOLVE(400_000L),
  SLIDE(400_000L),
}

/** One cutaway on the picture track. */
data class Shot(
  val id: String,
  val assetId: String,
  val source: TimeRange,
  val destination: TimeRange,
  val layout: PresenterLayout = PresenterLayout.OVAL,
  /** The gain of the footage's own audio. The narration is never replaced by it. */
  val sourceAudioGain: Float = 0f,
  val transition: TransitionKind = TransitionKind.STRAIGHT_CUT,
  /** True when the cut is anchored to speech and moves with it. */
  val speechAnchored: Boolean = true,
  val outfitId: String? = null,
  /** Where the presenter sits while this cutaway is on screen. */
  val position: PresenterPosition = PresenterPosition(),
)

enum class GraphicKind { LOWER_THIRD, TICKER, LOGO }

enum class GraphicAlignment { LEFT, CENTER, RIGHT }

data class GraphicStyle(
  val alignment: GraphicAlignment = GraphicAlignment.LEFT,
  val sizeSp: Int = 18,
  val highContrast: Boolean = true,
  val rule: Boolean = true,
)

/** A graphic. A time-locked graphic stays where it is when speech or a cut moves. */
data class Graphic(
  val id: String,
  val kind: GraphicKind,
  val text: String,
  val range: TimeRange,
  val timeLocked: Boolean = true,
  val linkedShotId: String? = null,
  val fadeOut: Boolean = false,
  val style: GraphicStyle = GraphicStyle(),
)

/** One caption cue. Its text is displayed text only; it never changes what is spoken. */
data class CaptionCue(val id: String, val sentenceId: String, val text: String, val startUs: Long, val endUs: Long) {
  val range: TimeRange get() = TimeRange(startUs, endUs)
}

enum class AspectRatio(val label: String) {
  NINE_SIXTEEN("9:16"),
  ONE_ONE("1:1"),
  SIXTEEN_NINE("16:9"),
}

data class Framing(val ratio: AspectRatio = AspectRatio.NINE_SIXTEEN, val followFace: Boolean = true)

/** A phrase that was cut out of the voice track. The source audio still holds it. */
data class SpeechRemoval(val sentenceId: String, val range: TimeRange)

/** Everything the project is made of at one revision. */
data class ProjectState(
  val projectId: String,
  val revision: Int,
  val speech: List<SpeechSegment>,
  val assets: List<SourceAsset>,
  val trims: List<StoredTrim> = emptyList(),
  val shots: List<Shot> = emptyList(),
  val graphics: List<Graphic> = emptyList(),
  val captions: List<CaptionCue> = emptyList(),
  val removals: List<SpeechRemoval> = emptyList(),
  val framing: Framing = Framing(),
  val alignment: SpeechAlignment = SpeechAlignment(),
  /** The displayed caption of each sentence, which a transcript selection indexes into. */
  val captionText: Map<String, String> = emptyMap(),
) {
  val durationUs: Long get() = speech.maxOfOrNull { it.endUs } ?: 0L

  fun asset(id: String): SourceAsset? = assets.firstOrNull { it.id == id }
  fun shot(id: String): Shot? = shots.firstOrNull { it.id == id }
  fun graphic(id: String): Graphic? = graphics.firstOrNull { it.id == id }
  fun caption(id: String): CaptionCue? = captions.firstOrNull { it.id == id }
  fun segment(sentenceId: String): SpeechSegment? = speech.firstOrNull { it.sentenceId == sentenceId }
  fun trim(id: String): StoredTrim? = trims.firstOrNull { it.id == id }
  fun captionOf(sentenceId: String): String = captionText[sentenceId].orEmpty()

  /** Every boundary a cut or a sentence produces. */
  val cutBoundaries: List<Long>
    get() = (speech.flatMap { listOf(it.startUs, it.endUs) } +
      shots.flatMap { listOf(it.destination.startUs, it.destination.endUs) }).distinct().sorted()
}

// ---- who asked ----------------------------------------------------------------------------------

enum class EditActor { CREATOR, ASSISTANT }

/** Scope: project, working revision, actor, selected IDs and a unique request ID. */
data class EditScope(
  val projectId: String,
  val workingRevision: Int,
  val actor: EditActor,
  val selectedIds: List<String>,
  val requestId: String,
)

/** A creator's own measured trim, or a stored trim an assistant may only cite. */
sealed interface SourceSelection {
  data class Manual(val inUs: Long, val outUs: Long) : SourceSelection
  data class Stored(val trimId: String) : SourceSelection
}

/** Where the footage goes: stable words, or real frames. */
sealed interface DestinationSelection {
  data class Words(val sentenceId: String, val start: Int, val end: Int) : DestinationSelection
  data class Frames(val startFrame: Long, val endFrame: Long) : DestinationSelection
}

/** The resolved, measured edit. This is what a receipt describes. */
sealed interface EditOperation {
  val name: String

  /** Ids this operation creates, updates or reads. */
  fun touchedIds(): List<String>

  /** True when the operation carries absolute times its caller supplied. */
  val carriesAuthoritativeTimes: Boolean

  data class InsertBroll(
    val assetId: String,
    val source: TimeRange,
    val destination: TimeRange,
    val layout: PresenterLayout = PresenterLayout.OVAL,
    val sourceAudioGain: Float = 0f,
    val transition: TransitionKind = TransitionKind.STRAIGHT_CUT,
  ) : EditOperation {
    override val name: String get() = "InsertBroll"
    override val carriesAuthoritativeTimes: Boolean get() = true
    override fun touchedIds(): List<String> = listOf(assetId)
  }

  data class ReplaceShot(val shotId: String, val assetId: String, val source: TimeRange) : EditOperation {
    override val name: String get() = "ReplaceShot"
    override val carriesAuthoritativeTimes: Boolean get() = true
    override fun touchedIds(): List<String> = listOf(shotId, assetId)
  }

  data class SetShotLayout(val shotId: String, val layout: PresenterLayout) : EditOperation {
    override val name: String get() = "SetLayout"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = listOf(shotId)
  }

  data class SetShotMix(val shotId: String, val sourceAudioGain: Float) : EditOperation {
    override val name: String get() = "SetMix"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = listOf(shotId)
  }

  data class SetShotTransition(val shotId: String, val transition: TransitionKind) : EditOperation {
    override val name: String get() = "SetTransition"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = listOf(shotId)
  }

  data class SetShotPosition(val shotId: String, val position: PresenterPosition) : EditOperation {
    override val name: String get() = "SetPosition"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = listOf(shotId)
  }

  data class AddGraphic(val graphic: Graphic) : EditOperation {
    override val name: String get() = "AddGraphic"
    override val carriesAuthoritativeTimes: Boolean get() = true
    override fun touchedIds(): List<String> = listOf(graphic.id)
  }

  data class SetGraphicTiming(val graphicId: String, val range: TimeRange, val fadeOut: Boolean) : EditOperation {
    override val name: String get() = "SetGraphicTiming"
    override val carriesAuthoritativeTimes: Boolean get() = true
    override fun touchedIds(): List<String> = listOf(graphicId)
  }

  data class LinkGraphic(val graphicId: String, val shotId: String?) : EditOperation {
    override val name: String get() = "LinkGraphic"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = listOfNotNull(graphicId, shotId)
  }

  data class EditCaption(val cueId: String, val text: String) : EditOperation {
    override val name: String get() = "EditCaptionText"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = listOf(cueId)
  }

  data class SetFraming(val framing: Framing) : EditOperation {
    override val name: String get() = "SetFraming"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = listOf("framing")
  }

  data class ApplyOutfit(val shotIds: List<String>, val outfitId: String) : EditOperation {
    override val name: String get() = "ApplyOutfit"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = shotIds
  }

  data class RemoveSpeech(val sentenceId: String, val range: TimeRange) : EditOperation {
    override val name: String get() = "RemoveSpeech"
    override val carriesAuthoritativeTimes: Boolean get() = true
    override fun touchedIds(): List<String> = listOf(sentenceId)
  }

  data class RestoreSpeech(val sentenceId: String) : EditOperation {
    override val name: String get() = "RestoreSpeech"
    override val carriesAuthoritativeTimes: Boolean get() = false
    override fun touchedIds(): List<String> = listOf(sentenceId)
  }

  data class ReplacePerformance(
    val sentenceId: String,
    val takeId: String,
    val measuredDurationUs: Long,
  ) : EditOperation {
    override val name: String get() = "ReplacePerformance"
    override val carriesAuthoritativeTimes: Boolean get() = true
    override fun touchedIds(): List<String> = listOf(sentenceId)
  }
}

/** What was asked, before any time is resolved. */
sealed interface EditIntent {
  /** Footage placed over a selection. Times are resolved by the engine, never taken on trust. */
  data class PlaceFootage(
    val assetId: String,
    val source: SourceSelection,
    val destination: DestinationSelection,
    val layout: PresenterLayout = PresenterLayout.OVAL,
    val sourceAudioGain: Float = 0f,
    val transition: TransitionKind = TransitionKind.STRAIGHT_CUT,
  ) : EditIntent

  /** An operation that already names stable ids and ranges the creator measured. */
  data class Direct(val operation: EditOperation) : EditIntent
}

/** Why an edit was refused. A refused edit writes nothing. */
enum class EditRefusal {
  WRONG_PROJECT,
  STALE_REVISION,
  PREVIEW_INVALIDATED,
  CANCELED_REQUEST,
  ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS,
  ASSISTANT_CANNOT_APPROVE_OWN_PROPOSAL,
  ASSISTANT_CANNOT_PUBLISH,
  UNKNOWN_ASSET,
  UNDECODABLE_ASSET,
  UNKNOWN_TRIM,
  UNKNOWN_SHOT,
  UNKNOWN_GRAPHIC,
  UNKNOWN_CAPTION,
  UNKNOWN_SENTENCE,
  SOURCE_OUTSIDE_ASSET,
  SOURCE_TOO_SHORT,
  DESTINATION_OUTSIDE_PROJECT,
  OVERLAPS_EXISTING_SHOT,
  INVALID_RANGE,
}

/** The result of resolving an intent. */
sealed interface Resolution {
  data class Resolved(
    val operation: EditOperation,
    val measured: MeasuredRange?,
    val sourceRange: TimeRange?,
    val outputFrames: LongRange?,
  ) : Resolution

  data class Refused(val reason: EditRefusal) : Resolution
}

/** A preview of what an edit would do. A change of scope invalidates it. */
data class EditPreview(
  val requestId: String,
  val scope: EditScope,
  val operation: EditOperation,
  val measuredRange: MeasuredRange?,
  val sourceRange: TimeRange?,
  val outputFrames: LongRange?,
  val timeDeltaUs: Long,
  val affectedIds: List<String>,
  val preservedIds: List<String>,
  val changedFacts: List<String>,
) {
  /** A preview belongs to exactly one scope. Anything else must be resolved again. */
  fun isValidFor(scope: EditScope): Boolean = scope == this.scope
}

/** The stored record of one committed edit. */
data class Transaction(
  val id: String,
  val requestId: String,
  val baseRevision: Int,
  val revision: Int,
  val actor: EditActor,
  val proposedBy: EditActor,
  val operation: EditOperation,
  val before: ProjectState,
  val after: ProjectState,
  val created: List<String>,
  val updated: List<String>,
  val undoOf: String? = null,
)

/** The receipt a creator sees and a reviewer checks. */
data class EditReceipt(
  val requestId: String,
  val transactionId: String,
  val actor: EditActor,
  val proposedBy: EditActor,
  val projectId: String,
  val baseRevision: Int,
  val revision: Int,
  val operation: String,
  val sourceAssetId: String?,
  val sourceRange: TimeRange?,
  val destination: TimeRange?,
  val outputFrames: LongRange?,
  val created: List<String>,
  val updated: List<String>,
  val preserved: List<String>,
  val durationDeltaUs: Long,
  val undoOf: String?,
)

/** The durable record: transactions, receipts, the original response per request, and reversals. */
data class EditLedger(
  val transactions: List<Transaction> = emptyList(),
  val receipts: List<EditReceipt> = emptyList(),
  val responses: Map<String, CommitOutcome> = emptyMap(),
  val reversals: Map<String, String> = emptyMap(),
  val canceled: Set<String> = emptySet(),
) {
  fun transaction(id: String): Transaction? = transactions.firstOrNull { it.id == id }
  fun receiptFor(requestId: String): EditReceipt? = receipts.firstOrNull { it.requestId == requestId }
}

/** The approval a creator gives to an assistant's proposal. */
data class Approval(val requestId: String, val approvedBy: EditActor)

/** What a commit produced. */
data class CommitOutcome(
  val state: ProjectState,
  val ledger: EditLedger,
  val receipt: EditReceipt? = null,
  val refusal: EditRefusal? = null,
  /** True when this request had already been committed and the original response was reused. */
  val reusedOriginalResponse: Boolean = false,
) {
  val committed: Boolean get() = receipt != null && refusal == null
}

/** What an undo produced. */
sealed interface UndoOutcome {
  /** A compensating transaction was appended. */
  data class Applied(val state: ProjectState, val ledger: EditLedger, val receipt: EditReceipt) : UndoOutcome

  /** This target was already reversed; the original reversal is returned and nothing is inverted twice. */
  data class AlreadyReversed(
    val reversalTransactionId: String,
    val state: ProjectState,
    val ledger: EditLedger,
  ) : UndoOutcome

  /** Later work depends on the target. Nothing is applied until the conflict is resolved. */
  data class Conflict(
    val dependents: List<Transaction>,
    val state: ProjectState,
    val ledger: EditLedger,
  ) : UndoOutcome

  data class Refused(val reason: EditRefusal, val state: ProjectState, val ledger: EditLedger) : UndoOutcome
}

/** Which rendered assets a commit invalidates, and which keep playing. */
data class RenderPlan(val invalidated: List<String>, val preserved: List<String>)

/** A boundary that moved into a time-locked graphic. */
data class OverlapFinding(val graphicId: String, val boundaryUs: Long)

/** The editing engine: scope, resolve, preview, commit, render, recover. */
object EditEngine {

  // ---- resolve ----------------------------------------------------------------------------------

  fun resolve(
    state: ProjectState,
    scope: EditScope,
    intent: EditIntent,
    frameRate: FrameRate = FrameRate(),
  ): Resolution {
    if (scope.projectId != state.projectId) return Resolution.Refused(EditRefusal.WRONG_PROJECT)
    return when (intent) {
      is EditIntent.PlaceFootage -> resolvePlacement(state, scope, intent, frameRate)
      is EditIntent.Direct -> resolveDirect(scope, intent)
    }
  }

  private fun resolvePlacement(
    state: ProjectState,
    scope: EditScope,
    intent: EditIntent.PlaceFootage,
    frameRate: FrameRate,
  ): Resolution {
    // An assistant may cite a stored trim and stable words, never a time of its own.
    if (scope.actor == EditActor.ASSISTANT) {
      if (intent.source is SourceSelection.Manual) {
        return Resolution.Refused(EditRefusal.ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS)
      }
      if (intent.destination is DestinationSelection.Frames) {
        return Resolution.Refused(EditRefusal.ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS)
      }
    }

    val asset = state.asset(intent.assetId) ?: return Resolution.Refused(EditRefusal.UNKNOWN_ASSET)
    if (!asset.decoded) return Resolution.Refused(EditRefusal.UNDECODABLE_ASSET)

    val source = when (val selection = intent.source) {
      is SourceSelection.Manual -> TimeRange(selection.inUs, selection.outUs)
      is SourceSelection.Stored ->
        state.trim(selection.trimId)?.range ?: return Resolution.Refused(EditRefusal.UNKNOWN_TRIM)
    }
    if (source.isEmpty || source.startUs < 0L || source.endUs > asset.durationUs) {
      return Resolution.Refused(EditRefusal.SOURCE_OUTSIDE_ASSET)
    }

    val measured = when (val destination = intent.destination) {
      is DestinationSelection.Words -> RangeResolver.fromTranscript(
        selection = TextSelection(destination.sentenceId, destination.start, destination.end),
        captionText = state.captionOf(destination.sentenceId),
        alignment = state.alignment,
        sentenceRange = state.segment(destination.sentenceId)?.range,
        frameRate = frameRate,
      ) ?: return Resolution.Refused(EditRefusal.UNKNOWN_SENTENCE)

      is DestinationSelection.Frames -> RangeResolver.fromFrames(
        startFrame = destination.startFrame,
        endFrame = destination.endFrame,
        frameRate = frameRate,
      )
    }
    if (measured.range.isEmpty) return Resolution.Refused(EditRefusal.INVALID_RANGE)

    val destination = frameRate.quantize(measured.range)
    if (destination.endUs > state.durationUs) {
      return Resolution.Refused(EditRefusal.DESTINATION_OUTSIDE_PROJECT)
    }
    if (source.durationUs < destination.durationUs) {
      // A short source would freeze or loop silently, so it is refused instead.
      return Resolution.Refused(EditRefusal.SOURCE_TOO_SHORT)
    }
    if (state.shots.any { it.destination.overlaps(destination) }) {
      return Resolution.Refused(EditRefusal.OVERLAPS_EXISTING_SHOT)
    }

    val frames = frameRate.frameOf(destination.startUs)..frameRate.frameOf(destination.endUs)
    return Resolution.Resolved(
      operation = EditOperation.InsertBroll(
        assetId = intent.assetId,
        source = source,
        destination = destination,
        layout = intent.layout,
        sourceAudioGain = intent.sourceAudioGain.coerceIn(0f, 1f),
        transition = intent.transition,
      ),
      measured = measured.copy(range = destination),
      sourceRange = source,
      outputFrames = frames,
    )
  }

  private fun resolveDirect(scope: EditScope, intent: EditIntent.Direct): Resolution {
    val operation = intent.operation
    if (scope.actor == EditActor.ASSISTANT && operation.carriesAuthoritativeTimes) {
      return Resolution.Refused(EditRefusal.ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS)
    }
    return Resolution.Resolved(operation, measured = null, sourceRange = null, outputFrames = null)
  }

  // ---- preview ----------------------------------------------------------------------------------

  fun preview(
    state: ProjectState,
    scope: EditScope,
    intent: EditIntent,
    frameRate: FrameRate = FrameRate(),
  ): Pair<EditPreview?, EditRefusal?> {
    val resolution = resolve(state, scope, intent, frameRate)
    val resolved = resolution as? Resolution.Resolved ?: return null to (resolution as Resolution.Refused).reason
    val applied = apply(state, resolved.operation)
    val refusal = applied.second
    if (refusal != null) return null to refusal
    val after = applied.first!!
    return EditPreview(
      requestId = scope.requestId,
      scope = scope,
      operation = resolved.operation,
      measuredRange = resolved.measured,
      sourceRange = resolved.sourceRange,
      outputFrames = resolved.outputFrames,
      timeDeltaUs = after.durationUs - state.durationUs,
      affectedIds = affectedIds(state, resolved.operation, after),
      preservedIds = preservedIds(state, after),
      changedFacts = changedFacts(state, after, resolved.operation),
    ) to null
  }

  private fun affectedIds(state: ProjectState, operation: EditOperation, after: ProjectState): List<String> {
    val createdShots = after.shots.map { it.id } - state.shots.map { it.id }.toSet()
    val createdGraphics = after.graphics.map { it.id } - state.graphics.map { it.id }.toSet()
    return (createdShots + createdGraphics + operation.touchedIds() + listOf("composition")).distinct()
  }

  private fun preservedIds(state: ProjectState, after: ProjectState): List<String> {
    val voice = state.speech.map { "voice-" + it.sentenceId }
    val untouchedShots = after.shots.map { it.id }.filter { id -> state.shot(id) != null }
    val sources = state.assets.map { "source-" + it.id }
    return (voice + untouchedShots + sources).distinct()
  }

  private fun changedFacts(state: ProjectState, after: ProjectState, operation: EditOperation): List<String> {
    val facts = mutableListOf<String>()
    if (after.durationUs != state.durationUs) {
      facts += "Project length changes by " + ((after.durationUs - state.durationUs) / 1_000L) + " ms"
    }
    if (after.shots.size != state.shots.size) facts += "One cutaway is added"
    if (after.framing != state.framing) facts += "Output crop changes"
    if (operation is EditOperation.EditCaption) facts += "Displayed caption text changes; speech does not"
    if (operation is EditOperation.ReplacePerformance) facts += "Later speech moves with the new performance"
    return facts
  }

  // ---- commit -----------------------------------------------------------------------------------

  fun commit(
    state: ProjectState,
    ledger: EditLedger,
    preview: EditPreview,
    expectedRevision: Int,
    approval: Approval? = null,
  ): CommitOutcome {
    // A repeated Apply reuses the original response instead of writing a second transaction.
    ledger.responses[preview.requestId]?.let { original ->
      return CommitOutcome(
        state = state,
        ledger = ledger,
        receipt = original.receipt,
        reusedOriginalResponse = true,
      )
    }
    if (preview.requestId in ledger.canceled) {
      return CommitOutcome(state, ledger, refusal = EditRefusal.CANCELED_REQUEST)
    }
    if (preview.scope.projectId != state.projectId) {
      return CommitOutcome(state, ledger, refusal = EditRefusal.WRONG_PROJECT)
    }
    if (expectedRevision != state.revision || preview.scope.workingRevision != state.revision) {
      return CommitOutcome(state, ledger, refusal = EditRefusal.STALE_REVISION)
    }
    if (preview.scope.actor == EditActor.ASSISTANT) {
      // The assistant cannot approve its own proposal.
      val approved = approval != null &&
        approval.requestId == preview.requestId &&
        approval.approvedBy == EditActor.CREATOR
      if (!approved) {
        return CommitOutcome(state, ledger, refusal = EditRefusal.ASSISTANT_CANNOT_APPROVE_OWN_PROPOSAL)
      }
    }

    val applied = apply(state, preview.operation)
    val refusal = applied.second
    if (refusal != null) return CommitOutcome(state, ledger, refusal = refusal)
    val after = applied.first!!.copy(revision = state.revision + 1)

    val createdShots = after.shots.map { it.id } - state.shots.map { it.id }.toSet()
    val createdGraphics = after.graphics.map { it.id } - state.graphics.map { it.id }.toSet()
    val transactionId = "tx-" + (ledger.transactions.size + 1)
    val receipt = EditReceipt(
      requestId = preview.requestId,
      transactionId = transactionId,
      actor = preview.scope.actor,
      proposedBy = preview.scope.actor,
      projectId = state.projectId,
      baseRevision = state.revision,
      revision = after.revision,
      operation = preview.operation.name,
      sourceAssetId = (preview.operation as? EditOperation.InsertBroll)?.assetId
        ?: (preview.operation as? EditOperation.ReplaceShot)?.assetId,
      sourceRange = preview.sourceRange,
      destination = preview.measuredRange?.range
        ?: (preview.operation as? EditOperation.InsertBroll)?.destination,
      outputFrames = preview.outputFrames,
      created = (createdShots + createdGraphics).distinct(),
      updated = preview.operation.touchedIds(),
      preserved = preview.preservedIds,
      durationDeltaUs = after.durationUs - state.durationUs,
      undoOf = null,
    )
    val transaction = Transaction(
      id = transactionId,
      requestId = preview.requestId,
      baseRevision = state.revision,
      revision = after.revision,
      actor = preview.scope.actor,
      proposedBy = preview.scope.actor,
      operation = preview.operation,
      before = state,
      after = after,
      created = receipt.created,
      updated = receipt.updated,
    )
    val committed = CommitOutcome(
      state = after,
      ledger = ledger.copy(
        transactions = ledger.transactions + transaction,
        receipts = ledger.receipts + receipt,
      ),
      receipt = receipt,
    )
    // The response is stored so a duplicate request, even after a restart, returns this one.
    return committed.copy(
      ledger = committed.ledger.copy(responses = committed.ledger.responses + (preview.requestId to committed)),
    )
  }

  /** An explicit cancel. A cancelled proposal creates no transaction and no revision change. */
  fun cancel(state: ProjectState, ledger: EditLedger, requestId: String): Pair<ProjectState, EditLedger> =
    state to ledger.copy(canceled = ledger.canceled + requestId)

  /** Only a creator may publish a file. */
  fun mayPublish(actor: EditActor): Boolean = actor == EditActor.CREATOR

  // ---- recover ----------------------------------------------------------------------------------

  fun undo(
    state: ProjectState,
    ledger: EditLedger,
    targetTransactionId: String,
    actor: EditActor = EditActor.CREATOR,
  ): UndoOutcome {
    val target = ledger.transaction(targetTransactionId)
      ?: return UndoOutcome.Refused(EditRefusal.INVALID_RANGE, state, ledger)

    // Repeated Undo on the same target returns its original reversal.
    ledger.reversals[targetTransactionId]?.let { reversalId ->
      return UndoOutcome.AlreadyReversed(reversalId, state, ledger)
    }

    // Later work that relies on the target is previewed before anything is applied.
    val dependents = ledger.transactions.filter { later ->
      later.id != target.id &&
        later.revision > target.revision &&
        (later.operation.touchedIds().any { it in target.created || it in target.updated } ||
          later.created.any { it in target.created })
    }
    if (dependents.isNotEmpty()) {
      return UndoOutcome.Conflict(dependents, state, ledger)
    }

    val restored = target.before.copy(revision = state.revision + 1)
    val transactionId = "tx-" + (ledger.transactions.size + 1)
    val receipt = EditReceipt(
      requestId = "undo-" + targetTransactionId,
      transactionId = transactionId,
      actor = actor,
      proposedBy = actor,
      projectId = state.projectId,
      baseRevision = state.revision,
      revision = restored.revision,
      operation = "Undo",
      sourceAssetId = null,
      sourceRange = null,
      destination = null,
      outputFrames = null,
      created = emptyList(),
      updated = target.created + target.updated,
      preserved = state.assets.map { "source-" + it.id },
      durationDeltaUs = restored.durationUs - state.durationUs,
      undoOf = target.id,
    )
    val transaction = Transaction(
      id = transactionId,
      requestId = receipt.requestId,
      baseRevision = state.revision,
      revision = restored.revision,
      actor = actor,
      proposedBy = actor,
      operation = target.operation,
      before = state,
      after = restored,
      created = emptyList(),
      updated = receipt.updated,
      undoOf = target.id,
    )
    return UndoOutcome.Applied(
      state = restored,
      ledger = ledger.copy(
        transactions = ledger.transactions + transaction,
        receipts = ledger.receipts + receipt,
        reversals = ledger.reversals + (target.id to transactionId),
      ),
      receipt = receipt,
    )
  }

  // ---- render -----------------------------------------------------------------------------------

  /**
   * Which rendered assets a commit invalidates. Only affected dependencies are invalidated and
   * every earlier asset keeps playing until its replacement passes its checks.
   */
  fun renderPlan(before: ProjectState, after: ProjectState): RenderPlan {
    val changedShots = after.shots.filter { shot -> before.shot(shot.id) != shot }
    val changedGraphics = after.graphics.filter { graphic -> before.graphic(graphic.id) != graphic }
    val changedSpeech = after.speech.filter { segment -> before.segment(segment.sentenceId) != segment }
    val invalidated = (changedShots.map { "shot-" + it.id } +
      changedGraphics.map { "graphic-" + it.id } +
      changedSpeech.map { "voice-" + it.sentenceId } +
      listOf("composition")).distinct()
    val preserved = after.assets.map { "source-" + it.id } +
      after.speech.map { "voice-" + it.sentenceId }.filter { it !in invalidated } +
      after.shots.map { "shot-" + it.id }.filter { it !in invalidated }
    return RenderPlan(invalidated = invalidated, preserved = preserved.distinct())
  }

  // ---- apply ------------------------------------------------------------------------------------

  /** Applies an operation. Returns the new state, or the refusal that leaves everything untouched. */
  fun apply(state: ProjectState, operation: EditOperation): Pair<ProjectState?, EditRefusal?> =
    when (operation) {
      is EditOperation.InsertBroll -> {
        val asset = state.asset(operation.assetId) ?: return null to EditRefusal.UNKNOWN_ASSET
        if (!asset.decoded) return null to EditRefusal.UNDECODABLE_ASSET
        if (operation.source.isEmpty || operation.source.endUs > asset.durationUs) {
          return null to EditRefusal.SOURCE_OUTSIDE_ASSET
        }
        if (operation.destination.isEmpty || operation.destination.endUs > state.durationUs) {
          return null to EditRefusal.DESTINATION_OUTSIDE_PROJECT
        }
        if (operation.source.durationUs < operation.destination.durationUs) {
          return null to EditRefusal.SOURCE_TOO_SHORT
        }
        if (state.shots.any { it.destination.overlaps(operation.destination) }) {
          return null to EditRefusal.OVERLAPS_EXISTING_SHOT
        }
        // The id is derived from what the edit is, so the same edit always produces the same shot.
        val shot = Shot(
          id = "shot-" + operation.assetId + "-" + operation.destination.startUs,
          assetId = operation.assetId,
          source = operation.source,
          destination = operation.destination,
          layout = operation.layout,
          sourceAudioGain = operation.sourceAudioGain,
          transition = operation.transition,
        )
        state.copy(shots = state.shots + shot) to null
      }

      is EditOperation.ReplaceShot -> {
        val shot = state.shot(operation.shotId) ?: return null to EditRefusal.UNKNOWN_SHOT
        val asset = state.asset(operation.assetId) ?: return null to EditRefusal.UNKNOWN_ASSET
        if (operation.source.isEmpty || operation.source.endUs > asset.durationUs) {
          return null to EditRefusal.SOURCE_OUTSIDE_ASSET
        }
        if (operation.source.durationUs < shot.destination.durationUs) {
          return null to EditRefusal.SOURCE_TOO_SHORT
        }
        state.copy(
          shots = state.shots.map { if (it.id == shot.id) it.copy(assetId = asset.id, source = operation.source) else it },
        ) to null
      }

      is EditOperation.SetShotLayout -> {
        state.shot(operation.shotId) ?: return null to EditRefusal.UNKNOWN_SHOT
        state.copy(
          shots = state.shots.map { if (it.id == operation.shotId) it.copy(layout = operation.layout) else it },
        ) to null
      }

      is EditOperation.SetShotMix -> {
        state.shot(operation.shotId) ?: return null to EditRefusal.UNKNOWN_SHOT
        state.copy(
          shots = state.shots.map {
            if (it.id == operation.shotId) it.copy(sourceAudioGain = operation.sourceAudioGain.coerceIn(0f, 1f)) else it
          },
        ) to null
      }

      is EditOperation.SetShotTransition -> {
        state.shot(operation.shotId) ?: return null to EditRefusal.UNKNOWN_SHOT
        state.copy(
          shots = state.shots.map { if (it.id == operation.shotId) it.copy(transition = operation.transition) else it },
        ) to null
      }

      is EditOperation.SetShotPosition -> {
        state.shot(operation.shotId) ?: return null to EditRefusal.UNKNOWN_SHOT
        state.copy(
          shots = state.shots.map { if (it.id == operation.shotId) it.copy(position = operation.position) else it },
        ) to null
      }

      is EditOperation.AddGraphic -> {
        if (operation.graphic.range.isEmpty) return null to EditRefusal.INVALID_RANGE
        if (operation.graphic.range.endUs > state.durationUs) {
          return null to EditRefusal.DESTINATION_OUTSIDE_PROJECT
        }
        state.copy(graphics = state.graphics.filterNot { it.id == operation.graphic.id } + operation.graphic) to null
      }

      is EditOperation.SetGraphicTiming -> {
        state.graphic(operation.graphicId) ?: return null to EditRefusal.UNKNOWN_GRAPHIC
        if (operation.range.isEmpty) return null to EditRefusal.INVALID_RANGE
        state.copy(
          graphics = state.graphics.map {
            if (it.id == operation.graphicId) it.copy(range = operation.range, fadeOut = operation.fadeOut) else it
          },
        ) to null
      }

      is EditOperation.LinkGraphic -> {
        state.graphic(operation.graphicId) ?: return null to EditRefusal.UNKNOWN_GRAPHIC
        if (operation.shotId != null && state.shot(operation.shotId) == null) {
          return null to EditRefusal.UNKNOWN_SHOT
        }
        state.copy(
          graphics = state.graphics.map {
            if (it.id == operation.graphicId) {
              it.copy(linkedShotId = operation.shotId, timeLocked = operation.shotId == null)
            } else {
              it
            }
          },
        ) to null
      }

      is EditOperation.EditCaption -> {
        val cue = state.caption(operation.cueId) ?: return null to EditRefusal.UNKNOWN_CAPTION
        val text = operation.text.trim()
        if (text.isEmpty()) return null to EditRefusal.INVALID_RANGE
        // Displayed text only: the spoken performance is untouched.
        state.copy(captions = state.captions.map { if (it.id == cue.id) it.copy(text = text) else it }) to null
      }

      is EditOperation.SetFraming -> state.copy(framing = operation.framing) to null

      is EditOperation.ApplyOutfit -> {
        val missing = operation.shotIds.filter { state.shot(it) == null }
        if (missing.isNotEmpty()) return null to EditRefusal.UNKNOWN_SHOT
        state.copy(
          shots = state.shots.map { if (it.id in operation.shotIds) it.copy(outfitId = operation.outfitId) else it },
        ) to null
      }

      is EditOperation.RemoveSpeech -> {
        val segment = state.segment(operation.sentenceId) ?: return null to EditRefusal.UNKNOWN_SENTENCE
        val removed = TimeRange(
          operation.range.startUs.coerceAtLeast(segment.startUs),
          operation.range.endUs.coerceAtMost(segment.endUs),
        )
        if (removed.isEmpty) return null to EditRefusal.INVALID_RANGE
        val shortened = segment.durationUs - removed.durationUs
        val retimed = retime(state, operation.sentenceId, shortened, segment.takeId)
        retimed.copy(removals = retimed.removals + SpeechRemoval(operation.sentenceId, removed)) to null
      }

      is EditOperation.RestoreSpeech -> {
        val removal = state.removals.lastOrNull { it.sentenceId == operation.sentenceId }
          ?: return null to EditRefusal.UNKNOWN_SENTENCE
        val segment = state.segment(operation.sentenceId) ?: return null to EditRefusal.UNKNOWN_SENTENCE
        val restored = retime(state, operation.sentenceId, segment.durationUs + removal.range.durationUs, segment.takeId)
        restored.copy(removals = restored.removals - removal) to null
      }

      is EditOperation.ReplacePerformance -> {
        state.segment(operation.sentenceId) ?: return null to EditRefusal.UNKNOWN_SENTENCE
        if (operation.measuredDurationUs <= 0L) return null to EditRefusal.INVALID_RANGE
        retime(state, operation.sentenceId, operation.measuredDurationUs, operation.takeId) to null
      }
    }

  /**
   * Changes one sentence's measured length and moves everything that is anchored to speech after
   * it. Time-locked graphics stay exactly where they are, and every boundary that moved can be
   * rechecked against them.
   */
  fun retime(state: ProjectState, sentenceId: String, newDurationUs: Long, takeId: String): ProjectState {
    val segment = state.segment(sentenceId) ?: return state
    val delta = newDurationUs - segment.durationUs
    if (delta == 0L && segment.takeId == takeId) return state

    val speech = state.speech.map { current ->
      when {
        current.sentenceId == sentenceId -> current.copy(takeId = takeId, endUs = current.startUs + newDurationUs)
        current.startUs >= segment.endUs ->
          current.copy(startUs = current.startUs + delta, endUs = current.endUs + delta)
        else -> current
      }
    }
    val shots = state.shots.map { shot ->
      if (shot.speechAnchored && shot.destination.startUs >= segment.endUs) {
        shot.copy(destination = shot.destination.shifted(delta))
      } else {
        shot
      }
    }
    val graphics = state.graphics.map { graphic ->
      val linked = graphic.linkedShotId?.let { id -> shots.firstOrNull { it.id == id } }
      if (!graphic.timeLocked && linked != null) {
        // A linked graphic follows the shot it is attached to.
        graphic.copy(range = TimeRange(linked.destination.startUs, linked.destination.endUs))
      } else {
        graphic
      }
    }
    val captions = state.captions.map { cue ->
      if (cue.startUs >= segment.endUs) {
        cue.copy(startUs = cue.startUs + delta, endUs = cue.endUs + delta)
      } else {
        cue
      }
    }
    return state.copy(speech = speech, shots = shots, graphics = graphics, captions = captions)
  }

  /** The boundaries that moved into a time-locked graphic because of a retime. */
  fun overlapsAfterRetime(before: ProjectState, after: ProjectState): List<OverlapFinding> {
    val oldBoundaries = before.cutBoundaries.toSet()
    val findings = mutableListOf<OverlapFinding>()
    after.graphics.filter { it.timeLocked }.forEach { graphic ->
      after.cutBoundaries
        .filter { it > graphic.range.startUs && it < graphic.range.endUs }
        .forEach { boundary ->
          if (boundary !in oldBoundaries) findings += OverlapFinding(graphic.id, boundary)
        }
    }
    return findings
  }
}
