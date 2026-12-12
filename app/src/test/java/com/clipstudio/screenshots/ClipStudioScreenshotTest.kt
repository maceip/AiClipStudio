package com.clipstudio.screenshots

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.SupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberSupportingPaneSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.ClipEditorTools
import com.clipstudio.feature.editor.SpeechEditingScreenContent
import com.clipstudio.feature.editor.SpeechEditingSession
import com.clipstudio.feature.editor.SpeechEditingStep
import com.clipstudio.feature.editor.SpeechEditingUiState
import com.clipstudio.feature.editor.SpeechSentence
import com.clipstudio.feature.editor.SpeechTake
import com.clipstudio.feature.editor.TakeOrigin
import com.clipstudio.feature.editor.TakeStatus
import com.clipstudio.feature.library.LibraryScreenContent
import com.clipstudio.feature.library.LibraryUiState
import com.clipstudio.feature.spark.SparkLivePreviewContent
import com.clipstudio.feature.spark.SparkScreenContent
import com.clipstudio.feature.spark.SparkUiState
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
class ClipStudioScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val starterClips = StudioSeedCatalog.starterClips()
  private val readyEngineState = LlmEngineState(
    activeModelId = "gemma-3-1b-it-litertlm",
    activeModelName = "Gemma 3 1B IT (Newsroom Fast)",
    backend = LlmBackend.NPU,
    mode = LlmEngineMode.LITERT_ON_DEVICE,
    isReady = true,
    tokensPerSecond = 44.2f,
  )

  private fun sampleLibraryState(): LibraryUiState = LibraryUiState(
    clips = starterClips,
    llmEngineState = readyEngineState,
    isLoading = false,
  )

  private fun sampleSparkState(): SparkUiState {
    val first = starterClips.first()
    return SparkUiState(
      draftClipId = first.id,
      ideaInput = first.ideaPrompt,
      deskTag = first.deskTag,
      clipTitle = first.title,
      beats = first.beats,
      engineState = readyEngineState,
    )
  }

  /** The rebuilt editor: the picture and sound tools on top of the speech editing surface. */
  @Composable
  private fun RebuiltEditor(clip: ClipProject) {
    Column(modifier = Modifier.fillMaxSize()) {
      ClipEditorTools(
        onBack = {},
        onExport = {},
        onSecondRender = {},
        onPictureSound = {},
        onVoice = {},
        onAvatar = {},
        onBroll = {},
      )
      SpeechEditingScreenContent(
        uiState = SpeechEditingUiState(
          step = SpeechEditingStep.EDITOR,
          session = sampleSpeechSession(clip),
        ),
        onIntent = {},
        modifier = Modifier.weight(1f),
      )
    }
  }

  /** One speech session for the clip, with a measured take per beat. */
  private fun sampleSpeechSession(clip: ClipProject): SpeechEditingSession {
    val beats = clip.beats.sortedBy { it.orderIndex }
    val sentences = beats.mapIndexed { index, beat ->
      SpeechSentence(
        id = "sentence-${index + 1}",
        beatId = beat.id,
        orderIndex = index,
        captionText = beat.narration,
      )
    }
    val takes = beats.mapIndexed { index, beat ->
      SpeechTake(
        id = "sentence-${index + 1}-take-1",
        sentenceId = "sentence-${index + 1}",
        number = 1,
        captionText = beat.narration,
        audioDurationMs = beat.durationMs.coerceAtLeast(1L),
        origin = TakeOrigin.SYNTHESIZED,
        status = TakeStatus.READY,
        requestId = "render1-sentence-${index + 1}",
        baseRevision = 1,
      )
    }
    val active = takes.associate { it.sentenceId to it.id }
    return SpeechEditingSession(
      projectId = clip.id,
      revision = 1,
      sentences = sentences,
      takes = takes,
      activeTakeIds = active,
      firstRenderTakeIds = active,
    )
  }

  @OptIn(ExperimentalMaterial3AdaptiveApi::class)
  @Composable
  private fun AdaptiveLibraryDetailHarness(forceTwoPanes: Boolean) {
    val first = starterClips.first()
    val backStack = rememberNavBackStack(StudioNavKey.Home, StudioNavKey.Editor(first.id))
    val adaptiveInfo = currentWindowAdaptiveInfo()
    val directive = remember(adaptiveInfo, forceTwoPanes) {
      val base = calculatePaneScaffoldDirective(adaptiveInfo)
      base.copy(
        maxHorizontalPartitions = if (forceTwoPanes) maxOf(base.maxHorizontalPartitions, 2) else base.maxHorizontalPartitions,
        horizontalPartitionSpacerSize = 1.dp,
      )
    }
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(
      backNavigationBehavior = BackNavigationBehavior.PopUntilCurrentDestinationChange,
      directive = directive,
    )
    NavDisplay(
      backStack = backStack,
      onBack = {},
      sceneStrategies = listOf(listDetailStrategy),
      entryProvider = entryProvider {
        entry<StudioNavKey.Home>(metadata = ListDetailSceneStrategy.listPane()) {
          LibraryScreenContent(
            uiState = sampleLibraryState(),
            onOpenClip = {},
            onNewSpark = {},
            onOpenModelManager = {},
            onSearchChange = {},
            onStatusFilterSelect = {},
            onDeleteClip = {},
          )
        }
        entry<StudioNavKey.Editor>(metadata = ListDetailSceneStrategy.detailPane()) {
          RebuiltEditor(first)
        }
      },
      modifier = Modifier.fillMaxSize(),
    )
  }

  @OptIn(ExperimentalMaterial3AdaptiveApi::class)
  @Composable
  private fun AdaptiveSparkSupportingHarness(forceTwoPanes: Boolean) {
    val sparkState = sampleSparkState()
    val backStack = rememberNavBackStack(StudioNavKey.Spark, StudioNavKey.SparkPreview)
    val adaptiveInfo = currentWindowAdaptiveInfo()
    val directive = remember(adaptiveInfo, forceTwoPanes) {
      val base = calculatePaneScaffoldDirective(adaptiveInfo)
      base.copy(
        maxHorizontalPartitions = if (forceTwoPanes) maxOf(base.maxHorizontalPartitions, 2) else base.maxHorizontalPartitions,
        horizontalPartitionSpacerSize = 1.dp,
      )
    }
    val supportingStrategy = rememberSupportingPaneSceneStrategy<NavKey>(
      backNavigationBehavior = BackNavigationBehavior.PopUntilCurrentDestinationChange,
      directive = directive,
    )
    NavDisplay(
      backStack = backStack,
      onBack = {},
      sceneStrategies = listOf(supportingStrategy),
      entryProvider = entryProvider {
        entry<StudioNavKey.Spark>(metadata = SupportingPaneSceneStrategy.mainPane()) {
          SparkScreenContent(
            uiState = sparkState,
            onIntent = {},
            onOpenModelManager = {},
            onOpenPreview = null,
          )
        }
        entry<StudioNavKey.SparkPreview>(metadata = SupportingPaneSceneStrategy.supportingPane()) {
          SparkLivePreviewContent(
            uiState = sparkState,
            onBack = null,
            onContinueToVoice = {},
          )
        }
      },
      modifier = Modifier.fillMaxSize(),
    )
  }

  // ---- PHONE (412 x 915 dp) ----

  @Test
  @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun library_phone() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        LibraryScreenContent(
          uiState = sampleLibraryState(),
          onOpenClip = {},
          onNewSpark = {},
          onOpenModelManager = {},
          onSearchChange = {},
          onStatusFilterSelect = {},
          onDeleteClip = {},
        )
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/library_phone.png")
  }

  @Test
  @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun spark_phone() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        SparkScreenContent(
          uiState = sampleSparkState(),
          onIntent = {},
          onOpenModelManager = {},
          onOpenPreview = {},
        )
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/spark_phone.png")
  }

  @Test
  @Config(qualifiers = "w412dp-h915dp-420dpi")
  fun editor_phone() {
    val first = starterClips.first()
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RebuiltEditor(first)
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/editor_phone.png")
  }

  // ---- FOLDABLE UNFOLDED (673 x 841 dp) ----

  @Test
  @Config(qualifiers = "w673dp-h841dp-420dpi")
  fun library_foldable_unfolded() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        LibraryScreenContent(
          uiState = sampleLibraryState(),
          onOpenClip = {},
          onNewSpark = {},
          onOpenModelManager = {},
          onSearchChange = {},
          onStatusFilterSelect = {},
          onDeleteClip = {},
        )
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/library_foldable_unfolded.png")
  }

  @Test
  @Config(qualifiers = "w673dp-h841dp-420dpi")
  fun spark_foldable_unfolded() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        SparkScreenContent(
          uiState = sampleSparkState(),
          onIntent = {},
          onOpenModelManager = {},
          onOpenPreview = {},
        )
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/spark_foldable_unfolded.png")
  }

  // ---- TABLET / EXPANDED (>=840dp: 960 x 1200 dp) WITH NAV3 MULTI-PANE SCENES ----

  @Test
  @Config(qualifiers = "w960dp-h1200dp-320dpi")
  fun library_editor_list_detail_tablet() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        AdaptiveLibraryDetailHarness(forceTwoPanes = true)
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/library_editor_list_detail_tablet.png")
  }

  @Test
  @Config(qualifiers = "w960dp-h1200dp-320dpi")
  fun spark_supporting_pane_tablet() {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        AdaptiveSparkSupportingHarness(forceTwoPanes = true)
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/spark_supporting_pane_tablet.png")
  }

  @Test
  @Config(qualifiers = "w960dp-h1200dp-320dpi")
  fun editor_tablet() {
    val first = starterClips.first()
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RebuiltEditor(first)
      }
    }
    composeRule.onRoot().captureRoboImage("src/test/screenshots/editor_tablet.png")
  }
}
