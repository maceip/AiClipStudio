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
    scope.launch {
      generating = true
      beats = emptyList()
      val src = sampleBeats()
      for (i in src.indices) {
        beats = beats + src[i].copy(streaming = true)
        delay(650)
        beats = beats.mapIndexed { j, b -> if (j == i) b.copy(streaming = false) else b }
      }
      generating = false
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

  val totalMs: Long get() = (clips.sumOf { it.seconds.toDouble() } * 1000).toLong()

  fun selectStep(i: Int) { step = i.coerceIn(0, 3) }
  fun selectClip(id: String) { selectedClipId = if (selectedClipId == id) null else id }

  fun togglePlaying() {
    playing = !playing
    if (playing) {
      if (playheadMs >= totalMs) playheadMs = 0L
      scope.launch {
        while (playing && playheadMs < totalMs) {
          delay(120)
          playheadMs += 120
        }
        playing = false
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
  val totalSec = ms / 1000f
  val sec = totalSec.toInt()
  val tenths = ((totalSec - sec) * 10).toInt()
  return "%02d:%02d.%d".format(sec / 60, sec % 60, tenths)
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
      var p = 0f
      while (p < 1f) {
        delay(140)
        p = (p + 0.06f).coerceAtMost(1f)
        updateAsset(id) { it.copy(progress = p) }
      }
      updateAsset(id) { it.copy(progress = null) } // null = finished rendering
      generating = false
    }
  }

  fun attach(assetId: String, beatIndex: Int) {
    updateAsset(assetId) { it.copy(attachedToBeat = beatIndex.coerceIn(0, 3)) }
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
