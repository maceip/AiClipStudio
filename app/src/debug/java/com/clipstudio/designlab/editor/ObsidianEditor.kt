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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptClipKind
import com.clipstudio.designlab.ConceptEditorState
import com.clipstudio.designlab.ConceptEditorSteps
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.designlab.rememberEditorDemoState

private val Bg = Color(0xFF0B0D0F)
private val Chart = Color(0xFFC4F82A)
private val Cyan = Color(0xFF7CD0FF)
private val Ink = Color(0xFFEFF2EE)
private val InkDim = Color(0xFF8D9386)
private val Hairline = Color(0xFFEFF2EE).copy(alpha = 0.14f)

/**
 * Direction A — multi-step editor, broadcast desk edition.
 * Underline step tracker, hairline preview frame, proportional clip strip with
 * plain-text Replace / Snap / Split actions. Zero pills, zero chrome noise.
 */
@Composable
fun ObsidianEditorScreen(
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
    modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Spacer(Modifier.height(26.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(
        "Evening Trains Run on Banked Solar",
        color = Ink,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f).padding(end = 8.dp),
      )
      Text("${formatConceptTimecode(state.totalMs)} TRIM", color = InkDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
    }

    // Step tracker — underline tabs as plain text.
    Row(Modifier.fillMaxWidth()) {
      ConceptEditorSteps.forEachIndexed { i, step ->
        Column(
          Modifier.weight(1f).clickable { onSelectStep(i) }.testTag("obsidian_step_$i")
            .padding(vertical = 6.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            "0${i + 1} ${step.uppercase()}",
            color = if (state.step == i) Chart else InkDim,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.6.sp,
          )
          Spacer(Modifier.height(4.dp))
          Box(
            Modifier.fillMaxWidth(0.6f).height(2.dp)
              .background(if (state.step == i) Chart else Color.Transparent),
          )
        }
      }
    }

    // Preview frame.
    Box(
      Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        .border(1.dp, Hairline, RoundedCornerShape(16.dp))
        .background(Color(0xFF101511), RoundedCornerShape(16.dp))
        .testTag("obsidian_preview"),
    ) {
      Text(
        activeClipTitle(state),
        color = Ink.copy(alpha = 0.8f),
        fontSize = 13.sp,
        modifier = Modifier.align(Alignment.Center).padding(16.dp),
      )
      Text(
        formatConceptTimecode(state.playheadMs),
        color = Chart,
        fontSize = 12.sp,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
      )
      Text(
        if (state.playing) "‖" else "▶",
        color = Ink,
        fontSize = 20.sp,
        modifier = Modifier.align(Alignment.CenterEnd).padding(12.dp)
          .clickable(onClick = onPlayPause).testTag("obsidian_playpause"),
      )
    }

    // Transport.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(
        if (state.playing) "Pause" else "Play",
        color = Chart,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.clickable(onClick = onPlayPause).padding(vertical = 4.dp),
      )
      Spacer(Modifier.weight(1f))
      Text(
        "${formatConceptTimecode(state.playheadMs)} / ${formatConceptTimecode(state.totalMs)}",
        color = Ink, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
      )
    }
    Box(Modifier.fillMaxWidth().height(2.dp).background(Ink.copy(alpha = 0.12f))) {
      val f = if (state.totalMs > 0) state.playheadMs.toFloat() / state.totalMs else 0f
      Box(Modifier.fillMaxWidth(f).height(2.dp).background(Chart))
    }

    // Clip strip — widths proportional to duration. Tap to select, act inline.
    Text("TIMELINE", color = InkDim, fontSize = 10.sp, letterSpacing = 2.4.sp)
    Row(
      Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      state.clips.forEach { clip ->
        val selected = state.selectedClipId == clip.id
        val edge = when (clip.kind) {
          ConceptClipKind.BEAT -> Chart
          ConceptClipKind.BROLL -> Cyan
          ConceptClipKind.OVERLAY -> Ink
          ConceptClipKind.OUTFIT -> Color(0xFFDDB8FF)
        }
        Column(
          Modifier.width((clip.seconds * 16f).dp.coerceAtLeast(44.dp)).height(64.dp)
            .border(1.dp, if (selected) Chart else Hairline, RoundedCornerShape(10.dp))
            .clickable { onSelectClip(clip.id) }
            .testTag("obsidian_clip_${clip.id}")
            .padding(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Box(Modifier.width(14.dp).height(3.dp).background(edge))
          Text(clip.title, color = Ink.copy(alpha = 0.85f), fontSize = 9.5.sp, maxLines = 2, lineHeight = 12.sp)
          Text(
            "%.1fs%s".format(clip.seconds, if (clip.snappedToBeat) " ⌁" else ""),
            color = InkDim, fontSize = 9.sp, fontFamily = FontFamily.Monospace,
          )
        }
      }
    }

    // Inline quick actions — plain text, appear only with a selection.
    if (state.selectedClipId != null) {
      Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
        Text("Replace", color = Chart, fontSize = 13.sp,
          modifier = Modifier.clickable { onReplaceClip(state.selectedClipId) }.testTag("obsidian_action_replace").padding(vertical = 6.dp))
        Text("Snap to beat", color = Chart, fontSize = 13.sp,
          modifier = Modifier.clickable { onSnapClip(state.selectedClipId) }.testTag("obsidian_action_snap").padding(vertical = 6.dp))
        Text("Split", color = Chart, fontSize = 13.sp,
          modifier = Modifier.clickable { onSplitClip(state.selectedClipId) }.testTag("obsidian_action_split").padding(vertical = 6.dp))
      }
    }

    Button(
      onClick = onExport,
      modifier = Modifier.fillMaxWidth().height(52.dp).testTag("obsidian_export"),
      shape = RoundedCornerShape(14.dp),
      colors = ButtonDefaults.buttonColors(containerColor = Chart, contentColor = Color(0xFF141F00)),
    ) { Text("Export", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    Spacer(Modifier.height(28.dp))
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
fun ObsidianEditorDemo() {
  val demo = rememberEditorDemoState()
  ObsidianEditorScreen(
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
