package com.clipstudio.feature.library

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioUnderlineTabBar
import com.clipstudio.core.designsystem.components.clipArtworkBrush
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.LocalNavAnimatedVisibilityScope
import com.clipstudio.core.designsystem.theme.LocalSharedTransitionScope
import com.clipstudio.core.designsystem.theme.LocalStudioBottomBarClearance
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus

@Composable
fun LibraryScreen(
  onOpenClip: (String) -> Unit,
  onNewSpark: (String) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenCloneStudio: () -> Unit = {},
  onOpenSettings: () -> Unit = {},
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
    onOpenSettings = onOpenSettings,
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
  onOpenSettings: () -> Unit = {},
  initialSparkPrompt: String = "",
  showPersonaAndWatchActions: Boolean = false,
) {
  var sparkPrompt by rememberSaveable(initialSparkPrompt) { mutableStateOf(initialSparkPrompt) }
  val shareContext = androidx.compose.ui.platform.LocalContext.current
  val bottomBarClearance = LocalStudioBottomBarClearance.current
  val filterOptions = listOf<ClipStatus?>(
    null,
    ClipStatus.SCRIPTED,
    ClipStatus.VOICED,
    ClipStatus.READY,
    ClipStatus.RENDERED,
  )

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyVerticalGrid(
      columns = GridCells.Adaptive(minSize = 260.dp),
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
        bottom = maxOf(bottomBarClearance + StudioSpacing.sm, 112.dp),
      ),
      horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars),
    ) {
      item(span = { GridItemSpan(maxLineSpan) }) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "Clip Studio",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
              .size(48.dp)
              .testTag("library_settings_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Settings,
              contentDescription = "Settings",
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      item(span = { GridItemSpan(maxLineSpan) }) {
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
            OutlinedTextField(
              value = sparkPrompt,
              onValueChange = { sparkPrompt = it },
              placeholder = { Text("Write a sentence to turn into a 4-beat clip…") },
              minLines = 2,
              maxLines = 3,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("home_spark_input"),
            )
            ExpressivePrimaryButton(
              text = "Generate",
              onClick = {
                val prompt = sparkPrompt.trim()
                if (prompt.isNotBlank()) {
                  sparkPrompt = ""
                }
                onNewSpark(prompt)
              },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("header_new_spark_button"),
            )
            if (showPersonaAndWatchActions) {
              Text(
                text = "Auto-applies your saved Voice & Avatar from Clones",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      item(span = { GridItemSpan(maxLineSpan) }) {
        Column(verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs)) {
          OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search clips or scripts…") },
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

          StudioUnderlineTabBar(
            options = filterOptions,
            selectedOption = uiState.selectedStatus,
            labelProvider = { status -> status?.label ?: "All" },
            onSelect = onStatusFilterSelect,
            testTagPrefix = "library_filter_tab",
          )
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
                text = "No clips match this filter yet",
                style = MaterialTheme.typography.titleMedium,
              )
              ExpressivePrimaryButton(
                text = "Generate",
                onClick = {
                  val prompt = sparkPrompt.trim()
                  if (prompt.isNotBlank()) {
                    sparkPrompt = ""
                  }
                  onNewSpark(prompt)
                },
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
            showWatchShareOnReady = showPersonaAndWatchActions,
            onOpen = { onOpenClip(clip.id) },
            onShare = {
              val body = buildString {
                appendLine(clip.title)
                clip.beats.forEachIndexed { i, b -> appendLine("${i + 1}. ${b.narration}") }
              }.trim()
              val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_SUBJECT, clip.title)
                putExtra(android.content.Intent.EXTRA_TEXT, body)
              }
              runCatching {
                shareContext.startActivity(android.content.Intent.createChooser(sendIntent, clip.title))
              }
            },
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ClipGridCard(
  clip: ClipProject,
  showWatchShareOnReady: Boolean = false,
  onOpen: () -> Unit,
  onShare: () -> Unit = {},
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
          .height(112.dp)
          .then(sharedThumbModifier)
          .background(clipArtworkBrush(clip.accentSeed))
          .padding(StudioSpacing.md),
        contentAlignment = Alignment.BottomStart,
      ) {
        Text(
          text = clip.beats.firstOrNull()?.headline ?: clip.title,
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(StudioSpacing.md),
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
          text = "${formatTimecode(clip.trimRange.durationMs)} · ${clip.beats.size} beats · ${clip.status.label}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
              .clickable(onClick = onOpen)
              .padding(vertical = 6.dp),
          ) {
            Icon(
              Icons.Rounded.PlayArrow,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = if (showWatchShareOnReady && (clip.status == ClipStatus.READY || clip.status == ClipStatus.RENDERED)) "Watch" else "Open",
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.primary,
            )
            if (showWatchShareOnReady && (clip.status == ClipStatus.READY || clip.status == ClipStatus.RENDERED)) {
              Spacer(Modifier.size(12.dp))
              Text(
                text = "Share",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clickable(onClick = onShare),
              )
            }
          }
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
        text = "Select a clip to edit",
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = "Open a saved story or generate a new 4-beat script on device.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(StudioSpacing.xs))
      ExpressivePrimaryButton(
        text = "Generate",
        onClick = onStartSpark,
      )
    }
  }
}
