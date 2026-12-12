package com.clipstudio.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ModelModality(val label: String) {
  TEXT_LLM("Text Gen (LLM)"),
  AUDIO_TTS("Audio Gen (TTS)"),
  VIDEO_AVATAR("Video Gen (Avatar)"),
}

@Serializable
enum class ModelLifecycleStage {
  SINGLE_BUNDLE,
  ENROLLMENT,
  RUNTIME,
}

@Serializable
data class ModelArtifactFile(
  val id: String,
  val localRelPath: String,
  val url: String,
  val sizeBytes: Long,
  val sha256: String,
  val downloadByDefault: Boolean = true,
  val stage: ModelLifecycleStage = ModelLifecycleStage.SINGLE_BUNDLE,
  val preferredBackend: LlmBackend = LlmBackend.GPU,
)

@Serializable
data class ModelBundleSpec(
  val id: String,
  val displayName: String,
  val modality: ModelModality,
  val repoId: String,
  val license: String,
  val preferredBackend: LlmBackend,
  val files: List<ModelArtifactFile>,
  val runnableOnDevice: Boolean = true,
) {
  val defaultFiles: List<ModelArtifactFile>
    get() = files.filter { it.downloadByDefault }

  val defaultTotalBytes: Long
    get() = defaultFiles.sumOf { it.sizeBytes }
}

@Serializable
data class BundleDiskStatus(
  val bundleId: String,
  val rootPath: String,
  val ready: Boolean,
  val presentFiles: Int,
  val totalFiles: Int,
  val missingFiles: List<String>,
  val presentBytes: Long,
  val totalBytes: Long,
)

@Serializable
enum class ActivePipelinePhase {
  IDLE,
  TEXT_GEN,
  VOICE_ENROLLMENT,
  AUDIO_TTS_SYNTH,
  AVATAR_ENROLLMENT,
  VIDEO_AVATAR_RENDER,
}

@Serializable
data class AudioSynthesisRequest(
  val clipId: String,
  val beatId: String? = null,
  val text: String,
  val languageTag: String = "en",
  val speakerEmbeddingPath: String? = null,
  val preferredAccelerator: LlmBackend = LlmBackend.GPU,
)

@Serializable
data class NeuralVoiceCapability(
  val supportsZeroShotCloning: Boolean = false,
  val builtInSpeakerLabel: String? = null,
  val speakerEncoderPresent: Boolean = false,
)

@Serializable
data class AudioSynthesisResult(
  val wavPath: String,
  val sampleRateHz: Int,
  val durationMs: Long,
  val modelBundleId: String,
  val backendUsed: LlmBackend,
  val inferenceTimeMs: Long,
  val usedClonedSpeaker: Boolean = false,
  val speakerLabel: String? = null,
)

@Serializable
data class AudioGenEngineState(
  val isReady: Boolean = false,
  val isLoading: Boolean = false,
  val isSynthesizing: Boolean = false,
  val activeBundleId: String? = null,
  val backend: LlmBackend = LlmBackend.GPU,
  val sampleRateHz: Int = 44_100,
  val enrolledSpeakerPath: String? = null,
  val lastError: String? = null,
  /** Fraction (0..1) of the voice-clone encoding done; null when not cloning. */
  val voiceEnrollProgress: Float? = null,
  val activeCapability: NeuralVoiceCapability = NeuralVoiceCapability(),
)

@Serializable
data class AvatarEnrollmentProfile(
  val profileId: String,
  val fRefPath: String,
  val mRefPath: String,
  val cRefPath: String,
  val sourceWidth: Int = 256,
  val sourceHeight: Int = 256,
  val portraitPngPath: String? = null,
)

@Serializable
data class CreatorCloneProfile(
  val voiceProfileId: String = DEFAULT_PROFILE_ID,
  val voiceDisplayName: String = "My Voice Clone",
  val voiceRefWavPath: String? = null,
  val voiceSpeakerBinPath: String? = null,
  val voiceRefTranscript: String = "",
  val voiceRefDurationMs: Long = 0L,
  val voiceUsesNeuralEncoder: Boolean = false,
  val voiceEnrolledAtMs: Long = 0L,
  val avatarProfileId: String = DEFAULT_PROFILE_ID,
  val avatarDisplayName: String = "My Video Clone",
  val avatarPortraitPngPath: String? = null,
  val avatarFRefPath: String? = null,
  val avatarMRefPath: String? = null,
  val avatarCRefPath: String? = null,
  val avatarFaceDetected: Boolean = false,
  val avatarEnrolledAtMs: Long = 0L,
) {
  val hasVoiceClone: Boolean
    // Only a voice encoded for the speech model (ming_voice.bin) is a clone; older builds saved
    // other files under this field that no model can use.
    get() = !voiceRefWavPath.isNullOrBlank() && voiceSpeakerBinPath?.endsWith("/ming_voice.bin") == true

  val hasVideoClone: Boolean
    get() = !avatarFRefPath.isNullOrBlank() && !avatarMRefPath.isNullOrBlank()

  companion object {
    const val DEFAULT_PROFILE_ID = "creator_default"
  }
}

@Serializable
enum class DittoSubgraphSlot(
  val fileName: String,
  val stage: ModelLifecycleStage,
  val defaultAccelerator: AvatarAccelerator,
) {
  APPEARANCE_EXTRACTOR("appearance_extractor.tflite", ModelLifecycleStage.ENROLLMENT, AvatarAccelerator.GPU),
  MOTION_EXTRACTOR("motion_extractor.tflite", ModelLifecycleStage.ENROLLMENT, AvatarAccelerator.GPU),
  HUBERT_STREAMING("hubert_streaming.tflite", ModelLifecycleStage.RUNTIME, AvatarAccelerator.CPU),
  LMDM_STEP("lmdm_step.tflite", ModelLifecycleStage.RUNTIME, AvatarAccelerator.GPU),
  WARP_NETWORK("warp_network_2d_sliced.tflite", ModelLifecycleStage.RUNTIME, AvatarAccelerator.CPU),
  DECODER_STITCH("decoder_stitch.tflite", ModelLifecycleStage.RUNTIME, AvatarAccelerator.GPU),
}

@Serializable
data class DittoSubgraphStatus(
  val slot: DittoSubgraphSlot,
  val presentOnDisk: Boolean,
  val loaded: Boolean,
  val activeAccelerator: AvatarAccelerator = slot.defaultAccelerator,
  val lastError: String? = null,
)

@Serializable
data class VideoAvatarHarnessState(
  val isEnrollmentLoaded: Boolean = false,
  val isRuntimeLoaded: Boolean = false,
  val isLoading: Boolean = false,
  val activeProfileId: String? = null,
  val subgraphs: List<DittoSubgraphStatus> = emptyList(),
  val lastFrameTimeMs: Float = 0f,
  val lastError: String? = null,
)

@Serializable
enum class PlayAiPackStatus {
  UNKNOWN,
  NOT_INSTALLED,
  PENDING,
  WAITING_FOR_WIFI,
  REQUIRES_USER_CONFIRMATION,
  DOWNLOADING,
  TRANSFERRING,
  COMPLETED,
  FAILED,
  CANCELED,
}

@Serializable
data class PlayAiPackState(
  val packName: String,
  val displayName: String,
  val modality: ModelModality,
  val status: PlayAiPackStatus = PlayAiPackStatus.UNKNOWN,
  val bytesDownloaded: Long = 0L,
  val totalBytesToDownload: Long = 0L,
  val transferProgressPercent: Int = 0,
  val assetsPath: String? = null,
  val errorCode: Int = 0,
)
