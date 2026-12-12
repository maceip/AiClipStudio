package com.clipstudio.e2e

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import com.clipstudio.appfunctions.ClipStudioAppFunctionService
import com.clipstudio.appfunctions.CreateSparkParams
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.MingEngine
import com.clipstudio.core.ml.audio.ming.Placement
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.SparkScriptParser
import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.settings.ModelManagerScreen
import com.clipstudio.feature.settings.ModelManagerViewModel
import com.clipstudio.feature.settings.SettingsScreen
import com.clipstudio.feature.settings.SettingsViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier1FeatureF05ToF08Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var container: E2eStudioContainer

  @Before
  fun setUp() {
    val ctx = E2eTestEnv.acquireStableAppContext()
    E2eTestEnv.resetAll(ctx)
    container = E2eStudioContainer(ctx)
  }

  /**
   * The JVM host has no `.litertlm` weights, so the AppFunctions entry point runs against a
   * fake engine that reports itself ready and streams a deterministic four-beat script.
   */
  private val fakeLlmEngine = E2eConfigurableLlmEngine(
    initialState = LlmEngineState(isReady = true, mode = LlmEngineMode.LITERT_ON_DEVICE),
  )

  // ---- F05: AppFunctions Headless Entry ----

  @Test
  fun t1_f05_01_createSparkFromIdeaPersistsScripted4BeatProject() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = fakeLlmEngine
      clipRepository = container.clipRepository
    }

    val created = runSuspendingPumpingMain {
      service.createSparkFromIdea(CreateSparkParams("Solar buses launch", "CLIMATE"))
    }
    val persisted = runBlocking { container.clipRepository.getClip(created.clipId) }

    assertNotNull(persisted)
    assertEquals(ClipStatus.SCRIPTED, persisted!!.status)
    assertEquals("CLIMATE", persisted.deskTag)
    assertEquals(4, persisted.beats.size)
    assertEquals(
      listOf(BeatRole.HOOK, BeatRole.CONTEXT, BeatRole.PROOF, BeatRole.TAKEAWAY),
      persisted.beats.map { it.role },
    )
  }

  @Test
  fun t1_f05_02_createSparkFromIdeaReturnsMatchingCreatedSparkClip() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = fakeLlmEngine
      clipRepository = container.clipRepository
    }

    val created = runSuspendingPumpingMain {
      service.createSparkFromIdea(CreateSparkParams("Autonomous ferries open harbor route", "LOCAL DESK"))
    }
    val persisted = runBlocking { container.clipRepository.getClip(created.clipId) }!!

    assertEquals(persisted.id, created.clipId)
    assertEquals(persisted.title, created.title)
    assertEquals(persisted.deskTag, created.deskTag)
    assertEquals(persisted.beats.map { it.headline }, created.beatHeadlines)
    assertEquals(persisted.beats.sumOf { it.durationMs }.coerceAtLeast(12_000L), created.totalDurationMs)
  }

  @Test
  fun t1_f05_03_createSparkFromIdeaDefaultsDeskTagWhenNull() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = fakeLlmEngine
      clipRepository = container.clipRepository
    }

    val created = runSuspendingPumpingMain {
      service.createSparkFromIdea(CreateSparkParams("Grid storage milestone", null))
    }
    val persisted = runBlocking { container.clipRepository.getClip(created.clipId) }!!

    assertTrue(created.deskTag.isNotBlank())
    assertEquals(created.deskTag, persisted.deskTag)
    assertEquals(4, persisted.beats.size)
    assertTrue(persisted.beats.all { it.headline.isNotBlank() && it.narration.isNotBlank() })
  }

  @Test
  fun t1_f05_04_createSparkFromIdeaAttachesDefaultLowerThirdOverlay() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = fakeLlmEngine
      clipRepository = container.clipRepository
    }

    val created = runSuspendingPumpingMain {
      service.createSparkFromIdea(CreateSparkParams("City library adds solar canopy", "CLIMATE"))
    }
    val persisted = runBlocking { container.clipRepository.getClip(created.clipId) }!!

    assertTrue("overlay-lower-third-breaking" in persisted.attachedOverlayIds)
  }

  @Test
  fun t1_f05_05_createSparkFromIdeaUsesProvidedLlmEngineStream() {
    val customStreamOutput = listOf(
      "HOOK|Subway Batteries Live|Metro trains switch to banked midday energy tonight.|Trackside wide shot",
      "CONTEXT|Grid Retrofit Complete|Three substation arrays came online ahead of schedule.|Battery bank close-up",
      "PROOF|38% Peak Cut|Transit logs show thirty-eight percent lower demand charges.|Metric stat card",
      "TAKEAWAY|Two Lines Next|Outer express corridors join the solar network in Q3.|Closing anchor tag",
    ).joinToString("\n")
    val customLlm = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(isReady = true, mode = LlmEngineMode.LITERT_ON_DEVICE),
      onStreamSpark = {
        flow {
          emit(LlmTokenEvent.Delta("HOOK|Subway Batteries Live|...", 32f))
          emit(LlmTokenEvent.Completed(customStreamOutput, 48, LlmEngineMode.LITERT_ON_DEVICE))
        }
      },
    )
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = customLlm
      clipRepository = container.clipRepository
    }

    val created = runSuspendingPumpingMain {
      service.createSparkFromIdea(CreateSparkParams("Subway batteries go live", "TECH BRIEF"))
    }
    val persisted = runBlocking { container.clipRepository.getClip(created.clipId) }!!

    assertEquals(
      listOf("Subway Batteries Live", "Grid Retrofit Complete", "38% Peak Cut", "Two Lines Next"),
      created.beatHeadlines,
    )
    assertEquals(created.beatHeadlines, persisted.beats.map { it.headline })
  }

  // ---- F06: Settings & Direct APK App Updates ----

  @Test
  fun t1_f06_01_settingsViewModelPersistsThemeDynamicColorAndMotion() {
    val vm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())

    vm.setThemeMode(ThemeMode.DARK)
    vm.setDynamicColor(true)
    vm.setMotionPreference(MotionPreference.CALM)

    val emitted = awaitFlowStatePumpingMain(vm.settings) {
      it.themeMode == ThemeMode.DARK &&
        it.dynamicColorEnabled &&
        it.motionPreference == MotionPreference.CALM
    }
    val stored = runBlocking { container.settingsRepository.settings.first() }

    assertEquals(ThemeMode.DARK, emitted.themeMode)
    assertTrue(emitted.dynamicColorEnabled)
    assertEquals(MotionPreference.CALM, emitted.motionPreference)
    assertEquals(emitted, stored)
  }

  @Test
  fun t1_f06_02_settingsViewModelPersistsBackendAndExportPresets() {
    val vm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())

    vm.setPreferredBackend(LlmBackend.CPU)
    vm.setDefaultResolution(ExportResolution.SQUARE_1080)
    vm.setDefaultFrameRate(ExportFrameRate.FPS_60)
    vm.setAutoCaptions(false)
    vm.setBurnInLowerThird(false)

    val emitted = awaitFlowStatePumpingMain(vm.settings) {
      it.preferredBackend == LlmBackend.CPU &&
        it.defaultResolution == ExportResolution.SQUARE_1080 &&
        it.defaultFrameRate == ExportFrameRate.FPS_60 &&
        !it.autoCaptionsEnabled &&
        !it.burnInLowerThird
    }
    val stored = runBlocking { container.settingsRepository.settings.first() }

    assertEquals(LlmBackend.CPU, emitted.preferredBackend)
    assertEquals(ExportResolution.SQUARE_1080, emitted.defaultResolution)
    assertEquals(ExportFrameRate.FPS_60, emitted.defaultFrameRate)
    assertFalse(emitted.autoCaptionsEnabled)
    assertFalse(emitted.burnInLowerThird)
    assertEquals(emitted, stored)
  }

  @Test
  fun t1_f06_03_appUpdateManifestParsingAndNewerBuildComparison() {
    val json = """
      {
        "versionName": "1.2.0",
        "commitSha": "9f8e7d6",
        "publishedAtIso": "2026-12-11T19:00:00Z",
        "title": "AiClipStudio 1.2.0",
        "notes": "Animated Ditto export + direct CDN updates.",
        "assetName": "AiClipStudio-debug.apk",
        "downloadUrl": "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
        "sizeBytes": 172000000,
        "sha256": "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789"
      }
    """.trimIndent()

    val info = AppUpdateManager.parseManifestJson(json)
    assertNotNull(info)
    assertEquals("1.2.0", info!!.versionName)
    assertEquals("9f8e7d6", info.commitSha)
    assertEquals(172_000_000L, info.sizeBytes)
    assertEquals("abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789", info.sha256)
    assertTrue(info.downloadUrl.startsWith("https://"))

    assertTrue(AppUpdateManager.isNewerBuild("sha-124a339", info.commitSha))
    assertFalse(AppUpdateManager.isNewerBuild("sha-9f8e7d6", info.commitSha))
  }

  @Test
  fun t1_f06_04_settingsScreenRendersUpdateCardModelManagerLinkAndSelectors() {
    val vm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())
    var modelManagerOpened = false

    composeRule.setContent {
      E2eThemedSurface {
        SettingsScreen(
          onOpenModelManager = { modelManagerOpened = true },
          viewModel = vm,
        )
      }
    }

    composeRule.onNodeWithTag("settings_direct_app_updates").assertIsDisplayed()
    composeRule.onNodeWithTag("settings_update_action_button").assertIsDisplayed()
    composeRule.onNodeWithTag("settings_open_model_manager").assertIsDisplayed()

    // Speech Engine is an underline tab row with the two shipped engines.
    scrollUntilNodeExists(composeRule, hasTestTag("settings_speech_engine_1"))
    composeRule.onNodeWithTag("settings_speech_engine_0").assertIsDisplayed()
    composeRule.onNodeWithTag("settings_speech_engine_1").assertIsDisplayed().performClick()

    // Default Export Aspect is an underline tab row with the three shipped resolutions.
    scrollUntilNodeExists(composeRule, hasTestTag("settings_export_aspect_2"))
    composeRule.onNodeWithTag("settings_export_aspect_0").assertIsDisplayed()
    composeRule.onNodeWithTag("settings_export_aspect_1").assertIsDisplayed()
    composeRule.onNodeWithTag("settings_export_aspect_2").assertIsDisplayed().performClick()

    awaitFlowStatePumpingMain(vm.settings) { s ->
      s.speechEngine == SpeechEnginePreference.SYSTEM_TTS &&
        s.defaultResolution == ExportResolution.SQUARE_1080
    }

    // The retired theme / motion / frame-rate chip rows must not come back.
    listOf("settings_theme_mode_0", "settings_motion_profile_0", "settings_fps_0").forEach { tag ->
      assertTrue(
        "Retired settings selector " + tag + " must not be rendered",
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty(),
      )
    }

    // Scroll back up to tap Model Manager link
    composeRule.onAllNodes(hasScrollToIndexAction())[0]
      .performScrollToNode(hasTestTag("settings_open_model_manager"))
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("settings_open_model_manager").performClick()
    assertTrue(modelManagerOpened)
  }

  @Test
  fun t1_f06_05_appUpdateBuildInstallIntentAndUnknownSourcesIntentValid() {
    val vm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())
    val updatesDir = File(container.context.cacheDir, "updates").apply { mkdirs() }
    val apkFile = File(updatesDir, "AiClipStudio-debug.apk").apply {
      writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00))
    }

    val installIntent = vm.buildInstallIntent(apkFile)
    assertEquals(Intent.ACTION_VIEW, installIntent.action)
    assertEquals("content", installIntent.data?.scheme)
    assertEquals("application/vnd.android.package-archive", installIntent.type)
    assertTrue((installIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

    val settingsIntent = vm.buildUnknownSourcesSettingsIntent()
    assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settingsIntent.action)
    assertEquals("package:${container.context.packageName}", settingsIntent.data?.toString())
  }

  // ---- F07: On-Device Model Manager & Delivery ----

  @Test
  fun t1_f07_01_modelRepositorySeedsAndSelectsDefaultQwen3Model() {
    runBlocking {
      container.modelRepository.ensureSeeded()
      val seeded = container.modelRepository.observeModels().first()
      assertEquals(5, seeded.size)
      assertEquals("qwen3-0.6b-litertlm", seeded.firstOrNull { it.isSelected }?.id)

      container.modelRepository.selectModel("gemma-4-e2b-it-litertlm")
      val updated = container.modelRepository.observeModels().first()
      assertEquals("gemma-4-e2b-it-litertlm", updated.firstOrNull { it.isSelected }?.id)
      assertFalse(updated.first { it.id == "qwen3-0.6b-litertlm" }.isSelected)
    }
  }

  @Test
  fun t1_f07_02_harnessRegistryInspectsStagedDitto6Of6AndSparseMingBundles() {
    E2eFixtures.stageDitto6Of6Weights(container.context)
    E2eFixtures.stageSparseBundle(container.context, ModelHarnessRegistry.BUNDLE_MING_TTS)

    val dittoStatus = container.harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_DITTO_LITERT)
    val mingStatus = container.harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_MING_TTS)

    assertTrue(dittoStatus.ready)
    assertEquals(6, dittoStatus.presentFiles)
    assertEquals(6, dittoStatus.totalFiles)

    assertTrue(mingStatus.ready)
    assertEquals(17, mingStatus.presentFiles)
    assertEquals(17, mingStatus.totalFiles)
  }

  @Test
  fun t1_f07_03_modelDownloadManagerComputesRealDiskStorageQuota() {
    val modelsDir = File(container.context.filesDir, "models").apply { mkdirs() }
    val tenMbFile = File(modelsDir, "dummy_weights.litertlm").apply {
      writeBytes(ByteArray(10 * 1024 * 1024))
    }
    E2eFixtures.registerModelsFreeDiskMb(container.context, 2_048L)

    val quota = container.modelDownloadManager.getStorageQuota()

    assertTrue(quota.modelsUsedBytes >= tenMbFile.length())
    assertEquals(256L * 1024L * 1024L, quota.minHeadroomBytes)
    assertTrue(quota.hasSpaceFor(1_500L * 1024L * 1024L))
    assertFalse(quota.hasSpaceFor(2_000L * 1024L * 1024L))
  }

  @Test
  fun t1_f07_04_modelManagerViewModelRefreshesBundleStatusesAndSelectsBackend() {
    E2eFixtures.stageDitto6Of6Weights(container.context)
    E2eFixtures.stageSparseBundle(container.context, ModelHarnessRegistry.BUNDLE_MING_TTS)

    val vm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = container.llmEngine,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )

    vm.refreshBundleStatuses()
    vm.selectBackend(LlmBackend.CPU)

    val state = awaitFlowStatePumpingMain(vm.uiState) {
      it.selectedBackend == LlmBackend.CPU &&
        it.modalityBundles.any { (spec, status) -> spec.id == ModelHarnessRegistry.BUNDLE_MING_TTS && status.ready } &&
        it.modalityBundles.any { (spec, status) -> spec.id == ModelHarnessRegistry.BUNDLE_DITTO_LITERT && status.ready }
    }

    assertEquals(LlmBackend.CPU, state.selectedBackend)
    assertTrue(state.modalityBundles.first { it.first.id == ModelHarnessRegistry.BUNDLE_MING_TTS }.second.ready)
    assertTrue(state.modalityBundles.first { it.first.id == ModelHarnessRegistry.BUNDLE_DITTO_LITERT }.second.ready)
  }

  @Test
  fun t1_f07_05_modelManagerScreenRendersCard1StorageBackendAndBundleCards() {
    val vm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = container.llmEngine,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )

    composeRule.setContent {
      E2eThemedSurface {
        ModelManagerScreen(onBack = {}, viewModel = vm)
      }
    }

    composeRule.onNodeWithText("AI Models").assertIsDisplayed()
    assertTrue(
      "AI Models switcher must not show deleted duplicate download button or hardware backend toggle",
      composeRule.onAllNodesWithTag("download_hf_demo_button").fetchSemanticsNodes().isEmpty() &&
        composeRule.onAllNodesWithTag("backend_selector_0").fetchSemanticsNodes().isEmpty(),
    )

    awaitFlowStatePumpingMain(vm.uiState) { it.models.isNotEmpty() }
    composeRule.waitForIdle()

    scrollUntilNodeExists(composeRule, hasText("Qwen3 0.6B (Fast Rewriter)"))
    composeRule.onNodeWithText("Qwen3 0.6B (Fast Rewriter)").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("import_litertlm_button"))
    composeRule.onNodeWithTag("import_litertlm_button").assertIsDisplayed()
  }

  // ---- F08: Memory Budget & Neural Inference Lifecycle ----

  @Test
  fun t1_f08_01_memoryBudgetOrchestratorTracksPhaseTransitionsAndReleaseCallbacks() {
    val orchestrator = container.memoryOrchestrator
    val llmReleasePhases = mutableListOf<ActivePipelinePhase>()
    val avatarReleasePhases = mutableListOf<ActivePipelinePhase>()

    orchestrator.register(
      object : MemoryManagedEngine {
        override val engineKey: String = MemoryBudgetOrchestrator.KEY_LLM
        override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
          llmReleasePhases += targetPhase
        }
      },
    )
    orchestrator.register(
      object : MemoryManagedEngine {
        override val engineKey: String = MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME
        override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
          avatarReleasePhases += targetPhase
        }
      },
    )

    runBlocking {
      assertEquals(ActivePipelinePhase.TEXT_GEN, orchestrator.enterPhase(ActivePipelinePhase.TEXT_GEN))
      assertEquals(ActivePipelinePhase.TEXT_GEN, orchestrator.phase.value)
      assertEquals(listOf(ActivePipelinePhase.TEXT_GEN), avatarReleasePhases)

      assertEquals(ActivePipelinePhase.AUDIO_TTS_SYNTH, orchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH))
      assertEquals(ActivePipelinePhase.AUDIO_TTS_SYNTH, orchestrator.phase.value)
      assertTrue(ActivePipelinePhase.AUDIO_TTS_SYNTH in avatarReleasePhases)

      assertEquals(ActivePipelinePhase.VIDEO_AVATAR_RENDER, orchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER))
      assertTrue(ActivePipelinePhase.VIDEO_AVATAR_RENDER in llmReleasePhases)

      orchestrator.finishPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
      assertEquals(ActivePipelinePhase.IDLE, orchestrator.phase.value)
    }
  }

  @Test
  fun t1_f08_02_liteRtLlmEngineStreamsStructuredBeatsAndSupportsCancellation() {
    runSuspendingPumpingMain { container.modelRepository.ensureSeeded() }
    val selectedModel = runSuspendingPumpingMain { container.modelRepository.observeModels().first() }
      .firstOrNull { it.isSelected }
    val installedWeights = selectedModel?.localPath?.takeIf { it.isNotBlank() }
    assumeTrue(
      "Requires an installed .litertlm model bundle; the JVM test host ships no on-device weights",
      installedWeights != null && File(installedWeights).isFile && File(installedWeights).length() > 0L,
    )

    val events = mutableListOf<LlmTokenEvent>()
    runBlocking {
      container.llmEngine.streamSparkBeats("Transit solar update").collect { ev ->
        events += ev
      }
    }

    assertTrue(events.any { it is LlmTokenEvent.Delta })
    val completed = events.filterIsInstance<LlmTokenEvent.Completed>().single()
    val beats = SparkScriptParser.parseBeats("clip-test", completed.fullText)
    assertEquals(4, beats.size)
    assertTrue(beats.all { it.headline.isNotBlank() && it.narration.isNotBlank() })

    // Verify cooperative mid-stream cancellation
    runBlocking {
      val job = launch {
        runCatching {
          container.llmEngine.streamSparkBeats("Cancel mid stream test").collect { ev ->
            if (ev is LlmTokenEvent.Delta) {
              container.llmEngine.cancelGeneration()
            }
          }
        }
      }
      job.join()
      assertFalse(container.llmEngine.state.value.isGenerating)
    }
  }

  @Test
  fun t1_f08_03_liteRtAudioGenHarnessEnrollsValid44kHzWavIntoMingVoiceBin() {
    assumeTrue(
      "Requires the real on-device Ming-3.0 voice encoder (Android LiteRT runtime + 858 MB weights); " +
        "the JVM test host has neither",
      E2eFixtures.onDeviceMingVoiceEncoderInstalled(container.harnessRegistry),
    )

    val srcWav = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "voice_ref_44k.wav"),
      durationMs = 1_500L,
      sampleRateHz = 44_100,
    )

    val result = runBlocking {
      container.audioGenHarness.enrollVoiceReference(
        referenceWavPath = srcWav.absolutePath,
        referenceTranscript = "Clean broadcast test phrase",
        profileId = "creator_default",
      )
    }

    assertTrue(result.isSuccess)
    val voiceBin = result.getOrThrow()
    assertTrue(voiceBin.isFile)
    assertEquals("ming_voice.bin", voiceBin.name)
    assertTrue(voiceBin.length() > 0L)
    assertTrue(File(voiceBin.parentFile, "ming_voice.txt").isFile)
    val ref44k = File(voiceBin.parentFile, "ref_44k.wav")
    assertTrue(ref44k.isFile)
    val decoded = PcmAudioResampler.parsePcm16MonoWav(ref44k)
    assertEquals(44_100, decoded.sampleRateHz)
    assertTrue(decoded.durationMs >= 1_000L)
    assertEquals(voiceBin.absolutePath, container.audioGenHarness.state.value.enrolledSpeakerPath)
  }

  @Test
  fun t1_f08_04_liteRtDittoHarnessInspectsAllSixSubgraphSlots() {
    E2eFixtures.stageDitto6Of6Weights(container.context)

    val statuses = runBlocking { container.dittoHarness.inspectSubgraphs() }

    assertEquals(DittoSubgraphSlot.entries.size, statuses.size)
    assertTrue(statuses.all { it.presentOnDisk })
    assertEquals(DittoSubgraphSlot.entries.toSet(), statuses.map { it.slot }.toSet())
  }

  @Test
  fun t1_f08_05_mingEngineAndPcmResamplerSynthesizePcmWithHostGraphFactory() {
    val mingDir = E2eFixtures.stageSyntheticMingHostDir(File(container.context.cacheDir, "ming_host_test"))
    val pcm = MingEngine(
      dir = mingDir,
      placement = Placement.parse(Placement.GPU_D16),
      decoderThread = true,
      graphFactory = E2eFixtures.createSyntheticMingGraphFactory(),
    ).use { engine ->
      engine.synthesizeToPcm(
        text = "Night commuter rail switches to solar power.",
        languageId = "en",
      )
    }

    assertTrue(pcm.isNotEmpty())
    assertTrue(pcm.all { it.isFinite() })

    val outWav = File(container.context.cacheDir, "ming_synth_44k.wav")
    PcmAudioResampler.writePcm16MonoWav(outWav, 44_100, pcm)
    val windows = PcmAudioResampler.wavToHubertWindows(outWav)

    assertTrue(windows.isNotEmpty())
    assertTrue(windows.all { it.size == PcmAudioResampler.HUBERT_WINDOW_SAMPLES })
  }
}
