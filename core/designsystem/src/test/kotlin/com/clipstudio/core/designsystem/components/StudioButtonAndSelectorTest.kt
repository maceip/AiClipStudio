package com.clipstudio.core.designsystem.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.clipstudio.core.designsystem.theme.BodyFontFamily
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioDangerLightText
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioInfoContainerDark
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioSuccessDarkText
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StudioButtonAndSelectorTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  @Config(qualifiers = "w480dp-h900dp-420dpi")
  fun selector_normalWidth_singleRowLabelLargeAndTags() {
    var selected by mutableStateOf("System")
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(420.dp)) {
          ExpressiveButtonGroupSelector(
            options = listOf("System", "Ming 3.0", "Qwen3"),
            selectedOption = selected,
            labelProvider = { it },
            onSelect = { selected = it },
            testTagPrefix = "opt",
          )
        }
      }
    }

    val b0 = composeRule.onNodeWithTag("opt_0")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
      .getUnclippedBoundsInRoot()
    composeRule.onNodeWithTag("opt_1")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
    val b2 = composeRule.onNodeWithTag("opt_2")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
      .getUnclippedBoundsInRoot()

    assertTrue("Options should be on a single horizontal row", abs(b0.top.value - b2.top.value) < 2f)

    listOf("System", "Ming 3.0", "Qwen3").forEach { label ->
      val textNode = composeRule.onNodeWithText(label, useUnmergedTree = true)
      val layout = textNode.fetchTextLayoutResult()
      assertEquals(BodyFontFamily, layout.layoutInput.style.fontFamily)
      // labelLarge now projects the action type from tokens.json: 16 sp.
      assertEquals(16.sp, layout.layoutInput.style.fontSize)
      assertTextNotClipped(label, layout)
    }

    composeRule.onNodeWithTag("opt_2").performClick()
    assertEquals("Qwen3", selected)
  }

  @Test
  @Config(qualifiers = "w360dp-h780dp-420dpi")
  fun selector_narrowWidth_wrapsIntoFlowRowWithoutClipping() {
    val options = listOf("System TTS", "Ming-3.0 0.5B", "Qwen3-TTS")
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(320.dp)) {
          ExpressiveButtonGroupSelector(
            options = options,
            selectedOption = options.first(),
            labelProvider = { it },
            onSelect = {},
            testTagPrefix = "tts",
          )
        }
      }
    }

    val b0 = composeRule.onNodeWithTag("tts_0")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    composeRule.onNodeWithTag("tts_1")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
    val b2 = composeRule.onNodeWithTag("tts_2")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue("Expected FlowRow wrapping on 320dp width", b2.top >= b0.bottom)
    options.forEach { label ->
      val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      assertTextNotClipped(label, layout)
    }
  }

  @Test
  @Config(qualifiers = "w480dp-h900dp-420dpi")
  fun selector_largeFontScale_wrapsIntoFlowRowWithoutClipping() {
    val options = listOf("System TTS", "Ming-3.0 0.5B", "Qwen3-TTS")
    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Box(modifier = Modifier.width(400.dp)) {
            ExpressiveButtonGroupSelector(
              options = options,
              selectedOption = options.first(),
              labelProvider = { it },
              onSelect = {},
              testTagPrefix = "tts",
            )
          }
        }
      }
    }

    val b0 = composeRule.onNodeWithTag("tts_0")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    composeRule.onNodeWithTag("tts_1")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
    val b2 = composeRule.onNodeWithTag("tts_2")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue("Expected FlowRow wrapping at fontScale=1.5f", b2.top >= b0.bottom)
    options.forEach { label ->
      val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      assertTextNotClipped(label, layout)
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h780dp-420dpi")
  fun selector_twoOptions_320dpAnd15FontScale_wrapsWithoutEllipsis() {
    val options = listOf("1. Voice Clone", "2. Video Clone")
    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Box(modifier = Modifier.width(320.dp)) {
            ExpressiveButtonGroupSelector(
              options = options,
              selectedOption = options.first(),
              labelProvider = { it },
              onSelect = {},
              testTagPrefix = "clone_mode",
            )
          }
        }
      }
    }

    val b0 = composeRule.onNodeWithTag("clone_mode_0")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    val b1 = composeRule.onNodeWithTag("clone_mode_1")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue("Expected 2-option selector to wrap at 320dp @ 1.5f", b1.top >= b0.bottom)
    options.forEach { label ->
      val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      assertTextNotClipped(label, layout)
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h780dp-420dpi")
  fun selector_threeOptions_360dpAnd129FontScale_wrapsWithoutEllipsis() {
    val options = listOf("System TTS", "Ming-3.0 0.5B", "Qwen3-TTS")
    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.29f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Box(modifier = Modifier.width(360.dp)) {
            ExpressiveButtonGroupSelector(
              options = options,
              selectedOption = options.first(),
              labelProvider = { it },
              onSelect = {},
              testTagPrefix = "tts_129",
            )
          }
        }
      }
    }

    val b0 = composeRule.onNodeWithTag("tts_129_0")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    composeRule.onNodeWithTag("tts_129_1")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
    val b2 = composeRule.onNodeWithTag("tts_129_2")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue("Expected 3-option selector to wrap at 360dp @ 1.29f", b2.top >= b0.bottom)
    options.forEach { label ->
      val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      assertTextNotClipped(label, layout)
    }
  }

  @Test
  @Config(qualifiers = "w480dp-h900dp-420dpi")
  fun selector_shortSpeedOptions_420dpAnd10FontScale_staysConnectedSingleRow() {
    val options = listOf("1x", "1.25x", "1.5x")
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(420.dp)) {
          ExpressiveButtonGroupSelector(
            options = options,
            selectedOption = options.first(),
            labelProvider = { it },
            onSelect = {},
            testTagPrefix = "speed",
          )
        }
      }
    }

    val b0 = composeRule.onNodeWithTag("speed_0").assertIsDisplayed().getUnclippedBoundsInRoot()
    val b2 = composeRule.onNodeWithTag("speed_2").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertTrue("Short options should stay on a single row", abs(b0.top.value - b2.top.value) < 2f)
    options.forEach { label ->
      val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      assertTextNotClipped(label, layout)
    }
  }

  private fun assertTextNotClipped(label: String, layout: TextLayoutResult) {
    assertEquals("Expected single line for '$label'", 1, layout.lineCount)
    assertFalse("Expected no ellipsis truncation on '$label'", layout.isLineEllipsized(0))
    assertFalse("Expected no vertical overflow on '$label'", layout.didOverflowHeight)
    assertTrue(
      "Expected rendered width (${layout.getLineRight(0)}) <= box width (${layout.size.width}) for '$label'",
      layout.getLineRight(0) <= layout.size.width.toFloat() + 0.5f,
    )
  }

  @Test
  fun selector_enabledAndIsOptionEnabled_disableInteraction() {
    var lastSelected: String? = null
    var groupEnabled by mutableStateOf(true)
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(420.dp)) {
          ExpressiveButtonGroupSelector(
            options = listOf("System", "Ming 3.0", "Qwen3"),
            selectedOption = "Ming 3.0",
            labelProvider = { it },
            onSelect = { lastSelected = it },
            testTagPrefix = "opt",
            enabled = groupEnabled,
            isOptionEnabled = { it != "Qwen3" },
          )
        }
      }
    }

    composeRule.onNodeWithTag("opt_0").assertIsEnabled()
    composeRule.onNodeWithTag("opt_2").assertIsNotEnabled().performClick()
    assertEquals(null, lastSelected)

    composeRule.onNodeWithTag("opt_0").performClick()
    assertEquals("System", lastSelected)

    lastSelected = null
    groupEnabled = false
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("opt_0").assertIsNotEnabled().performClick()
    composeRule.onNodeWithTag("opt_1").assertIsNotEnabled().performClick()
    assertEquals(null, lastSelected)
  }

  @Test
  fun primaryAndOutlinedButtons_narrowWidth_ellipsizesSingleLine() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Column(modifier = Modifier.width(120.dp)) {
          ExpressivePrimaryButton(
            text = "Open Clone Studio",
            onClick = {},
            icon = Icons.Outlined.AutoAwesome,
          )
          ExpressiveOutlinedPillButton(
            text = "Open Secondary Studio",
            onClick = {},
          )
        }
      }
    }

    val primaryLayout = composeRule
      .onNodeWithText("Open Clone Studio", useUnmergedTree = true)
      .fetchTextLayoutResult()
    assertEquals(1, primaryLayout.lineCount)
    assertTrue(primaryLayout.isLineEllipsized(0))

    val outlinedLayout = composeRule
      .onNodeWithText("Open Secondary Studio", useUnmergedTree = true)
      .fetchTextLayoutResult()
    assertEquals(1, outlinedLayout.lineCount)
    assertTrue(outlinedLayout.isLineEllipsized(0))
  }

  @Test
  fun primaryButton_isLoading_disablesClickKeeps48dpHeight() {
    var clicks = 0
    composeRule.mainClock.autoAdvance = false

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Column {
          ExpressivePrimaryButton(
            text = "Starting Render…",
            onClick = { clicks++ },
            enabled = true,
            isLoading = true,
            modifier = Modifier.testTag("loading_btn"),
          )
          ExpressiveLoadingBadge(
            contained = false,
            modifier = Modifier.size(18.dp).testTag("inline_badge"),
          )
        }
      }
    }

    composeRule.mainClock.advanceTimeBy(100)

    composeRule.onNodeWithTag("loading_btn")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .assertIsNotEnabled()
      .performClick()
    assertEquals(0, clicks)

    composeRule.onNodeWithTag("inline_badge")
      .assertWidthIsEqualTo(18.dp)
      .assertHeightIsEqualTo(18.dp)
  }

  @Test
  fun splitActionButton_menuTypographyClickAndReducedMotion() {
    var primaryClicks = 0
    var menuItemClicks = 0
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        motionPreference = MotionPreference.REDUCED,
      ) {
        ExpressiveSplitActionButton(
          primaryLabel = "Export",
          primaryIcon = Icons.Outlined.MovieCreation,
          onPrimaryClick = { primaryClicks++ },
          menuItems = listOf("Quick 9:16 1080p Render" to { menuItemClicks++ }),
          primaryTestTag = "split_primary",
        )
      }
    }

    composeRule.onNodeWithTag("split_primary").performClick()
    assertEquals(1, primaryClicks)

    composeRule.onNodeWithContentDescription("More Export options").performClick()
    val menuText = composeRule.onNodeWithText("Quick 9:16 1080p Render", useUnmergedTree = true)
    menuText.assertIsDisplayed()
    val layout = menuText.fetchTextLayoutResult()
    assertEquals(BodyFontFamily, layout.layoutInput.style.fontFamily)
    // labelLarge now projects the action type from tokens.json: 16 sp.
    assertEquals(16.sp, layout.layoutInput.style.fontSize)

    composeRule.onNodeWithText("Quick 9:16 1080p Render").performClick()
    assertEquals(1, menuItemClicks)
  }

  @Test
  fun splitActionButton_narrowWidthEllipsizesLeadingAndReducedMotionCompletesAt0ms() {
    composeRule.mainClock.autoAdvance = false
    val narrowLabel = "Generate 4 Broadcast Beats Now"
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        motionPreference = MotionPreference.REDUCED,
      ) {
        Column {
          Box(modifier = Modifier.width(150.dp)) {
            ExpressiveSplitActionButton(
              primaryLabel = narrowLabel,
              primaryIcon = Icons.Outlined.MovieCreation,
              onPrimaryClick = {},
              menuItems = listOf("Quick Render" to {}),
              primaryTestTag = "narrow_split_primary",
            )
          }
          ExpressiveSplitActionButton(
            primaryLabel = "Export",
            primaryIcon = Icons.Outlined.MovieCreation,
            onPrimaryClick = {},
            menuItems = listOf("Quick 9:16 1080p Render" to {}),
            primaryTestTag = "reduced_split_primary",
          )
        }
      }
    }

    composeRule.mainClock.advanceTimeByFrame()

    val narrowLayout = composeRule
      .onNodeWithText(narrowLabel, useUnmergedTree = true)
      .fetchTextLayoutResult()
    assertEquals(1, narrowLayout.lineCount)
    assertTrue("Expected narrow LeadingButton text to ellipsize", narrowLayout.isLineEllipsized(0))

    val trailingNode = composeRule.onNodeWithContentDescription("More Export options")
    trailingNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    val beforePixels = trailingNode.captureToImage().toPixelMap()

    trailingNode.performClick()
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.mainClock.advanceTimeByFrame()
    trailingNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    val immediatePixels = trailingNode.captureToImage().toPixelMap()

    composeRule.mainClock.advanceTimeBy(500)
    val settledPixels = trailingNode.captureToImage().toPixelMap()

    fun extractChevronPoints(map: androidx.compose.ui.graphics.PixelMap): Set<Pair<Int, Int>> {
      val raw = mutableListOf<Pair<Int, Int>>()
      for (y in 0 until map.height) {
        for (x in 0 until map.width) {
          val p = map[x, y]
          val lum = 0.2126f * p.red + 0.7152f * p.green + 0.0722f * p.blue
          if (lum < 0.35f) raw.add(x to y)
        }
      }
      assertTrue("Expected visible dark chevron pixels", raw.isNotEmpty())
      val cx = (raw.sumOf { it.first }.toFloat() / raw.size).toInt()
      val cy = (raw.sumOf { it.second }.toFloat() / raw.size).toInt()
      return raw.map { (x, y) -> (x - cx) to (y - cy) }.toSet()
    }

    fun symmetricDiffCount(a: Set<Pair<Int, Int>>, b: Set<Pair<Int, Int>>): Int =
      (a - b).size + (b - a).size

    val beforePts = extractChevronPoints(beforePixels)
    val immediatePts = extractChevronPoints(immediatePixels)
    val settledPts = extractChevronPoints(settledPixels)

    val collapsedToImmediateDiff = symmetricDiffCount(beforePts, immediatePts)
    val immediateToSettledDiff = symmetricDiffCount(immediatePts, settledPts)

    assertTrue(
      "Expected chevron silhouette to rotate immediately under REDUCED motion " +
        "(collapsedToImmediateDiff=$collapsedToImmediateDiff, immediateToSettledDiff=$immediateToSettledDiff)",
      collapsedToImmediateDiff >= 20,
    )
    assertTrue(
      "Expected 0ms rotation completion between immediate frame and 500ms " +
        "(collapsedToImmediateDiff=$collapsedToImmediateDiff, immediateToSettledDiff=$immediateToSettledDiff)",
      immediateToSettledDiff <= 4,
    )
  }

  @Test
  fun statusPill_customContainerColorAndEllipsis() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Column {
          StatusPill(
            text = "Very Long Telemetry Status Label",
            accentColor = StudioInfo,
            containerColor = StudioInfoContainerDark,
            modifier = Modifier.width(96.dp),
          )
          ClipStatus.entries.forEach { status ->
            ClipStatusBadge(status = status)
          }
        }
      }
    }

    val layout = composeRule
      .onNodeWithText("Very Long Telemetry Status Label", useUnmergedTree = true)
      .fetchTextLayoutResult()
    assertEquals(1, layout.lineCount)
    assertTrue(layout.isLineEllipsized(0))

    ClipStatus.entries.forEach { status ->
      composeRule.onNodeWithText(status.label).assertIsDisplayed()
    }
  }

  @Test
  fun statusPill_darkAndLightUnsafeAccents_autoAdjustToWcagAA() {
    var darkSurface = Color.Unspecified
    var darkSurfaceHigh = Color.Unspecified
    var lightSurface = Color.Unspecified
    var lightSurfaceHigh = Color.Unspecified

    composeRule.setContent {
      Column {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          darkSurface = MaterialTheme.colorScheme.surface
          darkSurfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
          Surface(color = darkSurface) {
            Column {
              StatusPill(text = "Dark Success Raw", accentColor = StudioSuccess)
              StatusPill(text = "Dark Info Raw", accentColor = StudioInfo)
            }
          }
        }
        ClipStudioTheme(themeMode = ThemeMode.LIGHT) {
          lightSurface = MaterialTheme.colorScheme.surface
          lightSurfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
          Surface(color = lightSurface) {
            StatusPill(text = "Light Danger Raw", accentColor = StudioDanger)
          }
        }
      }
    }

    listOf(
      Triple("Dark Success Raw", StudioSuccess, listOf(darkSurface, darkSurfaceHigh)),
      Triple("Dark Info Raw", StudioInfo, listOf(darkSurface, darkSurfaceHigh)),
      Triple("Light Danger Raw", StudioDanger, listOf(lightSurface, lightSurfaceHigh)),
    ).forEach { (label, accent, surfaces) ->
      val textLayout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      val fgArgb = textLayout.layoutInput.style.color.toArgb()
      val pillContainerArgb = accent.copy(alpha = 0.14f).toArgb()
      surfaces.forEach { backdrop ->
        val compositedBg = ColorUtils.compositeColors(pillContainerArgb, backdrop.toArgb())
        val contrast = ColorUtils.calculateContrast(fgArgb, compositedBg)
        assertTrue(
          "Expected StatusPill '$label' contrast >= 4.5:1 against $backdrop, got $contrast",
          contrast >= 4.5,
        )
      }
    }
  }

  @Test
  fun selector_unboundedHorizontalScroll_rendersAllOptionsNonZeroWithoutClipping() {
    val options = listOf("System TTS", "Ming-3.0 0.5B", "Qwen3-TTS")
    var selected by mutableStateOf(options.first())
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(320.dp)) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            ExpressiveButtonGroupSelector(
              options = options,
              selectedOption = selected,
              labelProvider = { it },
              onSelect = { selected = it },
              testTagPrefix = "scroll_sel",
            )
          }
        }
      }
    }

    val bounds = options.indices.map { idx ->
      val rect = composeRule.onNodeWithTag("scroll_sel_$idx")
        .assertHeightIsAtLeast(48.dp)
        .getUnclippedBoundsInRoot()
      val width = rect.right - rect.left
      assertTrue("Expected scroll_sel_$idx width > 0.dp, got $width", width > 0.dp)
      rect
    }

    assertTrue("Options should sit sequentially horizontally", bounds[0].right <= bounds[1].left + 0.5.dp)
    assertTrue("Options should sit sequentially horizontally", bounds[1].right <= bounds[2].left + 0.5.dp)

    options.indices.forEach { idx ->
      composeRule.onNodeWithTag("scroll_sel_$idx")
        .performScrollTo()
        .assertIsDisplayed()
        .assertHeightIsAtLeast(48.dp)
    }

    options.forEach { label ->
      val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      assertTextNotClipped(label, layout)
    }

    composeRule.onNodeWithTag("scroll_sel_2").performScrollTo().performClick()
    assertEquals("Qwen3-TTS", selected)
  }

  @Test
  fun statusPill_semiAlphaAccentAndSurfaceContainerHighest_meetWcagAA() {
    var darkSurface = Color.Unspecified
    var darkSurfaceHigh = Color.Unspecified
    var darkSurfaceHighest = Color.Unspecified
    var lightSurface = Color.Unspecified
    var lightSurfaceHigh = Color.Unspecified
    var lightSurfaceHighest = Color.Unspecified

    composeRule.setContent {
      Column {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          darkSurface = MaterialTheme.colorScheme.surface
          darkSurfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
          darkSurfaceHighest = MaterialTheme.colorScheme.surfaceContainerHighest
          Surface(color = darkSurfaceHighest) {
            Column {
              StatusPill(text = "Alpha", accentColor = StudioSuccessDarkText.copy(alpha = 0.4f))
              StatusPill(text = "Dark Highest Success", accentColor = StudioSuccess)
              StatusPill(text = "Dark Highest Info", accentColor = StudioInfo)
              StatusPill(text = "Dark Highest Warning", accentColor = StudioWarning)
              StatusPill(text = "Dark Highest Danger", accentColor = StudioDanger)
            }
          }
        }
        ClipStudioTheme(themeMode = ThemeMode.LIGHT) {
          lightSurface = MaterialTheme.colorScheme.surface
          lightSurfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
          lightSurfaceHighest = MaterialTheme.colorScheme.surfaceContainerHighest
          Surface(color = lightSurfaceHighest) {
            Column {
              StatusPill(text = "Light Alpha", accentColor = StudioDangerLightText.copy(alpha = 0.4f))
              StatusPill(text = "Light Highest Success", accentColor = StudioSuccess)
              StatusPill(text = "Light Highest Info", accentColor = StudioInfo)
              StatusPill(text = "Light Highest Warning", accentColor = StudioWarning)
              StatusPill(text = "Light Highest Danger", accentColor = StudioDanger)
              StatusPill(text = "Light Highest DangerText", accentColor = StudioDangerLightText)
            }
          }
        }
      }
    }

    val darkSurfaces = listOf(darkSurface, darkSurfaceHigh, darkSurfaceHighest)
    val lightSurfaces = listOf(lightSurface, lightSurfaceHigh, lightSurfaceHighest)

    listOf(
      Triple("Alpha", StudioSuccessDarkText.copy(alpha = 0.4f), darkSurfaces),
      Triple("Dark Highest Success", StudioSuccess, darkSurfaces),
      Triple("Dark Highest Info", StudioInfo, darkSurfaces),
      Triple("Dark Highest Warning", StudioWarning, darkSurfaces),
      Triple("Dark Highest Danger", StudioDanger, darkSurfaces),
      Triple("Light Alpha", StudioDangerLightText.copy(alpha = 0.4f), lightSurfaces),
      Triple("Light Highest Success", StudioSuccess, lightSurfaces),
      Triple("Light Highest Info", StudioInfo, lightSurfaces),
      Triple("Light Highest Warning", StudioWarning, lightSurfaces),
      Triple("Light Highest Danger", StudioDanger, lightSurfaces),
      Triple("Light Highest DangerText", StudioDangerLightText, lightSurfaces),
    ).forEach { (label, accent, surfaces) ->
      val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      val fgColor = layout.layoutInput.style.color
      assertEquals("Resolved StatusPill text color must be opaque for '$label'", 1f, fgColor.alpha, 0.001f)
      val fgArgb = fgColor.toArgb()
      val pillContainerArgb = accent.copy(alpha = 0.14f).toArgb()
      surfaces.forEach { backdrop ->
        val compositedBg = ColorUtils.compositeColors(pillContainerArgb, backdrop.toArgb())
        val contrast = ColorUtils.calculateContrast(fgArgb, compositedBg)
        assertTrue(
          "Expected StatusPill '$label' contrast >= 4.5:1 against $backdrop, got $contrast",
          contrast >= 4.5,
        )
      }
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h900dp-420dpi")
  fun beatRoleChip_allRoles_narrowWidth_singleLineEllipsizesAndPreservesHeight() {
    val themeModeState = mutableStateOf(ThemeMode.DARK)
    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = themeModeState.value) {
          Column {
            BeatRole.entries.forEach { role ->
              BeatRoleChip(
                role = role,
                modifier = Modifier.testTag("role_normal_${role.name}"),
              )
              BeatRoleChip(
                role = role,
                modifier = Modifier
                  .width(48.dp)
                  .testTag("role_narrow_${role.name}"),
              )
            }
          }
        }
      }
    }

    listOf(ThemeMode.DARK, ThemeMode.LIGHT).forEach { mode ->
      themeModeState.value = mode
      composeRule.waitForIdle()

      BeatRole.entries.forEach { role ->
        val expectedLabel = role.displayTitle.uppercase(java.util.Locale.US)
        val normalBounds = composeRule.onNodeWithTag("role_normal_${role.name}")
          .assertIsDisplayed()
          .getUnclippedBoundsInRoot()
        val normalHeight = normalBounds.bottom - normalBounds.top
        assertTrue(
          "Expected $mode normal ${role.name} single-line height <= 40.dp, got $normalHeight",
          normalHeight <= 40.dp,
        )

        val narrowBounds = composeRule.onNodeWithTag("role_narrow_${role.name}")
          .assertIsDisplayed()
          .getUnclippedBoundsInRoot()
        val narrowHeight = narrowBounds.bottom - narrowBounds.top
        assertTrue(
          "Expected $mode narrow ${role.name} single-line height <= 40.dp, got $narrowHeight",
          narrowHeight <= 40.dp,
        )

        val normalLayout = composeRule.onNode(
          androidx.compose.ui.test.hasText(expectedLabel) and
            androidx.compose.ui.test.hasAnyAncestor(
              androidx.compose.ui.test.hasTestTag("role_normal_${role.name}"),
            ),
          useUnmergedTree = true,
        ).fetchTextLayoutResult()
        assertEquals("Expected 1 line for $mode normal ${role.name}", 1, normalLayout.lineCount)
        assertFalse("Expected no height overflow for $mode normal ${role.name}", normalLayout.didOverflowHeight)
        assertFalse("Expected no ellipsis for unconstrained $mode ${role.name}", normalLayout.isLineEllipsized(0))

        val narrowLayout = composeRule.onNode(
          androidx.compose.ui.test.hasText(expectedLabel) and
            androidx.compose.ui.test.hasAnyAncestor(
              androidx.compose.ui.test.hasTestTag("role_narrow_${role.name}"),
            ),
          useUnmergedTree = true,
        ).fetchTextLayoutResult()
        assertEquals("Expected 1 line for $mode narrow ${role.name}", 1, narrowLayout.lineCount)
        assertTrue(
          "Expected no vertical clipping for $mode narrow ${role.name} (${narrowLayout.size.height} vs ${narrowLayout.multiParagraph.height})",
          narrowLayout.size.height.toFloat() >= narrowLayout.multiParagraph.height - 0.5f,
        )
        assertTrue(
          "Expected ellipsized line width <= box width for $mode narrow ${role.name}",
          narrowLayout.getLineRight(0) <= narrowLayout.size.width.toFloat() + 0.5f,
        )
        assertTrue("Expected ellipsis for 48dp constrained $mode ${role.name}", narrowLayout.isLineEllipsized(0))
      }
    }
  }

  private fun SemanticsNodeInteraction.fetchTextLayoutResult(): TextLayoutResult {
    val results = mutableListOf<TextLayoutResult>()
    val node = fetchSemanticsNode("Expected text node with TextLayoutResult")
    val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)
      ?: error("Semantics node does not expose GetTextLayoutResult")
    val ok = action.action?.invoke(results) ?: false
    assertTrue("GetTextLayoutResult action failed", ok && results.isNotEmpty())
    return results.first()
  }
}
