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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioUnderlineTabBar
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
        EditorEffect.NavigateBack -> onNavigateBack()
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

@OptIn(ExperimentalSharedTransitionApi::class)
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
            ExpressivePrimaryButton(
              text = "Export",
              icon = Icons.Outlined.MovieCreation,
              onClick = { onIntent(EditorIntent.SetExportSheetVisible(true)) },
              modifier = Modifier.testTag("editor_export_button"),
            )
          }
        }

        // Expanded Video Preview Stage (reclaims wasted chip rows, zero pills/badges) + Clean 2-Row Transport
        item {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(296.dp)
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
                      .size(144.dp)
                      .clip(RoundedCornerShape(22.dp))
                      .border(2.dp, ChartreuseElectric, RoundedCornerShape(22.dp)),
                  )
                }
              }

              uiState.activeBeat?.let { beat ->
                Box(
                  modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                      Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                      ),
                    )
                    .padding(horizontal = StudioSpacing.md, vertical = StudioSpacing.sm),
                ) {
                  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                      text = beat.headline,
                      style = MaterialTheme.typography.labelLarge,
                      color = ChartreuseElectric,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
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

            // Clean 2-row Transport right under expanded Preview
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = StudioSpacing.md, vertical = StudioSpacing.xs),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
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
                    style = MaterialTheme.typography.labelLarge,
                  )
                }
                Text(
                  text = "${uiState.voicedBeatCount}/${uiState.totalBeatCount.coerceAtLeast(1)} voiced",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (uiState.voicedBeatCount > 0) StudioSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }

              ExpressiveButtonGroupSelector(
                options = listOf(1f, 1.25f, 1.5f),
                selectedOption = uiState.playerState.playbackSpeed,
                labelProvider = { if (it == 1f) "1x" else "${it}x" },
                onSelect = { speed -> onIntent(EditorIntent.SetPlaybackSpeed(speed)) },
                modifier = Modifier.fillMaxWidth(),
                testTagPrefix = "editor_speed",
              )
            }
          }
        }

        // Interactive Multi-Track Timeline directly below Preview & Transport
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

        // Flat inline hairline studio action strip (replaces stacked duplicate chip rows & floating toolbar)
        item {
          Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceEvenly,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              EditorInlineToolAction(
                icon = Icons.Outlined.Mic,
                label = "Voice",
                highlighted = (clip?.voicedBeatCount ?: 0) > 0 || clip?.voiceoverPath != null,
                onClick = { onOpenVoice(clipId) },
                modifier = Modifier.testTag("editor_voice_chip"),
              )
              EditorInlineToolAction(
                icon = Icons.Outlined.FaceRetouchingNatural,
                label = "Avatar",
                highlighted = uiState.avatarEnrolledOnDisk,
                onClick = { onOpenAvatar(clipId) },
                modifier = Modifier.testTag("editor_avatar_chip"),
              )
              EditorInlineToolAction(
                icon = Icons.Outlined.PersonPin,
                label = "Clones",
                highlighted = uiState.voiceCloneReady && uiState.avatarEnrolledOnDisk,
                onClick = { onOpenCloneStudio(0) },
                modifier = Modifier.testTag("editor_clone_studio_chip"),
              )
              EditorInlineToolAction(
                icon = Icons.Outlined.Layers,
                label = "B-Roll (${uiState.attachedAssets.size})",
                highlighted = uiState.attachedAssets.isNotEmpty(),
                onClick = { onOpenBroll(clipId) },
                modifier = Modifier.testTag("editor_broll_chip"),
              )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
          }
        }

        uiState.statusMessage?.let { msg ->
          item {
            Text(
              text = msg,
              style = MaterialTheme.typography.bodySmall,
              color = StudioSuccess,
            )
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
                Text(
                  text = "${clip.voicedBeatCount}/${clip.beats.size} voiced",
                  style = MaterialTheme.typography.labelMedium,
                  color = StudioSuccess,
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
                Column(modifier = Modifier.weight(1f)) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = beat.role.displayTitle,
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.SemiBold,
                      color = MaterialTheme.colorScheme.primary,
                    )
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

    if (uiState.showExportSheet) {
      EditorExportModalSheet(
        uiState = uiState,
        onSelectResolution = { res -> onIntent(EditorIntent.SelectResolution(res)) },
        onSelectFrameRate = { fps -> onIntent(EditorIntent.SelectFrameRate(fps)) },
        onDismiss = { onIntent(EditorIntent.SetExportSheetVisible(false)) },
        onStartRender = { launchExportWithNotificationPermission() },
      )
    }

    if (showDiscardPrompt) {
      AlertDialog(
        onDismissRequest = { showDiscardPrompt = false },
        title = { Text("Save timeline trim edits?") },
        text = {
          Text(
            "Your updated in/out points (${formatTimecode(uiState.trimRange.startMs)} – ${formatTimecode(uiState.trimRange.endMs)}) have not been written yet.",
          )
        },
        dismissButton = {
          TextButton(
            onClick = {
              showDiscardPrompt = false
              onNavigateBack()
            },
          ) {
            Text("Discard")
          }
        },
        confirmButton = {
          TextButton(
            onClick = {
              onIntent(EditorIntent.CommitTrimRange)
              showDiscardPrompt = false
              onNavigateBack()
            },
          ) {
            Text("Save & Exit")
          }
        },
      )
    }
  }
}

@Composable
private fun EditorInlineToolAction(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  highlighted: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val contentColor = if (highlighted) {
    MaterialTheme.colorScheme.primary
  } else {
    MaterialTheme.colorScheme.onSurfaceVariant
  }
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(8.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 8.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = label,
      tint = contentColor,
      modifier = Modifier.size(16.dp),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = contentColor,
      maxLines = 1,
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorExportModalSheet(
  uiState: EditorUiState,
  onSelectResolution: (ExportResolution) -> Unit,
  onSelectFrameRate: (ExportFrameRate) -> Unit,
  onDismiss: () -> Unit,
  onStartRender: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = StudioSpacing.lg)
        .padding(bottom = StudioSpacing.lg),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Text("Export Video", style = MaterialTheme.typography.headlineSmall)
      Text(
        text = "Renders in a Media3 background service with progress notifications.",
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
      StudioUnderlineTabBar(
        options = ExportResolution.entries,
        selectedOption = uiState.selectedResolution,
        labelProvider = { it.label },
        onSelect = onSelectResolution,
      )

      Text("Frame Rate", style = MaterialTheme.typography.labelLarge)
      ExpressiveButtonGroupSelector(
        options = ExportFrameRate.entries,
        selectedOption = uiState.selectedFrameRate,
        labelProvider = { it.label },
        onSelect = onSelectFrameRate,
      )

      Spacer(Modifier.height(StudioSpacing.xs))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
      ) {
        ExpressiveOutlinedPillButton(
          text = "Cancel",
          onClick = onDismiss,
          modifier = Modifier.weight(1f),
        )
        ExpressivePrimaryButton(
          text = "Start Render",
          icon = Icons.Outlined.MovieCreation,
          enabled = !uiState.isEnqueuingRender,
          onClick = onStartRender,
          modifier = Modifier
            .weight(1f)
            .testTag("confirm_enqueue_render_button"),
        )
      }
    }
  }
}

