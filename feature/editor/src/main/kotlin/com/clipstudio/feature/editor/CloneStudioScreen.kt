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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.input.ImeAction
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
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioUnderlineTabBar
import com.clipstudio.core.designsystem.components.WaveformVisualizer
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.LocalStudioBottomBarClearance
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
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadFrameFormat
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadRenderer
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadStage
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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
  private var isStoppingRecording: Boolean = false
  private var pendingVoiceDisplayName: String? = null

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
          stopRecordingSafely()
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

  fun updateVoiceDisplayName(displayName: String) {
    val clean = displayName.trim().ifBlank { "My Voice Clone" }
    pendingVoiceDisplayName = clean
    viewModelScope.launch {
      creatorCloneStore.updateVoiceDisplayName(clean)
    }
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

  internal fun stopRecordingSafely() {
    if (isStoppingRecording || !_uiState.value.recorderState.isRecording) return
    isStoppingRecording = true
    viewModelScope.launch {
      try {
        voiceRecorder.stopRecordingAsync()
      } finally {
        isStoppingRecording = false
      }
    }
  }

  fun startOrStopVoiceSampleRecording() {
    val rec = _uiState.value.recorderState
    if (rec.isRecording) {
      stopRecordingSafely()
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
          try {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
              FileOutputStream(dest).use { out -> input.copyTo(out) }
            } ?: error("Unable to open selected audio URI")
            val decoded = PcmAudioResampler.parsePcm16MonoWav(dest)
            require(decoded.durationMs >= CloneStudioUiState.MIN_SAMPLE_MS) {
              "Audio clip is too short (${formatSeconds(decoded.durationMs)}). Pick at least ${CloneStudioUiState.MIN_SAMPLE_MS / 1000} seconds of clear speech."
            }
            dest to decoded.durationMs
          } catch (t: Throwable) {
            runCatching { dest.delete() }
            throw t
          }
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

  fun saveVoiceClone(displayName: String? = null) {
    val wavPath = _uiState.value.activeVoiceSamplePath
    if (wavPath.isNullOrBlank() || !File(wavPath).isFile) return
    val transcript = _uiState.value.calibrationTranscript.trim()
    val resolvedName = (displayName ?: pendingVoiceDisplayName ?: _uiState.value.cloneProfile.voiceDisplayName)
      .trim()
      .ifBlank { "My Voice Clone" }
    viewModelScope.launch {
      val sampleMs = withContext(Dispatchers.IO) {
        runCatching { PcmAudioResampler.parsePcm16MonoWav(File(wavPath)).durationMs }.getOrDefault(0L)
      }
      if (sampleMs < CloneStudioUiState.MIN_SAMPLE_MS) {
        _uiState.update {
          it.copy(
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
          displayName = resolvedName,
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
            voiceStatusMessage = "Voice clone saved on device.",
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

  fun renameVoiceClone(newName: String) {
    val cleaned = newName.trim().ifBlank { "My Voice Clone" }
    viewModelScope.launch {
      creatorCloneStore.updateVoiceDisplayName(cleaned)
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
        val enrollDir = File(appContext.filesDir, "enrollments/avatar/${CreatorCloneProfile.DEFAULT_PROFILE_ID}")
        runCatching { PortraitCropper.decodeCropAndPersistSource(appContext, uri, enrollDir) }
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

    val profileDir = File(fRef).parentFile
    if (profileDir == null || !profileDir.isDirectory) {
      _uiState.update { it.copy(avatarStatusMessage = "Enrolled portrait files are missing.") }
      return
    }
    previewLoopJob?.cancel()
    _uiState.update {
      it.copy(
        isPreviewingTalkingAvatar = true,
        avatarStatusMessage = "Preparing talking-head preview…",
      )
    }
    val previewOutDir = File(appContext.cacheDir, "talkinghead_preview/clone_studio")
    val previewWavFile = File(previewOutDir, "preview_clip.wav")
    val metaFile = File(previewOutDir, "render.meta")
    val expectedSignature = "${wavFile.absolutePath}:${wavFile.length()}:${wavFile.lastModified()}:${File(profileDir, "f_ref.bin").lastModified()}:v2"
    previewLoopJob = viewModelScope.launch {
      var previewPlayer: android.media.MediaPlayer? = null
      try {
        // Limit Clone Studio quick preview to 4.0s of active speech so "See it talk" finishes fast
        // instead of rendering 10+ seconds (250+ frames) for a quick test.
        val driveWav = withContext(Dispatchers.IO) {
          previewOutDir.mkdirs()
          val decoded = PcmAudioResampler.parsePcm16MonoWav(wavFile)
          val maxSamples = (decoded.sampleRateHz * 4L).toInt()
          if (decoded.samples.size > maxSamples) {
            PcmAudioResampler.writePcm16MonoWav(
              previewWavFile,
              decoded.sampleRateHz,
              decoded.samples.copyOf(maxSamples),
            )
            previewWavFile
          } else {
            wavFile
          }
        }
        val cachedFrames = withContext(Dispatchers.IO) {
          if (metaFile.isFile && runCatching { metaFile.readText() }.getOrNull() == expectedSignature) {
            previewOutDir.listFiles { f -> f.isFile && (f.name.endsWith(".jpg") || f.name.endsWith(".png")) }
              ?.sortedBy { it.name }
              ?.takeIf { it.size >= 5 }
          } else {
            null
          }
        }
        val frameFiles: List<File>
        val fps: Int
        if (cachedFrames != null) {
          frameFiles = cachedFrames
          fps = 25
        } else {
          dittoHarness.unloadRuntime()
          memoryOrchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
          val renderer = TalkingHeadRenderer(appContext, harnessRegistry)
          val rendered = try {
            renderer.render(
              profileDir = profileDir,
              speechWav = driveWav,
              outDir = previewOutDir,
              samplingSteps = 20,
              frameFormat = TalkingHeadFrameFormat.JPEG,
              onStage = { stage ->
                val label = when (stage) {
                  TalkingHeadStage.READING_AUDIO -> "Reading voice sample…"
                  TalkingHeadStage.LOADING_PORTRAIT -> "Loading portrait…"
                  TalkingHeadStage.LISTENING -> "Analyzing speech…"
                  TalkingHeadStage.PLANNING_MOTION -> "Planning lip motion…"
                  TalkingHeadStage.DRAWING_FRAMES -> "Rendering talking-head frames…"
                }
                _uiState.update { it.copy(avatarStatusMessage = label, avatarError = null) }
              },
              onProgress = { done, total ->
                if (total > 0) {
                  val pct = (done * 100 / total).coerceIn(0, 100)
                  val liveBmp = if (done >= 1) {
                    val latestFile = File(previewOutDir, String.format(java.util.Locale.US, "%05d.jpg", done - 1))
                    runCatching { BitmapFactory.decodeFile(latestFile.absolutePath) }.getOrNull()
                  } else {
                    null
                  }
                  _uiState.update {
                    it.copy(
                      drivenAvatarBitmap = liveBmp ?: it.drivenAvatarBitmap,
                      avatarStatusMessage = "Rendering face · $pct% ($done/$total)",
                    )
                  }
                }
              },
            )
          } finally {
            withContext(NonCancellable) {
              memoryOrchestrator.finishPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
            }
          }.getOrElse { err ->
            if (err is CancellationException) throw err
            _uiState.update {
              it.copy(
                isPreviewingTalkingAvatar = false,
                avatarStatusMessage = null,
                avatarError = err.message ?: "Talking-head render failed",
              )
            }
            return@launch
          }
          withContext(Dispatchers.IO) { runCatching { metaFile.writeText(expectedSignature) } }
          frameFiles = rendered.frameFiles
          fps = rendered.fps.coerceAtLeast(1)
        }
        if (frameFiles.isEmpty()) {
          _uiState.update {
            it.copy(
              isPreviewingTalkingAvatar = false,
              avatarStatusMessage = null,
              avatarError = "No talking-head frames were rendered.",
            )
          }
          return@launch
        }

        voiceRecorder.stopPreview()
        previewPlayer = runCatching {
          android.media.MediaPlayer().apply {
            setDataSource(driveWav.absolutePath)
            prepare()
            start()
          }
        }.getOrNull()
        val playStartNs = System.nanoTime()
        var lastShown = -1
        while (isActive && _uiState.value.isPreviewingTalkingAvatar) {
          val elapsedMs = if (previewPlayer != null && runCatching { previewPlayer.isPlaying }.getOrDefault(false)) {
            previewPlayer.currentPosition.toLong()
          } else {
            (System.nanoTime() - playStartNs) / 1_000_000L
          }
          val idx = (elapsedMs * fps / 1_000L).toInt()
          if (idx >= frameFiles.size) break
          if (idx != lastShown) {
            lastShown = idx
            val bmp = withContext(Dispatchers.IO) {
              BitmapFactory.decodeFile(frameFiles[idx].absolutePath)
            }
            if (bmp != null) {
              _uiState.update {
                it.copy(
                  drivenAvatarBitmap = bmp,
                  avatarStatusMessage = null,
                  avatarError = null,
                )
              }
            }
          }
          delay(20L)
        }
        _uiState.update {
          it.copy(
            isPreviewingTalkingAvatar = false,
            avatarStatusMessage = null,
          )
        }
      } catch (c: CancellationException) {
        _uiState.update {
          it.copy(
            isPreviewingTalkingAvatar = false,
            avatarStatusMessage = null,
          )
        }
        throw c
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            isPreviewingTalkingAvatar = false,
            avatarStatusMessage = null,
            avatarError = t.message ?: "Talking clone preview failed",
          )
        }
      } finally {
        runCatching { if (previewPlayer?.isPlaying == true) previewPlayer.stop() }
        runCatching { previewPlayer?.release() }
        voiceRecorder.stopPreview()
      }
    }
  }

  internal fun stopTalkingPreview() {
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
  onOpenSpark: () -> Unit,
  onOpenSettings: () -> Unit = {},
  viewModel: CloneStudioViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val cameraSession = remember(context) { CameraCaptureSession(context) }

  var lastAppliedInitialTab by rememberSaveable { mutableIntStateOf(-1) }
  LaunchedEffect(initialTab) {
    if (lastAppliedInitialTab != initialTab) {
      lastAppliedInitialTab = initialTab
      viewModel.selectTabByIndex(initialTab)
    }
    viewModel.refreshHardwareReadiness()
  }

  DisposableEffect(cameraSession, viewModel) {
    onDispose {
      cameraSession.unbind()
      viewModel.stopTalkingPreview()
      viewModel.stopRecordingSafely()
    }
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

  val wavPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.importVoiceWavUri(uri)
  }

  CloneStudioScreenContent(
    uiState = uiState,
    onSelectTab = viewModel::selectTab,
    onOpenModelManager = onOpenModelManager,
    onOpenSpark = onOpenSpark,
    onOpenSettings = onOpenSettings,
    onToggleRecordVoice = {
      if (hasMicPermission || uiState.recorderState.isRecording) {
        viewModel.startOrStopVoiceSampleRecording()
      } else {
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
      }
    },
    onTogglePauseRecord = viewModel::togglePauseResumeRecording,
    onImportWav = { wavPickerLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) },
    onPlayAudioPath = viewModel::togglePlayback,
    onTranscriptChange = viewModel::updateTranscript,
    onRenameVoice = viewModel::updateVoiceDisplayName,
    onSaveVoiceClone = { viewModel.saveVoiceClone() },
    onClearVoiceClone = viewModel::clearVoiceClone,
    onSelectVoiceEngine = viewModel::selectVoiceEngine,
    onTestPhraseChange = viewModel::updateTestPhrase,
    onSynthesizeAndPlayTest = viewModel::synthesizeAndPlayTestPhrase,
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
    onSelectAccelerator = viewModel::selectAccelerator,
    onEnrollVideoClone = viewModel::enrollVideoClone,
    onClearVideoClone = viewModel::clearVideoClone,
    onToggleTalkingPreview = viewModel::toggleTalkingClonePreview,
    cameraViewContent = {
      var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
      DisposableEffect(uiState.isCameraActive, previewViewRef, lifecycleOwner) {
        val pv = previewViewRef
        if (uiState.isCameraActive && pv != null) {
          cameraSession.bindPhotoCaptureToLifecycle(
            lifecycleOwner = lifecycleOwner,
            previewView = pv,
            onError = viewModel::reportCameraError,
          )
        }
        onDispose {
          cameraSession.unbind()
        }
      }
      AndroidView(
        factory = { ctx -> PreviewView(ctx).also { previewViewRef = it } },
        update = { pv -> if (previewViewRef !== pv) previewViewRef = pv },
        modifier = Modifier.fillMaxSize(),
      )
    },
  )
}

internal fun formatSeconds(ms: Long): String = String.format(Locale.US, "%.1f s", ms / 1000f)

@Composable
fun CloneStudioScreenContent(
  uiState: CloneStudioUiState,
  onSelectTab: (CloneStudioTab) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenSpark: () -> Unit,
  onOpenSettings: () -> Unit = {},
  onToggleRecordVoice: () -> Unit,
  onTogglePauseRecord: () -> Unit,
  onImportWav: () -> Unit,
  onPlayAudioPath: (String?) -> Unit,
  onTranscriptChange: (String) -> Unit,
  onSaveVoiceClone: () -> Unit,
  onClearVoiceClone: () -> Unit,
  onSelectVoiceEngine: (NeuralVoiceOption) -> Unit,
  onTestPhraseChange: (String) -> Unit,
  onSynthesizeAndPlayTest: () -> Unit,
  onToggleCamera: () -> Unit,
  onCaptureSelfie: () -> Unit,
  onPickPhoto: () -> Unit,
  onSelectAccelerator: (AvatarAccelerator) -> Unit,
  onEnrollVideoClone: () -> Unit,
  onClearVideoClone: () -> Unit,
  onToggleTalkingPreview: () -> Unit,
  onRenameVoice: (String) -> Unit = {},
  showNextStepActions: Boolean = false,
  cameraViewContent: (@Composable () -> Unit)? = null,
) {
  val clone = uiState.cloneProfile
  val bottomBarClearance = LocalStudioBottomBarClearance.current
  var voiceName by remember(clone.voiceDisplayName) {
    mutableStateOf(clone.voiceDisplayName.ifBlank { "My Voice Clone" })
  }
  var isEditingName by remember { mutableStateOf(false) }

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
        bottom = maxOf(bottomBarClearance + StudioSpacing.sm, 112.dp),
      ),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars)
        .testTag("clone_studio_screen"),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          StudioUnderlineTabBar(
            options = CloneStudioTab.entries,
            selectedOption = uiState.selectedTab,
            labelProvider = { tab ->
              when (tab) {
                CloneStudioTab.VOICE -> "Voice"
                CloneStudioTab.VIDEO -> "Avatar"
              }
            },
            onSelect = onSelectTab,
            testTagPrefix = "clone_studio_tab",
            largeStyle = true,
            modifier = Modifier.weight(1f),
          )
          IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
              .size(48.dp)
              .testTag("clone_studio_settings_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Settings,
              contentDescription = "Settings",
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      if (uiState.selectedTab == CloneStudioTab.VOICE) {
        item {
          val rec = uiState.recorderState
          val stagedPath = uiState.activeVoiceSamplePath
          val hasNewTake = !rec.isRecording &&
            !uiState.stagedVoiceWavPath.isNullOrBlank() &&
            (!clone.hasVoiceClone || uiState.stagedVoiceWavPath != clone.voiceRefWavPath)
          val canSave = !uiState.isEnrollingVoice && hasNewTake
          val isPlayingSample = rec.isPlayingPreview && rec.playingPath == stagedPath

          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.md),
          ) {
            // Inline Rename Voice row (replaces static Creator Voice Profile wall)
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              if (isEditingName) {
                OutlinedTextField(
                  value = voiceName,
                  onValueChange = { voiceName = it },
                  singleLine = true,
                  keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                  keyboardActions = KeyboardActions(
                    onDone = {
                      isEditingName = false
                      onRenameVoice(voiceName)
                    },
                  ),
                  trailingIcon = {
                    IconButton(
                      onClick = {
                        isEditingName = false
                        onRenameVoice(voiceName)
                      },
                      modifier = Modifier.testTag("clone_voice_rename_done_button"),
                    ) {
                      Icon(Icons.Outlined.VerifiedUser, contentDescription = "Done")
                    }
                  },
                  modifier = Modifier
                    .weight(1f)
                    .testTag("clone_voice_rename_input"),
                )
              } else {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  modifier = Modifier
                    .weight(1f)
                    .clickable { isEditingName = true }
                    .testTag("clone_voice_rename_trigger"),
                ) {
                  Text(
                    text = voiceName,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Rename voice clone",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                  )
                }
              }
              val displayedDurationMs = when {
                rec.isRecording -> rec.elapsedMs
                stagedPath == null -> 0L
                rec.elapsedMs > 0L -> rec.elapsedMs
                else -> clone.voiceRefDurationMs
              }
              Text(
                text = formatTimecode(displayedDurationMs),
                style = MaterialTheme.typography.bodyMedium,
                color = if (rec.isRecording) StudioDanger else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(StudioSpacing.md),
                verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
              ) {
                OutlinedTextField(
                  value = uiState.calibrationTranscript,
                  onValueChange = onTranscriptChange,
                  minLines = 2,
                  maxLines = 4,
                  modifier = Modifier.fillMaxWidth(),
                )

                WaveformVisualizer(
                  amplitudes = if (rec.isRecording || stagedPath != null) rec.waveformHistory else emptyList(),
                  activeColor = when {
                    rec.isRecording && rec.isPaused -> StudioWarning
                    rec.isRecording -> StudioDanger
                    else -> MaterialTheme.colorScheme.primary
                  },
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                )
              }
            }

            // Large circular Mic Record button flanked by Import WAV & Play Take
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
              horizontalArrangement = Arrangement.SpaceEvenly,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Import WAV",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                  .clickable(enabled = !rec.isRecording, onClick = onImportWav)
                  .padding(10.dp)
                  .testTag("clone_voice_import_button"),
              )

              Button(
                onClick = onToggleRecordVoice,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                  containerColor = if (rec.isRecording) StudioDanger else MaterialTheme.colorScheme.primary,
                  contentColor = if (rec.isRecording) Color.White else MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                  .size(80.dp)
                  .testTag("clone_voice_record_button"),
              ) {
                Icon(
                  imageVector = if (rec.isRecording) Icons.Rounded.Stop else Icons.Outlined.Mic,
                  contentDescription = if (rec.isRecording) "Stop recording" else "Record voice sample",
                  modifier = Modifier.size(34.dp),
                )
              }

              Text(
                text = if (isPlayingSample) "Stop" else "Play Take",
                style = MaterialTheme.typography.labelLarge,
                color = if (!stagedPath.isNullOrBlank()) {
                  MaterialTheme.colorScheme.onSurface
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                },
                modifier = Modifier
                  .clickable(enabled = !stagedPath.isNullOrBlank() && !rec.isRecording) {
                    onPlayAudioPath(stagedPath)
                  }
                  .padding(10.dp),
              )
            }

            // Compact Emerald Save Voice Clone (active ONLY after recording/import, distinct from Record)
            Box(
              modifier = Modifier.fillMaxWidth(),
              contentAlignment = Alignment.Center,
            ) {
              Button(
                onClick = {
                  if (isEditingName) {
                    isEditingName = false
                  }
                  onRenameVoice(voiceName)
                  onSaveVoiceClone()
                },
                enabled = canSave,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                  containerColor = Color(0xFF147D5B),
                  contentColor = Color(0xFFECFDF5),
                  disabledContainerColor = Color(0xFF1B231F),
                  disabledContentColor = Color(0xFF6B7872),
                ),
                modifier = Modifier
                  .height(42.dp)
                  .testTag("clone_voice_save_button"),
              ) {
                Text(
                  text = if (uiState.isEnrollingVoice) "Saving…" else "Save Voice Clone",
                  style = MaterialTheme.typography.labelLarge,
                )
              }
            }

            if (clone.hasVoiceClone) {
              Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                  text = "Clear Saved Voice",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier
                    .clickable(onClick = onClearVoiceClone)
                    .padding(6.dp),
                )
              }
            }

            if (uiState.isEnrollingVoice) {
              ExpressiveWavyProgressBar(
                progress = uiState.voiceCloneProgress,
                modifier = Modifier.fillMaxWidth(),
              )
            }

            uiState.voiceError?.let { err ->
              Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }

            uiState.voiceStatusMessage?.let { msg ->
              Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }

            if (showNextStepActions && clone.hasVoiceClone) {
              ExpressivePrimaryButton(
                text = "Next: Create Avatar",
                icon = Icons.AutoMirrored.Outlined.ArrowForward,
                onClick = { onSelectTab(CloneStudioTab.VIDEO) },
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("clone_voice_continue_avatar_button"),
              )
            }
          }
        }
      } else {
        // VIDEO CLONE TAB (Ditto TalkingHead — zero status pills, zero manual download wall)
        item {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(276.dp)
                  .background(Color(0xFF0E1410)),
              ) {
                when {
                  uiState.isCameraActive && cameraViewContent != null -> {
                    cameraViewContent()
                    Canvas(modifier = Modifier.fillMaxSize()) {
                      val ovalW = size.width * 0.44f
                      val ovalH = size.height * 0.68f
                      drawOval(
                        color = ChartreuseElectric.copy(alpha = 0.78f),
                        topLeft = Offset((size.width - ovalW) / 2f, (size.height - ovalH) / 2f),
                        size = Size(ovalW, ovalH),
                        style = Stroke(width = 3.dp.toPx()),
                      )
                    }
                  }
                  uiState.drivenAvatarBitmap != null -> {
                    Image(
                      bitmap = uiState.drivenAvatarBitmap.asImageBitmap(),
                      contentDescription = "Animated avatar clone",
                      contentScale = ContentScale.Fit,
                      modifier = Modifier
                        .fillMaxSize()
                        .padding(StudioSpacing.md)
                        .testTag("clone_video_driven_preview"),
                    )
                  }
                  uiState.portraitCropBitmap != null -> {
                    Column(
                      modifier = Modifier
                        .fillMaxSize()
                        .padding(StudioSpacing.md),
                      horizontalAlignment = Alignment.CenterHorizontally,
                      verticalArrangement = Arrangement.Center,
                    ) {
                      Image(
                        bitmap = uiState.portraitCropBitmap.asImageBitmap(),
                        contentDescription = "256x256 portrait crop",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                          .size(188.dp)
                          .clip(RoundedCornerShape(22.dp))
                          .border(2.dp, ChartreuseElectric, RoundedCornerShape(22.dp)),
                      )
                      Spacer(Modifier.height(StudioSpacing.xs))
                      Text(
                        text = if (clone.hasVideoClone) "Avatar enrolled" else "Portrait ready",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                      )
                    }
                  }
                  else -> {
                    Column(
                      modifier = Modifier
                        .fillMaxSize()
                        .padding(StudioSpacing.lg),
                      horizontalAlignment = Alignment.CenterHorizontally,
                      verticalArrangement = Arrangement.Center,
                    ) {
                      Icon(
                        imageVector = Icons.Outlined.Face,
                        contentDescription = null,
                        tint = ChartreuseElectric,
                        modifier = Modifier.size(56.dp),
                      )
                      Spacer(Modifier.height(StudioSpacing.xs))
                      Text(
                        text = "Take a selfie or pick a portrait photo",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.88f),
                      )
                    }
                  }
                }
                if (uiState.isEnrollingAvatar || uiState.dittoState.isLoading) {
                  Box(
                    modifier = Modifier
                      .align(Alignment.TopEnd)
                      .padding(StudioSpacing.sm),
                  ) {
                    ExpressiveLoadingBadge(contained = true)
                  }
                }
              }

              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(StudioSpacing.md),
                verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
              ) {
                if (uiState.isCameraActive) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                  ) {
                    ExpressivePrimaryButton(
                      text = if (uiState.isCapturingSelfie) "Capturing…" else "Capture Selfie",
                      icon = Icons.Outlined.CameraAlt,
                      enabled = !uiState.isCapturingSelfie,
                      onClick = onCaptureSelfie,
                      modifier = Modifier.weight(1f),
                    )
                    ExpressiveOutlinedPillButton(
                      text = "Close",
                      icon = Icons.Outlined.Close,
                      onClick = onToggleCamera,
                    )
                  }
                } else {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                  ) {
                    ExpressivePrimaryButton(
                      text = "Take Selfie",
                      icon = Icons.Outlined.CameraAlt,
                      onClick = onToggleCamera,
                      modifier = Modifier
                        .weight(1f)
                        .testTag("clone_video_selfie_button"),
                    )
                    ExpressiveOutlinedPillButton(
                      text = "Pick Photo",
                      icon = Icons.Outlined.PhotoLibrary,
                      onClick = onPickPhoto,
                      modifier = Modifier
                        .weight(1f)
                        .testTag("clone_video_pick_photo_button"),
                    )
                  }
                }

                if (!showNextStepActions || !clone.hasVideoClone || uiState.isReplacingAvatar) {
                  ExpressivePrimaryButton(
                    text = if (uiState.isEnrollingAvatar) "Saving Avatar…" else "Save Avatar Clone",
                    icon = Icons.Outlined.Face,
                    enabled = !uiState.isEnrollingAvatar && !uiState.dittoState.isLoading && uiState.portraitCropBitmap != null,
                    onClick = onEnrollVideoClone,
                    modifier = Modifier
                      .fillMaxWidth()
                      .testTag("clone_video_enroll_button"),
                  )
                }

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  if (showNextStepActions && clone.hasVideoClone) {
                    ExpressiveOutlinedPillButton(
                      text = if (uiState.isPreviewingTalkingAvatar) "Stop Preview" else "Preview Talking",
                      icon = if (uiState.isPreviewingTalkingAvatar) Icons.Rounded.Stop else Icons.Outlined.GraphicEq,
                      onClick = onToggleTalkingPreview,
                      modifier = Modifier
                        .weight(1f)
                        .testTag("clone_video_preview_talking_button"),
                    )
                  } else {
                    ExpressivePrimaryButton(
                      text = if (uiState.isPreviewingTalkingAvatar) "Stop Preview" else "Preview Talking Avatar",
                      icon = if (uiState.isPreviewingTalkingAvatar) Icons.Rounded.Stop else Icons.Outlined.GraphicEq,
                      enabled = clone.hasVideoClone && uiState.driveableAudioPath != null && !uiState.dittoState.isLoading,
                      onClick = onToggleTalkingPreview,
                      modifier = Modifier
                        .weight(1f)
                        .testTag("clone_video_preview_talking_button"),
                    )
                  }
                  if (clone.hasVideoClone) {
                    ExpressiveOutlinedPillButton(
                      text = "Reset",
                      icon = Icons.Outlined.DeleteOutline,
                      onClick = onClearVideoClone,
                    )
                  }
                }

                if (showNextStepActions && clone.hasVideoClone) {
                  ExpressivePrimaryButton(
                    text = "Use Voice & Avatar in Clip",
                    icon = Icons.AutoMirrored.Outlined.ArrowForward,
                    onClick = onOpenSpark,
                    modifier = Modifier
                      .fillMaxWidth()
                      .testTag("clone_video_use_in_clip_button"),
                  )
                }

                uiState.avatarError?.let { err ->
                  Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                  )
                }

                uiState.avatarStatusMessage?.let { msg ->
                  Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}
