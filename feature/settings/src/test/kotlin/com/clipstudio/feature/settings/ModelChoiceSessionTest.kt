package com.clipstudio.feature.settings

import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.SpeechEnginePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of entry 084: verify the model choice.
 */
class ModelChoiceSessionTest {

  private val ming = VoiceModelOption(
    id = "audio-tts-ming",
    displayName = "Ming 3.0",
    voiceSource = VoiceSource.SAVED_VOICE,
    usable = true,
    required = true,
    autoDownload = AutoDownloadState.DONE,
  )
  private val qwen = VoiceModelOption(
    id = "audio-tts-qwen3-0.6b",
    displayName = "Qwen3 TTS",
    voiceSource = VoiceSource.BUILT_IN,
    usable = true,
    required = true,
    autoDownload = AutoDownloadState.DONE,
  )
  private val missing = VoiceModelOption(
    id = "audio-tts-qwen3-1.7b-litert",
    displayName = "Qwen3 TTS 1.7B",
    voiceSource = VoiceSource.BUILT_IN,
    usable = false,
    required = true,
    autoDownload = AutoDownloadState.NOT_STARTED,
  )

  private fun session() = ModelChoiceSession(
    options = listOf(ming, qwen, missing),
    savedChoice = SpeechChoice.of(SpeechEnginePreference.MING_3_0),
    activeOptionId = ming.id,
  )

  @Test
  fun onlyAModelThatIsOnTheDeviceCanBeChosen() {
    val refused = session().select(missing.id)

    assertNull(refused.storedOptionId)
    assertEquals(ActivationPhase.IDLE, refused.activation)
    assertTrue(refused.message?.contains("not on the device") == true)
  }

  @Test
  fun theSelectionIsStoredAndTheRuntimeAcknowledgesIt() {
    val chosen = session().select(qwen.id)

    assertEquals(qwen.id, chosen.storedOptionId)
    assertEquals(ActivationPhase.ACTIVATING, chosen.activation)
    assertFalse(chosen.runtimeAcknowledged)

    val acknowledged = chosen.activationSucceeded(qwen.id)
    assertEquals(ActivationPhase.ACTIVE, acknowledged.activation)
    assertTrue(acknowledged.runtimeAcknowledged)
    assertEquals(qwen.id, acknowledged.activeOptionId)
    assertEquals(OperationPhase.READY, acknowledged.operation?.phase)
  }

  @Test
  fun theLastWorkingModelStaysUntilTheActivationSucceeds() {
    val chosen = session().select(qwen.id)

    assertEquals(ming.id, chosen.activeOptionId)
    assertFalse(chosen.runtimeAcknowledged)
  }

  @Test
  fun aFailedActivationKeepsTheLastWorkingModelAndOffersARetryInContext() {
    val chosen = session().select(qwen.id)
    val failed = chosen.activationFailed(qwen.id, "The model could not be loaded.")

    assertEquals(ming.id, failed.activeOptionId)
    assertEquals(ActivationPhase.FAILED, failed.activation)
    assertEquals(OperationPhase.FAILED, failed.operation?.phase)
    assertTrue(failed.operation?.allows(com.clipstudio.core.model.OperationAction.RETRY) == true)
    // The stored selection stays, but the runtime never acknowledged it.
    assertEquals(qwen.id, failed.storedOptionId)
    assertFalse(failed.runtimeAcknowledged)
  }

  @Test
  fun theRetryLoadsTheStoredSelectionAgain() {
    val failed = session().select(qwen.id).activationFailed(qwen.id, "It failed.")
    val retried = failed.retryActivation()

    assertEquals(qwen.id, retried.storedOptionId)
    assertEquals(ActivationPhase.ACTIVATING, retried.activation)
    assertEquals(ming.id, retried.activeOptionId)
  }

  @Test
  fun aResultForAnotherModelIsIgnored() {
    val chosen = session().select(qwen.id)
    val stale = chosen.activationSucceeded(ming.id)

    assertEquals(ActivationPhase.ACTIVATING, stale.activation)
    assertTrue(stale.message?.contains("ignored") == true)
  }

  @Test
  fun aQuietRetryIsOnlyOfferedAfterAFailedAutomaticDownload() {
    val quiet = session()
    assertFalse(quiet.showsRetry)

    val failed = quiet.autoDownloadFailed(missing.id, "The download did not finish.")
    assertTrue(failed.showsRetry)
    assertTrue(failed.options.first { it.id == missing.id }.showsRetry)
    assertEquals("The download did not finish.", failed.options.first { it.id == missing.id }.failureReason)

    val retried = failed.retryAutoDownload(missing.id)
    assertEquals(AutoDownloadState.RUNNING, retried.options.first { it.id == missing.id }.autoDownload)
  }

  @Test
  fun theSavedVoiceIsNeededBeforeAModelThatSpeaksWithItCanBeChosen() {
    val withoutVoice = session().copy(voiceMissing = true)

    val refused = withoutVoice.select(ming.id)

    assertNull(refused.storedOptionId)
    assertTrue(refused.message?.contains("saved voice is missing") == true)
  }

  @Test
  fun theChoiceIsTheSharedOneOfSettingsAndAiModels() {
    val acknowledged = session().select(qwen.id).activationSucceeded(qwen.id)

    assertEquals(
      SpeechChoice.of(SpeechEnginePreference.QWEN3_TTS),
      acknowledged.savedChoice,
    )
    assertEquals(
      acknowledged.savedChoice,
      SpeechChoice.ofBundle(qwen.id),
    )
  }
}
