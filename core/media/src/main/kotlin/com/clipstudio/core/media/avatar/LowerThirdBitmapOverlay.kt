package com.clipstudio.core.media.avatar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.clipstudio.core.model.StoryBeat
import java.util.Locale
import kotlin.math.roundToLong

data class LowerThirdBeatWindow(
  val beatIndex: Int,
  val beat: StoryBeat,
  val startMs: Long,
  val endMs: Long,
)

/**
 * Pure-Kotlin beat timeline schedule resolver mapping Media3 `presentationTimeUs` (plus optional
 * trim start offset and playback speed) to the active [StoryBeat] for lower-third rendering and JVM unit tests.
 */
object LowerThirdBeatLookup {
  fun buildWindows(beats: List<StoryBeat>): List<LowerThirdBeatWindow> {
    if (beats.isEmpty()) return emptyList()
    val sorted = beats.sortedBy { it.orderIndex }
    val windows = ArrayList<LowerThirdBeatWindow>(sorted.size)
    var cursorMs = 0L
    for ((index, beat) in sorted.withIndex()) {
      val duration = beat.durationMs.coerceAtLeast(500L)
      val endMs = cursorMs + duration
      windows.add(
        LowerThirdBeatWindow(
          beatIndex = index,
          beat = beat,
          startMs = cursorMs,
          endMs = endMs,
        ),
      )
      cursorMs = endMs
    }
    return windows
  }

  fun resolveWindowAtTimeUs(
    beats: List<StoryBeat>,
    presentationTimeUs: Long,
    trimStartMs: Long = 0L,
    playbackSpeed: Float = 1.0f,
  ): LowerThirdBeatWindow? {
    val windows = buildWindows(beats)
    if (windows.isEmpty()) return null
    val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
    val timelineMs = trimStartMs.coerceAtLeast(0L) +
      ((presentationTimeUs.coerceAtLeast(0L) / 1_000.0) * safeSpeed).roundToLong()
    return windows.firstOrNull { timelineMs < it.endMs } ?: windows.last()
  }

  fun resolveBeatAtTimeUs(
    beats: List<StoryBeat>,
    presentationTimeUs: Long,
    trimStartMs: Long = 0L,
    playbackSpeed: Float = 1.0f,
  ): StoryBeat? = resolveWindowAtTimeUs(beats, presentationTimeUs, trimStartMs, playbackSpeed)?.beat
}

/**
 * Media3 [BitmapOverlay] rendering a crisp Broadcast Chartreuse (`#C4F82A`) lower-third chyron bar
 * displaying `deskTag` and the active timed [StoryBeat.headline] for each frame's `presentationTimeUs`.
 * Bitmaps are cached per beat index so Media3's GL texture upload runs only on beat transitions.
 */
@OptIn(UnstableApi::class)
class LowerThirdBitmapOverlay(
  private val deskTag: String,
  private val clipTitle: String,
  beats: List<StoryBeat>,
  private val trimStartMs: Long = 0L,
  targetWidth: Int = 1080,
  targetHeight: Int = 1920,
  private val accentColorArgb: Int = CHARTREUSE_ARGB,
  private val playbackSpeed: Float = 1.0f,
  private val showCaptions: Boolean = true,
) : BitmapOverlay() {

  private val windows: List<LowerThirdBeatWindow> = LowerThirdBeatLookup.buildWindows(beats)
  private val cachedBitmaps = mutableMapOf<Int, Bitmap>()
  private val safeSpeed: Float = playbackSpeed.coerceIn(0.5f, 2.0f)

  private var renderWidthPx: Int = computeOverlayWidth(targetWidth)
  private var renderHeightPx: Int = computeOverlayHeight(targetHeight)

  override fun configure(videoFrameSize: Size) {
    super.configure(videoFrameSize)
    if (videoFrameSize.width > 0 && videoFrameSize.height > 0) {
      val nextW = computeOverlayWidth(videoFrameSize.width)
      val nextH = computeOverlayHeight(videoFrameSize.height)
      if (nextW != renderWidthPx || nextH != renderHeightPx) {
        renderWidthPx = nextW
        renderHeightPx = nextH
        clearCachedBitmaps()
      }
    }
  }

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val timelineMs = trimStartMs.coerceAtLeast(0L) +
      ((presentationTimeUs.coerceAtLeast(0L) / 1_000.0) * safeSpeed).roundToLong()
    val activeWindow = if (windows.isEmpty()) {
      null
    } else {
      windows.firstOrNull { timelineMs < it.endMs } ?: windows.last()
    }
    val cacheKey = activeWindow?.beatIndex ?: -1
    cachedBitmaps[cacheKey]?.let { cached ->
      if (!cached.isRecycled) return cached
    }
    val rendered = renderLowerThirdBitmap(activeWindow)
    cachedBitmaps[cacheKey] = rendered
    return rendered
  }

  override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings =
    StaticOverlaySettings.Builder()
      .setBackgroundFrameAnchor(0f, -0.78f)
      .setOverlayFrameAnchor(0f, 0f)
      .setScale(1f, 1f)
      .setAlphaScale(0.98f)
      .build()

  override fun release() {
    super.release()
    clearCachedBitmaps()
  }

  private fun clearCachedBitmaps() {
    cachedBitmaps.values.forEach { bmp ->
      if (!bmp.isRecycled) {
        bmp.recycle()
      }
    }
    cachedBitmaps.clear()
  }

  private fun renderLowerThirdBitmap(window: LowerThirdBeatWindow?): Bitmap {
    val w = renderWidthPx.coerceAtLeast(320)
    val h = renderHeightPx.coerceAtLeast(136)
    val bitmap = createBitmap(w, h)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.TRANSPARENT)

    val cornerRadius = (h * 0.14f).coerceIn(14f, 28f)
    val padX = (w * 0.032f).coerceIn(20f, 38f)
    val padY = (h * 0.12f).coerceIn(14f, 28f)
    val accentBarWidth = (w * 0.014f).coerceIn(10f, 18f)

    // Translucent dark newsroom card backdrop
    val cardRect = RectF(2f, 2f, w - 2f, h - 2f)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xEA0D120F.toInt()
      style = Paint.Style.FILL
    }
    canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, bgPaint)

    // Hairline chartreuse border
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0x55C4F82A
      style = Paint.Style.STROKE
      strokeWidth = 2.5f
    }
    canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, borderPaint)

    // Left Broadcast Chartreuse accent strip
    val accentRect = RectF(
      padX * 0.55f,
      padY,
      padX * 0.55f + accentBarWidth,
      h - padY,
    )
    val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = accentColorArgb
      style = Paint.Style.FILL
    }
    canvas.drawRoundRect(accentRect, accentBarWidth / 2f, accentBarWidth / 2f, accentPaint)

    val contentLeft = accentRect.right + padX * 0.65f
    val contentRight = w - padX
    val availableWidth = (contentRight - contentLeft).coerceAtLeast(120f)

    // Top row: Chartreuse deskTag pill + beat role + counter
    val pillTextSize = (h * 0.145f).coerceIn(18f, 30f)
    val pillTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = DARK_INK_ARGB
      textSize = pillTextSize
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      letterSpacing = 0.06f
    }
    val resolvedDesk = deskTag.ifBlank { "STUDIO" }.uppercase(Locale.US)
    val pillPadH = pillTextSize * 0.72f
    val pillHeight = pillTextSize * 1.72f
    val maxPillWidth = availableWidth * 0.48f
    val ellipsizedDesk = TextUtils.ellipsize(
      resolvedDesk,
      pillTextPaint,
      (maxPillWidth - pillPadH * 2f).coerceAtLeast(48f),
      TextUtils.TruncateAt.END,
    ).toString()
    val deskTextWidth = pillTextPaint.measureText(ellipsizedDesk)
    val pillRect = RectF(
      contentLeft,
      padY,
      contentLeft + deskTextWidth + pillPadH * 2f,
      padY + pillHeight,
    )
    canvas.drawRoundRect(pillRect, pillHeight * 0.28f, pillHeight * 0.28f, accentPaint)
    val deskMetrics = pillTextPaint.fontMetrics
    val deskBaseline = pillRect.centerY() - (deskMetrics.ascent + deskMetrics.descent) / 2f
    canvas.drawText(ellipsizedDesk, pillRect.left + pillPadH, deskBaseline, pillTextPaint)

    // Beat role tag beside desk pill
    val roleLabel = if (window != null) {
      "BEAT ${window.beatIndex + 1}/${windows.size} · ${window.beat.role.displayTitle.uppercase(Locale.US)}"
    } else {
      "ON AIR · LIVE BRIEF"
    }
    val rolePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = LIGHT_CHARTREUSE_ARGB
      textSize = pillTextSize * 0.92f
      typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val roleLeft = pillRect.right + padX * 0.55f
    val roleMaxW = (contentRight - roleLeft).coerceAtLeast(40f)
    val ellipsizedRole = TextUtils.ellipsize(roleLabel, rolePaint, roleMaxW, TextUtils.TruncateAt.END).toString()
    val roleMetrics = rolePaint.fontMetrics
    val roleBaseline = pillRect.centerY() - (roleMetrics.ascent + roleMetrics.descent) / 2f
    canvas.drawText(ellipsizedRole, roleLeft, roleBaseline, rolePaint)

    // Headline row
    val headlineText = window?.beat?.headline?.takeIf { it.isNotBlank() }
      ?: clipTitle.ifBlank { "AI Clip Studio Broadcast" }
    val headlineSize = (h * 0.225f).coerceIn(26f, 48f)
    val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFF5F7F4.toInt()
      textSize = headlineSize
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val ellipsizedHeadline = TextUtils.ellipsize(
      headlineText,
      headlinePaint,
      availableWidth,
      TextUtils.TruncateAt.END,
    ).toString()
    val headlineMetrics = headlinePaint.fontMetrics
    val headlineY = pillRect.bottom + (h * 0.085f) - headlineMetrics.ascent
    canvas.drawText(ellipsizedHeadline, contentLeft, headlineY, headlinePaint)

    // Bottom sub-caption row (narration cue / project title) — omitted when auto-captions are off (FP-06)
    if (showCaptions) {
      val subText = window?.beat?.narration?.takeIf { it.isNotBlank() } ?: clipTitle
      if (subText.isNotBlank()) {
        val subSize = (h * 0.145f).coerceIn(18f, 30f)
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = 0xFFC0CCA9.toInt()
          textSize = subSize
          typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val ellipsizedSub = TextUtils.ellipsize(
          subText,
          subPaint,
          availableWidth,
          TextUtils.TruncateAt.END,
        ).toString()
        val subMetrics = subPaint.fontMetrics
        val subY = headlineY + headlineMetrics.descent + (h * 0.055f) - subMetrics.ascent
        if (subY + subMetrics.descent <= h - padY * 0.6f) {
          canvas.drawText(ellipsizedSub, contentLeft, subY, subPaint)
        }
      }
    }

    return bitmap
  }

  companion object {
    const val CHARTREUSE_ARGB = 0xFFC4F82A.toInt()
    private const val LIGHT_CHARTREUSE_ARGB = 0xFFDBFF7A.toInt()
    private const val DARK_INK_ARGB = 0xFF141F00.toInt()

    private fun computeOverlayWidth(frameWidth: Int): Int =
      (frameWidth * 0.90f).toInt().coerceIn(320, frameWidth.coerceAtLeast(320))

    private fun computeOverlayHeight(frameHeight: Int): Int =
      (frameHeight * 0.14f).toInt().coerceIn(136, 260)
  }
}
