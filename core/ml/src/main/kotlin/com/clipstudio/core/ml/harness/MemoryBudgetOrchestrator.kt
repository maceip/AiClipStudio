package com.clipstudio.core.ml.harness

import com.clipstudio.core.model.ActivePipelinePhase
import kotlinx.coroutines.CancellationException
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

class MemoryBudgetOrchestrator(
  val allowCoResidentTextAndVoice: Boolean = false,
) {
  constructor() : this(allowCoResidentTextAndVoice = false)
  // Serializes enterPhase() transitions so concurrent phase switches never interleave eviction.
  private val transitionMutex = Mutex()

  // Guards only _phase and registeredEngines snapshots; never held across releaseForMemoryBudget().
  private val stateMutex = Mutex()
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
   * enrollment, LLM text generation, neural TTS audio synthesis, and video avatar runtime passes
   * never co-reside simultaneously in unified RAM.
   */
  suspend fun enterPhase(nextPhase: ActivePipelinePhase): ActivePipelinePhase {
    check(coroutineContext[TransitionMarker.Key] == null) {
      "enterPhase($nextPhase) called from a releaseForMemoryBudget callback"
    }
    return transitionMutex.withLock {
      val enginesToEvict = stateMutex.withLock {
        _phase.value = nextPhase
        conflictingKeysFor(nextPhase).mapNotNull { key -> registeredEngines[key] }
      }
      var evictionFailure: Throwable? = null
      try {
        withContext(TransitionMarker) {
          for (engine in enginesToEvict) {
            try {
              engine.releaseForMemoryBudget(nextPhase)
            } catch (c: CancellationException) {
              throw c
            } catch (t: Throwable) {
              if (evictionFailure == null) evictionFailure = t
            }
          }
        }
      } catch (c: CancellationException) {
        _phase.compareAndSet(nextPhase, ActivePipelinePhase.IDLE)
        throw c
      }
      val failure = evictionFailure
      if (failure != null) {
        _phase.compareAndSet(nextPhase, ActivePipelinePhase.IDLE)
        throw failure
      }
      stateMutex.withLock {
        _phase.value = nextPhase
      }
      nextPhase
    }
  }

  /**
   * Returns to IDLE if [expectedPhase] is still current. Deliberately lock-free: engines call this
   * while holding their own mutex, and enterPhase() holds transitionMutex while waiting for engine
   * mutexes in the release callbacks, so taking a mutex here is a lock-order inversion.
   */
  @Suppress("RedundantSuspendModifier")
  suspend fun finishPhase(expectedPhase: ActivePipelinePhase) {
    _phase.compareAndSet(expectedPhase, ActivePipelinePhase.IDLE)
  }

  private object TransitionMarker : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<TransitionMarker>
  }

  private fun conflictingKeysFor(nextPhase: ActivePipelinePhase): Set<String> = when (nextPhase) {
    ActivePipelinePhase.AVATAR_ENROLLMENT -> setOf(
      KEY_AVATAR_RUNTIME,
      KEY_LLM,
      KEY_AUDIO_TTS,
      KEY_VOICE_ENROLLMENT,
    )
    ActivePipelinePhase.VOICE_ENROLLMENT -> setOf(
      KEY_AVATAR_ENROLLMENT,
      KEY_AVATAR_RUNTIME,
      KEY_LLM,
      KEY_AUDIO_TTS,
    )
    ActivePipelinePhase.VIDEO_AVATAR_RENDER -> setOf(
      KEY_AVATAR_ENROLLMENT,
      KEY_VOICE_ENROLLMENT,
      KEY_LLM,
      KEY_AUDIO_TTS,
    )
    ActivePipelinePhase.AUDIO_TTS_SYNTH -> buildSet {
      add(KEY_AVATAR_ENROLLMENT)
      add(KEY_AVATAR_RUNTIME)
      add(KEY_VOICE_ENROLLMENT)
      if (!allowCoResidentTextAndVoice) add(KEY_LLM)
    }
    ActivePipelinePhase.TEXT_GEN -> buildSet {
      add(KEY_AVATAR_ENROLLMENT)
      add(KEY_AVATAR_RUNTIME)
      add(KEY_VOICE_ENROLLMENT)
      if (!allowCoResidentTextAndVoice) add(KEY_AUDIO_TTS)
    }
    ActivePipelinePhase.IDLE -> emptySet()
  }

  companion object {
    const val KEY_LLM = "engine_llm"
    const val KEY_AUDIO_TTS = "engine_audio_tts"
    const val KEY_VOICE_ENROLLMENT = "engine_voice_enrollment"
    const val KEY_AVATAR_ENROLLMENT = "engine_avatar_enrollment"
    const val KEY_AVATAR_RUNTIME = "engine_avatar_runtime"
    /** 12 GB+ class phones (reported as ~11+ GiB usable) can safely keep LLM and Voice TTS warm together. */
    const val CO_RESIDENT_MIN_RAM_BYTES = 11L * 1024L * 1024L * 1024L
  }
}
