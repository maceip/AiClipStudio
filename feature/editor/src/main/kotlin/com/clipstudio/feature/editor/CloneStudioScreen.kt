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
) {
  val activeVoiceSamplePath: String?
    get() = stagedVoiceWavPath?.takeIf { it.isNotBlank() }
      ?: cloneProfile.voiceRefWavPath?.takeIf { it.isNotBlank() }

  val driveableAudioPath: String?
    get() = lastSynthesizedTestWavPath?.takeIf { it.isNotBlank() }
      ?: cloneProfile.voiceRefWavPath?.takeIf { it.isNotBlank() }
      ?: stagedVoiceWavPath?.takeIf { it.isNotBlank() }

  companion object {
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

        _uiState.update { current ->
          val nextEngine = if (
            current.selectedVoiceEngine == NeuralVoiceOption.MING_3_0 &&
            current.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == false &&
            current.bundleReadiness[NeuralVoiceOption.QWEN3_TTS]?.ready == true
          ) {
            NeuralVoiceOption.QWEN3_TTS
          } else {
            current.selectedVoiceEngine
          }
          current.copy(
            cloneProfile = profile,
            recorderState = rec,
            audioEngineState = audioState,
            dittoState = dittoState,
            activePhase = phase,
            selectedVoiceEngine = nextEngine,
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
      _uiState.update { it.copy(voiceStatusMessage = "Sample captured! Tap Save Voice Clone to enroll.") }
    } else {
      voiceRecorder.startRecording(clipId = VOICE_CLONE_CLIP_ID, beatId = "calibration")
      _uiState.update { it.copy(voiceStatusMessage = "Recording 44.1 kHz studio voice sample…") }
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
    if (wavPath.isNullOrBlank() || !File(wavPath).isFile) {
      _uiState.update {
        it.copy(voiceStatusMessage = "Record a short voice sample or import a WAV file first.")
      }
      return
    }
    val transcript = _uiState.value.calibrationTranscript.trim()
    viewModelScope.launch {
      _uiState.update { it.copy(isEnrollingVoice = true, voiceStatusMessage = "Extracting voice profile & saving 24 kHz reference…") }
      val res = audioGenEngine.enrollVoiceReference(
        referenceWavPath = wavPath,
        referenceTranscript = transcript,
        profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      )
      res.onSuccess { speakerBin ->
        val ref24k = File(speakerBin.parentFile, "ref_24k.wav").takeIf { it.isFile }?.absolutePath ?: wavPath
        val durationMs = withContext(Dispatchers.IO) {
          runCatching { PcmAudioResampler.parsePcm16MonoWav(File(ref24k)).durationMs }.getOrDefault(0L)
        }
        val usesNeural = audioGenEngine.hasNeuralSpeakerEncoder()
        creatorCloneStore.saveVoiceClone(
          profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          refWavPath = ref24k,
          speakerBinPath = speakerBin.absolutePath,
          transcript = transcript,
          durationMs = durationMs,
          usesNeuralEncoder = usesNeural,
        )
        _uiState.update {
          it.copy(
            isEnrollingVoice = false,
            stagedVoiceWavPath = ref24k,
            hasNeuralSpeakerEncoder = usesNeural,
            voiceStatusMessage = if (usesNeural) {
              "Neural voice clone saved (${String.format(Locale.US, "%.1f", durationMs / 1000f)}s)!"
            } else {
              "Voice sample saved (${String.format(Locale.US, "%.1f", durationMs / 1000f)}s) — ready for clips & Ditto driving!"
            },
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isEnrollingVoice = false,
            voiceStatusMessage = err.message ?: "Failed to enroll voice clone",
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
          voiceStatusMessage = "Voice clone cleared — record or import a new sample.",
        )
      }
    }
  }

  fun synthesizeAndPlayTestPhrase() {
    val text = _uiState.value.testPhrase.trim()
    if (text.isBlank()) {
      _uiState.update { it.copy(voiceStatusMessage = "Enter a short test sentence first.") }
      return
    }
    val option = _uiState.value.selectedVoiceEngine
    viewModelScope.launch {
      _uiState.update { it.copy(isSynthesizingTest = true, voiceStatusMessage = "Generating test speech via ${option.label}…") }
      if (option == NeuralVoiceOption.SYSTEM_TTS) {
        ttsEngine.synthesizeScriptToWav("clone_test", text, "preview")
          .onSuccess { wav ->
            _uiState.update {
              it.copy(
                isSynthesizingTest = false,
                lastSynthesizedTestWavPath = wav.absolutePath,
                voiceStatusMessage = "System TTS generated (${wav.name})",
              )
            }
            voiceRecorder.togglePreviewPlayback(wav.absolutePath)
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(isSynthesizingTest = false, voiceStatusMessage = err.message ?: "System TTS failed")
            }
          }
        return@launch
      }

      val bundleId = when (option) {
        NeuralVoiceOption.MING_3_0 -> ModelHarnessRegistry.BUNDLE_MING_TTS
        NeuralVoiceOption.QWEN3_TTS -> {
          if (harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B).ready) {
            ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B
          } else {
            ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT
          }
        }
        NeuralVoiceOption.SYSTEM_TTS -> return@launch
      }

      val engineState = audioGenEngine.state.value
      if (!engineState.isReady || engineState.activeBundleId != bundleId) {
        val loadRes = audioGenEngine.loadBundle(bundleId, LlmBackend.GPU)
        if (loadRes.isFailure) {
          _uiState.update {
            it.copy(
              isSynthesizingTest = false,
              voiceStatusMessage = loadRes.exceptionOrNull()?.message ?: "Models missing for ${option.label} — check Model Manager.",
            )
          }
          return@launch
        }
      }

      val req = AudioSynthesisRequest(
        clipId = "clone_test",
        beatId = "preview",
        text = text,
        languageTag = "en",
        speakerEmbeddingPath = _uiState.value.cloneProfile.voiceSpeakerBinPath
          ?: audioGenEngine.state.value.enrolledSpeakerPath,
        preferredAccelerator = LlmBackend.GPU,
      )
      audioGenEngine.synthesizeBeat(req)
        .onSuccess { result ->
          _uiState.update {
            it.copy(
              isSynthesizingTest = false,
              lastSynthesizedTestWavPath = result.wavPath,
              voiceStatusMessage = "${option.label}: ${result.durationMs} ms @ ${result.sampleRateHz} Hz (in ${result.inferenceTimeMs} ms)",
            )
          }
          voiceRecorder.togglePreviewPlayback(result.wavPath)
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isSynthesizingTest = false,
              voiceStatusMessage = err.message ?: "${option.label} synthesis failed",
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
    _uiState.update { it.copy(isCameraActive = false, isCapturingSelfie = false, avatarStatusMessage = message) }
  }

  fun onSelfieCaptured(file: File) {
    onPortraitUriPicked(Uri.fromFile(file))
    _uiState.update { it.copy(isCameraActive = false, isCapturingSelfie = false) }
  }

  fun onPortraitUriPicked(uri: Uri) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(avatarStatusMessage = "Centering face & preparing 256×256 Ditto portrait…")
      }
      val outcome = withContext(Dispatchers.IO) {
        runCatching { PortraitCropper.decodeAndCropPortrait256(appContext, uri) }
      }
      outcome.onSuccess { cropped ->
        val lockNote = if (cropped.faceDetected) "Face locked (256×256)" else "Centered upper framing (256×256)"
        _uiState.update {
          it.copy(
            portraitCropBitmap = cropped.bitmap256,
            drivenAvatarBitmap = null,
            faceDetectedInCrop = cropped.faceDetected,
            avatarStatusMessage = "$lockNote — tap Enroll Video Clone to save.",
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(avatarStatusMessage = err.message ?: "Unable to decode portrait image")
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
      _uiState.update { it.copy(isEnrollingAvatar = true, avatarStatusMessage = "Extracting Ditto appearance & motion tensors…") }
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
            avatarStatusMessage = "Video Clone enrolled! Ready for live talking previews & MP4 export.",
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isEnrollingAvatar = false,
            avatarStatusMessage = err.message ?: "Ditto portrait enrollment failed",
          )
        }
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
          avatarStatusMessage = "Video clone cleared — capture a selfie or pick a photo.",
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
  onOpenSpark: () -> Unit,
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

  val wavPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.importVoiceWavUri(uri)
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) viewModel.onPortraitUriPicked(uri)
  }

  CloneStudioScreenContent(
    uiState = uiState,
    onSelectTab = viewModel::selectTab,
    onOpenModelManager = onOpenModelManager,
    onOpenSpark = onOpenSpark,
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
    onSaveVoiceClone = viewModel::saveVoiceClone,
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
            viewModel.reportCameraError(err.message ?: "Selfie capture failed")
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

@Composable
fun CloneStudioScreenContent(
  uiState: CloneStudioUiState,
  onSelectTab: (CloneStudioTab) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenSpark: () -> Unit,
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
  cameraViewContent: (@Composable () -> Unit)? = null,
) {
  val clone = uiState.cloneProfile
  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
        bottom = 104.dp,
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
          Column(modifier = Modifier.weight(1f)) {
            Text("Clone Studio", style = MaterialTheme.typography.headlineMedium)
            Text(
              text = "Create your reusable Voice & Video Clones for every clip",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          AssistChip(
            onClick = onOpenModelManager,
            leadingIcon = { Icon(Icons.Outlined.Memory, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("Models") },
            modifier = Modifier.testTag("clone_studio_models_button"),
          )
        }
      }

      // Reusable Creator Profile status pills
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        ) {
          StatusPill(
            text = if (clone.hasVoiceClone) {
              "Voice · ${String.format(Locale.US, "%.1f", clone.voiceRefDurationMs / 1000f)}s Ready"
            } else {
              "Voice · Needed"
            },
            accentColor = if (clone.hasVoiceClone) StudioSuccess else StudioWarning,
            modifier = Modifier.weight(1f),
          )
          StatusPill(
            text = if (clone.hasVideoClone) "Video · Enrolled" else "Video · Needed",
            accentColor = if (clone.hasVideoClone) StudioSuccess else StudioWarning,
            modifier = Modifier.weight(1f),
          )
        }
      }

      // Mode Switcher: Voice Clone vs Video Clone
      item {
        ExpressiveButtonGroupSelector(
          options = CloneStudioTab.entries,
          selectedOption = uiState.selectedTab,
          labelProvider = { it.label },
          onSelect = onSelectTab,
          testTagPrefix = "clone_studio_tab",
        )
      }

      if (uiState.selectedTab == CloneStudioTab.VOICE) {
        // Active Voice Clone Summary Card
        item {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text("Creator Voice Profile", style = MaterialTheme.typography.titleMedium)
                StatusPill(
                  text = when {
                    clone.hasVoiceClone && uiState.hasNeuralSpeakerEncoder -> "Neural x-vector Ready"
                    clone.hasVoiceClone -> "Sample Saved"
                    else -> "Step 1 Pending"
                  },
                  accentColor = if (clone.hasVoiceClone) StudioSuccess else StudioInfo,
                )
              }

              Text(
                text = if (uiState.hasNeuralSpeakerEncoder) {
                  "On-device ECAPA speaker encoder ready — Qwen3-TTS extracts your timbre x-vector directly from your sample."
                } else {
                  "Your voice sample is saved & drives Ditto lip-sync directly. Ming-3.0 synthesizes with its built-in studio voices until an on-device speaker encoder (.tflite) is installed."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )

              if (clone.hasVoiceClone) {
                val isPlayingRef = uiState.recorderState.isPlayingPreview &&
                  uiState.recorderState.playingPath == clone.voiceRefWavPath
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  ExpressiveOutlinedPillButton(
                    text = if (isPlayingRef) "Stop Sample" else "Play My Sample",
                    icon = if (isPlayingRef) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    onClick = { onPlayAudioPath(clone.voiceRefWavPath) },
                    modifier = Modifier.weight(1f),
                  )
                  ExpressiveOutlinedPillButton(
                    text = "Reset",
                    icon = Icons.Outlined.DeleteOutline,
                    onClick = onClearVoiceClone,
                  )
                }
              }
            }
          }
        }

        // Step 1: Record or Import Calibration Sample
        item {
          val rec = uiState.recorderState
          val stagedPath = uiState.activeVoiceSamplePath
          val canSave = !uiState.isEnrollingVoice && !rec.isRecording && !stagedPath.isNullOrBlank()
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text("Step 1 · Record Calibration Sample", style = MaterialTheme.typography.titleSmall)
                Text(
                  text = formatTimecode(rec.elapsedMs),
                  style = MaterialTheme.typography.titleSmall,
                  color = if (rec.isRecording) StudioDanger else MaterialTheme.colorScheme.primary,
                )
              }

              OutlinedTextField(
                value = uiState.calibrationTranscript,
                onValueChange = onTranscriptChange,
                label = { Text("Read aloud cleanly (6–15s recommended)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
              )

              AudioLevelMeterBar(
                level = rec.currentAmplitude,
                peakHold = rec.peakHoldAmplitude,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(10.dp),
              )

              WaveformVisualizer(
                amplitudes = rec.waveformHistory,
                activeColor = when {
                  rec.isRecording && rec.isPaused -> StudioWarning
                  rec.isRecording -> StudioDanger
                  else -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(56.dp),
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              ) {
                ExpressivePrimaryButton(
                  text = if (rec.isRecording) "Stop Recording" else "Record Sample",
                  icon = if (rec.isRecording) Icons.Rounded.Stop else Icons.Outlined.Mic,
                  onClick = onToggleRecordVoice,
                  modifier = Modifier
                    .weight(1f)
                    .testTag("clone_voice_record_button"),
                )
                if (rec.isRecording) {
                  ExpressiveOutlinedPillButton(
                    text = if (rec.isPaused) "Resume" else "Pause",
                    icon = if (rec.isPaused) Icons.Rounded.PlayArrow else Icons.Outlined.Pause,
                    onClick = onTogglePauseRecord,
                  )
                } else {
                  ExpressiveOutlinedPillButton(
                    text = "Import WAV",
                    icon = Icons.Outlined.FolderOpen,
                    onClick = onImportWav,
                    modifier = Modifier.testTag("clone_voice_import_button"),
                  )
                }
              }

              ExpressivePrimaryButton(
                text = if (uiState.isEnrollingVoice) "Saving Voice Clone…" else "Save Voice Clone",
                icon = Icons.Outlined.VerifiedUser,
                enabled = canSave,
                onClick = onSaveVoiceClone,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("clone_voice_save_button"),
              )

              uiState.voiceStatusMessage?.let { msg ->
                Text(
                  text = msg,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }

        // Step 2: Test Speak With Neural Engine
        item {
          val selectedReady = uiState.bundleReadiness[uiState.selectedVoiceEngine]?.ready ?: true
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text("Step 2 · Test Speech Engine", style = MaterialTheme.typography.titleSmall)
                StatusPill(
                  text = if (selectedReady) "Engine Ready" else "Weights Needed",
                  accentColor = if (selectedReady) StudioSuccess else StudioWarning,
                )
              }

              ExpressiveButtonGroupSelector(
                options = NeuralVoiceOption.entries,
                selectedOption = uiState.selectedVoiceEngine,
                labelProvider = { it.label },
                onSelect = onSelectVoiceEngine,
              )

              OutlinedTextField(
                value = uiState.testPhrase,
                onValueChange = onTestPhraseChange,
                label = { Text("Type a test sentence") },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              ) {
                ExpressivePrimaryButton(
                  text = if (uiState.isSynthesizingTest) "Synthesizing…" else "Synthesize & Play",
                  icon = Icons.Outlined.RecordVoiceOver,
                  enabled = !uiState.isSynthesizingTest && !uiState.audioEngineState.isLoading,
                  onClick = onSynthesizeAndPlayTest,
                  modifier = Modifier
                    .weight(1f)
                    .testTag("clone_voice_test_button"),
                )
                ExpressiveOutlinedPillButton(
                  text = "Spark Script",
                  icon = Icons.Outlined.AutoAwesome,
                  onClick = onOpenSpark,
                )
              }
            }
          }
        }
      } else {
        // VIDEO CLONE TAB (Ditto TalkingHead 6-Subgraph)
        item {
          val dittoReady = uiState.dittoBundleStatus?.ready == true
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
                    // Subtle face-framing oval overlay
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
                      contentDescription = "Live Ditto animated video clone",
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
                        text = when {
                          clone.hasVideoClone -> "Video Clone Enrolled (256×256)"
                          uiState.faceDetectedInCrop == true -> "Face Locked — ready to enroll"
                          else -> "Portrait Cropped — ready to enroll"
                        },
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
                        text = "Take a front-facing selfie or pick a clear headshot photo",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.88f),
                      )
                      Text(
                        text = "One-time 256×256 enrollment creates your reusable Video Clone",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.6f),
                      )
                    }
                  }
                }

                // HUD Pill
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
                    .padding(StudioSpacing.sm),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.64f),
                  ) {
                    val label = when {
                      uiState.isCameraActive -> "FRONT SELFIE GUIDE"
                      uiState.isPreviewingTalkingAvatar -> "DITTO LIVE · ${String.format(Locale.US, "%.1f", uiState.dittoState.lastFrameTimeMs)} ms"
                      clone.hasVideoClone -> "DITTO 256×256 ENROLLED"
                      else -> "DITTO VIDEO CLONE"
                    }
                    Text(
                      text = label,
                      style = MaterialTheme.typography.labelSmall,
                      color = ChartreuseElectric,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                  }
                  if (uiState.isEnrollingAvatar || uiState.dittoState.isLoading) {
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

                Text("Accelerator Preference", style = MaterialTheme.typography.labelMedium)
                ExpressiveButtonGroupSelector(
                  options = listOf(AvatarAccelerator.GPU, AvatarAccelerator.CPU),
                  selectedOption = if (uiState.selectedAccelerator == AvatarAccelerator.NPU) AvatarAccelerator.GPU else uiState.selectedAccelerator,
                  labelProvider = { it.label },
                  onSelect = onSelectAccelerator,
                )

                ExpressivePrimaryButton(
                  text = if (uiState.isEnrollingAvatar) "Enrolling Ditto Clone…" else "Create Video Clone (Ditto)",
                  icon = Icons.Outlined.Face,
                  enabled = !uiState.isEnrollingAvatar && !uiState.dittoState.isLoading && uiState.portraitCropBitmap != null,
                  onClick = onEnrollVideoClone,
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("clone_video_enroll_button"),
                )

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  ExpressivePrimaryButton(
                    text = if (uiState.isPreviewingTalkingAvatar) "Stop Preview" else "Preview Talking Clone",
                    icon = if (uiState.isPreviewingTalkingAvatar) Icons.Rounded.Stop else Icons.Outlined.GraphicEq,
                    enabled = clone.hasVideoClone && uiState.driveableAudioPath != null && !uiState.dittoState.isLoading,
                    onClick = onToggleTalkingPreview,
                    modifier = Modifier
                      .weight(1f)
                      .testTag("clone_video_preview_talking_button"),
                  )
                  if (clone.hasVideoClone) {
                    ExpressiveOutlinedPillButton(
                      text = "Reset",
                      icon = Icons.Outlined.DeleteOutline,
                      onClick = onClearVideoClone,
                    )
                  }
                }

                if (!dittoReady) {
                  Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StudioWarning.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(StudioSpacing.sm),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Text(
                        text = "Ditto models: ${uiState.dittoBundleStatus?.presentFiles ?: 0}/6 subgraphs installed",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                      )
                      AssistChip(
                        onClick = onOpenModelManager,
                        label = { Text("Manage") },
                        trailingIcon = {
                          Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                      )
                    }
                  }
                } else {
                  StatusPill(
                    text = "Ditto TalkingHead: 6/6 subgraphs ready (${uiState.activePhase.name})",
                    accentColor = StudioSuccess,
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
