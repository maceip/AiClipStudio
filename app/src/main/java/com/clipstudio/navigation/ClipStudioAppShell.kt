package com.clipstudio.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.SupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberSupportingPaneSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.clipstudio.LocalStudioWindowConfiguration
import com.clipstudio.core.designsystem.components.StudioLiquidGlassDock
import com.clipstudio.core.designsystem.components.StudioLiquidGlassRail
import com.clipstudio.core.designsystem.components.StudioNavDestinationItem
import com.clipstudio.core.designsystem.theme.LocalNavAnimatedVisibilityScope
import com.clipstudio.core.designsystem.theme.LocalSharedTransitionScope
import com.clipstudio.core.designsystem.theme.LocalStudioBottomBarClearance
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioLiquidGlassTokens
import com.clipstudio.core.designsystem.theme.studioBackdropSource
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.feature.editor.AvatarPreviewScreen
import com.clipstudio.feature.editor.BrollLibraryScreen
import com.clipstudio.feature.editor.CloneStudioScreen
import com.clipstudio.feature.editor.EditorScreen
import com.clipstudio.feature.editor.VoiceRecordScreen
import com.clipstudio.feature.library.LibraryDetailPlaceholder
import com.clipstudio.feature.library.LibraryScreen
import com.clipstudio.feature.render.RenderQueueScreen
import com.clipstudio.feature.settings.ModelManagerScreen
import com.clipstudio.feature.settings.SettingsScreen
import com.clipstudio.feature.spark.SparkLivePreviewPane
import com.clipstudio.feature.spark.SparkScreen
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

enum class TopLevelDestination(
  val key: StudioNavKey,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
) {
  LIBRARY(
    key = StudioNavKey.Library,
    label = "Library",
    selectedIcon = Icons.Filled.VideoLibrary,
    unselectedIcon = Icons.Outlined.VideoLibrary,
  ),
  CLONES(
    key = StudioNavKey.CloneStudio(),
    label = "Clones",
    selectedIcon = Icons.Filled.FaceRetouchingNatural,
    unselectedIcon = Icons.Outlined.FaceRetouchingNatural,
  ),
  SPARK(
    key = StudioNavKey.Spark(),
    label = "Spark",
    selectedIcon = Icons.Filled.AutoAwesome,
    unselectedIcon = Icons.Outlined.AutoAwesome,
  ),
  RENDER(
    key = StudioNavKey.RenderQueue,
    label = "Render",
    selectedIcon = Icons.Filled.MovieCreation,
    unselectedIcon = Icons.Outlined.MovieCreation,
  ),
  SETTINGS(
    key = StudioNavKey.Settings,
    label = "Settings",
    selectedIcon = Icons.Filled.Settings,
    unselectedIcon = Icons.Outlined.Settings,
  ),
}

internal fun computeStudioPaneDirective(
  base: PaneScaffoldDirective,
  isExpandedDesktopOrTablet: Boolean,
  isMediumOrWider: Boolean,
): PaneScaffoldDirective {
  val maxHorizontal = when {
    isExpandedDesktopOrTablet -> maxOf(base.maxHorizontalPartitions, 2)
    isMediumOrWider -> base.maxHorizontalPartitions
    else -> 1
  }
  return base.copy(
    maxHorizontalPartitions = maxHorizontal,
    maxVerticalPartitions = 1,
    horizontalPartitionSpacerSize = 1.dp,
    verticalPartitionSpacerSize = 0.dp,
  )
}

internal fun isSubScreenKey(key: NavKey?): Boolean = when (key) {
  is StudioNavKey.Editor,
  is StudioNavKey.VoiceRecord,
  is StudioNavKey.AvatarPreview,
  is StudioNavKey.BrollLibrary,
  is StudioNavKey.ModelManager,
  is StudioNavKey.SparkPreview,
  -> true
  else -> false
}

internal fun shouldHideNavigationSuite(
  currentKey: NavKey?,
  isExpandedDesktopOrTablet: Boolean,
): Boolean = !isExpandedDesktopOrTablet && isSubScreenKey(currentKey)

/**
 * Pure developer-owned Navigation 3 back stack state machine.
 * Operates on any [MutableList] of [NavKey] (such as Compose's `NavBackStack` or a `SnapshotStateList`)
 * so navigation invariants can be exhaustively verified in unit tests.
 */
class ClipStudioBackStackController(
  private val backStack: MutableList<NavKey>,
) {
  val current: NavKey? get() = backStack.lastOrNull()
  val size: Int get() = backStack.size

  val activeTopLevel: TopLevelDestination
    get() = when (backStack.lastOrNull()) {
      is StudioNavKey.CloneStudio -> TopLevelDestination.CLONES
      is StudioNavKey.Spark, is StudioNavKey.SparkPreview -> TopLevelDestination.SPARK
      is StudioNavKey.RenderQueue -> TopLevelDestination.RENDER
      is StudioNavKey.Settings, is StudioNavKey.ModelManager -> TopLevelDestination.SETTINGS
      else -> TopLevelDestination.LIBRARY
    }

  fun push(destination: StudioNavKey) {
    if (backStack.lastOrNull() != destination) {
      backStack.add(destination)
    }
  }

  fun replaceTop(destination: StudioNavKey) {
    if (backStack.size > 1) {
      backStack.removeAt(backStack.lastIndex)
    }
    push(destination)
  }

  /**
   * Opens Spark; on expanded (`>=840dp`) tablet/foldable/desktop screens, immediately pairs
   * [StudioNavKey.SparkPreview] on the back stack so [SupportingPaneSceneStrategy] renders
   * the beats editor and live broadcast preview side by side.
   */
  fun openSpark(initialIdea: String = "", expandedWindow: Boolean = false) {
    val sparkKey = StudioNavKey.Spark(initialIdea)
    if (backStack.lastOrNull() is StudioNavKey.SparkPreview) {
      backStack.removeAt(backStack.lastIndex)
    }
    val top = backStack.lastOrNull()
    if (top !is StudioNavKey.Spark) {
      backStack.add(sparkKey)
    } else if (initialIdea.isNotBlank() && top.initialIdea != initialIdea) {
      backStack[backStack.lastIndex] = sparkKey
    }
    if (expandedWindow) {
      push(StudioNavKey.SparkPreview)
    }
  }

  /**
   * Returns to an existing [StudioNavKey.Editor] for [clipId] already on the back stack (popping
   * intermediate sub-studio steps like VoiceRecord / AvatarPreview) or replaces the top entry with
   * a fresh Editor destination so duplicate Editor instances never stack.
   */
  fun returnToOrOpenEditor(clipId: String) {
    val target = StudioNavKey.Editor(clipId)
    val existingIndex = backStack.indexOfLast { it == target }
    if (existingIndex >= 0) {
      while (backStack.lastIndex > existingIndex) {
        backStack.removeAt(backStack.lastIndex)
      }
    } else {
      replaceTop(target)
    }
  }

  /**
   * Ensures [StudioNavKey.SparkPreview] is paired whenever a window expands to `>=840dp`
   * while [StudioNavKey.Spark] is active.
   */
  fun ensureSparkSupportingPane(expandedWindow: Boolean) {
    if (expandedWindow && backStack.lastOrNull() is StudioNavKey.Spark) {
      backStack.add(StudioNavKey.SparkPreview)
    }
  }

  /**
   * Transitions from Spark (with or without its supporting preview pane) directly into Voice
   * while keeping [StudioNavKey.Spark] on the back stack so predictive back returns cleanly
   * to the 4-beat Spark rundown with state preserved.
   */
  fun continueSparkToVoice(clipId: String) {
    if (backStack.lastOrNull() is StudioNavKey.SparkPreview) {
      backStack.removeAt(backStack.lastIndex)
    }
    push(StudioNavKey.VoiceRecord(clipId))
  }

  fun switchTopLevel(target: StudioNavKey, expandedWindow: Boolean = false) {
    val expectedStack = buildList<NavKey> {
      add(StudioNavKey.Library)
      if (target != StudioNavKey.Library) {
        add(target)
        if (expandedWindow && target is StudioNavKey.Spark) {
          add(StudioNavKey.SparkPreview)
        }
      }
    }
    val alreadyAtRoot = if (target is StudioNavKey.Spark) {
      if (expandedWindow) {
        backStack.size == 3 &&
          backStack[0] == StudioNavKey.Library &&
          backStack[1] is StudioNavKey.Spark &&
          backStack[2] == StudioNavKey.SparkPreview
      } else {
        backStack.size == 2 &&
          backStack[0] == StudioNavKey.Library &&
          backStack[1] is StudioNavKey.Spark
      }
    } else {
      backStack == expectedStack
    }
    if (alreadyAtRoot) return

    backStack.clear()
    backStack.addAll(expectedStack)
  }

  fun openModelManagerFromSettings(expandedWindow: Boolean) {
    if (!expandedWindow) {
      push(StudioNavKey.ModelManager)
    }
  }

  fun collapseDuplicateTabletModelManager(expandedWindow: Boolean) {
    if (
      expandedWindow &&
      backStack.size >= 2 &&
      backStack.lastOrNull() is StudioNavKey.ModelManager &&
      backStack[backStack.lastIndex - 1] is StudioNavKey.Settings
    ) {
      backStack.removeAt(backStack.lastIndex)
    }
  }

  fun popBack(): Boolean {
    if (backStack.size > 1) {
      backStack.removeAt(backStack.lastIndex)
      return true
    }
    return false
  }
}

/**
 * Distinct scene keys for the two adaptive strategies so NavDisplay never reuses a remembered
 * scaffold state across list-detail (Library/Settings) and supporting-pane (Spark/Editor) scenes.
 */
private const val LIST_DETAIL_SCENE_KEY = "clipstudio-list-detail"
private const val SUPPORTING_PANE_SCENE_KEY = "clipstudio-supporting-pane"

@OptIn(
  ExperimentalMaterial3AdaptiveApi::class,
  ExperimentalSharedTransitionApi::class,
  ExperimentalComposeUiApi::class,
)
@Composable
fun ClipStudioAppShell() {
  // Developer-owned Navigation 3 saveable back stack of @Serializable NavKey entries
  val backStack = rememberNavBackStack(StudioNavKey.Library)
  val navController = remember(backStack) { ClipStudioBackStackController(backStack) }
  val motion = LocalStudioMotion.current
  val windowConfig = LocalStudioWindowConfiguration.current

  val windowAdaptiveInfo = currentWindowAdaptiveInfo()
  val paneDirective = remember(windowAdaptiveInfo, windowConfig) {
    computeStudioPaneDirective(
      base = calculatePaneScaffoldDirective(windowAdaptiveInfo),
      isExpandedDesktopOrTablet = windowConfig.isExpandedDesktopOrTablet,
      isMediumOrWider = windowConfig.isMediumOrWider,
    )
  }
  val subStudioPaneMetadata = remember(windowConfig.isExpandedDesktopOrTablet) {
    if (windowConfig.isExpandedDesktopOrTablet) {
      SupportingPaneSceneStrategy.supportingPane(sceneKey = SUPPORTING_PANE_SCENE_KEY)
    } else {
      emptyMap()
    }
  }

  // When resizing/unfolding to >=840dp on Spark, pair the live preview supporting pane automatically;
  // when unfolding on Settings -> ModelManager, collapse the duplicate detail push.
  LaunchedEffect(windowConfig.isExpandedDesktopOrTablet, backStack.lastOrNull()) {
    navController.ensureSparkSupportingPane(windowConfig.isExpandedDesktopOrTablet)
    navController.collapseDuplicateTabletModelManager(windowConfig.isExpandedDesktopOrTablet)
  }

  val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(
    backNavigationBehavior = BackNavigationBehavior.PopUntilCurrentDestinationChange,
    directive = paneDirective,
  )
  val supportingPaneStrategy = rememberSupportingPaneSceneStrategy<NavKey>(
    backNavigationBehavior = BackNavigationBehavior.PopUntilCurrentDestinationChange,
    directive = paneDirective,
  )

  val currentKey = navController.current
  val showCompactGlassDock = !windowConfig.isExpandedDesktopOrTablet && (
    currentKey == null ||
      currentKey is StudioNavKey.Library ||
      currentKey is StudioNavKey.CloneStudio ||
      currentKey is StudioNavKey.RenderQueue
    )
  val showExpandedGlassRail = windowConfig.isExpandedDesktopOrTablet

  val compactDestinations = remember {
    listOf(
      StudioNavDestinationItem(
        id = "SPARK",
        label = "Spark",
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_tab_spark",
      ),
      StudioNavDestinationItem(
        id = "CLONES",
        label = "Clones",
        selectedIcon = Icons.Filled.FaceRetouchingNatural,
        unselectedIcon = Icons.Outlined.FaceRetouchingNatural,
        testTag = "nav_tab_clones",
      ),
      StudioNavDestinationItem(
        id = "RENDER",
        label = "Render",
        selectedIcon = Icons.Filled.MovieCreation,
        unselectedIcon = Icons.Outlined.MovieCreation,
        testTag = "nav_tab_render",
      ),
    )
  }

  val selectedCompactId = when (currentKey) {
    is StudioNavKey.CloneStudio -> "CLONES"
    is StudioNavKey.RenderQueue -> "RENDER"
    else -> "SPARK"
  }

  val expandedDestinations = remember {
    TopLevelDestination.entries.map { dest ->
      StudioNavDestinationItem(
        id = dest.name,
        label = dest.label,
        selectedIcon = dest.selectedIcon,
        unselectedIcon = dest.unselectedIcon,
        testTag = "nav_rail_${dest.name.lowercase()}",
      )
    }
  }

  val contentBackdrop = rememberLayerBackdrop()
  val navBarBottomDp = with(LocalDensity.current) {
    WindowInsets.navigationBars.getBottom(this).toDp()
  }
  val bottomBarClearance = if (showCompactGlassDock) {
    StudioLiquidGlassTokens.DockBaseClearance + navBarBottomDp
  } else {
    0.dp
  }

  SharedTransitionLayout {
    CompositionLocalProvider(
      LocalSharedTransitionScope provides this,
      LocalStudioBottomBarClearance provides bottomBarClearance,
    ) {
      val navHostContent: @Composable (Modifier) -> Unit = { hostModifier ->
        Box(modifier = hostModifier.studioBackdropSource(contentBackdrop)) {
          NavDisplay(
            backStack = backStack,
            onBack = { navController.popBack() },
            sharedTransitionScope = this@SharedTransitionLayout,
            entryDecorators = listOf(
              rememberSaveableStateHolderNavEntryDecorator(),
              rememberViewModelStoreNavEntryDecorator(),
            ),
            sceneStrategies = listOf(
              supportingPaneStrategy,
              listDetailStrategy,
            ),
            transitionSpec = {
              (fadeIn(animationSpec = motion.effectsSpec()) +
                scaleIn(initialScale = 0.98f, animationSpec = motion.pageEnterSpec())) togetherWith
                (fadeOut(animationSpec = motion.effectsSpec()) +
                  scaleOut(targetScale = 0.98f, animationSpec = motion.pageExitSpec()))
            },
            popTransitionSpec = {
              (fadeIn(animationSpec = motion.effectsSpec()) +
                scaleIn(initialScale = 0.98f, animationSpec = motion.pageEnterSpec())) togetherWith
                (fadeOut(animationSpec = motion.effectsSpec()) +
                  scaleOut(targetScale = 0.96f, animationSpec = motion.pageExitSpec()))
            },
            predictivePopTransitionSpec = {
              (scaleIn(initialScale = 0.95f, animationSpec = motion.pageEnterSpec()) +
                fadeIn(animationSpec = motion.effectsSpec())) togetherWith
                (scaleOut(targetScale = 0.92f, animationSpec = motion.pageExitSpec()) +
                  slideOutHorizontally(animationSpec = motion.pageExitSpec()) { it / 6 } +
                  fadeOut(animationSpec = motion.effectsSpec()))
            },
            entryProvider = entryProvider {
              entry<StudioNavKey.Library>(
                metadata = ListDetailSceneStrategy.listPane(
                  sceneKey = LIST_DETAIL_SCENE_KEY,
                  detailPlaceholder = {
                    LibraryDetailPlaceholder(
                      onStartSpark = {
                        navController.openSpark(expandedWindow = windowConfig.isExpandedDesktopOrTablet)
                      },
                    )
                  },
                ),
              ) {
                CompositionLocalProvider(
                  LocalNavAnimatedVisibilityScope provides LocalNavAnimatedContentScope.current,
                ) {
                  LibraryScreen(
                    onOpenClip = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                    onNewSpark = { idea ->
                      navController.openSpark(
                        initialIdea = idea,
                        expandedWindow = windowConfig.isExpandedDesktopOrTablet,
                      )
                    },
                    onOpenModelManager = { navController.push(StudioNavKey.ModelManager) },
                    onOpenCloneStudio = { navController.push(StudioNavKey.CloneStudio(0)) },
                    onOpenSettings = { navController.push(StudioNavKey.Settings) },
                  )
                }
              }

              entry<StudioNavKey.CloneStudio> { key ->
                CloneStudioScreen(
                  initialTab = key.initialTab,
                  onOpenModelManager = { navController.push(StudioNavKey.ModelManager) },
                  onOpenSpark = {
                    val hasStudioCycle = backStack.any {
                      it is StudioNavKey.Editor ||
                        it is StudioNavKey.VoiceRecord ||
                        it is StudioNavKey.AvatarPreview ||
                        it is StudioNavKey.Spark
                    }
                    if (hasStudioCycle) {
                      navController.switchTopLevel(
                        target = StudioNavKey.Spark(),
                        expandedWindow = windowConfig.isExpandedDesktopOrTablet,
                      )
                    } else {
                      navController.openSpark(expandedWindow = windowConfig.isExpandedDesktopOrTablet)
                    }
                  },
                  onOpenSettings = { navController.push(StudioNavKey.Settings) },
                )
              }

              entry<StudioNavKey.Spark>(
                metadata = SupportingPaneSceneStrategy.mainPane(sceneKey = SUPPORTING_PANE_SCENE_KEY),
              ) { key ->
                CompositionLocalProvider(
                  LocalNavAnimatedVisibilityScope provides LocalNavAnimatedContentScope.current,
                ) {
                  SparkScreen(
                    initialIdea = key.initialIdea,
                    onOpenEditor = { clipId ->
                      if (backStack.lastOrNull() is StudioNavKey.SparkPreview) {
                        navController.popBack()
                      }
                      navController.replaceTop(StudioNavKey.Editor(clipId))
                    },
                    onOpenVoice = { clipId ->
                      navController.continueSparkToVoice(clipId)
                    },
                    onOpenModelManager = { navController.push(StudioNavKey.ModelManager) },
                    onOpenPreview = if (windowConfig.isExpandedDesktopOrTablet) {
                      null
                    } else {
                      { navController.push(StudioNavKey.SparkPreview) }
                    },
                    onBack = if (windowConfig.isExpandedDesktopOrTablet) {
                      null
                    } else {
                      { navController.popBack() }
                    },
                  )
                }
              }

              entry<StudioNavKey.SparkPreview>(
                metadata = subStudioPaneMetadata,
              ) {
                SparkLivePreviewPane(
                  onBack = if (windowConfig.isExpandedDesktopOrTablet) null else {
                    { navController.popBack() }
                  },
                  onContinueToVoice = { clipId ->
                    navController.continueSparkToVoice(clipId)
                  },
                )
              }

              entry<StudioNavKey.Editor>(
                metadata = ListDetailSceneStrategy.detailPane(sceneKey = LIST_DETAIL_SCENE_KEY) +
                  SupportingPaneSceneStrategy.mainPane(sceneKey = SUPPORTING_PANE_SCENE_KEY),
              ) { key ->
                CompositionLocalProvider(
                  LocalNavAnimatedVisibilityScope provides LocalNavAnimatedContentScope.current,
                ) {
                  EditorScreen(
                    clipId = key.clipId,
                    onNavigateBack = { navController.popBack() },
                    onOpenVoice = { id -> navController.push(StudioNavKey.VoiceRecord(id)) },
                    onOpenAvatar = { id -> navController.push(StudioNavKey.AvatarPreview(id)) },
                    onOpenBroll = { id -> navController.push(StudioNavKey.BrollLibrary(id)) },
                    onOpenRenderQueue = {
                      navController.switchTopLevel(
                        target = StudioNavKey.RenderQueue,
                        expandedWindow = windowConfig.isExpandedDesktopOrTablet,
                      )
                    },
                    onOpenCloneStudio = { tab -> navController.push(StudioNavKey.CloneStudio(tab)) },
                  )
                }
              }

              entry<StudioNavKey.VoiceRecord>(
                metadata = subStudioPaneMetadata,
              ) { key ->
                VoiceRecordScreen(
                  clipId = key.clipId,
                  onBack = { navController.popBack() },
                  onOpenCloneStudio = { navController.push(StudioNavKey.CloneStudio(0)) },
                  onOpenAvatar = { id -> navController.push(StudioNavKey.AvatarPreview(id)) },
                  onNext = { id -> navController.returnToOrOpenEditor(id) },
                )
              }

              entry<StudioNavKey.AvatarPreview>(
                metadata = subStudioPaneMetadata,
              ) { key ->
                AvatarPreviewScreen(
                  clipId = key.clipId,
                  onBack = { navController.popBack() },
                  onOpenCloneStudio = { navController.push(StudioNavKey.CloneStudio(1)) },
                  onOpenEditor = { id -> navController.returnToOrOpenEditor(id) },
                )
              }

              entry<StudioNavKey.BrollLibrary>(
                metadata = subStudioPaneMetadata,
              ) { key ->
                BrollLibraryScreen(
                  clipId = key.clipId,
                  onBack = { navController.popBack() },
                )
              }

              entry<StudioNavKey.RenderQueue> {
                RenderQueueScreen(
                  onOpenClip = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                  onOpenSettings = { navController.push(StudioNavKey.Settings) },
                )
              }

              entry<StudioNavKey.Settings>(
                metadata = ListDetailSceneStrategy.listPane(
                  sceneKey = LIST_DETAIL_SCENE_KEY,
                  detailPlaceholder = {
                    ModelManagerScreen(onBack = null)
                  },
                ),
              ) {
                SettingsScreen(
                  onOpenModelManager = {
                    navController.openModelManagerFromSettings(windowConfig.isExpandedDesktopOrTablet)
                  },
                  onBack = if (windowConfig.isExpandedDesktopOrTablet && backStack.size <= 1) null else {
                    { navController.popBack() }
                  },
                )
              }

              entry<StudioNavKey.ModelManager>(
                metadata = ListDetailSceneStrategy.detailPane(sceneKey = LIST_DETAIL_SCENE_KEY),
              ) {
                ModelManagerScreen(onBack = { navController.popBack() })
              }
            },
            modifier = Modifier.fillMaxSize(),
          )
        }
      }

      if (showExpandedGlassRail) {
        Row(
          modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .semantics { testTagsAsResourceId = true },
        ) {
          StudioLiquidGlassRail(
            destinations = compactDestinations,
            selectedId = selectedCompactId,
            onSelect = { selectedId ->
              when (selectedId) {
                "SPARK" -> navController.switchTopLevel(
                  target = StudioNavKey.Library,
                  expandedWindow = true,
                )
                "CLONES" -> navController.switchTopLevel(
                  target = StudioNavKey.CloneStudio(),
                  expandedWindow = true,
                )
                "RENDER" -> navController.switchTopLevel(
                  target = StudioNavKey.RenderQueue,
                  expandedWindow = true,
                )
              }
            },
            backdrop = contentBackdrop,
          )
          navHostContent(
            Modifier
              .weight(1f)
              .fillMaxHeight(),
          )
        }
      } else {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true },
        ) {
          navHostContent(Modifier.fillMaxSize())
          if (showCompactGlassDock) {
            StudioLiquidGlassDock(
              destinations = compactDestinations,
              selectedId = selectedCompactId,
              onSelect = { selectedId ->
                when (selectedId) {
                  "SPARK" -> navController.switchTopLevel(
                    target = StudioNavKey.Library,
                    expandedWindow = false,
                  )
                  "CLONES" -> navController.switchTopLevel(
                    target = StudioNavKey.CloneStudio(),
                    expandedWindow = false,
                  )
                  "RENDER" -> navController.switchTopLevel(
                    target = StudioNavKey.RenderQueue,
                    expandedWindow = false,
                  )
                }
              },
              backdrop = contentBackdrop,
              modifier = Modifier.align(Alignment.BottomCenter),
            )
          }
        }
      }
    }
  }
}
