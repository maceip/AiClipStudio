package com.clipstudio.designlab

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.clipstudio.designlab.assets.AtelierAssetGenDemo
import com.clipstudio.designlab.assets.AuroraAssetGenDemo
import com.clipstudio.designlab.assets.KineticAssetGenDemo
import com.clipstudio.designlab.assets.ObsidianAssetGenDemo
import com.clipstudio.designlab.editor.AtelierEditorDemo
import com.clipstudio.designlab.editor.AuroraEditorDemo
import com.clipstudio.designlab.editor.KineticEditorDemo
import com.clipstudio.designlab.editor.ObsidianEditorDemo
import com.clipstudio.designlab.cutaway.AtelierCutawayDemo
import com.clipstudio.designlab.cutaway.AuroraCutawayDemo
import com.clipstudio.designlab.cutaway.KineticCutawayDemo
import com.clipstudio.designlab.cutaway.ObsidianCutawayDemo
import com.clipstudio.designlab.loader.AtelierLoaderDemo
import com.clipstudio.designlab.loader.AuroraLoaderDemo
import com.clipstudio.designlab.loader.KineticLoaderDemo
import com.clipstudio.designlab.loader.ObsidianLoaderDemo
import com.clipstudio.designlab.spark.AtelierIdeaBeatsDemo
import com.clipstudio.designlab.spark.AuroraIdeaBeatsDemo
import com.clipstudio.designlab.spark.KineticIdeaBeatsDemo
import com.clipstudio.designlab.spark.ObsidianIdeaBeatsDemo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private data class DirectionExpectations(
  val replacedTakeTitle: String,
  val splitPartA: String,
  val splitPartB: String,
  val snapMarker: String,
  val pinnedBeatLabel: String,
)

/**
 * End-to-end interaction coverage for every interactive control in all sixteen
 * concept variants: typing, generation streaming, inline rewrites, step tabs,
 * clip select/snap/replace/split, playback, asset tabs, generate + pin.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class DesignLabInteractionTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val expectations = mapOf(
    "obsidian" to DirectionExpectations("Battery hall dolly", "3 · Proof · A", "3 · Proof · B", "4.5s ⌁", "beat 2"),
    "kinetic" to DirectionExpectations("BATTERY HALL DOLLY", "3 · PROOF · A", "3 · PROOF · B", "4.5⌁", "BEAT 2"),
    "aurora" to DirectionExpectations("Battery hall dolly", "3 · Proof · A", "3 · Proof · B", "4.5s · snapped", "beat 2"),
    "atelier" to DirectionExpectations("Battery hall dolly", "3 · Proof · A", "3 · Proof · B", "4.5 s ✓", "PLATE 2"),
  )

  private fun waitForTag(tag: String) {
    composeRule.waitUntil(timeoutMillis = 12_000) {
      composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
  }

  // ---------- Idea → Beats ----------

  private fun ideaBeatsFlow(prefix: String, content: @Composable () -> Unit) {
    composeRule.setContent { content() }
    composeRule.onNodeWithTag("${prefix}_idea_input").performTextInput(" Solar rail story.")
    composeRule.onNodeWithTag("${prefix}_generate").performClick()
    waitForTag("${prefix}_continue")
    composeRule.onNodeWithTag("${prefix}_rewrite_0_Shorter").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Evening trains now run on banked midday solar.").assertExists()
  }

  @Test fun obsidianIdeaBeats_fullFlow() = ideaBeatsFlow("obsidian") { ObsidianIdeaBeatsDemo() }
  @Test fun kineticIdeaBeats_fullFlow() = ideaBeatsFlow("kinetic") { KineticIdeaBeatsDemo() }
  @Test fun auroraIdeaBeats_fullFlow() = ideaBeatsFlow("aurora") { AuroraIdeaBeatsDemo() }
  @Test fun atelierIdeaBeats_fullFlow() = ideaBeatsFlow("atelier") { AtelierIdeaBeatsDemo() }

  // ---------- Multi-step editor ----------

  private fun editorFlow(prefix: String, content: @Composable () -> Unit) {
    val expect = expectations.getValue(prefix)
    composeRule.setContent { content() }
    composeRule.waitForIdle()
    val zeroNodes = composeRule.onAllNodesWithText("00:00.0", substring = true).fetchSemanticsNodes()
    assert(zeroNodes.isNotEmpty()) { "expected a zeroed playhead at start" }

    // Step tabs.
    composeRule.onNodeWithTag("${prefix}_step_2").performClick()
    composeRule.onNodeWithTag("${prefix}_step_0").performClick()
    composeRule.waitForIdle()

    // Select the B-roll clip; quick actions appear.
    composeRule.onNodeWithTag("${prefix}_clip_br0").performClick()
    waitForTag("${prefix}_action_replace")
    composeRule.onNodeWithTag("${prefix}_action_snap").assertExists()
    composeRule.onNodeWithTag("${prefix}_action_split").assertExists()

    // Replace cycles to the next take (selection stays on br0).
    composeRule.onNodeWithTag("${prefix}_action_replace").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText(expect.replacedTakeTitle, substring = true, useUnmergedTree = true).assertExists()

    // Snap conforms duration to the beat grid and marks the clip.
    composeRule.onNodeWithTag("${prefix}_action_snap").performClick()
    composeRule.waitForIdle()
    val snappedNodes = composeRule.onAllNodesWithText(expect.snapMarker, substring = true, useUnmergedTree = true).fetchSemanticsNodes()
    assert(snappedNodes.isNotEmpty()) { "expected snapped clip text '${expect.snapMarker}'" }

    // Split cuts a beat clip in two.
    composeRule.onNodeWithTag("${prefix}_clip_b2").performClick()
    waitForTag("${prefix}_action_split")
    composeRule.onNodeWithTag("${prefix}_action_split").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText(expect.splitPartA, substring = true, useUnmergedTree = true).assertExists()
    composeRule.onNodeWithText(expect.splitPartB, substring = true, useUnmergedTree = true).assertExists()

    // Playback runs to the end of the trim and stops (bounded demo loop).
    composeRule.onNodeWithTag("${prefix}_playpause").performClick()
    composeRule.waitUntil(timeoutMillis = 12_000) {
      composeRule.onAllNodesWithText("00:00.0", substring = true).fetchSemanticsNodes().isEmpty()
    }
  }

  @Test fun obsidianEditor_fullFlow() = editorFlow("obsidian") { ObsidianEditorDemo() }
  @Test fun kineticEditor_fullFlow() = editorFlow("kinetic") { KineticEditorDemo() }
  @Test fun auroraEditor_fullFlow() = editorFlow("aurora") { AuroraEditorDemo() }
  @Test fun atelierEditor_fullFlow() = editorFlow("atelier") { AtelierEditorDemo() }

  // ---------- B-roll / overlays / outfits generation ----------

  private fun assetGenFlow(prefix: String, content: @Composable () -> Unit) {
    val expect = expectations.getValue(prefix)
    composeRule.setContent { content() }

    // Tab switch to outfits shows the wardrobe list.
    composeRule.onNodeWithTag("${prefix}_asset_tab_2").performClick()
    composeRule.waitForIdle()
    val wardrobeNodes = composeRule.onAllNodesWithText("Field jacket", substring = true, ignoreCase = true).fetchSemanticsNodes()
    assert(wardrobeNodes.isNotEmpty()) { "expected wardrobe list after switching to outfits tab" }

    // Back to B-roll and generate a fresh asset.
    composeRule.onNodeWithTag("${prefix}_asset_tab_0").performClick()
    composeRule.onNodeWithTag("${prefix}_asset_prompt").performTextInput(" Low angle.")
    composeRule.onNodeWithTag("${prefix}_asset_generate").performClick()
    // Tile exists immediately; pin action appears once rendering completes.
    composeRule.onNodeWithTag("${prefix}_asset_gen100").assertExists()
    waitForTag("${prefix}_attach_gen100")

    // Pin an existing finished asset to a beat (a2 already pinned → this lands on beat 2).
    composeRule.onNodeWithTag("${prefix}_attach_a0").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText(expect.pinnedBeatLabel, substring = true, useUnmergedTree = true).assertExists()
  }

  @Test fun obsidianAssetGen_fullFlow() = assetGenFlow("obsidian") { ObsidianAssetGenDemo() }
  @Test fun kineticAssetGen_fullFlow() = assetGenFlow("kinetic") { KineticAssetGenDemo() }
  @Test fun auroraAssetGen_fullFlow() = assetGenFlow("aurora") { AuroraAssetGenDemo() }
  @Test fun atelierAssetGen_fullFlow() = assetGenFlow("atelier") { AtelierAssetGenDemo() }


  // ---------- Cutaway studio (detailed b-roll insert editing) ----------

  private val renderingMarker = mapOf(
    "obsidian" to "rendering", "kinetic" to "RENDERING",
    "aurora" to "rendering", "atelier" to "in preparation",
  )

  private fun cutawayFlow(prefix: String, content: @Composable () -> Unit) {
    composeRule.setContent { content() }
    composeRule.waitForIdle()

    // Select the rendered cutaway cw0: inspector opens, preview scrubs to the
    // seam, and the talking head minimizes to the bottom-corner PiP.
    composeRule.onNodeWithTag("${prefix}_cutaway_block_cw0").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("${prefix}_cutaway_pip").assertExists()
    composeRule.onNodeWithTag("${prefix}_cutaway_nudge_in_plus_cw0").assertExists()

    // The seam lands on a spoken word — nudging +250ms moves it one word right.
    composeRule.onNodeWithText("“battery”", substring = true, ignoreCase = true).assertExists()
    composeRule.onNodeWithTag("${prefix}_cutaway_nudge_in_plus_cw0").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("“depots”", substring = true, ignoreCase = true).assertExists()

    // Seam transition cycles WHIP -> RAMP with its real blend duration.
    composeRule.onNodeWithTag("${prefix}_cutaway_transrow_in_cw0").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Speed ramp", substring = true, ignoreCase = true).assertExists()

    // Regenerate turns the finished insertion back into a live reservation.
    composeRule.onNodeWithTag("${prefix}_cutaway_regen_cw0").performClick()
    composeRule.waitUntil(timeoutMillis = 12_000) {
      composeRule.onAllNodesWithText(renderingMarker.getValue(prefix), substring = true, ignoreCase = true)
        .fetchSemanticsNodes().isNotEmpty()
    }

    // Beat editing: split halves the beat; adding a cutaway queues a live render.
    composeRule.onNodeWithTag("${prefix}_cutaway_beat_3").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("${prefix}_cutaway_beat_script").assertExists()
    composeRule.onNodeWithTag("${prefix}_cutaway_beat_script").performTextInput(" Revised.")
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Revised.", substring = true).assertExists()
    composeRule.onNodeWithTag("${prefix}_cutaway_beat_split").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Takeaway · A", substring = true, ignoreCase = true).assertExists()

    composeRule.onNodeWithTag("${prefix}_cutaway_beat_3").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("${prefix}_cutaway_add").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("${prefix}_cutaway_block_cwn2").assertExists()

    // Detach removes the insertion; camera stays on the talking head.
    composeRule.onNodeWithTag("${prefix}_cutaway_block_cw0").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("${prefix}_cutaway_detach_cw0").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("${prefix}_cutaway_block_cw0").assertDoesNotExist()
  }

  @Test fun obsidianCutaway_fullFlow() = cutawayFlow("obsidian") { ObsidianCutawayDemo() }
  @Test fun kineticCutaway_fullFlow() = cutawayFlow("kinetic") { KineticCutawayDemo() }
  @Test fun auroraCutaway_fullFlow() = cutawayFlow("aurora") { AuroraCutawayDemo() }
  @Test fun atelierCutaway_fullFlow() = cutawayFlow("atelier") { AtelierCutawayDemo() }

  // ---------- Transparent loaders ----------

  @Test fun obsidianLoader_rendersStage() {
    composeRule.setContent { ObsidianLoaderDemo() }
    composeRule.onNodeWithText("READING THE IDEA").assertIsDisplayed()
  }

  @Test fun kineticLoader_rendersNumeral() {
    composeRule.setContent { KineticLoaderDemo() }
    composeRule.onNodeWithText("00").assertIsDisplayed()
  }

  @Test fun auroraLoader_rendersStage() {
    composeRule.setContent { AuroraLoaderDemo() }
    composeRule.onNodeWithText("Reading the idea").assertIsDisplayed()
  }

  @Test fun atelierLoader_rendersMeasure() {
    composeRule.setContent { AtelierLoaderDemo() }
    composeRule.onNodeWithText("COMPOSING").assertIsDisplayed()
  }
}
