package com.clipstudio.e2e

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.SavedStateHandle
import androidx.navigation3.runtime.NavKey
import com.clipstudio.ClipStudioApplication
import com.clipstudio.MainActivity
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ResponsiveActionRow
import com.clipstudio.core.designsystem.components.StudioFeedbackBanner
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.ClipStudioDarkColorScheme
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioDangerDark
import com.clipstudio.core.designsystem.theme.StudioDarkColors
import com.clipstudio.core.designsystem.theme.StudioErrorContainerDark
import com.clipstudio.core.designsystem.theme.StudioErrorOnContainerDark
import com.clipstudio.core.designsystem.theme.StudioLightColors
import com.clipstudio.core.designsystem.theme.StudioMotionTokens
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.BannerSeverity
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.FeedbackBannerMessage
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.library.LibraryScreenContent
import com.clipstudio.feature.library.LibraryUiState
import com.clipstudio.feature.spark.SparkDraftStore
import com.clipstudio.feature.spark.SparkIntent
import com.clipstudio.feature.spark.SparkScreenContent
import com.clipstudio.feature.spark.SparkUiState
import com.clipstudio.feature.spark.SparkViewModel
import com.clipstudio.navigation.ClipStudioBackStackController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier2BoundaryF01ToF04Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var container: E2eStudioContainer

  @Before
  fun setUp() {
    val ctx = E2eTestEnv.acquireStableAppContext()
    E2eTestEnv.resetAll(ctx)
    container = E2eStudioContainer(ctx)
  }

  /**
   * The JVM host has no `.litertlm` weights, so Spark's generation path runs against a fake
   * engine that reports itself ready and streams a deterministic four-beat script.
   */
  private val fakeLlmEngine = E2eConfigurableLlmEngine(
    initialState = LlmEngineState(isReady = true, mode = LlmEngineMode.LITERT_ON_DEVICE),
  )

  /**
   * `ClipRepository.ensureSeeded()` deletes the three legacy sample stories instead of seeding
   * them, so library tests stage their own user-made clips under fresh ids.
   */
  private val LEGACY_SAMPLE_CLIP_IDS =
    setOf("clip-metro-solar", "clip-ondevice-ai", "clip-night-markets")

  private fun userMadeClips(): List<ClipProject> =
    listOf("clip-user-solar", "clip-user-ondevice-ai", "clip-user-night-markets")
      .zip(StudioSeedCatalog.starterClips())
      .map { (id, clip) -> clip.copy(id = id) }

  // ---- F01 Boundaries ----

  @Test
  fun t2_f01_01_motionPreferenceReducedReturnsZeroMsSpecs() {
    var tokens: StudioMotionTokens? = null
    composeRule.setContent {
      ClipStudioTheme(motionPreference = MotionPreference.REDUCED) {
        tokens = LocalStudioMotion.current
      }
    }
    composeRule.waitForIdle()

    val reduced = tokens!!
    assertEquals(MotionPreference.REDUCED, reduced.preference)
    assertEquals(0, (reduced.spatialSpec<Float>() as androidx.compose.animation.core.TweenSpec<Float>).durationMillis)
    assertEquals(0, (reduced.effectsSpec<Float>() as androidx.compose.animation.core.TweenSpec<Float>).durationMillis)
    assertEquals(0, (reduced.pageEnterSpec<Float>() as androidx.compose.animation.core.TweenSpec<Float>).durationMillis)
    assertEquals(0, (reduced.pageExitSpec<Float>() as androidx.compose.animation.core.TweenSpec<Float>).durationMillis)
  }

  @Test
  @Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-420dpi")
  fun t2_f01_02_longButtonLabelsOn360dpFontScale15KeepSingleLineWithoutOverlap() {
    composeRule.setContent {
      E2eThemedSurface(fontScale = 1.5f) {
        Column(modifier = Modifier.padding(16.dp)) {
          ResponsiveActionRow(
            primary = { mod ->
              ExpressivePrimaryButton(
                text = "Generate All Broadcast Beats Right Now",
                onClick = {},
                icon = Icons.Outlined.AutoAwesome,
                modifier = mod.testTag("t2_long_primary"),
              )
            },
            secondary = { mod ->
              ExpressiveOutlinedPillButton(
                text = "Download All On-Device AI Weights",
                onClick = {},
                icon = Icons.Outlined.MovieCreation,
                modifier = mod.testTag("t2_long_outlined"),
              )
            },
          )
        }
      }
    }

    val primaryBounds = composeRule.onNodeWithTag("t2_long_primary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    val outlinedBounds = composeRule.onNodeWithTag("t2_long_outlined")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertFalse(
      "Buttons overlapped at 360dp @ fontScale=1.5f: $primaryBounds vs $outlinedBounds",
      dpRectsOverlap(primaryBounds, outlinedBounds),
    )
    assertTrue("Primary clipped past 360dp: $primaryBounds", primaryBounds.right <= 360.dp)
    assertTrue("Outlined clipped past 360dp: $outlinedBounds", outlinedBounds.right <= 360.dp)

    listOf("t2_long_primary", "t2_long_outlined").forEach { tag ->
      val layouts = mutableListOf<TextLayoutResult>()
      composeRule.onNodeWithTag(tag)
        .fetchSemanticsNode()
        .config[SemanticsActions.GetTextLayoutResult]
        .action
        ?.invoke(layouts)
      assertTrue("Expected TextLayoutResult on $tag", layouts.isNotEmpty())
      assertEquals("Expected single-line ellipsis on $tag", 1, layouts.first().lineCount)
    }
  }

  @Test
  @Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-420dpi")
  fun t2_f01_03_threeOptionButtonGroupSelectorAt360dpFontScale15WrapsCleanly() {
    composeRule.setContent {
      E2eThemedSurface(fontScale = 1.5f) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        ) {
          ExpressiveButtonGroupSelector(
            options = listOf("System", "Ming 3.0", "Qwen3"),
            selectedOption = "Ming 3.0",
            labelProvider = { it },
            onSelect = {},
            testTagPrefix = "t2_sel",
          )
        }
      }
    }

    val rects = (0..2).map { idx ->
      val bounds = composeRule.onNodeWithTag("t2_sel_$idx")
        .assertIsDisplayed()
        .assertHeightIsAtLeast(48.dp)
        .getUnclippedBoundsInRoot()
      assertTrue("Selector option $idx clipped past 360dp: $bounds", bounds.right <= 360.dp)
      bounds
    }

    for (i in rects.indices) {
      for (j in i + 1 until rects.size) {
        assertFalse(
          "Selector options $i and $j overlapped: ${rects[i]} vs ${rects[j]}",
          dpRectsOverlap(rects[i], rects[j]),
        )
      }
    }
  }

  @Test
  fun t2_f01_04_darkModeErrorColorAchievesWcagAaContrast() {
    val surfaceBgArgb = StudioDarkColors.surface.toArgb()
    val darkErrorContrast = ColorUtils.calculateContrast(
      ClipStudioDarkColorScheme.error.toArgb(),
      surfaceBgArgb,
    )
    val lightSchemeErrorContrast = ColorUtils.calculateContrast(
      StudioLightColors.error.toArgb(),
      surfaceBgArgb,
    )

    assertEquals(StudioDarkColors.error, ClipStudioDarkColorScheme.error)
    assertEquals(StudioDangerDark, ClipStudioDarkColorScheme.error)
    assertTrue(
      "Dark error accent contrast ($darkErrorContrast) must meet WCAG AA >= 4.5:1 against the dark surface",
      darkErrorContrast >= 4.5,
    )
    assertTrue(
      "Light-scheme error must not be reused on dark surfaces ($lightSchemeErrorContrast)",
      lightSchemeErrorContrast < 4.5,
    )

    val bannerContrast = ColorUtils.calculateContrast(
      StudioErrorOnContainerDark.toArgb(),
      StudioErrorContainerDark.toArgb(),
    )
    assertTrue("Error banner text/container contrast ($bannerContrast) must be >= 4.5:1", bannerContrast >= 4.5)

    composeRule.setContent {
      E2eThemedSurface(themeMode = ThemeMode.DARK) {
        StudioFeedbackBanner(
          message = FeedbackBannerMessage(
            text = "Render failed cleanly",
            severity = BannerSeverity.ERROR,
          ),
          testTag = "t2_error_banner",
        )
      }
    }
    composeRule.onNodeWithTag("t2_error_banner").assertIsDisplayed()
  }

  @Test
  fun t2_f01_05_formatTimecodeClampsNegativesAndFormatsLargeDurations() {
    assertEquals("00:00.0", formatTimecode(-500L))
    assertEquals("00:00.0", formatTimecode(0L))
    assertEquals("01:05.4", formatTimecode(65_400L))
    assertEquals("61:01.0", formatTimecode(3_661_000L))
  }

  // ---- F02 Boundaries ----

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun t2_f02_01_compactPhoneHidesBottomNavigationBarOnSubScreens() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 15_000L, description = "Unified Home renders the settings gear") {
        composeRule.onAllNodesWithTag("library_settings_button").fetchSemanticsNodes().isNotEmpty()
      }

      // The detached dock carries the three root tabs on the Home surface.
      listOf("nav_tab_spark", "nav_tab_clones", "nav_tab_render").forEach { tag ->
        composeRule.onNodeWithTag(tag).assertIsDisplayed()
      }

      composeRule.onNodeWithTag("library_settings_button").performClick()
      pumpMainUntil(timeoutMs = 15_000L, description = "Settings sub-screen renders") {
        composeRule.onAllNodesWithTag("settings_direct_app_updates").fetchSemanticsNodes().isNotEmpty()
      }

      // Story 2 (FP-31): Compact phone sub-screens (Settings, ModelManager, Editor, VoiceRecord, etc.) MUST hide bottom NavigationBar
      listOf("nav_tab_spark", "nav_tab_clones", "nav_tab_render").forEach { tag ->
        assertTrue(
          "Bottom NavigationBar must be hidden on the Settings sub-screen on compact 412dp phone ($tag)",
          composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty(),
        )
      }
    } finally {
      runCatching { controller.pause().stop().destroy() }
      org.robolectric.shadows.ShadowLooper.shadowMainLooper().idle()
    }
  }

  @Test
  fun t2_f02_02_popBackAtStackSize1AndDuplicatePushGuarded() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Home)
    val controller = ClipStudioBackStackController(stack)

    assertFalse(controller.popBack())
    assertEquals(1, controller.size)
    assertEquals(StudioNavKey.Home, controller.current)

    controller.push(StudioNavKey.Editor("clip-1"))
    controller.push(StudioNavKey.Editor("clip-1"))
    assertEquals(2, controller.size)

    controller.push(StudioNavKey.ModelManager)
    controller.push(StudioNavKey.ModelManager)
    assertEquals(3, controller.size)

    assertTrue(controller.popBack())
    assertTrue(controller.popBack())
    assertFalse(controller.popBack())
    assertEquals(1, controller.size)
    assertEquals(StudioNavKey.Home, controller.current)
  }

  @Test
  fun t2_f02_03_switchTopLevelPreservesSparkDraftBeatsAndIdea() {
    val sharedDraftStore = SparkDraftStore()
    val fakeLlmEngine = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(
        isReady = true,
        activeModelId = "e2e-fake-model",
        activeModelName = "E2E Fake Model",
        backend = LlmBackend.GPU,
        mode = LlmEngineMode.LITERT_ON_DEVICE,
      ),
    )

    composeRule.setContent {
      val backStack = androidx.navigation3.runtime.rememberNavBackStack(StudioNavKey.Spark)
      val navController = androidx.compose.runtime.remember(backStack) {
        ClipStudioBackStackController(backStack)
      }
      val activeTab = navController.activeTab
      E2eThemedSurface {
        androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold(
          navigationSuiteItems = {
            com.clipstudio.navigation.StudioRootTab.entries.forEach { tab ->
              val selected = activeTab == tab
              item(
                selected = selected,
                onClick = { navController.switchTab(tab) },
                icon = {
                  androidx.compose.material3.Icon(
                    imageVector = androidx.compose.material.icons.Icons.Outlined.AutoAwesome,
                    contentDescription = tab.label,
                  )
                },
                label = { androidx.compose.material3.Text(tab.label) },
              )
            }
          },
        ) {
          androidx.navigation3.ui.NavDisplay(
            backStack = backStack,
            onBack = { navController.popBack() },
            entryDecorators = listOf(
              androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator(),
              androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = androidx.navigation3.runtime.entryProvider {
              entry<StudioNavKey.Home> {
                LibraryScreenContent(
                  uiState = LibraryUiState(clips = StudioSeedCatalog.starterClips(), isLoading = false),
                  onOpenClip = {},
                  onNewSpark = {},
                  onOpenModelManager = {},
                  onSearchChange = {},
                  onStatusFilterSelect = {},
                  onDeleteClip = {},
                )
              }
              entry<StudioNavKey.CloneStudio> {
                com.clipstudio.feature.editor.CloneStudioScreenContent(
                  uiState = com.clipstudio.feature.editor.CloneStudioUiState(),
                  onSelectTab = {},
                  onOpenModelManager = {},
                  onOpenSpark = {},
                  onToggleRecordVoice = {},
                  onTogglePauseRecord = {},
                  onImportWav = {},
                  onPlayAudioPath = {},
                  onTranscriptChange = {},
                  onSaveVoiceClone = {},
                  onClearVoiceClone = {},
                  onSelectVoiceEngine = {},
                  onTestPhraseChange = {},
                  onSynthesizeAndPlayTest = {},
                  onToggleCamera = {},
                  onCaptureSelfie = {},
                  onPickPhoto = {},
                  onSelectAccelerator = {},
                  onEnrollVideoClone = {},
                  onClearVideoClone = {},
                  onToggleTalkingPreview = {},
                )
              }
              entry<StudioNavKey.Spark> {
                val sparkVm = androidx.lifecycle.viewmodel.compose.viewModel {
                  SparkViewModel(
                    llmEngine = fakeLlmEngine,
                    clipRepository = container.clipRepository,
                    savedStateHandle = SavedStateHandle(),
                    draftStore = sharedDraftStore,
                  )
                }
                com.clipstudio.feature.spark.SparkScreen(
                  initialIdea = "",
                  onOpenEditor = {},
                  onOpenVoice = {},
                  onOpenModelManager = {},
                  viewModel = sparkVm,
                )
              }
            },
          )
        }
      }
    }

    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodes(hasText("Spark") and isSelectable()).fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNode(hasText("Spark") and isSelectable()).performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty()
    }

    composeRule.onNodeWithTag("spark_idea_input").performTextInput("Downtown electric bus expressway opens")
    composeRule.onNodeWithTag("spark_generate_button").performClick()

    composeRule.waitUntil(10_000L) {
      composeRule.onAllNodesWithTag("spark_beat_card_0").fetchSemanticsNodes().isNotEmpty()
    }

    // Switch away to Clones tab, then return to Spark tab
    composeRule.onNode(hasText("Clones") and isSelectable()).performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("clone_studio_screen").fetchSemanticsNodes().isNotEmpty()
    }

    composeRule.onNode(hasText("Spark") and isSelectable()).performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty()
    }

    // Story 2 (FP-23): Switching top-level tabs must preserve active Spark draft beats & ideaInput
    assertTrue(
      "Story 2 (FP-23): Spark draft beats lost after switchTopLevel to Clones and back",
      composeRule.onAllNodesWithTag("spark_beat_card_0").fetchSemanticsNodes().isNotEmpty(),
    )
    assertTrue(
      "Story 2 (FP-23): Spark draft idea lost after switchTopLevel to Clones and back",
      composeRule.onAllNodesWithText("Downtown electric bus expressway opens", substring = true)
        .fetchSemanticsNodes()
        .isNotEmpty(),
    )
  }

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w960dp-h1200dp-320dpi")
  fun t2_f02_04_tabletSettingsModelManagerDoesNotPushDuplicatePane() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 15_000L, description = "Unified Home renders the settings gear") {
        composeRule.onAllNodesWithTag("library_settings_button").fetchSemanticsNodes().isNotEmpty()
      }
      // Settings is reached from the gear; the dock has no Settings tab.
      composeRule.onNodeWithTag("library_settings_button").performClick()
      pumpMainUntil(timeoutMs = 15_000L, description = "Settings pane renders") {
        composeRule.onAllNodesWithTag("settings_open_model_manager").fetchSemanticsNodes().isNotEmpty()
      }
      // Story 2 (FP-35): on a tablet the Settings pane sits next to Home and the model manager is
      // reached in place, so no duplicate back-navigable ModelManager pane is ever pushed.
      composeRule.onNodeWithTag("settings_direct_app_updates").assertIsDisplayed()

      composeRule.onNodeWithTag("settings_open_model_manager").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "Navigation settles after Model Manager tap") {
        composeRule.onAllNodesWithTag("settings_direct_app_updates").fetchSemanticsNodes().isNotEmpty()
      }

      composeRule.onNodeWithTag("settings_direct_app_updates").assertIsDisplayed()
      composeRule.onNodeWithTag("settings_open_model_manager").assertIsDisplayed()
      assertTrue(
        "Tablet Settings->ModelManager must not push a duplicate back-navigable ModelManager detail pane",
        composeRule.onAllNodes(hasContentDescription("Back to settings")).fetchSemanticsNodes().isEmpty(),
      )
      assertTrue(
        "Tablet Settings->ModelManager must not replace the Settings pane with a pushed ModelManager screen",
        composeRule.onAllNodesWithText("Script Model").fetchSemanticsNodes().isEmpty(),
      )
      assertTrue(
        "Tablet Settings->ModelManager must not push a duplicate back-navigable ModelManager detail pane",
        composeRule.onAllNodes(hasContentDescription("Back to settings")).fetchSemanticsNodes().isEmpty(),
      )
    } finally {
      runCatching { controller.pause().stop().destroy() }
      org.robolectric.shadows.ShadowLooper.shadowMainLooper().idle()
    }
  }

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun t2_f02_05_mainActivitySkipsLlmAutoLoadWhenMemoryOrchestratorNotIdle() {
    // Stage a Qwen3 model file on disk so auto-load has a candidate if triggered
    val qwenFile = File(container.context.filesDir, "models/Qwen3-0.6B.litertlm").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04))
    }

    val autoLoadAttempted = AtomicInteger(0)
    val controller = Robolectric.buildActivity(MainActivity::class.java).create()
    val activity = controller.get()

    val spyEngine = object : LlmEngine by activity.llmEngine {
      override suspend fun autoLoadInstalledModel(preferredBackend: LlmBackend): Result<Unit> {
        autoLoadAttempted.incrementAndGet()
        return Result.success(Unit)
      }
    }
    activity.llmEngine = spyEngine

    // Verify MainActivity holds a MemoryBudgetOrchestrator guard (or checks phase != IDLE before auto-load)
    val orchestratorField = activity.javaClass.declaredFields.firstOrNull {
      MemoryBudgetOrchestrator::class.java.isAssignableFrom(it.type)
    }?.apply { isAccessible = true }

    assertNotNull(
      "Story 2 (F02): MainActivity must inject MemoryBudgetOrchestrator to guard LLM auto-load while != IDLE",
      orchestratorField,
    )

    val orchestrator = orchestratorField!!.get(activity) as MemoryBudgetOrchestrator
    runSuspendingPumpingMain {
      orchestrator.enterPhase(ActivePipelinePhase.AVATAR_ENROLLMENT)
    }
    assertEquals(ActivePipelinePhase.AVATAR_ENROLLMENT, orchestrator.phase.value)

    // Move MainActivity to STARTED (triggers repeatOnLifecycle(STARTED) pack/model collectors)
    controller.start()
    pumpMainUntil(timeoutMs = 1_500L, description = "MainActivity lifecycle collectors run") { true }
    runSuspendingPumpingMain { kotlinx.coroutines.delay(100L) }

    assertEquals(
      "MainActivity must skip/defer LLM auto-load while MemoryBudgetOrchestrator.phase != IDLE (staged=${qwenFile.exists()})",
      0,
      autoLoadAttempted.get(),
    )
    assertEquals(ActivePipelinePhase.AVATAR_ENROLLMENT, orchestrator.phase.value)
  }

  // ---- F03 Boundaries ----

  @Test
  fun t2_f03_01_libraryHoldsOnlyUserMadeClipsAfterSeeding() {
    runSuspendingPumpingMain { container.clipRepository.ensureSeeded() }
    val clips = runSuspendingPumpingMain { container.clipRepository.observeClips().first() }

    assertTrue(
      "Story 2 (FP-02): Seeding must not insert the removed sample stories: ${clips.map { it.id }}",
      clips.none { it.id in LEGACY_SAMPLE_CLIP_IDS },
    )
    assertTrue("A fresh install starts with an empty library", clips.isEmpty())
  }

  @Test
  fun t2_f03_02_libraryRendersNoEngineReadinessBadgeWhenNoEngineIsReady() {
    composeRule.setContent {
      E2eThemedSurface {
        LibraryScreenContent(
          uiState = LibraryUiState(
            clips = userMadeClips(),
            llmEngineState = LlmEngineState(
              isReady = false,
              mode = LlmEngineMode.STRUCTURED_FALLBACK,
            ),
            isLoading = false,
            hasVoiceClone = false,
            hasVideoClone = false,
          ),
          onOpenClip = {},
          onNewSpark = {},
          onOpenModelManager = {},
          onSearchChange = {},
          onStatusFilterSelect = {},
          onDeleteClip = {},
        )
      }
    }

    assertTrue(
      "Story 2 (FP-01): Library must NOT display 'Local Studio Ready' when 0/3 engines are ready",
      composeRule.onAllNodesWithText("Local Studio Ready", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    assertTrue(
      "Story 2 (FP-01): Library must not render an engine readiness badge at all (AGENTS.md: zero status chips)",
      composeRule.onAllNodesWithText("Setup", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    // The unified Home still offers the create affordance instead of a status chip.
    composeRule.onNodeWithTag("home_spark_input").assertIsDisplayed()
  }

  @Test
  fun t2_f03_03_filteredEmptyStateShowsGenerateCtaInsteadOfStaleClips() {
    var newSparkTriggered = false

    composeRule.setContent {
      E2eThemedSurface {
        LibraryScreenContent(
          uiState = LibraryUiState(
            clips = userMadeClips(),
            searchQuery = "nonexistent-filter-match",
            selectedStatus = ClipStatus.RENDERED,
            isLoading = false,
          ),
          onOpenClip = {},
          onNewSpark = { newSparkTriggered = true },
          onOpenModelManager = {},
          onSearchChange = {},
          onStatusFilterSelect = {},
          onDeleteClip = {},
        )
      }
    }

    composeRule.onNodeWithText("No clips match this filter yet").assertIsDisplayed()
    assertTrue(
      "Filtered empty Library state must not keep the previous clips on screen",
      composeRule.onAllNodesWithTag("clip_card_clip-user-solar").fetchSemanticsNodes().isEmpty(),
    )
    assertTrue(
      "The empty state must not add a second Generate next to the create card",
      composeRule.onAllNodesWithTag("empty_library_spark_button").fetchSemanticsNodes().isEmpty(),
    )
    composeRule.onNodeWithTag("header_new_spark_button").assertIsDisplayed().performClick()
    assertTrue("The create card owns the one create action", newSparkTriggered)
  }

  @Test
  fun t2_f03_04_clipCardMetaShowsBeatsAndStatusWithoutOverlayCount() {
    val oneOverlayClip = userMadeClips().first().copy(
      id = "clip-single-overlay",
      attachedOverlayIds = listOf("overlay-lower-third-breaking"),
    )
    val twoOverlayClip = userMadeClips().first().copy(
      id = "clip-two-overlays",
      attachedOverlayIds = listOf("overlay-lower-third-breaking", "overlay-stat-callout"),
    )

    composeRule.setContent {
      E2eThemedSurface {
        LibraryScreenContent(
          uiState = LibraryUiState(
            clips = listOf(oneOverlayClip, twoOverlayClip),
            isLoading = false,
          ),
          onOpenClip = {},
          onNewSpark = {},
          onOpenModelManager = {},
          onSearchChange = {},
          onStatusFilterSelect = {},
          onDeleteClip = {},
        )
      }
    }

    scrollUntilNodeExists(composeRule, hasTestTag("clip_card_clip-single-overlay"))
    composeRule.onAllNodes(
      hasText("4 beats", substring = true) and hasAnyAncestor(hasTestTag("clip_card_clip-single-overlay")),
      useUnmergedTree = true,
    ).assertCountEquals(1)
    assertTrue(
      "Must never render an ungrammatical '1 overlays'",
      composeRule.onAllNodesWithText("1 overlays", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    assertTrue(
      "AGENTS.md forbids overlay count chips on library cards",
      composeRule.onAllNodesWithText("overlay", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )

    scrollUntilNodeExists(composeRule, hasTestTag("clip_card_clip-two-overlays"))
    composeRule.onAllNodes(
      hasText("4 beats", substring = true) and hasAnyAncestor(hasTestTag("clip_card_clip-two-overlays")),
      useUnmergedTree = true,
    ).assertCountEquals(1)
  }

  @Test
  fun t2_f03_05_libraryExposesSinglePrimaryNewSparkCta() {
    composeRule.setContent {
      E2eThemedSurface {
        LibraryScreenContent(
          uiState = LibraryUiState(
            clips = StudioSeedCatalog.starterClips(),
            isLoading = false,
          ),
          onOpenClip = {},
          onNewSpark = {},
          onOpenModelManager = {},
          onSearchChange = {},
          onStatusFilterSelect = {},
          onDeleteClip = {},
        )
      }
    }

    composeRule.onNodeWithTag("header_new_spark_button").assertIsDisplayed()
    assertTrue(
      "Unified Home (AGENTS.md lock #2) must not render legacy library_spark_fab",
      composeRule.onAllNodesWithTag("library_spark_fab").fetchSemanticsNodes().isEmpty(),
    )
  }

  // ---- F04 Boundaries ----

  @Test
  fun t2_f04_01_blankOrWhitespaceIdeaValidationEmitsErrorAndZeroBeats() {
    val vm = SparkViewModel(
      llmEngine = container.llmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )

    vm.onIntent(SparkIntent.UpdateIdea("   \n\t  "))
    vm.onIntent(SparkIntent.GenerateBeats)

    val state = awaitFlowStatePumpingMain(vm.uiState) { !it.error.isNullOrBlank() }
    assertNotNull(state.error)
    assertFalse(state.isGeneratingBeats)
    assertTrue(state.beats.isEmpty())
  }

  @Test
  fun t2_f04_02_structuredFallbackRendersNoFakeEngineTelemetry() {
    val clip = StudioSeedCatalog.starterClips().first()

    composeRule.setContent {
      E2eThemedSurface {
        SparkScreenContent(
          uiState = SparkUiState(
            draftClipId = clip.id,
            ideaInput = clip.ideaPrompt,
            isGeneratingBeats = true,
            generateOperation = OperationRecord(
              id = "op-generate-fallback",
              targetRevision = clip.id,
              phase = OperationPhase.PENDING,
              verb = "Writing four beats…",
              allowedActions = setOf(OperationAction.CANCEL),
            ),
            engineState = LlmEngineState(
              isReady = false,
              mode = LlmEngineMode.STRUCTURED_FALLBACK,
              tokensPerSecond = 27.4f,
            ),
          ),
          onIntent = {},
          onOpenModelManager = {},
          onOpenPreview = {},
        )
      }
    }

    // AGENTS.md forbids mode badges: the fallback engine is communicated by the plain UI only.
    assertTrue(
      "Story 2 (FP-21): Fallback mode must not render a 'Template Mode (No LLM)' badge",
      composeRule.onAllNodesWithText("Template Mode", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    assertTrue(
      "Story 2 (FP-21): Fallback mode must NEVER display fake 'Streaming tokens'",
      composeRule.onAllNodesWithText("Streaming tokens", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    assertTrue(
      "Story 2 (FP-21): Fallback mode must NEVER display fake 'tok/s'",
      composeRule.onAllNodesWithText("tok/s", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    // The create surface stays usable while the fallback engine streams.
    composeRule.onNodeWithTag("spark_idea_input").assertIsDisplayed()
    // Cancelling is offered by the one operation presenter, never by a feature-owned control.
    composeRule.onNodeWithTag("operation_action_cancel").assertIsDisplayed()
  }

  @Test
  fun t2_f04_03_midStreamCancelGenerationAndCancelBeatRewritePreserveBeatsCleanly() {
    val cancelFlag = AtomicBoolean(false)
    val slowLlm = object : LlmEngine {
      private val _state = MutableStateFlow(
        LlmEngineState(
          isReady = false,
          mode = LlmEngineMode.STRUCTURED_FALLBACK,
        ),
      )
      override val state: StateFlow<LlmEngineState> = _state.asStateFlow()

      override suspend fun loadModel(
        modelId: String,
        displayName: String,
        modelPath: String,
        backend: LlmBackend,
      ): Result<Unit> = Result.success(Unit)

      override fun streamCompletion(
        prompt: String,
        systemInstruction: String,
        samplerConfig: LlmSamplerConfig,
      ): Flow<LlmTokenEvent> = flow {}

      override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> = flow {
        cancelFlag.set(false)
        _state.update { it.copy(isGenerating = true) }
        try {
          if (idea.contains("Second slow idea")) {
            emit(LlmTokenEvent.Delta("HOOK|Partial", 10f))
            while (!cancelFlag.get()) {
              delay(20L)
            }
            throw CancellationException("Cancelled spark generation")
          } else {
            val full = listOf(
              "HOOK|Initial Hook|Initial hook narration line.|Opening wide",
              "CONTEXT|Initial Context|Initial context narration line.|B-roll cut",
              "PROOF|Initial Proof|Initial proof narration line.|Stat overlay",
              "TAKEAWAY|Initial Takeaway|Initial takeaway narration line.|Anchor wrap",
            ).joinToString("\n")
            emit(LlmTokenEvent.Delta(full, 20f))
            emit(LlmTokenEvent.Completed(full, 20, LlmEngineMode.STRUCTURED_FALLBACK))
          }
        } finally {
          _state.update { it.copy(isGenerating = false) }
        }
      }

      override fun streamBeatRewrite(
        beat: StoryBeat,
        tone: RewriteTone,
        clipTitle: String,
      ): Flow<LlmTokenEvent> = flow {
        cancelFlag.set(false)
        _state.update { it.copy(isGenerating = true) }
        try {
          emit(LlmTokenEvent.Delta("Partial rewrite delta ", 15f))
          while (!cancelFlag.get()) {
            delay(20L)
          }
          throw CancellationException("Cancelled beat rewrite")
        } finally {
          _state.update { it.copy(isGenerating = false) }
        }
      }

      override fun cancelGeneration() {
        cancelFlag.set(true)
        _state.update { it.copy(isGenerating = false) }
      }

      override suspend fun unload() = Unit
    }

    val vm = SparkViewModel(
      llmEngine = slowLlm,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )

    vm.onIntent(SparkIntent.UpdateIdea("First complete story"))
    vm.onIntent(SparkIntent.GenerateBeats)
    val base = awaitFlowStatePumpingMain(vm.uiState) { !it.isGeneratingBeats && it.beats.size == 4 }
    val baseBeatIds = base.beats.map { it.id }
    val baseNarration = base.beats.first().narration

    // Start second generation and cancel mid-stream
    vm.onIntent(SparkIntent.UpdateIdea("Second slow idea"))
    vm.onIntent(SparkIntent.GenerateBeats)
    awaitFlowStatePumpingMain(vm.uiState) { it.isGeneratingBeats }
    vm.onIntent(SparkIntent.CancelGeneration)
    val afterGenCancel = awaitFlowStatePumpingMain(vm.uiState) { !it.isGeneratingBeats }
    assertEquals(baseBeatIds, afterGenCancel.beats.map { it.id })

    // Start beat rewrite and cancel mid-stream; original narration must restore cleanly
    vm.onIntent(SparkIntent.RewriteBeat(base.beats.first().id, RewriteTone.SHORTER))
    awaitFlowStatePumpingMain(vm.uiState) { base.beats.first().id in it.rewritingBeatIds }
    vm.onIntent(SparkIntent.CancelBeatRewrite(base.beats.first().id))
    val afterRewriteCancel = awaitFlowStatePumpingMain(vm.uiState) {
      it.rewritingBeatIds.isEmpty() && it.queuedRewriteBeatIds.isEmpty()
    }
    assertEquals(baseNarration, afterRewriteCancel.beats.first().narration)
  }

  @Test
  fun t2_f04_04_outOfBoundsMoveBeatNoOpsAndReorderControlsStayReachable() {
    val vm = SparkViewModel(
      llmEngine = fakeLlmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )
    vm.onIntent(SparkIntent.UpdateIdea("Solar transit corridor opens"))
    vm.onIntent(SparkIntent.GenerateBeats)
    val generated = awaitFlowStatePumpingMain(vm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }
    val initialIds = generated.beats.map { it.id }

    vm.onIntent(SparkIntent.MoveBeat(-1, 2))
    vm.onIntent(SparkIntent.MoveBeat(0, 10))
    vm.onIntent(SparkIntent.MoveBeat(2, 2))
    assertEquals(initialIds, vm.uiState.value.beats.map { it.id })
    assertEquals(listOf(0, 1, 2, 3), vm.uiState.value.beats.map { it.orderIndex })

    composeRule.setContent {
      E2eThemedSurface {
        SparkScreenContent(
          uiState = generated,
          onIntent = {},
          onOpenModelManager = {},
          onOpenPreview = {},
        )
      }
    }

    scrollUntilNodeExists(composeRule, hasTestTag("spark_beat_drag_handle_0"))
    composeRule.onNodeWithTag("spark_beat_drag_handle_0", useUnmergedTree = true)
      .assertIsDisplayed()
    // The shipped reorder affordances are the 44dp move buttons next to the 24dp drag handle.
    composeRule.onNodeWithTag("spark_beat_move_up_1")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(44.dp)
      .assertHeightIsAtLeast(44.dp)
    composeRule.onNodeWithTag("spark_beat_move_down_1")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(44.dp)
      .assertHeightIsAtLeast(44.dp)
  }

  @Test
  @Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-420dpi")
  fun t2_f04_05_compactFontScale15ClimateDeskTagAndMoreFormalRewriteWrapWithoutClip() {
    val clip = StudioSeedCatalog.starterClips().first()

    composeRule.setContent {
      E2eThemedSurface(fontScale = 1.5f) {
        SparkScreenContent(
          uiState = SparkUiState(
            draftClipId = clip.id,
            ideaInput = clip.ideaPrompt,
            deskTag = "CLIMATE",
            clipTitle = clip.title,
            beats = clip.beats,
          ),
          onIntent = {},
          onOpenModelManager = {},
          onOpenPreview = {},
        )
      }
    }

    // AGENTS.md lock #3 removes the desk chips from the beat cards.
    assertTrue(
      "Spark must not render a desk tag chip",
      composeRule.onAllNodesWithText("CLIMATE", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    assertTrue(
      "Spark must not render a desk tag chip",
      composeRule.onAllNodesWithText("BREAKING", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )

    scrollUntilNodeExists(composeRule, hasTestTag("rewrite_beat_0_more_formal"))
    val formalBounds = composeRule.onNodeWithTag("rewrite_beat_0_more_formal")
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()
    assertTrue("More formal chip clipped past 360dp: $formalBounds", formalBounds.right <= 360.dp)

    val shorterBounds = composeRule.onNodeWithTag("rewrite_beat_0_shorter")
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()
    assertFalse("More formal overlapped Shorter", dpRectsOverlap(formalBounds, shorterBounds))
  }
}
