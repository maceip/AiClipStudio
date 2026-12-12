package com.clipstudio.navigation

import android.app.Activity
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.clipstudio.LocalStudioWindowConfiguration
import com.clipstudio.core.designsystem.components.StudioLiquidGlassDock
import com.clipstudio.core.designsystem.components.StudioLiquidGlassRail
import com.clipstudio.core.designsystem.components.StudioNavDestinationItem
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.icons.StudioGlyphs
import com.clipstudio.core.designsystem.icons.studioGlyphVector
import com.clipstudio.core.designsystem.theme.LocalNavAnimatedVisibilityScope
import com.clipstudio.core.designsystem.theme.LocalSharedTransitionScope
import com.clipstudio.core.designsystem.theme.LocalStudioBottomBarClearance
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioLiquidGlassTokens
import com.clipstudio.core.designsystem.theme.studioBackdropSource
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.data.repository.DataStoreExportJobStore
import com.clipstudio.core.data.repository.DataStoreSessionCheckpointStore
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.ReturnRequest
import com.clipstudio.core.model.SessionCheckpoint
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.feature.editor.ExportReturnHost
import com.clipstudio.feature.editor.FirstRenderHost
import com.clipstudio.feature.editor.SecondRenderHost
import com.clipstudio.feature.editor.SpeechEditingHost
import com.clipstudio.feature.editor.AvatarPreviewScreen
import com.clipstudio.feature.editor.BrollLibraryScreen
import com.clipstudio.feature.editor.CloneStudioScreen
import com.clipstudio.feature.editor.ClipEditorHost
import com.clipstudio.feature.editor.VoiceRecordScreen
import com.clipstudio.feature.library.LibraryDetailPlaceholder
import com.clipstudio.feature.library.LibraryScreen
import com.clipstudio.feature.render.RenderQueueNotification
import com.clipstudio.feature.render.RenderQueueScreen
import com.clipstudio.feature.settings.ModelManagerScreen
import com.clipstudio.feature.settings.SettingsScreen
import com.clipstudio.feature.spark.SparkLivePreviewPane
import com.clipstudio.feature.spark.SparkRepairRoute
import com.clipstudio.feature.spark.SparkScreen
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What the current screen owns for the System Back order.
 *
 * Screens publish the state they own here; the shell asks [nextBackStep] and performs the first
 * applicable step. Nothing else in the app decides what Back does.
 */
class StudioBackState {
  var keyboardOpen by mutableStateOf(false)
  var temporarySelection by mutableStateOf(false)
  var sheetOpen by mutableStateOf(false)
}

val LocalStudioBackState = compositionLocalOf { StudioBackState() }

/**
 * What a screen needs in order to honour the navigation promise.
 *
 * A detour is opened through [openDetour] with a [ReturnRequest], never by pushing a key directly.
 * The shell persists the request first, so a screen may only claim that the person can leave once
 * the request is durable.
 */
class StudioNavigationCoordinator(
  val openDetour: (ReturnRequest, NavKey) -> Unit,
  val resolveDetour: (String) -> Unit,
  val completeAfterLeaving: (String, OperationRecord?) -> Unit,
  val backState: StudioBackState,
)

val LocalStudioNavigation = compositionLocalOf<StudioNavigationCoordinator?> { null }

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
  is StudioNavKey.FirstRender,
  is StudioNavKey.SpeechEditing,
  is StudioNavKey.SecondRender,
  is StudioNavKey.ExportFlow,
  is StudioNavKey.VoiceRecord,
  is StudioNavKey.AvatarPreview,
  is StudioNavKey.BrollLibrary,
  is StudioNavKey.ModelManager,
  is StudioNavKey.SparkPreview,
  is StudioNavKey.Settings,
  is StudioNavKey.Restore,
  is StudioNavKey.RenderJob,
  is StudioNavKey.DetourDemo,
  -> true
  else -> false
}

internal fun shouldHideNavigationSuite(
  currentKey: NavKey?,
  isExpandedDesktopOrTablet: Boolean,
): Boolean = !isExpandedDesktopOrTablet && isSubScreenKey(currentKey)

/** The stable route reference of a key. Only stable references ever reach navigation arguments. */
internal fun routeOf(key: NavKey): String = key::class.simpleName ?: "unknown"

/** Builds the request a detour issues before it leaves its origin. */
internal fun detourRequest(
  origin: String,
  returnLabel: String,
  id: String = "$origin-${System.currentTimeMillis()}",
  projectId: String? = null,
) = ReturnRequest(
  id = id,
  originRoute = origin,
  returnLabel = returnLabel,
  projectId = projectId,
)

private const val LIST_DETAIL_SCENE_KEY = "clipstudio-list-detail"
private const val SUPPORTING_PANE_SCENE_KEY = "clipstudio-supporting-pane"

@OptIn(
  ExperimentalMaterial3AdaptiveApi::class,
  ExperimentalSharedTransitionApi::class,
  ExperimentalComposeUiApi::class,
)
@Composable
fun ClipStudioAppShell(
  /**
   * Entry 080: the project an external request asked to open.
   *
   * Only the stable project reference travels. The project itself was already saved by the app
   * function, and opening it never starts recording, export or sharing.
   */
  requestedClipId: String? = null,
) {
  val backStack = rememberNavBackStack(StudioNavKey.Home)
  val navController = remember(backStack) { ClipStudioBackStackController(backStack) }
  val motion = LocalStudioMotion.current
  val windowConfig = LocalStudioWindowConfiguration.current
  val colors = studioColors()
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val backState = remember { StudioBackState() }

  // The durable ledger of open detours. Every request is persisted before the navigation happens.
  val ledger = remember(context) { DataStoreReturnRequestLedger(context.applicationContext) }
  // The checkpoint of the working session, and the durable export jobs the queue reads.
  val checkpointStore = remember(context) {
    DataStoreSessionCheckpointStore(context.applicationContext)
  }
  val exportJobStore = remember(context) { DataStoreExportJobStore(context.applicationContext) }
  val forkViewModel: ProjectForkViewModel = hiltViewModel()
  var shellMessage by remember { mutableStateOf<String?>(null) }
  // Entry 076: "Use in a new clip" asks Spark for the next clip. It is a one-shot signal.
  var openNextClip by remember { mutableStateOf(false) }
  // Entry 080: the exact project an external request saved. It is a one-shot signal too.
  var appFunctionClipId by remember { mutableStateOf(requestedClipId) }
  val openRequests by ledger.requests.collectAsState(initial = emptyList())
  LaunchedEffect(ledger) { ledger.rehydrate() }

  val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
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

  val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(
    backNavigationBehavior = BackNavigationBehavior.PopUntilCurrentDestinationChange,
    directive = paneDirective,
  )
  val supportingPaneStrategy = rememberSupportingPaneSceneStrategy<NavKey>(
    backNavigationBehavior = BackNavigationBehavior.PopUntilCurrentDestinationChange,
    directive = paneDirective,
  )

  val currentKey = navController.current
  val showCompactGlassDock = !shouldHideNavigationSuite(
    currentKey = currentKey,
    isExpandedDesktopOrTablet = windowConfig.isExpandedDesktopOrTablet,
  )
  val showExpandedGlassRail = windowConfig.isExpandedDesktopOrTablet

  // The dock carries the three root tabs and nothing else. The glyphs come from the design system.
  val dockDestinations = remember(colors) {
    StudioRootTab.entries.map { tab ->
      val glyph = StudioGlyphs[tab.id.lowercase()]
      val vector: ImageVector? = glyph?.let {
        studioGlyphVector(it, colors.ink, colors.accent)
      }
      StudioNavDestinationItem(
        id = tab.id,
        label = tab.label,
        selectedIcon = vector ?: Icons.Filled.AutoAwesome,
        unselectedIcon = vector ?: Icons.Outlined.AutoAwesome,
        testTag = "nav_tab_${tab.id.lowercase()}",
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

  // A cold start with a saved checkpoint offers the restore surface instead of inventing a
  // project. Nothing is forced: a person who deliberately opened another project is never
  // redirected, because the restore only opens from the root of a fresh stack.
  LaunchedEffect(checkpointStore, backStack.size) {
    if (backStack.size == 1 && backStack.lastOrNull() is StudioNavKey.Home) {
      val checkpoint = checkpointStore.read()
      if (checkpoint != null) {
        navController.push(StudioNavKey.Restore(checkpoint.projectId))
      }
    }
  }

  /** Opens a detour. The request is durable before the person leaves. */
  fun openDetour(request: ReturnRequest, destination: NavKey) {
    scope.launch {
      val durable = ledger.open(request)
      navController.openRequest(durable, destination)
      ledger.recordOpenedRoute(durable.id, routeOf(destination))
    }
  }

  /** A named return finishes the whole request chain and pops only what that chain opened. */
  fun resolveDetour(requestId: String) {
    scope.launch {
      navController.resolveRequest(requestId)
      ledger.resolve(requestId)
    }
  }

  /** A task that completes after the person left updates its origin and never navigates. */
  fun completeAfterLeaving(requestId: String, outcome: OperationRecord?) {
    scope.launch { ledger.completeAfterLeaving(requestId, outcome) }
  }

  /**
   * Opens the project of a durable export job.
   *
   * The job ID is the identity, so the record is read before anything is opened. A job that is no
   * longer in the store never opens another project: it says so in plain text and stays put.
   */
  fun openJobProject(jobId: String, destination: (String) -> NavKey) {
    scope.launch {
      val record = exportJobStore.jobs.first().firstOrNull { it.id == jobId }
      if (record == null) {
        shellMessage = "That job is no longer available."
      } else {
        shellMessage = null
        navController.push(destination(record.projectId))
      }
    }
  }

  // The visible named return of the detour that owns the current entry, if any.
  val activeRequest = openRequests.firstOrNull { request ->
    request.isOpen && request.openedRoutes.lastOrNull() == currentKey?.let(::routeOf)
  }

  val coordinator = remember(ledger, navController, backState) {
    StudioNavigationCoordinator(
      openDetour = { request, destination -> openDetour(request, destination) },
      resolveDetour = { requestId -> resolveDetour(requestId) },
      completeAfterLeaving = { requestId, outcome -> completeAfterLeaving(requestId, outcome) },
      backState = backState,
    )
  }

  SharedTransitionLayout {
    CompositionLocalProvider(
      LocalSharedTransitionScope provides this,
      LocalStudioBottomBarClearance provides bottomBarClearance,
      LocalStudioBackState provides backState,
      LocalStudioNavigation provides coordinator,
    ) {
      val navHostContent: @Composable (Modifier) -> Unit = { hostModifier ->
        Box(modifier = hostModifier.studioBackdropSource(contentBackdrop)) {
          NavDisplay(
            backStack = backStack,
            onBack = {
              // System Back order: keyboard, temporary selection, sheet, one caller, root.
              when (
                nextBackStep(
                  BackContext(
                    keyboardOpen = backState.keyboardOpen,
                    temporarySelection = backState.temporarySelection,
                    sheetOpen = backState.sheetOpen,
                    canPopCaller = navController.canPopCaller,
                  ),
                )
              ) {
                BackStep.DISMISS_KEYBOARD -> backState.keyboardOpen = false
                BackStep.DISMISS_TEMPORARY_SELECTION -> backState.temporarySelection = false
                BackStep.DISMISS_SHEET -> backState.sheetOpen = false
                BackStep.POP_ONE_CALLER -> navController.popBack()
                BackStep.LEAVE_ROOT -> (context as? Activity)?.finish()
              }
            },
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
              entry<StudioNavKey.Home>(
                metadata = ListDetailSceneStrategy.listPane(
                  sceneKey = LIST_DETAIL_SCENE_KEY,
                  detailPlaceholder = {
                    LibraryDetailPlaceholder(onStartSpark = {})
                  },
                ) + SupportingPaneSceneStrategy.mainPane(sceneKey = SUPPORTING_PANE_SCENE_KEY),
              ) {
                CompositionLocalProvider(
                  LocalNavAnimatedVisibilityScope provides LocalNavAnimatedContentScope.current,
                ) {
                  // The entry signals are one-shot: Spark has already read them by the time this
                  // runs, so clearing them here cannot re-fire the entry on the next recomposition.
                  LaunchedEffect(openNextClip, appFunctionClipId) {
                    if (openNextClip || appFunctionClipId != null) {
                      openNextClip = false
                      appFunctionClipId = null
                    }
                  }
                  // Home is one surface: the Spark create card and beats on top, search and past
                  // clips below. The draft lives in the Spark view model of this entry.
                  LibraryScreen(
                    onOpenClip = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                    onNewSpark = {},
                    onOpenModelManager = { navController.push(StudioNavKey.ModelManager) },
                    onOpenCloneStudio = { navController.switchTab(StudioRootTab.CLONES) },
                    onOpenSettings = {
                      // A detour: the request is persisted before the person leaves, and the shell
                      // shows its named return while the detour is open.
                      openDetour(detourRequest("Home", "Return to Home"), StudioNavKey.Settings)
                    },
                    createSection = {
                      SparkScreen(
                        initialIdea = "",
                        onOpenEditor = { clipId -> navController.replaceTop(StudioNavKey.Editor(clipId)) },
                        onOpenVoice = { clipId -> navController.push(StudioNavKey.VoiceRecord(clipId)) },
                        onOpenModelManager = { navController.push(StudioNavKey.ModelManager) },
                        // The live preview is reachable at every width; on a tablet it opens as
                        // the supporting pane instead of a full screen.
                        onOpenPreview = { navController.push(StudioNavKey.SparkPreview) },
                        onBack = null,
                        onOpenCreatorSetup = { clipId ->
                          openDetour(
                            detourRequest(
                              origin = "Home",
                              returnLabel = "Return to your script",
                              projectId = clipId,
                            ),
                            StudioNavKey.CloneStudio(initialTab = 0),
                          )
                        },
                        embedded = true,
                        openNextClip = openNextClip,
                        openAppFunctionClipId = appFunctionClipId,
                        // Only the one repair a missing dependency needs opens, and its named
                        // return brings the person back to this project.
                        onOpenRepair = { repair, projectId ->
                          openDetour(
                            detourRequest(
                              origin = "Home",
                              returnLabel = repair.returnLabel,
                              projectId = projectId,
                            ),
                            when (repair.route) {
                              SparkRepairRoute.AI_MODELS -> StudioNavKey.ModelManager
                              SparkRepairRoute.CREATOR_SETUP -> StudioNavKey.CloneStudio(initialTab = 0)
                            },
                          )
                        },
                        // The exact project an external request saved is the one that opens.
                        onOpenAppFunctionProject = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                        onFindInSpark = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                        onOpenPreparedDraft = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                      )
                    },
                  )
                }
              }

              entry<StudioNavKey.CloneStudio> { key ->
                // Creator setup opened from a clip is a detour: the request carries the project and
                // the named return, and finishing setup resolves exactly that request.
                val setupRequest = openRequests.firstOrNull { request ->
                  request.isOpen &&
                    request.projectId != null &&
                    request.openedRoutes.lastOrNull() == routeOf(key)
                }
                CloneStudioScreen(
                  initialTab = key.initialTab,
                  onOpenModelManager = { navController.push(StudioNavKey.ModelManager) },
                  // Entry 077: "Use in a new clip" opens the next-clip entry of Spark, which
                  // starts a second project with the saved creator and fresh media.
                  onOpenSpark = {
                    openNextClip = true
                    navController.switchTab(StudioRootTab.SPARK)
                  },
                  onOpenSettings = {
                    openDetour(detourRequest("CloneStudio", "Return to Clones"), StudioNavKey.Settings)
                  },
                  setupClipId = setupRequest?.projectId,
                  setupReturnLabel = setupRequest?.returnLabel,
                  onSetupFinished = { _ -> setupRequest?.let { resolveDetour(it.id) } },
                  onSetupCancelled = { setupRequest?.let { resolveDetour(it.id) } },
                )
              }

              entry<StudioNavKey.Spark>(
                metadata = SupportingPaneSceneStrategy.mainPane(sceneKey = SUPPORTING_PANE_SCENE_KEY),
              ) {
                CompositionLocalProvider(
                  LocalNavAnimatedVisibilityScope provides LocalNavAnimatedContentScope.current,
                ) {
                  SparkScreen(
                    initialIdea = "",
                    onOpenEditor = { clipId ->
                      navController.replaceTop(StudioNavKey.Editor(clipId))
                    },
                    onOpenVoice = { clipId -> navController.push(StudioNavKey.VoiceRecord(clipId)) },
                    onOpenModelManager = { navController.push(StudioNavKey.ModelManager) },
                    // The live preview is reachable at every width; on a tablet it opens as the
                    // supporting pane instead of a full screen.
                    onOpenPreview = { navController.push(StudioNavKey.SparkPreview) },
                    onBack = if (windowConfig.isExpandedDesktopOrTablet) {
                      null
                    } else {
                      { navController.popBack() }
                    },
                    onOpenCreatorSetup = { clipId ->
                      openDetour(
                        detourRequest(
                          origin = "Spark",
                          returnLabel = "Return to your script",
                          projectId = clipId,
                        ),
                        StudioNavKey.CloneStudio(initialTab = 0),
                      )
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
                  onContinueToVoice = { clipId -> navController.push(StudioNavKey.VoiceRecord(clipId)) },
                )
              }

              entry<StudioNavKey.Editor>(
                metadata = ListDetailSceneStrategy.detailPane(sceneKey = LIST_DETAIL_SCENE_KEY) +
                  SupportingPaneSceneStrategy.mainPane(sceneKey = SUPPORTING_PANE_SCENE_KEY),
              ) { key ->
                CompositionLocalProvider(
                  LocalNavAnimatedVisibilityScope provides LocalNavAnimatedContentScope.current,
                ) {
                  // Opening a clip lands on the rebuilt editor: the batch 2 speech editing surfaces
                  // with the picture and sound tools on top of them. The old timeline editor is no
                  // longer reachable from the shell. Every destination it owned stays reachable.
                  ClipEditorHost(
                    clipId = key.clipId,
                    onNavigateBack = { navController.popBack() },
                    onOpenVoice = { id -> navController.push(StudioNavKey.VoiceRecord(id)) },
                    onOpenAvatar = { id -> navController.push(StudioNavKey.AvatarPreview(id)) },
                    onOpenBroll = { id -> navController.push(StudioNavKey.BrollLibrary(id)) },
                    onOpenSecondRender = { id -> navController.push(StudioNavKey.SecondRender(id)) },
                    onOpenRenderQueue = { navController.switchTab(StudioRootTab.RENDER) },
                    // The checkpoint is saved before the person can leave, so an interruption can
                    // rehydrate exactly the text, time, revision, selection and sheet they had.
                    onCheckpoint = { checkpoint: SessionCheckpoint ->
                      scope.launch {
                        val knownJobIds = exportJobStore.jobs.first().map { it.id }
                        checkpointStore.save(checkpoint.copy(savedJobIds = knownJobIds))
                      }
                    },
                  )
                }
              }

              entry<StudioNavKey.FirstRender> { key ->
                FirstRenderHost(clipId = key.clipId)
              }

              entry<StudioNavKey.SpeechEditing> { key ->
                SpeechEditingHost(clipId = key.clipId)
              }

              // Second render (062 to 067) and Export and return (068 to 073). Only stable
              // references travel in the key; the version and job state live in the session.
              entry<StudioNavKey.SecondRender> { key ->
                SecondRenderHost(
                  clipId = key.clipId,
                  onOpenExport = { clipId -> navController.push(StudioNavKey.ExportFlow(clipId)) },
                  onBack = { navController.popBack() },
                )
              }

              entry<StudioNavKey.ExportFlow> { key ->
                ExportReturnHost(
                  clipId = key.clipId,
                  onBack = { navController.popBack() },
                  onBackToSpark = { navController.switchTab(StudioRootTab.SPARK) },
                  // "Edit a copy" reaches a real fork route: a new project that starts from the
                  // exact delivered revision, opened in the editor.
                  onOpenFork = { request ->
                    forkViewModel.fork(
                      request = request,
                      onForked = { newClipId ->
                        shellMessage = null
                        navController.push(StudioNavKey.Editor(newClipId))
                      },
                      onUnavailable = { reason -> shellMessage = reason },
                    )
                  },
                )
              }

              // Entry 081: reopen after an interruption.
              entry<StudioNavKey.Restore> { key ->
                RestoreHost(
                  deliberatelyOpenedProjectId = null,
                  onResumeSentence = { checkpoint ->
                    navController.push(StudioNavKey.Editor(checkpoint.projectId))
                  },
                  onResumeJob = { _ -> navController.switchTab(StudioRootTab.RENDER) },
                  onOpenSpark = { navController.switchTab(StudioRootTab.SPARK) },
                  onOpenHistory = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                  onOpenSavedProject = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                )
              }

              entry<StudioNavKey.VoiceRecord>(
                metadata = subStudioPaneMetadata,
              ) { key ->
                VoiceRecordScreen(
                  clipId = key.clipId,
                  onBack = { navController.popBack() },
                  onOpenCloneStudio = { navController.push(StudioNavKey.CloneStudio(0)) },
                  onOpenAvatar = { id -> navController.push(StudioNavKey.AvatarPreview(id)) },
                  onNext = { id -> navController.returnToOrOpen(StudioNavKey.Editor(id)) },
                )
              }

              entry<StudioNavKey.AvatarPreview>(
                metadata = subStudioPaneMetadata,
              ) { key ->
                AvatarPreviewScreen(
                  clipId = key.clipId,
                  onBack = { navController.popBack() },
                  onOpenCloneStudio = { navController.push(StudioNavKey.CloneStudio(1)) },
                  onOpenEditor = { id -> navController.returnToOrOpen(StudioNavKey.Editor(id)) },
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

              // Entries 078, 086, 087, 088 and 093: the Render surface.
              entry<StudioNavKey.RenderQueue> {
                RenderQueueScreen(
                  onOpenClip = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                  onOpenSettings = { navController.push(StudioNavKey.Settings) },
                  onOpenResult = { jobId -> openJobProject(jobId) { clipId -> StudioNavKey.Editor(clipId) } },
                  onBackToSpark = { navController.switchTab(StudioRootTab.SPARK) },
                  onCheckExport = { jobId -> openJobProject(jobId) { clipId -> StudioNavKey.ExportFlow(clipId) } },
                  onProjectHistory = { projectId -> navController.push(StudioNavKey.Editor(projectId)) },
                  onFindProject = { navController.switchTab(StudioRootTab.SPARK) },
                  onOpenRender = { navController.returnToOrOpen(StudioNavKey.RenderQueue) },
                  onBack = { navController.returnToOrOpen(StudioNavKey.RenderQueue) },
                )
              }

              // Entry 079: a notification opens one exact job. A cold start has no previous stack,
              // so Render is rebuilt as the parent of the job that was opened.
              entry<StudioNavKey.RenderJob> { key ->
                RenderQueueScreen(
                  onOpenClip = { clipId -> navController.push(StudioNavKey.Editor(clipId)) },
                  onOpenSettings = { navController.push(StudioNavKey.Settings) },
                  notification = RenderQueueNotification(
                    jobId = key.jobId,
                    projectId = key.projectId,
                    revision = key.revision,
                  ),
                  hasPreviousStack = backStack.size > 1,
                  onOpenResult = { jobId -> openJobProject(jobId) { clipId -> StudioNavKey.Editor(clipId) } },
                  onBackToSpark = { navController.switchTab(StudioRootTab.SPARK) },
                  onCheckExport = { jobId -> openJobProject(jobId) { clipId -> StudioNavKey.ExportFlow(clipId) } },
                  onProjectHistory = { projectId -> navController.push(StudioNavKey.Editor(projectId)) },
                  onFindProject = { navController.switchTab(StudioRootTab.SPARK) },
                  onOpenRender = { navController.returnToOrOpen(StudioNavKey.RenderQueue) },
                  // Back leads to Render, never to a different project.
                  onBack = { navController.returnToOrOpen(StudioNavKey.RenderQueue) },
                  onRebuildRenderParent = {
                    navController.switchTab(StudioRootTab.RENDER)
                    navController.push(key)
                  },
                )
              }

              // Entry 094: the detour demo. It is opened from AI Models, and it returns to the
              // editor when a clip was named.
              entry<StudioNavKey.DetourDemo> { key ->
                val clipId = key.clipId
                DetourDemoHost(
                  clipId = clipId,
                  returnLabel = if (clipId != null) "Return to editor" else "Back to AI Models",
                  onReturn = {
                    if (clipId != null) {
                      navController.returnToOrOpen(StudioNavKey.Editor(clipId))
                    } else {
                      navController.popBack()
                    }
                  },
                  onBack = { navController.popBack() },
                )
              }

              entry<StudioNavKey.Settings>(
                metadata = ListDetailSceneStrategy.listPane(
                  sceneKey = LIST_DETAIL_SCENE_KEY,
                  detailPlaceholder = { ModelManagerScreen(onBack = null) },
                ),
              ) {
                SettingsScreen(
                  onOpenModelManager = {
                    if (!windowConfig.isExpandedDesktopOrTablet) {
                      navController.push(StudioNavKey.ModelManager)
                    }
                  },
                  onBack = if (windowConfig.isExpandedDesktopOrTablet && backStack.size <= 1) null else {
                    { navController.popBack() }
                  },
                )
              }

              entry<StudioNavKey.ModelManager>(
                metadata = ListDetailSceneStrategy.detailPane(sceneKey = LIST_DETAIL_SCENE_KEY),
              ) {
                ModelManagerScreen(
                  onBack = { navController.popBack() },
                  // The saved voice is repaired where the creator voice lives.
                  onOpenVoiceRepair = { navController.push(StudioNavKey.CloneStudio(0)) },
                  onOpenReturnFlowDemo = { navController.push(StudioNavKey.DetourDemo()) },
                )
              }
            },
            modifier = Modifier.fillMaxSize(),
          )
        }
      }

      val rootContent: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier = modifier.fillMaxSize()) {
          if (activeRequest != null) {
            // Every detour names its return, even when a gesture also works.
            StudioReturnAction(
              returnLabel = activeRequest.returnLabel,
              onReturn = { resolveDetour(activeRequest.id) },
              modifier = Modifier.statusBarsPadding(),
              testTag = "detour_named_return",
            )
          }
          shellMessage?.let { message ->
            // A refusal is plain text, never a chip and never a silent failure.
            androidx.compose.material3.Text(
              text = message,
              style = com.clipstudio.core.designsystem.theme.StudioType.helper,
              color = colors.muted,
              modifier = Modifier
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("shell_message"),
            )
          }
          navHostContent(Modifier.weight(1f).fillMaxSize())
        }
      }

      if (showExpandedGlassRail) {
        Row(
          modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .semantics { testTagsAsResourceId = true },
        ) {
          StudioLiquidGlassRail(
            destinations = dockDestinations,
            selectedId = navController.activeTab.id,
            onSelect = { selectedId ->
              StudioRootTab.entries.firstOrNull { it.id == selectedId }?.let(navController::switchTab)
            },
            backdrop = contentBackdrop,
          )
          rootContent(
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
          rootContent(Modifier.fillMaxSize())
          if (showCompactGlassDock) {
            StudioLiquidGlassDock(
              destinations = dockDestinations,
              selectedId = navController.activeTab.id,
              onSelect = { selectedId ->
                StudioRootTab.entries.firstOrNull { it.id == selectedId }?.let(navController::switchTab)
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
