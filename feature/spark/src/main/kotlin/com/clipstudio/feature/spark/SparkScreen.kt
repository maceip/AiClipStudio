package com.clipstudio.feature.spark

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipstudio.core.designsystem.components.BeatRoleChip
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveSplitActionButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StatusPill
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import java.util.Locale

private val DESK_TAGS = listOf("BREAKING", "LOCAL DESK", "TECH BRIEF", "CLIMATE", "ECONOMY")
private val QUICK_SPARKS = listOf(
  "City opens 24-hour electric micro-shuttle loop connecting downtown transit hubs.",
  "Public libraries launch free on-device AI coding labs for neighborhood high schools.",
  "Regional ferry fleet completes first zero-emission hydrofoil commuter crossing.",
)

@Composable
fun SparkScreen(
  initialIdea: String,
  onOpenEditor: (String) -> Unit,
  onOpenVoice: (String) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenPreview: (() -> Unit)? = null,
  viewModel: SparkViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  LaunchedEffect(initialIdea) {
    if (initialIdea.isNotBlank()) {
      viewModel.onIntent(SparkIntent.SetInitialIdea(initialIdea))
    }
  }

  LaunchedEffect(Unit) {
    viewModel.effects.collect { effect ->
      when (effect) {
        is SparkEffect.NavigateToEditor -> onOpenEditor(effect.clipId)
        is SparkEffect.NavigateToVoice -> onOpenVoice(effect.clipId)
      }
    }
  }

  SparkScreenContent(
    uiState = uiState,
    onIntent = viewModel::onIntent,
    onOpenModelManager = onOpenModelManager,
    onOpenPreview = onOpenPreview,
  )
}

@Composable
fun SparkScreenContent(
  uiState: SparkUiState,
  onIntent: (SparkIntent) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenPreview: (() -> Unit)? = null,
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
      // Item indices: 0 = header, 1 = spark input card, 2 = streaming status, 3 = rundown header
      listState.animateScrollToItem(index = 3)
    }
  }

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
        bottom = 104.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars),
    ) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Spark Story",
              style = MaterialTheme.typography.headlineMedium,
              maxLines = 1,
            )
            if (uiState.beats.isNotEmpty() && !uiState.isGeneratingBeats) {
              TextButton(
                onClick = { onIntent(SparkIntent.StartNewStory) },
                modifier = Modifier.testTag("spark_new_story_button"),
              ) { Text("New story") }
            }
            if (onOpenPreview != null) {
              AssistChip(
                onClick = onOpenPreview,
                leadingIcon = { Icon(Icons.Outlined.LiveTv, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Preview", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                modifier = Modifier.testTag("spark_open_preview_chip"),
              )
            }
          }
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            item {
              AssistChip(
                onClick = onOpenModelManager,
                label = {
                  val tps = uiState.engineState.tokensPerSecond
                  val label = when (uiState.engineState.mode) {
                    LlmEngineMode.LITERT_ON_DEVICE ->
                      "LiteRT ${uiState.engineState.backend.name} · ${String.format(Locale.US, "%.1f", tps)} tok/s"
                    else -> "Local · .litertlm"
                  }
                  Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                },
                modifier = Modifier.testTag("spark_engine_chip"),
              )
            }
          }
          Text(
            text = "Expand one sentence into 4 editable beats, rewrite inline with on-device AI, drag to reorder, then record voice.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs)) {
              items(DESK_TAGS) { tag ->
                FilterChip(
                  selected = uiState.deskTag == tag,
                  onClick = { onIntent(SparkIntent.UpdateDeskTag(tag)) },
                  label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
                )
              }
            }

            OutlinedTextField(
              value = uiState.ideaInput,
              onValueChange = { onIntent(SparkIntent.UpdateIdea(it)) },
              label = { Text("One-sentence news spark") },
              placeholder = { Text("e.g., Downtown transit unveils solar-backed express rail...") },
              minLines = 2,
              maxLines = 4,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("spark_idea_input"),
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs)) {
              items(QUICK_SPARKS) { prompt ->
                SuggestionChip(
                  onClick = { onIntent(SparkIntent.UpdateIdea(prompt)) },
                  label = { Text(prompt.take(36) + "…", maxLines = 1) },
                )
              }
            }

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
                  text = "Cancel stream",
                  icon = Icons.Outlined.Close,
                  onClick = { onIntent(SparkIntent.CancelGeneration) },
                  modifier = Modifier
                    .weight(1f)
                    .testTag("spark_cancel_button"),
                )
              } else {
                ExpressiveSplitActionButton(
                  primaryLabel = if (uiState.beats.isEmpty()) "Generate 4 Beats" else "Regenerate Beats",
                  primaryIcon = Icons.Rounded.AutoAwesome,
                  onPrimaryClick = {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                    pendingScrollToRundown = true
                    onIntent(SparkIntent.GenerateBeats)
                  },
                  menuItems = QUICK_SPARKS.mapIndexed { idx, prompt ->
                    "Preset ${idx + 1}: ${prompt.take(30)}…" to {
                      focusManager.clearFocus(force = true)
                      keyboardController?.hide()
                      pendingScrollToRundown = true
                      onIntent(SparkIntent.UpdateIdea(prompt))
                      onIntent(SparkIntent.GenerateBeats)
                    }
                  },
                  primaryTestTag = "spark_generate_button",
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
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              ) {
                StatusPill(
                  text = if (uiState.engineState.isLoading) "Loading the writing model…" else "Writing your beats…",
                  accentColor = StudioInfo,
                )
              }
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
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Editable 4-Beat Rundown",
                style = MaterialTheme.typography.titleLarge,
              )
              Text(
                text = "Drag grip handle or tap arrows to reorder",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusPill(
              text = formatTimecode(uiState.beats.sumOf { it.durationMs }),
              accentColor = StudioSuccess,
            )
          }
        }

        itemsIndexed(uiState.beats, key = { _, b -> b.id }) { index, beat ->
          val isDragging = draggingIndex == index
          val isRewriting = beat.id in uiState.rewritingBeatIds || uiState.rewritingBeatId == beat.id
          val isQueued = beat.id in uiState.queuedRewriteBeatIds && !isRewriting
          EditableBeatCard(
            beat = beat,
            index = index,
            totalCount = uiState.beats.size,
            isRewriting = isRewriting,
            isQueued = isQueued,
            activeTone = uiState.activeRewriteTones[beat.id],
            beatError = uiState.beatErrors[beat.id],
            isDragging = isDragging,
            dragTranslationY = if (isDragging) dragOffsetY else 0f,
            onHeadlineChange = { onIntent(SparkIntent.EditBeatHeadline(beat.id, it)) },
            onNarrationChange = { onIntent(SparkIntent.EditBeatNarration(beat.id, it)) },
            onVisualCueChange = { onIntent(SparkIntent.EditBeatVisualCue(beat.id, it)) },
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
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            ExpressiveOutlinedPillButton(
              text = "Open Timeline",
              icon = Icons.Outlined.MovieCreation,
              onClick = { onIntent(SparkIntent.SaveAndOpenEditor) },
              modifier = Modifier
                .weight(1f)
                .testTag("spark_to_editor_button"),
            )
            ExpressivePrimaryButton(
              text = "Continue to Voice",
              icon = Icons.Outlined.Mic,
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

@Composable
private fun EditableBeatCard(
  beat: StoryBeat,
  index: Int,
  totalCount: Int,
  isRewriting: Boolean,
  isQueued: Boolean,
  activeTone: RewriteTone?,
  beatError: String?,
  isDragging: Boolean,
  dragTranslationY: Float,
  onHeadlineChange: (String) -> Unit,
  onNarrationChange: (String) -> Unit,
  onVisualCueChange: (String) -> Unit,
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
  var expanded by rememberSaveable(beat.id) { mutableStateOf(false) }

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
      .pointerInput(beat.id, index) {
        detectDragGesturesAfterLongPress(
          onDragStart = { onDragStart() },
          onDragEnd = { onDragEnd() },
          onDragCancel = { onDragEnd() },
          onDrag = { change, dragAmount ->
            change.consume()
            onDragDelta(dragAmount.y)
          },
        )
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
              .pointerInput(beat.id, index) {
                detectVerticalDragGestures(
                  onDragStart = { onDragStart() },
                  onDragEnd = { onDragEnd() },
                  onDragCancel = { onDragEnd() },
                  onVerticalDrag = { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount)
                  },
                )
              }
              .testTag("spark_beat_drag_handle_$index"),
          )
          BeatRoleChip(role = beat.role)
          Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.testTag("spark_beat_edit_toggle_$index"),
          ) { Text(if (expanded) "Done" else "Edit") }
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
              .size(48.dp)
              .testTag("spark_beat_move_up_$index"),
          ) {
            Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Move beat up")
          }
          IconButton(
            onClick = onMoveDown,
            enabled = index < totalCount - 1,
            modifier = Modifier
              .size(48.dp)
              .testTag("spark_beat_move_down_$index"),
          ) {
            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Move beat down")
          }
        }
      }

      if (isRewriting) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        ) {
          StatusPill(
            text = "Streaming ${activeTone?.label ?: activeToneLabel ?: "rewrite"}…",
            accentColor = StudioInfo,
          )
        }
        ExpressiveWavyProgressBar(progress = null)
      } else if (isQueued) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        ) {
          StatusPill(
            text = "Queued (${activeTone?.label ?: activeToneLabel ?: "rewrite"})…",
            accentColor = StudioInfo,
          )
        }
      }

      if (!beatError.isNullOrBlank()) {
        Text(
          text = beatError,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }

      if (expanded) {
        OutlinedTextField(
          value = beat.headline,
          onValueChange = onHeadlineChange,
          label = { Text("Lower-third headline") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
          value = beat.narration,
          onValueChange = onNarrationChange,
          label = { Text("Voiceover script") },
          minLines = 2,
          maxLines = 4,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("beat_narration_$index"),
        )

        OutlinedTextField(
          value = beat.visualCue,
          onValueChange = onVisualCueChange,
          label = { Text("B-roll / visual cue") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        // One scrolling row of rewrite styles instead of a label plus two wrapped rows.
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (isRewriting || isQueued) {
            AssistChip(
              onClick = onCancelRewrite,
              leadingIcon = { Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp)) },
              label = { Text(if (isRewriting) "Stop Rewrite" else "Cancel Queued") },
              modifier = Modifier.testTag("cancel_rewrite_beat_$index"),
            )
          } else {
            RewriteTone.entries.forEach { tone ->
              AssistChip(
                onClick = {
                  activeToneLabel = tone.label
                  onRewrite(tone)
                },
                leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(14.dp)) },
                label = { Text(tone.label) },
                modifier = Modifier.testTag("rewrite_beat_${index}_${tone.name.lowercase()}"),
              )
            }
          }
        }
      } else {
        // Collapsed: the beat reads as two lines of text; tap to edit or rewrite it.
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Edit beat ${index + 1}") { expanded = true }
            .testTag("spark_beat_summary_$index"),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Text(
            text = beat.headline,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = beat.narration,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}
