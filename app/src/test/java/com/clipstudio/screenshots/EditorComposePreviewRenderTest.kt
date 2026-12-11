package com.clipstudio.screenshots

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.SupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberSupportingPaneSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.media.player.ClipPlayerState
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.AvatarPreviewScreenDittoPreview
import com.clipstudio.feature.editor.CloneStudioVideoPreview
import com.clipstudio.feature.editor.CloneStudioVoicePreview
import com.clipstudio.feature.editor.EditorScreenContent
import com.clipstudio.feature.editor.EditorScreenExportSheetPreview
import com.clipstudio.feature.editor.EditorScreenFullLayoutPreview
import com.clipstudio.feature.editor.EditorUiState
import com.clipstudio.feature.editor.VoiceRecordScreenCleanPreview
import com.clipstudio.feature.spark.SparkScreenContent
import com.clipstudio.feature.spark.SparkUiState
import com.clipstudio.navigation.computeStudioPaneDirective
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

  @Test
  @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun clone_studio_voice_preview() {
    composeRule.setContent {
      CloneStudioVoicePreview()
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/preview_clone_studio_voice.png")
  }

  @Test
  @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun clone_studio_video_preview() {
    composeRule.setContent {
      CloneStudioVideoPreview()
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/preview_clone_studio_video.png")
  }

  @Test
  @Config(qualifiers = "w412dp-h1040dp-420dpi")
  fun avatar_preview_ditto_screen() {
    composeRule.setContent {
      AvatarPreviewScreenDittoPreview()
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/preview_avatar_ditto.png")
  }

  @Test
  @Config(qualifiers = "w412dp-h980dp-420dpi")
  fun voice_booth_screen() {
    composeRule.setContent {
      VoiceRecordScreenCleanPreview()
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/preview_voice_booth.png")
  }

  @OptIn(ExperimentalMaterial3AdaptiveApi::class)
  @Test
  @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun tall_phone_editor_and_supporting_screen_never_split_50_50() {
    val first = StudioSeedCatalog.starterClips().first()
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        TallPhoneSinglePaneHarness(clipTitle = first.title)
      }
    }
    // Top-of-stack VoiceRecordScreenCleanPreview must occupy full screen; Spark must NOT appear in a top 50% pane
    composeRule.onNodeWithText("Clone your voice first").assertIsDisplayed()
    composeRule.onNodeWithText("Spark a 4-Beat Clip").assertDoesNotExist()
  }

  @OptIn(ExperimentalMaterial3AdaptiveApi::class)
  @Composable
  private fun TallPhoneSinglePaneHarness(clipTitle: String) {
    val first = StudioSeedCatalog.starterClips().first()
    val backStack = rememberNavBackStack(
      StudioNavKey.Spark(first.ideaPrompt),
      StudioNavKey.VoiceRecord(first.id),
    )
    val adaptiveInfo = currentWindowAdaptiveInfo()
    val directive = remember(adaptiveInfo) {
      computeStudioPaneDirective(
        base = calculatePaneScaffoldDirective(adaptiveInfo),
        isExpandedDesktopOrTablet = false,
        isMediumOrWider = false,
      )
    }
    val strategy = rememberSupportingPaneSceneStrategy<NavKey>(
      backNavigationBehavior = BackNavigationBehavior.PopUntilCurrentDestinationChange,
      directive = directive,
    )
    NavDisplay(
      backStack = backStack,
      onBack = {},
      sceneStrategies = listOf(strategy),
      entryProvider = entryProvider {
        entry<StudioNavKey.Spark>(metadata = SupportingPaneSceneStrategy.mainPane()) {
          SparkScreenContent(
            uiState = SparkUiState(
              draftClipId = first.id,
              ideaInput = first.ideaPrompt,
              deskTag = first.deskTag,
              clipTitle = clipTitle,
              beats = first.beats,
              engineState = LlmEngineState(
                activeModelName = "Qwen3 0.6B",
                backend = LlmBackend.GPU,
                mode = LlmEngineMode.LITERT_ON_DEVICE,
                isReady = true,
              ),
            ),
            onIntent = {},
            onOpenModelManager = {},
            onOpenPreview = {},
          )
        }
        entry<StudioNavKey.VoiceRecord> {
          VoiceRecordScreenCleanPreview()
        }
      },
      modifier = Modifier.fillMaxSize(),
    )
  }
}
