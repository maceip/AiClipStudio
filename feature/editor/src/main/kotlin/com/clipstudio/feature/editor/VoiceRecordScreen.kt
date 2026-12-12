package com.clipstudio.feature.editor

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PersonPin
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.WaveformVisualizer
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.audio.VoiceRecorderEngine
import com.clipstudio.core.media.audio.VoiceRecorderState
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AudioGenEngineState
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StoryBeat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject

enum class NeuralVoiceOption(
  val label: String,
  val primaryBundleId: String?,
  val fallbackBundleId: String? = null,
) {
  SYSTEM_TTS("System TTS", primaryBundleId = null),
  MING_3_0("Ming-3.0 0.5B", primaryBundleId = ModelHarnessRegistry.BUNDLE_MING_TTS),
  QWEN3_TTS(
    label = "Qwen3-TTS",
    primaryBundleId = ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
    fallbackBundleId = ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT,
  ),
}

data class VoiceRecordUiState(
  val clip: ClipProject? = null,
  val selectedBeatId: String? = null,
  val recorderState: VoiceRecorderState = VoiceRecorderState(),
  val isSpeakingTts: Boolean = false,
  val isSynthesizingTts: Boolean = false,
  val isEnrollingVoice: Boolean = false,
  val selectedVoice: NeuralVoiceOption = NeuralVoiceOption.MING_3_0,
  val audioEngineState: AudioGenEngineState = AudioGenEngineState(),
  val bundleReadiness: Map<NeuralVoiceOption, BundleDiskStatus?> = emptyMap(),
  val creatorCloneProfile: CreatorCloneProfile = CreatorCloneProfile(),
  val hasNeuralSpeakerEncoder: Boolean = false,
  val statusMessage: String? = null,
  /** Beats finished / to do in the running "speak all" job; both 0 when idle. */
  val speakDone: Int = 0,
  val speakTotal: Int = 0,
  val speakingBeatId: String? = null,
  val speakError: String? = null,
) {
  /** A clone counts only when the files the speech model reads really exist. */
  val clonedVoicePath: String?
    get() = creatorCloneProfile.voiceSpeakerBinPath?.takeIf { path ->
      val bin = File(path)
      bin.name == "ming_voice.bin" && bin.isFile && File(bin.parentFile, "ming_voice.txt").isFile
    }

  val selectedBeat: StoryBeat?
    get() = clip?.beats?.firstOrNull { it.id == selectedBeatId } ?: clip?.beats?.firstOrNull()

  val enrollableWavPath: String?
    get() = selectedBeat?.voiceoverPath?.takeIf { it.isNotBlank() && File(it).isFile }
      ?: recorderState.lastRecordedPath?.takeIf { it.isNotBlank() && File(it).isFile }
      ?: clip?.voiceoverPath?.takeIf { it.isNotBlank() && File(it).isFile }
}

@HiltViewModel
class VoiceRecordViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  private val creatorCloneStore: CreatorCloneStore,
  private val settingsRepository: SettingsRepository,
  private val voiceRecorder: VoiceRecorderEngine,
  private val ttsEngine: OnDeviceTtsEngine,
  private val audioGenEngine: AudioGenEngine,
  private val harnessRegistry: ModelHarnessRegistry,
) : ViewModel() {

  private val _uiState = MutableStateFlow(VoiceRecordUiState())
  val uiState: StateFlow<VoiceRecordUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null
  private var lastPersistedTakePath: String? = null
  private var preferredVoiceBundleId: String = ModelHarnessRegistry.BUNDLE_MING_TTS

  init {
    viewModelScope.launch {
      settingsRepository.settings.collect { settings ->
        preferredVoiceBundleId = settings.selectedVoiceBundleId
        val mapped = when (settings.speechEngine) {
          SpeechEnginePreference.SYSTEM_TTS -> NeuralVoiceOption.SYSTEM_TTS
          SpeechEnginePreference.MING_3_0 -> NeuralVoiceOption.MING_3_0
          SpeechEnginePreference.QWEN3_TTS -> NeuralVoiceOption.QWEN3_TTS
        }
        _uiState.update { it.copy(selectedVoice = mapped) }
      }
    }
  }

  fun bind(clipId: String) {
    if (boundClipId == clipId) return
    boundClipId = clipId
    refreshBundleReadiness()
    viewModelScope.launch {
      combine(
        clipRepository.observeClip(clipId),
        voiceRecorder.state,
        ttsEngine.isSpeaking,
        audioGenEngine.state,
        creatorCloneStore.profile,
      ) { clip, rec, speaking, engineState, cloneProfile ->
        CombinedBoothState(clip, rec, speaking, engineState, cloneProfile)
      }.collect { (clip, rec, speaking, engineState, cloneProfile) ->
        val finishedTake = rec.lastRecordedTake
        if (
          finishedTake != null &&
          !rec.isRecording &&
          finishedTake.clipId == clipId &&
          finishedTake.filePath != lastPersistedTakePath
        ) {
          lastPersistedTakePath = finishedTake.filePath
          if (finishedTake.beatId != null) {
            clipRepository.attachBeatVoiceover(clipId, finishedTake.beatId!!, finishedTake.filePath)
          } else {
            clipRepository.attachVoiceover(clipId, finishedTake.filePath)
          }
        }

        _uiState.update { current ->
          current.copy(
            clip = clip,
            selectedBeatId = current.selectedBeatId ?: clip?.beats?.firstOrNull()?.id,
            recorderState = rec,
            isSpeakingTts = speaking,
            audioEngineState = engineState,
            creatorCloneProfile = cloneProfile,
          )
        }
      }
    }
  }

  fun refreshBundleReadiness() {
    viewModelScope.launch {
      val (readiness, hasEncoder) = withContext(Dispatchers.IO) {
        val map = NeuralVoiceOption.entries.associateWith { option ->
          val bundleId = resolveBundleId(option)
          bundleId?.let { harnessRegistry.inspectBundleOnDisk(it) }
        }
        map to audioGenEngine.hasNeuralSpeakerEncoder()
      }
      _uiState.update { current ->
        current.copy(
          bundleReadiness = readiness,
          hasNeuralSpeakerEncoder = hasEncoder,
        )
      }
    }
  }

  private fun resolveBundleId(option: NeuralVoiceOption): String? {
    val primary = option.primaryBundleId ?: return null
    if (harnessRegistry.inspectBundleOnDisk(primary).ready) return primary
    val fallback = option.fallbackBundleId
    if (fallback != null && harnessRegistry.inspectBundleOnDisk(fallback).ready) return fallback
    return primary
  }

  fun selectNeuralVoice(option: NeuralVoiceOption) {
    refreshBundleReadiness()
    val pref = when (option) {
      NeuralVoiceOption.SYSTEM_TTS -> SpeechEnginePreference.SYSTEM_TTS
      NeuralVoiceOption.MING_3_0 -> SpeechEnginePreference.MING_3_0
      NeuralVoiceOption.QWEN3_TTS -> SpeechEnginePreference.QWEN3_TTS
    }
    viewModelScope.launch {
      settingsRepository.setSpeechEngine(pref)
    }
    val statusNote = when (option) {
      NeuralVoiceOption.SYSTEM_TTS -> "System TTS selected (built-in Android voice)"
      NeuralVoiceOption.MING_3_0, NeuralVoiceOption.QWEN3_TTS -> {
        val status = _uiState.value.bundleReadiness[option]
        if (status?.ready == true) {
          "${option.label} selected (${status.presentFiles}/${status.totalFiles} files ready)"
        } else {
          "${option.label} selected — weights not installed yet; tap Bake Beat or check AI Models"
        }
      }
    }
    _uiState.update { it.copy(selectedVoice = option, statusMessage = statusNote) }
  }

  fun selectBeat(beatId: String) {
    if (_uiState.value.recorderState.isRecording) return
    _uiState.update { it.copy(selectedBeatId = beatId) }
  }

  fun startOrStopRecording(clipId: String) {
    val rec = _uiState.value.recorderState
    if (rec.isRecording) {
      val label = _uiState.value.selectedBeat?.role?.displayTitle ?: "Clip"
      viewModelScope.launch {
        voiceRecorder.stopRecordingAsync()
        _uiState.update { it.copy(statusMessage = "$label voiceover saved to Room & linked on timeline") }
      }
    } else {
      val beat = _uiState.value.selectedBeat
      voiceRecorder.startRecording(clipId, beat?.id)
      val label = beat?.role?.displayTitle ?: "Clip"
      _uiState.update { it.copy(statusMessage = "Recording $label beat (44.1 kHz PCM WAV)…") }
    }
  }

  fun reportPermissionError(message: String) {
    _uiState.update { it.copy(speakError = message) }
  }

  fun togglePauseResume() {
    val rec = _uiState.value.recorderState
    if (!rec.isRecording) return
    if (rec.isPaused) {
      voiceRecorder.resumeRecording()
      _uiState.update { it.copy(statusMessage = "Recording resumed") }
    } else {
      voiceRecorder.pauseRecording()
      _uiState.update { it.copy(statusMessage = "Recording paused — tap Resume to continue take") }
    }
  }

  fun retakeBeat(clipId: String, beat: StoryBeat) {
    viewModelScope.launch {
      if (_uiState.value.recorderState.isRecording) {
        voiceRecorder.stopRecordingAsync()
      }
      voiceRecorder.deleteAudioFile(beat.voiceoverPath)
      clipRepository.attachBeatVoiceover(clipId, beat.id, null)
      _uiState.update {
        it.copy(
          selectedBeatId = beat.id,
          statusMessage = "Retaking ${beat.role.displayTitle} beat…",
        )
      }
      voiceRecorder.startRecording(clipId, beat.id)
    }
  }

  fun toggleBeatPlayback(path: String?) {
    voiceRecorder.togglePreviewPlayback(path)
  }

  fun speakSelectedBeatTts() {
    val script = _uiState.value.selectedBeat?.narration
      ?: _uiState.value.clip?.beats?.joinToString(" ") { it.narration }.orEmpty()
    if (script.isBlank()) return
    viewModelScope.launch {
      if (_uiState.value.isSpeakingTts) {
        ttsEngine.stopSpeaking()
      } else {
        ttsEngine.speakPreview(script)
      }
    }
  }

  fun synthesizeTtsForSelectedBeat() {
    val clip = _uiState.value.clip ?: return
    val beat = _uiState.value.selectedBeat
    synthesizeTargetBeats(clip, listOfNotNull(beat))
  }

  fun synthesizeAllBeats() {
    val clip = _uiState.value.clip ?: return
    if (clip.beats.isEmpty()) return
    synthesizeTargetBeats(clip, clip.beats)
  }

  private var speakJob: kotlinx.coroutines.Job? = null

  fun speakBeat(beat: StoryBeat) {
    val clip = _uiState.value.clip ?: return
    synthesizeTargetBeats(clip, listOf(beat))
  }

  fun cancelSpeaking() {
    speakJob?.cancel()
    speakJob = null
    audioGenEngine.cancelSynthesis()
    ttsEngine.stopSpeaking()
    _uiState.update {
      it.copy(
        isSynthesizingTts = false,
        speakDone = 0,
        speakTotal = 0,
        speakingBeatId = null,
        statusMessage = null,
      )
    }
  }

  fun updateBeatNarration(beatId: String, newNarration: String) {
    val clip = _uiState.value.clip ?: return
    val trimmed = newNarration.trim()
    if (trimmed.isBlank()) return
    val existing = clip.beats.firstOrNull { it.id == beatId } ?: return
    val narrationChanged = existing.narration.trim() != trimmed
    val updatedBeats = clip.beats.map { beat ->
      if (beat.id == beatId) {
        val nextHeadline = beat.headline.trim().ifBlank {
          trimmed.split(Regex("\\s+")).take(6).joinToString(" ").ifBlank { beat.role.displayTitle }
        }
        beat.copy(
          narration = trimmed,
          headline = nextHeadline,
          voiceoverPath = if (narrationChanged) null else beat.voiceoverPath,
        )
      } else {
        beat
      }
    }
    viewModelScope.launch {
      clipRepository.updateClipScriptPreservingMedia(
        clipId = clip.id,
        title = clip.title,
        ideaPrompt = clip.ideaPrompt,
        deskTag = clip.deskTag,
        beats = updatedBeats,
        clearVoiceoverBeatIds = if (narrationChanged) setOf(beatId) else emptySet(),
      )
    }
  }

  /** Speaks beats using the user's selected speech engine (Ming-3.0 clone, Qwen3-TTS, or System TTS). */
  private fun synthesizeTargetBeats(clip: ClipProject, beats: List<StoryBeat>) {
    val targets = beats.filter { it.narration.isNotBlank() }
    if (targets.isEmpty() || _uiState.value.isSynthesizingTts) return
    val selectedVoice = _uiState.value.selectedVoice
    val clonePath = _uiState.value.clonedVoicePath
    if (selectedVoice == NeuralVoiceOption.MING_3_0 && clonePath == null) {
      _uiState.update { it.copy(speakError = "Clone your voice first.") }
      return
    }

    speakJob = viewModelScope.launch {
      try {
        _uiState.update {
          it.copy(
            isSynthesizingTts = true,
            speakDone = 0,
            speakTotal = targets.size,
            speakingBeatId = null,
            speakError = null,
            statusMessage = when (selectedVoice) {
              NeuralVoiceOption.SYSTEM_TTS -> "Preparing System TTS…"
              NeuralVoiceOption.MING_3_0 -> "Loading Ming-3.0 speech model…"
              NeuralVoiceOption.QWEN3_TTS -> "Loading Qwen3-TTS speech model…"
            },
          )
        }

        if (selectedVoice == NeuralVoiceOption.SYSTEM_TTS) {
          for ((idx, beat) in targets.withIndex()) {
            _uiState.update {
              it.copy(speakingBeatId = beat.id, statusMessage = "Speaking beat ${idx + 1} of ${targets.size}…")
            }
            val synthRes = ttsEngine.synthesizeScriptToWav(
              clipId = clip.id,
              script = beat.narration,
              beatId = beat.id,
            )
            if (synthRes.isFailure) {
              val msg = "Beat ${idx + 1} could not be spoken. " + (synthRes.exceptionOrNull()?.message.orEmpty())
              _uiState.update {
                it.copy(
                  isSynthesizingTts = false,
                  speakDone = 0,
                  speakTotal = 0,
                  speakingBeatId = null,
                  statusMessage = null,
                  speakError = msg,
                )
              }
              return@launch
            }
            clipRepository.attachBeatVoiceover(clip.id, beat.id, synthRes.getOrThrow().absolutePath)
            _uiState.update { it.copy(speakDone = idx + 1) }
          }
          _uiState.update {
            it.copy(
              isSynthesizingTts = false,
              speakDone = 0,
              speakTotal = 0,
              speakingBeatId = null,
              statusMessage = null,
            )
          }
          return@launch
        }

        val preferredBackend = runCatching {
          settingsRepository.settings.first().preferredBackend
        }.getOrDefault(LlmBackend.GPU)

        val bundleId = when (selectedVoice) {
          NeuralVoiceOption.MING_3_0 -> ModelHarnessRegistry.BUNDLE_MING_TTS
          NeuralVoiceOption.QWEN3_TTS -> {
            val fromSettings = preferredVoiceBundleId.takeIf {
              it == ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B ||
                it == ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT
            }
            if (fromSettings != null && withContext(Dispatchers.IO) { harnessRegistry.inspectBundleOnDisk(fromSettings).ready }) {
              fromSettings
            } else {
              withContext(Dispatchers.IO) { resolveBundleId(NeuralVoiceOption.QWEN3_TTS) }
                ?: ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B
            }
          }
          NeuralVoiceOption.SYSTEM_TTS -> error("Unreachable")
        }

        val engineState = audioGenEngine.state.value
        if (!engineState.isReady || engineState.activeBundleId != bundleId) {
          val loadResult = audioGenEngine.loadBundle(bundleId, preferredBackend)
          if (loadResult.isFailure) {
            val msg = "The speech model could not be loaded. " + (loadResult.exceptionOrNull()?.message.orEmpty())
            _uiState.update {
              it.copy(
                isSynthesizingTts = false,
                speakDone = 0,
                speakTotal = 0,
                statusMessage = null,
                speakError = msg,
              )
            }
            return@launch
          }
        }

        val speakerPath = if (selectedVoice == NeuralVoiceOption.MING_3_0) {
          clonePath
        } else {
          _uiState.value.creatorCloneProfile.voiceRefWavPath?.takeIf { it.isNotBlank() && File(it).isFile }
            ?: clonePath
        }

        for ((idx, beat) in targets.withIndex()) {
          _uiState.update {
            it.copy(speakingBeatId = beat.id, statusMessage = "Speaking beat ${idx + 1} of ${targets.size}…")
          }
          val synthRes = audioGenEngine.synthesizeBeat(
            AudioSynthesisRequest(
              clipId = clip.id,
              beatId = beat.id,
              text = beat.narration,
              languageTag = "en",
              speakerEmbeddingPath = speakerPath,
              preferredAccelerator = preferredBackend,
            ),
          )
          if (synthRes.isFailure) {
            val msg = "Beat ${idx + 1} could not be spoken. " + (synthRes.exceptionOrNull()?.message.orEmpty())
            _uiState.update {
              it.copy(
                isSynthesizingTts = false,
                speakDone = 0,
                speakTotal = 0,
                speakingBeatId = null,
                statusMessage = null,
                speakError = msg,
              )
            }
            return@launch
          }
          val synthesis = synthRes.getOrThrow()
          if (selectedVoice == NeuralVoiceOption.MING_3_0 && !synthesis.usedClonedSpeaker) {
            val msg = "Beat ${idx + 1} did not use your cloned voice (${synthesis.speakerLabel})."
            _uiState.update {
              it.copy(
                isSynthesizingTts = false,
                speakDone = 0,
                speakTotal = 0,
                speakingBeatId = null,
                statusMessage = null,
                speakError = msg,
              )
            }
            return@launch
          }
          clipRepository.attachBeatVoiceover(clip.id, beat.id, synthesis.wavPath)
          _uiState.update { it.copy(speakDone = idx + 1) }
        }
        _uiState.update {
          it.copy(
            isSynthesizingTts = false,
            speakDone = 0,
            speakTotal = 0,
            speakingBeatId = null,
            statusMessage = null,
          )
        }
      } catch (c: CancellationException) {
        _uiState.update {
          it.copy(
            isSynthesizingTts = false,
            speakDone = 0,
            speakTotal = 0,
            speakingBeatId = null,
            statusMessage = null,
          )
        }
        throw c
      }
    }
  }

  fun enrollVoiceReference() {
    val wavPath = _uiState.value.enrollableWavPath
    if (wavPath.isNullOrBlank()) {
      _uiState.update {
        it.copy(statusMessage = "Record a beat take or open Clone Studio to create your Voice Clone")
      }
      return
    }
    val beat = _uiState.value.selectedBeat
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isEnrollingVoice = true,
          statusMessage = "Saving ${File(wavPath).name} as your Creator Voice Clone…",
        )
      }
      audioGenEngine.enrollVoiceReference(
        referenceWavPath = wavPath,
        referenceTranscript = beat?.narration.orEmpty(),
        profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      ).onSuccess { outBin ->
        val ref24k = File(outBin.parentFile, "ref_44k.wav").takeIf { it.isFile }?.absolutePath ?: wavPath
        val durationMs = withContext(Dispatchers.IO) {
          runCatching { PcmAudioResampler.parsePcm16MonoWav(File(ref24k)).durationMs }.getOrDefault(0L)
        }
        creatorCloneStore.saveVoiceClone(
          profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          refWavPath = ref24k,
          speakerBinPath = outBin.absolutePath,
          transcript = beat?.narration.orEmpty(),
          durationMs = durationMs,
          usesNeuralEncoder = audioGenEngine.hasNeuralSpeakerEncoder(),
          displayName = _uiState.value.creatorCloneProfile.voiceDisplayName,
        )
        _uiState.update {
          it.copy(
            isEnrollingVoice = false,
            statusMessage = "Voice Clone saved (${outBin.name}) and synced across your studio!",
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isEnrollingVoice = false,
            statusMessage = err.message ?: "Voice reference enrollment failed",
          )
        }
      }
    }
  }

  override fun onCleared() {
    speakJob?.cancel()
    audioGenEngine.cancelSynthesis()
    voiceRecorder.stopRecording()
    voiceRecorder.stopPreview()
    ttsEngine.stopSpeaking()
    super.onCleared()
  }

  private data class CombinedBoothState(
    val clip: ClipProject?,
    val recorder: VoiceRecorderState,
    val isSpeaking: Boolean,
    val audioEngine: AudioGenEngineState,
    val creatorClone: CreatorCloneProfile,
  )
}

@Composable
fun VoiceRecordScreen(
  clipId: String,
  onBack: () -> Unit,
  onOpenCloneStudio: () -> Unit = {},
  onOpenAvatar: (String) -> Unit = {},
  onNext: (String) -> Unit = {},
  viewModel: VoiceRecordViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  var pendingRecordBeat by remember { mutableStateOf<StoryBeat?>(null) }

  val micPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    val beat = pendingRecordBeat
    pendingRecordBeat = null
    if (granted && beat != null) {
      viewModel.selectBeat(beat.id)
      viewModel.startOrStopRecording(clipId)
    } else if (!granted) {
      viewModel.reportPermissionError("Microphone permission is required to record a beat directly.")
    }
  }

  LaunchedEffect(clipId) {
    viewModel.bind(clipId)
  }

  VoiceRecordScreenContent(
    uiState = uiState,
    onBack = onBack,
    onOpenCloneStudio = onOpenCloneStudio,
    onSpeakAll = viewModel::synthesizeAllBeats,
    onCancelSpeaking = viewModel::cancelSpeaking,
    onSpeakBeat = viewModel::speakBeat,
    onToggleBeatPlayback = viewModel::toggleBeatPlayback,
    onUpdateBeatNarration = viewModel::updateBeatNarration,
    onNext = { onNext(clipId) },
    onOpenAvatar = { onOpenAvatar(clipId) },
    onRecordBeat = { beat ->
      if (uiState.recorderState.isRecording) {
        viewModel.startOrStopRecording(clipId)
      } else {
        val hasMic = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
          viewModel.selectBeat(beat.id)
          viewModel.startOrStopRecording(clipId)
        } else {
          pendingRecordBeat = beat
          micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
      }
    },
  )
}

@Composable
internal fun AudioLevelMeterBar(
  level: Float,
  peakHold: Float,
  modifier: Modifier = Modifier,
) {
  val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
  Canvas(modifier = modifier) {
    val segments = 24
    val gap = 3.dp.toPx()
    val segW = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(2f)
    val activeSegments = (level.coerceIn(0f, 1f) * segments).toInt()
    val peakSegment = (peakHold.coerceIn(0f, 1f) * (segments - 1)).toInt()

    for (i in 0 until segments) {
      val segColor = when {
        i >= segments * 0.85f -> StudioDanger
        i >= segments * 0.65f -> StudioWarning
        else -> StudioSuccess
      }
      val lit = i < activeSegments || (peakHold > 0.08f && i == peakSegment)
      drawRoundRect(
        color = if (lit) segColor else trackColor,
        topLeft = Offset(i * (segW + gap), 0f),
        size = Size(segW, size.height),
        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
      )
    }
  }
}
