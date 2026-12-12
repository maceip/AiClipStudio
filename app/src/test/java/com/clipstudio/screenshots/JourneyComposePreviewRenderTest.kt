package com.clipstudio.screenshots

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.clipstudio.previews.Journey01FirstLoadHomePreview
import com.clipstudio.previews.Journey02SparkFourBeatsPreview
import com.clipstudio.previews.Journey03CloneVoicePreview
import com.clipstudio.previews.Journey04CreateAvatarPreview
import com.clipstudio.previews.Journey05VoiceBoothSpokenPreview
import com.clipstudio.previews.Journey06AvatarTalkingPreview
import com.clipstudio.previews.Journey07TimelineEditorPreview
import com.clipstudio.previews.Journey08BrollLibraryPreview
import com.clipstudio.previews.Journey09ExportSheetPreview
import com.clipstudio.previews.Journey10RenderQueuePreview
import com.clipstudio.previews.Journey11SettingsPreview
import com.clipstudio.previews.Journey12ModelManagerPreview
import com.clipstudio.previews.Proposed01FirstLoadHomePreview
import com.clipstudio.previews.Proposed02SparkUnifiedContinuePreview
import com.clipstudio.previews.Proposed03CloneVoiceNextStepPreview
import com.clipstudio.previews.Proposed04CloneAvatarSingleCtaPreview
import com.clipstudio.previews.Proposed05VoiceBoothAvatarStepPreview
import com.clipstudio.previews.Proposed06AvatarBeatTabsEditorCtaPreview
import com.clipstudio.previews.Proposed07EditorSingleExportHeaderPreview
import com.clipstudio.previews.Proposed08BrollLibraryPreview
import com.clipstudio.previews.Proposed09ExportSheetPreview
import com.clipstudio.previews.Proposed10RenderQueuePreview
import com.clipstudio.previews.Proposed11SettingsPreview
import com.clipstudio.previews.Proposed12ModelManagerPreview
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class JourneyComposePreviewRenderTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val outDir = "../docs/design-review/roborazzi"

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_01_current() {
    composeRule.setContent { Journey01FirstLoadHomePreview() }
    composeRule.onRoot().captureRoboImage("$outDir/01_first_load_home.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_01_proposed() {
    composeRule.setContent { Proposed01FirstLoadHomePreview() }
    composeRule.onRoot().captureRoboImage("$outDir/01_first_load_home_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h1380dp-420dpi")
  fun journey_02_current() {
    composeRule.setContent { Journey02SparkFourBeatsPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/02_spark_four_beats.png")
  }

  @Test @Config(qualifiers = "w412dp-h1380dp-420dpi")
  fun journey_02_proposed() {
    composeRule.setContent { Proposed02SparkUnifiedContinuePreview() }
    composeRule.onRoot().captureRoboImage("$outDir/02_spark_four_beats_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_03_current() {
    composeRule.setContent { Journey03CloneVoicePreview() }
    composeRule.onRoot().captureRoboImage("$outDir/03_clone_voice.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_03_proposed() {
    composeRule.setContent { Proposed03CloneVoiceNextStepPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/03_clone_voice_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_04_current() {
    composeRule.setContent { Journey04CreateAvatarPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/04_create_avatar.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_04_proposed() {
    composeRule.setContent { Proposed04CloneAvatarSingleCtaPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/04_create_avatar_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h1020dp-420dpi")
  fun journey_05_current() {
    composeRule.setContent { Journey05VoiceBoothSpokenPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/05_voice_booth_spoken.png")
  }

  @Test @Config(qualifiers = "w412dp-h1020dp-420dpi")
  fun journey_05_proposed() {
    composeRule.setContent { Proposed05VoiceBoothAvatarStepPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/05_voice_booth_spoken_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_06_current() {
    composeRule.setContent { Journey06AvatarTalkingPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/06_avatar_talking.png")
  }

  @Test @Config(qualifiers = "w412dp-h1040dp-420dpi")
  fun journey_06_proposed() {
    composeRule.setContent { Proposed06AvatarBeatTabsEditorCtaPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/06_avatar_talking_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_07_current() {
    composeRule.setContent { Journey07TimelineEditorPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/07_timeline_editor.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_07_proposed() {
    composeRule.setContent { Proposed07EditorSingleExportHeaderPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/07_timeline_editor_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun journey_08_current() {
    composeRule.setContent { Journey08BrollLibraryPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/08_broll_library.png")
  }

  @Test @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun journey_08_proposed() {
    composeRule.setContent { Proposed08BrollLibraryPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/08_broll_library_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_09_current() {
    composeRule.setContent { Journey09ExportSheetPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/09_export_sheet.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_09_proposed() {
    composeRule.setContent { Proposed09ExportSheetPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/09_export_sheet_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h980dp-420dpi")
  fun journey_10_current() {
    composeRule.setContent { Journey10RenderQueuePreview() }
    composeRule.onRoot().captureRoboImage("$outDir/10_render_queue.png")
  }

  @Test @Config(qualifiers = "w412dp-h980dp-420dpi")
  fun journey_10_proposed() {
    composeRule.setContent { Proposed10RenderQueuePreview() }
    composeRule.onRoot().captureRoboImage("$outDir/10_render_queue_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun journey_11_current() {
    composeRule.setContent { Journey11SettingsPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/11_settings.png")
  }

  @Test @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun journey_11_proposed() {
    composeRule.setContent { Proposed11SettingsPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/11_settings_proposed.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_12_current() {
    composeRule.setContent { Journey12ModelManagerPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/12_model_manager.png")
  }

  @Test @Config(qualifiers = "w412dp-h960dp-420dpi")
  fun journey_12_proposed() {
    composeRule.setContent { Proposed12ModelManagerPreview() }
    composeRule.onRoot().captureRoboImage("$outDir/12_model_manager_proposed.png")
  }
}
