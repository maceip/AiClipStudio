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
  private var enhanced512: Bitmap? = null
  private val src256 = IntArray(256 * 256)
  private val hR = FloatArray(512 * 256)
  private val hG = FloatArray(512 * 256)
  private val hB = FloatArray(512 * 256)
  private val up512 = IntArray(512 * 512)
  private val sharp512 = IntArray(512 * 512)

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
    enhanced512?.recycle()
    retired = null
    shown = null
    still = null
    enhanced512 = null
    super.release()
  }

  override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

  private fun compose(source: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.clipPath(clip)
    val drawSource = if (source.width == 256 && source.height == 256 && side > 320) {
      val target = enhanced512 ?: Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { enhanced512 = it }
      source.getPixels(src256, 0, 256, 0, 0, 256, 256)
      upscale2xBicubicAndSharpen(src256, hR, hG, hB, up512, sharp512)
      target.setPixels(sharp512, 0, 512, 0, 0, 512, 512)
      target
    } else {
      source
    }
    canvas.drawBitmap(drawSource, null, RectF(0f, 0f, side.toFloat(), side.toFloat()), paint)
    return out
  }

  companion object {
    private fun crWeights(t: Float): FloatArray {
      val t2 = t * t
      val t3 = t2 * t
      return floatArrayOf(
        -0.5f * t + t2 - 0.5f * t3,
        1.0f - 2.5f * t2 + 1.5f * t3,
        0.5f * t + 2.0f * t2 - 1.5f * t3,
        -0.5f * t2 + 0.5f * t3,
      )
    }

    private val W25 = crWeights(0.25f)
    private val W75 = crWeights(0.75f)

    /** 2x Catmull-Rom bicubic upscale (256->512) + subtle edge-aware luminance USM for crisp eyes/lips/beard. */
    internal fun upscale2xBicubicAndSharpen(
      src: IntArray,
      hR: FloatArray,
      hG: FloatArray,
      hB: FloatArray,
      up: IntArray,
      dst: IntArray,
    ) {
      val sw = 256
      val sh = 256
      val dw = 512
      val dh = 512
      for (y in 0 until sh) {
        val sRow = y * sw
        val hRow = y * dw
        for (x in 0 until sw) {
          val x0 = (x - 1).coerceAtLeast(0)
          val x1 = x
          val x2 = (x + 1).coerceAtMost(sw - 1)
          val x3 = (x + 2).coerceAtMost(sw - 1)
          val c0 = src[sRow + x0]; val c1 = src[sRow + x1]; val c2 = src[sRow + x2]; val c3 = src[sRow + x3]
          val r0 = ((c0 shr 16) and 0xFF).toFloat(); val g0 = ((c0 shr 8) and 0xFF).toFloat(); val b0 = (c0 and 0xFF).toFloat()
          val r1 = ((c1 shr 16) and 0xFF).toFloat(); val g1 = ((c1 shr 8) and 0xFF).toFloat(); val b1 = (c1 and 0xFF).toFloat()
          val r2 = ((c2 shr 16) and 0xFF).toFloat(); val g2 = ((c2 shr 8) and 0xFF).toFloat(); val b2 = (c2 and 0xFF).toFloat()
          val r3 = ((c3 shr 16) and 0xFF).toFloat(); val g3 = ((c3 shr 8) and 0xFF).toFloat(); val b3 = (c3 and 0xFF).toFloat()
          val dx0 = x shl 1
          hR[hRow + dx0] = r0 * W25[0] + r1 * W25[1] + r2 * W25[2] + r3 * W25[3]
          hG[hRow + dx0] = g0 * W25[0] + g1 * W25[1] + g2 * W25[2] + g3 * W25[3]
          hB[hRow + dx0] = b0 * W25[0] + b1 * W25[1] + b2 * W25[2] + b3 * W25[3]
          hR[hRow + dx0 + 1] = r0 * W75[0] + r1 * W75[1] + r2 * W75[2] + r3 * W75[3]
          hG[hRow + dx0 + 1] = g0 * W75[0] + g1 * W75[1] + g2 * W75[2] + g3 * W75[3]
          hB[hRow + dx0 + 1] = b0 * W75[0] + b1 * W75[1] + b2 * W75[2] + b3 * W75[3]
        }
      }
      for (y in 0 until sh) {
        val y0 = (y - 1).coerceAtLeast(0) * dw
        val y1 = y * dw
        val y2 = (y + 1).coerceAtMost(sh - 1) * dw
        val y3 = (y + 2).coerceAtMost(sh - 1) * dw
        val dRow0 = (y shl 1) * dw
        val dRow1 = ((y shl 1) + 1) * dw
        for (x in 0 until dw) {
          val r0 = (hR[y0 + x] * W25[0] + hR[y1 + x] * W25[1] + hR[y2 + x] * W25[2] + hR[y3 + x] * W25[3]).toInt().coerceIn(0, 255)
          val g0 = (hG[y0 + x] * W25[0] + hG[y1 + x] * W25[1] + hG[y2 + x] * W25[2] + hG[y3 + x] * W25[3]).toInt().coerceIn(0, 255)
          val b0 = (hB[y0 + x] * W25[0] + hB[y1 + x] * W25[1] + hB[y2 + x] * W25[2] + hB[y3 + x] * W25[3]).toInt().coerceIn(0, 255)
          up[dRow0 + x] = (0xFF shl 24) or (r0 shl 16) or (g0 shl 8) or b0
          val r1 = (hR[y0 + x] * W75[0] + hR[y1 + x] * W75[1] + hR[y2 + x] * W75[2] + hR[y3 + x] * W75[3]).toInt().coerceIn(0, 255)
          val g1 = (hG[y0 + x] * W75[0] + hG[y1 + x] * W75[1] + hG[y2 + x] * W75[2] + hG[y3 + x] * W75[3]).toInt().coerceIn(0, 255)
          val b1 = (hB[y0 + x] * W75[0] + hB[y1 + x] * W75[1] + hB[y2 + x] * W75[2] + hB[y3 + x] * W75[3]).toInt().coerceIn(0, 255)
          up[dRow1 + x] = (0xFF shl 24) or (r1 shl 16) or (g1 shl 8) or b1
        }
      }
      System.arraycopy(up, 0, dst, 0, dw * dh)
      val amount = 0.55f
      for (y in 1 until dh - 1) {
        val row = y * dw
        val upRow = (y - 1) * dw
        val dnRow = (y + 1) * dw
        for (x in 1 until dw - 1) {
          val c = up[row + x]
          val r = (c shr 16) and 0xFF
          val g = (c shr 8) and 0xFF
          val b = c and 0xFF
          val lum = 0.299f * r + 0.587f * g + 0.114f * b
          val blur = (
            luma(up[upRow + x - 1]) + 2f * luma(up[upRow + x]) + luma(up[upRow + x + 1]) +
              2f * luma(up[row + x - 1]) + 4f * lum + 2f * luma(up[row + x + 1]) +
              luma(up[dnRow + x - 1]) + 2f * luma(up[dnRow + x]) + luma(up[dnRow + x + 1])
            ) / 16f
          val diff = lum - blur
          if (kotlin.math.abs(diff) > 2.5f) {
            val delta = (diff * amount).toInt()
            val nr = (r + delta).coerceIn(0, 255)
            val ng = (g + delta).coerceIn(0, 255)
            val nb = (b + delta).coerceIn(0, 255)
            dst[row + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
          }
        }
      }
    }

    private fun luma(px: Int): Float =
      0.299f * ((px shr 16) and 0xFF) + 0.587f * ((px shr 8) and 0xFF) + 0.114f * (px and 0xFF)
  }
}
