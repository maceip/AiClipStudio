package com.clipstudio.core.ml.audio

import com.clipstudio.core.model.AudioGenEngineState
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.AudioSynthesisResult
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.NeuralVoiceCapability
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * On-device Neural TTS Audio Generation harness bridging:
 *  - `litert-community/Ming-3.0-tts-0.5B` (4 pre-converted LiteRT `.tflite` graphs @ 44.1 kHz)
 *  - `litert-community/Qwen3-TTS-12Hz-0.6B-Base` (`.litertlm` via `libomni_runner.so` @ 24 kHz)
 *  - `Qwen/Qwen3-TTS-12Hz-1.7B-Base` (exported 4-subgraph + `speaker_encoder.tflite` voice cloning)
 */
interface AudioGenEngine {
  val state: StateFlow<AudioGenEngineState>

  suspend fun loadBundle(
    bundleId: String,
    accelerator: LlmBackend = LlmBackend.GPU,
  ): Result<Unit>

  /** Background warmup helper: loads [bundleId] only if no voice bundle is already loaded. */
  suspend fun preloadBundleIfUnloaded(
    bundleId: String,
    accelerator: LlmBackend = LlmBackend.GPU,
  ): Result<Unit> =
    if (state.value.isReady || state.value.isLoading) Result.success(Unit) else loadBundle(bundleId, accelerator)

  suspend fun enrollVoiceReference(
    referenceWavPath: String,
    referenceTranscript: String = "",
    profileId: String = "default_voice",
  ): Result<File>

  suspend fun synthesizeBeat(request: AudioSynthesisRequest): Result<AudioSynthesisResult>

  fun hasNeuralSpeakerEncoder(): Boolean = false

  fun cancelSynthesis() {}

  fun activeCapabilityFor(
    bundleId: String? = state.value.activeBundleId,
    languageTag: String = "en",
  ): NeuralVoiceCapability = NeuralVoiceCapability(
    speakerEncoderPresent = hasNeuralSpeakerEncoder(),
  )

  suspend fun unload()
}
