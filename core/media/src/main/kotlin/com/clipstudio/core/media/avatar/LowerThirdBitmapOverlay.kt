package com.clipstudio.core.media.avatar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.clipstudio.core.model.StoryBeat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.sqrt

data class LowerThirdBeatWindow(
  val beatIndex: Int,
  val beat: StoryBeat,
  val startMs: Long,
  val endMs: Long,
)

data class TimedCaptionWord(
  val text: String,
  val startMs: Long,
  val endMs: Long,
)

data class KineticCaptionChunk(
  val chunkIndex: Int,
  val words: List<TimedCaptionWord>,
  val startMs: Long,
  val endMs: Long,
)

/**
 * Pure-Kotlin beat & speech-envelope word timeline resolver mapping Media3 `presentationTimeUs`
 * (plus optional trim start offset and playback speed) to active [StoryBeat] and kinetic words.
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
      ((presentationTimeUs.coerceAtLeast(0L) / 1_000.0) * safeSpeed).toLong()
    return windows.firstOrNull { timelineMs < it.endMs } ?: windows.last()
  }

  fun resolveBeatAtTimeUs(
    beats: List<StoryBeat>,
    presentationTimeUs: Long,
    trimStartMs: Long = 0L,
    playbackSpeed: Float = 1.0f,
  ): StoryBeat? = resolveWindowAtTimeUs(beats, presentationTimeUs, trimStartMs, playbackSpeed)?.beat

  /**
   * Aligns words in [text] onto the real active speech envelope of [wavPath] (if present on disk),
   * distributing time strictly across active speech frames weighted by spoken word length and
   * punctuation so captions stay locked to actual vocal pauses instead of drifting linearly.
   */
  fun buildKineticChunks(
    window: LowerThirdBeatWindow,
    maxWordsPerChunk: Int = 6,
    maxCharsPerChunk: Int = 38,
  ): List<KineticCaptionChunk> {
    val rawText = window.beat.narration.trim().ifBlank { window.beat.headline.trim() }
    val rawWords = rawText.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (rawWords.isEmpty()) return emptyList()

    val durationMs = (window.endMs - window.startMs).coerceAtLeast(500L)
    val activeFrameTimesMs = extractActiveSpeechFrameMs(window.beat.voiceoverPath, durationMs)
    val weights = DoubleArray(rawWords.size) { i -> spokenWordWeight(rawWords[i]) }
    val totalWeight = weights.sum().coerceAtLeast(1.0)

    val timedWords = ArrayList<TimedCaptionWord>(rawWords.size)
    var accWeight = 0.0
    for (i in rawWords.indices) {
      val f0 = accWeight / totalWeight
      accWeight += weights[i]
      val f1 = accWeight / totalWeight
      val localStart = mapFractionToMs(f0, activeFrameTimesMs, durationMs)
      val localEnd = mapFractionToMs(f1, activeFrameTimesMs, durationMs).coerceAtLeast(localStart + 80L)
      timedWords += TimedCaptionWord(
        text = rawWords[i],
        startMs = window.startMs + localStart,
        endMs = (window.startMs + localEnd).coerceAtMost(window.endMs),
      )
    }

    // Group words into crisp 2-line chunks, breaking naturally on sentence/clause boundaries
    val chunks = ArrayList<KineticCaptionChunk>()
    var cur = ArrayList<TimedCaptionWord>()
    var curChars = 0
    for (w in timedWords) {
      val nextChars = if (cur.isEmpty()) w.text.length else curChars + 1 + w.text.length
      if (cur.isNotEmpty() && (cur.size >= maxWordsPerChunk || nextChars > maxCharsPerChunk)) {
        chunks += KineticCaptionChunk(
          chunkIndex = chunks.size,
          words = cur.toList(),
          startMs = cur.first().startMs,
          endMs = cur.last().endMs,
        )
        cur = ArrayList()
        curChars = 0
      }
      cur += w
      curChars = if (cur.size == 1) w.text.length else curChars + 1 + w.text.length
      val endsSentence = w.text.endsWith('.') || w.text.endsWith('!') || w.text.endsWith('?')
      val endsClause = w.text.endsWith(',') || w.text.endsWith(';') || w.text.endsWith(':')
      if ((endsSentence && cur.size >= 2) || (endsClause && cur.size >= 4)) {
        chunks += KineticCaptionChunk(
          chunkIndex = chunks.size,
          words = cur.toList(),
          startMs = cur.first().startMs,
          endMs = cur.last().endMs,
        )
        cur = ArrayList()
        curChars = 0
      }
    }
    if (cur.isNotEmpty()) {
      chunks += KineticCaptionChunk(
        chunkIndex = chunks.size,
        words = cur.toList(),
        startMs = cur.first().startMs,
        endMs = window.endMs,
      )
    }
    // Extend each chunk cleanly to the start of the next chunk so captions never blink off mid-beat
    return chunks.mapIndexed { idx, chunk ->
      val nextStart = chunks.getOrNull(idx + 1)?.startMs ?: window.endMs
      chunk.copy(endMs = maxOf(chunk.endMs, nextStart))
    }
  }

  private fun spokenWordWeight(word: String): Double {
    val letters = word.count { it.isLetterOrDigit() }.coerceAtLeast(1)
    val base = 1.1 + letters * 0.42
    val punct = when {
      word.endsWith('.') || word.endsWith('!') || word.endsWith('?') -> 1.8
      word.endsWith(',') || word.endsWith(';') || word.endsWith(':') -> 0.9
      else -> 0.0
    }
    return base + punct
  }

  private fun mapFractionToMs(fraction: Double, activeFramesMs: LongArray?, durationMs: Long): Long {
    val f = fraction.coerceIn(0.0, 1.0)
    if (activeFramesMs == null || activeFramesMs.size < 4) {
      return (f * durationMs).toLong()
    }
    val idx = (f * (activeFramesMs.size - 1)).toInt().coerceIn(0, activeFramesMs.size - 1)
    return activeFramesMs[idx]
  }

  /** Reads 20 ms active-speech timestamps directly from a PCM16 mono WAV file (if present). */
  private fun extractActiveSpeechFrameMs(wavPath: String?, fallbackDurationMs: Long): LongArray? {
    if (wavPath.isNullOrBlank()) return null
    val file = File(wavPath)
    if (!file.isFile || file.length() <= 44L) return null
    return runCatching {
      val bytes = file.readBytes()
      if (bytes.size <= 44) return@runCatching null
      val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
      if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" || String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") {
        return@runCatching null
      }
      var sampleRate = 0
      var channels = 1
      var bits = 16
      var dataOff = -1
      var dataLen = 0
      var pos = 12
      while (pos + 8 <= bytes.size) {
        val id = String(bytes, pos, 4, Charsets.US_ASCII)
        val sz = bb.getInt(pos + 4).toLong() and 0xFFFF_FFFFL
        val body = pos + 8
        if (id == "fmt " && sz >= 16L && body + 16 <= bytes.size) {
          channels = bb.getShort(body + 2).toInt().coerceAtLeast(1)
          sampleRate = bb.getInt(body + 4)
          bits = bb.getShort(body + 14).toInt().coerceAtLeast(8)
        } else if (id == "data") {
          dataOff = body
          dataLen = minOf(sz, (bytes.size - body).toLong()).toInt()
          break
        }
        val next = body.toLong() + sz + (sz and 1L)
        if (next > bytes.size) break
        pos = next.toInt()
      }
      if (sampleRate <= 0 || bits != 16 || dataOff < 0 || dataLen < 32) return@runCatching null
      val frameBytes = channels * 2
      val totalSamples = dataLen / frameBytes
      val hop = ((sampleRate * 20L) / 1_000L).toInt().coerceAtLeast(1)
      val nFrames = totalSamples / hop
      if (nFrames < 4) return@runCatching null

      val active = ArrayList<Long>(nFrames)
      for (f in 0 until nFrames) {
        val start = f * hop
        val end = minOf(start + hop, totalSamples)
        var sumSq = 0.0
        for (s in start until end) {
          val bytePos = dataOff + s * frameBytes
          val v = bb.getShort(bytePos).toFloat() / 32768f
          sumSq += v.toDouble() * v.toDouble()
        }
        val rms = sqrt(sumSq / (end - start).coerceAtLeast(1))
        if (rms >= 0.014) {
          active += (f * 20L).coerceAtMost(fallbackDurationMs)
        }
      }
      if (active.size >= 4) active.toLongArray() else null
    }.getOrNull()
  }
}

/**
 * Borderless broadcast studio caption & lower-third overlay (ZERO boxes, pills, or chips).
 * When [showCaptions] is true, renders live word-by-word kinetic captions synchronized to real
 * beat speech energy with active-word Broadcast Chartreuse (`#C4F82A`) highlighting and a sleek
 * bottom hairline progress track. When [showCaptions] is false, renders only the clean borderless
 * desk tag and beat headline.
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
  private val totalTimelineMs: Long = windows.lastOrNull()?.endMs?.coerceAtLeast(1_000L) ?: 1_000L
  private val chunksByBeat: Map<Int, List<KineticCaptionChunk>> = windows.associate { win ->
    win.beatIndex to LowerThirdBeatLookup.buildKineticChunks(win)
  }

  private val cachedBitmaps = LinkedHashMap<Long, Bitmap>(16, 0.75f, true)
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
      ((presentationTimeUs.coerceAtLeast(0L) / 1_000.0) * safeSpeed).toLong()
    val activeWindow = if (windows.isEmpty()) {
      null
    } else {
      windows.firstOrNull { timelineMs < it.endMs } ?: windows.last()
    }
    val beatIdx = activeWindow?.beatIndex ?: -1
    val chunks = if (showCaptions) chunksByBeat[beatIdx].orEmpty() else emptyList()
    val activeChunk = if (chunks.isEmpty()) {
      null
    } else {
      chunks.firstOrNull { timelineMs < it.endMs } ?: chunks.last()
    }
    val activeWordIdx = if (activeChunk != null) {
      val idx = activeChunk.words.indexOfLast { timelineMs >= it.startMs }
      idx.coerceIn(0, activeChunk.words.lastIndex)
    } else {
      -1
    }
    val progressBucket = ((timelineMs.toFloat() / totalTimelineMs.toFloat()).coerceIn(0f, 1f) * 100f).toInt()
    val cacheKey = if (showCaptions) {
      (beatIdx.toLong() shl 32) or
        (((activeChunk?.chunkIndex ?: 0).toLong() and 0xFFFFL) shl 16) or
        ((activeWordIdx.toLong() and 0xFFL) shl 8) or
        (progressBucket.toLong() and 0xFFL)
    } else {
      (beatIdx.toLong() shl 16) or (progressBucket.toLong() and 0xFFFFL)
    }

    cachedBitmaps[cacheKey]?.let { cached ->
      if (!cached.isRecycled) return cached
    }
    val rendered = renderOverlayBitmap(
      window = activeWindow,
      chunk = activeChunk,
      activeWordIdx = activeWordIdx,
      progressFraction = (timelineMs.toFloat() / totalTimelineMs.toFloat()).coerceIn(0f, 1f),
    )
    cachedBitmaps[cacheKey] = rendered
    if (cachedBitmaps.size > MAX_CACHE_ENTRIES) {
      val eldest = cachedBitmaps.entries.iterator().next()
      val oldestBmp = eldest.value
      cachedBitmaps.remove(eldest.key)
      if (!oldestBmp.isRecycled && oldestBmp !== rendered) {
        oldestBmp.recycle()
      }
    }
    return rendered
  }

  override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings =
    StaticOverlaySettings.Builder()
      .setBackgroundFrameAnchor(0f, -0.60f)
      .setOverlayFrameAnchor(0f, 0f)
      .setScale(1f, 1f)
      .setAlphaScale(1f)
      .build()

  override fun release() {
    super.release()
    clearCachedBitmaps()
  }

  private fun clearCachedBitmaps() {
    cachedBitmaps.values.forEach { bmp ->
      if (!bmp.isRecycled) bmp.recycle()
    }
    cachedBitmaps.clear()
  }

  private fun renderOverlayBitmap(
    window: LowerThirdBeatWindow?,
    chunk: KineticCaptionChunk?,
    activeWordIdx: Int,
    progressFraction: Float,
  ): Bitmap {
    val w = renderWidthPx.coerceAtLeast(320)
    val h = renderHeightPx.coerceAtLeast(180)
    val bitmap = createBitmap(w, h)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.TRANSPARENT)

    val padX = (w * 0.045f).coerceIn(24f, 52f)
    val contentW = (w - padX * 2f).toInt().coerceAtLeast(160)

    // Subtle whisper-clean uppercase desk cue (zero pill, zero box)
    val resolvedDesk = deskTag.ifBlank { "STUDIO" }.uppercase(Locale.US)
    val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = (accentColorArgb and 0x00FFFFFF) or 0xCC000000.toInt()
      textSize = (w * 0.024f).coerceIn(18f, 26f)
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
      letterSpacing = 0.14f
      textAlign = Paint.Align.CENTER
      setShadowLayer(6f, 0f, 2f, 0xCC000000.toInt())
    }
    val metaBaseline = h * 0.14f - metaPaint.fontMetrics.ascent
    canvas.drawText(resolvedDesk, w * 0.5f, metaBaseline, metaPaint)
    val metaBottom = metaBaseline + metaPaint.fontMetrics.descent

    if (showCaptions && chunk != null && chunk.words.isNotEmpty()) {
      // Live word-by-word kinetic broadcast captions — active spoken word lit in Chartreuse
      val captionSize = (w * 0.056f).coerceIn(32f, 58f)
      val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF8FAF8.toInt()
        textSize = captionSize
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setShadowLayer(10f, 0f, 3f, 0xE0000000.toInt())
      }
      val ssb = SpannableStringBuilder()
      chunk.words.forEachIndexed { idx, word ->
        if (idx > 0) ssb.append(' ')
        val start = ssb.length
        ssb.append(word.text)
        val end = ssb.length
        val wordColor = when {
          idx == activeWordIdx -> accentColorArgb
          idx < activeWordIdx -> 0xFFF8FAF8.toInt()
          else -> 0xFFB5C0B5.toInt()
        }
        ssb.setSpan(ForegroundColorSpan(wordColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      }
      val layout = StaticLayout.Builder
        .obtain(ssb, 0, ssb.length, captionPaint, contentW)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setMaxLines(3)
        .setLineSpacing(8f, 1.12f)
        .build()

      val availableTop = metaBottom + h * 0.06f
      val availableBottom = h * 0.86f
      val captionY = (availableTop + ((availableBottom - availableTop) - layout.height) * 0.42f)
        .coerceAtLeast(availableTop)
      canvas.withTranslation(padX, captionY) {
        layout.draw(this)
      }
    } else {
      // Captions disabled: clean borderless headline only (FP-06)
      val headlineText = window?.beat?.headline?.takeIf { it.isNotBlank() } ?: clipTitle
      val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF5F7F4.toInt()
        textSize = (w * 0.046f).coerceIn(26f, 48f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setShadowLayer(8f, 0f, 3f, 0xD8000000.toInt())
      }
      val layout = StaticLayout.Builder
        .obtain(headlineText, 0, headlineText.length, headlinePaint, contentW)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setMaxLines(2)
        .setEllipsize(TextUtils.TruncateAt.END)
        .build()
      val headlineY = metaBottom + h * 0.10f
      canvas.withTranslation(padX, headlineY) {
        layout.draw(this)
      }
    }

    // Sleek 4px bottom hairline timeline progress bar
    val barW = w * 0.68f
    val barLeft = (w - barW) * 0.5f
    val barTop = h * 0.91f
    val barH = (h * 0.011f).coerceIn(3f, 5f)
    val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0x2EFFFFFF
      style = Paint.Style.FILL
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = accentColorArgb
      style = Paint.Style.FILL
    }
    canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + barW, barTop + barH), barH / 2f, barH / 2f, trackPaint)
    val fillW = (barW * progressFraction.coerceIn(0.01f, 1f))
    canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + fillW, barTop + barH), barH / 2f, barH / 2f, fillPaint)

    return bitmap
  }

  companion object {
    const val CHARTREUSE_ARGB: Int = 0xFFC4F82A.toInt()
    private const val MAX_CACHE_ENTRIES = 10

    internal fun computeOverlayWidth(frameWidth: Int): Int =
      (frameWidth * 0.94f).toInt().coerceIn(320, frameWidth.coerceAtLeast(320))

    internal fun computeOverlayHeight(frameHeight: Int): Int =
      (frameHeight * 0.24f).toInt().coerceIn(180, 480)
  }
}
