package com.clipstudio.feature.settings

import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.SpeechEnginePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of entry 083: hear the selected engine.
 */
class TestVoiceSessionTest {

  private fun session(
    engine: SpeechEnginePreference = SpeechEnginePreference.MING_3_0,
    savedVoiceAvailable: Boolean = true,
  ) = TestVoiceSession(
    choice = SpeechChoice.of(engine),
    savedVoiceAvailable = savedVoiceAvailable,
  )

  @Test
  fun qwenUsesTheSupportedBundleAndRoundTripsThroughTheModelPicker() {
    val choice = SpeechChoice.of(com.clipstudio.core.model.SpeechEnginePreference.QWEN3_TTS)
    org.junit.Assert.assertEquals("qwen3-tts-1.7b-litert", choice.bundleId)
    org.junit.Assert.assertEquals(choice, SpeechChoice.ofBundle(choice.bundleId))
  }

  @Test
  fun theChoiceIsOnlyCommittedAfterTheSampleWasHeard() {
    val idle = session()
    assertFalse(idle.canCommit)
    assertTrue(idle.commitUnavailableReason != null)

    val refused = idle.commit()
    assertEquals(TestVoicePhase.IDLE, refused.phase)
    assertNull(refused.committed)
    assertTrue(refused.message?.contains("Play the sample") == true)
  }

  @Test
  fun theSampleIsPlayedAndTheCommitIsThenOffered() {
    val playing = session().playSample()
    assertEquals(TestVoicePhase.PLAYING, playing.phase)
    assertEquals(OperationPhase.PENDING, playing.operation?.phase)

    val heard = playing.sampleFinished(SpeechEnginePreference.MING_3_0)
    assertEquals(TestVoicePhase.PLAYED, heard.phase)
    assertTrue(heard.canCommit)

    val committed = heard.commit()
    assertEquals(TestVoicePhase.COMMITTED, committed.phase)
    assertEquals(SpeechChoice.of(SpeechEnginePreference.MING_3_0), committed.committed)
  }

  @Test
  fun aSecondTapWhileTheSamplePlaysChangesNothing() {
    val playing = session().playSample()
    val again = playing.playSample()

    assertEquals(playing.phase, again.phase)
    assertEquals(playing.operation?.id, again.operation?.id)
  }

  @Test
  fun aResultForAnotherEngineIsIgnored() {
    val playing = session(SpeechEnginePreference.MING_3_0).playSample()

    val stale = playing.sampleFinished(SpeechEnginePreference.QWEN3_TTS)

    assertEquals(TestVoicePhase.PLAYING, stale.phase)
    assertTrue(stale.message?.contains("ignored") == true)
  }

  @Test
  fun theEngineThatSpeaksWithTheSavedVoiceSaysSo() {
    val withVoice = session(SpeechEnginePreference.MING_3_0, savedVoiceAvailable = true)
    assertTrue(withVoice.speaksWithSavedVoice)
    assertEquals(VoiceSource.SAVED_VOICE, withVoice.voiceSource)
    assertTrue(withVoice.voiceNotice.contains("saved voice"))
  }

  @Test
  fun anotherEngineNeverSubstitutesTheSpeakerSilently() {
    val withoutSavedVoice = session(SpeechEnginePreference.SYSTEM_TTS, savedVoiceAvailable = true)

    assertFalse(withoutSavedVoice.speaksWithSavedVoice)
    assertEquals(VoiceSource.BUILT_IN, withoutSavedVoice.voiceSource)
    assertTrue(withoutSavedVoice.voiceNotice.contains("not used here"))

    val heard = withoutSavedVoice.playSample()
      .sampleFinished(SpeechEnginePreference.SYSTEM_TTS)
    assertEquals(VoiceSource.BUILT_IN, heard.heardVoiceSource)
  }

  @Test
  fun theCommittedChoiceIsTheOneSettingsAndAiModelsShare() {
    val committed = session(SpeechEnginePreference.QWEN3_TTS)
      .playSample()
      .sampleFinished(SpeechEnginePreference.QWEN3_TTS)
      .commit()

    // One value, one record: the choice of the audition is the shared choice.
    assertEquals(SpeechChoice.of(SpeechEnginePreference.QWEN3_TTS), committed.committed)
    assertEquals(SpeechChoice.ofBundle(SpeechChoice.of(SpeechEnginePreference.QWEN3_TTS).bundleId), committed.committed)
  }

  @Test
  fun aFailedPlaybackKeepsTheChoiceUncommitted() {
    val failed = session().playSample().sampleFailed("The engine could not speak.")

    assertEquals(TestVoicePhase.FAILED, failed.phase)
    assertEquals(OperationPhase.FAILED, failed.operation?.phase)
    assertNull(failed.committed)
    assertFalse(failed.canCommit)
  }

  @Test
  fun changingTheEngineWhileTheScreenIsOpenAsksForTheSampleAgain() {
    val played = session().playSample().sampleFinished(SpeechEnginePreference.MING_3_0)
    val changed = played.selectEngine(SpeechEnginePreference.QWEN3_TTS)

    assertEquals(TestVoicePhase.IDLE, changed.phase)
    assertNull(changed.heardVoiceSource)
    assertFalse(changed.canCommit)
  }
}
