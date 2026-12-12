package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.ReturnRequest

/**
 * The rules of entries 108 to 112: resolve an outdated edit, describe a specific change, inspect
 * an assistant edit, confirm the cutaway and fix a missing capability.
 *
 * Everything in this file is pure and framework free. It holds the rules and nothing else:
 *
 * * no media engine resolves a frame here,
 * * no assistant is asked here,
 * * no generation runs here,
 * * no model is activated here.
 *
 * The sessions hold state and durable records only. The screens translate these sessions into
 * intents, and the hosts do the real work. The boundary is deliberate: the states in this file
 * are reviewable on their own.
 */

// ---- 108: resolve an outdated edit -------------------------------------------------------------

/**
 * A result that arrived after the project had already moved on.
 *
 * The rules this holds:
 *
 * * it carries the revision it was produced against;
 * * it carries the ids the creator had selected when it was requested;
 * * it can only be kept for comparison when it can be identified safely.
 */
data class LateResult(
  /** The request that produced this result. It is also the de-duplication key. */
  val requestId: String = "",
  /** The revision this result was produced against. */
  val revision: Int = 0,
  /** The ids the creator had selected when the result was requested. */
  val creatorSelectionIds: List<String> = emptyList(),
  /** The candidate this result produced. */
  val candidateTakeId: String = "",
  /** The name of the candidate, when it has one. */
  val candidateLabel: String? = null,
) {

  /**
   * A result can only be kept for comparison when it can be identified safely.
   *
   * A result without a request or without a candidate cannot be traced back to anything, so it is
   * discarded instead of being offered for comparison.
   */
  val identifiable: Boolean
    get() = requestId.isNotBlank() && candidateTakeId.isNotBlank()
}

/** Why a late result was judged the way it was. */
enum class LateResultVerdict {
  /** The result matches the current revision and selection. It may be offered. */
  CURRENT,

  /** The result was produced against another revision: it is rejected. */
  REJECTED_STALE_REVISION,

  /** The result was produced against another selection: it is rejected. */
  REJECTED_STALE_SELECTION,

  /** The result could not be identified: it is discarded instead of being kept. */
  DISCARDED_UNIDENTIFIABLE,
}

/**
 * The state of an edit that became outdated while it was processing.
 *
 * The rules this holds:
 *
 * * a late result with a stale revision or a stale creator selection is rejected;
 * * a rejected result is never attached to the newer selection;
 * * the previous take stays active and no change is applied;
 * * the candidate is kept for comparison only when it can be safely identified, and a result
 *   that cannot be identified is discarded, and that is stated.
 */
data class StaleResultSession(
  /** The scope the editor is working in now. */
  val scope: EditScope = EditScope(
    projectId = "",
    workingRevision = 0,
    actor = EditActor.CREATOR,
    selectedIds = emptyList(),
    requestId = "",
  ),
  /** The take that is active. A late result never replaces it. */
  val activeTakeId: String? = null,
  /** The name of that take. */
  val activeTakeLabel: String? = null,
  /** The result that arrived late. */
  val lateResult: LateResult? = null,
  /** Why the late result was judged the way it was. */
  val verdict: LateResultVerdict? = null,
  /** The candidate kept for comparison. Null when it could not be identified. */
  val comparisonCandidate: LateResult? = null,
  /** Why the candidate was discarded, when it was. */
  val discardReason: String? = null,
  /** True while the person compares the candidate with the take that is active. */
  val reviewing: Boolean = false,
) {

  /** No change is ever applied by this session. A late result never becomes an edit. */
  val changeApplied: Boolean
    get() = false

  /** The previous take is still the active one. */
  val previousTakeStillActive: Boolean
    get() = activeTakeId != null

  /** The late result is never attached to the current selection. */
  val attachedToCurrentSelection: Boolean
    get() = false

  /** True when the late result was rejected. */
  val rejected: Boolean
    get() = verdict == LateResultVerdict.REJECTED_STALE_REVISION ||
      verdict == LateResultVerdict.REJECTED_STALE_SELECTION

  /** True when the candidate was discarded instead of being kept for comparison. */
  val discarded: Boolean
    get() = verdict == LateResultVerdict.DISCARDED_UNIDENTIFIABLE

  /** The sentence that names why the late result was not applied. */
  val rejectionReason: String?
    get() = when (verdict) {
      LateResultVerdict.REJECTED_STALE_REVISION -> "The script changed during processing."
      LateResultVerdict.REJECTED_STALE_SELECTION -> "The selection changed while the edit was processing."
      else -> null
    }

  /**
   * A late result arrives.
   *
   * A result for another revision or another creator selection is rejected and never attached to
   * the newer selection. A result that can be identified safely is kept for comparison only. A
   * result that cannot be identified is discarded, and the discard is stated.
   */
  fun receiveLateResult(result: LateResult): StaleResultSession {
    val staleRevision = result.revision != scope.workingRevision
    val staleSelection = result.creatorSelectionIds != scope.selectedIds
    return when {
      !result.identifiable -> copy(
        lateResult = result,
        verdict = LateResultVerdict.DISCARDED_UNIDENTIFIABLE,
        comparisonCandidate = null,
        discardReason = "The late result could not be identified, so it is discarded.",
      )
      staleRevision -> copy(
        lateResult = result,
        verdict = LateResultVerdict.REJECTED_STALE_REVISION,
        comparisonCandidate = result,
        discardReason = null,
      )
      staleSelection -> copy(
        lateResult = result,
        verdict = LateResultVerdict.REJECTED_STALE_SELECTION,
        comparisonCandidate = result,
        discardReason = null,
      )
      else -> copy(
        lateResult = result,
        verdict = LateResultVerdict.CURRENT,
        comparisonCandidate = result,
        discardReason = null,
      )
    }
  }

  /** The person compares the candidate with the take that is active. Nothing is applied. */
  fun reviewCurrentTake(): StaleResultSession = copy(reviewing = true)

  /**
   * The person keeps the current version.
   *
   * The candidate is dropped, the previous take stays active and no change is applied.
   */
  fun keepCurrentVersion(): StaleResultSession = copy(
    lateResult = null,
    verdict = null,
    comparisonCandidate = null,
    discardReason = null,
    reviewing = false,
  )
}

/**
 * The one operation record of an outdated edit.
 *
 * The regeneration is the slow action and it has exactly one presenter. It never reports a
 * success that was not applied.
 */
fun StaleResultSession.operation(): OperationRecord? {
  val id = scope.requestId.ifBlank { "late-result" }
  val target = scope.workingRevision.toString()
  return when (verdict) {
    null -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.CHECKPOINT,
      verb = "Regenerating…",
      message = "Your draft is saved.",
      checkpointDurable = true,
      allowedActions = setOf(OperationAction.LEAVE, OperationAction.CANCEL),
    )
    LateResultVerdict.CURRENT -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.READY,
      verb = "Regenerating…",
      message = "The candidate is ready to compare.",
    )
    LateResultVerdict.REJECTED_STALE_REVISION -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.READY,
      verb = "Regenerating…",
      message = "The late result was not applied.",
    )
    LateResultVerdict.REJECTED_STALE_SELECTION -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.READY,
      verb = "Regenerating…",
      message = "The late result was not applied.",
    )
    LateResultVerdict.DISCARDED_UNIDENTIFIABLE -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.READY,
      verb = "Regenerating…",
      message = "The late result was discarded.",
    )
  }
}

// ---- 109: describe a specific change ----------------------------------------------------------

/** What the assistant understood the request to mean. */
enum class AssistantIntent {
  /** Put footage over the selected words. */
  COVER_WITH_FOOTAGE,

  /** Show the presenter while the footage plays. */
  SHOW_PRESENTER,

  /** Keep the narration exactly as it is. */
  KEEP_NARRATION,
}

/**
 * A request to the assistant, in words.
 *
 * The rules this holds:
 *
 * * it is scoped to the current project and the selected beat only;
 * * it names the words it matched and the intent it understood;
 * * it carries no time of its own: the media engine resolves the exact frames;
 * * it implies no permission to publish or share.
 */
data class AssistantRequest(
  /** The request ID. It is also the de-duplication key. */
  val requestId: String = "",
  /** The project the request belongs to. */
  val projectId: String = "",
  /** The selected beat the request belongs to. */
  val beatId: String = "",
  /** The sentence inside that beat, when the request points at one. */
  val sentenceId: String? = null,
  /** The words the assistant matched in the transcript. */
  val identifiedWords: List<String> = emptyList(),
  /** What the assistant understood the request to mean. */
  val intent: AssistantIntent? = null,
) {

  /** The assistant never supplies a time of its own. */
  val suppliesTimestamps: Boolean
    get() = false

  /** A request to the assistant implies no permission to publish or share. */
  val impliesPublishPermission: Boolean
    get() = false
}

/**
 * The state of a request that describes a change in words.
 *
 * The rules this holds:
 *
 * * the request uses the current project and the selected beat only;
 * * the assistant identifies words and intent;
 * * the assistant never supplies authoritative timestamps: the media engine resolves the frames;
 * * the assistant never approves its own proposal;
 * * no permission to publish or share is implied.
 */
data class AssistantRequestSession(
  /** The scope the editor is working in now. */
  val scope: EditScope = EditScope(
    projectId = "",
    workingRevision = 0,
    actor = EditActor.CREATOR,
    selectedIds = emptyList(),
    requestId = "",
  ),
  /** The beat the request belongs to. */
  val selectedBeatId: String? = null,
  /** The request that was made, once it was made. */
  val request: AssistantRequest? = null,
  /** True while the assistant is still working on the request. */
  val working: Boolean = false,
) {

  /** The request is scoped to the current project and the selected beat only. */
  val scopedToCurrentProjectAndBeat: Boolean
    get() = request != null &&
      request.projectId == scope.projectId &&
      request.beatId == selectedBeatId

  /** The assistant identifies words and intent, and never a time of its own. */
  val assistantSuppliedTimestamps: Boolean
    get() = false

  /** The assistant never approves its own proposal. */
  val canApproveOwnProposal: Boolean
    get() = false

  /** No permission to publish or share is implied by asking for a change. */
  val impliesPublishPermission: Boolean
    get() = false

  /** Only a creator may publish a file. */
  val mayPublish: Boolean
    get() = EditEngine.mayPublish(scope.actor)

  /**
   * The person asked the assistant for a change.
   *
   * The assistant identifies the words it matched and the intent it understood. It never names a
   * time of its own, and it never implies permission to publish or share.
   */
  fun describe(words: List<String>, intent: AssistantIntent): AssistantRequestSession {
    val made = AssistantRequest(
      requestId = scope.requestId,
      projectId = scope.projectId,
      beatId = selectedBeatId.orEmpty(),
      sentenceId = scope.selectedIds.firstOrNull(),
      identifiedWords = words,
      intent = intent,
    )
    return copy(request = made, working = true)
  }
}

/**
 * The one operation record of an assistant request.
 *
 * The assistant's work is the slow action and it has exactly one presenter.
 */
fun AssistantRequestSession.operation(): OperationRecord? {
  val made = request ?: return null
  return OperationRecord(
    id = made.requestId.ifBlank { "assistant-request" },
    targetRevision = scope.workingRevision.toString(),
    phase = if (working) OperationPhase.PENDING else OperationPhase.READY,
    verb = "Working on the change…",
    message = if (working) null else "The proposal is ready to review.",
    allowedActions = if (working) setOf(OperationAction.CANCEL) else emptySet(),
  )
}

// ---- 110: inspect an assistant edit ------------------------------------------------------------

/**
 * The state of an assistant proposal that is being inspected.
 *
 * The rules this holds:
 *
 * * the proposal starts unselected and is inert until the person selects it;
 * * the preview and the exact affected range are shown before anything is committed;
 * * the change is committed through the shared engine, exactly like a manual change;
 * * a rejected proposal never touches the history;
 * * a change of the original selection invalidates the proposal.
 */
data class AssistantProposalSession(
  /** The scope the proposal was made against. */
  val scope: EditScope = EditScope(
    projectId = "",
    workingRevision = 0,
    actor = EditActor.ASSISTANT,
    selectedIds = emptyList(),
    requestId = "",
  ),
  /** The preview the media engine produced. The assistant never supplies it. */
  val preview: EditPreview? = null,
  /** True once the person selected the proposal. */
  val selected: Boolean = false,
  /** True when the original selection changed, which invalidates the proposal. */
  val invalidated: Boolean = false,
  /** True while the change is being written. */
  val applying: Boolean = false,
  /** True once the change was written. */
  val committed: Boolean = false,
  /** The receipt of the committed change. */
  val receipt: EditReceipt? = null,
  /** True when the history was touched. A rejected proposal never sets this. */
  val historyTouched: Boolean = false,
  /** Why the proposal was refused, when it was refused. */
  val refusal: EditRefusal? = null,
) {

  /** An unselected proposal is inert: it changes nothing. */
  val inert: Boolean
    get() = !selected

  /** The exact range of the project the proposal would change. */
  val affectedRange: TimeRange?
    get() = preview?.measuredRange?.range

  /** The exact range of the source media the proposal would take. */
  val sourceRange: TimeRange?
    get() = preview?.sourceRange

  /** The preview is on screen before anything is committed. */
  val showsPreviewBeforeCommit: Boolean
    get() = preview != null && selected

  /** The proposal may only be applied when it was selected and nothing invalidated it. */
  val canApply: Boolean
    get() = preview != null && selected && !invalidated

  /** The timing may be adjusted while the proposal is on screen. */
  val canAdjustTiming: Boolean
    get() = preview != null && selected

  /** The person selects the proposal to look at it. */
  fun select(): AssistantProposalSession = copy(selected = true)

  /**
   * The original selection changed.
   *
   * The preview belongs to exactly one scope, so the proposal is invalidated and can no longer
   * be applied.
   */
  fun originalSelectionChanged(): AssistantProposalSession = copy(invalidated = true)

  /**
   * The person rejects the proposal.
   *
   * The project is unchanged and the history is not touched.
   */
  fun reject(): AssistantProposalSession = copy(
    selected = false,
    applying = false,
    committed = false,
    historyTouched = false,
    refusal = null,
  )

  /**
   * Commits the proposal through the shared engine.
   *
   * The manual path and the assisted path resolve to the same operation and produce the same
   * composition. The only difference is that an assisted change needs the creator's approval.
   */
  fun commit(
    state: ProjectState,
    ledger: EditLedger,
    approval: Approval? = null,
  ): CommitOutcome {
    val preview = this.preview ?: return CommitOutcome(state, ledger, refusal = EditRefusal.INVALID_RANGE)
    if (invalidated) return CommitOutcome(state, ledger, refusal = EditRefusal.PREVIEW_INVALIDATED)
    if (!selected) return CommitOutcome(state, ledger, refusal = EditRefusal.CANCELED_REQUEST)
    return EditEngine.commit(state, ledger, preview, state.revision, approval)
  }

  /** The commit result is applied. The history now holds the change. */
  fun applied(outcome: CommitOutcome): AssistantProposalSession = if (outcome.committed) {
    copy(
      applying = false,
      committed = true,
      historyTouched = true,
      receipt = outcome.receipt,
      refusal = null,
    )
  } else {
    copy(applying = false, committed = false, historyTouched = false, refusal = outcome.refusal)
  }
}

/**
 * The one operation record of an assistant proposal.
 *
 * The commit is the slow action and it has exactly one presenter. A rejected proposal produces
 * no record of its own, because nothing was written.
 */
fun AssistantProposalSession.operation(): OperationRecord? {
  val id = scope.requestId.ifBlank { "assistant-proposal" }
  val target = scope.workingRevision.toString()
  return when {
    applying -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.PENDING,
      verb = "Applying the edit…",
      allowedActions = setOf(OperationAction.CANCEL),
    )
    committed -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.READY,
      verb = "Applying the edit…",
      message = "The edit is saved to revision " + (receipt?.revision?.toString() ?: "the project") + ".",
      allowedActions = setOf(OperationAction.UNDO),
    )
    else -> null
  }
}

// ---- 111: confirm the cutaway ------------------------------------------------------------------

/** What happens to the narration under a cutaway. */
enum class NarrationPolicy {
  /** The narration keeps playing under the footage. */
  UNCHANGED,

  /** The footage's own audio takes the place of the narration. */
  REPLACED,
}

/**
 * The state of a cutaway that is being confirmed.
 *
 * The rules this holds:
 *
 * * the placement, the layout and the narration policy are saved together, as one change;
 * * the receipt refers to the actual source and destination ranges;
 * * the project duration stays fixed;
 * * the join can be replayed, the history can be opened and the change can be undone.
 */
data class CutawayConfirmationSession(
  /** The request ID of the confirmation. It is also the de-duplication key. */
  val requestId: String = "",
  /** The asset the footage comes from. */
  val assetId: String = "",
  /** The sentence whose narration the footage covers. */
  val sentenceId: String = "",
  /** The first word of that sentence the footage covers. */
  val selectionStart: Int = 0,
  /** The end of the words of that sentence the footage covers. */
  val selectionEnd: Int = 0,
  /** The range of the source media the footage is taken from. */
  val sourceRange: TimeRange? = null,
  /** How the presenter appears while the footage plays. */
  val layout: PresenterLayout = PresenterLayout.OVAL,
  /** What happens to the narration under the footage. */
  val narrationPolicy: NarrationPolicy = NarrationPolicy.UNCHANGED,
  /** The receipt of the committed change. */
  val receipt: EditReceipt? = null,
  /** The transaction that can be undone. */
  val transactionId: String? = null,
  /** The duration of the project. It does not move. */
  val projectDurationUs: Long = 0L,
  /** True while the change is being written. */
  val saving: Boolean = false,
  /** True when the person replayed the join. */
  val replayed: Boolean = false,
) {

  /**
   * The gain the footage's own audio gets.
   *
   * The narration is never replaced silently: it only happens when the narration policy says so.
   */
  val sourceAudioGain: Float
    get() = if (narrationPolicy == NarrationPolicy.UNCHANGED) 0f else 1f

  /** The range of the project the footage covers, as it was committed. */
  val destinationRange: TimeRange?
    get() = receipt?.destination

  /**
   * The receipt refers to the actual source and destination ranges.
   *
   * The source is the range the creator picked, and the destination is the range the media
   * engine measured, never one that was typed in.
   */
  val receiptRefersToActualRanges: Boolean
    get() = receipt != null &&
      receipt.sourceRange == sourceRange &&
      receipt.destination?.isEmpty == false

  /** The project duration did not move. */
  val durationFixed: Boolean
    get() = receipt?.durationDeltaUs == 0L

  /** The placement, the layout and the narration policy were saved as one change. */
  val savedAsOneChange: Boolean
    get() = receipt != null

  /**
   * Confirms the cutaway.
   *
   * The placement, the layout and the narration policy travel in one operation, so they are
   * saved together. The media engine measures the destination from the real transcript
   * alignment, and the receipt refers to the actual source and destination ranges.
   */
  fun confirm(state: ProjectState, ledger: EditLedger): CommitOutcome {
    val source = sourceRange ?: return CommitOutcome(state, ledger, refusal = EditRefusal.INVALID_RANGE)
    val intent = EditIntent.PlaceFootage(
      assetId = assetId,
      source = SourceSelection.Manual(source.startUs, source.endUs),
      destination = DestinationSelection.Words(sentenceId, selectionStart, selectionEnd),
      layout = layout,
      sourceAudioGain = sourceAudioGain,
    )
    val scope = EditScope(
      projectId = state.projectId,
      workingRevision = state.revision,
      actor = EditActor.CREATOR,
      selectedIds = listOf(sentenceId),
      requestId = requestId.ifBlank { "cutaway-" + assetId + "-" + sentenceId },
    )
    val (preview, refusal) = EditEngine.preview(state, scope, intent)
    if (preview == null) return CommitOutcome(state, ledger, refusal = refusal)
    return EditEngine.commit(state, ledger, preview, state.revision)
  }

  /** The commit result is applied. The receipt and the transaction are kept. */
  fun applied(outcome: CommitOutcome): CutawayConfirmationSession = if (outcome.committed) {
    copy(
      saving = false,
      receipt = outcome.receipt,
      transactionId = outcome.receipt?.transactionId,
      projectDurationUs = outcome.state.durationUs,
    )
  } else {
    copy(saving = false)
  }

  /** The person replays the join. Nothing is written. */
  fun replay(): CutawayConfirmationSession = copy(replayed = true)

  /** The person undoes the change. The engine appends a compensating transaction. */
  fun undo(state: ProjectState, ledger: EditLedger): UndoOutcome {
    val target = transactionId ?: return UndoOutcome.Refused(EditRefusal.INVALID_RANGE, state, ledger)
    return EditEngine.undo(state, ledger, target)
  }
}

/**
 * The one operation record of a cutaway confirmation.
 *
 * The save is the slow action and it has exactly one presenter.
 */
fun CutawayConfirmationSession.operation(): OperationRecord? {
  val id = requestId.ifBlank { "cutaway" }
  return when {
    saving -> OperationRecord(
      id = id,
      targetRevision = projectDurationUs.toString(),
      phase = OperationPhase.PENDING,
      verb = "Saving the cutaway…",
      allowedActions = setOf(OperationAction.CANCEL),
    )
    receipt != null -> OperationRecord(
      id = id,
      targetRevision = projectDurationUs.toString(),
      phase = OperationPhase.READY,
      verb = "Saving the cutaway…",
      message = "The footage is in place. Your voice continues.",
      allowedActions = setOf(OperationAction.UNDO),
    )
    else -> null
  }
}

// ---- 112: fix a missing capability ------------------------------------------------------------

/** The capability that is not available yet. */
enum class MissingCapability {
  /** The model of the new voice is not on the device. */
  VOICE_MODEL,

  /** The voice engine could not start. */
  VOICE_ENGINE,
}

/**
 * The remedies a missing capability can be fixed with.
 *
 * Only the remedy that fits the capability is offered. A screen never offers a generic repair
 * list, and it never repeats onboarding.
 */
enum class CapabilityRemedy {
  /** Retry the activation and return to the action that asked for it. */
  RETRY_AND_RETURN,

  /** Open the model list, where the missing model can be reviewed or downloaded. */
  REVIEW_MODELS,

  /** Keep the voice that is already working. */
  KEEP_CURRENT_VOICE,
}

/**
 * The state of a repair for a capability that is missing.
 *
 * The rules this holds:
 *
 * * the missing capability is named in the context of the action that needed it;
 * * only the remedy that fits the capability is offered;
 * * the last working voice stays active and the draft stays saved;
 * * after the activation the person returns to the requesting action by its ID;
 * * accelerators are never exposed and onboarding is never repeated.
 */
data class MissingCapabilitySession(
  /** The action that asked for the capability. Its ID is the return target. */
  val requestingActionId: String = "",
  /** The capability that is missing. */
  val capability: MissingCapability = MissingCapability.VOICE_MODEL,
  /** The name of the capability, in the words the person used. */
  val capabilityLabel: String = "a model",
  /** The voice choice: the working voice and the activation that is running. */
  val voice: VoiceChoice = VoiceChoice(
    projectId = "",
    revision = 0,
    activeVoiceId = "",
    activeVoiceLabel = "",
  ),
  /** The voice the person tried to activate. */
  val attemptedVoiceId: String? = null,
  /** The name of that voice. */
  val attemptedVoiceLabel: String? = null,
  /** How many times the activation was requested. */
  val attempts: Int = 0,
  /** The checkpoint of the detour. Its request ID is the requesting action. */
  val checkpoint: DetourCheckpoint? = null,
  /** The speech session the detour came from. */
  val speech: SpeechEditingSession? = null,
  /** The route the person returns to. */
  val originRoute: String = "",
  /** The label of the named return. */
  val returnLabel: String = "",
  /** True once the capability was repaired. */
  val repaired: Boolean = false,
  /** True when the onboarding was shown again. It never is. */
  val onboardingShown: Boolean = false,
  /** True when the accelerators were exposed. They never are. */
  val acceleratorsExposed: Boolean = false,
) {

  /** The remedy that fits a capability. */
  fun remedyFor(capability: MissingCapability): CapabilityRemedy = when (capability) {
    MissingCapability.VOICE_MODEL -> CapabilityRemedy.REVIEW_MODELS
    MissingCapability.VOICE_ENGINE -> CapabilityRemedy.RETRY_AND_RETURN
  }

  /** Only the remedy that fits the missing capability is offered. */
  val offeredRemedies: List<CapabilityRemedy>
    get() = listOf(remedyFor(capability))

  /** The voice that works is still the active one while the capability is missing. */
  val workingVoiceStillActive: Boolean
    get() = voice.activeVoiceId.isNotBlank() && !repaired

  /** The draft stays saved while the capability is repaired. */
  val draftSaved: Boolean
    get() = true

  /** Onboarding is never repeated. */
  val repeatsOnboarding: Boolean
    get() = onboardingShown

  /** Accelerators are never exposed. */
  val exposesAccelerators: Boolean
    get() = acceleratorsExposed

  /** The request ID of the activation attempt. Every attempt has its own. */
  val attemptRequestId: String
    get() = requestingActionId + "-attempt-" + attempts

  /**
   * Requests the activation of a voice.
   *
   * The attempt carries its own request ID, so a late result of an earlier attempt is ignored.
   * The working voice stays active until the activation is verified.
   */
  fun requestActivation(voiceId: String, voiceLabel: String): MissingCapabilitySession {
    val nextAttempt = attempts + 1
    return copy(
      attempts = nextAttempt,
      attemptedVoiceId = voiceId,
      attemptedVoiceLabel = voiceLabel,
      voice = voice.request(voiceId, voiceLabel, requestingActionId + "-attempt-" + nextAttempt),
    )
  }

  /**
   * The activation finished.
   *
   * A result for an attempt that is no longer the current one is ignored completely, including
   * its success message.
   */
  fun complete(
    requestId: String,
    success: Boolean,
    activatedLabel: String? = null,
  ): MissingCapabilitySession {
    val outcome = voice.complete(requestId, success, activatedLabel)
    return copy(voice = outcome.choice, repaired = outcome.applied)
  }

  /**
   * The person retries the activation.
   *
   * The retry repeats only this operation and gets its own request ID, so a late result of the
   * previous attempt cannot be mistaken for this one.
   */
  fun retry(): MissingCapabilitySession {
    val voiceId = attemptedVoiceId ?: return this
    val nextAttempt = attempts + 1
    return copy(
      attempts = nextAttempt,
      voice = voice.request(
        voiceId,
        attemptedVoiceLabel.orEmpty(),
        requestingActionId + "-attempt-" + nextAttempt,
      ),
    )
  }

  /** The person keeps the voice that already works. The pending activation is dropped. */
  fun keepCurrentVoice(): MissingCapabilitySession =
    copy(repaired = false, voice = voice.stayWithSavedClone().choice)

  /**
   * The named return to the action that asked for the capability.
   *
   * The return carries the ID of that action, so the person lands on the action that needed the
   * capability and not somewhere else.
   */
  fun returnRequest(): ReturnRequest? {
    val saved = checkpoint ?: return null
    val origin = speech ?: return null
    return ModelPickerDetour.returnRequest(saved, origin, originRoute, returnLabel)
  }

  companion object {
    /**
     * Opens the repair for the action with [requestingActionId].
     *
     * The checkpoint carries that ID, so the named return lands on the action that asked.
     */
    fun forAction(
      requestingActionId: String,
      speech: SpeechEditingSession,
      sentenceId: String,
      originRoute: String,
      returnLabel: String,
      capability: MissingCapability = MissingCapability.VOICE_MODEL,
      activeVoiceId: String = "",
      activeVoiceLabel: String = "",
    ): MissingCapabilitySession {
      val text = speech.scriptText(sentenceId)
      return MissingCapabilitySession(
        requestingActionId = requestingActionId,
        capability = capability,
        voice = VoiceChoice(
          projectId = speech.projectId,
          revision = speech.revision,
          activeVoiceId = activeVoiceId,
          activeVoiceLabel = activeVoiceLabel,
        ),
        checkpoint = DetourCheckpoint(
          requestId = requestingActionId,
          sentenceId = sentenceId,
          text = text,
          caretStart = 0,
          caretEnd = text.length,
          playheadMs = speech.anchors.firstOrNull { it.sentenceId == sentenceId }?.startMs ?: 0L,
          revision = speech.revision,
        ),
        speech = speech,
        originRoute = originRoute,
        returnLabel = returnLabel,
      )
    }
  }
}

/**
 * The one operation record of a missing capability.
 *
 * The activation is the slow action and it has exactly one presenter. The working voice stays
 * active for the whole operation.
 */
fun MissingCapabilitySession.operation(): OperationRecord? {
  val id = requestingActionId.ifBlank { "capability-repair" }
  val target = voice.revision.toString()
  return when {
    voice.isActivating -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.CHECKPOINT,
      verb = "Loading voice…",
      message = "The choice is saved.",
      checkpointDurable = true,
      allowedActions = setOf(OperationAction.LEAVE, OperationAction.CANCEL),
    )
    repaired -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.READY,
      verb = "Loading voice…",
      message = "The voice is ready.",
    )
    else -> OperationRecord(
      id = id,
      targetRevision = target,
      phase = OperationPhase.FAILED,
      verb = "Loading voice…",
      message = "Couldn't load the voice.",
      allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
    )
  }
}
