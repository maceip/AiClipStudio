package com.clipstudio

import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.media.worker.RenderClipWorker
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.avatar.PortraitAcquisition
import com.clipstudio.core.ml.avatar.PortraitSource
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the local media without writing to an enrolled profile or sending media anywhere. */
@RunWith(AndroidJUnit4::class)
class AcquisitionLiveTest {
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  private val avatar = File(context.filesDir, "enrollments/avatar/creator_default")
  private fun selfie() = avatar.listFiles()?.firstOrNull { it.name.startsWith("selfie_") && it.extension == "jpg" }

  @Test fun checkLegacyMatch() {
    val png = File(avatar, "cropped_256.png")
    assumeTrue(png.isFile && selfie() != null)
    val crop = BitmapFactory.decodeFile(png.path)
    val recovered = PortraitAcquisition.recoverLegacy(context, avatar, crop)
    Log.i("AcquisitionProbe", "Legacy source match=${recovered != null} rect=${recovered?.second}")
    recovered?.first?.recycle()
    crop.recycle()
  }

  @Test fun photoAndPanRoundTrip() {
    val file = selfie()
    assumeTrue(file != null)
    val capture = PortraitAcquisition.read(context, Uri.fromFile(file!!))
    assertTrue(capture.crop.faceDetected)
    val scratch = kotlin.io.path.createTempDirectory(context.cacheDir.toPath(), "capture").toFile()
    try {
      val rect = Rect(capture.crop.cropRect)
      rect.offset(0, minOf(12, capture.source.height - rect.bottom))
      PortraitSource(capture.source, rect).persist(scratch)
      val result = requireNotNull(RenderClipWorker.loadFullResPasteBack(scratch))
      assertEquals(rect, result.second)
      assertEquals(capture.source.width, result.first.width)
      Log.i("AcquisitionProbe", "Source ${result.first.width}x${result.first.height} rect=$rect")
      result.first.recycle()
    } finally {
      scratch.deleteRecursively()
    }
  }

  @Test fun videoFaceSelection() {
    val file = File(context.filesDir, "exports/buttered_toast_talking_head.mp4")
    assumeTrue(file.isFile)
    val capture = PortraitAcquisition.read(context, Uri.fromFile(file), video = true)
    Log.i("AcquisitionProbe", "Video ${capture.source.width}x${capture.source.height} detected=${capture.crop.faceDetected}")
    assertTrue(capture.crop.faceDetected)
  }

  @Test fun voiceConditioning() {
    val file = File(context.filesDir, "enrollments/voice/creator_default/ref_44k.wav")
    assumeTrue(file.isFile)
    val wav = PcmAudioResampler.parsePcm16MonoWav(file)
    assertEquals(44100, wav.sampleRateHz)
    val prepared = MingVoiceEncoder.prepareReferenceWaveform(wav.samples)
    Log.i("AcquisitionProbe", "Voice samples ${wav.samples.size} -> ${prepared.size}, peak ${wav.samples.maxOf { kotlin.math.abs(it) }} -> ${prepared.maxOf { kotlin.math.abs(it) }}")
    assertTrue(prepared.size in MingVoiceEncoder.MIN_SAMPLES..MingVoiceEncoder.MAX_SAMPLES)
    assertTrue(prepared.all { it.isFinite() && kotlin.math.abs(it) <= 1 })
  }
}
