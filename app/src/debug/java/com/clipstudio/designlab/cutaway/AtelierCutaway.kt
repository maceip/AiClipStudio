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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptCutaway
import com.clipstudio.designlab.CutawayDemoState
import com.clipstudio.designlab.assets.assetArtBrush
import com.clipstudio.designlab.beatWordTimesMs
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.designlab.rememberCutawayDemoState

private val atelierPaper = Color(0xFFF4EEE2)
private val atelierInk = Color(0xFF26221B)
private val atelierFaint = Color(0xFF8B8071)
private val atelierRule = Color(0xFFD8CFC0)
private val atelierAccent = Color(0xFF9A3B1E)

private fun serif() = FontFamily.Serif

@Composable
private fun AtelierHatch(color: Color, modifier: Modifier = Modifier) {
  Canvas(modifier) {
    if (size.width <= 0f || size.height <= 0f) return@Canvas
    clipRect {
      val step = 9.dp.toPx()
      var x = -size.height
      while (x < size.width) {
        drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 1f)
        x += step
      }
    }
  }
}

/**
 * Cutaway Studio — Atelier Print. Warm paper, serif display type, thin ink rules,
 * plate numbers. Same real contract: word-snapped seams, transition cyclers, live
 * reservations, draggable PiP, inline beat editing.
 */
@Composable
fun AtelierCutawayStudio(state: CutawayDemoState) {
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

  Column(
    Modifier
      .fillMaxSize()
      .background(atelierPaper)
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp),
  ) {
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(
        "Cutaway Studio",
        color = atelierInk, fontSize = 20.sp, fontFamily = serif(),
        modifier = Modifier.weight(1f),
      )
      Text(formatConceptTimecode(state.totalMs), color = atelierFaint, fontSize = 12.sp, fontFamily = serif())
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(atelierRule))
    Spacer(Modifier.height(12.dp))

    Box(
      Modifier
        .fillMaxWidth()
        .height(300.dp)
        .border(1.dp, atelierInk, RoundedCornerShape(4.dp)),
    ) {
      if (activeCutaway != null) {
        Box(Modifier.fillMaxSize().background(assetArtBrush(activeCutaway.id)))
        Text(
          "PLATE — ${activeCutaway.title}",
          color = atelierPaper, fontSize = 10.sp, fontFamily = serif(),
          modifier = Modifier.padding(10.dp),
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
            .border(1.dp, atelierPaper, RoundedCornerShape(4.dp))
            .background(atelierInk.copy(alpha = 0.9f))
            .testTag("atelier_cutaway_pip"),
          contentAlignment = Alignment.Center,
        ) {
          Text("YOU", color = atelierPaper, fontSize = 10.sp, fontFamily = serif())
        }
      } else if (selectedCutaway != null && selectedCutaway.progress != null) {
        AtelierHatch(atelierRule, Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
          Text("In preparation", color = atelierFaint, fontSize = 12.sp, fontFamily = serif())
          Text(
            "${(selectedCutaway.progress * 100).toInt()}%",
            color = atelierInk, fontSize = 30.sp, fontFamily = serif(),
          )
        }
      } else {
        Box(Modifier.fillMaxSize().background(Color(0xFFE9E2D2)), contentAlignment = Alignment.Center) {
          Text(state.beats[activeBeatIndex].role, color = atelierFaint, fontSize = 15.sp, fontFamily = serif())
        }
      }
      Text(
        formatConceptTimecode(state.playheadMs),
        color = if (activeCutaway != null) atelierPaper else atelierInk, fontSize = 12.sp, fontFamily = serif(),
        modifier = Modifier
          .align(if (activeCutaway != null && !state.pipAtEnd) Alignment.BottomEnd else Alignment.BottomStart)
          .padding(10.dp),
      )
      Text(
        if (state.playing) "❚❚" else "▶",
        color = if (activeCutaway != null) atelierPaper else atelierInk, fontSize = 18.sp,
        modifier = Modifier
          .align(Alignment.CenterEnd)
          .padding(14.dp)
          .clickable { state.togglePlaying() }
          .testTag("atelier_cutaway_playpause"),
      )
    }
    Spacer(Modifier.height(14.dp))

    val beat = state.beats[activeBeatIndex]
    Text(
      "PLATE ${activeBeatIndex + 1} — ${beat.role.uppercase()}",
      color = atelierFaint, fontSize = 10.sp, fontFamily = serif(),
    )
    Spacer(Modifier.height(4.dp))
    Text(beat.script, color = atelierInk, fontSize = 14.sp, lineHeight = 21.sp, fontFamily = serif())
    Spacer(Modifier.height(4.dp))
    val wordTimes = beatWordTimesMs(beat.script, beat.seconds)
    val beatCutaways = state.cutaways.filter { it.beatIndex == activeBeatIndex }
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
      val w = size.width
      wordTimes.forEach { (_, t) ->
        val x = (t / (beat.seconds * 1000f)) * w
        drawLine(atelierRule, Offset(x, 12.dp.toPx()), Offset(x, 18.dp.toPx()), strokeWidth = 1f)
      }
      beatCutaways.forEach { c ->
        val xi = (c.cutInMs / (beat.seconds * 1000f)) * w
        val xo = (c.cutOutMs / (beat.seconds * 1000f)) * w
        drawLine(atelierAccent, Offset(xi, 0f), Offset(xi, 18.dp.toPx()), strokeWidth = 2.5f)
        drawLine(atelierAccent, Offset(xo, 0f), Offset(xo, 18.dp.toPx()), strokeWidth = 2.5f)
        drawLine(atelierAccent.copy(alpha = 0.45f), Offset(xi, 2.dp.toPx()), Offset(xo, 2.dp.toPx()), strokeWidth = 1.5f)
      }
    }
    Spacer(Modifier.height(14.dp))

    Text("TIMELINE", color = atelierFaint, fontSize = 10.sp, fontFamily = serif())
    Box(Modifier.fillMaxWidth().height(1.dp).background(atelierRule))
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
            .border(1.dp, if (selected) atelierAccent else atelierRule, RoundedCornerShape(4.dp))
            .clickable { state.selectCutaway(c.id) }
            .testTag("atelier_cutaway_block_${c.id}"),
        ) {
          if (c.progress != null) {
            AtelierHatch(atelierRule, Modifier.fillMaxSize())
            Box(
              Modifier
                .fillMaxWidth(c.progress)
                .height(44.dp)
                .background(atelierAccent.copy(alpha = 0.3f), RoundedCornerShape(4.dp)),
            )
            Text(
              "${(c.progress * 100).toInt()}%",
              color = atelierInk, fontSize = 10.sp, fontFamily = serif(),
              modifier = Modifier.align(Alignment.Center),
            )
          } else {
            Box(Modifier.fillMaxSize().background(assetArtBrush(c.id), RoundedCornerShape(4.dp)))
          }
          Text(
            c.inTransition.glyph,
            color = if (c.progress == null) atelierPaper else atelierInk, fontSize = 13.sp,
            modifier = Modifier
              .align(Alignment.CenterStart)
              .padding(start = 4.dp)
              .clickable { state.cycleTransition(c.id, atIn = true) }
              .testTag("atelier_cutaway_trans_in_${c.id}"),
          )
          Text(
            c.outTransition.glyph,
            color = if (c.progress == null) atelierPaper else atelierInk, fontSize = 13.sp,
            modifier = Modifier
              .align(Alignment.CenterEnd)
              .padding(end = 4.dp)
              .clickable { state.cycleTransition(c.id, atIn = false) }
              .testTag("atelier_cutaway_trans_out_${c.id}"),
          )
        }
      }
      Box(
        Modifier
          .width(2.dp)
          .height(44.dp)
          .offset(x = trackW * (state.playheadMs / total))
          .background(atelierAccent),
      )
    }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth().height(42.dp)) {
      state.beats.forEachIndexed { i, b ->
        val w = ((b.seconds * 1000f) / total).coerceAtLeast(0.001f)
        val sel = state.selectedBeatIndex == i
        Column(
          Modifier
            .weight(w)
            .height(42.dp)
            .padding(horizontal = 1.dp)
            .border(1.dp, if (sel) atelierAccent else atelierRule, RoundedCornerShape(4.dp))
            .clickable { state.selectBeat(i) }
            .testTag("atelier_cutaway_beat_$i")
            .padding(4.dp),
        ) {
          Text("${i + 1} · ${b.role}", color = atelierInk, fontSize = 10.sp, maxLines = 1, fontFamily = serif())
          Text("${b.seconds} s", color = atelierFaint, fontSize = 9.sp, fontFamily = serif())
        }
      }
    }
    Spacer(Modifier.height(14.dp))

    when {
      selectedCutaway != null -> AtelierCutawayInspector(state, selectedCutaway)
      state.selectedBeatIndex != null && state.selectedBeatIndex!! < state.beats.size ->
        AtelierBeatInspector(state, state.selectedBeatIndex!!)
      else -> Text(
        "Tap a plate to edit it, or a cutaway block to move its seams.",
        color = atelierFaint, fontSize = 12.sp, fontFamily = serif(),
      )
    }
    Spacer(Modifier.height(28.dp))
  }
}

@Composable
private fun AtelierCutawayInspector(state: CutawayDemoState, c: ConceptCutaway) {
  Column(
    Modifier
      .fillMaxWidth()
      .border(1.dp, atelierInk, RoundedCornerShape(4.dp))
      .padding(14.dp),
  ) {
    Text(c.title, color = atelierInk, fontSize = 15.sp, fontFamily = serif())
    Text(c.prompt, color = atelierFaint, fontSize = 11.sp, maxLines = 1, fontFamily = serif())
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(atelierRule))
    listOf(true to "In", false to "Out").forEach { (atIn, label) ->
      val seamMs = if (atIn) c.cutInMs else c.cutOutMs
      val absMs = state.beatStartMs(c.beatIndex) + seamMs
      val trans = if (atIn) c.inTransition else c.outTransition
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          "$label ${formatConceptTimecode(absMs)}",
          color = atelierAccent, fontSize = 11.sp, fontFamily = serif(),
        )
        Text(
          " · on “${state.seamWord(c.id, atIn)}”",
          color = atelierInk, fontSize = 11.sp, fontFamily = serif(),
          modifier = Modifier.weight(1f),
        )
        Text(
          "−", color = atelierInk, fontSize = 16.sp,
          modifier = Modifier
            .clickable { state.nudgeCut(c.id, atIn, -250) }
            .testTag("atelier_cutaway_nudge_${if (atIn) "in" else "out"}_minus_${c.id}")
            .padding(horizontal = 10.dp),
        )
        Text(
          "+", color = atelierInk, fontSize = 16.sp,
          modifier = Modifier
            .clickable { state.nudgeCut(c.id, atIn, 250) }
            .testTag("atelier_cutaway_nudge_${if (atIn) "in" else "out"}_plus_${c.id}")
            .padding(horizontal = 10.dp),
        )
        Text(
          "${trans.glyph} ${trans.label} · ${trans.durationMs} ms",
          color = atelierFaint, fontSize = 10.sp, fontFamily = serif(),
          modifier = Modifier
            .clickable { state.cycleTransition(c.id, atIn) }
            .testTag("atelier_cutaway_transrow_${if (atIn) "in" else "out"}_${c.id}"),
        )
      }
      Spacer(Modifier.height(6.dp))
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
      Text(
        "Regenerate", color = atelierAccent, fontSize = 12.sp, fontFamily = serif(),
        modifier = Modifier
          .clickable { state.regenerateCutaway(c.id) }
          .testTag("atelier_cutaway_regen_${c.id}"),
      )
      Text(
        "Detach", color = atelierFaint, fontSize = 12.sp, fontFamily = serif(),
        modifier = Modifier
          .clickable { state.detachCutaway(c.id) }
          .testTag("atelier_cutaway_detach_${c.id}"),
      )
      if (c.progress != null) {
        Text(
          "in preparation ${(c.progress * 100).toInt()}%",
          color = atelierFaint, fontSize = 11.sp, fontFamily = serif(),
        )
      }
    }
  }
}

@Composable
private fun AtelierBeatInspector(state: CutawayDemoState, index: Int) {
  val beat = state.beats[index]
  Column(
    Modifier
      .fillMaxWidth()
      .border(1.dp, atelierInk, RoundedCornerShape(4.dp))
      .padding(14.dp),
  ) {
    Text(
      "PLATE ${index + 1} — ${beat.role.uppercase()} — ${beat.seconds} S",
      color = atelierFaint, fontSize = 10.sp, fontFamily = serif(),
    )
    Spacer(Modifier.height(6.dp))
    TextField(
      value = beat.script,
      onValueChange = { state.editBeatScript(index, it) },
      modifier = Modifier.fillMaxWidth().testTag("atelier_cutaway_beat_script"),
      colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedTextColor = atelierInk,
        unfocusedTextColor = atelierInk,
        cursorColor = atelierAccent,
        focusedIndicatorColor = atelierAccent,
        unfocusedIndicatorColor = atelierRule,
      ),
      textStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp, fontFamily = serif()),
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        "−0.5 s", color = atelierInk, fontSize = 12.sp, fontFamily = serif(),
        modifier = Modifier
          .clickable { state.retimeBeat(index, -0.5f) }
          .testTag("atelier_cutaway_beat_slower")
          .padding(end = 14.dp),
      )
      Text(
        "+0.5 s", color = atelierInk, fontSize = 12.sp, fontFamily = serif(),
        modifier = Modifier
          .clickable { state.retimeBeat(index, 0.5f) }
          .testTag("atelier_cutaway_beat_faster")
          .padding(end = 14.dp),
      )
      Text(
        "Split", color = atelierInk, fontSize = 12.sp, fontFamily = serif(),
        modifier = Modifier
          .clickable { state.splitBeat(index) }
          .testTag("atelier_cutaway_beat_split")
          .padding(end = 14.dp),
      )
      Text(
        "+ Cutaway", color = atelierAccent, fontSize = 12.sp, fontFamily = serif(),
        modifier = Modifier
          .clickable { state.addCutaway(index) }
          .testTag("atelier_cutaway_add"),
      )
    }
  }
}

/** Demo wrapper with real local state. */
@Composable
fun AtelierCutawayDemo() {
  AtelierCutawayStudio(rememberCutawayDemoState())
}
