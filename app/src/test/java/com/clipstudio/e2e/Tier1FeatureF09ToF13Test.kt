package com.clipstudio.e2e

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.util.UnstableApi
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.data.repository.CreatorCloneRepository
import com.clipstudio.core.data.repository.InMemoryExportJobStore
import com.clipstudio.core.media.avatar.LowerThirdBitmapOverlay
import com.clipstudio.core.media.transformer.StudioAudioSegmentKind
import com.clipstudio.core.media.transformer.StudioCompositionPlanner
import com.clipstudio.core.media.transformer.StudioFrameCanvasGenerator
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.TrimRange
import com.clipstudio.feature.editor.AvatarPreviewScreenContent
import com.clipstudio.feature.editor.AvatarPreviewUiState
import com.clipstudio.feature.editor.AvatarPreviewViewModel
import com.clipstudio.feature.editor.BrollLibraryViewModel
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
import com.clipstudio.feature.render.RenderQueueIntent
import com.clipstudio.feature.render.RenderQueueScreen
import com.clipstudio.feature.render.RenderQueueViewModel
import kotlinx.coroutines.flow.first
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
// LEGACY graphics: the native Android graphics runtime aborts the JVM when a background thread
// decodes a portrait file, so the native graphics mode is not used in this suite.
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class Tier1FeatureF09ToF13Test {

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

  // ---- F09: Clone Studio (Voice & Video Clones) ----

  @Test
  fun t1_f09_01_cloneStudioViewModelSavesVoiceCloneAndUpdatesCreatorStore() {
    assumeTrue(
      "Requires the real on-device Ming-3.0 voice encoder (Android LiteRT runtime + 858 MB weights); " +
        "the JVM test host has neither",
      E2eFixtures.onDeviceMingVoiceEncoderInstalled(container.harnessRegistry),
    )
    val vm = createCloneStudioVm()
    val srcWav = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "clone_import.wav"),
      durationMs = 1_400L,
      sampleRateHz = 44_100,
    )

    vm.importVoiceWavUri(Uri.fromFile(srcWav))
    awaitFlowStatePumpingMain(vm.uiState) { !it.stagedVoiceWavPath.isNullOrBlank() }

    vm.saveVoiceClone()
    awaitFlowStatePumpingMain(vm.uiState) {
      !it.isEnrollingVoice && it.cloneProfile.hasVoiceClone
    }

    val profile = runBlocking { container.creatorCloneStore.profile.first() }
    assertTrue(profile.hasVoiceClone)
    assertTrue(profile.voiceRefDurationMs >= 1_000L)
    assertTrue(
      File(container.context.filesDir, "enrollments/voice/${CreatorCloneProfile.DEFAULT_PROFILE_ID}/ref_44k.wav").isFile,
    )
  }

  @Test
  fun t1_f09_02_cloneStudioCreatorRepositoryAutoDiscoversEnrolledFiles() {
    E2eFixtures.stageCreatorVoiceEnrollment(container.context)
    E2eFixtures.stageCreatorAvatarEnrollment(container.context)

    val freshRepo = CreatorCloneRepository(container.preferencesDataStore, container.context)
    val discovered = runBlocking { freshRepo.profile.first() }

    assertTrue(discovered.hasVoiceClone)
    assertTrue(discovered.hasVideoClone)
    assertNotNull(discovered.voiceRefWavPath)
    assertNotNull(discovered.avatarPortraitPngPath)
  }

  @Test
  fun t1_f09_03_cloneStudioScreenContentTab1EnablesPreSavePlayAndSaveControls() {
    val stagedWav = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "staged_take.wav"),
      durationMs = 5_000L,
    )

    var staged by mutableStateOf(false)
    composeRule.setContent {
      E2eThemedSurface {
        if (staged) {
          // 011: a valid take is staged, so the name, the playback and the save are live.
          CloneStudioScreenContent(
            uiState = CloneStudioUiState(
              step = CreatorSetupStep.NAME_AND_SAVE,
              stagedVoiceWavPath = stagedWav.absolutePath,
              stagedVoiceDurationMs = 5_000L,
              voiceName = "Maya Chen",
            ),
            actions = CloneStudioActions(),
          )
        } else {
          // 009: nothing is captured yet, so Save Voice stays unavailable.
          CloneStudioScreenContent(
            uiState = CloneStudioUiState(step = CreatorSetupStep.VOICE_SAMPLE),
            actions = CloneStudioActions(),
          )
        }
      }
    }
    composeRule.onNodeWithTag("clone_voice_import").assertIsDisplayed()
    composeRule.onNodeWithTag("clone_voice_record").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithTag("clone_voice_save").assertIsNotEnabled()

    staged = true
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("clone_voice_name_field").assertIsDisplayed()
    composeRule.onNodeWithTag("clone_voice_play").assertIsDisplayed()
    composeRule.onNodeWithTag("clone_voice_record_again").assertIsDisplayed()
    composeRule.onNodeWithTag("clone_voice_save").assertIsDisplayed().assertIsEnabled()
  }


  @Test
  fun t1_f09_04_cloneStudioScreenContentTab2DisplaysAvatarCloneControls() {
    composeRule.setContent {
      E2eThemedSurface {
        CloneStudioScreenContent(
          uiState = CloneStudioUiState(
            selectedTab = CloneStudioTab.AVATAR,
            step = CreatorSetupStep.CHOOSE_PORTRAIT,
          ),
          actions = CloneStudioActions(),
        )
      }
    }

    composeRule.onNodeWithTag("clone_portrait_pick").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithTag("clone_portrait_selfie").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithTag("clone_portrait_voice_link").assertIsDisplayed()
  }


  @Test
  fun t1_f09_05_cloneStudioTabSwitchPersistsAndClearsProfilesCleanly() {
    val wav = E2eFixtures.stageCreatorVoiceEnrollment(container.context)
    val png = E2eFixtures.stageCreatorAvatarEnrollment(container.context)
    runBlocking {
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
    }

    val vm = createCloneStudioVm()
    awaitFlowStatePumpingMain(vm.uiState) {
      it.cloneProfile.hasVoiceClone && it.cloneProfile.hasVideoClone
    }

    vm.selectTab(CloneStudioTab.VIDEO)
    assertEquals(CloneStudioTab.VIDEO, vm.uiState.value.selectedTab)
    vm.selectTab(CloneStudioTab.VOICE)
    assertEquals(CloneStudioTab.VOICE, vm.uiState.value.selectedTab)

    vm.clearVoiceClone()
    vm.clearVideoClone()
    val cleared = awaitFlowStatePumpingMain(vm.uiState) {
      !it.cloneProfile.hasVoiceClone && !it.cloneProfile.hasVideoClone
    }

    assertFalse(cleared.cloneProfile.hasVoiceClone)
    assertFalse(cleared.cloneProfile.hasVideoClone)
    assertFalse(
      File(container.context.filesDir, "enrollments/voice/${CreatorCloneProfile.DEFAULT_PROFILE_ID}/ref_44k.wav").exists(),
    )
    assertFalse(
      File(container.context.filesDir, "enrollments/avatar/${CreatorCloneProfile.DEFAULT_PROFILE_ID}/f_ref.bin").exists(),
    )
  }

  // ---- F10: Per-Beat Voice Booth & Recorder Sync ----

  @Test
  fun t1_f10_01_voiceRecordViewModelBindsClipAndSelectsBeatsCleanly() {
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }
    val vm = createVoiceRecordVm()

    vm.bind(clip.id)
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.id == clip.id }

    vm.selectBeat(clip.beats[2].id)
    val state = vm.uiState.value
    assertEquals(clip.id, state.clip?.id)
    assertEquals(clip.beats[2].id, state.selectedBeatId)
    assertEquals(2, state.selectedBeat?.orderIndex)
  }

  @Test
  fun t1_f10_02_voiceRecordViewModelRefreshBundleReadinessReflectsDiskWeights() {
    runSuspendingPumpingMain {
      container.settingsRepository.setSpeechEngine(com.clipstudio.core.model.SpeechEnginePreference.MING_3_0)
    }
    E2eFixtures.stageSparseBundle(container.context, ModelHarnessRegistry.BUNDLE_MING_TTS)
    val vm = createVoiceRecordVm()

    vm.refreshBundleReadiness()
    val state = awaitFlowStatePumpingMain(vm.uiState) {
      it.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true
    }

    assertTrue(state.bundleReadiness[NeuralVoiceOption.MING_3_0]?.ready == true)
    assertEquals(NeuralVoiceOption.MING_3_0, state.selectedVoice)
  }

  @Test
  fun t1_f10_03_voiceRecordViewModelAttachesAndEnrollsBeatVoiceoverTake() {
    assumeTrue(
      "Requires the real on-device Ming-3.0 voice encoder (Android LiteRT runtime + 858 MB weights); " +
        "the JVM test host has neither",
      E2eFixtures.onDeviceMingVoiceEncoderInstalled(container.harnessRegistry),
    )
    val clip = StudioSeedCatalog.starterClips().first()
    val wav = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "beat0_take.wav"),
      durationMs = 1_300L,
    )
    runBlocking {
      container.clipRepository.saveClip(clip)
      container.clipRepository.attachBeatVoiceover(clip.id, clip.beats[0].id, wav.absolutePath)
    }

    val vm = createVoiceRecordVm()
    vm.bind(clip.id)
    awaitFlowStatePumpingMain(vm.uiState) {
      it.clip?.beats?.getOrNull(0)?.voiceoverPath == wav.absolutePath
    }

    vm.selectBeat(clip.beats[0].id)
    vm.enrollVoiceReference()

    awaitFlowStatePumpingMain(vm.uiState) {
      !it.isEnrollingVoice && it.creatorCloneProfile.hasVoiceClone
    }

    val profile = runBlocking { container.creatorCloneStore.profile.first() }
    val persistedClip = runBlocking { container.clipRepository.getClip(clip.id) }!!
    assertTrue(profile.hasVoiceClone)
    assertEquals(4, persistedClip.beats.size)
    assertEquals(wav.absolutePath, persistedClip.beats[0].voiceoverPath)
  }

  @Test
  fun t1_f10_04_voiceRecordScreenContentRendersBeatCardsAndSpeakAllAction() {
    val base = StudioSeedCatalog.starterClips().first()
    val wav0 = E2eFixtures.writeValidPcm16MonoWav(File(container.context.cacheDir, "b0.wav")).absolutePath
    val wav1 = E2eFixtures.writeValidPcm16MonoWav(File(container.context.cacheDir, "b1.wav")).absolutePath
    val voicedClip = base.copy(
      beats = base.beats.mapIndexed { idx, beat ->
        when (idx) {
          0 -> beat.copy(voiceoverPath = wav0)
          1 -> beat.copy(voiceoverPath = wav1)
          else -> beat
        }
      },
    )
    val uiState = VoiceRecordUiState(
      clip = voicedClip,
      selectedBeatId = voicedClip.beats[0].id,
      selectedVoice = NeuralVoiceOption.SYSTEM_TTS,
    )

    composeRule.setContent {
      E2eThemedSurface {
        VoiceRecordScreenContent(
          uiState = uiState,
          onBack = {},
          showAvatarStepAction = true,
        )
      }
    }

    composeRule.onNodeWithTag("voice_spoken_count").assertIsDisplayed()

    scrollUntilNodeExists(composeRule, hasTestTag("voice_bake_all_button"))
    composeRule.onNodeWithTag("voice_bake_all_button").assertIsDisplayed()

    (0..3).forEach { idx ->
      scrollUntilNodeExists(composeRule, hasTestTag("voice_beat_card_$idx"))
      composeRule.onNodeWithTag("voice_beat_card_$idx").assertIsDisplayed()
    }

    // Beats that already carry a voiceover expose playback and redo controls.
    composeRule.onNodeWithTag("voice_mic_record_beat_0").assertIsDisplayed()
    composeRule.onNodeWithTag("voice_play_beat_0").assertIsDisplayed()
    composeRule.onNodeWithTag("voice_retake_beat_0").assertIsDisplayed()

    // The retired console widgets must not come back.
    listOf(
      "voice_level_meter",
      "voice_waveform_visualizer",
      "voice_record_toggle_button",
      "voice_neural_option_0",
      "voice_bake_tts_button",
    ).forEach { tag ->
      assertTrue(
        "Retired Voice Booth widget " + tag + " must not be rendered",
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty(),
      )
    }
  }

  @Test
  fun t1_f10_05_voiceRecorderEngineInitialStateAndPreviewPlaybackToggle() {
    val engine = container.voiceRecorder
    assertFalse(engine.state.value.isRecording)
    assertFalse(engine.state.value.isPlayingPreview)

    val wav = E2eFixtures.writeValidPcm16MonoWav(File(container.context.cacheDir, "preview_play.wav"))
    E2eFixtures.registerPlayableWavWithShadowMediaPlayer(wav, 1_500)

    engine.togglePreviewPlayback(wav.absolutePath)
    assertTrue(engine.state.value.isPlayingPreview)
    assertEquals(wav.absolutePath, engine.state.value.playingPath)

    engine.togglePreviewPlayback(wav.absolutePath)
    assertFalse(engine.state.value.isPlayingPreview)
  }

  // ---- F11: Video Avatar Studio & Synced Teleprompter ----

  @Test
  fun t1_f11_01_avatarPreviewViewModelBindsBeatWordsAndCreatorProfile() {
    E2eFixtures.stageCreatorAvatarEnrollment(container.context)
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }

    val vm = createAvatarPreviewVm()
    vm.bind(clip.id)

    val state = awaitFlowStatePumpingMain(vm.uiState) {
      it.clip?.id == clip.id &&
        it.enrolledProfile != null &&
        it.enrolledCropBitmap != null &&
        it.scriptWords.isNotEmpty()
    }

    assertNotNull(state.enrolledProfile)
    assertNotNull(state.enrolledCropBitmap)
    val beat0FirstWord = clip.beats[0].narration.split(Regex("\\s+")).first()
    assertTrue(beat0FirstWord in state.scriptWords)
  }

  @Test
  fun t1_f11_02_avatarPreviewViewModelSelectsBeatAndStylePersistingToRepo() {
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }

    val vm = createAvatarPreviewVm()
    vm.bind(clip.id)
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.id == clip.id }

    vm.selectBeatForDitto(clip.beats[2].id)
    vm.selectStyle(AvatarStyle.FIELD_REPORTER)

    val state = awaitFlowStatePumpingMain(vm.uiState) {
      it.selectedBeatId == clip.beats[2].id &&
        it.clip?.avatarStyle == AvatarStyle.FIELD_REPORTER
    }
    val persisted = runBlocking { container.clipRepository.getClip(clip.id) }!!

    assertEquals(AvatarStyle.FIELD_REPORTER, persisted.avatarStyle)
    val expectedBeat2Words = clip.beats[2].narration.split(Regex("\\s+")).filter { it.isNotBlank() }
    assertEquals(expectedBeat2Words, state.scriptWords)
  }

  @Test
  fun t1_f11_03_lipSyncPipelineInfersVisemeFramesAndExtractsMelEnvelope() {
    val wav = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "lipsync_speech.wav"),
      durationMs = 1_200L,
    )

    val (melEnvelope, frame) = runBlocking {
      val env = container.lipSyncPipeline.extractMelEnvelopeFromWav(wav.absolutePath, targetFrames = 60)
      val inferred = container.lipSyncPipeline.inferFrame(
        melBands = FloatArray(16) { 0.35f },
        audioRms = 0.55f,
        timeSeconds = 0.45f,
        phonemeHint = 'a',
      )
      env to inferred
    }

    assertEquals(60, melEnvelope.size)
    assertTrue(melEnvelope.all { it.isFinite() && it in 0f..1f })
    assertTrue(frame.visemeLabel.isNotBlank())
    assertTrue(frame.mouthOpenness in 0f..1f)

    // The 96x64 mouth-region bitmap is only produced by the on-device LiteRT avatar model,
    // which the JVM test host never installs.
    assumeTrue(
      "Requires the installed on-device LiteRT avatar model; the JVM test host ships no weights",
      container.lipSyncPipeline.isModelLoaded.value,
    )
    assertNotNull(container.lipSyncPipeline.latestMouthRegionBitmap())
  }

  @Test
  fun t1_f11_04_avatarPreviewScreenContentRendersTeleprompterAndAvatarActions() {
    val crop = E2eFixtures.createValidPortraitBitmap(256, 256)
    val profile = AvatarEnrollmentProfile(
      profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      fRefPath = "/tmp/f_ref.bin",
      mRefPath = "/tmp/m_ref.bin",
      cRefPath = "/tmp/c_ref.bin",
      portraitPngPath = "/tmp/cropped_256.png",
    )
    val uiState = AvatarPreviewUiState(
      clip = StudioSeedCatalog.starterClips().first(),
      enrolledCropBitmap = crop,
      enrolledProfile = profile,
      scriptWords = listOf("Every", "commuter", "train", "runs", "on", "solar"),
      dittoState = com.clipstudio.core.model.VideoAvatarHarnessState(
        subgraphs = DittoSubgraphSlot.entries.map { slot ->
          DittoSubgraphStatus(slot = slot, presentOnDisk = true, loaded = false)
        },
      ),
    )

    composeRule.setContent {
      E2eThemedSurface {
        AvatarPreviewScreenContent(uiState = uiState, onBack = {})
      }
    }

    composeRule.onNodeWithText("Every commuter train runs on solar").assertIsDisplayed()
    composeRule.onNodeWithTag("avatar_take_selfie_button").assertIsDisplayed()
    composeRule.onNodeWithTag("ditto_pick_photo_button").assertIsDisplayed()

    scrollUntilNodeExists(composeRule, hasTestTag("ditto_drive_audio_button"))
    composeRule.onNodeWithTag("ditto_drive_audio_button").assertIsDisplayed()

    // The six Ditto subgraph pills and the runtime loader are gone from the screen.
    listOf("ditto_enroll_portrait_button", "ditto_load_runtime_button").forEach { tag ->
      assertTrue(
        "Retired Avatar Preview widget " + tag + " must not be rendered",
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty(),
      )
    }
    DittoSubgraphSlot.entries.forEach { slot ->
      val shortName = slot.fileName.removeSuffix(".tflite")
      assertTrue(
        "Retired Ditto subgraph pill " + shortName + " must not be rendered",
        composeRule.onAllNodesWithTag("ditto_subgraph_pill_" + shortName).fetchSemanticsNodes().isEmpty(),
      )
    }
  }

  @Test
  fun t1_f11_05_portraitCropperProduces256x256CenterCropFromSourceBitmap() {
    val source = E2eFixtures.createValidPortraitBitmap(640, 480)
    try {
      val result = PortraitCropper.cropPortraitWithMetadata(source)
      assertEquals(256, result.bitmap256.width)
      assertEquals(256, result.bitmap256.height)
      assertFalse(result.cropRect.isEmpty)
      assertEquals(result.cropRect.width(), result.cropRect.height())
      result.bitmap256.recycle()
    } finally {
      source.recycle()
    }
  }

  // ---- F12: Timeline Editor, Trimmer & B-Roll Overlays ----

  @Test
  fun t1_f12_01_editorViewModelTrimUndoRedoAndCommitPersistToRepository() {
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }

    val vm = createEditorVm()
    vm.onIntent(EditorIntent.BindClip(clip.id))
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.id == clip.id }

    vm.onIntent(EditorIntent.UpdateTrimRange(990L, 16_500L, recordUndo = true))
    val trimmed = vm.uiState.value
    assertTrue(trimmed.canUndo)
    assertTrue(trimmed.hasUnsavedTrim)
    assertEquals(TrimRange(990L, 16_500L), trimmed.trimRange)

    vm.onIntent(EditorIntent.Undo)
    val undone = awaitFlowStatePumpingMain(vm.uiState) {
      it.canRedo && it.trimRange == clip.trimRange
    }
    assertTrue(undone.canRedo)

    vm.onIntent(EditorIntent.Redo)
    awaitFlowStatePumpingMain(vm.uiState) { it.trimRange == TrimRange(990L, 16_500L) }

    vm.onIntent(EditorIntent.CommitTrimRange)
    awaitFlowStatePumpingMain(vm.uiState) { !it.hasUnsavedTrim }

    val persisted = runBlocking { container.clipRepository.getClip(clip.id) }!!
    assertEquals(TrimRange(990L, 16_500L), persisted.trimRange)
  }

  @Test
  fun t1_f12_02_editorViewModelSplitAndRippleDeleteUpdateBeatsCleanly() {
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }

    val vm = createEditorVm()
    vm.onIntent(EditorIntent.BindClip(clip.id))
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.id == clip.id }

    // Beat 1 starts at 5_000ms and has duration 8_000ms -> seek inside Beat 1 at 8_000ms
    vm.onIntent(EditorIntent.SeekTo(8_000L))
    vm.onIntent(EditorIntent.SplitAtPlayhead)

    val afterSplit = awaitFlowStatePumpingMain(vm.uiState) { it.clip?.beats?.size == 5 }
    assertEquals(5, afterSplit.clip!!.beats.size)
    assertEquals((0..4).toList(), afterSplit.clip!!.beats.map { it.orderIndex })

    val targetId = afterSplit.selectedBeatId!!
    vm.onIntent(EditorIntent.RippleDeleteBeat(targetId))

    val afterDelete = awaitFlowStatePumpingMain(vm.uiState) { it.clip?.beats?.size == 4 }
    assertEquals(4, afterDelete.clip!!.beats.size)
    assertEquals((0..3).toList(), afterDelete.clip!!.beats.map { it.orderIndex })
  }

  @Test
  fun t1_f12_03_editorPlayerControllerPlaysVirtualTimelineAndChangesSpeed() {
    val clip = StudioSeedCatalog.starterClips().first()
    runBlocking { container.clipRepository.saveClip(clip) }

    val vm = createEditorVm()
    vm.onIntent(EditorIntent.BindClip(clip.id))
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.id == clip.id }

    vm.onIntent(EditorIntent.SetPlaybackSpeed(1.5f))
    vm.onIntent(EditorIntent.TogglePlayPause)

    val playing = awaitFlowStatePumpingMain(vm.uiState) {
      it.playerState.isPlaying &&
        it.playerState.playbackSpeed == 1.5f &&
        it.playerState.positionMs > 0L
    }
    assertTrue(playing.playerState.isPlaying)
    assertEquals(1.5f, playing.playerState.playbackSpeed)
    assertTrue(playing.playerState.positionMs > 0L)

    vm.onIntent(EditorIntent.TogglePlayPause)
  }

  @Test
  fun t1_f12_04_brollLibraryViewModelTogglesOverlaysAndAttachesCapturedFile() {
    // ensureSeeded() deletes the legacy sample stories, so this clip is staged under a fresh id.
    val clipId = "clip-broll-overlay-test"
    runBlocking {
      container.clipRepository.ensureSeeded()
      container.clipRepository.saveClip(
        StudioSeedCatalog.starterClips().first().copy(id = clipId),
      )
    }
    val vm = BrollLibraryViewModel(container.clipRepository)

    vm.bind(clipId)
    awaitFlowStatePumpingMain(vm.uiState) { it.clip?.id == clipId && it.assets.isNotEmpty() }

    vm.toggleOverlay("overlay-ticker-metro")
    val videoFile = File(container.context.cacheDir, "broll_capture.mp4").apply {
      writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18))
    }
    vm.attachCapturedFile(videoFile)

    val expectedUri = Uri.fromFile(videoFile).toString()
    awaitFlowStatePumpingMain(vm.uiState) {
      val c = it.clip
      c != null && "overlay-ticker-metro" in c.attachedOverlayIds && c.sourceVideoUri == expectedUri
    }

    val persisted = runBlocking { container.clipRepository.getClip(clipId) }!!
    assertTrue("overlay-ticker-metro" in persisted.attachedOverlayIds)
    assertEquals(expectedUri, persisted.sourceVideoUri)
  }

  @Test
  fun t1_f12_05_rebuiltEditorRendersPreviewTransportAndSentences() {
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

    composeRule.onNodeWithTag("editor_back_action").assertIsDisplayed()
    composeRule.onNodeWithTag("editor_export_button").assertIsDisplayed()
    composeRule.onNodeWithTag("speech_editing_screen").assertIsDisplayed()
    // The preview, the waveform and the script share the one playhead.
    composeRule.onNodeWithTag("editor_preview").assertIsDisplayed()
    composeRule.onNodeWithTag("editor_preview_waveform").assertIsDisplayed()

    scrollUntilNodeExists(composeRule, hasTestTag("editor_sentence_0"))
    composeRule.onNodeWithTag("editor_sentence_0").assertIsDisplayed()

    // The retired single-canvas trimmer must not come back.
    assertTrue(
      "Retired timeline_trimmer_canvas must not be rendered",
      composeRule.onAllNodesWithTag("timeline_trimmer_canvas").fetchSemanticsNodes().isEmpty(),
    )
    assertTrue(
      "Retired timeline card must not be rendered",
      composeRule.onAllNodesWithTag("editor_timeline_card").fetchSemanticsNodes().isEmpty(),
    )
  }

  @Test
  fun t1_f12_06_rebuiltEditorExportSheetOffersCompositionAndStart() {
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

    composeRule.onNodeWithTag("editor_export_sheet").assertExists()
    composeRule.onNodeWithTag("export_composition", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithText("Export Video").assertIsDisplayed()
    composeRule.onNodeWithTag("export_start", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("export_back_to_editor", useUnmergedTree = true).assertIsDisplayed()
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

  // ---- F13: Animated Ditto Export, Render Queue & Post-Export Share ----

  @Test
  fun t1_f13_01_compositionPlannerAssemblesVoicedWavAndSilenceSegments() {
    val base = StudioSeedCatalog.starterClips().first()
    val wav0 = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "seg0.wav"),
      durationMs = 2_000L,
    )
    val wav2 = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "seg2.wav"),
      durationMs = 2_500L,
    )
    val clip = base.copy(
      beats = base.beats.mapIndexed { idx, beat ->
        when (idx) {
          0 -> beat.copy(voiceoverPath = wav0.absolutePath)
          2 -> beat.copy(voiceoverPath = wav2.absolutePath)
          else -> beat.copy(voiceoverPath = null)
        }
      },
    )

    val plan = StudioCompositionPlanner.buildPlan(clip)

    assertEquals(4, plan.audioSegments.size)
    assertEquals(StudioAudioSegmentKind.VOICEOVER_WAV, plan.audioSegments[0].kind)
    assertEquals(StudioAudioSegmentKind.SILENCE_WAV, plan.audioSegments[1].kind)
    assertEquals(StudioAudioSegmentKind.VOICEOVER_WAV, plan.audioSegments[2].kind)
    assertEquals(StudioAudioSegmentKind.SILENCE_WAV, plan.audioSegments[3].kind)
    assertEquals(2, plan.voicedSegmentCount)
    assertEquals(2, plan.silentSegmentCount)
  }

  // The bitmap comparison needs the real Android graphics pipeline.
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  @OptIn(UnstableApi::class)
  @Test
  fun t1_f13_02_studioFrameCanvasGeneratorAndLowerThirdOverlayRenderBitmaps() {
    val clip = StudioSeedCatalog.starterClips().first()
    val pngFile = File(container.context.cacheDir, "backdrop_1080x1920.png")
    StudioFrameCanvasGenerator.generateBackdropPng(
      outputFile = pngFile,
      title = clip.title,
      deskTag = clip.deskTag,
      avatarStyle = clip.avatarStyle,
      width = 1080,
      height = 1920,
    )

    assertTrue(pngFile.isFile && pngFile.length() > 0L)
    val decoded = BitmapFactory.decodeFile(pngFile.absolutePath)
    assertNotNull(decoded)
    assertEquals(1080, decoded.width)
    assertEquals(1920, decoded.height)
    decoded.recycle()

    val overlay = LowerThirdBitmapOverlay(
      deskTag = clip.deskTag,
      clipTitle = clip.title,
      beats = clip.beats,
      trimStartMs = 0L,
    )
    val bmp0 = overlay.getBitmap(1_000_000L) // Beat 0 (0..5000ms)
    val bmp1 = overlay.getBitmap(7_000_000L) // Beat 1 (5000..13000ms)
    assertTrue(bmp0.width > 0 && bmp0.height > 0)
    assertTrue(bmp1.width > 0 && bmp1.height > 0)
    assertFalse("Lower-third bitmaps for Beat 0 and Beat 1 must differ", bmp0.sameAs(bmp1))
    overlay.release()
  }

  @Test
  fun t1_f13_03_renderSchedulerEnqueuesJobAndCancelsCleanly() {
    val job = runSuspendingPumpingMain {
      container.renderScheduler.enqueueRender(
        clipId = "clip-metro-solar",
        clipTitle = "City Rail Shifts to 100% Solar Storage",
        resolution = ExportResolution.HD_1080_VERTICAL,
        frameRate = ExportFrameRate.FPS_30,
        burnInLowerThird = true,
      )
    }

    assertEquals(RenderStatus.QUEUED, job.status)
    assertNotNull(job.workRequestId)
    val persisted = runBlocking { container.renderQueueRepository.getJob(job.id) }
    assertEquals(RenderStatus.QUEUED, persisted?.status)

    runSuspendingPumpingMain {
      container.renderScheduler.cancelRender(job)
    }
    val cancelled = runBlocking { container.renderQueueRepository.getJob(job.id) }
    assertEquals(RenderStatus.CANCELLED, cancelled?.status)
  }

  @Test
  fun t1_f13_04_renderQueueViewModelObservesExportRecordsAndRetriesAndRemovesThem() {
    val failedRecord = ExportJobRecord(
      id = "job_failed",
      projectId = "clip-metro-solar",
      projectTitle = "Solar Trains",
      versionId = "version-solar-trains",
      versionLabel = "1080p vertical",
      revision = 2,
      status = ExportJobStatus.FAILED,
      failure = "The encoder stopped on sentence-2",
      failedSentenceId = "sentence-2",
      completedSentenceIds = listOf("sentence-1"),
      createdAtEpochMs = 1_000L,
      updatedAtEpochMs = 1_000L,
    )
    val completedRecord = ExportJobRecord(
      id = "job_completed",
      projectId = "clip-ondevice-ai",
      projectTitle = "Offline AI",
      versionId = "version-offline-ai",
      versionLabel = "1080p vertical",
      revision = 1,
      status = ExportJobStatus.COMPLETED,
      completedSentenceIds = listOf("sentence-1", "sentence-2"),
      createdAtEpochMs = 2_000L,
      updatedAtEpochMs = 2_000L,
    )
    val store = InMemoryExportJobStore(listOf(failedRecord, completedRecord))
    val vm = RenderQueueViewModel(store)

    val initial = awaitFlowStatePumpingMain(vm.uiState) {
      it.failed.size == 1 && it.completed.size == 1
    }
    assertEquals(failedRecord.id, initial.failed.first().id)
    assertEquals(completedRecord.id, initial.completed.first().id)

    // A retry re-runs the smallest unfinished sentence and keeps the finished ones.
    vm.onIntent(RenderQueueIntent.RetrySentence(failedRecord.id))
    val afterRetry = awaitFlowStatePumpingMain(vm.uiState) {
      it.active.any { record -> record.id == failedRecord.id }
    }
    val retried = afterRetry.active.first { record -> record.id == failedRecord.id }
    assertEquals(ExportJobStatus.RUNNING, retried.status)
    assertEquals(2, retried.attempt)
    assertEquals(listOf("sentence-1"), retried.completedSentenceIds)
    assertEquals("sentence-2", retried.failedSentenceId)
    runSuspendingPumpingMain {
      awaitCondition(timeoutMs = 5_000L) {
        store.get(failedRecord.id)?.status == ExportJobStatus.RUNNING
      }
    }

    // Removing a record takes it out of the list; the project itself is untouched.
    vm.onIntent(RenderQueueIntent.RemoveRecord(completedRecord.id))
    val afterRemove = awaitFlowStatePumpingMain(vm.uiState) {
      it.completed.none { record -> record.id == completedRecord.id }
    }
    assertFalse(afterRemove.completed.any { record -> record.id == completedRecord.id })
    runSuspendingPumpingMain {
      awaitCondition(timeoutMs = 5_000L) { store.get(completedRecord.id) == null }
    }
  }

  @Test
  fun t1_f13_05_renderQueueScreenRendersExportRecordsAndOffersTheFinishedResult() {
    val clip = StudioSeedCatalog.starterClips().first().copy(status = ClipStatus.RENDERED)
    val exportsDir = File(container.context.filesDir, "exports").apply { mkdirs() }
    val outMp4 = File(exportsDir, "final_export.mp4").apply {
      writeBytes(ByteArray(2048) { 0x22 })
    }
    val completedRecord = ExportJobRecord(
      id = "job_done_1",
      projectId = clip.id,
      projectTitle = clip.title,
      versionId = "version-final-export",
      versionLabel = "1080p vertical",
      revision = 1,
      status = ExportJobStatus.COMPLETED,
      resolution = ExportResolution.HD_1080_VERTICAL,
      frameRate = ExportFrameRate.FPS_30,
      outputPath = outMp4.absolutePath,
      completedSentenceIds = listOf("sentence-1", "sentence-2"),
      createdAtEpochMs = 5_000L,
      updatedAtEpochMs = 6_000L,
    )
    val runningRecord = ExportJobRecord(
      id = "job_running_1",
      projectId = clip.id,
      projectTitle = clip.title,
      versionId = "version-final-export-square",
      versionLabel = "1080p square",
      revision = 2,
      status = ExportJobStatus.RUNNING,
      resolution = ExportResolution.SQUARE_1080,
      frameRate = ExportFrameRate.FPS_30,
      createdAtEpochMs = 4_000L,
      updatedAtEpochMs = 5_500L,
    )
    runBlocking {
      container.clipRepository.saveClip(clip)
    }

    val vm = RenderQueueViewModel(InMemoryExportJobStore(listOf(completedRecord, runningRecord)))

    composeRule.setContent {
      E2eThemedSurface {
        RenderQueueScreen(onOpenClip = {}, viewModel = vm)
      }
    }

    composeRule.waitUntil(5_000L) { vm.uiState.value.completed.isNotEmpty() }
    // The finished file is the one thing the person came for.
    composeRule.onNodeWithTag("queue_open_latest").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_row_${completedRecord.id}"))
    composeRule.onNodeWithTag("job_row_${completedRecord.id}").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_title_${completedRecord.id}"))
    composeRule.onNodeWithTag("job_title_${completedRecord.id}").assertIsDisplayed()
    scrollUntilNodeExists(composeRule, hasTestTag("job_revision_${completedRecord.id}"))
    composeRule.onNodeWithTag("job_revision_${completedRecord.id}").assertIsDisplayed()
    // The finished job offers its result; the running one does not.
    scrollUntilNodeExists(composeRule, hasTestTag("job_result_${completedRecord.id}"))
    composeRule.onNodeWithTag("job_result_${completedRecord.id}").assertIsDisplayed()
    assertTrue(
      composeRule.onAllNodesWithTag("job_result_${runningRecord.id}").fetchSemanticsNodes().isEmpty(),
    )
  }
}
