package com.clipstudio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Encodes Ryan's freshly captured voice recording ("New Recording 4.m4a", converted to
 * ref_new_recording_44k.wav and staged into enrollments/voice/creator_default/) into a real
 * Ming-3.0 voice clone (ming_voice.bin) on physical hardware, via the production enrollment path.
 */
@RunWith(AndroidJUnit4::class)
class RyanFreshVoiceEnrollmentLiveTest {

  @Test
  fun enrollRyanFreshRecordingIntoMingVoiceClone() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val voiceDir = File(context.filesDir, "enrollments/voice/creator_default")
    val stagedWav = File(voiceDir, "ref_new_recording_44k.wav")
    assertTrue("Missing staged fresh recording at ${stagedWav.absolutePath}", stagedWav.isFile && stagedWav.length() > 44L)

    val app = context.applicationContext as ClipStudioApplication
    val transcript = "Hi, I am recording my studio voice sample for AiClipStudio. Clear pacing and steady breath capture my natural tone cleanly."
    val result = app.audioGenEngine.enrollVoiceReference(
      referenceWavPath = stagedWav.absolutePath,
      referenceTranscript = transcript,
      profileId = "creator_default",
    )
    assertTrue("Enrollment encode failed: ${result.exceptionOrNull()?.message}", result.isSuccess)
    val outBin = result.getOrThrow()
    assertTrue("ming_voice.bin missing after encode", outBin.isFile && outBin.length() > 1_000L)
    assertTrue("ming_voice.txt missing after encode", File(voiceDir, "ming_voice.txt").isFile)
  }
}
