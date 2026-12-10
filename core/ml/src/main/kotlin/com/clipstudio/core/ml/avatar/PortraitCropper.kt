package com.clipstudio.core.ml.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.media.FaceDetector
import android.net.Uri
import com.clipstudio.core.model.AvatarStyle
import kotlin.math.roundToInt

data class PortraitCropResult(
  val bitmap256: Bitmap,
  val faceDetected: Boolean,
  val cropRect: Rect,
  val confidence: Float,
)

/**
 * Produces centered 256x256 portrait crops for Ditto TalkingHead enrollment using
 * Android's built-in [FaceDetector] (via an `RGB_565` detection buffer) with
 * a center-upper framing fallback when no face bounds are detected.
 */
object PortraitCropper {
  const val TARGET_SIZE = 256
  private const val MAX_DETECT_DIM = 768

  fun cropPortrait256(source: Bitmap): Bitmap = cropPortraitWithMetadata(source).bitmap256

  fun cropPortraitWithMetadata(source: Bitmap): PortraitCropResult {
    require(source.width > 0 && source.height > 0) {
      "Cannot crop empty portrait bitmap (${source.width}x${source.height})"
    }

    val softwareSource = ensureSoftwareBitmap(source)
    val srcW = softwareSource.width
    val srcH = softwareSource.height

    val (rgb565, scaleX, scaleY) = toDetectionRgb565(softwareSource)
    val faces = arrayOfNulls<FaceDetector.Face>(1)
    val foundCount = runCatching {
      FaceDetector(rgb565.width, rgb565.height, 1).findFaces(rgb565, faces)
    }.getOrDefault(0)
    rgb565.recycle()

    val face = if (foundCount > 0) faces[0] else null
    val cropRect: Rect
    val faceDetected: Boolean
    val confidence: Float

    if (face != null && face.eyesDistance() > 2f) {
      faceDetected = true
      confidence = face.confidence()
      val mid = PointF()
      face.getMidPoint(mid)
      val midX = mid.x / scaleX
      val midY = mid.y / scaleY
      val avgScale = (scaleX + scaleY) * 0.5f
      val eyeDist = face.eyesDistance() / avgScale

      // Ditto / LivePortrait expects head + upper shoulders (~4.8x inter-ocular distance),
      // with eye line slightly above the crop's vertical midpoint.
      val maxSquare = minOf(srcW, srcH)
      val side = (eyeDist * 4.8f).roundToInt().coerceIn(minOf(TARGET_SIZE, maxSquare), maxSquare)
      val centerY = midY + eyeDist * 0.25f
      val left = (midX - side / 2f).roundToInt().coerceIn(0, (srcW - side).coerceAtLeast(0))
      val top = (centerY - side / 2f).roundToInt().coerceIn(0, (srcH - side).coerceAtLeast(0))
      cropRect = Rect(left, top, left + side, top + side)
    } else {
      faceDetected = false
      confidence = 0f
      // Center-upper framing fallback when no face bounds are detected
      val side = minOf(srcW, srcH)
      val left = ((srcW - side) / 2f).roundToInt().coerceIn(0, (srcW - side).coerceAtLeast(0))
      val top = ((srcH - side) * 0.25f).roundToInt().coerceIn(0, (srcH - side).coerceAtLeast(0))
      cropRect = Rect(left, top, left + side, top + side)
    }

    val cropped = Bitmap.createBitmap(TARGET_SIZE, TARGET_SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(cropped)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(
      softwareSource,
      cropRect,
      Rect(0, 0, TARGET_SIZE, TARGET_SIZE),
      paint,
    )
    if (softwareSource !== source) {
      softwareSource.recycle()
    }

    return PortraitCropResult(
      bitmap256 = cropped,
      faceDetected = faceDetected,
      cropRect = cropRect,
      confidence = confidence,
    )
  }

  fun decodeAndCropPortrait256(context: Context, uri: Uri): PortraitCropResult {
    val imageSource = ImageDecoder.createSource(context.contentResolver, uri)
    val decoded = ImageDecoder.decodeBitmap(imageSource) { decoder, _, _ ->
      decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
      decoder.isMutableRequired = false
    }
    return try {
      cropPortraitWithMetadata(decoded)
    } finally {
      decoded.recycle()
    }
  }

  /**
   * Generates a clean studio anchor portrait bitmap (320x384) suitable for
   * [cropPortraitWithMetadata] when the user enrolls the default anchor portrait.
   */
  fun createAnchorPortraitSample(avatarStyle: AvatarStyle = AvatarStyle.NEWSROOM_ANCHOR): Bitmap {
    val w = 320
    val h = 384
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)

    val bgBase = avatarStyle.studioPaletteHex.toInt()
    val bgTop = Color.argb(
      255,
      ((Color.red(bgBase) + 22).coerceAtMost(255)),
      ((Color.green(bgBase) + 26).coerceAtMost(255)),
      ((Color.blue(bgBase) + 24).coerceAtMost(255)),
    )
    val bgPaint = Paint().apply {
      shader = LinearGradient(
        0f,
        0f,
        0f,
        h.toFloat(),
        bgTop,
        bgBase,
        Shader.TileMode.CLAMP,
      )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

    // Jacket / shoulders
    val suitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(34, 40, 48) }
    canvas.drawOval(RectF(44f, 250f, w - 44f, h + 64f), suitPaint)

    // Shirt collar
    val collarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(232, 236, 240) }
    canvas.drawOval(RectF(124f, 246f, 196f, 316f), collarPaint)

    // Neck + Face
    val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(218, 174, 146) }
    canvas.drawRect(RectF(138f, 206f, 182f, 270f), skinPaint)
    canvas.drawOval(RectF(96f, 78f, 224f, 234f), skinPaint)

    // Hair
    val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(38, 32, 30) }
    canvas.drawArc(RectF(94f, 68f, 226f, 166f), 180f, 180f, true, hairPaint)

    // Eyes, brows, nose shadow, lips
    val eyeWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(245, 245, 245) }
    val iris = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(42, 38, 36) }
    canvas.drawOval(RectF(122f, 134f, 144f, 148f), eyeWhite)
    canvas.drawOval(RectF(176f, 134f, 198f, 148f), eyeWhite)
    canvas.drawCircle(133f, 141f, 5f, iris)
    canvas.drawCircle(187f, 141f, 5f, iris)

    val browPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(44, 34, 30)
      strokeWidth = 4f
      setStyle(Paint.Style.STROKE)
    }
    canvas.drawLine(118f, 126f, 146f, 124f, browPaint)
    canvas.drawLine(174f, 124f, 202f, 126f, browPaint)

    val nosePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(188, 142, 116)
      strokeWidth = 3f
      setStyle(Paint.Style.STROKE)
    }
    canvas.drawLine(160f, 140f, 157f, 174f, nosePaint)

    val lipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(174, 88, 86) }
    canvas.drawOval(RectF(140f, 190f, 180f, 202f), lipPaint)

    return bmp
  }

  private fun ensureSoftwareBitmap(source: Bitmap): Bitmap {
    if (source.config != Bitmap.Config.HARDWARE) return source
    return source.copy(Bitmap.Config.ARGB_8888, false)
  }

  private data class DetectionBuffer(
    val bitmap: Bitmap,
    val scaleX: Float,
    val scaleY: Float,
  )

  private fun toDetectionRgb565(source: Bitmap): DetectionBuffer {
    val srcW = source.width
    val srcH = source.height
    val maxSide = maxOf(srcW, srcH)
    val baseScale = if (maxSide > MAX_DETECT_DIM) {
      MAX_DETECT_DIM.toFloat() / maxSide.toFloat()
    } else {
      1f
    }
    // FaceDetector operates on RGB_565 and expects an even width >= 2
    val rawW = (srcW * baseScale).roundToInt().coerceAtLeast(2)
    val detW = if (rawW % 2 == 0) rawW else (rawW - 1).coerceAtLeast(2)
    val detH = (srcH * baseScale).roundToInt().coerceAtLeast(2)
    val rgb565 = Bitmap.createBitmap(detW, detH, Bitmap.Config.RGB_565)
    val canvas = Canvas(rgb565)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(source, Rect(0, 0, srcW, srcH), Rect(0, 0, detW, detH), paint)
    return DetectionBuffer(
      bitmap = rgb565,
      scaleX = detW.toFloat() / srcW.toFloat(),
      scaleY = detH.toFloat() / srcH.toFloat(),
    )
  }
}
