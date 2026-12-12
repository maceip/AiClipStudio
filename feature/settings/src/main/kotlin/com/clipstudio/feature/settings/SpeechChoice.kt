package com.clipstudio.feature.settings

import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.ml.harness.ModelHarnessRegistry

/**
 * The one saved speech choice.
 *
 * Settings and AI Models share this value: there is one engine and one voice bundle, and both
 * surfaces read and write the same record. Two copies would let the two screens disagree about
 * what the app speaks with, which is exactly what the story forbids.
 *
 * The bundle IDs are the stable references of [ModelHarnessRegistry]; they are compile-time
 * constants, so this file stays free of the runtime.
 */
data class SpeechChoice(
  val engine: SpeechEnginePreference,
  val bundleId: String,
) {
  /** True when this engine can speak with the voice the person saved. */
  val supportsSavedVoice: Boolean
    get() = engine == SpeechEnginePreference.MING_3_0

  /** The voice the engine speaks with. It is never swapped without saying so. */
  val voiceSource: VoiceSource
    get() = if (supportsSavedVoice) VoiceSource.SAVED_VOICE else VoiceSource.BUILT_IN

  companion object {
    /** The bundle ID of the Android system voice. */
    const val SYSTEM_TTS_BUNDLE_ID = "system-tts"

    /** The engine and the bundle belong together; a bundle always implies its engine. */
    fun of(engine: SpeechEnginePreference): SpeechChoice = when (engine) {
      SpeechEnginePreference.SYSTEM_TTS ->
        SpeechChoice(engine, SYSTEM_TTS_BUNDLE_ID)
      SpeechEnginePreference.MING_3_0 ->
        SpeechChoice(engine, ModelHarnessRegistry.BUNDLE_MING_TTS)
      SpeechEnginePreference.QWEN3_TTS ->
        SpeechChoice(engine, ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT)
    }

    /** The saved choice, read back from the stored settings. */
    fun of(settings: StudioSettings): SpeechChoice =
      SpeechChoice(settings.speechEngine, settings.selectedVoiceBundleId)

    /** The choice of a bundle, read back from the runtime. */
    fun ofBundle(bundleId: String): SpeechChoice? = when (bundleId) {
      SYSTEM_TTS_BUNDLE_ID -> of(SpeechEnginePreference.SYSTEM_TTS)
      ModelHarnessRegistry.BUNDLE_MING_TTS -> of(SpeechEnginePreference.MING_3_0)
      ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
      ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT,
      -> of(SpeechEnginePreference.QWEN3_TTS)
      else -> null
    }
  }
}

/** Which voice an engine speaks with. */
enum class VoiceSource {
  /** The voice the person recorded and saved. */
  SAVED_VOICE,

  /** The voice the engine ships with. */
  BUILT_IN,
}
