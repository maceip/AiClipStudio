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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptEditorState
import com.clipstudio.designlab.ConceptEditorSteps
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.designlab.rememberEditorDemoState

private val KBlack = Color(0xFF050505)
private val KWhite = Color(0xFFFAFAFA)
private val KOrange = Color(0xFFFF4D00)

/**
 * Direction B — multi-step editor as kinetic poster.
 * Giant ghost numeral behind the stage, oversized step numerals, loud actions.
 */
@Composable
fun KineticEditorScreen(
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
    modifier.fillMaxSize().background(KBlack).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
    verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    Spacer(Modifier.height(30.dp))
    Text(
      "CUT THE\nCLIP.",
      color = KWhite, fontSize = 40.sp, fontWeight = FontWeight.Black,
      letterSpacing = (-1.5).sp, lineHeight = 38.sp,
    )

    // Step numerals — the numeral is the tab.
    Row(horizontalArrangement = Arrangement.spacedBy(30.dp)) {
      ConceptEditorSteps.forEachIndexed { i, step ->
        Column(
          Modifier.clickable { onSelectStep(i) }.testTag("kinetic_step_$i"),
        ) {
          Text(
            "0${i + 1}",
            color = if (state.step == i) KWhite else KWhite.copy(alpha = 0.22f),
            fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp,
          )
          Text(
            step.uppercase(),
            color = if (state.step == i) KOrange else KWhite.copy(alpha = 0.22f),
            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.5.sp,
          )
        }
      }
    }

    // Stage with ghost numeral watermark.
    Box(
      Modifier.fillMaxWidth().height(216.dp)
        .background(KWhite.copy(alpha = 0.04f), RoundedCornerShape(8.dp))
        .border(1.dp, KWhite.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
        .testTag("kinetic_preview"),
    ) {
      Text(
        "0${state.step + 1}",
        color = KWhite.copy(alpha = 0.06f),
        fontSize = 180.sp, fontWeight = FontWeight.Black,
        modifier = Modifier.align(Alignment.Center).offset(y = 10.dp),
      )
      Text(
        activeClipTitle(state),
        color = KWhite, fontSize = 15.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.align(Alignment.Center).padding(24.dp),
      )
      Text(
        formatConceptTimecode(state.playheadMs),
        color = KOrange, fontSize = 26.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
        modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
      )
      Text(
        if (state.playing) "STOP" else "PLAY",
        color = KWhite, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp,
        modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp)
          .clickable(onClick = onPlayPause).testTag("kinetic_playpause"),
      )
    }

    // Hairline transport.
    Box(Modifier.fillMaxWidth().height(3.dp).background(KWhite.copy(alpha = 0.15f))) {
      val f = if (state.totalMs > 0) state.playheadMs.toFloat() / state.totalMs else 0f
      Box(Modifier.fillMaxWidth(f).height(3.dp).background(KOrange))
    }

    // Clip strip — tall slabs, proportional widths.
    Row(
      Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      state.clips.forEach { clip ->
        val selected = state.selectedClipId == clip.id
        Column(
          Modifier.width((clip.seconds * 15f).dp.coerceAtLeast(52.dp)).height(92.dp)
            .border(
              2.dp,
              if (selected) KOrange else KWhite.copy(alpha = 0.25f),
              RoundedCornerShape(6.dp),
            )
            .clickable { onSelectClip(clip.id) }
            .testTag("kinetic_clip_${clip.id}")
            .padding(8.dp),
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            clip.title.uppercase(),
            color = if (selected) KOrange else KWhite,
            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
            maxLines = 3, lineHeight = 13.sp,
          )
          Text(
            "%.1f%s".format(clip.seconds, if (clip.snappedToBeat) "⌁" else ""),
            color = KWhite.copy(alpha = 0.5f), fontSize = 11.sp, fontFamily = FontFamily.Monospace,
          )
        }
      }
    }

    if (state.selectedClipId != null) {
      Row(horizontalArrangement = Arrangement.spacedBy(34.dp)) {
        Text("REPLACE", color = KOrange, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
          modifier = Modifier.clickable { onReplaceClip(state.selectedClipId) }.testTag("kinetic_action_replace").padding(vertical = 8.dp))
        Text("SNAP", color = KOrange, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
          modifier = Modifier.clickable { onSnapClip(state.selectedClipId) }.testTag("kinetic_action_snap").padding(vertical = 8.dp))
        Text("SPLIT", color = KOrange, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
          modifier = Modifier.clickable { onSplitClip(state.selectedClipId) }.testTag("kinetic_action_split").padding(vertical = 8.dp))
      }
    }

    Button(
      onClick = onExport,
      modifier = Modifier.fillMaxWidth().height(58.dp).testTag("kinetic_export"),
      shape = RoundedCornerShape(6.dp),
      colors = ButtonDefaults.buttonColors(containerColor = KWhite, contentColor = KBlack),
    ) { Text("EXPORT →", fontWeight = FontWeight.Black, fontSize = 15.sp, letterSpacing = 2.5.sp) }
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
fun KineticEditorDemo() {
  val demo = rememberEditorDemoState()
  KineticEditorScreen(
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
