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
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.ml.avatar.talkinghead.DittoHostMath
import kotlinx.coroutines.Dispatchers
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

    val batchItems = stretches.mapIndexed { index, stretch ->
      TalkingHeadBatchItem(speechWav = stretch.wavFile, outDir = File(outDir, "stretch_$index"))
    }
    val cache = FaceFrameCache(File(context.cacheDir, "face_batches/${clipId.hashCode().toUInt()}"))
    fun batchKey(): String? = runCatching {
      val graphs = DittoSubgraphSlot.entries.flatMap { slot ->
        listOfNotNull(
          harnessRegistry.resolveDittoSubgraphFile(slot),
          harnessRegistry.resolveDittoSubgraphFile(slot, allowSocAot = false),
        )
      }.distinct()
      val build = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
      FaceFrameCache.key(profileDir, stretches.map { it.wavFile }, graphs, "$build:${DittoHostMath.DEFAULT_SAMPLING_STEPS}")
    }.getOrNull()

    fun track(frames: List<List<File>>, fps: Int): AvatarFrameTrack {
      val segments = stretches.mapIndexed { index, stretch ->
        val files = frames[index]
        AvatarFrameSegment(
          startMs = stretch.startMs,
          frameFiles = files,
          sourceStartMs = stretch.wavStartMs,
          durationMs = (stretch.wavEndMs - stretch.wavStartMs).coerceAtLeast(0L),
        )
      }
      return AvatarFrameTrack(fps = fps, segments = segments)
    }

    val key = withContext(Dispatchers.IO) { batchKey() }
    if (key != null) {
      val cached = withContext(Dispatchers.IO) { cache.restore(key, batchItems.map { it.outDir }) }
      if (cached != null) {
        val count = cached.sumOf { it.size }
        android.util.Log.i("TalkingHeadExport", "Reused $count verified frames")
        onProgress(count, count)
        return track(cached, DittoHostMath.FPS)
      }
    }

    // The speech model and the preview's copy of the face model must not stay in memory with this.
    dittoHarness.unloadRuntime()
    audioGenEngine.unload()
    memoryOrchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
    try {
      val renderer = TalkingHeadRenderer(context, harnessRegistry)
      onProgress(0, stretches.size * PROGRESS_UNITS)
      val renderedList = renderer.renderBatch(
        profileDir = profileDir,
        items = batchItems,
        frameFormat = TalkingHeadFrameFormat.JPEG,
      ) { done, total ->
        val scaled = if (total > 0) done.toLong() * stretches.size * PROGRESS_UNITS / total else 0L
        onProgress(scaled.toInt(), stretches.size * PROGRESS_UNITS)
      }.getOrThrow()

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
      }
      val frames = renderedList.map { it.frameFiles }
      withContext(Dispatchers.IO) {
        if (key != null && key == batchKey()) {
          runCatching { cache.store(key, frames) }.onFailure {
            android.util.Log.w("TalkingHeadExport", "Frame cache unavailable", it)
          }
        }
      }
      return track(frames, fps)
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
