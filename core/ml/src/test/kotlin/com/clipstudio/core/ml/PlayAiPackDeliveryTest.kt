package com.clipstudio.core.ml

import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.PlayAiPackStatus
import com.google.android.play.core.aipacks.model.AiPackStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class PlayAiPackDeliveryTest {

  @Test
  fun `play ai pack names and status mapping cover all fast-follow states`() {
    assertEquals(
      listOf(
        "ai_pack_text_qwen3",
        "ai_pack_audio_ming_lm",
        "ai_pack_audio_ming_vocoder",
        "ai_pack_video_ditto",
      ),
      PlayAiPackDeliveryManager.ALL_PACK_NAMES,
    )
    assertEquals(PlayAiPackStatus.NOT_INSTALLED, PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.NOT_INSTALLED))
    assertEquals(PlayAiPackStatus.PENDING, PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.PENDING))
    assertEquals(PlayAiPackStatus.WAITING_FOR_WIFI, PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.WAITING_FOR_WIFI))
    assertEquals(
      PlayAiPackStatus.REQUIRES_USER_CONFIRMATION,
      PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.REQUIRES_USER_CONFIRMATION),
    )
    assertEquals(PlayAiPackStatus.DOWNLOADING, PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.DOWNLOADING))
    assertEquals(PlayAiPackStatus.TRANSFERRING, PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.TRANSFERRING))
    assertEquals(PlayAiPackStatus.COMPLETED, PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.COMPLETED))
    assertEquals(PlayAiPackStatus.FAILED, PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.FAILED))
    assertEquals(PlayAiPackStatus.CANCELED, PlayAiPackDeliveryManager.mapSdkStatus(AiPackStatus.CANCELED))
  }

  @Test
  fun `mergeDirectoriesZeroCopy combines split Ming packs without losing bytes`() {
    val sandbox = createTempDirectory("ming_merge_test").toFile()
    try {
      val lmDir = File(sandbox, "ai_pack_audio_ming_lm/audio-tts-ming").apply { mkdirs() }
      val vocDir = File(sandbox, "ai_pack_audio_ming_vocoder/audio-tts-ming").apply { mkdirs() }
      val mergedDir = File(sandbox, "files/models/audio-tts-ming")

      File(lmDir, "lm2_wfp16.tflite").writeText("lm2-weights")
      File(lmDir, "tokenizer.json").writeText("{}")
      File(vocDir, "flow_r4b_s10_wfp16.tflite").writeText("flow-weights")
      File(vocDir, "dec_c16_wfp16.tflite").writeText("dec-weights")

      assertTrue(PlayAiPackDeliveryManager.mergeDirectoriesZeroCopy(listOf(lmDir, vocDir), mergedDir))
      assertEquals("lm2-weights", File(mergedDir, "lm2_wfp16.tflite").readText())
      assertEquals("{}", File(mergedDir, "tokenizer.json").readText())
      assertEquals("flow-weights", File(mergedDir, "flow_r4b_s10_wfp16.tflite").readText())
      assertEquals("dec-weights", File(mergedDir, "dec_c16_wfp16.tflite").readText())

      // Simulate Play Store updating a pack directory and deleting the old versioned target:
      val oldLmFile = File(lmDir, "lm2_wfp16.tflite")
      val newLmDir = File(sandbox, "ai_pack_audio_ming_lm_v2/audio-tts-ming").apply { mkdirs() }
      File(newLmDir, "lm2_wfp16.tflite").writeText("lm2-weights-v2-updated")
      File(newLmDir, "tokenizer.json").writeText("[]")
      oldLmFile.delete()
      File(lmDir, "tokenizer.json").delete()

      assertTrue(PlayAiPackDeliveryManager.mergeDirectoriesZeroCopy(listOf(newLmDir, vocDir), mergedDir))
      assertEquals("lm2-weights-v2-updated", File(mergedDir, "lm2_wfp16.tflite").readText())
      assertEquals("[]", File(mergedDir, "tokenizer.json").readText())
    } finally {
      sandbox.deleteRecursively()
    }
  }

  @Test
  fun `ditto litert bundle exposes all six quantized subgraphs and hides raw source checkpoints`() {
    val bundles = ModelHarnessRegistry.allBundles()
    val dittoLitert = bundles.first { it.id == ModelHarnessRegistry.BUNDLE_DITTO_LITERT }
    assertTrue(dittoLitert.runnableOnDevice)
    assertEquals(DittoSubgraphSlot.entries.size, dittoLitert.files.size)
    assertEquals(1_235_746_848L, dittoLitert.defaultTotalBytes)

    val dittoSource = bundles.first { it.id == ModelHarnessRegistry.BUNDLE_DITTO_SOURCE }
    assertFalse(dittoSource.runnableOnDevice)
  }

  @Test
  fun `formatFriendlyPlayError strips raw -100 Play Store developer URL`() {
    val rawErr = IllegalStateException(
      "-100: Asset Pack Download Error(-100): Unknown error downloading an asset pack. " +
        "(https://developer.android.com/reference/com/google/android/play/core/assetpacks/model/AssetPackErrorCode.html#INTERNAL_ERROR)",
    )
    val sanitized = PlayAiPackDeliveryManager.formatFriendlyPlayError(rawErr)
    assertFalse(sanitized.contains("developer.android.com"))
    assertFalse(sanitized.contains("-100"))
    assertTrue(sanitized.contains("local", ignoreCase = true))
  }
}
