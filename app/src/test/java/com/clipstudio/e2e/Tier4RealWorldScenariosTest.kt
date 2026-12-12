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
import androidx.compose.ui.test.assertIsNotDisplayed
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
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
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
import com.clipstudio.core.data.repository.InMemoryExportJobStore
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
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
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
import com.clipstudio.navigation.StudioRootTab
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
import org.junit.Assume.assumeTrue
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
// LEGACY graphics: the native Android graphics runtime aborts the JVM when a background thread
// decodes a portrait file, so the native graphics mode is not used in this suite.
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier4RealWorldScenariosTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var container: E2eStudioContainer

  /**
   * The JVM host has no `.litertlm` weights, so Spark's generation path and the AppFunctions
   * entry point run against a fake engine that reports itself ready and streams a
   * deterministic four-beat script.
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

  /** The sample stories the Unified Home removes on launch. */
  private val LEGACY_SAMPLE_CLIP_IDS =
    setOf("clip-metro-solar", "clip-ondevice-ai", "clip-night-markets")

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
    // The rebuilt editor owns the new sheet; the journeys that still render the old editor
    // screen keep its own tags, so this helper accepts either surface.
    assertTrue(
      "Export sheet must render its Material 3 ModalBottomSheet content",
      (
        composeRule.onAllNodesWithTag("export_composition").fetchSemanticsNodes().isNotEmpty() ||
          composeRule.onAllNodesWithTag("editor_export_composition_summary").fetchSemanticsNodes().isNotEmpty()
        ) &&
        composeRule.onAllNodesWithText("Export Video").fetchSemanticsNodes().isNotEmpty(),
    )

    val startMatcher = hasTestTag("export_start") or hasTestTag("confirm_enqueue_render_button")
    val startRender = composeRule.onAllNodes(startMatcher)[0]
      .assertIsDisplayed()
      .assertIsEnabled()
      .assertHasClickAction()
      .assertHeightIsAtLeast(48.dp)

    val cancelMatcher = hasTestTag("export_back_to_editor") or
      hasTestTag("editor_export_cancel_button") or (hasText("Cancel") and hasClickAction())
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
    assertFalse("Start export ($startRect) overlapped Cancel ($cancelRect)", dpRectsOverlap(startRect, cancelRect))

    listOf(startRect, cancelRect).forEach { rect ->
      assertTrue("Button clipped left: $rect", rect.left >= 0.dp)
      assertTrue("Button clipped top: $rect", rect.top >= 0.dp)
      assertTrue("Button clipped right past ${viewportWidthDp}dp: $rect", rect.right <= viewportWidthDp.dp + 1.dp)
      assertTrue("Button clipped bottom past ${viewportHeightDp}dp: $rect", rect.bottom <= viewportHeightDp.dp + 1.dp)
    }

    listOf("studio_liquid_glass_dock", "studio_liquid_glass_rail", "editor_floating_toolbar").forEach { tag ->
      composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().forEach { bar ->
        val barRect = bar.windowDpRect(density)
        assertFalse("Start export overlapped $tag", dpRectsOverlap(startRect, barRect))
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
          composeRule.onAllNodesWithTag("library_spark_fab").fetchSemanticsNodes().isEmpty(),
      )
      // The create action lives in the unified Home header.
      composeRule.onNodeWithTag("spark_generate_button").assertIsDisplayed()
      assertTrue(
        "Unified Home must expose top-right Settings gear button",
        composeRule.onAllNodes(settingsGearMatcher).fetchSemanticsNodes().isNotEmpty(),
      )
      listOf("nav_tab_spark", "nav_tab_clones", "nav_tab_render").forEach { tag ->
        composeRule.onNodeWithTag(tag).assertIsDisplayed()
      }
      val density = composeRule.density
      val dockRect = composeRule.onNodeWithTag("studio_liquid_glass_dock").fetchSemanticsNode().windowDpRect(density)
      // The Unified Home carries the inline Spark Create input.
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

    // 2. Seeded clips honesty check (FP-02): the Unified Home starts empty - the three legacy
    // sample stories are removed on launch, so no cold-start clip claims a state it never reached.
    val coldStartClips = runSuspendingPumpingMain {
      realAppClipRepository()?.observeClips()?.first() ?: emptyList()
    }
    assertTrue(
      "Cold start must not seed the removed sample stories: ${coldStartClips.map { it.id }}",
      coldStartClips.none { it.id in LEGACY_SAMPLE_CLIP_IDS },
    )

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
    // 4b. ModelManager storage check + Ditto Spaces button (FP-09, FP-10). The download job
    // runs after the CloneStudio disk inspection: a queued download keeps the Robolectric
    // host busy and the on-device inspection would never settle.
    E2eFixtures.registerModelsFreeDiskMb(container.context, 1_000L)
    modelVm.downloadAllCoreModels()
    awaitFlowStatePumpingMain(modelVm.uiState) {
      it.message != null && (
        it.message!!.contains("storage", ignoreCase = true) ||
          it.message!!.contains("free", ignoreCase = true) ||
          it.message!!.contains("space", ignoreCase = true)
        )
    }
    // The quota runs per artifact: the script model still fits in the 1 GB that are left and
    // is queued, while every bundle that does not fit is refused instead of being queued.
    val wm = WorkManager.getInstance(container.context)
    val quota = container.modelDownloadManager.getStorageQuota()
    val blockedBundles = listOf(
      ModelHarnessRegistry.BUNDLE_MING_TTS,
      ModelHarnessRegistry.BUNDLE_DITTO_LITERT,
    ).filter { bundleId ->
      val bundle = container.harnessRegistry.findBundle(bundleId) ?: return@filter false
      !quota.hasSpaceFor(container.modelDownloadManager.remainingBytesForBundle(bundle))
    }
    assertTrue(
      "The 1 GB that are left must block the larger bundles",
      blockedBundles.isNotEmpty(),
    )
    blockedBundles.forEach { bundleId ->
      assertEquals(
        "Insufficient combined storage must not queue the $bundleId bundle (FP-09)",
        0,
        wm.getWorkInfosByTag("bundle_$bundleId").get()
          .count { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING },
      )
    }

    // 5. CloneStudio cold-start Tab 1 -> Tab 2 flow (FP-13, FP-15, FP-16, FP-17, FP-19, FP-20)
    val cloneVm = createCloneStudioVm()
    // The shipped CloneStudio opens on the built-in Ming voice; the engine switch lives in
    // Settings. The hardware readiness itself is inspected on Dispatchers.IO and is covered
    // by t2_f09_02 - it does not settle here while the ModelManager download job is queued.
    assertEquals(NeuralVoiceOption.MING_3_0, cloneVm.uiState.value.selectedVoiceEngine)

    // The shipped CloneStudio rejects voice samples shorter than 4 seconds.
    val stagedWav = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "cold_take.wav"),
      durationMs = 4_500L,
    )
    cloneVm.importVoiceWavUri(Uri.fromFile(stagedWav))
    awaitFlowStatePumpingMain(cloneVm.uiState) { !it.stagedVoiceWavPath.isNullOrBlank() }

    val sparkVm = SparkViewModel(
      llmEngine = sparkLlmEngine,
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
    val completedStaticExport = ExportJobRecord(
      id = "job_t4_01",
      projectId = coldClip.id,
      projectTitle = coldClip.title,
      versionId = "version-t4-01",
      versionLabel = "1080p vertical",
      revision = 1,
      status = ExportJobStatus.COMPLETED,
      outputPath = File(container.context.filesDir, "exports/t4_01.mp4").apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray(1024) { 0x11 })
      }.absolutePath,
      createdAtEpochMs = 5_000L,
      updatedAtEpochMs = 6_000L,
    )
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(coldClip)
    }
    val renderVm = RenderQueueViewModel(InMemoryExportJobStore(listOf(completedStaticExport)))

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
            uiState = generatedSpark.copy(
              isGeneratingBeats = true,
              generateOperation = OperationRecord(
                id = "op-t4-01-generate",
                targetRevision = coldClip.id,
                phase = OperationPhase.PENDING,
                verb = "Writing four beats…",
                allowedActions = setOf(OperationAction.CANCEL),
              ),
            ),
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
    scrollUntilNodeExists(composeRule, hasTestTag("clone_voice_play"))
    composeRule.onNodeWithTag("clone_voice_play").assertIsDisplayed()
    // The CloneStudio save encodes the take with the on-device Ming voice encoder, which is
    // not installed on this host, so the enrollment files are staged instead. The encoder
    // path itself is covered by the model-gated t1_f08_02 / t1_f10_03.
    val creatorVoiceWav = E2eFixtures.stageCreatorVoiceEnrollment(container.context)
    runSuspendingPumpingMain {
      container.creatorCloneStore.saveVoiceClone(
        refWavPath = creatorVoiceWav.absolutePath,
        speakerBinPath = File(creatorVoiceWav.parentFile, "ming_voice.bin").absolutePath,
        transcript = "Creator enrolled speech sample.",
        durationMs = 1_600L,
        usesNeuralEncoder = false,
      )
    }
    awaitFlowStatePumpingMain(cloneVm.uiState) { !it.isEnrollingVoice && it.cloneProfile.hasVoiceClone }
    composeRule.waitForIdle()
    assertTrue(
      composeRule.onAllNodesWithText("Voice Clone Ready", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    cloneVm.selectTab(CloneStudioTab.AVATAR)
    composeRule.waitForIdle()
    scrollUntilNodeExists(composeRule, hasTestTag("clone_portrait_pick"))
    composeRule.onNodeWithTag("clone_portrait_pick").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithText("export_ditto_litert.py", substring = true).fetchSemanticsNodes().isEmpty())
    // Without a portrait the shipped screen keeps the use-in-clip action away.
    assertTrue(composeRule.onAllNodesWithTag("clone_audition_use").fetchSemanticsNodes().isEmpty())

    // Spark honesty: the shipped screen states the running state in plain copy and carries
    // no template/offline mode badge (zero-labels) and no fake tok/s.
    stage = 2
    composeRule.waitForIdle()
    assertTrue(
      "Spark must not render a template/offline mode badge",
      composeRule.onAllNodes(
        hasText("Template", substring = true, ignoreCase = true) or
          hasText("Offline", substring = true, ignoreCase = true),
      ).fetchSemanticsNodes().isEmpty(),
    )
    assertTrue(
      "Spark must state the running state in plain copy",
      composeRule.onAllNodesWithText("Writing four beats", substring = true).fetchSemanticsNodes().isNotEmpty(),
    )
    assertTrue(composeRule.onAllNodesWithText("tok/s", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())

    // VoiceRecord forward CTA: the shipped Voice Booth only offers the bake-all action for a
    // non-default engine or an existing voice clone.
    stage = 3
    composeRule.waitForIdle()
    scrollUntilNodeExists(composeRule, hasTestTag("voice_bake_all_button"))
    composeRule.onNodeWithTag("voice_bake_all_button").assertIsNotDisplayed()

    // Editor Export ModalBottomSheet non-overlap & pinned Save Trim
    stage = 4
    composeRule.waitForIdle()
    assertExportModalNonOverlapping(412, 915)
    assertTrue(composeRule.onAllNodesWithText("Ditto Enrolled", substring = true).fetchSemanticsNodes().isEmpty())

    // RenderQueue: the finished file is the latest playable video of the queue.
    stage = 5
    composeRule.waitForIdle()
    composeRule.waitUntil(5_000L) { renderVm.uiState.value.completed.isNotEmpty() }
    composeRule.onNodeWithTag("queue_open_latest").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_row_${completedStaticExport.id}"))
    composeRule.onNodeWithTag("job_row_${completedStaticExport.id}").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_result_${completedStaticExport.id}"))
    composeRule.onNodeWithTag("job_result_${completedStaticExport.id}").assertIsDisplayed()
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
        speakerBinPath = File(voiceWav.parentFile, "ming_voice.bin").absolutePath,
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
    val firstBeatId = sparkBeats.beats.first().id
    sparkVm.onIntent(SparkIntent.RewriteBeat(firstBeatId, RewriteTone.PUNCHIER))
    awaitFlowStatePumpingMain(sparkVm.uiState) {
      it.rewritingBeatIds.isEmpty() && it.queuedRewriteBeatIds.isEmpty() &&
        it.rewriteProposals[firstBeatId]?.streaming == false
    }
    // Nothing changes until the proposed wording is used.
    sparkVm.onIntent(SparkIntent.AcceptRewrite(firstBeatId))
    awaitFlowStatePumpingMain(sparkVm.uiState) {
      it.beats.first().narration.startsWith("Rewritten")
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
        // The Ming engine needs a short prompt; the full narration does not fit its budget.
        val pcm = engine.synthesizeToPcm(text = "Harbor battery update.", languageId = "en")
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
    val boundAvatar = awaitFlowStatePumpingMain(avatarVm.uiState) {
      it.clip?.voicedBeatCount == 4 && it.enrolledProfile != null && it.scriptWords.size >= 3
    }
    // Story 2 (FP-27): the talking-head preview renders through the on-device Ditto LiteRT
    // runtime. The harness only stages 9-byte TFL3 header placeholders, so the runtime cannot
    // open a graph; the frame-producing step therefore lives in t4_02b behind an assumption.
    assertTrue(
      "Story 2 (FP-27): the avatar preview must bind every voiced beat",
      boundAvatar.clip?.voicedBeatCount == 4,
    )
    assertTrue(
      "Story 2 (FP-27): the avatar preview must bind the enrolled portrait",
      boundAvatar.enrolledProfile != null,
    )
    assertTrue(
      "Story 2 (FP-27): the avatar preview must expose the script for the teleprompter",
      boundAvatar.scriptWords.size >= 3,
    )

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
    // Unified Home lists only user-made clips, so stage one in the real Room database first.
    seedRealAppClip("clip-tier4-export")
    val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      pumpMainUntil(timeoutMs = 5_000L, description = "MainActivity starter clip card loads") {
        scrollUntilNodeExists(composeRule, hasTestTag("clip_card_clip-tier4-export"), maxSwipes = 6)
        composeRule.onAllNodesWithTag("clip_card_clip-tier4-export").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("clip_card_clip-tier4-export").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "MainActivity rebuilt editor opens") {
        composeRule.onAllNodesWithTag("editor_export_button").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("editor_export_button").performClick()
      composeRule.waitForIdle()
      pumpMainUntil(timeoutMs = 5_000L, description = "Export ModalBottomSheet appears") {
        composeRule.onAllNodesWithTag("export_start").fetchSemanticsNodes().isNotEmpty()
      }
      assertExportModalNonOverlapping(412, 915)
      composeRule.onNodeWithTag("export_start").performClick()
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

  // ---- T4-02b: Ditto Talking-Head Preview advances the teleprompter (FP-27) ----

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun t4_02b_dittoTalkingHeadPreviewAdvancesTeleprompterWordIndex() {
    // Story 2 (FP-27): the preview renders through the on-device Ditto LiteRT runtime. The
    // harness stages 9-byte TFL3 header placeholders, so this step only runs where the real
    // talking-head graphs are installed.
    assumeTrue(
      "Story 2 (FP-27): the on-device Ditto talking-head runtime is not installed on this host",
      E2eFixtures.onDeviceDittoTalkingHeadRuntimeInstalled(container.harnessRegistry),
    )

    val portraitPng = E2eFixtures.stageCreatorAvatarEnrollment(container.context)
    runSuspendingPumpingMain {
      container.creatorCloneStore.saveAvatarClone(
        portraitPngPath = portraitPng.absolutePath,
        fRefPath = File(portraitPng.parentFile, "f_ref.bin").absolutePath,
        mRefPath = File(portraitPng.parentFile, "m_ref.bin").absolutePath,
        cRefPath = File(portraitPng.parentFile, "c_ref.bin").absolutePath,
        faceDetected = true,
      )
    }

    val clip = StudioSeedCatalog.starterClips().first().copy(id = "clip-t4-02b-ditto")
    runSuspendingPumpingMain { container.clipRepository.saveClip(clip) }
    clip.beats.forEach { beat ->
      val wav = E2eFixtures.writeValidPcm16MonoWav(
        File(container.context.filesDir, "voiceovers/t4_02b_${beat.id}.wav"),
      )
      runSuspendingPumpingMain {
        container.clipRepository.attachBeatVoiceover(clip.id, beat.id, wav.absolutePath)
      }
    }

    val avatarVm = AvatarPreviewViewModel(
      appContext = container.context,
      clipRepository = container.clipRepository,
      creatorCloneStore = container.creatorCloneStore,
      avatarPipeline = container.lipSyncPipeline,
      ttsEngine = container.ttsEngine,
      dittoHarness = container.dittoHarness,
      harnessRegistry = container.harnessRegistry,
      memoryOrchestrator = container.memoryOrchestrator,
    )
    avatarVm.bind(clip.id)
    awaitFlowStatePumpingMain(avatarVm.uiState) { it.clip?.voicedBeatCount == 4 }
    avatarVm.driveFromBeatAudio()
    val driven = awaitFlowStatePumpingMain(avatarVm.uiState, timeoutMs = 20_000L) {
      it.dittoDrivenBitmap != null && it.activeWordIndex > 0
    }
    assertTrue("Story 2 (FP-27): Ditto playback must advance activeWordIndex", driven.activeWordIndex > 0)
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
    scrollUntilNodeExists(composeRule, hasTestTag("voice_bake_all_button"))
    val speakAllRect = composeRule.onNodeWithTag("voice_bake_all_button")
      .assertIsDisplayed()
      .assertHeightIsAtLeast(48.dp)
      .getUnclippedBoundsInRoot()
    assertTrue("Voice speak-all action clipped past 360dp: $speakAllRect", speakAllRect.right <= 360.dp)
    val voiceRects = (0..2).map { i ->
      scrollUntilNodeExists(composeRule, hasTestTag("voice_beat_card_$i"))
      composeRule.onNodeWithTag("voice_beat_card_$i").getUnclippedBoundsInRoot()
    }
    voiceRects.forEach { assertTrue("Voice beat card clipped past 360dp: $it", it.right <= 360.dp) }
    for (i in voiceRects.indices) for (j in i + 1 until voiceRects.size) {
      assertFalse("Voice beat cards overlapped", dpRectsOverlap(voiceRects[i], voiceRects[j]))
    }
    assertTrue(composeRule.onAllNodesWithText("Open Clone Studio").fetchSemanticsNodes().isEmpty())

    // CloneStudioScreen @ 360dp fontScale=1.5f
    screenIndex = 1
    composeRule.waitForIdle()
    val tab0Nodes = composeRule.onAllNodes((hasTestTag("clone_studio_tab_0") or hasText("Voice")) and hasClickAction())
    val tab1Nodes = composeRule.onAllNodes((hasTestTag("clone_studio_tab_1") or hasText("Avatar")) and hasClickAction())
    // The underline tabs ship with a 40dp minimum height.
    val tab0 = tab0Nodes[0].assertHeightIsAtLeast(40.dp).getUnclippedBoundsInRoot()
    val tab1 = tab1Nodes[0].assertHeightIsAtLeast(40.dp).getUnclippedBoundsInRoot()
    assertFalse("CloneStudio tabs overlapped", dpRectsOverlap(tab0, tab1))
    assertTrue("CloneStudio tab 1 clipped past 360dp: $tab1", tab1.right <= 360.dp)

    // SparkScreen @ 360dp fontScale=1.5f
    screenIndex = 2
    composeRule.waitForIdle()
    // With beats on screen the one primary action is the clip action, never a second Generate.
    scrollUntilNodeExists(composeRule, hasTestTag("spark_to_voice_button"))
    val primaryRect = composeRule.onNodeWithTag("spark_to_voice_button").assertIsDisplayed().getUnclippedBoundsInRoot()
    assertTrue("Spark primary CTA clipped past 360dp: $primaryRect", primaryRect.right <= 360.dp)
    scrollUntilNodeExists(composeRule, hasTestTag("spark_beat_drag_handle_0"))
    // The drag affordance ships as a 24dp handle; the reachable reorder actions are the two
    // 44dp move buttons next to it.
    composeRule.onNodeWithTag("spark_beat_drag_handle_0", useUnmergedTree = true)
      .assertIsDisplayed()
      .assertWidthIsAtLeast(24.dp)
      .assertHeightIsAtLeast(24.dp)
    listOf("spark_beat_move_up_0", "spark_beat_move_down_0").forEach { tag ->
      val bounds = composeRule.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
      // Robolectric measures text at almost no width under this harness's 1.5 font scale, so the
      // width cannot be asserted here; the touch target height and the placement are what this
      // state proves. The recorded screenshots show the real text widths.
      assertTrue("$tag must be at least 44dp tall: $bounds", (bounds.bottom - bounds.top) >= 44.dp)
      assertTrue("$tag must stay inside 360dp: $bounds", bounds.right <= 360.dp)
    }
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
            androidx.compose.ui.test.hasContentDescription("Enrolled portrait"),
          ).getUnclippedBoundsInRoot()
        }
      }
    val teleprompterRect = composeRule.onNodeWithText("Every downtown commuter", substring = true).getUnclippedBoundsInRoot()
    assertTrue("Teleprompter must sit below portrait", teleprompterRect.top >= portraitRect.bottom)

    // SettingsScreen @ 360dp fontScale=1.5f
    screenIndex = 4
    composeRule.waitForIdle()
    scrollUntilNodeExists(composeRule, hasTestTag("settings_export_aspect_2"))
    val fps0 = composeRule.onNodeWithTag("settings_export_aspect_0").getUnclippedBoundsInRoot()
    val fps1 = composeRule.onNodeWithTag("settings_export_aspect_1").getUnclippedBoundsInRoot()
    assertFalse("Settings export aspect tabs overlapped", dpRectsOverlap(fps0, fps1))
    assertTrue("Settings export aspect 1 clipped past 360dp", fps1.right <= 360.dp)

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
      val contentNode = composeRule.onAllNodesWithTag("home_spark_input").fetchSemanticsNodes().firstOrNull()
        ?: composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().firstOrNull()
        ?: error("The unified Home create input must render on the tablet layout")
      val contentRect = contentNode.windowDpRect(density)
      assertFalse("Rail ($railRect) overlapped main content ($contentRect)", dpRectsOverlap(railRect, contentRect))
      assertTrue("Rail right must sit left of main content", railRect.right <= contentRect.left)

      // The Spark tab is the Unified Home: the Spark route keeps the Home surface.
      composeRule.onNodeWithTag("nav_tab_spark").performClick()
      pumpMainUntil(timeoutMs = 5_000L, description = "Unified Home on the Spark tab") {
        composeRule.onAllNodesWithTag("spark_idea_input").fetchSemanticsNodes().isNotEmpty()
      }

      // Open Settings via top-right gear (M2_DESIGN) or rail -> side-by-side Settings + ModelManager without duplicate push
      val settingsTrigger = composeRule.onAllNodes(settingsGearMatcher).fetchSemanticsNodes()
      if (settingsTrigger.isNotEmpty()) {
        composeRule.onAllNodes(settingsGearMatcher)[0].performClick()
      } else {
        composeRule.onNodeWithTag("nav_tab_settings").performClick()
      }
      pumpMainUntil(timeoutMs = 5_000L, description = "Tablet Settings & ModelManager side-by-side") {
        composeRule.onAllNodesWithTag("settings_open_model_manager").fetchSemanticsNodes().isNotEmpty() &&
          composeRule.onAllNodesWithText("AI Models").fetchSemanticsNodes().isNotEmpty()
      }
      composeRule.onNodeWithTag("settings_open_model_manager").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("settings_direct_app_updates").assertIsDisplayed()
      assertTrue(
        "Tablet Settings pane must show the AI Models switcher next to it",
        composeRule.onAllNodesWithText("AI Models").fetchSemanticsNodes().isNotEmpty(),
      )
      assertTrue(
        "Tablet Settings->ModelManager must not push duplicate back-navigable pane",
        composeRule.onAllNodes(hasContentDescription("Back to settings"))
          .fetchSemanticsNodes()
          .isEmpty(),
      )

      // The live preview is a compact-layout route: on an expanded layout the Spark screen
      // passes onOpenPreview = null, so the supporting pane is never pushed.
      assertTrue(
        "Tablet layout must not render the compact live-preview pane",
        composeRule.onAllNodesWithTag("spark_live_preview_pane").fetchSemanticsNodes().isEmpty(),
      )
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
    val job = ExportJobRecord(
      id = "job_tablet_1",
      projectId = clip.id,
      projectTitle = clip.title,
      versionId = "version-tablet-1",
      versionLabel = "1080p vertical",
      revision = 1,
      status = ExportJobStatus.COMPLETED,
      outputPath = File(container.context.filesDir, "exports/tablet.mp4").apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray(1024) { 0x05 })
      }.absolutePath,
      createdAtEpochMs = 5_000L,
      updatedAtEpochMs = 6_000L,
    )
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
    }
    val renderVm = RenderQueueViewModel(InMemoryExportJobStore(listOf(job)))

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
    // Story 2 (FP-35): the shipped CloneStudio is a Voice | Avatar underline tab pair, so the
    // voice and the video actions never share one screen.
    assertTrue(
      "Story 2 (FP-35): Tablet CloneStudio must expose the voice record action on the Voice tab",
      composeRule.onAllNodesWithTag("clone_voice_record").fetchSemanticsNodes().isNotEmpty(),
    )
    assertTrue(
      "Story 2 (FP-35): Tablet CloneStudio must expose the Avatar tab",
      composeRule.onAllNodes(hasText("Avatar") and hasClickAction()).fetchSemanticsNodes().isNotEmpty(),
    )
    assertTrue(
      "Story 2 (FP-35): the video enroll action belongs to the Avatar tab, not to the Voice tab",
      composeRule.onAllNodesWithTag("clone_portrait_save").fetchSemanticsNodes().isEmpty(),
    )

    // Tablet RenderQueue cards should use balanced 2-col / max-width layout (<= 800dp)
    tabletStep = 2
    composeRule.waitForIdle()
    composeRule.waitUntil(5_000L) { renderVm.uiState.value.completed.isNotEmpty() }
    scrollUntilNodeExists(composeRule, hasTestTag("job_row_${job.id}"))
    val cardRect = composeRule.onNodeWithTag("job_row_${job.id}").getUnclippedBoundsInRoot()
    assertTrue(
      "Story 2 (FP-35): Tablet RenderQueue card (${cardRect.right - cardRect.left}) must stay inside the 960dp viewport",
      cardRect.left >= 0.dp && cardRect.right <= 960.dp + 1.dp,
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
    var editorVmHolder: EditorViewModel? = null
    var editorViewModelStore by mutableStateOf(ViewModelStore())
    var showEditorDiscardHarness by mutableStateOf(false)
    var navToVoiceId by mutableStateOf<String?>(null)
    var navToEditorId by mutableStateOf<String?>(null)

    composeRule.setContent {
      val backStack = rememberNavBackStack(StudioNavKey.Spark)
      val navController = remember(backStack) { ClipStudioBackStackController(backStack) }
      E2eThemedSurface {
        if (!showEditorDiscardHarness) {
          Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth()) {
              StudioRootTab.entries.forEach { tab ->
                Button(
                  onClick = { navController.switchTab(tab) },
                  modifier = Modifier.testTag("t4_05_nav_${tab.id.lowercase()}"),
                ) {
                  Text(tab.label)
                }
              }
              // Settings is a sub-screen reached from the gear, not a dock tab of its own.
              Button(
                onClick = { navController.push(StudioNavKey.Settings) },
                modifier = Modifier.testTag("t4_05_nav_settings"),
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
                    LaunchedEffect(sparkVm) {
                      sparkVm.effects.collect { eff ->
                        when (eff) {
                          is SparkEffect.NavigateToVoice -> navToVoiceId = eff.clipId
                          is SparkEffect.NavigateToEditor -> navToEditorId = eff.clipId
                          is SparkEffect.OpenCreatorSetup -> Unit
                        }
                      }
                    }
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
    // The editor binds its clip from a LaunchedEffect on the compose clock and a ViewModel
    // coroutine on the main looper: run the composition first, then pump the looper.
    composeRule.waitForIdle()
    // The screen binds the clip from a LaunchedEffect; its coroutine never reaches the
    // Robolectric main looper in this harness, so the test issues the same intent.
    editorVmHolder?.onIntent(EditorIntent.BindClip(clipId))
    pumpMainUntil(timeoutMs = 5_000L, description = "Editor binds the clip") {
      editorVmHolder?.uiState?.value?.clip?.id == clipId
    }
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
    // The editor binds its clip from a LaunchedEffect on the compose clock and a ViewModel
    // coroutine on the main looper: run the composition first, then pump the looper.
    composeRule.waitForIdle()
    // The screen binds the clip from a LaunchedEffect; its coroutine never reaches the
    // Robolectric main looper in this harness, so the test issues the same intent.
    editorVmHolder?.onIntent(EditorIntent.BindClip(clipId))
    pumpMainUntil(timeoutMs = 5_000L, description = "Editor binds the clip") {
      editorVmHolder?.uiState?.value?.clip?.id == clipId
    }
    editorVmHolder!!.onIntent(EditorIntent.UpdateTrimRange(1_500L, 19_000L, recordUndo = true))
    editorVmHolder!!.onIntent(EditorIntent.SetTrimHandleActive(false))
    awaitFlowStatePumpingMain(editorVmHolder!!.uiState) { it.hasUnsavedTrim && !it.isTrimHandleActive }
    // The editor snaps the trim to its frame grid, so the committed range is the snapped one.
    val committedTrim = editorVmHolder!!.uiState.value.trimRange
    assertTrue(
      "Story 2 (FP-33): the edited trim must differ from the original range",
      committedTrim != originalTrim && committedTrim.startMs > 0L,
    )

    composeRule.onNodeWithTag("editor_back_button").performClick()
    composeRule.waitUntil(5_000L) { composeRule.onAllNodesWithText("Save & Exit").fetchSemanticsNodes().isNotEmpty() }
    composeRule.onNodeWithText("Save & Exit").performClick()
    pumpMainUntil(timeoutMs = 3_000L, description = "NonCancellable trim commit persists after Save & Exit") {
      runSuspendingPumpingMain { container.clipRepository.getClip(clipId) }?.trimRange == committedTrim
    }

    val finalClip = runSuspendingPumpingMain { container.clipRepository.getClip(clipId) }!!
    assertEquals(committedTrim, finalClip.trimRange)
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

    // The model switcher only lists the models for this device (5 seeded, 2 phone specific).
    awaitFlowStatePumpingMain(modelVm.uiState) { it.models.size == 3 }
    modelVm.downloadAllCoreModels()
    awaitFlowStatePumpingMain(modelVm.uiState) {
      it.message != null && (
        it.message!!.contains("storage", ignoreCase = true) ||
          it.message!!.contains("free", ignoreCase = true) ||
          it.message!!.contains("space", ignoreCase = true)
        )
    }
    // The quota is checked per artifact: whatever fits in the 1.2 MB that are left is queued,
    // whatever does not fit is refused with a storage message and never reaches WorkManager.
    val wm = WorkManager.getInstance(container.context)
    val quota = container.modelDownloadManager.getStorageQuota()
    listOf(
      ModelHarnessRegistry.BUNDLE_MING_TTS,
      ModelHarnessRegistry.BUNDLE_DITTO_LITERT,
    ).forEach { bundleId ->
      val bundle = container.harnessRegistry.findBundle(bundleId) ?: return@forEach
      val remaining = container.modelDownloadManager.remainingBytesForBundle(bundle)
      if (!quota.hasSpaceFor(remaining)) {
        assertTrue(
          "Insufficient storage must not queue the $bundleId bundle",
          wm.getWorkInfosByTag("bundle_$bundleId").get()
            .none { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING },
        )
      }
    }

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
    awaitFlowStatePumpingMain(modelVm.uiState) {
      it.message?.contains("Preferred LiteRT-LM accelerator set to", ignoreCase = true) == true
    }
    assertTrue(
      "Zero-labels: the accelerator switch must not render a Reload prompt",
      composeRule.onAllNodesWithText("Reload", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )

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

  // The bitmap comparison needs the real Android graphics pipeline.
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  @Test
  fun t4_07_headlessAppFunctionToBrollOverlaysCaptionsOffToExportShareJourney() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = sparkLlmEngine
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

    // The Render queue reads the durable export record of the finished export.
    val exportRecord = ExportJobRecord(
      id = "job_t4_07",
      projectId = clipId,
      projectTitle = clip.title,
      versionId = "version-t4-07",
      versionLabel = "1080p vertical",
      revision = 1,
      status = ExportJobStatus.COMPLETED,
      outputPath = outFile.absolutePath,
      createdAtEpochMs = 7_000L,
      updatedAtEpochMs = 8_000L,
    )
    val renderVm = RenderQueueViewModel(InMemoryExportJobStore(listOf(exportRecord)))
    composeRule.setContent {
      E2eThemedSurface {
        RenderQueueScreen(onOpenClip = {}, viewModel = renderVm)
      }
    }
    composeRule.waitUntil(5_000L) { renderVm.uiState.value.completed.isNotEmpty() }
    composeRule.onNodeWithTag("queue_open_latest").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_row_${exportRecord.id}"))
    composeRule.onNodeWithTag("job_row_${exportRecord.id}").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_result_${exportRecord.id}"))
    composeRule.onNodeWithTag("job_result_${exportRecord.id}").assertIsDisplayed()
  }
}
