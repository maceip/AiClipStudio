package com.clipstudio.core.ml.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.VideoAvatarHarnessState
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 2-phase Ditto TalkingHead LiteRT runtime harness adhering to Tensor G6 12 GB RAM limits:
 *  - Enrollment loads ONLY `appearance_extractor.tflite` + `motion_extractor.tflite`, serializes
 *    `f_ref.bin`, `m_ref.bin`, `c_ref.bin`, and closes both graphs before runtime loads.
 *  - Runtime runs `hubert_streaming.tflite` on CPU (XNNPACK `0x23`, 4 threads) so it never
 *    contends with `lmdm_step.tflite`, `warp_network_2d_sliced.tflite`, and `decoder_stitch.tflite`
 *    on the LiteRT GPU delegate.
 */
@Singleton
class LiteRtDittoAvatarHarness @Inject constructor(
  @ApplicationContext private val context: Context,
  private val harnessRegistry: ModelHarnessRegistry,
  private val memoryOrchestrator: MemoryBudgetOrchestrator,
) : DittoAvatarHarness {

  private val executor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "clipstudio-litert-ditto").apply { isDaemon = true }
  }
  private val dispatcher = executor.asCoroutineDispatcher()
  private val mutex = Mutex()
  private val sharedEnv: Environment by lazy { Environment.create() }

  private var enrollmentAppearance: SubgraphSession? = null
  private var enrollmentMotion: SubgraphSession? = null

  private var runtimeHubert: SubgraphSession? = null
  private var runtimeLmdm: SubgraphSession? = null
  private var runtimeWarp: SubgraphSession? = null
  private var runtimeDecoder: SubgraphSession? = null

  private val _state = MutableStateFlow(VideoAvatarHarnessState())
  override val state: StateFlow<VideoAvatarHarnessState> = _state.asStateFlow()

  private val enrollmentBudgetHook = object : MemoryManagedEngine {
    override val engineKey: String = MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT
    override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
      if (targetPhase != ActivePipelinePhase.AVATAR_ENROLLMENT) {
        withContext(dispatcher) { mutex.withLock { closeEnrollmentLocked() } }
      }
    }
  }

  private val runtimeBudgetHook = object : MemoryManagedEngine {
    override val engineKey: String = MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME
    override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
      if (targetPhase != ActivePipelinePhase.VIDEO_AVATAR_RENDER) {
        withContext(dispatcher) { mutex.withLock { closeRuntimeLocked() } }
      }
    }
  }

  init {
    memoryOrchestrator.register(enrollmentBudgetHook)
    memoryOrchestrator.register(runtimeBudgetHook)
  }

  override suspend fun inspectSubgraphs(): List<DittoSubgraphStatus> = withContext(dispatcher) {
    val statuses = DittoSubgraphSlot.entries.map { slot ->
      val file = harnessRegistry.resolveDittoSubgraphFile(slot)
      val valid = file != null && ModelHarnessRegistry.hasValidTfliteHeader(file)
      val session = sessionForSlot(slot)
      DittoSubgraphStatus(
        slot = slot,
        presentOnDisk = valid,
        loaded = session != null,
        activeAccelerator = session?.resolvedAccelerator ?: slot.defaultAccelerator,
        lastError = if (file != null && !valid) "Invalid TFL3 flatbuffer header in ${file.name}" else null,
      )
    }
    _state.update { it.copy(subgraphs = statuses) }
    statuses
  }

  override suspend fun enrollPortrait(
    croppedPortraitRgba256: Bitmap,
    profileId: String,
    accelerator: AvatarAccelerator,
  ): Result<AvatarEnrollmentProfile> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.AVATAR_ENROLLMENT)
    return withContext(dispatcher) {
      mutex.withLock {
        _state.update { it.copy(isLoading = true, lastError = null) }
        try {
          val appFile = requireSubgraph(DittoSubgraphSlot.APPEARANCE_EXTRACTOR)
          val motFile = requireSubgraph(DittoSubgraphSlot.MOTION_EXTRACTOR)

          val targetAccel = if (accelerator == AvatarAccelerator.NPU) AvatarAccelerator.GPU else accelerator
          enrollmentAppearance = compileSubgraph(appFile, targetAccel, warmUp = true)
          enrollmentMotion = compileSubgraph(motFile, targetAccel, warmUp = true)
          _state.update { it.copy(isEnrollmentLoaded = true) }

          val resized = if (croppedPortraitRgba256.width == PORTRAIT_SIZE && croppedPortraitRgba256.height == PORTRAIT_SIZE) {
            croppedPortraitRgba256
          } else {
            Bitmap.createScaledBitmap(croppedPortraitRgba256, PORTRAIT_SIZE, PORTRAIT_SIZE, true)
          }
          val rgbTensor = bitmapToFloatChw(resized)

          val appSession = checkNotNull(enrollmentAppearance)
          appSession.inputs.first().writeFloat(rgbTensor)
          appSession.model.run(appSession.inputs, appSession.outputs)
          val fRef = appSession.outputs.first().readFloat()

          val motSession = checkNotNull(enrollmentMotion)
          motSession.inputs.first().writeFloat(rgbTensor)
          motSession.model.run(motSession.inputs, motSession.outputs)
          val mRef = motSession.outputs.first().readFloat()
          val cRef = motSession.outputs.getOrNull(1)?.readFloat() ?: FloatArray(0)

          val enrollDir = File(context.filesDir, "enrollments/avatar/$profileId").apply { mkdirs() }
          val fRefFile = File(enrollDir, "f_ref.bin").also { writeFloatBin(it, fRef) }
          val mRefFile = File(enrollDir, "m_ref.bin").also { writeFloatBin(it, mRef) }
          val cRefFile = File(enrollDir, "c_ref.bin").also { writeFloatBin(it, cRef) }

          val profile = AvatarEnrollmentProfile(
            profileId = profileId,
            fRefPath = fRefFile.absolutePath,
            mRefPath = mRefFile.absolutePath,
            cRefPath = cRefFile.absolutePath,
            sourceWidth = PORTRAIT_SIZE,
            sourceHeight = PORTRAIT_SIZE,
          )
          _state.update {
            it.copy(
              activeProfileId = profileId,
              isLoading = false,
              lastError = null,
            )
          }
          Result.success(profile)
        } catch (t: Throwable) {
          _state.update { it.copy(isLoading = false, lastError = t.message) }
          Result.failure(t)
        } finally {
          // Strict 12 GB unified RAM rule: always close enrollment graphs before returning
          closeEnrollmentLocked()
          memoryOrchestrator.finishPhase(ActivePipelinePhase.AVATAR_ENROLLMENT)
        }
      }
    }
  }

  override suspend fun loadRuntimeSubgraphs(accelerator: AvatarAccelerator): Result<Unit> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    return withContext(dispatcher) {
      mutex.withLock {
        closeRuntimeLocked()
        _state.update { it.copy(isLoading = true, lastError = null) }
        try {
          val hubertFile = requireSubgraph(DittoSubgraphSlot.HUBERT_STREAMING)
          val lmdmFile = requireSubgraph(DittoSubgraphSlot.LMDM_STEP)
          val warpFile = requireSubgraph(DittoSubgraphSlot.WARP_NETWORK)
          val decoderFile = requireSubgraph(DittoSubgraphSlot.DECODER_STITCH)

          val gpuOrCpu = if (accelerator == AvatarAccelerator.NPU) AvatarAccelerator.GPU else accelerator

          // HuBERT MUST run on CPU (XNNPACK) to avoid GPU contention with LMDM/Warp/Decoder
          runtimeHubert = compileSubgraph(hubertFile, AvatarAccelerator.CPU, warmUp = true)
          runtimeLmdm = compileSubgraph(lmdmFile, gpuOrCpu, warmUp = true)
          runtimeWarp = compileSubgraph(warpFile, gpuOrCpu, warmUp = true)
          runtimeDecoder = compileSubgraph(decoderFile, gpuOrCpu, warmUp = true)

          _state.update {
            it.copy(
              isRuntimeLoaded = true,
              isLoading = false,
              lastError = null,
            )
          }
          Result.success(Unit)
        } catch (t: Throwable) {
          closeRuntimeLocked()
          _state.update { it.copy(isRuntimeLoaded = false, isLoading = false, lastError = t.message) }
          Result.failure(t)
        }
      }
    }
  }

  override suspend fun driveAudioWindow(
    pcm16kWindow6400: FloatArray,
    profile: AvatarEnrollmentProfile,
  ): Result<Bitmap> = withContext(dispatcher) {
    mutex.withLock {
      val hubert = runtimeHubert
      val lmdm = runtimeLmdm
      val warp = runtimeWarp
      val decoder = runtimeDecoder
      if (hubert == null || lmdm == null || warp == null || decoder == null) {
        return@withLock Result.failure(
          IllegalStateException("Ditto runtime subgraphs not loaded. Call loadRuntimeSubgraphs() first."),
        )
      }
      require(pcm16kWindow6400.size == PcmAudioResampler.HUBERT_WINDOW_SAMPLES) {
        "Expected ${PcmAudioResampler.HUBERT_WINDOW_SAMPLES} 16 kHz PCM samples, got ${pcm16kWindow6400.size}"
      }

      val startNs = System.nanoTime()
      try {
        val fRef = readFloatBin(File(profile.fRefPath))
        val mRef = readFloatBin(File(profile.mRefPath))

        // 1. Audio -> HuBERT streaming [1, 6400] (CPU XNNPACK)
        hubert.inputs.first().writeFloat(pcm16kWindow6400)
        hubert.model.run(hubert.inputs, hubert.outputs)
        val audioFeat = hubert.outputs.first().readFloat()

        // 2. Motion Diffusion (LMDM) -> driving keypoints (GPU)
        lmdm.inputs[0].writeFloat(audioFeat)
        if (lmdm.inputs.size > 1 && mRef.isNotEmpty()) {
          lmdm.inputs[1].writeFloat(mRef)
        }
        lmdm.model.run(lmdm.inputs, lmdm.outputs)
        val kpDriving = lmdm.outputs.first().readFloat()

        // 3. 2D-Sliced 4D Warp Network -> warped [1, 256, 64, 64] (GPU)
        warp.inputs[0].writeFloat(fRef)
        if (warp.inputs.size > 1) warp.inputs[1].writeFloat(kpDriving)
        if (warp.inputs.size > 2 && mRef.isNotEmpty()) warp.inputs[2].writeFloat(mRef)
        warp.model.run(warp.inputs, warp.outputs)
        val warpedFeatures = warp.outputs.first().readFloat()

        // 4. Decoder + Stitch -> [1, 3, 256, 256] frame (GPU)
        decoder.inputs.first().writeFloat(warpedFeatures)
        decoder.model.run(decoder.inputs, decoder.outputs)
        val rgbOut = decoder.outputs.first().readFloat()

        val bitmap = floatChwToBitmap(rgbOut, PORTRAIT_SIZE, PORTRAIT_SIZE)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f
        _state.update { it.copy(lastFrameTimeMs = elapsedMs, lastError = null) }
        Result.success(bitmap)
      } catch (t: Throwable) {
        _state.update { it.copy(lastError = t.message) }
        Result.failure(t)
      }
    }
  }

  override suspend fun unloadRuntime() {
    withContext(dispatcher) {
      mutex.withLock {
        closeRuntimeLocked()
      }
    }
    memoryOrchestrator.finishPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
  }

  private fun requireSubgraph(slot: DittoSubgraphSlot): File {
    val file = harnessRegistry.resolveDittoSubgraphFile(slot)
      ?: throw IllegalStateException(
        "Missing Ditto subgraph '${slot.fileName}'. Run tools/model-pipeline/export_ditto_litert.py and push to " +
          "${harnessRegistry.sideloadModelsRoot().absolutePath}/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}/",
      )
    require(ModelHarnessRegistry.hasValidTfliteHeader(file)) {
      "Invalid TFL3 flatbuffer header in ${file.absolutePath}"
    }
    return file
  }

  private fun compileSubgraph(
    file: File,
    preferred: AvatarAccelerator,
    warmUp: Boolean,
  ): SubgraphSession {
    val cascade = when (preferred) {
      AvatarAccelerator.NPU, AvatarAccelerator.GPU -> listOf(AvatarAccelerator.GPU, AvatarAccelerator.CPU)
      AvatarAccelerator.CPU -> listOf(AvatarAccelerator.CPU)
    }
    val xnnCacheDir = File(context.codeCacheDir, "litert_ditto_xnnpack").apply { mkdirs() }
    val xnnCache = File(xnnCacheDir, "${file.name}-v1.xnnpack_cache")
    var lastError: Throwable? = null

    for (candidate in cascade) {
      try {
        val accel = if (candidate == AvatarAccelerator.GPU) Accelerator.GPU else Accelerator.CPU
        val options = CompiledModel.Options(accel).apply {
          if (accel == Accelerator.CPU) {
            cpuOptions = CompiledModel.CpuOptions(
              numThreads = 4,
              xnnPackFlags = 0x23,
              xnnPackWeightCachePath = xnnCache.absolutePath,
            )
          }
        }
        val model = CompiledModel.create(file.absolutePath, options, sharedEnv)
        val inputs = model.createInputBuffers()
        val outputs = model.createOutputBuffers()
        if (warmUp) {
          model.run(inputs, outputs)
        }
        return SubgraphSession(model, inputs, outputs, candidate)
      } catch (t: Throwable) {
        lastError = t
      }
    }
    throw IllegalStateException("Failed compiling Ditto subgraph ${file.name}: ${lastError?.message}", lastError)
  }

  private fun sessionForSlot(slot: DittoSubgraphSlot): SubgraphSession? = when (slot) {
    DittoSubgraphSlot.APPEARANCE_EXTRACTOR -> enrollmentAppearance
    DittoSubgraphSlot.MOTION_EXTRACTOR -> enrollmentMotion
    DittoSubgraphSlot.HUBERT_STREAMING -> runtimeHubert
    DittoSubgraphSlot.LMDM_STEP -> runtimeLmdm
    DittoSubgraphSlot.WARP_NETWORK -> runtimeWarp
    DittoSubgraphSlot.DECODER_STITCH -> runtimeDecoder
  }

  private fun closeEnrollmentLocked() {
    enrollmentAppearance?.close()
    enrollmentMotion?.close()
    enrollmentAppearance = null
    enrollmentMotion = null
    _state.update { it.copy(isEnrollmentLoaded = false) }
  }

  private fun closeRuntimeLocked() {
    runtimeHubert?.close()
    runtimeLmdm?.close()
    runtimeWarp?.close()
    runtimeDecoder?.close()
    runtimeHubert = null
    runtimeLmdm = null
    runtimeWarp = null
    runtimeDecoder = null
    _state.update { it.copy(isRuntimeLoaded = false) }
  }

  private fun bitmapToFloatChw(bitmap: Bitmap): FloatArray {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val out = FloatArray(3 * w * h)
    val plane = w * h
    for (i in 0 until plane) {
      val px = pixels[i]
      out[i] = ((px shr 16) and 0xFF) / 255f
      out[plane + i] = ((px shr 8) and 0xFF) / 255f
      out[2 * plane + i] = (px and 0xFF) / 255f
    }
    return out
  }

  private fun floatChwToBitmap(tensor: FloatArray, w: Int, h: Int): Bitmap {
    val plane = w * h
    val pixels = IntArray(plane)
    for (i in 0 until plane) {
      val r = (tensor.getOrElse(i) { 0f }.coerceIn(0f, 1f) * 255f).toInt()
      val g = (tensor.getOrElse(plane + i) { 0f }.coerceIn(0f, 1f) * 255f).toInt()
      val b = (tensor.getOrElse(2 * plane + i) { 0f }.coerceIn(0f, 1f) * 255f).toInt()
      pixels[i] = Color.rgb(r, g, b)
    }
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
      setPixels(pixels, 0, w, 0, 0, w, h)
    }
  }

  private fun writeFloatBin(file: File, values: FloatArray) {
    val bb = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (v in values) bb.putFloat(v)
    FileOutputStream(file).use { it.write(bb.array()) }
  }

  private fun readFloatBin(file: File): FloatArray {
    if (!file.isFile || file.length() < 4L) return FloatArray(0)
    val bytes = FileInputStream(file).use { it.readBytes() }
    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    return FloatArray(bytes.size / 4) { bb.getFloat() }
  }

  private class SubgraphSession(
    val model: CompiledModel,
    val inputs: List<TensorBuffer>,
    val outputs: List<TensorBuffer>,
    val resolvedAccelerator: AvatarAccelerator,
  ) : AutoCloseable {
    override fun close() {
      inputs.forEach { runCatching { it.close() } }
      outputs.forEach { runCatching { it.close() } }
      runCatching { model.close() }
    }
  }

  companion object {
    const val PORTRAIT_SIZE = 256
  }
}
