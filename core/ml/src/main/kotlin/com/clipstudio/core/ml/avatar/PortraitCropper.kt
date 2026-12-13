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
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

data class PortraitCropResult(
  val bitmap256: Bitmap,
  val faceDetected: Boolean,
  val cropRect: Rect,
  val confidence: Float,
  val sourceWidth: Int = 0,
  val sourceHeight: Int = 0,
  val faceCount: Int = 0,
  val eyeDistance: Float = 0f,
  val eyeX: Float = 0f,
  val eyeY: Float = 0f,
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

  fun sampleFace(source: Bitmap, rect: Rect, legacySampling: Boolean = false): Bitmap {
    require(rect.width() > 0 && rect.width() == rect.height() && Rect(0, 0, source.width, source.height).contains(rect))
    // One bilinear fetch skips fine detail when a camera crop spans many model pixels.
    var side = TARGET_SIZE
    if (!legacySampling) while (side * 2 < rect.width()) side *= 2
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    var input = source
    var region = rect
    while (true) {
      val next = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
      val dst = Rect(0, 0, side, side)
      Canvas(next).drawBitmap(input, region, dst, paint)
      if (input !== source) input.recycle()
      if (side == TARGET_SIZE) return next
      input = next
      region = dst
      side /= 2
    }
  }

  fun cropPortraitWithMetadata(source: Bitmap, legacySampling: Boolean = false): PortraitCropResult {
    require(source.width > 0 && source.height > 0) {
      "Cannot crop empty portrait bitmap (${source.width}x${source.height})"
    }

    val softwareSource = ensureSoftwareBitmap(source)
    val srcW = softwareSource.width
    val srcH = softwareSource.height

    val (rgb565, scaleX, scaleY) = toDetectionRgb565(softwareSource)
    val faces = arrayOfNulls<FaceDetector.Face>(2)
    val foundCount = runCatching {
      FaceDetector(rgb565.width, rgb565.height, 2).findFaces(rgb565, faces)
    }.getOrDefault(0)
    rgb565.recycle()

    val face = if (foundCount > 0) faces[0] else null
    val cropRect: Rect
    val mid = PointF()
    var eyeDistance = 0f
    val faceDetected: Boolean
    val confidence: Float

    if (face != null && face.eyesDistance() > 2f) {
      faceDetected = true
      confidence = face.confidence()
      face.getMidPoint(mid)
      val midX = mid.x / scaleX
      val midY = mid.y / scaleY
      val avgScale = (scaleX + scaleY) * 0.5f
      val eyeDist = face.eyesDistance() / avgScale
      eyeDistance = eyeDist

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

    val cropped = sampleFace(softwareSource, cropRect, legacySampling)
    if (softwareSource !== source) {
      softwareSource.recycle()
    }

    return PortraitCropResult(
      bitmap256 = cropped,
      faceDetected = faceDetected,
      cropRect = cropRect,
      confidence = confidence,
      sourceWidth = srcW,
      sourceHeight = srcH,
      faceCount = foundCount,
      eyeDistance = eyeDistance,
      eyeX = mid.x / scaleX,
      eyeY = mid.y / scaleY,
    )
  }

  const val SOURCE_PORTRAIT_FILE = "source_portrait.jpg"
  const val CROP_META_FILE = "crop_rect.txt"

  /**
   * Decodes the full-resolution portrait from [uri], crops the 256×256 Ditto face region, and
   * persists an upright full-res `source_portrait.jpg` + `crop_rect.txt` into [enrollDir] so
   * exports can perform seamless `M_c2o` high-resolution paste-back onto the original portrait.
   */
  fun decodeCropAndPersistSource(
    context: Context,
    uri: Uri,
    enrollDir: File,
    maxSourceDim: Int = 1920,
  ): PortraitCropResult {
    val imageSource = ImageDecoder.createSource(context.contentResolver, uri)
    val decoded = ImageDecoder.decodeBitmap(imageSource) { decoder, info, _ ->
      decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
      decoder.isMutableRequired = false
      val w = info.size.width
      val h = info.size.height
      val maxDim = maxOf(w, h)
      if (maxDim > maxSourceDim && maxDim > 0) {
        val scale = maxSourceDim.toFloat() / maxDim.toFloat()
        decoder.setTargetSize(
          (w * scale).roundToInt().coerceAtLeast(256),
          (h * scale).roundToInt().coerceAtLeast(256),
        )
      }
    }
    return try {
      val result = cropPortraitWithMetadata(decoded)
      if (result.faceDetected) {
        runCatching {
          enrollDir.mkdirs()
          val srcFile = File(enrollDir, SOURCE_PORTRAIT_FILE)
          FileOutputStream(srcFile).use { out ->
            decoded.compress(Bitmap.CompressFormat.JPEG, 94, out)
          }
          val r = result.cropRect
          File(enrollDir, CROP_META_FILE).writeText(
            "${r.left},${r.top},${r.right},${r.bottom},${decoded.width},${decoded.height}",
          )
        }
      }
      result
    } finally {
      decoded.recycle()
    }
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
