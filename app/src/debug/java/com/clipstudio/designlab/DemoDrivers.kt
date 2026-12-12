package com.clipstudio.designlab

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay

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
class IdeaBeatsDemoState(private val scope: kotlinx.coroutines.CoroutineScope) {
  var idea by androidx.compose.runtime.mutableStateOf(CONCEPT_IDEA)
  var beats by androidx.compose.runtime.mutableStateOf<List<ConceptBeat>>(emptyList())
  var generating by androidx.compose.runtime.mutableStateOf(false)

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
  val scope = androidx.compose.runtime.rememberCoroutineScope()
  return androidx.compose.runtime.remember { IdeaBeatsDemoState(scope) }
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
