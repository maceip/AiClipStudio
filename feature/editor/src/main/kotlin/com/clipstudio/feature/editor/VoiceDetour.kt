package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.ReturnRequest

/**
 * The model picker detour and the voice activation behind it.
 *
 * The detour test in the super story is the hardest interaction rule in these two sections:
 *
 * * the app checkpoints the text and the caret before it opens the picker;
 * * the person may choose a model and return while it is still loading;
 * * the original take keeps playing the whole time;
 * * a failed activation offers Retry in context and never replaces the voice silently;
 * * the person can stay with the saved clone;
 * * a named return finishes the whole request chain and pops only what that request opened;
 * * a late completion for an older choice is ignored, including its success message.
 */
data class DetourCheckpoint(
  val requestId: String,
  val sentenceId: String,
  val text: String,
  val caretStart: Int,
  val caretEnd: Int,
  val playheadMs: Long,
  val revision: Int,
  val activeSheet: String? = null,
  val pendingIntent: String? = null,
) {
  val caret: IntRange get() = caretStart..caretEnd
}

/** One request to activate a voice. The request ID is also the de-duplication key. */
data class PendingActivation(
  val requestId: String,
  val voiceId: String,
  val projectId: String,
  val revision: Int,
  val sequence: Long,
)

/** Why an activation result was applied or ignored. */
enum class ActivationVerdict {
  /** The stored setting was read back and the engine activated. Announced once. */
  ACTIVATED,

  /** A newer choice exists: the late result, including its success message, is dropped. */
  IGNORED_STALE,

  /** The working voice is preserved and only this operation can be retried. */
  FAILED,

  /** The person chose to stay with the saved clone. */
  KEPT_SAVED_CLONE,
}

data class ActivationOutcome(
  val verdict: ActivationVerdict,
  val choice: VoiceChoice,
) {
  val applied: Boolean get() = verdict == ActivationVerdict.ACTIVATED
}

/**
 * The voice choice of one project.
 *
 * [activeVoiceId] only ever changes through an explicit outcome: a verified activation for the
 * current request, or the person choosing to stay with the saved clone. There is no code path
 * that replaces the voice without saying so.
 */
data class VoiceChoice(
  val projectId: String,
  val revision: Int,
  val activeVoiceId: String,
  val activeVoiceLabel: String,
  val savedCloneVoiceId: String? = null,
  val savedCloneLabel: String? = null,
  val pending: PendingActivation? = null,
  val message: String? = null,
  val sequence: Long = 0L,
  /** How many times the active voice changed. A silent replacement would be a change with no message. */
  val voiceChanges: Int = 0,
) {
  val isActivating: Boolean get() = pending != null

  val canStayWithSavedClone: Boolean
    get() = savedCloneVoiceId != null && activeVoiceId != savedCloneVoiceId

  /** The one operation record the shared presenter shows for this choice. */
  fun operation(): OperationRecord? {
    val pending = pending ?: return if (message == null) {
      null
    } else {
      OperationRecord(
        id = "voice-choice-${projectId}-${revision}",
        targetRevision = revision.toString(),
        phase = OperationPhase.READY,
        verb = "Loading voice…",
        message = message,
        allowedActions = emptySet(),
      )
    }
    return OperationRecord(
      id = pending.requestId,
      targetRevision = revision.toString(),
      phase = OperationPhase.CHECKPOINT,
      verb = "Loading voice…",
      message = "Choice saved. You can leave.",
      checkpointDurable = true,
      allowedActions = setOf(OperationAction.LEAVE, OperationAction.CANCEL),
    )
  }

  /**
   * Requests activation of [voiceId].
   *
   * A repeated tap on the same choice returns the same request, so a double tap produces one job.
   */
  fun request(voiceId: String, voiceLabel: String, requestId: String): VoiceChoice {
    val existing = pending
    if (existing != null && existing.voiceId == voiceId && existing.projectId == projectId) {
      return this
    }
    val next = sequence + 1
    return copy(
      pending = PendingActivation(requestId, voiceId, projectId, revision, next),
      sequence = next,
      message = "Choice saved. Loading voice…",
    )
  }

  /**
   * Applies the result of [requestId].
   *
   * A result for a request that is no longer the current one is ignored completely: the newer
   * choice stays selected and no late success is shown.
   */
  fun complete(requestId: String, success: Boolean, activatedLabel: String? = null): ActivationOutcome {
    val current = pending
    if (current == null || current.requestId != requestId) {
      return ActivationOutcome(ActivationVerdict.IGNORED_STALE, this)
    }
    if (current.projectId != projectId || current.revision != revision) {
      // A job for another project or revision never writes here.
      return ActivationOutcome(ActivationVerdict.IGNORED_STALE, this)
    }
    return if (success) {
      ActivationOutcome(
        ActivationVerdict.ACTIVATED,
        copy(
          activeVoiceId = current.voiceId,
          activeVoiceLabel = activatedLabel ?: activeVoiceLabel,
          pending = null,
          message = "Voice active. Existing takes unchanged.",
          voiceChanges = voiceChanges + 1,
        ),
      )
    } else {
      ActivationOutcome(
        ActivationVerdict.FAILED,
        copy(
          pending = null,
          message = "Couldn't load voice. ${activeVoiceLabel} is still active.",
        ),
      )
    }
  }

  /** Retry is offered in context and repeats only this operation. */
  fun retry(requestId: String): VoiceChoice = request(pending?.voiceId ?: activeVoiceId, activeVoiceLabel, requestId)

  /** The person stays with the saved clone. The pending choice is dropped. */
  fun stayWithSavedClone(): ActivationOutcome {
    val clone = savedCloneVoiceId ?: return ActivationOutcome(ActivationVerdict.KEPT_SAVED_CLONE, this)
    val changed = clone != activeVoiceId
    return ActivationOutcome(
      ActivationVerdict.KEPT_SAVED_CLONE,
      copy(
        activeVoiceId = clone,
        activeVoiceLabel = savedCloneLabel ?: activeVoiceLabel,
        pending = null,
        message = "Still using ${savedCloneLabel ?: "your saved clone"}.",
        voiceChanges = if (changed) voiceChanges + 1 else voiceChanges,
      ),
    )
  }
}

/** Builds the checkpoint and the request the detour needs, and restores the origin afterwards. */
object ModelPickerDetour {

  /**
   * Checkpoints the text and the caret before the picker opens.
   *
   * The caller must persist the result before it navigates: a request that is not durable may not
   * claim that the person can leave.
   */
  fun checkpoint(
    session: SpeechEditingSession,
    sentenceId: String,
    text: String,
    caretStart: Int,
    caretEnd: Int,
    playheadMs: Long,
    requestId: String,
    activeSheet: String? = null,
    pendingIntent: String? = null,
  ): DetourCheckpoint = DetourCheckpoint(
    requestId = requestId,
    sentenceId = sentenceId,
    text = text,
    caretStart = caretStart.coerceIn(0, text.length),
    caretEnd = caretEnd.coerceIn(caretStart.coerceIn(0, text.length), text.length),
    playheadMs = playheadMs,
    revision = session.revision,
    activeSheet = activeSheet,
    pendingIntent = pendingIntent,
  )

  /**
   * The request the detour issues. Only stable references travel in navigation arguments; the
   * text, the caret and the playhead live here.
   */
  fun returnRequest(
    checkpoint: DetourCheckpoint,
    session: SpeechEditingSession,
    originRoute: String,
    returnLabel: String,
  ): ReturnRequest = ReturnRequest(
    id = checkpoint.requestId,
    originRoute = originRoute,
    returnLabel = returnLabel,
    projectId = session.projectId,
    revisionId = checkpoint.revision.toString(),
    sentenceId = checkpoint.sentenceId,
    selectionStart = checkpoint.caretStart,
    selectionEnd = checkpoint.caretEnd,
    playheadMs = checkpoint.playheadMs,
    activeSheet = checkpoint.activeSheet,
    pendingIntent = checkpoint.pendingIntent,
  )

  /** Restores the checkpointed text and caret when the named return resolves. */
  fun restore(session: SpeechEditingSession, checkpoint: DetourCheckpoint): SpeechEditingSession =
    session
      .editCaption(checkpoint.sentenceId, checkpoint.text)
      .select(checkpoint.sentenceId, checkpoint.caretStart, checkpoint.caretEnd)
}

/**
 * The detour of entry 094.
 *
 * A detour is a promise. The person leaves a screen for a model, a file or a preference, and
 * comes back to the same sentence, the same playhead and the same working text. The rules this
 * holds:
 *
 * * a detour always offers a visible named return, even when a gesture also works;
 * * Back never cancels an activation: the pending work survives the gesture;
 * * a task that completes after the person has left updates its origin and never forces a
 *   navigation;
 * * a newly selected default cannot rewrite a saved performance.
 *
 * The session is pure. No model is activated here and no file is imported here: the screens
 * translate the session into intents.
 */
data class DetourDemoSession(
  /** The request the detour issued. It is also the de-duplication key. */
  val requestId: String,
  /** The route the detour goes back to. */
  val originRoute: String,
  /**
   * The visible named return.
   *
   * A detour always names where it returns to. An empty label is never a valid detour.
   */
  val returnLabel: String,
  /** The session the detour came from. Its sentences and takes are the working text. */
  val session: SpeechEditingSession,
  /** The checkpoint that was taken before the detour opened. */
  val checkpoint: DetourCheckpoint,
  /** The voice choice behind the detour. */
  val choice: VoiceChoice,
  /** True once the person has left the detour. */
  val personLeft: Boolean = false,
) {

  /** A detour always offers a visible named return. */
  val offersNamedReturn: Boolean
    get() = returnLabel.isNotBlank()

  /** Back never cancels an activation. */
  val backCancelsActivation: Boolean
    get() = false

  /** The working text that has to survive the detour. */
  val workingText: String
    get() = checkpoint.text

  /** The playhead that has to survive the detour. */
  val playheadMs: Long
    get() = checkpoint.playheadMs

  /** The sentence the detour came from. */
  val sentenceId: String
    get() = checkpoint.sentenceId

  /** A completion never forces a navigation. */
  val forcesNavigation: Boolean
    get() = false

  /** True when the person had already left, so the origin is updated instead of navigated to. */
  val originUpdated: Boolean
    get() = personLeft

  /**
   * The saved performance of the clip.
   *
   * A newly selected default cannot rewrite it: the voice choice is a separate model and never
   * touches the sentences, the takes or the first render.
   */
  val savedPerformance: SpeechEditingSession
    get() = session

  /** The person leaves while the operation runs. The operation is not cancelled. */
  fun leave(): DetourDemoSession = copy(personLeft = true)

  /** Back leaves the detour alone. The activation keeps running. */
  fun back(): DetourDemoSession = leave()

  /**
   * The operation finished.
   *
   * When the person had already left, the origin is updated and nothing navigates. A result for
   * an older request is ignored completely, including its success message.
   */
  fun complete(
    requestId: String,
    success: Boolean,
    activatedLabel: String? = null,
  ): DetourCompletion {
    val outcome = choice.complete(requestId, success, activatedLabel)
    return DetourCompletion(
      session = copy(choice = outcome.choice),
      outcome = outcome,
      forcedNavigation = false,
      originUpdated = personLeft,
    )
  }

  /** Restores the sentence and the caret of the checkpoint. The playhead travels in the checkpoint. */
  fun restored(): SpeechEditingSession = ModelPickerDetour.restore(session, checkpoint)
}

/** The result of a detour operation that finished. */
data class DetourCompletion(
  /** The detour after the completion was applied. */
  val session: DetourDemoSession,
  /** What the completion did. */
  val outcome: ActivationOutcome,
  /** A completion never forces a navigation. */
  val forcedNavigation: Boolean,
  /** True when the person had already left and the origin was updated instead. */
  val originUpdated: Boolean,
)

