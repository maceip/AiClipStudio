package com.clipstudio.core.designsystem.theme

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

val LocalNavAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

val LocalStudioDarkTheme = staticCompositionLocalOf<Boolean?> { null }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ClipStudioTheme(
  themeMode: ThemeMode = ThemeMode.SYSTEM,
  dynamicColor: Boolean = false,
  motionPreference: MotionPreference = MotionPreference.EXPRESSIVE,
  content: @Composable () -> Unit,
) {
  val isDark = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
  }

  val context = LocalContext.current
  val colorScheme = when {
    dynamicColor && isDark -> dynamicDarkColorScheme(context)
    dynamicColor && !isDark -> dynamicLightColorScheme(context)
    isDark -> ClipStudioDarkColorScheme
    else -> ClipStudioLightColorScheme
  }

  val motionScheme = when (motionPreference) {
    MotionPreference.EXPRESSIVE -> MotionScheme.expressive()
    MotionPreference.CALM, MotionPreference.REDUCED -> MotionScheme.standard()
  }

  val motionTokens = StudioMotionTokens(preference = motionPreference)

  CompositionLocalProvider(
    LocalStudioMotion provides motionTokens,
    LocalStudioDarkTheme provides isDark,
  ) {
    MaterialExpressiveTheme(
      colorScheme = colorScheme,
      motionScheme = motionScheme,
      typography = ClipStudioTypography,
      shapes = ClipStudioShapes,
      content = content,
    )
  }
}
