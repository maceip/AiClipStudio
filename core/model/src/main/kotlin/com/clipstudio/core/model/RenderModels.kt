package com.clipstudio.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class RenderStatus(val label: String) {
  QUEUED("Queued"),
  RUNNING("Rendering"),
  COMPLETED("Completed"),
  FAILED("Failed"),
  CANCELLED("Cancelled"),
}

@Serializable
enum class ExportResolution(val label: String, val width: Int, val height: Int) {
  HD_1080_VERTICAL("1080×1920 (9:16)", 1080, 1920),
  HD_1080_LANDSCAPE("1920×1080 (16:9)", 1920, 1080),
  SQUARE_1080("1080×1080 (1:1)", 1080, 1080),
}

@Serializable
enum class ExportFrameRate(val fps: Int, val label: String) {
  FPS_30(30, "30 fps"),
  FPS_60(60, "60 fps"),
}

@Serializable
data class RenderJob(
  val id: String,
  val clipId: String,
  val clipTitle: String,
  val workRequestId: String? = null,
  val status: RenderStatus = RenderStatus.QUEUED,
  val progressPercent: Int = 0,
  val resolution: ExportResolution = ExportResolution.HD_1080_VERTICAL,
  val frameRate: ExportFrameRate = ExportFrameRate.FPS_30,
  val outputPath: String? = null,
  val errorMessage: String? = null,
  val createdAtEpochMs: Long = System.currentTimeMillis(),
  val playbackSpeed: Float = 1.0f,
)

@Serializable
enum class ThemeMode(val label: String) {
  SYSTEM("System"),
  LIGHT("Light"),
  DARK("Dark"),
}

@Serializable
enum class MotionPreference(val label: String) {
  EXPRESSIVE("Expressive"),
  CALM("Calm"),
  REDUCED("Reduced"),
}

@Serializable
enum class SpeechEnginePreference(val label: String) {
  SYSTEM_TTS("System TTS"),
  MING_3_0("Ming 3.0"),
  QWEN3_TTS("Qwen3 TTS"),
}

@Serializable
data class StudioSettings(
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val dynamicColorEnabled: Boolean = false,
  val motionPreference: MotionPreference = MotionPreference.EXPRESSIVE,
  val preferredBackend: LlmBackend = LlmBackend.GPU,
  val defaultResolution: ExportResolution = ExportResolution.HD_1080_VERTICAL,
  val defaultFrameRate: ExportFrameRate = ExportFrameRate.FPS_30,
  val autoCaptionsEnabled: Boolean = true,
  val burnInLowerThird: Boolean = true,
  val speechEngine: SpeechEnginePreference = SpeechEnginePreference.MING_3_0,
  val selectedVoiceBundleId: String = "audio-tts-ming",
)
