package com.clipstudio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.ml.audio.LiteRtAudioGenHarness
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.LlmBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class AudioGenNeuralTtsLiveTest {

  private fun createHarness(): Pair<ModelHarnessRegistry, LiteRtAudioGenHarness> {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    val orchestrator = MemoryBudgetOrchestrator()
    val harness = LiteRtAudioGenHarness(context, registry, orchestrator)
    return registry to harness
  }

  private fun assertValidSynthesizedWav(wavPath: String, expectedSampleRate: Int) {
    val wavFile = File(wavPath)
    assertTrue("Expected WAV file at $wavPath", wavFile.isFile && wavFile.length() > 44L)
    val header = wavFile.inputStream().use { input ->
      ByteArray(12).also { buf ->
        val read = input.read(buf)
        assertEquals("Incomplete RIFF/WAVE header", 12, read)
      }
    }
    assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
    assertEquals("WAVE", String(header, 8, 4, Charsets.US_ASCII))

    val decoded = PcmAudioResampler.parsePcm16MonoWav(wavFile)
    assertEquals(expectedSampleRate, decoded.sampleRateHz)
    assertTrue("Expected duration > 500 ms, got ${decoded.durationMs} ms", decoded.durationMs > 500L)

    var sumSq = 0.0
    for (sample in decoded.samples) {
      sumSq += sample * sample
    }
    val rms = sqrt(sumSq / decoded.samples.size.coerceAtLeast(1))
    assertTrue("Expected audible WAV RMS > 0.005, got $rms", rms > 0.005)

    val hubertWindows = PcmAudioResampler.wavToHubertWindows(wavFile)
    assertTrue("Expected non-empty 16 kHz HuBERT windows", hubertWindows.isNotEmpty())
    assertTrue(
      "Expected all HuBERT windows to have 6400 samples",
      hubertWindows.all { it.size == PcmAudioResampler.HUBERT_WINDOW_SAMPLES },
    )
  }

  @Test
  fun ming3TtsSynthesizesReal44kWavAndHubertWindows() = runBlocking {
    val (registry, harness) = createHarness()
    val status = registry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_MING_TTS)
    Assume.assumeTrue(
      "Ming-3.0 weights not installed at ${status.rootPath}; missing: ${status.missingFiles.take(4)}",
      status.ready,
    )

    try {
      val loadResult = harness.loadBundle(ModelHarnessRegistry.BUNDLE_MING_TTS, LlmBackend.GPU)
      assertTrue("loadBundle(Ming) failed: ${loadResult.exceptionOrNull()?.message}", loadResult.isSuccess)

      val synthResult = harness.synthesizeBeat(
        AudioSynthesisRequest(
          clipId = "live-test-ming",
          beatId = "beat-0",
          text = "Breaking tonight: express transit switches to zero-emission depot chargers.",
          languageTag = "en",
          preferredAccelerator = LlmBackend.GPU,
        ),
      )
      assertTrue("synthesizeBeat(Ming) failed: ${synthResult.exceptionOrNull()?.message}", synthResult.isSuccess)

      val result = synthResult.getOrThrow()
      assertEquals(44_100, result.sampleRateHz)
      assertTrue("Expected durationMs > 500, got ${result.durationMs}", result.durationMs > 500L)
      assertTrue("Expected inferenceTimeMs > 0, got ${result.inferenceTimeMs}", result.inferenceTimeMs > 0L)
      assertValidSynthesizedWav(result.wavPath, expectedSampleRate = 44_100)
    } finally {
      harness.unload()
    }
  }

  @Test
  fun qwen3TtsSynthesizesReal24kWavWhenInstalled() = runBlocking {
    val (registry, harness) = createHarness()
    val qwen06Status = registry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B)
    val qwen17Status = registry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT)
    val bundleId = when {
      qwen06Status.ready -> ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B
      qwen17Status.ready -> ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT
      else -> null
    }
    Assume.assumeTrue(
      "Qwen3-TTS weights not installed on device (${qwen06Status.rootPath})",
      bundleId != null,
    )

    try {
      val loadResult = harness.loadBundle(bundleId!!, LlmBackend.GPU)
      assertTrue("loadBundle(Qwen3-TTS) failed: ${loadResult.exceptionOrNull()?.message}", loadResult.isSuccess)

      val synthResult = harness.synthesizeBeat(
        AudioSynthesisRequest(
          clipId = "live-test-qwen3",
          beatId = "beat-0",
          text = "City auditors confirmed thirty-eight percent savings in winter transit trials.",
          languageTag = "en",
          preferredAccelerator = LlmBackend.GPU,
        ),
      )
      assertTrue("synthesizeBeat(Qwen3-TTS) failed: ${synthResult.exceptionOrNull()?.message}", synthResult.isSuccess)

      val result = synthResult.getOrThrow()
      assertTrue(
        "Expected 24000 or 44100 Hz sample rate, got ${result.sampleRateHz}",
        result.sampleRateHz == 24_000 || result.sampleRateHz == 44_100,
      )
      assertTrue("Expected durationMs > 500, got ${result.durationMs}", result.durationMs > 500L)
      assertTrue("Expected inferenceTimeMs > 0, got ${result.inferenceTimeMs}", result.inferenceTimeMs > 0L)
      assertValidSynthesizedWav(result.wavPath, expectedSampleRate = result.sampleRateHz)
    } finally {
      harness.unload()
    }
  }
}
