package com.clipstudio.core.designsystem.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.graphics.ColorUtils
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
  fun motionPreference_reduced_returns0msForAllSpecs() {
    val direct = StudioMotionTokens(preference = MotionPreference.REDUCED)
    assertZeroDurationTween(direct.spatialSpec<Float>())
    assertZeroDurationTween(direct.effectsSpec<Float>())
    assertZeroDurationTween(direct.pageEnterSpec<Float>())
    assertZeroDurationTween(direct.pageExitSpec<Float>())

    var composedTokens: StudioMotionTokens? = null
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        motionPreference = MotionPreference.REDUCED,
      ) {
        composedTokens = LocalStudioMotion.current
      }
    }
    composeRule.waitForIdle()

    val tokens = requireNotNull(composedTokens)
    assertEquals(MotionPreference.REDUCED, tokens.preference)
    assertZeroDurationTween(tokens.spatialSpec<Float>())
    assertZeroDurationTween(tokens.effectsSpec<Float>())
    assertZeroDurationTween(tokens.pageEnterSpec<Float>())
    assertZeroDurationTween(tokens.pageExitSpec<Float>())
  }

  @Test
  fun motionPreference_expressiveAndCalm_returnExpectedNonZeroSpecs() {
    var expressive: StudioMotionTokens? = null
    var calm: StudioMotionTokens? = null

    composeRule.setContent {
      ClipStudioTheme(motionPreference = MotionPreference.EXPRESSIVE) {
        expressive = LocalStudioMotion.current
      }
      ClipStudioTheme(motionPreference = MotionPreference.CALM) {
        calm = LocalStudioMotion.current
      }
    }
    composeRule.waitForIdle()

    val exp = requireNotNull(expressive)
    val expSpatial = exp.spatialSpec<Float>() as SpringSpec<Float>
    assertEquals(0.78f, expSpatial.dampingRatio, 0.001f)
    assertEquals(Spring.StiffnessMediumLow, expSpatial.stiffness, 0.001f)
    assertEquals(150, (exp.effectsSpec<Float>() as TweenSpec<Float>).durationMillis)
    assertEquals(300, (exp.pageEnterSpec<Float>() as TweenSpec<Float>).durationMillis)
    assertEquals(150, (exp.pageExitSpec<Float>() as TweenSpec<Float>).durationMillis)

    val cal = requireNotNull(calm)
    assertEquals(250, (cal.spatialSpec<Float>() as TweenSpec<Float>).durationMillis)
    assertEquals(150, (cal.effectsSpec<Float>() as TweenSpec<Float>).durationMillis)
    assertEquals(300, (cal.pageEnterSpec<Float>() as TweenSpec<Float>).durationMillis)
    assertEquals(150, (cal.pageExitSpec<Float>() as TweenSpec<Float>).durationMillis)
  }

  @Test
  fun colorTokens_darkAndLightThemes_obsidianAndSemanticContrast() {
    assertEquals(Color(0xFF0B0D0F), ChartreuseTonalPalette.Neutral4)
    assertEquals(Color(0xFF0B0D0F), StudioStageObsidian)
    assertEquals(StudioDangerDark, ClipStudioDarkColorScheme.error)
    assertEquals(StudioDangerLightText, ClipStudioLightColorScheme.error)
    assertEquals(Color(0xFF1AA174), StudioSuccess)
    assertEquals(Color(0xFF34D399), StudioSuccessDarkText)
    assertEquals(Color(0xFF009CEB), StudioInfo)
    assertEquals(Color(0xFFF09D00), StudioWarning)
    assertEquals(Color(0xFFDC2626), StudioDanger)
    assertEquals(Color(0xFFFF6E63), StudioDangerDark)
    assertEquals(Color(0xFFB31919), StudioDangerLightText)

    val darkSurface = ChartreuseTonalPalette.Neutral10.toArgb()
    listOf(StudioSuccess, StudioSuccessDarkText, StudioInfo, StudioWarning, StudioDangerDark)
      .forEach { fg ->
        val contrast = ColorUtils.calculateContrast(fg.toArgb(), darkSurface)
        assertTrue("Expected >= 4.5:1 contrast for $fg on Neutral10, got $contrast", contrast >= 4.5)
      }

    // Light error token must pass WCAG AA on both surface (#FFFFFF) and background (#F5F7F4)
    val lightSurface = ClipStudioLightColorScheme.surface.toArgb()
    val lightBackground = ClipStudioLightColorScheme.background.toArgb()
    val lightSurfaceHigh = ClipStudioLightColorScheme.surfaceContainerHigh.toArgb()
    assertTrue(
      "ClipStudioLightColorScheme.error on light surface must be >= 4.5:1",
      ColorUtils.calculateContrast(ClipStudioLightColorScheme.error.toArgb(), lightSurface) >= 4.5,
    )
    assertTrue(
      "ClipStudioLightColorScheme.error on light background must be >= 4.5:1",
      ColorUtils.calculateContrast(ClipStudioLightColorScheme.error.toArgb(), lightBackground) >= 4.5,
    )
    assertTrue(
      "StudioDangerLightText on StudioErrorContainerLight must be >= 4.5:1",
      ColorUtils.calculateContrast(StudioDangerLightText.toArgb(), StudioErrorContainerLight.toArgb()) >= 4.5,
    )

    // Light StatusPill(0.14f) contrast with StudioDangerLightText on light surface & surfaceContainerHigh
    val lightDangerPillBgSurface = ColorUtils.compositeColors(
      StudioDangerLightText.copy(alpha = 0.14f).toArgb(),
      lightSurface,
    )
    val lightDangerPillBgHigh = ColorUtils.compositeColors(
      StudioDangerLightText.copy(alpha = 0.14f).toArgb(),
      lightSurfaceHigh,
    )
    assertTrue(
      "StudioDangerLightText in Light StatusPill on surface must be >= 4.5:1",
      ColorUtils.calculateContrast(StudioDangerLightText.toArgb(), lightDangerPillBgSurface) >= 4.5,
    )
    assertTrue(
      "StudioDangerLightText in Light StatusPill on surfaceContainerHigh must be >= 4.5:1",
      ColorUtils.calculateContrast(StudioDangerLightText.toArgb(), lightDangerPillBgHigh) >= 4.5,
    )

    // Dark StatusPill(0.14f) contrast with StudioSuccessDarkText on Neutral10, Neutral12, Neutral17
    listOf(
      "Neutral10" to ChartreuseTonalPalette.Neutral10.toArgb(),
      "Neutral12" to ChartreuseTonalPalette.Neutral12.toArgb(),
      "Neutral17" to ChartreuseTonalPalette.Neutral17.toArgb(),
    ).forEach { (surfaceName, bgArgb) ->
      val pillBg = ColorUtils.compositeColors(
        StudioSuccessDarkText.copy(alpha = 0.14f).toArgb(),
        bgArgb,
      )
      val contrast = ColorUtils.calculateContrast(StudioSuccessDarkText.toArgb(), pillBg)
      assertTrue(
        "StudioSuccessDarkText in Dark StatusPill on $surfaceName must be >= 4.5:1, got $contrast",
        contrast >= 4.5,
      )
    }

    // All 8 (BannerSeverity, dark/light) banner action & body text (onContainer) and accent pairs
    val darkBannerTriples = listOf(
      Triple(StudioInfo, StudioInfoOnContainerDark, StudioInfoContainerDark),
      Triple(StudioSuccessDarkText, StudioSuccessOnContainerDark, StudioSuccessContainerDark),
      Triple(StudioWarning, StudioWarningOnContainerDark, StudioWarningContainerDark),
      Triple(StudioDangerDark, StudioErrorOnContainerDark, StudioErrorContainerDark),
    )
    val lightBannerTriples = listOf(
      Triple(StudioInfoLightText, StudioInfoOnContainerLight, StudioInfoContainerLight),
      Triple(StudioSuccessLightText, StudioSuccessOnContainerLight, StudioSuccessContainerLight),
      Triple(StudioWarningLightText, StudioWarningOnContainerLight, StudioWarningContainerLight),
      Triple(StudioDangerLightText, StudioErrorOnContainerLight, StudioErrorContainerLight),
    )
    (darkBannerTriples + lightBannerTriples).forEach { (accent, onContainer, container) ->
      val onContainerContrast = ColorUtils.calculateContrast(onContainer.toArgb(), container.toArgb())
      assertTrue(
        "Expected >= 4.5:1 contrast for onContainer $onContainer on $container, got $onContainerContrast",
        onContainerContrast >= 4.5,
      )
      val accentContrast = ColorUtils.calculateContrast(accent.toArgb(), container.toArgb())
      assertTrue(
        "Expected >= 4.5:1 contrast for accent $accent on $container, got $accentContrast",
        accentContrast >= 4.5,
      )
    }

    var darkFlag = false
    var lightFlag = true
    var darkSemantic: StudioSemanticColors? = null
    var lightSemantic: StudioSemanticColors? = null
    var darkDanger: Color? = null
    var lightDanger: Color? = null
    var darkSuccess: Color? = null
    var darkInfo: Color? = null
    var darkWarning: Color? = null

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        darkFlag = isStudioDarkTheme()
        darkSemantic = studioSemanticColors()
        darkDanger = studioDangerAccent()
        darkSuccess = studioSuccessAccent()
        darkInfo = studioInfoAccent()
        darkWarning = studioWarningAccent()
      }
      ClipStudioTheme(themeMode = ThemeMode.LIGHT) {
        lightFlag = isStudioDarkTheme()
        lightSemantic = studioSemanticColors()
        lightDanger = studioDangerAccent()
      }
    }
    composeRule.waitForIdle()

    assertTrue(darkFlag)
    assertFalse(lightFlag)
    assertEquals(StudioDangerDark, darkDanger)
    assertEquals(StudioSuccessDarkText, darkSuccess)
    assertEquals(StudioInfo, darkInfo)
    assertEquals(StudioWarning, darkWarning)
    assertEquals(StudioErrorContainerDark, darkSemantic?.errorContainer)
    assertEquals(StudioDangerLightText, lightDanger)
    assertEquals(StudioErrorContainerLight, lightSemantic?.errorContainer)
  }

  private fun assertZeroDurationTween(spec: Any) {
    assertTrue("Expected TweenSpec but got ${spec::class.simpleName}", spec is TweenSpec<*>)
    assertEquals(0, (spec as TweenSpec<*>).durationMillis)
  }
}
