package com.clipstudio.e2e

import android.Manifest
import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.clipstudio.ClipStudioApplication
import com.clipstudio.MainActivity
import com.clipstudio.appfunctions.ClipStudioAppFunctionService
import com.clipstudio.appfunctions.CreateSparkParams
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioMotionTokens
import com.clipstudio.core.media.avatar.LowerThirdBitmapOverlay
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.MingEngine
import com.clipstudio.core.ml.audio.ming.Placement
import com.clipstudio.core.ml.avatar.DittoAvatarHarness
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.ModelDownloadWorker
import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.core.model.TrimRange
import com.clipstudio.core.model.VideoAvatarHarnessState
import com.clipstudio.feature.editor.AvatarPreviewScreenContent
import com.clipstudio.feature.editor.AvatarPreviewUiState
import com.clipstudio.feature.editor.AvatarPreviewViewModel
import com.clipstudio.feature.editor.BrollLibraryViewModel
import com.clipstudio.feature.editor.CloneStudioScreenContent
import com.clipstudio.feature.editor.CloneStudioTab
import com.clipstudio.feature.editor.CloneStudioUiState
import com.clipstudio.feature.editor.CloneStudioViewModel
import com.clipstudio.feature.editor.EditorIntent
import com.clipstudio.feature.editor.EditorScreen
import com.clipstudio.feature.editor.EditorScreenContent
import com.clipstudio.feature.editor.EditorUiState
import com.clipstudio.feature.editor.EditorViewModel
import com.clipstudio.feature.editor.NeuralVoiceOption
import com.clipstudio.feature.editor.VoiceRecordScreenContent
import com.clipstudio.feature.editor.VoiceRecordUiState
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
import com.clipstudio.feature.spark.SparkScreen
import com.clipstudio.feature.spark.SparkScreenContent
import com.clipstudio.feature.spark.SparkUiState
import com.clipstudio.feature.spark.SparkViewModel
import com.clipstudio.navigation.ClipStudioBackStackController
import com.clipstudio.navigation.TopLevelDestination
import com.clipstudio.navigation.computeStudioPaneDirective
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier4RealWorldScenariosTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var container: E2eStudioContainer

  @Before
  fun setUp() {
    val ctx = E2eTestEnv.acquireStableAppContext()
    E2eTestEnv.resetAll(ctx)
    container = E2eStudioContainer(ctx)
  }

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

  private fun createVoiceRecordVm(): VoiceRecordViewModel = VoiceRecordViewModel(
    clipRepository = container.clipRepository,
    creatorCloneStore = container.creatorCloneStore,
    settingsRepository = container.settingsRepository,
    voiceRecorder = container.voiceRecorder,
    ttsEngine = container.ttsEngine,
    audioGenEngine = container.audioGenHarness,
    harnessRegistry = container.harnessRegistry,
  )

  private fun createEditorVm(): EditorViewModel = EditorViewModel(
    clipRepository = container.clipRepository,
    creatorCloneStore = container.creatorCloneStore,
    settingsRepository = container.settingsRepository,
    playerController = container.playerController,
    filmstripExtractor = container.filmstripExtractor,
    renderScheduler = container.renderScheduler,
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

  private fun assertExportModalNonOverlapping(viewportWidthDp: Int, viewportHeightDp: Int) {
    assertTrue(
      "Story 2 (FP-31): editor_floating_toolbar must not exist",
      composeRule.onAllNodesWithTag("editor_floating_toolbar").fetchSemanticsNodes().isEmpty(),
    )
    if (viewportWidthDp < 840) {
      assertTrue(
        "Floating Kyant0 Liquid Glass dock must be hidden on Editor sub-screen (<840dp)",
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isEmpty(),
      )
      listOf("Library", "Clones", "Spark", "Render", "Settings").forEach { label ->
        assertTrue(
          "Bottom nav item '$label' must not exist on Editor sub-screen",
          composeRule.onAllNodes(hasText(label) and isSelectable()).fetchSemanticsNodes().isEmpty(),
        )
      }
    }
    assertTrue(
      "Export sheet must render inside Material 3 ModalBottomSheet (editor_export_modal_sheet)",
      composeRule.onAllNodesWithTag("editor_export_modal_sheet").fetchSemanticsNodes().isNotEmpty(),
    )

    val startRender = composeRule.onNodeWithTag("confirm_enqueue_render_button")
      .assertIsDisplayed()
      .assertIsEnabled()
      .assertHasClickAction()
      .assertHeightIsAtLeast(48.dp)

    val cancelMatcher = hasTestTag("editor_export_cancel_button") or (hasText("Cancel") and hasClickAction())
    val cancelNodes = composeRule.onAllNodes(cancelMatcher).fetchSemanticsNodes()
    assertTrue("Cancel button must exist in Export ModalBottomSheet", cancelNodes.isNotEmpty())
    val cancelNode = composeRule.onAllNodes(cancelMatcher)[0]
      .assertIsDisplayed()
      .assertIsEnabled()
      .assertHasClickAction()
      .assertHeightIsAtLeast(48.dp)

    val density = composeRule.density
    val startRect = startRender.fetchSemanticsNode().windowDpRect(density)
    val cancelRect = cancelNode.fetchSemanticsNode().windowDpRect(density)
    assertFalse("Start Render ($startRect) overlapped Cancel ($cancelRect)", dpRectsOverlap(startRect, cancelRect))

    listOf(startRect, cancelRect).forEach { rect ->
      assertTrue("Button clipped left: $rect", rect.left >= 0.dp)
      assertTrue("Button clipped top: $rect", rect.top >= 0.dp)
      assertTrue("Button clipped right past ${viewportWidthDp}dp: $rect", rect.right <= viewportWidthDp.dp + 1.dp)
      assertTrue("Button clipped bottom past ${viewportHeightDp}dp: $rect", rect.bottom <= viewportHeightDp.dp + 1.dp)
    }

    listOf("studio_liquid_glass_dock", "studio_liquid_glass_rail", "editor_floating_toolbar").forEach { tag ->
      composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().forEach { bar ->
        val barRect = bar.windowDpRect(density)
        assertFalse("Start Render overlapped $tag", dpRectsOverlap(startRect, barRect))
        assertFalse("Cancel overlapped $tag", dpRectsOverlap(cancelRect, barRect))
      }
    }
  }

  private fun assertNoHaze2OnClasspath() {
    assertFalse(
      "HARD BAN: Haze 2 must NOT be present",
      runCatching { Class.forName("dev.chrisbanes.haze.HazeState") }.isSuccess,
    )
  }

  // ---- T4-01: Cold-Start Creator Journey on 412x915dp Phone (0 Pre-Installed Models) ----

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun t4_01_coldStartCreatorJourneyOn412dpPhoneWithZeroModels() {
    assertNoHaze2OnClasspath()

    // 1. Cold-start MainActivity shell [M2_DESIGN]: Unified Home + 3-tab Kyant0 dock + top-right Settings gear + sub-screen hiding
    val settingsGearMatcher = (
      hasTestTag("home_settings_gear_button") or
        hasContentDescription("Settings", substring = true, ignoreCase = true)
      ) and hasClickAction()
    val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 5_000L, description = "Cold-start Unified Home renders with Kyant0 dock") {
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isNotEmpty()
      }
      assertTrue(
        "Cold start with 0 models must NOT claim 'Local Studio Ready' (FP-01)",
        composeRule.onAllNodesWithText("Local Studio Ready", substring = true, ignoreCase = true)
          .fetchSemanticsNodes()
          .isEmpty(),
      )
      assertTrue(
        "M2_DESIGN must delete legacy Models pill and FAB",
        composeRule.onAllNodesWithTag("library_model_badge").fetchSemanticsNodes().isEmpty() &&
          composeRule.onAllNodesWithTag("header_new_spark_button").fetchSemanticsNodes().isEmpty() &&
          composeRule.onAllNodesWithTag("library_spark_fab").fetchSemanticsNodes().isEmpty(),
      )
      assertTrue(
        "Unified Home must expose top-right Settings gear button",
        composeRule.onAllNodes(settingsGearMatcher).fetchSemanticsNodes().isNotEmpty(),
      )
      listOf("nav_tab_spark", "nav_tab_clones", "nav_tab_render").forEach { tag ->
        composeRule.onNodeWithTag(tag).assertIsDisplayed()
      }
      val density = composeRule.density
      val dockRect = composeRule.onNodeWithTag("studio_liquid_glass_dock").fetchSemanticsNode().windowDpRect(density)
      val sparkInputRect = composeRule.onNodeWithTag("spark_idea_input").assertIsDisplayed().fetchSemanticsNode().windowDpRect(density)
      assertFalse("Spark input ($sparkInputRect) overlapped Kyant0 dock ($dockRect)", dpRectsOverlap(sparkInputRect, dockRect))
      assertTrue("Spark input must clear dock top", sparkInputRect.bottom <= dockRect.top)

      // Open Settings via top-right gear -> ModelManager; Kyant0 dock must stay hidden on both sub-screens (<840dp)
      composeRule.onAllNodes(settingsGearMatcher)[0].performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "Settings sub-screen opens") {
        composeRule.onAllNodesWithTag("settings_open_model_manager").fetchSemanticsNodes().isNotEmpty()
      }
      assertTrue(
        "Kyant0 dock must be hidden on Settings sub-screen (<840dp)",
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isEmpty(),
      )
      composeRule.onNodeWithTag("settings_open_model_manager").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "ModelManager sub-screen opens") {
        composeRule.onAllNodes(
          hasText("AI Models") or hasText("Direct On-Device AI Models"),
        ).fetchSemanticsNodes().isNotEmpty()
      }
      assertTrue(
        "Kyant0 dock must be hidden on ModelManager sub-screen (<840dp)",
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isEmpty(),
      )
    } finally {
      runCatching { mainController.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }

    // 2. Seeded clips honesty check (FP-02)
    StudioSeedCatalog.starterClips().forEach { clip ->
      assertTrue(
        "Cold-start starter clip '${clip.id}' must be SCRIPTED/DRAFT when 0 WAV/video files exist",
        clip.status == ClipStatus.DRAFT || clip.status == ClipStatus.SCRIPTED,
      )
    }

    // 3. Settings update check (FP-04 monotonic comparison)
    assertFalse(AppUpdateManager.isNewerBuild("sha-e1ac66f", "e1ac66f"))
    assertFalse(AppUpdateManager.isNewerBuild("e1ac66f", ""))

    // 4. ModelManager storage check + Ditto Spaces button (FP-09, FP-10)
    E2eFixtures.registerModelsFreeDiskMb(container.context, 1_000L)
    val modelVm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = container.llmEngine,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )
    awaitFlowStatePumpingMain(modelVm.uiState) { it.models.isNotEmpty() }
    modelVm.downloadAllCoreModels()
    awaitFlowStatePumpingMain(modelVm.uiState) {
      it.message != null && (
        it.message!!.contains("storage", ignoreCase = true) ||
          it.message!!.contains("free", ignoreCase = true) ||
          it.message!!.contains("space", ignoreCase = true)
        )
    }
    val queuedCount = WorkManager.getInstance(container.context)
      .getWorkInfosByTag(ModelDownloadWorker.TAG_MODEL_DOWNLOAD)
      .get()
      .count { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
    assertEquals("Insufficient combined storage must block partial queuing (FP-09)", 0, queuedCount)

    // 5. CloneStudio cold-start Tab 1 -> Tab 2 flow (FP-13, FP-15, FP-16, FP-17, FP-19, FP-20)
    val cloneVm = createCloneStudioVm()
    val cloneInitial = awaitFlowStatePumpingMain(cloneVm.uiState) {
      it.bundleReadiness.containsKey(NeuralVoiceOption.MING_3_0)
    }
    assertEquals(NeuralVoiceOption.SYSTEM_TTS, cloneInitial.selectedVoiceEngine)

    val stagedWav = E2eFixtures.writeValidPcm16MonoWav(File(container.context.cacheDir, "cold_take.wav"))
    cloneVm.importVoiceWavUri(Uri.fromFile(stagedWav))
    awaitFlowStatePumpingMain(cloneVm.uiState) { !it.stagedVoiceWavPath.isNullOrBlank() }

    val sparkVm = SparkViewModel(
      llmEngine = container.llmEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )
    sparkVm.onIntent(SparkIntent.UpdateIdea("Cold start solar shuttle opens"))
    sparkVm.onIntent(SparkIntent.GenerateBeats)
    val generatedSpark = awaitFlowStatePumpingMain(sparkVm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }

    val coldClip = StudioSeedCatalog.starterClips().first()
    val completedStaticExport = RenderJob(
      id = "job_t4_01",
      clipId = coldClip.id,
      clipTitle = coldClip.title,
      status = RenderStatus.COMPLETED,
      progressPercent = 100,
      outputPath = File(container.context.filesDir, "exports/t4_01.mp4").apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray(1024) { 0x11 })
      }.absolutePath,
    )
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(coldClip)
      container.renderQueueRepository.upsertJob(completedStaticExport)
    }
    val renderVm = RenderQueueViewModel(
      renderQueueRepository = container.renderQueueRepository,
      clipRepository = container.clipRepository,
      settingsRepository = container.settingsRepository,
      renderScheduler = container.renderScheduler,
    )

    var stage by mutableStateOf(0)
    composeRule.setContent {
      E2eThemedSurface {
        when (stage) {
          0 -> ModelManagerScreen(onBack = {}, viewModel = modelVm)
          1 -> CloneStudioScreenContent(
            uiState = cloneVm.uiState.collectAsStateWithLifecycle().value,
            onSelectTab = cloneVm::selectTab,
            onOpenModelManager = {},
            onOpenSpark = {},
            onToggleRecordVoice = {},
            onTogglePauseRecord = {},
            onImportWav = {},
            onPlayAudioPath = {},
            onTranscriptChange = {},
            onSaveVoiceClone = cloneVm::saveVoiceClone,
            onClearVoiceClone = {},
            onSelectVoiceEngine = cloneVm::selectVoiceEngine,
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
          2 -> SparkScreenContent(
            uiState = generatedSpark.copy(isGeneratingBeats = true),
            onIntent = {},
            onOpenModelManager = {},
            onOpenPreview = {},
          )
          3 -> VoiceRecordScreenContent(
            uiState = VoiceRecordUiState(clip = coldClip, selectedBeatId = coldClip.beats.first().id),
            onBack = {},
          )
          4 -> EditorScreenContent(
            clipId = coldClip.id,
            uiState = EditorUiState(
              clip = coldClip,
              trimRange = coldClip.trimRange,
              hasUnsavedTrim = true,
              showExportSheet = true,
              avatarEnrolledOnDisk = false,
            ),
            onIntent = {},
            onNavigateBack = {},
            onOpenVoice = {},
            onOpenAvatar = {},
            onOpenBroll = {},
          )
          else -> RenderQueueScreen(onOpenClip = {}, viewModel = renderVm)
        }
      }
    }

    // ModelManager Ditto entry without adb push
    scrollUntilNodeExists(composeRule, hasText("Ditto", substring = true))
    assertTrue(composeRule.onAllNodesWithText("adb push", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())

    // CloneStudio Tab 1 pre-save Play Take & Tab 2 Ditto missing gate
    stage = 1
    composeRule.waitForIdle()
    scrollUntilNodeExists(composeRule, hasTestTag("clone_voice_play_staged_button"))
    composeRule.onNodeWithTag("clone_voice_play_staged_button").assertIsDisplayed().assertIsEnabled()
    cloneVm.saveVoiceClone()
    awaitFlowStatePumpingMain(cloneVm.uiState) { !it.isEnrollingVoice && it.cloneProfile.hasVoiceClone }
    composeRule.waitForIdle()
    assertTrue(
      composeRule.onAllNodesWithText("Voice Clone Ready", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    cloneVm.selectTab(CloneStudioTab.VIDEO)
    composeRule.waitForIdle()
    scrollUntilNodeExists(composeRule, hasTestTag("clone_video_enroll_button"))
    composeRule.onNodeWithTag("clone_video_enroll_button").assertIsNotEnabled()
    assertTrue(composeRule.onAllNodesWithText("export_ditto_litert.py", substring = true).fetchSemanticsNodes().isEmpty())
    scrollUntilNodeExists(composeRule, hasTestTag("clone_video_to_spark_button"))
    composeRule.onNodeWithTag("clone_video_to_spark_button").assertIsDisplayed()

    // Spark Template honesty (plain text or inline banner, zero fake tok/s)
    stage = 2
    composeRule.waitForIdle()
    assertTrue(
      "Spark fallback must clearly disclose template/offline drafting",
      composeRule.onAllNodes(
        hasText("Template", substring = true, ignoreCase = true) or
          hasText("Offline", substring = true, ignoreCase = true),
      ).fetchSemanticsNodes().isNotEmpty(),
    )
    assertTrue(composeRule.onAllNodesWithText("tok/s", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())

    // VoiceRecord forward CTA
    stage = 3
    composeRule.waitForIdle()
    scrollUntilNodeExists(composeRule, hasTestTag("voice_done_continue_button"))
    composeRule.onNodeWithTag("voice_done_continue_button").assertIsDisplayed()

    // Editor Export ModalBottomSheet non-overlap & pinned Save Trim
    stage = 4
    composeRule.waitForIdle()
    assertExportModalNonOverlapping(412, 915)
    assertTrue(composeRule.onAllNodesWithText("Ditto Enrolled", substring = true).fetchSemanticsNodes().isEmpty())

    // RenderQueue Watch / Save / Share
    stage = 5
    composeRule.waitForIdle()
    composeRule.waitUntil(5_000L) { renderVm.uiState.value.jobs.isNotEmpty() }
    scrollUntilNodeExists(composeRule, hasText("Watch MP4", substring = true), maxSwipes = 4)
    composeRule.onNodeWithText("Watch MP4", substring = true).assertIsDisplayed()
    composeRule.onNodeWithText("Save to Gallery", substring = true).assertIsDisplayed()
    composeRule.onNodeWithText("Share", substring = true).assertIsDisplayed()
  }

  // ---- T4-02: Full AI-Enabled Studio Production Journey on 412x915dp Phone ----

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun t4_02_fullAiEnabledStudioProductionJourneyOn412dpPhone() {
    val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<ClipStudioApplication>()
    Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    // Stage Qwen3, Ming-3.0, Ditto 6/6, and creator voice/portrait artifacts
    File(container.context.filesDir, "models/Qwen3-0.6B.litertlm").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04))
    }
    E2eFixtures.stageSparseBundle(container.context, ModelHarnessRegistry.BUNDLE_MING_TTS)
    E2eFixtures.stageDitto6Of6Weights(container.context)
    val voiceWav = E2eFixtures.stageCreatorVoiceEnrollment(container.context)
    val portraitPng = E2eFixtures.stageCreatorAvatarEnrollment(container.context)

    val readyLlm = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(
        isReady = true,
        activeModelId = ModelHarnessRegistry.BUNDLE_QWEN3_0_6B,
        activeModelName = "Qwen3 0.6B (Fast Rewriter)",
        backend = LlmBackend.GPU,
        mode = LlmEngineMode.LITERT_ON_DEVICE,
      ),
    )

    // 1. Verify bundle readiness + CloneStudio enrollment
    val modelVm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = readyLlm,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )
    modelVm.refreshBundleStatuses()
    val modelState = awaitFlowStatePumpingMain(modelVm.uiState) { state ->
      state.modalityBundles.any { it.first.id == ModelHarnessRegistry.BUNDLE_MING_TTS && it.second.ready } &&
        state.modalityBundles.any { it.first.id == ModelHarnessRegistry.BUNDLE_DITTO_LITERT && it.second.ready }
    }
    assertTrue(modelState.modalityBundles.first { it.first.id == ModelHarnessRegistry.BUNDLE_MING_TTS }.second.ready)
    assertTrue(modelState.modalityBundles.first { it.first.id == ModelHarnessRegistry.BUNDLE_DITTO_LITERT }.second.ready)

    runSuspendingPumpingMain {
      container.creatorCloneStore.saveVoiceClone(
        refWavPath = voiceWav.absolutePath,
        speakerBinPath = File(voiceWav.parentFile, "speaker_xvec.bin").absolutePath,
        transcript = "Creator enrolled speech sample.",
        durationMs = 1_600L,
        usesNeuralEncoder = false,
      )
      container.creatorCloneStore.saveAvatarClone(
        portraitPngPath = portraitPng.absolutePath,
        fRefPath = File(portraitPng.parentFile, "f_ref.bin").absolutePath,
        mRefPath = File(portraitPng.parentFile, "m_ref.bin").absolutePath,
        cRefPath = File(portraitPng.parentFile, "c_ref.bin").absolutePath,
        faceDetected = true,
      )
    }

    // 2. Spark generate & rewrite -> Voice Booth synthesize/attach 4 WAVs -> Editor preserves WAVs
    val sparkVm = SparkViewModel(
      llmEngine = readyLlm,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )
    sparkVm.onIntent(SparkIntent.UpdateIdea("Solar microgrids power downtown transit depots"))
    sparkVm.onIntent(SparkIntent.GenerateBeats)
    val sparkBeats = awaitFlowStatePumpingMain(sparkVm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }
    sparkVm.onIntent(SparkIntent.RewriteBeat(sparkBeats.beats.first().id, RewriteTone.PUNCHIER))
    awaitFlowStatePumpingMain(sparkVm.uiState) {
      it.rewritingBeatIds.isEmpty() && it.queuedRewriteBeatIds.isEmpty() && it.beats.first().narration.startsWith("Rewritten")
    }

    var navigatedClipId: String? = null
    composeRule.setContent {
      LaunchedEffect(sparkVm) {
        sparkVm.effects.collect { eff ->
          if (eff is SparkEffect.NavigateToVoice) navigatedClipId = eff.clipId
        }
      }
    }
    sparkVm.onIntent(SparkIntent.SaveAndRecordVoice)
    pumpMainUntil(timeoutMs = 5_000L, description = "Spark saves clip") { navigatedClipId != null }
    val clipId = navigatedClipId!!

    val voiceVm = createVoiceRecordVm()
    voiceVm.bind(clipId)
    val boundVoice = awaitFlowStatePumpingMain(voiceVm.uiState) {
      it.clip?.id == clipId && it.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true
    }

    val mingDir = E2eFixtures.stageSyntheticMingHostDir(File(container.context.cacheDir, "ming_t4_02"))
    MingEngine(
      dir = mingDir,
      placement = Placement.parse(Placement.GPU_D16),
      decoderThread = true,
      graphFactory = E2eFixtures.createSyntheticMingGraphFactory(),
    ).use { engine ->
      boundVoice.clip!!.beats.forEachIndexed { idx, beat ->
        val pcm = engine.synthesizeToPcm(text = beat.narration, languageId = "en")
        val wavFile = File(container.context.filesDir, "voiceovers/${clipId}_beat_${idx}.wav")
        PcmAudioResampler.writePcm16MonoWav(wavFile, 44_100, pcm)
        runSuspendingPumpingMain {
          container.clipRepository.attachBeatVoiceover(clipId, beat.id, wavFile.absolutePath)
        }
      }
    }

    // 3. AvatarPreview audio + advancing activeWordIndex teleprompter (FP-27)
    val jvmDittoHarness = object : DittoAvatarHarness {
      private val _state = MutableStateFlow(VideoAvatarHarnessState())
      override val state: StateFlow<VideoAvatarHarnessState> = _state.asStateFlow()
      override suspend fun inspectSubgraphs(): List<DittoSubgraphStatus> = container.dittoHarness.inspectSubgraphs()
      override suspend fun enrollPortrait(
        croppedPortraitRgba256: Bitmap,
        profileId: String,
        accelerator: AvatarAccelerator,
      ): Result<AvatarEnrollmentProfile> = Result.success(
        AvatarEnrollmentProfile(
          profileId = profileId,
          fRefPath = File(portraitPng.parentFile, "f_ref.bin").absolutePath,
          mRefPath = File(portraitPng.parentFile, "m_ref.bin").absolutePath,
          cRefPath = File(portraitPng.parentFile, "c_ref.bin").absolutePath,
          portraitPngPath = portraitPng.absolutePath,
        ),
      )

      override suspend fun loadRuntimeSubgraphs(accelerator: AvatarAccelerator): Result<Unit> {
        val loadedSubgraphs = inspectSubgraphs().map { s ->
          s.copy(loaded = true, activeAccelerator = accelerator)
        }
        _state.update { it.copy(isRuntimeLoaded = true, subgraphs = loadedSubgraphs) }
        return Result.success(Unit)
      }

      override suspend fun driveAudioWindow(
        pcm16kWindow6400: FloatArray,
        profile: AvatarEnrollmentProfile,
      ): Result<Bitmap> = Result.success(Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888))

      override suspend fun unloadRuntime() {
        _state.update { it.copy(isRuntimeLoaded = false) }
      }
    }

    val avatarVm = AvatarPreviewViewModel(
      appContext = container.context,
      clipRepository = container.clipRepository,
      creatorCloneStore = container.creatorCloneStore,
      avatarPipeline = container.lipSyncPipeline,
      ttsEngine = container.ttsEngine,
      dittoHarness = jvmDittoHarness,
      harnessRegistry = container.harnessRegistry,
      memoryOrchestrator = container.memoryOrchestrator,
    )
    avatarVm.bind(clipId)
    awaitFlowStatePumpingMain(avatarVm.uiState) {
      it.clip?.voicedBeatCount == 4 && it.enrolledProfile != null && it.scriptWords.size >= 3
    }
    avatarVm.driveFromBeatAudio()
    val driven = awaitFlowStatePumpingMain(avatarVm.uiState, timeoutMs = 10_000L) {
      it.dittoDrivenBitmap != null && it.activeWordIndex > 0
    }
    assertTrue("Story 2 (FP-27): Ditto playback must advance activeWordIndex", driven.activeWordIndex > 0)

    // 4. Editor speed + overlay + trim persistence
    val editorVm = createEditorVm()
    editorVm.onIntent(EditorIntent.BindClip(clipId))
    awaitFlowStatePumpingMain(editorVm.uiState) { it.voicedBeatCount == 4 }
    editorVm.onIntent(EditorIntent.SetPlaybackSpeed(1.25f))
    runSuspendingPumpingMain { container.clipRepository.toggleOverlay(clipId, "overlay-ticker-metro") }
    editorVm.onIntent(EditorIntent.UpdateTrimRange(1_000L, 18_000L, recordUndo = true))
    editorVm.onIntent(EditorIntent.CommitTrimRange)
    awaitFlowStatePumpingMain(editorVm.uiState) { !it.hasUnsavedTrim }

    // 5. Export ModalBottomSheet inside full ClipStudioAppShell -> Render -> FileProvider + Library RENDERED
    val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 5_000L, description = "MainActivity starter clip card loads") {
        scrollUntilNodeExists(composeRule, hasTestTag("clip_card_clip-metro-solar"), maxSwipes = 6)
        composeRule.onAllNodesWithTag("clip_card_clip-metro-solar").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("clip_card_clip-metro-solar").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "MainActivity Editor opens") {
        composeRule.onAllNodesWithTag("editor_export_button").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("editor_export_button").performClick()
      composeRule.waitForIdle()
      pumpMainUntil(timeoutMs = 5_000L, description = "Export ModalBottomSheet appears") {
        composeRule.onAllNodesWithTag("confirm_enqueue_render_button").fetchSemanticsNodes().isNotEmpty()
      }
      assertExportModalNonOverlapping(412, 915)
      composeRule.onNodeWithTag("confirm_enqueue_render_button").performClick()
      composeRule.waitForIdle()
    } finally {
      runCatching { mainController.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }

    val outFile = File(container.context.filesDir, "exports/t4_02_prod.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(ByteArray(4096) { 0x3A })
    }
    runSuspendingPumpingMain {
      val job = container.renderScheduler.enqueueRender(
        clipId = clipId,
        clipTitle = "Solar Microgrids",
        resolution = ExportResolution.HD_1080_VERTICAL,
        frameRate = ExportFrameRate.FPS_30,
        burnInLowerThird = true,
      )
      container.renderQueueRepository.updateJobState(job.id, RenderStatus.COMPLETED, 100, outputPath = outFile.absolutePath)
      container.clipRepository.markClipRendered(clipId)
    }
    val shareUri = FileProvider.getUriForFile(container.context, "${container.context.packageName}.fileprovider", outFile)
    assertEquals("content", shareUri.scheme)
    val finalClip = runSuspendingPumpingMain { container.clipRepository.getClip(clipId) }!!
    assertEquals(ClipStatus.RENDERED, finalClip.status)
  }

  // ---- T4-03: Compact Accessibility Stress Journey (360x780dp, fontScale = 1.5f, REDUCED) ----

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w360dp-h780dp-420dpi")
  fun t4_03_compactAccessibilityStressJourney360dpFontScale15ReducedMotion() {
    val clip = StudioSeedCatalog.starterClips().first()
    val crop = E2eFixtures.createValidPortraitBitmap(256, 256)
    val profile = AvatarEnrollmentProfile(
      profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      fRefPath = "/tmp/f_ref.bin",
      mRefPath = "/tmp/m_ref.bin",
      cRefPath = "/tmp/c_ref.bin",
      portraitPngPath = "/tmp/cropped_256.png",
    )

    // 1. Verify Kyant0 dock clearance inside MainActivity at 360x780dp
    val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 5_000L, description = "Compact 360dp Home renders dock") {
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isNotEmpty()
      }
      val density = composeRule.density
      val dockRect = composeRule.onNodeWithTag("studio_liquid_glass_dock").fetchSemanticsNode().windowDpRect(density)
      assertTrue("360dp dock clipped past 360dp: $dockRect", dockRect.right <= 360.dp + 1.dp)
      composeRule.onAllNodesWithTag("library_spark_fab").fetchSemanticsNodes().firstOrNull()?.let { fab ->
        val fabRect = fab.windowDpRect(density)
        assertFalse("360dp FAB ($fabRect) overlapped dock ($dockRect)", dpRectsOverlap(fabRect, dockRect))
        assertTrue("360dp FAB bottom must clear dock top", fabRect.bottom <= dockRect.top)
      }
      composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().firstOrNull()?.let { input ->
        val inputRect = input.windowDpRect(density)
        assertFalse("360dp Spark input ($inputRect) overlapped dock ($dockRect)", dpRectsOverlap(inputRect, dockRect))
      }
    } finally {
      runCatching { mainController.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }

    // 2. Drive primary screens at 360dp @ fontScale=1.5f + MotionPreference.REDUCED
    val settingsVm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())
    var screenIndex by mutableStateOf(0)
    var motionTokens: StudioMotionTokens? = null

    composeRule.setContent {
      E2eThemedSurface(fontScale = 1.5f, motionPreference = MotionPreference.REDUCED) {
        motionTokens = LocalStudioMotion.current
        when (screenIndex) {
          0 -> VoiceRecordScreenContent(
            uiState = VoiceRecordUiState(
              clip = clip,
              selectedBeatId = clip.beats.first().id,
              selectedVoice = NeuralVoiceOption.SYSTEM_TTS,
            ),
            onBack = {},
          )
          1 -> CloneStudioScreenContent(
            uiState = CloneStudioUiState(selectedTab = CloneStudioTab.VOICE),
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
          2 -> SparkScreenContent(
            uiState = SparkUiState(
              draftClipId = clip.id,
              ideaInput = clip.ideaPrompt,
              deskTag = "CLIMATE",
              clipTitle = clip.title,
              beats = clip.beats,
            ),
            onIntent = {},
            onOpenModelManager = {},
            onOpenPreview = {},
          )
          3 -> AvatarPreviewScreenContent(
            uiState = AvatarPreviewUiState(
              clip = clip,
              enrolledCropBitmap = crop,
              enrolledProfile = profile,
              scriptWords = listOf("Every", "downtown", "commuter", "train", "runs", "on", "solar"),
            ),
            onBack = {},
          )
          4 -> SettingsScreen(onOpenModelManager = {}, viewModel = settingsVm)
          else -> EditorScreenContent(
            clipId = clip.id,
            uiState = EditorUiState(
              clip = clip,
              trimRange = TrimRange(1_000L, 18_000L),
              hasUnsavedTrim = true,
              showExportSheet = true,
              selectedBeatId = clip.beats.first().id,
            ),
            onIntent = {},
            onNavigateBack = {},
            onOpenVoice = {},
            onOpenAvatar = {},
            onOpenBroll = {},
          )
        }
      }
    }

    composeRule.waitForIdle()
    assertEquals(0, (motionTokens!!.spatialSpec<Float>() as androidx.compose.animation.core.TweenSpec<Float>).durationMillis)
    assertEquals(0, (motionTokens!!.effectsSpec<Float>() as androidx.compose.animation.core.TweenSpec<Float>).durationMillis)

    // VoiceRecordScreen @ 360dp fontScale=1.5f
    scrollUntilNodeExists(composeRule, hasTestTag("voice_enroll_reference_button"))
    val voiceRects = (0..2).map { i ->
      composeRule.onNodeWithTag("voice_neural_option_$i")
        .assertIsDisplayed()
        .assertHeightIsAtLeast(48.dp)
        .getUnclippedBoundsInRoot()
    }
    voiceRects.forEach { assertTrue("Voice option clipped past 360dp: $it", it.right <= 360.dp) }
    for (i in voiceRects.indices) for (j in i + 1 until voiceRects.size) {
      assertFalse("Voice options overlapped", dpRectsOverlap(voiceRects[i], voiceRects[j]))
    }
    assertTrue(composeRule.onAllNodesWithText("Open Clone Studio").fetchSemanticsNodes().isEmpty())

    // CloneStudioScreen @ 360dp fontScale=1.5f
    screenIndex = 1
    composeRule.waitForIdle()
    val tab0Nodes = composeRule.onAllNodes((hasTestTag("clone_studio_tab_0") or hasText("Voice")) and hasClickAction())
    val tab1Nodes = composeRule.onAllNodes((hasTestTag("clone_studio_tab_1") or hasText("Avatar")) and hasClickAction())
    val tab0 = tab0Nodes[0].assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
    val tab1 = tab1Nodes[0].assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
    assertFalse("CloneStudio tabs overlapped", dpRectsOverlap(tab0, tab1))
    assertTrue("CloneStudio tab 1 clipped past 360dp: $tab1", tab1.right <= 360.dp)

    // SparkScreen @ 360dp fontScale=1.5f
    screenIndex = 2
    composeRule.waitForIdle()
    val generateRect = composeRule.onNodeWithTag("spark_generate_button").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertTrue("Spark generate CTA clipped past 360dp: $generateRect", generateRect.right <= 360.dp)
    scrollUntilNodeExists(composeRule, hasTestTag("spark_beat_drag_handle_0"))
    composeRule.onNodeWithTag("spark_beat_drag_handle_0", useUnmergedTree = true)
      .assertWidthIsAtLeast(48.dp)
      .assertHeightIsAtLeast(48.dp)
    scrollUntilNodeExists(composeRule, hasTestTag("rewrite_beat_0_more_formal"))
    val formalRect = composeRule.onNodeWithTag("rewrite_beat_0_more_formal").assertIsDisplayed().getUnclippedBoundsInRoot()
    val shorterRect = composeRule.onNodeWithTag("rewrite_beat_0_shorter").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertTrue("More formal clipped past 360dp: $formalRect", formalRect.right <= 360.dp)
    assertTrue("Shorter clipped past 360dp: $shorterRect", shorterRect.right <= 360.dp)
    assertFalse("Rewrite controls overlapped", dpRectsOverlap(formalRect, shorterRect))

    // AvatarPreviewScreen teleprompter non-overlap
    screenIndex = 3
    composeRule.waitForIdle()
    val portraitRect = composeRule
      .onNodeWithTag("avatar_portrait_stage", useUnmergedTree = true)
      .let {
        if (composeRule.onAllNodesWithTag("avatar_portrait_stage").fetchSemanticsNodes().isNotEmpty()) {
          it.getUnclippedBoundsInRoot()
        } else {
          composeRule.onNode(
            androidx.compose.ui.test.hasContentDescription("Cropped 256x256 portrait for Ditto enrollment"),
          ).getUnclippedBoundsInRoot()
        }
      }
    val teleprompterRect = composeRule.onNodeWithText("Every downtown commuter", substring = true).getUnclippedBoundsInRoot()
    assertTrue("Teleprompter must sit below portrait", teleprompterRect.top >= portraitRect.bottom)

    // SettingsScreen @ 360dp fontScale=1.5f
    screenIndex = 4
    composeRule.waitForIdle()
    scrollUntilNodeExists(composeRule, hasTestTag("settings_fps_1"))
    val fps0 = composeRule.onNodeWithTag("settings_fps_0").getUnclippedBoundsInRoot()
    val fps1 = composeRule.onNodeWithTag("settings_fps_1").getUnclippedBoundsInRoot()
    assertFalse("Settings FPS buttons overlapped", dpRectsOverlap(fps0, fps1))
    assertTrue("Settings FPS 1 clipped past 360dp", fps1.right <= 360.dp)

    // EditorScreen + Export ModalBottomSheet @ 360dp fontScale=1.5f
    screenIndex = 5
    composeRule.waitForIdle()
    val playRect = composeRule.onNodeWithTag("editor_play_pause_button").getUnclippedBoundsInRoot()
    val speed0Rect = composeRule.onNodeWithTag("editor_speed_0").getUnclippedBoundsInRoot()
    val speed2Rect = composeRule.onNodeWithTag("editor_speed_2").getUnclippedBoundsInRoot()
    assertFalse("Editor play overlapped speed", dpRectsOverlap(playRect, speed0Rect))
    assertTrue("Editor speed clipped past 360dp: $speed2Rect", speed2Rect.right <= 360.dp)
    assertExportModalNonOverlapping(360, 780)
  }

  // ---- T4-04: Expanded Tablet (960x1200dp) Multi-Pane Creator Production Journey ----

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w960dp-h1200dp-320dpi")
  fun t4_04_expandedTablet960dpMultiPaneCreatorProductionJourney() {
    // 1. MainActivity >=840dp left 3-tab Kyant0 Liquid Glass Rail + Dual-pane Nav3
    val settingsGearMatcher = (
      hasTestTag("home_settings_gear_button") or
        hasContentDescription("Settings", substring = true, ignoreCase = true)
      ) and hasClickAction()
    val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 5_000L, description = "Tablet shell renders Kyant0 rail") {
        composeRule.onAllNodesWithTag("studio_liquid_glass_rail").fetchSemanticsNodes().isNotEmpty()
      }
      assertTrue(
        "Bottom dock must NOT render on 960dp tablet",
        composeRule.onAllNodesWithTag("studio_liquid_glass_dock").fetchSemanticsNodes().isEmpty(),
      )
      listOf("nav_tab_spark", "nav_tab_clones", "nav_tab_render").forEach { tag ->
        composeRule.onNodeWithTag(tag).assertIsDisplayed()
      }
      val density = composeRule.density
      val railRect = composeRule.onNodeWithTag("studio_liquid_glass_rail").fetchSemanticsNode().windowDpRect(density)
      val contentNode = composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().firstOrNull()
        ?: composeRule.onNodeWithTag("library_model_badge").fetchSemanticsNode()
      val contentRect = contentNode.windowDpRect(density)
      assertFalse("Rail ($railRect) overlapped main content ($contentRect)", dpRectsOverlap(railRect, contentRect))
      assertTrue("Rail right must sit left of main content", railRect.right <= contentRect.left)

      // Open Settings via top-right gear (M2_DESIGN) or rail -> side-by-side Settings + ModelManager without duplicate push
      val settingsTrigger = composeRule.onAllNodes(settingsGearMatcher).fetchSemanticsNodes()
      if (settingsTrigger.isNotEmpty()) {
        composeRule.onAllNodes(settingsGearMatcher)[0].performClick()
      } else {
        composeRule.onNodeWithTag("nav_tab_settings").performClick()
      }
      pumpMainUntil(timeoutMs = 5_000L, description = "Tablet Settings & ModelManager side-by-side") {
        composeRule.onAllNodesWithTag("settings_open_model_manager").fetchSemanticsNodes().isNotEmpty() &&
          composeRule.onAllNodesWithText("Direct On-Device AI Models").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("settings_open_model_manager").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("settings_direct_app_updates").assertIsDisplayed()
      composeRule.onNodeWithText("Direct On-Device AI Models").assertIsDisplayed()
      assertTrue(
        "Tablet Settings->ModelManager must not push duplicate back-navigable pane",
        composeRule.onAllNodes(hasContentDescription("Back to settings"))
          .fetchSemanticsNodes()
          .isEmpty(),
      )

      // Switch to Spark via rail -> SupportingPane Spark + SparkLivePreviewPane side-by-side
      composeRule.onNodeWithTag("nav_tab_spark").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "Tablet Spark & Preview side-by-side") {
        composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty() &&
          composeRule.onAllNodesWithTag("spark_live_preview_pane").fetchSemanticsNodes().isNotEmpty()
      }
    } finally {
      runCatching { mainController.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }

    // 2. Verify pane directive + tablet SparkLivePreviewPane CTA + CloneStudio 2-col + RenderQueue constrained width + Editor ModalBottomSheet
    val directive = computeStudioPaneDirective(
      base = PaneScaffoldDirective(
        maxHorizontalPartitions = 1,
        horizontalPartitionSpacerSize = 0.dp,
        maxVerticalPartitions = 2,
        verticalPartitionSpacerSize = 24.dp,
        defaultPanePreferredWidth = 360.dp,
        excludedBounds = emptyList(),
      ),
      isExpandedDesktopOrTablet = true,
      isMediumOrWider = true,
    )
    assertTrue(directive.maxHorizontalPartitions >= 2)
    assertEquals(1, directive.maxVerticalPartitions)

    val clip = StudioSeedCatalog.starterClips().first()
    val job = RenderJob(
      id = "job_tablet_1",
      clipId = clip.id,
      clipTitle = clip.title,
      status = RenderStatus.COMPLETED,
      progressPercent = 100,
      outputPath = File(container.context.filesDir, "exports/tablet.mp4").apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray(1024) { 0x05 })
      }.absolutePath,
    )
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
      container.renderQueueRepository.upsertJob(job)
    }
    val renderVm = RenderQueueViewModel(
      renderQueueRepository = container.renderQueueRepository,
      clipRepository = container.clipRepository,
      settingsRepository = container.settingsRepository,
      renderScheduler = container.renderScheduler,
    )

    var tabletStep by mutableStateOf(0)
    var continuedToVoice by mutableStateOf(false)
    composeRule.setContent {
      E2eThemedSurface {
        when (tabletStep) {
          0 -> SparkLivePreviewContent(
            uiState = SparkUiState(draftClipId = clip.id, beats = clip.beats, clipTitle = clip.title),
            onBack = null,
            onContinueToVoice = { continuedToVoice = true },
          )
          1 -> CloneStudioScreenContent(
            uiState = CloneStudioUiState(selectedTab = CloneStudioTab.VOICE),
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
          2 -> RenderQueueScreen(onOpenClip = {}, viewModel = renderVm)
          else -> EditorScreenContent(
            clipId = clip.id,
            uiState = EditorUiState(clip = clip, trimRange = clip.trimRange, showExportSheet = true),
            onIntent = {},
            onNavigateBack = {},
            onOpenVoice = {},
            onOpenAvatar = {},
            onOpenBroll = {},
          )
        }
      }
    }

    scrollUntilNodeExists(composeRule, hasText("Continue to Voice", substring = true))
    composeRule.onNodeWithText("Continue to Voice", substring = true).assertIsDisplayed().performClick()
    assertTrue(continuedToVoice)

    // Tablet CloneStudio renders Voice AND Video columns simultaneously (FP-35)
    tabletStep = 1
    composeRule.waitForIdle()
    assertTrue(
      "Story 2 (FP-35): Tablet CloneStudio must display Voice & Video columns side-by-side",
      composeRule.onAllNodesWithTag("clone_voice_record_button").fetchSemanticsNodes().isNotEmpty() &&
        composeRule.onAllNodesWithTag("clone_video_enroll_button").fetchSemanticsNodes().isNotEmpty(),
    )

    // Tablet RenderQueue cards should use balanced 2-col / max-width layout (<= 800dp)
    tabletStep = 2
    composeRule.waitForIdle()
    composeRule.waitUntil(5_000L) { renderVm.uiState.value.jobs.isNotEmpty() }
    val cardRect = composeRule.onNodeWithTag("render_job_${job.id}").getUnclippedBoundsInRoot()
    assertTrue(
      "Story 2 (FP-35): Tablet RenderQueue card width (${cardRect.right - cardRect.left}) should not stretch full 960dp",
      (cardRect.right - cardRect.left) <= 800.dp,
    )

    // Tablet Export ModalBottomSheet non-overlap
    tabletStep = 3
    composeRule.waitForIdle()
    assertExportModalNonOverlapping(960, 1200)
  }

  // ---- T4-05: Interruption, Tab-Switch & Back-Stack Data-Integrity Journey ----

  @Test
  fun t4_05_interruptionTabSwitchAndBackStackDataIntegrityJourney() {
    val sharedDraftStore = SparkDraftStore()
    var activeSparkVm: SparkViewModel? = null
    var editorVmHolder: EditorViewModel? = null
    var editorViewModelStore by mutableStateOf(ViewModelStore())
    var showEditorDiscardHarness by mutableStateOf(false)
    var navToVoiceId by mutableStateOf<String?>(null)
    var navToEditorId by mutableStateOf<String?>(null)

    composeRule.setContent {
      val backStack = rememberNavBackStack(StudioNavKey.Library)
      val navController = remember(backStack) { ClipStudioBackStackController(backStack) }
      E2eThemedSurface {
        if (!showEditorDiscardHarness) {
          Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth()) {
              TopLevelDestination.entries.forEach { dest ->
                Button(
                  onClick = { navController.switchTopLevel(dest.key) },
                  modifier = Modifier.testTag("t4_05_nav_${dest.name.lowercase()}"),
                ) {
                  Text(dest.label)
                }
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
                  entry<StudioNavKey.Library> {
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
                  entry<StudioNavKey.Spark> { key ->
                    val sparkVm = viewModel {
                      SparkViewModel(
                        llmEngine = container.llmEngine,
                        clipRepository = container.clipRepository,
                        savedStateHandle = SavedStateHandle(),
                        draftStore = sharedDraftStore,
                      )
                    }
                    activeSparkVm = sparkVm
                    LaunchedEffect(sparkVm) {
                      sparkVm.effects.collect { eff ->
                        when (eff) {
                          is SparkEffect.NavigateToVoice -> navToVoiceId = eff.clipId
                          is SparkEffect.NavigateToEditor -> navToEditorId = eff.clipId
                        }
                      }
                    }
                    SparkScreen(
                      initialIdea = key.initialIdea,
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
        } else {
          val owner = remember(editorViewModelStore) {
            object : ViewModelStoreOwner {
              override val viewModelStore: ViewModelStore = editorViewModelStore
            }
          }
          androidx.compose.runtime.CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            val edVm = viewModel(viewModelStoreOwner = owner) { createEditorVm() }
            editorVmHolder = edVm
            EditorScreen(
              clipId = navToVoiceId!!,
              onNavigateBack = {
                // Immediately destroy ViewModelStore on navigation back to test NonCancellable trim commit
                editorViewModelStore.clear()
              },
              onOpenVoice = {},
              onOpenAvatar = {},
              onOpenBroll = {},
              onOpenRenderQueue = {},
              viewModel = edVm,
            )
          }
        }
      }
    }

    // 1. Build Spark rundown & edit Beat 0
    composeRule.onNodeWithTag("t4_05_nav_spark").performClick()
    composeRule.waitUntil(5_000L) { activeSparkVm != null }
    activeSparkVm!!.onIntent(SparkIntent.UpdateIdea("Harbor solar ferry route launches"))
    activeSparkVm!!.onIntent(SparkIntent.GenerateBeats)
    val generated = awaitFlowStatePumpingMain(activeSparkVm!!.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }
    activeSparkVm!!.onIntent(SparkIntent.EditBeatHeadline(generated.beats.first().id, "Solar Ferry Launch"))
    awaitFlowStatePumpingMain(activeSparkVm!!.uiState) { it.beats.first().headline == "Solar Ferry Launch" }

    // 2. Tab switch interruptions -> Spark draft & beats survive
    composeRule.onNodeWithTag("t4_05_nav_clones").performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("clone_studio_screen").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithTag("t4_05_nav_settings").performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("settings_direct_app_updates").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithTag("t4_05_nav_spark").performClick()
    composeRule.waitUntil(5_000L) {
      composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty()
    }
    assertEquals("Solar Ferry Launch", activeSparkVm!!.uiState.value.beats.firstOrNull()?.headline)

    // 3. Continue to Voice -> attach 4 beat WAVs -> back to Spark -> Open Timeline
    activeSparkVm!!.onIntent(SparkIntent.SaveAndRecordVoice)
    pumpMainUntil(timeoutMs = 5_000L, description = "Spark saves & opens Voice") { navToVoiceId != null }
    val clipId = navToVoiceId!!

    val voiceVm = createVoiceRecordVm()
    voiceVm.bind(clipId)
    val boundVoice = awaitFlowStatePumpingMain(voiceVm.uiState) { it.clip?.beats?.size == 4 }
    val wavPaths = boundVoice.clip!!.beats.mapIndexed { idx, beat ->
      val wav = E2eFixtures.writeValidPcm16MonoWav(File(container.context.filesDir, "voiceovers/t4_05_$idx.wav"))
      runSuspendingPumpingMain { container.clipRepository.attachBeatVoiceover(clipId, beat.id, wav.absolutePath) }
      wav.absolutePath
    }

    activeSparkVm!!.onIntent(SparkIntent.SaveAndOpenEditor)
    pumpMainUntil(timeoutMs = 5_000L, description = "Spark opens Editor") { navToEditorId != null }
    val postReturnClip = runSuspendingPumpingMain { container.clipRepository.getClip(clipId) }!!
    assertEquals(wavPaths, postReturnClip.beats.map { it.voiceoverPath })
    assertEquals(ClipStatus.VOICED, postReturnClip.status)

    // 4. Editor Discard vs Save & Exit with immediate ViewModelStore.clear()
    showEditorDiscardHarness = true
    composeRule.waitUntil(5_000L) { editorVmHolder?.uiState?.value?.clip?.id == clipId }
    val originalTrim = editorVmHolder!!.uiState.value.trimRange

    // Test Discard preserves original trim
    editorVmHolder!!.onIntent(EditorIntent.UpdateTrimRange(1_500L, 19_000L, recordUndo = true))
    editorVmHolder!!.onIntent(EditorIntent.SetTrimHandleActive(false))
    awaitFlowStatePumpingMain(editorVmHolder!!.uiState) { it.hasUnsavedTrim && !it.isTrimHandleActive }
    composeRule.onNodeWithTag("editor_back_button").performClick()
    composeRule.waitUntil(5_000L) { composeRule.onAllNodesWithText("Discard").fetchSemanticsNodes().isNotEmpty() }
    composeRule.onNodeWithText("Discard").performClick()
    composeRule.waitForIdle()
    assertEquals(originalTrim, runSuspendingPumpingMain { container.clipRepository.getClip(clipId) }!!.trimRange)

    // Re-open with fresh ViewModelStore, edit trim, tap Save & Exit (which immediately clears ViewModelStore!)
    editorViewModelStore = ViewModelStore()
    composeRule.waitForIdle()
    composeRule.waitUntil(5_000L) { editorVmHolder?.uiState?.value?.clip?.id == clipId }
    editorVmHolder!!.onIntent(EditorIntent.UpdateTrimRange(1_500L, 19_000L, recordUndo = true))
    editorVmHolder!!.onIntent(EditorIntent.SetTrimHandleActive(false))
    awaitFlowStatePumpingMain(editorVmHolder!!.uiState) { it.hasUnsavedTrim && !it.isTrimHandleActive }

    composeRule.onNodeWithTag("editor_back_button").performClick()
    composeRule.waitUntil(5_000L) { composeRule.onAllNodesWithText("Save & Exit").fetchSemanticsNodes().isNotEmpty() }
    composeRule.onNodeWithText("Save & Exit").performClick()
    pumpMainUntil(timeoutMs = 3_000L, description = "NonCancellable trim commit persists after Save & Exit") {
      runSuspendingPumpingMain { container.clipRepository.getClip(clipId) }?.trimRange == TrimRange(1_500L, 19_000L)
    }

    val finalClip = runSuspendingPumpingMain { container.clipRepository.getClip(clipId) }!!
    assertEquals(TrimRange(1_500L, 19_000L), finalClip.trimRange)
    assertEquals(wavPaths, finalClip.beats.map { it.voiceoverPath })
  }

  // ---- T4-06: Storage Shortage, Cancellation & Corrupt Import Recovery Journey ----

  @Test
  fun t4_06_storageShortageCancellationAndCorruptImportRecoveryJourney() {
    // 1. Insufficient disk blocks "Download All" cleanly without queuing partial jobs
    E2eFixtures.registerModelsFreeDiskMb(container.context, 1_200L)
    val loadedLlm = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(
        isReady = true,
        activeModelId = ModelHarnessRegistry.BUNDLE_QWEN3_0_6B,
        activeModelName = "Qwen3 0.6B",
        backend = LlmBackend.GPU,
        mode = LlmEngineMode.LITERT_ON_DEVICE,
      ),
    )
    val modelVm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = loadedLlm,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )

    awaitFlowStatePumpingMain(modelVm.uiState) { it.models.size == 4 }
    modelVm.downloadAllCoreModels()
    awaitFlowStatePumpingMain(modelVm.uiState) {
      it.message != null && (
        it.message!!.contains("storage", ignoreCase = true) ||
          it.message!!.contains("free", ignoreCase = true) ||
          it.message!!.contains("space", ignoreCase = true)
        )
    }
    val wm = WorkManager.getInstance(container.context)
    assertTrue(
      wm.getWorkInfosByTag(ModelDownloadWorker.TAG_MODEL_DOWNLOAD).get()
        .none { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING },
    )

    // 2. Restore free disk space, start Ming bundle download, then cancel cleanly
    E2eFixtures.registerModelsFreeDiskMb(container.context, 8_192L)
    val mingSpec = container.harnessRegistry.findBundle(ModelHarnessRegistry.BUNDLE_MING_TTS)!!
    modelVm.downloadBundle(mingSpec)
    pumpMainUntil { wm.getWorkInfosByTag("bundle_${mingSpec.id}").get().isNotEmpty() }
    container.modelDownloadManager.cancelBundleDownload(mingSpec.id)
    pumpMainUntil {
      val infos = wm.getWorkInfosByTag("bundle_${mingSpec.id}").get()
      infos.isNotEmpty() && infos.all { it.state == WorkInfo.State.CANCELLED }
    }

    // 3. Corrupt non-.litertlm import rejected cleanly
    val corruptImport = File(container.context.cacheDir, "bad_weights.txt").apply {
      writeText("NOT_A_LITERTLM_MODEL")
    }
    modelVm.importLocalWeights(Uri.fromFile(corruptImport))
    val afterBadImport = awaitFlowStatePumpingMain(modelVm.uiState) {
      it.message != null && !it.message!!.contains("Importing", ignoreCase = true)
    }
    assertFalse(afterBadImport.models.any { it.id.startsWith("custom_") })

    // 4. Switch backend while loaded -> surfaces reload prompt, then unload & recover in Spark template mode
    composeRule.setContent {
      E2eThemedSurface {
        ModelManagerScreen(onBack = {}, viewModel = modelVm)
      }
    }
    modelVm.selectBackend(LlmBackend.CPU)
    scrollUntilNodeExists(composeRule, hasText("Reload", substring = true, ignoreCase = true), maxSwipes = 6)
    composeRule.onNodeWithText("Reload", substring = true, ignoreCase = true).assertIsDisplayed()

    modelVm.unloadEngine()
    awaitFlowStatePumpingMain(modelVm.uiState) { !it.engineState.isReady }

    val sparkVm = SparkViewModel(
      llmEngine = loadedLlm,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )
    sparkVm.onIntent(SparkIntent.UpdateIdea("Transit grid fallback recovery"))
    sparkVm.onIntent(SparkIntent.GenerateBeats)
    val recovered = awaitFlowStatePumpingMain(sparkVm.uiState, timeoutMs = 10_000L) {
      !it.isGeneratingBeats && it.beats.size == 4
    }
    assertEquals(4, recovered.beats.size)
  }

  // ---- T4-07: Headless AppFunction -> B-Roll/Overlays -> Captions Toggle -> Export Share Journey ----

  @Test
  fun t4_07_headlessAppFunctionToBrollOverlaysCaptionsOffToExportShareJourney() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = container.llmEngine
      clipRepository = container.clipRepository
    }
    val created = runSuspendingPumpingMain {
      service.createSparkFromIdea(CreateSparkParams("Metro night lines switch to solar grid", "CLIMATE"))
    }
    val clipId = created.clipId

    // Attach B-roll video & enable TICKER + STAT_CARD overlays
    val brollVm = BrollLibraryViewModel(container.clipRepository)
    brollVm.bind(clipId)
    awaitFlowStatePumpingMain(brollVm.uiState) { it.clip?.id == clipId }
    val brollMp4 = File(container.context.cacheDir, "t4_07_broll.mp4").apply {
      writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18))
    }
    brollVm.attachCapturedFile(brollMp4)
    brollVm.toggleOverlay("overlay-ticker-metro")
    brollVm.toggleOverlay("overlay-stat-callout")
    awaitFlowStatePumpingMain(brollVm.uiState) { state ->
      val c = state.clip
      c != null &&
        c.sourceVideoUri == Uri.fromFile(brollMp4).toString() &&
        "overlay-ticker-metro" in c.attachedOverlayIds &&
        "overlay-stat-callout" in c.attachedOverlayIds
    }

    // Disable autoCaptionsEnabled in Settings -> verify LowerThirdBitmapOverlay respects toggle
    val settingsVm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())
    settingsVm.setAutoCaptions(false)
    awaitFlowStatePumpingMain(settingsVm.settings) { !it.autoCaptionsEnabled }

    val clip = runSuspendingPumpingMain { container.clipRepository.getClip(clipId) }!!
    val primaryCtor = LowerThirdBitmapOverlay::class.constructors.first()
    val captionParam = primaryCtor.parameters.firstOrNull { param ->
      param.name?.contains("caption", ignoreCase = true) == true && param.type.classifier == Boolean::class
    }
    assertNotNull(
      "Story 2 (FP-06): LowerThirdBitmapOverlay must support autoCaptions toggle",
      captionParam,
    )
    val paramsByName = primaryCtor.parameters.associateBy { it.name }
    val baseArgs = mapOf(
      paramsByName.getValue("deskTag") to clip.deskTag,
      paramsByName.getValue("clipTitle") to clip.title,
      paramsByName.getValue("beats") to clip.beats,
      paramsByName.getValue("trimStartMs") to 0L,
    )
    val onOverlay = primaryCtor.callBy(baseArgs + (captionParam!! to true))
    val offOverlay = primaryCtor.callBy(baseArgs + (captionParam to false))
    assertFalse(onOverlay.getBitmap(1_000_000L).sameAs(offOverlay.getBitmap(1_000_000L)))
    onOverlay.release()
    offOverlay.release()

    // Enqueue render from EditorViewModel, complete export under filesDir/exports/, verify FileProvider + Library + RenderQueue
    val editorVm = createEditorVm()
    editorVm.onIntent(EditorIntent.BindClip(clipId))
    awaitFlowStatePumpingMain(editorVm.uiState) { it.clip?.id == clipId && it.hasSourceVideo }
    editorVm.onIntent(EditorIntent.EnqueueRender)

    val jobs = runSuspendingPumpingMain {
      awaitCondition(timeoutMs = 5_000L) { container.renderQueueRepository.observeJobs().first().isNotEmpty() }
      container.renderQueueRepository.observeJobs().first()
    }
    val outFile = File(container.context.filesDir, "exports/t4_07_final.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(ByteArray(2048) { 0x4C })
    }
    runSuspendingPumpingMain {
      container.renderQueueRepository.updateJobState(jobs.first().id, RenderStatus.COMPLETED, 100, outputPath = outFile.absolutePath)
      container.clipRepository.markClipRendered(clipId)
    }

    val uri = FileProvider.getUriForFile(container.context, "${container.context.packageName}.fileprovider", outFile)
    assertEquals("content", uri.scheme)
    assertTrue(uri.toString().contains("exports/t4_07_final.mp4"))

    val renderVm = RenderQueueViewModel(
      renderQueueRepository = container.renderQueueRepository,
      clipRepository = container.clipRepository,
      settingsRepository = container.settingsRepository,
      renderScheduler = container.renderScheduler,
    )
    composeRule.setContent {
      E2eThemedSurface {
        RenderQueueScreen(onOpenClip = {}, viewModel = renderVm)
      }
    }
    composeRule.waitUntil(5_000L) { renderVm.uiState.value.jobs.isNotEmpty() }
    scrollUntilNodeExists(composeRule, hasText("Share", substring = true), maxSwipes = 4)
    composeRule.onNodeWithText("Watch MP4", substring = true).assertIsDisplayed()
    composeRule.onNodeWithText("Save to Gallery", substring = true).assertIsDisplayed()
    composeRule.onNodeWithText("Share", substring = true).assertIsDisplayed()
  }
}
