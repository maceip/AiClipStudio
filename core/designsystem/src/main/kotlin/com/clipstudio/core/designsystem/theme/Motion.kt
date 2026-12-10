package com.clipstudio.core.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import com.clipstudio.core.model.MotionPreference

@Immutable
data class StudioMotionTokens(
  val instantMs: Int = 0,
  val fastMs: Int = 150,
  val standardMs: Int = 250,
  val pageMs: Int = 300,
  val slowMs: Int = 350,
  val easeEnter: Easing = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f),
  val easeExit: Easing = CubicBezierEasing(0.4f, 0.0f, 1.0f, 1.0f),
  val easeStandard: Easing = CubicBezierEasing(0.4f, 0.0f, 0.2f, 1.0f),
  val preference: MotionPreference = MotionPreference.EXPRESSIVE,
) {
  fun <T> spatialSpec(): FiniteAnimationSpec<T> = when (preference) {
    MotionPreference.EXPRESSIVE -> spring(
      dampingRatio = 0.78f,
      stiffness = Spring.StiffnessMediumLow,
    )
    MotionPreference.CALM -> tween(durationMillis = standardMs, easing = easeStandard)
    MotionPreference.REDUCED -> tween(durationMillis = instantMs)
  }

  fun <T> effectsSpec(): FiniteAnimationSpec<T> = when (preference) {
    MotionPreference.EXPRESSIVE -> tween(durationMillis = fastMs, easing = easeStandard)
    MotionPreference.CALM -> tween(durationMillis = fastMs, easing = easeStandard)
    MotionPreference.REDUCED -> tween(durationMillis = instantMs)
  }

  fun <T> pageEnterSpec(): FiniteAnimationSpec<T> = when (preference) {
    MotionPreference.REDUCED -> tween(durationMillis = instantMs)
    else -> tween(durationMillis = pageMs, easing = easeEnter)
  }

  fun <T> pageExitSpec(): FiniteAnimationSpec<T> = when (preference) {
    MotionPreference.REDUCED -> tween(durationMillis = instantMs)
    else -> tween(durationMillis = fastMs, easing = easeExit)
  }
}

val LocalStudioMotion = staticCompositionLocalOf { StudioMotionTokens() }

val ClipStudioShapes = Shapes(
  extraSmall = RoundedCornerShape(6.dp),
  small = RoundedCornerShape(8.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(32.dp),
)

object StudioSpacing {
  val xxs = 4.dp
  val xs = 8.dp
  val sm = 12.dp
  val md = 16.dp
  val lg = 20.dp
  val xl = 24.dp
  val xxl = 32.dp
}
