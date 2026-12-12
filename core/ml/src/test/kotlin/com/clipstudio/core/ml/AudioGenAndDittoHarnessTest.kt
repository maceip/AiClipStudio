package com.clipstudio.core.ml

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.data.prefs.StudioPreferencesDataStore
import com.clipstudio.core.data.repository.CreatorCloneRepository
import com.clipstudio.core.ml.audio.LiteRtAudioGenHarness
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.CharClasses
import com.clipstudio.core.ml.audio.ming.HostMath
import com.clipstudio.core.ml.audio.ming.MingEngine
import com.clipstudio.core.ml.audio.ming.Placement
import com.clipstudio.core.ml.avatar.AnimatedAvatarAudioSpan
import com.clipstudio.core.ml.avatar.AnimatedAvatarRenderRequest
import com.clipstudio.core.ml.avatar.DittoAvatarHarness
import com.clipstudio.core.ml.avatar.LiteRtAnimatedAvatarFrameRenderer
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.VideoAvatarHarnessState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AudioGenAndDittoHarnessTest {

  private fun writeTfl3File(file: File): File {
    file.parentFile?.mkdirs()
    file.writeBytes(
      byteArrayOf(
        0x1C, 0x00, 0x00, 0x00,
        'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(),
        0x00,
      ),
    )
    return file
  }

  private fun stageValidDitto6Of6(context: android.content.Context) {
    val dir = File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}").apply { mkdirs() }
    DittoSubgraphSlot.entries.forEach { slot ->
      writeTfl3File(File(dir, slot.fileName))
    }
  }

  private fun stageValidAvatarEnrollment(context: android.content.Context): AvatarEnrollmentProfile {
    val dir = File(context.filesDir, "enrollments/avatar/creator_default").apply { mkdirs() }
    val fRef = File(dir, "f_ref.bin").apply { writeBytes(ByteArray(16) { 1 }) }
    val mRef = File(dir, "m_ref.bin").apply { writeBytes(ByteArray(16) { 2 }) }
    val cRef = File(dir, "c_ref.bin").apply { writeBytes(ByteArray(16) { 3 }) }
    val png = File(dir, "cropped_256.png")
    val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(Color.DKGRAY)
    png.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bmp.recycle()
    return AvatarEnrollmentProfile(
      profileId = "creator_default",
      fRefPath = fRef.absolutePath,
      mRefPath = mRef.absolutePath,
      cRefPath = cRef.absolutePath,
      portraitPngPath = png.absolutePath,
    )
  }

  @Test
  fun dittoHubert50HzPoolingEmitsTen25FpsFramesPer19FrameWindowAndSlicesHistory() {
    val featDim = LiteRtDittoAvatarHarness.HUBERT_FEAT_DIM
    val nineteenFrames = FloatArray(19 * featDim) { idx ->
      (idx / featDim).toFloat()
    }

    val pooled = LiteRtDittoAvatarHarness.poolHubert50HzTo25HzFrames(nineteenFrames)
    assertEquals(10, pooled.size)
    // Pairs (0,1)..(16,17) -> averages 0.5, 2.5, ..., 16.5; odd trailing frame 18 -> 18.0
    assertEquals(0.5f, pooled[0][0], 1e-5f)
    assertEquals(16.5f, pooled[8][0], 1e-5f)
    assertEquals(18.0f, pooled[9][0], 1e-5f)

    assertEquals(0..9, LiteRtDittoAvatarHarness.resolveNewWindowSliceRange(historySizeAfterPush = 10, addedCount = 10))
    assertEquals(10..19, LiteRtDittoAvatarHarness.resolveNewWindowSliceRange(historySizeAfterPush = 20, addedCount = 10))
    assertEquals(70..79, LiteRtDittoAvatarHarness.resolveNewWindowSliceRange(historySizeAfterPush = 80, addedCount = 10))

    val singleFrame = LiteRtDittoAvatarHarness.poolHubert50HzTo25HzFrames(FloatArray(featDim) { 7f })
    assertEquals(1, singleFrame.size)
    assertEquals(7f, singleFrame[0][0], 1e-5f)
  }

  @Test
  fun dittoHarnessDefaultDriveAudioWindowFramesWrapsDriveAudioWindow() = runBlocking {
    val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
    val stub = object : DittoAvatarHarness {
      override val state: StateFlow<VideoAvatarHarnessState> = MutableStateFlow(VideoAvatarHarnessState())
      override suspend fun inspectSubgraphs(): List<DittoSubgraphStatus> = emptyList()
      override suspend fun enrollPortrait(
        croppedPortraitRgba256: Bitmap,
        profileId: String,
        accelerator: AvatarAccelerator,
      ): Result<AvatarEnrollmentProfile> = Result.failure(UnsupportedOperationException())

      override suspend fun loadRuntimeSubgraphs(accelerator: AvatarAccelerator): Result<Unit> = Result.success(Unit)
      override suspend fun driveAudioWindow(
        pcm16kWindow6400: FloatArray,
        profile: AvatarEnrollmentProfile,
      ): Result<Bitmap> = Result.success(bmp)

      override suspend fun unloadRuntime() = Unit
    }

    val res = stub.driveAudioWindowFrames(
      FloatArray(PcmAudioResampler.HUBERT_WINDOW_SAMPLES),
      AvatarEnrollmentProfile("p", "f", "m", "c"),
    )
    assertTrue(res.isSuccess)
    assertEquals(listOf(bmp), res.getOrThrow())
  }

  @Test
  fun animatedAvatarFrameRendererReturnsNullWhenWeightsOrPortraitMissing() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val cloneStore = CreatorCloneRepository(StudioPreferencesDataStore(context), context)
    val orchestrator = MemoryBudgetOrchestrator()
    val dittoHarness = LiteRtDittoAvatarHarness(context, registry, orchestrator)
    val renderer = LiteRtAnimatedAvatarFrameRenderer(dittoHarness, registry, cloneStore)

    val stagingDir = File(context.cacheDir, "ditto_missing_test").apply { mkdirs() }
    val wavFile = File(context.cacheDir, "voice_sample.wav")
    PcmAudioResampler.writePcm16MonoWav(wavFile, 24_000, FloatArray(24_000) { 0.1f })

    val missingWeightsProfile = stageValidAvatarEnrollment(context)
    File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}").deleteRecursively()
    assertFalse(renderer.isDittoReadyOnDisk())
    assertNull(
      renderer.renderAnimatedFrames(
        AnimatedAvatarRenderRequest(
          clipId = "clip-1",
          profile = missingWeightsProfile,
          spans = listOf(AnimatedAvatarAudioSpan(0L, 800L, wavFile.absolutePath)),
          totalDurationMs = 800L,
          stagingDir = stagingDir,
        ),
      ),
    )

    // Stage 6/6 weights but remove f_ref.bin -> still returns null gracefully
    stageValidDitto6Of6(context)
    assertTrue(renderer.isDittoReadyOnDisk())
    File(missingWeightsProfile.fRefPath).delete()
    assertNull(
      renderer.renderAnimatedFrames(
        AnimatedAvatarRenderRequest(
          clipId = "clip-1",
          profile = missingWeightsProfile,
          spans = listOf(AnimatedAvatarAudioSpan(0L, 800L, wavFile.absolutePath)),
          totalDurationMs = 800L,
          stagingDir = stagingDir,
        ),
      ),
    )
  }

  @Test
  fun animatedAvatarFrameRendererProduces25FpsTimelineRecyclesBitmapsAndAlwaysUnloadsInFinally() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    stageValidDitto6Of6(context)
    val profile = stageValidAvatarEnrollment(context)

    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val cloneStore = CreatorCloneRepository(StudioPreferencesDataStore(context), context)

    val producedBitmaps = mutableListOf<Bitmap>()
    var loadCount = 0
    var unloadCount = 0
    var failSecondWindow = false

    val fakeDitto = object : DittoAvatarHarness {
      override val state: StateFlow<VideoAvatarHarnessState> = MutableStateFlow(VideoAvatarHarnessState())
      override suspend fun inspectSubgraphs(): List<DittoSubgraphStatus> = emptyList()
      override suspend fun enrollPortrait(
        croppedPortraitRgba256: Bitmap,
        profileId: String,
        accelerator: AvatarAccelerator,
      ): Result<AvatarEnrollmentProfile> = Result.failure(UnsupportedOperationException())

      override suspend fun loadRuntimeSubgraphs(accelerator: AvatarAccelerator): Result<Unit> {
        loadCount += 1
        return Result.success(Unit)
      }

      override suspend fun driveAudioWindow(
        pcm16kWindow6400: FloatArray,
        profile: AvatarEnrollmentProfile,
      ): Result<Bitmap> = Result.success(Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888))

      override suspend fun driveAudioWindowFrames(
        pcm16kWindow6400: FloatArray,
        profile: AvatarEnrollmentProfile,
      ): Result<List<Bitmap>> {
        if (failSecondWindow && producedBitmaps.isNotEmpty()) {
          throw IllegalStateException("Simulated mid-render error")
        }
        val batch = (0 until 10).map { idx ->
          Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb((idx * 25) % 255, 120, 180))
          }
        }
        producedBitmaps += batch
        return Result.success(batch)
      }

      override suspend fun unloadRuntime() {
        unloadCount += 1
      }
    }

    val wavFile = File(context.cacheDir, "ditto_08s_24k.wav")
    val samples = FloatArray(19_200) { i -> (0.4 * sin(2.0 * PI * 320.0 * i / 24_000.0)).toFloat() }
    PcmAudioResampler.writePcm16MonoWav(wavFile, 24_000, samples)

    val renderer = LiteRtAnimatedAvatarFrameRenderer(fakeDitto, registry, cloneStore)
    val stagingDir = File(context.cacheDir, "ditto_25fps_out").apply { deleteRecursively(); mkdirs() }
    val progressEvents = mutableListOf<Pair<Int, Int>>()

    val request = AnimatedAvatarRenderRequest(
      clipId = "clip-25fps",
      profile = profile,
      spans = listOf(
        AnimatedAvatarAudioSpan(startMs = 0L, endMs = 800L, wavPath = wavFile.absolutePath),
        AnimatedAvatarAudioSpan(startMs = 800L, endMs = 1_200L, wavPath = null),
      ),
      totalDurationMs = 1_200L,
      stagingDir = stagingDir,
      targetFps = 25,
    )

    val timeline = renderer.renderAnimatedFrames(request) { done, total ->
      progressEvents += done to total
    }

    assertNotNull(timeline)
    assertEquals(25, timeline!!.fps)
    assertEquals(30, timeline.frameFiles.size) // 1.2 s @ 25 FPS = 30 frames
    assertEquals(1, loadCount)
    assertEquals(1, unloadCount)
    assertEquals(20, producedBitmaps.size)
    assertTrue("All disk-rendered Bitmaps must be recycled promptly", producedBitmaps.all { it.isRecycled })
    assertTrue(timeline.frameFiles.all { it.isFile && it.length() > 0L })
    assertTrue(progressEvents.isNotEmpty())
    assertEquals(timeline.frameFiles[0], timeline.frameFileAtTimeMs(0L))
    assertEquals(timeline.frameFiles[10], timeline.frameFileAtTimeMs(400L))
    assertEquals(timeline.frameFiles[29], timeline.frameFileAtTimeMs(1_160L))

    // Callback mode yields unrecycled Bitmaps and exact frameTimeMs
    producedBitmaps.clear()
    val callbackFrames = mutableListOf<Triple<Int, Long, Bitmap>>()
    val emitted = renderer.renderFramesWithCallback(request) { idx, timeMs, bmp ->
      callbackFrames += Triple(idx, timeMs, bmp)
    }
    assertEquals(20, emitted)
    assertEquals(2, loadCount)
    assertEquals(2, unloadCount)
    assertEquals(0L, callbackFrames.first().second)
    assertEquals(40L, callbackFrames[1].second)
    assertEquals(760L, callbackFrames.last().second)
    assertTrue(callbackFrames.all { !it.third.isRecycled })
    callbackFrames.forEach { it.third.recycle() }

    // Error mid-render still calls unloadRuntime() in finally
    producedBitmaps.clear()
    failSecondWindow = true
    val threw = runCatching { renderer.renderAnimatedFrames(request) }
    assertTrue(threw.isFailure)
    assertEquals(3, loadCount)
    assertEquals(3, unloadCount)
  }

  @Test
  fun liteRtAudioGenHarnessHonestCapabilityAndTensorBufferBounds() {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val encoderFile = File(
      context.filesDir,
      "models/${ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT}/speaker_encoder.tflite",
    )
    encoderFile.delete()
    File(context.filesDir, "models/speaker_encoder.tflite").delete()

    val orchestrator = MemoryBudgetOrchestrator()
    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val harness = LiteRtAudioGenHarness(context, registry, orchestrator)

    assertFalse(harness.hasNeuralSpeakerEncoder())
    assertFalse(harness.state.value.activeCapability.supportsZeroShotCloning)
    assertFalse(harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_MING_TTS, "en").supportsZeroShotCloning)
    assertEquals(
      "Ming Built-in (US_Emma)",
      harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_MING_TTS, "en").builtInSpeakerLabel,
    )
    assertEquals(
      "Ming Built-in (灵小雅)",
      harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_MING_TTS, "zh").builtInSpeakerLabel,
    )
    assertFalse(harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B).supportsZeroShotCloning)
    assertFalse(harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT).supportsZeroShotCloning)

    // Stage valid TFL3 Ming voice-cloning files -> Ming 3.0 supports zero-shot cloning, Qwen3 models do not
    val mingDir = registry.resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_MING_TTS).apply { mkdirs() }
    writeTfl3File(File(mingDir, "enc_ref_wfp16.tflite"))
    writeTfl3File(File(mingDir, "spk_wav44k_fp32.tflite"))
    writeTfl3File(File(mingDir, "agg_r4b_wfp16.tflite"))
    assertTrue(harness.hasNeuralSpeakerEncoder())
    assertTrue(harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_MING_TTS).supportsZeroShotCloning)
    assertFalse(harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT).supportsZeroShotCloning)
    assertFalse(harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B).supportsZeroShotCloning)

    // Stage Qwen3 speaker_encoder.tflite -> Qwen3 1.7B now supports zero-shot cloning, 0.6B still does not
    val qwenEncoder = File(context.filesDir, "models/speaker_encoder.tflite").apply { parentFile?.mkdirs() }
    writeTfl3File(qwenEncoder)
    assertTrue(harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT).supportsZeroShotCloning)
    assertFalse(harness.activeCapabilityFor(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B).supportsZeroShotCloning)
    qwenEncoder.delete()

    // TensorBuffer truncation & zero-padding bounds check
    val longPcm = FloatArray(48_000) { (it + 1).toFloat() }
    val truncated = LiteRtAudioGenHarness.fitFloatBuffer(longPcm, 16_000)
    assertEquals(16_000, truncated.size)
    assertEquals(1f, truncated[0], 0f)
    assertEquals(16_000f, truncated[15_999], 0f)

    val shortPcm = FloatArray(4_000) { 0.5f }
    val padded = LiteRtAudioGenHarness.fitFloatBuffer(shortPcm, 16_000)
    assertEquals(16_000, padded.size)
    assertEquals(0.5f, padded[3_999], 0f)
    assertEquals(0f, padded[4_000], 0f)
  }

  @Test
  fun liteRtAudioGenHarnessCooperativeCancelSynthesisKillsChildProcessPromptly() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val orchestrator = MemoryBudgetOrchestrator()
    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val harness = LiteRtAudioGenHarness(context, registry, orchestrator)

    val activeReq = LiteRtAudioGenHarness.ActiveSynthesis()
    harness.trackActiveSynthesisForTest(activeReq)
    val proc = ProcessBuilder("sh", "-c", "sleep 30").redirectErrorStream(true).start()
    val reader = Thread { runCatching { proc.inputStream.readBytes() } }.apply { isDaemon = true; start() }

    val canceller = launch(Dispatchers.Default) {
      delay(150L)
      harness.cancelSynthesis()
    }

    var cancelled = false
    withTimeout(3_000L) {
      try {
        harness.awaitProcessCooperatively(proc, reader, activeReq)
      } catch (_: CancellationException) {
        cancelled = true
      }
    }
    canceller.join()
    harness.trackActiveSynthesisForTest(null)

    assertTrue("cancelSynthesis() must abort child process cooperatively", cancelled)
    assertFalse("Child process must be terminated after cancelSynthesis()", proc.isAlive)
  }

  @Test
  fun mingEngineRespectsCancelledPredicateWithoutHanging() {
    val dir = Files.createTempDirectory("ming_cancel_unit").toFile()
    try {
      // Minimal char_classes + tokenizer + tables to verify cancelled() aborts immediately
      val ccBuf = ByteBuffer.allocate(4 + 16).order(ByteOrder.LITTLE_ENDIAN)
      ccBuf.putInt(2)
      ccBuf.putInt(0); ccBuf.putInt(CharClasses.WS or CharClasses.PY_SPACE)
      ccBuf.putInt(33); ccBuf.putInt(CharClasses.L or CharClasses.PY_ALNUM)
      File(dir, "char_classes.bin").writeBytes(ccBuf.array())

      val bs = mutableListOf<Int>()
      for (b in 33..126) bs.add(b)
      for (b in 161..172) bs.add(b)
      for (b in 174..255) bs.add(b)
      val cs = bs.toMutableList()
      var extra = 0
      for (b in 0 until 256) {
        if (b !in bs) {
          bs.add(b)
          cs.add(256 + extra)
          extra++
        }
      }
      val byteMap = IntArray(256)
      for (i in bs.indices) byteMap[bs[i]] = cs[i]
      val vocab = (0 until 256).joinToString("\n") { b -> String(Character.toChars(byteMap[b])) } + "\n"
      File(dir, "tokenizer_vocab.txt").writeText(vocab)
      File(dir, "tokenizer_merges.txt").writeText("")
      File(dir, "tokenizer_added.txt").writeText(
        listOf(
          256 to "<|im_start|>",
          257 to "<|im_end|>",
          258 to "<|vision_start|>",
          259 to "<|vision_pad|>",
          260 to "<|vision_end|>",
          261 to "<audio>",
          262 to "<audioPatch>",
        ).joinToString("\n") { "${it.first}\t${it.second}" } + "\n",
      )
      File(dir, "embed_tokens_f16.bin").writeBytes(ByteArray(263 * HostMath.HIDDEN * 2))
      HostMath.writeF32(File(dir, "temb_epss10.bin"), FloatArray(HostMath.FLOW_STEPS * HostMath.TEMB))
      HostMath.writeF32(
        File(dir, "istft_window.bin"),
        FloatArray(3528) { i -> (0.5 * (1.0 - cos(2.0 * PI * i / 3528.0))).toFloat() },
      )
      HostMath.writeF32(File(dir, "stop_head.bin"), FloatArray(2 * HostMath.HIDDEN + 2))

      var steps = 0
      val factory: (String, File, com.clipstudio.core.ml.audio.ming.Backend) -> com.clipstudio.core.ml.audio.ming.GraphCall =
        { _, _, backend ->
          object : com.clipstudio.core.ml.audio.ming.GraphCall {
            override val compileMs = 1.0
            override val lastWriteMs = 0.1
            override val resolvedBackend = backend
            override fun call(sig: String, inputs: Array<FloatArray>, read: IntArray?): Array<FloatArray?> = when (sig) {
              "prefill" -> arrayOf(null, FloatArray(HostMath.KV * 64 * 64), FloatArray(HostMath.KV * 64 * 64))
              "step" -> {
                steps += 1
                arrayOf(FloatArray(HostMath.HIDDEN), FloatArray(HostMath.KV * 64), FloatArray(HostMath.KV * 64))
              }
              "flow" -> arrayOf(FloatArray(HostMath.LATENT))
              "agg" -> arrayOf(FloatArray(HostMath.HIDDEN))
              else -> arrayOf(FloatArray(4 * HostMath.DEC_CHUNK * HostMath.HEAD_WIDTH), FloatArray(HostMath.KV * HostMath.DEC_PAST * HostMath.HEAD_DIM), FloatArray(HostMath.KV * HostMath.DEC_PAST * HostMath.HEAD_DIM))
            }

            override fun close() = Unit
          }
        }

      val res = runCatching {
        MingEngine(
          dir = dir,
          placement = Placement.parse(Placement.GPU_D16),
          decoderThread = true,
          graphFactory = factory,
        ).use { engine ->
          engine.synthesizeToPcm(
            text = "Cancellation check sentence.",
            languageId = "en",
            cancelled = { steps >= 1 },
          )
        }
      }
      assertTrue(res.isFailure)
      assertTrue(
        "Expected CancellationException, got ${res.exceptionOrNull()}",
        res.exceptionOrNull() is java.util.concurrent.CancellationException,
      )
      assertEquals(1, steps)
    } finally {
      dir.deleteRecursively()
    }
  }
}
