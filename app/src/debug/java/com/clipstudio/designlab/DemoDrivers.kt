package com.clipstudio.designlab

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Real local ticker that drives concept components inside the design-lab gallery so
 * motion variants can be exercised on device. Production wiring replaces this with
 * real engine progress (ModelDownloadWorker / RenderClipWorker / LiteRT-LM streaming).
 */
@Composable
fun rememberLoopingProgress(cycleMs: Int = 5200, holdEndMs: Int = 900): State<Float> =
  produceState(initialValue = 0f, cycleMs) {
    while (true) {
      val steps = 52
      for (i in 0..steps) {
        value = i / steps.toFloat()
        delay((cycleMs / steps).toLong())
      }
      delay(holdEndMs.toLong())
    }
  }

/** Stage verbs rotate with progress so transparent loaders can show real state changes. */
fun stageForProgress(progress: Float, stages: List<String>): String {
  if (stages.isEmpty()) return ""
  val idx = (progress * stages.size).toInt().coerceIn(0, stages.size - 1)
  return stages[idx]
}

val generationStages = listOf("Reading the idea", "Drafting beats", "Voicing narration", "Dressing the frame")

/**
 * Real local state machine behind every Idea→Beats demo variant: generate streams
 * the four beats in one at a time, rewrite swaps in the alternate phrasing for the
 * requested tone. Production wiring replaces `generate`/`rewrite` internals with
 * the LiteRT-LM engine; the interaction contract stays identical.
 */
class IdeaBeatsDemoState(private val scope: CoroutineScope) {
  var idea by mutableStateOf(CONCEPT_IDEA)
  var beats by mutableStateOf<List<ConceptBeat>>(emptyList())
  var generating by mutableStateOf(false)

  fun generate() {
    if (generating) return
    generating = true
    scope.launch {
      try {
        beats = emptyList()
        val src = sampleBeats()
        for (i in src.indices) {
          beats = beats + src[i].copy(streaming = true)
          delay(650)
          beats = beats.mapIndexed { j, b -> if (j == i) b.copy(streaming = false) else b }
        }
      } finally {
        generating = false
      }
    }
  }

  fun rewrite(index: Int, tone: String) {
    val alt = altScriptFor(index, tone) ?: return
    beats = beats.mapIndexed { j, b -> if (j == index) b.copy(script = alt) else b }
  }
}

@Composable
fun rememberIdeaBeatsDemoState(): IdeaBeatsDemoState {
  val scope = rememberCoroutineScope()
  return remember { IdeaBeatsDemoState(scope) }
}

/**
 * Real local state machine behind every multi-step editor demo variant. Snap, replace
 * and split genuinely mutate the clip list; playback advances the playhead live.
 * Production wiring swaps these mutations for EditorViewModel intents — the composable
 * contract (`ConceptEditorState` in, callbacks out) is unchanged.
 */
class EditorDemoState(private val scope: CoroutineScope) {
  var step by mutableIntStateOf(0)
  var clips by mutableStateOf(sampleClips())
  var selectedClipId by mutableStateOf<String?>(null)
  var playing by mutableStateOf(false)
  var playheadMs by mutableLongStateOf(0L)
  private var playJob: Job? = null

  val totalMs: Long get() = (clips.sumOf { it.seconds.toDouble() } * 1000).toLong()

  fun selectStep(i: Int) { step = i.coerceIn(0, 3) }
  fun selectClip(id: String) { selectedClipId = if (selectedClipId == id) null else id }

  fun togglePlaying() {
    playJob?.cancel()
    playJob = null
    playing = !playing
    if (playing) {
      if (playheadMs >= totalMs) playheadMs = 0L
      playJob = scope.launch {
        try {
          while (playing && playheadMs < totalMs) {
            delay(120)
            playheadMs = (playheadMs + 120L).coerceAtMost(totalMs)
          }
        } finally {
          playing = false
        }
      }
    }
  }

  /** Snap-to-grid: clip duration conforms to the nearest 0.5 s beat boundary. */
  fun snapClip(id: String) {
    clips = clips.map {
      if (it.id == id) {
        val snapped = (it.seconds * 2).toInt().coerceAtLeast(1) / 2f
        it.copy(seconds = snapped, snappedToBeat = true)
      } else it
    }
    playheadMs = playheadMs.coerceAtMost(totalMs)
  }

  /** Replace cycles the clip through its alternate takes. */
  fun replaceClip(id: String) {
    val takes = mapOf(
      "br0" to listOf("Depot canopy sweep" to 4.0f, "Battery hall dolly" to 4.5f, "Night platform wide" to 3.5f),
      "ov0" to listOf("Lower-third headline" to 3.0f, "Kinetic caption strip" to 2.5f, "Big number stamp" to 2.0f),
    )
    clips = clips.map {
      if (it.id == id) {
        val options = takes[id]
        if (options != null) {
          val current = options.indexOfFirst { o -> o.first == it.title }
          val alt = options[(current + 1 + options.size) % options.size]
          it.copy(title = alt.first, seconds = alt.second)
        } else {
          it.copy(title = if (it.title.endsWith("(alt take)")) it.title.removeSuffix(" (alt take)") else "${it.title} (alt take)")
        }
      } else it
    }
    playheadMs = playheadMs.coerceAtMost(totalMs)
  }

  /** Split cuts the clip into two halves at its midpoint. */
  fun splitClip(id: String) {
    val idx = clips.indexOfFirst { it.id == id }
    if (idx < 0) return
    val clip = clips[idx]
    val half = clip.seconds / 2f
    clips = clips.take(idx) +
      clip.copy(id = "${id}a", title = "${clip.title} · A", seconds = half) +
      clip.copy(id = "${id}b", title = "${clip.title} · B", seconds = clip.seconds - half) +
      clips.drop(idx + 1)
    selectedClipId = "${id}a"
  }

  fun editorState() = ConceptEditorState(
    step = step,
    clips = clips,
    selectedClipId = selectedClipId,
    playing = playing,
    playheadMs = playheadMs,
    totalMs = totalMs,
  )
}

@Composable
fun rememberEditorDemoState(): EditorDemoState {
  val scope = rememberCoroutineScope()
  return remember { EditorDemoState(scope) }
}

fun formatConceptTimecode(ms: Long): String {
  val safeMs = ms.coerceAtLeast(0L)
  val totalTenths = safeMs / 100L
  val tenths = (totalTenths % 10L).toInt()
  val totalSec = totalTenths / 10L
  val sec = (totalSec % 60L).toInt()
  val min = (totalSec / 60L).toInt()
  return "%02d:%02d.%d".format(min, sec, tenths)
}

/**
 * Real local state machine behind every asset-generation demo variant. Generate
 * enqueues a new asset whose progress ticks 0→1 live; attach pins a finished asset
 * to a beat. Production wiring replaces the ticker with the real diffusion/render
 * pipeline — the screen contract is unchanged.
 */
class AssetGenDemoState(private val scope: CoroutineScope) {
  var tab by mutableIntStateOf(0)
  var prompt by mutableStateOf("Drone sweep across solar canopies at golden hour")
  var broll by mutableStateOf(sampleAssets())
  var overlays by mutableStateOf(
    listOf(
      ConceptAsset("v0", "Kinetic caption strip", "Bold lower-third keyed to beat two", null, null),
      ConceptAsset("v1", "Big number stamp", "Oversized statistic burn-in", null, 1),
    ),
  )
  var outfits by mutableStateOf(sampleOutfits())
  var generating by mutableStateOf(false)
  private var nextId = 100

  init {
    val initialInFlight = (broll + overlays + outfits).filter { it.progress != null }
    if (initialInFlight.isNotEmpty()) {
      scope.launch {
        while (true) {
          delay(180)
          var any = false
          val stepFn: (ConceptAsset) -> ConceptAsset = { a ->
            val p = a.progress
            if (p == null) a else {
              val next = p + 0.04f
              if (next >= 1f) a.copy(progress = null) else { any = true; a.copy(progress = next) }
            }
          }
          broll = broll.map(stepFn)
          overlays = overlays.map(stepFn)
          outfits = outfits.map(stepFn)
          if (!any) break
        }
      }
    }
  }

  val currentAssets: List<ConceptAsset>
    get() = when (tab) { 0 -> broll; 1 -> overlays; else -> outfits }

  fun selectTab(i: Int) { tab = i.coerceIn(0, 2) }

  fun generate() {
    if (generating || prompt.isBlank()) return
    generating = true
    val id = "gen${nextId++}"
    val fresh = ConceptAsset(id, prompt.take(34), prompt, 0f, null)
    when (tab) {
      0 -> broll = listOf(fresh) + broll
      1 -> overlays = listOf(fresh) + overlays
      else -> outfits = listOf(fresh) + outfits
    }
    scope.launch {
      try {
        var p = 0f
        while (p < 1f) {
          delay(140)
          p = (p + 0.06f).coerceAtMost(1f)
          updateAsset(id) { it.copy(progress = p) }
        }
        updateAsset(id) { it.copy(progress = null) } // null = finished rendering
      } finally {
        generating = false
      }
    }
  }

  fun attach(assetId: String, beatIndex: Int) {
    updateAsset(assetId) { it.copy(attachedToBeat = beatIndex.coerceIn(0, 3)) }
  }

  fun cycleAttach(assetId: String) {
    val pinnedCount = currentAssets.count { it.attachedToBeat != null }
    updateAsset(assetId) { asset ->
      val nextBeat = if (asset.attachedToBeat == null) {
        pinnedCount % 4
      } else {
        (asset.attachedToBeat + 1) % 4
      }
      asset.copy(attachedToBeat = nextBeat)
    }
  }

  private fun updateAsset(id: String, f: (ConceptAsset) -> ConceptAsset) {
    broll = broll.map { if (it.id == id) f(it) else it }
    overlays = overlays.map { if (it.id == id) f(it) else it }
    outfits = outfits.map { if (it.id == id) f(it) else it }
  }
}

/** progress semantics for assets: null = finished, 0f..1f = rendering. */
fun ConceptAsset.isRendering(): Boolean = progress != null

@Composable
fun rememberAssetGenDemoState(): AssetGenDemoState {
  val scope = rememberCoroutineScope()
  return remember { AssetGenDemoState(scope) }
}

private fun altScriptFor(index: Int, tone: String): String? {
  val table = mapOf(
    (0 to "Punchier") to "Tonight, your train home runs on sunshine banked at noon. Nothing else.",
    (0 to "Calmer") to "This evening, commuter trains begin running quietly on solar power stored during the day.",
    (0 to "Shorter") to "Evening trains now run on banked midday solar.",
    (0 to "More formal") to "Effective tonight, evening commuter service operates exclusively on solar energy stored during midday hours.",
    (1 to "Punchier") to "Three depots drink the noon sun. After sunset, they pour it straight into the rails.",
    (1 to "Calmer") to "Three battery depots along the corridor store midday solar energy and release it to substations after dark.",
    (1 to "Shorter") to "Three depots store noon solar and feed the rails after dark.",
    (1 to "More formal") to "Three corridor battery depots capture peak midday solar generation and supply traction substations during evening hours.",
    (2 to "Punchier") to "Nineteen of twenty-one rush hours. Zero diesel. The grid barely blinked.",
    (2 to "Calmer") to "Grid telemetry shows backup diesel generators remained offline through nineteen of the last twenty-one rush hours.",
    (2 to "Shorter") to "Diesel stayed offline for nineteen of twenty-one rush hours.",
    (2 to "More formal") to "Grid telemetry confirms that backup diesel generation remained offline across nineteen of the preceding twenty-one peak periods.",
    (3 to "Punchier") to "Two more yards this fall. Then the whole line sleeps on sunshine.",
    (3 to "Calmer") to "Two additional storage yards begin construction this fall, extending clean night service across the metro line.",
    (3 to "Shorter") to "Two more solar yards arrive this fall.",
    (3 to "More formal") to "Construction of two additional solar storage facilities commences this fall, extending clean evening service across the metropolitan network.",
  )
  return table[index to tone]
}

/**
 * Real local state machine behind every Cutaway Studio variant. This is the detailed
 * b-roll editing contract: seams snap to spoken-word boundaries, transitions cycle
 * real blend durations, reservations render live, and playback shows exactly what
 * the viewer sees — full-frame talking head, or b-roll full-bleed with the head
 * minimized to a draggable corner PiP. Production wiring swaps these mutations for
 * EditorViewModel / RenderClipWorker intents; the composable contract is unchanged.
 */
class CutawayDemoState(private val scope: CoroutineScope) {
  var beats by mutableStateOf(sampleBeats())
  var cutaways by mutableStateOf(sampleCutaways())
  var selectedCutawayId by mutableStateOf<String?>(null)
  var selectedBeatIndex by mutableStateOf<Int?>(null)
  var playing by mutableStateOf(false)
  var playheadMs by mutableLongStateOf(0L)
  /** false = PiP anchored bottom-start (the default answer), true = bottom-end. */
  var pipAtEnd by mutableStateOf(false)
  private var nextCutawayId = cutaways.size
  private var playJob: Job? = null

  val totalMs: Long get() = (beats.sumOf { it.seconds.toDouble() } * 1000).toLong()

  /** Absolute start of a beat on the master timeline. */
  fun beatStartMs(index: Int): Long =
    (beats.take(index).sumOf { it.seconds.toDouble() } * 1000).toLong()

  fun beatMs(index: Int): Long = (beats[index].seconds * 1000).toLong()

  /** Absolute master-timeline window a cutaway covers. */
  fun cutawayWindowMs(c: ConceptCutaway): LongRange {
    val base = beatStartMs(c.beatIndex)
    return (base + c.cutInMs)..(base + c.cutOutMs)
  }

  /** What the camera shows at a playhead position: null = talking head full-frame. */
  fun activeCutawayAt(ms: Long): ConceptCutaway? =
    cutaways.firstOrNull { it.progress == null && ms in cutawayWindowMs(it) }

  /** Seam positions snap to the nearest spoken-word boundary inside the beat. */
  private fun wordBoundariesMs(beatIndex: Int): List<Long> {
    val b = beats[beatIndex]
    return beatWordTimesMs(b.script, b.seconds).map { it.second } + beatMs(beatIndex)
  }

  private fun snapToWord(beatIndex: Int, ms: Long): Long {
    val bounds = wordBoundariesMs(beatIndex)
    return bounds.minByOrNull { kotlin.math.abs(it - ms) } ?: ms
  }

  /** Drag-equivalent nudge: moves a seam by deltaMs, snapped to word boundaries,
   *  clamped so in < out with a 500 ms minimum window inside the beat. */
  fun nudgeCut(id: String, atIn: Boolean, deltaMs: Long) {
    cutaways = cutaways.map { c ->
      if (c.id != id || c.beatIndex !in beats.indices) return@map c
      val maxEnd = beatMs(c.beatIndex).coerceAtLeast(0L)
      val current = if (atIn) c.cutInMs else c.cutOutMs
      val raw = current + deltaMs
      val bounds = wordBoundariesMs(c.beatIndex).distinct().sorted()
      val nearest = bounds.minByOrNull { kotlin.math.abs(it - raw) } ?: raw
      // Avoid deadlock when word spacing exceeds |deltaMs|: step to the next distinct boundary in direction.
      val snapped = when {
        nearest != current || deltaMs == 0L -> nearest
        deltaMs > 0L -> bounds.firstOrNull { it > current } ?: raw
        else -> bounds.lastOrNull { it < current } ?: raw
      }
      if (atIn) {
        val maxIn = (c.cutOutMs - 500L).coerceAtLeast(0L)
        c.copy(cutInMs = snapped.coerceIn(0L, maxIn))
      } else {
        val minOut = (c.cutInMs + 500L).coerceAtMost(maxEnd)
        c.copy(cutOutMs = snapped.coerceIn(minOut, maxEnd))
      }
    }
  }

  /** Tap a seam glyph to walk CUT → WHIP → RAMP → MATCH with real durations. */
  fun cycleTransition(id: String, atIn: Boolean) {
    val order = ConceptTransition.entries
    cutaways = cutaways.map { c ->
      if (c.id != id) return@map c
      val next = order[((if (atIn) c.inTransition else c.outTransition).ordinal + 1) % order.size]
      if (atIn) c.copy(inTransition = next) else c.copy(outTransition = next)
    }
  }

  fun selectCutaway(id: String) {
    selectedCutawayId = if (selectedCutawayId == id) null else id
    if (selectedCutawayId != null) selectedBeatIndex = null
    // Scrub the preview to the seam so the editor sees exactly what will cut.
    selectedCutawayId?.let { cid ->
      cutaways.firstOrNull { it.id == cid }?.let { c ->
        playheadMs = beatStartMs(c.beatIndex) + c.cutInMs
      }
    }
  }

  fun selectBeat(index: Int) {
    selectedBeatIndex = if (selectedBeatIndex == index) null else index
    if (selectedBeatIndex != null) selectedCutawayId = null
  }

  /** Queue a new b-roll reservation on a beat: it renders live from 0f. */
  fun addCutaway(beatIndex: Int) {
    if (beatIndex !in beats.indices) return
    val id = "cwn${nextCutawayId++}"
    val span = beatMs(beatIndex).coerceAtLeast(500L)
    val cin = snapToWord(beatIndex, span / 4).coerceIn(0L, (span - 500L).coerceAtLeast(0L))
    val coutTarget = snapToWord(beatIndex, (span * 3) / 4)
    val cout = maxOf(coutTarget, cin + 500L).coerceAtMost(span)
    cutaways = cutaways + ConceptCutaway(
      id, beatIndex, "Night platform wide", "Commuters boarding under platform lights",
      cin, cout, ConceptTransition.CUT, ConceptTransition.CUT, 0.02f,
    )
    selectedCutawayId = id
    pumpRendering()
  }

  private var renderingJobActive = false
  /** Real render ticker: every unrendered reservation advances until finished. */
  fun pumpRendering() {
    if (renderingJobActive) return
    if (cutaways.none { it.progress != null }) return
    renderingJobActive = true
    scope.launch {
      try {
        while (true) {
          delay(140)
          var anyActive = false
          cutaways = cutaways.map { c ->
            val p = c.progress
            if (p == null) c else {
              val next = (p + 0.018f)
              if (next >= 1f) c.copy(progress = null) else { anyActive = true; c.copy(progress = next) }
            }
          }
          if (!anyActive && cutaways.none { it.progress != null }) break
        }
      } finally {
        renderingJobActive = false
      }
    }
  }

  // ----- beat editing -----

  fun editBeatScript(index: Int, text: String) {
    beats = beats.mapIndexed { i, b -> if (i == index) b.copy(script = text) else b }
  }

  /** ±0.5 s re-time; cutaways clamp inside the new beat length. */
  fun retimeBeat(index: Int, deltaSeconds: Float) {
    if (index !in beats.indices) return
    beats = beats.mapIndexed { i, b ->
      if (i == index) b.copy(seconds = (b.seconds + deltaSeconds).coerceIn(2f, 12f)) else b
    }
    val maxEnd = beatMs(index)
    cutaways = cutaways.map { c ->
      if (c.beatIndex != index) c
      else {
        val clampedOut = c.cutOutMs.coerceAtMost(maxEnd)
        val clampedIn = c.cutInMs.coerceAtMost((clampedOut - 500L).coerceAtLeast(0L)).coerceAtLeast(0L)
        c.copy(cutInMs = clampedIn, cutOutMs = clampedOut)
      }
    }
    playheadMs = playheadMs.coerceAtMost(totalMs)
  }

  /** Split a beat at its midpoint word; the second half inherits the remainder. */
  fun splitBeat(index: Int) {
    if (index !in beats.indices) return
    val b = beats[index]
    if (b.seconds < 2f) return
    val words = b.script.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.size < 4) return
    val mid = words.size / 2
    val first = words.take(mid).joinToString(" ")
    val second = words.drop(mid).joinToString(" ")
    val secA = b.seconds / 2f
    val secB = b.seconds - secA
    val newBeats = beats.toMutableList()
    newBeats[index] = b.copy(script = first, seconds = secA, role = b.role + " · A")
    newBeats.add(index + 1, b.copy(script = second, seconds = secB, role = b.role + " · B"))
    beats = newBeats.mapIndexed { idx, beat -> beat.copy(index = idx) }
    // Cutaways: drop ones that no longer fit their beat; keep indices consistent.
    cutaways = cutaways.mapNotNull { c ->
      when {
        c.beatIndex < index -> c
        c.beatIndex == index -> if (c.cutOutMs <= (secA * 1000).toLong()) c else null
        else -> c.copy(beatIndex = c.beatIndex + 1)
      }
    }
    if (selectedCutawayId != null && cutaways.none { it.id == selectedCutawayId }) {
      selectedCutawayId = null
    }
    if (selectedBeatIndex == index) selectedBeatIndex = null
  }

  /** Re-render a finished cutaway from scratch: back to a live reservation. */
  fun regenerateCutaway(id: String) {
    cutaways = cutaways.map { c -> if (c.id == id) c.copy(progress = 0.02f) else c }
    pumpRendering()
  }

  /** Remove the insertion entirely; camera stays on the talking head for the beat. */
  fun detachCutaway(id: String) {
    cutaways = cutaways.filterNot { it.id == id }
    if (selectedCutawayId == id) selectedCutawayId = null
  }

  /** The spoken word a seam lands on — the real answer to "when does it cut". */
  fun seamWord(id: String, atIn: Boolean): String {
    val c = cutaways.firstOrNull { it.id == id } ?: return ""
    val times = beatWordTimesMs(beats[c.beatIndex].script, beats[c.beatIndex].seconds)
    if (times.isEmpty()) return ""
    val at = if (atIn) c.cutInMs else c.cutOutMs
    val idx = times.indices.minByOrNull { kotlin.math.abs(times[it].second - at) } ?: 0
    return times[idx].first
  }

  fun togglePipCorner() { pipAtEnd = !pipAtEnd }

  fun togglePlaying() {
    playJob?.cancel()
    playJob = null
    playing = !playing
    if (playing) {
      if (playheadMs >= totalMs) playheadMs = 0L
      playJob = scope.launch {
        try {
          while (playing && playheadMs < totalMs) {
            delay(120)
            playheadMs = (playheadMs + 120L).coerceAtMost(totalMs)
          }
        } finally {
          playing = false
        }
      }
    }
  }

  init { pumpRendering() }
}

@Composable
fun rememberCutawayDemoState(): CutawayDemoState {
  val scope = rememberCoroutineScope()
  return remember { CutawayDemoState(scope) }
}
