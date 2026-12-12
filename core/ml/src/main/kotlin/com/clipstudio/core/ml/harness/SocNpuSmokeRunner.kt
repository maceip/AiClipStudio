package com.clipstudio.core.ml.harness

import android.os.Build
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File

/**
 * Full 11-model hardware NPU verification runner for MediaTek Dimensity MT6991 (and Tensor G6),
 * exercisable both from `AndroidJUnitRunner` (`SocNpuAotLiveTest`) and `/system/bin/app_process64`.
 */
object SocNpuSmokeRunner {

  data class SignatureSpec(
    val signature: String?,
    val inputNames: List<String> = emptyList(),
    val outputNames: List<String> = emptyList(),
  )

  data class ModelCheckResult(
    val index: Int,
    val fileName: String,
    val passed: Boolean,
    val loadMs: Long,
    val runMs: Long,
    val detail: String,
  )

  fun runAllMt6991Checks(
    rawLibDir: String,
    modelsRoot: String,
    cacheRoot: File,
  ): List<ModelCheckResult> {
    cacheRoot.mkdirs()
    val socFamily = ModelHarnessRegistry.classifyDeviceSoc(
      socManufacturer = Build.SOC_MANUFACTURER,
      socModel = Build.SOC_MODEL,
      hardware = Build.HARDWARE,
      board = Build.BOARD,
      device = Build.DEVICE,
    )
    val libDir = NpuDispatchDirectoryResolver.resolveFromLibDir(
      sourceLibDir = File(rawLibDir),
      stagingRoot = File(cacheRoot, "npu_dispatch"),
      socFamily = socFamily,
    ) ?: rawLibDir

    println("=== SocNpuSmokeRunner (11-Model Suite) ===")
    println(
      "Device: model=${Build.MODEL} socManufacturer=${Build.SOC_MANUFACTURER} " +
        "socModel=${Build.SOC_MODEL} board=${Build.BOARD} socFamily=$socFamily",
    )
    println("DispatchLibDir: $libDir")

    val results = mutableListOf<ModelCheckResult>()

    val tfliteJobs: List<Pair<File, List<SignatureSpec>>> = listOf(
      File(modelsRoot, "ditto-talkinghead-litert-mt6991/appearance_extractor_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec(signature = null),
      ),
      File(modelsRoot, "ditto-talkinghead-litert-mt6991/motion_extractor_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec(signature = null),
      ),
      File(modelsRoot, "ditto-talkinghead-litert-mt6991/lmdm_step_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec(signature = null),
      ),
      File(modelsRoot, "ditto-talkinghead-litert-mt6991/decoder_stitch_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec(signature = null),
      ),
      File(modelsRoot, "audio-tts-ming-mt6991/agg_r4b_wfp16_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec("agg", listOf("args_0"), listOf("output_0")),
      ),
      File(modelsRoot, "audio-tts-ming-mt6991/flow_r4b_s10_wfp16_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec("flow", (0 until 4).map { "args_$it" }, listOf("output_0")),
      ),
      File(modelsRoot, "audio-tts-ming-mt6991/dec_c16_wfp16_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec("dec", (0 until 6).map { "args_$it" }, (0 until 3).map { "output_$it" }),
      ),
      File(modelsRoot, "audio-tts-ming-mt6991/lm2_wfp16_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec("prefill", (0 until 6).map { "args_$it" }, (0 until 3).map { "output_$it" }),
        SignatureSpec("step", (0 until 6).map { "args_$it" }, (0 until 3).map { "output_$it" }),
      ),
      File(modelsRoot, "audio-tts-ming-mt6991/enc_ref_wfp16_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec("enc", listOf("wave"), listOf("output_0", "output_1")),
      ),
      File(modelsRoot, "audio-tts-ming-mt6991/spk_wav44k_fp32_MediaTek_MT6991.tflite") to listOf(
        SignatureSpec("spk_wav", listOf("wave", "mask"), listOf("output_0", "output_1")),
      ),
    )

    val env = Environment.create(mapOf(Environment.Option.DispatchLibraryDir to libDir))
    println("Available LiteRT accelerators: ${env.getAvailableAccelerators()}")
    try {
      tfliteJobs.forEachIndexed { idx, (file, sigSpecs) ->
        val modelNum = idx + 1
        if (!file.isFile || file.length() <= 0L) {
          val msg = "MISSING on disk: ${file.absolutePath}"
          println("[FAIL $modelNum/11] ${file.name} -> $msg")
          results += ModelCheckResult(modelNum, file.name, false, 0L, 0L, msg)
          return@forEachIndexed
        }
        val t0 = System.currentTimeMillis()
        var compiled: CompiledModel? = null
        try {
          val opts = CompiledModel.Options(Accelerator.NPU).apply {
            cpuOptions = CompiledModel.CpuOptions(
              numThreads = 4,
              xnnPackFlags = 0x23,
              xnnPackWeightCachePath = null,
            )
          }
          compiled = CompiledModel.create(file.absolutePath, opts, env)
          val loadMs = System.currentTimeMillis() - t0
          val tRun0 = System.currentTimeMillis()
          val sigSummaries = mutableListOf<String>()
          for (spec in sigSpecs) {
            if (spec.signature == null) {
              val ins = compiled.createInputBuffers()
              val outs = compiled.createOutputBuffers()
              try {
                ins.forEach { buf -> writeSafeInput(buf) }
                compiled.run(ins, outs)
                val outArr = outs.first().readFloat()
                val finite = outArr.count { it.isFinite() }
                check(outArr.isNotEmpty() && finite == outArr.size) {
                  "Non-finite output ($finite/${outArr.size})"
                }
                sigSummaries += "main:finite=$finite/${outArr.size}"
              } finally {
                ins.forEach { runCatching { it.close() } }
                outs.forEach { runCatching { it.close() } }
              }
            } else {
              val sig = spec.signature
              val ins = spec.inputNames.associateWith { name -> compiled.createInputBuffer(name, sig) }
              val outs = spec.outputNames.associateWith { name -> compiled.createOutputBuffer(name, sig) }
              try {
                ins.forEach { (name, buf) -> writeSafeNamedInput(name, buf) }
                compiled.run(ins, outs, sig)
                val firstOut = outs.values.first().readFloat()
                val finite = firstOut.count { it.isFinite() }
                check(firstOut.isNotEmpty() && finite == firstOut.size) {
                  "Non-finite output on sig=$sig ($finite/${firstOut.size})"
                }
                sigSummaries += "$sig:finite=$finite/${firstOut.size}"
              } finally {
                ins.values.forEach { runCatching { it.close() } }
                outs.values.forEach { runCatching { it.close() } }
              }
            }
          }
          val runMs = System.currentTimeMillis() - tRun0
          val detail = sigSummaries.joinToString(", ")
          println("[PASS $modelNum/11] ${file.name} load=${loadMs}ms run=${runMs}ms ($detail)")
          results += ModelCheckResult(modelNum, file.name, true, loadMs, runMs, detail)
        } catch (t: Throwable) {
          val elapsed = System.currentTimeMillis() - t0
          val err = "${t.javaClass.simpleName}: ${t.message}"
          println("[FAIL $modelNum/11] ${file.name} after ${elapsed}ms -> $err")
          results += ModelCheckResult(modelNum, file.name, false, elapsed, 0L, err)
        } finally {
          runCatching { compiled?.close() }
        }
      }
    } finally {
      runCatching { env.close() }
    }

    // Model 11/11: Gemma 4 E2B IT .litertlm on Backend.NPU
    val llmFile = File(modelsRoot, "text-llm/gemma-4-E2B-it_MediaTek_MT6991.litertlm")
    if (!llmFile.isFile || llmFile.length() <= 0L) {
      val msg = "MISSING on disk: ${llmFile.absolutePath}"
      println("[FAIL 11/11] ${llmFile.name} -> $msg")
      results += ModelCheckResult(11, llmFile.name, false, 0L, 0L, msg)
    } else {
      val t0 = System.currentTimeMillis()
      var engine: Engine? = null
      try {
        engine = Engine(
          EngineConfig(
            modelPath = llmFile.absolutePath,
            backend = Backend.NPU(nativeLibraryDir = libDir),
            cacheDir = cacheRoot.absolutePath,
          ),
        )
        engine.initialize()
        val initMs = System.currentTimeMillis() - t0
        val conv = engine.createConversation(
          ConversationConfig(
            systemInstruction = Contents.of("You are a concise broadcast news assistant."),
            samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.2),
          ),
        )
        try {
          val tGen = System.currentTimeMillis()
          val msg = conv.sendMessage(Contents.of("Name two clean energy sources in one short sentence."))
          val genMs = System.currentTimeMillis() - tGen
          val text = msg.toString().trim()
          check(text.isNotBlank()) { "Empty NPU generation output" }
          println("[PASS 11/11] ${llmFile.name} load=${initMs}ms run=${genMs}ms text=\"$text\"")
          results += ModelCheckResult(11, llmFile.name, true, initMs, genMs, text)
        } finally {
          runCatching { conv.close() }
        }
      } catch (t: Throwable) {
        val elapsed = System.currentTimeMillis() - t0
        val err = "${t.javaClass.simpleName}: ${t.message}"
        println("[FAIL 11/11] ${llmFile.name} after ${elapsed}ms -> $err")
        results += ModelCheckResult(11, llmFile.name, false, elapsed, 0L, err)
      } finally {
        runCatching { engine?.close() }
      }
    }

    val passedCount = results.count { it.passed }
    println("=== SUMMARY: $passedCount/${results.size} MT6991 MODELS PASSED ON HARDWARE NPU ===")
    results.forEach { r ->
      println("  [${if (r.passed) "PASS" else "FAIL"}] #${r.index} ${r.fileName} (load=${r.loadMs}ms, run=${r.runMs}ms) -> ${r.detail}")
    }
    return results
  }

  private fun writeSafeInput(buf: TensorBuffer) {
    val floatAttempt = runCatching {
      val sz = buf.readFloat().size
      buf.writeFloat(FloatArray(sz) { 0.05f })
    }
    if (floatAttempt.isFailure) {
      runCatching {
        val sz = buf.readInt().size
        buf.writeInt(IntArray(sz) { 0 })
      }
    }
  }

  private fun writeSafeNamedInput(name: String, buf: TensorBuffer) {
    if (name == "mask") {
      val sz = buf.readFloat().size
      buf.writeFloat(FloatArray(sz) { if (it < 100) 1f else 0f })
      return
    }
    writeSafeInput(buf)
  }

  @JvmStatic
  fun main(args: Array<String>) {
    val rawLibDir = args.getOrNull(0) ?: "/data/local/tmp/clipstudio/lib64"
    val modelsRoot = args.getOrNull(1) ?: "/data/local/tmp/clipstudio/models"
    val cacheDir = File("/data/local/tmp/clipstudio/cache")
    val results = runAllMt6991Checks(rawLibDir, modelsRoot, cacheDir)
    if (results.any { !it.passed }) {
      kotlin.system.exitProcess(2)
    }
  }
}
