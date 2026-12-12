package com.clipstudio.designlab.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptEditorState
import com.clipstudio.designlab.ConceptEditorSteps
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.designlab.rememberEditorDemoState

private val DeepInk = Color(0xFF070A12)
private val Cyan = Color(0xFF67E8F9)
private val Violet = Color(0xFFA78BFA)
private val Teal = Color(0xFF2DD4BF)
private val GlassText = Color(0xFFEAF2FF)

private fun glassPanel(modifier: Modifier) = modifier
  .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
  .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(22.dp))

/**
 * Direction C — multi-step editor as an aurora light-table.
 * The strip floats in glass; a vertical step rail glows where you are.
 */
@Composable
fun AuroraEditorScreen(
  state: ConceptEditorState,
  onSelectStep: (Int) -> Unit,
  onPlayPause: () -> Unit,
  onSelectClip: (String) -> Unit,
  onSnapClip: (String) -> Unit,
  onReplaceClip: (String) -> Unit,
  onSplitClip: (String) -> Unit,
  onExport: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(modifier.fillMaxSize().background(DeepInk)) {
    Canvas(Modifier.fillMaxSize()) {
      if (size.minDimension <= 0f) return@Canvas
      val cyanRadius = (size.minDimension * 0.75f).coerceAtLeast(1f)
      val cyanCenter = Offset(size.width * 0.1f, size.height * 0.15f)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(Cyan.copy(alpha = 0.14f), Color.Transparent),
          center = cyanCenter,
          radius = cyanRadius,
        ),
        radius = cyanRadius,
        center = cyanCenter,
      )
      val violetRadius = (size.minDimension * 0.6f).coerceAtLeast(1f)
      val violetCenter = Offset(size.width * 0.95f, size.height * 0.8f)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(Violet.copy(alpha = 0.12f), Color.Transparent),
          center = violetCenter,
          radius = violetRadius,
        ),
        radius = violetRadius,
        center = violetCenter,
      )
    }

    Column(
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Spacer(Modifier.height(28.dp))
      Text("Edit the clip", color = GlassText, fontSize = 24.sp, fontWeight = FontWeight.Light)

      // Step rail — glowing nodes joined by a hairline, names as plain text.
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ConceptEditorSteps.forEachIndexed { i, step ->
          Row(
            Modifier.clickable { onSelectStep(i) }.testTag("aurora_step_$i").padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              Modifier.size(8.dp).background(
                if (state.step == i) Cyan else Color.White.copy(alpha = 0.25f),
                RoundedCornerShape(4.dp),
              ),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              step,
              color = if (state.step == i) GlassText else GlassText.copy(alpha = 0.4f),
              fontSize = 12.sp,
            )
          }
          if (i < ConceptEditorSteps.size - 1) {
            Box(Modifier.weight(1f).height(1.dp).background(Color.White.copy(alpha = 0.14f)))
          }
        }
      }

      // Glass stage.
      Box(
        glassPanel(Modifier.fillMaxWidth().aspectRatio(16f / 9f)).testTag("aurora_preview"),
      ) {
        Canvas(Modifier.fillMaxSize()) {
          drawRect(
            brush = Brush.linearGradient(
              listOf(Cyan.copy(alpha = 0.10f), Violet.copy(alpha = 0.08f), Teal.copy(alpha = 0.10f)),
            ),
          )
        }
        Text(
          activeClipTitle(state),
          color = GlassText.copy(alpha = 0.9f), fontSize = 14.sp,
          modifier = Modifier.align(Alignment.Center).padding(18.dp),
        )
        Text(
          formatConceptTimecode(state.playheadMs),
          color = Cyan, fontSize = 13.sp,
          modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
        )
        Box(
          Modifier.align(Alignment.CenterEnd).padding(10.dp).size(44.dp)
            .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(22.dp))
            .clickable(onClick = onPlayPause).testTag("aurora_playpause"),
          contentAlignment = Alignment.Center,
        ) {
          Text(if (state.playing) "‖" else "▶", color = GlassText, fontSize = 14.sp)
        }
      }

      // Transport hairline.
      Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.12f))) {
        val f = if (state.totalMs > 0) state.playheadMs.toFloat() / state.totalMs else 0f
        Box(Modifier.fillMaxWidth(f).height(2.dp).background(Brush.linearGradient(listOf(Cyan, Violet))))
      }

      // Floating glass clip strip.
      Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        state.clips.forEach { clip ->
          val selected = state.selectedClipId == clip.id
          Column(
            glassPanel(
              Modifier.width((clip.seconds * 16f).dp.coerceAtLeast(48.dp)).height(72.dp),
            )
              .then(
                if (selected) Modifier.border(1.dp, Cyan.copy(alpha = 0.7f), RoundedCornerShape(22.dp)) else Modifier,
              )
              .clickable { onSelectClip(clip.id) }
              .testTag("aurora_clip_${clip.id}")
              .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(clip.title, color = GlassText.copy(alpha = 0.9f), fontSize = 10.5.sp, maxLines = 2, lineHeight = 13.sp)
            Text(
              "%.1fs%s".format(clip.seconds, if (clip.snappedToBeat) " · snapped" else ""),
              color = GlassText.copy(alpha = 0.45f), fontSize = 9.5.sp,
            )
          }
        }
      }

      if (state.selectedClipId != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
          Text("Replace", color = Cyan, fontSize = 13.sp,
            modifier = Modifier.clickable { onReplaceClip(state.selectedClipId) }.testTag("aurora_action_replace").padding(vertical = 6.dp))
          Text("Snap to beat", color = Cyan, fontSize = 13.sp,
            modifier = Modifier.clickable { onSnapClip(state.selectedClipId) }.testTag("aurora_action_snap").padding(vertical = 6.dp))
          Text("Split", color = Cyan, fontSize = 13.sp,
            modifier = Modifier.clickable { onSplitClip(state.selectedClipId) }.testTag("aurora_action_split").padding(vertical = 6.dp))
        }
      }

      Box(
        Modifier.fillMaxWidth().height(52.dp)
          .background(Brush.linearGradient(listOf(Cyan, Violet, Teal)), RoundedCornerShape(26.dp))
          .clickable(onClick = onExport).testTag("aurora_export"),
        contentAlignment = Alignment.Center,
      ) {
        Text("Export", color = DeepInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
      }
      Spacer(Modifier.height(28.dp))
    }
  }
}

private fun activeClipTitle(state: ConceptEditorState): String {
  var acc = 0L
  for (c in state.clips) {
    acc += (c.seconds * 1000).toLong()
    if (state.playheadMs < acc) return c.title
  }
  return state.clips.lastOrNull()?.title ?: ""
}

@Composable
fun AuroraEditorDemo() {
  val demo = rememberEditorDemoState()
  AuroraEditorScreen(
    state = demo.editorState(),
    onSelectStep = demo::selectStep,
    onPlayPause = demo::togglePlaying,
    onSelectClip = demo::selectClip,
    onSnapClip = demo::snapClip,
    onReplaceClip = demo::replaceClip,
    onSplitClip = demo::splitClip,
    onExport = {},
  )
}
