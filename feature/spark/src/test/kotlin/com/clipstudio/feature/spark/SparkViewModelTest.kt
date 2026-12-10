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
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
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
}

private class FakeLlmEngine : LlmEngine {
  override val state: StateFlow<LlmEngineState> = MutableStateFlow(LlmEngineState())
  var cancelled = false
  var tokenDelayMs: Long = 0L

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

  override suspend fun updateBeatVoiceover(beatId: String, voiceoverPath: String?) {
    clips.value = clips.value.mapValues { (_, entry) ->
      entry.copy(
        beats = entry.beats.map { b -> if (b.id == beatId) b.copy(voiceoverPath = voiceoverPath) else b },
      )
    }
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
