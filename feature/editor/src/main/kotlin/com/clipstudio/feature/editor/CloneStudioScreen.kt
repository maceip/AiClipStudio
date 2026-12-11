package com.clipstudio.feature.editor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StatusPill
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.WaveformVisualizer
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.audio.VoiceRecorderEngine
import com.clipstudio.core.media.audio.VoiceRecorderState
import com.clipstudio.core.media.camera.CameraCaptureSession
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.DittoAvatarHarness
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.AudioGenEngineState
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.VideoAvatarHarnessState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import javax.inject.Inject

enum class CloneStudioTab(val label: String) {
  VOICE("1. Voice Clone"),
  VIDEO("2. Video Clone"),
}

data class CloneStudioUiState(
  val selectedTab: CloneStudioTab = CloneStudioTab.VOICE,
  val cloneProfile: CreatorCloneProfile = CreatorCloneProfile(),
  val recorderState: VoiceRecorderState = VoiceRecorderState(),
  val audioEngineState: AudioGenEngineState = AudioGenEngineState(),
  val hasNeuralSpeakerEncoder: Boolean = false,
  val bundleReadiness: Map<NeuralVoiceOption, BundleDiskStatus?> = emptyMap(),
  val selectedVoiceEngine: NeuralVoiceOption = NeuralVoiceOption.MING_3_0,
  val calibrationTranscript: String = DEFAULT_CALIBRATION_SCRIPT,
  val stagedVoiceWavPath: String? = null,
  val testPhrase: String = DEFAULT_TEST_PHRASE,
  val lastSynthesizedTestWavPath: String? = null,
  val isEnrollingVoice: Boolean = false,
  val isSynthesizingTest: Boolean = false,
  val voiceStatusMessage: String? = null,
  val voiceCloneProgress: Float? = null,
  /** Cloning model files not on this phone; checked before the user is asked to record. */
  val missingVoiceCloneFiles: List<String> = emptyList(),
  // Video clone state
  val dittoState: VideoAvatarHarnessState = VideoAvatarHarnessState(),
  val dittoBundleStatus: BundleDiskStatus? = null,
  val activePhase: ActivePipelinePhase = ActivePipelinePhase.IDLE,
  val selectedAccelerator: AvatarAccelerator = AvatarAccelerator.GPU,
  val isCameraActive: Boolean = false,
  val isCapturingSelfie: Boolean = false,
  val isEnrollingAvatar: Boolean = false,
  val isPreviewingTalkingAvatar: Boolean = false,
  val portraitCropBitmap: Bitmap? = null,
  val drivenAvatarBitmap: Bitmap? = null,
  val faceDetectedInCrop: Boolean? = null,
  val avatarStatusMessage: String? = null,
  val voiceError: String? = null,
  val avatarError: String? = null,
  /** The creator asked for a different photo; the current avatar stays until a new one is built. */
  val isReplacingAvatar: Boolean = false,
) {
  /** A voice counts as cloned only once it has been encoded for the speech model. */
  val isVoiceCloned: Boolean
    get() = cloneProfile.hasVoiceClone && cloneProfile.voiceUsesNeuralEncoder

  val activeVoiceSamplePath: String?
    get() = stagedVoiceWavPath?.takeIf { it.isNotBlank() }
      ?: cloneProfile.voiceRefWavPath?.takeIf { it.isNotBlank() }

  val driveableAudioPath: String?
    get() = lastSynthesizedTestWavPath?.takeIf { it.isNotBlank() }
      ?: cloneProfile.voiceRefWavPath?.takeIf { it.isNotBlank() }
      ?: stagedVoiceWavPath?.takeIf { it.isNotBlank() }

  companion object {
    const val MIN_SAMPLE_MS = 4_000L
    const val MAX_SAMPLE_MS = 10_000L
    const val DEFAULT_CALIBRATION_SCRIPT =
      "Hi, I am recording my studio voice sample for AiClipStudio. Clear pacing and steady breath capture my natural tone cleanly."
    const val DEFAULT_TEST_PHRASE =
      "Breaking tonight: night commuter trains now run one hundred percent on banked midday solar energy."
  }
}

@HiltViewModel
class CloneStudioViewModel @Inject constructor(
  @ApplicationContext private val appContext: Context,
  private val creatorCloneStore: CreatorCloneStore,
  private val voiceRecorder: VoiceRecorderEngine,
  private val ttsEngine: OnDeviceTtsEngine,
  private val audioGenEngine: AudioGenEngine,
  private val dittoHarness: DittoAvatarHarness,
  private val harnessRegistry: ModelHarnessRegistry,
  private val memoryOrchestrator: MemoryBudgetOrchestrator,
) : ViewModel() {

  private val _uiState = MutableStateFlow(CloneStudioUiState())
  val uiState: StateFlow<CloneStudioUiState> = _uiState.asStateFlow()

  private var lastHandledRecordedPath: String? = null
  private var lastLoadedPortraitPath: String? = null
  private var previewLoopJob: Job? = null

  init {
    refreshHardwareReadiness()
    viewModelScope.launch {
      combine(
        creatorCloneStore.profile,
        voiceRecorder.state,
        audioGenEngine.state,
        dittoHarness.state,
        memoryOrchestrator.phase,
      ) { profile, rec, audioState, dittoState, phase ->
        listOf(profile, rec, audioState, dittoState, phase)
      }.collect { tuple ->
        val profile = tuple[0] as CreatorCloneProfile
        val rec = tuple[1] as VoiceRecorderState
        val audioState = tuple[2] as AudioGenEngineState
        val dittoState = tuple[3] as VideoAvatarHarnessState
        val phase = tuple[4] as ActivePipelinePhase

        val finishedTake = rec.lastRecordedTake
        val stagedFromRecorder = if (
          finishedTake != null &&
          !rec.isRecording &&
          finishedTake.clipId == VOICE_CLONE_CLIP_ID &&
          finishedTake.filePath != lastHandledRecordedPath
        ) {
          lastHandledRecordedPath = finishedTake.filePath
          finishedTake.filePath
        } else {
          null
        }

        val enrolledPortraitPath = profile.avatarPortraitPngPath?.takeIf { File(it).isFile }
        val loadedPortrait = if (
          enrolledPortraitPath != null &&
          enrolledPortraitPath != lastLoadedPortraitPath &&
          _uiState.value.portraitCropBitmap == null
        ) {
          lastLoadedPortraitPath = enrolledPortraitPath
          withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(enrolledPortraitPath) }.getOrNull()
          }
        } else {
          null
        }

        if (rec.isRecording && rec.elapsedMs >= CloneStudioUiState.MAX_SAMPLE_MS) {
          voiceRecorder.stopRecording()
        }

        _uiState.update { current ->
          current.copy(
            cloneProfile = profile,
            recorderState = rec,
            audioEngineState = audioState,
            voiceCloneProgress = audioState.voiceEnrollProgress,
            dittoState = dittoState,
            activePhase = phase,
            stagedVoiceWavPath = stagedFromRecorder ?: current.stagedVoiceWavPath ?: profile.voiceRefWavPath,
            calibrationTranscript = if (
              current.calibrationTranscript == CloneStudioUiState.DEFAULT_CALIBRATION_SCRIPT &&
              profile.voiceRefTranscript.isNotBlank()
            ) {
              profile.voiceRefTranscript
            } else {
              current.calibrationTranscript
            },
            portraitCropBitmap = loadedPortrait ?: current.portraitCropBitmap,
            faceDetectedInCrop = if (loadedPortrait != null) profile.avatarFaceDetected else current.faceDetectedInCrop,
          )
        }
        if (stagedFromRecorder != null) {
          saveVoiceClone()
        }
      }
    }
  }

  fun refreshHardwareReadiness() {
    viewModelScope.launch {
      val (readiness, dittoBundle, subgraphs, hasEncoder) = withContext(Dispatchers.IO) {
        val voiceMap = NeuralVoiceOption.entries.associateWith { option ->
          val bundleId = when (option) {
            NeuralVoiceOption.SYSTEM_TTS -> null
            NeuralVoiceOption.MING_3_0 -> ModelHarnessRegistry.BUNDLE_MING_TTS
            NeuralVoiceOption.QWEN3_TTS -> {
              if (harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B).ready) {
                ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B
              } else {
                ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT
              }
            }
          }
          bundleId?.let { harnessRegistry.inspectBundleOnDisk(it) }
        }
        val ditto = harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_DITTO_LITERT)
        val subs = dittoHarness.inspectSubgraphs()
        val enc = audioGenEngine.hasNeuralSpeakerEncoder()
        listOf(voiceMap, ditto, subs, enc)
      }
      @Suppress("UNCHECKED_CAST")
      val voiceMap = readiness as Map<NeuralVoiceOption, BundleDiskStatus?>
      val dittoStatus = dittoBundle as BundleDiskStatus
      val encoderPresent = hasEncoder as Boolean
      _uiState.update { current ->
        current.copy(
          bundleReadiness = voiceMap,
          dittoBundleStatus = dittoStatus,
          hasNeuralSpeakerEncoder = encoderPresent,
          missingVoiceCloneFiles = if (encoderPresent) emptyList() else listOf("voice cloning model"),
        )
      }
    }
  }

  fun selectTab(tab: CloneStudioTab) {
    _uiState.update { it.copy(selectedTab = tab) }
  }

  fun selectTabByIndex(index: Int) {
    val tab = if (index == 1) CloneStudioTab.VIDEO else CloneStudioTab.VOICE
    _uiState.update { it.copy(selectedTab = tab) }
  }

  fun updateTranscript(text: String) {
    _uiState.update { it.copy(calibrationTranscript = text) }
  }

  fun updateTestPhrase(text: String) {
    _uiState.update { it.copy(testPhrase = text) }
  }

  fun selectVoiceEngine(option: NeuralVoiceOption) {
    _uiState.update { it.copy(selectedVoiceEngine = option) }
  }

  fun startOrStopVoiceSampleRecording() {
    val rec = _uiState.value.recorderState
    if (rec.isRecording) {
      voiceRecorder.stopRecording()
    } else {
      voiceRecorder.stopPreview()
      voiceRecorder.startRecording(clipId = VOICE_CLONE_CLIP_ID, beatId = "calibration")
      _uiState.update { it.copy(voiceStatusMessage = null, voiceError = null) }
    }
  }

  fun togglePauseResumeRecording() {
    val rec = _uiState.value.recorderState
    if (!rec.isRecording) return
    if (rec.isPaused) {
      voiceRecorder.resumeRecording()
      _uiState.update { it.copy(voiceStatusMessage = "Resumed voice sample recording") }
    } else {
      voiceRecorder.pauseRecording()
      _uiState.update { it.copy(voiceStatusMessage = "Recording paused") }
    }
  }

  fun importVoiceWavUri(uri: Uri) {
    viewModelScope.launch {
      _uiState.update { it.copy(voiceStatusMessage = "Reading selected audio file…") }
      val outcome = withContext(Dispatchers.IO) {
        runCatching {
          val dir = File(appContext.filesDir, "enrollments/voice/${CreatorCloneProfile.DEFAULT_PROFILE_ID}").apply {
            mkdirs()
          }
          val dest = File(dir, "imported_sample_${System.currentTimeMillis()}.wav")
          appContext.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { out -> input.copyTo(out) }
          } ?: error("Unable to open selected audio URI")
          val decoded = PcmAudioResampler.parsePcm16MonoWav(dest)
          require(decoded.durationMs >= 400L) {
            "Audio clip is too short (${decoded.durationMs} ms). Please pick at least 2 seconds of clear speech."
          }
          dest to decoded.durationMs
        }
      }
      outcome.onSuccess { (dest, durationMs) ->
        _uiState.update {
          it.copy(
            stagedVoiceWavPath = dest.absolutePath,
            voiceStatusMessage = "Imported WAV (${String.format(Locale.US, "%.1f", durationMs / 1000f)}s) — tap Save Voice Clone.",
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            voiceStatusMessage = err.message ?: "Selected file must be an uncompressed 16-bit PCM WAV file.",
          )
        }
      }
    }
  }

  fun togglePlayback(path: String?) {
    if (path.isNullOrBlank()) return
    voiceRecorder.togglePreviewPlayback(path)
  }

  fun saveVoiceClone() {
    val wavPath = _uiState.value.activeVoiceSamplePath
    if (wavPath.isNullOrBlank() || !File(wavPath).isFile) return
    val transcript = _uiState.value.calibrationTranscript.trim()
    viewModelScope.launch {
      val sampleMs = withContext(Dispatchers.IO) {
        runCatching { PcmAudioResampler.parsePcm16MonoWav(File(wavPath)).durationMs }.getOrDefault(0L)
      }
      if (sampleMs < CloneStudioUiState.MIN_SAMPLE_MS) {
        _uiState.update {
          it.copy(
            stagedVoiceWavPath = null,
            voiceError = "That was only ${formatSeconds(sampleMs)}. Read the whole sentence — at least " +
              "${CloneStudioUiState.MIN_SAMPLE_MS / 1000} seconds.",
          )
        }
        return@launch
      }
      _uiState.update { it.copy(isEnrollingVoice = true, voiceError = null, voiceStatusMessage = "Cloning your voice…") }
      val res = audioGenEngine.enrollVoiceReference(
        referenceWavPath = wavPath,
        referenceTranscript = transcript,
        profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      )
      res.onSuccess { speakerBin ->
        val ref24k = File(speakerBin.parentFile, "ref_44k.wav").takeIf { it.isFile }?.absolutePath ?: wavPath
        creatorCloneStore.saveVoiceClone(
          profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          refWavPath = ref24k,
          speakerBinPath = speakerBin.absolutePath,
          transcript = transcript,
          durationMs = sampleMs,
          usesNeuralEncoder = true,
        )
        _uiState.update {
          it.copy(
            isEnrollingVoice = false,
            stagedVoiceWavPath = ref24k,
            lastSynthesizedTestWavPath = null,
            voiceStatusMessage = null,
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isEnrollingVoice = false,
            voiceStatusMessage = null,
            voiceError = err.message ?: "Your voice could not be cloned.",
          )
        }
      }
    }
  }

  fun clearVoiceClone() {
    viewModelScope.launch {
      voiceRecorder.stopPreview()
      creatorCloneStore.clearVoiceClone()
      _uiState.update {
        it.copy(
          stagedVoiceWavPath = null,
          lastSynthesizedTestWavPath = null,
          voiceStatusMessage = null,
          voiceError = null,
        )
      }
    }
  }

  /** Speaks the test sentence in the cloned voice, or replays it if it was already generated. */
  fun synthesizeAndPlayTestPhrase() {
    _uiState.value.lastSynthesizedTestWavPath?.takeIf { File(it).isFile }?.let { existing ->
      voiceRecorder.togglePreviewPlayback(existing)
      return
    }
    val speakerPath = _uiState.value.cloneProfile.voiceSpeakerBinPath ?: return
    viewModelScope.launch {
      _uiState.update {
        it.copy(isSynthesizingTest = true, voiceError = null, voiceStatusMessage = "Loading the speech model…")
      }
      val bundleId = ModelHarnessRegistry.BUNDLE_MING_TTS
      val engineState = audioGenEngine.state.value
      if (!engineState.isReady || engineState.activeBundleId != bundleId) {
        val loadRes = audioGenEngine.loadBundle(bundleId, LlmBackend.GPU)
        if (loadRes.isFailure) {
          _uiState.update {
            it.copy(
              isSynthesizingTest = false,
              voiceStatusMessage = null,
              voiceError = loadRes.exceptionOrNull()?.message ?: "The speech model is not installed.",
            )
          }
          return@launch
        }
      }
      _uiState.update { it.copy(voiceStatusMessage = "Speaking in your voice…") }
      val req = AudioSynthesisRequest(
        clipId = "clone_test",
        beatId = "preview",
        text = _uiState.value.testPhrase.trim(),
        languageTag = "en",
        speakerEmbeddingPath = speakerPath,
        preferredAccelerator = LlmBackend.GPU,
      )
      audioGenEngine.synthesizeBeat(req)
        .onSuccess { result ->
          _uiState.update {
            it.copy(isSynthesizingTest = false, lastSynthesizedTestWavPath = result.wavPath, voiceStatusMessage = null)
          }
          voiceRecorder.togglePreviewPlayback(result.wavPath)
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isSynthesizingTest = false,
              voiceStatusMessage = null,
              voiceError = err.message ?: "Speech could not be generated.",
            )
          }
        }
    }
  }

  // ---- Video Clone Actions ----

  fun setCameraActive(active: Boolean) {
    _uiState.update { it.copy(isCameraActive = active, isCapturingSelfie = false) }
  }

  fun setCapturingSelfie(capturing: Boolean) {
    _uiState.update { it.copy(isCapturingSelfie = capturing) }
  }

  fun reportCameraError(message: String) {
    _uiState.update { it.copy(isCameraActive = false, isCapturingSelfie = false, avatarError = message) }
  }

  fun onSelfieCaptured(file: File) {
    onPortraitUriPicked(Uri.fromFile(file))
    _uiState.update { it.copy(isCameraActive = false, isCapturingSelfie = false) }
  }

  fun onPortraitUriPicked(uri: Uri) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(avatarStatusMessage = "Finding your face…", avatarError = null)
      }
      val outcome = withContext(Dispatchers.IO) {
        runCatching { PortraitCropper.decodeAndCropPortrait256(appContext, uri) }
      }
      outcome.onSuccess { cropped ->
        if (!cropped.faceDetected) {
          // A photo with no face is never saved as the creator's avatar.
          _uiState.update {
            it.copy(
              avatarStatusMessage = null,
              avatarError = "We couldn't find a face in that photo. Try one where you face the camera.",
            )
          }
          return@onSuccess
        }
        _uiState.update {
          it.copy(
            portraitCropBitmap = cropped.bitmap256,
            drivenAvatarBitmap = null,
            faceDetectedInCrop = cropped.faceDetected,
          )
        }
        enrollVideoClone()
      }.onFailure { err ->
        _uiState.update {
          it.copy(avatarStatusMessage = null, avatarError = err.message ?: "That photo could not be read.")
        }
      }
    }
  }

  fun selectAccelerator(accelerator: AvatarAccelerator) {
    _uiState.update { it.copy(selectedAccelerator = accelerator) }
  }

  fun enrollVideoClone() {
    val bmp = _uiState.value.portraitCropBitmap
    if (bmp == null) {
      _uiState.update { it.copy(avatarStatusMessage = "Take a selfie or pick a portrait photo first.") }
      return
    }
    val accel = _uiState.value.selectedAccelerator
    val faceLocked = _uiState.value.faceDetectedInCrop ?: false
    viewModelScope.launch {
      _uiState.update { it.copy(isEnrollingAvatar = true, avatarError = null, avatarStatusMessage = "Building your avatar…") }
      val res = dittoHarness.enrollPortrait(
        croppedPortraitRgba256 = bmp,
        profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
        accelerator = accel,
      )
      refreshHardwareReadiness()
      res.onSuccess { profile ->
        val portraitPng = profile.portraitPngPath
          ?: File(File(profile.fRefPath).parentFile, "cropped_256.png").absolutePath
        lastLoadedPortraitPath = portraitPng
        creatorCloneStore.saveAvatarClone(
          profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          portraitPngPath = portraitPng,
          fRefPath = profile.fRefPath,
          mRefPath = profile.mRefPath,
          cRefPath = profile.cRefPath,
          faceDetected = faceLocked,
        )
        _uiState.update {
          it.copy(
            isEnrollingAvatar = false,
            isReplacingAvatar = false,
            avatarStatusMessage = null,
          )
        }
      }.onFailure { err ->
        val saved = savedPortraitBitmap()
        _uiState.update {
          it.copy(
            isEnrollingAvatar = false,
            avatarStatusMessage = null,
            // The picture shown is always the avatar that is really saved.
            portraitCropBitmap = saved ?: it.portraitCropBitmap.takeIf { _ -> !it.cloneProfile.hasVideoClone },
            avatarError = err.message ?: "Your avatar could not be built.",
          )
        }
      }
    }
  }

  private suspend fun savedPortraitBitmap(): Bitmap? {
    val path = _uiState.value.cloneProfile.avatarPortraitPngPath?.takeIf { File(it).isFile } ?: return null
    return withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
  }

  /** Opens the photo chooser. The current avatar is kept until a new one has been built. */
  fun startReplacingAvatar() {
    stopTalkingPreview()
    _uiState.update { it.copy(isReplacingAvatar = true, avatarError = null, avatarStatusMessage = null) }
  }

  fun keepCurrentAvatar() {
    viewModelScope.launch {
      val saved = savedPortraitBitmap()
      _uiState.update {
        it.copy(
          isReplacingAvatar = false,
          isCameraActive = false,
          avatarError = null,
          portraitCropBitmap = saved ?: it.portraitCropBitmap,
        )
      }
    }
  }

  fun clearVideoClone() {
    stopTalkingPreview()
    viewModelScope.launch {
      creatorCloneStore.clearAvatarClone()
      lastLoadedPortraitPath = null
      _uiState.update {
        it.copy(
          portraitCropBitmap = null,
          drivenAvatarBitmap = null,
          faceDetectedInCrop = null,
          avatarStatusMessage = null,
          avatarError = null,
        )
      }
    }
  }

  fun toggleTalkingClonePreview() {
    if (_uiState.value.isPreviewingTalkingAvatar) {
      stopTalkingPreview()
      return
    }
    val clone = _uiState.value.cloneProfile
    val fRef = clone.avatarFRefPath?.takeIf { File(it).isFile }
    val mRef = clone.avatarMRefPath?.takeIf { File(it).isFile }
    val cRef = clone.avatarCRefPath?.orEmpty()
    if (fRef == null || mRef == null) {
      _uiState.update {
        it.copy(avatarStatusMessage = "Enroll your Video Clone first before running the talking preview.")
      }
      return
    }
    val audioPath = _uiState.value.driveableAudioPath
    val wavFile = audioPath?.let(::File)?.takeIf { it.isFile && it.length() > 44L }
    if (wavFile == null) {
      _uiState.update {
        it.copy(avatarStatusMessage = "Record or generate a Voice sample in Tab 1 first to drive your Video Clone.")
      }
      return
    }

    val avatarProfile = AvatarEnrollmentProfile(
      profileId = clone.avatarProfileId,
      fRefPath = fRef,
      mRefPath = mRef,
      cRefPath = cRef.orEmpty(),
      portraitPngPath = clone.avatarPortraitPngPath,
    )
    previewLoopJob?.cancel()
    _uiState.update {
      it.copy(
        isPreviewingTalkingAvatar = true,
        avatarStatusMessage = "Loading Ditto runtime & animating from ${wavFile.name}…",
      )
    }
    previewLoopJob = viewModelScope.launch {
      try {
        if (!dittoHarness.state.value.isRuntimeLoaded) {
          val loadRes = dittoHarness.loadRuntimeSubgraphs(_uiState.value.selectedAccelerator)
          refreshHardwareReadiness()
          if (loadRes.isFailure) {
            _uiState.update {
              it.copy(
                isPreviewingTalkingAvatar = false,
                avatarStatusMessage = loadRes.exceptionOrNull()?.message ?: "Failed loading Ditto runtime",
              )
            }
            return@launch
          }
        }
        val windows = withContext(Dispatchers.IO) {
          PcmAudioResampler.wavToHubertWindows(wavFile)
        }
        if (windows.isEmpty()) {
          _uiState.update {
            it.copy(
              isPreviewingTalkingAvatar = false,
              avatarStatusMessage = "Audio file contained zero 16 kHz speech windows.",
            )
          }
          return@launch
        }
        voiceRecorder.togglePreviewPlayback(wavFile.absolutePath)
        for ((idx, window) in windows.withIndex()) {
          if (!isActive || !_uiState.value.isPreviewingTalkingAvatar) break
          val frameRes = dittoHarness.driveAudioWindow(window, avatarProfile)
          if (frameRes.isFailure) {
            _uiState.update {
              it.copy(
                isPreviewingTalkingAvatar = false,
                avatarStatusMessage = frameRes.exceptionOrNull()?.message ?: "Ditto frame error",
              )
            }
            return@launch
          }
          val bmp = frameRes.getOrThrow()
          val latencyMs = dittoHarness.state.value.lastFrameTimeMs
          _uiState.update {
            it.copy(
              drivenAvatarBitmap = bmp,
              avatarStatusMessage = "Animating frame ${idx + 1}/${windows.size} (${String.format(Locale.US, "%.1f", latencyMs)} ms)",
            )
          }
          val waitMs = (40L - latencyMs.toLong()).coerceAtLeast(0L)
          if (waitMs > 0L) delay(waitMs)
        }
        _uiState.update {
          it.copy(
            isPreviewingTalkingAvatar = false,
            avatarStatusMessage = "Finished talking clone preview!",
          )
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            isPreviewingTalkingAvatar = false,
            avatarStatusMessage = t.message ?: "Talking clone preview failed",
          )
        }
      }
    }
  }

  private fun stopTalkingPreview() {
    previewLoopJob?.cancel()
    previewLoopJob = null
    voiceRecorder.stopPreview()
    _uiState.update { it.copy(isPreviewingTalkingAvatar = false) }
  }

  override fun onCleared() {
    stopTalkingPreview()
    voiceRecorder.stopRecording()
    ttsEngine.stopSpeaking()
    super.onCleared()
  }

  companion object {
    private const val VOICE_CLONE_CLIP_ID = "creator_voice_clone"
  }
}

@Composable
fun CloneStudioScreen(
  initialTab: Int = 0,
  onOpenModelManager: () -> Unit,
  onShowAvatarStep: () -> Unit,
  onDone: () -> Unit,
  viewModel: CloneStudioViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val cameraSession = remember(context) { CameraCaptureSession(context) }

  LaunchedEffect(initialTab) {
    viewModel.selectTabByIndex(initialTab)
    viewModel.refreshHardwareReadiness()
  }

  DisposableEffect(cameraSession) {
    onDispose { cameraSession.unbind() }
  }

  var hasMicPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  val micPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasMicPermission = granted
    if (granted) viewModel.startOrStopVoiceSampleRecording()
  }

  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  val cameraPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasCameraPermission = granted
    if (granted) viewModel.setCameraActive(true)
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) viewModel.onPortraitUriPicked(uri)
  }

  CloneStudioScreenContent(
    uiState = uiState,
    onOpenModelManager = onOpenModelManager,
    onToggleRecordVoice = {
      if (hasMicPermission || uiState.recorderState.isRecording) {
        viewModel.startOrStopVoiceSampleRecording()
      } else {
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
      }
    },
    onHearMyVoice = viewModel::synthesizeAndPlayTestPhrase,
    onRedoVoice = viewModel::clearVoiceClone,
    onToggleCamera = {
      if (uiState.isCameraActive) {
        cameraSession.unbind()
        viewModel.setCameraActive(false)
      } else if (hasCameraPermission) {
        viewModel.setCameraActive(true)
      } else {
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
      }
    },
    onCaptureSelfie = {
      viewModel.setCapturingSelfie(true)
      val outDir = File(context.filesDir, "enrollments/avatar/${CreatorCloneProfile.DEFAULT_PROFILE_ID}")
      val outFile = File(outDir, "selfie_${System.currentTimeMillis()}.jpg")
      cameraSession.captureSelfiePhoto(outFile) { result ->
        result
          .onSuccess { captured ->
            cameraSession.unbind()
            viewModel.onSelfieCaptured(captured)
          }
          .onFailure { err ->
            viewModel.setCapturingSelfie(false)
            viewModel.reportCameraError(err.message ?: "The selfie could not be taken.")
          }
      }
    },
    onPickPhoto = {
      photoPickerLauncher.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
      )
    },
    onRedoAvatar = viewModel::startReplacingAvatar,
    onKeepAvatar = viewModel::keepCurrentAvatar,
    onToggleTalkingPreview = viewModel::toggleTalkingClonePreview,
    onShowAvatarStep = onShowAvatarStep,
    onDone = onDone,
    cameraViewContent = {
      AndroidView(
        factory = { ctx ->
          PreviewView(ctx).also { preview ->
            cameraSession.bindPhotoCaptureToLifecycle(
              lifecycleOwner = lifecycleOwner,
              previewView = preview,
              onError = viewModel::reportCameraError,
            )
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    },
  )
}

internal fun formatSeconds(ms: Long): String = String.format(Locale.US, "%.1f s", ms / 1000f)
