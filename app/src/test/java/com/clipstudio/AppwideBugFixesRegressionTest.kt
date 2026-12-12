package com.clipstudio

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.media.transformer.StudioFrameCanvasGenerator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.update.AppUpdateState
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.StudioNavKey
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.core.model.TrimRange
import com.clipstudio.designlab.CutawayDemoState
import com.clipstudio.designlab.formatConceptTimecode
import com.clipstudio.e2e.E2eStudioContainer
import com.clipstudio.feature.settings.SettingsScreenContent
import com.clipstudio.feature.spark.SparkDraftStore
import com.clipstudio.feature.spark.SparkIntent
import com.clipstudio.feature.spark.SparkViewModel
import com.clipstudio.navigation.ClipStudioBackStackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class AppwideBugFixesRegressionTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun preferencesDataStoreAtomicallySyncsSpeechEngineAndVoiceBundleId() = runBlocking {
    val container = E2eStudioContainer()
    val repo = container.settingsRepository

    repo.setSpeechEngine(SpeechEnginePreference.QWEN3_TTS)
    val afterQwen = repo.settings.first()
    assertEquals(SpeechEnginePreference.QWEN3_TTS, afterQwen.speechEngine)
    assertEquals(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT, afterQwen.selectedVoiceBundleId)

    // Only the legacy non-cloning 0.6B bundle falls back to Ming.
    repo.setSelectedVoiceBundleId(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B)
    val legacy = repo.settings.first()
    assertEquals(SpeechEnginePreference.MING_3_0, legacy.speechEngine)
    assertEquals(ModelHarnessRegistry.BUNDLE_MING_TTS, legacy.selectedVoiceBundleId)

    repo.setSpeechEngine(SpeechEnginePreference.SYSTEM_TTS)
    val afterSystem = repo.settings.first()
    assertEquals(SpeechEnginePreference.SYSTEM_TTS, afterSystem.speechEngine)
    assertEquals("system-tts", afterSystem.selectedVoiceBundleId)

    repo.setSelectedVoiceBundleId(ModelHarnessRegistry.BUNDLE_MING_TTS)
    val afterMing = repo.settings.first()
    assertEquals(SpeechEnginePreference.MING_3_0, afterMing.speechEngine)
    assertEquals(ModelHarnessRegistry.BUNDLE_MING_TTS, afterMing.selectedVoiceBundleId)
  }

  @Test
  fun attachBeatVoiceoverParsesRiffWithJunkChunkPreservesCustomTrimAndMarksVoiced() = runBlocking {
    val container = E2eStudioContainer()
    val clipRepo = ClipRepository(container.clipDao, container.brollDao)
    val base = StudioSeedCatalog.starterClips().first().copy(
      id = "clip-trim-wav-test",
      status = ClipStatus.SCRIPTED,
      trimRange = TrimRange(startMs = 2_000L, endMs = 15_000L),
    )
    clipRepo.saveClip(base)

    // Write a 2.5-second 16 kHz mono PCM16 WAV with a 20-byte JUNK chunk before data
    val wavFile = File(container.context.cacheDir, "junk_chunk_beat.wav")
    writePcmWavWithJunkChunk(wavFile, sampleRate = 16_000, durationMs = 2_500L)

    base.beats.forEach { beat ->
      clipRepo.attachBeatVoiceover(base.id, beat.id, wavFile.absolutePath)
    }

    val updated = clipRepo.getClip(base.id)!!
    assertEquals(ClipStatus.VOICED, updated.status)
    // 2500ms audio + 350ms BEAT_TAIL_MS = 2850ms (proving JUNK chunk was skipped cleanly)
    assertEquals(2_850L, updated.beats.first().durationMs)
    // Custom trim start (2000ms) must NOT be reset to 0ms; end clamped to 4 * 2850ms = 11400ms
    assertEquals(2_000L, updated.trimRange.startMs)
    assertEquals(11_400L, updated.trimRange.endMs)
  }

  @Test
  fun beatlessClipWithNonZeroTrimStartDoesNotCollapseTo500ms() {
    val clip = ClipProject(
      id = "clip-beatless-trim",
      title = "Beatless Trim",
      ideaPrompt = "Test",
      deskTag = "BREAKING",
      status = ClipStatus.DRAFT,
      beats = emptyList(),
      trimRange = TrimRange(startMs = 2_000L, endMs = 8_000L),
    )
    val plan = StudioFrameCanvasGenerator.buildCompositionPlan(
      clip = clip,
      resolution = ExportResolution.HD_1080_VERTICAL,
      frameRate = ExportFrameRate.FPS_30,
    )
    assertEquals(6_000L, plan.totalDurationMs)
  }

  @Test
  fun partialStrayAppDirDoesNotShadowCompleteSideloadBundle() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val sideloadRoot = File(app.cacheDir, "test_sideload_models").apply {
      deleteRecursively()
      mkdirs()
    }
    val registry = ModelHarnessRegistry(app, PlayAiPackDeliveryManager(app), sideloadRoot)
    val bundleId = ModelHarnessRegistry.BUNDLE_DITTO_LITERT

    val appBundleDir = File(app.filesDir, "models/$bundleId").apply {
      deleteRecursively()
      mkdirs()
    }
    val sideloadBundleDir = File(sideloadRoot, bundleId).apply {
      deleteRecursively()
      mkdirs()
    }
    try {
      // Put 1 stray file in app filesDir and ALL 6 valid TFL3 subgraphs in sideloadRoot
      File(appBundleDir, "appearance_extractor.tflite").writeBytes(
        byteArrayOf(0, 0, 0, 0, 'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(), 0),
      )
      val spec = registry.findBundle(bundleId)!!
      spec.defaultFiles.forEach { fileSpec ->
        File(sideloadBundleDir, fileSpec.localRelPath).apply {
          parentFile?.mkdirs()
          writeBytes(
            byteArrayOf(0, 0, 0, 0, 'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(), 0),
          )
        }
      }
      val status = registry.inspectBundleOnDisk(bundleId)
      assertTrue("Expected complete sideload dir to win over 1-file appDir", status.ready)
      assertEquals(sideloadBundleDir.absolutePath, status.rootPath)
    } finally {
      appBundleDir.deleteRecursively()
      sideloadRoot.deleteRecursively()
    }
  }

  @Test
  fun backStackReturnToOrOpenEditorPopsDuplicatesAndOpenSparkUpdatesIdea() {
    val stack = mutableListOf<NavKey>(
      StudioNavKey.Home,
      StudioNavKey.Editor("clip-1"),
      StudioNavKey.VoiceRecord("clip-1"),
      StudioNavKey.AvatarPreview("clip-1"),
    )
    val controller = ClipStudioBackStackController(stack)
    controller.returnToOrOpen(StudioNavKey.Editor("clip-1"))
    assertEquals(listOf(StudioNavKey.Home, StudioNavKey.Editor("clip-1")), stack)

    controller.push(StudioNavKey.Spark)
    assertEquals(StudioNavKey.Spark, controller.current)
    // Re-opening Spark never stacks a second Spark entry.
    controller.returnToOrOpen(StudioNavKey.Spark)
    assertEquals(StudioNavKey.Spark, controller.current)
    assertEquals(1, stack.count { it is StudioNavKey.Spark })
  }

  @Test
  fun sparkViewModelAcceptsNewInitialIdeaAfterExistingBeats() {
    val container = E2eStudioContainer()
    val stubEngine = object : LlmEngine {
      override val state: StateFlow<LlmEngineState> = MutableStateFlow(
        LlmEngineState(mode = LlmEngineMode.LITERT_ON_DEVICE, activeModelId = "stub", isReady = true),
      )
      override suspend fun autoLoadInstalledModel(preferredBackend: LlmBackend): Result<Unit> = Result.success(Unit)
      override suspend fun loadModel(modelId: String, displayName: String, modelPath: String, backend: LlmBackend): Result<Unit> = Result.success(Unit)
      override suspend fun unload() = Unit
      override fun cancelGeneration() = Unit
      override fun streamCompletion(
        prompt: String,
        systemInstruction: String,
        samplerConfig: LlmSamplerConfig,
      ): Flow<LlmTokenEvent> = flowOf(
        LlmTokenEvent.Completed(fullText = "", totalTokens = 0, mode = LlmEngineMode.LITERT_ON_DEVICE),
      )
      override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> = flowOf(
        LlmTokenEvent.Completed(
          fullText = """
          BEAT 1 | HOOK | Lead Headline | First beat narration for $idea. | Studio wide | 6s
          BEAT 2 | CONTEXT | Second Headline | Second beat narration. | City b-roll | 6s
          BEAT 3 | PROOF | Third Headline | Third beat narration. | Data chart | 6s
          BEAT 4 | TAKEAWAY | Fourth Headline | Fourth beat narration. | Anchor close | 6s
          """.trimIndent(),
          totalTokens = 32,
          mode = LlmEngineMode.LITERT_ON_DEVICE,
        ),
      )
      override fun streamBeatRewrite(beat: StoryBeat, tone: RewriteTone, clipTitle: String): Flow<LlmTokenEvent> =
        flowOf(
          LlmTokenEvent.Completed(
            fullText = beat.narration,
            totalTokens = 12,
            mode = LlmEngineMode.LITERT_ON_DEVICE,
          ),
        )
    }
    val vm = SparkViewModel(
      llmEngine = stubEngine,
      clipRepository = container.clipRepository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )
    vm.onIntent(SparkIntent.UpdateIdea("Old story"))
    vm.onIntent(SparkIntent.GenerateBeats)
    val deadline = System.currentTimeMillis() + 3_000L
    while (vm.uiState.value.beats.isEmpty() && System.currentTimeMillis() < deadline) {
      Thread.sleep(20)
    }
    val oldDraftId = vm.uiState.value.draftClipId
    assertEquals(4, vm.uiState.value.beats.size)

    vm.onIntent(SparkIntent.SetInitialIdea("Brand new headline from Home"))
    assertEquals("Brand new headline from Home", vm.uiState.value.ideaInput)
    assertNotEquals(oldDraftId, vm.uiState.value.draftClipId)
  }

  @Test
  fun settingsScreenUpdateButtonIsEnabledCancelDuringDownload() {
    var cancelClicks = 0
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
        SettingsScreenContent(
          settings = StudioSettings(),
          updateState = AppUpdateState.Downloading(
            downloadedBytes = 21_000_000L,
            totalBytes = 50_000_000L,
            progressPercent = 42,
          ),
          onUpdateAction = { cancelClicks++ },
        )
      }
    }
    composeRule.onNodeWithText("Cancel").assertExists()
    composeRule.onNodeWithTag("settings_update_action_button").assertIsEnabled().performClick()
    assertEquals(1, cancelClicks)
  }

  @Test
  fun designLabCutawayNudgeAvoidsWordSnapDeadlockAndTimecodeUsesIntegerMath() {
    assertEquals("00:00.9", formatConceptTimecode(999L))
    assertEquals("00:00.0", formatConceptTimecode(-50L))

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    try {
      val state = CutawayDemoState(scope)
      // Beat with only 2 words across 6 seconds -> spacing is 3000ms (> 250ms nudge!)
      state.editBeatScript(0, "Solar trains")
      state.addCutaway(0)
      val added = state.cutaways.last()
      val beforeOut = added.cutOutMs
      state.nudgeCut(added.id, atIn = false, deltaMs = -250L)
      val afterOut = state.cutaways.first { it.id == added.id }.cutOutMs
      assertTrue("Expected nudgeCut not to deadlock or violate min window", afterOut <= beforeOut && afterOut >= added.cutInMs + 500L)
    } finally {
      scope.cancel()
    }
  }

  private fun writePcmWavWithJunkChunk(file: File, sampleRate: Int, durationMs: Long) {
    val numSamples = (sampleRate * durationMs / 1_000L).toInt()
    val dataBytes = numSamples * 2
    val junkBytes = 20
    val out = ByteArrayOutputStream()
    fun writeLeInt(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
    fun writeLeShort(v: Short) = out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v).array())

    val riffSize = 4 + (8 + 16) + (8 + junkBytes) + (8 + dataBytes)
    out.write("RIFF".toByteArray())
    writeLeInt(riffSize)
    out.write("WAVE".toByteArray())
    out.write("fmt ".toByteArray())
    writeLeInt(16)
    writeLeShort(1) // PCM
    writeLeShort(1) // mono
    writeLeInt(sampleRate)
    writeLeInt(sampleRate * 2)
    writeLeShort(2)
    writeLeShort(16)
    out.write("JUNK".toByteArray())
    writeLeInt(junkBytes)
    out.write(ByteArray(junkBytes))
    out.write("data".toByteArray())
    writeLeInt(dataBytes)
    out.write(ByteArray(dataBytes))
    file.writeBytes(out.toByteArray())
  }
}
