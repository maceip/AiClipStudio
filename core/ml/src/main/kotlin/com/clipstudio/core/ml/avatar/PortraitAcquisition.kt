package com.clipstudio.core.ml.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Upright source and the exact square the user approved, in source pixels. */
data class PortraitSource(val bitmap: Bitmap, val rect: Rect, val references: MouthReferences? = null) {
  init {
    require(rect.width() > 0 && rect.width() == rect.height() &&
      Rect(0, 0, bitmap.width, bitmap.height).contains(rect)) { "Invalid face framing." }
  }

  fun persist(directory: File) {
    directory.mkdirs()
    references?.persist(directory)
    File(directory, PortraitCropper.SOURCE_PORTRAIT_FILE).outputStream().use {
      check(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it)) { "Could not save the source portrait." }
    }
    File(directory, PortraitCropper.CROP_META_FILE).writeText(
      listOf(rect.left, rect.top, rect.right, rect.bottom, bitmap.width, bitmap.height).joinToString(","),
    )
  }
}

data class PortraitCapture(
  val source: Bitmap,
  val crop: PortraitCropResult,
  val review: FaceReview = FaceReview(),
  val mapping: FaceMapping? = null,
  val references: MouthReferences? = null,
)

object PortraitAcquisition {
  private const val MAX_SIDE = 1920

  /** Check the visible preview, not the auto-centered crop that would hide framing errors. */
  fun reviewPreview(bitmap: Bitmap): FaceReview {
    val face = PortraitCropper.cropPortraitWithMetadata(bitmap)
    try {
      if (face.faceCount != 1) return review(face)
      val x = face.eyeX / bitmap.width
      val y = face.eyeY / bitmap.height
      val span = face.eyeDistance / minOf(bitmap.width, bitmap.height)
      return when {
        x !in 0.38f..0.62f || y !in 0.25f..0.55f -> FaceReview("Center your eyes inside the guide.")
        span < 0.12f -> FaceReview("Move closer to the camera.")
        span > 0.32f -> FaceReview("Move back so your chin stays in view.")
        else -> review(face, preview = true)
      }
    } finally {
      face.bitmap256.recycle()
    }
  }

  fun read(context: Context, uri: Uri, video: Boolean = false): PortraitCapture {
    if (video || context.contentResolver.getType(uri)?.startsWith("video/") == true) {
      return videoFrame(context, uri)
    }
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
      decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
      val scale = MAX_SIDE.toDouble() / maxOf(info.size.width, info.size.height)
      if (scale < 1) decoder.setTargetSize(
        (info.size.width * scale).roundToInt().coerceAtLeast(1),
        (info.size.height * scale).roundToInt().coerceAtLeast(1),
      )
    }
    return FaceMapper.session(context) { mapped(bitmap, it) }
  }

  private fun mapped(source: Bitmap, mapper: FaceMapper): PortraitCapture {
    fun inspect(image: Bitmap): PortraitCapture {
      val crop = PortraitCropper.cropPortraitWithMetadata(image)
      val review = review(crop)
      if (review.problem != null) return PortraitCapture(image, crop, review)
      val mesh = mapper.map(crop.bitmap256)
        ?: return PortraitCapture(image, crop, FaceReview("Look straight at the camera with both eyes visible.", score = -1.0))
      return PortraitCapture(image, crop, review, mesh)
    }
    val first = inspect(source)
    val roll = first.mapping?.roll ?: return first
    if (abs(roll) < 3f) return first
    if (abs(roll) > 20f) return first.copy(review = FaceReview("Keep your head upright and try again.", score = -1.0))
    // Rotate the full saved portrait and crop together. Cover all corners without inventing pixels.
    val w = source.width
    val h = source.height
    val angle = Math.toRadians(roll.toDouble())
    val scale = (abs(cos(angle)) + abs(sin(angle)) * maxOf(w, h) / minOf(w, h)).toFloat()
    val corrected = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(corrected).apply {
      scale(scale, scale, w / 2f, h / 2f)
      rotate(-roll, w / 2f, h / 2f)
      drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    val second = inspect(corrected)
    if (second.mapping != null && abs(second.mapping.roll) < abs(roll)) {
      first.crop.bitmap256.recycle()
      source.recycle()
      return second
    }
    second.crop.bitmap256.recycle()
    corrected.recycle()
    return first
  }

  // Older editor enrollments saved a camera JPEG and a 256px crop but no transform.
  // Never guess from the newest filename. A different face must never be composited.
  fun recoverLegacy(context: Context, directory: File, enrolled: Bitmap): Pair<Bitmap, Rect>? {
    val candidates = directory.listFiles { file ->
      file.isFile && file.name.startsWith("selfie_") && file.extension.equals("jpg", true)
    }?.sortedByDescending { it.lastModified() }?.take(3) ?: return null
    for (file in candidates) {
      val source = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.fromFile(file))) { decoder, info, _ ->
          require(info.size.width.toLong() * info.size.height <= 16_000_000)
          decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
      }.getOrNull() ?: continue
      val crop = PortraitCropper.cropPortraitWithMetadata(source, legacySampling = true)
      val match = crop.faceDetected && crop.bitmap256.sameAs(enrolled)
      crop.bitmap256.recycle()
      if (match) return source to crop.cropRect
      source.recycle()
    }
    return null
  }

  // Keep one full-size portrait, and only the small crops for expression analysis.
  private fun videoFrame(context: Context, uri: Uri): PortraitCapture {
    val reader = MediaMetadataRetriever()
    var best: PortraitCapture? = null
    val samples = mutableListOf<Pair<FaceMapping, Bitmap>>()
    try {
      reader.setDataSource(context, uri)
      val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        ?.toLongOrNull()?.coerceIn(1L, 10_000L) ?: 1000L
      FaceMapper.session(context) { mapper ->
        for (i in 0 until 24) {
          val frame = reader.getScaledFrameAtTime(
            duration * 1000L * (2 * i + 1) / 48, MediaMetadataRetriever.OPTION_CLOSEST, MAX_SIDE, MAX_SIDE,
          ) ?: continue
          val candidate = mapped(frame, mapper)
          val mesh = candidate.mapping
          // Advice ranks the still; it is not a rejection of a valid single-face measurement.
          if (mesh != null && candidate.review.problem == null) {
            samples += mesh to candidate.crop.bitmap256
          }
          val previous = best
          if (previous == null || candidate.review.score > previous.review.score) {
            previous?.source?.recycle()
            best = candidate
          } else candidate.source.recycle()
        }
      }
      val selected = requireNotNull(best) { "Could not read a frame from this video." }
      if (selected.review.problem != null) return selected
      fun stillOnly() = selected.copy(review = selected.review.copy(
        advice = "Only a still was selected. Record again with your face in view as you open your mouth and smile.",
      ))
      if (samples.size < 3) return stillOnly()
      val rest = samples.minBy { it.first.opening }
      val open = samples.maxBy { it.first.opening }
      val wide = samples.maxBy { it.first.width }
      if (open.first.opening <= rest.first.opening || wide.first.width <= samples.minOf { it.first.width }) {
        return stillOnly()
      }
      val jaw = samples.maxBy { it.first.jaw }
      val interior = samples.maxBy { it.first.innerDetail(it.second) }
      val refs = MouthReferences(rest.second, open.second, wide.second, interior.second, jaw.second,
        open.first.opening, wide.first.width)
      return selected.copy(references = refs)
    } finally {
      reader.release()
    }
  }

  private fun review(crop: PortraitCropResult, preview: Boolean = false): FaceReview {
    if (!crop.faceDetected) return FaceReview("Face the camera with both eyes visible and try again.", score = -2.0)
    val bitmap = crop.bitmap256
    val pixels = IntArray(256 * 256)
    bitmap.getPixels(pixels, 0, 256, 0, 0, 256, 256)
    fun green(index: Int) = (pixels[index] ushr 8) and 255
    var energy = 0.0
    var extreme = 0
    var count = 0
    for (y in 60 until 192 step 2) for (x in 64 until 192 step 2) {
      val i = y * 256 + x
      val d = 4 * green(i) - green(i - 1) - green(i + 1) - green(i - 256) - green(i + 256)
      energy += d * d
      if (green(i) !in 12..244) extreme++
      count++
    }
    return FaceReview.evaluate(crop.faceCount, crop.eyeDistance,
      (crop.eyeX - crop.cropRect.left) / crop.cropRect.width(),
      (crop.eyeY - crop.cropRect.top) / crop.cropRect.height(),
      extreme.toDouble() / count, energy / count, crop.confidence, preview)

  }
}
