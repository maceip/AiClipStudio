package com.clipstudio.core.ml.harness

import android.os.Build
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import java.io.File

/**
 * Measures the same model on CPU (XNNPACK, 4 threads, uncompiled .tflite) and on the NPU
 * (AOT-compiled *_MediaTek_MT6991.tflite / *_Google_Tensor_G6.tflite), with identical inputs.
 * Each side gets one warm-up run, then [RUNS] timed runs; the median is reported.
 *
 * Run: CLASSPATH=app-debug.apk app_process64 /system/bin com.clipstudio.core.ml.harness.CpuNpuBenchRunner
 */
object CpuNpuBenchRunner {
  private const val RUNS = 5

  private data class Sig(val name: String?, val ins: List<String> = emptyList(), val outs: List<String> = emptyList())
  private data class Pair(val label: String, val cpu: File, val npu: File, val sigs: List<Sig>)

  @JvmStatic
  fun main(args: Array<String>) {
    val rawLibDir = args.getOrNull(0) ?: "/data/local/tmp/clipstudio/lib64"
    val root = args.getOrNull(1) ?: "/data/local/tmp/clipstudio/models"
    val cacheDir = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val soc = ModelHarnessRegistry.classifyDeviceSoc(
      socManufacturer = Build.SOC_MANUFACTURER, socModel = Build.SOC_MODEL,
      hardware = Build.HARDWARE, board = Build.BOARD, device = Build.DEVICE,
    )
    val suffix = when (soc) {
      DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991 -> "_MediaTek_MT6991"
      DeviceSocFamily.TENSOR_G6 -> "_Google_Tensor_G6"
      DeviceSocFamily.GENERIC_ARM64 -> error("Unsupported SoC")
    }
    val npuDitto = if (soc == DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991) "ditto-talkinghead-litert-mt6991" else "ditto-talkinghead-litert-g6"
    val npuMing = if (soc == DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991) "audio-tts-ming-mt6991" else "audio-tts-ming-g6"
    val libDir = NpuDispatchDirectoryResolver.resolveFromLibDir(File(rawLibDir), File(cacheDir, "npu_dispatch"), soc) ?: rawLibDir

    fun ditto(n: String) = Pair(n, File(root, "ditto-talkinghead-litert/$n.tflite"), File(root, "$npuDitto/$n$suffix.tflite"), listOf(Sig(null)))
    fun ming(n: String, vararg s: Sig) = Pair(n, File(root, "audio-tts-ming/$n.tflite"), File(root, "$npuMing/$n$suffix.tflite"), s.toList())
    val a = { k: Int -> (0 until k).map { "args_$it" } }
    val o = { k: Int -> (0 until k).map { "output_$it" } }
    val pairs = listOf(
      ditto("appearance_extractor"), ditto("motion_extractor"), ditto("lmdm_step"), ditto("decoder_stitch"),
      ming("agg_r4b_wfp16", Sig("agg", a(1), o(1))),
      ming("flow_r4b_s10_wfp16", Sig("flow", a(4), o(1))),
      ming("dec_c16_wfp16", Sig("dec", a(6), o(3))),
      ming("lm2_wfp16", Sig("prefill", a(6), o(3)), Sig("step", a(6), o(3))),
      ming("enc_ref_wfp16", Sig("enc", listOf("wave"), o(2))),
      ming("spk_wav44k_fp32", Sig("spk_wav", listOf("wave", "mask"), o(2))),
    ).filter { it.cpu.isFile && it.npu.isFile }

    println("=== CpuNpuBenchRunner === device=${Build.MODEL} soc=$soc runs=$RUNS (median, ms)")
    val env = Environment.create(mapOf(Environment.Option.DispatchLibraryDir to libDir))
    val rows = mutableListOf<String>()
    try {
      for (p in pairs) {
        val cpuMs = runCatching { timeModel(p.cpu, Accelerator.CPU, p.sigs, env) }
        val npuMs = runCatching { timeModel(p.npu, Accelerator.NPU, p.sigs, env) }
        val line = if (cpuMs.isSuccess && npuMs.isSuccess) {
          val c = cpuMs.getOrThrow(); val n = npuMs.getOrThrow()
          "[BENCH] ${p.label} cpu=${"%.1f".format(c)}ms npu=${"%.1f".format(n)}ms speedup=${"%.1f".format(c / n)}x"
        } else {
          "[BENCH-FAIL] ${p.label} cpu=${cpuMs.exceptionOrNull()?.message ?: "ok"} npu=${npuMs.exceptionOrNull()?.message ?: "ok"}"
        }
        println(line); rows += line
      }
    } finally {
      runCatching { env.close() }
    }
    println("=== SUMMARY ===")
    rows.forEach { println(it) }
  }

  private fun timeModel(file: File, accel: Accelerator, sigs: List<Sig>, env: Environment): Double {
    val opts = CompiledModel.Options(accel).apply {
      cpuOptions = CompiledModel.CpuOptions(numThreads = 4, xnnPackFlags = 0x23, xnnPackWeightCachePath = null)
    }
    val model = CompiledModel.create(file.absolutePath, opts, env)
    try {
      val runners: List<() -> Unit> = sigs.map { s ->
        if (s.name == null) {
          val ins = model.createInputBuffers(); val outs = model.createOutputBuffers()
          ins.forEach(::fill)
          ({ model.run(ins, outs) })
        } else {
          val ins = s.ins.associateWith { model.createInputBuffer(it, s.name) }
          val outs = s.outs.associateWith { model.createOutputBuffer(it, s.name) }
          ins.forEach { (k, b) -> if (k == "mask") b.writeFloat(FloatArray(b.readFloat().size) { i -> if (i < 100) 1f else 0f }) else fill(b) }
          ({ model.run(ins, outs, s.name) })
        }
      }
      runners.forEach { it() } // warm-up
      val times = (0 until RUNS).map {
        val t0 = System.nanoTime(); runners.forEach { r -> r() }; (System.nanoTime() - t0) / 1e6
      }.sorted()
      return times[RUNS / 2]
    } finally {
      runCatching { model.close() }
    }
  }

  private fun fill(buf: TensorBuffer) {
    val f = runCatching { val n = buf.readFloat().size; buf.writeFloat(FloatArray(n) { 0.05f }) }
    if (f.isFailure) runCatching { val n = buf.readInt().size; buf.writeInt(IntArray(n)) }
  }
}
