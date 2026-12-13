package com.clipstudio

import android.net.Uri
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.clipstudio.core.media.avatar.AvatarFrameTrack
import com.clipstudio.core.media.avatar.AvatarFrameSegment
import com.clipstudio.core.media.avatar.AvatarFrameSequenceOverlay
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadRenderer
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.avatar.TalkingHeadFrameTrackRenderer
import com.clipstudio.core.data.prefs.StudioPreferencesDataStore
import com.clipstudio.core.data.repository.CreatorCloneRepository
import com.clipstudio.core.media.avatar.VoicedStretch
import com.clipstudio.core.media.worker.RenderClipWorker
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.avatar.PortraitAcquisition
import com.clipstudio.core.ml.avatar.PortraitSource
import com.clipstudio.core.model.AvatarAccelerator
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in. Uses existing media and a unique disposable identity. Never updates creator defaults. */
@RunWith(AndroidJUnit4::class)
class FacePipelineBenchmark {
  @Test fun isolatedEnrollmentAndRepeatRender() {
    assumeTrue(InstrumentationRegistry.getArguments().getString("benchmarkFace") == "true")
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val app = context.applicationContext as ClipStudioApplication
    val profileId = "probe_${UUID.randomUUID()}"
    val avatarDir = File(context.filesDir, "enrollments/avatar")
    val photo = File(avatarDir, "creator_default").listFiles()?.firstOrNull { it.name.startsWith("selfie_") }
    val wav = File(context.filesDir, "enrollments/voice/creator_default/ref_44k.wav")
    assumeTrue(photo != null && wav.isFile)
    val scratch = File(context.cacheDir, profileId).apply { check(mkdir()) }
    val enrollment = File(avatarDir, profileId)
    val harness = LiteRtDittoAvatarHarness(context, app.harnessRegistry, app.memoryOrchestrator)
    try {
      runBlocking {
        val start = SystemClock.elapsedRealtime()
        val capture = PortraitAcquisition.read(context, Uri.fromFile(photo!!))
        assertTrue(capture.crop.faceDetected)
        harness.enrollCapture(
          capture.crop.bitmap256, profileId, AvatarAccelerator.GPU,
          PortraitSource(capture.source, capture.crop.cropRect),
        ).getOrThrow()
        val source = requireNotNull(RenderClipWorker.loadFullResPasteBack(enrollment))
        assertEquals(capture.crop.cropRect, source.second)
        val compare = InstrumentationRegistry.getArguments().getString("compareRate") == "true"
        Log.i("AcquisitionProbe", "Photo through enrollment ${SystemClock.elapsedRealtime() - start} ms")
        val voice = PcmAudioResampler.parsePcm16MonoWav(wav)
        val input = File(scratch, "probe.wav")
        val length = voice.sampleRateHz * (if (compare) 1000 else 480) / 1000
        val begin = (voice.samples.size - length) / 2
        PcmAudioResampler.writePcm16MonoWav(input, voice.sampleRateHz, voice.samples.copyOfRange(begin, begin + length))
        if (compare) {
          val registry = app.harnessRegistry
          val (portrait, rect) = source
          val results = listOf(false, true).map { half ->
            val renderer = TalkingHeadRenderer(context,
              resolveGraph = { registry.resolveDittoSubgraphFile(it) },
              resolveGenericGraph = { registry.resolveDittoSubgraphFile(it, allowSocAot = false) },
              socFamily = registry.detectDeviceSocFamily(), benchmarkHalfRate = half)
            val result = renderer.render(enrollment, input, File(scratch, "half$half"), seed = 7L) { _, _ -> }.getOrThrow()
            Log.i("AcquisitionProbe", "half=$half ms=${result.totalMillis} calls=${result.graphCalls} means=${result.graphMeanMillis}")
            assertEquals(25, result.frameFiles.size)
            val track = AvatarFrameTrack(25, listOf(AvatarFrameSegment(0, result.frameFiles)))
            val overlay = AvatarFrameSequenceOverlay(track, capture.crop.bitmap256, RectF(rect),
              portrait.width, portrait.height, isFullResPasteBack = true)
            val composite = portrait.copy(Bitmap.Config.ARGB_8888, true)
            Canvas(composite).drawBitmap(overlay.getBitmap(440000L), rect.left.toFloat(), rect.top.toFloat(), null)
            assertEquals(portrait.getPixel(0, 0), composite.getPixel(0, 0))
            composite.recycle()
            result.frameFiles
          }
          for (i in 0 until 25) {
            val images = results.map { BitmapFactory.decodeFile(it[i].path) }
            var difference = 0L
            for (y in 133 until 205) for (x in 76 until 180) {
              val a = images[0].getPixel(x,y)
              val b = images[1].getPixel(x,y)
              for (shift in 0..16 step 8) difference += kotlin.math.abs(((a shr shift) and 255) - ((b shr shift) and 255))
            }
            images.forEach { it.recycle() }
            Log.i("AcquisitionProbe", "lowerFace $i ${difference / (72.0 * 104 * 3)}")
          }
          portrait.recycle()
          return@runBlocking
        }
        source.first.recycle()
        val renderer = TalkingHeadFrameTrackRenderer(
          context, CreatorCloneRepository(StudioPreferencesDataStore(context), context),
          app.harnessRegistry, harness, app.audioGenEngine, app.memoryOrchestrator,
        )
        val batch = listOf(VoicedStretch(0, 0, input, 0, 480))
        val results = (1..2).map { pass ->
          val before = SystemClock.elapsedRealtime()
          val track = requireNotNull(renderer.render(profileId, batch, File(scratch, "pass$pass")) { _, _ -> })
          val frames = track.segments.single().frameFiles
          Log.i("AcquisitionProbe", "Render $pass ${frames.size} frames in ${SystemClock.elapsedRealtime() - before} ms")
          assertEquals(12, frames.size)
          frames
        }
        results.first().zip(results.last()).forEach { (a, b) -> assertArrayEquals(a.readBytes(), b.readBytes()) }
      }
    } finally {
      scratch.deleteRecursively()
      enrollment.deleteRecursively()
      File(context.cacheDir, "face_batches/${profileId.hashCode().toUInt()}").deleteRecursively()
    }
  }
}
