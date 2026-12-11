package com.clipstudio.core.media.transformer

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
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
      clip.trimRange.durationMs.coerceAtLeast(1_000L)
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
  ) {
    val paletteRgb = (avatarStyle.studioPaletteHex and 0x00FFFFFFL).toInt()
    val midColor = 0xFF000000.toInt() or paletteRgb
    val topColor = 0xFF0B0E0C.toInt()
    val bottomColor = 0xFF070908.toInt()

    // Base dark newsroom gradient
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = LinearGradient(
        0f,
        0f,
        width.toFloat() * 0.35f,
        height.toFloat(),
        intArrayOf(topColor, midColor, bottomColor),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
      )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

    // Subtle chartreuse spotlight glow near top center
    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = RadialGradient(
        width * 0.5f,
        height * 0.28f,
        maxOf(width, height) * 0.52f,
        intArrayOf(0x28C4F82A, 0x0CC4F82A, Color.TRANSPARENT),
        floatArrayOf(0f, 0.52f, 1f),
        Shader.TileMode.CLAMP,
      )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)

    // Crisp editorial grid lines
    val gridStep = (minOf(width, height) / 14f).coerceIn(48f, 96f)
    val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0x16C4F82A
      strokeWidth = 1.5f
    }
    var gx = gridStep
    while (gx < width) {
      canvas.drawLine(gx, 0f, gx, height.toFloat(), gridPaint)
      gx += gridStep
    }
    var gy = gridStep
    while (gy < height) {
      canvas.drawLine(0f, gy, width.toFloat(), gy, gridPaint)
      gy += gridStep
    }

    val marginX = width * 0.068f
    val topMargin = height * 0.065f
    val contentWidth = width - marginX * 2f

    // Top masthead: Chartreuse desk pill + studio badge
    val chartreusePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFC4F82A.toInt()
      style = Paint.Style.FILL
    }
    val pillTextSize = (minOf(width, height) * 0.025f).coerceIn(22f, 34f)
    val deskTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFF141F00.toInt()
      textSize = pillTextSize
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      letterSpacing = 0.06f
    }
    val resolvedDesk = deskTag.ifBlank { "STUDIO" }.uppercase(Locale.US)
    val pillPadH = pillTextSize * 0.85f
    val pillH = pillTextSize * 1.9f
    val ellipsizedDesk = TextUtils.ellipsize(
      resolvedDesk,
      deskTextPaint,
      contentWidth * 0.55f,
      TextUtils.TruncateAt.END,
    ).toString()
    val pillW = deskTextPaint.measureText(ellipsizedDesk) + pillPadH * 2f
    val pillRect = RectF(marginX, topMargin, marginX + pillW, topMargin + pillH)
    canvas.drawRoundRect(pillRect, pillH * 0.25f, pillH * 0.25f, chartreusePaint)
    val deskMetrics = deskTextPaint.fontMetrics
    canvas.drawText(
      ellipsizedDesk,
      pillRect.left + pillPadH,
      pillRect.centerY() - (deskMetrics.ascent + deskMetrics.descent) / 2f,
      deskTextPaint,
    )

    val studioLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFA5B297.toInt()
      textSize = pillTextSize * 0.82f
      typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
      textAlign = Paint.Align.RIGHT
    }
    val modeTag = "${avatarStyle.label.uppercase(Locale.US)} · ON-DEVICE"
    canvas.drawText(
      modeTag,
      width - marginX,
      pillRect.centerY() - (studioLabelPaint.fontMetrics.ascent + studioLabelPaint.fontMetrics.descent) / 2f,
      studioLabelPaint,
    )

    // Project Title
    val titleSize = (minOf(width, height) * 0.052f).coerceIn(38f, 64f)
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = 0xFFF5F7F4.toInt()
      textSize = titleSize
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val resolvedTitle = title.ifBlank { "AI Clip Studio Story" }
    val titleLayout = StaticLayout.Builder
      .obtain(resolvedTitle, 0, resolvedTitle.length, titlePaint, contentWidth.toInt().coerceAtLeast(100))
      .setAlignment(Layout.Alignment.ALIGN_NORMAL)
      .setMaxLines(3)
      .setEllipsize(TextUtils.TruncateAt.END)
      .setLineSpacing(6f, 1.05f)
      .build()

    val titleTop = pillRect.bottom + height * 0.025f
    canvas.withTranslation(marginX, titleTop) {
      titleLayout.draw(this)
    }

    // Optional subtitle / lead hook
    var headerBottom = titleTop + titleLayout.height
    if (!subtitle.isNullOrBlank()) {
      val subSize = (titleSize * 0.48f).coerceIn(22f, 32f)
      val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC0CCA9.toInt()
        textSize = subSize
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
      }
      val subEllipsized = TextUtils.ellipsize(subtitle, subPaint, contentWidth, TextUtils.TruncateAt.END).toString()
      val subY = headerBottom + height * 0.018f - subPaint.fontMetrics.ascent
      canvas.drawText(subEllipsized, marginX, subY, subPaint)
      headerBottom = subY + subPaint.fontMetrics.descent
    }

    // Center Stage (above bottom 24% reserved for LowerThirdBitmapOverlay)
    val stageTop = maxOf(headerBottom + height * 0.04f, height * 0.30f)
    val stageBottom = height * 0.72f
    val stageRect = RectF(marginX, stageTop, width - marginX, stageBottom.coerceAtLeast(stageTop + 180f))

    if (avatarPortraitBitmap != null && !avatarPortraitBitmap.isRecycled) {
      val side = minOf(stageRect.width(), stageRect.height()) * 0.86f
      val cx = stageRect.centerX()
      val cy = stageRect.centerY()
      val portraitRect = RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
      val cardRadius = side * 0.08f
      val shader = BitmapShader(avatarPortraitBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
      val matrix = android.graphics.Matrix().apply {
        val sx = side / avatarPortraitBitmap.width.coerceAtLeast(1)
        val sy = side / avatarPortraitBitmap.height.coerceAtLeast(1)
        val scale = maxOf(sx, sy)
        setScale(scale, scale)
        postTranslate(portraitRect.left, portraitRect.top)
      }
      shader.setLocalMatrix(matrix)
      val portraitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
      canvas.drawRoundRect(portraitRect, cardRadius, cardRadius, portraitPaint)

      val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC4F82A.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 5f
      }
      canvas.drawRoundRect(portraitRect, cardRadius, cardRadius, ringPaint)
    } else {
      // Studio reticle + broadcast waveform emblem
      val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x24FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 2f
      }
      canvas.drawRoundRect(stageRect, 28f, 28f, framePaint)

      val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66C4F82A
        strokeWidth = (stageRect.width() / 90f).coerceIn(5f, 10f)
        strokeCap = Paint.Cap.ROUND
      }
      val barCount = 28
      val barStep = (stageRect.width() * 0.76f) / barCount
      val startX = stageRect.centerX() - (barCount * barStep) / 2f + barStep / 2f
      val maxBarH = stageRect.height() * 0.42f
      for (i in 0 until barCount) {
        val norm = 0.25f + 0.75f * abs(sin(i * 0.55f + 0.4f))
        val bh = maxBarH * norm
        val bx = startX + i * barStep
        canvas.drawLine(bx, stageRect.centerY() - bh / 2f, bx, stageRect.centerY() + bh / 2f, wavePaint)
      }
    }
  }
}
