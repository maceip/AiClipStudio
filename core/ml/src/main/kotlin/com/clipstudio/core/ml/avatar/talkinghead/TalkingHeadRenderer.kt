package com.clipstudio.core.ml.avatar.talkinghead

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.clipstudio.core.ml.harness.DeviceSocFamily
import com.clipstudio.core.ml.harness.LiteRtGpuGate
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.NpuDispatchDirectoryResolver
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.DittoSubgraphSlot
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.Random
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/** Where the portrait's appearance / motion tensors (reference stage S2) came from. */
enum class TalkingHeadSourceOrigin {
  /** `f_ref.bin` / `m_ref.bin` / `c_ref.bin` written at enrollment. */
  ENROLLED_FILES,

  /** Recomputed from `cropped_256.png` because the enrolled files were missing or not usable. */
  RECOMPUTED_FROM_PORTRAIT,
}

enum class TalkingHeadFrameFormat(val extension: String) { PNG("png"), JPEG("jpg") }

enum class TalkingHeadStage { READING_AUDIO, LOADING_PORTRAIT, LISTENING, PLANNING_MOTION, DRAWING_FRAMES }

class RenderedTalkingHead(
  /** One file per video frame, in order, named `00000.png`, `00001.png`, ... */
  val frameFiles: List<File>,
  val fps: Int,
  val width: Int,
  val height: Int,
  /** Length of the speech in seconds (after resampling to 16 kHz). */
  val audioSeconds: Double,
  val samplingSteps: Int,
  val motionWindows: Int,
  val sourceOrigin: TalkingHeadSourceOrigin,
  /** Why the enrolled files were not used; null when they were. */
  val sourceNote: String?,
  /** Graph file name -> number of calls made in this render. */
  val graphCalls: Map<String, Int>,
  /** Graph file name -> mean milliseconds per call (measured, this render). */
  val graphMeanMillis: Map<String, Double>,
  /** Graph file name -> accelerator the graph actually ran on. */
  val graphAccelerators: Map<String, AvatarAccelerator>,
  val totalMillis: Long,
)

/**
 * Speech WAV + enrolled portrait -> 25 fps sequence of 256x256 face frames, following the verified numpy reference
 * (`ref_pipeline.py`) stage by stage. All host math is in [DittoHostMath]; this class only owns files and graphs.
 *
 * Graphs are opened only when their stage starts and closed when it ends, so at most two of the six are in memory
 * at a time (warp + decoder): S2 (only if needed) -> HuBERT -> LMDM -> warp + decoder.
 *
 * Nothing is substituted: a missing file, a wrong tensor size or a non-finite graph output ends the render with a
 * plain message.
 */
class TalkingHeadRenderer(
  private val context: Context,
  private val resolveGraph: (DittoSubgraphSlot) -> File?,
  private val preferredAccelerator: AvatarAccelerator = AvatarAccelerator.GPU,
  private val resolveGenericGraph: ((DittoSubgraphSlot) -> File?)? = null,
  private val socFamily: DeviceSocFamily = DeviceSocFamily.GENERIC_ARM64,
) {
  constructor(
    context: Context,
    harnessRegistry: ModelHarnessRegistry,
    preferredAccelerator: AvatarAccelerator = AvatarAccelerator.GPU,
  ) : this(
    context = context,
    resolveGraph = { slot -> harnessRegistry.resolveDittoSubgraphFile(slot) },
    preferredAccelerator = preferredAccelerator,
    resolveGenericGraph = { slot -> harnessRegistry.resolveDittoSubgraphFile(slot, allowSocAot = false) },
    socFamily = harnessRegistry.detectDeviceSocFamily(),
  )

  constructor(
    context: Context,
    modelDir: File,
    preferredAccelerator: AvatarAccelerator = AvatarAccelerator.GPU,
  ) : this(
    context = context,
    resolveGraph = { slot -> File(modelDir, slot.fileName).takeIf { it.isFile } },
    preferredAccelerator = preferredAccelerator,
  )

  private val renderMutex = Mutex()

  /**
   * @param profileDir `filesDir/enrollments/avatar/<profileId>` (holds `f_ref.bin`, `m_ref.bin`, `c_ref.bin`, `cropped_256.png`)
   * @param speechWav integer PCM WAV, any sample rate, mono or multi-channel
   * @param outDir receives the frames; earlier frame files of this renderer in it are removed first
   * @param samplingSteps diffusion steps per 80-frame window; upstream reference default is 50,
   *   the app default ([DittoHostMath.DEFAULT_SAMPLING_STEPS]) is 25
   * @param seed fixes the diffusion noise and blink timing (null = different every render)
   * @param onProgress called once with (0, total), then after every finished frame; may arrive on
   *   the decoder worker thread, so handlers must be thread-safe
   */
  suspend fun render(
    profileDir: File,
    speechWav: File,
    outDir: File,
    samplingSteps: Int = DittoHostMath.DEFAULT_SAMPLING_STEPS,
    frameFormat: TalkingHeadFrameFormat = TalkingHeadFrameFormat.JPEG,
    seed: Long? = null,
    onStage: (TalkingHeadStage) -> Unit = {},
    onProgress: (framesDone: Int, framesTotal: Int) -> Unit,
  ): Result<RenderedTalkingHead> = renderMutex.withLock {
    val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "clipstudio-talkinghead").apply { isDaemon = true } }
    val dispatcher = executor.asCoroutineDispatcher()
    try {
      withContext(dispatcher) {
        val run = RenderRun(coroutineContext, profileDir, speechWav, outDir, samplingSteps, frameFormat, seed, onStage, onProgress)
        Result.success(run.execute())
      }
    } catch (c: CancellationException) {
      throw c
    } catch (t: Throwable) {
      Result.failure(t)
    } finally {
      dispatcher.close()
    }
  }

  // ------------------------------------------------------------------------------------------------------------

  private inner class RenderRun(
    private val ctx: CoroutineContext,
    private val profileDir: File,
    private val speechWav: File,
    private val outDir: File,
    private val samplingSteps: Int,
    private val frameFormat: TalkingHeadFrameFormat,
    private val seed: Long?,
    private val onStage: (TalkingHeadStage) -> Unit,
    private val onProgress: (Int, Int) -> Unit,
  ) {
    private val statsLock = Any()
    private val calls = LinkedHashMap<String, Int>()
    private val nanos = LinkedHashMap<String, Long>()
    private val accelerators = LinkedHashMap<String, AvatarAccelerator>()
    private val written = ArrayList<File>()

    fun execute(): RenderedTalkingHead {
      val startNs = System.nanoTime()
      require(samplingSteps in 1..DittoHostMath.N_TIMESTEPS) { "Sampling steps must be between 1 and ${DittoHostMath.N_TIMESTEPS} (got $samplingSteps)." }
      require(profileDir.isDirectory) { "The enrolled portrait folder is missing: ${profileDir.absolutePath}" }
      require(speechWav.isFile) { "The speech recording is missing: ${speechWav.absolutePath}" }
      prepareOutDir()

      val consts = context.assets.open(DittoConsts.ASSET_BLOB).use { blob ->
        context.assets.open(DittoConsts.ASSET_MANIFEST).use { manifest -> DittoConsts.load(blob, manifest) }
      }
      val env = NpuDispatchDirectoryResolver.createEnvironment(context, socFamily)
      try {
        // S0
        onStage(TalkingHeadStage.READING_AUDIO)
        val wav = DittoHostMath.readWavMono(speechWav.readBytes())
        val pcm16k = DittoHostMath.resampleSinc(wav.samples, wav.sampleRate)
        for (v in pcm16k) require(v.isFinite()) { "The speech recording contains invalid samples." }
        val n = DittoHostMath.numVideoFrames(pcm16k.size)
        require(n >= 1) { "The speech recording is empty." }
        ctx.ensureActive()
        onProgress(0, n)

        // S2
        onStage(TalkingHeadStage.LOADING_PORTRAIT)
        val portrait = loadPortrait(env)
        val src = DittoHostMath.makeSource(portrait.condFrame, portrait.kpCanonical)
        val scaleRatio = DittoHostMath.scaleRatio(consts, src)
        require(scaleRatio.isFinite() && scaleRatio > 0f) { "The enrolled portrait has an invalid face scale." }

        // S3
        onStage(TalkingHeadStage.LISTENING)
        val audFeat = open(env, DittoSubgraphSlot.HUBERT_STREAMING, AvatarAccelerator.CPU,
          listOf(DittoHostMath.HUBERT_TFLITE_IN), listOf(DittoHostMath.HUBERT_ENC_FRAMES * DittoHostMath.HUBERT_DIM)).use { hubert ->
          DittoHostMath.hubertFeatures(pcm16k, n) { chunk ->
            ctx.ensureActive()
            hubert.execute(chunk)[0]
          }
        }

        // S4
        val condAll = DittoHostMath.buildCond(audFeat, consts)

        // S5
        onStage(TalkingHeadStage.PLANNING_MOTION)
        val rng = if (seed != null) Random(seed) else Random()
        val schedule = DittoHostMath.ddimSchedule(samplingSteps)
        val windowSize = DittoHostMath.SEQ_FRAMES * DittoHostMath.MOTION_DIM
        val a2m = open(env, DittoSubgraphSlot.LMDM_STEP, gpuOrCpu(),
          listOf(windowSize, DittoHostMath.MOTION_DIM, DittoHostMath.SEQ_FRAMES * DittoHostMath.COND_DIM, 1),
          listOf(windowSize, windowSize)).use { lmdm ->
          val tBuf = FloatArray(1)
          DittoHostMath.audio2MotionOffline(
            condAll = condAll,
            lmdm = { x, condFrame, cond, t ->
              ctx.ensureActive()
              tBuf[0] = t
              val outs = lmdm.execute(x, condFrame, cond, tBuf)
              LmdmPrediction(outs[0], outs[1])
            },
            consts = consts,
            schedule = schedule,
            noise = { FloatArray(windowSize) { rng.nextGaussian().toFloat() } },
          )
        }
        check(a2m.frames == n) { "The motion model returned ${a2m.frames} frames for $n frames of speech." }

        // S6 (host part)
        val motion = DittoHostMath.clipMotion(a2m.motion, consts)
        val blink = DittoHostMath.blinkSchedule(n, consts.blinkLen) {
          DittoHostMath.BLINK_OPEN_MIN + rng.nextInt(DittoHostMath.BLINK_OPEN_MAX - DittoHostMath.BLINK_OPEN_MIN + 1)
        }
        val d0 = DittoHostMath.splitMotion(motion, 0)

        // S7 + S8
        onStage(TalkingHeadStage.DRAWING_FRAMES)
        val size = DittoHostMath.NET_SIZE
        val featFloats = 256 * 64 * 64
        open(env, DittoSubgraphSlot.WARP_NETWORK, DittoSubgraphSlot.WARP_NETWORK.defaultAccelerator,
          listOf(F_S_FLOATS, DittoHostMath.KP_FLOATS, DittoHostMath.KP_FLOATS), listOf(featFloats)).use { warp ->
          open(env, DittoSubgraphSlot.DECODER_STITCH, gpuOrCpu(), listOf(featFloats), listOf(3 * size * size)).use { decoder ->
            // fS and xS never change across frames and TensorBuffer contents persist between runs:
            // uploading both only once removes ~8 MB of host->buffer writes per frame.
            // NOTE graph argument order: (feature, DRIVING keypoints, SOURCE keypoints)
            warp.writeInput(0, portrait.fS)
            warp.writeInput(2, src.xS)

            // CRITICAL Tensor G6 / OpenCL thread affinity: BOTH warp and decoder MUST execute on
            // the same thread that created `env` and `decoder` (`clipstudio-talkinghead`). Calling
            // TensorBuffer.writeFloat on a GPU CompiledModel from a different thread triggers a
            // native SIGSEGV inside liblitert_jni.so (litert_tensor_buffer.h:624).
            // Pipeline ONLY pure-CPU RGB->ARGB + JPEG/PNG encode + disk I/O on the worker thread.
            val pipeExec = Executors.newSingleThreadExecutor { r ->
              Thread(r, "clipstudio-talkinghead-io").apply { isDaemon = true }
            }
            val queue = java.util.concurrent.ArrayBlockingQueue<FloatArray>(2)
            val workerError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            val workerCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
            val workerBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            var producerCompleted = false
            val worker = pipeExec.submit(
              Runnable {
                var frameIndex = 0
                while (!workerCancelled.get()) {
                  val rgb = try {
                    queue.take()
                  } catch (_: InterruptedException) {
                    break
                  }
                  if (rgb === END_OF_STREAM || workerCancelled.get()) break
                  try {
                    val argb = DittoHostMath.renderToArgb(rgb, size, size)
                    workerBitmap.setPixels(argb, 0, size, 0, 0, size, size)
                    synchronized(written) { written += writeFrame(workerBitmap, frameIndex) }
                    onProgress(frameIndex + 1, n)
                    frameIndex++
                  } catch (t: Throwable) {
                    workerError.compareAndSet(null, t)
                    break
                  }
                }
              },
            )
            try {
              for (i in 0 until n) {
                ctx.ensureActive()
                workerError.get()?.let { throw it }
                val row = blink[i % blink.size]
                val deltaEye = consts.deltaEyeArr.copyOfRange(row * DittoHostMath.KP_FLOATS, (row + 1) * DittoHostMath.KP_FLOATS)
                val xD = DittoHostMath.driveFrame(src, DittoHostMath.splitMotion(motion, i), d0, deltaEye, scaleRatio)
                for (v in xD) check(v.isFinite()) { "Frame $i has invalid face keypoints." }
                val feat = warp.executeSingleInput(1, xD)[0]
                ctx.ensureActive()
                val rgb = decoder.execute(feat)[0]
                // Bounded queue: if the I/O encoder worker died, never block forever on a full queue.
                while (!queue.offer(rgb, 250, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                  workerError.get()?.let { throw it }
                  ctx.ensureActive()
                }
              }
              producerCompleted = true
            } finally {
              if (producerCompleted && workerError.get() == null) {
                // Deliver non-null END_OF_STREAM sentinel cleanly while worker drains remaining frames.
                while (!worker.isDone && workerError.get() == null) {
                  if (queue.offer(END_OF_STREAM, 250, java.util.concurrent.TimeUnit.MILLISECONDS)) break
                }
              } else {
                workerCancelled.set(true)
                queue.clear()
                queue.offer(END_OF_STREAM)
                worker.cancel(true)
              }
              pipeExec.shutdown()
              val finished = runCatching {
                if (producerCompleted && workerError.get() == null) {
                  worker.get()
                } else {
                  worker.get(10, java.util.concurrent.TimeUnit.SECONDS)
                }
              }.isSuccess
              if (!finished) {
                workerCancelled.set(true)
                worker.cancel(true)
                pipeExec.shutdownNow()
                runCatching { pipeExec.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS) }
              }
              if (pipeExec.isTerminated) {
                workerBitmap.recycle()
              }
            }
            workerError.get()?.let { throw it }
          }
        }

        val (callsSnapshot, meanMillisSnapshot) = synchronized(statsLock) {
          calls.toMap() to calls.mapValues { (name, c) -> if (c == 0) 0.0 else (nanos[name] ?: 0L) / 1e6 / c }
        }
        return RenderedTalkingHead(
          frameFiles = synchronized(written) { written.toList() },
          fps = DittoHostMath.FPS,
          width = size,
          height = size,
          audioSeconds = pcm16k.size / DittoHostMath.SAMPLE_RATE.toDouble(),
          samplingSteps = samplingSteps,
          motionWindows = a2m.windows,
          sourceOrigin = portrait.origin,
          sourceNote = portrait.note,
          graphCalls = callsSnapshot,
          graphMeanMillis = meanMillisSnapshot,
          graphAccelerators = accelerators.toMap(),
          totalMillis = (System.nanoTime() - startNs) / 1_000_000,
        )
      } catch (t: Throwable) {
        // a partial frame sequence must never be mistaken for a finished one
        written.forEach { runCatching { it.delete() } }
        throw t
      } finally {
        runCatching { env.close() }
      }
    }

    private fun gpuOrCpu(): AvatarAccelerator =
      if (preferredAccelerator == AvatarAccelerator.NPU) AvatarAccelerator.GPU else preferredAccelerator

    // ---------------------------------------------------------------------------------------------------- files

    private fun prepareOutDir() {
      require(outDir.isDirectory || outDir.mkdirs()) { "Cannot create the frame folder: ${outDir.absolutePath}" }
      val old = outDir.listFiles { f -> f.isFile && FRAME_NAME.matches(f.name) }
        ?: throw IllegalStateException("Cannot read the frame folder: ${outDir.absolutePath}")
      for (f in old) check(f.delete()) { "Cannot remove an earlier frame: ${f.absolutePath}" }
    }

    private fun writeFrame(bitmap: Bitmap, index: Int): File {
      val file = File(outDir, String.format(Locale.US, "%05d.%s", index, frameFormat.extension))
      val ok = FileOutputStream(file).use { out ->
        when (frameFormat) {
          TalkingHeadFrameFormat.PNG -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
          TalkingHeadFrameFormat.JPEG -> bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
      }
      if (!ok || file.length() == 0L) {
        file.delete()
        throw IllegalStateException("Could not save frame $index to ${file.absolutePath}")
      }
      return file
    }

    // ---------------------------------------------------------------------------------------------------- S2

    private fun loadPortrait(env: Environment): Portrait {
      val problem = try {
        return readEnrolled()
      } catch (e: EnrolledFilesUnusable) {
        e.message ?: "The enrolled portrait data cannot be used."
      }
      val png = File(profileDir, PORTRAIT_PNG)
      if (!png.isFile) {
        throw IllegalStateException("$problem The enrolled picture $PORTRAIT_PNG is missing too, so the portrait has to be enrolled again.")
      }
      val bmp = BitmapFactory.decodeFile(png.absolutePath)
        ?: throw IllegalStateException("$problem The enrolled picture $PORTRAIT_PNG cannot be read.")
      val size = DittoHostMath.NET_SIZE
      val pixels = IntArray(size * size)
      try {
        check(bmp.width == size && bmp.height == size) {
          "$problem The enrolled picture is ${bmp.width}x${bmp.height}, expected ${size}x$size."
        }
        bmp.getPixels(pixels, 0, size, 0, 0, size, size)
      } finally {
        bmp.recycle()
      }
      val netIn = DittoHostMath.argbToNchw01(pixels)
      ctx.ensureActive()
      val fS = open(env, DittoSubgraphSlot.APPEARANCE_EXTRACTOR, gpuOrCpu(), listOf(netIn.size), listOf(F_S_FLOATS)).use { g ->
        g.execute(netIn)[0]
      }
      ctx.ensureActive()
      val kp = DittoHostMath.KP_FLOATS
      val (condFrame, kpSource, kpCanonical) = open(env, DittoSubgraphSlot.MOTION_EXTRACTOR, gpuOrCpu(),
        listOf(netIn.size), listOf(DittoHostMath.MOTION_DIM, kp, kp)).use { g ->
        val outs = g.execute(netIn)
        Triple(outs[0], outs[1], outs[2])
      }
      val mismatch = sourceKeypointMismatch(condFrame, kpSource, kpCanonical)
      check(mismatch <= SOURCE_KP_TOLERANCE) {
        "The motion extractor's keypoints do not agree with its motion vector (difference $mismatch)."
      }
      return Portrait(fS, condFrame, kpCanonical, TalkingHeadSourceOrigin.RECOMPUTED_FROM_PORTRAIT, problem)
    }

    /**
     * Enrollment (`LiteRtDittoAvatarHarness.enrollPortrait`) stores exactly what the reference computes at S2:
     * `f_ref.bin` = appearance output [1,512,64,64], `m_ref.bin` = motion output_0 [265] (cond frame),
     * `c_ref.bin` = motion output_1 (source keypoints, 63) followed by output_2 (canonical keypoints, 63).
     * The reference derives the source keypoints from (cond frame, canonical keypoints) and the graph's own
     * output_1 equals that to 6e-8, so the same identity is used here to prove the three files belong together
     * and that the two keypoint sets are stored in the expected order.
     */
    private fun readEnrolled(): Portrait {
      val fS = readFloatFile(File(profileDir, "f_ref.bin"), F_S_FLOATS)
      val condFrame = readFloatFile(File(profileDir, "m_ref.bin"), DittoHostMath.MOTION_DIM)
      val cRef = readFloatFile(File(profileDir, "c_ref.bin"), 2 * DittoHostMath.KP_FLOATS)
      val kpSource = cRef.copyOfRange(0, DittoHostMath.KP_FLOATS)
      val kpCanonical = cRef.copyOfRange(DittoHostMath.KP_FLOATS, 2 * DittoHostMath.KP_FLOATS)
      val mismatch = sourceKeypointMismatch(condFrame, kpSource, kpCanonical)
      if (mismatch > SOURCE_KP_TOLERANCE) {
        throw EnrolledFilesUnusable("The enrolled keypoints do not match the enrolled motion vector (difference $mismatch).")
      }
      return Portrait(fS, condFrame, kpCanonical, TalkingHeadSourceOrigin.ENROLLED_FILES, null)
    }

    private fun sourceKeypointMismatch(condFrame: FloatArray, kpSource: FloatArray, kpCanonical: FloatArray): Float {
      val xS = DittoHostMath.makeSource(condFrame, kpCanonical).xS
      var worst = 0f
      for (i in xS.indices) {
        val d = abs(xS[i] - kpSource[i])
        if (d.isNaN()) return Float.POSITIVE_INFINITY
        if (d > worst) worst = d
      }
      return worst
    }

    private fun readFloatFile(file: File, expectedFloats: Int): FloatArray {
      if (!file.isFile) throw EnrolledFilesUnusable("The enrolled file ${file.name} is missing.")
      if (file.length() != expectedFloats * 4L) {
        throw EnrolledFilesUnusable("The enrolled file ${file.name} has ${file.length()} bytes, expected ${expectedFloats * 4L}.")
      }
      val out = FloatArray(expectedFloats)
      ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
      for (v in out) if (!v.isFinite()) throw EnrolledFilesUnusable("The enrolled file ${file.name} contains invalid numbers.")
      return out
    }

    // ---------------------------------------------------------------------------------------------------- graphs

    /**
     * Opens one graph the way `LiteRtDittoAvatarHarness.compileSubgraph` does (GPU FP32 with a CPU/XNNPACK fallback,
     * or CPU only), but binds its tensors by signature name and checks every tensor size against the reference.
     */
    private fun isAotNpuFile(file: File): Boolean =
      file.name.contains("_MediaTek_MT6991", ignoreCase = true) ||
        file.name.contains("_Google_Tensor_G6", ignoreCase = true)

    private fun open(
      env: Environment,
      slot: DittoSubgraphSlot,
      preferred: AvatarAccelerator,
      inputFloats: List<Int>,
      outputFloats: List<Int>,
    ): Graph {
      val primaryFile = resolveGraph(slot)
        ?: throw IllegalStateException("The talking-head model is not installed on this phone yet (${slot.fileName}).")
      check(ModelHarnessRegistry.hasValidTfliteHeader(primaryFile)) { "The talking-head model file is damaged (${slot.fileName})." }

      val persistentBase = runCatching { context.noBackupFilesDir }.getOrNull() ?: context.filesDir
      val xnnCacheDir = File(persistentBase, "litert_ditto_xnnpack").apply { mkdirs() }
      val gpuCacheDir = File(persistentBase, "litert_ditto_gpu_cache").apply { mkdirs() }

      val attempts: List<Pair<File, AvatarAccelerator>> = buildList {
        if (isAotNpuFile(primaryFile)) {
          add(primaryFile to AvatarAccelerator.NPU)
          val generic = resolveGenericGraph?.invoke(slot)
          if (generic != null && generic.absolutePath != primaryFile.absolutePath && ModelHarnessRegistry.hasValidTfliteHeader(generic)) {
            when (preferred) {
              AvatarAccelerator.NPU, AvatarAccelerator.GPU -> {
                add(generic to AvatarAccelerator.GPU)
                add(generic to AvatarAccelerator.CPU)
              }
              AvatarAccelerator.CPU -> add(generic to AvatarAccelerator.CPU)
            }
          }
        } else {
          when (preferred) {
            AvatarAccelerator.NPU, AvatarAccelerator.GPU -> {
              add(primaryFile to AvatarAccelerator.GPU)
              add(primaryFile to AvatarAccelerator.CPU)
            }
            AvatarAccelerator.CPU -> add(primaryFile to AvatarAccelerator.CPU)
          }
        }
      }

      var lastError: Throwable? = null
      for ((file, candidate) in attempts) {
        var model: CompiledModel? = null
        val inputs = ArrayList<TensorBuffer>()
        val outputs = ArrayList<TensorBuffer>()
        try {
          val onGpu = candidate == AvatarAccelerator.GPU
          val xnnCache = File(xnnCacheDir, "${file.name}-v1.xnnpack_cache")
          val accel = when (candidate) {
            AvatarAccelerator.NPU -> Accelerator.NPU
            AvatarAccelerator.GPU -> Accelerator.GPU
            AvatarAccelerator.CPU -> Accelerator.CPU
          }
          val options = CompiledModel.Options(accel).apply {
            if (onGpu) {
              // FP32: the default FP16 path overflows in Ditto's normalisation layers on Tensor G6
              gpuOptions = CompiledModel.GpuOptions(
                precision = CompiledModel.GpuOptions.Precision.FP32,
                serializationDir = gpuCacheDir.absolutePath,
                modelCacheKey = "${file.name}_${file.length()}_fp32",
                serializeProgramCache = true,
              )
            } else {
              cpuOptions = CompiledModel.CpuOptions(
                numThreads = 4,
                xnnPackFlags = 0x23,
                xnnPackWeightCachePath = xnnCache.absolutePath,
              )
            }
          }
          val m = CompiledModel.create(file.absolutePath, options, env)
          model = m
          for (i in inputFloats.indices) inputs += m.createInputBuffer("args_$i", SIGNATURE)
          for (i in outputFloats.indices) outputs += m.createOutputBuffer("output_$i", SIGNATURE)
          val graph = Graph(slot.fileName, m, inputs, outputs, inputFloats, outputFloats, onGpu)
          graph.checkSizes()
          if (onGpu || candidate == AvatarAccelerator.NPU) {
            // Probe once on zeroed inputs so a delegate that cannot execute the graph falls back cleanly.
            graph.probeZeroInputs()
          }
          accelerators[slot.fileName] = candidate
          synchronized(statsLock) {
            calls.putIfAbsent(slot.fileName, 0)
            nanos.putIfAbsent(slot.fileName, 0L)
          }
          return graph
        } catch (t: Throwable) {
          inputs.forEach { runCatching { it.close() } }
          outputs.forEach { runCatching { it.close() } }
          runCatching { model?.close() }
          if (t is TensorSizeMismatch) throw IllegalStateException(t.message)
          lastError = t
        }
      }
      throw IllegalStateException("Could not start the talking-head model ${slot.fileName}: ${lastError?.message}", lastError)
    }

    private inner class Graph(
      private val name: String,
      private val model: CompiledModel,
      private val inputs: List<TensorBuffer>,
      private val outputs: List<TensorBuffer>,
      private val inputFloats: List<Int>,
      private val outputFloats: List<Int>,
      private val onGpu: Boolean,
    ) : AutoCloseable {
      private val inputMap = inputs.indices.associate { "args_$it" to inputs[it] }
      private val outputMap = outputs.indices.associate { "output_$it" to outputs[it] }

      fun checkSizes() {
        val block = {
          for (i in inputs.indices) {
            val got = inputs[i].readFloat().size
            if (got != inputFloats[i]) throw TensorSizeMismatch("$name input args_$i holds $got values, expected ${inputFloats[i]}.")
          }
          for (i in outputs.indices) {
            val got = outputs[i].readFloat().size
            if (got != outputFloats[i]) throw TensorSizeMismatch("$name output output_$i holds $got values, expected ${outputFloats[i]}.")
          }
        }
        if (onGpu) synchronized(LiteRtGpuGate) { block() } else block()
      }

      fun probeZeroInputs() {
        val block = {
          for (i in inputFloats.indices) inputs[i].writeFloat(FloatArray(inputFloats[i]))
          model.run(inputMap, outputMap, SIGNATURE)
        }
        if (onGpu) synchronized(LiteRtGpuGate) { block() } else block()
      }

      fun writeInput(i: Int, data: FloatArray) {
        if (onGpu) synchronized(LiteRtGpuGate) { inputs[i].writeFloat(data) }
        else inputs[i].writeFloat(data)
      }

      fun execute(vararg inputArrays: FloatArray): List<FloatArray> {
        val t0 = System.nanoTime()
        val result = if (onGpu) {
          synchronized(LiteRtGpuGate) { executeUnlocked(inputArrays) }
        } else {
          executeUnlocked(inputArrays)
        }
        synchronized(statsLock) {
          nanos[name] = (nanos[name] ?: 0L) + (System.nanoTime() - t0)
          calls[name] = (calls[name] ?: 0) + 1
        }
        return result
      }

      fun executeSingleInput(inputIndex: Int, data: FloatArray): List<FloatArray> {
        val t0 = System.nanoTime()
        val result = if (onGpu) {
          synchronized(LiteRtGpuGate) {
            inputs[inputIndex].writeFloat(data)
            model.run(inputMap, outputMap, SIGNATURE)
            readAllOutputsUnlocked()
          }
        } else {
          inputs[inputIndex].writeFloat(data)
          model.run(inputMap, outputMap, SIGNATURE)
          readAllOutputsUnlocked()
        }
        synchronized(statsLock) {
          nanos[name] = (nanos[name] ?: 0L) + (System.nanoTime() - t0)
          calls[name] = (calls[name] ?: 0) + 1
        }
        return result
      }

      private fun executeUnlocked(inputArrays: Array<out FloatArray>): List<FloatArray> {
        for (i in inputArrays.indices) {
          inputs[i].writeFloat(inputArrays[i])
        }
        model.run(inputMap, outputMap, SIGNATURE)
        return readAllOutputsUnlocked()
      }

      private fun readAllOutputsUnlocked(): List<FloatArray> = outputs.indices.map { i ->
        val out = outputs[i].readFloat()
        check(out.size == outputFloats[i]) { "$name output output_$i returned ${out.size} values, expected ${outputFloats[i]}." }
        for (v in out) check(v.isFinite()) { "$name produced invalid numbers." }
        out
      }

      override fun close() {
        inputs.forEach { runCatching { it.close() } }
        outputs.forEach { runCatching { it.close() } }
        runCatching { model.close() }
      }
    }
  }

  private class Portrait(
    val fS: FloatArray,
    val condFrame: FloatArray,
    val kpCanonical: FloatArray,
    val origin: TalkingHeadSourceOrigin,
    val note: String?,
  )

  private class EnrolledFilesUnusable(message: String) : Exception(message)

  private class TensorSizeMismatch(message: String) : Exception(message)

  companion object {
    const val PORTRAIT_PNG = "cropped_256.png"
    private const val SIGNATURE = "serving_default"
    private const val F_S_FLOATS = 512 * 64 * 64
    private val FRAME_NAME = Regex("""\d{5}\.(png|jpg)""")
    private val END_OF_STREAM = FloatArray(0)

    /** Largest allowed |graph source keypoint - host source keypoint|; keypoints are of order 1, the reference agrees to 6e-8. */
    private const val SOURCE_KP_TOLERANCE = 1e-2f
  }
}
