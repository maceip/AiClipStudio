package com.clipstudio.core.media.avatar

import com.clipstudio.core.media.transformer.StudioAudioSegmentKind
import com.clipstudio.core.media.transformer.StudioCompositionPlan
import com.clipstudio.core.ml.avatar.AnimatedAvatarAudioSpan
import com.clipstudio.core.ml.avatar.AnimatedAvatarFrameRenderer
import com.clipstudio.core.ml.avatar.AnimatedAvatarRenderRequest
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.ClipProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class TimedAvatarFrameFile(
  val timelineMs: Long,
  val frameFile: File,
)

data class AnimatedAvatarSequenceResult(
  val framesDir: File,
  val frames: List<TimedAvatarFrameFile>,
  val usedDittoInference: Boolean,
)

interface StudioAvatarFrameSynthesizer {
  suspend fun synthesizeExportFrames(
    clip: ClipProject,
    plan: StudioCompositionPlan,
    profile: AvatarEnrollmentProfile,
    stagingDir: File,
    onProgress: (Int) -> Unit = {},
  ): AnimatedAvatarSequenceResult?
}

@Singleton
class DittoStudioAvatarFrameSynthesizer @Inject constructor(
  private val animatedAvatarFrameRenderer: AnimatedAvatarFrameRenderer,
) : StudioAvatarFrameSynthesizer {

  override suspend fun synthesizeExportFrames(
    clip: ClipProject,
    plan: StudioCompositionPlan,
    profile: AvatarEnrollmentProfile,
    stagingDir: File,
    onProgress: (Int) -> Unit,
  ): AnimatedAvatarSequenceResult? = withContext(Dispatchers.IO) {
    if (!animatedAvatarFrameRenderer.isDittoReadyOnDisk()) {
      return@withContext null
    }
    if (!File(profile.fRefPath).isFile || !File(profile.mRefPath).isFile) {
      return@withContext null
    }
    val hasVoicedSegment = plan.audioSegments.any {
      it.kind == StudioAudioSegmentKind.VOICEOVER_WAV &&
        !it.sourceAudioPath.isNullOrBlank() &&
        File(it.sourceAudioPath).isFile
    }
    if (!hasVoicedSegment) {
      return@withContext null
    }

    val spans = plan.audioSegments.map { seg ->
      AnimatedAvatarAudioSpan(
        startMs = seg.startMs,
        endMs = seg.endMs,
        wavPath = if (seg.kind == StudioAudioSegmentKind.VOICEOVER_WAV) seg.sourceAudioPath else null,
        sourceOffsetMs = seg.clipStartOffsetMs,
      )
    }

    val framesDir = File(stagingDir, "ditto_frames").apply { mkdirs() }
    val request = AnimatedAvatarRenderRequest(
      clipId = clip.id,
      profile = profile,
      spans = spans,
      totalDurationMs = plan.totalDurationMs,
      stagingDir = framesDir,
      targetFps = TARGET_DITTO_FPS,
      accelerator = AvatarAccelerator.GPU,
    )

    val timeline = animatedAvatarFrameRenderer.renderAnimatedFrames(request) { completed, total ->
      if (total > 0) {
        onProgress(((completed * 100) / total).coerceIn(1, 100))
      }
    } ?: return@withContext null

    val safeFps = timeline.fps.coerceAtLeast(1)
    val timedFrames = buildList {
      var prevFile: File? = null
      timeline.frameFiles.forEachIndexed { frameIdx, file ->
        if (file != prevFile) {
          val timelineMs = plan.videoSegment.trimStartMs + ((frameIdx.toLong() * 1_000L) / safeFps)
          add(TimedAvatarFrameFile(timelineMs = timelineMs, frameFile = file))
          prevFile = file
        }
      }
    }

    if (timedFrames.isEmpty()) {
      return@withContext null
    }
    AnimatedAvatarSequenceResult(
      framesDir = framesDir,
      frames = timedFrames,
      usedDittoInference = true,
    )
  }

  companion object {
    private const val TARGET_DITTO_FPS = 25
  }
}
