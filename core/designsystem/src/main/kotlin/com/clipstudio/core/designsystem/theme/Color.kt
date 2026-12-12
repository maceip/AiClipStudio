package com.clipstudio.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Token-backed colour roles.
 *
 * [StudioDarkColors] is docs/super-story/system/tokens.json verbatim. [StudioLightColors] is derived
 * from it by tools/design-system/generate_tokens.py; the style guide specifies one palette only.
 * New code should read [studioColors] instead of the legacy names below.
 */

/**
 * Legacy tonal-ramp names, kept so call sites that have not moved to [StudioColors] still compile.
 * Every entry is a token role; there is no separate tonal palette any more.
 */
object ChartreuseTonalPalette {
  val Seed: Color = StudioDarkColors.accent

  val Primary10: Color = StudioDarkColors.onAccent
  val Primary20: Color = StudioDarkColors.onAccent
  val Primary30: Color = StudioDarkColors.pressed
  val Primary40: Color = StudioLightColors.accent
  val Primary80: Color = StudioDarkColors.accent
  val Primary90: Color = StudioDarkColors.accent
  val Primary95: Color = StudioLightColors.surface
  val Primary100: Color = StudioLightColors.raised

  val Neutral4: Color = StudioDarkColors.canvas
  val Neutral6: Color = StudioDarkColors.surface
  val Neutral10: Color = StudioDarkColors.surface
  val Neutral12: Color = StudioDarkColors.raised
  val Neutral17: Color = StudioDarkColors.raised
  val Neutral22: Color = StudioDarkColors.divider
  val Neutral87: Color = StudioLightColors.canvas
  val Neutral90: Color = StudioLightColors.canvas
  val Neutral92: Color = StudioLightColors.canvas
  val Neutral94: Color = StudioLightColors.surface
  val Neutral96: Color = StudioLightColors.surface
  val Neutral98: Color = StudioLightColors.surface
  val Neutral100: Color = StudioLightColors.raised

  val NeutralVariant30: Color = StudioDarkColors.divider
  val NeutralVariant50: Color = StudioDarkColors.outline
  val NeutralVariant60: Color = StudioDarkColors.outline
  val NeutralVariant80: Color = StudioDarkColors.divider
  val NeutralVariant90: Color = StudioLightColors.divider
}

// Legacy single-purpose names, now token aliases.
val ChartreuseElectric: Color = StudioDarkColors.accent
val ChartreuseBright: Color = StudioDarkColors.accent
val ChartreuseSoftContainer: Color = StudioLightColors.surface
val ChartreuseDeep: Color = StudioLightColors.accent
val ChartreuseForest: Color = StudioDarkColors.pressed
val ChartreuseInk: Color = StudioDarkColors.onAccent

val StudioStageObsidian: Color = StudioDarkColors.canvas

val StudioSuccess: Color = StudioDarkColors.success
val StudioSuccessDarkText: Color = StudioDarkColors.success
val StudioSuccessLightText: Color = StudioLightColors.success
val StudioInfo: Color = StudioDarkColors.muted
val StudioInfoLightText: Color = StudioLightColors.muted
val StudioDanger: Color = StudioDarkColors.error
val StudioDangerDark: Color = StudioDarkColors.error
val StudioDangerLightText: Color = StudioLightColors.error
val StudioWarning: Color = StudioDarkColors.warning
val StudioWarningLightText: Color = StudioLightColors.warning

val StudioSuccessContainerDark: Color = StudioDarkColors.surface
val StudioSuccessOnContainerDark: Color = StudioDarkColors.success
val StudioSuccessContainerLight: Color = StudioLightColors.surface
val StudioSuccessOnContainerLight: Color = StudioLightColors.success

val StudioInfoContainerDark: Color = StudioDarkColors.surface
val StudioInfoOnContainerDark: Color = StudioDarkColors.muted
val StudioInfoContainerLight: Color = StudioLightColors.surface
val StudioInfoOnContainerLight: Color = StudioLightColors.muted

val StudioWarningContainerDark: Color = StudioDarkColors.surface
val StudioWarningOnContainerDark: Color = StudioDarkColors.warning
val StudioWarningContainerLight: Color = StudioLightColors.surface
val StudioWarningOnContainerLight: Color = StudioLightColors.warning

val StudioErrorContainerDark: Color = StudioDarkColors.raised
val StudioErrorOnContainerDark: Color = StudioDarkColors.error
val StudioErrorContainerLight: Color = StudioLightColors.raised
val StudioErrorOnContainerLight: Color = StudioLightColors.error

/**
 * Material 3 scheme projected from the token roles. The tokens are the source of truth; this
 * projection exists only so Material components inherit the same palette.
 */
val ClipStudioDarkColorScheme = darkColorScheme(
  primary = StudioDarkColors.accent,
  onPrimary = StudioDarkColors.onAccent,
  primaryContainer = StudioDarkColors.raised,
  onPrimaryContainer = StudioDarkColors.ink,
  primaryFixed = StudioDarkColors.accent,
  primaryFixedDim = StudioDarkColors.pressed,
  onPrimaryFixed = StudioDarkColors.onAccent,
  onPrimaryFixedVariant = StudioDarkColors.onAccent,
  secondary = StudioDarkColors.muted,
  onSecondary = StudioDarkColors.canvas,
  secondaryContainer = StudioDarkColors.surface,
  onSecondaryContainer = StudioDarkColors.ink,
  secondaryFixed = StudioDarkColors.muted,
  secondaryFixedDim = StudioDarkColors.muted,
  onSecondaryFixed = StudioDarkColors.canvas,
  onSecondaryFixedVariant = StudioDarkColors.canvas,
  tertiary = StudioDarkColors.outline,
  onTertiary = StudioDarkColors.canvas,
  tertiaryContainer = StudioDarkColors.surface,
  onTertiaryContainer = StudioDarkColors.ink,
  tertiaryFixed = StudioDarkColors.outline,
  tertiaryFixedDim = StudioDarkColors.outline,
  onTertiaryFixed = StudioDarkColors.canvas,
  onTertiaryFixedVariant = StudioDarkColors.canvas,
  background = StudioDarkColors.canvas,
  onBackground = StudioDarkColors.ink,
  surface = StudioDarkColors.surface,
  onSurface = StudioDarkColors.ink,
  surfaceVariant = StudioDarkColors.raised,
  onSurfaceVariant = StudioDarkColors.muted,
  surfaceContainerLowest = StudioDarkColors.canvas,
  surfaceContainerLow = StudioDarkColors.surface,
  surfaceContainer = StudioDarkColors.surface,
  surfaceContainerHigh = StudioDarkColors.raised,
  surfaceContainerHighest = StudioDarkColors.raised,
  outline = StudioDarkColors.outline,
  outlineVariant = StudioDarkColors.divider,
  error = StudioDarkColors.error,
  onError = StudioDarkColors.canvas,
  errorContainer = StudioDarkColors.raised,
  onErrorContainer = StudioDarkColors.error,
  inverseSurface = StudioDarkColors.ink,
  inverseOnSurface = StudioDarkColors.canvas,
  inversePrimary = StudioDarkColors.pressed,
  scrim = StudioDarkColors.scrim,
)

val ClipStudioLightColorScheme = lightColorScheme(
  primary = StudioLightColors.accent,
  onPrimary = StudioLightColors.onAccent,
  primaryContainer = StudioLightColors.raised,
  onPrimaryContainer = StudioLightColors.ink,
  primaryFixed = StudioLightColors.accent,
  primaryFixedDim = StudioLightColors.pressed,
  onPrimaryFixed = StudioLightColors.onAccent,
  onPrimaryFixedVariant = StudioLightColors.onAccent,
  secondary = StudioLightColors.muted,
  onSecondary = StudioLightColors.raised,
  secondaryContainer = StudioLightColors.surface,
  onSecondaryContainer = StudioLightColors.ink,
  secondaryFixed = StudioLightColors.muted,
  secondaryFixedDim = StudioLightColors.muted,
  onSecondaryFixed = StudioLightColors.raised,
  onSecondaryFixedVariant = StudioLightColors.raised,
  tertiary = StudioLightColors.outline,
  onTertiary = StudioLightColors.raised,
  tertiaryContainer = StudioLightColors.surface,
  onTertiaryContainer = StudioLightColors.ink,
  tertiaryFixed = StudioLightColors.outline,
  tertiaryFixedDim = StudioLightColors.outline,
  onTertiaryFixed = StudioLightColors.raised,
  onTertiaryFixedVariant = StudioLightColors.raised,
  background = StudioLightColors.canvas,
  onBackground = StudioLightColors.ink,
  surface = StudioLightColors.surface,
  onSurface = StudioLightColors.ink,
  surfaceVariant = StudioLightColors.raised,
  onSurfaceVariant = StudioLightColors.muted,
  surfaceContainerLowest = StudioLightColors.canvas,
  surfaceContainerLow = StudioLightColors.surface,
  surfaceContainer = StudioLightColors.surface,
  surfaceContainerHigh = StudioLightColors.raised,
  surfaceContainerHighest = StudioLightColors.raised,
  outline = StudioLightColors.outline,
  outlineVariant = StudioLightColors.divider,
  error = StudioLightColors.error,
  onError = StudioLightColors.raised,
  errorContainer = StudioLightColors.surface,
  onErrorContainer = StudioLightColors.error,
  inverseSurface = StudioLightColors.ink,
  inverseOnSurface = StudioLightColors.canvas,
  inversePrimary = StudioLightColors.accent,
  scrim = StudioLightColors.scrim,
)

@Immutable
data class StudioSemanticColors(
  val infoAccent: Color,
  val infoContainer: Color,
  val infoOnContainer: Color,
  val successAccent: Color,
  val successContainer: Color,
  val successOnContainer: Color,
  val warningAccent: Color,
  val warningContainer: Color,
  val warningOnContainer: Color,
  val errorAccent: Color,
  val errorContainer: Color,
  val errorOnContainer: Color,
)

fun studioSemanticColorsFor(isDark: Boolean): StudioSemanticColors {
  val colors = if (isDark) StudioDarkColors else StudioLightColors
  return StudioSemanticColors(
    infoAccent = colors.muted,
    infoContainer = colors.surface,
    infoOnContainer = colors.muted,
    successAccent = colors.success,
    successContainer = colors.surface,
    successOnContainer = colors.success,
    warningAccent = colors.warning,
    warningContainer = colors.surface,
    warningOnContainer = colors.warning,
    errorAccent = colors.error,
    errorContainer = colors.raised,
    errorOnContainer = colors.error,
  )
}

@Composable
@ReadOnlyComposable
fun isStudioDarkTheme(): Boolean =
  LocalStudioDarkTheme.current ?: (MaterialTheme.colorScheme.surface.luminance() < 0.5f)

@Composable
@ReadOnlyComposable
fun studioColors(): StudioColors = if (isStudioDarkTheme()) StudioDarkColors else StudioLightColors

@Composable
@ReadOnlyComposable
fun studioComponentTokens(): StudioComponentTokens = studioComponentTokens(studioColors())

@Composable
@ReadOnlyComposable
fun studioSemanticColors(): StudioSemanticColors = studioSemanticColorsFor(isStudioDarkTheme())

@Composable
@ReadOnlyComposable
fun studioDangerAccent(): Color = studioSemanticColors().errorAccent

@Composable
@ReadOnlyComposable
fun studioSuccessAccent(): Color = studioSemanticColors().successAccent

@Composable
@ReadOnlyComposable
fun studioInfoAccent(): Color = studioSemanticColors().infoAccent

@Composable
@ReadOnlyComposable
fun studioWarningAccent(): Color = studioSemanticColors().warningAccent

// The compact Save Voice action is the one place the style guide asks for a second fill colour.
val StudioTealActionDark: Color = StudioDarkColors.success
val StudioTealOnActionDark: Color = StudioDarkColors.onAccent
val StudioTealActionLight: Color = StudioLightColors.success
val StudioTealOnActionLight: Color = StudioLightColors.onAccent

@Composable
@ReadOnlyComposable
fun studioTealActionColor(): Color = studioColors().success

@Composable
@ReadOnlyComposable
fun studioTealOnActionColor(): Color = studioColors().onAccent
