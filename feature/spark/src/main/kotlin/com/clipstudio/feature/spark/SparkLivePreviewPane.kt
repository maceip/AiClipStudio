package com.clipstudio.feature.spark

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabBar
import com.clipstudio.core.designsystem.components.clipArtworkBrush
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSuccess
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SparkPreviewViewModel : ViewModel {
  private val draftStore: SparkDraftStore
  private val clipRepository: ClipRepository?
  val uiState: StateFlow<SparkUiState>

  @Inject
  constructor(
    draftStore: SparkDraftStore,
    clipRepository: ClipRepository,
  ) : super() {
    this.draftStore = draftStore
    this.clipRepository = clipRepository
    this.uiState = draftStore.state
  }

  constructor(draftStore: SparkDraftStore) : super() {
    this.draftStore = draftStore
    this.clipRepository = null
    this.uiState = draftStore.state
  }

  private val _effects = MutableSharedFlow<SparkEffect>()
  val effects: SharedFlow<SparkEffect> = _effects.asSharedFlow()

  private var isPersisting = false

  fun persistDraftAndContinueToVoice() {
    val state = uiState.value
    if (state.beats.isEmpty() || state.isGeneratingBeats || isPersisting) return
    isPersisting = true
    viewModelScope.launch {
      try {
        val repo = clipRepository
        val safeBeats = state.beats.map { beat ->
          val safeHeadline = beat.headline.trim().ifBlank {
            beat.narration.trim()
              .split(Regex("\\s+"))
              .filter { it.isNotBlank() }
              .take(6)
              .joinToString(" ")
              .ifBlank { beat.role.displayTitle }
          }
          val safeVisualCue = beat.visualCue.trim().ifBlank {
            "Studio frame for ${beat.role.displayTitle.lowercase()}"
          }
          beat.copy(headline = safeHeadline, visualCue = safeVisualCue)
        }
        val targetClipId = if (repo != null) {
          withContext(NonCancellable) {
            repo.updateClipScriptPreservingMedia(
              clipId = state.draftClipId,
              title = state.clipTitle.ifBlank { state.ideaInput.take(48) },
              ideaPrompt = state.ideaInput.trim(),
              deskTag = state.deskTag.ifBlank { "BREAKING" },
              beats = safeBeats,
            ).id
          }
        } else {
          state.draftClipId
        }
        _effects.emit(SparkEffect.NavigateToVoice(targetClipId))
      } finally {
        isPersisting = false
      }
    }
  }
}

/**
 * Live broadcast storyboard preview rendered inside Navigation 3's [SupportingPaneSceneStrategy]
 * supporting pane alongside [SparkScreen] on tablet/foldable/desktop (`>=840dp`) windows,
 * or pushed full-screen on compact phones.
 */
@Composable
fun SparkLivePreviewPane(
  onBack: (() -> Unit)?,
  onContinueToVoice: ((String) -> Unit)? = null,
  viewModel: SparkPreviewViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val currentOnContinueToVoice by rememberUpdatedState(onContinueToVoice)

  LaunchedEffect(viewModel) {
    viewModel.effects.collect { effect ->
      if (effect is SparkEffect.NavigateToVoice) {
        currentOnContinueToVoice?.invoke(effect.clipId)
      }
    }
  }

  SparkLivePreviewContent(
    uiState = uiState,
    onBack = onBack,
    onContinueToVoice = if (onContinueToVoice != null) {
      { viewModel.persistDraftAndContinueToVoice() }
    } else {
      null
    },
  )
}

@Composable
fun SparkLivePreviewContent(
  uiState: SparkUiState,
  onBack: (() -> Unit)? = null,
  onContinueToVoice: (() -> Unit)? = null,
) {
  var selectedBeatIndex by remember(uiState.beats.size) { mutableIntStateOf(0) }
  val safeIndex = selectedBeatIndex.coerceIn(0, (uiState.beats.lastIndex).coerceAtLeast(0))
  val activeBeat = uiState.beats.getOrNull(safeIndex)
  val totalRuntimeMs = uiState.beats.sumOf { it.durationMs }

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
        bottom = 96.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars)
        .testTag("spark_live_preview_pane"),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            if (onBack != null) {
              IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
              ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close preview")
              }
            } else {
              Icon(
                Icons.Outlined.LiveTv,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Live Broadcast Preview",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = if (uiState.isGeneratingBeats) {
                  "Streaming beat rundown from LiteRT-LM…"
                } else if (uiState.beats.isEmpty()) {
                  "Waiting for 4-beat Spark expansion"
                } else {
                  "${uiState.beats.size} beats · ${formatTimecode(totalRuntimeMs)} vertical cut"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Text(
            text = if (uiState.isGeneratingBeats) "LIVE STREAM" else uiState.deskTag,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (uiState.isGeneratingBeats) StudioInfo else StudioSuccess,
          )
        }
      }

      // 9:16 Vertical News Frame Preview
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .aspectRatio(9f / 11f)
              .background(clipArtworkBrush(uiState.draftClipId.hashCode() + safeIndex * 31)),
          ) {
            Column(
              modifier = Modifier
                .fillMaxSize()
                .padding(StudioSpacing.md),
              verticalArrangement = Arrangement.SpaceBetween,
            ) {
              // Top broadcast desk + runtime (inline typography, zero pill boxes)
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = uiState.deskTag,
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                  color = ChartreuseElectric,
                )
                Text(
                  text = if (activeBeat != null) {
                    "BEAT ${safeIndex + 1}/${uiState.beats.size} · ${formatTimecode(activeBeat.durationMs)}"
                  } else {
                    "00:00"
                  },
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = Color.White,
                )
              }

              // Center B-roll cue overlay
              if (uiState.isGeneratingBeats) {
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(StudioSpacing.md),
                  verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  Text(
                    text = "Streaming on-device beats…",
                    style = MaterialTheme.typography.titleSmall,
                    color = ChartreuseElectric,
                  )
                  // A thin progress line, not a second operation presenter: the action that
                  // owns the generation shows the one presenter, under the Generate button.
                  if (uiState.generateOperation != null) {
                    Box(
                      modifier = Modifier
                        .fillMaxWidth()
                        .height(StudioSize.hairline)
                        .background(ChartreuseElectric),
                    )
                  }
                  if (uiState.streamingPreview.isNotBlank()) {
                    Text(
                      text = uiState.streamingPreview.takeLast(160),
                      style = MaterialTheme.typography.bodySmall,
                      color = Color.White.copy(alpha = 0.9f),
                      maxLines = 4,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              } else if (activeBeat != null) {
                Row(
                  modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Icon(
                    Icons.Outlined.MovieCreation,
                    contentDescription = null,
                    tint = ChartreuseElectric,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = "B-ROLL: ${activeBeat.visualCue}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              } else {
                Text(
                  text = uiState.ideaInput.ifBlank {
                    "Enter a one-sentence news spark on the left to preview the 4-beat vertical cut live."
                  },
                  style = MaterialTheme.typography.bodyMedium,
                  color = Color.White.copy(alpha = 0.85f),
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(StudioSpacing.md),
                )
              }

              // Lower-third broadcast graphic
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .background(Color.Black.copy(alpha = 0.72f))
                  .padding(StudioSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                if (activeBeat != null) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                  ) {
                    Text(
                      text = activeBeat.role.displayTitle,
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.SemiBold,
                      color = ChartreuseElectric,
                    )
                    Text(
                      text = activeBeat.headline,
                      style = MaterialTheme.typography.titleSmall,
                      color = ChartreuseElectric,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  Text(
                    text = activeBeat.narration,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                  )
                } else {
                  Text(
                    text = uiState.clipTitle.ifBlank { "CLIP STUDIO LOWER-THIRD" },
                    style = MaterialTheme.typography.titleSmall,
                    color = ChartreuseElectric,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = "Reordering beats or streaming a rewrite updates this preview frame immediately.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                  )
                }
              }
            }
          }
        }
      }

      // Beat scrubber tabs synced to dragged beat order
      if (uiState.beats.isNotEmpty()) {
        item {
          StudioUnderlineTabBar(
            options = uiState.beats.indices.toList(),
            selectedOption = safeIndex,
            labelProvider = { idx -> "${idx + 1}. ${uiState.beats[idx].role.name}" },
            onSelect = { selectedBeatIndex = it },
            testTagPrefix = "spark_preview_beat_chip",
          )
        }

        // Storyboard rundown summary strip
        item {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier.padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Text("Rundown Sequence", style = MaterialTheme.typography.titleSmall)
              uiState.beats.forEachIndexed { idx, beat ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "${idx + 1}. ${beat.headline}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (idx == safeIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  Spacer(Modifier.size(8.dp))
                  Text(
                    text = formatTimecode(beat.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }

        if (onContinueToVoice != null) {
          item {
            // A direct action of the design system: a filled primary on the full-screen pane, a
            // plain text action in the supporting pane. Never a pill.
            if (onBack != null) {
              StudioPrimaryAction(
                label = "Continue to Voice",
                onClick = onContinueToVoice,
                modifier = Modifier.fillMaxWidth(),
                testTag = "spark_preview_continue_to_voice_button",
              )
            } else {
              StudioTextAction(
                label = "Continue to Voice",
                onClick = onContinueToVoice,
                modifier = Modifier.fillMaxWidth(),
                testTag = "spark_preview_continue_to_voice_button",
              )
            }
          }
        }
      }
    }
  }
}
