package com.clipstudio.feature.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.media.audio.VoiceRecorderState
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AudioGenEngineState
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.core.model.VideoAvatarHarnessState

private fun sampleBundleStatus(bundleId: String, files: Int): BundleDiskStatus = BundleDiskStatus(
  bundleId = bundleId,
  rootPath = "/data/user/0/com.clipstudio/files/models/$bundleId",
  ready = true,
  presentFiles = files,
  totalFiles = files,
  missingFiles = emptyList(),
  presentBytes = 1_200_000_000L,
  totalBytes = 1_200_000_000L,
)

private fun sampleCloneProfile(): CreatorCloneProfile = CreatorCloneProfile(
  voiceRefWavPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/ref_24k.wav",
  voiceSpeakerBinPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/speaker_xvec.bin",
  voiceRefTranscript = CloneStudioUiState.DEFAULT_CALIBRATION_SCRIPT,
  voiceRefDurationMs = 7_800L,
  voiceUsesNeuralEncoder = false,
  avatarPortraitPngPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/cropped_256.png",
  avatarFRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/f_ref.bin",
  avatarMRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/m_ref.bin",
  avatarCRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/c_ref.bin",
  avatarFaceDetected = true,
)

@Preview(
  name = "Clone Studio — Voice Clone Tab",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun CloneStudioVoicePreview() {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    val state = CloneStudioUiState(
      selectedTab = CloneStudioTab.VOICE,
      cloneProfile = sampleCloneProfile(),
      recorderState = VoiceRecorderState(
        elapsedMs = 7_800L,
        currentAmplitude = 0.42f,
        peakHoldAmplitude = 0.68f,
        currentDb = -12.4f,
        waveformHistory = List(48) { idx -> if (idx % 3 == 0) 0.55f else 0.24f },
      ),
      audioEngineState = AudioGenEngineState(
        isReady = true,
        activeBundleId = ModelHarnessRegistry.BUNDLE_MING_TTS,
        backend = LlmBackend.GPU,
        sampleRateHz = 44_100,
      ),
      bundleReadiness = mapOf(
        NeuralVoiceOption.MING_3_0 to sampleBundleStatus(ModelHarnessRegistry.BUNDLE_MING_TTS, 15),
        NeuralVoiceOption.QWEN3_TTS to sampleBundleStatus(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B, 1),
      ),
      stagedVoiceWavPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/ref_24k.wav",
      voiceStatusMessage = "Voice sample saved (7.8s) — ready for clips & Ditto driving!",
    )
    CloneStudioScreenContent(
      uiState = state,
      onSelectTab = {},
      onOpenModelManager = {},
      onOpenSpark = {},
      onOpenSettings = {},
      onToggleRecordVoice = {},
      onTogglePauseRecord = {},
      onImportWav = {},
      onPlayAudioPath = {},
      onTranscriptChange = {},
      onSaveVoiceClone = {},
      onClearVoiceClone = {},
      onSelectVoiceEngine = {},
      onTestPhraseChange = {},
      onSynthesizeAndPlayTest = {},
      onToggleCamera = {},
      onCaptureSelfie = {},
      onPickPhoto = {},
      onSelectAccelerator = {},
      onEnrollVideoClone = {},
      onClearVideoClone = {},
      onToggleTalkingPreview = {},
      cameraViewContent = {},
    )
  }
}

@Preview(
  name = "Clone Studio — Video Clone Tab",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun CloneStudioVideoPreview() {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    val anchor = PortraitCropper.createAnchorPortraitSample()
    val cropped = PortraitCropper.cropPortrait256(anchor)
    anchor.recycle()
    val state = CloneStudioUiState(
      selectedTab = CloneStudioTab.VIDEO,
      cloneProfile = sampleCloneProfile(),
      lastSynthesizedTestWavPath = "/data/user/0/com.clipstudio/files/tts/test_preview.wav",
      dittoState = VideoAvatarHarnessState(
        isRuntimeLoaded = false,
        activeProfileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
        subgraphs = DittoSubgraphSlot.entries.map {
          DittoSubgraphStatus(slot = it, presentOnDisk = true, loaded = false)
        },
      ),
      dittoBundleStatus = sampleBundleStatus(ModelHarnessRegistry.BUNDLE_DITTO_LITERT, 6),
      portraitCropBitmap = cropped,
      faceDetectedInCrop = true,
      avatarStatusMessage = "Video Clone enrolled! Ready for live talking previews & MP4 export.",
    )
    CloneStudioScreenContent(
      uiState = state,
      onSelectTab = {},
      onOpenModelManager = {},
      onOpenSpark = {},
      onOpenSettings = {},
      onToggleRecordVoice = {},
      onTogglePauseRecord = {},
      onImportWav = {},
      onPlayAudioPath = {},
      onTranscriptChange = {},
      onSaveVoiceClone = {},
      onClearVoiceClone = {},
      onSelectVoiceEngine = {},
      onTestPhraseChange = {},
      onSynthesizeAndPlayTest = {},
      onToggleCamera = {},
      onCaptureSelfie = {},
      onPickPhoto = {},
      onSelectAccelerator = {},
      onEnrollVideoClone = {},
      onClearVideoClone = {},
      onToggleTalkingPreview = {},
      cameraViewContent = {},
    )
  }
}

@Preview(
  name = "Video Clone Studio — Editor Sheet Screen",
  widthDp = 412,
  heightDp = 1040,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun AvatarPreviewScreenDittoPreview() {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    val clip = StudioSeedCatalog.starterClips().first()
    val anchor = PortraitCropper.createAnchorPortraitSample(clip.avatarStyle)
    val cropped = PortraitCropper.cropPortrait256(anchor)
    anchor.recycle()
    val state = AvatarPreviewUiState(
      clip = clip,
      selectedAccelerator = AvatarAccelerator.GPU,
      enrolledCropBitmap = cropped,
      enrolledProfile = AvatarEnrollmentProfile(
        profileId = clip.id,
        fRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/f_ref.bin",
        mRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/m_ref.bin",
        cRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/c_ref.bin",
      ),
      lastCropFaceDetected = true,
      selectedBeatId = clip.beats.first().id,
      scriptWords = clip.beats.first().narration.split(" "),
      dittoState = VideoAvatarHarnessState(
        subgraphs = DittoSubgraphSlot.entries.map {
          DittoSubgraphStatus(slot = it, presentOnDisk = true, loaded = false)
        },
      ),
      dittoBundleStatus = sampleBundleStatus(ModelHarnessRegistry.BUNDLE_DITTO_LITERT, 6),
      dittoStatusMessage = "Enrolled Video Clone (Face locked) — tap Animate Beat!",
    )
    AvatarPreviewScreenContent(
      uiState = state,
      onBack = {},
    )
  }
}

@Preview(
  name = "Voice Booth — Per-Beat Studio",
  widthDp = 412,
  heightDp = 980,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun VoiceRecordScreenCleanPreview() {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    val clip = StudioSeedCatalog.starterClips().first()
    val state = VoiceRecordUiState(
      clip = clip,
      selectedBeatId = clip.beats.first().id,
      recorderState = VoiceRecorderState(
        elapsedMs = 4_200L,
        currentAmplitude = 0.38f,
        peakHoldAmplitude = 0.62f,
        currentDb = -14.2f,
        waveformHistory = List(48) { idx -> if (idx % 2 == 0) 0.45f else 0.22f },
      ),
      selectedVoice = NeuralVoiceOption.MING_3_0,
      audioEngineState = AudioGenEngineState(
        isReady = true,
        activeBundleId = ModelHarnessRegistry.BUNDLE_MING_TTS,
        backend = LlmBackend.GPU,
        sampleRateHz = 44_100,
      ),
      bundleReadiness = mapOf(
        NeuralVoiceOption.MING_3_0 to sampleBundleStatus(ModelHarnessRegistry.BUNDLE_MING_TTS, 15),
        NeuralVoiceOption.QWEN3_TTS to sampleBundleStatus(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B, 1),
      ),
      creatorCloneProfile = sampleCloneProfile(),
    )
    VoiceRecordScreenContent(
      uiState = state,
      onBack = {},
    )
  }
}
