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
import com.clipstudio.core.ml.audio.LiteRtAudioGenHarness
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadFrameFormat
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadRenderer
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Real on-device end-to-end proof test on physical hardware:
 * 1. Synthesizes Ryan's buttered-toast news broadcast using his enrolled Ming-3.0 cloned voice.
 * 2. Animates Ryan's enrolled avatar portrait at 25 fps via the 6-subgraph LiteRT Ditto TalkingHeadRenderer.
 * 3. Composites the talking-head video + cloned-voice audio + lower-third captions via Media3 into a real MP4.
 * 4. Verifies video track, audio track, duration, and measurable lip motion INSIDE the final exported MP4.
 */
@RunWith(AndroidJUnit4::class)
class RyanToastTalkingHeadProofTest {

  private data class ScriptBeatSpec(
    val role: BeatRole,
    val headline: String,
    val narration: String,
    val visualCue: String,
  )

  private val scriptBeats = listOf(
    ScriptBeatSpec(
      role = BeatRole.HOOK,
      headline = "Five-Second Rule Fails",
      narration = "Buttered toast falls down. Carpet lint sticks to the jam. Five-second rule fails.",
      visualCue = "Breaking news desk opening card.",
    ),
    ScriptBeatSpec(
      role = BeatRole.CONTEXT,
      headline = "Sourdough Hits Kitchen Floor",
      narration = "Good evening. I'm at the desk with breaking developments from a kitchen floor just moments ago, where an unattended slice of sourdough slipped past the counter's edge at roughly 8:14 PM.",
      visualCue = "Anchor reporting from kitchen desk.",
    ),
    ScriptBeatSpec(
      role = BeatRole.PROOF,
      headline = "Full Raspberry Contact Confirmed",
      narration = "Initial projections from hungry bystanders gave the breakfast item a fifty-fifty chance of landing crust-side down. Those hopes ended upon impact. Forensic examination of the rug confirms full raspberry-preserve contact with high-pile synthetic fibers, along with trace amounts of Tuesday's vacuum debris.",
      visualCue = "Forensic rug report graphic.",
    ),
    ScriptBeatSpec(
      role = BeatRole.TAKEAWAY,
      headline = "Toast Declared a Total Loss",
      narration = "Household leadership briefly invoked the informal five-second statute in an attempt to salvage the meal. Independent observers on the scene, however, immediately overruled the claim, citing visible stray hairs already embedded in the butter layer at the two-second mark. The toast has been declared a total loss and transferred to the compost bin. We will bring you updates from the toaster as the second slice goes down.",
      visualCue = "Anchor closing update from the toaster.",
    ),
  )

  @Test
  fun generateButteredToastTalkingHeadVideoWithClonedVoiceAndPortrait() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val creatorAvatarDir = File(context.filesDir, "enrollments/avatar/creator_default")
    val portraitFile = File(creatorAvatarDir, "cropped_256.png")
    val creatorVoiceDir = File(context.filesDir, "enrollments/voice/creator_default")
    val mingVoiceBin = File(creatorVoiceDir, "ming_voice.bin")
    val mingVoiceTxt = File(creatorVoiceDir, "ming_voice.txt")

    assertTrue("Missing enrolled avatar portrait at ${portraitFile.absolutePath}", portraitFile.isFile)
    assertTrue("Missing enrolled f_ref.bin in ${creatorAvatarDir.absolutePath}", File(creatorAvatarDir, "f_ref.bin").isFile)
    assertTrue("Missing enrolled cloned voice ming_voice.bin at ${mingVoiceBin.absolutePath}", mingVoiceBin.isFile)
    assertTrue("Missing enrolled cloned voice ming_voice.txt at ${mingVoiceTxt.absolutePath}", mingVoiceTxt.isFile)

    val app = context.applicationContext as ClipStudioApplication
    val registry = app.harnessRegistry
    val audioHarness = app.audioGenEngine

    val clipId = "clip_buttered_toast_proof"
    val workDir = File(context.cacheDir, "toast_proof_work").apply {
      deleteRecursively()
      mkdirs()
    }
    val outExtDir = File(context.getExternalFilesDir(null), "toast_proof").apply { mkdirs() }
    val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
    val outputMp4 = File(exportsDir, "buttered_toast_talking_head.mp4")

    val voicedBeats = mutableListOf<StoryBeat>()
    try {
      // Unload any startup-preloaded writing LLM so Ming-3.0 + Ditto have maximum GPU headroom
      app.llmEngine.unload()
      // 1. Synthesize all 4 beats in Ryan's enrolled Ming-3.0 cloned voice
      val loadStart = System.currentTimeMillis()
      val loadRes = audioHarness.loadBundle(ModelHarnessRegistry.BUNDLE_MING_TTS, LlmBackend.GPU)
      assertTrue("Ming-3.0 load failed: ${loadRes.exceptionOrNull()?.message}", loadRes.isSuccess)
      Log.i(TAG, "Ming-3.0 loaded in ${System.currentTimeMillis() - loadStart}ms")

      scriptBeats.forEachIndexed { idx, spec ->
        val synthStart = System.currentTimeMillis()
        val res = audioHarness.synthesizeBeat(
          AudioSynthesisRequest(
            clipId = clipId,
            beatId = "beat_${clipId}_${idx + 1}",
            text = spec.narration,
            languageTag = "en",
            speakerEmbeddingPath = mingVoiceBin.absolutePath,
            preferredAccelerator = LlmBackend.GPU,
          ),
        )
        assertTrue("Beat ${idx + 1} voice synth failed: ${res.exceptionOrNull()?.message}", res.isSuccess)
        val synth = res.getOrThrow()
        val wavOut = File(synth.wavPath)
        assertTrue("Beat ${idx + 1} WAV missing or empty", wavOut.isFile && wavOut.length() > 44_100L)
        Log.i(
          TAG,
          "Beat ${idx + 1} voiced in ${System.currentTimeMillis() - synthStart}ms: ${synth.durationMs}ms (${wavOut.length()} bytes)",
        )
        voicedBeats += StoryBeat(
          id = "beat_${clipId}_${idx + 1}",
          clipId = clipId,
          orderIndex = idx,
          role = spec.role,
          headline = spec.headline,
          narration = spec.narration,
          visualCue = spec.visualCue,
          durationMs = (synth.durationMs + 350L).coerceAtLeast(1_500L),
          voiceoverPath = wavOut.absolutePath,
        )
      }
    } finally {
      audioHarness.unload()
    }

    // 2. Render 25 fps Ditto talking-head frames for every voiced beat using Ryan's enrolled avatar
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
    assertEquals("Expected 4 voiced stretches", 4, stretches.size)

    val renderer = TalkingHeadRenderer(context, registry)
    val segments = mutableListOf<AvatarFrameSegment>()
    var fps = 25
    var overallMaxMouthMad = 0.0

    app.memoryOrchestrator.enterPhase(com.clipstudio.core.model.ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    try {
      val batchItems = stretches.mapIndexed { idx, seg ->
        com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadBatchItem(
          speechWav = File(seg.sourceAudioPath!!),
          outDir = File(workDir, "frames_beat_${idx + 1}"),
        )
      }
      val t0 = System.currentTimeMillis()
      val heads = renderer.renderBatch(
        profileDir = creatorAvatarDir,
        items = batchItems,
        samplingSteps = 25,
        frameFormat = TalkingHeadFrameFormat.JPEG,
        seed = 42L,
        onProgress = { done, total ->
          if (done == total || done % 50 == 0) {
            Log.i(TAG, "Batch face frames: $done/$total")
          }
        },
      ).getOrThrow()
      heads.forEachIndexed { idx, head ->
        val seg = stretches[idx]
        fps = head.fps
        val beatMad = measureFaceMouthMad(head.frameFiles)
        overallMaxMouthMad = maxOf(overallMaxMouthMad, beatMad)
        Log.i(
          TAG,
          "Beat ${idx + 1} talking-head rendered ${head.frameFiles.size} frames (batch elapsed=${System.currentTimeMillis() - t0}ms, mouthMAD=${"%.2f".format(beatMad)}, accel=${head.graphAccelerators})",
        )
        assertTrue("Beat ${idx + 1} lips did not move enough (mouthMAD=$beatMad)", beatMad > 3.5)

        val from = (seg.clipStartOffsetMs * head.fps / 1000L).toInt().coerceIn(0, head.frameFiles.size)
        val to = ((seg.clipEndOffsetMs * head.fps + 999L) / 1000L).toInt().coerceIn(from, head.frameFiles.size)
        segments += AvatarFrameSegment(startMs = seg.startMs, frameFiles = head.frameFiles.subList(from, to))
      }
    } finally {
      app.memoryOrchestrator.finishPhase(com.clipstudio.core.model.ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    }

    val track = AvatarFrameTrack(fps = fps, segments = segments)

    // 3. Export final 1080x1920 30fps MP4 via Media3 ClipTransformerEngine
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
          onProgress = { pct ->
            if (pct % 20 == 0) Log.i(TAG, "Media3 export progress: $pct%")
          },
        )
      }
      Log.i(TAG, "Media3 export completed in ${System.currentTimeMillis() - exportStart}ms -> ${exported.absolutePath} (${exported.length()} bytes)")
      assertTrue("Exported MP4 missing or too small", exported.isFile && exported.length() > 500_000L)
    } finally {
      portraitBmp.recycle()
    }

    // 4. Verify tracks, duration, and actual lip motion INSIDE the final exported MP4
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

      val sampleCount = 6
      val extractedFrames = (0 until sampleCount).mapNotNull { i ->
        val tsUs = ((mp4DurationMs * (i + 1)) / (sampleCount + 1)) * 1_000L
        retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST)
      }
      assertTrue("Could not extract frames from final MP4", extractedFrames.size >= 4)

      // Save a 6-frame contact sheet scaled cleanly for visual inspection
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

      // Measure mouth-region pixel diff directly inside the final MP4 portrait area
      mp4MouthMad = measureMp4PortraitRegionMad(extractedFrames)
      extractedFrames.forEach { it.recycle() }
    } finally {
      retriever.release()
    }

    // Copy finished MP4 to external files dir so host `adb pull` can inspect & deliver directly
    val externalMp4 = File(outExtDir, "buttered_toast_talking_head.mp4")
    outputMp4.copyTo(externalMp4, overwrite = true)
    // Also save to Android MediaStore Gallery (Movies/AiClipStudio) so Ryan can play it directly on Pixel
    runCatching {
      com.clipstudio.core.media.export.ExportMediaActions.saveExportToGallery(
        context = context,
        file = outputMp4,
        displayName = "Buttered_Toast_Talking_Head.mp4",
      )
    }.onSuccess { res ->
      Log.i(TAG, "Saved to Pixel Gallery: ${res.getOrNull()}")
    }
    // Also save individual beat WAVs for verification
    voicedBeats.forEachIndexed { idx, beat ->
      beat.voiceoverPath?.let { File(it).copyTo(File(outExtDir, "beat_${idx + 1}.wav"), overwrite = true) }
    }

    Log.i(
      TAG,
      "PROOF COMPLETE: mp4=${externalMp4.absolutePath} bytes=${externalMp4.length()} durationMs=$mp4DurationMs rawFaceMouthMAD=${"%.2f".format(overallMaxMouthMad)} mp4PortraitMAD=${"%.2f".format(mp4MouthMad)} proofPng=${proofPng.absolutePath}",
    )
    assertTrue("Portrait area inside final MP4 did not animate (mp4PortraitMAD=$mp4MouthMad)", mp4MouthMad > 2.5)
  }

  private fun measureFaceMouthMad(frames: List<File>): Double {
    if (frames.size < 2) return 0.0
    val baseBmp = BitmapFactory.decodeFile(frames.first().absolutePath) ?: return 0.0
    val w = baseBmp.width
    val h = baseBmp.height
    val x0 = (w * 0.30f).toInt()
    val x1 = (w * 0.70f).toInt()
    val y0 = (h * 0.55f).toInt()
    val y1 = (h * 0.85f).toInt()
    val roiW = (x1 - x0).coerceAtLeast(1)
    val roiH = (y1 - y0).coerceAtLeast(1)
    val basePx = IntArray(roiW * roiH)
    baseBmp.getPixels(basePx, 0, roiW, x0, y0, roiW, roiH)
    baseBmp.recycle()

    val curPx = IntArray(roiW * roiH)
    var maxMad = 0.0
    val step = (frames.size / 25).coerceAtLeast(1)
    for (i in step until frames.size step step) {
      val bmp = BitmapFactory.decodeFile(frames[i].absolutePath) ?: continue
      bmp.getPixels(curPx, 0, roiW, x0, y0, roiW, roiH)
      bmp.recycle()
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

  private fun measureMp4PortraitRegionMad(frames: List<Bitmap>): Double {
    if (frames.size < 2) return 0.0
    val first = frames.first()
    val w = first.width
    val h = first.height
    // Portrait card sits in upper-center of 9:16 Studio Stage (x: 28%..72%, y: 18%..48%)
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
    const val TAG = "RyanToastProof"
  }
}
