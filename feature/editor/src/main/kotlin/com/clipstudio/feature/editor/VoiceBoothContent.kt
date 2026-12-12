package com.clipstudio.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.model.StoryBeat
import java.io.File
import java.util.Locale

/**
 * The voice step of a clip: one button speaks every beat in the creator's cloned voice, with
 * progress while it works, a confirmation when it is done, and one button onward to the video.
 */
@Composable
fun VoiceRecordScreenContent(
  uiState: VoiceRecordUiState,
  onBack: () -> Unit,
  onOpenCloneStudio: () -> Unit = {},
  onSpeakAll: () -> Unit = {},
  onCancelSpeaking: () -> Unit = {},
  onSpeakBeat: (StoryBeat) -> Unit = {},
  onToggleBeatPlayback: (String?) -> Unit = {},
  onNext: () -> Unit = {},
) {
  val clip = uiState.clip
  val beats = clip?.beats.orEmpty()
  val spoken = beats.count { !it.voiceoverPath.isNullOrBlank() && File(it.voiceoverPath!!).isFile }
  val allSpoken = beats.isNotEmpty() && spoken == beats.size
  val working = uiState.isSynthesizingTts
  val hasClone = uiState.clonedVoicePath != null

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .windowInsetsPadding(WindowInsets.statusBars),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
      contentPadding = PaddingValues(start = StudioSpacing.md, end = StudioSpacing.md, top = StudioSpacing.xs, bottom = 112.dp),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      item {
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(
              Icons.AutoMirrored.Outlined.ArrowBack,
              contentDescription = "Back",
              tint = MaterialTheme.colorScheme.onBackground,
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text("Voice", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
            Text(
              text = if (clip == null) "" else "$spoken of ${beats.size} beats spoken · ${clip.title}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("voice_spoken_count"),
            )
          }
        }
      }

      item {
        when {
          !hasClone -> StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag("voice_needs_clone")) {
            Column(Modifier.padding(StudioSpacing.md), verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm)) {
              Text("Clone your voice first", style = MaterialTheme.typography.titleMedium)
              Text(
                "Record one sentence, then every beat is spoken in your voice.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              ExpressivePrimaryButton(
                text = "Clone my voice",
                icon = Icons.Outlined.Mic,
                onClick = onOpenCloneStudio,
                modifier = Modifier.fillMaxWidth().testTag("voice_open_clone_button"),
              )
            }
          }

          working -> StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag("voice_speaking_progress")) {
            Column(Modifier.padding(StudioSpacing.md), verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm)) {
              val fraction = if (uiState.speakTotal > 0) uiState.speakDone.toFloat() / uiState.speakTotal else 0f
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm)) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(
                  text = "${uiState.statusMessage ?: "Speaking…"} ${(fraction * 100).toInt()}%",
                  style = MaterialTheme.typography.titleMedium,
                )
              }
              ExpressiveWavyProgressBar(progress = fraction, modifier = Modifier.fillMaxWidth())
              TextButton(onClick = onCancelSpeaking, modifier = Modifier.testTag("voice_cancel_speaking")) { Text("Cancel") }
            }
          }

          allSpoken -> StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag("voice_all_done")) {
            Column(Modifier.padding(StudioSpacing.md), verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm)) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = StudioSuccess, modifier = Modifier.size(28.dp))
                Text("All ${beats.size} beats are spoken in your voice", style = MaterialTheme.typography.titleMedium)
              }
              ExpressivePrimaryButton(
                text = "Next: make the video",
                onClick = onNext,
                modifier = Modifier.fillMaxWidth().testTag("voice_next_button"),
              )
              TextButton(onClick = onSpeakAll, modifier = Modifier.testTag("voice_bake_all_button")) { Text("Speak them all again") }
            }
          }

          else -> ExpressivePrimaryButton(
            text = "Speak all beats in my voice",
            icon = Icons.Outlined.Mic,
            onClick = onSpeakAll,
            enabled = beats.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag("voice_bake_all_button"),
          )
        }
      }

      uiState.speakError?.let { err ->
        item {
          Text(err, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("voice_audio_engine_error"))
        }
      }

      itemsIndexed(beats, key = { _, b -> b.id }) { index, beat ->
        val wav = beat.voiceoverPath?.takeIf { it.isNotBlank() && File(it).isFile }
        val isPlaying = uiState.recorderState.isPlayingPreview && uiState.recorderState.playingPath == wav && wav != null
        StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag("voice_beat_card_${beat.orderIndex}")) {
          Row(
            modifier = Modifier.padding(horizontal = StudioSpacing.md, vertical = StudioSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                "${index + 1}. ${beat.headline}",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                beat.narration,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = when {
                  uiState.speakingBeatId == beat.id -> "Speaking now…"
                  wav != null -> "Spoken · ${String.format(Locale.US, "%.1f", beat.durationMs / 1000f)} s"
                  else -> "Not spoken yet"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (wav != null) StudioSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (wav != null) {
              IconButton(onClick = { onToggleBeatPlayback(wav) }, modifier = Modifier.size(48.dp).testTag("voice_play_beat_${beat.orderIndex}")) {
                Icon(
                  if (isPlaying) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                  contentDescription = if (isPlaying) "Stop" else "Play beat ${index + 1}",
                )
              }
            }
            if (hasClone && !working) {
              ExpressiveOutlinedPillButton(
                text = if (wav != null) "Redo" else "Speak",
                onClick = { onSpeakBeat(beat) },
                modifier = Modifier.testTag("voice_retake_beat_${beat.orderIndex}"),
              )
            }
          }
        }
      }
    }
  }
}
