package com.clipstudio.core.ml.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/** Comparison only: deform the decoder's own pixels, never substitute a photographed mouth. */
class MouthLimits private constructor(private val opening: Float, private val width: Float) {
  init {
    require(opening.isFinite() && opening > 0 && width.isFinite() && width > 0)
  }

  fun scaleFor(face: FaceMapping): Pair<Float, Float> =
    minOf(1f, width / face.width) to minOf(1f, opening / face.opening)

  /** Anchor the deformation to the corners, nose and chin of this frame, in face-local axes. */
  private fun constrain(bitmap: Bitmap, face: FaceMapping): Bitmap {
    val (horizontal, vertical) = scaleFor(face)
    if (horizontal == 1f && vertical == 1f) return bitmap
    val size = bitmap.width
    val factor = size / 256f
    fun x(i: Int) = face.points[i * 3] * factor
    fun y(i: Int) = face.points[i * 3 + 1] * factor
    val cx = (x(61) + x(291)) / 2
    val cy = (y(13) + y(14)) / 2
    val span = hypot(x(291) - x(61), y(291) - y(61))
    require(span > 0f)
    val cosine = (x(291) - x(61)) / span
    val sine = (y(291) - y(61)) / span
    val top = cy - y(2)
    val bottom = y(152) - cy
    val lipHeight = maxOf(abs(y(0) - cy), abs(y(17) - cy))
    require(minOf(top, bottom) > lipHeight)
    fun weight(distance: Float, inner: Float, outer: Float): Float {
      val t = ((distance - inner) / (outer - inner)).coerceIn(0f, 1f)
      return 1f - t * t * (3f - 2f * t)
    }
    val steps = 128
    val vertices = FloatArray((steps + 1) * (steps + 1) * 2)
    var offset = 0
    for (row in 0..steps) for (column in 0..steps) {
      val px = column * size.toFloat() / steps
      val py = row * size.toFloat() / steps
      val u = (px - cx) * cosine + (py - cy) * sine
      val v = (py - cy) * cosine - (px - cx) * sine
      val blend = weight(abs(u), span / 2, span) * weight(abs(v), lipHeight, if (v < 0) top else bottom)
      val du = u * (horizontal - 1) * blend
      val dv = v * (vertical - 1) * blend
      vertices[offset++] = px + du * cosine - dv * sine
      vertices[offset++] = py + du * sine + dv * cosine
    }
    val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    Canvas(result).drawBitmapMesh(bitmap, steps, steps, vertices, 0, null, 0, Paint(Paint.FILTER_BITMAP_FLAG))
    return result
  }

  /** Runs over retained raw outputs, outside render timing. Never writes to a profile or cache key. */
  fun compare(context: Context, frames: List<File>, destination: File) {
    require(frames.isNotEmpty() && destination.mkdir())
    FaceMapper.session(context) { mapper ->
      for (file in frames) {
        val frame = requireNotNull(BitmapFactory.decodeFile(file.path))
        require(frame.width == frame.height && frame.width in setOf(256, 512))
        val small = Bitmap.createScaledBitmap(frame, 256, 256, true)
        try {
          val result = constrain(frame, requireNotNull(mapper.map(small)) { "Missing face in ${file.name}" })
          try {
            File(destination, "${file.nameWithoutExtension}.png").outputStream().use {
              check(result.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
          } finally {
            if (result !== frame) result.recycle()
          }
        } finally {
          if (small !== frame) small.recycle()
          frame.recycle()
        }
      }
    }
  }

  companion object {
    fun fromEnrollment(directory: File): MouthLimits {
      val values = File(directory, MouthReferences.LIMITS).readText().trim().split(',')
      require(values.size == 2 && MouthReferences.FILES.all { File(directory, it).length() > 0 })
      return MouthLimits(values[0].toFloat(), values[1].toFloat())
    }
  }
}
