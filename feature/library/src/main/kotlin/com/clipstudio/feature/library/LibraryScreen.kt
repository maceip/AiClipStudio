package com.clipstudio.feature.library

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.width
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipstudio.core.designsystem.components.ClipStatusBadge
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StatusPill
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.clipArtworkBrush
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.LocalNavAnimatedVisibilityScope
import com.clipstudio.core.designsystem.theme.LocalSharedTransitionScope
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.LlmEngineMode

@Composable
fun LibraryScreen(
  onOpenClip: (String) -> Unit,
  onNewSpark: (String) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenCloneStudio: () -> Unit = {},
  viewModel: LibraryViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  // Signal Time-to-Full-Display (TTFD) for Baseline Profiles once initial Room query settles
  ReportDrawnWhen { !uiState.isLoading }

  LibraryScreenContent(
    uiState = uiState,
    onOpenClip = onOpenClip,
    onNewSpark = onNewSpark,
    onOpenModelManager = onOpenModelManager,
    onSearchChange = { viewModel.onIntent(LibraryIntent.UpdateSearch(it)) },
    onStatusFilterSelect = { viewModel.onIntent(LibraryIntent.SelectStatusFilter(it)) },
    onDeleteClip = { viewModel.onIntent(LibraryIntent.DeleteClip(it)) },
    onOpenCloneStudio = onOpenCloneStudio,
  )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun LibraryScreenContent(
  uiState: LibraryUiState,
  onOpenClip: (String) -> Unit,
  onNewSpark: (String) -> Unit,
  onOpenModelManager: () -> Unit,
  onSearchChange: (String) -> Unit,
  onStatusFilterSelect: (ClipStatus?) -> Unit,
  onDeleteClip: (String) -> Unit,
  onOpenCloneStudio: () -> Unit = {},
) {
  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
    floatingActionButton = {
      FloatingActionButton(
        onClick = { onNewSpark("") },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.testTag("library_spark_fab"),
      ) {
        Icon(Icons.Rounded.AutoAwesome, contentDescription = "Create new Spark clip")
      }
    },
  ) { innerPadding ->
    LazyVerticalGrid(
      columns = GridCells.Adaptive(minSize = 260.dp),
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
        bottom = 96.dp,
      ),
      horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars),
    ) {
      item(span = { GridItemSpan(maxLineSpan) }) {
        LibraryHeaderBanner(
          clipCount = uiState.clips.size,
          engineReady = uiState.llmEngineState.mode == LlmEngineMode.LITERT_ON_DEVICE,
          backendLabel = uiState.llmEngineState.backend.label,
          hasVoiceClone = uiState.hasVoiceClone,
          hasVideoClone = uiState.hasVideoClone,
          onOpenModelManager = onOpenModelManager,
          onOpenCloneStudio = onOpenCloneStudio,
          onQuickSpark = { onNewSpark("") },
        )
      }

      item(span = { GridItemSpan(maxLineSpan) }) {
        Column(verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs)) {
          OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search clips, desks, or beat scripts") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search clips") },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
              focusedContainerColor = MaterialTheme.colorScheme.surface,
              unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("library_search_input"),
          )

          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            item {
              FilterChip(
                selected = uiState.selectedStatus == null,
                onClick = { onStatusFilterSelect(null) },
                label = { Text("All (${uiState.clips.size})") },
              )
            }
            items(ClipStatus.entries) { status ->
              FilterChip(
                selected = uiState.selectedStatus == status,
                onClick = {
                  val next = if (uiState.selectedStatus == status) null else status
                  onStatusFilterSelect(next)
                },
                label = { Text(status.label) },
              )
            }
          }
        }
      }

      if (uiState.isLoading) {
        item(span = { GridItemSpan(maxLineSpan) }) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.xl),
            contentAlignment = Alignment.Center,
          ) {
            ExpressiveLoadingBadge(contained = true)
          }
        }
      } else if (uiState.filteredClips.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.xl),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              Icon(
                Icons.Outlined.MovieCreation,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(36.dp),
              )
              Text(
                text = "No news clips match this filter yet",
                style = MaterialTheme.typography.titleMedium,
              )
              ExpressivePrimaryButton(
                text = "Spark a 4-beat clip",
                icon = Icons.Outlined.AutoAwesome,
                onClick = { onNewSpark("") },
                modifier = Modifier.testTag("empty_library_spark_button"),
              )
            }
          }
        }
      } else {
        items(uiState.filteredClips, key = { it.id }) { clip ->
          var confirmDelete by remember(clip.id) { mutableStateOf(false) }
          ClipGridCard(
            clip = clip,
            onOpen = { onOpenClip(clip.id) },
            onDelete = { confirmDelete = true },
          )
          if (confirmDelete) {
            AlertDialog(
              onDismissRequest = { confirmDelete = false },
              title = { Text("Delete this clip?") },
              text = { Text("\"${clip.title}\" and its spoken beats will be removed from this phone. This cannot be undone.") },
              confirmButton = {
                TextButton(
                  onClick = {
                    confirmDelete = false
                    onDeleteClip(clip.id)
                  },
                  modifier = Modifier.testTag("library_delete_confirm"),
                ) { Text("Delete") }
              },
              dismissButton = {
                TextButton(onClick = { confirmDelete = false }, modifier = Modifier.testTag("library_delete_cancel")) { Text("Keep") }
              },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun LibraryHeaderBanner(
  clipCount: Int,
  engineReady: Boolean,
  backendLabel: String,
  hasVoiceClone: Boolean,
  hasVideoClone: Boolean,
  onOpenModelManager: () -> Unit,
  onOpenCloneStudio: () -> Unit,
  onQuickSpark: () -> Unit,
) {
  StudioHairlineCard(
    containerColor = MaterialTheme.colorScheme.surface,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(StudioSpacing.md),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Clip Studio",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = if (clipCount == 1) "1 clip" else "$clipCount clips",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Surface(
          onClick = onOpenModelManager,
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.testTag("library_model_badge"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Icon(
              Icons.Outlined.Memory,
              contentDescription = "On-device AI model status",
              tint = if (engineReady) StudioSuccess else MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(15.dp),
            )
            Text(
              text = "Models",
              style = MaterialTheme.typography.labelSmall,
              maxLines = 1,
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        if (engineReady) {
          StatusPill(text = "Writing model loaded", accentColor = StudioSuccess)
        } else {
          Spacer(Modifier.width(1.dp))
        }
        ExpressivePrimaryButton(
          text = "New Spark",
          icon = Icons.Rounded.AutoAwesome,
          onClick = onQuickSpark,
          modifier = Modifier.testTag("header_new_spark_button"),
        )
      }

      Surface(
        onClick = onOpenCloneStudio,
        shape = RoundedCornerShape(12.dp),
        color = if (hasVoiceClone && hasVideoClone) {
          StudioSuccess.copy(alpha = 0.14f)
        } else {
          StudioInfo.copy(alpha = 0.12f)
        },
        modifier = Modifier
          .fillMaxWidth()
          .testTag("library_clone_studio_badge"),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              Icons.Outlined.FaceRetouchingNatural,
              contentDescription = "Open Clone Studio",
              tint = if (hasVoiceClone && hasVideoClone) StudioSuccess else MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = when {
                hasVoiceClone && hasVideoClone -> "Your voice and face are set up"
                hasVoiceClone -> "Voice is set up · add your face"
                hasVideoClone -> "Face is set up · add your voice"
                else -> "Set up your voice and face"
              },
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Text(
            text = "Clone Studio",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ClipGridCard(
  clip: ClipProject,
  onOpen: () -> Unit,
  onDelete: () -> Unit,
) {
  val sharedTransitionScope = LocalSharedTransitionScope.current
  val animatedVisibilityScope = LocalNavAnimatedVisibilityScope.current

  val sharedThumbModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
    with(sharedTransitionScope) {
      Modifier.sharedBounds(
        sharedContentState = rememberSharedContentState(key = "clip_thumbnail_${clip.id}"),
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
        sharedContentState = rememberSharedContentState(key = "clip_title_${clip.id}"),
        animatedVisibilityScope = animatedVisibilityScope,
      )
    }
  } else {
    Modifier
  }

  val sharedDeskModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
    with(sharedTransitionScope) {
      Modifier.sharedBounds(
        sharedContentState = rememberSharedContentState(key = "clip_desk_${clip.id}"),
        animatedVisibilityScope = animatedVisibilityScope,
      )
    }
  } else {
    Modifier
  }

  StudioHairlineCard(
    onClick = onOpen,
    modifier = Modifier
      .fillMaxWidth()
      .testTag("clip_card_${clip.id}"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(148.dp)
          .then(sharedThumbModifier)
          .background(clipArtworkBrush(clip.accentSeed))
          .padding(StudioSpacing.sm),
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
              text = clip.deskTag,
              style = MaterialTheme.typography.labelSmall,
              color = Color(0xFF141F00),
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
          }
          Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.52f),
          ) {
            Text(
              text = formatTimecode(clip.trimRange.durationMs),
              style = MaterialTheme.typography.labelSmall,
              color = Color.White,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }

        Row(
          modifier = Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth(),
          verticalAlignment = Alignment.Bottom,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
          ) {
            Text(
              text = clip.beats.firstOrNull()?.headline ?: clip.title,
              style = MaterialTheme.typography.titleMedium,
              color = Color.White,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${clip.beats.size} beats · ${clip.attachedOverlayIds.size} overlays",
              style = MaterialTheme.typography.labelSmall,
              color = Color.White.copy(alpha = 0.78f),
              maxLines = 1,
            )
          }

          Surface(
            shape = CircleShape,
            color = ChartreuseElectric.copy(alpha = 0.92f),
            modifier = Modifier.size(34.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = "Open clip in editor",
                tint = Color(0xFF141F00),
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }
      }

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(StudioSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
      ) {
        Text(
          text = clip.title,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          modifier = sharedTitleModifier,
        )
        Text(
          text = clip.ideaPrompt,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          ClipStatusBadge(status = clip.status)
          IconButton(
            onClick = onDelete,
            modifier = Modifier.size(48.dp),
          ) {
            Icon(
              Icons.Outlined.DeleteOutline,
              contentDescription = "Delete clip",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
fun LibraryDetailPlaceholder(onStartSpark: () -> Unit) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.surfaceContainerLow)
      .padding(StudioSpacing.xl),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Icon(
        Icons.Outlined.MovieCreation,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(44.dp),
      )
      Text(
        text = "Select a news clip to edit",
        style = MaterialTheme.typography.headlineSmall,
      )
      Text(
        text = "Open any story from the library pane or spark a fresh 4-beat script on device.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(StudioSpacing.xs))
      ExpressivePrimaryButton(
        text = "Spark New Story",
        icon = Icons.Rounded.AutoAwesome,
        onClick = onStartSpark,
      )
    }
  }
}
