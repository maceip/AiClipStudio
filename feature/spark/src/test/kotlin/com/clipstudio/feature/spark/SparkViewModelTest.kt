package com.clipstudio.feature.spark

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.BrollAssetEntity
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.ClipProjectEntity
import com.clipstudio.core.data.db.ClipWithBeatsEntity
import com.clipstudio.core.data.db.StoryBeatEntity
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.SparkScriptParser
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SparkViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private lateinit var fakeLlmEngine: FakeLlmEngine
  private lateinit var fakeClipDao: InMemoryClipProjectDao
  private lateinit var clipRepository: ClipRepository
  private lateinit var savedStateHandle: SavedStateHandle
  private lateinit var draftStore: SparkDraftStore
  private lateinit var viewModel: SparkViewModel

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    fakeLlmEngine = FakeLlmEngine()
    fakeClipDao = InMemoryClipProjectDao()
    clipRepository = ClipRepository(fakeClipDao, InMemoryBrollAssetDao())
    savedStateHandle = SavedStateHandle()
    draftStore = SparkDraftStore()
    viewModel = SparkViewModel(fakeLlmEngine, clipRepository, savedStateHandle, draftStore)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun generateBeatsWithBlankIdeaShowsValidationError() = runTest(testDispatcher) {
    viewModel.uiState.test {
      val initial = awaitItem()
      assertEquals("", initial.ideaInput)

      viewModel.onIntent(SparkIntent.GenerateBeats)
      val errorState = awaitItem()
      assertNotNull(errorState.error)
      assertFalse(errorState.isGeneratingBeats)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun generateBeatsStreamsTokensAndParsesFourBroadcastBeats() = runTest(testDispatcher) {
    viewModel.uiState.test {
      awaitItem() // initial
      viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
      val withIdea = awaitItem()
      assertEquals("City launches solar-powered commuter ferries", withIdea.ideaInput)

      viewModel.onIntent(SparkIntent.GenerateBeats)
      val generating = awaitItem()
      assertTrue(generating.isGeneratingBeats)

      advanceUntilIdle()
      val finalState = expectMostRecentItem()
      assertFalse(finalState.isGeneratingBeats)
      assertEquals(4, finalState.beats.size)
      assertEquals("Solar ferries hit harbor", finalState.beats[0].headline)
      assertEquals(finalState.beats, draftStore.state.value.beats)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun rewriteSingleBeatStreamsUpdatedNarrationForAllFourTones() = runTest(testDispatcher) {
    assertEquals(
      listOf("Punchier", "Calmer", "Shorter", "More formal"),
      RewriteTone.entries.map { it.label },
    )
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val hookBeatId = viewModel.uiState.value.beats.first().id
    viewModel.onIntent(SparkIntent.RewriteBeat(hookBeatId, RewriteTone.PUNCHIER))
    advanceUntilIdle()

    val updated = viewModel.uiState.value.beats.first { it.id == hookBeatId }
    assertEquals("Punchier hook rewrite on-device.", updated.narration)
    assertEquals(null, viewModel.uiState.value.rewritingBeatId)
  }

  @Test
  fun moveBeatReordersAndReindexesAndSurvivesProcessDeath() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val originalFirstId = viewModel.uiState.value.beats[0].id
    val originalThirdId = viewModel.uiState.value.beats[2].id

    viewModel.onIntent(SparkIntent.MoveBeat(fromIndex = 2, toIndex = 0))
    val reordered = viewModel.uiState.value.beats
    assertEquals(originalThirdId, reordered[0].id)
    assertEquals(originalFirstId, reordered[1].id)
    assertEquals(listOf(0, 1, 2, 3), reordered.map { it.orderIndex })

    // Simulate process death & restoration using the same SavedStateHandle map
    val restoredVm = SparkViewModel(fakeLlmEngine, clipRepository, savedStateHandle, SparkDraftStore())
    assertEquals("City launches solar-powered commuter ferries", restoredVm.uiState.value.ideaInput)
    assertEquals(4, restoredVm.uiState.value.beats.size)
    assertEquals(originalThirdId, restoredVm.uiState.value.beats[0].id)
  }

  @Test
  fun saveAndRecordVoicePersistsClipAndEmitsNavigateToVoiceEffect() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("Neighborhood libraries launch AI coding labs"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    viewModel.effects.test {
      viewModel.onIntent(SparkIntent.SaveAndRecordVoice)
      advanceUntilIdle()
      val effect = awaitItem()
      assertTrue(effect is SparkEffect.NavigateToVoice)
      val clipId = (effect as SparkEffect.NavigateToVoice).clipId
      assertNotNull(clipRepository.getClip(clipId))
      assertEquals(4, clipRepository.getClip(clipId)?.beats?.size)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun rapidMultiBeatRewriteTapsQueueAndCompleteWithoutCancellingEachOther() = runTest(testDispatcher) {
    fakeLlmEngine.tokenDelayMs = 20L
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val beats = viewModel.uiState.value.beats
    assertEquals(4, beats.size)
    val untouchedBeat3Narration = beats[3].narration

    // Fire 3 rewrite buttons in rapid succession without waiting
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.PUNCHIER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[1].id, RewriteTone.SHORTER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[2].id, RewriteTone.CALMER))

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertTrue(finalState.rewritingBeatIds.isEmpty())
    assertTrue(finalState.queuedRewriteBeatIds.isEmpty())
    assertEquals("Punchier rewrite for ${beats[0].role.displayTitle}.", finalState.beats[0].narration)
    assertEquals("Shorter rewrite for ${beats[1].role.displayTitle}.", finalState.beats[1].narration)
    assertEquals("Calmer rewrite for ${beats[2].role.displayTitle}.", finalState.beats[2].narration)
    assertEquals(untouchedBeat3Narration, finalState.beats[3].narration)
  }

  @Test
  fun cancelSingleBeatRewriteRollsBackOnlyTargetBeatAndLeavesQueueIntact() = runTest(testDispatcher) {
    fakeLlmEngine.tokenDelayMs = 50L
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val beats = viewModel.uiState.value.beats
    val originalBeat0Narration = beats[0].narration

    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.PUNCHIER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[1].id, RewriteTone.MORE_FORMAL))

    // Let beat 0 emit its first streaming chunk, then cancel ONLY beat 0
    testScheduler.advanceTimeBy(60L)
    testScheduler.runCurrent()
    assertTrue(viewModel.uiState.value.beats[0].narration != originalBeat0Narration)
    viewModel.onIntent(SparkIntent.CancelBeatRewrite(beats[0].id))

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertEquals(originalBeat0Narration, finalState.beats[0].narration)
    assertEquals("More formal rewrite for ${beats[1].role.displayTitle}.", finalState.beats[1].narration)
  }

  @Test
  fun rapidRetapOnSameBeatSupersedesPreviousToneWithoutDroppingQueuedState() = runTest(testDispatcher) {
    fakeLlmEngine.tokenDelayMs = 20L
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val beats = viewModel.uiState.value.beats
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.PUNCHIER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[1].id, RewriteTone.SHORTER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.CALMER))

    val queuedState = viewModel.uiState.value
    assertTrue(beats[0].id in queuedState.queuedRewriteBeatIds)
    assertEquals(RewriteTone.CALMER, queuedState.activeRewriteTones[beats[0].id])

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertTrue(finalState.rewritingBeatIds.isEmpty())
    assertTrue(finalState.queuedRewriteBeatIds.isEmpty())
    assertTrue(finalState.activeRewriteTones.isEmpty())
    assertEquals("Calmer rewrite for ${beats[0].role.displayTitle}.", finalState.beats[0].narration)
    assertEquals("Shorter rewrite for ${beats[1].role.displayTitle}.", finalState.beats[1].narration)
  }

  @Test
  fun allFourBeatsTappedRapidlyWithAllFourTonesCompleteInOrderWithZeroStuckState() = runTest(testDispatcher) {
    fakeLlmEngine.tokenDelayMs = 20L
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val beats = viewModel.uiState.value.beats
    assertEquals(4, beats.size)

    val tonesInTapOrder = listOf(
      RewriteTone.PUNCHIER,
      RewriteTone.CALMER,
      RewriteTone.SHORTER,
      RewriteTone.MORE_FORMAL,
    )
    beats.forEachIndexed { idx, beat ->
      viewModel.onIntent(SparkIntent.RewriteBeat(beat.id, tonesInTapOrder[idx]))
    }

    val immediatelyQueued = viewModel.uiState.value
    assertEquals(beats.map { it.id }.toSet(), immediatelyQueued.queuedRewriteBeatIds)
    beats.forEachIndexed { idx, beat ->
      assertEquals(tonesInTapOrder[idx], immediatelyQueued.activeRewriteTones[beat.id])
    }

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertEquals(
      beats.mapIndexed { idx, beat -> beat.id to tonesInTapOrder[idx] },
      fakeLlmEngine.rewriteCalls,
    )
    assertNull(finalState.rewritingBeatId)
    assertTrue(finalState.rewritingBeatIds.isEmpty())
    assertTrue(finalState.queuedRewriteBeatIds.isEmpty())
    assertTrue(finalState.activeRewriteTones.isEmpty())
    assertTrue(finalState.beatErrors.isEmpty())
    beats.forEachIndexed { idx, beat ->
      assertEquals(
        "${tonesInTapOrder[idx].label} rewrite for ${beat.role.displayTitle}.",
        finalState.beats[idx].narration,
      )
    }
  }

  @Test
  fun inFlightSameBeatRapidToneSupersedeRollsBackAndRunsLatestTone() = runTest(testDispatcher) {
    fakeLlmEngine.tokenDelayMs = 50L
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val beats = viewModel.uiState.value.beats
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.PUNCHIER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[1].id, RewriteTone.SHORTER))

    // Let beat 0 begin active streaming before tapping a superseding tone on beat 0
    testScheduler.advanceTimeBy(60L)
    testScheduler.runCurrent()
    assertTrue(beats[0].id in viewModel.uiState.value.rewritingBeatIds)

    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.CALMER))

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertNull(finalState.rewritingBeatId)
    assertTrue(finalState.rewritingBeatIds.isEmpty())
    assertTrue(finalState.queuedRewriteBeatIds.isEmpty())
    assertTrue(finalState.activeRewriteTones.isEmpty())
    assertEquals("Shorter rewrite for ${beats[1].role.displayTitle}.", finalState.beats[1].narration)
    assertEquals("Calmer rewrite for ${beats[0].role.displayTitle}.", finalState.beats[0].narration)
  }

  @Test
  fun thinkingBlocksDuringSparkGenerationAreStrippedFromStreamingPreviewAndFinalBeats() = runTest(testDispatcher) {
    val chunks = listOf(
      "<",
      "thi",
      "nk>",
      "Internal producer reasoning\n",
      "HOOK | Draft | Should not leak | Ignored\n",
      "</think>\n",
      "```markdown\n",
      "HOOK | Harbor shift | ",
      "Electric ferries launch at dawn. | Drone shot\n",
      "CONTEXT | Grid ready | ",
      "Four docks upgraded over winter. | Dock B-roll\n",
      "PROOF | 60% faster | ",
      "Commuters save twenty minutes each way. | Stat card\n",
      "TAKEAWAY | Fleet expands | ",
      "Five more boats arrive next year. | Anchor wrap\n",
      "```",
    )
    fakeLlmEngine.tokenDelayMs = 10L
    fakeLlmEngine.sparkDeltaChunks = chunks
    fakeLlmEngine.sparkCompletedOverride = chunks.joinToString("")

    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)

    var sawCleanPreview = false
    repeat(chunks.size + 4) {
      testScheduler.advanceTimeBy(12L)
      testScheduler.runCurrent()
      val state = viewModel.uiState.value
      val preview = state.streamingPreview
      assertFalse("Leaked <think in preview: $preview", preview.contains("<think", ignoreCase = true))
      assertFalse("Leaked </think in preview: $preview", preview.contains("</think", ignoreCase = true))
      assertFalse("Leaked partial <thi in preview: $preview", preview.endsWith("<") || preview.contains("<thi"))
      assertFalse("Leaked thinking text in preview: $preview", preview.contains("Internal producer reasoning"))
      assertFalse("Leaked markdown fence in preview: $preview", preview.contains("```"))
      if (state.isGeneratingBeats && preview.contains("Harbor shift")) {
        sawCleanPreview = true
      }
    }

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertTrue("Expected clean streamingPreview once output tokens arrived", sawCleanPreview)
    assertFalse(finalState.isGeneratingBeats)
    assertEquals("", finalState.streamingPreview)
    assertEquals(4, finalState.beats.size)
    assertEquals("Harbor shift", finalState.beats[0].headline)
    assertEquals("Electric ferries launch at dawn.", finalState.beats[0].narration)
    assertEquals("Five more boats arrive next year.", finalState.beats[3].narration)
    assertTrue(
      finalState.beats.none { beat ->
        beat.headline.contains("<think", ignoreCase = true) ||
          beat.narration.contains("<think", ignoreCase = true) ||
          beat.narration.contains("Internal producer reasoning") ||
          beat.visualCue.contains("```")
      },
    )
  }

  @Test
  fun thinkingBlocksDuringBeatRewritesAreStrippedFromStreamingAndFinalNarration() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    fakeLlmEngine.tokenDelayMs = 15L
    fakeLlmEngine.rewriteDeltaChunksProvider = { beat, tone ->
      listOf(
        "<",
        "th",
        "ink>",
        "Drafting ${tone.label} angle...\n",
        "</think>\n",
        "Rewritten: ",
        "\"Clean ${tone.label.lowercase()} ",
        "narration for ${beat.role.displayTitle}.\"",
      )
    }
    fakeLlmEngine.rewriteCompletedOverrideProvider = { beat, tone ->
      "<think>Drafting ${tone.label} angle...\n</think>\nRewritten: \"Clean ${tone.label.lowercase()} narration for ${beat.role.displayTitle}.\""
    }

    val beats = viewModel.uiState.value.beats
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.MORE_FORMAL))

    repeat(14) {
      testScheduler.advanceTimeBy(18L)
      testScheduler.runCurrent()
      val currentNarration = viewModel.uiState.value.beats[0].narration
      assertFalse("Leaked <think in narration: $currentNarration", currentNarration.contains("<think", ignoreCase = true))
      assertFalse("Leaked </think in narration: $currentNarration", currentNarration.contains("</think", ignoreCase = true))
      assertFalse("Leaked partial <th in narration: $currentNarration", currentNarration.endsWith("<") || currentNarration.contains("<th"))
      assertFalse("Leaked thinking prose in narration: $currentNarration", currentNarration.contains("Drafting"))
    }

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertTrue(finalState.rewritingBeatIds.isEmpty())
    assertTrue(finalState.queuedRewriteBeatIds.isEmpty())
    assertTrue(finalState.activeRewriteTones.isEmpty())
    assertEquals(
      "Clean more formal narration for ${beats[0].role.displayTitle}.",
      finalState.beats[0].narration,
    )
  }

  @Test
  fun stripThinkingAndMarkdownHandlesIncrementalPartialThinkAndUnopenedCloseTags() {
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<t"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<th"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<thi"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<thin"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<think"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<think>internal thoughts"))
    assertEquals("Clean output", SparkScriptParser.stripThinkingAndMarkdown("Clean output <thi"))
    assertEquals("Clean beat", SparkScriptParser.stripThinkingAndMarkdown("Model prefix thoughts\n</think>\nClean beat"))
    assertEquals("Price < 5 dollars", SparkScriptParser.stripThinkingAndMarkdown("Price < 5 dollars"))
  }

  @Test
  fun switchTopLevelRecreatedViewModelRestoresSparkDraftFromDraftStoreAndClearsOnlyOnEditorExit() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("City opens zero-emission ferry terminals"))
    viewModel.onIntent(SparkIntent.UpdateDeskTag("CLIMATE"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val originalState = viewModel.uiState.value
    assertEquals(4, originalState.beats.size)
    val beat0Id = originalState.beats.first().id
    viewModel.onIntent(SparkIntent.EditBeatHeadline(beat0Id, "Harbor Zero-Emission Hook"))

    // Simulate Nav3 switchTopLevel destroying SparkViewModel and recreating it with empty SavedStateHandle
    val freshSavedState = SavedStateHandle()
    val recreatedVm = SparkViewModel(fakeLlmEngine, clipRepository, freshSavedState, draftStore)
    val restored = recreatedVm.uiState.value
    assertEquals(originalState.draftClipId, restored.draftClipId)
    assertEquals("City opens zero-emission ferry terminals", restored.ideaInput)
    assertEquals("CLIMATE", restored.deskTag)
    assertEquals("Harbor Zero-Emission Hook", restored.beats.first().headline)
    assertEquals(originalState.draftClipId, freshSavedState.get<String>(SparkViewModel.KEY_CLIP_ID))

    // SaveAndRecordVoice must preserve draftStore so returning from Voice preserves draft
    recreatedVm.effects.test {
      recreatedVm.onIntent(SparkIntent.SaveAndRecordVoice)
      advanceUntilIdle()
      val voiceEffect = awaitItem()
      assertTrue(voiceEffect is SparkEffect.NavigateToVoice)
      assertTrue(draftStore.hasActiveDraft())

      // SaveAndOpenEditor clears draftStore and resets live VM state so next Spark session starts fresh
      recreatedVm.onIntent(SparkIntent.SaveAndOpenEditor)
      advanceUntilIdle()
      val editorEffect = awaitItem()
      assertTrue(editorEffect is SparkEffect.NavigateToEditor)
      assertFalse(draftStore.hasActiveDraft())
      assertEquals("", recreatedVm.uiState.value.ideaInput)
      assertTrue(recreatedVm.uiState.value.beats.isEmpty())
      cancelAndIgnoreRemainingEvents()
    }

    val nextSessionVm = SparkViewModel(fakeLlmEngine, clipRepository, SavedStateHandle(), draftStore)
    assertEquals("", nextSessionVm.uiState.value.ideaInput)
    assertTrue(nextSessionVm.uiState.value.beats.isEmpty())
  }

  @Test
  fun dismissErrorClearsSparkValidationError() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.GenerateBeats)
    assertNotNull(viewModel.uiState.value.error)

    viewModel.onIntent(SparkIntent.DismissError)
    assertNull(viewModel.uiState.value.error)
  }

  @Test
  fun sparkViewModelRestoresSanitizedIdleStateIfClearedMidStreamAndSyncsRoomVoiceoversOnBack() = runTest(testDispatcher) {
    val activeGenerationStore = SparkDraftStore().apply {
      publish(
        SparkUiState(
          draftClipId = "clip-midstream",
          ideaInput = "Solar transit expands",
          clipTitle = "Solar transit expands",
          isGeneratingBeats = true,
          streamingPreview = "partial stream",
          rewritingBeatId = "beat-1",
          rewritingBeatIds = setOf("beat-1"),
          queuedRewriteBeatIds = setOf("beat-2"),
          activeRewriteTones = mapOf("beat-1" to RewriteTone.PUNCHIER),
          error = "transient error",
        ),
      )
    }

    val sanitizedVm = SparkViewModel(fakeLlmEngine, clipRepository, SavedStateHandle(), activeGenerationStore)
    assertFalse(sanitizedVm.uiState.value.isGeneratingBeats)
    assertEquals("", sanitizedVm.uiState.value.streamingPreview)
    assertNull(sanitizedVm.uiState.value.rewritingBeatId)
    assertTrue(sanitizedVm.uiState.value.rewritingBeatIds.isEmpty())
    assertTrue(sanitizedVm.uiState.value.queuedRewriteBeatIds.isEmpty())
    assertNull(sanitizedVm.uiState.value.error)

    // FP-24: SaveAndRecordVoice -> VoiceRecord attaches WAVs -> Spark syncs WAVs -> SaveAndOpenEditor preserves all media
    viewModel.onIntent(SparkIntent.UpdateIdea("Harbor solar batteries online"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val clipId = viewModel.uiState.value.draftClipId
    viewModel.effects.test {
      viewModel.onIntent(SparkIntent.SaveAndRecordVoice)
      advanceUntilIdle()
      assertTrue(awaitItem() is SparkEffect.NavigateToVoice)

      val beats = viewModel.uiState.value.beats
      val expectedWavs = beats.mapIndexed { idx, beat ->
        val path = "/files/voiceovers/${clipId}_beat_$idx.wav"
        clipRepository.attachBeatVoiceover(clipId, beat.id, path)
        path
      }
      clipRepository.attachSourceVideo(clipId, "file:///tmp/harbor_broll.mp4")
      clipRepository.updateTrimRange(clipId, TrimRange(1_000L, 20_000L))
      clipRepository.toggleOverlay(clipId, "overlay-stat-callout")
      advanceUntilIdle()

      // SparkViewModel's uiState synced the recorded beat WAV paths from Room
      assertEquals(expectedWavs, viewModel.uiState.value.beats.map { it.voiceoverPath })

      // Reorder beat 0 and beat 2 in Spark and edit headline, then Open Timeline
      viewModel.onIntent(SparkIntent.MoveBeat(0, 2))
      viewModel.onIntent(SparkIntent.EditBeatHeadline(beats[1].id, "Edited Context Beat"))
      viewModel.onIntent(SparkIntent.SaveAndOpenEditor)
      advanceUntilIdle()
      assertTrue(awaitItem() is SparkEffect.NavigateToEditor)

      val persisted = clipRepository.getClip(clipId)!!
      assertEquals(ClipStatus.READY, persisted.status)
      assertEquals("file:///tmp/harbor_broll.mp4", persisted.sourceVideoUri)
      assertEquals(TrimRange(1_000L, 20_000L), persisted.trimRange)
      assertTrue("overlay-stat-callout" in persisted.attachedOverlayIds)
      assertEquals(expectedWavs[1], persisted.beats[0].voiceoverPath)
      assertEquals("Edited Context Beat", persisted.beats[0].headline)
      assertEquals(expectedWavs[2], persisted.beats[1].voiceoverPath)
      assertEquals(expectedWavs[0], persisted.beats[2].voiceoverPath)
      assertEquals(expectedWavs[3], persisted.beats[3].voiceoverPath)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun sparkPreviewViewModelPersistsDraftAndEmitsNavigateToVoiceEffect() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("City libraries launch solar microgrids"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val previewVm = SparkPreviewViewModel(draftStore, clipRepository)
    previewVm.effects.test {
      previewVm.persistDraftAndContinueToVoice()
      advanceUntilIdle()

      val effect = awaitItem()
      assertTrue(effect is SparkEffect.NavigateToVoice)
      val clipId = (effect as SparkEffect.NavigateToVoice).clipId
      assertEquals(viewModel.uiState.value.draftClipId, clipId)
      val persisted = clipRepository.getClip(clipId)
      assertNotNull(persisted)
      assertEquals(4, persisted!!.beats.size)
      cancelAndIgnoreRemainingEvents()
    }
  }
}

private class FakeLlmEngine : LlmEngine {
  override val state: StateFlow<LlmEngineState> = MutableStateFlow(LlmEngineState())
  var cancelled = false
  var tokenDelayMs: Long = 0L
  val rewriteCalls = mutableListOf<Pair<String, RewriteTone>>()
  var sparkDeltaChunks: List<String>? = null
  var sparkCompletedOverride: String? = null
  var rewriteDeltaChunksProvider: ((StoryBeat, RewriteTone) -> List<String>)? = null
  var rewriteCompletedOverrideProvider: ((StoryBeat, RewriteTone) -> String)? = null

  override suspend fun loadModel(
    modelId: String,
    displayName: String,
    modelPath: String,
    backend: LlmBackend,
  ): Result<Unit> = Result.success(Unit)

  override fun streamCompletion(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
  ): Flow<LlmTokenEvent> = flow {
    emit(LlmTokenEvent.Completed("Done", 12, LlmEngineMode.LITERT_ON_DEVICE))
  }

  override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> = flow {
    val customChunks = sparkDeltaChunks
    if (customChunks != null) {
      for (chunk in customChunks) {
        if (tokenDelayMs > 0L) {
          kotlinx.coroutines.delay(tokenDelayMs)
        }
        emit(LlmTokenEvent.Delta(chunk))
      }
      val completedText = sparkCompletedOverride ?: customChunks.joinToString("")
      emit(LlmTokenEvent.Completed(completedText, customChunks.size, LlmEngineMode.LITERT_ON_DEVICE))
      return@flow
    }

    val full = """
      HOOK | Solar ferries hit harbor | First electric hydrofoil departs at dawn. | Harbor drone shot
      CONTEXT | Battery docks installed | Three terminals upgraded over winter. | Dock B-roll
      PROOF | 60% faster crossing | Commuters save twenty minutes each way. | Stat card
      TAKEAWAY | Five more boats next year | Full fleet goes zero-emission in 2027. | Anchor wrap
    """.trimIndent()
    emit(LlmTokenEvent.Delta("HOOK | Solar ferries hit harbor"))
    emit(LlmTokenEvent.Completed(full, 42, LlmEngineMode.LITERT_ON_DEVICE))
  }

  override fun streamBeatRewrite(
    beat: StoryBeat,
    tone: RewriteTone,
    clipTitle: String,
  ): Flow<LlmTokenEvent> = flow {
    rewriteCalls += beat.id to tone
    val customProvider = rewriteDeltaChunksProvider
    if (customProvider != null) {
      val chunks = customProvider(beat, tone)
      for (chunk in chunks) {
        if (tokenDelayMs > 0L) {
          kotlinx.coroutines.delay(tokenDelayMs)
        }
        emit(LlmTokenEvent.Delta(chunk))
      }
      val finalText = rewriteCompletedOverrideProvider?.invoke(beat, tone) ?: chunks.joinToString("")
      emit(LlmTokenEvent.Completed(finalText, chunks.size, LlmEngineMode.LITERT_ON_DEVICE))
      return@flow
    }

    if (tokenDelayMs > 0L) {
      kotlinx.coroutines.delay(tokenDelayMs)
    }
    emit(LlmTokenEvent.Delta("${tone.label} "))
    if (tokenDelayMs > 0L) {
      kotlinx.coroutines.delay(tokenDelayMs)
    }
    val finalText = if (tone == RewriteTone.PUNCHIER && tokenDelayMs == 0L) {
      "Punchier hook rewrite on-device."
    } else {
      "${tone.label} rewrite for ${beat.role.displayTitle}."
    }
    emit(LlmTokenEvent.Completed(finalText, 18, LlmEngineMode.LITERT_ON_DEVICE))
  }

  override fun cancelGeneration() {
    cancelled = true
  }

  override suspend fun unload() = Unit
}

private class InMemoryClipProjectDao : ClipProjectDao {
  private val clips = MutableStateFlow<Map<String, ClipWithBeatsEntity>>(emptyMap())

  override fun observeAllClips(): Flow<List<ClipWithBeatsEntity>> =
    clips.map { it.values.sortedByDescending { item -> item.clip.updatedAtEpochMs } }

  override fun observeClipById(clipId: String): Flow<ClipWithBeatsEntity?> =
    clips.map { it[clipId] }

  override suspend fun getClipById(clipId: String): ClipWithBeatsEntity? = clips.value[clipId]

  override suspend fun countClips(): Int = clips.value.size

  override suspend fun upsertClip(clip: ClipProjectEntity) {
    val existingBeats = clips.value[clip.id]?.beats.orEmpty()
    clips.value = clips.value + (clip.id to ClipWithBeatsEntity(clip, existingBeats))
  }

  override suspend fun upsertBeats(beats: List<StoryBeatEntity>) {
    val clipId = beats.firstOrNull()?.clipId ?: return
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(beats = beats))
  }

  override suspend fun upsertBeat(beat: StoryBeatEntity) {
    val existing = clips.value[beat.clipId] ?: return
    val next = existing.beats.filterNot { it.id == beat.id } + beat
    clips.value = clips.value + (beat.clipId to existing.copy(beats = next))
  }

  override suspend fun deleteBeatsForClip(clipId: String) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(beats = emptyList()))
  }

  override suspend fun deleteClip(clipId: String) {
    clips.value = clips.value - clipId
  }

  override suspend fun updateBeatDuration(beatId: String, durationMs: Long) = Unit
  override suspend fun updateBeatVoiceover(beatId: String, voiceoverPath: String?) {
    clips.value = clips.value.mapValues { (_, entry) ->
      entry.copy(
        beats = entry.beats.map { b -> if (b.id == beatId) b.copy(voiceoverPath = voiceoverPath) else b },
      )
    }
  }

  override suspend fun updateClipTrimRange(clipId: String, startMs: Long, endMs: Long, updatedAt: Long) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(clip = existing.clip.copy(trimStartMs = startMs, trimEndMs = endMs, updatedAtEpochMs = updatedAt)))
  }

  override suspend fun updateClipPlaybackSpeed(clipId: String, playbackSpeed: Float, updatedAt: Long) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(clip = existing.clip.copy(playbackSpeed = playbackSpeed, updatedAtEpochMs = updatedAt)))
  }

  override suspend fun updateClipAvatarStyle(clipId: String, avatarStyle: String, updatedAt: Long) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(clip = existing.clip.copy(avatarStyle = avatarStyle, updatedAtEpochMs = updatedAt)))
  }

  override suspend fun updateClipStatus(clipId: String, status: String, updatedAt: Long) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(clip = existing.clip.copy(status = status, updatedAtEpochMs = updatedAt)))
  }
}

private class InMemoryBrollAssetDao : BrollAssetDao {
  private val items = MutableStateFlow<List<BrollAssetEntity>>(emptyList())
  override fun observeAllAssets(): Flow<List<BrollAssetEntity>> = items
  override suspend fun countAssets(): Int = items.value.size
  override suspend fun upsertAsset(asset: BrollAssetEntity) {
    items.value = items.value.filterNot { it.id == asset.id } + asset
  }
  override suspend fun upsertAssets(assets: List<BrollAssetEntity>) {
    items.value = assets
  }
  override suspend fun deleteAsset(id: String) {
    items.value = items.value.filterNot { it.id == id }
  }
}
