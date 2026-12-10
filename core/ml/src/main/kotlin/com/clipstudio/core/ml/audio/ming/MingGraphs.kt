/*
 * Ported from inclusionAI/Ming-3.0-tts / litert-community/Ming-3.0-tts-0.5B (MIT License)
 * and adapted to LiteRT 2.3.0 GPU / CPU XNNPACK (0x23) fallback.
 */
package com.clipstudio.core.ml.audio.ming

import android.content.Context
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Convenience wrapper loading the four Ming-3.0-tts `.tflite` graphs on LiteRT 2.3.0:
 * `flow_r4b_s10_wfp16.tflite`, `lm2_wfp16.tflite`, `agg_r4b_wfp16.tflite`, and
 * `dec_c16_wfp16.tflite`. Targets GPU with FP32 constant-tensor sharing where supported and
 * cascades cleanly to CPU XNNPACK (`0x23`) — never invoking JIT NPU on Tensor G6.
 */
class MingGraphs(
  context: Context,
  private val dir: File,
  sharedEnv: Environment? = null,
) : AutoCloseable {
  private val ownsEnv = sharedEnv == null
  private val env: Environment = sharedEnv ?: Environment.create()
  private val xnnCacheDir = File(context.codeCacheDir, "litert_xnnpack").apply { mkdirs() }

  private fun load(file: String, fp32: Boolean = false): CompiledModel {
    val path = File(dir, file)
    require(path.isFile && hasValidTfliteHeader(path)) {
      "$path is missing or has an invalid TFL3 flatbuffer header"
    }
    val xnnCache = File(xnnCacheDir, "$file-v1.xnnpack_cache")
    val attempts = buildList {
      if (fp32) {
        add(
          CompiledModel.Options(Accelerator.GPU).apply {
            gpuOptions = CompiledModel.GpuOptions(
              precision = CompiledModel.GpuOptions.Precision.FP32,
              constantTensorSharing = true,
            )
          },
        )
      }
      add(
        CompiledModel.Options(Accelerator.GPU).apply {
          gpuOptions = CompiledModel.GpuOptions(constantTensorSharing = true)
        },
      )
      add(
        CompiledModel.Options(Accelerator.CPU).apply {
          cpuOptions = CompiledModel.CpuOptions(
            numThreads = 4,
            xnnPackFlags = 0x23,
            xnnPackWeightCachePath = xnnCache.absolutePath,
          )
        },
      )
    }

    var lastError: Throwable? = null
    for (opts in attempts) {
      val compiled = runCatching { CompiledModel.create(path.absolutePath, opts, env) }
      if (compiled.isSuccess) return compiled.getOrThrow()
      lastError = compiled.exceptionOrNull()
    }
    throw IllegalStateException("Failed compiling Ming graph $file: ${lastError?.message}", lastError)
  }

  val flow = load("flow_r4b_s10_wfp16.tflite")
  val lm = load("lm2_wfp16.tflite", fp32 = true)
  val agg = load("agg_r4b_wfp16.tflite", fp32 = true)
  val dec = load("dec_c16_wfp16.tflite")

  private class Io(val ins: Map<String, TensorBuffer>, val outs: Map<String, TensorBuffer>)

  private val io = ConcurrentHashMap<Pair<CompiledModel, String>, Io>()

  fun run(model: CompiledModel, signature: String, vararg inputs: FloatArray): List<FloatArray> {
    val b = io.getOrPut(model to signature) {
      Io(
        inputs.indices.associate { "args_$it" to model.createInputBuffer("args_$it", signature) },
        (0 until OUTPUTS.getValue(signature)).associate { "output_$it" to model.createOutputBuffer("output_$it", signature) },
      )
    }
    inputs.forEachIndexed { i, x -> b.ins.getValue("args_$i").writeFloat(x) }
    model.run(b.ins, b.outs, signature)
    return List(b.outs.size) { b.outs.getValue("output_$it").readFloat() }
  }

  override fun close() {
    io.values.forEach { b -> (b.ins.values + b.outs.values).forEach { runCatching { it.close() } } }
    io.clear()
    listOf(flow, lm, agg, dec).forEach { runCatching { it.close() } }
    if (ownsEnv) runCatching { env.close() }
  }

  companion object {
    val OUTPUTS = mapOf("prefill" to 3, "step" to 3, "flow" to 1, "agg" to 1, "dec" to 3)
  }
}
