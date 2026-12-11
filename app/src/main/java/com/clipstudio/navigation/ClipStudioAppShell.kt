package com.clipstudio.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.SupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberSupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.clipstudio.LocalStudioWindowConfiguration
import com.clipstudio.core.designsystem.theme.LocalNavAnimatedVisibilityScope
import com.clipstudio.core.designsystem.theme.LocalSharedTransitionScope
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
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
    if (backStack.lastOrNull() !is StudioNavKey.Spark) {
      backStack.add(sparkKey)
    }
    if (expandedWindow) {
      push(StudioNavKey.SparkPreview)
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

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalSharedTransitionApi::class)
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
      SupportingPaneSceneStrategy.supportingPane()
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

  val activeTopLevel = navController.activeTopLevel
  val navigationLayoutType = if (
    shouldHideNavigationSuite(
      currentKey = navController.current,
      isExpandedDesktopOrTablet = windowConfig.isExpandedDesktopOrTablet,
    )
  ) {
    NavigationSuiteType.None
  } else {
    NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(windowAdaptiveInfo)
  }

  SharedTransitionLayout {
    CompositionLocalProvider(LocalSharedTransitionScope provides this) {
      NavigationSuiteScaffold(
        layoutType = navigationLayoutType,
        navigationSuiteItems = {
          TopLevelDestination.entries.forEach { dest ->
            val selected = activeTopLevel == dest
            item(
              selected = selected,
              onClick = {
                navController.switchTopLevel(
                  target = dest.key,
                  expandedWindow = windowConfig.isExpandedDesktopOrTablet,
                )
              },
              icon = {
                Icon(
                  imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                  contentDescription = dest.label,
                )
              },
              label = { Text(dest.label) },
            )
          }
        },
        modifier = Modifier.fillMaxSize(),
      ) {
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
            // Seekable predictive back scrubbing compatible with SharedTransitionLayout bounds morphing
            (scaleIn(initialScale = 0.95f, animationSpec = motion.pageEnterSpec()) +
              fadeIn(animationSpec = motion.effectsSpec())) togetherWith
              (scaleOut(targetScale = 0.92f, animationSpec = motion.pageExitSpec()) +
                slideOutHorizontally(animationSpec = motion.pageExitSpec()) { it / 6 } +
                fadeOut(animationSpec = motion.effectsSpec()))
          },
          entryProvider = entryProvider {
            entry<StudioNavKey.Library>(
              metadata = ListDetailSceneStrategy.listPane(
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
              )
            }

            entry<StudioNavKey.Spark>(
              metadata = SupportingPaneSceneStrategy.mainPane(),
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
              metadata = ListDetailSceneStrategy.detailPane() +
                SupportingPaneSceneStrategy.mainPane(),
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
              )
            }

            entry<StudioNavKey.AvatarPreview>(
              metadata = subStudioPaneMetadata,
            ) { key ->
              AvatarPreviewScreen(
                clipId = key.clipId,
                onBack = { navController.popBack() },
                onOpenCloneStudio = { navController.push(StudioNavKey.CloneStudio(1)) },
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
              )
            }

            entry<StudioNavKey.Settings>(
              metadata = ListDetailSceneStrategy.listPane(
                detailPlaceholder = {
                  ModelManagerScreen(onBack = null)
                },
              ),
            ) {
              SettingsScreen(
                onOpenModelManager = {
                  navController.openModelManagerFromSettings(windowConfig.isExpandedDesktopOrTablet)
                },
              )
            }

            entry<StudioNavKey.ModelManager>(
              metadata = ListDetailSceneStrategy.detailPane(),
            ) {
              ModelManagerScreen(onBack = { navController.popBack() })
            }
          },
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}
