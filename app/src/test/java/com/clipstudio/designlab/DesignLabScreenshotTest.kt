package com.clipstudio.designlab

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi captures of all sixteen concept variants into docs/design-review/designlab/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class DesignLabScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val outDir = "../docs/design-review/designlab"

  @Test fun a1_obsidian_loader() { composeRule.setContent { ConceptA1ObsidianLoaderPreview() }; composeRule.onRoot().captureRoboImage("$outDir/a1_obsidian_loader.png") }
  @Test fun a2_obsidian_idea_beats() { composeRule.setContent { ConceptA2ObsidianIdeaBeatsPreview() }; composeRule.onRoot().captureRoboImage("$outDir/a2_obsidian_idea_beats.png") }
  @Test fun a3_obsidian_editor() { composeRule.setContent { ConceptA3ObsidianEditorPreview() }; composeRule.onRoot().captureRoboImage("$outDir/a3_obsidian_editor.png") }
  @Test fun a4_obsidian_assets() { composeRule.setContent { ConceptA4ObsidianAssetsPreview() }; composeRule.onRoot().captureRoboImage("$outDir/a4_obsidian_assets.png") }

  @Test fun b1_kinetic_loader() { composeRule.setContent { ConceptB1KineticLoaderPreview() }; composeRule.onRoot().captureRoboImage("$outDir/b1_kinetic_loader.png") }
  @Test fun b2_kinetic_idea_beats() { composeRule.setContent { ConceptB2KineticIdeaBeatsPreview() }; composeRule.onRoot().captureRoboImage("$outDir/b2_kinetic_idea_beats.png") }
  @Test fun b3_kinetic_editor() { composeRule.setContent { ConceptB3KineticEditorPreview() }; composeRule.onRoot().captureRoboImage("$outDir/b3_kinetic_editor.png") }
  @Test fun b4_kinetic_assets() { composeRule.setContent { ConceptB4KineticAssetsPreview() }; composeRule.onRoot().captureRoboImage("$outDir/b4_kinetic_assets.png") }

  @Test fun c1_aurora_loader() { composeRule.setContent { ConceptC1AuroraLoaderPreview() }; composeRule.onRoot().captureRoboImage("$outDir/c1_aurora_loader.png") }
  @Test fun c2_aurora_idea_beats() { composeRule.setContent { ConceptC2AuroraIdeaBeatsPreview() }; composeRule.onRoot().captureRoboImage("$outDir/c2_aurora_idea_beats.png") }
  @Test fun c3_aurora_editor() { composeRule.setContent { ConceptC3AuroraEditorPreview() }; composeRule.onRoot().captureRoboImage("$outDir/c3_aurora_editor.png") }
  @Test fun c4_aurora_assets() { composeRule.setContent { ConceptC4AuroraAssetsPreview() }; composeRule.onRoot().captureRoboImage("$outDir/c4_aurora_assets.png") }

  @Test fun d1_atelier_loader() { composeRule.setContent { ConceptD1AtelierLoaderPreview() }; composeRule.onRoot().captureRoboImage("$outDir/d1_atelier_loader.png") }
  @Test fun d2_atelier_idea_beats() { composeRule.setContent { ConceptD2AtelierIdeaBeatsPreview() }; composeRule.onRoot().captureRoboImage("$outDir/d2_atelier_idea_beats.png") }
  @Test fun d3_atelier_editor() { composeRule.setContent { ConceptD3AtelierEditorPreview() }; composeRule.onRoot().captureRoboImage("$outDir/d3_atelier_editor.png") }
  @Test fun d4_atelier_assets() { composeRule.setContent { ConceptD4AtelierAssetsPreview() }; composeRule.onRoot().captureRoboImage("$outDir/d4_atelier_assets.png") }
  @Test fun a5_obsidian_cutaway() { composeRule.setContent { ConceptA5ObsidianCutawayPreview() }; composeRule.onRoot().captureRoboImage("$outDir/a5_obsidian_cutaway.png") }
  @Test fun b5_kinetic_cutaway() { composeRule.setContent { ConceptB5KineticCutawayPreview() }; composeRule.onRoot().captureRoboImage("$outDir/b5_kinetic_cutaway.png") }
  @Test fun c5_aurora_cutaway() { composeRule.setContent { ConceptC5AuroraCutawayPreview() }; composeRule.onRoot().captureRoboImage("$outDir/c5_aurora_cutaway.png") }
  @Test fun d5_atelier_cutaway() { composeRule.setContent { ConceptD5AtelierCutawayPreview() }; composeRule.onRoot().captureRoboImage("$outDir/d5_atelier_cutaway.png") }
}
