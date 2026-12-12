package com.clipstudio.feature.spark

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import java.util.Locale

@Composable
fun SparkScreen(
  initialIdea: String,
  onOpenEditor: (String) -> Unit,
  onOpenVoice: (String) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenPreview: (() -> Unit)? = null,
  onBack: (() -> Unit)? = null,
  viewModel: SparkViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val currentOnOpenEditor by rememberUpdatedState(onOpenEditor)
  val currentOnOpenVoice by rememberUpdatedState(onOpenVoice)

  LaunchedEffect(initialIdea) {
    if (initialIdea.isNotBlank()) {
      viewModel.onIntent(SparkIntent.SetInitialIdea(initialIdea))
    }
  }

  LaunchedEffect(viewModel) {
    viewModel.effects.collect { effect ->
      when (effect) {
        is SparkEffect.NavigateToEditor -> currentOnOpenEditor(effect.clipId)
        is SparkEffect.NavigateToVoice -> currentOnOpenVoice(effect.clipId)
      }
    }
  }

  SparkScreenContent(
    uiState = uiState,
    onIntent = viewModel::onIntent,
    onOpenModelManager = onOpenModelManager,
    onOpenPreview = onOpenPreview,
    onBack = onBack,
  )
}

@Composable
fun SparkScreenContent(
  uiState: SparkUiState,
  onIntent: (SparkIntent) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenPreview: (() -> Unit)? = null,
  onBack: (() -> Unit)? = null,
  unifiedContinueFooter: Boolean = false,
) {
  val haptic = LocalHapticFeedback.current
  val focusManager = LocalFocusManager.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val listState = rememberLazyListState()
  var draggingIndex by remember { mutableIntStateOf(-1) }
  var dragOffsetY by remember { mutableFloatStateOf(0f) }
  var previousBeatCount by remember { mutableIntStateOf(uiState.beats.size) }
  var pendingScrollToRundown by remember { mutableStateOf(false) }

  LaunchedEffect(uiState.isGeneratingBeats) {
    if (uiState.isGeneratingBeats) {
      focusManager.clearFocus(force = true)
      keyboardController?.hide()
      pendingScrollToRundown = true
    }
  }

  LaunchedEffect(uiState.beats.size, uiState.beats.firstOrNull()?.id, pendingScrollToRundown) {
    val firstBeatStreamedIn = (previousBeatCount == 0 && uiState.beats.isNotEmpty()) ||
      (pendingScrollToRundown && uiState.beats.isNotEmpty())
    previousBeatCount = uiState.beats.size
    if (firstBeatStreamedIn) {
      pendingScrollToRundown = false
      if (uiState.beats.isNotEmpty()) {
        listState.animateScrollToItem(index = 2)
      }
    }
  }

  val isBusyStreaming = uiState.isGeneratingBeats ||
    uiState.rewritingBeatIds.isNotEmpty() ||
    uiState.queuedRewriteBeatIds.isNotEmpty()

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      state = listState,
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
        bottom = 48.dp,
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
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            modifier = Modifier.weight(1f),
          ) {
            if (onBack != null) {
              IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
              }
            }
            Text(
              text = "Spark Story",
              style = MaterialTheme.typography.headlineMedium,
              maxLines = 1,
            )
          }
          if (uiState.beats.isNotEmpty()) {
            Text(
              text = "Continue →",
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
              color = if (isBusyStreaming) {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
              } else {
                MaterialTheme.colorScheme.primary
              },
              modifier = Modifier
                .clickable(enabled = !isBusyStreaming) { onIntent(SparkIntent.SaveAndRecordVoice) }
                .padding(horizontal = 8.dp, vertical = 10.dp),
            )
          }
        }
      }

      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            OutlinedTextField(
              value = uiState.ideaInput,
              onValueChange = { onIntent(SparkIntent.UpdateIdea(it)) },
              placeholder = { Text("Enter a sentence for your story…") },
              minLines = 2,
              maxLines = 4,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("spark_idea_input"),
            )

            uiState.error?.let { err ->
              Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (uiState.isGeneratingBeats) {
                ExpressiveLoadingBadge(contained = true)
                ExpressiveOutlinedPillButton(
                  text = "Cancel",
                  icon = Icons.Outlined.Close,
                  onClick = { onIntent(SparkIntent.CancelGeneration) },
                  modifier = Modifier
                    .weight(1f)
                    .testTag("spark_cancel_button"),
                )
              } else {
                ExpressivePrimaryButton(
                  text = "Generate",
                  onClick = {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                    pendingScrollToRundown = true
                    onIntent(SparkIntent.GenerateBeats)
                  },
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spark_generate_button"),
                )
              }
            }
          }
        }
      }

      item {
        AnimatedVisibility(visible = uiState.isGeneratingBeats) {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier.padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Text(
                text = if (uiState.engineState.isLoading) "Loading writing model…" else "Writing beats…",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              ExpressiveWavyProgressBar(progress = null)
              if (uiState.streamingPreview.isNotBlank()) {
                Text(
                  text = uiState.streamingPreview,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }

      if (uiState.beats.isNotEmpty()) {
        itemsIndexed(uiState.beats, key = { _, b -> b.id }) { index, beat ->
          val isDragging = draggingIndex == index
          val isRewriting = beat.id in uiState.rewritingBeatIds || uiState.rewritingBeatId == beat.id
          val isQueued = beat.id in uiState.queuedRewriteBeatIds && !isRewriting
          EditableBeatCard(
            beat = beat,
            index = index,
            totalCount = uiState.beats.size,
            ordinalOnlyHeader = unifiedContinueFooter,
            isRewriting = isRewriting,
            isQueued = isQueued,
            activeTone = uiState.activeRewriteTones[beat.id],
            beatError = uiState.beatErrors[beat.id],
            isDragging = isDragging,
            dragTranslationY = if (isDragging) dragOffsetY else 0f,
            onNarrationChange = { onIntent(SparkIntent.EditBeatNarration(beat.id, it)) },
            onRewrite = { tone -> onIntent(SparkIntent.RewriteBeat(beat.id, tone)) },
            onCancelRewrite = { onIntent(SparkIntent.CancelBeatRewrite(beat.id)) },
            onMoveUp = {
              if (index > 0) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onIntent(SparkIntent.MoveBeat(index, index - 1))
              }
            },
            onMoveDown = {
              if (index < uiState.beats.lastIndex) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onIntent(SparkIntent.MoveBeat(index, index + 1))
              }
            },
            onDragStart = {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              draggingIndex = index
              dragOffsetY = 0f
            },
            onDragDelta = { deltaY ->
              dragOffsetY += deltaY
              val swapThresholdPx = 180f
              if (dragOffsetY > swapThresholdPx && draggingIndex in 0 until uiState.beats.lastIndex) {
                val target = draggingIndex + 1
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onIntent(SparkIntent.MoveBeat(draggingIndex, target))
                draggingIndex = target
                dragOffsetY -= swapThresholdPx
              } else if (dragOffsetY < -swapThresholdPx && draggingIndex > 0) {
                val target = draggingIndex - 1
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onIntent(SparkIntent.MoveBeat(draggingIndex, target))
                draggingIndex = target
                dragOffsetY += swapThresholdPx
              }
            },
            onDragEnd = {
              draggingIndex = -1
              dragOffsetY = 0f
            },
            modifier = Modifier
              .animateItem()
              .zIndex(if (isDragging) 2f else 0f),
          )
        }

        item {
          if (unifiedContinueFooter) {
            Column(
              modifier = Modifier.fillMaxWidth(),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressivePrimaryButton(
                text = "Continue to Voice & Avatar",
                icon = Icons.Outlined.Mic,
                enabled = !isBusyStreaming,
                onClick = { onIntent(SparkIntent.SaveAndRecordVoice) },
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("spark_to_voice_button"),
              )
              Text(
                text = "Skip straight to timeline",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isBusyStreaming) 0.45f else 1f),
                modifier = Modifier
                  .clickable(enabled = !isBusyStreaming) { onIntent(SparkIntent.SaveAndOpenEditor) }
                  .padding(vertical = 6.dp, horizontal = 12.dp)
                  .testTag("spark_to_editor_button"),
              )
            }
          } else {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressiveOutlinedPillButton(
                text = "Open Timeline",
                icon = Icons.Outlined.MovieCreation,
                enabled = !isBusyStreaming,
                onClick = { onIntent(SparkIntent.SaveAndOpenEditor) },
                modifier = Modifier
                  .weight(1f)
                  .testTag("spark_to_editor_button"),
              )
              ExpressivePrimaryButton(
                text = "Continue to Voice",
                icon = Icons.Outlined.Mic,
                enabled = !isBusyStreaming,
                onClick = { onIntent(SparkIntent.SaveAndRecordVoice) },
                modifier = Modifier
                  .weight(1f)
                  .testTag("spark_to_voice_button"),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun EditableBeatCard(
  beat: StoryBeat,
  index: Int,
  totalCount: Int,
  ordinalOnlyHeader: Boolean = false,
  isRewriting: Boolean,
  isQueued: Boolean,
  activeTone: RewriteTone?,
  beatError: String?,
  isDragging: Boolean,
  dragTranslationY: Float,
  onNarrationChange: (String) -> Unit,
  onRewrite: (RewriteTone) -> Unit,
  onCancelRewrite: () -> Unit,
  onMoveUp: () -> Unit,
  onMoveDown: () -> Unit,
  onDragStart: () -> Unit,
  onDragDelta: (Float) -> Unit,
  onDragEnd: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var activeToneLabel by remember(beat.id) { mutableStateOf<String?>(null) }
  val latestOnDragStart by rememberUpdatedState(onDragStart)
  val latestOnDragDelta by rememberUpdatedState(onDragDelta)
  val latestOnDragEnd by rememberUpdatedState(onDragEnd)

  StudioHairlineCard(
    containerColor = if (isDragging) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
    } else {
      MaterialTheme.colorScheme.surface
    },
    modifier = modifier
      .fillMaxWidth()
      .graphicsLayer {
        translationY = dragTranslationY
        val scale = if (isDragging) 1.02f else 1f
        scaleX = scale
        scaleY = scale
        shadowElevation = if (isDragging) 16f else 0f
      }
      .testTag("spark_beat_card_$index"),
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
          Icon(
            imageVector = Icons.Outlined.DragHandle,
            contentDescription = "Drag beat ${index + 1} to reorder",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
              .size(24.dp)
              .pointerInput(beat.id) {
                detectVerticalDragGestures(
                  onDragStart = { latestOnDragStart() },
                  onDragEnd = { latestOnDragEnd() },
                  onDragCancel = { latestOnDragEnd() },
                  onVerticalDrag = { change, dragAmount ->
                    change.consume()
                    latestOnDragDelta(dragAmount)
                  },
                )
              }
              .testTag("spark_beat_drag_handle_$index"),
          )
          Text(
            text = if (ordinalOnlyHeader) "${index + 1}" else "${index + 1}. ${beat.role.displayTitle}",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = formatTimecode(beat.durationMs),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          IconButton(
            onClick = onMoveUp,
            enabled = index > 0,
            modifier = Modifier
              .size(44.dp)
              .testTag("spark_beat_move_up_$index"),
          ) {
            Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Move beat up")
          }
          IconButton(
            onClick = onMoveDown,
            enabled = index < totalCount - 1,
            modifier = Modifier
              .size(44.dp)
              .testTag("spark_beat_move_down_$index"),
          ) {
            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Move beat down")
          }
        }
      }

      if (isRewriting) {
        Text(
          text = "Rewriting ${activeTone?.label ?: activeToneLabel ?: "beat"}…",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        ExpressiveWavyProgressBar(progress = null)
      } else if (isQueued) {
        Text(
          text = "Queued (${activeTone?.label ?: activeToneLabel ?: "rewrite"})…",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (!beatError.isNullOrBlank()) {
        Text(
          text = beatError,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }

      OutlinedTextField(
        value = beat.narration,
        onValueChange = onNarrationChange,
        minLines = 2,
        maxLines = 4,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("beat_narration_$index"),
      )

      Spacer(Modifier.height(2.dp))
      @OptIn(ExperimentalLayoutApi::class)
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        if (isRewriting || isQueued) {
          Text(
            text = if (isRewriting) "Stop Rewrite" else "Cancel Queued",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier
              .clickable(onClick = onCancelRewrite)
              .padding(vertical = 6.dp)
              .testTag("cancel_rewrite_beat_$index"),
          )
        } else {
          RewriteTone.entries.forEach { tone ->
            Text(
              text = tone.label,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier
                .clickable {
                  activeToneLabel = tone.label
                  onRewrite(tone)
                }
                .padding(vertical = 6.dp)
                .testTag("rewrite_beat_${index}_${tone.name.lowercase()}"),
            )
          }
        }
      }
    }
  }
}
