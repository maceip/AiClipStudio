package com.clipstudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.media.avatar.AvatarFrameSegment
import com.clipstudio.core.media.avatar.AvatarFrameTrack
import com.clipstudio.core.media.transformer.ClipTransformerEngine
import com.clipstudio.core.media.transformer.StudioAudioSegmentKind
import com.clipstudio.core.media.transformer.StudioCompositionExportRequest
import com.clipstudio.core.media.transformer.StudioFrameCanvasGenerator
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Iteration test for the MediaTek Annex-B muxer fix: rebuilds the exact buttered-toast studio
 * composition from artifacts ALREADY PRODUCED on this device by the full pipeline run (real
 * cloned-voice beat WAVs in files/tts + real NPU-rendered talking-head frames in
 * cache/toast_proof_work) and re-runs only the Media3 export stage. No synthesis or rendering
 * is redone here; nothing is simulated.
 */
@RunWith(AndroidJUnit4::class)
class RyanToastMuxOnlyLiveTest {

  private data class BeatSpec(val role: BeatRole, val headline: String, val narration: String, val visualCue: String)

  private val scriptBeats = listOf(
    BeatSpec(BeatRole.HOOK, "Five-Second Rule Fails",
      "Buttered toast falls down. Carpet lint sticks to the jam. Five-second rule fails.",
      "Breaking news desk opening card."),
    BeatSpec(BeatRole.CONTEXT, "Sourdough Hits Kitchen Floor",
      "Good evening. I'm at the desk with breaking developments from a kitchen floor just moments ago, where an unattended slice of sourdough slipped past the counter's edge at roughly 8:14 PM.",
      "Anchor reporting from kitchen desk."),
    BeatSpec(BeatRole.PROOF, "Full Raspberry Contact Confirmed",
      "Initial projections from hungry bystanders gave the breakfast item a fifty-fifty chance of landing crust-side down. Those hopes ended upon impact. Forensic examination of the rug confirms full raspberry-preserve contact with high-pile synthetic fibers, along with trace amounts of Tuesday's vacuum debris.",
      "Forensic rug report graphic."),
    BeatSpec(BeatRole.TAKEAWAY, "Toast Declared a Total Loss",
      "Household leadership briefly invoked the informal five-second statute in an attempt to salvage the meal. Independent observers on the scene, however, immediately overruled the claim, citing visible stray hairs already embedded in the butter layer at the two-second mark. The toast has been declared a total loss and transferred to the compost bin. We will bring you updates from the toaster as the second slice goes down.",
      "Anchor closing update from the toaster."),
  )

  @Test
  fun muxExportedMp4FromRealOnDeviceArtifacts() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val clipId = "clip_buttered_toast_proof"
    val workDir = File(context.cacheDir, "toast_proof_work")
    val outExtDir = File(context.getExternalFilesDir(null), "toast_proof").apply { mkdirs() }
    val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
    val outputMp4 = File(exportsDir, "buttered_toast_talking_head.mp4")
    val fps = 25

    // 1. Locate the newest real synthesized beat WAVs (produced by Ming-3.0 on this device)
    val ttsDir = File(context.filesDir, "tts")
    val voicedBeats = scriptBeats.mapIndexed { idx, spec ->
      val wav = ttsDir.listFiles { f ->
        f.name.startsWith("neural_${clipId}__proof_${idx + 1}_") && f.name.endsWith(".wav")
      }?.maxByOrNull { it.lastModified() }
      require(wav != null && wav.isFile && wav.length() > 44_100L) { "Missing real synthesized wav for beat ${idx + 1}" }
      val durationMs = wavDurationMs(wav)
      Log.i(TAG, "Beat ${idx + 1} real wav: ${wav.name} dur=${durationMs}ms bytes=${wav.length()}")
      StoryBeat(
        id = "beat_${clipId}_${idx + 1}",
        clipId = clipId,
        orderIndex = idx,
        role = spec.role,
        headline = spec.headline,
        narration = spec.narration,
        visualCue = spec.visualCue,
        durationMs = (durationMs + 350L).coerceAtLeast(1_500L),
        voiceoverPath = wav.absolutePath,
      )
    }

    // 2. Real rendered frame lists per beat
    val beatFrames = voicedBeats.indices.map { idx ->
      val dir = File(workDir, "frames_beat_${idx + 1}")
      require(dir.isDirectory) { "Missing rendered frame dir for beat ${idx + 1}" }
      val frames = dir.listFiles { f -> f.name.endsWith(".jpg") || f.name.endsWith(".png") }
        ?.sortedBy { it.name } ?: emptyList()
      require(frames.isNotEmpty()) { "Beat ${idx + 1} frame dir empty" }
      Log.i(TAG, "Beat ${idx + 1} real frames: ${frames.size}")
      frames
    }

    val totalDurationMs = voicedBeats.sumOf { it.durationMs }
    val clipProject = ClipProject(
      id = clipId,
      title = "Breaking: Buttered Toast Fails Five-Second Rule",
      ideaPrompt = "Buttered toast falls down on kitchen rug",
      deskTag = "BREAKING",
      status = ClipStatus.VOICED,
      beats = voicedBeats,
      trimRange = TrimRange(startMs = 0L, endMs = totalDurationMs),
      sourceVideoUri = null,
      voiceoverPath = voicedBeats.first().voiceoverPath,
      attachedOverlayIds = listOf("overlay-lower-third-breaking"),
      avatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
    )

    val plan = StudioFrameCanvasGenerator.buildCompositionPlan(
      clip = clipProject,
      resolution = ExportResolution.HD_1080_VERTICAL,
      frameRate = ExportFrameRate.FPS_30,
    )
    val stretches = plan.audioSegments.filter {
      it.kind == StudioAudioSegmentKind.VOICEOVER_WAV && !it.sourceAudioPath.isNullOrBlank()
    }
    require(stretches.size == 4) { "Expected 4 voiced stretches, got ${stretches.size}" }

    val segments = mutableListOf<AvatarFrameSegment>()
    stretches.forEachIndexed { idx, seg ->
      val frames = beatFrames[idx]
      val from = (seg.clipStartOffsetMs * fps / 1000L).toInt().coerceIn(0, frames.size)
      val to = ((seg.clipEndOffsetMs * fps + 999L) / 1000L).toInt().coerceIn(from, frames.size)
      segments += AvatarFrameSegment(startMs = seg.startMs, frameFiles = frames.subList(from, to))
    }
    val track = AvatarFrameTrack(fps = fps, segments = segments)

    // 3. Real export through the FIXED muxer path
    val portraitFile = File(File(context.filesDir, "enrollments/avatar/creator_default"), "cropped_256.png")
    val portraitBmp = requireNotNull(BitmapFactory.decodeFile(portraitFile.absolutePath))
    try {
      val transformer = ClipTransformerEngine(context)
      val exportStart = System.currentTimeMillis()
      val exported = withTimeout(300_000L) {
        transformer.exportStudioComposition(
          request = StudioCompositionExportRequest(
            clip = clipProject,
            resolution = ExportResolution.HD_1080_VERTICAL,
            frameRate = ExportFrameRate.FPS_30,
            outputFile = outputMp4,
            burnInLowerThird = true,
            applyStudioGrade = true,
            avatarPortraitBitmap = portraitBmp,
            avatarFrameTrack = track,
            autoCaptionsEnabled = true,
          ),
          onProgress = { pct -> if (pct % 20 == 0) Log.i(TAG, "Media3 export progress: $pct%") },
        )
      }
      Log.i(TAG, "Media3 export completed in ${System.currentTimeMillis() - exportStart}ms -> ${exported.absolutePath} (${exported.length()} bytes)")
      assertTrue("Exported MP4 missing or too small", exported.isFile && exported.length() > 500_000L)
    } finally {
      portraitBmp.recycle()
    }

    // 4. Verify tracks, duration, and lip motion inside the final MP4
    var hasVideo = false
    var hasAudio = false
    val extractor = MediaExtractor()
    try {
      extractor.setDataSource(outputMp4.absolutePath)
      for (i in 0 until extractor.trackCount) {
        val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
        if (mime.startsWith("video/")) hasVideo = true
        if (mime.startsWith("audio/")) hasAudio = true
      }
    } finally {
      extractor.release()
    }
    assertTrue("Final MP4 missing video track", hasVideo)
    assertTrue("Final MP4 missing audio track", hasAudio)

    val retriever = MediaMetadataRetriever()
    val proofPng = File(outExtDir, "buttered_toast_mp4_proof.png")
    val mp4DurationMs: Long
    val mp4MouthMad: Double
    try {
      retriever.setDataSource(outputMp4.absolutePath)
      mp4DurationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
      assertTrue("Final MP4 duration too short: ${mp4DurationMs}ms", mp4DurationMs >= 15_000L)
      val extractedFrames = (0 until 6).mapNotNull { i ->
        val tsUs = ((mp4DurationMs * (i + 1)) / 7) * 1_000L
        retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST)
      }
      assertTrue("Could not extract frames from final MP4", extractedFrames.size >= 4)
      val tileW = 270
      val tileH = 480
      val sheet = Bitmap.createBitmap(tileW * extractedFrames.size, tileH, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(sheet)
      extractedFrames.forEachIndexed { idx, frame ->
        val scaled = Bitmap.createScaledBitmap(frame, tileW, tileH, true)
        canvas.drawBitmap(scaled, (idx * tileW).toFloat(), 0f, null)
        scaled.recycle()
      }
      FileOutputStream(proofPng).use { sheet.compress(Bitmap.CompressFormat.PNG, 92, it) }
      sheet.recycle()
      mp4MouthMad = measureMp4PortraitRegionMad(extractedFrames)
      extractedFrames.forEach { it.recycle() }
    } finally {
      retriever.release()
    }

    val externalMp4 = File(outExtDir, "buttered_toast_talking_head.mp4")
    outputMp4.copyTo(externalMp4, overwrite = true)
    runCatching {
      com.clipstudio.core.media.export.ExportMediaActions.saveExportToGallery(
        context = context,
        file = outputMp4,
        displayName = "Buttered_Toast_Talking_Head.mp4",
      )
    }.onSuccess { res -> Log.i(TAG, "Saved to Gallery: ${res.getOrNull()}") }
    voicedBeats.forEachIndexed { idx, beat ->
      beat.voiceoverPath?.let { File(it).copyTo(File(outExtDir, "beat_${idx + 1}.wav"), overwrite = true) }
    }

    Log.i(TAG, "MUX PROOF COMPLETE: mp4=${externalMp4.absolutePath} bytes=${externalMp4.length()} durationMs=$mp4DurationMs mp4PortraitMAD=${"%.2f".format(mp4MouthMad)} proofPng=${proofPng.absolutePath}")
    assertTrue("Portrait area inside final MP4 did not animate (mp4PortraitMAD=$mp4MouthMad)", mp4MouthMad > 2.5)
  }

  private fun wavDurationMs(wav: File): Long {
    val d = wav.readBytes()
    require(d.size > 44 && d[0] == 'R'.code.toByte() && d[8] == 'W'.code.toByte()) { "Not a wav: ${wav.name}" }
    val rate = ByteBuffer.wrap(d, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
    var i = 12
    while (i + 8 <= d.size) {
      val sz = ByteBuffer.wrap(d, i + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
      if (d[i] == 'd'.code.toByte() && d[i + 1] == 'a'.code.toByte() && d[i + 2] == 't'.code.toByte() && d[i + 3] == 'a'.code.toByte()) {
        val bits = ByteBuffer.wrap(d, 34, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
        val channels = ByteBuffer.wrap(d, 22, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
        val frames = sz * 8L / (bits.toLong() * channels)
        return frames * 1000L / rate
      }
      i += 8 + sz + (sz and 1)
    }
    error("wav data chunk not found: ${wav.name}")
  }

  private fun measureMp4PortraitRegionMad(frames: List<Bitmap>): Double {
    if (frames.size < 2) return 0.0
    val first = frames.first()
    val w = first.width
    val h = first.height
    val x0 = (w * 0.28f).toInt()
    val x1 = (w * 0.72f).toInt()
    val y0 = (h * 0.18f).toInt()
    val y1 = (h * 0.48f).toInt()
    val roiW = (x1 - x0).coerceAtLeast(1)
    val roiH = (y1 - y0).coerceAtLeast(1)
    val basePx = IntArray(roiW * roiH)
    first.getPixels(basePx, 0, roiW, x0, y0, roiW, roiH)
    val curPx = IntArray(roiW * roiH)
    var maxMad = 0.0
    for (i in 1 until frames.size) {
      frames[i].getPixels(curPx, 0, roiW, x0, y0, roiW, roiH)
      var sum = 0L
      for (p in curPx.indices) {
        val a = basePx[p]
        val b = curPx[p]
        sum += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
      }
      val mad = sum.toDouble() / (curPx.size * 3.0)
      if (mad > maxMad) maxMad = mad
    }
    return maxMad
  }

  private companion object {
    const val TAG = "RyanToastMux"
  }
}
