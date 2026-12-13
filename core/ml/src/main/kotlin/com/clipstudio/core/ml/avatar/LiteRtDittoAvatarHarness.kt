package com.clipstudio.core.ml.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.harness.LiteRtGpuGate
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 2-phase Ditto TalkingHead LiteRT runtime harness adhering to Tensor G6 12 GB RAM limits:
 *  - Enrollment loads ONLY `appearance_extractor.tflite` + `motion_extractor.tflite`, serializes
 *    `f_ref.bin`, `m_ref.bin`, `c_ref.bin`, and closes both graphs before runtime loads.
 *  - Runtime runs `hubert_streaming.tflite` on CPU (XNNPACK `0x23`, 4 threads) so it never
 *    contends with `lmdm_step.tflite`, `warp_network_2d_sliced.tflite`, and `decoder_stitch.tflite`
 *    on the LiteRT GPU delegate.
 *  - Caches `fRef` / `mRef` / `cRef` float arrays in memory keyed by `profileId` (cleared on
 *    `unloadRuntime()` and `enrollPortrait()`) to eliminate multi-MB disk reads per frame.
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
  private val sharedEnv: Environment by lazy {
    com.clipstudio.core.ml.harness.NpuDispatchDirectoryResolver.createEnvironment(
      context = context,
      socFamily = harnessRegistry.detectDeviceSocFamily(),
    )
  }

  private var enrollmentAppearance: SubgraphSession? = null
  private var enrollmentMotion: SubgraphSession? = null

  private var runtimeHubert: SubgraphSession? = null
  private var runtimeLmdm: SubgraphSession? = null
  private var runtimeWarp: SubgraphSession? = null
  private var runtimeDecoder: SubgraphSession? = null

  private val enrollmentCache = mutableMapOf<String, CachedEnrollmentTensors>()
  private val hubertHistory = ArrayDeque<FloatArray>(LMDM_SEQ_FRAMES)
  private val alphasCumprod: FloatArray by lazy { buildCosineAlphasCumprod(LMDM_TIMESTEPS) }

  private val _state = MutableStateFlow(VideoAvatarHarnessState())
  override val state: StateFlow<VideoAvatarHarnessState> = _state.asStateFlow()

  private val enrollmentBudgetHook = object : MemoryManagedEngine {
    override val engineKey: String = MemoryBudgetOrchestrator.KEY_AVATAR_ENROLLMENT
    override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
      if (targetPhase != ActivePipelinePhase.AVATAR_ENROLLMENT &&
        targetPhase != ActivePipelinePhase.IDLE
      ) {
        withContext(dispatcher) {
          mutex.withLock {
            closeEnrollmentLocked()
            updateSubgraphsLocked()
          }
        }
      }
    }
  }

  private val runtimeBudgetHook = object : MemoryManagedEngine {
    override val engineKey: String = MemoryBudgetOrchestrator.KEY_AVATAR_RUNTIME
    override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
      if (targetPhase != ActivePipelinePhase.VIDEO_AVATAR_RENDER &&
        targetPhase != ActivePipelinePhase.IDLE
      ) {
        withContext(dispatcher) {
          mutex.withLock {
            closeRuntimeLocked()
            updateSubgraphsLocked()
          }
        }
      }
    }
  }

  init {
    memoryOrchestrator.register(enrollmentBudgetHook)
    memoryOrchestrator.register(runtimeBudgetHook)
  }

  override suspend fun inspectSubgraphs(): List<DittoSubgraphStatus> = withContext(dispatcher) {
    mutex.withLock {
      updateSubgraphsLocked()
    }
  }

  override suspend fun enrollPortrait(
    croppedPortraitRgba256: Bitmap,
    profileId: String,
    accelerator: AvatarAccelerator,
  ): Result<AvatarEnrollmentProfile> = enroll(croppedPortraitRgba256, profileId, accelerator, null)

  override suspend fun enrollCapture(
    croppedPortraitRgba256: Bitmap,
    profileId: String,
    accelerator: AvatarAccelerator,
    source: PortraitSource,
  ): Result<AvatarEnrollmentProfile> = enroll(croppedPortraitRgba256, profileId, accelerator, source)

  private suspend fun enroll(
    croppedPortraitRgba256: Bitmap,
    profileId: String,
    accelerator: AvatarAccelerator,
    source: PortraitSource?,
  ): Result<AvatarEnrollmentProfile> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.AVATAR_ENROLLMENT)
    return try {
      withContext(dispatcher) {
        mutex.withLock {
          enrollmentCache.clear()
          hubertHistory.clear()
          closeRuntimeLocked()
          closeEnrollmentLocked()
          _state.update { it.copy(isLoading = true, lastError = null) }
          try {
            val targetAccel = if (accelerator == AvatarAccelerator.NPU) AvatarAccelerator.GPU else accelerator
            enrollmentAppearance = compileSlotSubgraph(DittoSubgraphSlot.APPEARANCE_EXTRACTOR, targetAccel, warmUp = true)
            enrollmentMotion = compileSlotSubgraph(DittoSubgraphSlot.MOTION_EXTRACTOR, targetAccel, warmUp = true)
            _state.update { it.copy(isEnrollmentLoaded = true) }
            updateSubgraphsLocked()

            val resized = if (croppedPortraitRgba256.width == PORTRAIT_SIZE && croppedPortraitRgba256.height == PORTRAIT_SIZE) {
              croppedPortraitRgba256
            } else {
              croppedPortraitRgba256.scale(PORTRAIT_SIZE, PORTRAIT_SIZE)
            }
            val enrollDir = File(context.filesDir, "enrollments/avatar/$profileId").apply { mkdirs() }
            val required = setOf("cropped_256.png", "f_ref.bin", "m_ref.bin", "c_ref.bin")
            val sourceFiles = setOf(PortraitCropper.SOURCE_PORTRAIT_FILE, PortraitCropper.CROP_META_FILE)
            val mouthFiles = MouthReferences.FILES + MouthReferences.LIMITS
            com.clipstudio.core.ml.EnrollmentFiles(enrollDir, required + sourceFiles + mouthFiles).use { transaction ->
              val portraitFile = File(transaction.stage, "cropped_256.png")
              val fRef: FloatArray
              val mRef: FloatArray
              val cRef: FloatArray
              try {
                val rgbTensor = bitmapToFloatChw(resized)

                val appSession = checkNotNull(enrollmentAppearance)
                fRef = appSession.withExecutionLock {
                  appSession.inputs.first().writeFloat(rgbTensor)
                  appSession.model.run(appSession.inputs, appSession.outputs)
                  appSession.outputs.first().readFloat()
                }

                val motSession = checkNotNull(enrollmentMotion)
                val motionResult = motSession.withExecutionLock {
                  motSession.inputs.first().writeFloat(rgbTensor)
                  motSession.model.run(motSession.inputs, motSession.outputs)
                  Triple(
                    motSession.outputs.first().readFloat(),
                    motSession.outputs.getOrNull(1)?.readFloat(),
                    motSession.outputs.getOrNull(2)?.readFloat(),
                  )
                }
                mRef = motionResult.first
                val kpSource = motionResult.second
                val kpCanonical = motionResult.third
                cRef = when {
                  kpSource != null && kpCanonical != null -> FloatArray(kpSource.size + kpCanonical.size).apply {
                    System.arraycopy(kpSource, 0, this, 0, kpSource.size)
                    System.arraycopy(kpCanonical, 0, this, kpSource.size, kpCanonical.size)
                  }
                  kpSource != null -> kpSource
                  else -> FloatArray(0)
                }

                FileOutputStream(portraitFile).use { out ->
                  check(resized.compress(Bitmap.CompressFormat.PNG, 100, out))
                }
              } finally {
                if (resized !== croppedPortraitRgba256) {
                  resized.recycle()
                }
              }
              require(fRef.size == 512 * 64 * 64 && mRef.size == 265 && cRef.size == 126 &&
                fRef.all { it.isFinite() } && mRef.all { it.isFinite() } && cRef.all { it.isFinite() }) {
                "The face model returned an invalid profile. Your previous portrait was kept."
              }
              writeFloatBin(File(transaction.stage, "f_ref.bin"), fRef)
              writeFloatBin(File(transaction.stage, "m_ref.bin"), mRef)
              writeFloatBin(File(transaction.stage, "c_ref.bin"), cRef)
              source?.persist(transaction.stage)
              val expected = if (source == null) required else required + sourceFiles
              transaction.publish(if (source?.references == null) expected else expected + mouthFiles)
            }
            enrollmentCache.remove(profileId)

            val profile = AvatarEnrollmentProfile(
              profileId = profileId,
              fRefPath = File(enrollDir, "f_ref.bin").absolutePath,
              mRefPath = File(enrollDir, "m_ref.bin").absolutePath,
              cRefPath = File(enrollDir, "c_ref.bin").absolutePath,
              sourceWidth = PORTRAIT_SIZE,
              sourceHeight = PORTRAIT_SIZE,
              portraitPngPath = File(enrollDir, "cropped_256.png").absolutePath,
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
            updateSubgraphsLocked()
          }
        }
      }
    } finally {
      withContext(NonCancellable) {
        memoryOrchestrator.finishPhase(ActivePipelinePhase.AVATAR_ENROLLMENT)
      }
    }
  }

  override suspend fun loadRuntimeSubgraphs(accelerator: AvatarAccelerator): Result<Unit> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    val result = try {
      withContext(dispatcher) {
        mutex.withLock {
          closeEnrollmentLocked()
          closeRuntimeLocked()
          _state.update { it.copy(isLoading = true, lastError = null) }
          try {
            val hubertFile = requireSubgraph(DittoSubgraphSlot.HUBERT_STREAMING)
            val warpFile = requireSubgraph(DittoSubgraphSlot.WARP_NETWORK)

            val gpuOrCpu = if (accelerator == AvatarAccelerator.NPU) AvatarAccelerator.GPU else accelerator

            // HuBERT MUST run on CPU (XNNPACK) to avoid GPU contention with LMDM/Warp/Decoder
            runtimeHubert = compileSubgraph(hubertFile, AvatarAccelerator.CPU, warmUp = true)
            runtimeLmdm = compileSlotSubgraph(DittoSubgraphSlot.LMDM_STEP, gpuOrCpu, warmUp = true)
            // Warp runs on CPU (XNNPACK): on Pixel 11 Pro XL / Tensor G6 the LiteRT OpenCL delegate accepts
            // all 959 warp nodes and then SIGSEGVs natively during delegate init (FP16 and FP32 alike), which cannot be caught
            // by the GPU -> CPU cascade. Uses the slot default so it follows DittoSubgraphSlot.
            runtimeWarp = compileSubgraph(warpFile, DittoSubgraphSlot.WARP_NETWORK.defaultAccelerator, warmUp = true)
            runtimeDecoder = compileSlotSubgraph(DittoSubgraphSlot.DECODER_STITCH, gpuOrCpu, warmUp = true)

            _state.update {
              it.copy(
                isRuntimeLoaded = true,
                isLoading = false,
                lastError = null,
              )
            }
            updateSubgraphsLocked()
            Result.success(Unit)
          } catch (t: Throwable) {
            closeRuntimeLocked()
            updateSubgraphsLocked()
            _state.update { it.copy(isRuntimeLoaded = false, isLoading = false, lastError = t.message) }
            Result.failure(t)
          }
        }
      }
    } catch (c: CancellationException) {
      withContext(NonCancellable) {
        memoryOrchestrator.finishPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
      }
      throw c
    }
    if (result.isFailure) {
      memoryOrchestrator.finishPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    }
    return result
  }

  override suspend fun driveAudioWindow(
    pcm16kWindow6400: FloatArray,
    profile: AvatarEnrollmentProfile,
  ): Result<Bitmap> = driveAudioWindowInternal(pcm16kWindow6400, profile, allFrames = false)
    .map { it.last() }

  override suspend fun driveAudioWindowFrames(
    pcm16kWindow6400: FloatArray,
    profile: AvatarEnrollmentProfile,
  ): Result<List<Bitmap>> = driveAudioWindowInternal(pcm16kWindow6400, profile, allFrames = true)

  private suspend fun driveAudioWindowInternal(
    pcm16kWindow6400: FloatArray,
    profile: AvatarEnrollmentProfile,
    allFrames: Boolean,
  ): Result<List<Bitmap>> = withContext(dispatcher) {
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
      val startNs = System.nanoTime()
      val producedBitmaps = mutableListOf<Bitmap>()
      try {
        require(pcm16kWindow6400.size == PcmAudioResampler.HUBERT_WINDOW_SAMPLES) {
          "Expected ${PcmAudioResampler.HUBERT_WINDOW_SAMPLES} 16 kHz PCM samples, got ${pcm16kWindow6400.size}"
        }
        val cached = getOrLoadEnrollmentTensorsLocked(profile)
        val fRef = cached.fRef
        val mRef = cached.mRef
        val cRef = cached.cRef

        val kpSource = when {
          cRef.size >= KEYPOINT_FLOATS * 2 -> cRef.copyOfRange(0, KEYPOINT_FLOATS)
          cRef.size >= KEYPOINT_FLOATS -> cRef.copyOfRange(0, KEYPOINT_FLOATS)
          mRef.size >= KEYPOINT_FLOATS -> mRef.copyOfRange(0, KEYPOINT_FLOATS)
          else -> FloatArray(KEYPOINT_FLOATS)
        }
        val kpCanonical = when {
          cRef.size >= KEYPOINT_FLOATS * 2 -> cRef.copyOfRange(KEYPOINT_FLOATS, KEYPOINT_FLOATS * 2)
          else -> kpSource
        }

        // 1. Audio -> HuBERT streaming [1, 6400] (CPU XNNPACK)
        hubert.inputs.first().writeFloat(pcm16kWindow6400)
        hubert.run()
        val audioFeat = hubert.outputs.first().readFloat()

        // 2. Motion Diffusion (LMDM) -> driving keypoints across newly added 25 Hz frames (GPU)
        val kpDrivingFrames = runLmdmStepFrames(
          lmdm = lmdm,
          audioFeat = audioFeat,
          mRef = mRef,
          kpCanonical = kpCanonical,
        )
        val framesToRender = if (allFrames) kpDrivingFrames else listOf(kpDrivingFrames.last())

        // 3 & 4. 2D-Sliced 4D Warp Network + Decoder Stitch -> 256x256 Bitmaps
        val decoderInputSize = decoder.inputSizes.firstOrNull()
        // fRef / kpSource are constant across frames and TensorBuffer contents persist between
        // runs: write them once instead of re-uploading ~8 MB of appearance features per frame.
        warp.withExecutionLock {
          writeStaticWarpInputs(warp, fRef, kpSource)
        }
        for (kpDriving in framesToRender) {
          val warpedFeatures = warp.withExecutionLock {
            writeDynamicWarpInputs(warp, kpDriving)
            warp.model.run(warp.inputs, warp.outputs)
            warp.outputs.first().readFloat()
          }

          val rgbOut = decoder.withExecutionLock {
            decoder.inputs.first().writeFloat(fitToSize(warpedFeatures, decoderInputSize ?: warpedFeatures.size))
            decoder.model.run(decoder.inputs, decoder.outputs)
            decoder.outputs.first().readFloat()
          }

          producedBitmaps += floatChwToBitmap(rgbOut, PORTRAIT_SIZE, PORTRAIT_SIZE)
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f
        _state.update { it.copy(lastFrameTimeMs = elapsedMs, lastError = null) }
        Result.success(producedBitmaps.toList())
      } catch (t: Throwable) {
        producedBitmaps.forEach { runCatching { it.recycle() } }
        _state.update { it.copy(lastError = t.message) }
        Result.failure(t)
      }
    }
  }

  override suspend fun unloadRuntime() {
    withContext(dispatcher) {
      mutex.withLock {
        closeRuntimeLocked()
        updateSubgraphsLocked()
      }
    }
    memoryOrchestrator.finishPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
  }

  private fun getOrLoadEnrollmentTensorsLocked(profile: AvatarEnrollmentProfile): CachedEnrollmentTensors {
    val fRefFile = File(profile.fRefPath)
    val fRefMod = fRefFile.lastModified()
    enrollmentCache[profile.profileId]?.let { cached ->
      if (
        cached.fRefPath == profile.fRefPath &&
        cached.mRefPath == profile.mRefPath &&
        cached.cRefPath == profile.cRefPath &&
        cached.fRefLastModified == fRefMod
      ) {
        return cached
      }
    }
    val loaded = CachedEnrollmentTensors(
      fRefPath = profile.fRefPath,
      mRefPath = profile.mRefPath,
      cRefPath = profile.cRefPath,
      fRefLastModified = fRefMod,
      fRef = readFloatBin(fRefFile),
      mRef = readFloatBin(File(profile.mRefPath)),
      cRef = readFloatBin(File(profile.cRefPath)),
    )
    enrollmentCache[profile.profileId] = loaded
    return loaded
  }

  private fun runLmdmStepFrames(
    lmdm: SubgraphSession,
    audioFeat: FloatArray,
    mRef: FloatArray,
    kpCanonical: FloatArray,
  ): List<FloatArray> {
    val lmdmXSize = LMDM_SEQ_FRAMES * LMDM_MOTION_DIM
    val lmdmCondSize = LMDM_SEQ_FRAMES * LMDM_AUDIO_COND_DIM

    // Full 4-input LMDM contract: (x [1,80,265], cond_frame [1,265], cond [1,80,1103], time_cond [1])
    if (lmdm.inputs.size >= 4 && lmdm.inputSizes.any { it == lmdmCondSize }) {
      val addedCount = pushHubertWindowToHistory(audioFeat)
      val cond = buildLmdmConditionTensor(kpCanonical)
      val condFrame = fitToSize(mRef, LMDM_MOTION_DIM)

      val xIdx = lmdm.inputSizes.indexOfFirst { it == lmdmXSize }.takeIf { it >= 0 } ?: 0
      val cfIdx = lmdm.inputSizes.indexOfFirst { it == LMDM_MOTION_DIM }.takeIf { it >= 0 } ?: 1
      val condIdx = lmdm.inputSizes.indexOfFirst { it == lmdmCondSize }.takeIf { it >= 0 } ?: 2
      val timeIdx = lmdm.inputSizes.indexOfFirst { it == 1 }.takeIf { it >= 0 } ?: 3

      val rng = Random(42)
      var x = FloatArray(lmdmXSize) { nextGaussian(rng) }
      var xStart = FloatArray(lmdmXSize)

      // 5-step accelerated DDIM schedule matching LMDM.setup(sampling_timesteps=5)
      val stepPairs = listOf(999 to 799, 799 to 599, 599 to 399, 399 to 199, 199 to -1)
      lmdm.withExecutionLock {
        lmdm.inputs[cfIdx].writeFloat(condFrame)
        lmdm.inputs[condIdx].writeFloat(cond)
      }

      for ((tCur, tNext) in stepPairs) {
        val (out0, out1) = lmdm.withExecutionLock {
          lmdm.inputs[xIdx].writeFloat(x)
          lmdm.inputs[timeIdx].writeFloat(floatArrayOf(tCur.toFloat()))
          lmdm.model.run(lmdm.inputs, lmdm.outputs)
          val first = lmdm.outputs[0].readFloat()
          val second = lmdm.outputs.getOrNull(1)?.readFloat() ?: first
          first to second
        }
        // Wrapper exports (x_start, pred_noise)
        xStart = out0
        val predNoise = out1
        if (tNext < 0) {
          x = xStart
        } else {
          val alpha = alphasCumprod[tCur.coerceIn(0, LMDM_TIMESTEPS - 1)]
          val alphaNext = alphasCumprod[tNext.coerceIn(0, LMDM_TIMESTEPS - 1)]
          val sigma = sqrt(((1f - alpha / alphaNext) * (1f - alphaNext) / (1f - alpha)).coerceAtLeast(0f))
          val c = sqrt((1f - alphaNext - sigma * sigma).coerceAtLeast(0f))
          val alphaNextSqrt = sqrt(alphaNext)
          for (i in x.indices) {
            val noise = nextGaussian(rng)
            x[i] = xStart[i] * alphaNextSqrt + c * predNoise[i] + sigma * noise
          }
        }
      }

      val sliceRange = resolveNewWindowSliceRange(hubertHistory.size, addedCount)
      return sliceRange.map { frameIdx ->
        val offset = frameIdx * LMDM_MOTION_DIM
        val frame265 = xStart.copyOfRange(offset, offset + LMDM_MOTION_DIM)
        transformKeypoint265(frame265, kpCanonical)
      }
    }

    // Fallback for simplified test graphs with 1 or 2 inputs
    val out = lmdm.withExecutionLock {
      lmdm.inputs[0].writeFloat(fitToSize(audioFeat, lmdm.inputSizes.getOrElse(0) { audioFeat.size }))
      if (lmdm.inputs.size > 1 && mRef.isNotEmpty()) {
        lmdm.inputs[1].writeFloat(fitToSize(mRef, lmdm.inputSizes.getOrElse(1) { mRef.size }))
      }
      lmdm.model.run(lmdm.inputs, lmdm.outputs)
      lmdm.outputs.first().readFloat()
    }
    return listOf(out)
  }

  private fun pushHubertWindowToHistory(audioFeat: FloatArray): Int {
    val pooledFrames = poolHubert50HzTo25HzFrames(audioFeat)
    for (frame in pooledFrames) {
      if (hubertHistory.size >= LMDM_SEQ_FRAMES) {
        hubertHistory.removeFirst()
      }
      hubertHistory.addLast(frame)
    }
    return pooledFrames.size
  }

  private fun buildLmdmConditionTensor(kpCanonical: FloatArray): FloatArray {
    val cond = FloatArray(LMDM_SEQ_FRAMES * LMDM_AUDIO_COND_DIM)
    val latestAudio = hubertHistory.lastOrNull() ?: FloatArray(HUBERT_FEAT_DIM)
    for (t in 0 until LMDM_SEQ_FRAMES) {
      val base = t * LMDM_AUDIO_COND_DIM
      val audioVec = if (t < hubertHistory.size) hubertHistory.elementAt(t) else latestAudio
      System.arraycopy(audioVec, 0, cond, base, HUBERT_FEAT_DIM)
      // Neutral emotion softmax (index 4 = Neutral)
      cond[base + HUBERT_FEAT_DIM + 4] = 1.0f
      // Default open eyes
      cond[base + HUBERT_FEAT_DIM + 8] = 1.0678f
      cond[base + HUBERT_FEAT_DIM + 9] = 1.0840f
      // sc = canonical keypoints [63]
      val scLen = minOf(KEYPOINT_FLOATS, kpCanonical.size)
      System.arraycopy(kpCanonical, 0, cond, base + HUBERT_FEAT_DIM + 16, scLen)
    }
    return cond
  }

  private data class WarpInputLayout(val fIdx: Int, val dIdx: Int, val sIdx: Int)

  private fun warpInputLayout(warp: SubgraphSession): WarpInputLayout? {
    if (warp.inputs.size >= 3 && warp.inputSizes.any { it == F_REF_FLOATS }) {
      val fIdx = warp.inputSizes.indexOfFirst { it == F_REF_FLOATS }.takeIf { it >= 0 } ?: 0
      val kpIndices = warp.inputSizes.indices.filter { it != fIdx }
      return WarpInputLayout(fIdx, kpIndices.getOrElse(0) { 1 }, kpIndices.getOrElse(1) { 2 })
    }
    return null
  }

  /** Appearance feature + source keypoints: constant across frames; written once per window. */
  private fun writeStaticWarpInputs(warp: SubgraphSession, fRef: FloatArray, kpSource: FloatArray) {
    val layout = warpInputLayout(warp)
    if (layout != null) {
      warp.inputs[layout.fIdx].writeFloat(fitToSize(fRef, warp.inputSizes[layout.fIdx]))
      warp.inputs[layout.sIdx].writeFloat(fitToSize(kpSource, warp.inputSizes[layout.sIdx]))
      return
    }
    warp.inputs[0].writeFloat(fitToSize(fRef, warp.inputSizes.getOrElse(0) { fRef.size }))
    if (warp.inputs.size > 2) {
      warp.inputs[2].writeFloat(fitToSize(kpSource, warp.inputSizes.getOrElse(2) { kpSource.size }))
    }
  }

  /** Driving keypoints: the only warp input that changes frame to frame. */
  private fun writeDynamicWarpInputs(warp: SubgraphSession, kpDriving: FloatArray) {
    val layout = warpInputLayout(warp)
    if (layout != null) {
      warp.inputs[layout.dIdx].writeFloat(fitToSize(kpDriving, warp.inputSizes[layout.dIdx]))
      return
    }
    if (warp.inputs.size > 1) {
      warp.inputs[1].writeFloat(fitToSize(kpDriving, warp.inputSizes.getOrElse(1) { kpDriving.size }))
    }
  }

  private fun transformKeypoint265(motion265: FloatArray, kpCanonical: FloatArray): FloatArray {
    // [scale-1 (1), pitch (66), yaw (66), roll (66), t (3), exp (63)]
    val scale = (motion265.getOrElse(0) { 0f } + 1f)
    val pitchDeg = bin66ToDegree(motion265, 1)
    val yawDeg = bin66ToDegree(motion265, 67)
    val rollDeg = bin66ToDegree(motion265, 133)
    val tx = motion265.getOrElse(199) { 0f }
    val ty = motion265.getOrElse(200) { 0f }

    val px = pitchDeg / 180.0 * PI
    val py = yawDeg / 180.0 * PI
    val pz = rollDeg / 180.0 * PI
    val cx = cos(px).toFloat()
    val sx = sin(px).toFloat()
    val cy = cos(py).toFloat()
    val sy = sin(py).toFloat()
    val cz = cos(pz).toFloat()
    val sz = sin(pz).toFloat()

    // rot = (rotZ * rotY * rotX)^T matching motion_stitch.py
    val r00 = cz * cy
    val r01 = cz * sy * sx - sz * cx
    val r02 = cz * sy * cx + sz * sx
    val r10 = sz * cy
    val r11 = sz * sy * sx + cz * cx
    val r12 = sz * sy * cx - cz * sx
    val r20 = -sy
    val r21 = cy * sx
    val r22 = cy * cx

    val out = FloatArray(KEYPOINT_FLOATS)
    for (k in 0 until 21) {
      val base = k * 3
      val kx = kpCanonical.getOrElse(base) { 0f }
      val ky = kpCanonical.getOrElse(base + 1) { 0f }
      val kz = kpCanonical.getOrElse(base + 2) { 0f }
      val ex = motion265.getOrElse(202 + base) { 0f }
      val ey = motion265.getOrElse(202 + base + 1) { 0f }
      val ez = motion265.getOrElse(202 + base + 2) { 0f }

      // kp @ M^T -> dot with rows of M = rotZ * rotY * rotX
      val rx = kx * r00 + ky * r01 + kz * r02
      val ry = kx * r10 + ky * r11 + kz * r12
      val rz = kx * r20 + ky * r21 + kz * r22

      out[base] = (rx + ex) * scale + tx
      out[base + 1] = (ry + ey) * scale + ty
      out[base + 2] = (rz + ez) * scale
    }
    return out
  }

  private fun bin66ToDegree(arr: FloatArray, offset: Int): Float {
    var maxVal = Float.NEGATIVE_INFINITY
    for (i in 0 until 66) {
      val v = arr.getOrElse(offset + i) { 0f }
      if (v > maxVal) maxVal = v
    }
    var sumExp = 0.0
    val probs = DoubleArray(66)
    for (i in 0 until 66) {
      val e = exp((arr.getOrElse(offset + i) { 0f } - maxVal).toDouble())
      probs[i] = e
      sumExp += e
    }
    var weighted = 0.0
    for (i in 0 until 66) {
      weighted += (probs[i] / sumExp) * i
    }
    return (weighted * 3.0 - 97.5).toFloat()
  }

  private fun buildCosineAlphasCumprod(nTimestep: Int): FloatArray {
    val cosineS = 0.008
    val alphas = DoubleArray(nTimestep + 1)
    for (i in 0..nTimestep) {
      val t = i.toDouble() / nTimestep + cosineS
      val c = cos(t / (1.0 + cosineS) * PI / 2.0)
      alphas[i] = c * c
    }
    val a0 = alphas[0]
    val out = FloatArray(nTimestep)
    var cum = 1.0
    for (i in 0 until nTimestep) {
      val beta = (1.0 - (alphas[i + 1] / a0) / (alphas[i] / a0)).coerceIn(0.0, 0.999)
      cum *= (1.0 - beta)
      out[i] = cum.toFloat()
    }
    return out
  }

  private fun nextGaussian(rng: Random): Float {
    val u1 = rng.nextDouble().coerceIn(1e-7, 1.0)
    val u2 = rng.nextDouble()
    return (sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)).toFloat()
  }

  private fun fitToSize(src: FloatArray, targetSize: Int): FloatArray {
    if (src.size == targetSize) return src
    return FloatArray(targetSize).also { dst ->
      System.arraycopy(src, 0, dst, 0, minOf(src.size, targetSize))
    }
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

  private fun isAotNpuTflite(file: File): Boolean =
    file.name.contains("_MediaTek_MT6991", ignoreCase = true) ||
      file.name.contains("_Google_Tensor_G6", ignoreCase = true)

  private fun compileSlotSubgraph(
    slot: DittoSubgraphSlot,
    fallbackAccel: AvatarAccelerator,
    warmUp: Boolean,
  ): SubgraphSession {
    val primary = requireSubgraph(slot)
    if (isAotNpuTflite(primary)) {
      val aotAttempt = runCatching { compileSubgraph(primary, AvatarAccelerator.NPU, warmUp = warmUp) }
      if (aotAttempt.isSuccess) return aotAttempt.getOrThrow()
      val uncompiled = harnessRegistry.resolveDittoSubgraphFile(slot, allowSocAot = false)
      if (uncompiled != null && uncompiled.absolutePath != primary.absolutePath) {
        return compileSubgraph(uncompiled, fallbackAccel, warmUp = warmUp)
      }
    }
    val targetAccel = if (fallbackAccel == AvatarAccelerator.NPU) AvatarAccelerator.GPU else fallbackAccel
    return compileSubgraph(primary, targetAccel, warmUp = warmUp)
  }

  private fun compileSubgraph(
    file: File,
    preferred: AvatarAccelerator,
    warmUp: Boolean,
  ): SubgraphSession {
    val cascade = when {
      preferred == AvatarAccelerator.NPU && isAotNpuTflite(file) ->
        listOf(AvatarAccelerator.NPU)
      preferred == AvatarAccelerator.NPU || preferred == AvatarAccelerator.GPU ->
        listOf(AvatarAccelerator.GPU, AvatarAccelerator.CPU)
      else -> listOf(AvatarAccelerator.CPU)
    }
    val persistentBase = runCatching { context.noBackupFilesDir }.getOrNull() ?: context.filesDir
    val xnnCacheDir = File(persistentBase, "litert_ditto_xnnpack").apply { mkdirs() }
    val xnnCache = File(xnnCacheDir, "${file.name}-v1.xnnpack_cache")
    val gpuCacheDir = File(persistentBase, "litert_ditto_gpu_cache").apply { mkdirs() }
    var lastError: Throwable? = null

    for (candidate in cascade) {
      var model: CompiledModel? = null
      var inputs: List<TensorBuffer> = emptyList()
      var outputs: List<TensorBuffer> = emptyList()
      try {
        val accel = when (candidate) {
          AvatarAccelerator.NPU -> Accelerator.NPU
          AvatarAccelerator.GPU -> Accelerator.GPU
          AvatarAccelerator.CPU -> Accelerator.CPU
        }
        val options = CompiledModel.Options(accel).apply {
          if (accel == Accelerator.GPU) {
            // Full FP32 on GPU: the default FP16 path overflows in Ditto's normalisation layers on
            // Tensor G6 (decoder collapses to flat gray, motion extractor returns NaN).
            gpuOptions = CompiledModel.GpuOptions(
              precision = CompiledModel.GpuOptions.Precision.FP32,
              serializationDir = gpuCacheDir.absolutePath,
              modelCacheKey = "${file.name}-${file.length()}-fp32-v1",
              serializeProgramCache = true,
            )
          }
          if (accel == Accelerator.CPU || accel == Accelerator.NPU) {
            cpuOptions = CompiledModel.CpuOptions(
              numThreads = 4,
              xnnPackFlags = 0x23,
              xnnPackWeightCachePath = xnnCache.absolutePath,
            )
          }
        }
        model = CompiledModel.create(file.absolutePath, options, sharedEnv)
        inputs = model.createInputBuffers()
        outputs = model.createOutputBuffers()
        if (warmUp) {
          // Input buffers start as uninitialised native memory. Warming up on that garbage made the
          // warp graph compute NaN sampling coordinates and abort intermittently with
          // "Embedding Lookup: index out of bounds", so zero them first.
          if (candidate == AvatarAccelerator.CPU) {
            inputs.forEach { buf -> buf.writeFloat(FloatArray(buf.readFloat().size)) }
            model.run(inputs, outputs)
          } else {
            synchronized(LiteRtGpuGate) {
              inputs.forEach { buf -> buf.writeFloat(FloatArray(buf.readFloat().size)) }
              model.run(inputs, outputs)
            }
          }
        }
        val inputSizes = inputs.map { buf -> runCatching { buf.readFloat().size }.getOrElse { 0 } }
        val outputSizes = outputs.map { buf -> runCatching { buf.readFloat().size }.getOrElse { 0 } }
        return SubgraphSession(model, inputs, outputs, inputSizes, outputSizes, candidate)
      } catch (t: Throwable) {
        inputs.forEach { runCatching { it.close() } }
        outputs.forEach { runCatching { it.close() } }
        runCatching { model?.close() }
        lastError = t
      }
    }
    throw IllegalStateException("Failed compiling Ditto subgraph ${file.name}: ${lastError?.message}", lastError)
  }

  private fun updateSubgraphsLocked(): List<DittoSubgraphStatus> {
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
    return statuses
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
    enrollmentCache.clear()
    hubertHistory.clear()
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
    return createBitmap(w, h).apply {
      setPixels(pixels, 0, w, 0, 0, w, h)
    }
  }

  private fun writeFloatBin(file: File, values: FloatArray) {
    val bb = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    bb.asFloatBuffer().put(values)
    FileOutputStream(file).use { it.write(bb.array()) }
  }

  private fun readFloatBin(file: File): FloatArray {
    if (!file.isFile || file.length() < 4L) return FloatArray(0)
    val bytes = FileInputStream(file).use { it.readBytes() }
    val out = FloatArray(bytes.size / 4)
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
    return out
  }

  private data class CachedEnrollmentTensors(
    val fRefPath: String,
    val mRefPath: String,
    val cRefPath: String,
    val fRefLastModified: Long,
    val fRef: FloatArray,
    val mRef: FloatArray,
    val cRef: FloatArray,
  )

  private class SubgraphSession(
    val model: CompiledModel,
    val inputs: List<TensorBuffer>,
    val outputs: List<TensorBuffer>,
    val inputSizes: List<Int>,
    val outputSizes: List<Int>,
    val resolvedAccelerator: AvatarAccelerator,
  ) : AutoCloseable {
    /** Runs the graph; GPU sessions go through the process-wide [LiteRtGpuGate]. */
    inline fun <T> withExecutionLock(block: () -> T): T =
      if (resolvedAccelerator == AvatarAccelerator.CPU) block()
      else synchronized(LiteRtGpuGate, block)

    fun run() = withExecutionLock { model.run(inputs, outputs) }

    override fun close() {
      inputs.forEach { runCatching { it.close() } }
      outputs.forEach { runCatching { it.close() } }
      runCatching { model.close() }
    }
  }

  companion object {
    const val PORTRAIT_SIZE = 256
    private const val F_REF_FLOATS = 512 * 64 * 64
    private const val KEYPOINT_FLOATS = 21 * 3
    internal const val HUBERT_FEAT_DIM = 1024
    internal const val LMDM_SEQ_FRAMES = 80
    internal const val LMDM_MOTION_DIM = 265
    private const val LMDM_AUDIO_COND_DIM = 1103
    private const val LMDM_TIMESTEPS = 1000

    internal fun poolHubert50HzTo25HzFrames(audioFeat: FloatArray): List<FloatArray> {
      val frameCount = (audioFeat.size / HUBERT_FEAT_DIM).coerceAtLeast(1)
      if (frameCount == 1) {
        val single = FloatArray(HUBERT_FEAT_DIM)
        val copyLen = minOf(HUBERT_FEAT_DIM, audioFeat.size)
        if (copyLen > 0) System.arraycopy(audioFeat, 0, single, 0, copyLen)
        return listOf(single)
      }
      val pooledFrames = ArrayList<FloatArray>((frameCount + 1) / 2)
      var idx = 0
      while (idx + 1 < frameCount) {
        val pooled = FloatArray(HUBERT_FEAT_DIM)
        val off0 = idx * HUBERT_FEAT_DIM
        val off1 = (idx + 1) * HUBERT_FEAT_DIM
        for (d in 0 until HUBERT_FEAT_DIM) {
          pooled[d] = (audioFeat[off0 + d] + audioFeat[off1 + d]) * 0.5f
        }
        pooledFrames.add(pooled)
        idx += 2
      }
      if (frameCount % 2 == 1) {
        val lastOffset = (frameCount - 1) * HUBERT_FEAT_DIM
        val trailing = FloatArray(HUBERT_FEAT_DIM)
        val copyLen = minOf(HUBERT_FEAT_DIM, (audioFeat.size - lastOffset).coerceAtLeast(0))
        if (copyLen > 0) {
          System.arraycopy(audioFeat, lastOffset, trailing, 0, copyLen)
        }
        pooledFrames.add(trailing)
      }
      return pooledFrames
    }

    internal fun resolveNewWindowSliceRange(
      historySizeAfterPush: Int,
      addedCount: Int,
    ): IntRange {
      val emitCount = addedCount.coerceIn(1, LMDM_SEQ_FRAMES)
      val endIdx = (historySizeAfterPush - 1).coerceIn(0, LMDM_SEQ_FRAMES - 1)
      val startIdx = (endIdx - emitCount + 1).coerceAtLeast(0)
      return startIdx..endIdx
    }
  }
}
