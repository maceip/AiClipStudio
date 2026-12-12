package com.clipstudio

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.harness.DeviceSocFamily
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.LiteRtLlmEngine
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmTokenEvent
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class SocNpuAotLiveTest {

  @Test
  fun socMatchedGemma4AotLoadsOnHardwareNpuAndStreamsCompletion(): Unit = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val libDir = File(context.applicationInfo.nativeLibraryDir)
    assertTrue(
      "Expected libLiteRtDispatch_MediaTek.so in ${libDir.absolutePath}",
      File(libDir, "libLiteRtDispatch_MediaTek.so").isFile,
    )
    assertTrue(
      "Expected libLiteRtDispatch_GoogleTensor.so in ${libDir.absolutePath}",
      File(libDir, "libLiteRtDispatch_GoogleTensor.so").isFile,
    )

    val registry = ModelHarnessRegistry(context)
    val soc = registry.detectDeviceSocFamily()
    val (expectedFileName, modelId, displayName) = when (soc) {
      DeviceSocFamily.TENSOR_G6 -> Triple(
        "gemma-4-E2B-it_Google_Tensor_G6.litertlm",
        ModelHarnessRegistry.BUNDLE_GEMMA_4_E2B_G6,
        "Gemma 4 E2B IT (Tensor G6 AOT)",
      )
      DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991 -> Triple(
        "gemma-4-E2B-it_MediaTek_MT6991.litertlm",
        ModelHarnessRegistry.BUNDLE_GEMMA_4_E2B_MT6991,
        "Gemma 4 E2B IT (Dimensity MT6991 AOT)",
      )
      DeviceSocFamily.GENERIC_ARM64 -> error("Expected Tensor G6 or MediaTek MT6991 hardware, got $soc")
    }

    val modelFile = registry.resolveSingleFileModel(expectedFileName)
    assertNotNull("Missing SoC AOT model $expectedFileName on $soc", modelFile)

    val engine = LiteRtLlmEngine(
      context = context,
      memoryOrchestrator = MemoryBudgetOrchestrator(),
      harnessRegistry = registry,
    )
    try {
      val t0 = System.currentTimeMillis()
      val loadRes = engine.loadModel(
        modelId = modelId,
        displayName = displayName,
        modelPath = modelFile!!.absolutePath,
        backend = LlmBackend.NPU,
      )
      assertTrue(
        "Failed loading $expectedFileName on $soc NPU: ${loadRes.exceptionOrNull()?.message}",
        loadRes.isSuccess,
      )
      val state = engine.state.value
      assertTrue(state.isReady)
      assertEquals(LlmBackend.NPU, state.backend)
      assertEquals(LlmEngineMode.LITERT_ON_DEVICE, state.mode)
      Log.i("SocNpuAotLiveTest", "Loaded $expectedFileName on $soc NPU in ${System.currentTimeMillis() - t0}ms")

      var completed: LlmTokenEvent.Completed? = null
      var failed: LlmTokenEvent.Failed? = null
      withTimeout(90_000L) {
        engine.streamCompletion(
          prompt = "Reply in one short sentence naming two clean energy sources.",
          systemInstruction = "You are a concise broadcast news assistant.",
        ).collect { ev ->
          when (ev) {
            is LlmTokenEvent.Delta -> Unit
            is LlmTokenEvent.Completed -> completed = ev
            is LlmTokenEvent.Failed -> failed = ev
          }
        }
      }
      assertNull("NPU completion failed on $soc: ${failed?.message}", failed)
      assertNotNull("Expected Completed event on $soc NPU", completed)
      assertTrue("Expected non-blank NPU output on $soc", completed!!.fullText.isNotBlank())
      Log.i(
        "SocNpuAotLiveTest",
        "NPU output on $soc (${completed!!.totalTokens} tokens): ${completed!!.fullText.take(180)}",
      )
    } finally {
      engine.unload()
    }
  }

  @Test
  fun mediatekMt6991DittoAotSubgraphsResolveAndExecuteOnHardware(): Unit = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    if (registry.detectDeviceSocFamily() != DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991) {
      return@runBlocking
    }

    for (slot in listOf(
      DittoSubgraphSlot.APPEARANCE_EXTRACTOR,
      DittoSubgraphSlot.MOTION_EXTRACTOR,
      DittoSubgraphSlot.LMDM_STEP,
      DittoSubgraphSlot.DECODER_STITCH,
    )) {
      val resolved = registry.resolveDittoSubgraphFile(slot)
      assertNotNull("Missing Ditto subgraph for $slot on MT6991", resolved)
      assertTrue(
        "Expected MediaTek_MT6991 AOT subgraph for $slot, got ${resolved!!.name}",
        resolved.name.contains("_MediaTek_MT6991.tflite"),
      )
    }

    val harness = LiteRtDittoAvatarHarness(context, registry, MemoryBudgetOrchestrator())
    val portrait = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
      eraseColor(Color.rgb(92, 112, 140))
    }
    try {
      val enrollRes = harness.enrollPortrait(portrait, "mt6991_npu_live", AvatarAccelerator.NPU)
      assertTrue("MT6991 Ditto enrollPortrait failed: ${enrollRes.exceptionOrNull()?.message}", enrollRes.isSuccess)
      val profile = enrollRes.getOrThrow()

      val loadRes = harness.loadRuntimeSubgraphs(AvatarAccelerator.NPU)
      assertTrue("MT6991 Ditto loadRuntimeSubgraphs failed: ${loadRes.exceptionOrNull()?.message}", loadRes.isSuccess)

      val statuses = harness.inspectSubgraphs().associateBy { it.slot }
      Log.i(
        "SocNpuAotLiveTest",
        "MT6991 Ditto runtime accelerators: " + statuses.entries.joinToString { "${it.key}=${it.value.activeAccelerator}" },
      )

      val pcm16k = FloatArray(PcmAudioResampler.HUBERT_WINDOW_SAMPLES) { i ->
        (0.35 * sin(2.0 * PI * 280.0 * i / 16_000.0)).toFloat()
      }
      val frameRes = harness.driveAudioWindow(pcm16k, profile)
      assertTrue("MT6991 Ditto driveAudioWindow failed: ${frameRes.exceptionOrNull()?.message}", frameRes.isSuccess)
      val bmp = frameRes.getOrThrow()
      assertEquals(256, bmp.width)
      assertEquals(256, bmp.height)
      bmp.recycle()
    } finally {
      portrait.recycle()
      harness.unloadRuntime()
    }
  }

  @Test
  fun allElevenMediaTekMt6991ModelsExecuteOnHardwareNpu() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    if (registry.detectDeviceSocFamily() != DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991) {
      return
    }
    val results = com.clipstudio.core.ml.harness.SocNpuSmokeRunner.runAllMt6991Checks(
      rawLibDir = context.applicationInfo.nativeLibraryDir,
      modelsRoot = registry.sideloadModelsRoot().absolutePath,
      cacheRoot = File(context.codeCacheDir, "mt6991_11_suite"),
    )
    assertEquals(11, results.size)
    val failures = results.filter { !it.passed }
    assertTrue(
      "MT6991 models failed hardware NPU check: " +
        failures.joinToString { "${it.fileName}: ${it.detail}" },
      failures.isEmpty(),
    )
  }
}
