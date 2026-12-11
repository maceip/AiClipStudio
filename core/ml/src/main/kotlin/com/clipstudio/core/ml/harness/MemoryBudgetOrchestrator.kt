package com.clipstudio.core.ml.harness

import com.clipstudio.core.model.ActivePipelinePhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Callback implemented by heavyweight LiteRT / LiteRT-LM engines so the 12 GB unified RAM
 * orchestrator can enforce strict lifecycle separation between Enrollment (~1.2 GB peak)
 * and Runtime (~4.5-5.5 GB peak) stages on Tensor G6 devices.
 */
interface MemoryManagedEngine {
  val engineKey: String
  suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase)
}

@Singleton
class MemoryBudgetOrchestrator @Inject constructor() {
  private val mutex = Mutex()
  private val registeredEngines = ConcurrentHashMap<String, MemoryManagedEngine>()

  private val _phase = MutableStateFlow(ActivePipelinePhase.IDLE)
  val phase: StateFlow<ActivePipelinePhase> = _phase.asStateFlow()

  fun register(engine: MemoryManagedEngine) {
    registeredEngines[engine.engineKey] = engine
  }

  fun unregister(engineKey: String) {
    registeredEngines.remove(engineKey)
  }

  /**
   * Transitions the app into [nextPhase], automatically unloading conflicting engines so
   * enrollment and runtime subgraphs (or heavy LLM + Ditto GPU passes) never co-reside
   * simultaneously in unified RAM.
   */
  suspend fun enterPhase(nextPhase: ActivePipelinePhase): ActivePipelinePhase {
    check(coroutineContext[TransitionMarker.Key] == null) {
      "enterPhase($nextPhase) called from a releaseForMemoryBudget callback"
    }
    return enterPhaseLocked(nextPhase)
  }

  private suspend fun enterPhaseLocked(nextPhase: ActivePipelinePhase): ActivePipelinePhase = mutex.withLock {
    val conflictingKeys = when (nextPhase) {
      ActivePipelinePhase.AVATAR_ENROLLMENT -> setOf(KEY_AVATAR_RUNTIME, KEY_LLM, KEY_AUDIO_TTS)
      ActivePipelinePhase.VOICE_ENROLLMENT -> setOf(KEY_AVATAR_ENROLLMENT, KEY_AVATAR_RUNTIME, KEY_LLM)
      ActivePipelinePhase.VIDEO_AVATAR_RENDER -> setOf(KEY_AVATAR_ENROLLMENT, KEY_VOICE_ENROLLMENT, KEY_LLM)
      ActivePipelinePhase.AUDIO_TTS_SYNTH -> setOf(KEY_AVATAR_ENROLLMENT, KEY_AVATAR_RUNTIME)
      ActivePipelinePhase.TEXT_GEN -> setOf(KEY_AVATAR_ENROLLMENT, KEY_AVATAR_RUNTIME)
      ActivePipelinePhase.IDLE -> emptySet()
    }
    // Mark the coroutine as "inside a transition" so an engine whose release path calls back into
    // finishPhase()/enterPhase() does not try to re-acquire this non-reentrant mutex and deadlock.
    withContext(TransitionMarker) {
      conflictingKeys.forEach { key ->
        registeredEngines[key]?.releaseForMemoryBudget(nextPhase)
      }
    }
    _phase.value = nextPhase
    nextPhase
  }

  /**
   * Returns to IDLE if [expectedPhase] is still current. Deliberately lock-free: engines call this
   * while holding their own mutex, and enterPhase() holds this orchestrator's mutex while waiting
   * for engine mutexes in the release callbacks, so taking the mutex here is a lock-order inversion
   * (and, from inside a release callback, a self-deadlock).
   */
  @Suppress("RedundantSuspendModifier")
  suspend fun finishPhase(expectedPhase: ActivePipelinePhase) {
    _phase.compareAndSet(expectedPhase, ActivePipelinePhase.IDLE)
  }

  private object TransitionMarker : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<TransitionMarker>
  }

  companion object {
    const val KEY_LLM = "engine_llm"
    const val KEY_AUDIO_TTS = "engine_audio_tts"
    const val KEY_VOICE_ENROLLMENT = "engine_voice_enrollment"
    const val KEY_AVATAR_ENROLLMENT = "engine_avatar_enrollment"
    const val KEY_AVATAR_RUNTIME = "engine_avatar_runtime"
  }
}
