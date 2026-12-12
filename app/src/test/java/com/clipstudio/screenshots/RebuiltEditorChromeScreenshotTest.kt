package com.clipstudio.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.ClipEditorTools
import com.clipstudio.feature.editor.EditorExportSheet
import com.clipstudio.feature.editor.ExportConfig
import com.clipstudio.feature.editor.ExportReturnUiState
import com.clipstudio.feature.editor.ExportSession
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the rebuilt editor chrome: the tool rows a clip opens on, and the Export
 * Video sheet the rebuilt editor owns.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class RebuiltEditorChromeScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun rebuilt_editor_tools() {
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .background(studioColors().canvas),
        ) {
          ClipEditorTools(
            onBack = {},
            onExport = {},
            onPictureSound = {},
            onVoice = {},
            onAvatar = {},
            onBroll = {},
          )
        }
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/rebuilt_editor_tools.png")
  }

  @Test
  fun rebuilt_editor_export_sheet() {
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        EditorExportSheet(
          uiState = ExportReturnUiState(
            session = ExportSession(
              projectId = "solar",
              config = ExportConfig(versionId = "version-2"),
            ),
            clipTitle = "Solar after dark",
          ),
          onIntent = {},
          onDismiss = {},
        )
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/rebuilt_editor_export_sheet.png")
  }
}
