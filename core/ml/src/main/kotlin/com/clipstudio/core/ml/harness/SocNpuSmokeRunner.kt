package com.clipstudio.core.ml.harness

import android.os.Build
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File

/**
 * Command-line hardware verification entry point executable via `/system/bin/app_process64`
 * (`CLASSPATH=/data/local/tmp/clipstudio/app-debug.apk app_process64 /system/bin com.clipstudio.core.ml.harness.SocNpuSmokeRunner`)
 * to validate AOT NPU `.litertlm` and `.tflite` execution on physical Tensor G6 and MediaTek MT6991 devices.
 */
object SocNpuSmokeRunner {

  @JvmStatic
  fun main(args: Array<String>) {
    val rawLibDir = args.getOrNull(0) ?: "/data/local/tmp/clipstudio/lib64"
    val modelsRoot = args.getOrNull(1) ?: "/data/local/tmp/clipstudio/models"
    val cacheDir = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val socFamily = ModelHarnessRegistry.classifyDeviceSoc(
      socManufacturer = Build.SOC_MANUFACTURER,
      socModel = Build.SOC_MODEL,
      hardware = Build.HARDWARE,
      board = Build.BOARD,
      device = Build.DEVICE,
    )
    val libDir = NpuDispatchDirectoryResolver.resolveFromLibDir(
      sourceLibDir = File(rawLibDir),
      stagingRoot = File(cacheDir, "npu_dispatch"),
      socFamily = socFamily,
    ) ?: rawLibDir

    println("=== SocNpuSmokeRunner ===")
    println("Device: model=${Build.MODEL} socManufacturer=${Build.SOC_MANUFACTURER} socModel=${Build.SOC_MODEL} board=${Build.BOARD} socFamily=$socFamily")
    println("NativeLibDir: $libDir")

    // 1. Verify AOT Ditto & Ming TFLite subgraphs on hardware NPU via LiteRT CompiledModel(Accelerator.NPU)
    val tfliteCandidates = listOf(
      File(modelsRoot, "ditto-talkinghead-litert-mt6991/appearance_extractor_MediaTek_MT6991.tflite"),
      File(modelsRoot, "ditto-talkinghead-litert-mt6991/motion_extractor_MediaTek_MT6991.tflite"),
      File(modelsRoot, "ditto-talkinghead-litert-mt6991/lmdm_step_MediaTek_MT6991.tflite"),
      File(modelsRoot, "ditto-talkinghead-litert-mt6991/decoder_stitch_MediaTek_MT6991.tflite"),
      File(modelsRoot, "audio-tts-ming-mt6991/spk_wav44k_fp32_MediaTek_MT6991.tflite"),
    ).filter { it.isFile && it.length() > 0L }
    if (tfliteCandidates.isNotEmpty()) {
      val env = Environment.create(
        mapOf(Environment.Option.DispatchLibraryDir to libDir),
      )
      println("Available LiteRT accelerators: ${env.getAvailableAccelerators()}")
      try {
        for (f in tfliteCandidates) {
          val name = f.name
          val t0 = System.currentTimeMillis()
          val opts = CompiledModel.Options(Accelerator.NPU).apply {
            cpuOptions = CompiledModel.CpuOptions(numThreads = 4, xnnPackFlags = 0x23, xnnPackWeightCachePath = null)
          }
          val compiled = CompiledModel.create(f.absolutePath, opts, env)
          val ins = compiled.createInputBuffers()
          val outs = compiled.createOutputBuffers()
          try {
            ins.forEach { buf ->
              val sz = buf.readFloat().size
              buf.writeFloat(FloatArray(sz) { 0.1f })
            }
            val tRun = System.currentTimeMillis()
            compiled.run(ins, outs)
            val firstOut = outs.first().readFloat()
            val finiteCount = firstOut.count { it.isFinite() }
            println(
              "[PASS NPU TFLITE] $name load=${tRun - t0}ms run=${System.currentTimeMillis() - tRun}ms " +
                "outLen=${firstOut.size} finite=$finiteCount/${firstOut.size}",
            )
            check(finiteCount == firstOut.size && firstOut.isNotEmpty()) {
              "Non-finite NPU output from $name"
            }
          } finally {
            ins.forEach { runCatching { it.close() } }
            outs.forEach { runCatching { it.close() } }
            runCatching { compiled.close() }
          }
        }
      } finally {
        runCatching { env.close() }
      }
    }

    // 2. Verify AOT Gemma 4 E2B IT .litertlm on hardware NPU via LiteRT-LM Backend.NPU
    val llmFile = listOf(
      File(modelsRoot, "text-llm/gemma-4-E2B-it_MediaTek_MT6991.litertlm"),
      File(modelsRoot, "text-llm/gemma-4-E2B-it_Google_Tensor_G6.litertlm"),
    ).firstOrNull { it.isFile && it.length() > 0L }

    check(llmFile != null) { "No AOT .litertlm found under $modelsRoot/text-llm/" }
    println("Initializing LiteRT-LM Backend.NPU for ${llmFile.name} (${llmFile.length()} bytes)...")
    val t0 = System.currentTimeMillis()
    val engine = Engine(
      EngineConfig(
        modelPath = llmFile.absolutePath,
        backend = Backend.NPU(nativeLibraryDir = libDir),
        cacheDir = cacheDir.absolutePath,
      ),
    )
    engine.initialize()
    val initMs = System.currentTimeMillis() - t0
    println("[PASS NPU LLM INIT] ${llmFile.name} initialized on Backend.NPU in ${initMs}ms")
    try {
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
        println("[PASS NPU LLM GEN] (${genMs}ms): $text")
        check(text.isNotBlank()) { "Empty NPU generation output" }
      } finally {
        runCatching { conv.close() }
      }
    } finally {
      runCatching { engine.close() }
    }
    println("ALL_SOC_NPU_CHECKS_PASSED")
  }
}
