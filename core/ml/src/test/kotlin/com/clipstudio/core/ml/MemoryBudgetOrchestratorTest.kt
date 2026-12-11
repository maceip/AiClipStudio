package com.clipstudio.core.ml

import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.model.ActivePipelinePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryBudgetOrchestratorTest {

  /** Mirrors an engine whose unload path reports back to the orchestrator (as the TTS harness did). */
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

    // The lock must be free again afterwards.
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
}
