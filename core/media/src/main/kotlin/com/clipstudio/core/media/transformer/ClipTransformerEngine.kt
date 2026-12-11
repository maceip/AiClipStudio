package com.clipstudio.core.media.transformer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.clipstudio.core.media.avatar.AvatarFrameSequenceOverlay
import com.clipstudio.core.media.avatar.AvatarFrameTrack
import com.clipstudio.core.media.avatar.AvatarMouthBitmapOverlay
import com.clipstudio.core.media.avatar.AvatarStudioGlEffect
import com.clipstudio.core.media.avatar.LowerThirdBitmapOverlay
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.TrimRange
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ClipExportRequest(
  val sourceVideoUri: String,
  val trimRange: TrimRange,
  val resolution: ExportResolution,
  val outputFile: File,
  val removeAudio: Boolean = false,
)

data class StudioCompositionExportRequest(
  val clip: ClipProject,
  val resolution: ExportResolution,
  val frameRate: ExportFrameRate = ExportFrameRate.FPS_30,
  val outputFile: File,
  val burnInLowerThird: Boolean = true,
  val applyStudioGrade: Boolean = true,
  val avatarPortraitBitmap: Bitmap? = null,
  val avatarMouthBitmapProvider: (() -> Bitmap?)? = null,
  /** Talking-head frames rendered from the creator's video clone, placed over the portrait card. */
  val avatarFrameTrack: AvatarFrameTrack? = null,
)

@Singleton
class ClipTransformerEngine @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  @OptIn(UnstableApi::class)
  suspend fun exportTrimmedClip(
    request: ClipExportRequest,
    onProgress: (Int) -> Unit,
  ): File = withContext(Dispatchers.Main.immediate) {
    request.outputFile.parentFile?.mkdirs()
    if (request.outputFile.exists()) {
      request.outputFile.delete()
    }

    suspendCancellableCoroutine { continuation: CancellableContinuation<File> ->
      val mainHandler = Handler(Looper.getMainLooper())
      var progressRunnable: Runnable? = null

      val mediaItem = MediaItem.Builder()
        .setUri(resolveMediaUri(request.sourceVideoUri))
        .setClippingConfiguration(
          MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(request.trimRange.startMs.coerceAtLeast(0L))
            .setEndPositionMs(request.trimRange.endMs.coerceAtLeast(request.trimRange.startMs + 500L))
            .build(),
        )
        .build()

      val videoEffects: List<Effect> = listOf(
        Presentation.createForWidthAndHeight(
          request.resolution.width,
          request.resolution.height,
          Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
        ),
      )

      val editedMediaItem = EditedMediaItem.Builder(mediaItem)
        .setRemoveAudio(request.removeAudio)
        .setEffects(Effects(emptyList(), videoEffects))
        .build()

      val listener = object : Transformer.Listener {
        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
          progressRunnable?.let { mainHandler.removeCallbacks(it) }
          onProgress(100)
          if (continuation.isActive) {
            continuation.resume(request.outputFile)
          }
        }

        override fun onError(
          composition: Composition,
          exportResult: ExportResult,
          exportException: ExportException,
        ) {
          progressRunnable?.let { mainHandler.removeCallbacks(it) }
          if (continuation.isActive) {
            continuation.resumeWithException(exportException)
          }
        }
      }

      val transformer = Transformer.Builder(context)
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
        .addListener(listener)
        .build()

      val progressHolder = ProgressHolder()
      progressRunnable = object : Runnable {
        override fun run() {
          val state = transformer.getProgress(progressHolder)
          if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
            onProgress(progressHolder.progress.coerceIn(0, 99))
          }
          if (state != Transformer.PROGRESS_STATE_NOT_STARTED && continuation.isActive) {
            mainHandler.postDelayed(this, 250L)
          }
        }
      }

      continuation.invokeOnCancellation {
        mainHandler.removeCallbacks(progressRunnable)
        mainHandler.post { runCatching { transformer.cancel() } }
      }

      transformer.start(editedMediaItem, request.outputFile.absolutePath)
      mainHandler.post(progressRunnable)
    }
  }

  @OptIn(UnstableApi::class)
  suspend fun exportStudioComposition(
    request: StudioCompositionExportRequest,
    onProgress: (Int) -> Unit,
  ): File {
    val stagingDir = File(
      context.cacheDir,
      "render_staging/${request.clip.id}_${System.currentTimeMillis()}",
    ).apply { mkdirs() }

    try {
      val prepared = withContext(Dispatchers.IO) {
        request.outputFile.parentFile?.mkdirs()
        if (request.outputFile.exists()) {
          request.outputFile.delete()
        }

        val plan = StudioFrameCanvasGenerator.buildCompositionPlan(
          clip = request.clip,
          resolution = request.resolution,
          frameRate = request.frameRate,
        )

        val portraitRect = RectF()
        val backdropFile = if (plan.videoSegment.usesGeneratedBackdrop) {
          StudioFrameCanvasGenerator.generateBackdropPng(
            outputFile = File(stagingDir, "studio_backdrop.png"),
            title = plan.clipTitle,
            deskTag = plan.deskTag,
            avatarStyle = request.clip.avatarStyle,
            width = plan.videoSegment.width,
            height = plan.videoSegment.height,
            avatarPortraitBitmap = request.avatarPortraitBitmap,
            subtitle = request.clip.beats.firstOrNull()?.headline,
            portraitRectOut = portraitRect,
          )
        } else {
          null
        }

        val silenceFilesByDuration = mutableMapOf<Long, File>()
        val needsExplicitAudioSequence = plan.videoSegment.usesGeneratedBackdrop || plan.voicedSegmentCount > 0
        if (needsExplicitAudioSequence) {
          fun ensureSilenceFile(durationMs: Long): File =
            silenceFilesByDuration.getOrPut(durationMs) {
              StudioFrameCanvasGenerator.writeSilentPcm16MonoWav(
                outputFile = File(stagingDir, "silence_${durationMs}ms.wav"),
                durationMs = durationMs,
              )
            }

          for (segment in plan.audioSegments) {
            when (segment.kind) {
              StudioAudioSegmentKind.SILENCE_WAV -> ensureSilenceFile(segment.durationMs)
              StudioAudioSegmentKind.VOICEOVER_WAV -> {
                if (segment.trailingSilenceMs > 0L) {
                  ensureSilenceFile(segment.trailingSilenceMs)
                }
              }
            }
          }
        }

        PreparedCompositionAssets(
          plan = plan,
          backdropFile = backdropFile,
          silenceFilesByDuration = silenceFilesByDuration,
          needsExplicitAudioSequence = needsExplicitAudioSequence,
          portraitRect = portraitRect,
        )
      }

      return withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation: CancellableContinuation<File> ->
          val mainHandler = Handler(Looper.getMainLooper())
          var progressRunnable: Runnable? = null

          val plan = prepared.plan
          val overlays = buildList<TextureOverlay> {
            val frameTrack = request.avatarFrameTrack
            if (frameTrack != null && !prepared.portraitRect.isEmpty) {
              add(
                AvatarFrameSequenceOverlay(
                  track = frameTrack,
                  stillPortrait = checkNotNull(request.avatarPortraitBitmap) {
                    "A talking-head frame track needs the enrolled portrait for silent stretches"
                  },
                  portraitRect = prepared.portraitRect,
                  frameWidth = plan.videoSegment.width,
                  frameHeight = plan.videoSegment.height,
                ),
              )
            }
            if (request.avatarMouthBitmapProvider != null) {
              add(AvatarMouthBitmapOverlay(request.avatarMouthBitmapProvider))
            }
            if (request.burnInLowerThird) {
              add(
                LowerThirdBitmapOverlay(
                  deskTag = plan.deskTag,
                  clipTitle = plan.clipTitle,
                  beats = request.clip.beats.sortedBy { it.orderIndex },
                  trimStartMs = plan.videoSegment.trimStartMs,
                  targetWidth = plan.videoSegment.width,
                  targetHeight = plan.videoSegment.height,
                ),
              )
            }
          }

          val videoEffects: List<Effect> = buildList {
            add(
              Presentation.createForWidthAndHeight(
                plan.videoSegment.width,
                plan.videoSegment.height,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
              ),
            )
            if (overlays.isNotEmpty()) {
              add(OverlayEffect(overlays))
            }
            if (request.applyStudioGrade) {
              add(AvatarStudioGlEffect(vignetteStrength = 0.20f))
            }
          }

          val videoEditedItem = if (plan.videoSegment.usesGeneratedBackdrop) {
            val backdropUri = Uri.fromFile(checkNotNull(prepared.backdropFile))
            val backdropMediaItem = MediaItem.Builder()
              .setUri(backdropUri)
              .setMimeType(MimeTypes.IMAGE_PNG)
              .setImageDurationMs(plan.totalDurationMs)
              .build()
            EditedMediaItem.Builder(backdropMediaItem)
              .setDurationUs(plan.totalDurationMs * 1_000L)
              .setFrameRate(plan.videoSegment.fps)
              .setEffects(Effects(emptyList(), videoEffects))
              .build()
          } else {
            val videoMediaItem = MediaItem.Builder()
              .setUri(resolveMediaUri(checkNotNull(plan.videoSegment.sourceVideoUri)))
              .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                  .setStartPositionMs(plan.videoSegment.trimStartMs)
                  .setEndPositionMs(plan.videoSegment.trimEndMs)
                  .build(),
              )
              .build()
            EditedMediaItem.Builder(videoMediaItem)
              .setEffects(Effects(emptyList(), videoEffects))
              .build()
          }

          val audioEditedItems: List<EditedMediaItem> = if (prepared.needsExplicitAudioSequence) {
            buildList {
              for (segment in plan.audioSegments) {
                when (segment.kind) {
                  StudioAudioSegmentKind.VOICEOVER_WAV -> {
                    val audioPath = segment.sourceAudioPath
                    if (audioPath != null) {
                      val mediaItemBuilder = MediaItem.Builder().setUri(resolveMediaUri(audioPath))
                      if (segment.clipStartOffsetMs > 0L || segment.trailingSilenceMs == 0L) {
                        val clippingBuilder = MediaItem.ClippingConfiguration.Builder()
                          .setStartPositionMs(segment.clipStartOffsetMs.coerceAtLeast(0L))
                        if (segment.trailingSilenceMs == 0L &&
                          segment.clipEndOffsetMs > segment.clipStartOffsetMs
                        ) {
                          clippingBuilder.setEndPositionMs(segment.clipEndOffsetMs)
                        }
                        mediaItemBuilder.setClippingConfiguration(clippingBuilder.build())
                      }
                      add(
                        EditedMediaItem.Builder(mediaItemBuilder.build())
                          .setRemoveVideo(true)
                          .build(),
                      )
                      if (segment.trailingSilenceMs > 0L) {
                        val silenceFile = prepared.silenceFilesByDuration.getValue(segment.trailingSilenceMs)
                        add(
                          EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(silenceFile)))
                            .setRemoveVideo(true)
                            .build(),
                        )
                      }
                    }
                  }
                  StudioAudioSegmentKind.SILENCE_WAV -> {
                    val silenceFile = prepared.silenceFilesByDuration.getValue(segment.durationMs)
                    add(
                      EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(silenceFile)))
                        .setRemoveVideo(true)
                        .build(),
                    )
                  }
                }
              }
            }
          } else {
            emptyList()
          }

          val composition = if (audioEditedItems.isNotEmpty()) {
            val videoSequence = EditedMediaItemSequence.withVideoFrom(listOf(videoEditedItem))
            val audioSequence = EditedMediaItemSequence.withAudioFrom(audioEditedItems)
            Composition.Builder(listOf(videoSequence, audioSequence)).build()
          } else {
            val videoAndAudioSequence = EditedMediaItemSequence.withAudioAndVideoFrom(listOf(videoEditedItem))
            Composition.Builder(listOf(videoAndAudioSequence)).build()
          }

          val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
              progressRunnable?.let { mainHandler.removeCallbacks(it) }
              stagingDir.deleteRecursively()
              onProgress(100)
              if (continuation.isActive) {
                continuation.resume(request.outputFile)
              }
            }

            override fun onError(
              composition: Composition,
              exportResult: ExportResult,
              exportException: ExportException,
            ) {
              progressRunnable?.let { mainHandler.removeCallbacks(it) }
              stagingDir.deleteRecursively()
              if (continuation.isActive) {
                continuation.resumeWithException(exportException)
              }
            }
          }

          val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(listener)
            .build()

          val progressHolder = ProgressHolder()
          progressRunnable = object : Runnable {
            override fun run() {
              val state = transformer.getProgress(progressHolder)
              if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                onProgress(progressHolder.progress.coerceIn(0, 99))
              }
              if (state != Transformer.PROGRESS_STATE_NOT_STARTED && continuation.isActive) {
                mainHandler.postDelayed(this, 250L)
              }
            }
          }

          continuation.invokeOnCancellation {
            mainHandler.removeCallbacks(progressRunnable)
            mainHandler.post {
              runCatching { transformer.cancel() }
              stagingDir.deleteRecursively()
            }
          }

          transformer.start(composition, request.outputFile.absolutePath)
          mainHandler.post(progressRunnable)
        }
      }
    } catch (t: Throwable) {
      stagingDir.deleteRecursively()
      throw t
    }
  }

  private fun resolveMediaUri(pathOrUri: String): Uri =
    if (
      pathOrUri.startsWith("content://") ||
      pathOrUri.startsWith("file://") ||
      pathOrUri.startsWith("android.resource://") ||
      pathOrUri.startsWith("http://") ||
      pathOrUri.startsWith("https://")
    ) {
      Uri.parse(pathOrUri)
    } else {
      Uri.fromFile(File(pathOrUri))
    }

  private data class PreparedCompositionAssets(
    val plan: StudioCompositionPlan,
    val backdropFile: File?,
    val silenceFilesByDuration: Map<Long, File>,
    val needsExplicitAudioSequence: Boolean,
    val portraitRect: RectF,
  )
}
