package com.clipstudio.feature.editor

import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.StoryBeat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Where one beat stands in the current or last speaking run. A spoken beat has no entry. */
enum class BeatSpeechStatus { QUEUED, SPEAKING, FAILED, STOPPED }

/** One clip's speaking run, kept after it ends so failures stay visible when the screen is reopened. */
data class BeatSpeechRun(
  val running: Boolean = false,
  val statusMessage: String? = null,
  val done: Int = 0,
  val total: Int = 0,
  val beatStatus: Map<String, BeatSpeechStatus> = emptyMap(),
  /** Plain reason per failed or stopped beat. */
  val beatReason: Map<String, String> = emptyMap(),
) {
  val speakingBeatId: String? get() = beatStatus.entries.firstOrNull { it.value == BeatSpeechStatus.SPEAKING }?.key
}

/**
 * Speaks beats outside the screen's lifetime, so leaving the Voice screen no longer silently
 * cancels the work. Every beat ends in exactly one visible outcome: spoken (the voiceover is
 * attached), failed with a reason, or stopped. One failing beat does not stop the others.
 */
@Singleton
class BeatSpeechJobs @Inject constructor(
  private val clipRepository: ClipRepository,
  private val settingsRepository: SettingsRepository,
  private val ttsEngine: OnDeviceTtsEngine,
  private val audioGenEngine: AudioGenEngine,
  private val harnessRegistry: ModelHarnessRegistry,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val jobs = mutableMapOf<String, Job>()
  private val _runs = MutableStateFlow<Map<String, BeatSpeechRun>>(emptyMap())
  val runs: StateFlow<Map<String, BeatSpeechRun>> = _runs.asStateFlow()

  fun isRunning(clipId: String): Boolean = _runs.value[clipId]?.running == true

  private fun edit(clipId: String, transform: (BeatSpeechRun) -> BeatSpeechRun) {
    _runs.update { all -> all + (clipId to transform(all[clipId] ?: BeatSpeechRun())) }
  }

  /** Clears the remembered outcome of [beatIds] (e.g. after their text was edited). */
  fun forget(clipId: String, beatIds: Set<String>) {
    edit(clipId) { it.copy(beatStatus = it.beatStatus - beatIds, beatReason = it.beatReason - beatIds) }
  }

  fun cancel(clipId: String) {
    jobs.remove(clipId)?.cancel()
    audioGenEngine.cancelSynthesis()
    ttsEngine.stopSpeaking()
  }

  fun start(
    clip: ClipProject,
    beats: List<StoryBeat>,
    voice: NeuralVoiceOption,
    clonePath: String?,
    referenceWavPath: String?,
    preferredVoiceBundleId: String,
  ) {
    val targets = beats.filter { it.narration.isNotBlank() }
    if (targets.isEmpty() || isRunning(clip.id)) return
    val ids = targets.map { it.id }
    edit(clip.id) { prev ->
      prev.copy(
        running = true,
        done = 0,
        total = targets.size,
        statusMessage = when (voice) {
          NeuralVoiceOption.SYSTEM_TTS -> "Preparing the system voice…"
          NeuralVoiceOption.MING_3_0 -> "Loading Ming-3.0…"
          NeuralVoiceOption.QWEN3_TTS -> "Loading Qwen3-TTS…"
        },
        beatStatus = prev.beatStatus + ids.associateWith { BeatSpeechStatus.QUEUED },
        beatReason = prev.beatReason - ids.toSet(),
      )
    }
    jobs[clip.id] = scope.launch {
      try {
        val speakOne: suspend (StoryBeat) -> Result<String> = prepare(clip, voice, clonePath, referenceWavPath, preferredVoiceBundleId)
          .getOrElse { err ->
            val reason = "The speech model could not be loaded. ${err.message.orEmpty()}".trim()
            edit(clip.id) { run ->
              run.copy(
                beatStatus = run.beatStatus + ids.associateWith { BeatSpeechStatus.FAILED },
                beatReason = run.beatReason + ids.associateWith { reason },
              )
            }
            return@launch
          }
        for ((idx, beat) in targets.withIndex()) {
          edit(clip.id) {
            it.copy(
              statusMessage = "Speaking beat ${idx + 1} of ${targets.size}…",
              beatStatus = it.beatStatus + (beat.id to BeatSpeechStatus.SPEAKING),
            )
          }
          val outcome = try {
            speakOne(beat)
          } catch (c: CancellationException) {
            throw c
          } catch (t: Throwable) {
            Result.failure(t)
          }
          outcome.fold(
            onSuccess = { wavPath ->
              clipRepository.attachBeatVoiceover(clip.id, beat.id, wavPath)
              edit(clip.id) { it.copy(done = it.done + 1, beatStatus = it.beatStatus - beat.id, beatReason = it.beatReason - beat.id) }
            },
            onFailure = { err ->
              val reason = err.message?.takeIf { it.isNotBlank() } ?: "The speech engine returned no audio."
              edit(clip.id) {
                it.copy(
                  done = it.done + 1,
                  beatStatus = it.beatStatus + (beat.id to BeatSpeechStatus.FAILED),
                  beatReason = it.beatReason + (beat.id to reason),
                )
              }
            },
          )
        }
      } catch (c: CancellationException) {
        edit(clip.id) { run ->
          val unfinished = run.beatStatus.filterValues { it == BeatSpeechStatus.QUEUED || it == BeatSpeechStatus.SPEAKING }.keys
          run.copy(
            beatStatus = run.beatStatus + unfinished.associateWith { BeatSpeechStatus.STOPPED },
            beatReason = run.beatReason + unfinished.associateWith { "Stopped before it was spoken." },
          )
        }
        throw c
      } finally {
        jobs.remove(clip.id)
        edit(clip.id) { it.copy(running = false, statusMessage = null, done = 0, total = 0) }
      }
    }
  }

  /** Loads the engine once and returns a function that speaks one beat into a WAV path. */
  private suspend fun prepare(
    clip: ClipProject,
    voice: NeuralVoiceOption,
    clonePath: String?,
    referenceWavPath: String?,
    preferredVoiceBundleId: String,
  ): Result<suspend (StoryBeat) -> Result<String>> = runCatching {
    if (voice == NeuralVoiceOption.SYSTEM_TTS) {
      return@runCatching { beat: StoryBeat ->
        ttsEngine.synthesizeScriptToWav(clipId = clip.id, script = beat.narration, beatId = beat.id).map { it.absolutePath }
      }
    }
    check(voice != NeuralVoiceOption.MING_3_0 || clonePath != null) { "Clone your voice first." }
    val backend = runCatching { settingsRepository.settings.first().preferredBackend }.getOrDefault(LlmBackend.GPU)
    val bundleId = withContext(Dispatchers.IO) {
      when (voice) {
        NeuralVoiceOption.MING_3_0 -> ModelHarnessRegistry.BUNDLE_MING_TTS
        else -> {
          val fromSettings = preferredVoiceBundleId.takeIf {
            it == ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B || it == ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT
          }
          when {
            fromSettings != null && harnessRegistry.inspectBundleOnDisk(fromSettings).ready -> fromSettings
            harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B).ready -> ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B
            harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT).ready -> ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT
            else -> ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B
          }
        }
      }
    }
    val state = audioGenEngine.state.value
    if (!state.isReady || state.activeBundleId != bundleId) {
      audioGenEngine.loadBundle(bundleId, backend).getOrThrow()
    }
    val speakerPath = if (voice == NeuralVoiceOption.MING_3_0) clonePath else referenceWavPath ?: clonePath
    val speak: suspend (StoryBeat) -> Result<String> = { beat ->
      audioGenEngine.synthesizeBeat(
        AudioSynthesisRequest(
          clipId = clip.id,
          beatId = beat.id,
          text = beat.narration,
          languageTag = "en",
          speakerEmbeddingPath = speakerPath,
          preferredAccelerator = backend,
        ),
      ).mapCatching { synthesis ->
        check(voice != NeuralVoiceOption.MING_3_0 || synthesis.usedClonedSpeaker) {
          "Your cloned voice was not used (${synthesis.speakerLabel})."
        }
        synthesis.wavPath
      }
    }
    speak
  }
}
