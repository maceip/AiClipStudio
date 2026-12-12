package com.clipstudio

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Debug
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
import com.clipstudio.core.media.transformer.ClipTransformerEngine
import com.clipstudio.core.media.transformer.StudioCompositionExportRequest
import com.clipstudio.core.ml.audio.LiteRtAudioGenHarness
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.LiteRtLlmEngine
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class FullClipStudioHardwareE2ETest {

  @Test
  fun fullSparkToAudioToAvatarToMp4EndToEndOnHardware() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    val memoryOrchestrator = MemoryBudgetOrchestrator()

    // Check installed .litertlm weights (skip via Assume ONLY if weights are absent on device)
    val llmFile = listOf(
      "Qwen3-0.6B.litertlm",
      "gemma-4-E2B-it.litertlm",
      "gemma-4-E2B-it_Google_Tensor_G6.litertlm",
      "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
    ).firstNotNullOfOrNull { registry.resolveSingleFileModel(it) }
      ?: listOf(registry.appModelsRoot(), registry.sideloadModelsRoot())
        .flatMap { dir ->
          dir.walkTopDown()
            .maxDepth(2)
            .filter { file ->
              file.isFile &&
                file.extension.equals("litertlm", ignoreCase = true) &&
                !file.name.contains("tts", ignoreCase = true) &&
                file.parentFile?.name?.startsWith("audio-", ignoreCase = true) != true &&
                file.parentFile?.name?.startsWith("video-", ignoreCase = true) != true
            }
            .toList()
        }
        .firstOrNull()
    Assume.assumeTrue(
      "Push text-llm weights via ./scripts/download-models.sh --only text-llm --push-adb",
      llmFile != null,
    )

    val mingStatus = registry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_MING_TTS)
    val qwen06Status = registry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B)
    val audioBundleId = when {
      mingStatus.ready -> ModelHarnessRegistry.BUNDLE_MING_TTS
      qwen06Status.ready -> ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B
      else -> null
    }
    Assume.assumeTrue(
      "Push audio-tts-ming or audio-tts-qwen3-0.6b weights to device (${mingStatus.rootPath})",
      audioBundleId != null,
    )

    val llmEngine = LiteRtLlmEngine(
      context = context,
      memoryOrchestrator = memoryOrchestrator,
      harnessRegistry = registry,
    )
    val audioHarness = LiteRtAudioGenHarness(
      context = context,
      harnessRegistry = registry,
      memoryOrchestrator = memoryOrchestrator,
    )
    val avatarHarness = LiteRtDittoAvatarHarness(
      context = context,
      harnessRegistry = registry,
      memoryOrchestrator = memoryOrchestrator,
    )

    val dittoStatuses = avatarHarness.inspectSubgraphs()
    assertEquals(DittoSubgraphSlot.entries.size, dittoStatuses.size)
    val missingDitto = dittoStatuses.filterNot { it.presentOnDisk }.map { it.slot.fileName }
    Assume.assumeTrue(
      "Push all 6 Ditto .tflite subgraphs to ${registry.sideloadModelsRoot().absolutePath}/" +
        "${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}/ (missing: ${missingDitto.joinToString()})",
      missingDitto.isEmpty(),
    )

    var sparkVm: SparkViewModel? = null
    var croppedPortrait: Bitmap? = null
    var drivenAvatarFrame: Bitmap? = null
    val generatedWavs = mutableListOf<File>()
    val workDir = File(context.cacheDir, "hw_e2e_${System.currentTimeMillis()}").apply { mkdirs() }
    val outputMp4 = File(workDir, "full_e2e_studio_export.mp4")
    var profileId: String? = null

    try {
      // -----------------------------------------------------------------------------------------
      // 1) Text Gen: LiteRtLlmEngine -> SparkViewModel -> 4 beats -> 4-beat rapid async rewrite
      // -----------------------------------------------------------------------------------------
      val llmLoadResult = llmEngine.autoLoadInstalledModel(LlmBackend.GPU)
      assertTrue(
        "Failed to load LiteRT-LM model ${llmFile!!.name}: ${llmLoadResult.exceptionOrNull()?.message}",
        llmLoadResult.isSuccess,
      )
      assertTrue(llmEngine.state.value.isReady)
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, llmEngine.state.value.mode)

      val vm = withContext(Dispatchers.Main) {
        SparkViewModel(
          llmEngine = llmEngine,
          clipRepository = ClipRepository(InMemoryE2EClipDao(), InMemoryE2EBrollDao()),
          savedStateHandle = SavedStateHandle(),
          draftStore = SparkDraftStore(),
        )
      }
      sparkVm = vm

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
      generatedState.beats.forEach { beat ->
        assertTrue("Blank headline for ${beat.role}", beat.headline.isNotBlank())
        assertTrue("Blank narration for ${beat.role}", beat.narration.isNotBlank())
        assertFalse(
          "Beat ${beat.role} leaked <think> tag: ${beat.narration}",
          beat.headline.contains("<think", ignoreCase = true) ||
            beat.narration.contains("<think", ignoreCase = true) ||
            beat.narration.contains("</think>", ignoreCase = true),
        )
      }

      val tones = listOf(
        RewriteTone.PUNCHIER,
        RewriteTone.CALMER,
        RewriteTone.SHORTER,
        RewriteTone.MORE_FORMAL,
      )
      withContext(Dispatchers.Main) {
        generatedState.beats.forEachIndexed { idx, beat ->
          vm.onIntent(SparkIntent.RewriteBeat(beat.id, tones[idx]))
        }
      }

      val rewrittenState = withTimeout(240_000L) {
        vm.uiState.first { state ->
          state.rewritingBeatIds.isEmpty() &&
            state.queuedRewriteBeatIds.isEmpty() &&
            state.activeRewriteTones.isEmpty()
        }
      }
      assertNull(rewrittenState.rewritingBeatId)
      assertTrue("Expected empty beatErrors, got ${rewrittenState.beatErrors}", rewrittenState.beatErrors.isEmpty())
      assertEquals(4, rewrittenState.beats.size)
      rewrittenState.beats.forEach { beat ->
        assertTrue("Rewritten narration became blank for ${beat.role}", beat.narration.isNotBlank())
        assertFalse(
          "Rewritten narration leaked <think> tag for ${beat.role}: ${beat.narration}",
          beat.narration.contains("<think", ignoreCase = true) ||
            beat.narration.contains("</think>", ignoreCase = true),
        )
      }
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, llmEngine.state.value.mode)

      withContext(Dispatchers.Main) {
        vm.onIntent(SparkIntent.CancelGeneration)
      }
      llmEngine.unload()
      assertFalse("LLM engine should be unloaded before Audio/Video stages", llmEngine.state.value.isReady)

      // -----------------------------------------------------------------------------------------
      // 2) Audio Gen: Synthesize real WAVs for all 4 beats + verify RIFF/duration/RMS + HuBERT
      // -----------------------------------------------------------------------------------------
      val audioLoadResult = audioHarness.loadBundle(audioBundleId!!, LlmBackend.GPU)
      assertTrue(
        "Failed loading TTS bundle $audioBundleId: ${audioLoadResult.exceptionOrNull()?.message}",
        audioLoadResult.isSuccess,
      )
      assertTrue(audioHarness.state.value.isReady)

      val voicedBeats = mutableListOf<StoryBeat>()
      for (beat in rewrittenState.beats) {
        val synthResult = audioHarness.synthesizeBeat(
          AudioSynthesisRequest(
            clipId = rewrittenState.draftClipId,
            beatId = beat.id,
            text = beat.narration,
            languageTag = "en",
            preferredAccelerator = LlmBackend.GPU,
          ),
        )
        assertTrue(
          "synthesizeBeat(${beat.id}) failed: ${synthResult.exceptionOrNull()?.message}",
          synthResult.isSuccess,
        )
        val synth = synthResult.getOrThrow()
        val wavFile = File(synth.wavPath)
        generatedWavs += wavFile
        assertValidWavAndAudioMetrics(wavFile, expectedSampleRateHz = synth.sampleRateHz)
        voicedBeats += beat.copy(
          durationMs = synth.durationMs.coerceAtLeast(1_000L),
          voiceoverPath = wavFile.absolutePath,
        )
      }

      val beat0HubertWindows = PcmAudioResampler.wavToHubertWindows(generatedWavs.first())
      assertTrue("Expected non-empty 16 kHz HuBERT windows for Beat 0", beat0HubertWindows.isNotEmpty())
      assertTrue(
        "Expected all HuBERT windows to contain 6400 samples",
        beat0HubertWindows.all { it.size == PcmAudioResampler.HUBERT_WINDOW_SAMPLES },
      )

      audioHarness.unload()
      assertFalse("Audio harness should be unloaded before Ditto enrollment", audioHarness.state.value.isReady)

      // -----------------------------------------------------------------------------------------
      // 3) Video Gen: PortraitCropper -> Enroll -> verify separation -> Runtime -> drive HuBERT
      // -----------------------------------------------------------------------------------------
      val portraitSource = File("/data/local/tmp/clipstudio/test/portrait.png")
        .takeIf { it.isFile }
        ?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath) }
        ?: File(context.filesDir, "enrollments/avatar/creator_default/cropped_256.png")
          .takeIf { it.isFile }
          ?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath) }
        ?: Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
      val cropResult = PortraitCropper.cropPortraitWithMetadata(portraitSource)
      portraitSource.recycle()
      croppedPortrait = cropResult.bitmap256
      assertEquals(256, croppedPortrait.width)
      assertEquals(256, croppedPortrait.height)

      val activeProfileId = "e2e_${rewrittenState.draftClipId}"
      profileId = activeProfileId
      val enrollResult = avatarHarness.enrollPortrait(
        croppedPortraitRgba256 = croppedPortrait,
        profileId = activeProfileId,
        accelerator = AvatarAccelerator.GPU,
      )
      assertTrue(
        "enrollPortrait failed: ${enrollResult.exceptionOrNull()?.message}",
        enrollResult.isSuccess,
      )
      val profile = enrollResult.getOrThrow()
      assertTrue("f_ref.bin missing", File(profile.fRefPath).isFile && File(profile.fRefPath).length() > 0L)
      assertTrue("m_ref.bin missing", File(profile.mRefPath).isFile && File(profile.mRefPath).length() > 0L)
      assertFalse(
        "MemoryBudgetOrchestrator rule violated: isEnrollmentLoaded must be false after enrollPortrait()",
        avatarHarness.state.value.isEnrollmentLoaded,
      )

      val runtimeLoadResult = avatarHarness.loadRuntimeSubgraphs(AvatarAccelerator.GPU)
      assertTrue(
        "loadRuntimeSubgraphs failed: ${runtimeLoadResult.exceptionOrNull()?.message}",
        runtimeLoadResult.isSuccess,
      )
      assertTrue(avatarHarness.state.value.isRuntimeLoaded)
      assertFalse(avatarHarness.state.value.isEnrollmentLoaded)

      val windowsToDrive = beat0HubertWindows.take(4)
      for ((idx, window) in windowsToDrive.withIndex()) {
        val frameResult = avatarHarness.driveAudioWindow(window, profile)
        assertTrue(
          "driveAudioWindow[$idx] failed: ${frameResult.exceptionOrNull()?.message}",
          frameResult.isSuccess,
        )
        val frameBitmap = frameResult.getOrThrow()
        assertEquals(256, frameBitmap.width)
        assertEquals(256, frameBitmap.height)
        val pixels = IntArray(256 * 256)
        frameBitmap.getPixels(pixels, 0, 256, 0, 0, 256, 256)
        assertTrue(
          "Driven frame[$idx] 256x256 Bitmap must contain non-uniform rendered pixels",
          pixels.distinct().size > 16,
        )
        drivenAvatarFrame?.let { prev ->
          if (!prev.isRecycled) prev.recycle()
        }
        drivenAvatarFrame = frameBitmap
      }

      val memInfo = Debug.MemoryInfo()
      Debug.getMemoryInfo(memInfo)
      assertTrue("Expected positive totalPss from Debug.MemoryInfo", memInfo.totalPss > 0)
      assertTrue(
        "Process PSS exceeded 8 GiB ceiling: ${memInfo.totalPss} KB",
        memInfo.totalPss < 8 * 1024 * 1024,
      )

      avatarHarness.unloadRuntime()
      assertFalse("Ditto runtime should be unloaded before Media3 export", avatarHarness.state.value.isRuntimeLoaded)

      // -----------------------------------------------------------------------------------------
      // 4) End-to-End Media3 MP4 Export from spark-only ClipProject + beat voiceover WAVs
      // -----------------------------------------------------------------------------------------
      val totalDurationMs = voicedBeats.sumOf { it.durationMs.coerceAtLeast(500L) }
      val clipProject = ClipProject(
        id = rewrittenState.draftClipId,
        title = rewrittenState.clipTitle.ifBlank { "AiClipStudio Hardware E2E" },
        ideaPrompt = rewrittenState.ideaInput,
        deskTag = rewrittenState.deskTag,
        status = ClipStatus.READY,
        beats = voicedBeats,
        trimRange = TrimRange(startMs = 0L, endMs = totalDurationMs),
        sourceVideoUri = null,
        voiceoverPath = voicedBeats.firstOrNull()?.voiceoverPath,
        attachedOverlayIds = listOf("overlay-lower-third-breaking"),
        avatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
      )

      val transformerEngine = ClipTransformerEngine(context)
      var lastProgress = 0
      val exported = withTimeout(180_000L) {
        transformerEngine.exportStudioComposition(
          request = StudioCompositionExportRequest(
            clip = clipProject,
            resolution = ExportResolution.HD_1080_VERTICAL,
            frameRate = ExportFrameRate.FPS_30,
            outputFile = outputMp4,
            burnInLowerThird = true,
            applyStudioGrade = true,
            avatarPortraitBitmap = drivenAvatarFrame,
          ),
          onProgress = { pct -> lastProgress = pct },
        )
      }

      assertEquals(100, lastProgress)
      assertValidMp4WithAudioAndVideo(exported, minDurationMs = 1L)
    } finally {
      sparkVm?.let { vm ->
        withContext(Dispatchers.Main) {
          vm.onIntent(SparkIntent.CancelGeneration)
        }
      }
      runCatching { llmEngine.unload() }
      runCatching { audioHarness.unload() }
      runCatching { avatarHarness.unloadRuntime() }
      croppedPortrait?.let { if (!it.isRecycled) it.recycle() }
      drivenAvatarFrame?.let { if (!it.isRecycled) it.recycle() }
      generatedWavs.forEach { it.delete() }
      profileId?.let { id ->
        File(context.filesDir, "enrollments/avatar/$id").deleteRecursively()
      }
      workDir.deleteRecursively()
    }
  }

  @Test
  fun media3SparkOnlyCompositionExportsValidMp4WithAudioAndVideo() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val workDir = File(context.cacheDir, "media3_spark_only_${System.currentTimeMillis()}").apply {
      mkdirs()
    }
    val beat0Wav = File(workDir, "beat0_440hz.wav")
    val outputMp4 = File(workDir, "spark_only_export.mp4")

    try {
      // Synthesize a real 440 Hz 1.5s PCM16 mono WAV on beat 0
      val sampleRateHz = 44_100
      val sampleCount = (sampleRateHz * 1.5).toInt()
      val pcm = FloatArray(sampleCount) { i ->
        (0.35 * sin(2.0 * PI * 440.0 * i / sampleRateHz)).toFloat()
      }
      PcmAudioResampler.writePcm16MonoWav(beat0Wav, sampleRateHz, pcm)
      assertTrue("Expected non-empty beat0 WAV", beat0Wav.isFile && beat0Wav.length() > 44L)

      val clipId = "spark_only_media3_test"
      val beats = listOf(
        StoryBeat(
          id = "beat_0",
          clipId = clipId,
          orderIndex = 0,
          role = BeatRole.HOOK,
          headline = "24-hour electric shuttle launches downtown",
          narration = "Downtown commuters gain continuous zero-emission loop service starting tonight.",
          visualCue = "Chartreuse lower-third over studio anchor card",
          durationMs = 1_500L,
          voiceoverPath = beat0Wav.absolutePath,
        ),
        StoryBeat(
          id = "beat_1",
          clipId = clipId,
          orderIndex = 1,
          role = BeatRole.TAKEAWAY,
          headline = "Full 12-station coverage active",
          narration = "All twelve transit hubs now sync on a four-minute headway.",
          visualCue = "Closing broadcast ticker",
          durationMs = 1_000L,
          voiceoverPath = null,
        ),
      )

      val clipProject = ClipProject(
        id = clipId,
        title = "Electric Micro-Shuttle Loop",
        ideaPrompt = "Downtown launches 24-hour electric shuttle loop",
        deskTag = "TRANSIT DESK",
        status = ClipStatus.READY,
        beats = beats,
        trimRange = TrimRange(startMs = 0L, endMs = 2_500L),
        sourceVideoUri = null,
        voiceoverPath = beat0Wav.absolutePath,
        attachedOverlayIds = listOf("overlay-lower-third-breaking"),
        avatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
      )

      val transformerEngine = ClipTransformerEngine(context)
      var lastProgress = 0
      val exportedFile = withTimeout(120_000L) {
        transformerEngine.exportStudioComposition(
          request = StudioCompositionExportRequest(
            clip = clipProject,
            resolution = ExportResolution.HD_1080_VERTICAL,
            frameRate = ExportFrameRate.FPS_30,
            outputFile = outputMp4,
            burnInLowerThird = true,
            applyStudioGrade = true,
          ),
          onProgress = { pct -> lastProgress = pct },
        )
      }

      assertEquals(100, lastProgress)
      assertValidMp4WithAudioAndVideo(exportedFile, minDurationMs = 1_000L)
    } finally {
      workDir.deleteRecursively()
    }
  }

  private fun assertValidWavAndAudioMetrics(wavFile: File, expectedSampleRateHz: Int) {
    assertTrue("Expected WAV file at ${wavFile.absolutePath}", wavFile.isFile && wavFile.length() > 44L)
    val header = wavFile.inputStream().use { input ->
      ByteArray(12).also { buf ->
        assertEquals("Incomplete RIFF/WAVE header", 12, input.read(buf))
      }
    }
    assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
    assertEquals("WAVE", String(header, 8, 4, Charsets.US_ASCII))

    val decoded = PcmAudioResampler.parsePcm16MonoWav(wavFile)
    assertEquals(expectedSampleRateHz, decoded.sampleRateHz)
    assertTrue("Expected WAV duration > 500 ms, got ${decoded.durationMs} ms", decoded.durationMs > 500L)

    var sumSq = 0.0
    for (sample in decoded.samples) {
      sumSq += sample * sample
    }
    val rms = sqrt(sumSq / decoded.samples.size.coerceAtLeast(1))
    assertTrue("Expected audible WAV RMS > 0.005, got $rms", rms > 0.005)
  }

  private fun assertValidMp4WithAudioAndVideo(mp4File: File, minDurationMs: Long) {
    assertTrue("Expected exported MP4 at ${mp4File.absolutePath}", mp4File.isFile && mp4File.length() > 0L)
    val retriever = MediaMetadataRetriever()
    try {
      retriever.setDataSource(mp4File.absolutePath)
      val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
      val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
      val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
      assertEquals("Expected MediaMetadataRetriever HAS_VIDEO == yes", "yes", hasVideo)
      assertEquals("Expected MediaMetadataRetriever HAS_AUDIO == yes", "yes", hasAudio)
      assertTrue(
        "Expected MP4 duration >= $minDurationMs ms, got $durationMs ms",
        durationMs >= minDurationMs,
      )
    } finally {
      retriever.release()
    }
  }
}

private class InMemoryE2EClipDao : ClipProjectDao {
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

private class InMemoryE2EBrollDao : BrollAssetDao {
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
