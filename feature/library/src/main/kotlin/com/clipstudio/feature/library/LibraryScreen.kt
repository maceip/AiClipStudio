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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabs
import com.clipstudio.core.designsystem.components.clipArtworkBrush
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.icons.StudioGlyphs
import com.clipstudio.core.designsystem.icons.StudioIcon
import com.clipstudio.core.designsystem.theme.LocalNavAnimatedVisibilityScope
import com.clipstudio.core.designsystem.theme.LocalSharedTransitionScope
import com.clipstudio.core.designsystem.theme.LocalStudioBottomBarClearance
import com.clipstudio.core.designsystem.theme.StudioRadius
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus

/**
 * Home: the create surface on top, search and past clips below.
 *
 * The create surface is supplied by the caller so the Spark surface and the clip list share one
 * scroll. There is no second primary action anywhere on this screen.
 */
@Composable
fun LibraryScreen(
  onOpenClip: (String) -> Unit,
  onNewSpark: (String) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenCloneStudio: () -> Unit = {},
  onOpenSettings: () -> Unit = {},
  createSection: (@Composable () -> Unit)? = null,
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
    // A rendered clip offers Watch and Share, not a bare Open.
    showPersonaAndWatchActions = true,
    createSection = createSection,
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
  createSection: (@Composable () -> Unit)? = null,
) {
  var sparkPrompt by rememberSaveable(initialSparkPrompt) { mutableStateOf(initialSparkPrompt) }
  val shareContext = androidx.compose.ui.platform.LocalContext.current
  val bottomBarClearance = LocalStudioBottomBarClearance.current
  val colors = studioColors()
  val filterOptions = listOf<ClipStatus?>(
    null,
    ClipStatus.SCRIPTED,
    ClipStatus.VOICED,
    ClipStatus.READY,
    ClipStatus.RENDERED,
  )

  LazyVerticalGrid(
    columns = GridCells.Adaptive(minSize = 260.dp),
    contentPadding = PaddingValues(
      start = StudioSpace.s20,
      end = StudioSpace.s20,
      top = StudioSpace.s12,
      bottom = maxOf(bottomBarClearance + StudioSpace.s12, 112.dp),
    ),
    horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
    modifier = Modifier
      .fillMaxSize()
      .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars),
  ) {
    item(span = { GridItemSpan(maxLineSpan) }) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Clip Studio",
          style = StudioType.title,
          color = colors.ink,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Box(
          modifier = Modifier
            .size(StudioSize.minTarget)
            .clickable(onClick = onOpenSettings)
            .testTag("library_settings_button"),
          contentAlignment = Alignment.Center,
        ) {
          StudioGlyphs["settings"]?.let { glyph ->
            StudioIcon(glyph = glyph, contentDescription = "Settings")
          }
        }
      }
    }

    item(span = { GridItemSpan(maxLineSpan) }) {
      if (createSection != null) {
        createSection()
      } else {
        // Standalone use (previews and tests): the same create card, without a second surface.
        Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s12)) {
          StudioField(
            value = sparkPrompt,
            onValueChange = { sparkPrompt = it },
            placeholder = "What do you want to explain?",
            textStyle = StudioType.question,
            minLines = 2,
            maxLines = 3,
            testTag = "home_spark_input",
          )
          StudioPrimaryAction(
            label = "Generate",
            onClick = { onNewSpark(sparkPrompt.trim()) },
            testTag = "header_new_spark_button",
          )
        }
      }
    }

    item(span = { GridItemSpan(maxLineSpan) }) {
      Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s12)) {
        StudioField(
          value = uiState.searchQuery,
          onValueChange = onSearchChange,
          placeholder = "Search clips or scripts",
          testTag = "library_search_input",
        )
        StudioUnderlineTabs(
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
        Text(
          text = "Loading your clips…",
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("library_loading"),
        )
      }
    } else if (uiState.filteredClips.isEmpty()) {
      item(span = { GridItemSpan(maxLineSpan) }) {
        // No second accent action: the create surface above already owns the one primary.
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = StudioSpace.s24)
            .testTag("library_empty_state"),
          verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
        ) {
          Text(
            text = if (uiState.searchQuery.isBlank() && uiState.selectedStatus == null) {
              "No clips yet"
            } else {
              "No clips match this filter yet"
            },
            style = StudioType.script,
            color = colors.ink,
          )
          Text(
            text = "Write one sentence above and generate your first clip.",
            style = StudioType.helper,
            color = colors.muted,
          )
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
              StudioTextAction(
                label = "Delete",
                onClick = {
                  confirmDelete = false
                  onDeleteClip(clip.id)
                },
                testTag = "library_delete_confirm",
              )
            },
            dismissButton = {
              StudioTextAction(
                label = "Keep",
                onClick = { confirmDelete = false },
                testTag = "library_delete_cancel",
              )
            },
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
  showWatchShareOnReady: Boolean = false,
  onOpen: () -> Unit,
  onShare: () -> Unit = {},
  onDelete: () -> Unit,
) {
  val colors = studioColors()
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

  val playable = clip.status == ClipStatus.READY || clip.status == ClipStatus.RENDERED

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .background(colors.surface, RoundedCornerShape(StudioRadius.preview))
      .clickable(onClick = onOpen)
      .testTag("clip_card_${clip.id}"),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(112.dp)
        .then(sharedThumbModifier)
        .background(clipArtworkBrush(clip.accentSeed))
        .padding(StudioSpace.s16),
      contentAlignment = Alignment.BottomStart,
    ) {
      Text(
        text = clip.beats.firstOrNull()?.headline ?: clip.title,
        style = StudioType.title,
        color = androidx.compose.ui.graphics.Color.White,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }

    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(StudioSpace.s16),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
    ) {
      Text(
        text = clip.title,
        style = StudioType.script,
        color = colors.ink,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = sharedTitleModifier,
      )
      Text(
        text = formatTimecode(clip.trimRange.durationMs) + " · " + clip.beats.size +
          (if (clip.beats.size == 1) " beat" else " beats"),
        style = StudioType.time,
        color = colors.muted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          StudioTextAction(
            label = if (showWatchShareOnReady && playable) "Watch" else "Open",
            onClick = onOpen,
            testTag = "clip_open_${clip.id}",
          )
          if (showWatchShareOnReady && playable) {
            StudioTextAction(
              label = "Share",
              onClick = onShare,
              testTag = "clip_share_${clip.id}",
            )
          }
        }
        Box(
          modifier = Modifier
            .size(StudioSize.minTarget)
            .clickable(onClick = onDelete)
            .testTag("clip_delete_${clip.id}"),
          contentAlignment = Alignment.Center,
        ) {
          StudioGlyphs["delete"]?.let { glyph ->
            StudioIcon(glyph = glyph, contentDescription = "Delete clip")
          }
        }
      }
    }
  }
}

@Composable
fun LibraryDetailPlaceholder(onStartSpark: () -> Unit) {
  val colors = studioColors()
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(colors.canvas)
      .padding(StudioSpace.s24),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
    ) {
      Text(
        text = "Select a clip to edit",
        style = StudioType.title,
        color = colors.ink,
      )
      Text(
        text = "Open a saved story, or write one sentence on the left to generate a new one.",
        style = StudioType.body,
        color = colors.muted,
      )
    }
  }
}
