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
import kotlin.math.roundToLong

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

/** One spoken stretch of the finished video: where it starts (output time) and the speech in it. */
data class VoicedStretch(
  val beatIndex: Int,
  val startMs: Long,
  val wavFile: File,
  val wavStartMs: Long,
  val wavEndMs: Long,
)

/**
 * Makes the talking-head frames for an export. Implemented where the avatar model lives; the
 * export only knows this contract.
 */
interface AvatarFrameTrackRenderer {
  /**
   * @return the frames for every stretch, or null when the creator has no avatar (nothing to
   * animate). Throws with a plain message when an avatar exists but its frames cannot be made.
   */
  suspend fun render(
    clipId: String,
    stretches: List<VoicedStretch>,
    outDir: File,
    onProgress: (framesDone: Int, framesTotal: Int) -> Unit,
  ): AvatarFrameTrack?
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
  playbackSpeed: Float = 1.0f,
) : BitmapOverlay() {

  private val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)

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
  private var retired: Bitmap? = null
  private var still: Bitmap? = null

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val timelineMs = ((presentationTimeUs.coerceAtLeast(0L) / 1_000.0) * safeSpeed).roundToLong()
    val file = track.frameFileAt(timelineMs)
      ?: return still ?: compose(stillPortrait).also { still = it }
    shown?.let { if (file == shownFile) return it }
    val decoded = BitmapFactory.decodeFile(file.absolutePath)
    if (decoded == null) {
      // One unreadable frame holds the previous frame (or still portrait on frame 0) instead of failing export.
      return shown ?: still ?: compose(stillPortrait).also { still = it }
    }
    val composed = compose(decoded)
    decoded.recycle()
    // The frame shown two steps ago is no longer referenced by the compositor.
    retired?.recycle()
    retired = shown
    shownFile = file
    shown = composed
    return composed
  }

  override fun release() {
    retired?.recycle()
    shown?.recycle()
    still?.recycle()
    retired = null
    shown = null
    still = null
    super.release()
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
