package com.clipstudio.designlab.cutaway

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptCutaway
import com.clipstudio.designlab.ConceptTransition
import com.clipstudio.designlab.CutawayDemoState
import com.clipstudio.designlab.assets.assetArtBrush
import com.clipstudio.designlab.beatWordTimesMs
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.designlab.rememberCutawayDemoState

private val obsidianBg = Color(0xFF0B0D0F)
private val obsidianPanel = Color(0xFF14171A)
private val obsidianHairline = Color(0xFF2A2F34)
private val obsidianSignal = Color(0xFFC4F82A)
private val obsidianInk = Color(0xFFEDEFF2)
private val obsidianDim = Color(0xFF8A929B)

private fun mono() = FontFamily.Monospace

/** Hatched reservation fill: diagonal lines, drawn live while a cutaway renders. */
@Composable
private fun HatchFill(color: Color, modifier: Modifier = Modifier) {
  Canvas(modifier) {
    if (size.width <= 0f || size.height <= 0f) return@Canvas
    clipRect {
      val step = 10.dp.toPx()
      var x = -size.height
      while (x < size.width) {
        drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 1.5f)
        x += step
      }
    }
  }
}

/** Talking-head placeholder plate with the beat role — what the camera rests on. */
@Composable
private fun TalkingHeadPlate(role: String, modifier: Modifier = Modifier) {
  Box(modifier.background(obsidianPanel), contentAlignment = Alignment.Center) {
    Text(role, color = obsidianDim, fontSize = 15.sp)
  }
}

/**
 * Cutaway Studio — Obsidian Broadcast.
 *
 * Detailed b-roll insertion editing. Answers, on screen:
 *  - Edit: tap a cutaway block → seam nudges (±250 ms, word-snapped), transition
 *    cyclers with real blend durations, regenerate/detach.
 *  - When the camera cuts: seam ticks sit on the word ruler under the spoken
 *    script; the inspector names the exact word each seam lands on.
 *  - Transitions: seam glyphs on the timeline walk CUT→WHIP→RAMP→MATCH on tap.
 *  - PiP: during playback inside a rendered cutaway the talking head minimizes to
 *    a draggable bottom-corner window; tap or drag to swap corners.
 *  - Nothing ready: unrendered insertions are hatched reservations with live %
 *    and the camera never leaves the head — no black frames, ever.
 *  - Beats: tap a beat → inline script edit, ±0.5 s re-time, split at midpoint.
 */
@Composable
fun ObsidianCutawayStudio(state: CutawayDemoState) {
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
      .background(obsidianBg)
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp),
  ) {
    Spacer(Modifier.height(14.dp))
    // Header
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(
        "Evening Trains Run on Banked Solar",
        color = obsidianInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.weight(1f),
      )
      Text(
        "${formatConceptTimecode(state.totalMs)} TRIM",
        color = obsidianDim, fontSize = 11.sp, fontFamily = mono(),
      )
    }
    Spacer(Modifier.height(12.dp))

    // ---- Preview pane: exactly what the viewer sees at the playhead ----
    Box(
      Modifier
        .fillMaxWidth()
        .height(300.dp)
        .border(1.dp, obsidianHairline, RoundedCornerShape(14.dp)),
    ) {
      if (activeCutaway != null) {
        Box(Modifier.fillMaxSize().background(assetArtBrush(activeCutaway.id)))
        Text(
          activeCutaway.title,
          color = obsidianInk, fontSize = 11.sp, fontFamily = mono(),
          modifier = Modifier.padding(10.dp),
        )
        // Minimized talking head — draggable PiP, bottom corner.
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
            .border(1.dp, obsidianSignal, RoundedCornerShape(8.dp))
            .background(obsidianPanel.copy(alpha = 0.92f))
            .testTag("obsidian_cutaway_pip"),
          contentAlignment = Alignment.Center,
        ) {
          Text("YOU", color = obsidianSignal, fontSize = 10.sp, fontFamily = mono())
        }
      } else if (selectedCutaway != null && selectedCutaway.progress != null) {
        // Reservation preview: never blank — hatch + live percent.
        HatchFill(obsidianHairline, Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
          Text("RENDERING", color = obsidianDim, fontSize = 11.sp, fontFamily = mono())
          Text(
            "${(selectedCutaway.progress * 100).toInt()}%",
            color = obsidianSignal, fontSize = 28.sp, fontFamily = mono(), fontWeight = FontWeight.Bold,
          )
        }
      } else {
        TalkingHeadPlate(state.beats[activeBeatIndex].role, Modifier.fillMaxSize())
      }
      Text(
        formatConceptTimecode(state.playheadMs),
        color = obsidianSignal, fontSize = 12.sp, fontFamily = mono(),
        modifier = Modifier
          .align(if (activeCutaway != null && !state.pipAtEnd) Alignment.BottomEnd else Alignment.BottomStart)
          .padding(10.dp),
      )
      Text(
        if (state.playing) "❚❚" else "▶",
        color = obsidianInk, fontSize = 18.sp,
        modifier = Modifier
          .align(Alignment.CenterEnd)
          .padding(14.dp)
          .clickable { state.togglePlaying() }
          .testTag("obsidian_cutaway_playpause"),
      )
    }
    Spacer(Modifier.height(14.dp))

    // ---- Script strip with the word ruler: seams land on spoken words ----
    val beat = state.beats[activeBeatIndex]
    Text(
      "0${activeBeatIndex + 1} · ${beat.role.uppercase()}",
      color = obsidianDim, fontSize = 10.sp, fontFamily = mono(),
    )
    Spacer(Modifier.height(4.dp))
    Text(beat.script, color = obsidianInk, fontSize = 14.sp, lineHeight = 20.sp)
    Spacer(Modifier.height(4.dp))
    val wordTimes = beatWordTimesMs(beat.script, beat.seconds)
    val beatCutaways = state.cutaways.filter { it.beatIndex == activeBeatIndex }
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
      val w = size.width
      wordTimes.forEach { (_, t) ->
        val x = (t / (beat.seconds * 1000f)) * w
        drawLine(obsidianHairline, Offset(x, 12.dp.toPx()), Offset(x, 18.dp.toPx()), strokeWidth = 1f)
      }
      beatCutaways.forEach { c ->
        val xi = (c.cutInMs / (beat.seconds * 1000f)) * w
        val xo = (c.cutOutMs / (beat.seconds * 1000f)) * w
        val col = if (c.progress == null) obsidianSignal else obsidianDim
        drawLine(col, Offset(xi, 0f), Offset(xi, 18.dp.toPx()), strokeWidth = 3f)
        drawLine(col, Offset(xo, 0f), Offset(xo, 18.dp.toPx()), strokeWidth = 3f)
        drawLine(col.copy(alpha = 0.5f), Offset(xi, 2.dp.toPx()), Offset(xo, 2.dp.toPx()), strokeWidth = 2f)
      }
    }
    Spacer(Modifier.height(14.dp))

    // ---- Dual-track timeline: b-roll insertions above, beats below ----
    Text("TIMELINE", color = obsidianDim, fontSize = 10.sp, fontFamily = mono())
    Spacer(Modifier.height(6.dp))
    val total = state.totalMs.toFloat().coerceAtLeast(1f)
    // B-roll track
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(44.dp)) {
      val trackW = maxWidth
      state.cutaways.forEach { c ->
        val win = state.cutawayWindowMs(c)
        val xStart = (win.first / total)
        val width = ((win.last - win.first) / total)
        val selected = c.id == state.selectedCutawayId
        Box(
          Modifier
            .width(trackW * width)
            .height(44.dp)
            .offset(x = trackW * xStart)
            .padding(horizontal = 1.dp)
            .border(1.dp, if (selected) obsidianSignal else obsidianHairline, RoundedCornerShape(6.dp))
            .clickable { state.selectCutaway(c.id) }
            .testTag("obsidian_cutaway_block_${c.id}"),
        ) {
          if (c.progress != null) {
            HatchFill(obsidianHairline.copy(alpha = 0.7f), Modifier.fillMaxSize())
            Box(Modifier.fillMaxWidth(c.progress).height(44.dp).background(obsidianSignal.copy(alpha = 0.25f)))
            Text(
              "${(c.progress * 100).toInt()}%",
              color = obsidianInk, fontSize = 10.sp, fontFamily = mono(),
              modifier = Modifier.align(Alignment.Center),
            )
          } else {
            Box(Modifier.fillMaxSize().background(assetArtBrush(c.id), RoundedCornerShape(6.dp)))
          }
          // Seam glyphs — tap cycles the transition.
          Text(
            c.inTransition.glyph,
            color = obsidianSignal, fontSize = 13.sp,
            modifier = Modifier
              .align(Alignment.CenterStart)
              .padding(start = 3.dp)
              .clickable { state.cycleTransition(c.id, atIn = true) }
              .testTag("obsidian_cutaway_trans_in_${c.id}"),
          )
          Text(
            c.outTransition.glyph,
            color = obsidianSignal, fontSize = 13.sp,
            modifier = Modifier
              .align(Alignment.CenterEnd)
              .padding(end = 3.dp)
              .clickable { state.cycleTransition(c.id, atIn = false) }
              .testTag("obsidian_cutaway_trans_out_${c.id}"),
          )
        }
      }
      // Playhead
      Box(
        Modifier
          .width(2.dp)
          .height(44.dp)
          .offset(x = trackW * (state.playheadMs / total))
          .background(obsidianSignal),
      )
    }
    Spacer(Modifier.height(4.dp))
    // A-roll beat track
    Row(Modifier.fillMaxWidth().height(40.dp)) {
      state.beats.forEachIndexed { i, b ->
        val w = ((b.seconds * 1000f) / total).coerceAtLeast(0.001f)
        val sel = state.selectedBeatIndex == i
        Column(
          Modifier
            .weight(w)
            .height(40.dp)
            .padding(horizontal = 1.dp)
            .border(1.dp, if (sel) obsidianSignal else obsidianHairline, RoundedCornerShape(6.dp))
            .clickable { state.selectBeat(i) }
            .testTag("obsidian_cutaway_beat_$i")
            .padding(4.dp),
        ) {
          Text("${i + 1} · ${b.role}", color = obsidianInk, fontSize = 10.sp, maxLines = 1)
          Text("${b.seconds}s", color = obsidianDim, fontSize = 9.sp, fontFamily = mono())
        }
      }
    }
    Spacer(Modifier.height(14.dp))

    // ---- Inspector ----
    when {
      selectedCutaway != null -> ObsidianCutawayInspector(state, selectedCutaway)
      state.selectedBeatIndex != null && state.selectedBeatIndex!! < state.beats.size ->
        ObsidianBeatInspector(state, state.selectedBeatIndex!!)
      else -> Text(
        "Tap a beat to edit it, or a cutaway block to move its seams.",
        color = obsidianDim, fontSize = 12.sp,
      )
    }
    Spacer(Modifier.height(28.dp))
  }
}

@Composable
private fun ObsidianCutawayInspector(state: CutawayDemoState, c: ConceptCutaway) {
  Column(
    Modifier
      .fillMaxWidth()
      .border(1.dp, obsidianHairline, RoundedCornerShape(12.dp))
      .padding(14.dp),
  ) {
    Text(c.title, color = obsidianInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    Text(c.prompt, color = obsidianDim, fontSize = 11.sp, maxLines = 1)
    Spacer(Modifier.height(10.dp))

    // Seam rows: word-snapped nudges + exact spoken word each seam lands on.
    listOf(true to "IN", false to "OUT").forEach { (atIn, label) ->
      val seamMs = if (atIn) c.cutInMs else c.cutOutMs
      val absMs = state.beatStartMs(c.beatIndex) + seamMs
      val trans = if (atIn) c.inTransition else c.outTransition
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          "$label ${formatConceptTimecode(absMs)}",
          color = obsidianSignal, fontSize = 11.sp, fontFamily = mono(),
        )
        Text(
          " · on “${state.seamWord(c.id, atIn)}”",
          color = obsidianInk, fontSize = 11.sp,
          modifier = Modifier.weight(1f),
        )
        Text(
          "−", color = obsidianInk, fontSize = 16.sp,
          modifier = Modifier
            .clickable { state.nudgeCut(c.id, atIn, -250) }
            .testTag("obsidian_cutaway_nudge_${if (atIn) "in" else "out"}_minus_${c.id}")
            .padding(horizontal = 10.dp),
        )
        Text(
          "+", color = obsidianInk, fontSize = 16.sp,
          modifier = Modifier
            .clickable { state.nudgeCut(c.id, atIn, 250) }
            .testTag("obsidian_cutaway_nudge_${if (atIn) "in" else "out"}_plus_${c.id}")
            .padding(horizontal = 10.dp),
        )
        Text(
          "${trans.glyph} ${trans.label} · ${trans.durationMs}ms",
          color = obsidianDim, fontSize = 10.sp, fontFamily = mono(),
          modifier = Modifier
            .clickable { state.cycleTransition(c.id, atIn) }
            .testTag("obsidian_cutaway_transrow_${if (atIn) "in" else "out"}_${c.id}"),
        )
      }
      Spacer(Modifier.height(6.dp))
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
      Text(
        "Regenerate", color = obsidianSignal, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.regenerateCutaway(c.id) }
          .testTag("obsidian_cutaway_regen_${c.id}"),
      )
      Text(
        "Detach", color = obsidianDim, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.detachCutaway(c.id) }
          .testTag("obsidian_cutaway_detach_${c.id}"),
      )
      if (c.progress != null) {
        Text(
          "rendering ${(c.progress * 100).toInt()}%",
          color = obsidianDim, fontSize = 11.sp, fontFamily = mono(),
        )
      }
    }
  }
}

@Composable
private fun ObsidianBeatInspector(state: CutawayDemoState, index: Int) {
  val beat = state.beats[index]
  Column(
    Modifier
      .fillMaxWidth()
      .border(1.dp, obsidianHairline, RoundedCornerShape(12.dp))
      .padding(14.dp),
  ) {
    Text(
      "0${index + 1} · ${beat.role.uppercase()} · ${beat.seconds}s",
      color = obsidianDim, fontSize = 10.sp, fontFamily = mono(),
    )
    Spacer(Modifier.height(6.dp))
    TextField(
      value = beat.script,
      onValueChange = { state.editBeatScript(index, it) },
      modifier = Modifier.fillMaxWidth().testTag("obsidian_cutaway_beat_script"),
      colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedTextColor = obsidianInk,
        unfocusedTextColor = obsidianInk,
        cursorColor = obsidianSignal,
        focusedIndicatorColor = obsidianSignal,
        unfocusedIndicatorColor = obsidianHairline,
      ),
      textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        "−0.5s", color = obsidianInk, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.retimeBeat(index, -0.5f) }
          .testTag("obsidian_cutaway_beat_slower")
          .padding(end = 14.dp),
      )
      Text(
        "+0.5s", color = obsidianInk, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.retimeBeat(index, 0.5f) }
          .testTag("obsidian_cutaway_beat_faster")
          .padding(end = 14.dp),
      )
      Text(
        "Split", color = obsidianInk, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.splitBeat(index) }
          .testTag("obsidian_cutaway_beat_split")
          .padding(end = 14.dp),
      )
      Text(
        "+ B-roll cutaway", color = obsidianSignal, fontSize = 12.sp,
        modifier = Modifier
          .clickable { state.addCutaway(index) }
          .testTag("obsidian_cutaway_add"),
      )
    }
  }
}

/** Demo wrapper with real local state. */
@Composable
fun ObsidianCutawayDemo() {
  ObsidianCutawayStudio(rememberCutawayDemoState())
}
