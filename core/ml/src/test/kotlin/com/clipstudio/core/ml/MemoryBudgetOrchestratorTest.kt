package com.clipstudio.core.ml

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.ml.audio.LiteRtAudioGenHarness
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.ml.llm.LiteRtLlmEngine
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.LlmBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MemoryBudgetOrchestratorTest {

  private class CallbackEngine(
    override val engineKey: String,
    private val orchestrator: MemoryBudgetOrchestrator,
    private val ownPhase: ActivePipelinePhase,
  ) : MemoryManagedEngine {
    var released = 0
    override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
      withContext(Dispatchers.Default) { released++ }
      orchestrator.finishPhase(ownPhase)
    }
  }

  @Test
  fun enteringAvatarEnrollmentDoesNotDeadlockWhenAudioEngineReportsBack() = runBlocking {
    val orchestrator = MemoryBudgetOrchestrator()
    val audio = CallbackEngine(MemoryBudgetOrchestrator.KEY_AUDIO_TTS, orchestrator, ActivePipelinePhase.AUDIO_TTS_SYNTH)
    orchestrator.register(audio)
    orchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)

    val entered = withTimeout(5_000) { orchestrator.enterPhase(ActivePipelinePhase.AVATAR_ENROLLMENT) }

    assertEquals(ActivePipelinePhase.AVATAR_ENROLLMENT, entered)
    assertEquals(ActivePipelinePhase.AVATAR_ENROLLMENT, orchestrator.phase.value)
    assertEquals(1, audio.released)

    withTimeout(5_000) { orchestrator.finishPhase(ActivePipelinePhase.AVATAR_ENROLLMENT) }
    assertEquals(ActivePipelinePhase.IDLE, orchestrator.phase.value)
  }

  @Test
  fun finishPhaseOnlyClearsTheMatchingPhase() = runBlocking {
    val orchestrator = MemoryBudgetOrchestrator()
    orchestrator.enterPhase(ActivePipelinePhase.TEXT_GEN)
    orchestrator.finishPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
    assertEquals(ActivePipelinePhase.TEXT_GEN, orchestrator.phase.value)
    orchestrator.finishPhase(ActivePipelinePhase.TEXT_GEN)
    assertTrue(orchestrator.phase.value == ActivePipelinePhase.IDLE)
  }

  @Test
  fun realHarnessesTransitionAudioTtsToAvatarEnrollmentToRuntimeAndTextGenWithoutDeadlock() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val orchestrator = MemoryBudgetOrchestrator()
    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))

    val llmEngine = LiteRtLlmEngine(context, orchestrator, registry)
    val audioGenHarness = LiteRtAudioGenHarness(context, registry, orchestrator)
    val dittoHarness = LiteRtDittoAvatarHarness(context, registry, orchestrator)

    assertEquals(MemoryBudgetOrchestrator.KEY_LLM, llmEngine.engineKey)
    assertEquals(MemoryBudgetOrchestrator.KEY_AUDIO_TTS, audioGenHarness.engineKey)

    withTimeout(5_000L) {
      assertEquals(
        ActivePipelinePhase.AUDIO_TTS_SYNTH,
        orchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH),
      )
      assertEquals(
        ActivePipelinePhase.AVATAR_ENROLLMENT,
        orchestrator.enterPhase(ActivePipelinePhase.AVATAR_ENROLLMENT),
      )
      assertEquals(
        ActivePipelinePhase.VIDEO_AVATAR_RENDER,
        orchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER),
      )
      assertEquals(
        ActivePipelinePhase.TEXT_GEN,
        orchestrator.enterPhase(ActivePipelinePhase.TEXT_GEN),
      )
      assertEquals(
        ActivePipelinePhase.AUDIO_TTS_SYNTH,
        orchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH),
      )

      audioGenHarness.unload()
      assertEquals(ActivePipelinePhase.IDLE, orchestrator.phase.value)

      llmEngine.unload()
      dittoHarness.unloadRuntime()
      assertEquals(ActivePipelinePhase.IDLE, orchestrator.phase.value)
    }
  }

  @Test
  fun fullMutualExclusionMatrixEvictsAllConflictingEngines() = runBlocking {
    val orchestrator = MemoryBudgetOrchestrator()
    val released = mutableListOf<Pair<String, ActivePipelinePhase>>()
    val allKeys = listOf(
      MemoryBudgetOrchestrator.KEY_LLM,
      MemoryBudgetOrchestrator.KEY_AUDIO_TTS,
      MemoryBudgetOrchestrator.KEY_VOICE_ENROLLMENT,
      MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT,
      MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME,
    )
    allKeys.forEach { key ->
      orchestrator.register(
        object : MemoryManagedEngine {
          override val engineKey: String = key
          override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
            released += key to targetPhase
          }
        },
      )
    }

    val expectedByPhase = mapOf(
      ActivePipelinePhase.TEXT_GEN to setOf(
        MemoryBudgetOrchestrator.KEY_AUDIO_TTS,
        MemoryBudgetOrchestrator.KEY_VOICE_ENROLLMENT,
        MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT,
        MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME,
      ),
      ActivePipelinePhase.AUDIO_TTS_SYNTH to setOf(
        MemoryBudgetOrchestrator.KEY_LLM,
        MemoryBudgetOrchestrator.KEY_VOICE_ENROLLMENT,
        MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT,
        MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME,
      ),
      ActivePipelinePhase.VIDEO_AVATAR_RENDER to setOf(
        MemoryBudgetOrchestrator.KEY_LLM,
        MemoryBudgetOrchestrator.KEY_AUDIO_TTS,
        MemoryBudgetOrchestrator.KEY_VOICE_ENROLLMENT,
        MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT,
      ),
      ActivePipelinePhase.VOICE_ENROLLMENT to setOf(
        MemoryBudgetOrchestrator.KEY_LLM,
        MemoryBudgetOrchestrator.KEY_AUDIO_TTS,
        MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT,
        MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME,
      ),
      ActivePipelinePhase.AVATAR_ENROLLMENT to setOf(
        MemoryBudgetOrchestrator.KEY_LLM,
        MemoryBudgetOrchestrator.KEY_AUDIO_TTS,
        MemoryBudgetOrchestrator.KEY_VOICE_ENROLLMENT,
        MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME,
      ),
    )

    withTimeout(3_000L) {
      for ((phase, expectedKeys) in expectedByPhase) {
        released.clear()
        orchestrator.enterPhase(phase)
        assertEquals(phase, orchestrator.phase.value)
        assertEquals(
          "Mismatch in evicted keys for phase $phase",
          expectedKeys,
          released.map { it.first }.toSet(),
        )
        assertTrue(released.all { it.second == phase })
      }
    }
  }

  @Test
  fun reentrantFinishPhaseDuringEvictionDoesNotDeadlockOrClobberTargetPhase() = runBlocking {
    val orchestrator = MemoryBudgetOrchestrator()
    orchestrator.register(
      object : MemoryManagedEngine {
        override val engineKey: String = MemoryBudgetOrchestrator.KEY_AUDIO_TTS
        override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
          orchestrator.finishPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
          orchestrator.finishPhase(targetPhase)
        }
      },
    )

    withTimeout(2_000L) {
      orchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
      val entered = orchestrator.enterPhase(ActivePipelinePhase.AVATAR_ENROLLMENT)
      assertEquals(ActivePipelinePhase.AVATAR_ENROLLMENT, entered)
      assertEquals(ActivePipelinePhase.AVATAR_ENROLLMENT, orchestrator.phase.value)
    }
  }

  @Test
  fun concurrentEnterPhaseCallsSerializeEvictionsWithoutOverlap() = runBlocking {
    val orchestrator = MemoryBudgetOrchestrator()
    val inFlight = AtomicInteger(0)
    val maxOverlap = AtomicInteger(0)
    val log = mutableListOf<String>()

    listOf(
      MemoryBudgetOrchestrator.KEY_LLM,
      MemoryBudgetOrchestrator.KEY_AUDIO_TTS,
    ).forEach { key ->
      orchestrator.register(
        object : MemoryManagedEngine {
          override val engineKey: String = key
          override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
            val active = inFlight.incrementAndGet()
            maxOverlap.updateAndGet { prev -> maxOf(prev, active) }
            delay(50L)
            synchronized(log) { log += "$key->$targetPhase" }
            inFlight.decrementAndGet()
          }
        },
      )
    }

    withTimeout(3_000L) {
      val jobA = async { orchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH) }
      val jobB = async { orchestrator.enterPhase(ActivePipelinePhase.TEXT_GEN) }
      awaitAll(jobA, jobB)
    }

    assertEquals(1, maxOverlap.get())
    assertTrue(
      orchestrator.phase.value == ActivePipelinePhase.AUDIO_TTS_SYNTH ||
        orchestrator.phase.value == ActivePipelinePhase.TEXT_GEN,
    )
    assertEquals(2, log.size)
  }

  @Test
  fun failedModelOrBundleLoadResetsOrchestratorPhaseToIdle() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val orchestrator = MemoryBudgetOrchestrator()
    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val llmEngine = LiteRtLlmEngine(context, orchestrator, registry)
    val audioHarness = LiteRtAudioGenHarness(context, registry, orchestrator)

    val llmRes = llmEngine.loadModel(
      modelId = "missing",
      displayName = "Missing",
      modelPath = "${context.filesDir}/does_not_exist.litertlm",
      backend = LlmBackend.CPU,
    )
    assertTrue(llmRes.isFailure)
    assertEquals(ActivePipelinePhase.IDLE, orchestrator.phase.value)

    val audioRes = audioHarness.loadBundle(ModelHarnessRegistry.BUNDLE_MING_TTS, LlmBackend.CPU)
    assertTrue(audioRes.isFailure)
    assertEquals(ActivePipelinePhase.IDLE, orchestrator.phase.value)
  }

  @Test
  fun coResidentModeKeepsLlmAndAudioTtsWarmWhileEvictingForAvatarRender() = runBlocking {
    val orchestrator = MemoryBudgetOrchestrator(allowCoResidentTextAndVoice = true)
    val evicted = mutableListOf<Pair<String, ActivePipelinePhase>>()

    listOf(
      MemoryBudgetOrchestrator.KEY_LLM,
      MemoryBudgetOrchestrator.KEY_AUDIO_TTS,
      MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME,
    ).forEach { key ->
      orchestrator.register(
        object : MemoryManagedEngine {
          override val engineKey: String = key
          override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
            evicted += key to targetPhase
          }
        },
      )
    }

    orchestrator.enterPhase(ActivePipelinePhase.TEXT_GEN)
    assertTrue(
      "TEXT_GEN must NOT evict KEY_AUDIO_TTS when co-resident mode is enabled",
      evicted.none { it.first == MemoryBudgetOrchestrator.KEY_AUDIO_TTS },
    )
    evicted.clear()

    orchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
    assertTrue(
      "AUDIO_TTS_SYNTH must NOT evict KEY_LLM when co-resident mode is enabled",
      evicted.none { it.first == MemoryBudgetOrchestrator.KEY_LLM },
    )
    evicted.clear()

    orchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    assertTrue(
      "VIDEO_AVATAR_RENDER must still evict both KEY_LLM and KEY_AUDIO_TTS",
      (MemoryBudgetOrchestrator.KEY_LLM to ActivePipelinePhase.VIDEO_AVATAR_RENDER) in evicted &&
        (MemoryBudgetOrchestrator.KEY_AUDIO_TTS to ActivePipelinePhase.VIDEO_AVATAR_RENDER) in evicted,
    )
  }
}
