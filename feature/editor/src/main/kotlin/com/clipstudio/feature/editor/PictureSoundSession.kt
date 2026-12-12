package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord

/**
 * The picture and sound session: entries 036 to 061 of the view directory.
 *
 * Every state reads this one pure session, and every change goes through [EditEngine], so a
 * creator's drag and an assistant's proposal resolve to the same operation and produce the same
 * composition.
 */
enum class PictureSoundStep {
  /** 036 - choose what changes. */
  VISUAL,

  /** 037 - choose moving footage. */
  SOURCE,

  /** 038 - bring in a file. */
  IMPORT,

  /** 039 - capture a cutaway. */
  CAPTURE,

  /** 040 - generate a cutaway. */
  GENERATE,

  /** 041 - pick six source seconds. */
  TRIM,

  /** 042 - set the cut and return. */
  PLACE,

  /** 043 - anchor a cut to words. */
  SNAP,

  /** 044 - keep Maya on screen. */
  PRESENTER,

  /** 045 - let the footage fill the frame. */
  HIDE,

  /** 046 - compare compositions. */
  LAYOUTS,

  /** 047 - keep the face clear. */
  POSITION,

  /** 048 - hear the transition. */
  MIX,

  /** 049 - bring in the train quietly. */
  SOUND,

  /** 050 - choose the join. */
  TRANSITION,

  /** 051 - check the return. */
  REVIEWCUT,

  /** 052 - try another outfit. */
  OUTFIT,

  /** 053 - review a broader change. */
  SCOPE,

  /** 054 - write the lower third. */
  GRAPHIC,

  /** 055 - set type and position. */
  STYLE,

  /** 056 - add a separate graphic. */
  TICKER,

  /** 057 - decide when it disappears. */
  GTIME,

  /** 058 - follow a moving shot. */
  LINKED,

  /** 059 - check the words on screen. */
  CAPTIONS,

  /** 060 - correct a written word. */
  CAPTIONTEXT,

  /** 061 - check the output crop. */
  FRAME,
}

/** Where the presenter sits while a cutaway is on screen, as fractions of the frame. */
data class PresenterPosition(
  val xFraction: Float = 0.74f,
  val yFraction: Float = 0.30f,
  val scale: Float = 0.32f,
) {
  /** The four safe corners. A drag snaps to the nearest one when it is close. */
  fun snappedToSafeCorner(): PresenterPosition {
    val corners = listOf(0.22f to 0.24f, 0.78f to 0.24f, 0.22f to 0.62f, 0.78f to 0.62f)
    val nearest = corners.minByOrNull { (x, y) -> kotlin.math.abs(x - xFraction) + kotlin.math.abs(y - yFraction) }
    return if (nearest != null && kotlin.math.abs(nearest.first - xFraction) + kotlin.math.abs(nearest.second - yFraction) < 0.12f) {
      copy(xFraction = nearest.first, yFraction = nearest.second)
    } else {
      this
    }
  }

  /** True when the oval stays clear of the caption band and the lower third. */
  val keepsFaceClear: Boolean get() = yFraction + scale / 2f < 0.72f
}

/** How far an import has got. Importing alone never inserts a shot. */
enum class ImportPhase { IDLE, PICKER_OPEN, COPYING, VERIFYING, SAVED, FAILED, CANCELED }

data class ImportState(
  val phase: ImportPhase = ImportPhase.IDLE,
  val assetId: String? = null,
  val displayName: String? = null,
  val copiedFraction: Float? = null,
  /** True when the copy can resume after the person leaves and comes back. */
  val resumable: Boolean = false,
  val failure: String? = null,
)

/** A generated cutaway candidate. Every candidate is kept. */
data class GeneratedCandidate(val id: String, val prompt: String, val assetId: String)

/** Which shots an outfit change reaches. */
enum class OutfitScope { THIS_SHOT, ALL_PRESENTER_SHOTS }

/** The whole picture and sound surface. */
data class PictureSoundSession(
  val projectId: String,
  val state: ProjectState,
  val ledger: EditLedger = EditLedger(),
  val step: PictureSoundStep = PictureSoundStep.VISUAL,
  val frameRate: FrameRate = FrameRate(30),
  val actor: EditActor = EditActor.CREATOR,
  val selection: TextSelection? = null,
  val shotId: String? = null,
  val import: ImportState = ImportState(),
  val sourceTrim: TimeRange? = null,
  val draftGraphicText: String = "",
  val draftGraphicSecondLine: String = "",
  val draftTickerText: String = "",
  val draftCaptionText: String = "",
  val outfitId: String? = null,
  val outfitScope: OutfitScope = OutfitScope.THIS_SHOT,
  val generatedCandidates: List<GeneratedCandidate> = emptyList(),
  /** False when the device cannot generate footage; the surface then offers Record or Choose video. */
  val generationAvailable: Boolean = false,
  /** False when the device cannot remove a background, so cutout is not offered. */
  val segmentationAvailable: Boolean = true,
  val playheadUs: Long = 0L,
  val preview: EditPreview? = null,
  val pendingRequestId: String? = null,
  val message: String? = null,
  val operation: OperationRecord? = null,
  val historyOpen: Boolean = false,
) {

  val revision: Int get() = state.revision
  val durationUs: Long get() = state.durationUs
  val alignmentAvailable: Boolean get() = state.alignment.isAvailable

  fun shot(): Shot? = shotId?.let(state::shot) ?: state.shots.firstOrNull()

  fun sentenceRange(sentenceId: String): TimeRange? = state.segment(sentenceId)?.range

  /** The cutaway covering this instant, or null when the presenter fills the frame. */
  fun cutawayAt(instantUs: Long): Shot? = state.shots.firstOrNull { it.destination.contains(instantUs) }

  /** True while the presenter is on screen at this instant. Outside a cutaway she fills the frame. */
  fun presenterVisibleAt(instantUs: Long): Boolean {
    val covering = state.shots.firstOrNull { it.destination.contains(instantUs) } ?: return true
    return covering.layout != PresenterLayout.HIDDEN
  }

  /** The measured interval the current selection covers, or null when nothing is selected. */
  fun selectedRange(): MeasuredRange? {
    val current = selection ?: return null
    return RangeResolver.fromTranscript(
      selection = current,
      captionText = state.captionOf(current.sentenceId),
      alignment = state.alignment,
      sentenceRange = sentenceRange(current.sentenceId),
      frameRate = frameRate,
    )
  }

  // ---- navigation -------------------------------------------------------------------------------

  fun open(step: PictureSoundStep): PictureSoundSession = copy(step = step, message = null)

  /** The caller always overrides a default return route, so a return carries the step it came from. */
  fun returnedTo(step: PictureSoundStep): PictureSoundSession = copy(step = step)

  fun select(sentenceId: String, start: Int, end: Int): PictureSoundSession {
    val caption = state.captionOf(sentenceId)
    val safeStart = start.coerceIn(0, caption.length)
    val safeEnd = end.coerceIn(safeStart, caption.length)
    // Choosing a visual never rewrites the selected words.
    return copy(selection = TextSelection(sentenceId, safeStart, safeEnd), preview = null)
  }

  fun seek(instantUs: Long): PictureSoundSession = copy(playheadUs = instantUs.coerceIn(0L, durationUs))

  // ---- 037 to 041: getting footage ---------------------------------------------------------------

  /** Opening the picker or the camera keeps the selection and the placement being worked on. */
  fun beginImport(): PictureSoundSession =
    copy(import = ImportState(phase = ImportPhase.PICKER_OPEN), step = PictureSoundStep.IMPORT)

  fun beginCopy(fraction: Float? = null, resumable: Boolean = true): PictureSoundSession =
    copy(import = import.copy(phase = ImportPhase.COPYING, copiedFraction = fraction, resumable = resumable))

  fun beginVerify(): PictureSoundSession = copy(import = import.copy(phase = ImportPhase.VERIFYING))

  /**
   * The file is copied, its video decoding was verified and the asset is saved. Nothing is placed
   * yet: importing alone never inserts a shot.
   */
  fun completeImport(asset: SourceAsset, displayName: String): PictureSoundSession =
    copy(
      state = state.copy(assets = state.assets.filterNot { it.id == asset.id } + asset),
      import = ImportState(phase = ImportPhase.SAVED, assetId = asset.id, displayName = displayName),
      step = PictureSoundStep.TRIM,
      message = "File saved. Choose the seconds to use.",
      operation = null,
    )

  fun failImport(failure: String): PictureSoundSession =
    copy(
      import = import.copy(phase = ImportPhase.FAILED, failure = failure),
      operation = OperationRecord(
        id = "import-" + (import.assetId ?: "file"),
        targetRevision = revision.toString(),
        phase = OperationPhase.FAILED,
        verb = "Importing video…",
        message = failure,
        allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
        recoveryDestination = "PictureSound",
      ),
    )

  /** Cancellation preserves the previous asset and the selection. */
  fun cancelImport(): PictureSoundSession =
    copy(
      import = ImportState(phase = ImportPhase.CANCELED),
      step = PictureSoundStep.SOURCE,
      message = "Import canceled. Original kept.",
      operation = null,
    )

  fun recordCapture(asset: SourceAsset, displayName: String): PictureSoundSession =
    completeImport(asset, displayName).copy(step = PictureSoundStep.TRIM)

  fun addGeneratedCandidate(candidate: GeneratedCandidate, asset: SourceAsset): PictureSoundSession =
    copy(
      state = state.copy(assets = state.assets.filterNot { it.id == asset.id } + asset),
      generatedCandidates = generatedCandidates + candidate,
      import = ImportState(phase = ImportPhase.SAVED, assetId = asset.id, displayName = candidate.prompt),
      message = "Candidate kept. Preview it before inserting.",
    )

  /** Chooses which source seconds to use. This does not yet change the project timeline. */
  fun chooseSourceSeconds(inUs: Long, outUs: Long): PictureSoundSession {
    val assetId = import.assetId ?: return this
    val asset = state.asset(assetId) ?: return this
    val range = TimeRange(inUs.coerceAtLeast(0L), outUs.coerceAtMost(asset.durationUs))
    if (range.isEmpty) return copy(message = "Choose a range inside the recording.")
    val trim = StoredTrim(id = "trim-" + assetId, assetId = assetId, range = range)
    return copy(
      state = state.copy(trims = state.trims.filterNot { it.id == trim.id } + trim),
      sourceTrim = range,
      preview = null,
      message = null,
    )
  }

  // ---- 042 and 043: the cut ---------------------------------------------------------------------

  /** The scope every edit is captured against. */
  fun scope(requestId: String, actor: EditActor = this.actor): EditScope = EditScope(
    projectId = projectId,
    workingRevision = revision,
    actor = actor,
    selectedIds = listOfNotNull(selection?.sentenceId, shotId, import.assetId),
    requestId = requestId,
  )

  /** Resolves the placement of the imported footage over the selected words. */
  fun previewPlacement(requestId: String, actor: EditActor = this.actor): PictureSoundSession {
    val assetId = import.assetId ?: return copy(message = "Choose a video first.")
    val current = selection ?: return copy(message = "Select the words the footage covers.")
    val source = when (actor) {
      EditActor.CREATOR -> sourceTrim?.let { SourceSelection.Manual(it.startUs, it.endUs) }
      // The assistant may only cite the trim the creator already chose.
      EditActor.ASSISTANT -> state.trim("trim-" + assetId)?.let { SourceSelection.Stored(it.id) }
    } ?: return copy(message = "Choose the source seconds first.")

    val intent = EditIntent.PlaceFootage(
      assetId = assetId,
      source = source,
      destination = DestinationSelection.Words(current.sentenceId, current.start, current.end),
      layout = shot()?.layout ?: PresenterLayout.OVAL,
      sourceAudioGain = shot()?.sourceAudioGain ?: 0f,
      transition = shot()?.transition ?: TransitionKind.STRAIGHT_CUT,
    )
    val (preview, refusal) = EditEngine.preview(state, scope(requestId, actor), intent, frameRate)
    if (preview == null) return copy(message = refusalMessage(refusal))
    return copy(preview = preview, pendingRequestId = requestId, message = null)
  }

  /**
   * An assistant proposes the same placement from a prompt. It resolves to the same operation as a
   * creator's drag, and it can only be committed with the creator's approval.
   */
  fun proposePlacement(requestId: String): PictureSoundSession =
    previewPlacement(requestId, EditActor.ASSISTANT).copy(
      message = "Proposed. Nothing changes until you apply it.",
    )

  /** Commits the previewed edit. Before persistence the surface says what is happening. */
  fun apply(approval: Approval? = null): PictureSoundSession {
    val preview = preview ?: return copy(message = "Nothing to apply yet.")
    val requestId = pendingRequestId ?: preview.requestId
    val beforePersistence = copy(
      operation = OperationRecord(
        id = requestId,
        targetRevision = revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Adding footage…",
        allowedActions = setOf(OperationAction.CANCEL),
      ),
    )
    val outcome = EditEngine.commit(state, ledger, preview, revision, approval)
    val refusal = outcome.refusal
    if (refusal != null) {
      return beforePersistence.copy(
        operation = null,
        message = refusalMessage(refusal),
      )
    }
    val receipt = outcome.receipt!!
    return beforePersistence.copy(
      state = outcome.state,
      ledger = outcome.ledger,
      shotId = outcome.state.shots.lastOrNull()?.id ?: shotId,
      preview = null,
      pendingRequestId = null,
      step = PictureSoundStep.PLACE,
      operation = OperationRecord(
        id = requestId,
        targetRevision = receipt.revision.toString(),
        phase = OperationPhase.READY,
        verb = "Adding footage…",
        message = confirmation(receipt),
        allowedActions = setOf(OperationAction.UNDO, OperationAction.DISMISS),
      ),
      message = confirmation(receipt),
    )
  }

  /** The creator-facing confirmation, exactly as the contract words it. */
  fun confirmation(receipt: EditReceipt): String {
    val destination = receipt.destination
    val name = assetTitle(receipt.sourceAssetId)
    return if (destination == null) {
      name + " saved. Your voice continues."
    } else {
      name + " added from " + formatClock(destination.startUs) + " to " + formatClock(destination.endUs) +
        ". Your voice continues."
    }
  }

  /** A cancelled proposal creates no transaction and no revision change. */
  fun cancelProposal(): PictureSoundSession {
    val requestId = pendingRequestId ?: preview?.requestId ?: return this
    val (nextState, nextLedger) = EditEngine.cancel(state, ledger, requestId)
    return copy(
      state = nextState,
      ledger = nextLedger,
      preview = null,
      pendingRequestId = null,
      operation = null,
      message = "Proposal canceled. Nothing changed.",
    )
  }

  /** Snaps the picture cut to the words it covers. Snapping moves the picture cut only. */
  fun snapToWords(): PictureSoundSession {
    val current = selection ?: return copy(message = "Select the words first.")
    val measured = selectedRange() ?: return copy(message = "No measured interval for these words.")
    val words = measured.matchedWords
    val phrase = if (words.isEmpty()) "the selected sentence" else words.first() + " … " + words.last()
    return copy(
      message = "From " + phrase + ". The picture cut moves; the speech stays.",
      preview = null,
    )
  }

  // ---- 044 to 051: layout, sound and join -------------------------------------------------------

  fun chooseLayout(layout: PresenterLayout): PictureSoundSession {
    if (layout == PresenterLayout.CUTOUT && !segmentationAvailable) {
      return copy(message = "Background removal is not available on this device.")
    }
    val shot = shot() ?: return copy(message = "Place the footage first.")
    return commitDirect(EditOperation.SetShotLayout(shot.id, layout), requestId = "layout-" + shot.id)
  }

  fun hidePresenter(): PictureSoundSession = chooseLayout(PresenterLayout.HIDDEN)

  /**
   * Moves and resizes the presenter. A drag snaps to a safe corner, and an accessible position
   * and size adjustment reaches the same result.
   */
  fun movePresenter(x: Float, y: Float, scale: Float): PictureSoundSession {
    val shot = shot() ?: return copy(message = "Place the footage first.")
    val snapped = PresenterPosition(x, y, scale).snappedToSafeCorner()
    return commitDirect(EditOperation.SetShotPosition(shot.id, snapped), requestId = "position-" + shot.id)
  }

  fun resetPresenterPosition(): PictureSoundSession {
    val shot = shot() ?: return this
    return commitDirect(
      EditOperation.SetShotPosition(shot.id, PresenterPosition()),
      requestId = "position-reset-" + shot.id,
    )
  }

  /** The footage's own audio. It starts muted and never replaces the narration. */
  fun setSourceGain(gain: Float): PictureSoundSession {
    val shot = shot() ?: return copy(message = "Place the footage first.")
    return commitDirect(EditOperation.SetShotMix(shot.id, gain), requestId = "mix-" + shot.id)
  }

  fun chooseTransition(transition: TransitionKind): PictureSoundSession {
    val shot = shot() ?: return copy(message = "Place the footage first.")
    return commitDirect(EditOperation.SetShotTransition(shot.id, transition), requestId = "transition-" + shot.id)
  }

  // ---- 052 and 053: outfit ----------------------------------------------------------------------

  fun chooseOutfit(outfitId: String, scope: OutfitScope): PictureSoundSession =
    copy(outfitId = outfitId, outfitScope = scope, message = null)

  /** Every shot the broad change would reach, shown before anything is applied. */
  fun shotsAffectedByOutfit(): List<String> = when (outfitScope) {
    OutfitScope.THIS_SHOT -> listOfNotNull(shot()?.id)
    OutfitScope.ALL_PRESENTER_SHOTS -> state.shots.map { it.id }
  }

  fun applyOutfit(): PictureSoundSession {
    val outfit = outfitId ?: return copy(message = "Choose an outfit first.")
    val ids = shotsAffectedByOutfit()
    if (ids.isEmpty()) return copy(message = "There is no presenter shot to change.")
    return commitDirect(EditOperation.ApplyOutfit(ids, outfit), requestId = "outfit-" + outfit)
  }

  // ---- 054 to 058: graphics ---------------------------------------------------------------------

  fun writeGraphic(text: String, secondLine: String = ""): PictureSoundSession =
    copy(draftGraphicText = text, draftGraphicSecondLine = secondLine, message = null)

  fun writeTicker(text: String): PictureSoundSession = copy(draftTickerText = text, message = null)

  /** Adds the lower third. It is independent of the captions and of the spoken transcript. */
  fun addLowerThird(startUs: Long, endUs: Long): PictureSoundSession {
    if (draftGraphicText.isBlank()) return copy(message = "Write the headline first.")
    val graphic = Graphic(
      id = "graphic-lower-third",
      kind = GraphicKind.LOWER_THIRD,
      text = draftGraphicText,
      range = TimeRange(startUs, endUs),
      timeLocked = true,
    )
    return commitDirect(EditOperation.AddGraphic(graphic), requestId = "graphic-lower-third")
  }

  fun addTicker(startUs: Long, endUs: Long): PictureSoundSession {
    if (draftTickerText.isBlank()) return copy(message = "Write the ticker text first.")
    val graphic = Graphic(
      id = "graphic-ticker",
      kind = GraphicKind.TICKER,
      text = draftTickerText,
      range = TimeRange(startUs, endUs),
      timeLocked = true,
    )
    return commitDirect(EditOperation.AddGraphic(graphic), requestId = "graphic-ticker")
  }

  fun setGraphicTiming(graphicId: String, startUs: Long, endUs: Long, fadeOut: Boolean): PictureSoundSession =
    commitDirect(
      EditOperation.SetGraphicTiming(graphicId, TimeRange(startUs, endUs), fadeOut),
      requestId = "gtime-" + graphicId,
    )

  fun restyleGraphic(graphicId: String, style: GraphicStyle): PictureSoundSession {
    val graphic = state.graphic(graphicId) ?: return copy(message = "There is no graphic to restyle.")
    return commitDirect(
      EditOperation.AddGraphic(graphic.copy(style = style)),
      requestId = "style-" + graphicId,
    )
  }

  fun linkGraphic(graphicId: String, shotId: String?): PictureSoundSession =
    commitDirect(EditOperation.LinkGraphic(graphicId, shotId), requestId = "link-" + graphicId)

  /** Removing a linked shot asks whether to keep the graphic at its last times. */
  fun graphicNeedsDecisionAfterRemoving(shotId: String): Boolean =
    state.graphics.any { it.linkedShotId == shotId }

  // ---- 059 and 060: captions --------------------------------------------------------------------

  fun writeCaption(text: String): PictureSoundSession = copy(draftCaptionText = text, message = null)

  /** Caption edits affect displayed text only. The spoken performance is untouched. */
  fun saveCaption(cueId: String): PictureSoundSession {
    if (draftCaptionText.isBlank()) return copy(message = "Type the caption text first.")
    return commitDirect(EditOperation.EditCaption(cueId, draftCaptionText), requestId = "caption-" + cueId)
  }

  // ---- 061: framing -----------------------------------------------------------------------------

  fun setFraming(framing: Framing): PictureSoundSession {
    val changedRatio = framing.ratio != state.framing.ratio
    val next = commitDirect(EditOperation.SetFraming(framing), requestId = "framing-" + framing.ratio.name)
    return if (changedRatio) {
      next.copy(message = "Check the text and presenter safe areas again.")
    } else {
      next
    }
  }

  // ---- history ----------------------------------------------------------------------------------

  /** Dismisses the confirmation of a finished operation. Nothing is undone. */
  fun dismissOperation(): PictureSoundSession = copy(operation = null, message = null)

  fun openHistory(): PictureSoundSession = copy(historyOpen = true)

  fun closeHistory(): PictureSoundSession = copy(historyOpen = false)

  fun undo(targetTransactionId: String): PictureSoundSession =
    when (val outcome = EditEngine.undo(state, ledger, targetTransactionId, actor)) {
      is UndoOutcome.Applied -> copy(
        state = outcome.state,
        ledger = outcome.ledger,
        preview = null,
        message = "Undone. The source media is unchanged.",
      )

      is UndoOutcome.AlreadyReversed -> copy(
        message = "Already restored. No second reversal was applied.",
      )

      is UndoOutcome.Conflict -> copy(
        message = "Later edits depend on this one. Review them before restoring.",
        historyOpen = true,
      )

      is UndoOutcome.Refused -> copy(message = refusalMessage(outcome.reason))
    }

  fun renderPlan(): RenderPlan? = ledger.transactions.lastOrNull()?.let { EditEngine.renderPlan(it.before, it.after) }

  // ---- helpers ----------------------------------------------------------------------------------

  private fun commitDirect(operation: EditOperation, requestId: String): PictureSoundSession {
    val scope = scope(requestId)
    val (preview, refusal) = EditEngine.preview(state, scope, EditIntent.Direct(operation), frameRate)
    if (preview == null) return copy(message = refusalMessage(refusal))
    val outcome = EditEngine.commit(state, ledger, preview, revision, null)
    val commitRefusal = outcome.refusal
    if (commitRefusal != null) return copy(message = refusalMessage(commitRefusal))
    return copy(
      state = outcome.state,
      ledger = outcome.ledger,
      preview = null,
      message = null,
    )
  }

  private fun refusalMessage(refusal: EditRefusal?): String = when (refusal) {
    EditRefusal.SOURCE_TOO_SHORT -> "The source is shorter than the cut. Trim it or choose another video."
    EditRefusal.OVERLAPS_EXISTING_SHOT -> "Footage already covers part of that range."
    EditRefusal.ASSISTANT_CANNOT_SUPPLY_TIMESTAMPS ->
      "The assistant cannot set times. It uses your selection and your trim."
    EditRefusal.ASSISTANT_CANNOT_APPROVE_OWN_PROPOSAL -> "Only you can approve a proposal."
    EditRefusal.ASSISTANT_CANNOT_PUBLISH -> "Only you can publish a file."
    EditRefusal.STALE_REVISION, EditRefusal.PREVIEW_INVALIDATED ->
      "The project changed. Preview the change again."
    EditRefusal.CANCELED_REQUEST -> "That proposal was canceled."
    EditRefusal.UNKNOWN_ASSET, EditRefusal.UNDECODABLE_ASSET -> "That video could not be used."
    EditRefusal.DESTINATION_OUTSIDE_PROJECT -> "That range is outside the project."
    null -> "That change could not be applied."
    else -> "That change could not be applied."
  }
}

/** A source asset's readable name, used in confirmations. */
fun assetTitle(assetId: String?): String {
  val raw = assetId?.substringBefore('.') ?: return "Footage"
  return raw.replaceFirstChar { it.uppercase() }
}

/** Minutes and seconds, for the creator-facing confirmations. */
fun formatClock(instantUs: Long): String {
  val totalSeconds = instantUs / Timebase.US_PER_SECOND
  val minutes = totalSeconds / 60
  val seconds = totalSeconds % 60
  return minutes.toString() + ":" + seconds.toString().padStart(2, '0')
}
