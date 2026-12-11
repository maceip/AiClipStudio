package com.clipstudio.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.graphics.ColorUtils

/**
 * Chartreuse brand seed and Material 3 tonal palette generator.
 * Derives full HCT-inspired tonal stops (0..100) from the Chartreuse seed (#C4F82A)
 * alongside harmonized neutral-olive secondary, newsroom cyan tertiary, and neutral surface ramps.
 */
object ChartreuseTonalPalette {
  val Seed = Color(0xFFC4F82A)

  // Chartreuse Primary tonal ramp (hue ~75°, high chroma)
  val Primary0 = toneFromSeed(0xFFC4F82A.toInt(), 0f)
  val Primary10 = Color(0xFF141F00)
  val Primary20 = Color(0xFF263800)
  val Primary30 = Color(0xFF395200)
  val Primary40 = Color(0xFF4C6C00)
  val Primary50 = Color(0xFF628900)
  val Primary60 = Color(0xFF7AA700)
  val Primary70 = Color(0xFF96C700)
  val Primary80 = Color(0xFFC4F82A)
  val Primary90 = Color(0xFFDBFF7A)
  val Primary95 = Color(0xFFECFFBA)
  val Primary99 = Color(0xFFFAFFEA)
  val Primary100 = Color(0xFFFFFFFF)

  // Harmonized Olive-Slate Secondary tonal ramp
  val Secondary10 = Color(0xFF171E0A)
  val Secondary20 = Color(0xFF2B341C)
  val Secondary30 = Color(0xFF424B30)
  val Secondary40 = Color(0xFF596346)
  val Secondary80 = Color(0xFFC0CCA9)
  val Secondary90 = Color(0xFFDDE8C4)
  val Secondary100 = Color(0xFFFFFFFF)

  // Broadcast Telemetry Cyan Tertiary tonal ramp
  val Tertiary10 = Color(0xFF001F2E)
  val Tertiary20 = Color(0xFF00354C)
  val Tertiary30 = Color(0xFF004D6C)
  val Tertiary40 = Color(0xFF00668E)
  val Tertiary80 = Color(0xFF7CD0FF)
  val Tertiary90 = Color(0xFFC5E8FF)
  val Tertiary100 = Color(0xFFFFFFFF)

  // Neutral surface ramp (subtle cool-mineral tint for clean editorial cards)
  val Neutral4 = Color(0xFF0B0D0F)
  val Neutral6 = Color(0xFF101311)
  val Neutral10 = Color(0xFF181C19)
  val Neutral12 = Color(0xFF1D221E)
  val Neutral17 = Color(0xFF262C27)
  val Neutral22 = Color(0xFF313832)
  val Neutral24 = Color(0xFF363E38)
  val Neutral87 = Color(0xFFDADDD9)
  val Neutral90 = Color(0xFFE3E6E2)
  val Neutral92 = Color(0xFFE9ECE8)
  val Neutral94 = Color(0xFFEFF2EE)
  val Neutral96 = Color(0xFFF5F7F4)
  val Neutral98 = Color(0xFFFAFBF9)
  val Neutral100 = Color(0xFFFFFFFF)

  // Neutral Variant ramp (outlines and muted metadata text)
  val NeutralVariant30 = Color(0xFF43493E)
  val NeutralVariant50 = Color(0xFF73796D)
  val NeutralVariant60 = Color(0xFF8D9386)
  val NeutralVariant80 = Color(0xFFC3C9BB)
  val NeutralVariant90 = Color(0xFFE0E5D7)

  fun toneFromSeed(argb: Int, lightnessPercent: Float): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    hsl[2] = (lightnessPercent / 100f).coerceIn(0f, 1f)
    return Color(ColorUtils.HSLToColor(hsl))
  }
}

// Named expressive tokens backed by ChartreuseTonalPalette
val ChartreuseElectric = ChartreuseTonalPalette.Primary80
val ChartreuseBright = ChartreuseTonalPalette.Primary90
val ChartreuseSoftContainer = ChartreuseTonalPalette.Primary95
val ChartreuseDeep = ChartreuseTonalPalette.Primary40
val ChartreuseForest = ChartreuseTonalPalette.Primary30
val ChartreuseInk = ChartreuseTonalPalette.Primary10

val StudioStageObsidian = ChartreuseTonalPalette.Neutral4

// Semantic utility colors (Dark-safe >= 4.5:1 on Neutral10 #181C19, Light-safe on #FFFFFF)
val StudioSuccess = Color(0xFF1AA174)
val StudioSuccessDarkText = Color(0xFF34D399)
val StudioSuccessLightText = Color(0xFF0E6F4E)
val StudioInfo = Color(0xFF009CEB)
val StudioInfoLightText = Color(0xFF00669E)
val StudioDanger = Color(0xFFDC2626)
val StudioDangerDark = Color(0xFFFF6E63)
val StudioDangerLightText = Color(0xFFB31919)
val StudioWarning = Color(0xFFF09D00)
val StudioWarningLightText = Color(0xFF8A5400)

// Semantic banner container & content pairs
val StudioSuccessContainerDark = Color(0xFF0D2E22)
val StudioSuccessOnContainerDark = Color(0xFF86F0C5)
val StudioSuccessContainerLight = Color(0xFFDCFCE7)
val StudioSuccessOnContainerLight = Color(0xFF064E3B)

val StudioInfoContainerDark = Color(0xFF00283D)
val StudioInfoOnContainerDark = Color(0xFF91DCFF)
val StudioInfoContainerLight = Color(0xFFE0F2FE)
val StudioInfoOnContainerLight = Color(0xFF0C4A6E)

val StudioWarningContainerDark = Color(0xFF332200)
val StudioWarningOnContainerDark = Color(0xFFFFD885)
val StudioWarningContainerLight = Color(0xFFFEF3C7)
val StudioWarningOnContainerLight = Color(0xFF78350F)

val StudioErrorContainerDark = Color(0xFF4B0C06)
val StudioErrorOnContainerDark = Color(0xFFFFDAD6)
val StudioErrorContainerLight = Color(0xFFFFDAD6)
val StudioErrorOnContainerLight = Color(0xFF410002)

val ClipStudioLightColorScheme = lightColorScheme(
  primary = ChartreuseTonalPalette.Primary40,
  onPrimary = ChartreuseTonalPalette.Primary100,
  primaryContainer = ChartreuseTonalPalette.Primary90,
  onPrimaryContainer = ChartreuseTonalPalette.Primary10,
  primaryFixed = ChartreuseTonalPalette.Primary90,
  primaryFixedDim = ChartreuseTonalPalette.Primary80,
  onPrimaryFixed = ChartreuseTonalPalette.Primary10,
  onPrimaryFixedVariant = ChartreuseTonalPalette.Primary30,
  secondary = ChartreuseTonalPalette.Secondary40,
  onSecondary = ChartreuseTonalPalette.Secondary100,
  secondaryContainer = ChartreuseTonalPalette.Secondary90,
  onSecondaryContainer = ChartreuseTonalPalette.Secondary10,
  secondaryFixed = ChartreuseTonalPalette.Secondary90,
  secondaryFixedDim = ChartreuseTonalPalette.Secondary80,
  onSecondaryFixed = ChartreuseTonalPalette.Secondary10,
  onSecondaryFixedVariant = ChartreuseTonalPalette.Secondary30,
  tertiary = ChartreuseTonalPalette.Tertiary40,
  onTertiary = ChartreuseTonalPalette.Tertiary100,
  tertiaryContainer = ChartreuseTonalPalette.Tertiary90,
  onTertiaryContainer = ChartreuseTonalPalette.Tertiary10,
  tertiaryFixed = ChartreuseTonalPalette.Tertiary90,
  tertiaryFixedDim = ChartreuseTonalPalette.Tertiary80,
  onTertiaryFixed = ChartreuseTonalPalette.Tertiary10,
  onTertiaryFixedVariant = ChartreuseTonalPalette.Tertiary30,
  background = ChartreuseTonalPalette.Neutral96,
  onBackground = ChartreuseTonalPalette.Neutral10,
  surface = ChartreuseTonalPalette.Neutral100,
  onSurface = ChartreuseTonalPalette.Neutral10,
  surfaceVariant = ChartreuseTonalPalette.NeutralVariant90,
  onSurfaceVariant = ChartreuseTonalPalette.NeutralVariant30,
  surfaceContainerLowest = ChartreuseTonalPalette.Neutral100,
  surfaceContainerLow = ChartreuseTonalPalette.Neutral98,
  surfaceContainer = ChartreuseTonalPalette.Neutral94,
  surfaceContainerHigh = ChartreuseTonalPalette.Neutral92,
  surfaceContainerHighest = ChartreuseTonalPalette.Neutral87,
  outline = ChartreuseTonalPalette.NeutralVariant50,
  outlineVariant = ChartreuseTonalPalette.NeutralVariant80,
  error = StudioDangerLightText,
  onError = Color.White,
  errorContainer = Color(0xFFFFDAD6),
  onErrorContainer = Color(0xFF410002),
  inverseSurface = ChartreuseTonalPalette.Neutral12,
  inverseOnSurface = ChartreuseTonalPalette.Neutral96,
  inversePrimary = ChartreuseTonalPalette.Primary80,
)

val ClipStudioDarkColorScheme = darkColorScheme(
  primary = ChartreuseTonalPalette.Primary80,
  onPrimary = ChartreuseTonalPalette.Primary10,
  primaryContainer = ChartreuseTonalPalette.Primary30,
  onPrimaryContainer = ChartreuseTonalPalette.Primary90,
  primaryFixed = ChartreuseTonalPalette.Primary90,
  primaryFixedDim = ChartreuseTonalPalette.Primary80,
  onPrimaryFixed = ChartreuseTonalPalette.Primary10,
  onPrimaryFixedVariant = ChartreuseTonalPalette.Primary30,
  secondary = ChartreuseTonalPalette.Secondary80,
  onSecondary = ChartreuseTonalPalette.Secondary20,
  secondaryContainer = ChartreuseTonalPalette.Secondary30,
  onSecondaryContainer = ChartreuseTonalPalette.Secondary90,
  secondaryFixed = ChartreuseTonalPalette.Secondary90,
  secondaryFixedDim = ChartreuseTonalPalette.Secondary80,
  onSecondaryFixed = ChartreuseTonalPalette.Secondary10,
  onSecondaryFixedVariant = ChartreuseTonalPalette.Secondary30,
  tertiary = ChartreuseTonalPalette.Tertiary80,
  onTertiary = ChartreuseTonalPalette.Tertiary20,
  tertiaryContainer = ChartreuseTonalPalette.Tertiary30,
  onTertiaryContainer = ChartreuseTonalPalette.Tertiary90,
  tertiaryFixed = ChartreuseTonalPalette.Tertiary90,
  tertiaryFixedDim = ChartreuseTonalPalette.Tertiary80,
  onTertiaryFixed = ChartreuseTonalPalette.Tertiary10,
  onTertiaryFixedVariant = ChartreuseTonalPalette.Tertiary30,
  background = ChartreuseTonalPalette.Neutral6,
  onBackground = ChartreuseTonalPalette.Neutral94,
  surface = ChartreuseTonalPalette.Neutral10,
  onSurface = ChartreuseTonalPalette.Neutral94,
  surfaceVariant = ChartreuseTonalPalette.NeutralVariant30,
  onSurfaceVariant = ChartreuseTonalPalette.NeutralVariant80,
  surfaceContainerLowest = ChartreuseTonalPalette.Neutral4,
  surfaceContainerLow = ChartreuseTonalPalette.Neutral10,
  surfaceContainer = ChartreuseTonalPalette.Neutral12,
  surfaceContainerHigh = ChartreuseTonalPalette.Neutral17,
  surfaceContainerHighest = ChartreuseTonalPalette.Neutral22,
  outline = ChartreuseTonalPalette.NeutralVariant60,
  outlineVariant = ChartreuseTonalPalette.NeutralVariant30,
  error = StudioDangerDark,
  onError = Color(0xFF5C0800),
  errorContainer = Color(0xFF881207),
  onErrorContainer = Color(0xFFFFDAD6),
  inverseSurface = ChartreuseTonalPalette.Neutral94,
  inverseOnSurface = ChartreuseTonalPalette.Neutral10,
  inversePrimary = ChartreuseTonalPalette.Primary40,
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

fun studioSemanticColorsFor(isDark: Boolean): StudioSemanticColors = if (isDark) {
  StudioSemanticColors(
    infoAccent = StudioInfo,
    infoContainer = StudioInfoContainerDark,
    infoOnContainer = StudioInfoOnContainerDark,
    successAccent = StudioSuccessDarkText,
    successContainer = StudioSuccessContainerDark,
    successOnContainer = StudioSuccessOnContainerDark,
    warningAccent = StudioWarning,
    warningContainer = StudioWarningContainerDark,
    warningOnContainer = StudioWarningOnContainerDark,
    errorAccent = StudioDangerDark,
    errorContainer = StudioErrorContainerDark,
    errorOnContainer = StudioErrorOnContainerDark,
  )
} else {
  StudioSemanticColors(
    infoAccent = StudioInfoLightText,
    infoContainer = StudioInfoContainerLight,
    infoOnContainer = StudioInfoOnContainerLight,
    successAccent = StudioSuccessLightText,
    successContainer = StudioSuccessContainerLight,
    successOnContainer = StudioSuccessOnContainerLight,
    warningAccent = StudioWarningLightText,
    warningContainer = StudioWarningContainerLight,
    warningOnContainer = StudioWarningOnContainerLight,
    errorAccent = StudioDangerLightText,
    errorContainer = StudioErrorContainerLight,
    errorOnContainer = StudioErrorOnContainerLight,
  )
}

@Composable
@ReadOnlyComposable
fun isStudioDarkTheme(): Boolean =
  LocalStudioDarkTheme.current ?: (MaterialTheme.colorScheme.surface.luminance() < 0.5f)

@Composable
@ReadOnlyComposable
fun studioSemanticColors(): StudioSemanticColors =
  studioSemanticColorsFor(isStudioDarkTheme())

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

// Distinct Emerald/Teal action tokens (strictly distinct from Chartreuse #C4F82A)
val StudioTealActionDark = Color(0xFF1FB69B)
val StudioTealOnActionDark = Color(0xFF04211B)
val StudioTealActionLight = Color(0xFF147D5B)
val StudioTealOnActionLight = Color(0xFFFFFFFF)

@Composable
@ReadOnlyComposable
fun studioTealActionColor(): Color =
  if (isStudioDarkTheme()) StudioTealActionDark else StudioTealActionLight

@Composable
@ReadOnlyComposable
fun studioTealOnActionColor(): Color =
  if (isStudioDarkTheme()) StudioTealOnActionDark else StudioTealOnActionLight

