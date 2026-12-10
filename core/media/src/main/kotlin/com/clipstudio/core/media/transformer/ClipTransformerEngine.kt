package com.clipstudio.core.media.transformer

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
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
        .setUri(Uri.parse(request.sourceVideoUri))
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
        mainHandler.post { transformer.cancel() }
      }

      transformer.start(editedMediaItem, request.outputFile.absolutePath)
      mainHandler.post(progressRunnable)
    }
  }
}
