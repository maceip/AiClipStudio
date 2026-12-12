package com.clipstudio.core.media.transformer

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.StoryBeat
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

enum class StudioAudioSegmentKind {
  VOICEOVER_WAV,
  SILENCE_WAV,
}

data class StudioAudioSegmentPlan(
  val beatId: String,
  val beatIndex: Int,
  val startMs: Long,
  val endMs: Long,
  val durationMs: Long,
  val kind: StudioAudioSegmentKind,
  val sourceAudioPath: String?,
  val clipStartOffsetMs: Long = 0L,
  val clipEndOffsetMs: Long = durationMs,
  val trailingSilenceMs: Long = 0L,
)

data class StudioVideoSegmentPlan(
  val sourceVideoUri: String?,
  val usesGeneratedBackdrop: Boolean,
  val trimStartMs: Long,
  val trimEndMs: Long,
  val durationMs: Long,
  val width: Int,
  val height: Int,
  val fps: Int,
)

data class StudioCompositionPlan(
  val clipId: String,
  val clipTitle: String,
  val deskTag: String,
  val totalDurationMs: Long,
  val videoSegment: StudioVideoSegmentPlan,
  val audioSegments: List<StudioAudioSegmentPlan>,
  val voicedSegmentCount: Int,
  val silentSegmentCount: Int,
  val effectiveBeats: List<StoryBeat> = emptyList(),
  val playbackSpeed: Float = 1.0f,
  val effectiveDurationMs: Long = (totalDurationMs / playbackSpeed.coerceIn(0.5f, 2.0f)).toLong().coerceAtLeast(500L),
)

/**
 * Pure-Kotlin timeline planner & PCM16 WAV generator for multi-track Studio compositions.
 * Separated from Android graphics calls so JVM unit tests run without Robolectric or stubs.
 */
object StudioCompositionPlanner {

  const val DEFAULT_WAV_SAMPLE_RATE_HZ = 44_100
  private const val WAV_HEADER_BYTES = 44

  fun buildPlan(
    clip: ClipProject,
    resolution: ExportResolution = ExportResolution.HD_1080_VERTICAL,
    frameRate: ExportFrameRate = ExportFrameRate.FPS_30,
    fileValidator: (String) -> Boolean = ::defaultAudioFileExists,
    wavDurationReader: (String) -> Long? = { path -> readWavDurationMs(File(path)) },
    playbackSpeed: Float = clip.playbackSpeed,
  ): StudioCompositionPlan {
    val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
    val orderedBeats = clip.beats.sortedBy { it.orderIndex }
    val rawTimelineTotalMs = if (orderedBeats.isNotEmpty()) {
      orderedBeats.sumOf { it.durationMs.coerceAtLeast(500L) }
    } else {
      clip.trimRange.durationMs.coerceAtLeast(1_000L)
    }

    val effectiveBeats = orderedBeats.map { beat ->
      val baseDuration = beat.durationMs.coerceAtLeast(500L)
      val beatVoice = beat.voiceoverPath?.trim()?.takeIf { it.isNotEmpty() && fileValidator(it) }
      val measuredMs = beatVoice?.let { wavDurationReader(it)?.coerceAtLeast(0L) }
      val effectiveBeatDuration = if (measuredMs != null) {
        maxOf(baseDuration, measuredMs)
      } else {
        baseDuration
      }
      if (effectiveBeatDuration == beat.durationMs) beat else beat.copy(durationMs = effectiveBeatDuration)
    }

    val timelineTotalMs = if (effectiveBeats.isNotEmpty()) {
      effectiveBeats.sumOf { it.durationMs }
    } else {
      maxOf(clip.trimRange.endMs, clip.trimRange.startMs + 500L, 1_000L)
    }

    val effectiveTrimStart = clip.trimRange.startMs.coerceIn(0L, (timelineTotalMs - 500L).coerceAtLeast(0L))
    val isUntrimmedAtEnd = effectiveBeats.isNotEmpty() && clip.trimRange.endMs >= rawTimelineTotalMs
    val effectiveTrimEnd = if (isUntrimmedAtEnd) {
      timelineTotalMs
    } else {
      clip.trimRange.endMs.coerceIn(effectiveTrimStart + 500L, timelineTotalMs)
    }
    val totalDurationMs = (effectiveTrimEnd - effectiveTrimStart).coerceAtLeast(500L)
    val effectiveDurationMs = (totalDurationMs / safeSpeed).toLong().coerceAtLeast(500L)

    val cleanVideoUri = clip.sourceVideoUri?.trim()?.takeIf { it.isNotEmpty() }
    val videoSegment = StudioVideoSegmentPlan(
      sourceVideoUri = cleanVideoUri,
      usesGeneratedBackdrop = cleanVideoUri == null,
      trimStartMs = effectiveTrimStart,
      trimEndMs = effectiveTrimEnd,
      durationMs = totalDurationMs,
      width = resolution.width,
      height = resolution.height,
      fps = frameRate.fps,
    )

    val hasBeatLevelVoice = effectiveBeats.any { beat ->
      val path = beat.voiceoverPath?.trim()
      !path.isNullOrEmpty() && fileValidator(path)
    }
    val clipFallbackVoice = if (!hasBeatLevelVoice) {
      clip.voiceoverPath?.trim()?.takeIf { it.isNotEmpty() && fileValidator(it) }
    } else {
      null
    }

    val audioSegments = mutableListOf<StudioAudioSegmentPlan>()

    if (effectiveBeats.isEmpty()) {
      audioSegments += buildSingleAudioSegment(
        beatId = "clip_${clip.id}",
        beatIndex = 0,
        outStartMs = 0L,
        durationMs = totalDurationMs,
        audioPath = clipFallbackVoice,
        audioOffsetMs = effectiveTrimStart,
        wavDurationReader = wavDurationReader,
      )
    } else {
      var beatTimelineCursorMs = 0L
      var outputCursorMs = 0L
      for ((idx, beat) in effectiveBeats.withIndex()) {
        val beatDuration = beat.durationMs.coerceAtLeast(500L)
        val beatStart = beatTimelineCursorMs
        val beatEnd = beatTimelineCursorMs + beatDuration
        beatTimelineCursorMs = beatEnd

        val overlapStart = maxOf(beatStart, effectiveTrimStart)
        val overlapEnd = minOf(beatEnd, effectiveTrimEnd)
        if (overlapEnd <= overlapStart) continue

        val segDuration = overlapEnd - overlapStart
        val beatVoice = beat.voiceoverPath?.trim()?.takeIf { it.isNotEmpty() && fileValidator(it) }
        val chosenPath = beatVoice ?: clipFallbackVoice
        val offsetInAudio = if (beatVoice != null) {
          overlapStart - beatStart
        } else {
          overlapStart
        }

        val segment = buildSingleAudioSegment(
          beatId = beat.id,
          beatIndex = idx,
          outStartMs = outputCursorMs,
          durationMs = segDuration,
          audioPath = chosenPath,
          audioOffsetMs = offsetInAudio,
          wavDurationReader = wavDurationReader,
        )
        audioSegments += segment
        outputCursorMs += segDuration
      }
    }

    val voicedCount = audioSegments.count { it.kind == StudioAudioSegmentKind.VOICEOVER_WAV }
    val silentCount = audioSegments.count { it.kind == StudioAudioSegmentKind.SILENCE_WAV }

    return StudioCompositionPlan(
      clipId = clip.id,
      clipTitle = clip.title,
      deskTag = clip.deskTag,
      totalDurationMs = totalDurationMs,
      videoSegment = videoSegment,
      audioSegments = audioSegments,
      voicedSegmentCount = voicedCount,
      silentSegmentCount = silentCount,
      effectiveBeats = effectiveBeats,
      playbackSpeed = safeSpeed,
      effectiveDurationMs = effectiveDurationMs,
    )
  }

  private fun buildSingleAudioSegment(
    beatId: String,
    beatIndex: Int,
    outStartMs: Long,
    durationMs: Long,
    audioPath: String?,
    audioOffsetMs: Long,
    wavDurationReader: (String) -> Long?,
  ): StudioAudioSegmentPlan {
    if (audioPath == null) {
      return StudioAudioSegmentPlan(
        beatId = beatId,
        beatIndex = beatIndex,
        startMs = outStartMs,
        endMs = outStartMs + durationMs,
        durationMs = durationMs,
        kind = StudioAudioSegmentKind.SILENCE_WAV,
        sourceAudioPath = null,
        clipStartOffsetMs = 0L,
        clipEndOffsetMs = durationMs,
        trailingSilenceMs = 0L,
      )
    }

    val measuredDurationMs = wavDurationReader(audioPath)
    if (measuredDurationMs != null) {
      val availableMs = (measuredDurationMs - audioOffsetMs).coerceAtLeast(0L)
      if (availableMs <= 0L) {
        return StudioAudioSegmentPlan(
          beatId = beatId,
          beatIndex = beatIndex,
          startMs = outStartMs,
          endMs = outStartMs + durationMs,
          durationMs = durationMs,
          kind = StudioAudioSegmentKind.SILENCE_WAV,
          sourceAudioPath = null,
          clipStartOffsetMs = 0L,
          clipEndOffsetMs = durationMs,
          trailingSilenceMs = 0L,
        )
      }
      val playMs = minOf(availableMs, durationMs)
      val trailingMs = (durationMs - playMs).coerceAtLeast(0L)
      return StudioAudioSegmentPlan(
        beatId = beatId,
        beatIndex = beatIndex,
        startMs = outStartMs,
        endMs = outStartMs + durationMs,
        durationMs = durationMs,
        kind = StudioAudioSegmentKind.VOICEOVER_WAV,
        sourceAudioPath = audioPath,
        clipStartOffsetMs = audioOffsetMs,
        clipEndOffsetMs = audioOffsetMs + playMs,
        trailingSilenceMs = trailingMs,
      )
    }

    return StudioAudioSegmentPlan(
      beatId = beatId,
      beatIndex = beatIndex,
      startMs = outStartMs,
      endMs = outStartMs + durationMs,
      durationMs = durationMs,
      kind = StudioAudioSegmentKind.VOICEOVER_WAV,
      sourceAudioPath = audioPath,
      clipStartOffsetMs = audioOffsetMs,
      clipEndOffsetMs = audioOffsetMs + durationMs,
      trailingSilenceMs = 0L,
    )
  }

  fun writeSilentPcm16MonoWav(
    outputFile: File,
    durationMs: Long,
    sampleRateHz: Int = DEFAULT_WAV_SAMPLE_RATE_HZ,
  ): File {
    require(sampleRateHz > 0) { "Sample rate must be positive, got $sampleRateHz" }
    outputFile.parentFile?.mkdirs()

    val safeDurationMs = durationMs.coerceAtLeast(1L)
    val sampleCount = ((safeDurationMs * sampleRateHz) / 1_000L).coerceAtLeast(1L)
    val dataByteCount = (sampleCount * 2L).coerceAtMost(Int.MAX_VALUE.toLong() - 36L).toInt()
    val byteRate = sampleRateHz * 2

    val header = ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
      put("RIFF".toByteArray(Charsets.US_ASCII))
      putInt(36 + dataByteCount)
      put("WAVE".toByteArray(Charsets.US_ASCII))
      put("fmt ".toByteArray(Charsets.US_ASCII))
      putInt(16) // PCM subchunk size
      putShort(1) // AudioFormat = 1 (PCM)
      putShort(1) // NumChannels = 1 (Mono)
      putInt(sampleRateHz)
      putInt(byteRate)
      putShort(2) // BlockAlign = 1 * 16 / 8
      putShort(16) // BitsPerSample = 16
      put("data".toByteArray(Charsets.US_ASCII))
      putInt(dataByteCount)
    }

    val zeroChunk = ByteArray(minOf(8192, dataByteCount))
    FileOutputStream(outputFile).use { out ->
      out.write(header.array())
      var remaining = dataByteCount
      while (remaining > 0) {
        val toWrite = minOf(zeroChunk.size, remaining)
        out.write(zeroChunk, 0, toWrite)
        remaining -= toWrite
      }
    }
    return outputFile
  }

  fun readWavDurationMs(file: File): Long? {
    if (!file.isFile || file.length() <= WAV_HEADER_BYTES) return null
    return runCatching {
      RandomAccessFile(file, "r").use { raf ->
        val riffHeader = ByteArray(12)
        if (raf.read(riffHeader) != 12) return@use null
        if (String(riffHeader, 0, 4, Charsets.US_ASCII) != "RIFF") return@use null
        if (String(riffHeader, 8, 4, Charsets.US_ASCII) != "WAVE") return@use null

        val fileLen = raf.length()
        var byteRate = 0L
        var dataBytes: Long? = null
        val chunkHeader = ByteArray(8)
        var pos = 12L

        while (pos + 8L <= fileLen) {
          raf.seek(pos)
          if (raf.read(chunkHeader) != 8) break
          val buf = ByteBuffer.wrap(chunkHeader).order(ByteOrder.LITTLE_ENDIAN)
          val id = String(chunkHeader, 0, 4, Charsets.US_ASCII)
          val size = buf.getInt(4).toLong() and 0xFFFF_FFFFL
          val bodyPos = pos + 8L

          if (id == "fmt " && size >= 16L && bodyPos + 16L <= fileLen) {
            val fmt = ByteArray(16)
            raf.readFully(fmt)
            val fmtBuf = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
            val channels = fmtBuf.getShort(2).toInt().coerceAtLeast(1)
            val sampleRate = fmtBuf.getInt(4).toLong()
            val rawByteRate = fmtBuf.getInt(8).toLong()
            val bitsPerSample = fmtBuf.getShort(14).toInt().coerceAtLeast(8)
            byteRate = if (rawByteRate > 0L) rawByteRate else (sampleRate * channels * bitsPerSample) / 8L
          } else if (id == "data") {
            dataBytes = minOf(size, (fileLen - bodyPos).coerceAtLeast(0L))
            break
          }
          pos = bodyPos + size + (size and 1L)
        }

        if (byteRate <= 0L || dataBytes == null) null else (dataBytes * 1_000L) / byteRate
      }
    }.getOrNull()
  }

  private fun defaultAudioFileExists(path: String): Boolean {
    val f = File(path)
    return f.isFile && f.length() > WAV_HEADER_BYTES
  }
}

/**
 * Generates dark studio backdrops (PNG), silent PCM16 WAV padding tracks, and pure-Kotlin
 * [StudioCompositionPlan] schedules for Media3 multi-track export.
 */
object StudioFrameCanvasGenerator {

  fun buildCompositionPlan(
    clip: ClipProject,
    resolution: ExportResolution = ExportResolution.HD_1080_VERTICAL,
    frameRate: ExportFrameRate = ExportFrameRate.FPS_30,
    playbackSpeed: Float = clip.playbackSpeed,
  ): StudioCompositionPlan = StudioCompositionPlanner.buildPlan(
    clip = clip,
    resolution = resolution,
    frameRate = frameRate,
    playbackSpeed = playbackSpeed,
  )

  fun writeSilentPcm16MonoWav(
    outputFile: File,
    durationMs: Long,
    sampleRateHz: Int = StudioCompositionPlanner.DEFAULT_WAV_SAMPLE_RATE_HZ,
  ): File = StudioCompositionPlanner.writeSilentPcm16MonoWav(
    outputFile = outputFile,
    durationMs = durationMs,
    sampleRateHz = sampleRateHz,
  )

  fun generateBackdropPng(
    outputFile: File,
    title: String,
    deskTag: String,
    avatarStyle: AvatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
    width: Int = ExportResolution.HD_1080_VERTICAL.width,
    height: Int = ExportResolution.HD_1080_VERTICAL.height,
    avatarPortraitBitmap: Bitmap? = null,
    subtitle: String? = null,
    portraitRectOut: RectF? = null,
    sourcePortraitBitmap: Bitmap? = null,
    sourceCropRect: Rect? = null,
  ): File {
    val safeW = width.coerceAtLeast(320)
    val safeH = height.coerceAtLeast(320)
    outputFile.parentFile?.mkdirs()

    val bitmap = createBitmap(safeW, safeH)
    try {
      val canvas = Canvas(bitmap)
      drawBackdropToCanvas(
        canvas = canvas,
        width = safeW,
        height = safeH,
        title = title,
        deskTag = deskTag,
        avatarStyle = avatarStyle,
        avatarPortraitBitmap = avatarPortraitBitmap,
        subtitle = subtitle,
        portraitRectOut = portraitRectOut,
        sourcePortraitBitmap = sourcePortraitBitmap,
        sourceCropRect = sourceCropRect,
      )
      FileOutputStream(outputFile).use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
      }
      return outputFile
    } finally {
      if (!bitmap.isRecycled) {
        bitmap.recycle()
      }
    }
  }

  private fun drawBackdropToCanvas(
    canvas: Canvas,
    width: Int,
    height: Int,
    title: String,
    deskTag: String,
    avatarStyle: AvatarStyle,
    avatarPortraitBitmap: Bitmap?,
    subtitle: String?,
    portraitRectOut: RectF? = null,
    sourcePortraitBitmap: Bitmap? = null,
    sourceCropRect: Rect? = null,
  ) {
    val obsidian = 0xFF080B09.toInt()
    val wF = width.toFloat()
    val hF = height.toFloat()

    // Mode A: Full-res original portrait + face crop rect -> full-bleed 9:16 M_c2o paste-back canvas
    if (sourcePortraitBitmap != null && !sourcePortraitBitmap.isRecycled && sourceCropRect != null && !sourceCropRect.isEmpty) {
      canvas.drawColor(obsidian)
      val srcW = sourcePortraitBitmap.width.toFloat().coerceAtLeast(1f)
      val srcH = sourcePortraitBitmap.height.toFloat().coerceAtLeast(1f)
      val coverScale = maxOf(wF / srcW, hF / srcH)
      val scaledW = srcW * coverScale
      val scaledH = srcH * coverScale
      val faceCxScaled = sourceCropRect.exactCenterX() * coverScale
      val faceCyScaled = sourceCropRect.exactCenterY() * coverScale
      val minDx = (wF - scaledW).coerceAtMost(0f)
      val minDy = (hF - scaledH).coerceAtMost(0f)
      val dx = (wF * 0.5f - faceCxScaled).coerceIn(minDx, 0f)
      val dy = (hF * 0.36f - faceCyScaled).coerceIn(minDy, 0f)

      val matrix = android.graphics.Matrix().apply {
        setScale(coverScale, coverScale)
        postTranslate(dx, dy)
      }
      val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
      canvas.drawBitmap(sourcePortraitBitmap, matrix, bmpPaint)

      portraitRectOut?.set(
        sourceCropRect.left * coverScale + dx,
        sourceCropRect.top * coverScale + dy,
        sourceCropRect.right * coverScale + dx,
        sourceCropRect.bottom * coverScale + dy,
      )

      // Smooth lower obsidian scrim for crisp borderless kinetic captions
      val scrimTop = hF * 0.56f
      val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
          0f,
          scrimTop,
          0f,
          hF,
          intArrayOf(0x00080B09, 0x5A080B09, 0xCC080B09.toInt(), 0xF5080B09.toInt()),
          floatArrayOf(0f, 0.32f, 0.72f, 1f),
          Shader.TileMode.CLAMP,
        )
      }
      canvas.drawRect(0f, scrimTop, wF, hF, scrimPaint)
      return
    }

    // Mode B: Full-bleed edge-to-edge studio portrait framing (zero tiny square box, zero grid, zero static title wall)
    if (avatarPortraitBitmap != null && !avatarPortraitBitmap.isRecycled) {
      canvas.drawColor(obsidian)
      val portraitRect = if (height > width) {
        // Vertical 9:16: edge-to-edge full width flush at top so hair/shoulders bleed naturally
        val side = wF * 1.12f
        val left = (wF - side) * 0.5f
        RectF(left, 0f, left + side, side)
      } else {
        // Landscape / 1:1: full-bleed cover centered slightly above midpoint
        val side = maxOf(wF, hF)
        val left = (wF - side) * 0.5f
        val top = ((hF - side) * 0.25f).coerceAtMost(0f)
        RectF(left, top, left + side, top + side)
      }
      portraitRectOut?.set(portraitRect)

      val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
      canvas.drawBitmap(avatarPortraitBitmap, null, portraitRect, bmpPaint)

      // Silky multi-stop lower fade melting the portrait seamlessly into the dark obsidian broadcast floor
      val fadeTop = if (height > width) portraitRect.bottom * 0.62f else hF * 0.58f
      val fadeBottom = if (height > width) portraitRect.bottom else hF
      val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
          0f,
          fadeTop,
          0f,
          fadeBottom,
          intArrayOf(0x00080B09, 0x60080B09, 0xD8080B09.toInt(), obsidian),
          floatArrayOf(0f, 0.42f, 0.80f, 1f),
          Shader.TileMode.CLAMP,
        )
      }
      canvas.drawRect(0f, fadeTop, wF, hF, scrimPaint)
      return
    }

    // Mode C: Clean editorial backdrop when no avatar portrait is enrolled (zero graph-paper grid)
    val paletteRgb = (avatarStyle.studioPaletteHex and 0x00FFFFFFL).toInt()
    val midColor = 0xFF000000.toInt() or paletteRgb
    val topColor = 0xFF0B0E0C.toInt()
    val bottomColor = 0xFF070908.toInt()

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = LinearGradient(
        0f,
        0f,
        wF * 0.35f,
        hF,
        intArrayOf(topColor, midColor, bottomColor),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
      )
    }
    canvas.drawRect(0f, 0f, wF, hF, bgPaint)

    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = RadialGradient(
        wF * 0.5f,
        hF * 0.30f,
        maxOf(wF, hF) * 0.50f,
        intArrayOf(0x22C4F82A, 0x08C4F82A, Color.TRANSPARENT),
        floatArrayOf(0f, 0.52f, 1f),
        Shader.TileMode.CLAMP,
      )
    }
    canvas.drawRect(0f, 0f, wF, hF, glowPaint)

    val marginX = wF * 0.072f
    val topMargin = hF * 0.14f
    val contentWidth = wF - marginX * 2f

    val deskTextSize = (minOf(wF, hF) * 0.024f).coerceIn(22f, 34f)
    val deskTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFC4F82A.toInt()
      textSize = deskTextSize
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      letterSpacing = 0.09f
    }
    val resolvedDesk = deskTag.ifBlank { "STUDIO" }.uppercase(Locale.US)
    val ellipsizedDesk = TextUtils.ellipsize(resolvedDesk, deskTextPaint, contentWidth * 0.75f, TextUtils.TruncateAt.END).toString()
    val deskBaseline = topMargin - deskTextPaint.fontMetrics.ascent
    canvas.drawText(ellipsizedDesk, marginX, deskBaseline, deskTextPaint)
    val deskBottom = deskBaseline + deskTextPaint.fontMetrics.descent

    val titleSize = (minOf(wF, hF) * 0.056f).coerceIn(40f, 68f)
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFF5F7F4.toInt()
      textSize = titleSize
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val titleLayout = StaticLayout.Builder
      .obtain(title, 0, title.length, titlePaint, contentWidth.toInt().coerceAtLeast(100))
      .setAlignment(Layout.Alignment.ALIGN_NORMAL)
      .setMaxLines(3)
      .setEllipsize(TextUtils.TruncateAt.END)
      .setLineSpacing(6f, 1.05f)
      .build()
    val titleTop = deskBottom + hF * 0.022f
    canvas.withTranslation(marginX, titleTop) {
      titleLayout.draw(this)
    }
    if (!subtitle.isNullOrBlank()) {
      val subSize = (titleSize * 0.46f).coerceIn(22f, 32f)
      val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC0CCA9.toInt()
        textSize = subSize
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
      }
      val subEllipsized = TextUtils.ellipsize(subtitle, subPaint, contentWidth, TextUtils.TruncateAt.END).toString()
      val subY = titleTop + titleLayout.height + hF * 0.02f - subPaint.fontMetrics.ascent
      canvas.drawText(subEllipsized, marginX, subY, subPaint)
    }
  }
}
