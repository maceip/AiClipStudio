package com.clipstudio.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.media.audio.VoiceRecorderState
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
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
  voiceRefWavPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/ref_44k.wav",
  voiceSpeakerBinPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/ming_voice.bin",
  voiceRefTranscript = CloneStudioUiState.READ_ALOUD_SENTENCE,
  voiceRefDurationMs = 7_800L,
  voiceUsesNeuralEncoder = true,
  avatarPortraitPngPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/cropped_256.png",
  avatarFRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/f_ref.bin",
  avatarMRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/m_ref.bin",
  avatarCRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/c_ref.bin",
  avatarFaceDetected = true,
)

/** A flat placeholder portrait, so the previews show the shape of the state and nothing else. */
private fun samplePortraitBitmap(): Bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { bmp ->
  val canvas = Canvas(bmp)
  val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  paint.color = AndroidColor.rgb(120, 132, 140)
  canvas.drawRect(0f, 0f, 256f, 256f, paint)
  paint.color = AndroidColor.rgb(196, 178, 160)
  canvas.drawCircle(128f, 104f, 52f, paint)
  canvas.drawOval(56f, 168f, 200f, 320f, paint)
}

@Composable
private fun CreatorSetupPreview(state: CloneStudioUiState) {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    CloneStudioScreenContent(uiState = state)
  }
}

@Preview(
  name = "Creator setup — 009 Record a voice sample",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CreatorSetupVoiceSamplePreview() {
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.VOICE,
      step = CreatorSetupStep.VOICE_SAMPLE,
      cloneProfile = sampleCloneProfile(),
    ),
  )
}

@Preview(
  name = "Creator setup — 010 Hear the room",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CreatorSetupRecordingPreview() {
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.VOICE,
      step = CreatorSetupStep.RECORDING,
      cloneProfile = sampleCloneProfile(),
      recorderState = VoiceRecorderState(
        isRecording = true,
        elapsedMs = 3_400L,
        currentAmplitude = 0.62f,
        peakHoldAmplitude = 0.81f,
        currentDb = -11.2f,
        waveformHistory = List(48) { idx -> if (idx % 3 == 0) 0.55f else 0.24f },
      ),
    ),
  )
}

@Preview(
  name = "Creator setup — 011 Name and save the voice",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CreatorSetupNameAndSavePreview() {
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.VOICE,
      step = CreatorSetupStep.NAME_AND_SAVE,
      cloneProfile = sampleCloneProfile(),
      voiceName = "Maya Chen",
      stagedVoiceWavPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/take.wav",
      stagedVoiceDurationMs = 6_400L,
      voiceTransferStep = AssetTransferStep.SELECTED,
    ),
  )
}

@Preview(
  name = "Creator setup — 012 Choose a portrait",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CreatorSetupChoosePortraitPreview() {
  val portrait = remember { samplePortraitBitmap() }
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.AVATAR,
      step = CreatorSetupStep.CHOOSE_PORTRAIT,
      cloneProfile = sampleCloneProfile(),
      savedPortrait = portrait,
    ),
  )
}

@Preview(
  name = "Creator setup — 013 Take one photo",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CreatorSetupCameraPreview() {
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.AVATAR,
      step = CreatorSetupStep.CAMERA,
      cloneProfile = sampleCloneProfile(),
      isCameraActive = true,
    ),
  )
}

@Preview(
  name = "Creator setup — 014 Check the face",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CreatorSetupCropPreview() {
  val portrait = remember { samplePortraitBitmap() }
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.AVATAR,
      step = CreatorSetupStep.CROP,
      cloneProfile = sampleCloneProfile(),
      portraitPreview = portrait,
      portraitSource = portrait,
      portraitBaseFrame = PortraitFrame(0, 0, 256, 256),
      portraitFrame = PortraitFrame(0, 0, 256, 256),
      faceDetected = true,
      portraitTransferStep = AssetTransferStep.SELECTED,
    ),
  )
}

@Preview(
  name = "Creator setup — 015 Check the pairing",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CreatorSetupAuditionPreview() {
  val portrait = remember { samplePortraitBitmap() }
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.AVATAR,
      step = CreatorSetupStep.AUDITION,
      cloneProfile = sampleCloneProfile(),
      savedPortrait = portrait,
      setupClipId = "clip-solar",
      setupReturnLabel = "Return to your script",
      creatorVersion = CreatorVersionRef.create(
        profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
        voiceRefWavPath = sampleCloneProfile().voiceRefWavPath,
        portraitPngPath = sampleCloneProfile().avatarPortraitPngPath,
        createdAtMs = 1_700_000_000_000L,
      ),
      projectCreatorVersionId = "creator_default@1700000000000",
      auditionOperation = OperationRecord(
        id = "audition-3",
        targetRevision = "3",
        phase = OperationPhase.READY,
        verb = "Building the sample…",
        message = "Sample ready.",
      ),
    ),
  )
}

@Preview(
  name = "Video Clone Studio — Editor Sheet Screen",
  widthDp = 412,
  heightDp = 1040,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun AvatarPreviewScreenDittoPreview() {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    val clip = StudioSeedCatalog.starterClips().first()
    val state = AvatarPreviewUiState(
      clip = clip,
      selectedAccelerator = AvatarAccelerator.GPU,
      enrolledCropBitmap = null,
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
  backgroundColor = 0xFF090A0B,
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
      audioEngineState = com.clipstudio.core.model.AudioGenEngineState(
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

/**
 * The old preview names.
 *
 * The editor preview render test still asks for these two states. They now show the creator
 * setup states that replaced them.
 */
@Preview(
  name = "Clone Studio — Voice Clone Tab",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CloneStudioVoicePreview() {
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.VOICE,
      step = CreatorSetupStep.VOICE_SAMPLE,
      cloneProfile = sampleCloneProfile(),
    ),
  )
}

@Preview(
  name = "Clone Studio — Video Clone Tab",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF090A0B,
)
@Composable
fun CloneStudioVideoPreview() {
  val portrait = remember { samplePortraitBitmap() }
  CreatorSetupPreview(
    CloneStudioUiState(
      selectedTab = CloneStudioTab.AVATAR,
      step = CreatorSetupStep.CHOOSE_PORTRAIT,
      cloneProfile = sampleCloneProfile(),
      savedPortrait = portrait,
    ),
  )
}
