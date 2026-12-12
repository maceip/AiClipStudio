package com.clipstudio.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily

/**
 * The style guide specifies system fonts only: "Roboto on Android. Use system sans when
 * unavailable." No font assets ship with the design system.
 *
 * These names are kept so existing call sites compile; they now resolve to system families.
 */
val DisplayFontFamily: FontFamily = FontFamily.Default
val BodyFontFamily: FontFamily = FontFamily.Default
val MonoFontFamily: FontFamily = FontFamily.Monospace

/**
 * Material 3 typography projected from the eight token type styles in [StudioType].
 * New code should use [StudioType] directly; this projection keeps Material components aligned.
 */
val ClipStudioTypography = Typography(
  displayLarge = StudioType.question,
  displayMedium = StudioType.question,
  displaySmall = StudioType.question,
  headlineLarge = StudioType.title,
  headlineMedium = StudioType.title,
  headlineSmall = StudioType.title,
  titleLarge = StudioType.transcript,
  titleMedium = StudioType.action,
  titleSmall = StudioType.action,
  bodyLarge = StudioType.body,
  bodyMedium = StudioType.body,
  bodySmall = StudioType.helper,
  labelLarge = StudioType.action,
  labelMedium = StudioType.time,
  labelSmall = StudioType.time,
)
