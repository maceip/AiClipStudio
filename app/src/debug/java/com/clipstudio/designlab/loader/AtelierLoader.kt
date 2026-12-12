package com.clipstudio.designlab.loader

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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.generationStages
import com.clipstudio.designlab.rememberLoopingProgress
import com.clipstudio.designlab.stageForProgress

private val Paper = Color(0xFFF6F1E8)
private val AtelierInk = Color(0xFF191612)
private val AtelierInkSoft = Color(0xFF6E675C)
private val AtelierGreen = Color(0xFF33543D)

/**
 * Direction D — transparent loader as a quiet print plate.
 * Warm paper veil, one serif italic line, a double-ruled progress measure.
 */
@Composable
fun AtelierConceptLoader(
  progress: Float?,
  stage: String,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "atelier-loader")
  val glint by transition.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(tween(2000), RepeatMode.Reverse),
    label = "glint",
  )

  Box(modifier.fillMaxSize().background(Paper.copy(alpha = 0.88f))) {
    Column(
      Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 48.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(
        stage,
        color = AtelierInk,
        fontSize = 22.sp,
        fontFamily = FontFamily.Serif,
        fontStyle = FontStyle.Italic,
        modifier = Modifier.align(Alignment.CenterHorizontally),
      )

      // Double-ruled measure: thin ink rules bracket the progress line.
      Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(AtelierInk.copy(alpha = 0.55f)))
        Box(Modifier.fillMaxWidth().height(6.dp)) {
          Box(Modifier.fillMaxSize().background(AtelierInk.copy(alpha = 0.08f)))
          if (progress != null) {
            Box(Modifier.fillMaxWidth(progress).height(6.dp).background(AtelierGreen))
          } else {
            Box(
              Modifier
                .width(72.dp)
                .height(6.dp)
                .align(if (glint > 0.5f) Alignment.CenterEnd else Alignment.CenterStart)
                .alpha(0.9f)
                .background(AtelierGreen.copy(alpha = 0.75f)),
            )
          }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(AtelierInk.copy(alpha = 0.55f)))
      }

      Row(Modifier.fillMaxWidth()) {
        Text(
          "COMPOSING",
          color = AtelierInkSoft,
          fontSize = 10.sp,
          letterSpacing = 2.6.sp,
          fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.weight(1f))
        Text(
          text = if (progress != null) "${(progress * 100).toInt()} of 100" else "—",
          color = AtelierInk,
          fontSize = 11.sp,
          fontFamily = FontFamily.Monospace,
        )
      }

      TextButton(onClick = onCancel, Modifier.align(Alignment.CenterHorizontally)) {
        Text(
          "STOP THE PRESSES",
          color = AtelierInkSoft,
          fontSize = 10.sp,
          letterSpacing = 2.4.sp,
          textDecoration = TextDecoration.Underline,
        )
      }
    }
  }
}

@Composable
fun AtelierLoaderDemo() {
  val progress by rememberLoopingProgress()
  AtelierConceptLoader(
    progress = progress,
    stage = stageForProgress(progress, generationStages),
    onCancel = {},
  )
}
