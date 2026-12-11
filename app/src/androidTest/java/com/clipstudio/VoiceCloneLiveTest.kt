package com.clipstudio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.ml.audio.LiteRtAudioGenHarness
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.LlmBackend
import com.google.ai.edge.litert.Environment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Voice cloning on the phone, end to end: a real speech recording is cloned, a new sentence is
 * spoken with the clone, and the result must sound like the recorded speaker (speaker-embedding
 * similarity) — and more like them than the built-in voice does. Missing models FAIL the test.
 *
 * Test data (pushed by scripts): /data/local/tmp/clipstudio/testdata/lj_44k.wav (LJ Speech, public
 * domain) and lj_voice.bin (the same clip encoded by the reference pipeline).
 */
@RunWith(AndroidJUnit4::class)
class VoiceCloneLiveTest {
  private val refText =
    "Many animals of even complex structure which live parasitically within others are wholly devoid of an alimentary cavity."
  private val newText = "A pigeon stole a slice of pizza this morning and was elected mayor by lunchtime."

  @Test
  fun clonedVoiceSpeaksNewTextAndSoundsLikeTheRecording() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    val harness = LiteRtAudioGenHarness(context, registry, MemoryBudgetOrchestrator())
    val modelDir = registry.resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_MING_TTS)
    assertEquals("voice cloning models missing in $modelDir", emptyList<String>(), MingVoiceEncoder.missingFiles(modelDir))
    val refWav = File("/data/local/tmp/clipstudio/testdata/lj_44k.wav")
    val refVoice = File("/data/local/tmp/clipstudio/testdata/lj_voice.bin")
    assertTrue("test data missing: $refWav", refWav.isFile && refVoice.isFile)
    val profileId = "e2e_voice_test"
    val outDir = File(context.getExternalFilesDir(null), "e2e").apply { mkdirs() }

    try {
      // 1) Clone.
      val t0 = System.currentTimeMillis()
      val enrolled = harness.enrollVoiceReference(refWav.absolutePath, refText, profileId)
      assertTrue("cloning failed: ${enrolled.exceptionOrNull()}", enrolled.isSuccess)
      val cloneMs = System.currentTimeMillis() - t0
      val bin = enrolled.getOrThrow()
      val got = floats(bin)
      val want = floats(refVoice)
      assertEquals("voice file size", want.size, got.size)
      val steps = want.size.minus(896) / (64 + 896)
      // Speaker row is deterministic; latents are sampled (tiny std) so compare by direction.
      val rowOff = steps * (64 + 896)
      var maxErr = 0f
      for (i in 0 until 896) maxErr = maxOf(maxErr, abs(got[rowOff + i] - want[rowOff + i]))
      assertTrue("speaker row differs from the reference pipeline: max err $maxErr", maxErr < 0.02f)
      val latentCos = cosine(got.copyOfRange(0, steps * 64), want.copyOfRange(0, steps * 64))
      val rowsCos = cosine(got.copyOfRange(steps * 64, rowOff), want.copyOfRange(steps * 64, rowOff))
      assertTrue("prompt latents differ from the reference pipeline: cos $latentCos", latentCos > 0.999)
      assertTrue("latent rows differ from the reference pipeline: cos $rowsCos", rowsCos > 0.99)

      // 2) Speak new text with the clone, and with the built-in voice for comparison.
      val load = harness.loadBundle(ModelHarnessRegistry.BUNDLE_MING_TTS, LlmBackend.GPU)
      assertTrue("speech model failed to load: ${load.exceptionOrNull()}", load.isSuccess)
      val cloned = harness.synthesizeBeat(
        AudioSynthesisRequest(clipId = "e2e_voice", beatId = "clone", text = newText, speakerEmbeddingPath = bin.absolutePath),
      )
      assertTrue("speaking with the clone failed: ${cloned.exceptionOrNull()}", cloned.isSuccess)
      val builtin = harness.synthesizeBeat(AudioSynthesisRequest(clipId = "e2e_voice", beatId = "builtin", text = newText))
      assertTrue("speaking with the built-in voice failed: ${builtin.exceptionOrNull()}", builtin.isSuccess)
      harness.unload()

      val clonedWav = File(cloned.getOrThrow().wavPath).copyTo(File(outDir, "voice_clone.wav"), overwrite = true)
      val builtinWav = File(builtin.getOrThrow().wavPath).copyTo(File(outDir, "voice_builtin.wav"), overwrite = true)
      val clonedPcm = PcmAudioResampler.parsePcm16MonoWav(clonedWav)
      val builtinPcm = PcmAudioResampler.parsePcm16MonoWav(builtinWav)
      assertEquals(44_100, clonedPcm.sampleRateHz)
      assertTrue("cloned speech too short: ${clonedPcm.durationMs} ms", clonedPcm.durationMs in 2_000..20_000)
      assertTrue("cloned speech is silent", rms(clonedPcm.samples) > 0.01)

      // 3) Whose voice is it?
      val env = Environment.create()
      val refEmb = MingVoiceEncoder.speakerEmbedding(env, modelDir, clip(PcmAudioResampler.parsePcm16MonoWav(refWav).samples))
      val cloneEmb = MingVoiceEncoder.speakerEmbedding(env, modelDir, clip(clonedPcm.samples))
      val builtinEmb = MingVoiceEncoder.speakerEmbedding(env, modelDir, clip(builtinPcm.samples))
      val simClone = cosine(cloneEmb, refEmb)
      val simBuiltin = cosine(builtinEmb, refEmb)
      val report = "clone_ms=$cloneMs synth_ms=${cloned.getOrThrow().inferenceTimeMs} audio_ms=${clonedPcm.durationMs} " +
        "sim_clone=$simClone sim_builtin=$simBuiltin latent_cos=$latentCos rows_cos=$rowsCos spk_max_err=$maxErr"
      File(outDir, "voice_clone_report.txt").writeText(report)
      android.util.Log.i("VoiceCloneLiveTest", report)
      assertTrue("the cloned speech does not sound like the recording ($report)", simClone > 0.5)
      assertTrue("the cloned speech is no closer to the recording than the built-in voice ($report)", simClone > simBuiltin + 0.15)
    } finally {
      runCatching { harness.unload() }
      File(context.filesDir, "enrollments/voice/$profileId").deleteRecursively()
    }
  }

  private fun clip(x: FloatArray) = if (x.size > MingVoiceEncoder.MAX_SAMPLES) x.copyOf(MingVoiceEncoder.MAX_SAMPLES) else x

  private fun floats(f: File): FloatArray {
    val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    return FloatArray(b.remaining()).also { b.get(it) }
  }

  private fun rms(x: FloatArray): Double = sqrt(x.sumOf { it.toDouble() * it } / x.size.coerceAtLeast(1))

  private fun cosine(a: FloatArray, b: FloatArray): Double {
    var ab = 0.0; var aa = 0.0; var bb = 0.0
    for (i in a.indices) { ab += a[i] * b[i].toDouble(); aa += a[i] * a[i].toDouble(); bb += b[i] * b[i].toDouble() }
    return ab / (sqrt(aa) * sqrt(bb))
  }
}
