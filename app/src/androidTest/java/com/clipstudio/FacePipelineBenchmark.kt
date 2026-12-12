package com.clipstudio

import android.net.Uri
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
        source.first.recycle()
        Log.i("AcquisitionProbe", "Photo through enrollment ${SystemClock.elapsedRealtime() - start} ms")
        val voice = PcmAudioResampler.parsePcm16MonoWav(wav)
        val input = File(scratch, "probe.wav")
        val length = voice.sampleRateHz * 480 / 1000
        val begin = (voice.samples.size - length) / 2
        PcmAudioResampler.writePcm16MonoWav(input, voice.sampleRateHz, voice.samples.copyOfRange(begin, begin + length))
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
