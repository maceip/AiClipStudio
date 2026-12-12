package com.clipstudio.designlab.editor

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptEditorState
import com.clipstudio.designlab.ConceptEditorSteps
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.designlab.rememberEditorDemoState

private val PaperBg = Color(0xFFF6F1E8)
private val InkMain = Color(0xFF191612)
private val InkSoft = Color(0xFF6E675C)
private val PressGreen = Color(0xFF33543D)
private val PlateBg = Color(0xFFE7DFD2)

/**
 * Direction D — multi-step editor as a print production spread.
 * Double-ruled plate frame, contact-sheet strip with frame numbers,
 * small-caps corrections underneath.
 */
@Composable
fun AtelierEditorScreen(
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
  Column(
    modifier.fillMaxSize().background(PaperBg).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Spacer(Modifier.height(34.dp))
    Text(
      "The cutting spread",
      color = InkMain, fontSize = 26.sp, fontFamily = FontFamily.Serif,
      fontStyle = FontStyle.Italic, textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth(),
    )

    // Centered small-caps step line, interpunct separators.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
      ConceptEditorSteps.forEachIndexed { i, step ->
        Text(
          step.uppercase(),
          color = if (state.step == i) InkMain else InkSoft.copy(alpha = 0.6f),
          fontSize = 10.5.sp, fontWeight = if (state.step == i) FontWeight.Bold else FontWeight.Normal,
          letterSpacing = 2.2.sp,
          textDecoration = if (state.step == i) TextDecoration.Underline else TextDecoration.None,
          modifier = Modifier.clickable { onSelectStep(i) }.testTag("atelier_step_$i").padding(vertical = 4.dp),
        )
        if (i < ConceptEditorSteps.size - 1) {
          Text("  ·  ", color = InkSoft, fontSize = 10.5.sp)
        }
      }
    }

    // Double-ruled plate.
    Box(
      Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        .border(2.dp, InkMain.copy(alpha = 0.8f))
        .padding(5.dp)
        .border(0.5.dp, InkMain.copy(alpha = 0.5f))
        .background(PlateBg)
        .testTag("atelier_preview"),
    ) {
      Text(
        activeClipTitle(state),
        color = InkMain.copy(alpha = 0.85f), fontSize = 14.sp,
        fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
        textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.Center).padding(18.dp),
      )
      Text(
        formatConceptTimecode(state.playheadMs),
        color = InkMain, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
        modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
      )
      Text(
        if (state.playing) "Pause" else "Play",
        color = PressGreen, fontSize = 12.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp)
          .clickable(onClick = onPlayPause).testTag("atelier_playpause"),
      )
    }

    // Measure rule.
    Box(Modifier.fillMaxWidth().height(1.dp).background(InkMain.copy(alpha = 0.4f))) {
      val f = if (state.totalMs > 0) state.playheadMs.toFloat() / state.totalMs else 0f
      Box(Modifier.fillMaxWidth(f).height(1.5.dp).background(PressGreen))
    }
    Row(Modifier.fillMaxWidth()) {
      Text(
        if (state.playing) "Running" else "Standing",
        color = InkSoft, fontSize = 11.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
      )
      Spacer(Modifier.weight(1f))
      Text(
        "${formatConceptTimecode(state.playheadMs)} / ${formatConceptTimecode(state.totalMs)}",
        color = InkMain, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
      )
    }

    // Contact sheet — proportional frames, numbered like print frames.
    Text("CONTACT SHEET", color = InkSoft, fontSize = 10.sp, letterSpacing = 2.6.sp)
    Row(
      Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      state.clips.forEachIndexed { i, clip ->
        val selected = state.selectedClipId == clip.id
        Column(
          Modifier.width((clip.seconds * 16f).dp.coerceAtLeast(46.dp)).height(74.dp)
            .border(1.dp, if (selected) PressGreen else InkMain.copy(alpha = 0.45f))
            .background(if (selected) Color(0xFFEDF0E4) else Color(0xFFFCFAF5))
            .clickable { onSelectClip(clip.id) }
            .testTag("atelier_clip_${clip.id}")
            .padding(6.dp),
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            "FR. %02d".format(i + 1),
            color = InkSoft, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace,
          )
          Text(clip.title, color = InkMain.copy(alpha = 0.9f), fontSize = 9.5.sp, fontFamily = FontFamily.Serif, maxLines = 2, lineHeight = 12.sp)
          Text(
            "%.1f s%s".format(clip.seconds, if (clip.snappedToBeat) " ✓" else ""),
            color = InkSoft, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace,
          )
        }
      }
    }

    if (state.selectedClipId != null) {
      Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        Text("REPLACE", color = InkMain, fontSize = 10.5.sp, letterSpacing = 2.sp, textDecoration = TextDecoration.Underline,
          modifier = Modifier.clickable { onReplaceClip(state.selectedClipId) }.testTag("atelier_action_replace").padding(vertical = 6.dp))
        Text("SNAP TO BEAT", color = InkMain, fontSize = 10.5.sp, letterSpacing = 2.sp, textDecoration = TextDecoration.Underline,
          modifier = Modifier.clickable { onSnapClip(state.selectedClipId) }.testTag("atelier_action_snap").padding(vertical = 6.dp))
        Text("SPLIT", color = InkMain, fontSize = 10.5.sp, letterSpacing = 2.sp, textDecoration = TextDecoration.Underline,
          modifier = Modifier.clickable { onSplitClip(state.selectedClipId) }.testTag("atelier_action_split").padding(vertical = 6.dp))
      }
    }

    Button(
      onClick = onExport,
      modifier = Modifier.fillMaxWidth().height(50.dp).testTag("atelier_export"),
      shape = androidx.compose.foundation.shape.RoundedCornerShape(2.dp),
      colors = ButtonDefaults.buttonColors(containerColor = InkMain, contentColor = PaperBg),
    ) { Text("EXPORT THE PLATE", fontSize = 12.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Medium) }
    Spacer(Modifier.height(30.dp))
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
fun AtelierEditorDemo() {
  val demo = rememberEditorDemoState()
  AtelierEditorScreen(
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
