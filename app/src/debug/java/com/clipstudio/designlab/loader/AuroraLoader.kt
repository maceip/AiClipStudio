package com.clipstudio.designlab.loader

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.generationStages
import com.clipstudio.designlab.rememberLoopingProgress
import com.clipstudio.designlab.stageForProgress

private val AuroraInk = Color(0xFF070A12)
private val AuroraCyan = Color(0xFF67E8F9)
private val AuroraViolet = Color(0xFFA78BFA)
private val AuroraTeal = Color(0xFF2DD4BF)
private val AuroraText = Color(0xFFEAF2FF)

/**
 * Direction C — transparent loader as an aurora lens.
 * The whole screen stays visible under a breathing mesh gradient; a glass disc
 * with a rotating arc and a hairline progress ring floats at center.
 */
@Composable
fun AuroraConceptLoader(
  progress: Float?,
  stage: String,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "aurora-loader")
  val orbit by transition.animateFloat(
    initialValue = 0f,
    targetValue = 360f,
    animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
    label = "orbit",
  )
  val breathe by transition.animateFloat(
    initialValue = 0.85f,
    targetValue = 1.15f,
    animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
    label = "breathe",
  )

  Box(modifier.fillMaxSize()) {
    // Aurora mesh — the transparency layer: content stays visible underneath.
    Canvas(Modifier.fillMaxSize()) {
      drawRect(AuroraInk.copy(alpha = 0.38f))
      if (size.minDimension <= 0f) return@Canvas
      val cyanRadius = (size.minDimension * 0.7f * breathe).coerceAtLeast(1f)
      val cyanCenter = Offset(size.width * 0.2f, size.height * 0.25f)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(AuroraCyan.copy(alpha = 0.30f), Color.Transparent),
          center = cyanCenter,
          radius = cyanRadius,
        ),
        radius = cyanRadius,
        center = cyanCenter,
      )
      val violetRadius = (size.minDimension * 0.65f).coerceAtLeast(1f)
      val violetCenter = Offset(size.width * 0.85f, size.height * 0.7f)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(AuroraViolet.copy(alpha = 0.26f), Color.Transparent),
          center = violetCenter,
          radius = violetRadius,
        ),
        radius = violetRadius,
        center = violetCenter,
      )
    }

    Column(
      Modifier.align(Alignment.Center),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      Box(Modifier.size(148.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(148.dp)) {
          val radius = (size.minDimension / 2f - 6f).coerceAtLeast(1f)
          val c = Offset(size.width / 2f, size.height / 2f)
          // Glass disc fill + rim.
          drawCircle(Color.White.copy(alpha = 0.07f), radius = radius, center = c)
          drawCircle(Color.White.copy(alpha = 0.22f), radius = radius, center = c, style = Stroke(width = 1.5.dp.toPx()))
          // Determinate ring or rotating indeterminate arc.
          if (progress != null) {
            drawArc(
              color = AuroraCyan,
              startAngle = -90f,
              sweepAngle = 360f * progress,
              useCenter = false,
              style = Stroke(width = 3.dp.toPx()),
              topLeft = Offset(c.x - radius, c.y - radius),
              size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
            )
          } else {
            drawArc(
              brush = Brush.sweepGradient(listOf(AuroraCyan, AuroraViolet, AuroraTeal, AuroraCyan)),
              startAngle = orbit,
              sweepAngle = 96f,
              useCenter = false,
              style = Stroke(width = 3.dp.toPx()),
              topLeft = Offset(c.x - radius, c.y - radius),
              size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
            )
          }
          // Inner glow core.
          val glowRadius = (radius * 0.45f * breathe).coerceAtLeast(1f)
          drawCircle(
            brush = Brush.radialGradient(
              colors = listOf(AuroraViolet.copy(alpha = 0.5f), Color.Transparent),
              center = c,
              radius = glowRadius,
            ),
            radius = glowRadius,
            center = c,
          )
        }
        Text(
          text = if (progress != null) "${(progress * 100).toInt()}" else "··",
          color = AuroraText,
          fontSize = 30.sp,
          fontWeight = FontWeight.Light,
        )
      }

      Text(
        stage,
        color = AuroraText.copy(alpha = 0.85f),
        fontSize = 15.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.6.sp,
      )
      TextButton(onClick = onCancel) {
        Text("Cancel", color = AuroraCyan.copy(alpha = 0.8f), fontSize = 13.sp)
      }
      Spacer(Modifier.height(0.dp))
    }
  }
}

@Composable
fun AuroraLoaderDemo() {
  val progress by rememberLoopingProgress()
  AuroraConceptLoader(
    progress = progress,
    stage = stageForProgress(progress, generationStages),
    onCancel = {},
  )
}
