package com.clipstudio.core.designsystem.theme

import androidx.compose.animation.core.TweenSpec
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createComposeRule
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ThemeAndMotionTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun darkThemeProjectsTheTokenPalette() {
    assertEquals(StudioDarkColors.canvas, ClipStudioDarkColorScheme.background)
    assertEquals(StudioDarkColors.surface, ClipStudioDarkColorScheme.surface)
    assertEquals(StudioDarkColors.raised, ClipStudioDarkColorScheme.surfaceContainerHigh)
    assertEquals(StudioDarkColors.ink, ClipStudioDarkColorScheme.onSurface)
    assertEquals(StudioDarkColors.accent, ClipStudioDarkColorScheme.primary)
    assertEquals(StudioDarkColors.onAccent, ClipStudioDarkColorScheme.onPrimary)
    assertEquals(StudioDarkColors.divider, ClipStudioDarkColorScheme.outlineVariant)
    assertEquals(StudioDarkColors.error, ClipStudioDarkColorScheme.error)
    assertEquals(StudioDarkColors.scrim, ClipStudioDarkColorScheme.scrim)
  }

  @Test
  fun lightThemeProjectsTheDerivedPalette() {
    assertEquals(StudioLightColors.canvas, ClipStudioLightColorScheme.background)
    assertEquals(StudioLightColors.ink, ClipStudioLightColorScheme.onSurface)
    assertEquals(StudioLightColors.accent, ClipStudioLightColorScheme.primary)
    assertEquals(StudioLightColors.error, ClipStudioLightColorScheme.error)
  }

  @Test
  fun themeModeSelectsTheSchemeAndTheSemanticRoles() {
    var darkFlag: Boolean? = null
    var lightFlag: Boolean? = null
    var darkColors: StudioColors? = null
    var lightColors: StudioColors? = null

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        darkFlag = isStudioDarkTheme()
        darkColors = studioColors()
      }
      ClipStudioTheme(themeMode = ThemeMode.LIGHT) {
        lightFlag = isStudioDarkTheme()
        lightColors = studioColors()
      }
    }
    composeRule.waitForIdle()

    assertTrue(darkFlag == true)
    assertFalse(lightFlag == true)
    assertEquals(StudioDarkColors, darkColors)
    assertEquals(StudioLightColors, lightColors)
  }

  @Test
  fun motionTokensComeFromTheTokenFile() {
    val expressive = StudioMotionTokens(preference = MotionPreference.EXPRESSIVE)
    assertEquals(StudioMotion.selectionMs, (expressive.effectsSpec<Float>() as TweenSpec<Float>).durationMillis)
    assertEquals(StudioMotion.sheetMs, (expressive.pageEnterSpec<Float>() as TweenSpec<Float>).durationMillis)
    assertEquals(StudioMotion.pressMs, expressive.pressMs)
  }

  @Test
  fun reducedMotionCollapsesEveryDurationWithoutLosingState() {
    val reduced = StudioMotionTokens(preference = MotionPreference.REDUCED)
    assertZeroDurationTween(reduced.spatialSpec<Float>())
    assertZeroDurationTween(reduced.effectsSpec<Float>())
    assertZeroDurationTween(reduced.pageEnterSpec<Float>())
    assertZeroDurationTween(reduced.pageExitSpec<Float>())
    assertEquals(0, reduced.pressMs)
    assertEquals(0, reduced.selectionMs)
    assertEquals(0, reduced.sheetMs)

    var composed: StudioMotionTokens? = null
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        motionPreference = MotionPreference.REDUCED,
      ) {
        composed = LocalStudioMotion.current
      }
    }
    composeRule.waitForIdle()

    val tokens = requireNotNull(composed)
    assertEquals(MotionPreference.REDUCED, tokens.preference)
    assertZeroDurationTween(tokens.pageEnterSpec<Float>())
  }

  @Test
  fun typographyUsesSystemFontsOnly() {
    assertEquals(androidx.compose.ui.text.font.FontFamily.Default, DisplayFontFamily)
    assertEquals(androidx.compose.ui.text.font.FontFamily.Default, BodyFontFamily)
    // No bundled font resource may be referenced by the design system any more.
    assertEquals(32f, StudioType.question.fontSize.value, 0.01f)
    assertEquals(16f, StudioType.action.fontSize.value, 0.01f)
  }

  @Test
  fun shapesUseTheTokenRadii() {
    assertEquals(CornerSize(StudioRadius.thumbnail), ClipStudioShapes.extraSmall.topStart)
    assertEquals(CornerSize(StudioRadius.action), ClipStudioShapes.small.topStart)
    assertEquals(CornerSize(StudioRadius.preview), ClipStudioShapes.medium.topStart)
    assertEquals(CornerSize(StudioRadius.sheetTop), ClipStudioShapes.large.topStart)
  }

  @Test
  fun legacyPaletteNamesAreTokenAliases() {
    assertEquals(StudioDarkColors.canvas, ChartreuseTonalPalette.Neutral4)
    assertEquals(StudioDarkColors.surface, ChartreuseTonalPalette.Neutral10)
    assertEquals(StudioDarkColors.raised, ChartreuseTonalPalette.Neutral12)
    assertEquals(StudioDarkColors.divider, ChartreuseTonalPalette.NeutralVariant30)
    assertEquals(StudioDarkColors.accent, ChartreuseElectric)
    assertEquals(StudioDarkColors.canvas.toArgb(), StudioStageObsidian.toArgb())
  }

  private fun assertZeroDurationTween(spec: Any) {
    assertTrue("Expected TweenSpec but got ${spec::class.simpleName}", spec is TweenSpec<*>)
    assertEquals(0, (spec as TweenSpec<*>).durationMillis)
  }
}
