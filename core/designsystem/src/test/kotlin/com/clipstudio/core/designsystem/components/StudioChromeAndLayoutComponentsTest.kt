package com.clipstudio.core.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipStatus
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
class StudioChromeAndLayoutComponentsTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun studioTopBar_longTitleEllipsizesWithoutHidingTrailing() {
    val longTitle = "Very Long Broadcast Clip Studio Title That Must Ellipsize"
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(340.dp)) {
          StudioTopBar(
            title = longTitle,
            subtitle = "3 stories · On-device production",
            trailing = {
              StatusPill(
                text = "Qwen3 · GPU",
                accentColor = StudioSuccess,
                modifier = Modifier.testTag("top_trailing_pill"),
              )
            },
          )
        }
      }
    }

    val titleNode = composeRule.onNodeWithText(longTitle).assertIsDisplayed()
    val layout = titleNode.fetchTextLayoutResult()
    assertEquals(1, layout.lineCount)
    assertTrue("Expected title to ellipsize on 340dp bar", layout.isLineEllipsized(0))

    val titleBounds = titleNode.getUnclippedBoundsInRoot()
    val trailingBounds = composeRule.onNodeWithTag("top_trailing_pill")
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()

    assertTrue(
      "Title must not overlap trailing slot",
      titleBounds.right <= trailingBounds.left,
    )
  }

  @Test
  fun studioDetailTopBar_backButton48dpInvokesCallbackAndEllipsizes() {
    var backClicks = 0
    val longTitle = "Long Detail Header Title That Truncates Cleanly"
    val longSubtitle = "Ditto TalkingHead (6/6 subgraphs) -> Media3 Export Pipeline"
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(340.dp)) {
          StudioDetailTopBar(
            title = longTitle,
            subtitle = longSubtitle,
            onBack = { backClicks++ },
            backTestTag = "detail_back",
            trailing = {
              StatusPill(
                text = "6/6 Ready",
                accentColor = StudioSuccess,
                modifier = Modifier.testTag("detail_trailing"),
              )
            },
          )
        }
      }
    }

    val backBounds = composeRule.onNodeWithTag("detail_back")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .also { it.performClick() }
      .getUnclippedBoundsInRoot()
    assertEquals(1, backClicks)

    val titleNode = composeRule.onNodeWithText(longTitle).assertIsDisplayed()
    val titleLayout = titleNode.fetchTextLayoutResult()
    assertEquals(1, titleLayout.lineCount)
    assertTrue(titleLayout.isLineEllipsized(0))

    val subtitleNode = composeRule.onNodeWithText(longSubtitle).assertIsDisplayed()
    val subtitleLayout = subtitleNode.fetchTextLayoutResult()
    assertEquals(1, subtitleLayout.lineCount)
    assertTrue(subtitleLayout.isLineEllipsized(0))

    val titleBounds = titleNode.getUnclippedBoundsInRoot()
    val trailingBounds = composeRule.onNodeWithTag("detail_trailing")
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()

    assertTrue(titleBounds.left >= backBounds.right)
    assertTrue(titleBounds.right <= trailingBounds.left)
  }

  @Test
  fun studioEmptyStateCard_displaysCopyAndFiresBothActions() {
    var primaryClicks = 0
    var secondaryClicks = 0
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(380.dp)) {
          StudioEmptyStateCard(
            icon = Icons.Outlined.VideoLibrary,
            title = "No stories match this filter",
            subtitle = "Clear your active search query or create a new 4-beat news clip.",
            primaryActionLabel = "Clear Filter",
            onPrimaryAction = { primaryClicks++ },
            primaryTestTag = "empty_primary",
            secondaryActionLabel = "New Spark",
            onSecondaryAction = { secondaryClicks++ },
            secondaryTestTag = "empty_secondary",
          )
        }
      }
    }

    composeRule.onNodeWithText("No stories match this filter").assertIsDisplayed()
    composeRule.onNodeWithText("Clear your active search query or create a new 4-beat news clip.")
      .assertIsDisplayed()
    composeRule.onNodeWithTag("empty_primary").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("empty_secondary").assertIsDisplayed().performClick()

    assertEquals(1, primaryClicks)
    assertEquals(1, secondaryClicks)
  }

  @Test
  fun studioAsyncTaskRow_determinateAndIndeterminateWithCancel() {
    var determinateCancels = 0
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(380.dp)) {
          StudioAsyncTaskRow(
            title = "Downloading Ditto TalkingHead",
            detail = "File 4/6 · 765 / 1178 MB",
            progressFraction = 0.65f,
            onCancel = { determinateCancels++ },
            cancelTestTag = "det_cancel",
          )
        }
      }
    }

    composeRule.onNodeWithText("Downloading Ditto TalkingHead").assertIsDisplayed()
    composeRule.onNodeWithText("File 4/6 · 765 / 1178 MB").assertIsDisplayed()
    composeRule.onNodeWithText("65%").assertIsDisplayed()
    composeRule.onNodeWithTag("det_cancel").assertIsDisplayed().performClick()
    assertEquals(1, determinateCancels)
  }

  @Test
  fun studioAsyncTaskRow_indeterminateWithManualClockAndCancel() {
    var indeterminateCancels = 0
    composeRule.mainClock.autoAdvance = false

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(380.dp)) {
          StudioAsyncTaskRow(
            title = "Synthesizing Beat 1",
            detail = "Ming-3.0 0.5B · 44.1 kHz",
            progressFraction = null,
            onCancel = { indeterminateCancels++ },
            cancelTestTag = "indet_cancel",
          )
        }
      }
    }

    composeRule.mainClock.advanceTimeBy(100)

    composeRule.onNodeWithText("Synthesizing Beat 1").assertIsDisplayed()
    composeRule.onNodeWithText("Ming-3.0 0.5B · 44.1 kHz").assertIsDisplayed()
    composeRule.onNodeWithTag("indet_cancel").assertIsDisplayed().performClick()
    assertEquals(1, indeterminateCancels)
  }

  @Test
  @Config(qualifiers = "w480dp-h900dp-420dpi")
  fun responsiveActionRow_wideSideBySide() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(420.dp)) {
          ResponsiveActionRow(
            primary = { mod ->
              ExpressivePrimaryButton(
                text = "Save Clone",
                onClick = {},
                modifier = mod.testTag("row_primary"),
              )
            },
            secondary = { mod ->
              ExpressiveOutlinedPillButton(
                text = "Play Take",
                onClick = {},
                modifier = mod.testTag("row_secondary"),
              )
            },
          )
        }
      }
    }

    val pBounds = composeRule.onNodeWithTag("row_primary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    val sBounds = composeRule.onNodeWithTag("row_secondary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue("Expected side-by-side row on 420dp width", abs(pBounds.top.value - sBounds.top.value) < 2f)
    assertTrue("Expected non-overlapping primary & secondary", pBounds.right <= sBounds.left)
  }

  @Test
  fun responsiveActionRow_narrowWidth_stacksVertically() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(320.dp)) {
          ResponsiveActionRow(
            primary = { mod ->
              ExpressivePrimaryButton(
                text = "Download All AI Models",
                onClick = {},
                modifier = mod.testTag("narrow_primary"),
              )
            },
            secondary = { mod ->
              ExpressiveOutlinedPillButton(
                text = "Verify Disk",
                onClick = {},
                modifier = mod.testTag("narrow_secondary"),
              )
            },
          )
        }
      }
    }

    val pBounds = composeRule.onNodeWithTag("narrow_primary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    val sBounds = composeRule.onNodeWithTag("narrow_secondary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue("Expected vertical stacking on 320dp width", sBounds.top >= pBounds.bottom)
  }

  @Test
  fun responsiveActionRow_largeFontScale_stacksVertically() {
    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Box(modifier = Modifier.width(420.dp)) {
            ResponsiveActionRow(
              primary = { mod ->
                ExpressivePrimaryButton(
                  text = "Save Voice Clone",
                  onClick = {},
                  modifier = mod.testTag("font_primary"),
                )
              },
              secondary = { mod ->
                ExpressiveOutlinedPillButton(
                  text = "Play Take",
                  onClick = {},
                  modifier = mod.testTag("font_secondary"),
                )
              },
            )
          }
        }
      }
    }

    val pBounds = composeRule.onNodeWithTag("font_primary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    val sBounds = composeRule.onNodeWithTag("font_secondary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue("Expected vertical stacking at fontScale=1.5f", sBounds.top >= pBounds.bottom)
  }

  @Test
  @Config(qualifiers = "w360dp-h780dp-420dpi")
  fun responsiveActionRow_360dpAnd129FontScale_longPrimaryStacksWithoutEllipsis() {
    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.29f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Box(modifier = Modifier.width(360.dp)) {
            ResponsiveActionRow(
              primary = { mod ->
                ExpressivePrimaryButton(
                  text = "Download All AI Models",
                  onClick = {},
                  modifier = mod.testTag("intrinsic_primary"),
                )
              },
              secondary = { mod ->
                ExpressiveOutlinedPillButton(
                  text = "Verify Disk",
                  onClick = {},
                  modifier = mod.testTag("intrinsic_secondary"),
                )
              },
            )
          }
        }
      }
    }

    val pBounds = composeRule.onNodeWithTag("intrinsic_primary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    val sBounds = composeRule.onNodeWithTag("intrinsic_secondary")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue("Expected vertical stacking when primary intrinsic > halfWidth", sBounds.top >= pBounds.bottom)

    listOf("Download All AI Models", "Verify Disk").forEach { label ->
      val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchTextLayoutResult()
      assertEquals("Expected single line for '$label'", 1, layout.lineCount)
      assertFalse("Expected no ellipsis for '$label'", layout.isLineEllipsized(0))
      assertFalse("Expected no height overflow for '$label'", layout.didOverflowHeight)
      assertTrue(
        "Expected rendered width <= box width for '$label'",
        layout.getLineRight(0) <= layout.size.width.toFloat() + 0.5f,
      )
    }
  }

  @Test
  fun studioAsyncTaskRow_nonFiniteProgress_rendersIndeterminateWithoutException() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Column(modifier = Modifier.width(380.dp)) {
          StudioAsyncTaskRow(
            title = "NaN Download Task",
            detail = "Recovering progress metadata",
            progressFraction = Float.NaN,
          )
          StudioAsyncTaskRow(
            title = "Infinite Download Task",
            detail = "Positive infinity guard",
            progressFraction = Float.POSITIVE_INFINITY,
          )
          StudioAsyncTaskRow(
            title = "Neg Infinite Task",
            detail = "Negative infinity guard",
            progressFraction = Float.NEGATIVE_INFINITY,
          )
          ExpressiveWavyProgressBar(progress = Float.NaN)
        }
      }
    }

    composeRule.mainClock.advanceTimeBy(100)

    composeRule.onNodeWithText("NaN Download Task").assertIsDisplayed()
    composeRule.onNodeWithText("Infinite Download Task").assertIsDisplayed()
    composeRule.onNodeWithText("Neg Infinite Task").assertIsDisplayed()
    composeRule.onNodeWithText("0%").assertDoesNotExist()
    composeRule.onNodeWithText("100%").assertDoesNotExist()
  }

  @Test
  @Config(qualifiers = "w360dp-h780dp-420dpi")
  fun studioTopBars_wideTrailingAt360dpAnd15FontScale_preserveTitleWidth() {
    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Column(modifier = Modifier.width(360.dp)) {
            StudioTopBar(
              title = "Broadcast Studio",
              subtitle = "Active queue",
              modifier = Modifier.testTag("wide_top_bar"),
              trailing = {
                ExpressiveSplitActionButton(
                  primaryLabel = "Generate 4 Broadcast Beats Now",
                  primaryIcon = Icons.Outlined.MovieCreation,
                  onPrimaryClick = {},
                  menuItems = listOf("Quick Render" to {}),
                  modifier = Modifier.testTag("wide_top_trailing"),
                )
              },
            )
            StudioDetailTopBar(
              title = "Clip Editor Detail",
              subtitle = "Ditto pipeline",
              onBack = {},
              backTestTag = "wide_detail_back",
              modifier = Modifier.testTag("wide_detail_bar"),
              trailing = {
                ExpressiveSplitActionButton(
                  primaryLabel = "Generate 4 Broadcast Beats Now",
                  primaryIcon = Icons.Outlined.MovieCreation,
                  onPrimaryClick = {},
                  menuItems = listOf("Quick Render" to {}),
                  modifier = Modifier.testTag("wide_detail_trailing"),
                )
              },
            )
          }
        }
      }
    }

    val topTitleBounds = composeRule.onNodeWithText("Broadcast Studio").assertIsDisplayed().getUnclippedBoundsInRoot()
    val topTrailingBounds = composeRule.onNodeWithTag("wide_top_trailing").assertIsDisplayed().getUnclippedBoundsInRoot()
    val topTitleWidth = topTitleBounds.right - topTitleBounds.left
    assertTrue("Expected StudioTopBar title width >= 100.dp, got $topTitleWidth", topTitleWidth >= 100.dp)
    assertTrue("Expected StudioTopBar title left of trailing", topTitleBounds.right <= topTrailingBounds.left)

    composeRule.onNodeWithTag("wide_detail_back")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
    val detailTitleBounds = composeRule.onNodeWithText("Clip Editor Detail").assertIsDisplayed().getUnclippedBoundsInRoot()
    val detailTrailingBounds = composeRule.onNodeWithTag("wide_detail_trailing").assertIsDisplayed().getUnclippedBoundsInRoot()
    val detailTitleWidth = detailTitleBounds.right - detailTitleBounds.left
    assertTrue("Expected StudioDetailTopBar title width >= 100.dp, got $detailTitleWidth", detailTitleWidth >= 100.dp)
    assertTrue("Expected StudioDetailTopBar title left of trailing", detailTitleBounds.right <= detailTrailingBounds.left)
  }

  @Test
  fun studioDisabledHintCaption_rendersText() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(360.dp)) {
          StudioDisabledHintCaption(text = "Take a selfie or pick a photo above first")
        }
      }
    }

    composeRule.onNodeWithText("Take a selfie or pick a photo above first").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w480dp-h1200dp-420dpi")
  fun responsiveActionRow_subcomposeChild_multiChild_andFixedWidth_noCrashNoOverlapNoStretch() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Column {
          Box(modifier = Modifier.width(420.dp)) {
            ResponsiveActionRow(
              primary = { mod ->
                ExpressiveButtonGroupSelector(
                  options = listOf("System TTS", "Qwen3-TTS"),
                  selectedOption = "System TTS",
                  labelProvider = { it },
                  onSelect = {},
                  modifier = mod,
                  testTagPrefix = "rar_sub",
                )
              },
              secondary = { mod ->
                ExpressiveOutlinedPillButton(
                  text = "Cancel",
                  onClick = {},
                  modifier = mod.testTag("rar_sub_sec"),
                )
              },
            )
          }

          Box(modifier = Modifier.width(420.dp)) {
            ResponsiveActionRow(
              primary = { mod ->
                ExpressivePrimaryButton(
                  text = "Child 1",
                  onClick = {},
                  modifier = mod.testTag("rar_mc1"),
                )
                ExpressiveOutlinedPillButton(
                  text = "Child 2",
                  onClick = {},
                  modifier = mod.testTag("rar_mc2"),
                )
              },
              secondary = { mod ->
                ExpressiveOutlinedPillButton(
                  text = "Secondary",
                  onClick = {},
                  modifier = mod.testTag("rar_mc_sec"),
                )
              },
            )
          }

          Box(modifier = Modifier.width(420.dp)) {
            ResponsiveActionRow(
              primary = { _ ->
                ExpressivePrimaryButton(
                  text = "Fixed",
                  onClick = {},
                  modifier = Modifier.width(100.dp).testTag("rar_fixed_100_side"),
                )
              },
              secondary = { mod ->
                ExpressiveOutlinedPillButton(
                  text = "Fill",
                  onClick = {},
                  modifier = mod.testTag("rar_fill_side"),
                )
              },
            )
          }

          Box(modifier = Modifier.width(420.dp)) {
            ResponsiveActionRow(
              primary = { _ ->
                ExpressivePrimaryButton(
                  text = "Wide Fixed",
                  onClick = {},
                  modifier = Modifier.width(260.dp).testTag("rar_fixed_260_stack"),
                )
              },
              secondary = { _ ->
                ExpressiveOutlinedPillButton(
                  text = "Fixed 100",
                  onClick = {},
                  modifier = Modifier.width(100.dp).testTag("rar_fixed_100_stack"),
                )
              },
            )
          }

          Box(modifier = Modifier.width(320.dp)) {
            ResponsiveActionRow(
              primary = { _ ->
                ExpressivePrimaryButton(
                  text = "Narrow Fixed",
                  onClick = {},
                  modifier = Modifier.width(100.dp).testTag("rar_fixed_100_narrow"),
                )
              },
              secondary = { mod ->
                ExpressiveOutlinedPillButton(
                  text = "Full Stacked",
                  onClick = {},
                  modifier = mod.testTag("rar_fill_narrow"),
                )
              },
            )
          }
        }
      }
    }

    composeRule.onAllNodesWithTag("rar_sub_0").assertCountEquals(1)
    composeRule.onAllNodesWithTag("rar_sub_1").assertCountEquals(1)
    val sub0 = composeRule.onNodeWithTag("rar_sub_0").assertIsDisplayed().getUnclippedBoundsInRoot()
    val sub1 = composeRule.onNodeWithTag("rar_sub_1").assertIsDisplayed().getUnclippedBoundsInRoot()
    val subSec = composeRule.onNodeWithTag("rar_sub_sec").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertFalse("Subcompose primary and secondary must not overlap", rectsOverlap(sub0, subSec))
    assertFalse("Subcompose primary and secondary must not overlap", rectsOverlap(sub1, subSec))
    assertTrue("Expected stacked secondary below Subcompose primary", subSec.top >= sub0.bottom)

    val mc1 = composeRule.onNodeWithTag("rar_mc1").assertIsDisplayed().getUnclippedBoundsInRoot()
    val mc2 = composeRule.onNodeWithTag("rar_mc2").assertIsDisplayed().getUnclippedBoundsInRoot()
    val mcSec = composeRule.onNodeWithTag("rar_mc_sec").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertTrue("Expected multi-child primary items to stack vertically without overlap", mc2.top >= mc1.bottom)
    assertFalse("mc1 must not overlap mc2", rectsOverlap(mc1, mc2))
    assertFalse("mc1 must not overlap mcSec", rectsOverlap(mc1, mcSec))
    assertFalse("mc2 must not overlap mcSec", rectsOverlap(mc2, mcSec))

    val fixedSide = composeRule.onNodeWithTag("rar_fixed_100_side").assertIsDisplayed().getUnclippedBoundsInRoot()
    val fillSide = composeRule.onNodeWithTag("rar_fill_side").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertEquals(100f, (fixedSide.right - fixedSide.left).value, 1f)
    assertTrue("Expected side-by-side layout for 100dp + Fill at 420dp", abs(fixedSide.top.value - fillSide.top.value) < 2f)
    assertTrue("Fixed width primary must remain left of secondary", fixedSide.right <= fillSide.left)

    val fixed260Stack = composeRule.onNodeWithTag("rar_fixed_260_stack").assertIsDisplayed().getUnclippedBoundsInRoot()
    val fixed100Stack = composeRule.onNodeWithTag("rar_fixed_100_stack").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertEquals(260f, (fixed260Stack.right - fixed260Stack.left).value, 1f)
    assertEquals(100f, (fixed100Stack.right - fixed100Stack.left).value, 1f)
    assertTrue("Expected vertical stacking when primary width > halfWidth", fixed100Stack.top >= fixed260Stack.bottom)

    val fixed100Narrow = composeRule.onNodeWithTag("rar_fixed_100_narrow").assertIsDisplayed().getUnclippedBoundsInRoot()
    val fillNarrow = composeRule.onNodeWithTag("rar_fill_narrow").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertEquals(100f, (fixed100Narrow.right - fixed100Narrow.left).value, 1f)
    assertEquals(320f, (fillNarrow.right - fillNarrow.left).value, 1f)
    assertTrue("Expected vertical stacking at 320dp", fillNarrow.top >= fixed100Narrow.bottom)
  }

  @Test
  @Config(qualifiers = "w360dp-h900dp-420dpi")
  fun studioTopBars_multiItemTrailingAt360dpAnd15FontScale_preservesIconButton48dpAndTitle() {
    var topPillClicks = 0
    var topBtnClicks = 0
    var detailPillClicks = 0
    var detailBtnClicks = 0

    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Column(modifier = Modifier.width(360.dp)) {
            StudioTopBar(
              title = "Top Bar Pill + Icon",
              trailing = {
                StatusPill(
                  text = "6/6 Subgraphs Ready",
                  accentColor = StudioSuccess,
                  modifier = Modifier.testTag("tb_pill"),
                )
                IconButton(
                  onClick = { topPillClicks++ },
                  modifier = Modifier.size(48.dp).testTag("tb_pill_icon"),
                ) {
                  Icon(Icons.Outlined.Settings, contentDescription = "Top Pill Settings")
                }
              },
            )
            StudioTopBar(
              title = "Top Bar Btn + Icon",
              trailing = {
                ExpressivePrimaryButton(
                  text = "Export Video",
                  onClick = {},
                  modifier = Modifier.testTag("tb_btn"),
                )
                IconButton(
                  onClick = { topBtnClicks++ },
                  modifier = Modifier.size(48.dp).testTag("tb_btn_icon"),
                ) {
                  Icon(Icons.Outlined.Settings, contentDescription = "Top Btn Settings")
                }
              },
            )
            StudioDetailTopBar(
              title = "Detail Pill + Icon",
              onBack = {},
              backTestTag = "dtb_pill_back",
              trailing = {
                StatusPill(
                  text = "6/6 Subgraphs Ready",
                  accentColor = StudioSuccess,
                  modifier = Modifier.testTag("dtb_pill"),
                )
                IconButton(
                  onClick = { detailPillClicks++ },
                  modifier = Modifier.size(48.dp).testTag("dtb_pill_icon"),
                ) {
                  Icon(Icons.Outlined.Settings, contentDescription = "Detail Pill Settings")
                }
              },
            )
            StudioDetailTopBar(
              title = "Detail Btn + Icon",
              onBack = {},
              backTestTag = "dtb_btn_back",
              trailing = {
                ExpressivePrimaryButton(
                  text = "Export Video",
                  onClick = {},
                  modifier = Modifier.testTag("dtb_btn"),
                )
                IconButton(
                  onClick = { detailBtnClicks++ },
                  modifier = Modifier.size(48.dp).testTag("dtb_btn_icon"),
                ) {
                  Icon(Icons.Outlined.Settings, contentDescription = "Detail Btn Settings")
                }
              },
            )
          }
        }
      }
    }

    listOf(
      Triple("Top Bar Pill + Icon", "tb_pill", "tb_pill_icon"),
      Triple("Top Bar Btn + Icon", "tb_btn", "tb_btn_icon"),
      Triple("Detail Pill + Icon", "dtb_pill", "dtb_pill_icon"),
      Triple("Detail Btn + Icon", "dtb_btn", "dtb_btn_icon"),
    ).forEach { (titleText, firstTag, iconTag) ->
      val titleBounds = composeRule.onNodeWithText(titleText).assertIsDisplayed().getUnclippedBoundsInRoot()
      val firstBounds = composeRule.onNodeWithTag(firstTag).assertIsDisplayed().getUnclippedBoundsInRoot()
      val iconNode = composeRule.onNodeWithTag(iconTag)
        .assertIsDisplayed()
        .assertWidthIsAtLeast(48.dp)
        .assertHeightIsAtLeast(48.dp)
      val iconBounds = iconNode.getUnclippedBoundsInRoot()

      val titleWidth = titleBounds.right - titleBounds.left
      val firstWidth = firstBounds.right - firstBounds.left
      assertTrue("Expected title '$titleText' width >= 100.dp, got $titleWidth", titleWidth >= 100.dp)
      assertTrue("Expected trailing first item '$firstTag' width > 0.dp, got $firstWidth", firstWidth > 0.dp)
      assertTrue("Expected title left of '$firstTag'", titleBounds.right <= firstBounds.left + 0.5.dp)
      assertTrue("Expected '$firstTag' left of '$iconTag'", firstBounds.right <= iconBounds.left + 0.5.dp)
      assertTrue("Expected '$iconTag' inside 360.dp viewport, right=${iconBounds.right}", iconBounds.right <= 360.dp + 0.5.dp)

      iconNode.performClick()
    }

    assertEquals(1, topPillClicks)
    assertEquals(1, topBtnClicks)
    assertEquals(1, detailPillClicks)
    assertEquals(1, detailBtnClicks)
  }

  @Test
  @Config(qualifiers = "w360dp-h1200dp-420dpi")
  fun studioTopBars_beatRoleChipMultiTrailing_darkAndLightAt360dpAnd15FontScale_singleLineProportional() {
    var themeMode by mutableStateOf(ThemeMode.DARK)
    var tbIconClicks = 0
    var dtbRoleBadgeIconClicks = 0
    var dtbBadgeRoleIconClicks = 0

    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = themeMode) {
          Column(modifier = Modifier.width(360.dp)) {
            StudioTopBar(
              title = "TB Chip+Badge",
              trailing = {
                ClipStatusBadge(ClipStatus.RENDERED, Modifier.testTag("tb1_badge"))
                BeatRoleChip(BeatRole.TAKEAWAY, Modifier.testTag("tb1_chip"))
              },
            )
            StudioTopBar(
              title = "TB 3-Item",
              trailing = {
                BeatRoleChip(BeatRole.PROOF, Modifier.testTag("tb2_chip"))
                ClipStatusBadge(ClipStatus.VOICED, Modifier.testTag("tb2_badge"))
                IconButton(
                  onClick = { tbIconClicks++ },
                  modifier = Modifier.size(48.dp).testTag("tb2_icon"),
                ) {
                  Icon(Icons.Outlined.Settings, contentDescription = "TB Settings")
                }
              },
            )
            StudioDetailTopBar(
              title = "DTB Role+Badge",
              onBack = {},
              trailing = {
                BeatRoleChip(BeatRole.TAKEAWAY, Modifier.testTag("dtb_rb_chip"))
                ClipStatusBadge(ClipStatus.RENDERED, Modifier.testTag("dtb_rb_badge"))
              },
            )
            StudioDetailTopBar(
              title = "DTB Badge+Role",
              onBack = {},
              trailing = {
                ClipStatusBadge(ClipStatus.RENDERED, Modifier.testTag("dtb_br_badge"))
                BeatRoleChip(BeatRole.TAKEAWAY, Modifier.testTag("dtb_br_chip"))
              },
            )
            StudioDetailTopBar(
              title = "DTB Role+Long",
              onBack = {},
              trailing = {
                BeatRoleChip(BeatRole.TAKEAWAY, Modifier.testTag("dtb_rl_chip"))
                StatusPill(
                  text = "6/6 Subgraphs Ready",
                  accentColor = StudioSuccess,
                  modifier = Modifier.testTag("dtb_rl_pill"),
                )
              },
            )
            StudioDetailTopBar(
              title = "DTB 3 R+B+I",
              onBack = {},
              trailing = {
                BeatRoleChip(BeatRole.CONTEXT, Modifier.testTag("dtb3_rbi_chip"))
                ClipStatusBadge(ClipStatus.READY, Modifier.testTag("dtb3_rbi_badge"))
                IconButton(
                  onClick = { dtbRoleBadgeIconClicks++ },
                  modifier = Modifier.size(48.dp).testTag("dtb3_rbi_icon"),
                ) {
                  Icon(Icons.Outlined.Settings, contentDescription = "DTB RBI Settings")
                }
              },
            )
            StudioDetailTopBar(
              title = "DTB 3 B+R+I",
              onBack = {},
              trailing = {
                ClipStatusBadge(ClipStatus.RENDERED, Modifier.testTag("dtb3_bri_badge"))
                BeatRoleChip(BeatRole.TAKEAWAY, Modifier.testTag("dtb3_bri_chip"))
                IconButton(
                  onClick = { dtbBadgeRoleIconClicks++ },
                  modifier = Modifier.size(48.dp).testTag("dtb3_bri_icon"),
                ) {
                  Icon(Icons.Outlined.Settings, contentDescription = "DTB BRI Settings")
                }
              },
            )
            StudioDetailTopBar(
              title = "DTB Hook+Voiced",
              onBack = {},
              trailing = {
                ClipStatusBadge(ClipStatus.VOICED, Modifier.testTag("dtb_hv_badge"))
                BeatRoleChip(BeatRole.HOOK, Modifier.testTag("dtb_hv_chip"))
              },
            )
          }
        }
      }
    }

    fun assertSingleLinePill(tag: String, label: String, mode: ThemeMode): DpRect {
      val bounds = composeRule.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
      val height = bounds.bottom - bounds.top
      assertTrue(
        "Expected $mode $tag ('$label') single-line height <= 40.dp, got $height",
        height <= 40.dp,
      )
      val layout = composeRule.onNode(
        hasText(label) and hasAnyAncestor(hasTestTag(tag)),
        useUnmergedTree = true,
      ).fetchTextLayoutResult()
      assertEquals("Expected lineCount == 1 for $mode $tag ('$label')", 1, layout.lineCount)
      assertTrue(
        "Expected no vertical clipping for $mode $tag ('$label') (${layout.size.height} vs ${layout.multiParagraph.height})",
        layout.size.height.toFloat() >= layout.multiParagraph.height - 0.5f,
      )
      assertTrue(
        "Expected rendered width <= layout width for $mode $tag ('$label')",
        layout.getLineRight(0) <= layout.size.width.toFloat() + 0.5f,
      )
      if (!layout.isLineEllipsized(0)) {
        assertFalse("Expected !didOverflowHeight for unellipsized $mode $tag ('$label')", layout.didOverflowHeight)
      }
      return bounds
    }

    fun assertBarGeometry(title: String, orderedBounds: List<DpRect>, mode: ThemeMode) {
      val titleBounds = composeRule.onNodeWithText(title).assertIsDisplayed().getUnclippedBoundsInRoot()
      val titleWidth = titleBounds.right - titleBounds.left
      assertTrue(
        "Expected $mode '$title' width >= 100.dp, got $titleWidth",
        titleWidth >= 100.dp,
      )
      assertTrue(
        "Expected $mode '$title' right (${titleBounds.right}) <= first trailing left (${orderedBounds.first().left})",
        titleBounds.right <= orderedBounds.first().left + 0.5.dp,
      )
      for (i in 0 until orderedBounds.lastIndex) {
        assertTrue(
          "Expected sequential non-overlapping items in $mode '$title' at index $i",
          orderedBounds[i].right <= orderedBounds[i + 1].left + 0.5.dp,
        )
      }
      assertTrue(
        "Expected trailing in $mode '$title' within 360.dp, right=${orderedBounds.last().right}",
        orderedBounds.last().right <= 360.dp + 0.5.dp,
      )
    }

    listOf(ThemeMode.DARK, ThemeMode.LIGHT).forEachIndexed { iteration, mode ->
      themeMode = mode
      composeRule.waitForIdle()

      // 1) StudioTopBar: ClipStatusBadge(RENDERED) + BeatRoleChip(TAKEAWAY)
      val tb1Badge = assertSingleLinePill("tb1_badge", ClipStatus.RENDERED.label, mode)
      val tb1Chip = assertSingleLinePill("tb1_chip", "TAKEAWAY", mode)
      assertBarGeometry("TB Chip+Badge", listOf(tb1Badge, tb1Chip), mode)
      assertTrue("Expected tb1_badge > 60.dp, got ${tb1Badge.right - tb1Badge.left}", (tb1Badge.right - tb1Badge.left) >= 60.dp)
      assertTrue("Expected tb1_chip > 60.dp, got ${tb1Chip.right - tb1Chip.left}", (tb1Chip.right - tb1Chip.left) >= 60.dp)

      // 2) StudioTopBar 3 items: BeatRoleChip(PROOF) + ClipStatusBadge(VOICED) + IconButton(48dp)
      val tb2Chip = assertSingleLinePill("tb2_chip", "PROOF", mode)
      val tb2Badge = assertSingleLinePill("tb2_badge", ClipStatus.VOICED.label, mode)
      val tb2IconNode = composeRule.onNodeWithTag("tb2_icon")
        .assertIsDisplayed()
        .assertWidthIsAtLeast(48.dp)
        .assertHeightIsAtLeast(48.dp)
      val tb2Icon = tb2IconNode.getUnclippedBoundsInRoot()
      assertBarGeometry("TB 3-Item", listOf(tb2Chip, tb2Badge, tb2Icon), mode)
      assertTrue("Expected tb2_chip > 48.dp, got ${tb2Chip.right - tb2Chip.left}", (tb2Chip.right - tb2Chip.left) > 48.dp)
      assertTrue("Expected tb2_badge > 48.dp, got ${tb2Badge.right - tb2Badge.left}", (tb2Badge.right - tb2Badge.left) > 48.dp)
      tb2IconNode.performClick()

      // 3 & 4) StudioDetailTopBar symmetric proportional allocation: Role+Badge vs Badge+Role
      val dtbRbChip = assertSingleLinePill("dtb_rb_chip", "TAKEAWAY", mode)
      val dtbRbBadge = assertSingleLinePill("dtb_rb_badge", ClipStatus.RENDERED.label, mode)
      assertBarGeometry("DTB Role+Badge", listOf(dtbRbChip, dtbRbBadge), mode)

      val dtbBrBadge = assertSingleLinePill("dtb_br_badge", ClipStatus.RENDERED.label, mode)
      val dtbBrChip = assertSingleLinePill("dtb_br_chip", "TAKEAWAY", mode)
      assertBarGeometry("DTB Badge+Role", listOf(dtbBrBadge, dtbBrChip), mode)

      val rbChipW = dtbRbChip.right - dtbRbChip.left
      val rbBadgeW = dtbRbBadge.right - dtbRbBadge.left
      val brBadgeW = dtbBrBadge.right - dtbBrBadge.left
      val brChipW = dtbBrChip.right - dtbBrChip.left
      assertTrue("Expected dtb_rb_chip >= 65.dp (no 48dp crush), got $rbChipW", rbChipW >= 65.dp)
      assertTrue("Expected dtb_rb_badge >= 75.dp, got $rbBadgeW", rbBadgeW >= 75.dp)
      assertTrue("Expected symmetric TAKEAWAY width regardless of order ($rbChipW vs $brChipW)", abs(rbChipW.value - brChipW.value) <= 1.5f)
      assertTrue("Expected symmetric RENDERED width regardless of order ($rbBadgeW vs $brBadgeW)", abs(rbBadgeW.value - brBadgeW.value) <= 1.5f)

      // 5) StudioDetailTopBar: BeatRoleChip(TAKEAWAY) + StatusPill("6/6 Subgraphs Ready")
      val dtbRlChip = assertSingleLinePill("dtb_rl_chip", "TAKEAWAY", mode)
      val dtbRlPill = assertSingleLinePill("dtb_rl_pill", "6/6 Subgraphs Ready", mode)
      assertBarGeometry("DTB Role+Long", listOf(dtbRlChip, dtbRlPill), mode)
      assertTrue("Expected dtb_rl_chip >= 60.dp (no 48dp crush), got ${dtbRlChip.right - dtbRlChip.left}", (dtbRlChip.right - dtbRlChip.left) >= 60.dp)
      assertTrue("Expected dtb_rl_pill >= 80.dp, got ${dtbRlPill.right - dtbRlPill.left}", (dtbRlPill.right - dtbRlPill.left) >= 80.dp)

      // 6) StudioDetailTopBar 3 items: BeatRoleChip(CONTEXT) + ClipStatusBadge(READY) + IconButton(48dp)
      val dtb3RbiChip = assertSingleLinePill("dtb3_rbi_chip", "CONTEXT", mode)
      val dtb3RbiBadge = assertSingleLinePill("dtb3_rbi_badge", ClipStatus.READY.label, mode)
      val dtb3RbiIconNode = composeRule.onNodeWithTag("dtb3_rbi_icon")
        .assertIsDisplayed()
        .assertWidthIsAtLeast(48.dp)
        .assertHeightIsAtLeast(48.dp)
      val dtb3RbiIcon = dtb3RbiIconNode.getUnclippedBoundsInRoot()
      assertBarGeometry("DTB 3 R+B+I", listOf(dtb3RbiChip, dtb3RbiBadge, dtb3RbiIcon), mode)
      assertTrue("Expected dtb3_rbi_chip > 48.dp, got ${dtb3RbiChip.right - dtb3RbiChip.left}", (dtb3RbiChip.right - dtb3RbiChip.left) > 48.dp)
      assertTrue("Expected dtb3_rbi_badge > 48.dp, got ${dtb3RbiBadge.right - dtb3RbiBadge.left}", (dtb3RbiBadge.right - dtb3RbiBadge.left) > 48.dp)
      dtb3RbiIconNode.performClick()

      // 7) StudioDetailTopBar 3 items: ClipStatusBadge(RENDERED) + BeatRoleChip(TAKEAWAY) + IconButton(48dp)
      val dtb3BriBadge = assertSingleLinePill("dtb3_bri_badge", ClipStatus.RENDERED.label, mode)
      val dtb3BriChip = assertSingleLinePill("dtb3_bri_chip", "TAKEAWAY", mode)
      val dtb3BriIconNode = composeRule.onNodeWithTag("dtb3_bri_icon")
        .assertIsDisplayed()
        .assertWidthIsAtLeast(48.dp)
        .assertHeightIsAtLeast(48.dp)
      val dtb3BriIcon = dtb3BriIconNode.getUnclippedBoundsInRoot()
      assertBarGeometry("DTB 3 B+R+I", listOf(dtb3BriBadge, dtb3BriChip, dtb3BriIcon), mode)
      assertTrue("Expected dtb3_bri_badge > 48.dp, got ${dtb3BriBadge.right - dtb3BriBadge.left}", (dtb3BriBadge.right - dtb3BriBadge.left) > 48.dp)
      assertTrue("Expected dtb3_bri_chip > 48.dp, got ${dtb3BriChip.right - dtb3BriChip.left}", (dtb3BriChip.right - dtb3BriChip.left) > 48.dp)
      dtb3BriIconNode.performClick()

      // 8) StudioDetailTopBar fitting case: ClipStatusBadge(VOICED) + BeatRoleChip(HOOK) fit unclipped
      val dtbHvBadge = assertSingleLinePill("dtb_hv_badge", ClipStatus.VOICED.label, mode)
      val dtbHvChip = assertSingleLinePill("dtb_hv_chip", "HOOK", mode)
      assertBarGeometry("DTB Hook+Voiced", listOf(dtbHvBadge, dtbHvChip), mode)
      val hookLayout = composeRule.onNode(
        hasText("HOOK") and hasAnyAncestor(hasTestTag("dtb_hv_chip")),
        useUnmergedTree = true,
      ).fetchTextLayoutResult()
      assertFalse("Expected HOOK to fit without ellipsis alongside VOICED", hookLayout.isLineEllipsized(0))

      assertEquals(iteration + 1, tbIconClicks)
      assertEquals(iteration + 1, dtbRoleBadgeIconClicks)
      assertEquals(iteration + 1, dtbBadgeRoleIconClicks)
    }
  }

  @Test
  @Config(qualifiers = "w480dp-h1000dp-420dpi")
  fun studioTopBars_320dpThreeItemsSubcomposeAndScopeModifiers_noCrashNoOverlap() {
    var detail320Icon1Clicks = 0
    var subcomposeIconClicks = 0
    var weightZeroThrew = false

    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Column {
            Box(modifier = Modifier.width(320.dp)) {
              StudioDetailTopBar(
                title = "320 DTB 3-Item",
                onBack = {},
                trailing = {
                  StatusPill(
                    text = "6/6 Subgraphs Ready",
                    accentColor = StudioSuccess,
                    modifier = Modifier.testTag("d320_pill"),
                  )
                  IconButton(
                    onClick = { detail320Icon1Clicks++ },
                    modifier = Modifier.size(48.dp).testTag("d320_icon1"),
                  ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "D320 S1")
                  }
                  IconButton(
                    onClick = {},
                    modifier = Modifier.size(48.dp).testTag("d320_icon2"),
                  ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "D320 S2")
                  }
                },
              )
            }
            Box(modifier = Modifier.width(320.dp)) {
              StudioTopBar(
                title = "320 TB 3-Item",
                trailing = {
                  StatusPill(
                    text = "6/6 Subgraphs Ready",
                    accentColor = StudioSuccess,
                    modifier = Modifier.testTag("t320_pill"),
                  )
                  IconButton(
                    onClick = {},
                    modifier = Modifier.size(48.dp).testTag("t320_icon1"),
                  ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "T320 S1")
                  }
                  IconButton(
                    onClick = {},
                    modifier = Modifier.size(48.dp).testTag("t320_icon2"),
                  ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "T320 S2")
                  }
                },
              )
            }
            Box(modifier = Modifier.width(360.dp)) {
              StudioTopBar(
                title = "Subcompose+Chip",
                trailing = {
                  ExpressiveButtonGroupSelector(
                    options = listOf("1x", "1.5x"),
                    selectedOption = "1x",
                    labelProvider = { it },
                    onSelect = {},
                    testTagPrefix = "sub_trail",
                  )
                  BeatRoleChip(
                    role = BeatRole.TAKEAWAY,
                    modifier = Modifier.testTag("sub_trail_chip"),
                  )
                  IconButton(
                    onClick = { subcomposeIconClicks++ },
                    modifier = Modifier.size(48.dp).testTag("sub_trail_icon"),
                  ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Sub Trail Settings")
                  }
                },
              )
            }
            Box(modifier = Modifier.width(360.dp)) {
              StudioTopBar(
                title = "Scope Modifiers",
                trailing = {
                  try {
                    Modifier.weight(0f)
                  } catch (_: IllegalArgumentException) {
                    weightZeroThrew = true
                  }
                  Text(
                    text = "Ready",
                    modifier = Modifier
                      .weight(1f, fill = false)
                      .alignByBaseline()
                      .alignBy(FirstBaseline)
                      .align(Alignment.Top)
                      .testTag("scope_text"),
                  )
                  IconButton(
                    onClick = {},
                    modifier = Modifier
                      .size(48.dp)
                      .align(Alignment.Top)
                      .testTag("scope_icon"),
                  ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Scope Settings")
                  }
                },
              )
            }
            Box(modifier = Modifier.width(360.dp)) {
              StudioTopBar(
                title = "Empty Trailing",
                trailing = {},
              )
            }
          }
        }
      }
    }

    assertTrue("Expected StudioTrailingRowScope.weight(0f) to throw IllegalArgumentException", weightZeroThrew)

    // 320dp DetailTopBar 3-item proportional squeeze inside 320dp
    val d320Title = composeRule.onNodeWithText("320 DTB 3-Item").assertIsDisplayed().getUnclippedBoundsInRoot()
    val d320Pill = composeRule.onNodeWithTag("d320_pill").assertIsDisplayed().getUnclippedBoundsInRoot()
    val d320Icon1Node = composeRule.onNodeWithTag("d320_icon1").assertIsDisplayed()
    val d320Icon1 = d320Icon1Node.getUnclippedBoundsInRoot()
    val d320Icon2 = composeRule.onNodeWithTag("d320_icon2").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertTrue((d320Title.right - d320Title.left) >= 100.dp)
    assertTrue((d320Pill.right - d320Pill.left) > 40.dp)
    assertTrue((d320Icon1.right - d320Icon1.left) >= 44.dp)
    assertTrue((d320Icon2.right - d320Icon2.left) >= 44.dp)
    assertTrue(d320Pill.right <= d320Icon1.left + 0.5.dp)
    assertTrue(d320Icon1.right <= d320Icon2.left + 0.5.dp)
    assertTrue(d320Icon2.right <= 320.dp + 0.5.dp)
    d320Icon1Node.performClick()
    assertEquals(1, detail320Icon1Clicks)

    // 320dp StudioTopBar 3-item keeps full 48dp IconButtons
    val t320Title = composeRule.onNodeWithText("320 TB 3-Item").assertIsDisplayed().getUnclippedBoundsInRoot()
    val t320Pill = composeRule.onNodeWithTag("t320_pill").assertIsDisplayed().getUnclippedBoundsInRoot()
    val t320Icon1 = composeRule.onNodeWithTag("t320_icon1").assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
    val t320Icon2 = composeRule.onNodeWithTag("t320_icon2").assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
    assertTrue((t320Title.right - t320Title.left) >= 100.dp)
    assertTrue((t320Pill.right - t320Pill.left) > 48.dp)
    assertTrue(t320Pill.right <= t320Icon1.left + 0.5.dp)
    assertTrue(t320Icon1.right <= t320Icon2.left + 0.5.dp)
    assertTrue(t320Icon2.right <= 320.dp + 0.5.dp)

    // SubcomposeLayout + BeatRoleChip + IconButton inside StudioTopBar
    val subChip = composeRule.onNodeWithTag("sub_trail_chip").assertIsDisplayed().getUnclippedBoundsInRoot()
    val subIconNode = composeRule.onNodeWithTag("sub_trail_icon").assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    val subIcon = subIconNode.getUnclippedBoundsInRoot()
    assertTrue((subChip.bottom - subChip.top) <= 40.dp)
    assertTrue((subChip.right - subChip.left) >= 48.dp)
    assertTrue(subChip.right <= subIcon.left + 0.5.dp)
    assertTrue(subIcon.right <= 360.dp + 0.5.dp)
    subIconNode.performClick()
    assertEquals(1, subcomposeIconClicks)

    // Scope modifiers + empty trailing
    val scopeText = composeRule.onNodeWithTag("scope_text").assertIsDisplayed().getUnclippedBoundsInRoot()
    val scopeIcon = composeRule.onNodeWithTag("scope_icon").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertTrue("Expected top alignment match", abs(scopeText.top.value - scopeIcon.top.value) < 1f)
    composeRule.onNodeWithText("Empty Trailing").assertIsDisplayed()
  }

  private fun rectsOverlap(a: DpRect, b: DpRect): Boolean {
    val xOverlap = a.left < b.right && b.left < a.right
    val yOverlap = a.top < b.bottom && b.top < a.bottom
    return xOverlap && yOverlap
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
