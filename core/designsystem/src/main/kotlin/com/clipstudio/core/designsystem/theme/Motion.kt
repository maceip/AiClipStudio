package com.clipstudio.core.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import com.clipstudio.core.model.MotionPreference

/**
 * Motion durations come from tokens.json: press 80 ms, selection 140 ms, sheet 240 ms,
 * progress delay 200 ms, indeterminate 1200 ms. Reduced motion collapses every duration to zero
 * without changing state.
 */
@Immutable
data class StudioMotionTokens(
  val instantMs: Int = 0,
  val fastMs: Int = StudioMotion.selectionMs,
  val standardMs: Int = StudioMotion.sheetMs,
  val pageMs: Int = StudioMotion.sheetMs,
  val slowMs: Int = StudioMotion.sheetMs,
  val easeEnter: Easing = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f),
  val easeExit: Easing = CubicBezierEasing(0.4f, 0.0f, 1.0f, 1.0f),
  val easeStandard: Easing = CubicBezierEasing(0.4f, 0.0f, 0.2f, 1.0f),
  val preference: MotionPreference = MotionPreference.EXPRESSIVE,
) {
  val pressMs: Int get() = if (preference == MotionPreference.REDUCED) instantMs else StudioMotion.pressMs
  val selectionMs: Int get() = if (preference == MotionPreference.REDUCED) instantMs else StudioMotion.selectionMs
  val sheetMs: Int get() = if (preference == MotionPreference.REDUCED) instantMs else StudioMotion.sheetMs

  fun <T> spatialSpec(): FiniteAnimationSpec<T> = tween(
    durationMillis = if (preference == MotionPreference.REDUCED) instantMs else sheetMs,
    easing = easeStandard,
  )

  fun <T> effectsSpec(): FiniteAnimationSpec<T> = tween(
    durationMillis = if (preference == MotionPreference.REDUCED) instantMs else selectionMs,
    easing = easeStandard,
  )

  fun <T> pageEnterSpec(): FiniteAnimationSpec<T> = tween(
    durationMillis = if (preference == MotionPreference.REDUCED) instantMs else sheetMs,
    easing = easeEnter,
  )

  fun <T> pageExitSpec(): FiniteAnimationSpec<T> = tween(
    durationMillis = if (preference == MotionPreference.REDUCED) instantMs else selectionMs,
    easing = easeExit,
  )
}

val LocalStudioMotion = staticCompositionLocalOf { StudioMotionTokens() }

/** Shapes from the token radii: thumbnail 6, action 10, preview 12, sheet top 28. */
val ClipStudioShapes = Shapes(
  extraSmall = RoundedCornerShape(StudioRadius.thumbnail),
  small = RoundedCornerShape(StudioRadius.action),
  medium = RoundedCornerShape(StudioRadius.preview),
  large = RoundedCornerShape(StudioRadius.sheetTop),
  extraLarge = RoundedCornerShape(StudioRadius.sheetTop),
)

/** Spacing scale from tokens.json: 4, 8, 12, 16, 20, 24, 32, 48 dp. */
object StudioSpacing {
  val xxs = StudioSpace.s4
  val xs = StudioSpace.s8
  val sm = StudioSpace.s12
  val md = StudioSpace.s16
  val lg = StudioSpace.s20
  val xl = StudioSpace.s24
  val xxl = StudioSpace.s32
  val xxxl = StudioSpace.s48
}
