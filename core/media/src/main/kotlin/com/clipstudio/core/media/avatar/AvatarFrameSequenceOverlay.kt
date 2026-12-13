package com.clipstudio.core.media.avatar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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
  val sourceStartMs: Long = 0,
  val durationMs: Long = Long.MAX_VALUE,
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
      if (local < 0L || local >= segment.durationMs) continue
      val index = ((local + segment.sourceStartMs) * fps / 1000L).toInt()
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
 * Draws the creator's talking-head frames over the studio backdrop in lockstep with the export
 * timeline. Supports both:
 *  - Full-bleed edge-to-edge studio framing (subtle cinema push-in + silky obsidian lower scrim)
 *  - True `M_c2o` high-res paste-back (feathered elliptical alpha blend back onto original photo)
 */
@OptIn(UnstableApi::class)
class AvatarFrameSequenceOverlay(
  private val track: AvatarFrameTrack,
  private val stillPortrait: Bitmap,
  portraitRect: RectF,
  frameWidth: Int,
  frameHeight: Int,
  playbackSpeed: Float = 1.0f,
  private val isFullResPasteBack: Boolean = false,
  private val totalDurationMs: Long = 0L,
) : BitmapOverlay() {

  private val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)

  private val fullRect = RectF(portraitRect)
  private val visibleRect = RectF(
    portraitRect.left.coerceIn(0f, frameWidth.toFloat()),
    portraitRect.top.coerceIn(0f, frameHeight.toFloat()),
    portraitRect.right.coerceIn(0f, frameWidth.toFloat()),
    portraitRect.bottom.coerceIn(0f, frameHeight.toFloat()),
  )
  private val overlayW = visibleRect.width().toInt().coerceAtLeast(2)
  private val overlayH = visibleRect.height().toInt().coerceAtLeast(2)
  private val upscaleSide = maxOf(overlayW, overlayH).coerceIn(256, 1080)

  private val settings: OverlaySettings = StaticOverlaySettings.Builder()
    .setBackgroundFrameAnchor(
      visibleRect.centerX() / frameWidth.coerceAtLeast(1) * 2f - 1f,
      1f - visibleRect.centerY() / frameHeight.coerceAtLeast(1) * 2f,
    )
    .setOverlayFrameAnchor(0f, 0f)
    .build()

  private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
  }

  private val lowerScrimPaint: Paint? = if (!isFullResPasteBack) {
    val fadeTop = overlayH * 0.62f
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = LinearGradient(
        0f,
        fadeTop,
        0f,
        overlayH.toFloat(),
        intArrayOf(0x00080B09, 0x60080B09, 0xD8080B09.toInt(), 0xFF080B09.toInt()),
        floatArrayOf(0f, 0.42f, 0.80f, 1f),
        Shader.TileMode.CLAMP,
      )
    }
  } else {
    null
  }

  private var featherMask: Bitmap? = null
  private var shownFile: File? = null
  private var shown: Bitmap? = null
  private var retired: Bitmap? = null
  private var still: Bitmap? = null
  private var lanczosBuf: LanczosUpscaler? = null

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val timelineMs = ((presentationTimeUs.coerceAtLeast(0L) / 1_000.0) * safeSpeed).roundToLong()
    val file = track.frameFileAt(timelineMs)
      ?: return still ?: run {
        // The unmodified high-resolution portrait is already on the backdrop.
        if (isFullResPasteBack) Bitmap.createBitmap(overlayW, overlayH, Bitmap.Config.ARGB_8888)
        else compose(stillPortrait, timelineMs)
      }.also { still = it }
    shown?.let { if (file == shownFile) return it }
    val decoded = BitmapFactory.decodeFile(file.absolutePath)
    if (decoded == null) {
      // One unreadable frame holds the previous frame (or still portrait on frame 0) instead of failing export.
      return shown ?: still ?: compose(stillPortrait, timelineMs).also { still = it }
    }
    val composed = compose(decoded, timelineMs)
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
    featherMask?.recycle()
    lanczosBuf?.release()
    retired = null
    shown = null
    still = null
    featherMask = null
    lanczosBuf = null
    super.release()
  }

  override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

  private fun ensureFeatherMask(): Bitmap {
    featherMask?.let { if (!it.isRecycled) return it }
    val bmp = Bitmap.createBitmap(overlayW, overlayH, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    // Clipping at an output edge must not move the center of the face mask.
    val cx = fullRect.centerX() - visibleRect.left
    val cy = fullRect.centerY() - visibleRect.top
    val rx = fullRect.width() * 0.50f
    val ry = fullRect.height() * 0.50f
    val grad = RadialGradient(
      cx,
      cy,
      maxOf(rx, ry).coerceAtLeast(1f),
      intArrayOf(Color.WHITE, Color.WHITE, 0xCCFFFFFF.toInt(), 0x00FFFFFF),
      floatArrayOf(0f, 0.70f, 0.86f, 0.99f),
      Shader.TileMode.CLAMP,
    )
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = grad }
    c.save()
    c.scale(1f, (ry / rx.coerceAtLeast(1f)), cx, cy)
    c.drawCircle(cx, cy, rx, p)
    c.restore()
    // On the 256px network output, rows around 224 can contain a strip of corrupt
    // pixels across the shoulders. Restore the original portrait below the jaw.
    val top = fullRect.top - visibleRect.top
    val fade = Paint().apply {
      shader = LinearGradient(0f, top + fullRect.height() * 0.79f,
        0f, top + fullRect.height() * 0.85f, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
      xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    c.drawRect(0f, 0f, overlayW.toFloat(), overlayH.toFloat(), fade)
    featherMask = bmp
    return bmp
  }

  private fun compose(source: Bitmap, timelineMs: Long): Bitmap {
    val out = Bitmap.createBitmap(overlayW, overlayH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val drawSource = if (source.width == 256 && source.height == 256 && upscaleSide > 320) {
      val up = lanczosBuf ?: LanczosUpscaler(256, upscaleSide).also { lanczosBuf = it }
      up.upscaleAndClarify(source)
    } else {
      source
    }

    val relLeft = fullRect.left - visibleRect.left
    val relTop = fullRect.top - visibleRect.top
    val relRight = fullRect.right - visibleRect.left
    val relBottom = fullRect.bottom - visibleRect.top

    if (isFullResPasteBack) {
      canvas.drawBitmap(drawSource, null, RectF(relLeft, relTop, relRight, relBottom), paint)
      canvas.drawBitmap(ensureFeatherMask(), 0f, 0f, maskPaint)
    } else {
      // Subtle slow cinema A-cam push-in anchored at top-center so hair never detaches from top edge
      val progress = if (totalDurationMs > 1_000L) {
        (timelineMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
      } else {
        0f
      }
      val zoom = 1.03f + 0.045f * progress
      val dstW = (relRight - relLeft) * zoom
      val dstH = (relBottom - relTop) * zoom
      val cx = (relLeft + relRight) * 0.5f
      val zoomedDst = RectF(
        cx - dstW * 0.5f,
        relTop,
        cx + dstW * 0.5f,
        relTop + dstH,
      )
      canvas.drawBitmap(drawSource, null, zoomedDst, paint)
      lowerScrimPaint?.let { scrim ->
        canvas.drawRect(0f, overlayH * 0.62f, overlayW.toFloat(), overlayH.toFloat(), scrim)
      }
    }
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
