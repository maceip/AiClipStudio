package com.clipstudio.screenshots

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.clipstudio.feature.editor.EditorScreenExportSheetPreview
import com.clipstudio.feature.editor.EditorScreenFullLayoutPreview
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
class EditorComposePreviewRenderTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  @Config(qualifiers = "w412dp-h1520dp-420dpi")
  fun editor_compose_preview_full_layout() {
    composeRule.setContent {
      EditorScreenFullLayoutPreview()
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/preview_editor_full_layout.png")
  }

  @Test
  @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun editor_compose_preview_export_sheet() {
    composeRule.setContent {
      EditorScreenExportSheetPreview()
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/preview_editor_export_sheet.png")
  }
}
