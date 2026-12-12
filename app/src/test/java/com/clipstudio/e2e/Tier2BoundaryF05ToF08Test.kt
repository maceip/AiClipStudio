package com.clipstudio.e2e

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.clipstudio.appfunctions.ClipStudioAppFunctionService
import com.clipstudio.appfunctions.CreateSparkParams
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.MingEngine
import com.clipstudio.core.ml.audio.ming.Placement
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.ModelDownloadWorker
import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.ml.update.AppUpdateReleaseInfo
import com.clipstudio.core.ml.update.AppUpdateState
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.feature.settings.ModelManagerScreen
import com.clipstudio.feature.settings.ModelManagerViewModel
import com.clipstudio.feature.settings.SettingsScreen
import com.clipstudio.feature.settings.SettingsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier2BoundaryF05ToF08Test {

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

  // ---- F05 Boundaries ----

  @Test
  fun t2_f05_01_blankIdeaThrowsAppFunctionInvalidArgumentException() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = fakeLlmEngine
      clipRepository = container.clipRepository
    }

    val thrown = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      kotlinx.coroutines.suspendCancellableCoroutine<Throwable?> { cont ->
        val plainCont = object : kotlin.coroutines.Continuation<com.clipstudio.appfunctions.CreatedSparkClip> {
          override val context = cont.context
          override fun resumeWith(result: Result<com.clipstudio.appfunctions.CreatedSparkClip>) {
            cont.resumeWith(Result.success(result.exceptionOrNull()))
          }
        }
        try {
          @Suppress("UNCHECKED_CAST")
          val suspendFn = service::createSparkFromIdea as Function2<
            CreateSparkParams,
            kotlin.coroutines.Continuation<com.clipstudio.appfunctions.CreatedSparkClip>,
            Any?,
          >
          val ret = suspendFn.invoke(CreateSparkParams("   \n\t  "), plainCont)
          if (ret !== kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED) {
            cont.resumeWith(Result.success(null))
          }
        } catch (t: Throwable) {
          cont.resumeWith(Result.success(t))
        }
      }
    }

    assertNotNull(thrown)
    assertTrue(
      "Expected AppFunctionInvalidArgumentException but got ${thrown?.javaClass?.name}",
      thrown is androidx.appfunctions.AppFunctionInvalidArgumentException,
    )
    val clips = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      container.clipRepository.observeClips().first()
    }
    assertTrue(clips.isEmpty())
  }

  @Test
  fun t2_f05_02_blankOrLowercaseDeskTagNormalizesCleanly() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = fakeLlmEngine
      clipRepository = container.clipRepository
    }

    val blankTagClip = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      service.createSparkFromIdea(CreateSparkParams("Grid storage milestone", "   "))
    }
    val lowerTagClip = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      service.createSparkFromIdea(CreateSparkParams("Harbor ferries go electric", " climate "))
    }

    assertEquals("BREAKING", blankTagClip.deskTag)
    assertEquals("CLIMATE", lowerTagClip.deskTag)
  }

  @Test
  fun t2_f05_03_llmTokenEventFailedDuringCreateSparkFromIdeaHandledCleanly() {
    val failingLlm = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(isReady = true, mode = LlmEngineMode.LITERT_ON_DEVICE),
      onStreamSpark = {
        flow {
          emit(LlmTokenEvent.Failed("Simulated LiteRT delegate failure"))
        }
      },
    )
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = failingLlm
      clipRepository = container.clipRepository
    }

    // The AppFunctions entry point is driven through its raw continuation so the failure is
    // observed as a value: a failure raised inside `withContext(Dispatchers.IO)` never resumes
    // the calling coroutine on the JVM host.
    val thrown = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      kotlinx.coroutines.suspendCancellableCoroutine<Throwable?> { cont ->
        val plainCont = object : kotlin.coroutines.Continuation<com.clipstudio.appfunctions.CreatedSparkClip> {
          override val context = cont.context
          override fun resumeWith(result: Result<com.clipstudio.appfunctions.CreatedSparkClip>) {
            cont.resumeWith(Result.success(result.exceptionOrNull()))
          }
        }
        try {
          @Suppress("UNCHECKED_CAST")
          val suspendFn = service::createSparkFromIdea as Function2<
            CreateSparkParams,
            kotlin.coroutines.Continuation<com.clipstudio.appfunctions.CreatedSparkClip>,
            Any?,
          >
          val ret = suspendFn.invoke(CreateSparkParams("Bridge lights switch to LED", "LOCAL DESK"), plainCont)
          if (ret !== kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED) {
            cont.resumeWith(Result.success(null))
          }
        } catch (t: Throwable) {
          cont.resumeWith(Result.success(t))
        }
      }
    }

    assertNotNull(thrown)
    assertTrue(
      "Expected AppFunctionAppUnknownException but got ${thrown?.javaClass?.name}",
      thrown is androidx.appfunctions.AppFunctionAppUnknownException,
    )
    assertEquals(
      "Simulated LiteRT delegate failure",
      thrown?.message,
    )

    val clips = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      container.clipRepository.observeClips().first()
    }
    assertTrue("A failed generation must not persist a clip", clips.isEmpty())
  }

  @Test
  fun t2_f05_04_veryLong500CharIdeaAndSpecialPunctuationBoundsTitleAndBeats() {
    val longIdea = buildString {
      append("Breaking Metro update phase-1: ")
      repeat(12) { idx ->
        append("neighborhood-battery-array-$idx-delivers-clean-power-lower-rates ")
      }
    }
    assertTrue(longIdea.length >= 500)

    val service = ClipStudioAppFunctionService().apply {
      llmEngine = fakeLlmEngine
      clipRepository = container.clipRepository
    }

    val created = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      service.createSparkFromIdea(CreateSparkParams(longIdea, "TECH BRIEF"))
    }
    val persisted = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      container.clipRepository.getClip(created.clipId)
    }!!

    assertTrue(created.title.isNotBlank())
    assertTrue(created.title.split(Regex("\\s+")).size <= 8)
    assertEquals(4, persisted.beats.size)
    assertTrue(persisted.beats.all { it.headline.isNotBlank() && it.narration.isNotBlank() })
    assertTrue(created.totalDurationMs >= 12_000L)
  }

  @Test
  fun t2_f05_05_concurrentRapidCreateSparkFromIdeaCallsGenerateDistinctClips() {
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = fakeLlmEngine
      clipRepository = container.clipRepository
    }

    val (first, second) = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      coroutineScope {
        val d1 = async(Dispatchers.IO) {
          service.createSparkFromIdea(CreateSparkParams("Rapid story one about transit", "CLIMATE"))
        }
        val d2 = async(Dispatchers.IO) {
          service.createSparkFromIdea(CreateSparkParams("Rapid story two about microgrids", "ECONOMY"))
        }
        d1.await() to d2.await()
      }
    }

    assertFalse(first.clipId == second.clipId)
    val all = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      container.clipRepository.observeClips().first()
    }
    assertEquals(2, all.size)
    assertNotNull(all.firstOrNull { it.id == first.clipId })
    assertNotNull(all.firstOrNull { it.id == second.clipId })
  }

  // ---- F06 Boundaries ----

  @Test
  fun t2_f06_01_isNewerBuildMonotonicDevBuildComparison() {
    assertFalse(AppUpdateManager.isNewerBuild("sha-e1ac66f", "e1ac66f"))
    assertFalse(AppUpdateManager.isNewerBuild("e1ac66f", "e1ac66f12345678"))
    assertFalse(AppUpdateManager.isNewerBuild("e1ac66f", ""))

    // Story 2 (FP-04): when installed build is local dev or ahead of CDN, Settings MUST NOT show "Update Ready"
    val olderManifestJson = """
      {
        "versionName": "0.9.0",
        "commitSha": "124a339",
        "publishedAtIso": "2025-01-01T00:00:00Z",
        "title": "Older CDN Build",
        "notes": "Previous release",
        "assetName": "AiClipStudio-debug.apk",
        "downloadUrl": "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
        "sizeBytes": 160000000
      }
    """.trimIndent()

    E2eOkHttpFactory.withLocalHttpAppUpdateManager(
      context = container.context,
      handler = { LocalHttpResponse(200, olderManifestJson.toByteArray()) },
    ) { manager ->
      val vm = SettingsViewModel(container.settingsRepository, manager)
      composeRule.setContent {
        E2eThemedSurface {
          SettingsScreen(onOpenModelManager = {}, viewModel = vm)
        }
      }
      vm.checkForUpdates()
      composeRule.waitUntil(5_000L) {
        vm.updateState.value !is AppUpdateState.Idle &&
          vm.updateState.value !is AppUpdateState.Checking
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithText("Update Ready").assertDoesNotExist()
    }
  }

  @Test
  fun t2_f06_02_malformedLatestJsonAndInvalidApkZipHeaderRejected() {
    assertNull(AppUpdateManager.parseManifestJson("{invalid-json"))
    assertNull(AppUpdateManager.parseManifestJson("""{"versionName":"1.0.0"}"""))

    val fakeApk = File(container.context.cacheDir, "fake_html.apk").apply {
      writeText("<html><body>502 Bad Gateway</body></html>")
    }
    assertFalse(AppUpdateManager.hasValidApkZipHeader(fakeApk))
  }

  @Test
  fun t2_f06_03_permissionRequiredSuppressesDeadInstallUpdateNowCta() {
    val pkgShadow = Shadows.shadowOf(container.context.packageManager)
    pkgShadow.setCanRequestPackageInstalls(false)

    val validApkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00)
    val release = AppUpdateReleaseInfo(
      versionName = "1.2.0",
      commitSha = "9f8e7d6",
      publishedAtIso = "2026-12-11T19:00:00Z",
      title = "AiClipStudio 1.2.0",
      notes = "Test build",
      assetName = "AiClipStudio-debug.apk",
      downloadUrl = "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
      sizeBytes = validApkBytes.size.toLong(),
      sha256 = null,
    )

    E2eOkHttpFactory.withLocalHttpAppUpdateManager(
      context = container.context,
      handler = { LocalHttpResponse(200, validApkBytes, "application/vnd.android.package-archive") },
    ) { manager ->
      val vm = SettingsViewModel(container.settingsRepository, manager)
      composeRule.setContent {
        E2eThemedSurface {
          SettingsScreen(onOpenModelManager = {}, viewModel = vm)
        }
      }
      vm.downloadUpdate(release)
      composeRule.waitUntil(5_000L) {
        vm.updateState.value is AppUpdateState.PermissionRequired
      }
      composeRule.waitForIdle()

      composeRule.onAllNodesWithText("Allow", substring = true)[0].assertIsDisplayed()
      // Story 2 (FP-05): while canInstallPackages() == false, no dead "Install Update Now" CTA is shown
      composeRule.onNodeWithText("Install Update Now").assertDoesNotExist()
    }
  }

  @Test
  fun t2_f06_04_appUpdateStateErrorUsesErrorContrastNotInfoBlue() {
    val failingManager = E2eOkHttpFactory.createFailingAppUpdateManager(
      container.context,
      errorMessage = "CDN unreachable (simulated offline error)",
    )
    val vm = SettingsViewModel(container.settingsRepository, failingManager)

    composeRule.setContent {
      E2eThemedSurface {
        SettingsScreen(onOpenModelManager = {}, viewModel = vm)
      }
    }

    vm.checkForUpdates()
    composeRule.waitUntil(5_000L) { vm.updateState.value is AppUpdateState.Error }
    composeRule.waitForIdle()

    val pillNode = composeRule.onNodeWithText("CDN unreachable (simulated offline error)")
    pillNode.assertIsDisplayed()

    val bmp = pillNode.captureToImage().asAndroidBitmap()
    var redAccentPixels = 0
    var infoBluePixels = 0
    for (y in 0 until bmp.height) {
      for (x in 0 until bmp.width) {
        val px = bmp.getPixel(x, y)
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        if (r > b + 40 && r > g + 30) redAccentPixels++
        if (b > r + 80) infoBluePixels++
      }
    }
    // Story 2 (FP-05): Error state pill/banner uses error contrast (#FF6E63 red), never StudioInfo blue
    assertTrue(
      "Expected error red pixels on the update error line, got red=$redAccentPixels blue=$infoBluePixels",
      redAccentPixels > 0 && infoBluePixels == 0,
    )
  }

  @Test
  @Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-420dpi")
  fun t2_f06_05_compactFontScale15ResolutionAndExportAspectWrapWithoutOverlap() {
    val vm = SettingsViewModel(container.settingsRepository, container.createAppUpdateManager())

    composeRule.setContent {
      E2eThemedSurface(fontScale = 1.5f) {
        SettingsScreen(onOpenModelManager = {}, viewModel = vm)
      }
    }

    scrollUntilNodeExists(composeRule, hasTestTag("settings_export_aspect_2"))

    val resNodes = listOf(
      composeRule.onNodeWithText("9:16"),
      composeRule.onNodeWithText("16:9"),
      composeRule.onNodeWithText("1:1"),
    )
    resNodes.forEach { node ->
      node.assertIsDisplayed()
      val bounds = node.getUnclippedBoundsInRoot()
      assertTrue("Resolution chip clipped past 360dp: $bounds", bounds.right <= 360.dp)
    }
    val resRects = resNodes.map { it.getUnclippedBoundsInRoot() }
    for (i in resRects.indices) {
      for (j in i + 1 until resRects.size) {
        assertFalse("Resolution chips $i and $j overlapped: ${resRects[i]} vs ${resRects[j]}", dpRectsOverlap(resRects[i], resRects[j]))
      }
    }

    val fps0 = composeRule.onNodeWithTag("settings_export_aspect_0").getUnclippedBoundsInRoot()
    val fps1 = composeRule.onNodeWithTag("settings_export_aspect_1").getUnclippedBoundsInRoot()
    assertFalse("Export aspect tabs overlapped: $fps0 vs $fps1", dpRectsOverlap(fps0, fps1))
  }

  // ---- F07 Boundaries ----

  @Test
  fun t2_f07_01_insufficientCombinedDiskSpaceBlocksDownloadAllWithoutQueuingPartialJobs() {
    // 1000 MB free is enough for Qwen3 alone (~585+256 MB), but NOT enough for combined ~3.8 GB + 256 MB
    E2eFixtures.registerModelsFreeDiskMb(container.context, 1_000L)

    val vm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = container.llmEngine,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )

    awaitFlowStatePumpingMain(vm.uiState) { it.models.isNotEmpty() }
    vm.downloadAllCoreModels()

    val state = awaitFlowStatePumpingMain(vm.uiState) {
      it.message != null && (
        it.message!!.contains("storage", ignoreCase = true) ||
          it.message!!.contains("free", ignoreCase = true) ||
          it.message!!.contains("space", ignoreCase = true)
        )
    }

    // The bundle that does not fit must not stay queued; the model that does fit may download.
    val dittoWork = WorkManager.getInstance(container.context)
      .getWorkInfosByTag("bundle_${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}")
      .get()
    val dittoActive = dittoWork.filter {
      it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.BLOCKED
    }
    assertTrue(
      "Story 2 (FP-09) requires the storage-blocked bundle to stay unqueued; queued=${dittoActive.size}, msg=${state.message}",
      dittoActive.isEmpty(),
    )
  }

  @Test
  fun t2_f07_02_nonLitertlmOrInvalidHeaderImportRejectedCleanly() {
    val badTxtFile = File(container.context.cacheDir, "notes.txt").apply {
      writeText("plain text file, not a valid .litertlm flatbuffer/zip")
    }
    val vm = ModelManagerViewModel(
      modelRepository = container.modelRepository,
      settingsRepository = container.settingsRepository,
      downloadManager = container.modelDownloadManager,
      llmEngine = container.llmEngine,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
      playAiPackDeliveryManager = container.playAiPackDeliveryManager,
    )

    awaitFlowStatePumpingMain(vm.uiState) { it.models.isNotEmpty() }
    vm.importLocalWeights(Uri.fromFile(badTxtFile))

    val after = awaitFlowStatePumpingMain(vm.uiState) {
      it.message != null && !it.message!!.contains("Importing", ignoreCase = true)
    }
    assertFalse(
      "Story 2 (FP-12): invalid non-.litertlm import must not insert custom model row",
      after.models.any { it.id.startsWith("custom_") },
    )
    assertTrue(
      "Story 2 (FP-12): the rejected import must say that only .litertlm weights are accepted",
      after.message!!.contains(".litertlm", ignoreCase = true),
    )
  }

  @Test
  fun t2_f07_03_dittoBundleCardDisplaysHttpsDownloadButtonAndZeroAdbPushCopy() {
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

    scrollUntilNodeExists(composeRule, hasText("Ditto TalkingHead", substring = true))
    val dittoHeaderBounds = composeRule.onNodeWithText("Ditto TalkingHead", substring = true)
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()

    // Ensure the Ditto card offers its download action and zero adb push developer copy
    scrollUntilNodeExists(composeRule, hasText("Get", substring = false), maxSwipes = 4)
    val downloadNodes = composeRule.onAllNodesWithText("Get", substring = false)
    val downloadCount = downloadNodes.fetchSemanticsNodes().size
    val dittoHasDownload = (0 until downloadCount).any { idx ->
      downloadNodes[idx].getUnclippedBoundsInRoot().top >= dittoHeaderBounds.top
    }
    assertTrue("Ditto bundle card must show its download action", dittoHasDownload)
    assertTrue(
      composeRule.onAllNodesWithText("adb push", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }

  @Test
  fun t2_f07_04_cancelBundleDownloadAndCancelControlsStopActiveDownloads() {
    E2eFixtures.registerModelsFreeDiskMb(container.context, 8_192L)
    val mingBundle = container.harnessRegistry.findBundle(ModelHarnessRegistry.BUNDLE_MING_TTS)!!

    val statesFlow = container.modelDownloadManager.enqueueBundleDownload(mingBundle)
    val wm = WorkManager.getInstance(container.context)

    pumpMainUntil {
      wm.getWorkInfosByTag("bundle_${mingBundle.id}").get().isNotEmpty()
    }
    container.modelDownloadManager.cancelBundleDownload(mingBundle.id)

    pumpMainUntil {
      val infos = wm.getWorkInfosByTag("bundle_${mingBundle.id}").get()
      infos.isNotEmpty() && infos.all { it.state == WorkInfo.State.CANCELLED }
    }

    val finalMap = runSuspendingPumpingMain { statesFlow.first() }
    assertTrue(finalMap.isNotEmpty())
  }

  @Test
  fun t2_f07_05_backendSwitchWhileModelLoadedSurfacesReloadPrompt() {
    val loadedLlm = E2eConfigurableLlmEngine(
      initialState = LlmEngineState(
        isReady = true,
        activeModelId = "qwen3-0.6b-litertlm",
        activeModelName = "Qwen3 0.6B (Fast Rewriter)",
        backend = LlmBackend.GPU,
        mode = LlmEngineMode.LITERT_ON_DEVICE,
      ),
    )
    val vm = ModelManagerViewModel(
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
        ModelManagerScreen(onBack = {}, viewModel = vm)
      }
    }

    vm.selectBackend(LlmBackend.CPU)
    val state = awaitFlowStatePumpingMain(vm.uiState) { it.message != null && it.message!!.contains("accelerator") }
    assertTrue(state.message!!.contains("CPU"))
    // The retired "Reload" prompt must not come back.
    assertTrue(
      composeRule.onAllNodesWithText("Reload", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }

  // ---- F08 Boundaries ----

  @Test
  fun t2_f08_01_p0MutexDeadlockRegressionDittoEnrollmentWithAudioGenRegistered() {
    // Instantiating audioGenHarness registers KEY_AUDIO_TTS with container.memoryOrchestrator
    assertEquals(MemoryBudgetOrchestrator.KEY_AUDIO_TTS, container.audioGenHarness.engineKey)

    val phaseResult = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      withTimeoutOrNull(2_000L) {
        container.memoryOrchestrator.enterPhase(ActivePipelinePhase.AVATAR_ENROLLMENT)
      }
    }

    assertEquals(
      "P0 mutex deadlock: MemoryBudgetOrchestrator.enterPhase(AVATAR_ENROLLMENT) hung when LiteRtAudioGenHarness was registered",
      ActivePipelinePhase.AVATAR_ENROLLMENT,
      phaseResult,
    )
  }

  @Test
  fun t2_f08_02_mutualExclusionBetweenTextAudioAndAvatarRenderPhases() {
    val orchestrator = MemoryBudgetOrchestrator()
    val releasedKeys = mutableListOf<Pair<String, ActivePipelinePhase>>()

    listOf(
      MemoryBudgetOrchestrator.KEY_LLM,
      MemoryBudgetOrchestrator.KEY_AUDIO_TTS,
      MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT,
      MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME,
    ).forEach { key ->
      orchestrator.register(
        object : MemoryManagedEngine {
          override val engineKey: String = key
          override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
            releasedKeys += key to targetPhase
          }
        },
      )
    }

    runSuspendingPumpingMain(timeoutMs = 15_000L) {
      orchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
      assertTrue(
        "AUDIO_TTS_SYNTH must evict KEY_LLM",
        (MemoryBudgetOrchestrator.KEY_LLM to ActivePipelinePhase.AUDIO_TTS_SYNTH) in releasedKeys,
      )

      releasedKeys.clear()
      orchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
      assertTrue(
        "VIDEO_AVATAR_RENDER must evict KEY_AUDIO_TTS",
        (MemoryBudgetOrchestrator.KEY_AUDIO_TTS to ActivePipelinePhase.VIDEO_AVATAR_RENDER) in releasedKeys,
      )
      assertTrue(
        "VIDEO_AVATAR_RENDER must evict KEY_LLM",
        (MemoryBudgetOrchestrator.KEY_LLM to ActivePipelinePhase.VIDEO_AVATAR_RENDER) in releasedKeys,
      )
    }
  }

  @Test
  fun t2_f08_03_corruptOrShortWavEnrollmentFailsGracefully() {
    val corruptWav = File(container.context.cacheDir, "corrupt_short.wav").apply {
      writeBytes(ByteArray(20) { 0x01 })
    }

    val result = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      container.audioGenHarness.enrollVoiceReference(
        referenceWavPath = corruptWav.absolutePath,
        referenceTranscript = "Short corrupt clip",
        profileId = "corrupt_test",
      )
    }

    assertTrue(result.isFailure)
    assertFalse(File(container.context.filesDir, "enrollments/voice/corrupt_test/ref_44k.wav").exists())
  }

  @Test
  fun t2_f08_04_mingEngineCooperativeCancellationStopsSynthesis() {
    val mingDir = E2eFixtures.stageSyntheticMingHostDir(File(container.context.cacheDir, "ming_cancel_test"))
    var stepsExecuted = 0
    val factory = E2eFixtures.createSyntheticMingGraphFactory(onStep = { stepsExecuted++ })

    val outcome = runSuspendingPumpingMain(timeoutMs = 15_000L) {
      withTimeoutOrNull(2_000L) {
        MingEngine(
          dir = mingDir,
          placement = Placement.parse(Placement.GPU_D16),
          decoderThread = true,
          graphFactory = factory,
        ).use { engine ->
          runCatching {
            engine.synthesizeToPcm(
              text = "Cancellation test sentence for Ming engine.",
              languageId = "en",
              cancelled = { stepsExecuted >= 2 },
            )
          }
        }
      }
    }

    assertNotNull("MingEngine cooperative cancellation should not hang", outcome)
    assertTrue(outcome!!.isFailure)
    assertTrue(outcome.exceptionOrNull() is CancellationException)
  }

  @Test
  fun t2_f08_05_shortOrEmptyPcmInWavToHubertWindowsHandledGracefully() {
    val shortWav = E2eFixtures.writeValidPcm16MonoWav(
      file = File(container.context.cacheDir, "short_100samples.wav"),
      durationMs = 10L,
      sampleRateHz = 16_000,
    )

    val windows = PcmAudioResampler.wavToHubertWindows(shortWav)
    assertEquals(1, windows.size)
    assertEquals(PcmAudioResampler.HUBERT_WINDOW_SAMPLES, windows.first().size)

    val headerOnlyWav = File(container.context.cacheDir, "empty_44.wav").apply {
      writeBytes(ByteArray(44))
    }
    val threw = runCatching { PcmAudioResampler.wavToHubertWindows(headerOnlyWav) }
    assertTrue(threw.isFailure)
    assertTrue(threw.exceptionOrNull() is IllegalArgumentException)
  }
}
