package com.clipstudio.core.ml

import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.sin

class AcquisitionTest {
  @get:Rule val folder = TemporaryFolder()

  @Test fun previousIdentitySurvivesIncompletePublishAndOptionalEmbeddingCannotLeak() {
    val dir = folder.newFolder()
    val file = File(dir, "voice")
    file.writeText("previous")
    val optional = File(dir, "xvector")
    optional.writeText("old")
    EnrollmentFiles(dir, setOf("voice", "xvector")).use {
      assertTrue(runCatching { it.publish(setOf("voice")) }.isFailure)
      assertEquals("previous", file.readText())
      File(it.stage, "voice").writeText("next")
      it.publish(setOf("voice"))
    }
    assertEquals("next", file.readText())
    assertFalse(optional.exists())
  }

  @Test fun failedSecondRenameRollsBackFirstFile() {
    val dir = folder.newFolder()
    File(dir, "a").writeText("old")
    File(dir, "b").mkdir()
    EnrollmentFiles(dir, linkedSetOf("a", "b")).use {
      File(it.stage, "a").writeText("new")
      File(it.stage, "b").writeText("new")
      assertTrue(runCatching { it.publish(setOf("a", "b")) }.isFailure)
    }
    assertEquals("old", File(dir, "a").readText())
  }

  @Test fun rejectsBrokenInputsAndAvoidsTruncatingWords() {
    val sr = 44100
    val cases = listOf(
      FloatArray(sr) { 0.03f },
      FloatArray(sr) { if (it % 2 == 0) -1f else 1f },
      FloatArray(sr) { Float.NaN },
      FloatArray(11 * sr) { sin(it * 0.1).toFloat() * 0.6f },
    )
    cases.forEach { assertTrue(runCatching { MingVoiceEncoder.prepareReferenceWaveform(it) }.isFailure) }
    val partial = FloatArray(sr * 3 + 77) { sin(it * 0.1).toFloat() * 0.5f }
    assertEquals(partial.size, MingVoiceEncoder.prepareReferenceWaveform(partial).size)
  }

  @Test fun invalidWavHeaderCannotSilentlyChangePitchOrDuration() {
    val wav = folder.newFile()
    for (offset in listOf(22L, 24L, 36L, 40L)) {
      PcmAudioResampler.writePcm16MonoWav(wav, 44100, FloatArray(44100))
      assertEquals(1000L, PcmAudioResampler.parsePcm16MonoWav(wav).durationMs)
      RandomAccessFile(wav, "rw").use { it.seek(offset); it.writeInt(-1) }
      assertTrue(runCatching { PcmAudioResampler.parsePcm16MonoWav(wav) }.isFailure)
    }
  }
}
