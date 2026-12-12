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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptCutaway
import com.clipstudio.designlab.CutawayDemoState
import com.clipstudio.designlab.assets.assetArtBrush
import com.clipstudio.designlab.beatWordTimesMs
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.designlab.rememberCutawayDemoState

private val kineticBg = Color(0xFF0A0A0A)
private val kineticWhite = Color(0xFFF4F4F4)
private val kineticGrey = Color(0xFF6E6E6E)
private val kineticLine = Color(0xFF2C2C2C)

private fun mono() = FontFamily.Monospace

@Composable
private fun KineticHatch(color: Color, modifier: Modifier = Modifier) {
  Canvas(modifier) {
    if (size.width <= 0f || size.height <= 0f) return@Canvas
    clipRect {
      val step = 12.dp.toPx()
      var x = -size.height
      while (x < size.width) {
        drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 2f)
        x += step
      }
    }
  }
}

/**
 * Cutaway Studio — Kinetic Mono. Stark black-and-white, oversized numerals, sharp
 * corners. Same real editing contract as every direction: word-snapped seams,
 * transition cyclers, live reservations, draggable PiP, inline beat editing.
 */
@Composable
fun KineticCutawayStudio(state: CutawayDemoState) {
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
      .background(kineticBg)
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp),
  ) {
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(
        "CUTAWAY STUDIO",
        color = kineticWhite, fontSize = 20.sp, fontWeight = FontWeight.Black,
        modifier = Modifier.weight(1f),
      )
      Text(
        formatConceptTimecode(state.totalMs),
        color = kineticGrey, fontSize = 13.sp, fontFamily = mono(), fontWeight = FontWeight.Bold,
      )
    }
    Spacer(Modifier.height(12.dp))

    // Preview — sharp corners, no border radius anywhere.
    Box(
      Modifier
        .fillMaxWidth()
        .height(300.dp)
        .border(2.dp, kineticWhite),
    ) {
      if (activeCutaway != null) {
        Box(Modifier.fillMaxSize().background(assetArtBrush(activeCutaway.id)))
        Text(
          activeCutaway.title.uppercase(),
          color = kineticWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold,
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
            .border(2.dp, kineticWhite)
            .background(kineticBg.copy(alpha = 0.94f))
            .testTag("kinetic_cutaway_pip"),
          contentAlignment = Alignment.Center,
        ) {
          Text("YOU", color = kineticWhite, fontSize = 11.sp, fontWeight = FontWeight.Black)
        }
      } else if (selectedCutaway != null && selectedCutaway.progress != null) {
        KineticHatch(kineticLine, Modifier.fillMaxSize())
        Text(
          "${(selectedCutaway.progress * 100).toInt()}",
          color = kineticWhite, fontSize = 64.sp, fontWeight = FontWeight.Black, fontFamily = mono(),
          modifier = Modifier.align(Alignment.Center),
        )
        Text(
          "RENDERING",
          color = kineticGrey, fontSize = 11.sp, fontWeight = FontWeight.Bold,
          modifier = Modifier.align(Alignment.Center).padding(top = 84.dp),
        )
      } else {
        Box(Modifier.fillMaxSize().background(Color(0xFF141414)), contentAlignment = Alignment.Center) {
          Text(
            state.beats[activeBeatIndex].role.uppercase(),
            color = kineticGrey, fontSize = 16.sp, fontWeight = FontWeight.Bold,
          )
        }
      }
      Text(
        formatConceptTimecode(state.playheadMs),
        color = kineticWhite, fontSize = 13.sp, fontFamily = mono(), fontWeight = FontWeight.Bold,
        modifier = Modifier
          .align(if (activeCutaway != null && !state.pipAtEnd) Alignment.BottomEnd else Alignment.BottomStart)
          .padding(10.dp),
      )
      Text(
        if (state.playing) "❚❚" else "▶",
        color = kineticWhite, fontSize = 20.sp,
        modifier = Modifier
          .align(Alignment.CenterEnd)
          .padding(14.dp)
          .clickable { state.togglePlaying() }
          .testTag("kinetic_cutaway_playpause"),
      )
    }
    Spacer(Modifier.height(14.dp))

    // Script strip + word ruler.
    val beat = state.beats[activeBeatIndex]
    Text(
      "0${activeBeatIndex + 1} ${beat.role.uppercase()}",
      color = kineticGrey, fontSize = 11.sp, fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(4.dp))
    Text(beat.script, color = kineticWhite, fontSize = 14.sp, lineHeight = 20.sp)
    Spacer(Modifier.height(4.dp))
    val wordTimes = beatWordTimesMs(beat.script, beat.seconds)
    val beatCutaways = state.cutaways.filter { it.beatIndex == activeBeatIndex }
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
      val w = size.width
      wordTimes.forEach { (_, t) ->
        val x = (t / (beat.seconds * 1000f)) * w
        drawLine(kineticLine, Offset(x, 12.dp.toPx()), Offset(x, 18.dp.toPx()), strokeWidth = 1.5f)
      }
      beatCutaways.forEach { c ->
        val xi = (c.cutInMs / (beat.seconds * 1000f)) * w
        val xo = (c.cutOutMs / (beat.seconds * 1000f)) * w
        val col = kineticWhite
        drawLine(col, Offset(xi, 0f), Offset(xi, 18.dp.toPx()), strokeWidth = 4f)
        drawLine(col, Offset(xo, 0f), Offset(xo, 18.dp.toPx()), strokeWidth = 4f)
        drawLine(col.copy(alpha = 0.4f), Offset(xi, 2.dp.toPx()), Offset(xo, 2.dp.toPx()), strokeWidth = 3f)
      }
    }
    Spacer(Modifier.height(14.dp))

    Text("TIMELINE", color = kineticGrey, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    val total = state.totalMs.toFloat().coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().height(46.dp)) {
      val trackW = maxWidth
      state.cutaways.forEach { c ->
        val win = state.cutawayWindowMs(c)
        val xStart = win.first / total
        val width = (win.last - win.first) / total
        val selected = c.id == state.selectedCutawayId
        Box(
          Modifier
            .width(trackW * width)
            .height(46.dp)
            .offset(x = trackW * xStart)
            .padding(horizontal = 1.dp)
            .border(if (selected) 2.dp else 1.dp, if (selected) kineticWhite else kineticGrey)
            .clickable { state.selectCutaway(c.id) }
            .testTag("kinetic_cutaway_block_${c.id}"),
        ) {
          if (c.progress != null) {
            KineticHatch(kineticLine, Modifier.fillMaxSize())
            Box(Modifier.fillMaxWidth(c.progress).height(46.dp).background(kineticWhite.copy(alpha = 0.3f)))
            Text(
              "${(c.progress * 100).toInt()}",
              color = kineticWhite, fontSize = 16.sp, fontWeight = FontWeight.Black, fontFamily = mono(),
              modifier = Modifier.align(Alignment.Center),
            )
          } else {
            Box(Modifier.fillMaxSize().background(assetArtBrush(c.id)))
          }
          Text(
            c.inTransition.glyph,
            color = kineticWhite, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier
              .align(Alignment.CenterStart)
              .padding(start = 4.dp)
              .clickable { state.cycleTransition(c.id, atIn = true) }
              .testTag("kinetic_cutaway_trans_in_${c.id}"),
          )
          Text(
            c.outTransition.glyph,
            color = kineticWhite, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier
              .align(Alignment.CenterEnd)
              .padding(end = 4.dp)
              .clickable { state.cycleTransition(c.id, atIn = false) }
              .testTag("kinetic_cutaway_trans_out_${c.id}"),
          )
        }
      }
      Box(
        Modifier
          .width(3.dp)
          .height(46.dp)
          .offset(x = trackW * (state.playheadMs / total))
          .background(kineticWhite),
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
            .border(if (sel) 2.dp else 1.dp, if (sel) kineticWhite else kineticLine)
            .clickable { state.selectBeat(i) }
            .testTag("kinetic_cutaway_beat_$i")
            .padding(4.dp),
        ) {
          Text("${i + 1} ${b.role.uppercase()}", color = kineticWhite, fontSize = 10.sp, maxLines = 1)
          Text("${b.seconds}S", color = kineticGrey, fontSize = 9.sp, fontFamily = mono())
        }
      }
    }
    Spacer(Modifier.height(14.dp))

    when {
      selectedCutaway != null -> KineticCutawayInspector(state, selectedCutaway)
      state.selectedBeatIndex != null && state.selectedBeatIndex!! < state.beats.size ->
        KineticBeatInspector(state, state.selectedBeatIndex!!)
      else -> Text(
        "TAP A BEAT OR A CUTAWAY BLOCK.",
        color = kineticGrey, fontSize = 12.sp, fontWeight = FontWeight.Bold,
      )
    }
    Spacer(Modifier.height(28.dp))
  }
}

@Composable
private fun KineticCutawayInspector(state: CutawayDemoState, c: ConceptCutaway) {
  Column(
    Modifier
      .fillMaxWidth()
      .border(2.dp, kineticWhite)
      .padding(14.dp),
  ) {
    Text(c.title.uppercase(), color = kineticWhite, fontSize = 16.sp, fontWeight = FontWeight.Black)
    Text(c.prompt.uppercase(), color = kineticGrey, fontSize = 10.sp, maxLines = 1)
    Spacer(Modifier.height(10.dp))
    listOf(true to "IN", false to "OUT").forEach { (atIn, label) ->
      val seamMs = if (atIn) c.cutInMs else c.cutOutMs
      val absMs = state.beatStartMs(c.beatIndex) + seamMs
      val trans = if (atIn) c.inTransition else c.outTransition
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          "$label ${formatConceptTimecode(absMs)}",
          color = kineticWhite, fontSize = 12.sp, fontFamily = mono(), fontWeight = FontWeight.Bold,
        )
        Text(
          " · “${state.seamWord(c.id, atIn).uppercase()}”",
          color = kineticGrey, fontSize = 11.sp,
          modifier = Modifier.weight(1f),
        )
        Text(
          "−", color = kineticWhite, fontSize = 18.sp, fontWeight = FontWeight.Black,
          modifier = Modifier
            .clickable { state.nudgeCut(c.id, atIn, -250) }
            .testTag("kinetic_cutaway_nudge_${if (atIn) "in" else "out"}_minus_${c.id}")
            .padding(horizontal = 10.dp),
        )
        Text(
          "+", color = kineticWhite, fontSize = 18.sp, fontWeight = FontWeight.Black,
          modifier = Modifier
            .clickable { state.nudgeCut(c.id, atIn, 250) }
            .testTag("kinetic_cutaway_nudge_${if (atIn) "in" else "out"}_plus_${c.id}")
            .padding(horizontal = 10.dp),
        )
        Text(
          "${trans.glyph} ${trans.label.uppercase()} ${trans.durationMs}",
          color = kineticGrey, fontSize = 10.sp, fontFamily = mono(),
          modifier = Modifier
            .clickable { state.cycleTransition(c.id, atIn) }
            .testTag("kinetic_cutaway_transrow_${if (atIn) "in" else "out"}_${c.id}"),
        )
      }
      Spacer(Modifier.height(6.dp))
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
      Text(
        "REGENERATE", color = kineticWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
          .clickable { state.regenerateCutaway(c.id) }
          .testTag("kinetic_cutaway_regen_${c.id}"),
      )
      Text(
        "DETACH", color = kineticGrey, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
          .clickable { state.detachCutaway(c.id) }
          .testTag("kinetic_cutaway_detach_${c.id}"),
      )
      if (c.progress != null) {
        Text(
          "RENDERING ${(c.progress * 100).toInt()}",
          color = kineticGrey, fontSize = 11.sp, fontFamily = mono(),
        )
      }
    }
  }
}

@Composable
private fun KineticBeatInspector(state: CutawayDemoState, index: Int) {
  val beat = state.beats[index]
  Column(
    Modifier
      .fillMaxWidth()
      .border(2.dp, kineticWhite)
      .padding(14.dp),
  ) {
    Text(
      "0${index + 1} ${beat.role.uppercase()} ${beat.seconds}S",
      color = kineticGrey, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = mono(),
    )
    Spacer(Modifier.height(6.dp))
    TextField(
      value = beat.script,
      onValueChange = { state.editBeatScript(index, it) },
      modifier = Modifier.fillMaxWidth().testTag("kinetic_cutaway_beat_script"),
      colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedTextColor = kineticWhite,
        unfocusedTextColor = kineticWhite,
        cursorColor = kineticWhite,
        focusedIndicatorColor = kineticWhite,
        unfocusedIndicatorColor = kineticLine,
      ),
      textStyle = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        "−0.5S", color = kineticWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
          .clickable { state.retimeBeat(index, -0.5f) }
          .testTag("kinetic_cutaway_beat_slower")
          .padding(end = 14.dp),
      )
      Text(
        "+0.5S", color = kineticWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
          .clickable { state.retimeBeat(index, 0.5f) }
          .testTag("kinetic_cutaway_beat_faster")
          .padding(end = 14.dp),
      )
      Text(
        "SPLIT", color = kineticWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
          .clickable { state.splitBeat(index) }
          .testTag("kinetic_cutaway_beat_split")
          .padding(end = 14.dp),
      )
      Text(
        "+ CUTAWAY", color = kineticWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
          .clickable { state.addCutaway(index) }
          .testTag("kinetic_cutaway_add"),
      )
    }
  }
}

/** Demo wrapper with real local state. */
@Composable
fun KineticCutawayDemo() {
  KineticCutawayStudio(rememberCutawayDemoState())
}
