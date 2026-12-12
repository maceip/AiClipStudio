package com.clipstudio.feature.settings

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.SpeechEnginePreference

/**
 * Entry 083 of the view directory: hear the selected engine.
 *
 * The rules this file owns:
 *
 * * the sample is played before the choice is committed;
 * * the screen says whether the engine speaks with the saved voice;
 * * a different speaker is never substituted silently: the voice that was heard is recorded;
 * * Settings and AI Models share one saved choice, so the committed value is the one both
 *   surfaces read;
 * * the detour to the model list always names its return.
 */

/** The phases of the audition. */
enum class TestVoicePhase {
  /** Nothing was played yet. */
  IDLE,

  /** The sample is playing. */
  PLAYING,

  /** The sample finished and the person heard it. */
  PLAYED,

  /** The choice was committed and both surfaces now share it. */
  COMMITTED,

  /** The playback failed. */
  FAILED,
}

/**
 * The audition state machine.
 *
 * The synthesis itself is a platform boundary: this file only records what the platform reports.
 */
data class TestVoiceSession(
  val choice: SpeechChoice = SpeechChoice.of(SpeechEnginePreference.MING_3_0),
  val sampleText: String = "This train runs on sunshine.",
  /** True when the person saved a voice that the engine can speak with. */
  val savedVoiceAvailable: Boolean = false,
  val phase: TestVoicePhase = TestVoicePhase.IDLE,
  /** The voice that was actually heard. It is never assumed. */
  val heardVoiceSource: VoiceSource? = null,
  /** The choice both surfaces share once it is committed. */
  val committed: SpeechChoice? = null,
  val operation: OperationRecord? = null,
  val message: String? = null,
) {
  /** True when the selected engine speaks with the voice the person saved. */
  val speaksWithSavedVoice: Boolean
    get() = savedVoiceAvailable && choice.engine == SpeechEnginePreference.MING_3_0

  /** The voice this engine speaks with. */
  val voiceSource: VoiceSource
    get() = if (speaksWithSavedVoice) VoiceSource.SAVED_VOICE else VoiceSource.BUILT_IN

  /**
   * The plain sentence that tells the person which voice they are about to hear.
   *
   * When the engine cannot speak with the saved voice, the sentence says so. The speaker is
   * never swapped without saying it.
   */
  val voiceNotice: String
    get() = if (speaksWithSavedVoice) {
      "This engine speaks with your saved voice."
    } else if (savedVoiceAvailable) {
      "This engine uses its built-in voice. Your saved voice is not used here."
    } else {
      "This engine uses its built-in voice. You have no saved voice yet."
    }

  /** The choice may only be committed after the sample was heard. */
  val canCommit: Boolean get() = phase == TestVoicePhase.PLAYED

  /** The reason the commit is not offered yet. There is never an unexplained disabled button. */
  val commitUnavailableReason: String?
    get() = when (phase) {
      TestVoicePhase.PLAYED -> null
      TestVoicePhase.PLAYING -> "The sample is still playing."
      TestVoicePhase.COMMITTED -> "This engine is already the saved choice."
      else -> "Play the sample before you choose this engine."
    }

  /**
   * Starts the sample.
   *
   * A second tap while the sample is playing changes nothing.
   */
  fun playSample(): TestVoiceSession {
    if (phase == TestVoicePhase.PLAYING) return this
    return copy(
      phase = TestVoicePhase.PLAYING,
      heardVoiceSource = null,
      operation = OperationRecord(
        id = "test-voice-play",
        targetRevision = choice.engine.name,
        phase = OperationPhase.PENDING,
        verb = "Playing the sample…",
        // The person may stop waiting. The screen never claims the sample played on its own.
        allowedActions = setOf(OperationAction.DISMISS),
        recoveryDestination = "Settings",
      ),
      message = null,
    )
  }

  /**
   * The platform reports that the sample finished.
   *
   * A result for another engine is stale and is ignored: the person must hear the engine they
   * are about to choose.
   */
  fun sampleFinished(engine: SpeechEnginePreference): TestVoiceSession {
    if (engine != choice.engine) {
      return copy(message = "That sample belongs to another engine and was ignored.")
    }
    if (phase != TestVoicePhase.PLAYING) return this
    return copy(
      phase = TestVoicePhase.PLAYED,
      heardVoiceSource = voiceSource,
      operation = OperationRecord(
        id = "test-voice-play",
        targetRevision = choice.engine.name,
        phase = OperationPhase.READY,
        verb = "Playing the sample…",
        message = "You heard the " + voiceSourceLabel(voiceSource) + ".",
        allowedActions = setOf(OperationAction.DISMISS),
        recoveryDestination = "Settings",
      ),
      message = null,
    )
  }

  /** The playback failed. The choice is not committed. */
  fun sampleFailed(reason: String): TestVoiceSession = copy(
    phase = TestVoicePhase.FAILED,
    operation = OperationRecord(
      id = "test-voice-play",
      targetRevision = choice.engine.name,
      phase = OperationPhase.FAILED,
      verb = "Playing the sample…",
      message = reason,
      allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
      recoveryDestination = "Settings",
    ),
    message = reason,
  )

  /**
   * Commits the engine.
   *
   * The sample has to be heard first. The committed value is the shared choice: Settings and AI
   * Models read the same record.
   */
  fun commit(): TestVoiceSession {
    if (phase == TestVoicePhase.COMMITTED) return this
    if (!canCommit) {
      return copy(message = commitUnavailableReason ?: "Play the sample before you choose this engine.")
    }
    return copy(
      phase = TestVoicePhase.COMMITTED,
      committed = choice,
      operation = OperationRecord(
        id = "test-voice-commit",
        targetRevision = choice.engine.name,
        phase = OperationPhase.READY,
        verb = "Saving the choice…",
        message = choice.engine.label + " is now the saved engine.",
        allowedActions = setOf(OperationAction.DISMISS),
        recoveryDestination = "Settings",
      ),
      message = choice.engine.label + " is now the saved engine.",
    )
  }

  /** The engine changes while the screen is open. The sample has to be played again. */
  fun selectEngine(engine: SpeechEnginePreference): TestVoiceSession = copy(
    choice = SpeechChoice.of(engine),
    phase = TestVoicePhase.IDLE,
    heardVoiceSource = null,
    committed = null,
    operation = null,
    message = null,
  )

  /** The operation is dismissed. The values stay, and a waiting playback stops waiting. */
  fun dismissOperation(): TestVoiceSession = copy(
    phase = if (phase == TestVoicePhase.PLAYING) TestVoicePhase.IDLE else phase,
    operation = null,
    message = null,
  )

  companion object {
    /** The plain names of the two voices. They are descriptions, not labels. */
    fun voiceSourceLabel(source: VoiceSource): String = when (source) {
      VoiceSource.SAVED_VOICE -> "saved voice"
      VoiceSource.BUILT_IN -> "built-in voice"
    }
  }
}
