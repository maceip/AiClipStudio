package com.clipstudio.designlab

import androidx.compose.runtime.Immutable

/**
 * Shared UI-model contracts for the four concept directions in the design lab.
 *
 * Every concept screen is a pure, state-hoisted composable: all data arrives as
 * parameters and every interaction leaves through callbacks, so each variant can be
 * wired to the real engines (LiteRT-LM beats, AudioGen, Ditto avatar, Render worker)
 * exactly like the production screens. The `*Demo` wrappers in each file hold real
 * local UI state so the variants can be exercised end-to-end on device.
 */

enum class ConceptDirection(val title: String, val summary: String) {
  OBSIDIAN("A · Obsidian Broadcast", "Evolved newsroom brand: hairline cards, mono timecodes, chartreuse signal."),
  KINETIC("B · Kinetic Mono", "Motion-first: oversized numerals, staggered entrances, stark black-and-white."),
  AURORA("C · Aurora Glass", "AI-native glass: translucent aurora panels, visible generation stream."),
  ATELIER("D · Atelier Print", "Editorial print: warm paper, serif display type, thin ink rules."),
}

enum class ConceptKind(val title: String) {
  LOADER("Transparent Loader"),
  IDEA_BEATS("Idea → 4 Beats"),
  EDITOR("Multi-Step Editor"),
  ASSETS("B-Roll · Overlays · Outfits"),
  CUTAWAY("Cutaway Studio"),
}

@Immutable
data class ConceptBeat(
  val index: Int,
  val role: String,
  val script: String,
  val seconds: Float,
  val streaming: Boolean = false,
)

enum class ConceptClipKind { BEAT, BROLL, OVERLAY, OUTFIT }

@Immutable
data class ConceptClip(
  val id: String,
  val title: String,
  val seconds: Float,
  val kind: ConceptClipKind,
  val snappedToBeat: Boolean = false,
)

@Immutable
data class ConceptEditorState(
  val step: Int,
  val clips: List<ConceptClip>,
  val selectedClipId: String?,
  val playing: Boolean,
  val playheadMs: Long,
  val totalMs: Long,
)

@Immutable
data class ConceptAsset(
  val id: String,
  val title: String,
  val prompt: String,
  /** null = finished rendering, 0f..1f = actively rendering (real progress of the demo driver) */
  val progress: Float?,
  val attachedToBeat: Int?,
)

val ConceptEditorSteps = listOf("Script", "Voice", "Visuals", "Publish")

fun sampleBeats(): List<ConceptBeat> = listOf(
  ConceptBeat(0, "Hook", "Starting tonight, every evening commuter train runs strictly on daytime solar power stored at the rail yards.", 5.5f),
  ConceptBeat(1, "Context", "Three corridor battery depots soak up peak midday sunshine and feed traction substations after sunset.", 7.5f),
  ConceptBeat(2, "Proof", "Grid telemetry confirms backup diesel generators stayed completely offline across nineteen of the last twenty-one rush hours.", 8.0f),
  ConceptBeat(3, "Takeaway", "Two more solar storage yards break ground this fall, expanding clean night service across the entire metro line.", 6.0f),
)

fun sampleClips(): List<ConceptClip> = listOf(
  ConceptClip("b0", "1 · Hook", 5.5f, ConceptClipKind.BEAT, snappedToBeat = true),
  ConceptClip("b1", "2 · Context", 7.5f, ConceptClipKind.BEAT, snappedToBeat = true),
  ConceptClip("br0", "Depot canopy sweep", 4.0f, ConceptClipKind.BROLL),
  ConceptClip("b2", "3 · Proof", 8.0f, ConceptClipKind.BEAT),
  ConceptClip("ov0", "Lower-third headline", 3.0f, ConceptClipKind.OVERLAY),
  ConceptClip("b3", "4 · Takeaway", 6.0f, ConceptClipKind.BEAT),
)

fun sampleAssets(): List<ConceptAsset> = listOf(
  ConceptAsset("a0", "Depot canopy sweep", "Drone-style sweep across solar canopies at golden hour", null, null),
  ConceptAsset("a1", "Battery hall interior", "Slow dolly past rows of megapack cabinets", 0.62f, null),
  ConceptAsset("a2", "Night platform wide", "Commuters boarding under platform lights", null, 2),
  ConceptAsset("a3", "Control room wall", "Telemetry wall glowing green across the grid", null, null),
)

fun sampleOutfits(): List<ConceptAsset> = listOf(
  ConceptAsset("o0", "Studio blazer", "Charcoal blazer, open collar, broadcast lighting", null, 0),
  ConceptAsset("o1", "Field jacket", "Olive field jacket for on-location reads", 0.45f, null),
  ConceptAsset("o2", "Evening knit", "Dark knit, low-key rim light", 0.35f, null),
)

const val CONCEPT_IDEA = "Evening commuter trains now run strictly on banked midday solar power."

// ---------- Cutaway studio contracts (b-roll insert editing) ----------

/**
 * How the camera leaves or returns to the talking head at a cut seam.
 * Glyph is drawn on the seam in timelines; duration is the real blend length.
 */
enum class ConceptTransition(val glyph: String, val label: String, val durationMs: Long) {
  CUT("▏", "Hard cut", 0),
  WHIP("≫", "Whip pan", 240),
  RAMP("↯", "Speed ramp", 320),
  MATCH("◐", "Match dissolve", 480),
}

/**
 * One b-roll insertion over a beat. Positions are relative to the beat's own start
 * so re-timing a beat keeps its cutaways aligned. `progress` is null once rendered;
 * while non-null the cutaway is a reservation: the camera never leaves the talking
 * head and the timeline shows the slot filling in live.
 */
@Immutable
data class ConceptCutaway(
  val id: String,
  val beatIndex: Int,
  val title: String,
  val prompt: String,
  /** ms offset from the beat's start where the camera cuts away */
  val cutInMs: Long,
  /** ms offset from the beat's start where the camera returns */
  val cutOutMs: Long,
  val inTransition: ConceptTransition,
  val outTransition: ConceptTransition,
  val progress: Float?,
)

fun sampleCutaways(): List<ConceptCutaway> = listOf(
  ConceptCutaway(
    "cw0", 1, "Depot canopy sweep", "Drone-style sweep across solar canopies at golden hour",
    1200, 6700, ConceptTransition.WHIP, ConceptTransition.CUT, null,
  ),
  ConceptCutaway(
    "cw1", 2, "Battery hall interior", "Slow dolly past rows of megapack cabinets",
    500, 6500, ConceptTransition.MATCH, ConceptTransition.RAMP, 0.62f,
  ),
)

/** Word timing helper: words of a script evenly spaced across the beat duration. */
fun beatWordTimesMs(script: String, seconds: Float): List<Pair<String, Long>> {
  val words = script.split(Regex("\\s+")).filter { it.isNotBlank() }
  if (words.isEmpty()) return emptyList()
  val total = (seconds * 1000).toLong()
  val step = total / words.size
  return words.mapIndexed { i, w -> w to i * step }
}
