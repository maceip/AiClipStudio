package com.clipstudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadFrameFormat
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadRenderer
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.ModelLifecycleStage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class VideoAvatarDittoLiveTest {

  @Test
  fun portraitCropperProduces256x256WithCenterUpperFallback() {
    val blankPortrait = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888).apply {
      eraseColor(Color.rgb(40, 48, 56))
    }
    val fallbackResult = PortraitCropper.cropPortraitWithMetadata(blankPortrait)
    assertFalse("Blank portrait should trigger center-upper fallback", fallbackResult.faceDetected)
    assertEquals(256, fallbackResult.bitmap256.width)
    assertEquals(256, fallbackResult.bitmap256.height)
    assertEquals(Bitmap.Config.ARGB_8888, fallbackResult.bitmap256.config)
    assertEquals(320, fallbackResult.cropRect.width())
    assertEquals(320, fallbackResult.cropRect.height())
    assertEquals(0, fallbackResult.cropRect.left)
    assertEquals(40, fallbackResult.cropRect.top)
    fallbackResult.bitmap256.recycle()
    blankPortrait.recycle()
  }

  @Test
  fun dittoSixSubgraphsEnrollLoadRuntimeDriveAudioWindowAndVerifyPss() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    val orchestrator = MemoryBudgetOrchestrator()
    val harness = LiteRtDittoAvatarHarness(context, registry, orchestrator)

    val statuses = harness.inspectSubgraphs()
    assertEquals(6, statuses.size)
    assertEquals(
      DittoSubgraphSlot.entries.toSet(),
      statuses.map { it.slot }.toSet(),
    )

    val missing = statuses.filterNot { it.presentOnDisk }.map { it.slot.fileName }
    Assume.assumeTrue(
      "Push all 6 Ditto .tflite subgraphs to ${registry.sideloadModelsRoot().absolutePath}/" +
        "${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}/ (missing: ${missing.joinToString()})",
      missing.isEmpty(),
    )

    val sideloadedPortrait = File("/data/local/tmp/clipstudio/test/portrait.png")
      .takeIf { it.isFile }
      ?.let { BitmapFactory.decodeFile(it.absolutePath) }
      ?: File(context.filesDir, "enrollments/avatar/creator_default/cropped_256.png")
        .takeIf { it.isFile }
        ?.let { BitmapFactory.decodeFile(it.absolutePath) }
    Assume.assumeTrue("Push portrait.png or enroll a real portrait in creator_default first", sideloadedPortrait != null)
    val samplePortrait = sideloadedPortrait!!
    val cropped = PortraitCropper.cropPortraitWithMetadata(samplePortrait).bitmap256
    samplePortrait.recycle()

    val wavFile = File(context.cacheDir, "ditto_live_test_voice.wav")
    try {
      // Phase 1: Enrollment -> creates f_ref.bin / m_ref.bin, then strictly closes enrollment graphs
      val enrollResult = harness.enrollPortrait(
        croppedPortraitRgba256 = cropped,
        profileId = "ditto_live_test_profile",
        accelerator = AvatarAccelerator.GPU,
      )
      assertTrue(
        "enrollPortrait failed: ${enrollResult.exceptionOrNull()?.message}",
        enrollResult.isSuccess,
      )
      val profile = enrollResult.getOrThrow()
      assertTrue("f_ref.bin missing at ${profile.fRefPath}", File(profile.fRefPath).isFile && File(profile.fRefPath).length() > 0L)
      assertTrue("m_ref.bin missing at ${profile.mRefPath}", File(profile.mRefPath).isFile && File(profile.mRefPath).length() > 0L)
      assertFalse(
        "Enrollment subgraphs MUST be closed after enrollPortrait()",
        harness.state.value.isEnrollmentLoaded,
      )

      // Phase 2: Load Runtime subgraphs (HuBERT CPU XNNPACK; LMDM/Warp/Decoder GPU with CPU fallback)
      val loadResult = harness.loadRuntimeSubgraphs(AvatarAccelerator.GPU)
      assertTrue(
        "loadRuntimeSubgraphs failed: ${loadResult.exceptionOrNull()?.message}",
        loadResult.isSuccess,
      )
      assertTrue(harness.state.value.isRuntimeLoaded)

      val loadedStatuses = harness.inspectSubgraphs().associateBy { it.slot }
      assertFalse(loadedStatuses.getValue(DittoSubgraphSlot.APPEARANCE_EXTRACTOR).loaded)
      assertFalse(loadedStatuses.getValue(DittoSubgraphSlot.MOTION_EXTRACTOR).loaded)
      for (slot in DittoSubgraphSlot.entries.filter { it.stage == ModelLifecycleStage.RUNTIME }) {
        assertTrue("Runtime subgraph ${slot.fileName} not loaded", loadedStatuses.getValue(slot).loaded)
      }
      assertEquals(
        "HuBERT streaming must stay on CPU XNNPACK",
        AvatarAccelerator.CPU,
        loadedStatuses.getValue(DittoSubgraphSlot.HUBERT_STREAMING).activeAccelerator,
      )
      for (gpuSlot in listOf(
        DittoSubgraphSlot.LMDM_STEP,
        DittoSubgraphSlot.WARP_NETWORK,
        DittoSubgraphSlot.DECODER_STITCH,
      )) {
        val activeAccel = loadedStatuses.getValue(gpuSlot).activeAccelerator
        assertTrue(
          "${gpuSlot.fileName} resolved to unexpected accelerator $activeAccel",
          activeAccel == AvatarAccelerator.NPU ||
            activeAccel == AvatarAccelerator.GPU ||
            activeAccel == AvatarAccelerator.CPU,
        )
      }

      // Phase 3: Resample 1.0s 44.1kHz WAV -> 16kHz HuBERT [6400] windows and drive 256x256 Bitmaps
      val sampleRate = 44_100
      val pcm44k = FloatArray(sampleRate) { i ->
        (0.45 * sin(2.0 * PI * 320.0 * i / sampleRate)).toFloat()
      }
      PcmAudioResampler.writePcm16MonoWav(wavFile, sampleRate, pcm44k)
      val windows = PcmAudioResampler.wavToHubertWindows(wavFile)
      assertTrue("Expected at least 2 HuBERT 6400-sample windows", windows.size >= 2)

      val frame1Res = harness.driveAudioWindow(windows[0], profile)
      assertTrue("driveAudioWindow[0] failed: ${frame1Res.exceptionOrNull()?.message}", frame1Res.isSuccess)
      val frame1Bmp = frame1Res.getOrThrow()
      val frame1Ms = harness.state.value.lastFrameTimeMs
      assertEquals(256, frame1Bmp.width)
      assertEquals(256, frame1Bmp.height)
      assertTrue("Expected positive frame inference latency", frame1Ms > 0f)

      val frame2Res = harness.driveAudioWindow(windows[1], profile)
      assertTrue("driveAudioWindow[1] failed: ${frame2Res.exceptionOrNull()?.message}", frame2Res.isSuccess)
      val frame2Bmp = frame2Res.getOrThrow()
      val frame2Ms = harness.state.value.lastFrameTimeMs
      assertEquals(256, frame2Bmp.width)
      assertEquals(256, frame2Bmp.height)
      assertTrue("Expected positive cached frame inference latency", frame2Ms > 0f)

      // Verify driven bitmap contains non-uniform rendered pixel data
      val pixels = IntArray(256 * 256)
      frame2Bmp.getPixels(pixels, 0, 256, 0, 0, 256, 256)
      assertTrue("Driven 256x256 output should not be a single constant pixel", pixels.distinct().size > 16)
      frame1Bmp.recycle()
      frame2Bmp.recycle()

      // Phase 4: Memory footprint PSS check via Debug.MemoryInfo + clean unload
      val memInfo = Debug.MemoryInfo()
      Debug.getMemoryInfo(memInfo)
      assertTrue("Expected positive totalPss from Debug.MemoryInfo", memInfo.totalPss > 0)
      // Stay safely under 8 GiB process ceiling on 12 GB unified RAM Tensor G6 devices
      assertTrue(
        "Process PSS unexpectedly high: ${memInfo.totalPss} KB",
        memInfo.totalPss < 8 * 1024 * 1024,
      )

      harness.unloadRuntime()
      assertFalse(harness.state.value.isRuntimeLoaded)
    } finally {
      cropped.recycle()
      wavFile.delete()
      runCatching { harness.unloadRuntime() }
      File(context.filesDir, "enrollments/avatar/ditto_live_test_profile").deleteRecursively()
    }
  }

  @Test
  fun talkingHeadRendererProducesMeasurableMouthMotionOnRealSpeech() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val registry = ModelHarnessRegistry(context)
    val missing = DittoSubgraphSlot.entries.filter { registry.resolveDittoSubgraphFile(it) == null }
    Assume.assumeTrue("Ditto subgraphs missing: ${missing.map { it.fileName }}", missing.isEmpty())

    val creatorDir = File(context.filesDir, "enrollments/avatar/creator_default")
    Assume.assumeTrue("Enroll a real face in creator_default first", File(creatorDir, "cropped_256.png").isFile)

    val realSpeechWav = File(context.filesDir, "tts")
      .listFiles { f -> f.isFile && f.name.endsWith(".wav") && f.length() > 44_100L }
      ?.maxByOrNull { it.lastModified() }
    val testWav = realSpeechWav ?: File(context.cacheDir, "talkinghead_speech_test.wav").also { out ->
      val sr = 16_000
      val samples = FloatArray(sr * 2) { i ->
        val t = i.toDouble() / sr
        val env = (0.5 * (1.0 - kotlin.math.cos(2.0 * PI * 3.0 * t))).coerceAtLeast(0.0)
        (env * (0.4 * sin(2.0 * PI * 220.0 * t) + 0.25 * sin(2.0 * PI * 660.0 * t) + 0.15 * sin(2.0 * PI * 1100.0 * t))).toFloat()
      }
      PcmAudioResampler.writePcm16MonoWav(out, sr, samples)
    }

    val outDir = File(context.cacheDir, "talkinghead_motion_proof")
    val renderer = TalkingHeadRenderer(context, registry)
    val rendered = renderer.render(
      profileDir = creatorDir,
      speechWav = testWav,
      outDir = outDir,
      samplingSteps = 20,
      frameFormat = TalkingHeadFrameFormat.JPEG,
      seed = 42L,
      onProgress = { _, _ -> },
    ).getOrThrow()

    assertEquals(25, rendered.fps)
    assertTrue("Expected at least 25 rendered frames, got ${rendered.frameFiles.size}", rendered.frameFiles.size >= 25)

    // Measure actual pixel movement in the mouth ROI (x: 30%..70%, y: 55%..85%) across frames
    val baseBmp = requireNotNull(BitmapFactory.decodeFile(rendered.frameFiles.first().absolutePath))
    val w = baseBmp.width
    val h = baseBmp.height
    val x0 = (w * 0.30f).toInt()
    val x1 = (w * 0.70f).toInt()
    val y0 = (h * 0.55f).toInt()
    val y1 = (h * 0.85f).toInt()
    val roiW = x1 - x0
    val roiH = y1 - y0
    val basePixels = IntArray(roiW * roiH)
    baseBmp.getPixels(basePixels, 0, roiW, x0, y0, roiW, roiH)

    var maxMouthMad = 0.0
    var maxMadFrameIdx = 0
    val curPixels = IntArray(roiW * roiH)
    val sampleStep = (rendered.frameFiles.size / 25).coerceAtLeast(1)
    for (idx in sampleStep until rendered.frameFiles.size step sampleStep) {
      val bmp = requireNotNull(BitmapFactory.decodeFile(rendered.frameFiles[idx].absolutePath))
      bmp.getPixels(curPixels, 0, roiW, x0, y0, roiW, roiH)
      bmp.recycle()
      var sumAbs = 0L
      for (i in curPixels.indices) {
        val a = basePixels[i]
        val b = curPixels[i]
        sumAbs += abs(Color.red(a) - Color.red(b)) +
          abs(Color.green(a) - Color.green(b)) +
          abs(Color.blue(a) - Color.blue(b))
      }
      val mad = sumAbs.toDouble() / (curPixels.size * 3.0)
      if (mad > maxMouthMad) {
        maxMouthMad = mad
        maxMadFrameIdx = idx
      }
    }
    baseBmp.recycle()

    // Save 5-frame horizontal contact sheet for visual verification
    val pickIndices = listOf(
      0,
      maxMadFrameIdx.coerceIn(0, rendered.frameFiles.lastIndex),
      (rendered.frameFiles.size * 2 / 5).coerceIn(0, rendered.frameFiles.lastIndex),
      (rendered.frameFiles.size * 3 / 5).coerceIn(0, rendered.frameFiles.lastIndex),
      (rendered.frameFiles.size * 4 / 5).coerceIn(0, rendered.frameFiles.lastIndex),
    )
    val sheet = Bitmap.createBitmap(256 * pickIndices.size, 256, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(sheet)
    pickIndices.forEachIndexed { pos, fIdx ->
      BitmapFactory.decodeFile(rendered.frameFiles[fIdx].absolutePath)?.let { frame ->
        canvas.drawBitmap(frame, (pos * 256).toFloat(), 0f, null)
        frame.recycle()
      }
    }
    val proofFile = File(context.filesDir, "talkinghead_proof.png")
    FileOutputStream(proofFile).use { sheet.compress(Bitmap.CompressFormat.PNG, 95, it) }
    sheet.recycle()

    android.util.Log.i(
      "TalkingHeadProof",
      "frames=${rendered.frameFiles.size} wav=${testWav.name} maxMouthMad=$maxMouthMad peakFrame=$maxMadFrameIdx ms=${rendered.totalMillis} accel=${rendered.graphAccelerators}",
    )
    assertTrue(
      "Lips did not move meaningfully in mouth ROI! maxMouthMad=$maxMouthMad (expected > 3.5)",
      maxMouthMad > 3.5,
    )
  }
}
