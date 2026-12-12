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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipstudio.core.designsystem.components.StudioDestructiveAction
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioSheet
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
    createSection = createSection,
  )
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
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
  @Suppress("UNUSED_PARAMETER")
  showPersonaAndWatchActions: Boolean = false,
  createSection: (@Composable () -> Unit)? = null,
) {
  var sparkPrompt by rememberSaveable(initialSparkPrompt) { mutableStateOf(initialSparkPrompt) }
  // Entry 075 is a second decision: the project is only asked about once the person asks for
  // it, and the confirmation closes on either answer.
  var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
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
          // Entry 074 offers the way forward when nothing was found.
          StudioTextAction(
            label = "New clip",
            onClick = { onNewSpark("") },
            testTag = "library_new_clip_button",
          )
        }
      }
    } else {
      items(uiState.filteredClips, key = { it.id }) { clip ->
        ClipGridCard(
          clip = clip,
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
          onDelete = { pendingDeleteId = clip.id },
        )
      }
    }
  }

  val pendingClip = pendingDeleteId?.let { id -> uiState.clips.firstOrNull { it.id == id } }
  if (pendingClip != null) {
    StudioSheet(onDismiss = { pendingDeleteId = null }) {
      ProjectDeleteScopeContent(
        scope = projectDeleteScope(
          clip = pendingClip,
          hasActiveWork = uiState.activeRenderClipIds.contains(pendingClip.id),
        ),
        onKeep = { pendingDeleteId = null },
        onConfirm = {
          // The second decision. Only here is the removal carried out.
          pendingDeleteId = null
          onDeleteClip(pendingClip.id)
        },
      )
    }
  }
}

/**
 * The confirmation of entry 075.
 *
 * It names the project, says what is removed and what survives, and offers the two decisions:
 * keep the project, or confirm the deletion. Keeping is the safe default, and the sheet also
 * closes when it is dismissed.
 */
@Composable
fun ProjectDeleteScopeContent(
  scope: ProjectDeleteScope,
  onKeep: () -> Unit,
  onConfirm: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("project_delete_scope"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    Text(
      text = scope.heading,
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("project_delete_heading"),
    )
    Text(
      text = scope.projectTitle,
      style = StudioType.script,
      color = colors.ink,
      modifier = Modifier.testTag("project_delete_project"),
    )
    Text(
      text = scope.removedSummary,
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("project_delete_removed"),
    )
    Text(
      text = scope.survivingSummary,
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("project_delete_surviving"),
    )
    Text(
      text = scope.activeWorkSummary,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("project_delete_active_work"),
    )
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Keep project",
        onClick = onKeep,
        testTag = "project_delete_keep",
      )
      StudioDestructiveAction(
        label = "Confirm deletion",
        onClick = onConfirm,
        testTag = "project_delete_confirm",
      )
    }
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ClipGridCard(
  clip: ClipProject,
  onOpen: () -> Unit,
  onShare: () -> Unit = {},
  onDelete: () -> Unit,
) {
  val colors = studioColors()
  val sharedTransitionScope = LocalSharedTransitionScope.current
  val animatedVisibilityScope = LocalNavAnimatedVisibilityScope.current
  // Entry 074: the row offers what the project can do next, not one generic action.
  val plan = projectReturnPlan(clip)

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
        color = Color.White,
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
        text = clipMetaLine(clip),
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
            label = plan.label,
            onClick = onOpen,
            testTag = "clip_open_${clip.id}",
          )
          if (plan.offersShare) {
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
            StudioIcon(glyph = glyph, contentDescription = "Delete project")
          }
        }
      }
    }
  }
}

/** The one line under the title: how long the project is, and how many takes it holds. */
private fun clipMetaLine(clip: ClipProject): String = if (clip.beats.isEmpty()) {
  "Not written yet"
} else {
  formatTimecode(clip.trimRange.durationMs) + " · " + clip.beats.size +
    (if (clip.beats.size == 1) " beat" else " beats")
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
