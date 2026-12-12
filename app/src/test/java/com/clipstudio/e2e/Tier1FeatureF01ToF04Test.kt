package com.clipstudio.e2e

import android.app.Application
import android.content.res.Configuration
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.navigation3.runtime.NavKey
import com.clipstudio.StudioWindowConfiguration
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveSplitActionButton
import com.clipstudio.core.designsystem.components.ResponsiveActionRow
import com.clipstudio.core.designsystem.components.StatusPill
import com.clipstudio.core.designsystem.components.StudioAsyncTaskRow
import com.clipstudio.core.designsystem.components.StudioDetailTopBar
import com.clipstudio.core.designsystem.components.StudioDisabledHintCaption
import com.clipstudio.core.designsystem.components.StudioEmptyStateCard
import com.clipstudio.core.designsystem.components.StudioFeedbackBanner
import com.clipstudio.core.designsystem.components.StudioTopBar
import com.clipstudio.core.designsystem.theme.BodyFontFamily
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.ChartreuseInk
import com.clipstudio.core.designsystem.theme.ChartreuseTonalPalette
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.ClipStudioTypography
import com.clipstudio.core.designsystem.theme.LocalStudioDarkTheme
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioDangerDark
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioMotionTokens
import com.clipstudio.core.designsystem.theme.StudioSemanticColors
import com.clipstudio.core.designsystem.theme.StudioStageObsidian
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.studioSemanticColors
import com.clipstudio.core.model.BannerSeverity
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.FeedbackBannerMessage
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.library.LibraryIntent
import com.clipstudio.feature.library.LibraryScreenContent
import com.clipstudio.feature.library.LibraryUiState
import com.clipstudio.feature.library.LibraryViewModel
import com.clipstudio.feature.spark.SparkDraftStore
import com.clipstudio.feature.spark.SparkIntent
import com.clipstudio.feature.spark.SparkLivePreviewContent
import com.clipstudio.feature.spark.SparkPreviewViewModel
import com.clipstudio.feature.spark.SparkScreenContent
import com.clipstudio.feature.spark.SparkUiState
import com.clipstudio.feature.spark.SparkViewModel
import com.clipstudio.navigation.ClipStudioBackStackController
import com.clipstudio.navigation.TopLevelDestination
import com.clipstudio.navigation.computeStudioPaneDirective
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier1FeatureF01ToF04Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var container: E2eStudioContainer

  @Before
  fun setUp() {
    val ctx = E2eTestEnv.acquireStableAppContext()
    E2eTestEnv.resetAll(ctx)
    container = E2eStudioContainer(ctx)
  }

  // ---- F01: Design System & Conformity Primitives ----

  @Test
  fun t1_f01_themeAppliesDarkObsidianAndChartreusePalette() {
    var scheme: ColorScheme? = null
    var darkLocal: Boolean? = null
    var semantic: StudioSemanticColors? = null

    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
      ) {
        scheme = MaterialTheme.colorScheme
        darkLocal = LocalStudioDarkTheme.current
        semantic = studioSemanticColors()
      }
    }
    composeRule.waitForIdle()

    val resolved = scheme!!
    assertEquals(ChartreuseElectric, resolved.primary)
    assertEquals(ChartreuseInk, resolved.onPrimary)
    assertEquals(ChartreuseTonalPalette.Neutral6, resolved.background)
    assertEquals(ChartreuseTonalPalette.Neutral4, resolved.surfaceContainerLowest)
    assertEquals(Color(0xFF0B0D0F), ChartreuseTonalPalette.Neutral4)
    assertEquals(Color(0xFF0B0D0F), StudioStageObsidian)
    assertEquals(StudioDangerDark, resolved.error)
    assertEquals(true, darkLocal)
    assertEquals(StudioDangerDark, semantic!!.errorAccent)
  }

  @Test
  fun t1_f01_motionTokensProvideExpressiveAndCalmSpecs() {
    var expressiveTokens: StudioMotionTokens? = null
    var calmTokens: StudioMotionTokens? = null

    composeRule.setContent {
      ClipStudioTheme(motionPreference = MotionPreference.EXPRESSIVE) {
        expressiveTokens = LocalStudioMotion.current
      }
      ClipStudioTheme(motionPreference = MotionPreference.CALM) {
        calmTokens = LocalStudioMotion.current
      }
    }
    composeRule.waitForIdle()

    val expressive = expressiveTokens!!
    val calm = calmTokens!!
    assertEquals(MotionPreference.EXPRESSIVE, expressive.preference)
    assertEquals(MotionPreference.CALM, calm.preference)

    val expressiveSpatial = expressive.spatialSpec<Float>()
    val calmSpatial = calm.spatialSpec<Float>()
    assertTrue(expressiveSpatial is SpringSpec<Float>)
    assertTrue(calmSpatial is TweenSpec<Float>)
    assertTrue((calmSpatial as TweenSpec<Float>).durationMillis > 0)
    assertNotEquals(expressiveSpatial, calmSpatial)

    val expEffects = expressive.effectsSpec<Float>() as TweenSpec<Float>
    val expEnter = expressive.pageEnterSpec<Float>() as TweenSpec<Float>
    val expExit = expressive.pageExitSpec<Float>() as TweenSpec<Float>
    assertTrue(expEffects.durationMillis > 0)
    assertTrue(expEnter.durationMillis > 0)
    assertTrue(expExit.durationMillis > 0)
    assertTrue((calm.effectsSpec<Float>() as TweenSpec<Float>).durationMillis > 0)
    assertTrue((calm.pageEnterSpec<Float>() as TweenSpec<Float>).durationMillis > 0)
  }

  @Test
  fun t1_f01_buttonsExposeMinimum48dpTouchTargetsAndClick() {
    var primaryClicks = 0
    var outlinedClicks = 0
    var splitLeadingClicks = 0
    var splitMenuClicks = 0

    composeRule.setContent {
      E2eThemedSurface {
        Column(modifier = Modifier.padding(16.dp)) {
          ExpressivePrimaryButton(
            text = "Primary Action",
            onClick = { primaryClicks++ },
            icon = Icons.Outlined.AutoAwesome,
            modifier = Modifier.testTag("t1_primary_btn"),
          )
          ExpressiveOutlinedPillButton(
            text = "Outlined Action",
            onClick = { outlinedClicks++ },
            icon = Icons.Outlined.MovieCreation,
            modifier = Modifier.testTag("t1_outlined_btn"),
          )
          ExpressiveSplitActionButton(
            primaryLabel = "Generate",
            primaryIcon = Icons.Outlined.AutoAwesome,
            onPrimaryClick = { splitLeadingClicks++ },
            menuItems = listOf("Preset A" to { splitMenuClicks++ }),
            primaryTestTag = "t1_split_btn",
          )
        }
      }
    }

    composeRule.onNodeWithTag("t1_primary_btn")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .performClick()
    composeRule.onNodeWithTag("t1_outlined_btn")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .performClick()
    val splitNode = composeRule.onNodeWithTag("t1_split_btn")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(40.dp)
    val splitTouchHeightDp = with(composeRule.density) {
      splitNode.fetchSemanticsNode().touchBoundsInRoot.height.toDp()
    }
    assertTrue(
      "Expected ExpressiveSplitActionButton touch target height >= 48.dp, got $splitTouchHeightDp",
      splitTouchHeightDp >= 48.dp,
    )
    splitNode.performClick()

    composeRule.onNodeWithContentDescription("More Generate options")
      .assertIsDisplayed()
      .performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Preset A").assertIsDisplayed().performClick()

    assertEquals(1, primaryClicks)
    assertEquals(1, outlinedClicks)
    assertEquals(1, splitLeadingClicks)
    assertEquals(1, splitMenuClicks)
  }

  @Test
  fun t1_f01_buttonGroupSelectorUsesLabelLargeAndSelectsOption() {
    val options = listOf("System", "Ming 3.0", "Qwen3")
    var selectedOption by mutableStateOf(options[0])

    composeRule.setContent {
      E2eThemedSurface {
        ExpressiveButtonGroupSelector(
          options = options,
          selectedOption = selectedOption,
          labelProvider = { it },
          onSelect = { selectedOption = it },
          testTagPrefix = "t1_selector",
        )
      }
    }

    assertEquals(BodyFontFamily, ClipStudioTypography.labelLarge.fontFamily)

    val radioMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
    composeRule.onNodeWithTag("t1_selector_0")
      .assertIsDisplayed()
      .assert(radioMatcher)
      .assertHeightIsAtLeast(48.dp)
      .assertIsOn()
    composeRule.onNodeWithTag("t1_selector_1")
      .assertIsDisplayed()
      .assert(radioMatcher)
      .assertHeightIsAtLeast(48.dp)
      .assertIsOff()
    composeRule.onNodeWithTag("t1_selector_2")
      .assertIsDisplayed()
      .assert(radioMatcher)
      .assertHeightIsAtLeast(48.dp)
      .assertIsOff()

    val layoutResults = mutableListOf<TextLayoutResult>()
    composeRule.onNodeWithTag("t1_selector_1")
      .fetchSemanticsNode()
      .config[SemanticsActions.GetTextLayoutResult]
      .action
      ?.invoke(layoutResults)
    assertTrue(layoutResults.isNotEmpty())
    assertEquals(BodyFontFamily, layoutResults.first().layoutInput.style.fontFamily)

    composeRule.onNodeWithTag("t1_selector_1").performClick()
    composeRule.waitForIdle()

    assertEquals("Ming 3.0", selectedOption)
    composeRule.onNodeWithTag("t1_selector_0").assertIsOff()
    composeRule.onNodeWithTag("t1_selector_1").assertIsOn()
  }

  @Test
  fun t1_f01_conformityPrimitivesRenderAllBannerSeveritiesAndBars() {
    val msg = FeedbackBannerMessage(
      text = "Sync complete",
      severity = BannerSeverity.SUCCESS,
      actionLabel = "Open",
      isDismissible = true,
    )
    val decoded = Json.decodeFromString(
      FeedbackBannerMessage.serializer(),
      Json.encodeToString(FeedbackBannerMessage.serializer(), msg),
    )
    assertEquals(msg, decoded)

    var backClicks = 0
    var actionClicks = 0
    var dismissClicks = 0
    var emptyPrimaryClicks = 0
    var emptySecondaryClicks = 0
    var asyncCancelClicks = 0
    var responsivePrimaryClicks = 0
    var responsiveSecondaryClicks = 0

    composeRule.setContent {
      E2eThemedSurface {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        ) {
          StudioTopBar(
            title = "Studio Top Header",
            subtitle = "Top subtitle copy",
            trailing = { StatusPill(text = "Ready", accentColor = StudioSuccess) },
          )
          StudioDetailTopBar(
            title = "Detail Studio Header",
            subtitle = "Detail subtitle",
            onBack = { backClicks++ },
            backTestTag = "t1_detail_back",
            trailing = { StatusPill(text = "Live", accentColor = StudioInfo) },
          )
          BannerSeverity.entries.forEach { severity ->
            StudioFeedbackBanner(
              message = FeedbackBannerMessage(
                text = "Banner ${severity.name}",
                severity = severity,
                actionLabel = "Fix ${severity.name}",
                isDismissible = true,
              ),
              onAction = { actionClicks++ },
              onDismiss = { dismissClicks++ },
              testTag = "t1_banner_${severity.name.lowercase()}",
            )
          }
          StudioEmptyStateCard(
            icon = Icons.Outlined.MovieCreation,
            title = "Empty Queue",
            subtitle = "Nothing queued yet",
            primaryActionLabel = "Create Clip",
            onPrimaryAction = { emptyPrimaryClicks++ },
            primaryTestTag = "t1_empty_primary",
            secondaryActionLabel = "Clear Filter",
            onSecondaryAction = { emptySecondaryClicks++ },
            secondaryTestTag = "t1_empty_secondary",
          )
          StudioAsyncTaskRow(
            title = "Downloading Model",
            detail = "250 / 585 MB",
            progressFraction = 0.42f,
            onCancel = { asyncCancelClicks++ },
            cancelTestTag = "t1_async_cancel",
          )
          ResponsiveActionRow(
            primary = { mod ->
              ExpressivePrimaryButton(
                text = "Row Primary",
                onClick = { responsivePrimaryClicks++ },
                modifier = mod.testTag("t1_resp_primary"),
              )
            },
            secondary = { mod ->
              ExpressiveOutlinedPillButton(
                text = "Row Secondary",
                onClick = { responsiveSecondaryClicks++ },
                modifier = mod.testTag("t1_resp_secondary"),
              )
            },
          )
          StudioDisabledHintCaption(text = "Requires portrait photo first")
        }
      }
    }

    composeRule.onNodeWithText("Studio Top Header").assertIsDisplayed()
    composeRule.onNodeWithText("Detail Studio Header").assertIsDisplayed()
    composeRule.onNodeWithTag("t1_detail_back").performClick()

    BannerSeverity.entries.forEach { severity ->
      val tag = "t1_banner_${severity.name.lowercase()}"
      scrollUntilNodeExists(composeRule, hasTestTag(tag))
      composeRule.onNodeWithTag(tag).assertIsDisplayed()
      composeRule.onNodeWithTag("${tag}_action").performClick()
      composeRule.onNodeWithTag("${tag}_dismiss").performClick()
    }

    scrollUntilNodeExists(composeRule, hasTestTag("t1_empty_primary"))
    composeRule.onNodeWithText("Empty Queue").assertIsDisplayed()
    composeRule.onNodeWithTag("t1_empty_primary").performClick()
    composeRule.onNodeWithTag("t1_empty_secondary").performClick()

    scrollUntilNodeExists(composeRule, hasTestTag("t1_async_cancel"))
    composeRule.onNodeWithText("42%").assertIsDisplayed()
    composeRule.onNodeWithTag("t1_async_cancel").performClick()

    scrollUntilNodeExists(composeRule, hasTestTag("t1_resp_secondary"))
    composeRule.onNodeWithTag("t1_resp_primary").performClick()
    composeRule.onNodeWithTag("t1_resp_secondary").performClick()

    scrollUntilNodeExists(composeRule, androidx.compose.ui.test.hasText("Requires portrait photo first"))
    composeRule.onNodeWithText("Requires portrait photo first").assertIsDisplayed()

    assertEquals(1, backClicks)
    assertEquals(BannerSeverity.entries.size, actionClicks)
    assertEquals(BannerSeverity.entries.size, dismissClicks)
    assertEquals(1, emptyPrimaryClicks)
    assertEquals(1, emptySecondaryClicks)
    assertEquals(1, asyncCancelClicks)
    assertEquals(1, responsivePrimaryClicks)
    assertEquals(1, responsiveSecondaryClicks)
  }

  // ---- F02: Adaptive Navigation Shell & Pane Directives ----

  @Test
  fun t1_f02_paneDirectivePreventsVerticalSplitOnPhoneAndEnablesTwoPanesOnTablet() {
    val tallPhoneCfg = StudioWindowConfiguration.from(
      Configuration().apply {
        screenWidthDp = 412
        screenHeightDp = 915
        smallestScreenWidthDp = 412
        densityDpi = 420
      },
    )
    val tabletCfg = StudioWindowConfiguration.from(
      Configuration().apply {
        screenWidthDp = 960
        screenHeightDp = 1200
        smallestScreenWidthDp = 960
        densityDpi = 320
      },
    )
    assertFalse(tallPhoneCfg.isMediumOrWider)
    assertFalse(tallPhoneCfg.isExpandedDesktopOrTablet)
    assertTrue(tabletCfg.isMediumOrWider)
    assertTrue(tabletCfg.isExpandedDesktopOrTablet)

    val adaptivePhoneBase = PaneScaffoldDirective(
      maxHorizontalPartitions = 1,
      horizontalPartitionSpacerSize = 0.dp,
      maxVerticalPartitions = 2,
      verticalPartitionSpacerSize = 24.dp,
      defaultPanePreferredWidth = 360.dp,
      excludedBounds = emptyList(),
    )

    val phoneDirective = computeStudioPaneDirective(
      base = adaptivePhoneBase,
      isExpandedDesktopOrTablet = tallPhoneCfg.isExpandedDesktopOrTablet,
      isMediumOrWider = tallPhoneCfg.isMediumOrWider,
    )
    assertEquals(1, phoneDirective.maxHorizontalPartitions)
    assertEquals(1, phoneDirective.maxVerticalPartitions)

    val tabletDirective = computeStudioPaneDirective(
      base = adaptivePhoneBase,
      isExpandedDesktopOrTablet = tabletCfg.isExpandedDesktopOrTablet,
      isMediumOrWider = tabletCfg.isMediumOrWider,
    )
    assertTrue(tabletDirective.maxHorizontalPartitions >= 2)
    assertEquals(1, tabletDirective.maxVerticalPartitions)
  }

  @Test
  fun t1_f02_backStackControllerPushReplaceAndActiveTopLevelMapping() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library)
    val controller = ClipStudioBackStackController(stack)

    assertEquals(TopLevelDestination.LIBRARY, controller.activeTopLevel)

    controller.push(StudioNavKey.CloneStudio(1))
    assertEquals(TopLevelDestination.CLONES, controller.activeTopLevel)

    controller.push(StudioNavKey.Spark("Solar ferries"))
    assertEquals(TopLevelDestination.SPARK, controller.activeTopLevel)

    controller.push(StudioNavKey.SparkPreview)
    assertEquals(TopLevelDestination.SPARK, controller.activeTopLevel)

    controller.replaceTop(StudioNavKey.Editor("clip-1"))
    assertEquals(TopLevelDestination.LIBRARY, controller.activeTopLevel)
    assertFalse(stack.contains(StudioNavKey.SparkPreview))
    assertEquals(StudioNavKey.Editor("clip-1"), controller.current)

    controller.push(StudioNavKey.VoiceRecord("clip-1"))
    assertEquals(TopLevelDestination.LIBRARY, controller.activeTopLevel)

    controller.push(StudioNavKey.RenderQueue)
    assertEquals(TopLevelDestination.RENDER, controller.activeTopLevel)

    controller.push(StudioNavKey.Settings)
    assertEquals(TopLevelDestination.SETTINGS, controller.activeTopLevel)

    controller.push(StudioNavKey.ModelManager)
    assertEquals(TopLevelDestination.SETTINGS, controller.activeTopLevel)

    assertTrue(controller.popBack())
    assertEquals(StudioNavKey.Settings, controller.current)
  }

  @Test
  fun t1_f02_continueSparkToVoiceAndOpenSparkSetupCorrectStack() {
    val tabletStack = mutableListOf<NavKey>(StudioNavKey.Library)
    val tabletController = ClipStudioBackStackController(tabletStack)

    tabletController.openSpark(initialIdea = "Solar express bus", expandedWindow = true)
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Library,
        StudioNavKey.Spark("Solar express bus"),
        StudioNavKey.SparkPreview,
      ),
      tabletStack,
    )

    tabletController.continueSparkToVoice("clip-1")
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Library,
        StudioNavKey.Spark("Solar express bus"),
        StudioNavKey.VoiceRecord("clip-1"),
      ),
      tabletStack,
    )

    val phoneStack = mutableListOf<NavKey>(StudioNavKey.Library)
    val phoneController = ClipStudioBackStackController(phoneStack)
    phoneController.openSpark(initialIdea = "Microgrid launch", expandedWindow = false)
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Library,
        StudioNavKey.Spark("Microgrid launch"),
      ),
      phoneStack,
    )
    phoneController.continueSparkToVoice("clip-1")
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Library,
        StudioNavKey.Spark("Microgrid launch"),
        StudioNavKey.VoiceRecord("clip-1"),
      ),
      phoneStack,
    )
  }

  @Test
  fun t1_f02_studioNavKeyRoundTripsJsonSerializationForAll11Routes() {
    val json = Json
    val routes: List<StudioNavKey> = listOf(
      StudioNavKey.Library,
      StudioNavKey.Spark("Transit solar launch"),
      StudioNavKey.SparkPreview,
      StudioNavKey.Editor("clip-42"),
      StudioNavKey.VoiceRecord("clip-42"),
      StudioNavKey.AvatarPreview("clip-42"),
      StudioNavKey.BrollLibrary("clip-42"),
      StudioNavKey.RenderQueue,
      StudioNavKey.Settings,
      StudioNavKey.ModelManager,
      StudioNavKey.CloneStudio(initialTab = 1),
    )

    assertEquals(11, routes.map { it::class }.toSet().size)
    routes.forEach { key ->
      val encoded = json.encodeToString(StudioNavKey.serializer(), key)
      val decoded = json.decodeFromString(StudioNavKey.serializer(), encoded)
      assertEquals(key, decoded)
    }
  }

  @Test
  fun t1_f02_topLevelDestinationsExposeFiveCanonicalTabsAndStrings() {
    val entries = TopLevelDestination.entries
    assertEquals(
      listOf(
        TopLevelDestination.LIBRARY,
        TopLevelDestination.CLONES,
        TopLevelDestination.SPARK,
        TopLevelDestination.RENDER,
        TopLevelDestination.SETTINGS,
      ),
      entries,
    )
    assertEquals(
      listOf("Library", "Clones", "Spark", "Render", "Settings"),
      entries.map { it.label },
    )

    val expectedStrings = listOf(
      "nav_library" to "Library",
      "nav_clones" to "Clones",
      "nav_spark" to "Spark",
      "nav_render" to "Render",
      "nav_settings" to "Settings",
    )
    expectedStrings.forEach { (resName, expectedText) ->
      val resId = container.context.resources.getIdentifier(
        resName,
        "string",
        container.context.packageName,
      )
      assertTrue("Missing string resource R.string.$resName in :app", resId != 0)
      assertEquals(expectedText, container.context.getString(resId))
    }
  }

  // ---- F03: Library & Honest Studio Readiness ----

  @Test
  fun t1_f03_libraryViewModelSeedsStarterClipsAndPublishesUiState() {
    val vm = LibraryViewModel(
      clipRepository = container.clipRepository,
      modelRepository = container.modelRepository,
      llmEngine = container.llmEngine,
      creatorCloneStore = container.creatorCloneStore,
    )

    val state = awaitFlowStatePumpingMain(vm.uiState) {
      !it.isLoading && it.clips.size == 3
    }

    assertFalse(state.isLoading)
    assertEquals(3, state.filteredClips.size)
    assertEquals(
      StudioSeedCatalog.starterClips().map { it.id }.toSet(),
      state.clips.map { it.id }.toSet(),
    )
    val models = runSuspendingPumpingMain { container.modelRepository.observeModels().first() }
    assertEquals(4, models.size)
  }

  @Test
  fun t1_f03_librarySearchQueryFiltersByTitleIdeaAndDeskTag() {
    val vm = LibraryViewModel(
      clipRepository = container.clipRepository,
      modelRepository = container.modelRepository,
      llmEngine = container.llmEngine,
      creatorCloneStore = container.creatorCloneStore,
    )
    awaitFlowStatePumpingMain(vm.uiState) { !it.isLoading && it.clips.size == 3 }

    vm.onIntent(LibraryIntent.UpdateSearch("Solar"))
    val byTitle = awaitFlowStatePumpingMain(vm.uiState) { it.searchQuery == "Solar" }
    assertEquals(listOf("clip-metro-solar"), byTitle.filteredClips.map { it.id })

    vm.onIntent(LibraryIntent.UpdateSearch("TECH BRIEF"))
    val byDesk = awaitFlowStatePumpingMain(vm.uiState) { it.searchQuery == "TECH BRIEF" }
    assertEquals(listOf("clip-ondevice-ai"), byDesk.filteredClips.map { it.id })

    vm.onIntent(LibraryIntent.UpdateSearch("parking lots"))
    val byIdea = awaitFlowStatePumpingMain(vm.uiState) { it.searchQuery == "parking lots" }
    assertEquals(listOf("clip-night-markets"), byIdea.filteredClips.map { it.id })

    vm.onIntent(LibraryIntent.UpdateSearch(""))
    val cleared = awaitFlowStatePumpingMain(vm.uiState) { it.searchQuery.isEmpty() }
    assertEquals(3, cleared.filteredClips.size)
  }

  @Test
  fun t1_f03_libraryStatusFilterIsolatesMatchingClipStatus() {
    val vm = LibraryViewModel(
      clipRepository = container.clipRepository,
      modelRepository = container.modelRepository,
      llmEngine = container.llmEngine,
      creatorCloneStore = container.creatorCloneStore,
    )
    awaitFlowStatePumpingMain(vm.uiState) { !it.isLoading && it.clips.size == 3 }

    val renderedClip = ClipProject(
      id = "clip-rendered-1",
      title = "Rendered Hydrofoil Report",
      ideaPrompt = "Electric ferries launch across bay",
      deskTag = "TRANSIT",
      status = ClipStatus.RENDERED,
      beats = StudioSeedCatalog.starterClips().first().beats.map { it.copy(clipId = "clip-rendered-1") },
    )
    runSuspendingPumpingMain { container.clipRepository.saveClip(renderedClip) }
    awaitFlowStatePumpingMain(vm.uiState) { it.clips.any { c -> c.id == renderedClip.id } }

    vm.onIntent(LibraryIntent.SelectStatusFilter(ClipStatus.RENDERED))
    val filtered = awaitFlowStatePumpingMain(vm.uiState) { it.selectedStatus == ClipStatus.RENDERED }
    assertTrue(filtered.filteredClips.isNotEmpty())
    assertTrue(filtered.filteredClips.all { it.status == ClipStatus.RENDERED })
    assertEquals(listOf("clip-rendered-1"), filtered.filteredClips.map { it.id })

    vm.onIntent(LibraryIntent.SelectStatusFilter(null))
    val restored = awaitFlowStatePumpingMain(vm.uiState) { it.selectedStatus == null }
    assertEquals(4, restored.filteredClips.size)
  }

  @Test
  fun t1_f03_libraryDeleteClipRemovesFromRepositoryAndUiState() {
    val vm = LibraryViewModel(
      clipRepository = container.clipRepository,
      modelRepository = container.modelRepository,
      llmEngine = container.llmEngine,
      creatorCloneStore = container.creatorCloneStore,
    )
    awaitFlowStatePumpingMain(vm.uiState) { !it.isLoading && it.clips.size == 3 }

    vm.onIntent(LibraryIntent.DeleteClip("clip-ondevice-ai"))
    val after = awaitFlowStatePumpingMain(vm.uiState) { state ->
      state.clips.none { it.id == "clip-ondevice-ai" }
    }

    assertEquals(2, after.clips.size)
    assertNull(runSuspendingPumpingMain { container.clipRepository.getClip("clip-ondevice-ai") })
  }

  @Test
  fun t1_f03_libraryScreenContentRendersCardsModelBadgeCloneBannerAndFab() {
    val clips = StudioSeedCatalog.starterClips()
    var openedClipId: String? = null
    var newSparkTriggered = false
    var modelManagerOpened = false
    var cloneStudioOpened = false

    composeRule.setContent {
      E2eThemedSurface {
        LibraryScreenContent(
          uiState = LibraryUiState(
            clips = clips,
            llmEngineState = LlmEngineState(
              isReady = true,
              mode = LlmEngineMode.LITERT_ON_DEVICE,
              backend = LlmBackend.GPU,
              activeModelName = "Qwen3 0.6B",
            ),
            isLoading = false,
            hasVoiceClone = true,
            hasVideoClone = true,
          ),
          onOpenClip = { openedClipId = it },
          onNewSpark = { newSparkTriggered = true },
          onOpenModelManager = { modelManagerOpened = true },
          onSearchChange = {},
          onStatusFilterSelect = {},
          onDeleteClip = {},
          onOpenCloneStudio = { cloneStudioOpened = true },
        )
      }
    }

    composeRule.onNodeWithTag("home_spark_input").assertIsDisplayed()
    composeRule.onNodeWithTag("header_new_spark_button").assertIsDisplayed().performClick()
    assertTrue(
      "Unified Home must not render deleted FAB or status badges",
      composeRule.onAllNodesWithTag("library_spark_fab").fetchSemanticsNodes().isEmpty(),
    )

    scrollUntilNodeExists(composeRule, hasTestTag("clip_card_${clips.first().id}"))
    composeRule.onNodeWithTag("clip_card_${clips.first().id}").assertIsDisplayed().performClick()

    assertTrue(newSparkTriggered)
    assertEquals(clips.first().id, openedClipId)
  }

  // ---- F04: Spark Story & Live Preview ----

  @Test
  fun t1_f04_sparkViewModelGeneratesFourBeatsFromIdea() {
    val draftStore = SparkDraftStore()
    val vm = SparkViewModel(
      llmEngine = container.llmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = draftStore,
    )

    vm.onIntent(SparkIntent.UpdateIdea("City metro shifts evening rush rail to solar battery depots"))
    vm.onIntent(SparkIntent.UpdateDeskTag("TECH BRIEF"))
    vm.onIntent(SparkIntent.GenerateBeats)

    val generated = awaitFlowStatePumpingMain(vm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }

    assertFalse(generated.isGeneratingBeats)
    assertEquals("TECH BRIEF", generated.deskTag)
    assertEquals(4, generated.beats.size)
    assertEquals(
      listOf(BeatRole.HOOK, BeatRole.CONTEXT, BeatRole.PROOF, BeatRole.TAKEAWAY),
      generated.beats.map { it.role },
    )
    assertTrue(
      generated.beats.all {
        it.headline.isNotBlank() && it.narration.isNotBlank() && it.visualCue.isNotBlank()
      },
    )
  }

  @Test
  fun t1_f04_sparkViewModelEditsAndReordersBeatsCleanly() {
    val draftStore = SparkDraftStore()
    val vm = SparkViewModel(
      llmEngine = container.llmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = draftStore,
    )

    vm.onIntent(SparkIntent.UpdateIdea("Harbor electric ferries launch downtown commuter route"))
    vm.onIntent(SparkIntent.GenerateBeats)
    val initial = awaitFlowStatePumpingMain(vm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }

    val targetBeat = initial.beats[0]
    vm.onIntent(SparkIntent.EditBeatHeadline(targetBeat.id, "Zero-Emission Crossing"))
    vm.onIntent(SparkIntent.EditBeatNarration(targetBeat.id, "Electric ferries depart every fifteen minutes."))
    vm.onIntent(SparkIntent.EditBeatVisualCue(targetBeat.id, "Aerial harbor shot at sunrise"))
    vm.onIntent(SparkIntent.MoveBeat(fromIndex = 0, toIndex = 2))

    val updated = awaitFlowStatePumpingMain(vm.uiState) {
      it.beats.getOrNull(2)?.id == targetBeat.id
    }

    assertEquals(listOf(0, 1, 2, 3), updated.beats.map { it.orderIndex })
    val moved = updated.beats[2]
    assertEquals(targetBeat.id, moved.id)
    assertEquals("Zero-Emission Crossing", moved.headline)
    assertEquals("Electric ferries depart every fifteen minutes.", moved.narration)
    assertEquals("Aerial harbor shot at sunrise", moved.visualCue)
  }

  @Test
  fun t1_f04_sparkViewModelRewritesSingleBeatByTone() {
    val draftStore = SparkDraftStore()
    val vm = SparkViewModel(
      llmEngine = container.llmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = draftStore,
    )

    vm.onIntent(SparkIntent.UpdateIdea("Neighborhood solar microgrids power community clinics"))
    vm.onIntent(SparkIntent.GenerateBeats)
    val generated = awaitFlowStatePumpingMain(vm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }

    val beat0 = generated.beats.first()
    val originalNarration = beat0.narration

    vm.onIntent(SparkIntent.RewriteBeat(beat0.id, RewriteTone.PUNCHIER))

    val rewritten = awaitFlowStatePumpingMain(vm.uiState, timeoutMs = 10_000L) { state ->
      state.rewritingBeatIds.isEmpty() &&
        state.queuedRewriteBeatIds.isEmpty() &&
        state.beats.first().narration != originalNarration
    }

    assertTrue(rewritten.rewritingBeatIds.isEmpty())
    assertTrue(rewritten.beats.first().narration.isNotBlank())
    assertNotEquals(originalNarration, rewritten.beats.first().narration)
  }

  @Test
  fun t1_f04_sparkDraftStorePublishesUpdatesToSparkLivePreviewContent() {
    val draftStore = SparkDraftStore()
    val sparkVm = SparkViewModel(
      llmEngine = container.llmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = draftStore,
    )
    val previewVm = SparkPreviewViewModel(draftStore)

    sparkVm.onIntent(SparkIntent.UpdateIdea("Municipal buses adopt overnight solar depot charging"))
    sparkVm.onIntent(SparkIntent.GenerateBeats)
    awaitFlowStatePumpingMain(sparkVm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }
    val publishedState = awaitFlowStatePumpingMain(previewVm.uiState) { it.beats.size == 4 }

    composeRule.setContent {
      E2eThemedSurface {
        SparkLivePreviewContent(
          uiState = publishedState,
          onBack = {},
          onContinueToVoice = {},
        )
      }
    }

    composeRule.onNodeWithTag("spark_live_preview_pane").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("spark_preview_beat_chip_3"))
    (0..3).forEach { idx ->
      composeRule.onNodeWithTag("spark_preview_beat_chip_$idx").assertIsDisplayed()
    }

    composeRule.onNodeWithTag("spark_preview_beat_chip_2").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText(publishedState.beats[2].narration).assertIsDisplayed()
  }

  @Test
  fun t1_f04_sparkScreenContentRendersDeskTagsBeatsRewriteChipsAndCtas() {
    val clip = StudioSeedCatalog.starterClips().first()
    val recordedIntents = mutableListOf<SparkIntent>()

    composeRule.setContent {
      E2eThemedSurface {
        SparkScreenContent(
          uiState = SparkUiState(
            draftClipId = clip.id,
            ideaInput = clip.ideaPrompt,
            deskTag = "TECH BRIEF",
            clipTitle = clip.title,
            beats = clip.beats,
            engineState = LlmEngineState(
              isReady = true,
              mode = LlmEngineMode.LITERT_ON_DEVICE,
              backend = LlmBackend.GPU,
              tokensPerSecond = 34.0f,
            ),
          ),
          onIntent = { recordedIntents += it },
          onOpenModelManager = {},
          onOpenPreview = {},
        )
      }
    }

    composeRule.onNodeWithTag("spark_idea_input").assertIsDisplayed()
    (0..3).forEach { idx ->
      scrollUntilNodeExists(composeRule, hasTestTag("spark_beat_card_$idx"))
      composeRule.onNodeWithTag("spark_beat_card_$idx").assertIsDisplayed()
    }

    scrollUntilNodeExists(composeRule, hasTestTag("rewrite_beat_0_more_formal"))
    RewriteTone.entries.forEach { tone ->
      composeRule.onNodeWithTag("rewrite_beat_0_${tone.name.lowercase()}").assertIsDisplayed()
    }
    composeRule.onNodeWithTag("rewrite_beat_0_punchier").performClick()

    scrollUntilNodeExists(composeRule, hasTestTag("spark_to_voice_button"))
    composeRule.onNodeWithTag("spark_to_editor_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("spark_to_voice_button").assertIsDisplayed().performClick()

    assertTrue(recordedIntents.any { it is SparkIntent.RewriteBeat && it.tone == RewriteTone.PUNCHIER })
    assertTrue(SparkIntent.SaveAndOpenEditor in recordedIntents)
    assertTrue(SparkIntent.SaveAndRecordVoice in recordedIntents)
  }
}
