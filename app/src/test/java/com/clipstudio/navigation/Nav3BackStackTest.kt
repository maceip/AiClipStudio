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

/**
 * The back-stack state machine behind the detached three-tab dock.
 *
 * The controller keeps one stack per root tab, pops exactly one caller, and never lets a
 * re-tapped tab silently reset a draft.
 */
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
    assertEquals(StudioRootTab.SPARK, controller.tabFor(controller.current))

    assertTrue(controller.popBack())
    assertEquals(StudioNavKey.Editor("clip-1"), controller.current)

    assertTrue(controller.popBack())
    assertEquals(StudioNavKey.Library, controller.current)

    // Never pops below root Library destination
    assertFalse(controller.popBack())
    assertEquals(1, controller.size)
  }

  @Test
  fun switchTabRestoresEachTabRootAndKeepsItsOwnStack() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library)
    val controller = ClipStudioBackStackController(stack)

    assertEquals(StudioRootTab.SPARK, controller.activeTab)
    assertEquals(listOf<NavKey>(StudioNavKey.Library), controller.rootStackFor(StudioRootTab.SPARK))

    controller.switchTab(StudioRootTab.CLONES)
    assertEquals(StudioRootTab.CLONES, controller.activeTab)
    assertEquals(listOf<NavKey>(StudioNavKey.CloneStudio()), controller.snapshot())

    controller.switchTab(StudioRootTab.RENDER)
    assertEquals(StudioRootTab.RENDER, controller.activeTab)
    assertEquals(listOf<NavKey>(StudioNavKey.RenderQueue), controller.snapshot())

    controller.switchTab(StudioRootTab.SPARK)
    assertEquals(StudioRootTab.SPARK, controller.activeTab)
    assertEquals(listOf<NavKey>(StudioNavKey.Library), controller.snapshot())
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

    controller.push(StudioNavKey.Spark)
    controller.replaceTop(StudioNavKey.Editor("clip-new"))

    assertEquals(listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Editor("clip-new")), stack)
  }

  @Test
  fun sparkPreviewPairsWithSparkAndVoiceRecordKeepsSpark() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library)
    val controller = ClipStudioBackStackController(stack)

    controller.push(StudioNavKey.Spark)
    controller.push(StudioNavKey.SparkPreview)
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark, StudioNavKey.SparkPreview),
      stack,
    )
    assertEquals(StudioRootTab.SPARK, controller.tabFor(controller.current))

    controller.push(StudioNavKey.VoiceRecord("clip-42"))
    assertEquals(
      listOf<NavKey>(
        StudioNavKey.Library,
        StudioNavKey.Spark,
        StudioNavKey.SparkPreview,
        StudioNavKey.VoiceRecord("clip-42"),
      ),
      stack,
    )

    // Predictive back from Voice returns cleanly to Spark with its state intact
    assertTrue(controller.popBack())
    assertEquals(StudioNavKey.SparkPreview, controller.current)
    assertTrue(controller.popBack())
    assertEquals(StudioNavKey.Spark, controller.current)
  }

  @Test
  fun allStudioNavKeysRoundTripViaKotlinxSerialization() {
    val json = Json
    val keys: List<StudioNavKey> = listOf(
      StudioNavKey.Library,
      StudioNavKey.CloneStudio(0),
      StudioNavKey.CloneStudio(1),
      StudioNavKey.Spark,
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
  fun compactPhoneHidesNavigationSuiteOnSubScreensAndShowsOnTheThreeRootTabs() {
    val rootTabKeys: List<StudioNavKey> = listOf(
      StudioNavKey.Library,
      StudioNavKey.CloneStudio(0),
      StudioNavKey.Spark,
      StudioNavKey.RenderQueue,
    )
    val subScreenKeys: List<StudioNavKey> = listOf(
      StudioNavKey.SparkPreview,
      StudioNavKey.Editor("clip-1"),
      StudioNavKey.VoiceRecord("clip-1"),
      StudioNavKey.AvatarPreview("clip-1"),
      StudioNavKey.BrollLibrary("clip-1"),
      StudioNavKey.ModelManager,
      StudioNavKey.Settings,
    )

    rootTabKeys.forEach { key ->
      assertFalse("Root tab $key should not be classified as sub-screen", isSubScreenKey(key))
      assertFalse("Root tab $key must show nav bar on phone", shouldHideNavigationSuite(key, isExpandedDesktopOrTablet = false))
      assertFalse("Root tab $key must show rail on tablet", shouldHideNavigationSuite(key, isExpandedDesktopOrTablet = true))
    }

    subScreenKeys.forEach { key ->
      assertTrue("Sub-screen $key must be classified as sub-screen", isSubScreenKey(key))
      assertTrue("Sub-screen $key must hide bottom bar on phone (<840dp)", shouldHideNavigationSuite(key, isExpandedDesktopOrTablet = false))
      assertFalse("Sub-screen $key keeps NavigationRail on tablet (>=840dp)", shouldHideNavigationSuite(key, isExpandedDesktopOrTablet = true))
    }
  }

  @Test
  fun settingsIsASubScreenAndModelManagerOpensOnTopOfIt() {
    val phoneStack = mutableListOf<NavKey>(StudioNavKey.Library)
    val phoneController = ClipStudioBackStackController(phoneStack)

    phoneController.push(StudioNavKey.Settings)
    phoneController.push(StudioNavKey.ModelManager)
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Settings, StudioNavKey.ModelManager),
      phoneStack,
    )

    assertTrue(phoneController.canPopCaller)
    assertTrue(phoneController.popBack())
    assertEquals(StudioNavKey.Settings, phoneController.current)
  }

  @Test
  fun switchTabNoOpsWhenAlreadyAtTheActiveTab() {
    val stack = mutableListOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark)
    val controller = ClipStudioBackStackController(stack)

    // Re-tapping Spark while already on the Spark tab preserves the stack
    controller.switchTab(StudioRootTab.SPARK)
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark),
      stack,
    )

    // Leaving Spark -> VoiceRecord and then tapping the Spark tab restores the saved Spark stack
    controller.push(StudioNavKey.VoiceRecord("clip-42"))
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark, StudioNavKey.VoiceRecord("clip-42")),
      stack,
    )
    controller.switchTab(StudioRootTab.CLONES)
    controller.switchTab(StudioRootTab.SPARK)
    assertEquals(
      listOf<NavKey>(StudioNavKey.Library, StudioNavKey.Spark, StudioNavKey.VoiceRecord("clip-42")),
      stack,
    )
  }
}
