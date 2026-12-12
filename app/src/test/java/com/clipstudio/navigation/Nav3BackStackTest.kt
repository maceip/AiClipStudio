package com.clipstudio.navigation

import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.clipstudio.core.model.StudioNavKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Nav3BackStackTest {

  @Test
  fun pushDeduplicatesConsecutiveIdenticalKeys() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library)
    val controller = ClipStudioBackStackController(stack)

    controller.push(StudioNavKey.Editor("clip-1"))
    controller.push(StudioNavKey.Editor("clip-1"))

    assertEquals(2, controller.size)
    assertEquals(StudioNavKey.Editor("clip-1"), controller.current)
  }

  @Test
  fun supportingPaneStackPopsCleanlyBackToEditorAndLibrary() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library)
    val controller = ClipStudioBackStackController(stack)

    controller.push(StudioNavKey.Editor("clip-1"))
    controller.push(StudioNavKey.AvatarPreview("clip-1"))
    assertEquals(3, controller.size)
    assertEquals(TopLevelDestination.LIBRARY, controller.activeTopLevel)

    assertTrue(controller.popBack())
    assertEquals(StudioNavKey.Editor("clip-1"), controller.current)

    assertTrue(controller.popBack())
    assertEquals(StudioNavKey.Library, controller.current)

    // Never pops below root Library destination
    assertFalse(controller.popBack())
    assertEquals(1, controller.size)
  }

  @Test
  fun switchTopLevelPreservesLibraryRootAndTracksActiveTab() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library)
    val controller = ClipStudioBackStackController(stack)

    controller.switchTopLevel(StudioNavKey.CloneStudio(0))
    assertEquals(2, controller.size)
    assertEquals(TopLevelDestination.CLONES, controller.activeTopLevel)

    controller.switchTopLevel(StudioNavKey.CloneStudio(1))
    assertEquals(2, controller.size)
    assertEquals(TopLevelDestination.CLONES, controller.activeTopLevel)

    controller.switchTopLevel(StudioNavKey.Settings)
    assertEquals(2, controller.size)
    assertEquals(StudioNavKey.Library, stack.first())
    assertEquals(TopLevelDestination.SETTINGS, controller.activeTopLevel)

    controller.push(StudioNavKey.ModelManager)
    assertEquals(TopLevelDestination.SETTINGS, controller.activeTopLevel)

    controller.switchTopLevel(StudioNavKey.RenderQueue)
    assertEquals(2, controller.size)
    assertEquals(TopLevelDestination.RENDER, controller.activeTopLevel)

    controller.switchTopLevel(StudioNavKey.Library)
    assertEquals(1, controller.size)
    assertEquals(StudioNavKey.Library, controller.current)
  }

  @Test
  fun tallPortraitPhoneNeverSplitsPanesVertically() {
    // Reproduces Pixel Pro XL (412x915dp) where Material3 Adaptive defaults maxVerticalPartitions = 2
    val tallPhoneDirective = PaneScaffoldDirective(
      maxHorizontalPartitions = 1,
      horizontalPartitionSpacerSize = 0.dp,
      maxVerticalPartitions = 2,
      verticalPartitionSpacerSize = 24.dp,
      defaultPanePreferredWidth = 360.dp,
      excludedBounds = emptyList(),
    )
    val resolvedPhone = computeStudioPaneDirective(
      base = tallPhoneDirective,
      isExpandedDesktopOrTablet = false,
      isMediumOrWider = false,
    )
    assertEquals(1, resolvedPhone.maxHorizontalPartitions)
    assertEquals(1, resolvedPhone.maxVerticalPartitions)

    val resolvedTablet = computeStudioPaneDirective(
      base = tallPhoneDirective,
      isExpandedDesktopOrTablet = true,
      isMediumOrWider = true,
    )
    assertEquals(2, resolvedTablet.maxHorizontalPartitions)
    assertEquals(1, resolvedTablet.maxVerticalPartitions)
  }

  @Test
  fun replaceTopSwapsSparkForEditorWithoutKeepingDraftScreen() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library)
    val controller = ClipStudioBackStackController(stack)

    controller.push(StudioNavKey.Spark("Solar ferries launch"))
    controller.replaceTop(StudioNavKey.Editor("clip-new"))

    assertEquals(listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Editor("clip-new")), stack)
  }

  @Test
  fun expandedWindowPairsSparkWithLivePreviewSupportingPaneAndContinueToVoiceKeepsSpark() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library)
    val controller = ClipStudioBackStackController(stack)

    controller.openSpark(initialIdea = "Solar ferries launch", expandedWindow = true)
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Library,
        StudioNavKey.Spark("Solar ferries launch"),
        StudioNavKey.SparkPreview,
      ),
      stack,
    )
    assertEquals(TopLevelDestination.SPARK, controller.activeTopLevel)

    controller.continueSparkToVoice("clip-42")
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Library,
        StudioNavKey.Spark("Solar ferries launch"),
        StudioNavKey.VoiceRecord("clip-42"),
      ),
      stack,
    )

    // Predictive back from Voice returns cleanly to Spark with its state intact
    assertTrue(controller.popBack())
    assertEquals(StudioNavKey.Spark("Solar ferries launch"), controller.current)
  }

  @Test
  fun allStudioNavKeysRoundTripViaKotlinxSerialization() {
    val json = Json
    val keys: List<StudioNavKey> = listOf(
      StudioNavKey.Library,
      StudioNavKey.CloneStudio(0),
      StudioNavKey.CloneStudio(1),
      StudioNavKey.Spark("City rail solar"),
      StudioNavKey.SparkPreview,
      StudioNavKey.Editor("clip-1"),
      StudioNavKey.VoiceRecord("clip-1"),
      StudioNavKey.AvatarPreview("clip-1"),
      StudioNavKey.BrollLibrary("clip-1"),
      StudioNavKey.RenderQueue,
      StudioNavKey.Settings,
      StudioNavKey.ModelManager,
    )

    keys.forEach { key ->
      val encoded = json.encodeToString(StudioNavKey.serializer(), key)
      val decoded = json.decodeFromString(StudioNavKey.serializer(), encoded)
      assertEquals(key, decoded)
    }
  }

  @Test
  fun compactPhoneHidesNavigationSuiteOnAllSixSubScreensAndShowsOnAllFiveTopLevelTabs() {
    val topLevelKeys: List<StudioNavKey> = listOf(
      StudioNavKey.Library,
      StudioNavKey.CloneStudio(0),
      StudioNavKey.Spark("Solar ferries"),
      StudioNavKey.RenderQueue,
      StudioNavKey.Settings,
    )
    val subScreenKeys: List<StudioNavKey> = listOf(
      StudioNavKey.SparkPreview,
      StudioNavKey.Editor("clip-1"),
      StudioNavKey.VoiceRecord("clip-1"),
      StudioNavKey.AvatarPreview("clip-1"),
      StudioNavKey.BrollLibrary("clip-1"),
      StudioNavKey.ModelManager,
    )

    topLevelKeys.forEach { key ->
      assertFalse("Top-level $key should not be classified as sub-screen", isSubScreenKey(key))
      assertFalse("Top-level $key must show nav bar on phone", shouldHideNavigationSuite(key, isExpandedDesktopOrTablet = false))
      assertFalse("Top-level $key must show rail on tablet", shouldHideNavigationSuite(key, isExpandedDesktopOrTablet = true))
    }

    subScreenKeys.forEach { key ->
      assertTrue("Sub-screen $key must be classified as sub-screen", isSubScreenKey(key))
      assertTrue("Sub-screen $key must hide bottom bar on phone (<840dp)", shouldHideNavigationSuite(key, isExpandedDesktopOrTablet = false))
      assertFalse("Sub-screen $key keeps NavigationRail on tablet (>=840dp)", shouldHideNavigationSuite(key, isExpandedDesktopOrTablet = true))
    }
  }

  @Test
  fun tabletSettingsModelManagerSuppressesDuplicatePushAndCollapsesOnUnfold() {
    val tabletStack = mutableListOf<NavKey>(StudioNavKey.Library, StudioNavKey.Settings)
    val tabletController = ClipStudioBackStackController(tabletStack)

    tabletController.openModelManagerFromSettings(expandedWindow = true)
    assertEquals(listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Settings), tabletStack)

    val phoneStack = mutableListOf<NavKey>(StudioNavKey.Library, StudioNavKey.Settings)
    val phoneController = ClipStudioBackStackController(phoneStack)

    phoneController.openModelManagerFromSettings(expandedWindow = false)
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Settings, StudioNavKey.ModelManager),
      phoneStack,
    )

    // Unfolding from phone Settings->ModelManager to >=840dp collapses duplicate ModelManager detail push
    phoneController.collapseDuplicateTabletModelManager(expandedWindow = true)
    assertEquals(listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Settings), phoneStack)

    // Library -> ModelManager is NOT preceded by Settings, so unfolding preserves it
    val libraryModelStack = mutableListOf<NavKey>(StudioNavKey.Library, StudioNavKey.ModelManager)
    val libraryModelController = ClipStudioBackStackController(libraryModelStack)
    libraryModelController.collapseDuplicateTabletModelManager(expandedWindow = true)
    assertEquals(listOf<NavKey>(StudioNavKey.Library, StudioNavKey.ModelManager), libraryModelStack)
  }

  @Test
  fun switchTopLevelNoOpsWhenAlreadyAtExactTargetRootStack() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark("Solar rail"))
    val controller = ClipStudioBackStackController(stack)

    // Re-tapping Spark while already at [Library, Spark(...)] preserves the parameterized Spark key
    controller.switchTopLevel(StudioNavKey.Spark(), expandedWindow = false)
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark("Solar rail")),
      stack,
    )

    // Leaving Spark -> VoiceRecord and then tapping Spark tab resets cleanly back to Spark root
    controller.continueSparkToVoice("clip-42")
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark("Solar rail"), StudioNavKey.VoiceRecord("clip-42")),
      stack,
    )
    controller.switchTopLevel(StudioNavKey.Spark(), expandedWindow = false)
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark()),
      stack,
    )
  }
}
