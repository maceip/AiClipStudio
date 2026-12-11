package com.clipstudio.feature.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.media.player.ClipPlayerState
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.core.model.TrimRange

internal fun previewEditorSampleState(showExportSheet: Boolean = false): EditorUiState {
  val clipId = "preview-clip-solar"
  val beats = listOf(
    StoryBeat(
      id = "beat-1",
      clipId = clipId,
      orderIndex = 0,
      role = BeatRole.HOOK,
      headline = "Night trains now run strictly on banked midday sun",
      narration = "Commuters boarding after sunset are riding power stored from noon solar peaks.",
      visualCue = "Drone sweep of solar canopies over rail depot",
      durationMs = 5_000L,
      voiceoverPath = "/data/user/0/com.clipstudio/files/tts/beat1.wav",
    ),
    StoryBeat(
      id = "beat-2",
      clipId = clipId,
      orderIndex = 1,
      role = BeatRole.CONTEXT,
      headline = "Three depot megabatteries come online across the corridor",
      narration = "After eighteen months of grid upgrades, three rail yards bank surplus midday electricity for evening peak.",
      visualCue = "Substation telemetry lower-third & yard timelapse",
      durationMs = 8_000L,
      voiceoverPath = "/data/user/0/com.clipstudio/files/tts/beat2.wav",
    ),
    StoryBeat(
      id = "beat-3",
      clipId = clipId,
      orderIndex = 2,
      role = BeatRole.PROOF,
      headline = "42% drop in diesel peaker backup draw during rush hour",
      narration = "Transit telemetry logs show diesel generators stayed idle through 19 of the past 21 evening peaks.",
      visualCue = "Animated stat overlay card comparing 2025 vs 2026",
      durationMs = 9_000L,
      voiceoverPath = "/data/user/0/com.clipstudio/files/tts/beat3.wav",
    ),
    StoryBeat(
      id = "beat-4",
      clipId = clipId,
      orderIndex = 3,
      role = BeatRole.TAKEAWAY,
      headline = "Clean evening transit without raising commuter fares",
      narration = "Regional grid operators plan two more depot arrays by Q4 as battery cell costs fall.",
      visualCue = "Anchor wrap + chartreuse lower-third branding",
      durationMs = 6_000L,
      voiceoverPath = null,
    ),
  )

  val clip = ClipProject(
    id = clipId,
    title = "City Rail Shifts to 100% Solar Storage",
    ideaPrompt = "City rail shifts night commute onto solar megabattery depots",
    deskTag = "CLIMATE DESK",
    status = ClipStatus.READY,
    beats = beats,
    trimRange = TrimRange(startMs = 2_000L, endMs = 26_000L),
    avatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
    accentSeed = 1,
  )

  val assets = listOf(
    BrollAsset(
      id = "broll-1",
      title = "Solar Yard Drone Cutaway",
      kind = BrollKind.MEDIA_PICKER,
      durationMs = 6_500L,
      subtitle = "1080p MP4 clip",
    ),
    BrollAsset(
      id = "fx-1",
      title = "Climate Desk Lower Third",
      kind = BrollKind.LOWER_THIRD,
      durationMs = 24_000L,
      subtitle = "Chartreuse #C4F82A Plate",
    ),
    BrollAsset(
      id = "fx-2",
      title = "-42% Peaker Draw Stat Card",
      kind = BrollKind.STAT_CARD,
      durationMs = 5_000L,
      subtitle = "Transit Telemetry Overlay",
    ),
  )

  return EditorUiState(
    clip = clip,
    playerState = ClipPlayerState(
      isPlaying = false,
      positionMs = 7_200L,
      durationMs = clip.totalDurationMs,
      playbackSpeed = 1f,
      hasMedia = false,
    ),
    trimRange = clip.trimRange,
    attachedAssets = assets,
    zoomScale = 1.5f,
    isTrimHandleActive = true,
    selectedBeatId = "beat-2",
    canUndo = true,
    canRedo = false,
    hasUnsavedTrim = true,
    showExportSheet = showExportSheet,
    selectedResolution = ExportResolution.HD_1080_VERTICAL,
    selectedFrameRate = ExportFrameRate.FPS_30,
    avatarEnrolledOnDisk = true,
    voiceCloneReady = true,
    statusMessage = "3/4 beats voiced · Clones ready",
  )
}

@Preview(
  name = "Clip Editor — Full Unscrolled Layout",
  widthDp = 412,
  heightDp = 1520,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun EditorScreenFullLayoutPreview() {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    val sample = previewEditorSampleState(showExportSheet = false)
    EditorScreenContent(
      clipId = sample.clip!!.id,
      uiState = sample,
      onIntent = {},
      onNavigateBack = {},
      onOpenVoice = {},
      onOpenAvatar = {},
      onOpenBroll = {},
      exoPlayerProvider = null,
    )
  }
}

@Preview(
  name = "Clip Editor — Phone Viewport",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun EditorScreenPhoneViewportPreview() {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    val sample = previewEditorSampleState(showExportSheet = false)
    EditorScreenContent(
      clipId = sample.clip!!.id,
      uiState = sample,
      onIntent = {},
      onNavigateBack = {},
      onOpenVoice = {},
      onOpenAvatar = {},
      onOpenBroll = {},
      exoPlayerProvider = null,
    )
  }
}

@Preview(
  name = "Clip Editor — Export Sheet Overlay",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun EditorScreenExportSheetPreview() {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    val sample = previewEditorSampleState(showExportSheet = true)
    EditorScreenContent(
      clipId = sample.clip!!.id,
      uiState = sample,
      onIntent = {},
      onNavigateBack = {},
      onOpenVoice = {},
      onOpenAvatar = {},
      onOpenBroll = {},
      exoPlayerProvider = null,
    )
  }
}
