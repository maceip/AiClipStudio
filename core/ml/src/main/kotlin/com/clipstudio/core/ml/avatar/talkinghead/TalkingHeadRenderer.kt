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

data class TalkingHeadBatchItem(
  val speechWav: File,
  val outDir: File,
)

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
  // Opt-in comparison only. No production caller enables interpolation.
  private val benchmarkHalfRate: Boolean = false,
  private val benchmarkNativeDecoder: Boolean = false,
  private val benchmarkWarpDir: File? = null,
  private val benchmarkSourceGeometry: Boolean = false,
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
  ): Result<RenderedTalkingHead> = renderBatch(
    profileDir = profileDir,
    items = listOf(TalkingHeadBatchItem(speechWav = speechWav, outDir = outDir)),
    samplingSteps = samplingSteps,
    frameFormat = frameFormat,
    seed = seed,
    onStage = onStage,
    onProgress = onProgress,
  ).map { it.first() }

  /**
   * Renders one or more speech stretches in a single LiteRT [Environment] on one dedicated thread,
   * opening each Ditto subgraph (HuBERT -> LMDM -> warp + decoder) exactly once for the whole clip.
   * Reusing one Environment eliminates multi-beat OpenCL context exhaustion (`litert_tensor_buffer.h:865`)
   * and avoids 4x redundant shader/model recompiles across beats.
   */
  suspend fun renderBatch(
    profileDir: File,
    items: List<TalkingHeadBatchItem>,
    samplingSteps: Int = DittoHostMath.DEFAULT_SAMPLING_STEPS,
    frameFormat: TalkingHeadFrameFormat = TalkingHeadFrameFormat.JPEG,
    seed: Long? = null,
    onStage: (TalkingHeadStage) -> Unit = {},
    onProgress: (framesDone: Int, framesTotal: Int) -> Unit,
  ): Result<List<RenderedTalkingHead>> = renderMutex.withLock {
    if (items.isEmpty()) return@withLock Result.success(emptyList())
    val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "clipstudio-talkinghead").apply { isDaemon = true } }
    val dispatcher = executor.asCoroutineDispatcher()
    try {
      withContext(dispatcher) {
        val run = RenderRun(coroutineContext, profileDir, items, samplingSteps, frameFormat, seed, onStage, onProgress)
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
    private val items: List<TalkingHeadBatchItem>,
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
    private val writtenPerItem = Array(items.size) { ArrayList<File>() }

    fun execute(): List<RenderedTalkingHead> {
      val startNs = System.nanoTime()
      require(samplingSteps in 1..DittoHostMath.N_TIMESTEPS) { "Sampling steps must be between 1 and ${DittoHostMath.N_TIMESTEPS} (got $samplingSteps)." }
      require(profileDir.isDirectory) { "The enrolled portrait folder is missing: ${profileDir.absolutePath}" }
      for (item in items) {
        require(item.speechWav.isFile) { "The speech recording is missing: ${item.speechWav.absolutePath}" }
        prepareOutDir(item.outDir)
      }

      val template = context.assets.open(DittoConsts.ASSET_BLOB).use { blob ->
        context.assets.open(DittoConsts.ASSET_MANIFEST).use { manifest -> DittoConsts.load(blob, manifest) }
      }
      val env = NpuDispatchDirectoryResolver.createEnvironment(context, socFamily)
      try {
        // S0: read and resample all audio stretches up front so progress covers the full clip.
        onStage(TalkingHeadStage.READING_AUDIO)
        var runningFrameOffset = 0
        val prepared = items.mapIndexed { idx, item ->
          val wav = DittoHostMath.readWavMono(item.speechWav.readBytes())
          val pcm16k = DittoHostMath.resampleSinc(wav.samples, wav.sampleRate)
          for (v in pcm16k) require(v.isFinite()) { "The speech recording contains invalid samples." }
          val n = DittoHostMath.numVideoFrames(pcm16k.size)
          require(n >= 1) { "The speech recording is empty." }
          ctx.ensureActive()
          val offset = runningFrameOffset
          runningFrameOffset += n
          PreparedItem(index = idx, outDir = item.outDir, pcm16k = pcm16k, n = n, frameOffset = offset)
        }
        val totalFrames = runningFrameOffset
        onProgress(0, totalFrames)

        // Build one continuous frame-aligned 16 kHz audio track across all beats so HuBERT & LMDM
        // plan natural, uninterrupted head pose, brow expression, and blinks across beat boundaries.
        val fullPcm16k = FloatArray(totalFrames * DittoHostMath.SAMPLES_PER_FRAME)
        for (item in prepared) {
          val dstOff = item.frameOffset * DittoHostMath.SAMPLES_PER_FRAME
          val copyLen = minOf(item.pcm16k.size, item.n * DittoHostMath.SAMPLES_PER_FRAME)
          System.arraycopy(item.pcm16k, 0, fullPcm16k, dstOff, copyLen)
        }

        // S2: load portrait once for all stretches
        onStage(TalkingHeadStage.LOADING_PORTRAIT)
        val portrait = loadPortrait(env)
        val src = DittoHostMath.makeSource(portrait.condFrame, portrait.kpCanonical)
        val consts = if (benchmarkSourceGeometry) {
          template.withSourceGeometry(portrait.condFrame, portrait.kpCanonical)
        } else template
        val scaleRatio = DittoHostMath.scaleRatio(consts, src)
        require(scaleRatio.isFinite() && scaleRatio > 0f) { "The enrolled portrait has an invalid face scale." }

        // S3 + S4: open HuBERT once across the continuous clip audio
        onStage(TalkingHeadStage.LISTENING)
        val fullCondAll: FloatArray = open(
          env,
          DittoSubgraphSlot.HUBERT_STREAMING,
          AvatarAccelerator.CPU,
          listOf(DittoHostMath.HUBERT_TFLITE_IN),
          listOf(DittoHostMath.HUBERT_ENC_FRAMES * DittoHostMath.HUBERT_DIM),
        ).use { hubert ->
          val audFeat = DittoHostMath.hubertFeatures(fullPcm16k, totalFrames) { chunk ->
            ctx.ensureActive()
            hubert.execute(chunk)[0]
          }
          DittoHostMath.buildCond(audFeat, consts)
        }

        // S5 + S6: open LMDM once across the continuous clip so head pose never snaps between beats
        onStage(TalkingHeadStage.PLANNING_MOTION)
        val rng = if (seed != null) Random(seed) else Random()
        val schedule = DittoHostMath.ddimSchedule(samplingSteps)
        val windowSize = DittoHostMath.SEQ_FRAMES * DittoHostMath.MOTION_DIM
        val fullMotion: FloatArray
        val totalMotionWindows: Int
        open(
          env,
          DittoSubgraphSlot.LMDM_STEP,
          gpuOrCpu(),
          listOf(windowSize, DittoHostMath.MOTION_DIM, DittoHostMath.SEQ_FRAMES * DittoHostMath.COND_DIM, 1),
          listOf(windowSize, windowSize),
        ).use { lmdm ->
          val tBuf = FloatArray(1)
          val a2m = DittoHostMath.audio2MotionOffline(
            condAll = fullCondAll,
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
          check(a2m.frames == totalFrames) { "The motion model returned ${a2m.frames} frames for $totalFrames frames of speech." }
          fullMotion = DittoHostMath.smoothMotionExpressive(DittoHostMath.clipMotion(a2m.motion, consts))
          totalMotionWindows = a2m.windows
        }
        for (item in prepared) {
          item.motionWindows = totalMotionWindows
        }
        val fullBlink = DittoHostMath.blinkSchedule(totalFrames, consts.blinkLen) {
          DittoHostMath.EXPRESSIVE_BLINK_OPEN_MIN +
            rng.nextInt(DittoHostMath.EXPRESSIVE_BLINK_OPEN_MAX - DittoHostMath.EXPRESSIVE_BLINK_OPEN_MIN + 1)
        }
        val globalD0 = DittoHostMath.meanMotionReference(fullMotion)

        // S7 + S8: open warp + decoder ONCE for all stretches
        onStage(TalkingHeadStage.DRAWING_FRAMES)
        val size = if (benchmarkNativeDecoder) 512 else DittoHostMath.NET_SIZE
        val featFloats = 256 * 64 * 64
        withWarp(env, portrait.fS, src.xS) { warp ->
          open(env, DittoSubgraphSlot.DECODER_STITCH, gpuOrCpu(), listOf(featFloats), listOf(3 * size * size)).use { decoder ->

            // 3-stage concurrent pipeline:
            //   1) `clipstudio-talkinghead-warp` (pure CPU XNNPACK): runs warp_network on frame i+1
            //   2) `clipstudio-talkinghead` (THIS creator thread, strict OpenCL affinity): runs GPU decoder_stitch on frame i
            //   3) `clipstudio-talkinghead-io`: runs RGB->ARGB + PNG/JPEG write on frame i-1
            // Keeping decoder strictly on its creator thread eliminates Tensor G6 / Mali OpenCL SIGSEGV
            // while overlapping CPU warp with GPU decoder cuts wall-clock render time nearly in half.
            val warpExec = Executors.newSingleThreadExecutor { r ->
              Thread(r, "clipstudio-talkinghead-warp").apply { isDaemon = true }
            }
            val pipeExec = Executors.newSingleThreadExecutor { r ->
              Thread(r, "clipstudio-talkinghead-io").apply { isDaemon = true }
            }
            val warpQueue = java.util.concurrent.ArrayBlockingQueue<PendingWarp>(2)
            val warpEndSentinel = PendingWarp(-1, -1, END_OF_STREAM)
            val queue = java.util.concurrent.ArrayBlockingQueue<PendingFrame>(2)
            val endSentinel = PendingFrame(-1, -1, END_OF_STREAM)
            val workerError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            val workerCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
            val workerBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            var producerCompleted = false

            val warpWorker = warpExec.submit(
              Runnable {
                try {
                  for (item in prepared) {
                    for (i in 0 until item.n) {
                      if (workerCancelled.get() || workerError.get() != null) return@Runnable
                      // Preserve the final endpoint and never interpolate across utterances.
                      if (benchmarkHalfRate && i % 2 == 1 && i < item.n - 1) continue
                      val globalFrame = item.frameOffset + i
                      val row = fullBlink[globalFrame % fullBlink.size]
                      val deltaEye = consts.deltaEyeArr.copyOfRange(row * DittoHostMath.KP_FLOATS, (row + 1) * DittoHostMath.KP_FLOATS)
                      // Reference drive_frame: audio articulates only the 6 lip keypoints; eyes
                      // follow the blink schedule alone and all other keypoints stay anchored.
                      // (driveFrameExpressive leaked audio-driven expression into the eyes and
                      // amplified pose, producing squint/grimace artifacts during speech.)
                      val xD = DittoHostMath.driveFrame(
                        src = src,
                        d = DittoHostMath.splitMotion(fullMotion, globalFrame),
                        d0 = globalD0,
                        deltaEye63 = deltaEye,
                        scaleRatio = scaleRatio,
                      )
                      for (v in xD) check(v.isFinite()) { "Frame $globalFrame has invalid face keypoints." }
                      val feat = if (benchmarkWarpDir == null) warp(xD) else xD
                      val pendingWarp = PendingWarp(item.index, i, feat)
                      while (!warpQueue.offer(pendingWarp, 250, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        if (workerCancelled.get() || workerError.get() != null) return@Runnable
                      }
                    }
                  }
                } catch (t: Throwable) {
                  workerError.compareAndSet(null, t)
                } finally {
                  while (!workerCancelled.get()) {
                    if (warpQueue.offer(warpEndSentinel, 250, java.util.concurrent.TimeUnit.MILLISECONDS)) break
                  }
                }
              },
            )

            val worker = pipeExec.submit(
              Runnable {
                var globalDone = 0
                var previous: PendingFrame? = null
                while (!workerCancelled.get()) {
                  val pending = try {
                    queue.take()
                  } catch (_: InterruptedException) {
                    break
                  }
                  if (pending === endSentinel || workerCancelled.get()) break
                  try {
                    val prior = previous
                    if (prior != null && prior.itemIndex == pending.itemIndex && pending.frameIndex == prior.frameIndex + 2) {
                      val middle = FloatArray(pending.rgb.size) { (prior.rgb[it] + pending.rgb[it]) * 0.5f }
                      workerBitmap.setPixels(DittoHostMath.renderToArgb(middle, size, size), 0, size, 0, 0, size, size)
                      val file = writeFrame(prepared[pending.itemIndex].outDir, workerBitmap, pending.frameIndex - 1)
                      synchronized(writtenPerItem) { writtenPerItem[pending.itemIndex] += file }
                      onProgress(++globalDone, totalFrames)
                    }
                    if (benchmarkHalfRate) previous = pending
                    val argb = DittoHostMath.renderToArgb(pending.rgb, size, size)
                    workerBitmap.setPixels(argb, 0, size, 0, 0, size, size)
                    val outFile = writeFrame(prepared[pending.itemIndex].outDir, workerBitmap, pending.frameIndex)
                    synchronized(writtenPerItem) { writtenPerItem[pending.itemIndex] += outFile }
                    globalDone++
                    onProgress(globalDone, totalFrames)
                  } catch (t: Throwable) {
                    workerError.compareAndSet(null, t)
                    break
                  }
                }
              },
            )
            try {
              while (true) {
                ctx.ensureActive()
                workerError.get()?.let { throw it }
                val pw = warpQueue.poll(250, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                if (pw === warpEndSentinel) break
                // Keep the split GPU path on its creator thread with the decoder.
                val features = if (benchmarkWarpDir == null) pw.feat else warp(pw.feat)
                val rgb = decoder.execute(features)[0]
                val pending = PendingFrame(pw.itemIndex, pw.frameIndex, rgb)
                while (!queue.offer(pending, 250, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                  workerError.get()?.let { throw it }
                  ctx.ensureActive()
                }
              }
              producerCompleted = true
            } finally {
              if (producerCompleted && workerError.get() == null) {
                while (!worker.isDone && workerError.get() == null) {
                  if (queue.offer(endSentinel, 250, java.util.concurrent.TimeUnit.MILLISECONDS)) break
                }
              } else {
                workerCancelled.set(true)
                warpQueue.clear()
                warpQueue.offer(warpEndSentinel)
                queue.clear()
                queue.offer(endSentinel)
                warpWorker.cancel(true)
                worker.cancel(true)
              }
              warpExec.shutdown()
              pipeExec.shutdown()
              val warpFinished = runCatching { warpWorker.get(15, java.util.concurrent.TimeUnit.SECONDS) }.isSuccess
              if (!warpFinished) {
                workerCancelled.set(true)
                warpWorker.cancel(true)
                warpExec.shutdownNow()
                runCatching { warpExec.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS) }
              }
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

        val totalMillis = (System.nanoTime() - startNs) / 1_000_000
        val (callsSnapshot, meanMillisSnapshot) = synchronized(statsLock) {
          calls.toMap() to calls.mapValues { (name, c) -> if (c == 0) 0.0 else (nanos[name] ?: 0L) / 1e6 / c }
        }
        return prepared.map { item ->
          RenderedTalkingHead(
            frameFiles = synchronized(writtenPerItem) { writtenPerItem[item.index].toList() },
            fps = DittoHostMath.FPS,
            width = size,
            height = size,
            audioSeconds = item.pcm16k.size / DittoHostMath.SAMPLE_RATE.toDouble(),
            samplingSteps = samplingSteps,
            motionWindows = item.motionWindows,
            sourceOrigin = portrait.origin,
            sourceNote = portrait.note,
            graphCalls = callsSnapshot,
            graphMeanMillis = meanMillisSnapshot,
            graphAccelerators = accelerators.toMap(),
            totalMillis = totalMillis,
          )
        }
      } catch (t: Throwable) {
        // a partial frame sequence must never be mistaken for a finished one
        synchronized(writtenPerItem) {
          writtenPerItem.forEach { list -> list.forEach { runCatching { it.delete() } } }
        }
        throw t
      } finally {
        runCatching { env.close() }
      }
    }

    private fun gpuOrCpu(): AvatarAccelerator =
      if (preferredAccelerator == AvatarAccelerator.NPU) AvatarAccelerator.GPU else preferredAccelerator

    // ---------------------------------------------------------------------------------------------------- files

    private fun prepareOutDir(dir: File) {
      require(dir.isDirectory || dir.mkdirs()) { "Cannot create the frame folder: ${dir.absolutePath}" }
      val old = dir.listFiles { f -> f.isFile && FRAME_NAME.matches(f.name) }
        ?: throw IllegalStateException("Cannot read the frame folder: ${dir.absolutePath}")
      for (f in old) check(f.delete()) { "Cannot remove an earlier frame: ${f.absolutePath}" }
    }

    private fun writeFrame(dir: File, bitmap: Bitmap, index: Int): File {
      val file = File(dir, String.format(Locale.US, "%05d.%s", index, frameFormat.extension))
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

    // warp_network_2d_sliced contains RELU_0_TO_1 which crashes LiteRT OpenCL GPU delegate
    // with SIGSEGV on both Tensor G6 PowerVR and MediaTek Mali. Always use defaultAccelerator (CPU)
    // unless the benchmark split partitions the graph so only the tiled middle runs on GPU.
    private fun withWarp(env: Environment, appearance: FloatArray, source: FloatArray, block: ((FloatArray) -> FloatArray) -> Unit) {
      val slot = DittoSubgraphSlot.WARP_NETWORK
      val cpu = AvatarAccelerator.CPU
      val input = listOf(F_S_FLOATS, 63, 63)
      val output = listOf(256 * 64 * 64)
      val dir = benchmarkWarpDir
      if (dir == null) {
        open(env, slot, slot.defaultAccelerator, input, output).use { graph ->
          graph.writeInput(0, appearance)
          graph.writeInput(2, source)
          block { driving -> graph.executeSingleInput(1, driving).single() }
        }
        return
      }
      val plane = 16 * 64 * 64
      val frontSizes = listOf(plane * 110, F_S_FLOATS, 63)
      val middleSizes = listOf(plane * 22, plane * 142)
      open(env, slot, cpu, input, frontSizes, File(dir, "front.tflite")).use { front ->
        open(env, slot, AvatarAccelerator.GPU, frontSizes.take(1), middleSizes, File(dir, "tiled.tflite")).use { tiled ->
          open(env, slot, cpu, middleSizes + frontSizes.drop(1), output, File(dir, "back.tflite")).use { back ->
            front.writeInput(0, appearance)
            front.writeInput(2, source)
            // Warm CPU partitions on a real identity transform before collecting per-frame timings.
            fun infer(driving: FloatArray): FloatArray {
              val parts = front.executeSingleInput(1, driving)
              val middle = tiled.execute(parts[0])
              return back.execute(middle[0], middle[1], parts[1], parts[2]).single()
            }
            infer(source)
            synchronized(statsLock) {
              for (name in listOf("front.tflite", "tiled.tflite", "back.tflite")) { calls[name] = 0; nanos[name] = 0L }
            }
            block(::infer)
          }
        }
      }
    }

    private fun open(
      env: Environment,
      slot: DittoSubgraphSlot,
      preferred: AvatarAccelerator,
      inputFloats: List<Int>,
      outputFloats: List<Int>,
      partition: File? = null,
    ): Graph {
      val graphName = partition?.name ?: slot.fileName
      val primaryFile = partition ?: resolveGraph(slot)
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
              if (partition == null) add(primaryFile to AvatarAccelerator.CPU)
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
          val cacheName = if (partition == null) file.name else "${file.parentFile!!.name}_${file.name}"
          val xnnCache = File(xnnCacheDir, "${cacheName}_${file.length()}-v1.xnnpack_cache")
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
                modelCacheKey = "${cacheName}_${file.length()}_fp32",
                serializeProgramCache = true,
              )
            } else {
              val cpuThreads = if (slot == DittoSubgraphSlot.WARP_NETWORK) {
                Runtime.getRuntime().availableProcessors().coerceIn(4, 6)
              } else {
                4
              }
              cpuOptions = CompiledModel.CpuOptions(
                numThreads = cpuThreads,
                xnnPackFlags = 0x23,
                xnnPackWeightCachePath = xnnCache.absolutePath,
              )
            }
          }
          val m = CompiledModel.create(file.absolutePath, options, env)
          model = m
          for (i in inputFloats.indices) inputs += m.createInputBuffer("args_$i", SIGNATURE)
          for (i in outputFloats.indices) outputs += m.createOutputBuffer("output_$i", SIGNATURE)
          val graph = Graph(graphName, m, inputs, outputs, inputFloats, outputFloats, onGpu)
          graph.checkSizes()
          if (onGpu || candidate == AvatarAccelerator.NPU) {
            // Probe once on zeroed inputs so a delegate that cannot execute the graph falls back cleanly.
            graph.probeZeroInputs()
          }
          accelerators[graphName] = candidate
          synchronized(statsLock) {
            calls.putIfAbsent(graphName, 0)
            nanos.putIfAbsent(graphName, 0L)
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
          outputs.forEach { it.readFloat() }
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

  private class PreparedItem(
    val index: Int,
    val outDir: File,
    val pcm16k: FloatArray,
    val n: Int,
    val frameOffset: Int,
    var motionWindows: Int = 0,
  )

  private class PendingWarp(
    val itemIndex: Int,
    val frameIndex: Int,
    val feat: FloatArray,
  )

  private class PendingFrame(
    val itemIndex: Int,
    val frameIndex: Int,
    val rgb: FloatArray,
  )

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
