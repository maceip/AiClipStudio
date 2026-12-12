package com.clipstudio.core.media.transformer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.SpeedParameters
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.FrameworkMuxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.clipstudio.core.media.avatar.AnimatedAvatarFrameBitmapOverlay
import com.clipstudio.core.media.avatar.AvatarFrameSequenceOverlay
import com.clipstudio.core.media.avatar.AvatarFrameTrack
import com.clipstudio.core.media.avatar.AvatarMouthBitmapOverlay
import com.clipstudio.core.media.avatar.AvatarStudioGlEffect
import com.clipstudio.core.media.avatar.BeatCaptionBitmapOverlay
import com.clipstudio.core.media.avatar.LowerThirdBitmapOverlay
import com.clipstudio.core.media.avatar.NewsTickerBitmapOverlay
import com.clipstudio.core.media.avatar.SourceStampBitmapOverlay
import com.clipstudio.core.media.avatar.StatCardBitmapOverlay
import com.clipstudio.core.media.avatar.TimedAvatarFrameFile
import com.clipstudio.core.media.avatar.resolveOverlaySelection
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.TrimRange
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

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
  val playbackSpeed: Float = clip.playbackSpeed,
  val autoCaptionsEnabled: Boolean = true,
  val attachedOverlayIds: List<String> = clip.attachedOverlayIds,
  val sourceMediaMimeType: String? = null,
  val animatedAvatarFrames: List<TimedAvatarFrameFile> = emptyList(),
  /** Optional full-res original portrait + face crop rect for seamless `M_c2o` paste-back. */
  val sourcePortraitBitmap: Bitmap? = null,
  val sourceCropRect: Rect? = null,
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
        // MediaTek AVC encoders emit Annex-B samples with zero padding that the in-app
        // Mp4Writer NAL scanner rejects ("Invalid Nal units"); the platform MediaMuxer
        // performs Annex-B -> AVCC conversion robustly.
        .setMuxerFactory(FrameworkMuxer.Factory())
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

        val safeSpeed = request.playbackSpeed.coerceIn(0.5f, 2.0f)
        val plan = StudioFrameCanvasGenerator.buildCompositionPlan(
          clip = request.clip,
          resolution = request.resolution,
          frameRate = request.frameRate,
          playbackSpeed = safeSpeed,
        )

        val portraitRect = RectF()
        val resolvedImageMime = plan.videoSegment.sourceVideoUri?.let { uriStr ->
          val resolverMime = runCatching {
            context.contentResolver.getType(resolveMediaUri(uriStr))
          }.getOrNull()
          inferImageMimeType(
            pathOrUri = uriStr,
            explicitMimeType = request.sourceMediaMimeType,
            resolverMimeType = resolverMime,
          )
        }
        val isImageSource = resolvedImageMime != null
        val sourceVideoDurationMs: Long? = if (!plan.videoSegment.usesGeneratedBackdrop && !isImageSource) {
          plan.videoSegment.sourceVideoUri?.let { uriStr ->
            val mmr = MediaMetadataRetriever()
            try {
              mmr.setDataSource(context, resolveMediaUri(uriStr))
              mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
            } catch (_: Throwable) {
              null
            } finally {
              runCatching { mmr.release() }
            }
          }
        } else {
          null
        }

        val backdropPortrait = if (request.animatedAvatarFrames.isNotEmpty() && request.avatarFrameTrack == null) {
          null
        } else {
          request.avatarPortraitBitmap
        }
        val backdropFile = if (plan.videoSegment.usesGeneratedBackdrop) {
          StudioFrameCanvasGenerator.generateBackdropPng(
            outputFile = File(stagingDir, "studio_backdrop.png"),
            title = plan.clipTitle,
            deskTag = plan.deskTag,
            avatarStyle = request.clip.avatarStyle,
            width = plan.videoSegment.width,
            height = plan.videoSegment.height,
            avatarPortraitBitmap = backdropPortrait,
            subtitle = plan.effectiveBeats.firstOrNull()?.headline ?: request.clip.beats.firstOrNull()?.headline,
            portraitRectOut = portraitRect,
            sourcePortraitBitmap = request.sourcePortraitBitmap,
            sourceCropRect = request.sourceCropRect,
          )
        } else {
          null
        }

        val silenceFilesByDuration = mutableMapOf<Long, File>()
        val needsExplicitAudioSequence =
          plan.videoSegment.usesGeneratedBackdrop || isImageSource || plan.voicedSegmentCount > 0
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
          resolvedImageMime = resolvedImageMime,
          sourceVideoDurationMs = sourceVideoDurationMs,
          silenceFilesByDuration = silenceFilesByDuration,
          needsExplicitAudioSequence = needsExplicitAudioSequence,
          portraitRect = portraitRect,
        )
      }

      var activeTransformer: Transformer? = null
      var activeProgressRunnable: Runnable? = null
      val mainHandler = Handler(Looper.getMainLooper())
      try {
        return withContext(Dispatchers.Main.immediate) {
          suspendCancellableCoroutine { continuation: CancellableContinuation<File> ->
            val plan = prepared.plan
            val safeSpeed = plan.playbackSpeed.coerceIn(0.5f, 2.0f)
            val speedAdjustedDurationMs = plan.effectiveDurationMs
            val isImageSource = prepared.resolvedImageMime != null
            val effectiveBeats = plan.effectiveBeats.ifEmpty {
              request.clip.beats.sortedBy { it.orderIndex }
            }

            val overlaySelection = resolveOverlaySelection(
              burnInLowerThird = request.burnInLowerThird,
              autoCaptionsEnabled = request.autoCaptionsEnabled,
              attachedOverlayIds = request.attachedOverlayIds,
            )

            val isFullResPasteBack = request.sourcePortraitBitmap != null &&
              !request.sourcePortraitBitmap.isRecycled &&
              request.sourceCropRect != null &&
              !request.sourceCropRect.isEmpty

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
                    playbackSpeed = safeSpeed,
                    isFullResPasteBack = isFullResPasteBack,
                    totalDurationMs = plan.totalDurationMs,
                  ),
                )
              } else {
                val shouldDrawOverlayAvatar = frameTrack != null ||
                  request.animatedAvatarFrames.isNotEmpty() ||
                  (!plan.videoSegment.usesGeneratedBackdrop && request.avatarPortraitBitmap != null)
                if (shouldDrawOverlayAvatar) {
                  add(
                    AnimatedAvatarFrameBitmapOverlay(
                      frames = request.animatedAvatarFrames,
                      fallbackPortrait = request.avatarPortraitBitmap,
                      trimStartMs = if (frameTrack != null) 0L else plan.videoSegment.trimStartMs,
                      playbackSpeed = safeSpeed,
                      isPipMode = !plan.videoSegment.usesGeneratedBackdrop,
                      frameTrack = frameTrack,
                    ),
                  )
                }
              }
            if (request.avatarMouthBitmapProvider != null) {
              add(AvatarMouthBitmapOverlay(request.avatarMouthBitmapProvider))
            }
            if (overlaySelection.showTicker) {
              add(
                NewsTickerBitmapOverlay(
                  deskTag = plan.deskTag,
                  beats = effectiveBeats,
                  trimStartMs = plan.videoSegment.trimStartMs,
                  playbackSpeed = safeSpeed,
                  targetWidth = plan.videoSegment.width,
                  targetHeight = plan.videoSegment.height,
                ),
              )
            }
            if (overlaySelection.showStatCard) {
              add(
                StatCardBitmapOverlay(
                  beats = effectiveBeats,
                  trimStartMs = plan.videoSegment.trimStartMs,
                  playbackSpeed = safeSpeed,
                  targetWidth = plan.videoSegment.width,
                  targetHeight = plan.videoSegment.height,
                ),
              )
            }
            if (overlaySelection.showSourceStamp) {
              add(
                SourceStampBitmapOverlay(
                  deskTag = plan.deskTag,
                  trimStartMs = plan.videoSegment.trimStartMs,
                  playbackSpeed = safeSpeed,
                  targetWidth = plan.videoSegment.width,
                  targetHeight = plan.videoSegment.height,
                ),
              )
            }
            if (overlaySelection.showLowerThird) {
              add(
                LowerThirdBitmapOverlay(
                  deskTag = plan.deskTag,
                  clipTitle = plan.clipTitle,
                  beats = effectiveBeats,
                  trimStartMs = plan.videoSegment.trimStartMs,
                  targetWidth = plan.videoSegment.width,
                  targetHeight = plan.videoSegment.height,
                  playbackSpeed = safeSpeed,
                  showCaptions = overlaySelection.showLowerThirdCaptions,
                ),
              )
            } else if (overlaySelection.showStandaloneCaptions) {
              add(
                BeatCaptionBitmapOverlay(
                  beats = effectiveBeats,
                  trimStartMs = plan.videoSegment.trimStartMs,
                  playbackSpeed = safeSpeed,
                  targetWidth = plan.videoSegment.width,
                  targetHeight = plan.videoSegment.height,
                ),
              )
            }
          }

          val baseVideoEffects: List<Effect> = listOf(
            Presentation.createForWidthAndHeight(
              plan.videoSegment.width,
              plan.videoSegment.height,
              Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
            ),
          )
          val compositionVideoEffects: List<Effect> = buildList {
            if (overlays.isNotEmpty()) {
              add(OverlayEffect(overlays))
            }
            if (request.applyStudioGrade) {
              add(AvatarStudioGlEffect(vignetteStrength = 0.10f))
            }
          }

          // Match Media3 output cadence directly to Ditto's native 25 fps when talking-head frames
          // are active so every encoded frame is 1:1 with a unique avatar frame (zero 3:2 pulldown stutter).
          val effectiveVideoFps = request.avatarFrameTrack?.fps?.takeIf { it > 0 } ?: plan.videoSegment.fps

          val speedParams = if (abs(safeSpeed - 1.0f) > 0.01f) {
            val provider = object : SpeedProvider {
              override fun getSpeed(timeUs: Long): Float = safeSpeed
              override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
            }
            SpeedParameters(provider, /* shouldMaintainPitch = */ true)
          } else {
            null
          }

          val videoEditedItem = when {
            plan.videoSegment.usesGeneratedBackdrop -> {
              val backdropUri = Uri.fromFile(checkNotNull(prepared.backdropFile))
              val backdropMediaItem = MediaItem.Builder()
                .setUri(backdropUri)
                .setMimeType(MimeTypes.IMAGE_PNG)
                .setImageDurationMs(speedAdjustedDurationMs)
                .build()
              EditedMediaItem.Builder(backdropMediaItem)
                .setDurationUs(speedAdjustedDurationMs * 1_000L)
                .setFrameRate(effectiveVideoFps)
                .setEffects(Effects(emptyList(), baseVideoEffects))
                .build()
            }
            isImageSource -> {
              val imageMediaItem = MediaItem.Builder()
                .setUri(resolveMediaUri(checkNotNull(plan.videoSegment.sourceVideoUri)))
                .setMimeType(checkNotNull(prepared.resolvedImageMime))
                .setImageDurationMs(speedAdjustedDurationMs)
                .build()
              EditedMediaItem.Builder(imageMediaItem)
                .setDurationUs(speedAdjustedDurationMs * 1_000L)
                .setFrameRate(effectiveVideoFps)
                .setEffects(Effects(emptyList(), baseVideoEffects))
                .build()
            }
            else -> {
              val brollDuration = prepared.sourceVideoDurationMs
              val shouldLoopBroll = prepared.needsExplicitAudioSequence &&
                brollDuration != null &&
                brollDuration > 0L &&
                brollDuration < plan.totalDurationMs
              val clipStartMs = if (brollDuration != null && brollDuration > 500L) {
                if (plan.videoSegment.trimStartMs < brollDuration - 250L) {
                  plan.videoSegment.trimStartMs
                } else {
                  0L
                }
              } else {
                plan.videoSegment.trimStartMs
              }
              val clipEndMs = if (brollDuration != null && brollDuration > 0L) {
                plan.videoSegment.trimEndMs.coerceAtMost(brollDuration).coerceAtLeast(clipStartMs + 250L)
              } else {
                plan.videoSegment.trimEndMs
              }
              val videoMediaItem = MediaItem.Builder()
                .setUri(resolveMediaUri(checkNotNull(plan.videoSegment.sourceVideoUri)))
                .apply {
                  if (!shouldLoopBroll) {
                    setClippingConfiguration(
                      MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clipStartMs)
                        .setEndPositionMs(clipEndMs)
                        .build(),
                    )
                  }
                }
                .build()
              val videoSourceEffects = buildList<Effect> {
                addAll(baseVideoEffects)
                add(FrameDropEffect.createDefaultFrameDropEffect(plan.videoSegment.fps.toFloat()))
              }
              EditedMediaItem.Builder(videoMediaItem)
                .apply {
                  if (speedParams != null) {
                    setSpeed(speedParams)
                  }
                }
                .setEffects(Effects(emptyList(), videoSourceEffects))
                .build()
            }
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
                          .apply {
                            if (speedParams != null) {
                              setSpeed(speedParams)
                            }
                          }
                          .build(),
                      )
                      if (segment.trailingSilenceMs > 0L) {
                        val silenceFile = prepared.silenceFilesByDuration.getValue(segment.trailingSilenceMs)
                        add(
                          EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(silenceFile)))
                            .setRemoveVideo(true)
                            .apply {
                              if (speedParams != null) {
                                setSpeed(speedParams)
                              }
                            }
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
                        .apply {
                          if (speedParams != null) {
                            setSpeed(speedParams)
                          }
                        }
                        .build(),
                    )
                  }
                }
              }
            }
          } else {
            emptyList()
          }

          val compositionBuilder = if (audioEditedItems.isNotEmpty()) {
            val shouldLoopVideo = !plan.videoSegment.usesGeneratedBackdrop &&
              !isImageSource &&
              (prepared.sourceVideoDurationMs?.let { it in 1L until plan.totalDurationMs } == true)
            val videoSequence = if (shouldLoopVideo) {
              EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
                .addItem(videoEditedItem)
                .setIsLooping(true)
                .build()
            } else {
              EditedMediaItemSequence.withVideoFrom(listOf(videoEditedItem))
            }
            val audioSequence = EditedMediaItemSequence.withAudioFrom(audioEditedItems)
            Composition.Builder(listOf(videoSequence, audioSequence))
          } else {
            val videoAndAudioSequence = EditedMediaItemSequence.withAudioAndVideoFrom(listOf(videoEditedItem))
            Composition.Builder(listOf(videoAndAudioSequence))
          }
          if (compositionVideoEffects.isNotEmpty()) {
            compositionBuilder.setEffects(Effects(emptyList(), compositionVideoEffects))
          }
          val composition = compositionBuilder.build()

          val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
              activeProgressRunnable?.let { mainHandler.removeCallbacks(it) }
              activeTransformer = null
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
              activeProgressRunnable?.let { mainHandler.removeCallbacks(it) }
              activeTransformer = null
              stagingDir.deleteRecursively()
              runCatching { request.outputFile.delete() }
              if (continuation.isActive) {
                continuation.resumeWithException(exportException)
              }
            }
          }

          val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setMuxerFactory(FrameworkMuxer.Factory())
            .addListener(listener)
            .build()
          activeTransformer = transformer

          val progressHolder = ProgressHolder()
          val progressRunnable = object : Runnable {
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
          activeProgressRunnable = progressRunnable

          continuation.invokeOnCancellation {
            mainHandler.removeCallbacks(progressRunnable)
          }

          transformer.start(composition, request.outputFile.absolutePath)
          mainHandler.post(progressRunnable)
        }
      }
      } finally {
        val pendingTransformer = activeTransformer
        val pendingRunnable = activeProgressRunnable
        if (pendingTransformer != null || pendingRunnable != null) {
          withContext(NonCancellable + Dispatchers.Main.immediate) {
            pendingRunnable?.let { mainHandler.removeCallbacks(it) }
            runCatching { pendingTransformer?.cancel() }
          }
          activeTransformer = null
          activeProgressRunnable = null
        }
      }
    } catch (t: Throwable) {
      stagingDir.deleteRecursively()
      runCatching { request.outputFile.delete() }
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
      pathOrUri.toUri()
    } else {
      Uri.fromFile(File(pathOrUri))
    }

  private data class PreparedCompositionAssets(
    val plan: StudioCompositionPlan,
    val backdropFile: File?,
    val resolvedImageMime: String?,
    val sourceVideoDurationMs: Long?,
    val silenceFilesByDuration: Map<Long, File>,
    val needsExplicitAudioSequence: Boolean,
    val portraitRect: RectF,
  )

  companion object {
    fun inferImageMimeType(
      pathOrUri: String,
      explicitMimeType: String? = null,
      resolverMimeType: String? = null,
    ): String? {
      val explicit = explicitMimeType?.trim()?.takeIf { it.isNotEmpty() }
      if (explicit != null) {
        if (explicit.startsWith("image/", ignoreCase = true)) return explicit.lowercase(Locale.US)
        if (explicit.startsWith("video/", ignoreCase = true)) return null
      }
      val resolved = resolverMimeType?.trim()?.takeIf { it.isNotEmpty() }
      if (resolved != null) {
        if (resolved.startsWith("image/", ignoreCase = true)) return resolved.lowercase(Locale.US)
        if (resolved.startsWith("video/", ignoreCase = true)) return null
      }
      val cleanPath = pathOrUri.substringBefore('?').substringBefore('#').lowercase(Locale.US)
      val ext = cleanPath.substringAfterLast('.', missingDelimiterValue = "")
      return when (ext) {
        "jpg", "jpeg" -> MimeTypes.IMAGE_JPEG
        "png" -> MimeTypes.IMAGE_PNG
        "webp" -> MimeTypes.IMAGE_WEBP
        "heic" -> MimeTypes.IMAGE_HEIC
        "heif" -> MimeTypes.IMAGE_HEIF
        "avif" -> MimeTypes.IMAGE_AVIF
        "bmp" -> MimeTypes.IMAGE_BMP
        else -> null
      }
    }
  }
}
