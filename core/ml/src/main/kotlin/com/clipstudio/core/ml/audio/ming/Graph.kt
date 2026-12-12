/*
 * Ported from inclusionAI/Ming-3.0-tts / litert-community/Ming-3.0-tts-0.5B (MIT License)
 * and adapted to LiteRT 2.3.0 with GPU -> CPU XNNPACK (0x23) fallback for Tensor G6.
 */
package com.clipstudio.core.ml.audio.ming

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

internal fun safeLogInfo(tag: String, msg: String) {
  runCatching { Log.i(tag, msg) }
}

internal fun hasValidTfliteHeader(file: File): Boolean {
  if (!file.isFile || file.length() < 8L) return false
  return runCatching {
    RandomAccessFile(file, "r").use { raf ->
      val header = ByteArray(8)
      raf.readFully(header)
      String(header, 4, 4, Charsets.US_ASCII) == "TFL3"
    }
  }.getOrDefault(false)
}

/**
 * Where a graph runs. `GPU` uses the delegate's default precision; `GPU32` uses FP32;
 * `CPU` runs via XNNPACK (`xnnPackFlags = 0x23`, 4 threads).
 */
enum class Backend(val label: String) {
  CPU("CPU"),
  GPU("GPU"),
  GPU32("GPU FP32"),
  GPU16A32("GPU FP16+FP32acc"),
  NPU("NPU");

  companion object {
    fun parse(s: String): Backend = when (s.lowercase(Locale.US)) {
      "cpu" -> CPU
      "gpu" -> GPU
      "gpu32" -> GPU32
      "gpu16a32" -> GPU16A32
      "npu" -> NPU
      else -> error("unknown backend '$s' (cpu, gpu, gpu32, gpu16a32, npu)")
    }
  }
}

/**
 * Shared LiteRT [Environment] and XNNPACK cache config for Ming-3.0 graphs.
 * Adheres to Tensor G6 guardrail: JIT NPU is disabled unless explicitly allowed on Qualcomm SoCs.
 */
class Accelerators private constructor(
  val env: Environment,
  val npu: Boolean,
  val npuNote: String,
  val xnnPackCacheDir: File?,
  val gpuCacheDir: File?,
  private val ownsEnv: Boolean,
  gpuLockOverride: Any? = null,
) : Closeable {

  /**
   * Serializes every GPU graph call made through this environment. The engine drives the LM/flow
   * graphs and the decoder graph from two threads; on Tensor G6 two concurrent OpenCL calls on the
   * shared environment deadlocked both threads inside TensorBuffer.writeFloat (0% CPU, forever).
   *
   * The VAE decoder therefore runs in its own dedicated [Environment] (see
   * [isolatedDecoderEnvironment]): two separate environments never share native OpenCL state, so
   * decoder GPU calls overlap LM/flow GPU calls safely, each serialized by its own lock.
   */
  val gpuLock: Any = gpuLockOverride ?: com.clipstudio.core.ml.harness.LiteRtGpuGate

  override fun close() {
    if (ownsEnv) {
      runCatching { env.close() }
    }
  }

  companion object {
    private val VENDOR_LIBS = listOf(
      "libLiteRtDispatch_Qualcomm.so",
      "libLiteRtCompilerPlugin_Qualcomm.so",
      "libQnnHtp.so",
      "libQnnSystem.so",
      "libQnnHtpPrepare.so",
    )

    internal fun qualcommSoc(): Boolean {
      val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER else ""
      return soc.contains("qti", ignoreCase = true) || soc.contains("qualcomm", ignoreCase = true)
    }

    /** Wraps an externally owned shared [Environment.create] instance (never closed by [MingEngine]). */
    fun fromSharedEnvironment(
      env: Environment,
      xnnPackCacheDir: File? = null,
      gpuCacheDir: File? = null,
      npuAvailable: Boolean = runCatching { Accelerator.NPU in env.getAvailableAccelerators() }.getOrDefault(false),
    ): Accelerators = Accelerators(
      env = env,
      npu = npuAvailable,
      npuNote = if (npuAvailable) {
        "Using shared LiteRT Environment (AOT NPU dispatch + GPU/CPU XNNPACK)"
      } else {
        "Using shared LiteRT Environment (GPU/CPU XNNPACK; JIT NPU disabled)"
      },
      xnnPackCacheDir = xnnPackCacheDir?.apply { mkdirs() },
      gpuCacheDir = gpuCacheDir?.apply { mkdirs() },
      ownsEnv = false,
    )

    /**
     * A privately owned [Environment] with a private GPU lock, for the VAE decoder graph only.
     * JIT NPU is never enabled here; the decoder cascades GPU -> CPU XNNPACK inside this env.
     */
    fun isolatedDecoderEnvironment(
      xnnPackCacheDir: File? = null,
      gpuCacheDir: File? = null,
    ): Accelerators = Accelerators(
      env = Environment.create(),
      npu = false,
      npuNote = "Dedicated decoder Environment (GPU/CPU overlap with LM/flow; JIT NPU disabled)",
      xnnPackCacheDir = xnnPackCacheDir?.apply { mkdirs() },
      gpuCacheDir = gpuCacheDir?.apply { mkdirs() },
      ownsEnv = true,
      gpuLockOverride = Object(),
    )

    fun create(context: Context, allowQualcommNpu: Boolean = false): Accelerators {
      val libDir = context.applicationInfo.nativeLibraryDir
      val missing = VENDOR_LIBS.filter { !File(libDir, it).exists() }
      val qualcomm = allowQualcommNpu && qualcommSoc()
      val env = if (missing.isEmpty() && qualcomm) {
        Environment.create(
          context,
          mapOf(
            Environment.Option.DispatchLibraryDir to libDir,
            Environment.Option.CompilerPluginLibraryDir to libDir,
          ),
        )
      } else {
        Environment.create()
      }
      val available: Set<Accelerator> = runCatching { env.getAvailableAccelerators() }.getOrDefault(emptySet())
      val npu = missing.isEmpty() && qualcomm && Accelerator.NPU in available
      val note = when {
        !allowQualcommNpu -> "JIT NPU disabled (Tensor G6 guardrail; using GPU/CPU)"
        missing.isNotEmpty() -> "NPU vendor libraries not packaged"
        !qualcomm -> "non-Qualcomm SoC"
        !npu -> "LiteRT could not register NPU"
        else -> "NPU ready"
      }
      val persistentBase = runCatching { context.noBackupFilesDir }.getOrNull() ?: context.filesDir
      val xnnDir = File(persistentBase, "litert_xnnpack").apply { mkdirs() }
      val gpuDir = File(persistentBase, "litert_gpu_cache").apply { mkdirs() }
      safeLogInfo(Graph.TAG, "accelerators: $available, npu=$npu ($note)")
      return Accelerators(env, npu, note, xnnDir, gpuDir, ownsEnv = true)
    }
  }
}

/** A graph the engine can call: the LiteRT [Graph], or a stand-in in JVM unit tests. */
interface GraphCall : Closeable {
  val compileMs: Double
  val lastWriteMs: Double
  val resolvedBackend: Backend get() = Backend.CPU

  fun call(sig: String, inputs: Array<FloatArray>, read: IntArray? = null): Array<FloatArray?>
}

/**
 * One `.tflite` with the signatures its role uses, in one LiteRT 2.3.0 [CompiledModel].
 * Inputs are bound by name (`args_0`, `args_1`, ... in export order), outputs as `output_0`, ...
 * GPU backends gracefully cascade to CPU XNNPACK (`0x23`) if the device delegate cannot compile.
 */
class Graph(
  acc: Accelerators,
  val file: File,
  val backend: Backend,
  signatures: Map<String, Pair<Int, Int>>,
  shareConstants: Boolean = false,
  constantInputs: Map<String, Set<Int>> = emptyMap(),
) : GraphCall {
  val model: CompiledModel
  override val compileMs: Double
  override val resolvedBackend: Backend
  private val gpuLock = acc.gpuLock
  private val ins = HashMap<String, Array<TensorBuffer>>()
  private val outs = HashMap<String, Array<TensorBuffer>>()
  private val inMaps = HashMap<String, Map<String, TensorBuffer>>()
  private val outMaps = HashMap<String, Map<String, TensorBuffer>>()

  // Inputs declared immutable by the caller (e.g. the flow time-embedding table) are uploaded once;
  // TensorBuffer contents persist natively between runs, so per-call rewrites are pure waste.
  private val constantInputs = constantInputs
  private val writtenConstants = HashMap<String, BooleanArray>()

  /** Wall times of the last call: inputs written, run() returned, outputs read (ms). */
  override var lastWriteMs = 0.0
  var lastRunMs = 0.0
  var lastReadMs = 0.0

  init {
    require(hasValidTfliteHeader(file)) { "Invalid LiteRT flatbuffer header for ${file.name}" }
    val isAotNpuFile = file.name.contains("_MediaTek_MT6991", ignoreCase = true) ||
      file.name.contains("_Google_Tensor_G6", ignoreCase = true)
    val attempts = when (backend) {
      Backend.NPU -> when {
        isAotNpuFile -> if (acc.npu) listOf(Backend.NPU) else emptyList()
        acc.npu -> listOf(Backend.NPU, Backend.GPU, Backend.CPU)
        else -> listOf(Backend.GPU, Backend.CPU)
      }
      Backend.GPU32 -> listOf(Backend.GPU32, Backend.GPU, Backend.CPU)
      Backend.GPU16A32 -> listOf(Backend.GPU16A32, Backend.GPU, Backend.CPU)
      Backend.GPU -> listOf(Backend.GPU, Backend.CPU)
      Backend.CPU -> listOf(Backend.CPU)
    }

    val t0 = System.nanoTime()
    var compiled: CompiledModel? = null
    var chosenBackend: Backend? = null
    var lastError: Throwable? = null

    for (candidate in attempts) {
      var candidateModel: CompiledModel? = null
      val createdIns = HashMap<String, Array<TensorBuffer>>()
      val createdOuts = HashMap<String, Array<TensorBuffer>>()
      val allocatedBuffers = ArrayList<TensorBuffer>()
      try {
        val opts = buildOptions(candidate, acc, file, shareConstants)
        candidateModel = CompiledModel.create(file.absolutePath, opts, acc.env)
        for ((sig, io) in signatures) {
          val i = Array(io.first) { idx ->
            candidateModel.createInputBuffer("args_$idx", sig).also { allocatedBuffers += it }
          }
          val o = Array(io.second) { idx ->
            candidateModel.createOutputBuffer("output_$idx", sig).also { allocatedBuffers += it }
          }
          createdIns[sig] = i
          createdOuts[sig] = o
        }
        compiled = candidateModel
        chosenBackend = candidate
        ins.putAll(createdIns)
        outs.putAll(createdOuts)
        for ((sig, i) in createdIns) {
          inMaps[sig] = i.withIndex().associate { "args_${it.index}" to it.value }
        }
        for ((sig, o) in createdOuts) {
          outMaps[sig] = o.withIndex().associate { "output_${it.index}" to it.value }
        }
        break
      } catch (t: Throwable) {
        allocatedBuffers.forEach { runCatching { it.close() } }
        runCatching { candidateModel?.close() }
        lastError = t
      }
    }

    if (compiled == null || chosenBackend == null) {
      throw IllegalStateException("Failed compiling Ming graph ${file.name}: ${lastError?.message}", lastError)
    }
    model = compiled
    resolvedBackend = chosenBackend
    compileMs = (System.nanoTime() - t0) / 1e6
    safeLogInfo(
      TAG,
      "compiled ${file.name} on ${resolvedBackend.label} (requested ${backend.label}) in ${"%.0f".format(Locale.US, compileMs)} ms " +
        "(signatures=${signatures.keys}, shareConstants=$shareConstants)",
    )
  }

  /**
   * Run [sig] with [inputs] (one `FloatArray` per `args_i`) and return the outputs listed in
   * [read] (`null` = all).
   */
  override fun call(sig: String, inputs: Array<FloatArray>, read: IntArray?): Array<FloatArray?> =
    if (resolvedBackend == Backend.CPU) callUnlocked(sig, inputs, read)
    else synchronized(gpuLock) { callUnlocked(sig, inputs, read) }

  private fun callUnlocked(sig: String, inputs: Array<FloatArray>, read: IntArray?): Array<FloatArray?> {
    val i = ins.getValue(sig)
    require(inputs.size == i.size) { "$sig takes ${i.size} inputs, got ${inputs.size}" }
    val t0 = System.nanoTime()
    val constIdx = constantInputs[sig]
    if (constIdx == null) {
      for (k in i.indices) i[k].writeFloat(inputs[k])
    } else {
      val written = writtenConstants.getOrPut(sig) { BooleanArray(i.size) }
      for (k in i.indices) {
        if (k in constIdx) {
          if (!written[k]) {
            i[k].writeFloat(inputs[k])
            written[k] = true
          }
        } else {
          i[k].writeFloat(inputs[k])
        }
      }
    }
    val t1 = System.nanoTime()
    model.run(inMaps.getValue(sig), outMaps.getValue(sig), sig)
    val t2 = System.nanoTime()
    val o = outs.getValue(sig)
    val res = arrayOfNulls<FloatArray>(o.size)
    for (k in read ?: IntArray(o.size) { it }) res[k] = o[k].readFloat()
    val t3 = System.nanoTime()
    lastWriteMs = (t1 - t0) / 1e6
    lastRunMs = (t2 - t1) / 1e6
    lastReadMs = (t3 - t2) / 1e6
    return res
  }

  override fun close() {
    ins.values.forEach { arr -> arr.forEach { runCatching { it.close() } } }
    outs.values.forEach { arr -> arr.forEach { runCatching { it.close() } } }
    ins.clear()
    outs.clear()
    inMaps.clear()
    outMaps.clear()
    runCatching { model.close() }
  }

  companion object {
    const val TAG = "Ming3TTS"

    val LM = mapOf("prefill" to (6 to 3), "step" to (6 to 3))
    val PREFILL = mapOf("prefill" to (6 to 3))
    val STEP = mapOf("step" to (6 to 3))
    val FRAME = mapOf("prefill" to (6 to 3), "frame" to (9 to 1))
    val FLOW = mapOf("flow" to (4 to 1))
    val AGG = mapOf("agg" to (1 to 1))
    val DEC = mapOf("dec" to (6 to 3))

    fun signaturesOf(role: String) = when (role) {
      "frame" -> FRAME
      "lm" -> LM
      "prefill" -> PREFILL
      "step" -> STEP
      "flow" -> FLOW
      "agg" -> AGG
      else -> DEC
    }

    private fun buildOptions(
      backend: Backend,
      acc: Accelerators,
      file: File,
      shareConstants: Boolean,
    ): CompiledModel.Options {
      val opts = when (backend) {
        Backend.CPU -> CompiledModel.Options(Accelerator.CPU).also {
          val cachePath = acc.xnnPackCacheDir?.let { dir ->
            File(dir, "${file.name}-v1.xnnpack_cache").absolutePath
          }
          it.cpuOptions = CompiledModel.CpuOptions(
            numThreads = 4,
            xnnPackFlags = 0x23,
            xnnPackWeightCachePath = cachePath,
          )
        }
        Backend.NPU -> CompiledModel.Options(Accelerator.NPU).also {
          val cachePath = acc.xnnPackCacheDir?.let { dir ->
            File(dir, "${file.name}-v1.xnnpack_cache").absolutePath
          }
          it.cpuOptions = CompiledModel.CpuOptions(
            numThreads = 4,
            xnnPackFlags = 0x23,
            xnnPackWeightCachePath = cachePath,
          )
        }
        else -> CompiledModel.Options(Accelerator.GPU).also {
          val precision = when (backend) {
            Backend.GPU32 -> CompiledModel.GpuOptions.Precision.FP32
            Backend.GPU16A32 -> CompiledModel.GpuOptions.Precision.FP16_WITH_FP32_ACCUM
            else -> null
          }
          val gpuCachePath = acc.gpuCacheDir?.apply { mkdirs() }?.absolutePath
          val cacheKey = if (gpuCachePath != null) {
            "${file.name}_${file.length()}_${precision?.name ?: "default"}_${if (shareConstants) "sc" else "nsc"}"
          } else {
            null
          }
          if (precision != null || shareConstants || gpuCachePath != null) {
            it.gpuOptions = CompiledModel.GpuOptions(
              precision = precision,
              constantTensorSharing = if (shareConstants) true else null,
              serializationDir = gpuCachePath,
              modelCacheKey = cacheKey,
              serializeProgramCache = if (gpuCachePath != null) true else null,
            )
          }
        }
      }
      if (backend == Backend.NPU && acc.npu && Accelerators.qualcommSoc()) {
        opts.qualcommOptions = CompiledModel.QualcommOptions(
          htpPerformanceMode = CompiledModel.QualcommOptions.HtpPerformanceMode.BURST,
        )
      }
      return opts
    }
  }
}
