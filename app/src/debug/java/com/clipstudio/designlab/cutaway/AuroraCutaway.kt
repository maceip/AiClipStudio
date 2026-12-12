package com.clipstudio.designlab.cutaway

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptCutaway
import com.clipstudio.designlab.CutawayDemoState
import com.clipstudio.designlab.assets.assetArtBrush
import com.clipstudio.designlab.beatWordTimesMs
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.designlab.rememberCutawayDemoState

private val auroraBg = Color(0xFF070B12)
private val auroraInk = Color(0xFFEAF2FF)
private val auroraDim = Color(0xFF93A3C0)
private val auroraPanel = Color(0xFF141C2E)
private val auroraStroke = Brush.linearGradient(
  listOf(Color(0xFF7BE8C9), Color(0xFF8FA8FF), Color(0xFFC99BF5)),
)

@Composable
private fun AuroraHatch(color: Color, modifier: Modifier = Modifier) {
  Canvas(modifier) {
    if (size.width <= 0f || size.height <= 0f) return@Canvas
    clipRect {
      val step = 11.dp.toPx()
      var x = -size.height
      while (x < size.width) {
        drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 1.5f)
        x += step
      }
    }
  }
}

/**
 * Cutaway Studio — Aurora Glass. Translucent aurora panels over deep space blue,
 * lowercase soft type, the generation stream always visible. Same real contract:
 * word-snapped seams, transition cyclers, live reservations, draggable PiP.
 */
@Composable
fun AuroraCutawayStudio(state: CutawayDemoState) {
  if (state.beats.isEmpty()) return
  val activeBeatIndex = run {
    var acc = 0L
    var idx = 0
    for (i in state.beats.indices) {
      val end = acc + state.beatMs(i)
      if (state.playheadMs < end) { idx = i; break }
      acc = end
      idx = i
    }
    idx.coerceAtMost(state.beats.size - 1)
  }
  val activeCutaway = state.activeCutawayAt(state.playheadMs)
  val selectedCutaway = state.cutaways.firstOrNull { it.id == state.selectedCutawayId }
  val glass = RoundedCornerShape(18.dp)

  Column(
    Modifier
      .fillMaxSize()
      .background(auroraBg)
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp),
  ) {
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(
        "cutaway studio",
        color = auroraInk, fontSize = 18.sp,
        modifier = Modifier.weight(1f),
      )
      Text(formatConceptTimecode(state.totalMs), color = auroraDim, fontSize = 12.sp)
    }
    Spacer(Modifier.height(12.dp))

    Box(
      Modifier
        .fillMaxWidth()
        .height(300.dp)
        .border(1.dp, Color(0x33FFFFFF), glass)
        .background(auroraPanel.copy(alpha = 0.55f), glass),
    ) {
      if (activeCutaway != null) {
        Box(Modifier.fillMaxSize().background(assetArtBrush(activeCutaway.id), glass))
        Text(
          activeCutaway.title,
          color = auroraInk, fontSize = 12.sp,
          modifier = Modifier.padding(12.dp),
        )
        Box(
          Modifier
            .align(if (state.pipAtEnd) Alignment.BottomEnd else Alignment.BottomStart)
            .padding(12.dp)
            .width(92.dp)
            .height(64.dp)
            .pointerInput(Unit) {
              var dragX = 0f
              detectDragGestures(
                onDragStart = { dragX = 0f },
                onDragCancel = { dragX = 0f },
                onDragEnd = { state.pipAtEnd = dragX > 0f; dragX = 0f },
              ) { _, amount -> dragX += amount.x }
            }
            .clickable { state.togglePipCorner() }
            .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(12.dp))
            .background(auroraBg.copy(alpha = 0.8f))
            .testTag("aurora_cutaway_pip"),
          contentAlignment = Alignment.Center,
        ) {
          Text("you", color = auroraInk, fontSize = 11.sp)
        }
      } else if (selectedCutaway != null && selectedCutaway.progress != null) {
        AuroraHatch(Color(0x22FFFFFF), Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
          Text("rendering", color = auroraDim, fontSize = 12.sp)
          Text("${(selectedCutaway.progress * 100).toInt()}%", color = auroraInk, fontSize = 30.sp)
          Spacer(Modifier.height(6.dp))
          Box(Modifier.width(120.dp).height(3.dp).background(Color(0x22FFFFFF), RoundedCornerShape(2.dp))) {
            Box(
              Modifier
                .fillMaxWidth(selectedCutaway.progress)
                .height(3.dp)
                .background(auroraStroke, RoundedCornerShape(2.dp)),
            )
          }
        }
      } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text(state.beats[activeBeatIndex].role.lowercase(), color = auroraDim, fontSize = 15.sp)
        }
      }
      Text(
        formatConceptTimecode(state.playheadMs),
        color = auroraInk, fontSize = 12.sp,
        modifier = Modifier
          .align(if (activeCutaway != null && !state.pipAtEnd) Alignment.BottomEnd else Alignment.BottomStart)
          .padding(12.dp),
      )
      Text(
        if (state.playing) "❚❚" else "▶",
        color = auroraInk, fontSize = 18.sp,
        modifier = Modifier
          .align(Alignment.CenterEnd)
          .padding(14.dp)
          .clickable { state.togglePlaying() }
          .testTag("aurora_cutaway_playpause"),
      )
    }
    Spacer(Modifier.height(14.dp))

    val beat = state.beats[activeBeatIndex]
    Text("0${activeBeatIndex + 1} · ${beat.role.lowercase()}", color = auroraDim, fontSize = 11.sp)
    Spacer(Modifier.height(4.dp))
    Text(beat.script, color = auroraInk, fontSize = 14.sp, lineHeight = 20.sp)
    Spacer(Modifier.height(4.dp))
    val wordTimes = beatWordTimesMs(beat.script, beat.seconds)
    val beatCutaways = state.cutaways.filter { it.beatIndex == activeBeatIndex }
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
      val w = size.width
      wordTimes.forEach { (_, t) ->
        val x = (t / (beat.seconds * 1000f)) * w
        drawLine(Color(0x22FFFFFF), Offset(x, 12.dp.toPx()), Offset(x, 18.dp.toPx()), strokeWidth = 1f)
      }
      beatCutaways.forEach { c ->
        val xi = (c.cutInMs / (beat.seconds * 1000f)) * w
        val xo = (c.cutOutMs / (beat.seconds * 1000f)) * w
        val col = Color(0xFF7BE8C9)
        drawLine(col, Offset(xi, 0f), Offset(xi, 18.dp.toPx()), strokeWidth = 3f)
        drawLine(col, Offset(xo, 0f), Offset(xo, 18.dp.toPx()), strokeWidth = 3f)
        drawLine(col.copy(alpha = 0.4f), Offset(xi, 2.dp.toPx()), Offset(xo, 2.dp.toPx()), strokeWidth = 2f)
      }
    }
    Spacer(Modifier.height(14.dp))

    Text("timeline", color = auroraDim, fontSize = 11.sp)
    Spacer(Modifier.height(6.dp))
    val total = state.totalMs.toFloat().coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().height(44.dp)) {
      val trackW = maxWidth
      state.cutaways.forEach { c ->
        val win = state.cutawayWindowMs(c)
        val xStart = win.first / total
        val width = (win.last - win.first) / total
        val selected = c.id == state.selectedCutawayId
        Box(
          Modifier
            .width(trackW * width)
            .height(44.dp)
            .offset(x = trackW * xStart)
            .padding(horizontal = 1.dp)
            .border(
              1.dp,
              if (selected) Color(0xFF7BE8C9) else Color(0x33FFFFFF),
              RoundedCornerShape(10.dp),
            )
            .clickable { state.selectCutaway(c.id) }
            .testTag("aurora_cutaway_block_${c.id}"),
        ) {
          if (c.progress != null) {
            AuroraHatch(Color(0x1EFFFFFF), Modifier.fillMaxSize())
            Box(
              Modifier
                .fillMaxWidth(c.progress)
                .height(44.dp)
                .background(auroraStroke, RoundedCornerShape(10.dp)),
            )
            Text(
              "${(c.progress * 100).toInt()}%",
              color = auroraBg, fontSize = 10.sp,
              modifier = Modifier.align(Alignment.Center),
            )
          } else {
            Box(Modifier.fillMaxSize().background(assetArtBrush(c.id), RoundedCornerShape(10.dp)))
          }
          Text(
            c.inTransition.glyph,
            color = auroraInk, fontSize = 13.sp,
            modifier = Modifier
              .align(Alignment.CenterStart)
              .padding(start = 4.dp)
              .clickable { state.cycleTransition(c.id, atIn = true) }
              .testTag("aurora_cutaway_trans_in_${c.id}"),
          )
          Text(
            c.outTransition.glyph,
            color = auroraInk, fontSize = 13.sp,
            modifier = Modifier
              .align(Alignment.CenterEnd)
              .padding(end = 4.dp)
              .clickable { state.cycleTransition(c.id, atIn = false) }
              .testTag("aurora_cutaway_trans_out_${c.id}"),
          )
        }
      }
      Box(
        Modifier
          .width(2.dp)
          .height(44.dp)
          .offset(x = trackW * (state.playheadMs / total))
          .background(auroraStroke),
      )
    }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth().height(40.dp)) {
      state.beats.forEachIndexed { i, b ->
        val w = ((b.seconds * 1000f) / total).coerceAtLeast(0.001f)
        val sel = state.selectedBeatIndex == i
        Column(
          Modifier
            .weight(w)
            .height(40.dp)
            .padding(horizontal = 1.dp)
            .border(
              1.dp,
              if (sel) Color(0xFF7BE8C9) else Color(0x22FFFFFF),
              RoundedCornerShape(10.dp),
            )
            .clickable { state.selectBeat(i) }
            .testTag("aurora_cutaway_beat_$i")
            .padding(4.dp),
        ) {
          Text("${i + 1} · ${b.role.lowercase()}", color = auroraInk, fontSize = 10.sp, maxLines = 1)
          Text("${b.seconds}s", color = auroraDim, fontSize = 9.sp)
        }
      }
    }
    Spacer(Modifier.height(14.dp))

    when {
      selectedCutaway != null -> AuroraCutawayInspector(state, selectedCutaway, glass)
      state.selectedBeatIndex != null && state.selectedBeatIndex!! < state.beats.size ->
        AuroraBeatInspector(state, state.selectedBeatIndex!!, glass)
      else -> Text(
        "tap a beat to edit it, or a cutaway block to move its seams.",
        color = auroraDim, fontSize = 12.sp,
      )
    }
    Spacer(Modifier.height(28.dp))
  }
}

@Composable
private fun AuroraCutawayInspector(state: CutawayDemoState, c: ConceptCutaway, glass: RoundedCornerShape) {
  Column(
    Modifier
      .fillMaxWidth()
      .border(1.dp, Color(0x33FFFFFF), glass)
      .background(auroraPanel.copy(alpha = 0.5f), glass)
      .padding(14.dp),
  ) {
    Text(c.title, color = auroraInk, fontSize = 14.sp)
    Text(c.prompt, color = auroraDim, fontSize = 11.sp, maxLines = 1)
    Spacer(Modifier.height(10.dp))
    listOf(true to "in", false to "out").forEach { (atIn, label) ->
      val seamMs = if (atIn) c.cutInMs else c.cutOutMs
      val absMs = state.beatStartMs(c.beatIndex) + seamMs
      val trans = if (atIn) c.inTransition else c.outTransition
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$label ${formatConceptTimecode(absMs)}", color = Color(0xFF7BE8C9), fontSize = 11.sp)
        Text(
          " · on “${state.seamWord(c.id, atIn)}”",
          color = auroraInk, fontSize = 11.sp,
          modifier = Modifier.weight(1f),
        )
        Text(
          "−", color = auroraInk, fontSize = 16.sp,
          modifier = Modifier
            .clickable { state.nudgeCut(c.id, atIn, -250) }
            .testTag("aurora_cutaway_nudge_${if (atIn) "in" else "out"}_minus_${c.id}")
            .padding(horizontal = 10.dp),
        )
        Text(
          "+", color = auroraInk, fontSize = 16.sp,
          modifier = Modifier
            .clickable { state.nudgeCut(c.id, atIn, 250) }
            .testTag("aurora_cutaway_nudge_${if (atIn) "in" else "out"}_plus_${c.id}")
            .padding(horizontal = 10.dp),
        )
        Text(
          "${trans.glyph} ${trans.label.lowercase()} · ${trans.durationMs}ms",
          color = auroraDim, fontSize = 10.sp,
          modifier = Modifier
            .clickable { state.cycleTransition(c.id, atIn) }
            .testTag("aurora_cutaway_transrow_${if (atIn) "in" else "out"}_${c.id}"),
        )
      }
      Spacer(Modifier.height(6.dp))
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
      Text(
        "regenerate", color = Color(0xFF7BE8C9), fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.regenerateCutaway(c.id) }
          .testTag("aurora_cutaway_regen_${c.id}"),
      )
      Text(
        "detach", color = auroraDim, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.detachCutaway(c.id) }
          .testTag("aurora_cutaway_detach_${c.id}"),
      )
      if (c.progress != null) {
        Text("rendering ${(c.progress * 100).toInt()}%", color = auroraDim, fontSize = 11.sp)
      }
    }
  }
}

@Composable
private fun AuroraBeatInspector(state: CutawayDemoState, index: Int, glass: RoundedCornerShape) {
  val beat = state.beats[index]
  Column(
    Modifier
      .fillMaxWidth()
      .border(1.dp, Color(0x33FFFFFF), glass)
      .background(auroraPanel.copy(alpha = 0.5f), glass)
      .padding(14.dp),
  ) {
    Text("0${index + 1} · ${beat.role.lowercase()} · ${beat.seconds}s", color = auroraDim, fontSize = 11.sp)
    Spacer(Modifier.height(6.dp))
    TextField(
      value = beat.script,
      onValueChange = { state.editBeatScript(index, it) },
      modifier = Modifier.fillMaxWidth().testTag("aurora_cutaway_beat_script"),
      colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedTextColor = auroraInk,
        unfocusedTextColor = auroraInk,
        cursorColor = Color(0xFF7BE8C9),
        focusedIndicatorColor = Color(0xFF7BE8C9),
        unfocusedIndicatorColor = Color(0x22FFFFFF),
      ),
      textStyle = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        "−0.5s", color = auroraInk, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.retimeBeat(index, -0.5f) }
          .testTag("aurora_cutaway_beat_slower")
          .padding(end = 14.dp),
      )
      Text(
        "+0.5s", color = auroraInk, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.retimeBeat(index, 0.5f) }
          .testTag("aurora_cutaway_beat_faster")
          .padding(end = 14.dp),
      )
      Text(
        "split", color = auroraInk, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.splitBeat(index) }
          .testTag("aurora_cutaway_beat_split")
          .padding(end = 14.dp),
      )
      Text(
        "+ b-roll cutaway", color = Color(0xFF7BE8C9), fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.addCutaway(index) }
          .testTag("aurora_cutaway_add"),
      )
    }
  }
}

/** Demo wrapper with real local state. */
@Composable
fun AuroraCutawayDemo() {
  AuroraCutawayStudio(rememberCutawayDemoState())
}
