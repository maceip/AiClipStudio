package com.clipstudio.core.media.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MetadataRetriever
import com.clipstudio.core.media.transformer.ClipTransformerEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts thumbnail filmstrip frames from a clip's attached video URI using Media3's
 * [MetadataRetriever] for container/duration inspection paired with scaled hardware frame
 * decoding so the timeline editor renders real video thumbnails behind the trim handles.
 */
@Singleton
class FilmstripExtractor @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  @OptIn(UnstableApi::class)
  suspend fun extractThumbnails(
    mediaUri: String?,
    durationMs: Long,
    frameCount: Int = 8,
    targetWidthPx: Int = 160,
    targetHeightPx: Int = 96,
  ): List<Bitmap> = withContext(Dispatchers.IO) {
    if (mediaUri.isNullOrBlank() || frameCount <= 0) return@withContext emptyList()
    val uri = runCatching {
      if (mediaUri.startsWith("content://") || mediaUri.startsWith("file://") || mediaUri.startsWith("android.resource://")) {
        mediaUri.toUri()
      } else {
        Uri.fromFile(File(mediaUri))
      }
    }.getOrNull() ?: return@withContext emptyList()

    val resolverMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    if (ClipTransformerEngine.inferImageMimeType(mediaUri, resolverMimeType = resolverMime) != null) {
      val decoded = runCatching {
        val raw = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
          BitmapFactory.decodeFile(uri.path)
        } else {
          context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }
        raw?.let { bmp ->
          val scaled = Bitmap.createScaledBitmap(bmp, targetWidthPx.coerceAtLeast(16), targetHeightPx.coerceAtLeast(16), true)
          if (scaled !== bmp) bmp.recycle()
          scaled
        }
      }.getOrNull()
      return@withContext if (decoded != null) listOf(decoded) else emptyList()
    }

    val mediaItem = MediaItem.fromUri(uri)

    // Probe true container duration & video tracks via Media3 Inspector MetadataRetriever
    val probedMedia3DurationMs = runCatching {
      MetadataRetriever.Builder(context, mediaItem).build().use { retriever ->
        retriever.retrieveDurationUs().get(3, TimeUnit.SECONDS) / 1_000L
      }
    }.getOrNull()?.takeIf { it > 0L }

    val safeDurationMs = (probedMedia3DurationMs ?: durationMs).coerceAtLeast(1_000L)
    val frames = mutableListOf<Bitmap>()
    val mmr = MediaMetadataRetriever()
    try {
      mmr.setDataSource(context, uri)
      val mmrDurationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        ?.toLongOrNull()
        ?.takeIf { it > 0L }
        ?: safeDurationMs
      val stepUs = (mmrDurationMs.coerceAtLeast(1_000L) * 1_000L) / frameCount.coerceAtLeast(1)
      for (i in 0 until frameCount) {
        ensureActive()
        val timeUs = (i * stepUs + stepUs / 2L).coerceAtLeast(0L)
        val scaled = mmr.getScaledFrameAtTime(
          timeUs,
          MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
          targetWidthPx,
          targetHeightPx,
        )
        val frame = scaled ?: mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
          val down = Bitmap.createScaledBitmap(raw, targetWidthPx.coerceAtLeast(16), targetHeightPx.coerceAtLeast(16), true)
          if (down !== raw) raw.recycle()
          down
        }
        if (frame != null) {
          frames.add(frame)
        }
      }
    } catch (c: CancellationException) {
      frames.forEach { if (!it.isRecycled) it.recycle() }
      frames.clear()
      throw c
    } catch (_: Exception) {
      // Return any decoded frames so far; UI renders beat storyboard keyframes when empty
    } finally {
      runCatching { mmr.release() }
    }
    frames
  }
}
