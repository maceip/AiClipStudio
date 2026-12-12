package com.clipstudio.core.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioErrorContainerDark
import com.clipstudio.core.designsystem.theme.StudioErrorContainerLight
import com.clipstudio.core.designsystem.theme.StudioSuccessContainerDark
import com.clipstudio.core.designsystem.theme.studioSemanticColorsFor
import com.clipstudio.core.model.BannerSeverity
import com.clipstudio.core.model.FeedbackBannerMessage
import com.clipstudio.core.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
class StudioFeedbackBannerTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun feedbackBanner_allFourSeverities_renderExpectedIconsInDarkAndLight() {
    val themeModeState = androidx.compose.runtime.mutableStateOf(ThemeMode.DARK)
    composeRule.setContent {
      ClipStudioTheme(themeMode = themeModeState.value) {
        Column(modifier = Modifier.width(380.dp).padding(8.dp)) {
          StudioFeedbackBanner(
            message = FeedbackBannerMessage("Info msg", BannerSeverity.INFO),
            testTag = "banner_info",
          )
          StudioFeedbackBanner(
            message = FeedbackBannerMessage("Success msg", BannerSeverity.SUCCESS),
            testTag = "banner_success",
          )
          StudioFeedbackBanner(
            message = FeedbackBannerMessage("Warning msg", BannerSeverity.WARNING),
            testTag = "banner_warning",
          )
          StudioFeedbackBanner(
            message = FeedbackBannerMessage("Error msg", BannerSeverity.ERROR),
            testTag = "banner_error",
          )
        }
      }
    }

    listOf(ThemeMode.DARK to StudioErrorContainerDark, ThemeMode.LIGHT to StudioErrorContainerLight)
      .forEach { (themeMode, expectedErrorBg) ->
        themeModeState.value = themeMode
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("banner_info").assertIsDisplayed()
        composeRule.onNodeWithText("Info msg").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Information").assertIsDisplayed()

        composeRule.onNodeWithTag("banner_success").assertIsDisplayed()
        composeRule.onNodeWithText("Success msg").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Success").assertIsDisplayed()

        composeRule.onNodeWithTag("banner_warning").assertIsDisplayed()
        composeRule.onNodeWithText("Warning msg").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Warning").assertIsDisplayed()

        composeRule.onNodeWithTag("banner_error").assertIsDisplayed()
        composeRule.onNodeWithText("Error msg").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Error").assertIsDisplayed()

        val errorPixels = composeRule.onNodeWithTag("banner_error").captureToImage().toPixelMap()
        val sampledBg = errorPixels[errorPixels.width - 6, errorPixels.height / 2]
        assertColorClose(expectedErrorBg, sampledBg)
        assertNotEquals(StudioSuccessContainerDark, sampledBg)
      }
  }

  @Test
  fun feedbackBanner_errorAloneNeverRendersSuccessOrGreenIcon() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(380.dp)) {
          StudioFeedbackBanner(
            message = FeedbackBannerMessage("Ditto weights failed", BannerSeverity.ERROR),
            testTag = "only_error_banner",
          )
        }
      }
    }

    composeRule.onNodeWithContentDescription("Error").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Success").assertDoesNotExist()
  }

  @Test
  fun feedbackBanner_actionAndDismiss_have48dpTouchTargetsAndInvokeCallbacks() {
    var actionClicks = 0
    var dismissClicks = 0

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.width(380.dp)) {
          StudioFeedbackBanner(
            message = FeedbackBannerMessage(
              text = "Model download failed due to network timeout.",
              severity = BannerSeverity.ERROR,
              actionLabel = "Retry",
              isDismissible = true,
            ),
            onAction = { actionClicks++ },
            onDismiss = { dismissClicks++ },
            testTag = "err_banner",
          )
        }
      }
    }

    composeRule.onNodeWithTag("err_banner_action")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .performClick()

    composeRule.onNodeWithTag("err_banner_dismiss")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .performClick()

    assertEquals(1, actionClicks)
    assertEquals(1, dismissClicks)
  }

  @Test
  @Config(qualifiers = "w360dp-h780dp-420dpi")
  fun feedbackBanner_narrowAndLargeFont_keepsTextAndActionsUnclipped() {
    composeRule.setContent {
      val current = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1.5f),
      ) {
        ClipStudioTheme(themeMode = ThemeMode.DARK) {
          Box(modifier = Modifier.width(340.dp)) {
            StudioFeedbackBanner(
              message = FeedbackBannerMessage(
                text = "Ditto Video Clone requires all 6 subgraph weights before enrolling your portrait.",
                severity = BannerSeverity.WARNING,
                actionLabel = "Open Model Manager",
                isDismissible = true,
              ),
              onAction = {},
              onDismiss = {},
              testTag = "narrow_banner",
            )
          }
        }
      }
    }

    val bannerBounds = composeRule.onNodeWithTag("narrow_banner").getUnclippedBoundsInRoot()
    val textBounds = composeRule
      .onNodeWithText("Ditto Video Clone requires all 6 subgraph weights before enrolling your portrait.")
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()
    val actionBounds = composeRule.onNodeWithTag("narrow_banner_action")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    val dismissBounds = composeRule.onNodeWithTag("narrow_banner_dismiss")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    assertTrue(
      "Action should stack under message on narrow/large-font layout",
      actionBounds.top >= textBounds.bottom,
    )
    assertTrue(
      "Action must not overlap dismiss icon",
      actionBounds.right <= dismissBounds.left + 1.dp,
    )
    assertTrue("Action should fit within banner right edge", actionBounds.right <= bannerBounds.right)
    assertTrue("Dismiss should fit within banner right edge", dismissBounds.right <= bannerBounds.right)
  }

  @Test
  @Config(qualifiers = "w480dp-h900dp-420dpi")
  fun feedbackBanner_long47CharActionLabelAt390dp_stacksAndKeepsMessageWidthAtLeast160dp() {
    val messageText = "Ditto TalkingHead subgraphs require local verification before rendering MP4 video."
    val long47Action = "Download All Six Subgraph Model Files Right Now"
    val mid22Action = "Open Model Manager Now"
    assertEquals(47, long47Action.length)

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Column(modifier = Modifier.width(390.dp)) {
          StudioFeedbackBanner(
            message = FeedbackBannerMessage(
              text = messageText,
              severity = BannerSeverity.ERROR,
              actionLabel = long47Action,
              isDismissible = true,
            ),
            onAction = {},
            onDismiss = {},
            testTag = "long47_banner",
          )
          StudioFeedbackBanner(
            message = FeedbackBannerMessage(
              text = "Storage verification recommended before download.",
              severity = BannerSeverity.WARNING,
              actionLabel = mid22Action,
              isDismissible = true,
            ),
            onAction = {},
            onDismiss = {},
            testTag = "mid22_banner",
          )
        }
      }
    }

    val banner47Bounds = composeRule.onNodeWithTag("long47_banner").getUnclippedBoundsInRoot()
    val text47Node = composeRule.onNodeWithText(messageText).assertIsDisplayed()
    val text47Bounds = text47Node.getUnclippedBoundsInRoot()
    val action47Bounds = composeRule.onNodeWithTag("long47_banner_action")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    val dismiss47Bounds = composeRule.onNodeWithTag("long47_banner_dismiss")
      .assertIsDisplayed()
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()

    val text47Width = text47Bounds.right - text47Bounds.left
    assertTrue("Expected message text width >= 160.dp, got $text47Width", text47Width >= 160.dp)
    assertTrue("Expected 47-char action to stack below text", action47Bounds.top >= text47Bounds.bottom)
    assertTrue("Expected action right <= dismiss left", action47Bounds.right <= dismiss47Bounds.left + 1.dp)
    assertTrue("Expected action inside banner", action47Bounds.right <= banner47Bounds.right)
    assertTrue("Expected dismiss inside banner", dismiss47Bounds.right <= banner47Bounds.right)

    val action47TextLayout = composeRule
      .onNodeWithText(long47Action, useUnmergedTree = true)
      .fetchTextLayoutResult()
    assertTrue("Expected <= 2 lines for action button", action47TextLayout.lineCount <= 2)

    val text22Bounds = composeRule
      .onNodeWithText("Storage verification recommended before download.")
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()
    val action22Bounds = composeRule.onNodeWithTag("mid22_banner_action")
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()
    val text22Width = text22Bounds.right - text22Bounds.left
    assertTrue("Expected 22-char banner text width >= 160.dp, got $text22Width", text22Width >= 160.dp)
    assertTrue("Expected 22-char action to stack below text", action22Bounds.top >= text22Bounds.bottom)
  }

  @Test
  fun feedbackBanner_allEightThemeSeverityActionButtons_haveWcagAAContrastAndInvokeAction() {
    val themeModeState = androidx.compose.runtime.mutableStateOf(ThemeMode.DARK)
    val clickCounts = mutableMapOf<BannerSeverity, Int>()
    composeRule.setContent {
      ClipStudioTheme(themeMode = themeModeState.value) {
        Column(modifier = Modifier.width(420.dp)) {
          BannerSeverity.entries.forEach { severity ->
            StudioFeedbackBanner(
              message = FeedbackBannerMessage(
                text = "Status message for ${severity.name}",
                severity = severity,
                actionLabel = "Inspect",
                isDismissible = false,
              ),
              onAction = { clickCounts[severity] = (clickCounts[severity] ?: 0) + 1 },
              testTag = "act_${severity.name}",
            )
          }
        }
      }
    }

    listOf(ThemeMode.DARK to true, ThemeMode.LIGHT to false).forEach { (mode, isDark) ->
      themeModeState.value = mode
      composeRule.waitForIdle()
      val semantic = studioSemanticColorsFor(isDark)

      BannerSeverity.entries.forEach { severity ->
        val (expectedBg, expectedFg) = when (severity) {
          BannerSeverity.INFO -> semantic.infoContainer to semantic.infoOnContainer
          BannerSeverity.SUCCESS -> semantic.successContainer to semantic.successOnContainer
          BannerSeverity.WARNING -> semantic.warningContainer to semantic.warningOnContainer
          BannerSeverity.ERROR -> semantic.errorContainer to semantic.errorOnContainer
        }
        val actionNode = composeRule.onNodeWithTag("act_${severity.name}_action")
        actionNode.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val pixels = actionNode.captureToImage().toPixelMap()
        var maxContrast = 0.0
        for (y in 0 until pixels.height) {
          for (x in 0 until pixels.width) {
            val c = ColorUtils.calculateContrast(pixels[x, y].toArgb(), expectedBg.toArgb())
            if (c > maxContrast) maxContrast = c
          }
        }
        assertTrue(
          "Expected $mode $severity action text pixels to achieve >= 4.5:1 against $expectedBg (onContainer=$expectedFg), got $maxContrast",
          maxContrast >= 4.5,
        )
        actionNode.performClick()
      }
    }

    BannerSeverity.entries.forEach { severity ->
      assertEquals(2, clickCounts[severity])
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

  private fun assertColorClose(expected: Color, actual: Color) {
    assertTrue(
      "Expected color ~$expected but got $actual",
      abs(expected.red - actual.red) < 0.05f &&
        abs(expected.green - actual.green) < 0.05f &&
        abs(expected.blue - actual.blue) < 0.05f,
    )
  }
}
