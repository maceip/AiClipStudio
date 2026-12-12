package com.clipstudio.feature.settings

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.SpeechEnginePreference

/**
 * Entry 084 of the view directory: verify the model choice.
 *
 * The rules this file owns:
 *
 * * only a model that is on the device can be chosen;
 * * the required assets download on launch, and a failed download offers a quiet retry;
 * * the selection is stored, and the runtime has to acknowledge it before it counts as active;
 * * the last working model stays active until the new one is acknowledged;
 * * a failed activation never swaps the speaker silently: the voice of the active model is the
 *   one that keeps speaking;
 * * the choice written here is the same shared choice Settings reads.
 */

/** How the automatic download of a required asset went. */
enum class AutoDownloadState {
  /** The download has not started. */
  NOT_STARTED,

  /** The download is running. */
  RUNNING,

  /** The asset is on the device. */
  DONE,

  /** The download failed. Only then is a retry offered. */
  FAILED,
}

/** The phases of the activation of a stored selection. */
enum class ActivationPhase {
  /** Nothing was chosen yet. */
  IDLE,

  /** The runtime is loading the chosen model. */
  ACTIVATING,

  /** The runtime acknowledged the model. */
  ACTIVE,

  /** The runtime refused the model. The last working one keeps working. */
  FAILED,
}

/**
 * One model the person may choose.
 *
 * @param usable true when the model is on the device and can be chosen.
 * @param required true when the asset belongs to this phone and downloads on launch.
 */
data class VoiceModelOption(
  val id: String,
  val displayName: String,
  val voiceSource: VoiceSource,
  val usable: Boolean,
  val required: Boolean = false,
  val autoDownload: AutoDownloadState = AutoDownloadState.NOT_STARTED,
  val failureReason: String? = null,
) {
  /** The plain description of the voice this model speaks with. */
  val voiceDescription: String
    get() = when (voiceSource) {
      VoiceSource.SAVED_VOICE -> "Current voice"
      VoiceSource.BUILT_IN -> "Built-in voice"
    }

  /** A retry is only offered for a failed automatic download. */
  val showsRetry: Boolean
    get() = autoDownload == AutoDownloadState.FAILED
}

/**
 * The AI Models state machine.
 *
 * The stored selection and the active model are two different things on purpose: a selection is
 * stored as soon as it is made, but it only becomes the model that speaks when the runtime has
 * acknowledged it.
 */
data class ModelChoiceSession(
  val options: List<VoiceModelOption> = emptyList(),
  /** The shared choice. Settings reads the same record. */
  val savedChoice: SpeechChoice = SpeechChoice.of(SpeechEnginePreference.MING_3_0),
  /** The selection that was stored. It is not active until the runtime acknowledges it. */
  val storedOptionId: String? = null,
  /** The model that is really running. The last working one stays until a new one is acknowledged. */
  val activeOptionId: String? = null,
  val activation: ActivationPhase = ActivationPhase.IDLE,
  /** True once the runtime confirmed the stored selection. */
  val runtimeAcknowledged: Boolean = false,
  /** True when the saved voice is missing for the selected engine. */
  val voiceMissing: Boolean = false,
  val operation: OperationRecord? = null,
  val message: String? = null,
) {
  /** Only the models that are on the device can be chosen. */
  val usableOptions: List<VoiceModelOption> get() = options.filter { it.usable }

  /** The models that are not on the device yet. They are optional extras. */
  val optionalOptions: List<VoiceModelOption>
    get() = options.filter { !it.usable && it.autoDownload != AutoDownloadState.FAILED }

  /** The stored selection, when it is still known. */
  val storedOption: VoiceModelOption? get() = options.firstOrNull { it.id == storedOptionId }

  /** The model that is really running. */
  val activeOption: VoiceModelOption? get() = options.firstOrNull { it.id == activeOptionId }

  /** True when a failed automatic download may be retried. */
  val showsRetry: Boolean get() = options.any { it.showsRetry }

  /** True when the stored selection is waiting for the runtime. */
  val activationPending: Boolean get() = activation == ActivationPhase.ACTIVATING

  /**
   * Chooses a model.
   *
   * Only a model that is on the device can be chosen. The selection is stored right away and the
   * runtime is asked to load it; the model that is running stays the one that works until the
   * runtime says otherwise.
   */
  fun select(optionId: String): ModelChoiceSession {
    val option = options.firstOrNull { it.id == optionId }
      ?: return copy(message = "That model is not on the device.")
    if (!option.usable) {
      return copy(message = option.displayName + " is not on the device yet.")
    }
    if (option.voiceSource == VoiceSource.SAVED_VOICE && voiceMissing) {
      return copy(message = "Your saved voice is missing. Record it before choosing " + option.displayName + ".")
    }
    return copy(
      storedOptionId = option.id,
      activation = ActivationPhase.ACTIVATING,
      runtimeAcknowledged = false,
      operation = OperationRecord(
        id = "model-choice-activate",
        targetRevision = option.id,
        phase = OperationPhase.PENDING,
        verb = "Loading " + option.displayName + "…",
        allowedActions = emptySet(),
        recoveryDestination = "Settings",
      ),
      message = null,
    )
  }

  /**
   * The runtime acknowledged the model.
   *
   * Only now does the new model become the one that speaks.
   */
  fun activationSucceeded(optionId: String): ModelChoiceSession {
    val option = options.firstOrNull { it.id == optionId }
      ?: return copy(message = "That result belongs to another model and was ignored.")
    if (storedOptionId != optionId) {
      return copy(message = "That result belongs to another model and was ignored.")
    }
    val engine = SpeechChoice.ofBundle(option.id)?.engine
    return copy(
      activeOptionId = option.id,
      activation = ActivationPhase.ACTIVE,
      runtimeAcknowledged = true,
      savedChoice = engine?.let { SpeechChoice.of(it) } ?: savedChoice,
      operation = OperationRecord(
        id = "model-choice-activate",
        targetRevision = option.id,
        phase = OperationPhase.READY,
        verb = "Loading " + option.displayName + "…",
        message = option.displayName + " is active.",
        allowedActions = setOf(OperationAction.DISMISS),
        recoveryDestination = "Settings",
      ),
      message = option.displayName + " is active.",
    )
  }

  /**
   * The runtime refused the model.
   *
   * The last working model keeps working and keeps speaking: the speaker is never swapped
   * silently. The failure offers a retry of the same selection.
   */
  fun activationFailed(optionId: String, reason: String): ModelChoiceSession {
    val option = options.firstOrNull { it.id == optionId }
    val name = option?.displayName ?: "The model"
    return copy(
      activation = ActivationPhase.FAILED,
      runtimeAcknowledged = false,
      operation = OperationRecord(
        id = "model-choice-activate",
        targetRevision = optionId,
        phase = OperationPhase.FAILED,
        verb = "Loading " + name + "…",
        message = reason,
        allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
        recoveryDestination = "Settings",
      ),
      message = reason,
    )
  }

  /** The stored selection is loaded again. The last working model stays until it works. */
  fun retryActivation(): ModelChoiceSession {
    val stored = storedOption ?: return copy(message = "There is no stored choice to retry.")
    return copy(
      activation = ActivationPhase.ACTIVATING,
      runtimeAcknowledged = false,
      operation = OperationRecord(
        id = "model-choice-activate",
        targetRevision = stored.id,
        phase = OperationPhase.PENDING,
        verb = "Loading " + stored.displayName + "…",
        allowedActions = emptySet(),
        recoveryDestination = "Settings",
      ),
      message = null,
    )
  }

  /**
   * The automatic download of a required asset failed.
   *
   * The failure is recorded on the option, so only that option offers a retry.
   */
  fun autoDownloadFailed(optionId: String, reason: String): ModelChoiceSession = copy(
    options = options.map { option ->
      if (option.id == optionId) {
        option.copy(autoDownload = AutoDownloadState.FAILED, failureReason = reason, usable = false)
      } else {
        option
      }
    },
    message = reason,
  )

  /** The automatic download of a required asset finished. */
  fun autoDownloadFinished(optionId: String, usable: Boolean): ModelChoiceSession = copy(
    options = options.map { option ->
      if (option.id == optionId) {
        option.copy(autoDownload = AutoDownloadState.DONE, failureReason = null, usable = usable)
      } else {
        option
      }
    },
  )

  /** The retry of a failed automatic download starts. */
  fun retryAutoDownload(optionId: String): ModelChoiceSession = copy(
    options = options.map { option ->
      if (option.id == optionId) {
        option.copy(autoDownload = AutoDownloadState.RUNNING, failureReason = null)
      } else {
        option
      }
    },
    message = null,
  )

  /** The operation is dismissed. The values stay. */
  fun dismissOperation(): ModelChoiceSession = copy(operation = null, message = null)
}
