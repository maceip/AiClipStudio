package com.clipstudio.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.StoryBeat
import java.io.File
import java.util.Locale

/**
 * The voice step of a clip: one button speaks every beat in the creator's cloned voice, with
 * progress while it works, a confirmation when it is done, and one button onward to the video.
 *
 * Every action is a direct control from the design system. There is no pill, no badge and no
 * callout box here.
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
  onUpdateBeatNarration: (beatId: String, narration: String) -> Unit = { _, _ -> },
  onNext: () -> Unit = {},
  showAvatarStepAction: Boolean = false,
  onOpenAvatar: () -> Unit = {},
  onRecordBeat: (StoryBeat) -> Unit = {},
  /**
   * The recovery of entry 089 for the voice: the microphone was declined, or it was declined for
   * good. The permission is rechecked when the screen comes back and the recorder stays idle.
   */
  onPermissionRecoveryIntent: (PermissionRecoveryIntent) -> Unit = {},
  onChangeEngine: (() -> Unit)? = null,
) {
  val clip = uiState.clip
  val beats = clip?.beats.orEmpty()
  val spoken = beats.count { !it.voiceoverPath.isNullOrBlank() && File(it.voiceoverPath!!).isFile }
  val allSpoken = beats.isNotEmpty() && spoken == beats.size
  val working = uiState.isSynthesizingTts
  val hasClone = uiState.clonedVoicePath != null
  val needsClone = uiState.selectedVoice == NeuralVoiceOption.MING_3_0 && !hasClone
  var editingBeatId by remember(clip?.id) { mutableStateOf<String?>(null) }
  var editingDraft by remember(clip?.id) { mutableStateOf("") }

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
              text = when {
                clip == null -> ""
                showAvatarStepAction -> "$spoken of ${beats.size} spoken · ${uiState.selectedVoice.label}"
                else -> "$spoken of ${beats.size} beats spoken · ${clip.title}"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("voice_spoken_count"),
            )
          }
        }
      }

      if (!working && onChangeEngine != null) {
        item {
          StudioTextAction(
            label = "Change speech engine",
            onClick = onChangeEngine,
            testTag = "voice_change_engine",
          )
        }
      }

      // The recovery of entry 089 sits above the booth: the microphone was declined, so the
      // person may change the permission in Android settings or choose a WAV file instead.
      if (uiState.permissionRecovery.session.visible) {
        item {
          PermissionRecoveryScreenContent(
            uiState = uiState.permissionRecovery,
            onIntent = onPermissionRecoveryIntent,
          )
        }
      }

      item {
        when {
          needsClone -> StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag("voice_needs_clone")) {
            Column(Modifier.padding(StudioSpacing.md), verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm)) {
              Text("Clone your voice first", style = MaterialTheme.typography.titleMedium)
              Text(
                "Record one sentence, then every beat is spoken in your voice.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              StudioPrimaryAction(
                label = "Clone my voice",
                onClick = onOpenCloneStudio,
                modifier = Modifier.fillMaxWidth(),
                testTag = "voice_open_clone_button",
              )
            }
          }

          working -> Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = StudioSpacing.sm)
              .testTag("voice_speaking_progress"),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            // One loading gesture for the whole app: the shared operation presenter. The feature
            // no longer draws a spinner, a wavy bar or a percentage of its own.
            StudioOperationPresenter(
              record = speakOperation(uiState),
              onAction = { action ->
                when (action) {
                  OperationAction.CANCEL, OperationAction.DISMISS -> onCancelSpeaking()
                  OperationAction.RETRY -> onSpeakAll()
                  else -> Unit
                }
              },
              placement = OperationPlacement.BELOW_ACTION,
              testTag = "voice_speaking_operation",
            )
          }

          allSpoken -> StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag("voice_all_done")) {
            Column(Modifier.padding(StudioSpacing.md), verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm)) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = StudioSuccess, modifier = Modifier.size(28.dp))
                Text(
                  text = if (hasClone && uiState.selectedVoice == NeuralVoiceOption.MING_3_0) {
                    "All ${beats.size} beats are spoken in your voice"
                  } else {
                    "All ${beats.size} beats are spoken"
                  },
                  style = MaterialTheme.typography.titleMedium,
                )
              }
              if (showAvatarStepAction) {
                StudioPrimaryAction(
                  label = "Next: Animate Talking Avatar",
                  onClick = onOpenAvatar,
                  modifier = Modifier.fillMaxWidth(),
                  testTag = "voice_animate_avatar_button",
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  StudioTextAction(
                    label = "Skip to timeline",
                    onClick = onNext,
                    testTag = "voice_next_button",
                  )
                  StudioTextAction(
                    label = "Speak again",
                    onClick = onSpeakAll,
                    testTag = "voice_bake_all_button",
                  )
                }
              } else {
                StudioPrimaryAction(
                  label = "Next: make the video",
                  onClick = onNext,
                  modifier = Modifier.fillMaxWidth(),
                  testTag = "voice_next_button",
                )
                StudioTextAction(
                  label = "Speak them all again",
                  onClick = onSpeakAll,
                  testTag = "voice_bake_all_button",
                )
              }
            }
          }

          else -> StudioPrimaryAction(
            label = if (uiState.selectedVoice == NeuralVoiceOption.MING_3_0) {
              "Speak all beats in my voice"
            } else {
              "Speak all beats (${uiState.selectedVoice.label})"
            },
            onClick = onSpeakAll,
            enabled = beats.isNotEmpty(),
            unavailableReason = if (beats.isEmpty()) "Add a beat before speaking." else null,
            modifier = Modifier.fillMaxWidth(),
            testTag = "voice_bake_all_button",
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
        val isEditing = editingBeatId == beat.id
        StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag("voice_beat_card_${beat.orderIndex}")) {
          if (isEditing) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Text(
                "${index + 1}. ${beat.headline}",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              StudioField(
                value = editingDraft,
                onValueChange = { editingDraft = it },
                minLines = 2,
                maxLines = 5,
                testTag = "voice_beat_edit_input_${beat.orderIndex}",
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                StudioTextAction(
                  label = "Cancel",
                  onClick = { editingBeatId = null },
                  testTag = "voice_beat_cancel_${beat.orderIndex}",
                )
                StudioTextAction(
                  label = "Save",
                  onClick = {
                    val trimmed = editingDraft.trim()
                    if (trimmed.isNotBlank()) {
                      onUpdateBeatNarration(beat.id, trimmed)
                    }
                    editingBeatId = null
                  },
                  enabled = editingDraft.isNotBlank(),
                  testTag = "voice_beat_save_${beat.orderIndex}",
                )
              }
            }
          } else {
            Row(
              modifier = Modifier.padding(horizontal = StudioSpacing.md, vertical = StudioSpacing.sm),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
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
                  maxLines = 3,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.clickable(enabled = !working) {
                    editingBeatId = beat.id
                    editingDraft = beat.narration
                  },
                )
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Text(
                    text = when {
                      uiState.speakingBeatId == beat.id -> "Speaking now…"
                      wav != null -> "Spoken · ${String.format(Locale.US, "%.1f", beat.durationMs / 1000f)} s"
                      else -> "Not spoken yet"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (wav != null) StudioSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  if (!working) {
                    Text(
                      text = "Edit",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.primary,
                      modifier = Modifier
                        .clickable {
                          editingBeatId = beat.id
                          editingDraft = beat.narration
                        }
                        .padding(vertical = 2.dp)
                        .testTag("voice_edit_beat_${beat.orderIndex}"),
                    )
                  }
                }
              }
              if (showAvatarStepAction && !working) {
                val isRecordingThisBeat = uiState.recorderState.isRecording && uiState.selectedBeatId == beat.id
                IconButton(
                  onClick = { onRecordBeat(beat) },
                  modifier = Modifier.size(44.dp).testTag("voice_mic_record_beat_${beat.orderIndex}"),
                ) {
                  Icon(
                    imageVector = if (isRecordingThisBeat) Icons.Outlined.Stop else Icons.Outlined.Mic,
                    contentDescription = if (isRecordingThisBeat) {
                      "Stop recording beat ${index + 1}"
                    } else {
                      "Record beat ${index + 1} with mic"
                    },
                    tint = if (isRecordingThisBeat) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              if (wav != null) {
                IconButton(onClick = { onToggleBeatPlayback(wav) }, modifier = Modifier.size(48.dp).testTag("voice_play_beat_${beat.orderIndex}")) {
                  Icon(
                    if (isPlaying) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    contentDescription = if (isPlaying) "Stop" else "Play beat ${index + 1}",
                  )
                }
              }
              if (!needsClone && !working) {
                StudioTextAction(
                  label = if (wav != null) "Redo" else "Speak",
                  onClick = { onSpeakBeat(beat) },
                  testTag = "voice_retake_beat_${beat.orderIndex}",
                )
              }
            }
          }
        }
      }
    }
  }
}

/**
 * The one operation record the voice booth observes.
 *
 * The booth used to draw a Material spinner, a wavy bar and a percentage of its own. All three
 * are gone: the shared presenter owns the loading gesture, and the measured fraction is only
 * supplied when the number of finished beats is really known.
 */
private fun speakOperation(uiState: VoiceRecordUiState): OperationRecord {
  val target = uiState.clip?.id ?: "clip"
  val error = uiState.speakError
  if (error != null) {
    return OperationRecord(
      id = "speak-all-$target",
      targetRevision = target,
      phase = OperationPhase.FAILED,
      verb = "Speaking…",
      message = error,
      allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
    )
  }
  val measured = if (uiState.speakTotal > 0) {
    uiState.speakDone.toFloat() / uiState.speakTotal.toFloat()
  } else {
    null
  }
  return OperationRecord(
    id = "speak-all-$target",
    targetRevision = target,
    phase = OperationPhase.PENDING,
    verb = uiState.statusMessage ?: "Speaking…",
    measuredFraction = measured,
    allowedActions = setOf(OperationAction.CANCEL),
  )
}
