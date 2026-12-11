package com.clipstudio.feature.editor

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.PersonPin
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.clipstudio.core.designsystem.components.BeatRoleChip
import com.clipstudio.core.designsystem.components.ClipStatusBadge
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveSplitActionButton
import com.clipstudio.core.designsystem.components.StatusPill
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.clipArtworkBrush
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.LocalNavAnimatedVisibilityScope
import com.clipstudio.core.designsystem.theme.LocalSharedTransitionScope
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import kotlinx.coroutines.CancellationException

@Composable
fun EditorScreen(
  clipId: String,
  onNavigateBack: () -> Unit,
  onOpenVoice: (String) -> Unit,
  onOpenAvatar: (String) -> Unit,
  onOpenBroll: (String) -> Unit,
  onOpenRenderQueue: () -> Unit,
  onOpenCloneStudio: (Int) -> Unit = {},
  viewModel: EditorViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  LaunchedEffect(clipId) {
    viewModel.onIntent(EditorIntent.BindClip(clipId))
  }

  LaunchedEffect(Unit) {
    viewModel.effects.collect { effect ->
      when (effect) {
        EditorEffect.NavigateToRenderQueue -> onOpenRenderQueue()
      }
    }
  }

  EditorScreenContent(
    clipId = clipId,
    uiState = uiState,
    onIntent = viewModel::onIntent,
    onNavigateBack = onNavigateBack,
    onOpenVoice = onOpenVoice,
    onOpenAvatar = onOpenAvatar,
    onOpenBroll = onOpenBroll,
    onOpenCloneStudio = onOpenCloneStudio,
    exoPlayerProvider = { viewModel.playerController.getOrCreatePlayer() },
  )
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditorScreenContent(
  clipId: String,
  uiState: EditorUiState,
  onIntent: (EditorIntent) -> Unit,
  onNavigateBack: () -> Unit,
  onOpenVoice: (String) -> Unit,
  onOpenAvatar: (String) -> Unit,
  onOpenBroll: (String) -> Unit,
  exoPlayerProvider: (() -> ExoPlayer)? = null,
  onOpenCloneStudio: (Int) -> Unit = {},
) {
  val context = LocalContext.current

  val notifPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) {
    onIntent(EditorIntent.EnqueueRender)
  }

  fun launchExportWithNotificationPermission() {
    val granted = ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
    if (granted) {
      onIntent(EditorIntent.EnqueueRender)
    } else {
      notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }

  // Predictive back progress drives sheet scale/offset smoothly before committing dismissal
  var sheetBackProgress by remember { mutableFloatStateOf(0f) }
  PredictiveBackHandler(enabled = uiState.showExportSheet) { progressFlow ->
    try {
      progressFlow.collect { backEvent ->
        sheetBackProgress = backEvent.progress
      }
      sheetBackProgress = 0f
      onIntent(EditorIntent.SetExportSheetVisible(false))
    } catch (e: CancellationException) {
      sheetBackProgress = 0f
      throw e
    }
  }

  // Predictive back closes active trim handles mode before popping the editor screen
  var trimBackProgress by remember { mutableFloatStateOf(0f) }
  PredictiveBackHandler(enabled = uiState.isTrimHandleActive && !uiState.showExportSheet) { progressFlow ->
    try {
      progressFlow.collect { backEvent ->
        trimBackProgress = backEvent.progress
      }
      trimBackProgress = 0f
      onIntent(EditorIntent.SetTrimHandleActive(false))
    } catch (e: CancellationException) {
      trimBackProgress = 0f
      throw e
    }
  }

  // Predictive back guard for unsaved timeline trim edits (after trim handles are closed)
  var unsavedBackProgress by remember { mutableFloatStateOf(0f) }
  var showDiscardPrompt by remember { mutableStateOf(false) }
  PredictiveBackHandler(
    enabled = uiState.hasUnsavedTrim && !uiState.showExportSheet && !uiState.isTrimHandleActive,
  ) { progressFlow ->
    try {
      progressFlow.collect { backEvent ->
        unsavedBackProgress = backEvent.progress
      }
      unsavedBackProgress = 0f
      showDiscardPrompt = true
    } catch (e: CancellationException) {
      unsavedBackProgress = 0f
      throw e
    }
  }

  val clip = uiState.clip
  val sharedTransitionScope = LocalSharedTransitionScope.current
  val animatedVisibilityScope = LocalNavAnimatedVisibilityScope.current

  val sharedThumbModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
    with(sharedTransitionScope) {
      Modifier.sharedBounds(
        sharedContentState = rememberSharedContentState(key = "clip_thumbnail_$clipId"),
        animatedVisibilityScope = animatedVisibilityScope,
        resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop, Alignment.Center),
      )
    }
  } else {
    Modifier
  }

  val sharedTitleModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
    with(sharedTransitionScope) {
      Modifier.sharedElement(
        sharedContentState = rememberSharedContentState(key = "clip_title_$clipId"),
        animatedVisibilityScope = animatedVisibilityScope,
      )
    }
  } else {
    Modifier
  }

  val sharedDeskModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
    with(sharedTransitionScope) {
      Modifier.sharedBounds(
        sharedContentState = rememberSharedContentState(key = "clip_desk_$clipId"),
        animatedVisibilityScope = animatedVisibilityScope,
      )
    }
  } else {
    Modifier
  }

  Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      containerColor = MaterialTheme.colorScheme.background,
      modifier = Modifier.graphicsLayer {
        val backProg = maxOf(unsavedBackProgress, trimBackProgress * 0.5f)
        val scale = 1f - (backProg * 0.04f)
        scaleX = scale
        scaleY = scale
      },
    ) { innerPadding ->
      LazyColumn(
        contentPadding = PaddingValues(
          start = StudioSpacing.md,
          end = StudioSpacing.md,
          top = StudioSpacing.xs,
          bottom = 124.dp,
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
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              IconButton(
                onClick = {
                  when {
                    uiState.isTrimHandleActive -> onIntent(EditorIntent.SetTrimHandleActive(false))
                    uiState.hasUnsavedTrim -> showDiscardPrompt = true
                    else -> onNavigateBack()
                  }
                },
                modifier = Modifier
                  .size(48.dp)
                  .testTag("editor_back_button"),
              ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to library")
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = clip?.title ?: "Loading clip…",
                  style = MaterialTheme.typography.titleLarge,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = sharedTitleModifier,
                )
                clip?.let {
                  Text(
                    text = "${it.deskTag} · ${formatTimecode(uiState.trimRange.durationMs)} trimmed",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
            ExpressiveSplitActionButton(
              primaryLabel = "Export",
              primaryIcon = Icons.Outlined.MovieCreation,
              onPrimaryClick = { onIntent(EditorIntent.SetExportSheetVisible(true)) },
              menuItems = listOf(
                "Quick 9:16 1080p Render" to {
                  onIntent(EditorIntent.SelectResolution(ExportResolution.HD_1080_VERTICAL))
                  launchExportWithNotificationPermission()
                },
                "Quick 16:9 Landscape Render" to {
                  onIntent(EditorIntent.SelectResolution(ExportResolution.HD_1080_LANDSCAPE))
                  launchExportWithNotificationPermission()
                },
                "Configure Export Sheet…" to {
                  onIntent(EditorIntent.SetExportSheetVisible(true))
                },
              ),
              primaryTestTag = "editor_export_button",
            )
          }
        }

        // Video preview stage with sharedBounds morph from Library clip card thumbnail
        item {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(228.dp)
                .then(sharedThumbModifier)
                .background(clipArtworkBrush(clip?.accentSeed ?: 0)),
            ) {
              if (uiState.playerState.hasMedia && exoPlayerProvider != null) {
                AndroidView(
                  factory = { ctx ->
                    PlayerView(ctx).apply {
                      useController = false
                      player = exoPlayerProvider()
                    }
                  },
                  modifier = Modifier.fillMaxSize(),
                )
              } else if (!uiState.avatarPortraitPngPath.isNullOrBlank()) {
                val avatarBmp = remember(uiState.avatarPortraitPngPath) {
                  runCatching { BitmapFactory.decodeFile(uiState.avatarPortraitPngPath) }.getOrNull()
                }
                if (avatarBmp != null) {
                  Image(
                    bitmap = avatarBmp.asImageBitmap(),
                    contentDescription = "Enrolled Video Clone portrait",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                      .align(Alignment.Center)
                      .size(116.dp)
                      .clip(RoundedCornerShape(18.dp))
                      .border(2.dp, ChartreuseElectric, RoundedCornerShape(18.dp)),
                  )
                }
              }

              Column(
                modifier = Modifier
                  .fillMaxSize()
                  .padding(StudioSpacing.md),
                verticalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = ChartreuseElectric,
                    modifier = sharedDeskModifier,
                  ) {
                    Text(
                      text = clip?.deskTag ?: "STUDIO",
                      style = MaterialTheme.typography.labelSmall,
                      color = Color(0xFF141F00),
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                  }
                  clip?.let { ClipStatusBadge(status = it.status) }
                }

                uiState.activeBeat?.let { beat ->
                  Column(
                    modifier = Modifier
                      .fillMaxWidth()
                      .clip(RoundedCornerShape(12.dp))
                      .background(Color.Black.copy(alpha = 0.62f))
                      .padding(StudioSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                    ) {
                      BeatRoleChip(role = beat.role)
                      Text(
                        text = beat.headline,
                        style = MaterialTheme.typography.titleSmall,
                        color = ChartreuseElectric,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                    Text(
                      text = beat.narration,
                      style = MaterialTheme.typography.bodySmall,
                      color = Color.White,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }

            // Transport bar with M3 Expressive connected ButtonGroup playback speed selector
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = StudioSpacing.sm, vertical = StudioSpacing.xs),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  IconButton(
                    onClick = { onIntent(EditorIntent.TogglePlayPause) },
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("editor_play_pause_button"),
                  ) {
                    Icon(
                      imageVector = if (uiState.playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                      contentDescription = if (uiState.playerState.isPlaying) "Pause preview" else "Play preview",
                      tint = MaterialTheme.colorScheme.primary,
                    )
                  }
                  Text(
                    text = "${formatTimecode(uiState.playerState.positionMs)} / ${formatTimecode(uiState.trimRange.endMs)}",
                    style = MaterialTheme.typography.labelMedium,
                  )
                }

                ExpressiveButtonGroupSelector(
                  options = listOf(1f, 1.25f, 1.5f),
                  selectedOption = uiState.playerState.playbackSpeed,
                  labelProvider = { if (it == 1f) "1x" else "${it}x" },
                  onSelect = { speed -> onIntent(EditorIntent.SetPlaybackSpeed(speed)) },
                  modifier = Modifier.width(184.dp),
                  testTagPrefix = "editor_speed",
                )
              }
            }
          }
        }

        // Full-screen studio tool triggers (Phone) / Supporting panes (Tablet/Desktop)
        item {
          @OptIn(ExperimentalLayoutApi::class)
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            AssistChip(
              onClick = { onOpenVoice(clipId) },
              leadingIcon = { Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(18.dp)) },
              label = {
                val voiced = clip?.voicedBeatCount ?: 0
                val total = clip?.beats?.size ?: 0
                Text(
                  when {
                    voiced > 0 -> "Voice ($voiced/$total)"
                    clip?.voiceoverPath != null -> "Voice (Recorded)"
                    else -> "Voice / TTS"
                  },
                )
              },
              modifier = Modifier.testTag("editor_voice_chip"),
            )
            AssistChip(
              onClick = { onOpenAvatar(clipId) },
              leadingIcon = { Icon(Icons.Outlined.FaceRetouchingNatural, contentDescription = null, modifier = Modifier.size(18.dp)) },
              label = {
                Text(if (uiState.avatarEnrolledOnDisk) "Video Clone ✓" else "Video Clone")
              },
              modifier = Modifier.testTag("editor_avatar_chip"),
            )
            AssistChip(
              onClick = { onOpenCloneStudio(0) },
              leadingIcon = { Icon(Icons.Outlined.PersonPin, contentDescription = null, modifier = Modifier.size(18.dp)) },
              label = {
                Text(
                  when {
                    uiState.voiceCloneReady && uiState.avatarEnrolledOnDisk -> "Clones ✓"
                    uiState.voiceCloneReady || uiState.avatarEnrolledOnDisk -> "Clone Studio"
                    else -> "Create Clones"
                  },
                )
              },
              modifier = Modifier.testTag("editor_clone_studio_chip"),
            )
            AssistChip(
              onClick = { onOpenBroll(clipId) },
              leadingIcon = { Icon(Icons.Outlined.Layers, contentDescription = null, modifier = Modifier.size(18.dp)) },
              label = { Text("B-Roll (${uiState.attachedAssets.size})") },
              modifier = Modifier.testTag("editor_broll_chip"),
            )
          }
        }

        // Interactive Multi-Track Timeline + Precision Frame-Accurate Trimmer
        item {
          MultiTrackTimelineCard(
            beats = clip?.beats.orEmpty(),
            attachedAssets = uiState.attachedAssets,
            filmstripFrames = uiState.filmstripFrames,
            totalDurationMs = clip?.totalDurationMs ?: 28_000L,
            trimRange = uiState.trimRange,
            playheadMs = uiState.playerState.positionMs,
            frameStepMs = uiState.frameStepMs,
            zoomScale = uiState.zoomScale,
            isTrimHandleActive = uiState.isTrimHandleActive,
            selectedBeatId = uiState.selectedBeatId,
            hasClipVoiceover = clip?.voiceoverPath != null,
            hasUnsavedTrim = uiState.hasUnsavedTrim,
            canUndo = uiState.canUndo,
            canRedo = uiState.canRedo,
            onTrimChange = { start, end, recordUndo ->
              onIntent(EditorIntent.UpdateTrimRange(start, end, recordUndo))
            },
            onSetTrimMode = { active -> onIntent(EditorIntent.SetTrimHandleActive(active)) },
            onSeek = { pos -> onIntent(EditorIntent.SeekTo(pos)) },
            onZoomChange = { zoom -> onIntent(EditorIntent.SetZoomScale(zoom)) },
            onSplitAtPlayhead = { onIntent(EditorIntent.SplitAtPlayhead) },
            onRippleDeleteSelected = {
              val id = uiState.selectedBeatId ?: uiState.activeBeat?.id
              if (id != null) onIntent(EditorIntent.RippleDeleteBeat(id))
            },
            onUndo = { onIntent(EditorIntent.Undo) },
            onRedo = { onIntent(EditorIntent.Redo) },
            onCommitTrim = { onIntent(EditorIntent.CommitTrimRange) },
          )
        }

        uiState.statusMessage?.let { msg ->
          item {
            StatusPill(text = msg, accentColor = StudioSuccess)
          }
        }

        // Beat breakdown cards linked to timeline seek & ripple-delete selection
        if (clip != null) {
          item {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text("Story Beats on Timeline", style = MaterialTheme.typography.titleMedium)
              if (clip.voicedBeatCount > 0) {
                StatusPill(
                  text = "${clip.voicedBeatCount}/${clip.beats.size} voiced",
                  accentColor = StudioSuccess,
                )
              }
            }
          }
          items(clip.beats, key = { it.id }) { beat ->
            val beatStartMs = clip.beats.takeWhile { it.id != beat.id }.sumOf { it.durationMs }
            val isSelected = uiState.selectedBeatId == beat.id || uiState.activeBeat?.id == beat.id
            StudioHairlineCard(
              onClick = {
                onIntent(EditorIntent.SelectBeat(beat.id))
                onIntent(EditorIntent.SeekTo(beatStartMs + 100L))
              },
              containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
              } else {
                MaterialTheme.colorScheme.surface
              },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_beat_card_${beat.orderIndex}"),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(StudioSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
              ) {
                BeatRoleChip(role = beat.role)
                Column(modifier = Modifier.weight(1f)) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = beat.headline,
                      style = MaterialTheme.typography.titleSmall,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!beat.voiceoverPath.isNullOrBlank()) {
                      Icon(
                        imageVector = Icons.Outlined.Mic,
                        contentDescription = "Beat voiceover recorded",
                        tint = StudioSuccess,
                        modifier = Modifier.size(14.dp),
                      )
                    }
                  }
                  Text(
                    text = beat.narration,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Text(
                  text = formatTimecode(beatStartMs),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }

    // Material 3 Expressive HorizontalFloatingToolbar for quick timeline studio tools
    if (!uiState.showExportSheet && !showDiscardPrompt) {
      HorizontalFloatingToolbar(
        expanded = true,
        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .windowInsetsPadding(WindowInsets.navigationBars)
          .offset(y = -FloatingToolbarDefaults.ScreenOffset)
          .zIndex(1f)
          .testTag("editor_floating_toolbar"),
        leadingContent = {
          IconButton(onClick = { onOpenVoice(clipId) }) {
            Icon(Icons.Outlined.Mic, contentDescription = "Open Voice Recorder")
          }
          IconButton(onClick = { onOpenAvatar(clipId) }) {
            Icon(Icons.Outlined.FaceRetouchingNatural, contentDescription = "Open Avatar Lip-Sync")
          }
        },
        trailingContent = {
          IconButton(onClick = { onOpenBroll(clipId) }) {
            Icon(Icons.Outlined.Layers, contentDescription = "Open B-Roll Library")
          }
          IconButton(onClick = { onIntent(EditorIntent.SetExportSheetVisible(true)) }) {
            Icon(Icons.Outlined.MovieCreation, contentDescription = "Open Export Sheet")
          }
        },
        content = {
          FilledIconButton(
            onClick = { onIntent(EditorIntent.TogglePlayPause) },
            modifier = Modifier.width(56.dp),
          ) {
            Icon(
              imageVector = if (uiState.playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (uiState.playerState.isPlaying) "Pause" else "Play",
            )
          }
        },
      )
    }

    // Predictive-back-driven Export Sheet overlay
    AnimatedVisibility(
      visible = uiState.showExportSheet,
      enter = fadeIn() + slideInVertically { it / 2 },
      exit = fadeOut() + slideOutVertically { it / 2 },
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .zIndex(2f),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black.copy(alpha = 0.45f * (1f - sheetBackProgress)))
          .clickable { onIntent(EditorIntent.SetExportSheetVisible(false)) },
        contentAlignment = Alignment.BottomCenter,
      ) {
        Surface(
          shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
          color = MaterialTheme.colorScheme.surface,
          tonalElevation = 2.dp,
          modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = false) {}
            .graphicsLayer {
              translationY = sheetBackProgress * 180f
              val scale = 1f - sheetBackProgress * 0.05f
              scaleX = scale
              scaleY = scale
            },
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .windowInsetsPadding(WindowInsets.navigationBars)
              .padding(StudioSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Text("Export with Media3 Transformer", style = MaterialTheme.typography.headlineSmall)
            Text(
              text = "Runs in a WorkManager mediaProcessing foreground service with live progress notifications.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val plan = uiState.compositionSummary
            val beatCount = plan?.audioSegments?.size ?: uiState.totalBeatCount.coerceAtLeast(1)
            val voicedTracks = plan?.voicedSegmentCount ?: uiState.voicedBeatCount
            val videoTrackLabel = if (uiState.hasSourceVideo) {
              "Source Video (${formatTimecode(uiState.trimRange.durationMs)})"
            } else {
              "Generated ${uiState.selectedResolution.width}×${uiState.selectedResolution.height} Studio Canvas"
            }
            val audioTrackLabel = if (voicedTracks > 0) {
              "$voicedTracks/$beatCount beat WAVs + silence sync"
            } else {
              "$beatCount silence-synced beat tracks (AAC)"
            }
            val overlayLabel = buildString {
              append(if (uiState.burnInLowerThird) "Chartreuse #C4F82A Lower-Third" else "Lower-Third Off")
              if (uiState.avatarEnrolledOnDisk) append(" · Ditto Enrolled")
            }
            StudioHairlineCard(
              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_export_composition_summary"),
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(StudioSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                Text("Multi-Track MP4 Composition", style = MaterialTheme.typography.labelLarge)
                Text(
                  text = "V1: $videoTrackLabel",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "A1: $audioTrackLabel",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "FX: $overlayLabel",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }

            Text("Aspect & Resolution", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs)) {
              items(ExportResolution.entries) { res ->
                FilterChip(
                  selected = uiState.selectedResolution == res,
                  onClick = { onIntent(EditorIntent.SelectResolution(res)) },
                  label = { Text(res.label) },
                )
              }
            }

            Text("Frame Rate", style = MaterialTheme.typography.labelLarge)
            ExpressiveButtonGroupSelector(
              options = ExportFrameRate.entries,
              selectedOption = uiState.selectedFrameRate,
              labelProvider = { it.label },
              onSelect = { fps -> onIntent(EditorIntent.SelectFrameRate(fps)) },
            )

            Spacer(Modifier.height(StudioSpacing.xs))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressiveOutlinedPillButton(
                text = "Cancel",
                onClick = { onIntent(EditorIntent.SetExportSheetVisible(false)) },
                modifier = Modifier.weight(1f),
              )
              ExpressivePrimaryButton(
                text = "Start Render",
                icon = Icons.Outlined.MovieCreation,
                enabled = !uiState.isEnqueuingRender,
                onClick = { launchExportWithNotificationPermission() },
                modifier = Modifier
                  .weight(1f)
                  .testTag("confirm_enqueue_render_button"),
              )
            }
          }
        }
      }
    }

    // Unsaved trim confirmation sheet triggered by predictive back
    AnimatedVisibility(
      visible = showDiscardPrompt,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .zIndex(2f),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black.copy(alpha = 0.45f))
          .clickable { showDiscardPrompt = false },
        contentAlignment = Alignment.BottomCenter,
      ) {
        Surface(
          shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
          color = MaterialTheme.colorScheme.surface,
          modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = false) {},
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .windowInsetsPadding(WindowInsets.navigationBars)
              .padding(StudioSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Text("Save timeline trim edits?", style = MaterialTheme.typography.titleLarge)
            Text(
              text = "Your updated in/out points (${formatTimecode(uiState.trimRange.startMs)} – ${formatTimecode(uiState.trimRange.endMs)}) have not been written yet.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressiveOutlinedPillButton(
                text = "Discard",
                onClick = {
                  showDiscardPrompt = false
                  onNavigateBack()
                },
                modifier = Modifier.weight(1f),
              )
              ExpressivePrimaryButton(
                text = "Save & Exit",
                icon = Icons.Outlined.Check,
                onClick = {
                  onIntent(EditorIntent.CommitTrimRange)
                  showDiscardPrompt = false
                  onNavigateBack()
                },
                modifier = Modifier.weight(1f),
              )
            }
          }
        }
      }
    }
  }
}

