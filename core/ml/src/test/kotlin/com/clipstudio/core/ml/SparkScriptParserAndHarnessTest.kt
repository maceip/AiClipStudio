package com.clipstudio.core.ml

import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.SparkScriptParser
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.ModelLifecycleStage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.sin

class SparkScriptParserAndHarnessTest {

  @Test
  fun parseBeatsStripsThinkingTagsMarkdownFencesAndBullets() {
    val raw = """
      <think>
      Let me draft 4 beats for this story carefully...
      HOOK|Draft|Ignored|Ignored
      </think>
      ```markdown
      1. **HOOK** | Transit goes electric | Downtown express buses switch to zero-emission depot chargers tonight. | Dusk bus depot shot
      2. **CONTEXT** | Two-year grid overhaul | Utility crews upgraded four substations to support overnight fast charging. | Substation B-roll
      3. **PROOF** | 38% lower fuel spend | City auditors confirm thirty-eight percent savings in winter trials. | Stat callout card
      4. **TAKEAWAY** | Full fleet by fall | Remaining sixty neighborhood shuttles convert before October. | Anchor close-up
      ```
    """.trimIndent()

    val beats = SparkScriptParser.parseBeats("clip-test", raw)
    assertEquals(4, beats.size)
    assertEquals(listOf(BeatRole.HOOK, BeatRole.CONTEXT, BeatRole.PROOF, BeatRole.TAKEAWAY), beats.map { it.role })
    assertEquals("Transit goes electric", beats[0].headline)
    assertFalse(beats.any { it.narration.contains("<think>") || it.headline.contains("**") })
    assertEquals("Remaining sixty neighborhood shuttles convert before October.", beats[3].narration)
  }

  @Test
  fun cleanRewriteOutputStripsThinkingBlocksQuotesAndPrefixes() {
    val raw = """
      <think>Need a punchy opening sentence under 18 words.</think>
      Rewritten: "Breaking tonight: every downtown bus now runs purely on clean battery power."
    """.trimIndent()

    val cleaned = SparkScriptParser.cleanRewriteOutput(raw)
    assertEquals("Breaking tonight: every downtown bus now runs purely on clean battery power.", cleaned)
  }

  @Test
  fun pcmAudioResamplerConverts24kAnd44kToExact16kHubertWindows() {
    val tempWav = Files.createTempFile("clipstudio_test_24k", ".wav").toFile()
    try {
      // 0.8 seconds @ 24 kHz = 19,200 samples -> resampled to 16 kHz = 12,800 samples = 2 HuBERT windows of 6,400
      val sampleRate24k = 24_000
      val samples24k = FloatArray(19_200) { i ->
        (0.5 * sin(2.0 * PI * 440.0 * i / sampleRate24k)).toFloat()
      }
      PcmAudioResampler.writePcm16MonoWav(tempWav, sampleRate24k, samples24k)
      val windows = PcmAudioResampler.wavToHubertWindows(tempWav)
      assertEquals(2, windows.size)
      assertEquals(PcmAudioResampler.HUBERT_WINDOW_SAMPLES, windows[0].size)
      assertEquals(PcmAudioResampler.HUBERT_WINDOW_SAMPLES, windows[1].size)

      val oneSec44k = FloatArray(44_100) { i -> sin(2.0 * PI * 220.0 * i / 44_100.0).toFloat() }
      val downsampled16k = PcmAudioResampler.resampleLinear(oneSec44k, 44_100, 16_000)
      assertEquals(16_000, downsampled16k.size)
    } finally {
      tempWav.delete()
    }
  }

  @Test
  fun harnessRegistryManifestAndDittoSubgraphContractsAreValidAndInsightFaceFree() {
    val shaRegex = Regex("^[0-9a-f]{64}$")
    val forbiddenTokens = listOf("det_10g", "2d106det", "landmark203", "buffalo_l", "scrfd")
    val bundles = ModelHarnessRegistry.allBundles()
    assertTrue(bundles.isNotEmpty())

    for (bundle in bundles) {
      for (file in bundle.files) {
        val validOrigin = file.url.startsWith("https://huggingface.co/") ||
          file.url.startsWith("https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/") ||
          file.url.startsWith("https://github.com/maceip/AiClipStudio/releases/download/")
        assertTrue("Non-curated HTTPS URL in ${bundle.id}/${file.id}: ${file.url}", validOrigin)
        assertTrue("Invalid SHA-256 in ${bundle.id}/${file.id}", shaRegex.matches(file.sha256))
        assertTrue("Non-positive size in ${bundle.id}/${file.id}", file.sizeBytes > 0L)
        for (forbidden in forbiddenTokens) {
          assertFalse("Forbidden InsightFace reference '$forbidden' found in ${file.localRelPath}", file.localRelPath.contains(forbidden, ignoreCase = true))
        }
      }
    }

    val slots = DittoSubgraphSlot.entries
    assertEquals(6, slots.size)
    assertEquals(2, slots.count { it.stage == ModelLifecycleStage.ENROLLMENT })
    assertEquals(4, slots.count { it.stage == ModelLifecycleStage.RUNTIME })
    assertEquals(AvatarAccelerator.CPU, DittoSubgraphSlot.HUBERT_STREAMING.defaultAccelerator)
    assertEquals(AvatarAccelerator.GPU, DittoSubgraphSlot.WARP_NETWORK.defaultAccelerator)
  }

  @Test
  fun memoryBudgetOrchestratorEnforcesEnrollmentRuntimeExclusivity() = runTest {
    val orchestrator = MemoryBudgetOrchestrator()
    val releasedLog = mutableListOf<String>()

    fun fakeEngine(key: String) = object : MemoryManagedEngine {
      override val engineKey: String = key
      override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
        releasedLog += "$key->$targetPhase"
      }
    }

    orchestrator.register(fakeEngine(MemoryBudgetOrchestrator.KEY_LLM))
    orchestrator.register(fakeEngine(MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT))
    orchestrator.register(fakeEngine(MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME))

    orchestrator.enterPhase(ActivePipelinePhase.AVATAR_ENROLLMENT)
    assertTrue(releasedLog.contains("${MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME}->AVATAR_ENROLLMENT"))
    assertTrue(releasedLog.contains("${MemoryBudgetOrchestrator.KEY_LLM}->AVATAR_ENROLLMENT"))

    releasedLog.clear()
    orchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    assertTrue(releasedLog.contains("${MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT}->VIDEO_AVATAR_RENDER"))
    assertTrue(releasedLog.contains("${MemoryBudgetOrchestrator.KEY_LLM}->VIDEO_AVATAR_RENDER"))
  }
}
