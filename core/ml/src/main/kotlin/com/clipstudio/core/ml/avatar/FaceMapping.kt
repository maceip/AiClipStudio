package com.clipstudio.core.ml.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import java.io.File
import kotlin.math.atan2
import kotlin.math.hypot

/** Coordinates in the 256px enrollment crop; distances normalized by outer eye span. */
class FaceMapping internal constructor(val points: FloatArray) {
  private fun x(i: Int) = points[3 * i]
  private fun y(i: Int) = points[3 * i + 1]
  private fun span(a: Int, b: Int) = hypot(x(a) - x(b), y(a) - y(b))

  init {
    require(points.size == 478 * 3 && points.all(Float::isFinite))
    require(span(33, 263) > 0f)
  }

  val roll = Math.toDegrees(atan2(y(263) - y(33), x(263) - x(33)).toDouble()).toFloat()
  val opening = span(13, 14) / span(33, 263)
  val width = span(61, 291) / span(33, 263)
  val jaw = span(168, 152) / span(33, 263)

  // Rank exposed inner-mouth detail. Bright pixels are not proof of tooth identity.
  fun innerDetail(image: Bitmap): Double {
    val left = x(78).toInt().coerceIn(0, 255)
    val right = x(308).toInt().coerceIn(0, 255)
    val top = y(13).toInt().coerceIn(0, 255)
    val bottom = y(14).toInt().coerceIn(0, 255)
    var energy = 0.0
    for (j in top until bottom) for (i in left until right) {
      val pixel = image.getPixel(i, j)
      energy += minOf(Color.red(pixel), Color.blue(pixel), Color.green(pixel))
    }
    return energy / (span(33, 263) * span(33, 263))
  }
}

/** Use one CPU session on the calling acquisition thread for the entire take. */
internal class FaceMapper private constructor(
  private val model: CompiledModel,
  private val inputs: List<TensorBuffer>,
  private val outputs: List<TensorBuffer>,
) {
  private val rgb = FloatArray(256 * 256 * 3)
  private val pixels = IntArray(256 * 256)

  fun map(image: Bitmap): FaceMapping? {
    require(image.width == 256 && image.height == 256)
    image.getPixels(pixels, 0, 256, 0, 0, 256, 256)
    for (i in pixels.indices) {
      rgb[3 * i] = Color.red(pixels[i]) / 255f
      rgb[3 * i + 1] = Color.green(pixels[i]) / 255f
      rgb[3 * i + 2] = Color.blue(pixels[i]) / 255f
    }
    inputs.single().writeFloat(rgb)
    model.run(inputs, outputs)
    val presence = outputs[1].readFloat().single()
    if (!presence.isFinite() || presence <= 0f) return null
    return FaceMapping(outputs.first().readFloat())
  }

  companion object {
    private const val ASSET = "dittoref/face_landmarks_detector.tflite"

    @Synchronized private fun file(context: Context): File {
      val dest = File(context.cacheDir, "mesh-c7d54204ce044847.tflite")
      if (!dest.isFile) {
        val temp = File.createTempFile("mesh", ".tmp", context.cacheDir)
        try {
          context.assets.open(ASSET).use { src -> temp.outputStream().use { src.copyTo(it) } }
          check(temp.renameTo(dest))
        } finally {
          temp.delete()
        }
      }
      return dest
    }

    fun <T> session(context: Context, work: (FaceMapper) -> T): T {
      val model = CompiledModel.create(file(context).absolutePath, CompiledModel.Options(Accelerator.CPU))
      var inputs = emptyList<TensorBuffer>()
      var outputs = emptyList<TensorBuffer>()
      try {
        inputs = model.createInputBuffers()
        outputs = model.createOutputBuffers()
        inputs.single().writeFloat(FloatArray(256 * 256 * 3))
        model.run(inputs, outputs)
        check(outputs.first().readFloat().size == 478 * 3 && outputs[1].readFloat().size == 1)
        return work(FaceMapper(model, inputs, outputs))
      } finally {
        (inputs + outputs).forEach { runCatching { it.close() } }
        model.close()
      }
    }
  }
}

class MouthReferences internal constructor(
  val relaxed: Bitmap,
  val open: Bitmap,
  val wide: Bitmap,
  val interior: Bitmap,
  val jaw: Bitmap,
  val maxOpening: Float,
  val maxWidth: Float,
) {
  internal fun persist(directory: File) {
    listOf(relaxed, open, wide, interior, jaw).zip(FILES).forEach { (image, name) ->
      File(directory, name).outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
    File(directory, LIMITS).writeText("$maxOpening,$maxWidth")
  }

  companion object {
    const val LIMITS = "mouth_limits_v1.csv"
    internal val FILES = listOf("rest.png", "open.png", "wide.png", "interior.png", "jaw.png")
  }
}
