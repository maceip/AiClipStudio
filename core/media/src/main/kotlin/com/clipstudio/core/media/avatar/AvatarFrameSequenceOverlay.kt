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
  private var lanczosBuf: LanczosUpscaler? = null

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
    lanczosBuf?.release()
    retired = null
    shown = null
    still = null
    lanczosBuf = null
    super.release()
  }

  override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

  private fun compose(source: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.clipPath(clip)
    val drawSource = if (source.width == 256 && source.height == 256 && side > 320) {
      val up = lanczosBuf ?: LanczosUpscaler(256, side).also { lanczosBuf = it }
      up.upscaleAndClarify(source)
    } else {
      source
    }
    canvas.drawBitmap(drawSource, null, RectF(0f, 0f, side.toFloat(), side.toFloat()), paint)
    return out
  }

  /**
   * Single-pass separable 6-tap Lanczos-3 upscaler (256 -> dstSide directly, zero double-resampling)
   * + soft-thresholded dual-scale luminance micro-clarity (fine r=1.5 + local clarity r=3.5, clamped +-22).
   * Preallocates all scratch buffers once for zero per-frame GC churn.
   */
  internal class LanczosUpscaler(private val srcSize: Int, private val dstSize: Int) {
    private val outBmp = Bitmap.createBitmap(dstSize, dstSize, Bitmap.Config.ARGB_8888)
    private val srcPx = IntArray(srcSize * srcSize)
    private val hR = FloatArray(srcSize * dstSize)
    private val hG = FloatArray(srcSize * dstSize)
    private val hB = FloatArray(srcSize * dstSize)
    private val upPx = IntArray(dstSize * dstSize)
    private val dstPx = IntArray(dstSize * dstSize)
    private val lum = FloatArray(dstSize * dstSize)
    private val tmp1 = FloatArray(dstSize * dstSize)
    private val blurFine = FloatArray(dstSize * dstSize)
    private val blurMed = FloatArray(dstSize * dstSize)
    private val tapIdx = IntArray(dstSize * 6)
    private val tapW = FloatArray(dstSize * 6)

    init {
      buildLanczos3Table(srcSize, dstSize, tapIdx, tapW)
    }

    fun upscaleAndClarify(source: Bitmap): Bitmap {
      source.getPixels(srcPx, 0, srcSize, 0, 0, srcSize, srcSize)
      upscaleAndClarifyPixels(srcPx, srcSize, dstSize, tapIdx, tapW, hR, hG, hB, upPx, lum, tmp1, blurFine, blurMed, dstPx)
      outBmp.setPixels(dstPx, 0, dstSize, 0, 0, dstSize, dstSize)
      return outBmp
    }

    fun release() {
      if (!outBmp.isRecycled) outBmp.recycle()
    }
  }

  companion object {
    internal fun buildLanczos3Table(srcSize: Int, dstSize: Int, tapIdx: IntArray, tapW: FloatArray) {
      val scale = srcSize.toDouble() / dstSize.toDouble()
      for (d in 0 until dstSize) {
        val center = (d + 0.5) * scale - 0.5
        val left = kotlin.math.floor(center).toInt() - 2
        var sum = 0.0
        val base = d * 6
        for (k in 0 until 6) {
          val s = left + k
          val x = center - s
          val w = lanczos3(x)
          tapIdx[base + k] = s.coerceIn(0, srcSize - 1)
          tapW[base + k] = w.toFloat()
          sum += w
        }
        if (sum > 1e-9) {
          val inv = (1.0 / sum).toFloat()
          for (k in 0 until 6) tapW[base + k] *= inv
        }
      }
    }

    private fun lanczos3(x: Double): Double {
      val ax = kotlin.math.abs(x)
      if (ax < 1e-8) return 1.0
      if (ax >= 3.0) return 0.0
      val pix = Math.PI * ax
      val pix3 = pix / 3.0
      return (kotlin.math.sin(pix) / pix) * (kotlin.math.sin(pix3) / pix3)
    }

    internal fun upscaleAndClarifyPixels(
      srcPx: IntArray,
      srcSize: Int,
      dstSize: Int,
      tapIdx: IntArray,
      tapW: FloatArray,
      hR: FloatArray,
      hG: FloatArray,
      hB: FloatArray,
      upPx: IntArray,
      lum: FloatArray,
      tmp1: FloatArray,
      blurFine: FloatArray,
      blurMed: FloatArray,
      dstPx: IntArray,
    ) {
      // 1. Horizontal Lanczos-3 (srcSize x srcSize -> srcSize x dstSize)
      for (y in 0 until srcSize) {
        val sRow = y * srcSize
        val hRow = y * dstSize
        for (dx in 0 until dstSize) {
          val tb = dx * 6
          var r = 0f; var g = 0f; var b = 0f
          for (k in 0 until 6) {
            val px = srcPx[sRow + tapIdx[tb + k]]
            val w = tapW[tb + k]
            r += ((px shr 16) and 0xFF) * w
            g += ((px shr 8) and 0xFF) * w
            b += (px and 0xFF) * w
          }
          hR[hRow + dx] = r
          hG[hRow + dx] = g
          hB[hRow + dx] = b
        }
      }
      // 2. Vertical Lanczos-3 (srcSize x dstSize -> dstSize x dstSize) + luminance extract
      for (dy in 0 until dstSize) {
        val tb = dy * 6
        val r0 = tapIdx[tb] * dstSize; val w0 = tapW[tb]
        val r1 = tapIdx[tb + 1] * dstSize; val w1 = tapW[tb + 1]
        val r2 = tapIdx[tb + 2] * dstSize; val w2 = tapW[tb + 2]
        val r3 = tapIdx[tb + 3] * dstSize; val w3 = tapW[tb + 3]
        val r4 = tapIdx[tb + 4] * dstSize; val w4 = tapW[tb + 4]
        val r5 = tapIdx[tb + 5] * dstSize; val w5 = tapW[tb + 5]
        val dRow = dy * dstSize
        for (dx in 0 until dstSize) {
          val rv = (hR[r0 + dx] * w0 + hR[r1 + dx] * w1 + hR[r2 + dx] * w2 + hR[r3 + dx] * w3 + hR[r4 + dx] * w4 + hR[r5 + dx] * w5).toInt().coerceIn(0, 255)
          val gv = (hG[r0 + dx] * w0 + hG[r1 + dx] * w1 + hG[r2 + dx] * w2 + hG[r3 + dx] * w3 + hG[r4 + dx] * w4 + hG[r5 + dx] * w5).toInt().coerceIn(0, 255)
          val bv = (hB[r0 + dx] * w0 + hB[r1 + dx] * w1 + hB[r2 + dx] * w2 + hB[r3 + dx] * w3 + hB[r4 + dx] * w4 + hB[r5 + dx] * w5).toInt().coerceIn(0, 255)
          upPx[dRow + dx] = (0xFF shl 24) or (rv shl 16) or (gv shl 8) or bv
          lum[dRow + dx] = 0.299f * rv + 0.587f * gv + 0.114f * bv
        }
      }
      // 3. Separable box-approx Gaussian blur on luminance: fine (r=2) and medium clarity (r=4)
      separableBoxBlur(lum, tmp1, blurFine, dstSize, radius = 2)
      separableBoxBlur(blurFine, tmp1, blurMed, dstSize, radius = 3)
      // 4. Soft-thresholded dual-scale luminance micro-clarity (no halo, natural skin!)
      val total = dstSize * dstSize
      for (i in 0 until total) {
        val dFine = lum[i] - blurFine[i]
        val dMed = lum[i] - blurMed[i]
        val mask = ((kotlin.math.abs(dFine) - 1.8f) / 3.0f).coerceIn(0f, 1f)
        val delta = (0.85f * dFine * mask + 0.22f * dMed).coerceIn(-22f, 22f).toInt()
        if (delta == 0) {
          dstPx[i] = upPx[i]
        } else {
          val c = upPx[i]
          val nr = (((c shr 16) and 0xFF) + delta).coerceIn(0, 255)
          val ng = (((c shr 8) and 0xFF) + delta).coerceIn(0, 255)
          val nb = ((c and 0xFF) + delta).coerceIn(0, 255)
          dstPx[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
      }
    }

    private fun separableBoxBlur(src: FloatArray, tmp: FloatArray, dst: FloatArray, n: Int, radius: Int) {
      val inv = 1f / (2 * radius + 1)
      // Horizontal running sum
      for (y in 0 until n) {
        val row = y * n
        var sum = src[row] * (radius + 1)
        for (k in 1..radius) sum += src[row + k.coerceAtMost(n - 1)]
        for (x in 0 until n) {
          tmp[row + x] = sum * inv
          val addX = (x + radius + 1).coerceAtMost(n - 1)
          val subX = (x - radius).coerceAtLeast(0)
          sum += src[row + addX] - src[row + subX]
        }
      }
      // Vertical running sum
      for (x in 0 until n) {
        var sum = tmp[x] * (radius + 1)
        for (k in 1..radius) sum += tmp[k.coerceAtMost(n - 1) * n + x]
        for (y in 0 until n) {
          dst[y * n + x] = sum * inv
          val addY = (y + radius + 1).coerceAtMost(n - 1)
          val subY = (y - radius).coerceAtLeast(0)
          sum += tmp[addY * n + x] - tmp[subY * n + x]
        }
      }
    }

    /** Backwards-compatible 2x wrapper for existing callers/tests. */
    internal fun upscale2xBicubicAndSharpen(
      src: IntArray,
      hR: FloatArray,
      hG: FloatArray,
      hB: FloatArray,
      up: IntArray,
      dst: IntArray,
    ) {
      val tapIdx = IntArray(512 * 6)
      val tapW = FloatArray(512 * 6)
      buildLanczos3Table(256, 512, tapIdx, tapW)
      val lum = FloatArray(512 * 512)
      val tmp1 = FloatArray(512 * 512)
      val bFine = FloatArray(512 * 512)
      val bMed = FloatArray(512 * 512)
      upscaleAndClarifyPixels(src, 256, 512, tapIdx, tapW, hR, hG, hB, up, lum, tmp1, bFine, bMed, dst)
    }
  }
}
