package com.clipstudio.designlab.loader

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.generationStages
import com.clipstudio.designlab.rememberLoopingProgress
import com.clipstudio.designlab.stageForProgress
import kotlin.math.PI
import kotlin.math.sin

private val KineticBlack = Color(0xFF050505)
private val KineticWhite = Color(0xFFFAFAFA)
private val KineticOrange = Color(0xFFFF4D00)

/**
 * Direction B — transparent loader as kinetic type.
 * One enormous numeral carries the whole screen; the stage word slides behind a
 * scanning baseline. Motion does the labeling, so nothing needs a badge.
 */
@Composable
fun KineticConceptLoader(
  progress: Float?,
  stage: String,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "kinetic-loader")
  val sweep by transition.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
    label = "scan",
  )
  val pulse by transition.animateFloat(
    initialValue = 0f,
    targetValue = (2f * PI).toFloat(),
    animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
    label = "pulse",
  )
  // Indeterminate state cycles numerals 00–99 — real motion, not a spinner.
  val cycling by transition.animateFloat(
    initialValue = 0f,
    targetValue = 100f,
    animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing), RepeatMode.Restart),
    label = "numerals",
  )

  val shown = if (progress != null) (progress * 100).toInt() else cycling.toInt()

  Box(modifier.fillMaxSize().background(KineticBlack.copy(alpha = 0.62f))) {
    Column(
      Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 28.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = stage.uppercase(),
        color = KineticOrange,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 5.sp,
      )
      Row(verticalAlignment = Alignment.Bottom) {
        Text(
          text = "%02d".format(shown),
          color = KineticWhite,
          fontSize = 132.sp,
          fontWeight = FontWeight.Black,
          letterSpacing = (-6).sp,
          lineHeight = 120.sp,
          modifier = Modifier.graphicsLayer {
            scaleX = 1f + 0.015f * sin(pulse)
            scaleY = 1f + 0.015f * sin(pulse)
          },
        )
        Text(
          "%",
          color = KineticWhite.copy(alpha = 0.35f),
          fontSize = 40.sp,
          fontWeight = FontWeight.Black,
          modifier = Modifier.padding(bottom = 18.dp, start = 6.dp),
        )
      }
      // Scanning baseline: a bright segment runs the length of the rule.
      var trackWidthPx by remember { mutableFloatStateOf(0f) }
      Box(
        Modifier
          .fillMaxWidth()
          .height(3.dp)
          .clipToBounds()
          .onSizeChanged { trackWidthPx = it.width.toFloat() }
          .background(KineticWhite.copy(alpha = 0.18f)),
      ) {
        val fill = progress ?: 1f
        Box(
          Modifier
            .fillMaxWidth(if (progress != null) fill else 0.22f)
            .height(3.dp)
            .graphicsLayer {
              translationX = if (progress == null) sweep * (trackWidthPx * 0.78f) else 0f
            }
            .background(if (progress != null) KineticOrange else KineticWhite),
        )
      }
      Spacer(Modifier.height(6.dp))
      TextButton(onClick = onCancel) {
        Text(
          "STOP",
          color = KineticWhite.copy(alpha = 0.6f),
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          letterSpacing = 4.sp,
          modifier = Modifier.alpha(1f),
        )
      }
    }
  }
}

@Composable
fun KineticLoaderDemo() {
  val progress by rememberLoopingProgress()
  KineticConceptLoader(
    progress = progress,
    stage = stageForProgress(progress, generationStages),
    onCancel = {},
  )
}
