package com.clipstudio.core.media.avatar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.annotation.OptIn
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import java.io.File

/** One voiced stretch of the clip timeline and the talking-head frames rendered for it. */
data class AvatarFrameSegment(
  val startMs: Long,
  val frameFiles: List<File>,
)

/** Talking-head frames for a whole clip; time outside every segment shows the still portrait. */
data class AvatarFrameTrack(
  val fps: Int,
  val segments: List<AvatarFrameSegment>,
) {
  init {
    require(fps > 0) { "fps must be positive" }
  }

  /** The frame file shown at [timeMs] on the clip timeline, or null where nobody is speaking. */
  fun frameFileAt(timeMs: Long): File? {
    for (segment in segments) {
      val local = timeMs - segment.startMs
      if (local < 0L) continue
      val index = (local * fps / 1000L).toInt()
      if (index < segment.frameFiles.size) return segment.frameFiles[index]
    }
    return null
  }
}

/**
 * Draws the creator's talking-head frames over the portrait card of the studio backdrop, frame by
 * frame in step with the export timeline.
 */
@OptIn(UnstableApi::class)
class AvatarFrameSequenceOverlay(
  private val track: AvatarFrameTrack,
  private val stillPortrait: Bitmap,
  portraitRect: RectF,
  frameWidth: Int,
  frameHeight: Int,
) : BitmapOverlay() {

  private val side = portraitRect.width().toInt().coerceAtLeast(2)
  private val settings: OverlaySettings = StaticOverlaySettings.Builder()
    .setBackgroundFrameAnchor(
      portraitRect.centerX() / frameWidth * 2f - 1f,
      1f - portraitRect.centerY() / frameHeight * 2f,
    )
    .setOverlayFrameAnchor(0f, 0f)
    .build()
  private val clip = Path().apply {
    val r = side * 0.08f
    addRoundRect(RectF(0f, 0f, side.toFloat(), side.toFloat()), r, r, Path.Direction.CW)
  }
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

  private var shownFile: File? = null
  private var shown: Bitmap? = null
  private var still: Bitmap? = null

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val file = track.frameFileAt(presentationTimeUs / 1000L)
      ?: return still ?: compose(stillPortrait).also { still = it }
    shown?.let { if (file == shownFile) return it }
    val decoded = checkNotNull(BitmapFactory.decodeFile(file.absolutePath)) {
      "Talking-head frame is unreadable: ${file.name}"
    }
    val composed = compose(decoded)
    decoded.recycle()
    shownFile = file
    shown = composed
    return composed
  }

  override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

  private fun compose(source: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.clipPath(clip)
    canvas.drawBitmap(source, null, RectF(0f, 0f, side.toFloat(), side.toFloat()), paint)
    return out
  }
}
