package com.clipstudio

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.BrollAssetEntity
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.ClipProjectEntity
import com.clipstudio.core.data.db.ClipWithBeatsEntity
import com.clipstudio.core.data.db.StoryBeatEntity
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.LiteRtLlmEngine
import com.clipstudio.core.ml.llm.SparkScriptParser
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.feature.spark.SparkDraftStore
import com.clipstudio.feature.spark.SparkIntent
import com.clipstudio.feature.spark.SparkViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TextGenSparkLiveTest {

  @Test
  fun sparkToFourBeatsStreamsOnDeviceWithZeroThinkLeaks() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    val file = registry.resolveSingleFileModel("gemma-4-E2B-it_MediaTek_MT6991.litertlm")
      ?: registry.resolveSingleFileModel("gemma-4-E2B-it_Google_Tensor_G6.litertlm")
      ?: registry.resolveSingleFileModel("gemma-4-E2B-it.litertlm")
      ?: registry.resolveSingleFileModel("Qwen3-0.6B.litertlm")
    Assume.assumeTrue(
      "Push text-llm weights via ./scripts/download-models.sh --only text-llm --push-adb",
      file != null,
    )

    val engine = LiteRtLlmEngine(
      context = context,
      memoryOrchestrator = MemoryBudgetOrchestrator(),
      harnessRegistry = registry,
    )

    try {
      val loadResult = engine.autoLoadInstalledModel(LlmBackend.GPU)
      assertTrue(
        "Failed to initialize LiteRT-LM model ${file!!.name}: ${loadResult.exceptionOrNull()?.message}",
        loadResult.isSuccess,
      )

      val loadedState = engine.state.value
      assertTrue(loadedState.isReady)
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, loadedState.mode)
      assertTrue(
        "Expected NPU, GPU, or CPU cascade for ${file.name}, got ${loadedState.backend}",
        loadedState.backend == LlmBackend.NPU ||
          loadedState.backend == LlmBackend.GPU ||
          loadedState.backend == LlmBackend.CPU,
      )

      val streamedDeltas = StringBuilder()
      var completed: LlmTokenEvent.Completed? = null
      var failed: LlmTokenEvent.Failed? = null

      withTimeout(120_000L) {
        engine.streamSparkBeats(
          "City opens 24-hour electric micro-shuttle loop connecting downtown transit hubs.",
        ).collect { event ->
          when (event) {
            is LlmTokenEvent.Delta -> {
              streamedDeltas.append(event.text)
              assertFalse(
                "Delta leaked <think> tag: ${event.text}",
                event.text.contains("<think", ignoreCase = true) ||
                  event.text.contains("</think>", ignoreCase = true),
              )
            }
            is LlmTokenEvent.Completed -> completed = event
            is LlmTokenEvent.Failed -> failed = event
          }
        }
      }

      assertNull("Unexpected LLM failure: ${failed?.message}", failed)
      val completedEvent = completed
      assertNotNull("Expected LlmTokenEvent.Completed", completedEvent)
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, completedEvent!!.mode)
      assertFalse(
        "Completed output leaked <think> tags: ${completedEvent.fullText}",
        completedEvent.fullText.contains("<think", ignoreCase = true) ||
          completedEvent.fullText.contains("</think>", ignoreCase = true),
      )

      val beats = SparkScriptParser.parseBeats("live_spark_clip", completedEvent.fullText)
      assertEquals(4, beats.size)
      beats.forEach { beat ->
        assertTrue("Headline was blank for ${beat.role}", beat.headline.isNotBlank())
        assertTrue("Narration was blank for ${beat.role}", beat.narration.isNotBlank())
        assertTrue("Visual cue was blank for ${beat.role}", beat.visualCue.isNotBlank())
        assertFalse(
          "Beat ${beat.role} leaked <think> tag: ${beat.narration}",
          beat.headline.contains("<think", ignoreCase = true) ||
            beat.narration.contains("<think", ignoreCase = true) ||
            beat.narration.contains("</think>", ignoreCase = true),
        )
        assertFalse(
          "Beat ${beat.role} leaked markdown fence: ${beat.narration}",
          beat.narration.contains("```"),
        )
      }
    } finally {
      engine.unload()
    }
  }

  @Test
  fun rapidFourBeatAsyncRewritesAndSingleBeatCancelRollbackOnRealWeights() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    val file = registry.resolveSingleFileModel("gemma-4-E2B-it_MediaTek_MT6991.litertlm")
      ?: registry.resolveSingleFileModel("gemma-4-E2B-it_Google_Tensor_G6.litertlm")
      ?: registry.resolveSingleFileModel("gemma-4-E2B-it.litertlm")
      ?: registry.resolveSingleFileModel("Qwen3-0.6B.litertlm")
    Assume.assumeTrue(
      "Push text-llm weights via ./scripts/download-models.sh --only text-llm --push-adb",
      file != null,
    )

    val engine = LiteRtLlmEngine(
      context = context,
      memoryOrchestrator = MemoryBudgetOrchestrator(),
      harnessRegistry = registry,
    )
    var viewModel: SparkViewModel? = null

    try {
      val loadResult = engine.autoLoadInstalledModel(LlmBackend.GPU)
      assertTrue(
        "Failed to initialize LiteRT-LM model ${file!!.name}: ${loadResult.exceptionOrNull()?.message}",
        loadResult.isSuccess,
      )
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, engine.state.value.mode)

      val vm = withContext(Dispatchers.Main) {
        SparkViewModel(
          llmEngine = engine,
          clipRepository = ClipRepository(InMemoryLiveClipDao(), InMemoryLiveBrollDao()),
          savedStateHandle = SavedStateHandle(),
          draftStore = SparkDraftStore(),
        )
      }
      viewModel = vm

      withContext(Dispatchers.Main) {
        vm.onIntent(
          SparkIntent.UpdateIdea(
            "City opens 24-hour electric micro-shuttle loop connecting downtown transit hubs.",
          ),
        )
        vm.onIntent(SparkIntent.GenerateBeats)
      }

      val generatedState = withTimeout(120_000L) {
        vm.uiState.first { !it.isGeneratingBeats && (it.beats.size == 4 || it.error != null) }
      }
      assertNull("Spark generation failed: ${generatedState.error}", generatedState.error)
      assertEquals(4, generatedState.beats.size)
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, engine.state.value.mode)

      val initialBeats = generatedState.beats

      // Rapidly fire all 4 beats back-to-back across all 4 RewriteTones
      val tones = listOf(
        RewriteTone.PUNCHIER,
        RewriteTone.CALMER,
        RewriteTone.SHORTER,
        RewriteTone.MORE_FORMAL,
      )
      withContext(Dispatchers.Main) {
        initialBeats.forEachIndexed { idx, beat ->
          vm.onIntent(SparkIntent.RewriteBeat(beat.id, tones[idx]))
        }
      }

      val afterAllFour = withTimeout(240_000L) {
        vm.uiState.first { state ->
          state.rewritingBeatIds.isEmpty() &&
            state.queuedRewriteBeatIds.isEmpty() &&
            state.activeRewriteTones.isEmpty()
        }
      }

      assertNull(afterAllFour.rewritingBeatId)
      assertTrue("Expected empty beatErrors, got ${afterAllFour.beatErrors}", afterAllFour.beatErrors.isEmpty())
      assertEquals(4, afterAllFour.beats.size)
      afterAllFour.beats.forEach { beat ->
        assertTrue("Rewritten narration became blank for ${beat.role}", beat.narration.isNotBlank())
        assertFalse(
          "Rewritten narration leaked <think> tags for ${beat.role}: ${beat.narration}",
          beat.narration.contains("<think", ignoreCase = true) ||
            beat.narration.contains("</think>", ignoreCase = true),
        )
      }
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, engine.state.value.mode)

      // Stress single-beat cancel rollback while a second beat is queued behind it
      val beat0BeforeCancel = afterAllFour.beats[0].narration
      withContext(Dispatchers.Main) {
        vm.onIntent(SparkIntent.RewriteBeat(initialBeats[0].id, RewriteTone.PUNCHIER))
        vm.onIntent(SparkIntent.RewriteBeat(initialBeats[1].id, RewriteTone.MORE_FORMAL))
      }

      withTimeout(30_000L) {
        vm.uiState.first { state ->
          initialBeats[0].id in state.rewritingBeatIds ||
            (initialBeats[0].id !in state.queuedRewriteBeatIds && initialBeats[0].id !in state.rewritingBeatIds)
        }
      }
      withTimeoutOrNull(3_000L) {
        vm.uiState.first { state ->
          (initialBeats[0].id in state.rewritingBeatIds && state.beats[0].narration != beat0BeforeCancel) ||
            initialBeats[0].id !in state.rewritingBeatIds
        }
      }

      val cancelledMidStream = withContext(Dispatchers.Main) {
        val activeNow = initialBeats[0].id in vm.uiState.value.rewritingBeatIds
        if (activeNow) {
          vm.onIntent(SparkIntent.CancelBeatRewrite(initialBeats[0].id))
        }
        activeNow
      }

      val afterCancel = withTimeout(120_000L) {
        vm.uiState.first { state ->
          state.rewritingBeatIds.isEmpty() &&
            state.queuedRewriteBeatIds.isEmpty() &&
            state.activeRewriteTones.isEmpty()
        }
      }

      assertNull(afterCancel.rewritingBeatId)
      assertTrue("Expected empty beatErrors after cancel, got ${afterCancel.beatErrors}", afterCancel.beatErrors.isEmpty())
      if (cancelledMidStream) {
        assertEquals(
          "Expected single-beat cancel rollback to restore exact pre-cancel narration",
          beat0BeforeCancel,
          afterCancel.beats[0].narration,
        )
      }
      assertTrue(afterCancel.beats[1].narration.isNotBlank())
      assertFalse(
        afterCancel.beats.any {
          it.narration.contains("<think", ignoreCase = true) ||
            it.narration.contains("</think>", ignoreCase = true)
        },
      )
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, engine.state.value.mode)
    } finally {
      viewModel?.let { vm ->
        withContext(Dispatchers.Main) {
          vm.onIntent(SparkIntent.CancelGeneration)
        }
      }
      engine.unload()
    }
  }
}

private class InMemoryLiveClipDao : ClipProjectDao {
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

private class InMemoryLiveBrollDao : BrollAssetDao {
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
