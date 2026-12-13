package com.clipstudio

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.clipstudio.core.media.avatar.AvatarFrameTrack
import com.clipstudio.core.media.avatar.AvatarFrameSegment
import com.clipstudio.core.media.avatar.AvatarFrameSequenceOverlay
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.media.worker.RenderClipWorker
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.SpeechIsolation
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.avatar.PortraitAcquisition
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.avatar.PortraitSource
import com.clipstudio.core.ml.avatar.MouthLimits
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

  @Test fun generatedShoulderBandDoesNotCoverTheOriginalPortrait() {
    val input = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    input.eraseColor(Color.WHITE)
    val file = File.createTempFile("band", ".png", context.cacheDir)
    val track = AvatarFrameTrack(25, listOf(AvatarFrameSegment(0, listOf(file))))
    val overlay = AvatarFrameSequenceOverlay(track, input, RectF(0f, 0f, 256f, 256f),
      256, 256, isFullResPasteBack = true)
    try {
      file.outputStream().use { check(input.compress(Bitmap.CompressFormat.PNG, 100, it)) }
      val frame = overlay.getBitmap(0)
      assertEquals(255, Color.alpha(frame.getPixel(128, 168)))
      for (x in 0 until 256) assertEquals(0, Color.alpha(frame.getPixel(x, 224)))
    } finally {
      overlay.release()
      input.recycle()
      file.delete()
    }
  }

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
    Log.i("AcquisitionProbe", "Face review ${capture.review}")
    assertNull(capture.review.problem)
    assertEquals(478 * 3, requireNotNull(capture.mapping).points.size)
    assertNull(capture.references)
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

  @Test fun levelsARealPortraitBeforeSavingItsCrop() {
    val original = selfie()
    assumeTrue(original != null)
    val source = PortraitAcquisition.read(context, Uri.fromFile(original!!)).source
    val tilted = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    Canvas(tilted).apply {
      rotate(10f, source.width / 2f, source.height / 2f)
      drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    val sample = File.createTempFile("roll-", ".png", context.cacheDir)
    try {
      sample.outputStream().use { check(tilted.compress(Bitmap.CompressFormat.PNG, 100, it)) }
      val corrected = PortraitAcquisition.read(context, Uri.fromFile(sample))
      assertNull(corrected.review.problem)
      assertTrue(kotlin.math.abs(requireNotNull(corrected.mapping).roll) < 3f)
      val approved = PortraitCropper.sampleFace(corrected.source, corrected.crop.cropRect)
      assertTrue(corrected.crop.bitmap256.sameAs(approved))
      approved.recycle()
      corrected.crop.bitmap256.recycle()
      corrected.source.recycle()
    } finally {
      sample.delete()
      tilted.recycle()
      source.recycle()
    }
  }

  @Test fun videoFaceSelection() {
    val exports = File(context.filesDir, "exports")
    val file = File(exports, "buttered_toast_talking_head.mp4").takeIf { it.isFile }
      ?: exports.listFiles()?.filter { it.extension == "mp4" }?.maxByOrNull { it.lastModified() }
    assumeTrue(file != null)
    val capture = PortraitAcquisition.read(context, Uri.fromFile(file!!), video = true)
    Log.i("AcquisitionProbe", "Video ${capture.source.width}x${capture.source.height} detected=${capture.crop.faceDetected}")
    assertTrue(capture.crop.faceDetected)
    Log.i("AcquisitionProbe", "Face review ${capture.review}")
    assertNull(capture.review.problem)
    val mesh = requireNotNull(capture.mapping)
    assertTrue(mesh.opening >= 0f && mesh.width > 0f)
    // A stored export exercises the file path only, not calibration against real speech.
    val refs = requireNotNull(capture.references)
    val scratch = kotlin.io.path.createTempDirectory(context.cacheDir.toPath(), "mouth-test").toFile()
    try {
      PortraitSource(capture.source, capture.crop.cropRect, refs).persist(scratch)
      val limits = MouthLimits.fromEnrollment(scratch)
      val (sx, sy) = limits.scaleFor(mesh)
      assertTrue(sx in 0f..1f && sy in 0f..1f)
      assertTrue(mesh.width * sx <= refs.maxWidth + 1e-6f)
      assertTrue(mesh.opening * sy <= refs.maxOpening + 1e-6f)
      val input = File(scratch, "open.png")
      val output = File(scratch, "comparison")
      limits.compare(context, listOf(input), output)
      assertEquals(256, BitmapFactory.decodeFile(File(output, input.name).path).width)
    } finally {
      scratch.deleteRecursively()
    }
  }

  @Test fun isolationLeavesOriginalRecordingIntact() {
    val file = File(context.filesDir, "enrollments/voice/creator_default/ref_44k.wav")
    assumeTrue(file.isFile)
    val original = file.readBytes()
    val wav = PcmAudioResampler.parsePcm16MonoWav(file)
    val isolated = SpeechIsolation.cleanTake(context, file)
    try {
      val result = PcmAudioResampler.parsePcm16MonoWav(isolated)
      assertEquals(16000, result.sampleRateHz)
      assertTrue(kotlin.math.abs(wav.durationMs - result.durationMs) <= 1)
      assertTrue(result.samples.any { kotlin.math.abs(it) > 0.005f })
      assertTrue(MingVoiceEncoder.prepareReference(result).isNotEmpty())
      assertArrayEquals(original, file.readBytes())
    } finally {
      isolated.delete()
    }
  }

  @Test fun voiceConditioning() {
    val file = File(context.filesDir, "enrollments/voice/creator_default/ref_44k.wav")
    assumeTrue(file.isFile)
    val wav = PcmAudioResampler.parsePcm16MonoWav(file)
    assertEquals(44100, wav.sampleRateHz)
    val review = com.clipstudio.core.ml.audio.VoiceTakeReview.inspect(wav)
    Log.i("AcquisitionProbe", "Audio review $review")
    assertNull(review.problem)
    val prepared = MingVoiceEncoder.prepareReferenceWaveform(wav.samples)
    Log.i("AcquisitionProbe", "Voice samples ${wav.samples.size} -> ${prepared.size}, peak ${wav.samples.maxOf { kotlin.math.abs(it) }} -> ${prepared.maxOf { kotlin.math.abs(it) }}")
    assertTrue(prepared.size in MingVoiceEncoder.MIN_SAMPLES..MingVoiceEncoder.MAX_SAMPLES)
    assertTrue(prepared.all { it.isFinite() && kotlin.math.abs(it) <= 1 })
  }

  @Test fun approvedCropAveragesFineDetailWithoutSamplingOutsideIt() {
    val input = Bitmap.createBitmap(1056, 1024, Bitmap.Config.ARGB_8888)
    input.eraseColor(Color.RED)
    val row = IntArray(1024) { if (it % 4 == 0) Color.WHITE else Color.BLACK }
    for (y in 0 until 1024) input.setPixels(row, 0, 1024, 16, y, 1024, 1)
    val face = PortraitCropper.sampleFace(input, Rect(16, 0, 1040, 1024))
    try {
      for (x in 0 until 256) {
        val p = face.getPixel(x, 128)
        assertTrue(Color.green(p) in 63..65)
        assertEquals(Color.green(p), Color.red(p))
      }
      assertFalse(input.isRecycled)
    } finally { face.recycle(); input.recycle() }
  }
}
