package com.clipstudio.feature.editor

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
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
import com.clipstudio.core.model.StoryBeat
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
  val lifecycleOwner = LocalLifecycleOwner.current
  val currentOnOpenRenderQueue by rememberUpdatedState(onOpenRenderQueue)
  val currentOnNavigateBack by rememberUpdatedState(onNavigateBack)

  DisposableEffect(lifecycleOwner, viewModel) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_STOP) {
        viewModel.playerController.pause()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  LaunchedEffect(clipId) {
    viewModel.onIntent(EditorIntent.BindClip(clipId))
  }

  LaunchedEffect(viewModel) {
    viewModel.effects.collect { effect ->
      when (effect) {
        EditorEffect.NavigateToRenderQueue -> currentOnOpenRenderQueue()
        EditorEffect.NavigateBack -> currentOnNavigateBack()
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
    singleExportPlacement = true,
    showSheetCaptionSwitch = true,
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
  @Suppress("UNUSED_PARAMETER") onOpenCloneStudio: (Int) -> Unit = {},
  singleExportPlacement: Boolean = false,
  showSheetCaptionSwitch: Boolean = false,
  onToggleBurnInLowerThird: (Boolean) -> Unit = { enabled ->
    onIntent(EditorIntent.SetBurnInLowerThird(enabled))
  },
  onToggleAutoCaptions: (Boolean) -> Unit = { enabled ->
    onIntent(EditorIntent.SetAutoCaptions(enabled))
  },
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

  var sheetBackProgress by remember { mutableFloatStateOf(0f) }
  PredictiveBackHandler(enabled = uiState.showExportSheet) { progressFlow ->
    try {
      progressFlow.collect { backEvent -> sheetBackProgress = backEvent.progress }
      sheetBackProgress = 0f
      onIntent(EditorIntent.SetExportSheetVisible(false))
    } catch (e: CancellationException) {
      sheetBackProgress = 0f
      throw e
    }
  }

  var unsavedBackProgress by remember { mutableFloatStateOf(0f) }
  var showDiscardPrompt by remember { mutableStateOf(false) }
  var showBeatEditorSheet by remember { mutableStateOf(false) }
  PredictiveBackHandler(enabled = uiState.hasUnsavedTrim && !uiState.showExportSheet) { progressFlow ->
    try {
      progressFlow.collect { backEvent -> unsavedBackProgress = backEvent.progress }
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

  Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      containerColor = MaterialTheme.colorScheme.background,
      bottomBar = {
        // Bottom-pinned clean text action bar matching 7_editor_after.png (Voice · Avatar · B-Roll · Export)
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
        ) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = StudioSpacing.md, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            EditorBottomTextAction(
              label = "Beats",
              highlighted = false,
              onClick = { showBeatEditorSheet = true },
              modifier = Modifier.testTag("editor_beats_chip"),
            )
            EditorBottomTextAction(
              label = "Voice",
              highlighted = false,
              onClick = { onOpenVoice(clipId) },
              modifier = Modifier.testTag("editor_open_voice"),
            )
            EditorBottomTextAction(
              label = "Avatar",
              highlighted = false,
              onClick = { onOpenAvatar(clipId) },
              modifier = Modifier.testTag("editor_open_avatar"),
            )
            EditorBottomTextAction(
              label = "B-Roll",
              highlighted = false,
              onClick = { onOpenBroll(clipId) },
              modifier = Modifier.testTag("editor_open_broll"),
            )
            EditorBottomTextAction(
              label = "Export",
              highlighted = true,
              onClick = { onIntent(EditorIntent.SetExportSheetVisible(true)) },
              modifier = Modifier.testTag(if (singleExportPlacement) "editor_export_button" else "editor_bottom_export_action"),
            )
          }
        }
      },
      modifier = Modifier.graphicsLayer {
        val scale = 1f - (unsavedBackProgress * 0.04f)
        scaleX = scale
        scaleY = scale
      },
    ) { innerPadding ->
      LazyColumn(
        contentPadding = PaddingValues(
          start = StudioSpacing.md,
          end = StudioSpacing.md,
          top = StudioSpacing.xs,
          bottom = StudioSpacing.lg,
        ),
        verticalArrangement = Arrangement.spacedBy(StudioSpacing.md),
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .windowInsetsPadding(WindowInsets.statusBars),
      ) {
        // Top header matching 7_editor_after.png: Back + Title / trimmed duration + clean Export pill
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
                  if (uiState.hasUnsavedTrim) {
                    showDiscardPrompt = true
                  } else {
                    onNavigateBack()
                  }
                },
                modifier = Modifier
                  .size(48.dp)
                  .testTag("editor_back_button"),
              ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
              }
              Column(modifier = Modifier.weight(1f).padding(end = StudioSpacing.xs)) {
                Text(
                  text = when {
                    clip != null -> clip.title
                    uiState.isLoaded -> "Clip not found"
                    else -> "Loading clip…"
                  },
                  style = MaterialTheme.typography.titleLarge,
                  fontWeight = FontWeight.Bold,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  modifier = sharedTitleModifier,
                )
                Text(
                  text = if (uiState.isLoaded && clip == null) {
                    "This clip may have been deleted"
                  } else {
                    formatTimecode(uiState.trimRange.durationMs)
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            if (!singleExportPlacement) {
              ExpressivePrimaryButton(
                text = "Export",
                onClick = { onIntent(EditorIntent.SetExportSheetVisible(true)) },
                modifier = Modifier.testTag("editor_export_button"),
              )
            }
          }
        }

        // Clean expanded Video Preview card matching 7_editor_after.png
        item {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(236.dp)
              .clip(RoundedCornerShape(20.dp))
              .then(sharedThumbModifier)
              .background(clipArtworkBrush(clip?.accentSeed ?: 0)),
          ) {
            val hasVideoBackdrop = uiState.playerState.hasMedia && exoPlayerProvider != null
            if (hasVideoBackdrop) {
              AndroidView(
                factory = { ctx ->
                  PlayerView(ctx).apply {
                    useController = false
                    player = exoPlayerProvider()
                  }
                },
                modifier = Modifier.fillMaxSize(),
              )
            }
            if (!uiState.avatarPortraitPngPath.isNullOrBlank() || uiState.avatarPortraitBitmap != null) {
              val activeBeatId = uiState.activeBeat?.id
              val activeBeatOrder = uiState.activeBeat?.orderIndex
              val activeBeatStartMs = remember(clip?.beats, activeBeatId) {
                clip?.beats.orEmpty().takeWhile { it.id != activeBeatId }.sumOf { it.durationMs }
              }
              val beatFrameFiles by produceState<List<File>>(
                initialValue = emptyList(),
                key1 = clipId,
                key2 = activeBeatId,
                key3 = activeBeatOrder to uiState.playerState.isPlaying,
              ) {
                value = withContext(Dispatchers.IO) {
                  val candidates = listOfNotNull(
                    activeBeatOrder?.let { File(context.cacheDir, "talkinghead_preview/$clipId/beat_$it") },
                    activeBeatId?.let { File(context.cacheDir, "talkinghead_preview/$clipId/$it") },
                  )
                  candidates.firstNotNullOfOrNull { dir ->
                    dir.listFiles { f -> f.isFile && (f.name.endsWith(".jpg") || f.name.endsWith(".png")) }
                      ?.sortedBy { it.name }
                      ?.takeIf { it.isNotEmpty() }
                  }.orEmpty()
                }
              }
              val frameIdx = if (beatFrameFiles.isNotEmpty()) {
                val localMs = (uiState.playerState.positionMs - activeBeatStartMs).coerceAtLeast(0L)
                ((localMs * 25L) / 1_000L).toInt().coerceIn(0, beatFrameFiles.lastIndex)
              } else {
                -1
              }
              val activeTalkingFramePath = if (frameIdx >= 0) beatFrameFiles[frameIdx].absolutePath else null
              val decodedTalkingFrame by produceState<Bitmap?>(
                initialValue = null,
                key1 = activeTalkingFramePath,
              ) {
                val path = activeTalkingFramePath
                if (path != null) {
                  val bmp = withContext(Dispatchers.IO) {
                    runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                  }
                  if (bmp != null) {
                    value = bmp
                  }
                } else {
                  value = null
                }
              }
              val avatarBmp = (if (activeTalkingFramePath != null) decodedTalkingFrame else null)
                ?: uiState.avatarPortraitBitmap
              if (avatarBmp != null) {
                Image(
                  bitmap = avatarBmp.asImageBitmap(),
                  contentDescription = "Avatar preview",
                  contentScale = ContentScale.Crop,
                  modifier = if (hasVideoBackdrop) {
                    Modifier
                      .align(Alignment.TopEnd)
                      .padding(top = 14.dp, end = 14.dp)
                      .size(92.dp)
                      .clip(RoundedCornerShape(16.dp))
                      .border(1.5.dp, ChartreuseElectric, RoundedCornerShape(16.dp))
                  } else {
                    Modifier
                      .align(Alignment.TopCenter)
                      .padding(top = 18.dp)
                      .size(116.dp)
                      .clip(RoundedCornerShape(18.dp))
                      .border(1.5.dp, ChartreuseElectric, RoundedCornerShape(18.dp))
                  },
                )
              }
            }

            // Crisp lower-third banner with chartreuse left bar matching 7_editor_after.png (tap to edit beats)
            uiState.activeBeat?.let { beat ->
              Row(
                modifier = Modifier
                  .align(Alignment.BottomCenter)
                  .fillMaxWidth()
                  .padding(StudioSpacing.md)
                  .clip(RoundedCornerShape(12.dp))
                  .background(Color(0xD80B0D0F))
                  .clickable { showBeatEditorSheet = true }
                  .padding(end = StudioSpacing.md, top = 10.dp, bottom = 10.dp)
                  .testTag("editor_lower_third_edit"),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  modifier = Modifier
                    .width(4.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(ChartreuseElectric),
                )
                Spacer(Modifier.width(12.dp))
                Column(
                  modifier = Modifier.weight(1f),
                  verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                  Text(
                    text = beat.headline,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = ChartreuseElectric,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = beat.narration,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                  imageVector = Icons.Outlined.Edit,
                  contentDescription = "Edit story beats",
                  tint = Color.White.copy(alpha = 0.7f),
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }

        // Clean 2-row Transport card matching 7_editor_after.png (Play + timecode, underline 1x/1.25x/1.5x)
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onIntent(EditorIntent.TogglePlayPause) }
                    .padding(vertical = 4.dp, horizontal = 4.dp)
                    .testTag("editor_play_pause_button"),
                ) {
                  Icon(
                    imageVector = if (uiState.playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (uiState.playerState.isPlaying) "Pause preview" else "Play preview",
                    tint = ChartreuseElectric,
                    modifier = Modifier.size(20.dp),
                  )
                  Text(
                    text = if (uiState.playerState.isPlaying) "Pause" else "Play",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ChartreuseElectric,
                  )
                }
                Text(
                  text = "${formatTimecode(uiState.playerState.positionMs)} / ${formatTimecode(uiState.trimRange.endMs)}",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                )
              }

              StudioUnderlineTabBar(
                options = listOf(1f, 1.25f, 1.5f),
                selectedOption = uiState.playerState.playbackSpeed,
                labelProvider = { if (it == 1f) "1x" else "${it}x" },
                onSelect = { speed -> onIntent(EditorIntent.SetPlaybackSpeed(speed)) },
                testTagPrefix = "editor_speed",
              )
            }
          }
        }

        // Clean Timeline card matching 7_editor_after.png (Timeline + Save Trim + waveform + dashed B-Roll slot)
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
            onOpenBroll = { onOpenBroll(clipId) },
            waveformPeaks = uiState.waveformPeaks,
            showTimelineEditIcons = singleExportPlacement,
          )
        }

        uiState.statusMessage?.let { msg ->
          val looksLikeError = msg.contains("error", ignoreCase = true) ||
            msg.contains("fail", ignoreCase = true) ||
            msg.contains("missing", ignoreCase = true) ||
            msg.contains("unable", ignoreCase = true)
          item {
            Text(
              text = msg,
              style = MaterialTheme.typography.bodySmall,
              color = if (looksLikeError) MaterialTheme.colorScheme.error else StudioSuccess,
            )
          }
        }
      }
    }

    if (showBeatEditorSheet && clip != null) {
      EditorBeatsModalSheet(
        beats = clip.beats,
        onDismiss = { showBeatEditorSheet = false },
        onSave = { updated ->
          onIntent(EditorIntent.UpdateBeats(updated))
          showBeatEditorSheet = false
        },
      )
    }

    if (uiState.showExportSheet) {
      EditorExportModalSheet(
        uiState = uiState,
        showSheetCaptionSwitch = showSheetCaptionSwitch,
        onToggleBurnInLowerThird = onToggleBurnInLowerThird,
        onToggleAutoCaptions = onToggleAutoCaptions,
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
            "Your updated trim (${formatTimecode(uiState.trimRange.startMs)} – ${formatTimecode(uiState.trimRange.endMs)}) has not been saved yet.",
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
              showDiscardPrompt = false
              onIntent(EditorIntent.CommitTrimAndExit)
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
private fun EditorBottomTextAction(
  label: String,
  highlighted: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Text(
    text = label,
    style = MaterialTheme.typography.labelLarge,
    fontWeight = FontWeight.Bold,
    color = if (highlighted) ChartreuseElectric else MaterialTheme.colorScheme.onSurface,
    modifier = modifier
      .clip(RoundedCornerShape(8.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 12.dp, vertical = 8.dp),
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorBeatsModalSheet(
  beats: List<StoryBeat>,
  onDismiss: () -> Unit,
  onSave: (List<StoryBeat>) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var editableBeats by remember(beats) { mutableStateOf(beats) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier.testTag("editor_beats_modal_sheet"),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = StudioSpacing.lg, vertical = StudioSpacing.sm),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Text(
        text = "Edit Story Beats",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
      )
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f, fill = false)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      ) {
        editableBeats.forEachIndexed { idx, beat ->
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "${idx + 1}. ${beat.role.displayTitle}",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
            OutlinedTextField(
              value = beat.narration,
              onValueChange = { updatedText ->
                editableBeats = editableBeats.mapIndexed { i, b ->
                  if (i == idx) b.copy(narration = updatedText) else b
                }
              },
              minLines = 2,
              maxLines = 4,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_beat_edit_input_$idx"),
            )
          }
        }
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      ) {
        ExpressiveOutlinedPillButton(
          text = "Cancel",
          onClick = onDismiss,
          modifier = Modifier.weight(1f),
        )
        ExpressivePrimaryButton(
          text = "Save Beats",
          onClick = { onSave(editableBeats) },
          modifier = Modifier
            .weight(1.4f)
            .testTag("editor_save_beats_button"),
        )
      }
      Spacer(Modifier.height(StudioSpacing.xs))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorExportModalSheet(
  uiState: EditorUiState,
  showSheetCaptionSwitch: Boolean = false,
  onToggleBurnInLowerThird: (Boolean) -> Unit = {},
  onToggleAutoCaptions: (Boolean) -> Unit = {},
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
        .testTag("export_composition")
        .padding(horizontal = StudioSpacing.lg)
        .padding(bottom = StudioSpacing.lg),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.md),
    ) {
      Text(
        text = "Export Video",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
      )

      val plan = uiState.compositionSummary
      val beatCount = plan?.audioSegments?.size ?: uiState.totalBeatCount.coerceAtLeast(1)
      val voicedTracks = plan?.voicedSegmentCount ?: uiState.voicedBeatCount
      val videoLabel = when {
        uiState.hasSourceVideo -> "Source Video"
        uiState.avatarEnrolledOnDisk && uiState.dittoAnimatedExportReady && voicedTracks > 0 -> "Animated Avatar"
        uiState.avatarEnrolledOnDisk -> "Avatar Portrait"
        else -> "Studio Stage"
      }
      val speedText = if (uiState.playerState.playbackSpeed == 1f) "1x" else "${uiState.playerState.playbackSpeed}x"
      val audioSummary = if (voicedTracks > 0) {
        "$voicedTracks of $beatCount beats narrated · $speedText"
      } else {
        "No narration · Add it in Voice or export as is"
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
            .padding(StudioSpacing.md),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = "Video: $videoLabel · ${uiState.selectedResolution.width}×${uiState.selectedResolution.height}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "Audio: $audioSummary",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (showSheetCaptionSwitch) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Burn-in lower-third captions",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              androidx.compose.material3.Switch(
                checked = uiState.burnInLowerThird,
                onCheckedChange = onToggleBurnInLowerThird,
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Word-synced auto captions",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              androidx.compose.material3.Switch(
                checked = uiState.autoCaptionsEnabled,
                onCheckedChange = onToggleAutoCaptions,
              )
            }
          } else {
            Text(
              text = if (uiState.burnInLowerThird) "Lower-third captions burned in" else "Lower-third captions off",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = ChartreuseElectric,
            )
          }
        }
      }

      StudioUnderlineTabBar(
        options = ExportResolution.entries,
        selectedOption = uiState.selectedResolution,
        labelProvider = { res ->
          when (res) {
            ExportResolution.HD_1080_VERTICAL -> "9:16"
            ExportResolution.HD_1080_LANDSCAPE -> "16:9"
            ExportResolution.SQUARE_1080 -> "1:1"
          }
        },
        onSelect = onSelectResolution,
      )

      StudioUnderlineTabBar(
        options = ExportFrameRate.entries,
        selectedOption = uiState.selectedFrameRate,
        labelProvider = { it.label },
        onSelect = onSelectFrameRate,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      ) {
        ExpressiveOutlinedPillButton(
          text = "Cancel",
          onClick = onDismiss,
          modifier = Modifier.weight(1f).testTag("export_back_to_editor"),
        )
        ExpressivePrimaryButton(
          text = if (uiState.isEnqueuingRender) "Queuing…" else "Start Render",
          enabled = !uiState.isEnqueuingRender,
          onClick = onStartRender,
          modifier = Modifier
            .weight(1f)
            .testTag("export_start"),
        )
      }
    }
  }
}
