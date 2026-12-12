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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.rememberLoopingProgress
import com.clipstudio.designlab.stageForProgress
import com.clipstudio.designlab.generationStages
import kotlin.math.PI
import kotlin.math.sin

private val ObsidianScrim = Color(0xFF0B0D0F)
private val Chartreuse = Color(0xFFC4F82A)
private val Ink = Color(0xFFEFF2EE)
private val InkDim = Color(0xFF8D9386)

/**
 * Direction A — transparent full-screen generation loader.
 * Newsroom discipline: one hairline progress rule, a waveform writing itself,
 * uppercase microtype stage, mono percentage. No chips, no cards, no spinners.
 */
@Composable
fun ObsidianConceptLoader(
  progress: Float?,
  stage: String,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "obsidian-loader")
  val phase by transition.animateFloat(
    initialValue = 0f,
    targetValue = (2f * PI).toFloat(),
    animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
    label = "wave-phase",
  )

  Box(modifier.fillMaxSize().background(ObsidianScrim.copy(alpha = 0.55f))) {
    Column(
      Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 40.dp),
      verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(
          stage.uppercase(),
          color = Ink,
          fontSize = 11.sp,
          fontWeight = FontWeight.Medium,
          letterSpacing = 3.2.sp,
        )
        Spacer(Modifier.weight(1f))
        Text(
          text = if (progress != null) "${(progress * 100).toInt()}%" else "--%",
          color = Chartreuse,
          fontSize = 13.sp,
          fontFamily = FontFamily.Monospace,
        )
      }

      // Hairline progress rule — determinate fills, indeterminate sweeps.
      Canvas(Modifier.fillMaxWidth().height(2.dp)) {
        val track = Ink.copy(alpha = 0.14f)
        drawRect(track)
        if (progress != null) {
          drawRect(Chartreuse, size = androidx.compose.ui.geometry.Size(size.width * progress, size.height))
        } else {
          val sweep = 0.28f
          val start = ((phase / (2f * PI).toFloat()) * (1f + sweep)) - sweep
          val x0 = (start * size.width).coerceAtLeast(0f)
          val x1 = ((start + sweep) * size.width).coerceAtMost(size.width)
          if (x1 > x0) drawRect(Chartreuse, topLeft = Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(x1 - x0, size.height))
        }
      }

      // Waveform writing itself — 24 bars breathing out of phase.
      Canvas(Modifier.fillMaxWidth().height(36.dp)) {
        val bars = 24
        val slot = size.width / bars
        for (i in 0 until bars) {
          val t = sin(phase + i * 0.55f) * 0.5f + 0.5f
          val h = size.height * (0.18f + 0.82f * t)
          val x = i * slot + slot * 0.25f
          drawRect(
            color = if (i % 5 == 0) Chartreuse else Ink.copy(alpha = 0.55f),
            topLeft = Offset(x, (size.height - h) / 2f),
            size = androidx.compose.ui.geometry.Size(slot * 0.5f, h),
          )
        }
      }

      TextButton(onClick = onCancel, Modifier.align(Alignment.CenterHorizontally)) {
        Text(
          "Cancel generation",
          color = InkDim,
          fontSize = 12.sp,
          textDecoration = TextDecoration.Underline,
        )
      }
    }
  }
}

@Composable
fun ObsidianLoaderDemo() {
  val progress by rememberLoopingProgress()
  ObsidianConceptLoader(
    progress = progress,
    stage = stageForProgress(progress, generationStages),
    onCancel = {},
  )
}
