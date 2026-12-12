package com.clipstudio

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadFrameFormat
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadRenderer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Quality iteration probe: re-renders beat 1 of the buttered-toast run at higher DDIM sampling
 * steps (50, the upstream reference count) using the REAL on-device synthesized wav + enrolled
 * portrait, then copies frames out for visual comparison against the 20-step run.
 */
@RunWith(AndroidJUnit4::class)
class RyanToastQualityProbeLiveTest {

  @Test
  fun renderBeat1AtReferenceSamplingSteps() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val app = context.applicationContext as ClipStudioApplication
    app.llmEngine.unload()

    val clipId = "clip_buttered_toast_proof"
    val ttsDir = File(context.filesDir, "tts")
    val wav = ttsDir.listFiles { f ->
      f.name.startsWith("neural_${clipId}__proof_3_") && f.name.endsWith(".wav")
    }?.maxByOrNull { it.lastModified() }
    require(wav != null && wav.isFile) { "Missing real synthesized beat-3 wav" }

    val profileDir = File(context.filesDir, "enrollments/avatar/creator_default")
    val outDir = File(context.cacheDir, "quality_probe_ref_drive").apply { deleteRecursively(); mkdirs() }
    val outExtDir = File(context.getExternalFilesDir(null), "toast_proof").apply { mkdirs() }

    app.memoryOrchestrator.enterPhase(com.clipstudio.core.model.ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    try {
      val renderer = TalkingHeadRenderer(context, app.harnessRegistry)
      val head = renderer.render(
        profileDir = profileDir,
        speechWav = wav,
        outDir = outDir,
        samplingSteps = 20,
        frameFormat = TalkingHeadFrameFormat.JPEG,
        seed = 42L,
        onProgress = { done, total -> if (done % 25 == 0 || done == total) Log.i(TAG, "probe frames: $done/$total") },
      ).getOrThrow()
      Log.i(TAG, "probe rendered ${head.frameFiles.size} frames accel=${head.graphAccelerators}")
      listOf(0, 20, 40, 60, 80, 96, 100, 104, 108, 120, 160, 200).forEach { i ->
        head.frameFiles.getOrNull(i)?.copyTo(File(outExtDir, "probeRef_frame_$i.jpg"), overwrite = true)
      }
      assertTrue("probe produced no frames", head.frameFiles.isNotEmpty())
    } finally {
      app.memoryOrchestrator.finishPhase(com.clipstudio.core.model.ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    }
  }

  private companion object {
    const val TAG = "RyanToastProbe"
  }
}
