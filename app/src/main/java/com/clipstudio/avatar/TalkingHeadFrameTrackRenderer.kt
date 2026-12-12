package com.clipstudio.avatar

import android.content.Context
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.media.avatar.AvatarFrameSegment
import com.clipstudio.core.media.avatar.AvatarFrameTrack
import com.clipstudio.core.media.avatar.AvatarFrameTrackRenderer
import com.clipstudio.core.media.avatar.VoicedStretch
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.ml.avatar.DittoAvatarHarness
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadBatchItem
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadFrameFormat
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadRenderer
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ActivePipelinePhase
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Makes the creator's face talk for an export: one run of the talking-head model per spoken
 * stretch, driven by that stretch's speech. Nothing is substituted: if the avatar exists but its
 * frames cannot be made, the export fails with the model's own message.
 */
@Singleton
class TalkingHeadFrameTrackRenderer @Inject constructor(
  @ApplicationContext private val context: Context,
  private val creatorCloneStore: CreatorCloneStore,
  private val harnessRegistry: ModelHarnessRegistry,
  private val dittoHarness: DittoAvatarHarness,
  private val audioGenEngine: AudioGenEngine,
  private val memoryOrchestrator: MemoryBudgetOrchestrator,
) : AvatarFrameTrackRenderer {

  override suspend fun render(
    clipId: String,
    stretches: List<VoicedStretch>,
    outDir: File,
    onProgress: (framesDone: Int, framesTotal: Int) -> Unit,
  ): AvatarFrameTrack? {
    val effectiveProfile = creatorCloneStore.resolveEffectiveAvatarProfile(clipId)
    if (effectiveProfile == null) {
      val stored = creatorCloneStore.profile.first()
      if (stored.hasVideoClone) {
        error("Your avatar's files are missing. Set up your face again.")
      }
      return null
    }
    val profileDir = File(effectiveProfile.fRefPath).parentFile
      ?: error("Your avatar's files are missing. Set up your face again.")
    if (stretches.isEmpty()) return null

    // The speech model and the preview's copy of the face model must not stay in memory with this.
    dittoHarness.unloadRuntime()
    audioGenEngine.unload()
    memoryOrchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    try {
      val renderer = TalkingHeadRenderer(context, harnessRegistry)
      val batchItems = stretches.mapIndexed { index, stretch ->
        TalkingHeadBatchItem(speechWav = stretch.wavFile, outDir = File(outDir, "stretch_$index"))
      }
      onProgress(0, stretches.size * PROGRESS_UNITS)
      val renderedList = renderer.renderBatch(
        profileDir = profileDir,
        items = batchItems,
        frameFormat = TalkingHeadFrameFormat.JPEG,
      ) { done, total ->
        val scaled = if (total > 0) done.toLong() * stretches.size * PROGRESS_UNITS / total else 0L
        onProgress(scaled.toInt(), stretches.size * PROGRESS_UNITS)
      }.getOrThrow()

      val segments = ArrayList<AvatarFrameSegment>(stretches.size)
      var fps = 0
      stretches.forEachIndexed { index, stretch ->
        val head = renderedList[index]
        android.util.Log.i(
          "TalkingHeadExport",
          "beat ${stretch.beatIndex + 1}: ${head.frameFiles.size} frames, ${head.audioSeconds} s speech, ${head.totalMillis} ms, " +
            "source=${head.sourceOrigin} ${head.sourceNote.orEmpty()} calls=${head.graphCalls} meanMs=${head.graphMeanMillis} on=${head.graphAccelerators}",
        )
        check(fps == 0 || fps == head.fps) { "Talking-head frame rate changed between beats." }
        fps = head.fps
        val cacheBeatDir = File(context.cacheDir, "talkinghead_preview/$clipId/beat_${stretch.beatIndex}")
        runCatching {
          cacheBeatDir.mkdirs()
          cacheBeatDir.listFiles()?.forEach { it.delete() }
          head.frameFiles.forEach { src -> src.copyTo(File(cacheBeatDir, src.name), overwrite = true) }
          val signature = "${stretch.wavFile.absolutePath}:${stretch.wavFile.length()}:${stretch.wavFile.lastModified()}:${File(profileDir, "f_ref.bin").lastModified()}"
          File(cacheBeatDir, "render.meta").writeText(signature)
        }
        // Keep only the frames for the part of the speech that is in the video.
        val from = (stretch.wavStartMs * head.fps / 1000L).toInt().coerceIn(0, head.frameFiles.size)
        val to = ((stretch.wavEndMs * head.fps + 999L) / 1000L).toInt().coerceIn(from, head.frameFiles.size)
        segments += AvatarFrameSegment(startMs = stretch.startMs, frameFiles = head.frameFiles.subList(from, to))
      }
      return AvatarFrameTrack(fps = fps, segments = segments)
    } finally {
      withContext(NonCancellable) {
        memoryOrchestrator.finishPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
      }
    }
  }

  private companion object {
    const val PROGRESS_UNITS = 1000
  }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TalkingHeadFrameTrackModule {
  @Binds
  abstract fun bindAvatarFrameTrackRenderer(impl: TalkingHeadFrameTrackRenderer): AvatarFrameTrackRenderer
}
