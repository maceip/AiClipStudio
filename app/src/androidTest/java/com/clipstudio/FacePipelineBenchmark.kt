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
import android.os.PowerManager
import android.os.Build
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
import com.clipstudio.core.ml.avatar.MouthLimits
import com.clipstudio.core.ml.avatar.PortraitAcquisition
import com.clipstudio.core.ml.avatar.PortraitSource
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadFrameFormat
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadSourceOrigin
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.DittoSubgraphSlot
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
  /** Opt-in only. Use a retained proof made with the same person as the speaking enrollment. */
  @Test fun calibratedComparison() {
    val args = InstrumentationRegistry.getArguments()
    assumeTrue(args.getString("benchmarkFace") == "true" && args.containsKey("calibrateProof"))
    val app = InstrumentationRegistry.getInstrumentation().targetContext
    val proof = requireNotNull(args.getString("calibrateProof"))
    require(proof.matches(Regex("[A-Za-z0-9_-]+")))
    val root = File(app.cacheDir, proof)
    val profile = File(app.filesDir, "enrollments/avatar/creator_default")
    val portrait = File(root, "cropped_256.png")
    check(portrait.readBytes().contentEquals(File(profile, portrait.name).readBytes())) {
      "Use a proof rendered from the speaking enrollment."
    }
    val limits = MouthLimits.fromEnrollment(profile)
    val frames = File(root, "native").listFiles { file -> file.extension == "png" }.orEmpty().sortedBy { it.name }
    val destination = File(root, "calibrated")
    limits.compare(app, frames, destination)
    assertEquals(frames.size, destination.listFiles().orEmpty().size)
  }

  /** Explicit opt-in: keeps the real inputs and comparison frames in private cache for review. */
  @Test fun retainedComparison() {
    val args = InstrumentationRegistry.getArguments()
    assumeTrue(args.getString("benchmarkFace") == "true" && args.containsKey("proofName"))
    val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ClipStudioApplication
    val registry = app.harnessRegistry
    fun name(key: String): String = requireNotNull(args.getString(key)).also {
      require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]*")))
    }
    val modes = name("modes").split(".")
    require(modes.distinct() == modes && modes.all { it in setOf("base", "native", "half", "split", "source") })
    val seconds = name("seconds").toInt().also { require(it in 1..5) }
    val photo = File(app.filesDir, "enrollments/avatar/creator_default/${name("photoFile")}")
    val wav = File(app.filesDir, "enrollments/voice/creator_default/${name("voiceFile")}")
    val candidate = File(app.cacheDir, "${name("candidateDir")}/decoder512.tflite")
    if (modes.any { it != "base" }) check(candidate.isFile)
    val proof = File(app.cacheDir, name("proofName")).apply { check(mkdir()) }
    val voice = PcmAudioResampler.parsePcm16MonoWav(wav)
    val length = voice.sampleRateHz * seconds
    require(length <= voice.samples.size)
    val begin = (voice.samples.size - length) / 2
    val input = File(proof, "speech.wav")
    PcmAudioResampler.writePcm16MonoWav(input, voice.sampleRateHz, voice.samples.copyOfRange(begin, begin + length))
    val id = "probe_${UUID.randomUUID()}"
    val dir = File(app.filesDir, "enrollments/avatar/$id")
    val power = app.getSystemService(PowerManager::class.java)
    fun thermal() = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else null
    fun record(line: String) {
      Log.i("AcquisitionProbe", line)
      File(proof, "metrics.txt").appendText("$line\n")
    }
    val harness = LiteRtDittoAvatarHarness(app, registry, app.memoryOrchestrator)
    try {
      runBlocking {
        val start = SystemClock.elapsedRealtime()
        val capture = PortraitAcquisition.read(app, Uri.fromFile(photo))
        assertNull(capture.review.problem)
        harness.enrollCapture(capture.crop.bitmap256, id, AvatarAccelerator.GPU,
          PortraitSource(capture.source, capture.crop.cropRect)).getOrThrow()
        val (portrait, rect) = requireNotNull(RenderClipWorker.loadFullResPasteBack(dir))
        assertEquals(capture.crop.cropRect, rect)
        record("enrollMs=${SystemClock.elapsedRealtime() - start} size=${portrait.width}x${portrait.height} rect=$rect")
        capture.source.recycle()
        for (file in listOf("cropped_256.png", "source_portrait.jpg", "crop_rect.txt")) {
          File(dir, file).copyTo(File(proof, file))
        }
        for (mode in modes) {
          val native = mode != "base"
          val half = mode == "half"
          val renderer = TalkingHeadRenderer(app,
            resolveGraph = { slot ->
              if (native && slot == DittoSubgraphSlot.DECODER_STITCH) candidate
              else registry.resolveDittoSubgraphFile(slot)
            },
            resolveGenericGraph = { registry.resolveDittoSubgraphFile(it, allowSocAot = false) },
            socFamily = registry.detectDeviceSocFamily(), benchmarkHalfRate = half,
            benchmarkNativeDecoder = native,
            benchmarkSourceGeometry = mode == "source",
            benchmarkWarpDir = if (mode == "split") File(app.cacheDir, name("splitDir")) else null)
          val initial = thermal()
          val before = SystemClock.elapsedRealtime()
          var firstMs: Long? = null
          val result = renderer.render(dir, input, File(proof, mode),
            frameFormat = TalkingHeadFrameFormat.PNG, seed = 7L) { done, _ ->
            if (done == 1) firstMs = SystemClock.elapsedRealtime() - before
          }.getOrThrow()
          record("$mode ms=${result.totalMillis} firstMs=$firstMs thermal=$initial->${thermal()} " +
            "calls=${result.graphCalls} meanMs=${result.graphMeanMillis} routing=${result.graphAccelerators}")
          assertEquals(TalkingHeadSourceOrigin.ENROLLED_FILES, result.sourceOrigin)
          assertEquals(25, result.fps)
          assertEquals(seconds * 25, result.frameFiles.size)
          val calls = if (half) result.frameFiles.size / 2 + 1 else result.frameFiles.size
          val warpNames = if (mode == "split") listOf("front.tflite", "tiled.tflite", "back.tflite") else listOf(DittoSubgraphSlot.WARP_NETWORK.fileName)
          for (graph in warpNames + DittoSubgraphSlot.DECODER_STITCH.fileName) assertEquals(calls, result.graphCalls[graph])
          if (mode == "split") assertEquals(AvatarAccelerator.GPU, result.graphAccelerators["tiled.tflite"])
          val track = AvatarFrameTrack(25, listOf(AvatarFrameSegment(0, result.frameFiles)))
          val overlay = AvatarFrameSequenceOverlay(track, capture.crop.bitmap256, RectF(rect),
            portrait.width, portrait.height, isFullResPasteBack = true)
          val composites = File(proof, "$mode-composite").apply { check(mkdir()) }
          val composite = portrait.copy(Bitmap.Config.ARGB_8888, true)
          val canvas = Canvas(composite)
          var nanos = 0L
          try {
            for (i in result.frameFiles.indices) {
              val tick = System.nanoTime()
              canvas.drawBitmap(portrait, 0f, 0f, null)
              canvas.drawBitmap(overlay.getBitmap(i * 40000L), rect.left.toFloat(), rect.top.toFloat(), null)
              nanos += System.nanoTime() - tick
              assertEquals(portrait.getPixel(0, 0), composite.getPixel(0, 0))
              File(composites, "${i.toString().padStart(5, '0')}.jpg").outputStream().use {
                check(composite.compress(Bitmap.CompressFormat.JPEG, 96, it))
              }
            }
            record("$mode composeMs=${nanos / 1e6} frames=${result.frameFiles.size}")
          } finally {
            overlay.release()
            composite.recycle()
          }
        }
        portrait.recycle()
        capture.crop.bitmap256.recycle()
      }
    } finally {
      dir.deleteRecursively()
    }
  }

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
