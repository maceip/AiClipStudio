package com.clipstudio.e2e

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.data.repository.CreatorCloneRepository
import com.clipstudio.core.media.avatar.LowerThirdBeatLookup
import com.clipstudio.core.media.transformer.StudioCompositionPlanner
import com.clipstudio.core.media.worker.RenderClipWorker
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.TrimRange
import com.clipstudio.feature.editor.AvatarPreviewScreenContent
import com.clipstudio.feature.editor.AvatarPreviewUiState
import com.clipstudio.feature.editor.AvatarPreviewViewModel
import com.clipstudio.feature.editor.BrollLibraryScreen
import com.clipstudio.feature.editor.BrollLibraryViewModel
import com.clipstudio.feature.editor.CloneStudioScreen
import com.clipstudio.feature.editor.CloneStudioScreenContent
import com.clipstudio.feature.editor.CloneStudioActions
import com.clipstudio.feature.editor.CreatorSetupStep
import com.clipstudio.feature.editor.CloneStudioTab
import com.clipstudio.feature.editor.CloneStudioUiState
import com.clipstudio.feature.editor.CloneStudioViewModel
import com.clipstudio.feature.editor.ClipEditorTools
import com.clipstudio.feature.editor.EditorExportSheet
import com.clipstudio.feature.editor.EditorIntent
import com.clipstudio.feature.editor.EditorViewModel
import com.clipstudio.feature.editor.ExportReturnUiState
import com.clipstudio.feature.editor.ExportSession
import com.clipstudio.feature.editor.SpeechEditingScreenContent
import com.clipstudio.feature.editor.SpeechEditingSession
import com.clipstudio.feature.editor.SpeechEditingStep
import com.clipstudio.feature.editor.SpeechEditingUiState
import com.clipstudio.feature.editor.SpeechSentence
import com.clipstudio.feature.editor.SpeechTake
import com.clipstudio.feature.editor.TakeOrigin
import com.clipstudio.feature.editor.TakeStatus
import com.clipstudio.feature.editor.NeuralVoiceOption
import com.clipstudio.feature.editor.VoiceRecordScreenContent
import com.clipstudio.feature.editor.VoiceRecordUiState
import com.clipstudio.feature.editor.VoiceRecordViewModel
import com.clipstudio.feature.render.RenderQueueScreenContent
import com.clipstudio.feature.render.RenderQueueSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
// LEGACY graphics: the native Android graphics runtime aborts the JVM when a background thread
// decodes a portrait file, so the native graphics mode is not used in this suite.
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier2BoundaryF09ToF13Test {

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

  private fun createEditorVm(): EditorViewModel = EditorViewModel(
    clipRepository = container.clipRepository,
    creatorCloneStore = container.creatorCloneStore,
    settingsRepository = container.settingsRepository,
    playerController = container.playerController,
    filmstripExtractor = container.filmstripExtractor,
    renderScheduler = container.renderScheduler,
  )

  private fun renderCloneContent(uiState: CloneStudioUiState) {
    composeRule.setContent {
      E2eThemedSurface {
        CloneStudioScreenContent(uiState = uiState, actions = CloneStudioActions())
      }
    }
  }


  @Test
  fun t2_f09_01_cloneStudioHidesVoiceCloneReadyWhenSpeakerEncoderAbsent() {
    val wav = E2eFixtures.stageCreatorVoiceEnrollment(container.context)
    val profile = CreatorCloneProfile(
      voiceRefWavPath = wav.absolutePath,
      voiceSpeakerBinPath = File(wav.parentFile, "ming_voice.bin").absolutePath,
      voiceRefDurationMs = 1_600L,
      voiceUsesNeuralEncoder = false,
    )
    renderCloneContent(
      CloneStudioUiState(
        selectedTab = CloneStudioTab.VOICE,
        cloneProfile = profile,
        hasNeuralSpeakerEncoder = false,
      ),
    )

    assertTrue(
      "Story 2 (FP-16): must not claim 'Voice Clone Ready' without speaker_encoder.tflite",
      composeRule.onAllNodesWithText("Voice Clone Ready", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }

  @Test
  fun t2_f09_02_cloneStudioDefaultsToMingVoiceEngineAndGatesTheVoiceBooth() {
    val vm = createCloneStudioVm()
    val state = awaitFlowStatePumpingMain(vm.uiState) {
      it.bundleReadiness.containsKey(NeuralVoiceOption.MING_3_0)
    }

    // The shipped default is the neural voice engine; the Voice Booth is the honest gate that
    // asks for a clone before it can speak in the creator's voice.
    assertEquals(
      "Story 2 (FP-15): CloneStudio must default to the Ming neural voice engine",
      NeuralVoiceOption.MING_3_0,
      state.selectedVoiceEngine,
    )

    composeRule.setContent {
      E2eThemedSurface {
        VoiceRecordScreenContent(
          uiState = VoiceRecordUiState(
            clip = null,
            selectedVoice = NeuralVoiceOption.MING_3_0,
          ),
          onBack = {},
        )
      }
    }
    composeRule.onNodeWithTag("voice_needs_clone").assertIsDisplayed()
    assertTrue(
      "Story 2 (FP-15): The Voice Booth must not offer to speak without a voice clone",
      composeRule.onAllNodesWithTag("voice_bake_all_button").fetchSemanticsNodes().isEmpty(),
    )
  }

  @Test
  fun t2_f09_03_avatarEnrollUsesPortraitAndKeepsZeroDeveloperCopy() {
    val crop = E2eFixtures.createValidPortraitBitmap(256, 256)
    renderCloneContent(
      CloneStudioUiState(
        selectedTab = CloneStudioTab.AVATAR,
        step = CreatorSetupStep.CROP,
        portraitPreview = crop,
        faceDetected = true,
      ),
    )

    scrollUntilNodeExists(composeRule, hasTestTag("clone_portrait_save"))
    // The portrait is committed from the crop step; the weights live in the model manager.
    composeRule.onNodeWithTag("clone_portrait_save").assertIsEnabled()
    assertTrue(
      composeRule.onAllNodesWithText("export_ditto_litert.py", substring = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    assertTrue(
      composeRule.onAllNodesWithText("/data/local/tmp", substring = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
    assertTrue(
      composeRule.onAllNodesWithText("adb push", substring = true, ignoreCase = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }


  @Test
  fun t2_f09_04_avatarWithoutPortraitOffersSelectionInsteadOfAnAudition() {
    renderCloneContent(
      CloneStudioUiState(
        selectedTab = CloneStudioTab.AVATAR,
        step = CreatorSetupStep.CHOOSE_PORTRAIT,
        cloneProfile = CreatorCloneProfile(),
      ),
    )

    // Nothing is saved, so there is no sample to play and nothing to pair.
    assertTrue(composeRule.onAllNodesWithTag("clone_audition_play").fetchSemanticsNodes().isEmpty())
    composeRule.onNodeWithTag("clone_portrait_pick").assertIsDisplayed()
    composeRule.onNodeWithTag("clone_portrait_selfie").assertIsDisplayed()
  }


  @Test
  fun t2_f09_05_voiceErrorRendersInsideTheVoiceStepBelowTheSaveAction() {
    val message = "The voice could not be saved. Your take is still here."
    renderCloneContent(
      CloneStudioUiState(
        step = CreatorSetupStep.NAME_AND_SAVE,
        stagedVoiceWavPath = File(container.context.cacheDir, "staged_take.wav").absolutePath,
        stagedVoiceDurationMs = 5_000L,
        voiceName = "Maya Chen",
        errorMessage = message,
      ),
    )

    scrollUntilNodeExists(composeRule, hasTestTag("clone_voice_save"))
    val saveBounds = composeRule.onNodeWithTag("clone_voice_save").getUnclippedBoundsInRoot()
    val errorBounds = composeRule.onNodeWithText(message, substring = true).getUnclippedBoundsInRoot()

    // Story 2 (FP-14): the voice error must render inside the voice step, below the save action.
    assertTrue(
      "Voice error (" + errorBounds + ") leaked above the save action (" + saveBounds + ")",
      errorBounds.top >= saveBounds.top,
    )
  }


  @Test
  fun t2_f10_01_voiceRecordHidesVoiceCloneReadyWithoutSpeakerEncoder() {
    val clip = StudioSeedCatalog.starterClips().first()
    val wav = E2eFixtures.stageCreatorVoiceEnrollment(container.context)
    val profile = CreatorCloneProfile(
      voiceRefWavPath = wav.absolutePath,
      voiceSpeakerBinPath = File(wav.parentFile, "ming_voice.bin").absolutePath,
      voiceRefDurationMs = 1_600L,
      voiceUsesNeuralEncoder = false,
    )

    composeRule.setContent {
      E2eThemedSurface {
        VoiceRecordScreenContent(
          uiState = VoiceRecordUiState(
            clip = clip,
            selectedBeatId = clip.beats.first().id,
            creatorCloneProfile = profile,
            hasNeuralSpeakerEncoder = false,
          ),
          onBack = {},
        )
      }
    }

    scrollUntilNodeExists(composeRule, hasTestTag("voice_bake_all_button"))
    assertTrue(
      "Story 2 (FP-16): VoiceRecordScreen must not display 'Voice Clone Ready' without speaker encoder",
      composeRule.onAllNodesWithText("Voice Clone Ready", substring = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }

  @Test
  fun t2_f10_02_voiceRecorderEngineStopRecordingFinalizationBarrier() {
    E2eFixtures.registerShadowAudioSource(amplitudeShort = 4_000)
    val engine = container.voiceRecorder

    engine.startRecording(clipId = "clip-barrier", beatId = "beat-1")
    pumpMainUntil(timeoutMs = 3_000L, description = "AudioRecord captures samples") {
      engine.state.value.isRecording && engine.state.value.elapsedMs >= 40L
    }

    engine.stopRecording()
    assertFalse(engine.state.value.isRecording)
    assertFalse(engine.state.value.isPaused)

    // Finalization barrier: WAV must already be finalized/readable once stopRecording() completes (or wait up to 1s only if async)
    val recordedPath = engine.state.value.lastRecordedPath
    assertNotNull(
      "WAV file path should be finalized when stopRecording() returns without race",
      recordedPath,
    )
    val wavFile = File(recordedPath!!)
    assertTrue("Finalized WAV must exceed 44-byte header", wavFile.isFile && wavFile.length() > 44L)
  }

  @Test
  fun t2_f10_03_voiceRecordRefreshBundleReadinessUpdatesOnRevisit() {
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }

    val vm = createVoiceRecordVm()
    vm.bind(clip.id)
    val initial = awaitFlowStatePumpingMain(vm.uiState) {
      it.bundleReadiness.containsKey(NeuralVoiceOption.MING_3_0)
    }
    assertFalse(initial.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true)

    E2eFixtures.stageSparseBundle(container.context, ModelHarnessRegistry.BUNDLE_MING_TTS)
    vm.refreshBundleReadiness()

    val refreshed = awaitFlowStatePumpingMain(vm.uiState) {
      it.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true
    }
    assertTrue(refreshed.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true)
  }

  @Test
  @Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-420dpi")
  fun t2_f10_04_compactFontScale15VoiceBoothNoOverlapOrOpenCloneClip() {
    val clip = StudioSeedCatalog.starterClips().first()

    composeRule.setContent {
      E2eThemedSurface(fontScale = 1.5f) {
        VoiceRecordScreenContent(
          uiState = VoiceRecordUiState(
            clip = clip,
            selectedBeatId = clip.beats.first().id,
            selectedVoice = NeuralVoiceOption.SYSTEM_TTS,
          ),
          onBack = {},
        )
      }
    }

    scrollUntilNodeExists(composeRule, hasTestTag("voice_bake_all_button"))
    val speakAll = composeRule.onNodeWithTag("voice_bake_all_button")
      .assertIsDisplayed()
      .getUnclippedBoundsInRoot()
    assertTrue("Speak-all action height < 48dp: $speakAll", (speakAll.bottom - speakAll.top) >= 48.dp - 1.dp)
    assertTrue("Speak-all action clipped past 360dp: $speakAll", speakAll.right <= 360.dp)

    val opts = (0..2).map { idx ->
      scrollUntilNodeExists(composeRule, hasTestTag("voice_beat_card_$idx"))
      composeRule.onNodeWithTag("voice_beat_card_$idx").getUnclippedBoundsInRoot()
    }
    opts.forEach { b ->
      assertTrue("Voice beat card clipped past 360dp: $b", b.right <= 360.dp)
    }
    for (i in opts.indices) {
      for (j in i + 1 until opts.size) {
        assertFalse("Voice beat cards $i and $j overlapped: ${opts[i]} vs ${opts[j]}", dpRectsOverlap(opts[i], opts[j]))
      }
    }

    // Story 2 (FP-34): the concise "Clone my voice" label prevents "Open Clone" mid-word clipping
    assertTrue(
      composeRule.onAllNodesWithText("Open Clone Studio").fetchSemanticsNodes().isEmpty(),
    )
  }

  @Test
  fun t2_f10_05_voiceBoothForwardCtaFromSparkDisplayed() {
    val clip = StudioSeedCatalog.starterClips().first()
    composeRule.setContent {
      E2eThemedSurface {
        VoiceRecordScreenContent(
          uiState = VoiceRecordUiState(
            clip = clip,
            selectedBeatId = clip.beats.first().id,
            selectedVoice = NeuralVoiceOption.SYSTEM_TTS,
          ),
          onBack = {},
        )
      }
    }

    scrollUntilNodeExists(composeRule, hasTestTag("voice_bake_all_button"))
    composeRule.onNodeWithTag("voice_bake_all_button").assertIsDisplayed()
  }

  // ---- F11 Boundaries ----

  @Test
  fun t2_f11_01_teleprompterNeverOverlapsPortraitStage() {
    val crop = E2eFixtures.createValidPortraitBitmap(256, 256)
    val profile = AvatarEnrollmentProfile(
      profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      fRefPath = "/tmp/f_ref.bin",
      mRefPath = "/tmp/m_ref.bin",
      cRefPath = "/tmp/c_ref.bin",
      portraitPngPath = "/tmp/cropped_256.png",
    )
    val longScript = listOf(
      "Starting", "tonight", "every", "downtown", "express", "train",
      "runs", "entirely", "on", "stored", "daytime", "solar", "power",
    )
    composeRule.setContent {
      E2eThemedSurface {
        AvatarPreviewScreenContent(
          uiState = AvatarPreviewUiState(
            clip = StudioSeedCatalog.starterClips().first(),
            enrolledCropBitmap = crop,
            enrolledProfile = profile,
            scriptWords = longScript,
          ),
          onBack = {},
        )
      }
    }

    val portraitBounds = composeRule
      .onNodeWithContentDescription("Enrolled portrait")
      .getUnclippedBoundsInRoot()
    val teleprompterBounds = composeRule
      .onNodeWithText("Starting tonight every downtown", substring = true)
      .getUnclippedBoundsInRoot()

    // Story 2 (FP-27): teleprompter sits in dedicated strip below stage portrait & caption with zero overlap
    assertFalse(
      "Teleprompter ($teleprompterBounds) overlaps portrait ($portraitBounds)",
      dpRectsOverlap(portraitBounds, teleprompterBounds),
    )
    val enrolledLabelNodes = composeRule.onAllNodesWithText("Video Clone Enrolled", substring = true)
    if (enrolledLabelNodes.fetchSemanticsNodes().isNotEmpty()) {
      val labelBounds = enrolledLabelNodes[0].getUnclippedBoundsInRoot()
      assertFalse(
        "Teleprompter ($teleprompterBounds) overlaps stage caption ($labelBounds)",
        dpRectsOverlap(labelBounds, teleprompterBounds),
      )
    }
    assertTrue(
      "Teleprompter ($teleprompterBounds) must sit strictly below portrait ($portraitBounds)",
      teleprompterBounds.top >= portraitBounds.bottom,
    )
  }

  @Test
  fun t2_f11_02_enrollDisabledWithoutPhotoNeverSilentlyOverwritesWithCartoon() {
    val readyDitto = BundleDiskStatus(
      bundleId = ModelHarnessRegistry.BUNDLE_DITTO_LITERT,
      rootPath = File(container.context.filesDir, "models/ditto-talkinghead-litert").absolutePath,
      ready = true,
      presentFiles = 6,
      totalFiles = 6,
      missingFiles = emptyList(),
      presentBytes = 1024L,
      totalBytes = 1024L,
    )
    composeRule.setContent {
      E2eThemedSurface {
        AvatarPreviewScreenContent(
          uiState = AvatarPreviewUiState(
            clip = StudioSeedCatalog.starterClips().first(),
            selectedPhotoUri = null,
            enrolledCropBitmap = null,
            dittoBundleStatus = readyDitto,
          ),
          onBack = {},
        )
      }
    }

    // The avatar clone is configured once in Clones, so Avatar Preview offers only photo sources.
    composeRule.onNodeWithTag("avatar_take_selfie_button").assertIsDisplayed()
    composeRule.onNodeWithTag("ditto_pick_photo_button").assertIsDisplayed()
    assertTrue(
      "Avatar Preview must not offer a per-clip portrait enrollment action",
      composeRule.onAllNodesWithTag("ditto_enroll_portrait_button").fetchSemanticsNodes().isEmpty(),
    )
  }

  @Test
  fun t2_f11_03_unsupportedNpuOptionHiddenOnAvatarPreview() {
    composeRule.setContent {
      E2eThemedSurface {
        AvatarPreviewScreenContent(
          uiState = AvatarPreviewUiState(clip = StudioSeedCatalog.starterClips().first()),
          onBack = {},
        )
      }
    }

    assertTrue(
      "AGENTS.md lock #7: GPU | NPU | CPU hardware backend toggle must not appear on AvatarPreviewScreen",
      composeRule.onAllNodesWithTag("avatar_accel_0").fetchSemanticsNodes().isEmpty() &&
        composeRule.onAllNodesWithText("NPU").fetchSemanticsNodes().isEmpty(),
    )
  }

  @Test
  fun t2_f11_04_missingBeatWavOnAnimateBeatFailsGracefully() {
    E2eFixtures.stageCreatorAvatarEnrollment(container.context)
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }

    val vm = createAvatarPreviewVm()
    vm.bind(clip.id)
    awaitFlowStatePumpingMain(vm.uiState) {
      it.clip?.id == clip.id && it.enrolledProfile != null
    }

    vm.driveFromBeatAudio()
    val state = awaitFlowStatePumpingMain(vm.uiState) {
      !it.isDrivingDitto && it.dittoStatusMessage != null
    }
    assertFalse(state.isDrivingDitto)
    assertTrue(
      state.dittoStatusMessage!!.contains("WAV", ignoreCase = true) ||
        state.dittoStatusMessage!!.contains("voice", ignoreCase = true),
    )
  }

  @Test
  fun t2_f11_05_clearAvatarCloneIsolatesDefaultVsPerClipEnrollment() {
    E2eFixtures.stageCreatorAvatarEnrollment(container.context, CreatorCloneProfile.DEFAULT_PROFILE_ID)
    E2eFixtures.stageCreatorAvatarEnrollment(container.context, "clip_specific_123")

    val repo = CreatorCloneRepository(container.preferencesDataStore, container.context)
    assertNotNull(repo.resolveEffectiveAvatarProfile(null))
    assertNotNull(repo.resolveEffectiveAvatarProfile("clip_specific_123"))

    runBlocking { repo.clearAvatarClone() }

    assertNull(repo.resolveEffectiveAvatarProfile(null))
    val clipSpecific = repo.resolveEffectiveAvatarProfile("clip_specific_123")
    assertNotNull(clipSpecific)
    assertEquals("clip_specific_123", clipSpecific!!.profileId)
  }

  // ---- F12 Boundaries ----

  @Test
  @Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-420dpi")
  fun t2_f12_01_compactPhoneRebuiltEditorLayoutNoFloatingToolbarNoToolOverlap() {
    val clip = StudioSeedCatalog.starterClips().first()

    composeRule.setContent {
      E2eThemedSurface(fontScale = 1.5f) {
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
    }

    // 1. Floating toolbar removed in Story 2 (FP-31)
    assertTrue(
      "Story 2 (FP-31): editor_floating_toolbar must not exist",
      composeRule.onAllNodesWithTag("editor_floating_toolbar").fetchSemanticsNodes().isEmpty(),
    )

    // 2. The editor tools do not overlap and stay inside 360dp @ fontScale=1.5f
    val backBounds = composeRule.onNodeWithTag("editor_back_action").getUnclippedBoundsInRoot()
    val exportBounds = composeRule.onNodeWithTag("editor_export_button").getUnclippedBoundsInRoot()
    assertFalse("Back overlapped export", dpRectsOverlap(backBounds, exportBounds))
    assertTrue("Back clipped left of the viewport: $backBounds", backBounds.left >= 0.dp)
    assertTrue("Export clipped past 360dp: $exportBounds", exportBounds.right <= 360.dp)

    // 3. The script is reachable without a horizontal swipe.
    scrollUntilNodeExists(composeRule, hasTestTag("editor_sentence_0"))
    composeRule.onNodeWithTag("editor_sentence_0").assertIsDisplayed()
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

  @Test
  fun t2_f12_02_rippleDeleteAndSplitBoundsIntegrity() {
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }

    val vm = createEditorVm()
    vm.onIntent(EditorIntent.BindClip(clip.id))
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.id == clip.id }

    vm.onIntent(EditorIntent.RippleDeleteBeat(clip.beats.last().id))
    val afterDelete = awaitFlowStatePumpingMain(vm.uiState) { it.clip?.beats?.size == 3 }
    assertTrue(afterDelete.trimRange.endMs >= afterDelete.trimRange.startMs)
    assertTrue(afterDelete.trimRange.endMs <= afterDelete.clip!!.totalDurationMs)

    // Split at playhead 0L should safely preserve 3 beats and surface guidance
    vm.onIntent(EditorIntent.SeekTo(0L))
    vm.onIntent(EditorIntent.SplitAtPlayhead)
    pumpMainUntil { vm.uiState.value.statusMessage != null }
    assertEquals(3, vm.uiState.value.clip!!.beats.size)
  }

  @Test
  fun t2_f12_03_emptyBrollTrackRendersZeroFakeGreenBars() {
    val clip = StudioSeedCatalog.starterClips().first()

    composeRule.setContent {
      E2eThemedSurface {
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
    }

    // The rebuilt editor has no timeline track at all, so no fake B-Roll slot is drawn.
    assertTrue(
      "Story 2 (FP-31): the retired B-Roll track must not be rendered",
      composeRule.onAllNodesWithTag("timeline_broll_slot").fetchSemanticsNodes().isEmpty(),
    )
    assertTrue(
      "Story 2 (FP-31): the retired B-Roll track copy must not be rendered",
      composeRule.onAllNodesWithText("No B-Roll clip attached", substring = true, ignoreCase = true)
        .fetchSemanticsNodes().isEmpty(),
    )
  }

  @Test
  fun t2_f12_04_brollLibrarySwitchDetachesSourceVideoUriCleanly() {
    // ensureSeeded() deletes the legacy sample stories, so this clip is staged under a fresh id.
    val clipId = "clip-broll-switch-test"
    runBlocking {
      container.clipRepository.ensureSeeded()
      container.clipRepository.saveClip(
        StudioSeedCatalog.starterClips().first().copy(id = clipId),
      )
    }
    val vm = BrollLibraryViewModel(container.clipRepository)
    vm.bind(clipId)
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.id == clipId && it.assets.isNotEmpty() }

    val videoFile = File(container.context.cacheDir, "attached_clip.mp4").apply {
      writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18))
    }
    vm.attachCapturedFile(videoFile)
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.sourceVideoUri != null }

    composeRule.setContent {
      E2eThemedSurface {
        BrollLibraryScreen(clipId = clipId, onBack = {}, viewModel = vm)
      }
    }

    scrollUntilNodeExists(composeRule, hasText("d_clip.mp4", substring = true))
    val titleBounds = composeRule.onNodeWithText("d_clip.mp4", substring = true).getUnclippedBoundsInRoot()
    val switches = composeRule.onAllNodes(isToggleable())
    val switchCount = switches.fetchSemanticsNodes().size
    val matchIdx = (0 until switchCount).first { idx ->
      val b = switches[idx].getUnclippedBoundsInRoot()
      b.top <= titleBounds.bottom && b.bottom >= titleBounds.top
    }
    switches[matchIdx].performClick()

    composeRule.waitUntil(5_000L) {
      runBlocking { container.clipRepository.getClip(clipId)?.sourceVideoUri == null }
    }
    assertNull(runBlocking { container.clipRepository.getClip(clipId)?.sourceVideoUri })
  }

  @Test
  fun t2_f12_05_lowerThirdBeatLookupEdgeTimestamps() {
    val beats = StudioSeedCatalog.starterClips().first().beats
    // Beat 0: 0..5000, Beat 1: 5000..13000, Beat 2: 13000..22000, Beat 3: 22000..28000
    assertEquals(beats[0].id, LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, -500_000L, 0L)?.id)
    assertEquals(beats[0].id, LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 0L, 0L)?.id)
    assertEquals(beats[1].id, LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 1_000_000L, 5_000L)?.id)
    assertEquals(beats.last().id, LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 999_000_000L, 0L)?.id)
    assertNull(LowerThirdBeatLookup.resolveBeatAtTimeUs(emptyList(), 0L, 0L))
  }

  // ---- F13 Boundaries ----

  @Test
  fun t2_f13_01_longBeatWavAndZeroBeatClipHandledInCompositionPlanner() {
    val zeroBeatClip = ClipProject(
      id = "clip_zero_beats",
      title = "No Beats",
      ideaPrompt = "Edge test",
      deskTag = "BREAKING",
      status = ClipStatus.DRAFT,
      beats = emptyList(),
      trimRange = TrimRange(0L, 6_000L),
    )
    val zeroPlan = StudioCompositionPlanner.buildPlan(zeroBeatClip)
    assertEquals(1, zeroPlan.audioSegments.size)

    val base = StudioSeedCatalog.starterClips().first()
    val longWav = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "long_beat0.wav"),
      durationMs = 4_500L,
    )
    val shortBeatClip = base.copy(
      beats = base.beats.mapIndexed { idx, beat ->
        if (idx == 0) beat.copy(durationMs = 2_000L, voiceoverPath = longWav.absolutePath) else beat
      },
      trimRange = TrimRange(0L, 25_000L),
    )
    val longPlan = StudioCompositionPlanner.buildPlan(shortBeatClip)
    // Story 2 (FP-30): voiced WAV longer than beat.durationMs must not be abruptly truncated at 2000ms
    assertTrue(
      "Voiced WAV 4500ms should not truncate at 2000ms; got ${longPlan.audioSegments[0].durationMs}ms",
      longPlan.audioSegments[0].durationMs >= 4_500L,
    )
  }

  @Test
  fun t2_f13_02_resolvePortraitPngFileReturnsNullWhenEnrollmentMissing() {
    val resolved = RenderClipWorker.resolvePortraitPngFile(container.context, "nonexistent_clip_id")
    assertNull(resolved)
  }

  @Test
  fun t2_f13_03_honestStaticPortraitVsAnimatedDittoExportSummary() {
    E2eFixtures.stageCreatorAvatarEnrollment(container.context)
    val clip = StudioSeedCatalog.starterClips().first()

    composeRule.setContent {
      E2eThemedSurface {
        EditorExportSheet(
          uiState = ExportReturnUiState(
            clipTitle = clip.title,
            session = ExportSession(projectId = clip.id),
          ),
          onIntent = {},
          onDismiss = {},
        )
      }
    }

    composeRule.onNodeWithTag("export_composition", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithText("Export Video").assertIsDisplayed()
    // Story 2 (FP-32): without Ditto 6/6 animated frames, must NOT falsely say "Ditto Enrolled"
    assertTrue(
      composeRule.onAllNodesWithText("Ditto Enrolled", substring = true)
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }

  @Test
  fun t2_f13_04_failedAndStoppedExportsOfferNoPlayableResult() {
    val failedRecord = ExportJobRecord(
      id = "job_fail_1",
      projectId = "clip-metro-solar",
      projectTitle = "Failed Export",
      versionId = "version-failed-export",
      versionLabel = "1080p vertical",
      revision = 1,
      status = ExportJobStatus.FAILED,
      failure = "The encoder could not finish sentence-1",
      failedSentenceId = "sentence-1",
      createdAtEpochMs = 2_000L,
      updatedAtEpochMs = 2_000L,
    )
    val stoppedRecord = ExportJobRecord(
      id = "job_stop_1",
      projectId = "clip-ondevice-ai",
      projectTitle = "Stopped Export",
      versionId = "version-stopped-export",
      versionLabel = "1080p vertical",
      revision = 1,
      status = ExportJobStatus.CANCELED,
      createdAtEpochMs = 1_000L,
      updatedAtEpochMs = 1_000L,
    )
    val session = RenderQueueSession(jobs = listOf(failedRecord, stoppedRecord))

    composeRule.setContent {
      E2eThemedSurface {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    // A failed export offers the smallest unfinished unit again, never a playable result.
    scrollUntilNodeExists(composeRule, hasText("Retry"))
    composeRule.onAllNodesWithText("Retry")[0].assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_review_${failedRecord.id}"))
    composeRule.onNodeWithTag("job_review_${failedRecord.id}").assertIsDisplayed()
    assertTrue(
      composeRule.onAllNodesWithTag("job_result_${failedRecord.id}").fetchSemanticsNodes().isEmpty(),
    )

    // A stopped export has no result action at all; only the record can leave the list.
    scrollUntilNodeExists(composeRule, hasTestTag("job_row_${stoppedRecord.id}"))
    composeRule.onNodeWithTag("job_remove_${stoppedRecord.id}").assertIsDisplayed()
    assertTrue(
      composeRule.onAllNodesWithTag("job_result_${stoppedRecord.id}").fetchSemanticsNodes().isEmpty(),
    )
    assertTrue(
      composeRule.onAllNodesWithTag("job_review_${stoppedRecord.id}").fetchSemanticsNodes().isEmpty(),
    )
  }

  @Test
  fun t2_f13_05_fileProviderResolvesUriForFilesDirExports() {
    val exportsDir = File(container.context.filesDir, "exports").apply { mkdirs() }
    val outFile = File(exportsDir, "out.mp4").apply { writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18)) }

    val uri = FileProvider.getUriForFile(
      container.context,
      "${container.context.packageName}.fileprovider",
      outFile,
    )

    assertEquals("content", uri.scheme)
    assertTrue(uri.toString().contains("exports/out.mp4"))
  }
}
