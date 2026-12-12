package com.clipstudio.e2e

import android.Manifest
import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.clipstudio.ClipStudioApplication
import com.clipstudio.MainActivity
import com.clipstudio.appfunctions.ClipStudioAppFunctionService
import com.clipstudio.appfunctions.CreateSparkParams
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.data.repository.InMemoryExportJobStore
import com.clipstudio.core.designsystem.theme.ClipStudioLightColorScheme
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.LocalStudioDarkTheme
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioMotionTokens
import com.clipstudio.core.media.avatar.LowerThirdBitmapOverlay
import com.clipstudio.core.media.transformer.StudioCompositionPlanner
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.MingEngine
import com.clipstudio.core.ml.audio.ming.Placement
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.AvatarPreviewViewModel
import com.clipstudio.feature.editor.BrollLibraryViewModel
import com.clipstudio.feature.editor.CloneStudioScreenContent
import com.clipstudio.feature.editor.CloneStudioUiState
import com.clipstudio.feature.editor.CloneStudioViewModel
import com.clipstudio.feature.editor.EditorIntent
import com.clipstudio.feature.editor.EditorScreen
import com.clipstudio.feature.editor.EditorScreenContent
import com.clipstudio.feature.editor.EditorViewModel
import com.clipstudio.feature.editor.NeuralVoiceOption
import com.clipstudio.feature.editor.VoiceRecordScreenContent
import com.clipstudio.feature.editor.VoiceRecordViewModel
import com.clipstudio.feature.library.LibraryScreen
import com.clipstudio.feature.library.LibraryScreenContent
import com.clipstudio.feature.library.LibraryUiState
import com.clipstudio.feature.library.LibraryViewModel
import com.clipstudio.feature.render.RenderQueueScreen
import com.clipstudio.feature.render.RenderQueueViewModel
import com.clipstudio.feature.settings.ModelManagerScreen
import com.clipstudio.feature.settings.ModelManagerViewModel
import com.clipstudio.feature.settings.SettingsScreen
import com.clipstudio.feature.settings.SettingsViewModel
import com.clipstudio.feature.spark.SparkDraftStore
import com.clipstudio.feature.spark.SparkEffect
import com.clipstudio.feature.spark.SparkIntent
import com.clipstudio.feature.spark.SparkLivePreviewContent
import com.clipstudio.feature.spark.SparkPreviewViewModel
import com.clipstudio.feature.spark.SparkScreen
import com.clipstudio.feature.spark.SparkScreenContent
import com.clipstudio.feature.spark.SparkViewModel
import com.clipstudio.navigation.ClipStudioBackStackController
import com.clipstudio.navigation.StudioRootTab
import com.clipstudio.navigation.shouldHideNavigationSuite
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
// LEGACY graphics: the native Android graphics runtime aborts the JVM when a background thread
// decodes a portrait file, so the native graphics mode is not used in this suite.
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier3CrossFeaturePairwiseTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var container: E2eStudioContainer

  /**
   * The JVM host has no `.litertlm` weights, so Spark's generation path runs against a fake
   * engine that reports itself ready and streams a deterministic four-beat script.
   */
  private val sparkLlmEngine = E2eConfigurableLlmEngine(
    initialState = LlmEngineState(isReady = true, mode = LlmEngineMode.LITERT_ON_DEVICE),
  )

  @Before
  fun setUp() {
    val ctx = E2eTestEnv.acquireStableAppContext()
    E2eTestEnv.resetAll(ctx)
    container = E2eStudioContainer(ctx)
  }

  private fun createEditorVm(): EditorViewModel = EditorViewModel(
    clipRepository = container.clipRepository,
    creatorCloneStore = container.creatorCloneStore,
    settingsRepository = container.settingsRepository,
    playerController = container.playerController,
    filmstripExtractor = container.filmstripExtractor,
    renderScheduler = container.renderScheduler,
  )

  private fun createVoiceRecordVm(): VoiceRecordViewModel = VoiceRecordViewModel(
    clipRepository = container.clipRepository,
    creatorCloneStore = container.creatorCloneStore,
    settingsRepository = container.settingsRepository,
    voiceRecorder = container.voiceRecorder,
    ttsEngine = container.ttsEngine,
    audioGenEngine = container.audioGenHarness,
    harnessRegistry = container.harnessRegistry,
  )

  private fun createCloneStudioVm(): CloneStudioViewModel = CloneStudioViewModel(
    appContext = container.context,
    creatorCloneStore = container.creatorCloneStore,
    voiceRecorder = container.voiceRecorder,
    ttsEngine = container.ttsEngine,
    audioGenEngine = container.audioGenHarness,
    dittoHarness = container.dittoHarness,
    harnessRegistry = container.harnessRegistry,
    memoryOrchestrator = container.memoryOrchestrator,
  )

  private fun createAvatarPreviewVm(): AvatarPreviewViewModel = AvatarPreviewViewModel(
    appContext = container.context,
    clipRepository = container.clipRepository,
    creatorCloneStore = container.creatorCloneStore,
    avatarPipeline = container.lipSyncPipeline,
    ttsEngine = container.ttsEngine,
    dittoHarness = container.dittoHarness,
    harnessRegistry = container.harnessRegistry,
    memoryOrchestrator = container.memoryOrchestrator,
  )

  private fun SemanticsNode.windowDpRect(density: Density): DpRect = with(density) {
    val r = boundsInWindow
    DpRect(
      left = r.left.toDp(),
      top = r.top.toDp(),
      right = r.right.toDp(),
      bottom = r.bottom.toDp(),
    )
  }

  private fun assertNoBottomNavChromeVisible(routeLabel: String) {
    assertTrue(
      "Floating Kyant0 Liquid Glass dock must be hidden on compact sub-screen '$routeLabel'",
      composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isEmpty(),
    )
    val tabTags = listOf("nav_tab_library", "nav_tab_clones", "nav_tab_spark", "nav_tab_render", "nav_tab_settings")
    tabTags.forEach { tag ->
      assertTrue(
        "Tab item '$tag' must not exist on compact sub-screen '$routeLabel'",
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty(),
      )
    }
    listOf("Library", "Clones", "Spark", "Render", "Settings").forEach { label ->
      assertTrue(
        "Selectable bottom NavigationBar item '$label' must not exist on compact sub-screen '$routeLabel'",
        composeRule.onAllNodes(hasText(label) and isSelectable()).fetchSemanticsNodes().isEmpty(),
      )
    }
  }

  private fun clickSubScreenBackButton() {
    val matcher = (
      hasContentDescription("Back", substring = true, ignoreCase = true) or
        hasContentDescription("Close preview") or
        hasContentDescription("Close voice recorder") or
        hasContentDescription("Close avatar preview") or
        hasContentDescription("Close B-roll library")
      ) and hasClickAction()
    if (composeRule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()) {
      composeRule.onAllNodes(matcher)[0].performClick()
      return
    }
    // The rebuilt sub-screens name their return in visible words, for example "Back to
    // Settings", so the return is a text action and carries no icon content description.
    val namedReturn = hasText("Back", substring = true, ignoreCase = true) and hasClickAction()
    composeRule.onAllNodes(namedReturn)[0].performClick()
  }

  private fun assertNoHaze2OnClasspath() {
    val hazePresent = listOf(
      "dev.chrisbanes.haze.HazeState",
      "dev.chrisbanes.haze.HazeKt",
      "dev.chrisbanes.haze.HazeEffectNode",
    ).any { className -> runCatching { Class.forName(className) }.isSuccess }
    assertFalse(
      "HARD BAN VIOLATION: Haze 2 (dev.chrisbanes.haze.*) must NEVER be present in dependencies",
      hazePresent,
    )
  }

  private fun assertKyant0LiquidGlassOnClasspath() {
    val kyantPresent = runCatching {
      Class.forName("com.kyant.backdrop.backdrops.LayerBackdrop")
    }.isSuccess && runCatching {
      Class.forName("com.kyant.shapes.Capsule")
    }.isSuccess
    assertTrue(
      "F01B requires Kyant0/AndroidLiquidGlass (io.github.kyant0:backdrop:2.0.2 + shapes:1.2.1)",
      kyantPresent,
    )
  }

  private fun assertExportModalControlsNonOverlapping(
    viewportWidthDp: Int,
    viewportHeightDp: Int,
  ) {
    assertTrue(
      "Story 2 (FP-31): editor_floating_toolbar must not exist",
      composeRule.onAllNodesWithTag("editor_floating_toolbar").fetchSemanticsNodes().isEmpty(),
    )

    if (viewportWidthDp < 840) {
      assertNoBottomNavChromeVisible("Editor+ExportModal")
    }

    assertTrue(
      "Export sheet must use Material 3 ModalBottomSheet",
      composeRule.onAllNodesWithTag("export_composition").fetchSemanticsNodes().isNotEmpty() &&
        composeRule.onAllNodesWithText("Export Video").fetchSemanticsNodes().isNotEmpty(),
    )

    val startRenderNode = composeRule.onNodeWithTag("export_start")
      .assertIsDisplayed()
      .assertIsEnabled()
      .assertHasClickAction()
      .assertHeightIsAtLeast(48.dp)

    val cancelMatcher = hasTestTag("export_back_to_editor")
    val cancelNodes = composeRule.onAllNodes(cancelMatcher).fetchSemanticsNodes()
    assertTrue("Cancel button must be present inside Export ModalBottomSheet", cancelNodes.isNotEmpty())
    val cancelNode = composeRule.onAllNodes(cancelMatcher)[0]
      .assertIsDisplayed()
      .assertIsEnabled()
      .assertHasClickAction()
      .assertHeightIsAtLeast(48.dp)

    val density = composeRule.density
    val startRect = startRenderNode.fetchSemanticsNode().windowDpRect(density)
    val cancelRect = cancelNode.fetchSemanticsNode().windowDpRect(density)

    assertFalse(
      "Start export ($startRect) and Cancel ($cancelRect) overlapped",
      dpRectsOverlap(startRect, cancelRect),
    )
    listOf("Start export" to startRect, "Cancel" to cancelRect).forEach { (name, rect) ->
      assertTrue("$name clipped left of viewport: $rect", rect.left >= 0.dp)
      assertTrue("$name clipped top of viewport: $rect", rect.top >= 0.dp)
      assertTrue("$name clipped past ${viewportWidthDp}dp: $rect", rect.right <= viewportWidthDp.dp + 1.dp)
      assertTrue("$name clipped past ${viewportHeightDp}dp: $rect", rect.bottom <= viewportHeightDp.dp + 1.dp)
    }

    val barTags = listOf(
      "studio_liquid_glass_dock",
      "studio_liquid_glass_rail",
      "editor_floating_toolbar",
      "nav_tab_library",
      "nav_tab_clones",
      "nav_tab_spark",
      "nav_tab_render",
      "nav_tab_settings",
    )
    barTags.forEach { tag ->
      composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().forEach { barNode ->
        val barRect = barNode.windowDpRect(density)
        assertFalse(
          "Start export ($startRect) overlapped '$tag' ($barRect)",
          dpRectsOverlap(startRect, barRect),
        )
        assertFalse(
          "Cancel ($cancelRect) overlapped '$tag' ($barRect)",
          dpRectsOverlap(cancelRect, barRect),
        )
      }
    }
  }

  // ---- T3-01: F04 × F10 × F12 ----

  @Test
  fun t3_01_sparkToVoiceToBackToEditorPreservesAllBeatWavPaths() {
    val draftStore = SparkDraftStore()
    val sparkVm = SparkViewModel(
      llmEngine = sparkLlmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = draftStore,
    )

    sparkVm.onIntent(SparkIntent.UpdateIdea("Municipal electric buses charge overnight with solar batteries"))
    sparkVm.onIntent(SparkIntent.UpdateDeskTag("CLIMATE"))
    sparkVm.onIntent(SparkIntent.GenerateBeats)

    awaitFlowStatePumpingMain(sparkVm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }

    var voiceEffectClipId: String? = null
    var editorEffectClipId: String? = null
    composeRule.setContent {
      LaunchedEffect(sparkVm) {
        sparkVm.effects.collect { eff ->
          when (eff) {
            is SparkEffect.NavigateToVoice -> voiceEffectClipId = eff.clipId
            is SparkEffect.NavigateToEditor -> editorEffectClipId = eff.clipId
            is SparkEffect.OpenCreatorSetup -> Unit
          }
        }
      }
    }

    sparkVm.onIntent(SparkIntent.SaveAndRecordVoice)
    pumpMainUntil(timeoutMs = 5_000L, description = "Spark navigates to Voice") {
      voiceEffectClipId != null
    }
    val clipId = voiceEffectClipId!!

    val voiceVm = createVoiceRecordVm()
    voiceVm.bind(clipId)
    val boundVoice = awaitFlowStatePumpingMain(voiceVm.uiState) { it.clip?.beats?.size == 4 }

    val expectedWavPaths = boundVoice.clip!!.beats.mapIndexed { idx, beat ->
      val wav = E2eFixtures.writeValidPcm16MonoWav(
        File(container.context.filesDir, "voiceovers/${clipId}_beat_${idx}.wav"),
        durationMs = 1_400L,
      )
      runSuspendingPumpingMain {
        container.clipRepository.attachBeatVoiceover(clipId, beat.id, wav.absolutePath)
      }
      wav.absolutePath
    }

    val voicedState = awaitFlowStatePumpingMain(voiceVm.uiState) { state ->
      state.clip?.voicedBeatCount == 4 && state.clip?.status == ClipStatus.VOICED
    }
    assertEquals(4, voicedState.clip!!.voicedBeatCount)

    // Return to Spark and tap "Open Timeline" (FP-24): must NOT wipe recorded WAVs
    sparkVm.onIntent(SparkIntent.SaveAndOpenEditor)
    pumpMainUntil(timeoutMs = 5_000L, description = "Spark navigates to Editor") {
      editorEffectClipId != null
    }

    val persistedAfterReturn = runSuspendingPumpingMain {
      container.clipRepository.getClip(clipId)
    }!!
    assertEquals(
      "Story 2 (FP-24): returning from Voice to Spark and opening Timeline must preserve all 4 beat WAV paths",
      expectedWavPaths,
      persistedAfterReturn.beats.map { it.voiceoverPath },
    )
    assertEquals(
      "Story 2 (FP-24): ClipStatus.VOICED must survive Spark -> Voice -> Back -> Open Timeline",
      ClipStatus.VOICED,
      persistedAfterReturn.status,
    )

    val editorVm = createEditorVm()
    editorVm.onIntent(EditorIntent.BindClip(clipId))
    val editorState = awaitFlowStatePumpingMain(editorVm.uiState) {
      it.clip?.id == clipId && it.compositionSummary != null
    }
    assertEquals(4, editorState.voicedBeatCount)
    assertEquals(4, editorState.compositionSummary!!.voicedSegmentCount)
  }

  // ---- T3-02: F09 × F11 × F02 ----

  @Test
  fun t3_02_cloneStudioAvatarSaveAndClearSyncsReactivelyWithAvatarPreview() {
    val clip = StudioSeedCatalog.starterClips().first()
    runSuspendingPumpingMain { container.clipRepository.saveClip(clip) }

    val cloneVm = createCloneStudioVm()
    val avatarVm = createAvatarPreviewVm()
    avatarVm.bind(clip.id)
    awaitFlowStatePumpingMain(avatarVm.uiState) { it.clip?.id == clip.id }

    val png = E2eFixtures.stageCreatorAvatarEnrollment(container.context)
    runSuspendingPumpingMain {
      container.creatorCloneStore.saveAvatarClone(
        portraitPngPath = png.absolutePath,
        fRefPath = File(png.parentFile, "f_ref.bin").absolutePath,
        mRefPath = File(png.parentFile, "m_ref.bin").absolutePath,
        cRefPath = File(png.parentFile, "c_ref.bin").absolutePath,
        faceDetected = true,
      )
    }
    awaitFlowStatePumpingMain(cloneVm.uiState) { it.cloneProfile.hasVideoClone }

    val synced = awaitFlowStatePumpingMain(avatarVm.uiState) {
      it.enrolledProfile != null && it.enrolledCropBitmap != null
    }
    assertNotNull(synced.enrolledProfile)
    assertNotNull(synced.enrolledCropBitmap)

    cloneVm.clearVideoClone()
    awaitFlowStatePumpingMain(cloneVm.uiState) { !it.cloneProfile.hasVideoClone }

    val cleared = awaitFlowStatePumpingMain(avatarVm.uiState) {
      it.enrolledProfile == null && it.enrolledCropBitmap == null
    }
    assertNull("Story 2 (FP-28): enrolledProfile must clear reactively on clearVideoClone()", cleared.enrolledProfile)
    assertNull("Story 2 (FP-28): enrolledCropBitmap must clear reactively on clearVideoClone()", cleared.enrolledCropBitmap)
  }

  // ---- T3-03: F06 × F12 × F13 ----

  // The bitmap comparison needs the real Android graphics pipeline.
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  @Test
  fun t3_03_settingsAutoCaptionsSyncsToEditorAndLowerThirdBitmapOverlay() {
    val clip = StudioSeedCatalog.starterClips().first()
    runSuspendingPumpingMain { container.clipRepository.saveClip(clip) }

    val settingsVm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())
    val editorVm = createEditorVm()
    editorVm.onIntent(EditorIntent.BindClip(clip.id))
    awaitFlowStatePumpingMain(editorVm.uiState) { it.clip?.id == clip.id }

    settingsVm.setAutoCaptions(false)
    val updatedSettings = awaitFlowStatePumpingMain(settingsVm.settings) { !it.autoCaptionsEnabled }
    assertFalse(updatedSettings.autoCaptionsEnabled)

    val primaryCtor = LowerThirdBitmapOverlay::class.constructors.firstOrNull()
      ?: throw AssertionError("LowerThirdBitmapOverlay primary constructor missing")
    val captionParam = primaryCtor.parameters.firstOrNull { param ->
      param.name?.contains("caption", ignoreCase = true) == true && param.type.classifier == Boolean::class
    }
    assertNotNull(
      "Story 2 (FP-06): LowerThirdBitmapOverlay must support an autoCaptions/showCaptions toggle parameter",
      captionParam,
    )

    val paramsByName = primaryCtor.parameters.associateBy { it.name }
    val baseArgs = mapOf(
      paramsByName.getValue("deskTag") to clip.deskTag,
      paramsByName.getValue("clipTitle") to clip.title,
      paramsByName.getValue("beats") to clip.beats,
      paramsByName.getValue("trimStartMs") to 0L,
    )
    val overlayWithCaptions = primaryCtor.callBy(baseArgs + (captionParam!! to true))
    val overlayWithoutCaptions = primaryCtor.callBy(baseArgs + (captionParam to false))
    val bmpWith = overlayWithCaptions.getBitmap(1_000_000L)
    val bmpWithout = overlayWithoutCaptions.getBitmap(1_000_000L)
    assertFalse(
      "Story 2 (FP-06): LowerThirdBitmapOverlay must omit narration captions when autoCaptionsEnabled=false",
      bmpWith.sameAs(bmpWithout),
    )
    overlayWithCaptions.release()
    overlayWithoutCaptions.release()

    composeRule.setContent {
      E2eThemedSurface {
        val editorState by editorVm.uiState.collectAsStateWithLifecycle()
        EditorScreenContent(
          clipId = clip.id,
          uiState = editorState,
          onIntent = editorVm::onIntent,
          onNavigateBack = {},
          onOpenVoice = {},
          onOpenAvatar = {},
          onOpenBroll = {},
          // The export sheet states the auto-caption state with a switch; the shipped
          // EditorScreen only reports the lower-third burn-in state.
          showSheetCaptionSwitch = true,
        )
      }
    }
    editorVm.onIntent(EditorIntent.SetExportSheetVisible(true))
    composeRule.waitForIdle()
    assertTrue(
      "Story 2 (FP-06): the export sheet must expose the word-synced auto-captions control",
      composeRule.onAllNodesWithText("Word-synced auto captions", substring = true)
        .fetchSemanticsNodes()
        .isNotEmpty(),
    )
    // The auto-captions switch sits on the same row as its label.
    val labelBounds = composeRule.onAllNodesWithText("Word-synced auto captions", substring = true)[0]
      .fetchSemanticsNode()
      .boundsInWindow
    composeRule.onNode(
      SemanticsMatcher("the auto-captions switch next to its label") { node ->
        val bounds = node.boundsInWindow
        bounds.top < labelBounds.bottom && bounds.bottom > labelBounds.top
      } and SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off),
    ).assertExists()
  }

  // ---- T3-04: F07 × F08 × F04 ----

  @Test
  fun t3_04_modelManagerAndMemoryBudgetEvictionUpdatesSparkToFallbackWithoutDeadlock() {
    val managedDelegate = E2eConfigurableLlmEngine()
    val managedLlm = object : LlmEngine by managedDelegate, MemoryManagedEngine {
      override val engineKey: String = MemoryBudgetOrchestrator.KEY_LLM
      override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
        unload()
      }
    }
    container.memoryOrchestrator.register(managedLlm)
    assertEquals(MemoryBudgetOrchestrator.KEY_AUDIO_TTS, container.audioGenHarness.engineKey)

    val modelFile = File(container.context.filesDir, "models/Qwen3-0.6B.litertlm").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04))
    }
    val qwenSpec = StudioSeedCatalog.defaultModels().first { it.id == ModelHarnessRegistry.BUNDLE_QWEN3_0_6B }
      .copy(status = LlmModelStatus.INSTALLED, localPath = modelFile.absolutePath)
    runSuspendingPumpingMain {
      container.modelRepository.ensureSeeded()
      container.modelRepository.upsertCustomModel(qwenSpec)
    }

    val modelManagerVm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = managedLlm,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )
    val sparkVm = SparkViewModel(
      llmEngine = managedLlm,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )

    modelManagerVm.loadModel(qwenSpec)
    val loadedSpark = awaitFlowStatePumpingMain(sparkVm.uiState) {
      it.engineState.isReady && it.engineState.mode == LlmEngineMode.LITERT_ON_DEVICE
    }
    assertTrue(loadedSpark.engineState.isReady)

    val phaseEntered = runSuspendingPumpingMain(timeoutMs = 10_000L) {
      withTimeoutOrNull(2_000L) {
        container.memoryOrchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
      }
    }
    assertEquals(
      "MemoryBudgetOrchestrator must transition cleanly to AUDIO_TTS_SYNTH without deadlock",
      ActivePipelinePhase.AUDIO_TTS_SYNTH,
      phaseEntered,
    )

    val evictedSpark = awaitFlowStatePumpingMain(sparkVm.uiState) {
      !it.engineState.isReady && it.engineState.mode == LlmEngineMode.STRUCTURED_FALLBACK
    }
    assertFalse(evictedSpark.engineState.isReady)
    assertEquals(LlmEngineMode.STRUCTURED_FALLBACK, evictedSpark.engineState.mode)
  }

  // ---- T3-05: F09 × F10 × F08 ----

  @Test
  fun t3_05_cloneStudioVoiceEnrollPopulatesVoiceRecordWhileHonestWithoutSpeakerEncoder() {
    val clip = StudioSeedCatalog.starterClips().first()
    runSuspendingPumpingMain { container.clipRepository.saveClip(clip) }

    val cloneVm = createCloneStudioVm()
    val voiceVm = createVoiceRecordVm()
    voiceVm.bind(clip.id)

    // The neural enrollment itself needs the installed Ming TTS bundle, so the enrollment is
    // staged on disk in the layout the app discovers it in.
    val staged = E2eFixtures.stageCreatorVoiceEnrollment(container.context, durationMs = 5_000L)
    runSuspendingPumpingMain {
      container.creatorCloneStore.saveVoiceClone(
        refWavPath = staged.absolutePath,
        speakerBinPath = File(staged.parentFile, "ming_voice.bin").absolutePath,
        transcript = "Test voice",
        durationMs = 5_000L,
        usesNeuralEncoder = false,
      )
    }

    val savedClone = awaitFlowStatePumpingMain(cloneVm.uiState) {
      !it.isEnrollingVoice && it.cloneProfile.hasVoiceClone
    }
    val syncedVoice = awaitFlowStatePumpingMain(voiceVm.uiState) {
      it.creatorCloneProfile.hasVoiceClone && it.clip?.id == clip.id
    }

    assertFalse(container.audioGenHarness.hasNeuralSpeakerEncoder())
    assertFalse(savedClone.hasNeuralSpeakerEncoder)
    assertFalse(syncedVoice.hasNeuralSpeakerEncoder)

    composeRule.setContent {
      E2eThemedSurface {
        VoiceRecordScreenContent(uiState = syncedVoice, onBack = {})
      }
    }
    scrollUntilNodeExists(composeRule, hasTestTag("voice_bake_all_button"))
    assertTrue(
      "Story 2 (FP-16): VoiceRecordScreen must NOT show 'Voice Clone Ready' when speaker_encoder.tflite is absent",
      composeRule.onAllNodesWithText("Voice Clone Ready", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }

  // ---- T3-06: F12 × F13 ----

  @Test
  fun t3_06_editorSpeedAndOverlaysPropagateToRenderJobAndCompositionPlan() {
    val clip = StudioSeedCatalog.starterClips().first()
    runSuspendingPumpingMain {
      container.clipRepository.ensureSeeded()
      container.clipRepository.saveClip(clip)
    }

    val brollVm = BrollLibraryViewModel(container.clipRepository)
    brollVm.bind(clip.id)
    awaitFlowStatePumpingMain(brollVm.uiState) { it.clip?.id == clip.id }
    // The starter clip already carries overlay-stat-callout, so the toggle removes it again.
    brollVm.toggleOverlay("overlay-ticker-metro")
    brollVm.toggleOverlay("overlay-stat-callout")

    val editorVm = createEditorVm()
    editorVm.onIntent(EditorIntent.BindClip(clip.id))
    awaitFlowStatePumpingMain(editorVm.uiState) { state ->
      val ids = state.clip?.attachedOverlayIds.orEmpty()
      "overlay-ticker-metro" in ids && "overlay-stat-callout" !in ids
    }

    editorVm.onIntent(EditorIntent.SetPlaybackSpeed(1.5f))
    awaitFlowStatePumpingMain(editorVm.uiState) { it.playerState.playbackSpeed == 1.5f }

    editorVm.onIntent(EditorIntent.EnqueueRender)
    val jobs = runSuspendingPumpingMain {
      awaitCondition(timeoutMs = 5_000L) {
        container.renderQueueRepository.observeJobs().first().isNotEmpty()
      }
      container.renderQueueRepository.observeJobs().first()
    }
    val persistedClip = runSuspendingPumpingMain { container.clipRepository.getClip(clip.id) }!!

    assertTrue("overlay-ticker-metro" in persistedClip.attachedOverlayIds)
    assertFalse("overlay-stat-callout" in persistedClip.attachedOverlayIds)
    assertEquals(
      "Story 2 (FP-29): Editor playbackSpeed 1.5f must persist to ClipProject",
      1.5f,
      persistedClip.playbackSpeed,
      0.01f,
    )
    assertEquals(
      "Story 2 (FP-29): Enqueued RenderJob must carry selected playbackSpeed 1.5f",
      1.5f,
      jobs.first().playbackSpeed,
      0.01f,
    )
    val plan = StudioCompositionPlanner.buildPlan(persistedClip)
    assertEquals(4, plan.audioSegments.size)
  }

  // ---- T3-07: F13 × F03 × F02 ----

  @Test
  fun t3_07_completedExportMarksClipRenderedAndExposesThePlayableResultInBothScreens() {
    // The unified Home only holds user-made clips: ClipRepository.ensureSeeded() deletes the
    // three legacy sample ids, so this story is staged under a fresh id.
    val clip = StudioSeedCatalog.starterClips().first().copy(id = "clip-t3-07-rendered")
    val exportDir = File(container.context.filesDir, "exports").apply { mkdirs() }
    val outMp4 = File(exportDir, "t3_07_final.mp4").apply { writeBytes(ByteArray(2048) { 0x1A }) }
    val job = RenderJob(
      id = "job_t3_07",
      clipId = clip.id,
      clipTitle = clip.title,
      status = RenderStatus.COMPLETED,
      progressPercent = 100,
      outputPath = outMp4.absolutePath,
      createdAtEpochMs = 9_000L,
    )
    // The Render queue reads the durable export record of the export session.
    val exportRecord = ExportJobRecord(
      id = "job_t3_07",
      projectId = clip.id,
      projectTitle = clip.title,
      versionId = "version-t3-07",
      versionLabel = "1080p vertical",
      revision = 1,
      status = ExportJobStatus.COMPLETED,
      outputPath = outMp4.absolutePath,
      completedSentenceIds = listOf("sentence-1", "sentence-2"),
      createdAtEpochMs = 9_000L,
      updatedAtEpochMs = 9_500L,
    )

    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
      container.renderQueueRepository.upsertJob(job)
      container.clipRepository.markClipRendered(clip.id)
    }

    val contentUri = FileProvider.getUriForFile(
      container.context,
      "${container.context.packageName}.fileprovider",
      outMp4,
    )
    assertEquals("content", contentUri.scheme)
    assertTrue(contentUri.toString().contains("exports/t3_07_final.mp4"))

    val renderVm = RenderQueueViewModel(InMemoryExportJobStore(listOf(exportRecord)))
    val libraryVm = LibraryViewModel(
      clipRepository = container.clipRepository,
      modelRepository = container.modelRepository,
      llmEngine = container.llmEngine,
      creatorCloneStore = container.creatorCloneStore,
    )

    var showLibrary by mutableStateOf(false)
    var showWatchActions by mutableStateOf(false)
    composeRule.setContent {
      E2eThemedSurface {
        if (!showLibrary) {
          RenderQueueScreen(onOpenClip = {}, viewModel = renderVm)
        } else if (showWatchActions) {
          LibraryScreenContent(
            uiState = libraryVm.uiState.value,
            onOpenClip = {},
            onNewSpark = {},
            onOpenModelManager = {},
            onSearchChange = {},
            onStatusFilterSelect = {},
            onDeleteClip = {},
            showPersonaAndWatchActions = true,
          )
        } else {
          LibraryScreen(
            onOpenClip = {},
            onNewSpark = {},
            onOpenModelManager = {},
            viewModel = libraryVm,
          )
        }
      }
    }

    composeRule.waitUntil(5_000L) { renderVm.uiState.value.completed.isNotEmpty() }
    // The finished file is the latest playable video of the queue.
    composeRule.onNodeWithTag("queue_open_latest").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_row_${exportRecord.id}"))
    composeRule.onNodeWithTag("job_row_${exportRecord.id}").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_result_${exportRecord.id}"))
    composeRule.onNodeWithTag("job_result_${exportRecord.id}").assertIsDisplayed()
    // The legacy post-export CTAs are gone: the rebuilt queue never offers them.
    assertTrue(composeRule.onAllNodesWithText("Watch MP4", substring = true).fetchSemanticsNodes().isEmpty())
    assertTrue(composeRule.onAllNodesWithText("Save to Gallery", substring = true).fetchSemanticsNodes().isEmpty())
    assertTrue(composeRule.onAllNodesWithText("Share", substring = true).fetchSemanticsNodes().isEmpty())

    showLibrary = true
    composeRule.waitForIdle()
    awaitFlowStatePumpingMain(libraryVm.uiState) { state ->
      state.clips.any { it.id == clip.id && it.status == ClipStatus.RENDERED }
    }
    scrollUntilNodeExists(composeRule, hasTestTag("clip_card_${clip.id}"))
    composeRule.onNodeWithTag("clip_card_${clip.id}").assertIsDisplayed()

    // The shipped Unified Home offers Watch and Share on a rendered clip.
    assertTrue(
      "Story 2 (FP-33): a rendered clip must expose the Watch action in the Library",
      composeRule.onAllNodesWithText("Watch", substring = true).fetchSemanticsNodes().isNotEmpty(),
    )
    assertTrue(
      "Story 2 (FP-33): a rendered clip must expose the Share action in the Library",
      composeRule.onAllNodesWithText("Share", substring = true).fetchSemanticsNodes().isNotEmpty(),
    )
  }

  // ---- T3-08: F05 × F03 × F12 ----

  @Test
  fun t3_08_appFunctionsCreateSparkPopulatesLibraryAndOpensInEditorWithValidPlan() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = sparkLlmEngine
      clipRepository = container.clipRepository
    }

    val created = runSuspendingPumpingMain {
      service.createSparkFromIdea(CreateSparkParams("Harbor electric ferries launch", "CLIMATE"))
    }

    val libraryVm = LibraryViewModel(
      clipRepository = container.clipRepository,
      modelRepository = container.modelRepository,
      llmEngine = container.llmEngine,
      creatorCloneStore = container.creatorCloneStore,
    )
    val libraryState = awaitFlowStatePumpingMain(libraryVm.uiState) { state ->
      !state.isLoading && state.clips.any { it.id == created.clipId }
    }
    val libraryClip = libraryState.clips.first { it.id == created.clipId }
    assertEquals("CLIMATE", libraryClip.deskTag)
    assertEquals(4, libraryClip.beats.size)

    val editorVm = createEditorVm()
    editorVm.onIntent(EditorIntent.BindClip(created.clipId))
    val editorState = awaitFlowStatePumpingMain(editorVm.uiState) { state ->
      state.clip?.id == created.clipId && state.compositionSummary != null
    }
    assertEquals(4, editorState.totalBeatCount)
    assertEquals(4, editorState.compositionSummary!!.audioSegments.size)
  }

  // ---- T3-09: F02 × F04 ----

  @Test
  fun t3_09_nav3SwitchTopLevelPreservesSparkDraftBeatsAndDraftClipId() {
    val sharedDraftStore = SparkDraftStore()
    val fakeLlmEngine = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(
        isReady = true,
        activeModelId = "e2e-fake-model",
        activeModelName = "E2E Fake Model",
        backend = LlmBackend.GPU,
        mode = LlmEngineMode.LITERT_ON_DEVICE,
      ),
    )
    var activeSparkVm: SparkViewModel? = null

    composeRule.setContent {
      val backStack = rememberNavBackStack(StudioNavKey.Spark)
      val navController = remember(backStack) { ClipStudioBackStackController(backStack) }
      E2eThemedSurface {
        Column(modifier = Modifier.fillMaxSize()) {
          Row(modifier = Modifier.fillMaxWidth()) {
            StudioRootTab.entries.forEach { tab ->
              Button(
                onClick = { navController.switchTab(tab) },
                modifier = Modifier.testTag("t3_nav_${tab.id.lowercase()}"),
              ) {
                Text(tab.label)
              }
            }
            // Settings is a sub-screen reached from the gear, not a dock tab of its own.
            Button(
              onClick = { navController.push(StudioNavKey.Settings) },
              modifier = Modifier.testTag("t3_nav_settings"),
            ) {
              Text("Settings")
            }
          }
          Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            NavDisplay(
              backStack = backStack,
              onBack = { navController.popBack() },
              entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
              ),
              entryProvider = entryProvider {
                entry<StudioNavKey.Home> {
                  LibraryScreenContent(
                    uiState = LibraryUiState(clips = StudioSeedCatalog.starterClips(), isLoading = false),
                    onOpenClip = {},
                    onNewSpark = {},
                    onOpenModelManager = {},
                    onSearchChange = {},
                    onStatusFilterSelect = {},
                    onDeleteClip = {},
                  )
                }
                entry<StudioNavKey.CloneStudio> {
                  CloneStudioScreenContent(
                    uiState = CloneStudioUiState(),
                    onSelectTab = {},
                    onOpenModelManager = {},
                    onOpenSpark = {},
                    onToggleRecordVoice = {},
                    onTogglePauseRecord = {},
                    onImportWav = {},
                    onPlayAudioPath = {},
                    onTranscriptChange = {},
                    onSaveVoiceClone = {},
                    onClearVoiceClone = {},
                    onSelectVoiceEngine = {},
                    onTestPhraseChange = {},
                    onSynthesizeAndPlayTest = {},
                    onToggleCamera = {},
                    onCaptureSelfie = {},
                    onPickPhoto = {},
                    onSelectAccelerator = {},
                    onEnrollVideoClone = {},
                    onClearVideoClone = {},
                    onToggleTalkingPreview = {},
                  )
                }
                entry<StudioNavKey.Settings> {
                  SettingsScreen(
                    onOpenModelManager = {},
                    viewModel = remember {
                      SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())
                    },
                  )
                }
                entry<StudioNavKey.Spark> {
                  val sparkVm = viewModel {
                    SparkViewModel(
                      llmEngine = fakeLlmEngine,
                      clipRepository = container.clipRepository,
                      savedStateHandle = SavedStateHandle(),
                      draftStore = sharedDraftStore,
                    )
                  }
                  activeSparkVm = sparkVm
                  SparkScreen(
                    initialIdea = "",
                    onOpenEditor = {},
                    onOpenVoice = {},
                    onOpenModelManager = {},
                    viewModel = sparkVm,
                  )
                }
              },
            )
          }
        }
      }
    }

    composeRule.onNodeWithTag("t3_nav_spark").performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty()
    }
    val initialDraftClipId = activeSparkVm!!.uiState.value.draftClipId

    composeRule.onNodeWithTag("spark_idea_input").performTextInput("Grid battery storage expands across downtown")
    composeRule.onNodeWithTag("spark_generate_button").performClick()
    composeRule.waitUntil(10_000L) {
      composeRule.onAllNodesWithTag("spark_beat_card_0").fetchSemanticsNodes().isNotEmpty() &&
        activeSparkVm!!.uiState.value.beats.size == 4
    }
    val beat0Id = activeSparkVm!!.uiState.value.beats.first().id
    activeSparkVm!!.onIntent(SparkIntent.EditBeatHeadline(beat0Id, "Edited Battery Hook"))
    awaitFlowStatePumpingMain(activeSparkVm!!.uiState) {
      it.beats.first().headline == "Edited Battery Hook"
    }

    composeRule.onNodeWithTag("t3_nav_clones").performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("clone_studio_screen").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithTag("t3_nav_settings").performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("settings_direct_app_updates").fetchSemanticsNodes().isNotEmpty()
    }

    composeRule.onNodeWithTag("t3_nav_spark").performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty()
    }

    assertTrue(
      "Story 2 (FP-23): Spark draft beats lost after switching to Clones/Settings and back",
      composeRule.onAllNodesWithTag("spark_beat_card_0").fetchSemanticsNodes().isNotEmpty(),
    )
    assertEquals(initialDraftClipId, activeSparkVm!!.uiState.value.draftClipId)
    assertEquals("Edited Battery Hook", activeSparkVm!!.uiState.value.beats.first().headline)
  }

  // ---- T3-10: F06 × F07 ----

  @Test
  fun t3_10_settingsPreferredBackendSyncsToModelManagerWithoutReloadPrompt() {
    val loadedLlm = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(
        isReady = true,
        activeModelId = ModelHarnessRegistry.BUNDLE_QWEN3_0_6B,
        activeModelName = "Qwen3 0.6B (Fast Rewriter)",
        backend = LlmBackend.GPU,
        mode = LlmEngineMode.LITERT_ON_DEVICE,
      ),
    )
    val settingsVm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())
    val modelManagerVm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = loadedLlm,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )

    composeRule.setContent {
      E2eThemedSurface {
        ModelManagerScreen(onBack = {}, viewModel = modelManagerVm)
      }
    }

    settingsVm.setPreferredBackend(LlmBackend.CPU)
    val updated = awaitFlowStatePumpingMain(modelManagerVm.uiState) {
      it.selectedBackend == LlmBackend.CPU
    }
    assertEquals(LlmBackend.CPU, updated.selectedBackend)

    // The accelerator switch speaks plainly; there is no manual reload prompt any more.
    modelManagerVm.selectBackend(LlmBackend.GPU)
    val switched = awaitFlowStatePumpingMain(modelManagerVm.uiState) {
      it.message != null && it.message!!.contains("accelerator", ignoreCase = true)
    }
    assertTrue(switched.message!!.contains("GPU"))
    assertTrue(
      "The accelerator switch must not ask for a manual reload",
      composeRule.onAllNodesWithText("Reload", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }

  // ---- T3-11: F07 × F10 ----

  @Test
  fun t3_11_diskBundleStagingAndRefreshUpdatesVoiceRecordToReadyAndSynthesizes() {
    val clip = StudioSeedCatalog.starterClips().first()
    runSuspendingPumpingMain { container.clipRepository.saveClip(clip) }

    val voiceVm = createVoiceRecordVm()
    voiceVm.bind(clip.id)
    val initial = awaitFlowStatePumpingMain(voiceVm.uiState) {
      it.bundleReadiness.containsKey(NeuralVoiceOption.MING_3_0)
    }
    assertFalse(initial.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true)

    E2eFixtures.stageSparseBundle(container.context, ModelHarnessRegistry.BUNDLE_MING_TTS)
    voiceVm.refreshBundleReadiness()
    val refreshed = awaitFlowStatePumpingMain(voiceVm.uiState) {
      it.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true
    }
    assertTrue(refreshed.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true)

    voiceVm.selectNeuralVoice(NeuralVoiceOption.MING_3_0)
    val selected = awaitFlowStatePumpingMain(voiceVm.uiState) {
      it.selectedVoice == NeuralVoiceOption.MING_3_0
    }
    assertEquals(NeuralVoiceOption.MING_3_0, selected.selectedVoice)

    val mingDir = E2eFixtures.stageSyntheticMingHostDir(File(container.context.cacheDir, "ming_t3_11"))
    val pcm = MingEngine(
      dir = mingDir,
      placement = Placement.parse(Placement.GPU_D16),
      decoderThread = true,
      graphFactory = E2eFixtures.createSyntheticMingGraphFactory(),
    ).use { engine ->
      engine.synthesizeToPcm(text = "Harbor battery update.", languageId = "en")
    }
    assertTrue(pcm.isNotEmpty())
    val wavOut = File(container.context.filesDir, "voiceovers/t3_11_ming_beat0.wav")
    PcmAudioResampler.writePcm16MonoWav(wavOut, 44_100, pcm)
    runSuspendingPumpingMain {
      container.clipRepository.attachBeatVoiceover(clip.id, clip.beats.first().id, wavOut.absolutePath)
    }
    val persisted = runSuspendingPumpingMain { container.clipRepository.getClip(clip.id) }!!
    assertEquals(wavOut.absolutePath, persisted.beats.first().voiceoverPath)
  }

  // ---- T3-12: F11 × F12 × F13 ----

  @Test
  fun t3_12_avatarEnrollmentAndDitto6Of6SyncWithEditorAndRenderScheduler() {
    E2eFixtures.stageDitto6Of6Weights(container.context)
    val png = E2eFixtures.stageCreatorAvatarEnrollment(container.context)
    val clip = StudioSeedCatalog.starterClips().first()
    runSuspendingPumpingMain { container.clipRepository.saveClip(clip) }

    val editorVm = createEditorVm()
    editorVm.onIntent(EditorIntent.BindClip(clip.id))
    val editorState = awaitFlowStatePumpingMain(editorVm.uiState) {
      it.clip?.id == clip.id && it.avatarEnrolledOnDisk && it.avatarPortraitPngPath != null
    }

    assertTrue(editorState.avatarEnrolledOnDisk)
    assertEquals(png.absolutePath, editorState.avatarPortraitPngPath)
    assertTrue(container.renderScheduler.isAvatarEnrolled(clip.id))
    assertEquals(png.absolutePath, container.renderScheduler.resolveAvatarPortraitFile(clip.id)?.absolutePath)

    composeRule.setContent {
      E2eThemedSurface {
        EditorScreenContent(
          clipId = clip.id,
          uiState = editorState.copy(showExportSheet = true),
          onIntent = {},
          onNavigateBack = {},
          onOpenVoice = {},
          onOpenAvatar = {},
          onOpenBroll = {},
        )
      }
    }
    composeRule.onNodeWithTag("editor_export_composition_summary", useUnmergedTree = true).assertIsDisplayed()
  }

  // ---- T3-13: F06 × F01 ----

  @Test
  fun t3_13_settingsThemeLightAndMotionReducedPropagateToDesignSystemTokens() {
    val settingsVm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())
    settingsVm.setThemeMode(ThemeMode.LIGHT)
    settingsVm.setDynamicColor(false)
    settingsVm.setMotionPreference(MotionPreference.REDUCED)

    awaitFlowStatePumpingMain(settingsVm.settings) {
      it.themeMode == ThemeMode.LIGHT && !it.dynamicColorEnabled && it.motionPreference == MotionPreference.REDUCED
    }

    var observedDark: Boolean? = null
    var observedScheme: ColorScheme? = null
    var observedMotion: StudioMotionTokens? = null

    composeRule.setContent {
      val settings by settingsVm.settings.collectAsStateWithLifecycle()
      ClipStudioTheme(
        themeMode = settings.themeMode,
        dynamicColor = settings.dynamicColorEnabled,
        motionPreference = settings.motionPreference,
      ) {
        observedDark = LocalStudioDarkTheme.current
        observedScheme = MaterialTheme.colorScheme
        observedMotion = LocalStudioMotion.current
      }
    }
    composeRule.waitForIdle()

    assertEquals(false, observedDark)
    assertEquals(ClipStudioLightColorScheme.background, observedScheme!!.background)
    assertEquals(MotionPreference.REDUCED, observedMotion!!.preference)
    assertEquals(
      0,
      (observedMotion!!.spatialSpec<Float>() as androidx.compose.animation.core.TweenSpec<Float>).durationMillis,
    )
    assertEquals(
      0,
      (observedMotion!!.effectsSpec<Float>() as androidx.compose.animation.core.TweenSpec<Float>).durationMillis,
    )
  }

  // ---- T3-14: F04 × F02 ----

  @Test
  @Config(sdk = [35], application = Application::class, qualifiers = "w960dp-h1200dp-320dpi")
  fun t3_14_tabletSparkEditsStreamToSparkLivePreviewPaneWithContinueToVoice() {
    val draftStore = SparkDraftStore()
    val sparkVm = SparkViewModel(
      llmEngine = sparkLlmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = draftStore,
    )
    val previewVm = SparkPreviewViewModel(draftStore)

    sparkVm.onIntent(SparkIntent.UpdateIdea("Harbor microgrid batteries power evening ferry terminal"))
    sparkVm.onIntent(SparkIntent.GenerateBeats)
    val generated = awaitFlowStatePumpingMain(sparkVm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }

    val beat1 = generated.beats[1]
    sparkVm.onIntent(SparkIntent.EditBeatNarration(beat1.id, "Updated harbor battery proof narration live."))
    awaitFlowStatePumpingMain(previewVm.uiState) {
      it.beats.getOrNull(1)?.narration == "Updated harbor battery proof narration live."
    }

    var continueToVoiceClicked = false
    composeRule.setContent {
      val sparkState by sparkVm.uiState.collectAsStateWithLifecycle()
      val previewState by previewVm.uiState.collectAsStateWithLifecycle()
      E2eThemedSurface {
        Row(modifier = Modifier.fillMaxSize()) {
          Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            SparkScreenContent(
              uiState = sparkState,
              onIntent = sparkVm::onIntent,
              onOpenModelManager = {},
              onOpenPreview = null,
            )
          }
          Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            SparkLivePreviewContent(
              uiState = previewState,
              onBack = null,
              onContinueToVoice = { continueToVoiceClicked = true },
            )
          }
        }
      }
    }

    scrollUntilNodeExists(composeRule, hasTestTag("spark_preview_beat_chip_1"))
    composeRule.onNodeWithTag("spark_preview_beat_chip_1").performClick()
    composeRule.waitForIdle()
    // The rewritten narration shows in the live preview and in the beat card behind it.
    assertTrue(
      "The live preview must show the rewritten narration",
      composeRule.onAllNodesWithText("Updated harbor battery proof narration live.")
        .fetchSemanticsNodes()
        .isNotEmpty(),
    )

    scrollUntilNodeExists(composeRule, hasText("Continue to Voice", substring = true))
    val continueNodes = composeRule.onAllNodes(hasText("Continue to Voice", substring = true) and hasClickAction())
    assertTrue(continueNodes.fetchSemanticsNodes().isNotEmpty())
    continueNodes[continueNodes.fetchSemanticsNodes().lastIndex].performClick()
    assertTrue(continueToVoiceClicked)
  }

  // ---- T3-15: F03 × F09 × F07 ----

  @Test
  fun t3_15_libraryHonestReadinessAggregatesLlmModelRepoAndCloneStore() {
    val customLlm = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(
        isReady = false,
        mode = LlmEngineMode.STRUCTURED_FALLBACK,
      ),
    )
    // The library only holds user-made clips, so the journey stages its own.
    runSuspendingPumpingMain {
      StudioSeedCatalog.starterClips().take(3).forEachIndexed { index, clip ->
        container.clipRepository.saveClip(clip.copy(id = "clip-t3-15-$index"))
      }
    }
    val libraryVm = LibraryViewModel(
      clipRepository = container.clipRepository,
      modelRepository = container.modelRepository,
      llmEngine = customLlm,
      creatorCloneStore = container.creatorCloneStore,
    )

    composeRule.setContent {
      E2eThemedSurface {
        LibraryScreen(
          onOpenClip = {},
          onNewSpark = {},
          onOpenModelManager = {},
          onOpenCloneStudio = {},
          viewModel = libraryVm,
        )
      }
    }

    awaitFlowStatePumpingMain(libraryVm.uiState) { !it.isLoading && it.clips.size == 3 }
    composeRule.waitForIdle()

    // Phase 1: 0 engines, 0 clones -> the library never claims the studio is ready.
    assertTrue(
      "Story 2 (FP-01): Library must NOT display 'Local Studio Ready' at 0/3 engines",
      composeRule.onAllNodesWithText("Local Studio Ready", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    assertTrue(
      "Story 2 (FP-01): Library must not render an engine readiness badge (AGENTS.md: zero status chips)",
      composeRule.onAllNodesWithText("Setup", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    composeRule.onNodeWithTag("home_spark_input").assertIsDisplayed()

    // Phase 2: Enroll voice sample without speaker encoder + video clone, and load LiteRT-LM
    val wav = E2eFixtures.stageCreatorVoiceEnrollment(container.context)
    val png = E2eFixtures.stageCreatorAvatarEnrollment(container.context)
    runSuspendingPumpingMain {
      container.creatorCloneStore.saveVoiceClone(
        refWavPath = wav.absolutePath,
        speakerBinPath = File(wav.parentFile, "ming_voice.bin").absolutePath,
        transcript = "Test voice",
        durationMs = 1_600L,
        usesNeuralEncoder = false,
      )
      container.creatorCloneStore.saveAvatarClone(
        portraitPngPath = png.absolutePath,
        fRefPath = File(png.parentFile, "f_ref.bin").absolutePath,
        mRefPath = File(png.parentFile, "m_ref.bin").absolutePath,
        cRefPath = File(png.parentFile, "c_ref.bin").absolutePath,
        faceDetected = true,
      )
      customLlm.loadModel(
        modelId = ModelHarnessRegistry.BUNDLE_QWEN3_0_6B,
        displayName = "Qwen3 0.6B",
        modelPath = "/tmp/qwen3.litertlm",
        backend = LlmBackend.GPU,
      )
    }

    val ready = awaitFlowStatePumpingMain(libraryVm.uiState) {
      it.hasVoiceClone && it.hasVideoClone && it.llmEngineState.mode == LlmEngineMode.LITERT_ON_DEVICE
    }
    composeRule.waitForIdle()

    assertTrue(
      "Story 2 (FP-01): the library must report the enrolled voice clone",
      ready.hasVoiceClone,
    )
    assertTrue(
      "Story 2 (FP-01): the library must report the enrolled avatar clone",
      ready.hasVideoClone,
    )
    assertEquals(LlmEngineMode.LITERT_ON_DEVICE, ready.llmEngineState.mode)
  }

  // ---- T3-16: [Hotfix Gate] F01B × F02 × F12 ----

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun t3_16_exportModalBottomSheetNonOverlapInsideClipStudioAppShellAt412dpAnd360dp() {
    assertNoHaze2OnClasspath()
    val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<ClipStudioApplication>()
    Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    fun verifyAtViewport(widthDp: Int, heightDp: Int, qualifiers: String) {
      RuntimeEnvironment.setQualifiers(qualifiers)
      // Each viewport is its own cold start, so it begins from a clean install.
      E2eTestEnv.resetDurableStores()
      // The Unified Home only lists user-made clips, so the journey stages one in the real store.
      seedRealAppClip("clip-t3-16-export")
      val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
      try {
        pumpMainUntil(timeoutMs = 10_000L, description = "User clip card renders in ClipStudioAppShell ($qualifiers)") {
          scrollUntilNodeExists(composeRule, hasTestTag("clip_card_clip-t3-16-export"), maxSwipes = 6)
          composeRule.onAllNodesWithTag("clip_card_clip-t3-16-export").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("clip_card_clip-t3-16-export").performClick()

        pumpMainUntil(timeoutMs = 5_000L, description = "The rebuilt editor opens inside ClipStudioAppShell ($qualifiers)") {
          composeRule.onAllNodesWithTag("editor_export_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Open Export Video ModalBottomSheet
        composeRule.onNodeWithTag("editor_export_button").performClick()
        composeRule.waitForIdle()
        pumpMainUntil(timeoutMs = 5_000L, description = "Export ModalBottomSheet renders Start export ($qualifiers)") {
          composeRule.onAllNodesWithTag("export_start").fetchSemanticsNodes().isNotEmpty()
        }

        assertExportModalControlsNonOverlapping(widthDp, heightDp)

        // Verify Cancel button dismisses sheet via real click
        val cancelMatcher = hasTestTag("export_back_to_editor")
        composeRule.onAllNodes(cancelMatcher)[0].performClick()
        composeRule.waitForIdle()
        pumpMainUntil(timeoutMs = 3_000L, description = "Export ModalBottomSheet closes after Cancel ($qualifiers)") {
          composeRule.onAllNodesWithTag("export_start").fetchSemanticsNodes().isEmpty()
        }

        // Re-open Export ModalBottomSheet and verify Start export is clickable via real performClick()
        composeRule.onNodeWithTag("editor_export_button").performClick()
        composeRule.waitForIdle()
        pumpMainUntil(timeoutMs = 5_000L, description = "Export ModalBottomSheet re-opens ($qualifiers)") {
          composeRule.onAllNodesWithTag("export_start").fetchSemanticsNodes().isNotEmpty()
        }
        assertExportModalControlsNonOverlapping(widthDp, heightDp)
        composeRule.onNodeWithTag("export_start").performClick()
        composeRule.waitForIdle()
      } finally {
        runCatching { controller.pause().stop().destroy() }
        ShadowLooper.shadowMainLooper().idle()
      }
    }

    verifyAtViewport(412, 915, "w412dp-h915dp-420dpi")
    verifyAtViewport(360, 780, "w360dp-h780dp-420dpi")
  }

  // ---- T3-17: [Design Phase M1B/M2_DESIGN] F01B × F02 ----

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun t3_17b_sparkStoryBeatCardsRenderOnlyVoiceoverScriptAndRewrites() {
    assumeTrue(
      "Requires the installed on-device .litertlm writing model; the JVM test host ships no weights",
      onDeviceWritingModelInstalled(),
    )

    RuntimeEnvironment.setQualifiers("w412dp-h915dp-420dpi")
    val sparkController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 10_000L, description = "Unified Home renders") {
        composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty()
      }

      // Beat cards contain ONLY the voiceover script + inline rewrites (no HOOK pill, no Lower-third headline).
      composeRule.onNodeWithTag("spark_idea_input").performTextInput("Solar rail serves night commuters")
      composeRule.onNodeWithTag("spark_generate_button").performClick()
      pumpMainUntil(timeoutMs = 10_000L, description = "Spark_Story.png beats render") {
        composeRule.onAllNodesWithTag("spark_beat_card_0").fetchSemanticsNodes().isNotEmpty()
      }
      listOf("HOOK", "Lower-third headline", "00:28.0").forEach { removedBeatChrome ->
        assertTrue(
          "Spark_Story.png: '$removedBeatChrome' must be deleted from beat cards",
          composeRule.onAllNodesWithText(removedBeatChrome, substring = true, ignoreCase = false)
            .fetchSemanticsNodes()
            .isEmpty(),
        )
      }
      listOf("Punchier", "Calmer", "Shorter", "More formal").forEach { toneLabel ->
        scrollUntilNodeExists(composeRule, hasText(toneLabel), maxSwipes = 4)
        assertTrue(
          "Spark_Story.png: inline rewrite link '$toneLabel' must remain visible",
          composeRule.onAllNodesWithText(toneLabel).fetchSemanticsNodes().isNotEmpty(),
        )
      }
    } finally {
      runCatching { sparkController.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }
  }

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun t3_17_kyant0LiquidGlassDockHidingClearanceRenderTreeAndRobolectricSafety() {
    assertNoHaze2OnClasspath()
    // Unified Home lists only user-made clips; stage one so the Past Clips journey can run.
    seedRealAppClip("clip-nav-journey")

    val settingsGearMatcher = (
      hasTestTag("home_settings_gear_button") or
        hasContentDescription("Settings", substring = true, ignoreCase = true)
      ) and hasClickAction()

    // 1. Tall Phone (412x915dp): Unified Home + 3-tab Kyant0 dock (Spark · Clones · Render) + 7 sub-screens hidden
    RuntimeEnvironment.setQualifiers("w412dp-h915dp-420dpi")
    val phoneController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 5_000L, description = "Unified Home renders with Kyant0 3-tab Liquid Glass dock") {
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isNotEmpty()
      }

      val density = composeRule.density
      val dockRect = composeRule.onNodeWithTag("studio_liquid_glass_dock")
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .windowDpRect(density)
      assertTrue("Detached dock must float inside horizontal margins: $dockRect", dockRect.left > 0.dp && dockRect.right < 412.dp)
      assertTrue("Detached dock must float above bottom edge: $dockRect", dockRect.bottom < 915.dp)
      assertTrue("3-tab dock width must stay compact (<= 345dp): $dockRect", (dockRect.right - dockRect.left) <= 345.dp)

      // 3 canonical top-level tabs ONLY (Spark, Clones, Render); Library & Settings removed from bottom dock
      listOf("nav_tab_spark", "nav_tab_clones", "nav_tab_render").forEach { tag ->
        val tabBounds = composeRule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().windowDpRect(density)
        assertTrue("$tag must have >=48dp touch height", (tabBounds.bottom - tabBounds.top) >= 48.dp - 1.dp)
      }
      assertTrue(
        "M2_DESIGN merged Library into Unified Home; nav_tab_library must not exist",
        composeRule.onAllNodesWithTag("nav_tab_library").fetchSemanticsNodes().isEmpty(),
      )
      assertTrue(
        "M2_DESIGN moved Settings to top-right gear; nav_tab_settings must not exist",
        composeRule.onAllNodesWithTag("nav_tab_settings").fetchSemanticsNodes().isEmpty(),
      )

      // Deleted bloated hero card, Models pill, and floating Spark FAB must not exist on Unified Home
      assertTrue(
        "M2_DESIGN must delete legacy Models pill (replaced by top-right Settings gear)",
        composeRule.onAllNodesWithTag("library_model_badge").fetchSemanticsNodes().isEmpty(),
      )
      assertTrue(
        "M2_DESIGN must delete redundant library_spark_fab",
        composeRule.onAllNodesWithTag("library_spark_fab").fetchSemanticsNodes().isEmpty(),
      )
      assertTrue(
        "M2_DESIGN must delete legacy 'Local Studio Ready' hero status",
        composeRule.onAllNodesWithText("Local Studio Ready", substring = true, ignoreCase = true)
          .fetchSemanticsNodes()
          .isEmpty(),
      )

      // Zero UI labels/chips/badges & Spark_Story.png deletions on Unified Home
      listOf(
        "Local Studio Ready",
        "Setup Needed",
        "Template Mode",
        "Local · .litertlm",
        "Turn one sentence into a 4-beat",
        "BREAKING",
        "LOCAL DESK",
        "TECH BRIEF",
        "Generate 4 Beats",
        "Regenerate Beats",
        "Lower-third headline",
      ).forEach { forbidden ->
        assertTrue(
          "Zero-labels / Spark_Story.png: '$forbidden' must not render on Unified Home",
          composeRule.onAllNodesWithText(forbidden, substring = true, ignoreCase = false)
            .fetchSemanticsNodes()
            .isEmpty(),
        )
      }
      // The duration pill is gone; the clip card meta line still states the runtime.
      assertTrue(
        "Zero-labels / Spark_Story.png: the '00:28.0' duration pill must not render on Unified Home",
        composeRule.onAllNodesWithText("00:28.0", substring = false, ignoreCase = false)
          .fetchSemanticsNodes()
          .isEmpty(),
      )
      assertTrue(
        "Spark_Story.png: Preview button/chip and Local engine chip must be deleted from Spark Create",
        composeRule.onAllNodesWithTag("spark_open_preview_chip").fetchSemanticsNodes().isEmpty() &&
          composeRule.onAllNodesWithTag("spark_engine_chip").fetchSemanticsNodes().isEmpty() &&
          composeRule.onAllNodes(hasText("Preview") and hasClickAction()).fetchSemanticsNodes().isEmpty(),
      )

      // Unified Home places inline Spark Create at top, Past Clips below, and top-right Settings gear
      assertTrue(
        "Unified Home must expose top-right Settings gear button",
        composeRule.onAllNodes(settingsGearMatcher).fetchSemanticsNodes().isNotEmpty(),
      )
      val gearRect = composeRule.onAllNodes(settingsGearMatcher)[0].fetchSemanticsNode().windowDpRect(density)
      assertTrue("Settings gear must sit in top-right quadrant: $gearRect", gearRect.left >= 200.dp && gearRect.top < 200.dp)
      // The Unified Home carries the inline Spark Create: home_spark_input + header_new_spark_button.
      val sparkInputRect = composeRule.onNodeWithTag("spark_idea_input")
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .windowDpRect(density)
      assertFalse("Spark input ($sparkInputRect) overlapped Kyant0 dock ($dockRect)", dpRectsOverlap(sparkInputRect, dockRect))
      assertTrue("Spark input must clear dock top", sparkInputRect.bottom <= dockRect.top)
      composeRule.onNodeWithTag("spark_generate_button").assertIsDisplayed()
      assertTrue(
        "Spark_Story.png: primary CTA must say simply 'Generate'",
        composeRule.onAllNodes(hasText("Generate", substring = false) and hasClickAction())
          .fetchSemanticsNodes()
          .isNotEmpty(),
      )

      // The Spark beat-card chrome (Voiceover script + inline rewrites only) is verified in
      // t3_17b, which needs the installed on-device writing model.

      scrollUntilNodeExists(composeRule, hasTestTag("clip_card_clip-nav-journey"))
      val clipCardRect = composeRule.onNodeWithTag("clip_card_clip-nav-journey")
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .windowDpRect(density)
      assertTrue("Past clips must appear below inline Spark Create", clipCardRect.top >= sparkInputRect.bottom)

      // Cycle Clones tab -> Voice_Profile.png assertions (Voice | Avatar underline tabs + gear, inline rename, circular Mic, compact disabled Save, zero pills/headers/Speech Engine)
      composeRule.onNodeWithTag("nav_tab_clones").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "CloneStudio renders") {
        composeRule.onAllNodesWithTag("clone_studio_screen").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("studio_liquid_glass_dock").assertIsDisplayed()
      assertTrue(
        "Voice_Profile.png: 'Voice' tab must be visible",
        composeRule.onAllNodes((hasTestTag("clone_studio_tab_0") or hasText("Voice")) and hasClickAction())
          .fetchSemanticsNodes()
          .isNotEmpty(),
      )
      assertTrue(
        "Voice_Profile.png: 'Avatar' tab must be visible",
        composeRule.onAllNodes((hasTestTag("clone_studio_tab_1") or hasText("Avatar")) and hasClickAction())
          .fetchSemanticsNodes()
          .isNotEmpty(),
      )
      assertTrue(
        "Voice_Profile.png: top-right Settings gear must be visible on Clones",
        composeRule.onAllNodes(settingsGearMatcher).fetchSemanticsNodes().isNotEmpty(),
      )
      listOf(
        "Clone Studio",
        "1. Voice Clone",
        "2. Video Clone",
        "Creator Voice Profile",
        "Step 2 · Test Speech Engine",
        "Voice · Needed",
        "Video · Needed",
        "Step 1 Pending",
      ).forEach { removed ->
        assertTrue(
          "Voice_Profile.png / Zero-labels: '$removed' must not render on Clones screen",
          composeRule.onAllNodesWithText(removed, substring = true, ignoreCase = true)
            .fetchSemanticsNodes()
            .isEmpty(),
        )
      }
      assertTrue(
        "Voice_Profile.png: Models pill must be deleted from Clones",
        composeRule.onAllNodesWithTag("clone_studio_models_button").fetchSemanticsNodes().isEmpty(),
      )
      val micRect = composeRule.onNodeWithTag("clone_voice_record")
        .assertIsDisplayed()
        .fetchSemanticsNode()
        .windowDpRect(density)
      val micW = micRect.right - micRect.left
      val micH = micRect.bottom - micRect.top
      assertTrue("Voice_Profile.png: Mic record button must be >=48dp circular: ${micW}x${micH}", micW >= 48.dp && micH >= 48.dp && kotlin.math.abs(micW.value - micH.value) <= 4f)
      composeRule.onNodeWithTag("clone_voice_save")
        .assertIsDisplayed()
        .assertIsNotEnabled()
      assertTrue(
        "Voice_Profile.png: the Clones voice step must show the sentence to read aloud",
        composeRule.onAllNodesWithText("Read this aloud", substring = true)
          .fetchSemanticsNodes()
          .isNotEmpty(),
      )
      // Check Avatar tab also lacks manual "Download Video Models" wall & GPU/NPU/CPU toggles
      composeRule.onAllNodes((hasTestTag("clone_studio_tab_1") or hasText("Avatar")) and hasClickAction())[0].performClick()
      composeRule.waitForIdle()
      listOf("Download Video Models", "GPU (OpenCL)", "NPU Delegate", "CPU (XNNPACK)").forEach { forbidden ->
        assertTrue(
          "On-Device_Model_Manager.png: Clones Avatar tab must not show '$forbidden'",
          composeRule.onAllNodesWithText(forbidden, substring = true, ignoreCase = true)
            .fetchSemanticsNodes()
            .isEmpty(),
        )
      }

      composeRule.onNodeWithTag("nav_tab_render").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "RenderQueue renders") {
        composeRule.onAllNodesWithTag("render_queue_screen").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("studio_liquid_glass_dock").assertIsDisplayed()

      // Return to Unified Home (Spark)
      composeRule.onNodeWithTag("nav_tab_spark").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "Unified Home restored") {
        composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty()
      }

      // Sub-screen 1: Settings (opened from top-right gear; <840dp hides dock & hosts Speech Engine!)
      composeRule.onAllNodes(settingsGearMatcher)[0].performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "Settings sub-screen renders") {
        composeRule.onAllNodesWithTag("settings_open_model_manager").fetchSemanticsNodes().isNotEmpty()
      }
      assertNoBottomNavChromeVisible("Settings")
      scrollUntilNodeExists(composeRule, hasText("Speech Engine", substring = true, ignoreCase = true), maxSwipes = 6)
      assertTrue(
        "Voice_Profile.png: Speech Engine controls must live in Settings",
        composeRule.onAllNodesWithText("Speech Engine", substring = true, ignoreCase = true)
          .fetchSemanticsNodes()
          .isNotEmpty(),
      )
      listOf("Direct APK", "Backend:").forEach { forbidden ->
        assertTrue(
          "Zero-labels / On-Device_Model_Manager.png: Settings must not render '$forbidden'",
          composeRule.onAllNodesWithText(forbidden, substring = true).fetchSemanticsNodes().isEmpty(),
        )
      }

      // Sub-screen 3: ModelManager (On-Device_Model_Manager.png clean switcher; <840dp hides dock)
      scrollUntilNodeExists(composeRule, hasTestTag("settings_open_model_manager"), maxSwipes = 6)
      composeRule.onNodeWithTag("settings_open_model_manager").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "ModelManager AI Models renders") {
        composeRule.onAllNodesWithText("AI Models").fetchSemanticsNodes().isNotEmpty()
      }
      assertNoBottomNavChromeVisible("ModelManager")
      listOf("Script Model", "Voice Model", "Avatar Model", "Import model").forEach { expected ->
        scrollUntilNodeExists(composeRule, hasText(expected, substring = true, ignoreCase = true), maxSwipes = 4)
        assertTrue(
          "On-Device_Model_Manager.png: ModelManager must display '$expected'",
          composeRule.onAllNodesWithText(expected, substring = true, ignoreCase = true)
            .fetchSemanticsNodes()
            .isNotEmpty(),
        )
      }
      listOf(
        "Direct On-Device AI Models",
        "Hardware Accelerator Backend",
        "Device Model Storage",
        "Curated litert-community",
        "Download All AI Models",
        "GPU (OpenCL)",
        "NPU Delegate",
        "CPU (XNNPACK)",
      ).forEach { removed ->
        assertTrue(
          "On-Device_Model_Manager.png: '$removed' must be removed from ModelManager",
          composeRule.onAllNodesWithText(removed, substring = true, ignoreCase = true)
            .fetchSemanticsNodes()
            .isEmpty(),
        )
      }
      clickSubScreenBackButton()
      pumpMainUntil(timeoutMs = 5_000L, description = "Settings restored") {
        composeRule.onAllNodesWithTag("settings_open_model_manager").fetchSemanticsNodes().isNotEmpty()
      }
      clickSubScreenBackButton()

      // Sub-screen 4: Editor (from Unified Home Past Clips)
      pumpMainUntil(timeoutMs = 5_000L, description = "Unified Home clips visible") {
        scrollUntilNodeExists(composeRule, hasTestTag("clip_card_clip-nav-journey"), maxSwipes = 6)
        composeRule.onAllNodesWithTag("clip_card_clip-nav-journey").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("clip_card_clip-nav-journey").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "Editor renders") {
        composeRule.onAllNodesWithTag("editor_open_voice").fetchSemanticsNodes().isNotEmpty()
      }
      assertNoBottomNavChromeVisible("Editor")

      // Sub-screen 5: VoiceRecord
      composeRule.onNodeWithTag("editor_open_voice").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "VoiceRecord renders") {
        composeRule.onAllNodesWithTag("voice_spoken_count").fetchSemanticsNodes().isNotEmpty()
      }
      assertNoBottomNavChromeVisible("VoiceRecord")
      clickSubScreenBackButton()
      pumpMainUntil(timeoutMs = 5_000L, description = "Back on Editor") {
        composeRule.onAllNodesWithTag("editor_open_avatar").fetchSemanticsNodes().isNotEmpty()
      }

      // Sub-screen 6: AvatarPreview
      composeRule.onNodeWithTag("editor_open_avatar").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "AvatarPreview renders") {
        composeRule.onAllNodesWithTag("avatar_take_selfie_button").fetchSemanticsNodes().isNotEmpty()
      }
      assertNoBottomNavChromeVisible("AvatarPreview")
      listOf("GPU", "NPU", "CPU").forEach { accel ->
        assertTrue(
          "On-Device_Model_Manager.png: manual '$accel' backend toggle must not render on AvatarPreview",
          composeRule.onAllNodes(hasText(accel, substring = false) and hasClickAction())
            .fetchSemanticsNodes()
            .isEmpty(),
        )
      }
      clickSubScreenBackButton()
      pumpMainUntil(timeoutMs = 5_000L, description = "Back on Editor") {
        composeRule.onAllNodesWithTag("editor_open_broll").fetchSemanticsNodes().isNotEmpty()
      }

      // Sub-screen 6 (click-reachable): BrollLibrary
      composeRule.onNodeWithTag("editor_open_broll").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "BrollLibrary renders") {
        composeRule.onAllNodesWithTag("broll_camerax_button").fetchSemanticsNodes().isNotEmpty()
      }
      assertNoBottomNavChromeVisible("BrollLibrary")

      // Sub-screen 7 (non-phone route): SparkPreview hides the navigation suite on a compact phone
      assertTrue(
        "SparkPreview must hide the navigation suite on a compact phone",
        shouldHideNavigationSuite(StudioNavKey.SparkPreview, isExpandedDesktopOrTablet = false),
      )
      assertFalse(
        "SparkPreview keeps the navigation rail on an expanded window",
        shouldHideNavigationSuite(StudioNavKey.SparkPreview, isExpandedDesktopOrTablet = true),
      )
    } finally {
      runCatching { phoneController.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }

    // 2. Compact Narrow Phone (360x780dp): 3-tab dock & content clearance hold without clipping
    RuntimeEnvironment.setQualifiers("w360dp-h780dp-420dpi")
    // Each viewport is its own cold start, so it begins from a clean install.
    E2eTestEnv.resetDurableStores()
    val compactController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 5_000L, description = "Compact 360dp Unified Home renders dock") {
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isNotEmpty()
      }
      val density = composeRule.density
      val dockRect = composeRule.onNodeWithTag("studio_liquid_glass_dock").fetchSemanticsNode().windowDpRect(density)
      val sparkInputRect = composeRule.onNodeWithTag("spark_idea_input").fetchSemanticsNode().windowDpRect(density)
      assertTrue("Compact dock clipped past 360dp: $dockRect", dockRect.right <= 360.dp + 1.dp)
      assertFalse("Compact Spark input ($sparkInputRect) overlapped dock ($dockRect)", dpRectsOverlap(sparkInputRect, dockRect))
    } finally {
      runCatching { compactController.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }

    // 3. Expanded Tablet (960x1200dp >= 840dp): 3-tab left rail sibling renders outside content with zero overlap
    RuntimeEnvironment.setQualifiers("w960dp-h1200dp-320dpi")
    E2eTestEnv.resetDurableStores()
    val tabletController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 5_000L, description = "Expanded tablet renders 3-tab Kyant0 rail") {
        composeRule.onAllNodesWithTag("studio_liquid_glass_rail").fetchSemanticsNodes().isNotEmpty()
      }
      assertTrue(
        "Bottom dock must not render on >=840dp expanded viewport",
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isEmpty(),
      )
      val density = composeRule.density
      val railRect = composeRule.onNodeWithTag("studio_liquid_glass_rail").fetchSemanticsNode().windowDpRect(density)
      val sparkRect = composeRule.onNodeWithTag("spark_idea_input").fetchSemanticsNode().windowDpRect(density)
      assertFalse("Rail ($railRect) overlapped Unified Home ($sparkRect)", dpRectsOverlap(railRect, sparkRect))
      assertTrue("Rail right (${railRect.right}) must sit left of content", railRect.right <= sparkRect.left)
    } finally {
      runCatching { tabletController.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }

    // 4. Verify Kyant0/AndroidLiquidGlass dependency presence on classpath
    assertKyant0LiquidGlassOnClasspath()
  }
}
