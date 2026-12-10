package com.clipstudio.feature.editor

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.designsystem.components.BeatRoleChip
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StatusPill
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.WaveformVisualizer
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.audio.VoiceRecorderEngine
import com.clipstudio.core.media.audio.VoiceRecorderState
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.StoryBeat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

data class VoiceRecordUiState(
  val clip: ClipProject? = null,
  val selectedBeatId: String? = null,
  val recorderState: VoiceRecorderState = VoiceRecorderState(),
  val isSpeakingTts: Boolean = false,
  val isSynthesizingTts: Boolean = false,
  val statusMessage: String? = null,
) {
  val selectedBeat: StoryBeat?
    get() = clip?.beats?.firstOrNull { it.id == selectedBeatId } ?: clip?.beats?.firstOrNull()
}

@HiltViewModel
class VoiceRecordViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  private val voiceRecorder: VoiceRecorderEngine,
  private val ttsEngine: OnDeviceTtsEngine,
) : ViewModel() {

  private val _uiState = MutableStateFlow(VoiceRecordUiState())
  val uiState: StateFlow<VoiceRecordUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null
  private var lastPersistedTakePath: String? = null

  fun bind(clipId: String) {
    if (boundClipId == clipId) return
    boundClipId = clipId
    viewModelScope.launch {
      combine(
        clipRepository.observeClip(clipId),
        voiceRecorder.state,
        ttsEngine.isSpeaking,
      ) { clip, rec, speaking ->
        Triple(clip, rec, speaking)
      }.collect { (clip, rec, speaking) ->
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
          )
        }
      }
    }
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
    val script = beat?.narration ?: clip.beats.joinToString(" ") { it.narration }
    if (script.isBlank()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isSynthesizingTts = true, statusMessage = "Synthesizing on-device TTS…") }
      ttsEngine.synthesizeScriptToWav(clip.id, script, beat?.id)
        .onSuccess { file ->
          if (beat != null) {
            clipRepository.attachBeatVoiceover(clip.id, beat.id, file.absolutePath)
          } else {
            clipRepository.attachVoiceover(clip.id, file.absolutePath)
          }
          _uiState.update {
            it.copy(
              isSynthesizingTts = false,
              statusMessage = "On-device TTS linked to ${beat?.role?.displayTitle ?: "clip"} (${file.name})",
            )
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isSynthesizingTts = false,
              statusMessage = err.message ?: "TTS synthesis unavailable",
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
}

@Composable
fun VoiceRecordScreen(
  clipId: String,
  onBack: () -> Unit,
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

  val rec = uiState.recorderState
  val selectedBeat = uiState.selectedBeat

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
            rec.isRecording && rec.isPaused -> StatusPill(text = "PAUSED", accentColor = StudioWarning)
            rec.isRecording -> StatusPill(text = "LIVE REC", accentColor = StudioDanger)
            (uiState.clip?.voicedBeatCount ?: 0) > 0 -> StatusPill(
              text = "${uiState.clip?.voicedBeatCount} Takes",
              accentColor = StudioSuccess,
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

            // Real-time dB VU Level Meter with peak-hold indicator
            AudioLevelMeterBar(
              level = rec.currentAmplitude,
              peakHold = rec.peakHoldAmplitude,
              modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .testTag("voice_level_meter"),
            )

            // Live scrolling AudioRecord waveform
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
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressivePrimaryButton(
                text = if (rec.isRecording) "Stop & Save" else "Record Beat",
                icon = if (rec.isRecording) Icons.Rounded.Stop else Icons.Outlined.Mic,
                onClick = {
                  if (hasMicPermission) {
                    viewModel.startOrStopRecording(clipId)
                  } else {
                    pendingRetakeBeat = null
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                  }
                },
                modifier = Modifier
                  .weight(1f)
                  .testTag("voice_record_toggle_button"),
              )
              if (rec.isRecording) {
                ExpressiveOutlinedPillButton(
                  text = if (rec.isPaused) "Resume" else "Pause",
                  icon = if (rec.isPaused) Icons.Rounded.PlayArrow else Icons.Outlined.Pause,
                  onClick = { viewModel.togglePauseResume() },
                  modifier = Modifier
                    .weight(1f)
                    .testTag("voice_pause_resume_button"),
                )
              } else {
                val activeTakePath = selectedBeat?.voiceoverPath ?: uiState.clip?.voiceoverPath
                val isPlayingThis = rec.isPlayingPreview && rec.playingPath == activeTakePath
                ExpressiveOutlinedPillButton(
                  text = if (isPlayingThis) "Stop" else "Play Take",
                  icon = if (isPlayingThis) Icons.Outlined.Stop else Icons.Rounded.PlayArrow,
                  enabled = !activeTakePath.isNullOrBlank(),
                  onClick = { viewModel.toggleBeatPlayback(activeTakePath) },
                  modifier = Modifier.weight(1f),
                )
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressiveOutlinedPillButton(
                text = if (uiState.isSpeakingTts) "Stop TTS" else "Preview TTS",
                icon = Icons.Outlined.RecordVoiceOver,
                onClick = { viewModel.speakSelectedBeatTts() },
                modifier = Modifier.weight(1f),
              )
              ExpressiveOutlinedPillButton(
                text = if (uiState.isSynthesizingTts) "Rendering…" else "Bake Beat TTS",
                icon = Icons.Outlined.GraphicEq,
                enabled = !uiState.isSynthesizingTts && !rec.isRecording,
                onClick = { viewModel.synthesizeTtsForSelectedBeat() },
                modifier = Modifier
                  .weight(1f)
                  .testTag("voice_bake_tts_button"),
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
          onClick = { viewModel.selectBeat(beat.id) },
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
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              ) {
                BeatRoleChip(role = beat.role)
                Text(
                  text = beat.headline,
                  style = MaterialTheme.typography.titleSmall,
                )
              }
              when {
                isRecordingThisBeat -> StatusPill(text = if (rec.isPaused) "Paused" else "Recording", accentColor = StudioDanger)
                !beat.voiceoverPath.isNullOrBlank() -> StatusPill(text = "Saved WAV", accentColor = StudioSuccess)
                else -> StatusPill(text = "No Take", accentColor = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }

            Text(text = beat.narration, style = MaterialTheme.typography.bodyLarge)

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              if (!beat.voiceoverPath.isNullOrBlank()) {
                AssistChip(
                  onClick = { viewModel.toggleBeatPlayback(beat.voiceoverPath) },
                  leadingIcon = {
                    Icon(
                      if (isPlayingThisBeat) Icons.Outlined.Stop else Icons.Rounded.PlayArrow,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                  },
                  label = { Text(if (isPlayingThisBeat) "Stop" else "Play Beat") },
                )
              }
              AssistChip(
                onClick = {
                  if (hasMicPermission) {
                    viewModel.retakeBeat(clipId, beat)
                  } else {
                    pendingRetakeBeat = beat
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                  }
                },
                leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(if (beat.voiceoverPath != null) "Retake" else "Record Beat") },
                modifier = Modifier.testTag("voice_retake_beat_${beat.orderIndex}"),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AudioLevelMeterBar(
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
