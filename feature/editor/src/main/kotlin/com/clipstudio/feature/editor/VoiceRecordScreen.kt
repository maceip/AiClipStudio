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
import com.clipstudio.core.model.StoryBeat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
) {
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
  private val voiceRecorder: VoiceRecorderEngine,
  private val ttsEngine: OnDeviceTtsEngine,
  private val audioGenEngine: AudioGenEngine,
  private val harnessRegistry: ModelHarnessRegistry,
) : ViewModel() {

  private val _uiState = MutableStateFlow(VoiceRecordUiState())
  val uiState: StateFlow<VoiceRecordUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null
  private var lastPersistedTakePath: String? = null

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
    val readiness = NeuralVoiceOption.entries.associateWith { option ->
      val bundleId = resolveBundleId(option)
      bundleId?.let { harnessRegistry.inspectBundleOnDisk(it) }
    }
    val hasEncoder = audioGenEngine.hasNeuralSpeakerEncoder()
    _uiState.update { current ->
      val preferredVoice = if (
        readiness[NeuralVoiceOption.MING_3_0]?.ready == false &&
        readiness[NeuralVoiceOption.QWEN3_TTS]?.ready == false
      ) {
        NeuralVoiceOption.SYSTEM_TTS
      } else {
        current.selectedVoice
      }
      current.copy(
        bundleReadiness = readiness,
        hasNeuralSpeakerEncoder = hasEncoder,
        selectedVoice = preferredVoice,
      )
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
    val statusNote = when (option) {
      NeuralVoiceOption.SYSTEM_TTS -> "System TTS selected (built-in Android voice)"
      NeuralVoiceOption.MING_3_0, NeuralVoiceOption.QWEN3_TTS -> {
        val status = _uiState.value.bundleReadiness[option]
        if (status?.ready == true) {
          "${option.label} selected (${status.presentFiles}/${status.totalFiles} files ready)"
        } else {
          "${option.label} selected — weights not installed yet; tap Bake Beat or check Model Manager"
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
      voiceRecorder.stopRecording()
      val label = _uiState.value.selectedBeat?.role?.displayTitle ?: "Clip"
      _uiState.update { it.copy(statusMessage = "$label voiceover saved to Room & linked on timeline") }
    } else {
      val beat = _uiState.value.selectedBeat
      voiceRecorder.startRecording(clipId, beat?.id)
      val label = beat?.role?.displayTitle ?: "Clip"
      _uiState.update { it.copy(statusMessage = "Recording $label beat (44.1 kHz PCM WAV)…") }
    }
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
    if (_uiState.value.recorderState.isRecording) {
      voiceRecorder.stopRecording()
    }
    viewModelScope.launch {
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

  private fun synthesizeTargetBeats(clip: ClipProject, beats: List<StoryBeat>) {
    val targets = beats.filter { it.narration.isNotBlank() }
    if (targets.isEmpty()) return
    val selectedVoice = _uiState.value.selectedVoice
    val activeSpeakerBin = _uiState.value.creatorCloneProfile.voiceSpeakerBinPath
      ?: audioGenEngine.state.value.enrolledSpeakerPath

    viewModelScope.launch {
      if (selectedVoice == NeuralVoiceOption.SYSTEM_TTS) {
        _uiState.update { it.copy(isSynthesizingTts = true, statusMessage = "Synthesizing System TTS (0/${targets.size})…") }
        for ((idx, beat) in targets.withIndex()) {
          _uiState.update { it.copy(statusMessage = "Synthesizing beat ${idx + 1}/${targets.size}…") }
          val res = ttsEngine.synthesizeScriptToWav(clip.id, beat.narration, beat.id)
          if (res.isFailure) {
            _uiState.update {
              it.copy(
                isSynthesizingTts = false,
                statusMessage = res.exceptionOrNull()?.message ?: "System TTS synthesis unavailable",
              )
            }
            return@launch
          }
          val file = res.getOrThrow()
          clipRepository.attachBeatVoiceover(clip.id, beat.id, file.absolutePath)
        }
        _uiState.update {
          it.copy(
            isSynthesizingTts = false,
            statusMessage = "System TTS linked across ${targets.size} beat(s)",
          )
        }
        return@launch
      }

      val bundleId = resolveBundleId(selectedVoice) ?: return@launch
      _uiState.update {
        it.copy(
          isSynthesizingTts = true,
          statusMessage = "Loading ${selectedVoice.label} ($bundleId)…",
        )
      }
      val engineState = audioGenEngine.state.value
      if (!engineState.isReady || engineState.activeBundleId != bundleId) {
        val loadResult = audioGenEngine.loadBundle(bundleId, LlmBackend.GPU)
        if (loadResult.isFailure) {
          val msg = loadResult.exceptionOrNull()?.message ?: "Unable to load ${selectedVoice.label}"
          _uiState.update { it.copy(isSynthesizingTts = false, statusMessage = msg) }
          return@launch
        }
      }

      var lastResultInfo = ""
      for ((idx, beat) in targets.withIndex()) {
        _uiState.update {
          it.copy(statusMessage = "Baking ${selectedVoice.label} beat ${idx + 1}/${targets.size} (${beat.role.displayTitle})…")
        }
        val request = AudioSynthesisRequest(
          clipId = clip.id,
          beatId = beat.id,
          text = beat.narration,
          languageTag = "en",
          speakerEmbeddingPath = activeSpeakerBin,
          preferredAccelerator = LlmBackend.GPU,
        )
        val synthRes = audioGenEngine.synthesizeBeat(request)
        if (synthRes.isFailure) {
          _uiState.update {
            it.copy(
              isSynthesizingTts = false,
              statusMessage = synthRes.exceptionOrNull()?.message ?: "${selectedVoice.label} synthesis failed",
            )
          }
          return@launch
        }
        val result = synthRes.getOrThrow()
        clipRepository.attachBeatVoiceover(clip.id, beat.id, result.wavPath)
        lastResultInfo = "${result.sampleRateHz} Hz, ${result.durationMs} ms audio in ${result.inferenceTimeMs} ms on ${result.backendUsed.name}"
      }
      _uiState.update {
        it.copy(
          isSynthesizingTts = false,
          statusMessage = if (targets.size == 1) {
            "${selectedVoice.label} baked ($lastResultInfo)"
          } else {
            "${selectedVoice.label} baked all ${targets.size} beats ($lastResultInfo)"
          },
        )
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
        val ref24k = File(outBin.parentFile, "ref_24k.wav").takeIf { it.isFile }?.absolutePath ?: wavPath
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
  viewModel: VoiceRecordViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  var hasMicPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  var pendingRetakeBeat by remember { mutableStateOf<StoryBeat?>(null) }

  val micPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasMicPermission = granted
    if (granted) {
      val retake = pendingRetakeBeat
      pendingRetakeBeat = null
      if (retake != null) {
        viewModel.retakeBeat(clipId, retake)
      } else {
        viewModel.startOrStopRecording(clipId)
      }
    }
  }

  LaunchedEffect(clipId) {
    viewModel.bind(clipId)
  }

  VoiceRecordScreenContent(
    uiState = uiState,
    onBack = onBack,
    onOpenCloneStudio = onOpenCloneStudio,
    onSelectNeuralVoice = viewModel::selectNeuralVoice,
    onSelectBeat = viewModel::selectBeat,
    onToggleRecord = {
      if (hasMicPermission || uiState.recorderState.isRecording) {
        viewModel.startOrStopRecording(clipId)
      } else {
        pendingRetakeBeat = null
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
      }
    },
    onTogglePauseResume = viewModel::togglePauseResume,
    onToggleBeatPlayback = viewModel::toggleBeatPlayback,
    onRetakeBeat = { beat ->
      if (hasMicPermission) {
        viewModel.retakeBeat(clipId, beat)
      } else {
        pendingRetakeBeat = beat
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
      }
    },
    onSpeakTts = viewModel::speakSelectedBeatTts,
    onBakeBeat = viewModel::synthesizeTtsForSelectedBeat,
    onBakeAllBeats = viewModel::synthesizeAllBeats,
    onEnrollOrOpenCloneStudio = {
      if (!uiState.enrollableWavPath.isNullOrBlank()) {
        viewModel.enrollVoiceReference()
      } else {
        onOpenCloneStudio()
      }
    },
  )
}

@Composable
fun VoiceRecordScreenContent(
  uiState: VoiceRecordUiState,
  onBack: () -> Unit,
  onOpenCloneStudio: () -> Unit = {},
  onSelectNeuralVoice: (NeuralVoiceOption) -> Unit = {},
  onSelectBeat: (String) -> Unit = {},
  onToggleRecord: () -> Unit = {},
  onTogglePauseResume: () -> Unit = {},
  onToggleBeatPlayback: (String?) -> Unit = {},
  onRetakeBeat: (StoryBeat) -> Unit = {},
  onSpeakTts: () -> Unit = {},
  onBakeBeat: () -> Unit = {},
  onBakeAllBeats: () -> Unit = {},
  onEnrollOrOpenCloneStudio: () -> Unit = {},
) {
  val rec = uiState.recorderState
  val selectedBeat = uiState.selectedBeat
  val engineState = uiState.audioEngineState
  val selectedBundleStatus = uiState.bundleReadiness[uiState.selectedVoice]
  val clone = uiState.creatorCloneProfile

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.xs,
        bottom = 96.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close voice recorder")
          }
          Column(modifier = Modifier.weight(1f)) {
            Text("Per-Beat Voice Booth", style = MaterialTheme.typography.titleLarge)
            Text(
              text = uiState.clip?.let { "${it.voicedBeatCount}/${it.beats.size} beats voiced · ${it.title}" }
                ?: "Audio booth",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          when {
            rec.isRecording && rec.isPaused -> Text(
              text = "PAUSED",
              style = MaterialTheme.typography.labelMedium,
              color = StudioWarning,
            )
            rec.isRecording -> Text(
              text = "LIVE REC",
              style = MaterialTheme.typography.labelMedium,
              color = StudioDanger,
            )
            (uiState.clip?.voicedBeatCount ?: 0) > 0 -> Text(
              text = "${uiState.clip?.voicedBeatCount} takes",
              style = MaterialTheme.typography.labelMedium,
              color = StudioSuccess,
            )
          }
        }
      }

      // Creator Voice Clone Status Strip (links directly to Clone Studio)
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = StudioSpacing.md, vertical = StudioSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (clone.hasVoiceClone) {
                  "Creator Voice Clone · ${String.format(Locale.US, "%.1f", clone.voiceRefDurationMs / 1000f)}s"
                } else {
                  "No Creator Voice Clone Yet"
                },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
              )
              Text(
                text = if (uiState.hasNeuralSpeakerEncoder) {
                  "ECAPA speaker encoder ready"
                } else {
                  "Manage sample in Clone Studio or bake beats below"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              text = "Clone Studio",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier
                .clickable(onClick = onOpenCloneStudio)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            )
          }
        }
      }

      // Live AudioRecord Console: Waveform + dB Level Meter + Pause/Resume/Stop
      item {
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
              Column {
                Text(
                  text = formatTimecode(rec.elapsedMs),
                  style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                  text = selectedBeat?.let { "Active beat: ${it.orderIndex + 1}. ${it.role.displayTitle}" }
                    ?: "PCM 16-bit · 44.1 kHz",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Column(horizontalAlignment = Alignment.End) {
                Text(
                  text = "${String.format(Locale.US, "%.1f", rec.currentDb)} dBFS",
                  style = MaterialTheme.typography.titleSmall,
                  color = if (rec.currentDb > -6f) StudioDanger else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "44.1 kHz · Mono PCM",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }

            AudioLevelMeterBar(
              level = rec.currentAmplitude,
              peakHold = rec.peakHoldAmplitude,
              modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .testTag("voice_level_meter"),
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
                .height(72.dp)
                .testTag("voice_waveform_visualizer"),
            )

            rec.error?.let { err ->
              Text(text = err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            uiState.statusMessage?.let { msg ->
              Text(text = msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceEvenly,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Button(
                onClick = onToggleRecord,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                  containerColor = if (rec.isRecording) StudioDanger else MaterialTheme.colorScheme.primary,
                  contentColor = if (rec.isRecording) Color.White else MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                  .size(72.dp)
                  .semantics {
                    contentDescription = if (rec.isRecording) "Stop & Save" else "Record Beat"
                  }
                  .testTag("voice_record_toggle_button"),
              ) {
                Icon(
                  imageVector = if (rec.isRecording) Icons.Rounded.Stop else Icons.Outlined.Mic,
                  contentDescription = null,
                  modifier = Modifier.size(30.dp),
                )
              }
              if (rec.isRecording) {
                ExpressiveOutlinedPillButton(
                  text = if (rec.isPaused) "Resume" else "Pause",
                  icon = if (rec.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                  onClick = onTogglePauseResume,
                  modifier = Modifier.testTag("voice_pause_resume_button"),
                )
              } else {
                val activeTakePath = selectedBeat?.voiceoverPath ?: uiState.clip?.voiceoverPath
                val isPlayingThis = rec.isPlayingPreview && rec.playingPath == activeTakePath
                ExpressiveOutlinedPillButton(
                  text = if (isPlayingThis) "Stop" else "Play Take",
                  icon = if (isPlayingThis) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                  enabled = !activeTakePath.isNullOrBlank(),
                  onClick = { onToggleBeatPlayback(activeTakePath) },
                )
              }
            }
          }
        }
      }

      // Neural Voice Selector + Bake Beat + Voice All Beats + Clone Enrollment
      item {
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
              Column(modifier = Modifier.weight(1f)) {
                Text("Neural Voice", style = MaterialTheme.typography.titleMedium)
                val subtitle = when (uiState.selectedVoice) {
                  NeuralVoiceOption.SYSTEM_TTS -> "Built-in Android TTS synthesizer"
                  NeuralVoiceOption.MING_3_0 -> if (selectedBundleStatus?.ready == true) {
                    "Built-in studio voices · 44.1 kHz (${selectedBundleStatus.presentFiles}/${selectedBundleStatus.totalFiles} files)"
                  } else {
                    "Ming-3.0 missing ${selectedBundleStatus?.missingFiles?.size ?: 15} file(s)"
                  }
                  NeuralVoiceOption.QWEN3_TTS -> if (selectedBundleStatus?.ready == true) {
                    "24 kHz neural TTS · ${if (uiState.hasNeuralSpeakerEncoder) "speaker encoder ready" else "bundled voice"}"
                  } else {
                    "Qwen3-TTS missing ${selectedBundleStatus?.missingFiles?.size ?: 1} file(s)"
                  }
                }
                Text(
                  text = subtitle,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              if (engineState.isLoading || engineState.isSynthesizing || uiState.isSynthesizingTts || uiState.isEnrollingVoice) {
                ExpressiveLoadingBadge(contained = false)
              } else {
                val (statusText, statusColor) = when {
                  engineState.lastError != null -> "Error" to StudioDanger
                  engineState.isReady -> "${engineState.backend.name} · ${String.format(Locale.US, "%.1f", engineState.sampleRateHz / 1000f)} kHz" to StudioSuccess
                  else -> "Idle" to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                  text = statusText,
                  style = MaterialTheme.typography.labelMedium,
                  color = statusColor,
                  modifier = Modifier.testTag("voice_audio_engine_status"),
                )
              }
            }

            ExpressiveButtonGroupSelector(
              options = NeuralVoiceOption.entries,
              selectedOption = uiState.selectedVoice,
              labelProvider = { it.label },
              onSelect = onSelectNeuralVoice,
              testTagPrefix = "voice_neural_option",
              modifier = Modifier.testTag("voice_neural_selector"),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (engineState.isReady && engineState.activeBundleId != null) {
                Text(
                  text = "Loaded: ${engineState.activeBundleId}",
                  style = MaterialTheme.typography.labelSmall,
                  color = StudioSuccess,
                )
              }
              if (clone.hasVoiceClone) {
                Text(
                  text = "Voice Clone Ready",
                  style = MaterialTheme.typography.labelSmall,
                  color = StudioInfo,
                )
              }
            }

            engineState.lastError?.let { engineErr ->
              Text(
                text = engineErr,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("voice_audio_engine_error"),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressivePrimaryButton(
                text = when {
                  engineState.isLoading -> "Loading…"
                  uiState.isSynthesizingTts || engineState.isSynthesizing -> "Rendering…"
                  else -> "Bake Beat"
                },
                icon = Icons.Outlined.GraphicEq,
                enabled = !uiState.isSynthesizingTts && !engineState.isLoading && !engineState.isSynthesizing && !rec.isRecording,
                onClick = onBakeBeat,
                modifier = Modifier
                  .weight(1f)
                  .testTag("voice_bake_tts_button"),
              )
              ExpressiveOutlinedPillButton(
                text = "Voice All ${uiState.clip?.beats?.size ?: 4}",
                icon = Icons.Outlined.AutoAwesome,
                enabled = !uiState.isSynthesizingTts && !engineState.isLoading && !engineState.isSynthesizing && !rec.isRecording,
                onClick = onBakeAllBeats,
                modifier = Modifier
                  .weight(1f)
                  .testTag("voice_bake_all_button"),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressiveOutlinedPillButton(
                text = if (uiState.isSpeakingTts) "Stop TTS" else "Preview TTS",
                icon = Icons.Outlined.RecordVoiceOver,
                onClick = onSpeakTts,
                modifier = Modifier.weight(1f),
              )
              ExpressiveOutlinedPillButton(
                text = when {
                  uiState.isEnrollingVoice -> "Saving…"
                  !uiState.enrollableWavPath.isNullOrBlank() -> "Save as Clone"
                  else -> "Open Clone Studio"
                },
                icon = Icons.Outlined.PersonPin,
                enabled = !uiState.isEnrollingVoice && !rec.isRecording,
                onClick = onEnrollOrOpenCloneStudio,
                modifier = Modifier
                  .weight(1.1f)
                  .testTag("voice_enroll_reference_button"),
              )
            }
          }
        }
      }

      item {
        Text("Per-Beat Teleprompter & Takes", style = MaterialTheme.typography.titleMedium)
      }

      items(uiState.clip?.beats.orEmpty(), key = { it.id }) { beat ->
        val isSelected = selectedBeat?.id == beat.id
        val isRecordingThisBeat = rec.isRecording && rec.activeBeatId == beat.id
        val isPlayingThisBeat = rec.isPlayingPreview && rec.playingPath == beat.voiceoverPath && !beat.voiceoverPath.isNullOrBlank()
        StudioHairlineCard(
          onClick = { onSelectBeat(beat.id) },
          containerColor = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
          } else {
            MaterialTheme.colorScheme.surface
          },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("voice_beat_card_${beat.orderIndex}"),
        ) {
          Column(
            modifier = Modifier.padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                modifier = Modifier.weight(1f),
              ) {
                Text(
                  text = beat.role.displayTitle,
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = beat.headline,
                  style = MaterialTheme.typography.titleSmall,
                  maxLines = 1,
                  overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f, fill = false),
                )
              }
              when {
                isRecordingThisBeat -> Text(
                  text = if (rec.isPaused) "Paused" else "Recording",
                  style = MaterialTheme.typography.labelMedium,
                  color = StudioDanger,
                )
                !beat.voiceoverPath.isNullOrBlank() -> Text(
                  text = "Saved WAV",
                  style = MaterialTheme.typography.labelMedium,
                  color = StudioSuccess,
                )
                else -> Text(
                  text = "No Take",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }

            Text(text = beat.narration, style = MaterialTheme.typography.bodyLarge)

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.md),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (!beat.voiceoverPath.isNullOrBlank()) {
                Row(
                  modifier = Modifier
                    .clickable { onToggleBeatPlayback(beat.voiceoverPath) }
                    .padding(vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    if (isPlayingThisBeat) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = if (isPlayingThisBeat) "Stop" else "Play Beat",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
              Row(
                modifier = Modifier
                  .clickable { onRetakeBeat(beat) }
                  .padding(vertical = 6.dp)
                  .testTag("voice_retake_beat_${beat.orderIndex}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  Icons.Outlined.Refresh,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = if (beat.voiceoverPath != null) "Retake" else "Record Beat",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }
    }
  }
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
