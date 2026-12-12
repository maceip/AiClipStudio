package com.clipstudio.core.media.avatar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.clipstudio.core.model.StoryBeat
import java.io.File
import java.util.Locale
import java.util.TreeMap
import kotlin.math.roundToLong

data class StudioOverlaySelection(
  val showLowerThird: Boolean,
  val showStandaloneCaptions: Boolean,
  val showLowerThirdCaptions: Boolean,
  val showTicker: Boolean,
  val showStatCard: Boolean,
  val showSourceStamp: Boolean,
)

fun resolveOverlaySelection(
  burnInLowerThird: Boolean,
  autoCaptionsEnabled: Boolean,
  attachedOverlayIds: List<String>,
): StudioOverlaySelection {
  val showTicker = attachedOverlayIds.any { it.contains("ticker", ignoreCase = true) }
  val showStatCard = attachedOverlayIds.any { it.contains("stat", ignoreCase = true) }
  val showSourceStamp = attachedOverlayIds.any {
    it.contains("stamp", ignoreCase = true) || it.contains("source", ignoreCase = true)
  }
  return StudioOverlaySelection(
    showLowerThird = burnInLowerThird,
    showStandaloneCaptions = autoCaptionsEnabled && !burnInLowerThird,
    showLowerThirdCaptions = autoCaptionsEnabled && burnInLowerThird,
    showTicker = showTicker,
    showStatCard = showStatCard,
    showSourceStamp = showSourceStamp,
  )
}

internal fun computeOutputTimelineMs(
  presentationTimeUs: Long,
  trimStartMs: Long,
  playbackSpeed: Float,
): Long {
  val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
  return trimStartMs.coerceAtLeast(0L) +
    ((presentationTimeUs.coerceAtLeast(0L) / 1_000.0) * safeSpeed).roundToLong()
}

@OptIn(UnstableApi::class)
class NewsTickerBitmapOverlay(
  private val deskTag: String,
  beats: List<StoryBeat>,
  private val trimStartMs: Long = 0L,
  playbackSpeed: Float = 1.0f,
  targetWidth: Int = 1080,
  targetHeight: Int = 1920,
) : BitmapOverlay() {

  private val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
  private val wireLine: String = beats
    .sortedBy { it.orderIndex }
    .mapNotNull { it.headline.trim().takeIf(String::isNotEmpty) }
    .ifEmpty { listOf("ON-DEVICE STUDIO BRIEF") }
    .joinToString("   ◆   ")

  private var renderWidthPx: Int = targetWidth.coerceAtLeast(320)
  private var renderHeightPx: Int = (targetHeight * 0.048f).toInt().coerceIn(52, 92)
  private var cachedBucket: Long? = null
  private var cachedBitmap: Bitmap? = null

  override fun configure(videoFrameSize: Size) {
    super.configure(videoFrameSize)
    if (videoFrameSize.width > 0 && videoFrameSize.height > 0) {
      val nextW = videoFrameSize.width.coerceAtLeast(320)
      val nextH = (videoFrameSize.height * 0.048f).toInt().coerceIn(52, 92)
      if (nextW != renderWidthPx || nextH != renderHeightPx) {
        renderWidthPx = nextW
        renderHeightPx = nextH
        recycleCached()
      }
    }
  }

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val timelineMs = computeOutputTimelineMs(presentationTimeUs, trimStartMs, safeSpeed)
    val bucket = timelineMs / 150L
    val current = cachedBitmap
    if (cachedBucket == bucket && current != null && !current.isRecycled) {
      return current
    }
    val next = renderTickerBitmap(bucket)
    recycleCached()
    cachedBucket = bucket
    cachedBitmap = next
    return next
  }

  override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings =
    StaticOverlaySettings.Builder()
      .setBackgroundFrameAnchor(0f, -0.94f)
      .setOverlayFrameAnchor(0f, 0f)
      .setScale(1f, 1f)
      .setAlphaScale(0.96f)
      .build()

  override fun release() {
    super.release()
    recycleCached()
  }

  private fun recycleCached() {
    cachedBitmap?.let { if (!it.isRecycled) it.recycle() }
    cachedBitmap = null
    cachedBucket = null
  }

  private fun renderTickerBitmap(bucket: Long): Bitmap {
    val w = renderWidthPx.coerceAtLeast(320)
    val h = renderHeightPx.coerceAtLeast(52)
    val bmp = createBitmap(w, h)
    val canvas = Canvas(bmp)
    canvas.drawColor(0xEE090C0B.toInt())

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0x66C4F82A
      strokeWidth = 2f
    }
    canvas.drawLine(0f, 1f, w.toFloat(), 1f, borderPaint)

    val badgeLabel = deskTag.ifBlank { "WIRE" }.uppercase(Locale.US)
    val textSizePx = (h * 0.42f).coerceIn(18f, 30f)
    val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFF141F00.toInt()
      textSize = textSizePx * 0.9f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val badgeText = TextUtils.ellipsize(badgeLabel, badgePaint, w * 0.25f, TextUtils.TruncateAt.END).toString()
    val badgePad = textSizePx * 0.8f
    val badgeW = badgePaint.measureText(badgeText) + badgePad * 2f
    val bgAccent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LowerThirdBitmapOverlay.CHARTREUSE_ARGB }
    canvas.drawRect(0f, 0f, badgeW, h.toFloat(), bgAccent)
    val badgeBaseline = h / 2f - (badgePaint.fontMetrics.ascent + badgePaint.fontMetrics.descent) / 2f
    canvas.drawText(badgeText, badgePad, badgeBaseline, badgePaint)

    val crawlPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFF3F6F1.toInt()
      textSize = textSizePx
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val scrollTrackLeft = badgeW + 18f
    val fullLoop = "$wireLine   ◆   $wireLine"
    val lineWidth = crawlPaint.measureText("$wireLine   ◆   ").coerceAtLeast(240f)
    val offsetPx = ((bucket * 18L) % lineWidth.toLong()).toFloat()
    val crawlBaseline = h / 2f - (crawlPaint.fontMetrics.ascent + crawlPaint.fontMetrics.descent) / 2f
    canvas.save()
    canvas.clipRect(scrollTrackLeft, 0f, w.toFloat(), h.toFloat())
    canvas.drawText(fullLoop, scrollTrackLeft - offsetPx, crawlBaseline, crawlPaint)
    canvas.restore()

    return bmp
  }
}

@OptIn(UnstableApi::class)
class StatCardBitmapOverlay(
  beats: List<StoryBeat>,
  private val trimStartMs: Long = 0L,
  playbackSpeed: Float = 1.0f,
  targetWidth: Int = 1080,
  targetHeight: Int = 1920,
) : BitmapOverlay() {

  private val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
  private val windows = LowerThirdBeatLookup.buildWindows(beats)
  private val cachedBitmaps = mutableMapOf<Int, Bitmap>()
  private var renderWidthPx = (targetWidth * 0.44f).toInt().coerceIn(260, 520)
  private var renderHeightPx = (targetHeight * 0.085f).toInt().coerceIn(110, 190)

  override fun configure(videoFrameSize: Size) {
    super.configure(videoFrameSize)
    if (videoFrameSize.width > 0 && videoFrameSize.height > 0) {
      val nextW = (videoFrameSize.width * 0.44f).toInt().coerceIn(260, 520)
      val nextH = (videoFrameSize.height * 0.085f).toInt().coerceIn(110, 190)
      if (nextW != renderWidthPx || nextH != renderHeightPx) {
        renderWidthPx = nextW
        renderHeightPx = nextH
        clearCached()
      }
    }
  }

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val timelineMs = computeOutputTimelineMs(presentationTimeUs, trimStartMs, safeSpeed)
    val active = windows.firstOrNull { timelineMs < it.endMs } ?: windows.lastOrNull()
    val key = active?.beatIndex ?: -1
    cachedBitmaps[key]?.let { if (!it.isRecycled) return it }
    val rendered = renderCard(active)
    cachedBitmaps[key] = rendered
    return rendered
  }

  override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings =
    StaticOverlaySettings.Builder()
      .setBackgroundFrameAnchor(0.45f, 0.54f)
      .setOverlayFrameAnchor(0f, 0f)
      .setScale(1f, 1f)
      .setAlphaScale(0.96f)
      .build()

  override fun release() {
    super.release()
    clearCached()
  }

  private fun clearCached() {
    cachedBitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
    cachedBitmaps.clear()
  }

  private fun renderCard(window: LowerThirdBeatWindow?): Bitmap {
    val w = renderWidthPx.coerceAtLeast(260)
    val h = renderHeightPx.coerceAtLeast(110)
    val bmp = createBitmap(w, h)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.TRANSPARENT)

    val rect = RectF(2f, 2f, w - 2f, h - 2f)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6101914.toInt() }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0x991AA174.toInt()
      style = Paint.Style.STROKE
      strokeWidth = 2.5f
    }
    canvas.drawRoundRect(rect, 20f, 20f, bgPaint)
    canvas.drawRoundRect(rect, 20f, 20f, strokePaint)

    val pad = (w * 0.06f).coerceIn(14f, 28f)
    val tagPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = LowerThirdBitmapOverlay.CHARTREUSE_ARGB
      textSize = (h * 0.17f).coerceIn(16f, 24f)
      typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val tagLabel = if (window != null) {
      "STAT · BEAT ${window.beatIndex + 1}"
    } else {
      "STAT CALLOUT"
    }
    val tagY = pad - tagPaint.fontMetrics.ascent
    canvas.drawText(tagLabel, pad, tagY, tagPaint)

    val bodyText = window?.beat?.visualCue?.takeIf { it.isNotBlank() }
      ?: window?.beat?.headline?.takeIf { it.isNotBlank() }
      ?: "On-device verification active"
    val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFF2F6F2.toInt()
      textSize = (h * 0.19f).coerceIn(18f, 26f)
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val layout = StaticLayout.Builder
      .obtain(bodyText, 0, bodyText.length, bodyPaint, (w - pad * 2f).toInt().coerceAtLeast(80))
      .setMaxLines(2)
      .setEllipsize(TextUtils.TruncateAt.END)
      .build()
    canvas.withTranslation(pad, tagY + tagPaint.fontMetrics.descent + 6f) {
      layout.draw(this)
    }
    return bmp
  }
}

@OptIn(UnstableApi::class)
class SourceStampBitmapOverlay(
  private val deskTag: String,
  private val trimStartMs: Long = 0L,
  playbackSpeed: Float = 1.0f,
  targetWidth: Int = 1080,
  targetHeight: Int = 1920,
) : BitmapOverlay() {

  private val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
  private var renderWidthPx = (targetWidth * 0.48f).toInt().coerceIn(280, 580)
  private var renderHeightPx = (targetHeight * 0.038f).toInt().coerceIn(48, 84)
  private var cachedSecond: Long? = null
  private var cachedBitmap: Bitmap? = null

  override fun configure(videoFrameSize: Size) {
    super.configure(videoFrameSize)
    if (videoFrameSize.width > 0 && videoFrameSize.height > 0) {
      val nextW = (videoFrameSize.width * 0.48f).toInt().coerceIn(280, 580)
      val nextH = (videoFrameSize.height * 0.038f).toInt().coerceIn(48, 84)
      if (nextW != renderWidthPx || nextH != renderHeightPx) {
        renderWidthPx = nextW
        renderHeightPx = nextH
        recycleCached()
      }
    }
  }

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val timelineMs = computeOutputTimelineMs(presentationTimeUs, trimStartMs, safeSpeed)
    val secBucket = timelineMs / 1_000L
    val current = cachedBitmap
    if (cachedSecond == secBucket && current != null && !current.isRecycled) {
      return current
    }
    val next = renderStamp(secBucket)
    recycleCached()
    cachedSecond = secBucket
    cachedBitmap = next
    return next
  }

  override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings =
    StaticOverlaySettings.Builder()
      .setBackgroundFrameAnchor(-0.45f, 0.84f)
      .setOverlayFrameAnchor(0f, 0f)
      .setScale(1f, 1f)
      .setAlphaScale(0.95f)
      .build()

  override fun release() {
    super.release()
    recycleCached()
  }

  private fun recycleCached() {
    cachedBitmap?.let { if (!it.isRecycled) it.recycle() }
    cachedBitmap = null
    cachedSecond = null
  }

  private fun renderStamp(secBucket: Long): Bitmap {
    val w = renderWidthPx.coerceAtLeast(280)
    val h = renderHeightPx.coerceAtLeast(48)
    val bmp = createBitmap(w, h)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.TRANSPARENT)

    val pillRect = RectF(2f, 2f, w - 2f, h - 2f)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDC0D120F.toInt() }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0x66F09D00
      style = Paint.Style.STROKE
      strokeWidth = 2f
    }
    canvas.drawRoundRect(pillRect, h / 2f, h / 2f, bgPaint)
    canvas.drawRoundRect(pillRect, h / 2f, h / 2f, borderPaint)

    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LowerThirdBitmapOverlay.CHARTREUSE_ARGB }
    val dotRadius = (h * 0.16f).coerceIn(5f, 9f)
    val dotCx = h * 0.46f
    canvas.drawCircle(dotCx, h / 2f, dotRadius, dotPaint)

    val mins = (secBucket / 60L).coerceAtLeast(0L)
    val secs = (secBucket % 60L).coerceAtLeast(0L)
    val stampText = String.format(
      Locale.US,
      "VERIFIED · %s · %02d:%02d",
      deskTag.ifBlank { "STUDIO" }.uppercase(Locale.US),
      mins,
      secs,
    )
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFF4F6F4.toInt()
      textSize = (h * 0.38f).coerceIn(16f, 26f)
      typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val textLeft = dotCx + dotRadius + 12f
    val ellipsized = TextUtils.ellipsize(stampText, textPaint, (w - textLeft - 14f).coerceAtLeast(60f), TextUtils.TruncateAt.END).toString()
    val baseline = h / 2f - (textPaint.fontMetrics.ascent + textPaint.fontMetrics.descent) / 2f
    canvas.drawText(ellipsized, textLeft, baseline, textPaint)
    return bmp
  }
}

@OptIn(UnstableApi::class)
class BeatCaptionBitmapOverlay(
  beats: List<StoryBeat>,
  private val trimStartMs: Long = 0L,
  playbackSpeed: Float = 1.0f,
  targetWidth: Int = 1080,
  targetHeight: Int = 1920,
) : BitmapOverlay() {

  private val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
  private val windows = LowerThirdBeatLookup.buildWindows(beats)
  private val cachedBitmaps = mutableMapOf<Int, Bitmap>()
  private var renderWidthPx = (targetWidth * 0.88f).toInt().coerceIn(320, targetWidth.coerceAtLeast(320))
  private var renderHeightPx = (targetHeight * 0.085f).toInt().coerceIn(88, 170)

  override fun configure(videoFrameSize: Size) {
    super.configure(videoFrameSize)
    if (videoFrameSize.width > 0 && videoFrameSize.height > 0) {
      val nextW = (videoFrameSize.width * 0.88f).toInt().coerceIn(320, videoFrameSize.width.coerceAtLeast(320))
      val nextH = (videoFrameSize.height * 0.085f).toInt().coerceIn(88, 170)
      if (nextW != renderWidthPx || nextH != renderHeightPx) {
        renderWidthPx = nextW
        renderHeightPx = nextH
        clearCached()
      }
    }
  }

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val timelineMs = computeOutputTimelineMs(presentationTimeUs, trimStartMs, safeSpeed)
    val active = windows.firstOrNull { timelineMs < it.endMs } ?: windows.lastOrNull()
    val key = active?.beatIndex ?: -1
    cachedBitmaps[key]?.let { if (!it.isRecycled) return it }
    val rendered = renderCaption(active)
    cachedBitmaps[key] = rendered
    return rendered
  }

  override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings =
    StaticOverlaySettings.Builder()
      .setBackgroundFrameAnchor(0f, -0.78f)
      .setOverlayFrameAnchor(0f, 0f)
      .setScale(1f, 1f)
      .setAlphaScale(0.96f)
      .build()

  override fun release() {
    super.release()
    clearCached()
  }

  private fun clearCached() {
    cachedBitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
    cachedBitmaps.clear()
  }

  private fun renderCaption(window: LowerThirdBeatWindow?): Bitmap {
    val w = renderWidthPx.coerceAtLeast(320)
    val h = renderHeightPx.coerceAtLeast(88)
    val bmp = createBitmap(w, h)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.TRANSPARENT)

    val text = window?.beat?.narration?.takeIf { it.isNotBlank() }
      ?: window?.beat?.headline?.takeIf { it.isNotBlank() }
      ?: ""
    if (text.isBlank()) return bmp

    val rect = RectF(2f, 2f, w - 2f, h - 2f)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDA0B0E0C.toInt() }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0x44FFFFFF
      style = Paint.Style.STROKE
      strokeWidth = 2f
    }
    canvas.drawRoundRect(rect, 22f, 22f, bgPaint)
    canvas.drawRoundRect(rect, 22f, 22f, borderPaint)

    val padX = (w * 0.04f).coerceIn(18f, 36f)
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFF5F7F4.toInt()
      textSize = (h * 0.25f).coerceIn(20f, 34f)
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val layout = StaticLayout.Builder
      .obtain(text, 0, text.length, textPaint, (w - padX * 2f).toInt().coerceAtLeast(80))
      .setAlignment(Layout.Alignment.ALIGN_CENTER)
      .setMaxLines(2)
      .setEllipsize(TextUtils.TruncateAt.END)
      .build()
    val textY = ((h - layout.height) / 2f).coerceAtLeast(8f)
    canvas.withTranslation(padX, textY) {
      layout.draw(this)
    }
    return bmp
  }
}

@OptIn(UnstableApi::class)
class AnimatedAvatarFrameBitmapOverlay(
  frames: List<TimedAvatarFrameFile> = emptyList(),
  private val fallbackPortrait: Bitmap? = null,
  private val trimStartMs: Long = 0L,
  playbackSpeed: Float = 1.0f,
  private val isPipMode: Boolean = false,
  private val frameTrack: AvatarFrameTrack? = null,
) : BitmapOverlay() {

  private val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
  private val frameMap = TreeMap<Long, File>().apply {
    frames.forEach { put(it.timelineMs, it.frameFile) }
  }

  private var currentKey: Any? = null
  private var currentBitmap: Bitmap? = null
  private var styledFallbackBitmap: Bitmap? = null
  private val transparentFallback: Bitmap by lazy { createBitmap(4, 4) }

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    if (frameTrack != null) {
      // AvatarFrameTrack timestamps are 0-based output timeline ms (already trimmed by composition plan).
      val trackMs = ((presentationTimeUs.coerceAtLeast(0L) / 1_000.0) * safeSpeed).toLong()
      val file = frameTrack.frameFileAt(trackMs)
      if (file != null) {
        val cached = currentBitmap
        if (currentKey == file && cached != null && !cached.isRecycled) {
          return cached
        }
        val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        if (decoded != null) {
          val styled = try {
            renderFramedPortrait(decoded)
          } finally {
            if (!decoded.isRecycled) decoded.recycle()
          }
          currentBitmap?.let { if (!it.isRecycled) it.recycle() }
          currentKey = file
          currentBitmap = styled
          return styled
        }
      }
      return fallbackOrTransparent()
    }

    val timelineMs = computeOutputTimelineMs(presentationTimeUs, trimStartMs, safeSpeed)
    val entry = frameMap.floorEntry(timelineMs) ?: frameMap.firstEntry()
    if (entry != null) {
      val cached = currentBitmap
      if (currentKey == entry.key && cached != null && !cached.isRecycled) {
        return cached
      }
      val decoded = runCatching { BitmapFactory.decodeFile(entry.value.absolutePath) }.getOrNull()
      if (decoded != null) {
        val styled = try {
          renderFramedPortrait(decoded)
        } finally {
          if (!decoded.isRecycled) decoded.recycle()
        }
        currentBitmap?.let { if (!it.isRecycled) it.recycle() }
        currentKey = entry.key
        currentBitmap = styled
        return styled
      }
    }

    return fallbackOrTransparent()
  }

  private fun fallbackOrTransparent(): Bitmap {
    val fallbackSrc = fallbackPortrait
    if (fallbackSrc != null && !fallbackSrc.isRecycled) {
      val cachedFallback = styledFallbackBitmap
      if (cachedFallback != null && !cachedFallback.isRecycled) {
        return cachedFallback
      }
      val styled = renderFramedPortrait(fallbackSrc)
      styledFallbackBitmap = styled
      return styled
    }

    return transparentFallback
  }

  override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings =
    if (isPipMode) {
      StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0.56f, -0.28f)
        .setOverlayFrameAnchor(0f, 0f)
        .setScale(0.30f, 0.30f)
        .setAlphaScale(0.98f)
        .build()
    } else {
      StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, 0.06f)
        .setOverlayFrameAnchor(0f, 0f)
        .setScale(0.56f, 0.56f)
        .setAlphaScale(0.98f)
        .build()
    }

  override fun release() {
    super.release()
    currentBitmap?.let { if (!it.isRecycled) it.recycle() }
    currentBitmap = null
    currentKey = null
    styledFallbackBitmap?.let { if (!it.isRecycled) it.recycle() }
    styledFallbackBitmap = null
    if (!transparentFallback.isRecycled) {
      transparentFallback.recycle()
    }
  }

  private fun renderFramedPortrait(source: Bitmap): Bitmap {
    val size = 512
    val out = createBitmap(size, size)
    val canvas = Canvas(out)
    canvas.drawColor(Color.TRANSPARENT)

    val rect = RectF(6f, 6f, size - 6f, size - 6f)
    val radius = size * 0.10f
    val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val sx = rect.width() / source.width.coerceAtLeast(1)
    val sy = rect.height() / source.height.coerceAtLeast(1)
    val scale = maxOf(sx, sy)
    val matrix = Matrix().apply {
      setScale(scale, scale)
      postTranslate(rect.left, rect.top)
    }
    shader.setLocalMatrix(matrix)

    val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
    canvas.drawRoundRect(rect, radius, radius, imgPaint)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = LowerThirdBitmapOverlay.CHARTREUSE_ARGB
      style = Paint.Style.STROKE
      strokeWidth = 6f
    }
    canvas.drawRoundRect(rect, radius, radius, ringPaint)
    return out
  }
}
