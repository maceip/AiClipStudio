package com.clipstudio.feature.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.WaveformVisualizer
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess

/**
 * Clone Studio: one step per page (voice, then avatar), one main button per state, and every state
 * says what is happening — waiting for you, working, done, or failed.
 */
@Composable
fun CloneStudioScreenContent(
  uiState: CloneStudioUiState,
  onOpenModelManager: () -> Unit,
  onToggleRecordVoice: () -> Unit,
  onHearMyVoice: () -> Unit,
  onRedoVoice: () -> Unit,
  onToggleCamera: () -> Unit,
  onCaptureSelfie: () -> Unit,
  onPickPhoto: () -> Unit,
  onRedoAvatar: () -> Unit,
  onKeepAvatar: () -> Unit = {},
  onToggleTalkingPreview: () -> Unit,
  onShowAvatarStep: () -> Unit,
  onDone: () -> Unit,
  cameraViewContent: @Composable () -> Unit,
) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .windowInsetsPadding(WindowInsets.safeDrawing),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier = Modifier
        .widthIn(max = 560.dp)
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = StudioSpacing.md, vertical = StudioSpacing.md),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.md),
    ) {
      when (uiState.selectedTab) {
        CloneStudioTab.VOICE -> VoiceCloneStep(
          uiState = uiState,
          onOpenModelManager = onOpenModelManager,
          onToggleRecordVoice = onToggleRecordVoice,
          onHearMyVoice = onHearMyVoice,
          onRedoVoice = onRedoVoice,
          onShowAvatarStep = onShowAvatarStep,
          onDone = onDone,
        )
        CloneStudioTab.VIDEO -> AvatarCloneStep(
          uiState = uiState,
          onOpenModelManager = onOpenModelManager,
          onToggleCamera = onToggleCamera,
          onCaptureSelfie = onCaptureSelfie,
          onPickPhoto = onPickPhoto,
          onRedoAvatar = onRedoAvatar,
          onKeepAvatar = onKeepAvatar,
          onToggleTalkingPreview = onToggleTalkingPreview,
          onDone = onDone,
          cameraViewContent = cameraViewContent,
        )
      }
      // Room for the floating tab bar under the last control.
      Box(Modifier.height(96.dp))
    }
  }
}

@Composable
private fun StepHeader(title: String, subtitle: String) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
    Text(
      subtitle,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

/** "Working…" with a moving bar; shows a percentage only when the work reports real progress. */
@Composable
private fun WorkingCard(message: String, progress: Float? = null, tag: String) {
  StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag(tag)) {
    Column(
      modifier = Modifier.padding(StudioSpacing.md),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
          text = if (progress != null) "$message ${(progress * 100).toInt()}%" else message,
          style = MaterialTheme.typography.titleMedium,
        )
      }
      ExpressiveWavyProgressBar(progress = progress)
      Text(
        "Keep this screen open.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun DoneCard(title: String, detail: String, tag: String) {
  StudioHairlineCard(modifier = Modifier.fillMaxWidth().testTag(tag)) {
    Row(
      modifier = Modifier.padding(StudioSpacing.md),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = StudioSuccess, modifier = Modifier.size(28.dp))
      Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
private fun ErrorText(message: String?, tag: String) {
  if (message.isNullOrBlank()) return
  Text(
    text = message,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.error,
    modifier = Modifier.testTag(tag),
  )
}

@Composable
private fun MissingModelCard(what: String, onOpenModelManager: () -> Unit) {
  StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(StudioSpacing.md),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Text("$what is not installed on this phone yet.", style = MaterialTheme.typography.titleMedium)
      ExpressivePrimaryButton(text = "Open Models", onClick = onOpenModelManager, modifier = Modifier.fillMaxWidth())
    }
  }
}

@Composable
private fun VoiceCloneStep(
  uiState: CloneStudioUiState,
  onOpenModelManager: () -> Unit,
  onToggleRecordVoice: () -> Unit,
  onHearMyVoice: () -> Unit,
  onRedoVoice: () -> Unit,
  onShowAvatarStep: () -> Unit,
  onDone: () -> Unit,
) {
  val rec = uiState.recorderState
  StepHeader(
    title = "Your voice",
    subtitle = "Record one sentence. Every clip is then spoken in your voice.",
  )

  if (uiState.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == false) {
    MissingModelCard(what = "The speech model", onOpenModelManager = onOpenModelManager)
    return
  }
  if (uiState.missingVoiceCloneFiles.isNotEmpty() && !uiState.isVoiceCloned) {
    MissingModelCard(what = "The voice cloning model", onOpenModelManager = onOpenModelManager)
    return
  }

  when {
    uiState.isEnrollingVoice -> WorkingCard(
      message = "Cloning your voice…",
      progress = uiState.voiceCloneProgress,
      tag = "voice_clone_working",
    )

    uiState.isVoiceCloned && !rec.isRecording -> {
      DoneCard(
        title = "Your voice is cloned",
        detail = "From a ${formatSeconds(uiState.cloneProfile.voiceRefDurationMs)} recording. New clips will use it.",
        tag = "voice_clone_done",
      )
      if (uiState.isSynthesizingTest) {
        WorkingCard(message = uiState.voiceStatusMessage ?: "Speaking in your voice…", tag = "voice_test_working")
      } else {
        ExpressiveOutlinedPillButton(
          text = if (rec.isPlayingPreview) "Stop" else "Hear my voice",
          onClick = onHearMyVoice,
          icon = if (rec.isPlayingPreview) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
          modifier = Modifier.fillMaxWidth().testTag("voice_clone_hear"),
        )
      }
      ErrorText(uiState.voiceError, tag = "voice_clone_error")
      if (uiState.cloneProfile.hasVideoClone) {
        ExpressivePrimaryButton(text = "Done", onClick = onDone, modifier = Modifier.fillMaxWidth().testTag("voice_clone_next"))
      } else {
        ExpressivePrimaryButton(
          text = "Next: your avatar",
          onClick = onShowAvatarStep,
          modifier = Modifier.fillMaxWidth().testTag("voice_clone_next"),
        )
      }
      TextButton(
        onClick = onRedoVoice,
        enabled = !uiState.isSynthesizingTest,
        modifier = Modifier.testTag("voice_clone_redo"),
      ) { Text("Record again") }
    }

    else -> {
      StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
        Column(
          modifier = Modifier.padding(StudioSpacing.md),
          verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
        ) {
          Text(
            if (rec.isRecording) "Read this out loud" else "When you tap Record, read this out loud",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(uiState.calibrationTranscript, style = MaterialTheme.typography.titleLarge)

          if (rec.isRecording) {
            AudioLevelMeterBar(
              level = rec.currentAmplitude,
              peakHold = rec.peakHoldAmplitude,
              modifier = Modifier.fillMaxWidth().height(10.dp).testTag("voice_clone_meter"),
            )
            WaveformVisualizer(
              amplitudes = rec.waveformHistory,
              activeColor = StudioDanger,
              modifier = Modifier.fillMaxWidth().height(48.dp),
            )
            val remainingMs = CloneStudioUiState.MIN_SAMPLE_MS - rec.elapsedMs
            Text(
              text = if (remainingMs > 0) {
                "Recording ${formatSeconds(rec.elapsedMs)} — keep reading"
              } else {
                "Recording ${formatSeconds(rec.elapsedMs)} — tap Stop when you finish the sentence"
              },
              style = MaterialTheme.typography.bodyMedium,
              color = StudioDanger,
            )
          }
        }
      }
      ErrorText(uiState.voiceError, tag = "voice_clone_error")
      ExpressivePrimaryButton(
        text = if (rec.isRecording) "Stop" else "Record",
        onClick = onToggleRecordVoice,
        icon = if (rec.isRecording) Icons.Outlined.Stop else Icons.Outlined.Mic,
        modifier = Modifier.fillMaxWidth().testTag("voice_clone_record"),
      )
    }
  }
}

@Composable
private fun AvatarCloneStep(
  uiState: CloneStudioUiState,
  onOpenModelManager: () -> Unit,
  onToggleCamera: () -> Unit,
  onCaptureSelfie: () -> Unit,
  onPickPhoto: () -> Unit,
  onRedoAvatar: () -> Unit,
  onKeepAvatar: () -> Unit = {},
  onToggleTalkingPreview: () -> Unit,
  onDone: () -> Unit,
  cameraViewContent: @Composable () -> Unit,
) {
  StepHeader(
    title = "Your avatar",
    subtitle = "One photo of your face. Every clip then shows you speaking.",
  )

  if (uiState.dittoBundleStatus?.ready == false) {
    MissingModelCard(what = "The avatar model", onOpenModelManager = onOpenModelManager)
    return
  }

  val portrait = uiState.drivenAvatarBitmap ?: uiState.portraitCropBitmap
  val hasClone = uiState.cloneProfile.hasVideoClone && !uiState.isReplacingAvatar

  if (uiState.isCameraActive || portrait != null) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(RoundedCornerShape(24.dp)),
      contentAlignment = Alignment.Center,
    ) {
      if (uiState.isCameraActive) {
        cameraViewContent()
      } else if (portrait != null) {
        Image(
          bitmap = portrait.asImageBitmap(),
          contentDescription = "Your avatar photo",
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize().testTag("avatar_portrait"),
        )
      }
    }
  }

  when {
    uiState.isCameraActive -> {
      ExpressivePrimaryButton(
        text = if (uiState.isCapturingSelfie) "Taking photo…" else "Take photo",
        onClick = onCaptureSelfie,
        enabled = !uiState.isCapturingSelfie,
        icon = Icons.Outlined.CameraAlt,
        modifier = Modifier.fillMaxWidth().testTag("avatar_capture"),
      )
      TextButton(onClick = onToggleCamera) { Text("Cancel") }
    }

    uiState.isEnrollingAvatar -> WorkingCard(
      message = uiState.avatarStatusMessage ?: "Building your avatar…",
      tag = "avatar_clone_working",
    )

    hasClone -> {
      DoneCard(
        title = "Your avatar is ready",
        detail = "New clips will show this face speaking.",
        tag = "avatar_clone_done",
      )
      if (uiState.driveableAudioPath != null) {
        ExpressiveOutlinedPillButton(
          text = if (uiState.isPreviewingTalkingAvatar) "Stop" else "See it talk",
          onClick = onToggleTalkingPreview,
          icon = if (uiState.isPreviewingTalkingAvatar) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
          modifier = Modifier.fillMaxWidth().testTag("avatar_preview"),
        )
        if (uiState.isPreviewingTalkingAvatar && !uiState.avatarStatusMessage.isNullOrBlank()) {
          Text(
            uiState.avatarStatusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      ErrorText(uiState.avatarError, tag = "avatar_clone_error")
      ExpressivePrimaryButton(text = "Done", onClick = onDone, modifier = Modifier.fillMaxWidth().testTag("avatar_clone_next"))
      TextButton(
        onClick = onRedoAvatar,
        enabled = !uiState.isPreviewingTalkingAvatar,
        modifier = Modifier.testTag("avatar_clone_redo"),
      ) { Text("Use a different photo") }
    }

    else -> {
      ErrorText(uiState.avatarError, tag = "avatar_clone_error")
      ExpressivePrimaryButton(
        text = "Take a selfie",
        onClick = onToggleCamera,
        icon = Icons.Outlined.CameraAlt,
        modifier = Modifier.fillMaxWidth().testTag("avatar_selfie"),
      )
      ExpressiveOutlinedPillButton(
        text = "Choose a photo",
        onClick = onPickPhoto,
        icon = Icons.Outlined.PhotoLibrary,
        modifier = Modifier.fillMaxWidth().testTag("avatar_pick"),
      )
      if (uiState.isReplacingAvatar) {
        TextButton(onClick = onKeepAvatar, modifier = Modifier.testTag("avatar_keep_current")) { Text("Keep current photo") }
      }
    }
  }
}
