package com.clipstudio.core.ml.avatar

import android.graphics.Bitmap
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

data class AnimatedAvatarAudioSpan(
  val startMs: Long,
  val endMs: Long,
  val wavPath: String?,
  val sourceOffsetMs: Long = 0L,
)

data class AnimatedAvatarRenderRequest(
  val clipId: String,
  val profile: AvatarEnrollmentProfile,
  val spans: List<AnimatedAvatarAudioSpan>,
  val totalDurationMs: Long,
  val stagingDir: File,
  val targetFps: Int = 25,
  val accelerator: AvatarAccelerator = AvatarAccelerator.GPU,
)

data class AnimatedAvatarTimeline(
  val fps: Int,
  val totalDurationMs: Long,
  val frameFiles: List<File>,
  val frameWidth: Int = LiteRtDittoAvatarHarness.PORTRAIT_SIZE,
  val frameHeight: Int = LiteRtDittoAvatarHarness.PORTRAIT_SIZE,
) {
  fun frameFileAtTimeMs(timeMs: Long): File? {
    if (frameFiles.isEmpty()) return null
    val safeFps = fps.coerceAtLeast(1)
    val idx = ((timeMs.coerceAtLeast(0L) * safeFps) / 1_000L)
      .toInt()
      .coerceIn(0, frameFiles.lastIndex)
    return frameFiles[idx]
  }
}

interface AnimatedAvatarFrameRenderer {
  fun isDittoReadyOnDisk(): Boolean

  fun resolveEnrollmentProfile(clipId: String?): AvatarEnrollmentProfile?

  suspend fun renderAnimatedFrames(
    request: AnimatedAvatarRenderRequest,
    onProgress: (completedFrames: Int, totalExpectedFrames: Int) -> Unit = { _, _ -> },
  ): AnimatedAvatarTimeline?

  suspend fun renderFramesWithCallback(
    request: AnimatedAvatarRenderRequest,
    onFrame: suspend (frameIndex: Int, frameTimeMs: Long, frameBitmap: Bitmap) -> Unit,
  ): Int?
}

@Singleton
class LiteRtAnimatedAvatarFrameRenderer @Inject constructor(
  private val dittoHarness: DittoAvatarHarness,
  private val harnessRegistry: ModelHarnessRegistry,
  private val creatorCloneStore: CreatorCloneStore,
) : AnimatedAvatarFrameRenderer {

  override fun isDittoReadyOnDisk(): Boolean =
    harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_DITTO_LITERT).ready

  override fun resolveEnrollmentProfile(clipId: String?): AvatarEnrollmentProfile? =
    creatorCloneStore.resolveEffectiveAvatarProfile(clipId)

  override suspend fun renderAnimatedFrames(
    request: AnimatedAvatarRenderRequest,
    onProgress: (completedFrames: Int, totalExpectedFrames: Int) -> Unit,
  ): AnimatedAvatarTimeline? {
    if (!canRender(request)) return null
    val voicedSpans = validVoicedSpans(request)
    if (voicedSpans.isEmpty()) return null

    if (dittoHarness.loadRuntimeSubgraphs(request.accelerator).isFailure) {
      return null
    }

    return try {
      val fps = request.targetFps.coerceIn(1, 60)
      val totalFrames = totalFrameCount(request.totalDurationMs, fps)
      val framesPerWindow = ((0.4 * fps).roundToInt()).coerceAtLeast(1)
      request.stagingDir.mkdirs()

      val slotFiles = arrayOfNulls<File>(totalFrames)
      var renderedFrames = 0

      for (span in voicedSpans) {
        val spanStartFrame = ((span.startMs.coerceIn(0L, request.totalDurationMs) * fps) / 1_000L)
          .toInt()
          .coerceIn(0, totalFrames - 1)
        val spanEndFrame = (((span.endMs.coerceIn(0L, request.totalDurationMs) * fps) + 999L) / 1_000L)
          .toInt()
          .coerceIn(spanStartFrame, totalFrames)
        val spanFrameCount = spanEndFrame - spanStartFrame
        if (spanFrameCount <= 0) continue

        val windows = buildSpanHubertWindows(span)
        var spanFrameOffset = 0
        for (window in windows) {
          if (spanFrameOffset >= spanFrameCount) break
          currentCoroutineContext().ensureActive()

          val batch = dittoHarness.driveAudioWindowFrames(window, request.profile)
          if (batch.isFailure) {
            if (renderedFrames == 0) return null
            break
          }
          val bitmaps = batch.getOrThrow()
          if (bitmaps.isEmpty()) continue

          val windowSlots = minOf(framesPerWindow, spanFrameCount - spanFrameOffset)
          val usableCount = minOf(bitmaps.size, windowSlots)
          var lastWrittenFile: File? = null

          for (j in bitmaps.indices) {
            val bmp = bitmaps[j]
            try {
              if (j < usableCount) {
                val frameIdx = spanStartFrame + spanFrameOffset + j
                val outFile = File(request.stagingDir, "ditto_%06d.png".format(frameIdx))
                FileOutputStream(outFile).use { out ->
                  bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                slotFiles[frameIdx] = outFile
                lastWrittenFile = outFile
                renderedFrames += 1
              }
            } finally {
              runCatching { if (!bmp.isRecycled) bmp.recycle() }
            }
          }

          // If a simplified harness produced fewer than windowSlots frames, hold the last frame
          // across the remainder of this 0.4s window without writing duplicate PNGs.
          if (lastWrittenFile != null && usableCount < windowSlots) {
            for (j in usableCount until windowSlots) {
              slotFiles[spanStartFrame + spanFrameOffset + j] = lastWrittenFile
            }
          }

          spanFrameOffset += windowSlots
          onProgress(renderedFrames.coerceAtMost(totalFrames), totalFrames)
        }
      }

      if (renderedFrames == 0) return null

      fillSilentTimelineSlots(slotFiles, request)
      AnimatedAvatarTimeline(
        fps = fps,
        totalDurationMs = request.totalDurationMs,
        frameFiles = slotFiles.map { it!! },
      )
    } finally {
      withContext(NonCancellable) {
        runCatching { dittoHarness.unloadRuntime() }
      }
    }
  }

  override suspend fun renderFramesWithCallback(
    request: AnimatedAvatarRenderRequest,
    onFrame: suspend (frameIndex: Int, frameTimeMs: Long, frameBitmap: Bitmap) -> Unit,
  ): Int? {
    if (!canRender(request)) return null
    val voicedSpans = validVoicedSpans(request)
    if (voicedSpans.isEmpty()) return null

    if (dittoHarness.loadRuntimeSubgraphs(request.accelerator).isFailure) {
      return null
    }

    return try {
      val fps = request.targetFps.coerceIn(1, 60)
      val totalFrames = totalFrameCount(request.totalDurationMs, fps)
      val framesPerWindow = ((0.4 * fps).roundToInt()).coerceAtLeast(1)
      var emittedCount = 0

      for (span in voicedSpans) {
        val spanStartFrame = ((span.startMs.coerceIn(0L, request.totalDurationMs) * fps) / 1_000L)
          .toInt()
          .coerceIn(0, totalFrames - 1)
        val spanEndFrame = (((span.endMs.coerceIn(0L, request.totalDurationMs) * fps) + 999L) / 1_000L)
          .toInt()
          .coerceIn(spanStartFrame, totalFrames)
        val spanFrameCount = spanEndFrame - spanStartFrame
        if (spanFrameCount <= 0) continue

        val windows = buildSpanHubertWindows(span)
        var spanFrameOffset = 0
        for (window in windows) {
          if (spanFrameOffset >= spanFrameCount) break
          currentCoroutineContext().ensureActive()

          val batch = dittoHarness.driveAudioWindowFrames(window, request.profile)
          if (batch.isFailure) {
            if (emittedCount == 0) return null
            break
          }
          val bitmaps = batch.getOrThrow()
          if (bitmaps.isEmpty()) continue

          val windowSlots = minOf(framesPerWindow, spanFrameCount - spanFrameOffset)
          val usableCount = minOf(bitmaps.size, windowSlots)

          for (j in usableCount until bitmaps.size) {
            runCatching { if (!bitmaps[j].isRecycled) bitmaps[j].recycle() }
          }

          var nextToEmit = 0
          try {
            for (j in 0 until usableCount) {
              val frameIdx = spanStartFrame + spanFrameOffset + j
              val frameTimeMs = (frameIdx.toLong() * 1_000L) / fps
              nextToEmit = j + 1
              onFrame(frameIdx, frameTimeMs, bitmaps[j])
              emittedCount += 1
            }
          } catch (t: Throwable) {
            for (k in nextToEmit until usableCount) {
              runCatching { if (!bitmaps[k].isRecycled) bitmaps[k].recycle() }
            }
            throw t
          }

          spanFrameOffset += windowSlots
        }
      }

      if (emittedCount == 0) null else emittedCount
    } finally {
      withContext(NonCancellable) {
        runCatching { dittoHarness.unloadRuntime() }
      }
    }
  }

  private fun canRender(request: AnimatedAvatarRenderRequest): Boolean {
    if (request.totalDurationMs <= 0L) return false
    if (!isDittoReadyOnDisk()) return false
    val fRef = File(request.profile.fRefPath)
    val mRef = File(request.profile.mRefPath)
    return fRef.isFile && fRef.length() > 0L && mRef.isFile && mRef.length() > 0L
  }

  private fun validVoicedSpans(request: AnimatedAvatarRenderRequest): List<AnimatedAvatarAudioSpan> =
    request.spans
      .filter { span ->
        val wavPath = span.wavPath
        span.endMs > span.startMs &&
          !wavPath.isNullOrBlank() &&
          File(wavPath).let { it.isFile && it.length() > 44L }
      }
      .sortedBy { it.startMs }

  private fun buildSpanHubertWindows(span: AnimatedAvatarAudioSpan): List<FloatArray> {
    val wavFile = File(span.wavPath!!)
    val decoded = PcmAudioResampler.parsePcm16MonoWav(wavFile)
    val pcm16k = PcmAudioResampler.resampleLinear(
      decoded.samples,
      decoded.sampleRateHz,
      PcmAudioResampler.HUBERT_SAMPLE_RATE_HZ,
    )
    if (pcm16k.isEmpty()) return emptyList()

    val spanDurMs = (span.endMs - span.startMs).coerceAtLeast(1L)
    val startSample = ((span.sourceOffsetMs.coerceAtLeast(0L) * PcmAudioResampler.HUBERT_SAMPLE_RATE_HZ) / 1_000L)
      .toInt()
      .coerceIn(0, pcm16k.size)
    val targetSampleCount = ((spanDurMs * PcmAudioResampler.HUBERT_SAMPLE_RATE_HZ) / 1_000L)
      .toInt()
      .coerceAtLeast(1)

    val availableCount = (pcm16k.size - startSample).coerceAtLeast(0)
    val copyTotal = minOf(targetSampleCount, availableCount)
    val spanSamples = FloatArray(targetSampleCount)
    if (copyTotal > 0) {
      System.arraycopy(pcm16k, startSample, spanSamples, 0, copyTotal)
    }

    val windows = ArrayList<FloatArray>()
    var offset = 0
    while (offset < spanSamples.size) {
      val win = FloatArray(PcmAudioResampler.HUBERT_WINDOW_SAMPLES)
      val len = minOf(PcmAudioResampler.HUBERT_WINDOW_SAMPLES, spanSamples.size - offset)
      System.arraycopy(spanSamples, offset, win, 0, len)
      windows += win
      offset += PcmAudioResampler.HUBERT_WINDOW_SAMPLES
    }
    return windows
  }

  private fun fillSilentTimelineSlots(
    slotFiles: Array<File?>,
    request: AnimatedAvatarRenderRequest,
  ) {
    val firstRendered = slotFiles.firstOrNull { it != null } ?: return
    val portraitSrc = request.profile.portraitPngPath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
    val leadingFile = if (portraitSrc != null) {
      File(request.stagingDir, "ditto_neutral.png").also { dst ->
        if (!dst.isFile || dst.length() == 0L) {
          portraitSrc.copyTo(dst, overwrite = true)
        }
      }
    } else {
      firstRendered
    }

    var lastSeen: File = leadingFile
    for (i in slotFiles.indices) {
      val cur = slotFiles[i]
      if (cur != null) {
        lastSeen = cur
      } else {
        slotFiles[i] = lastSeen
      }
    }
  }

  private fun totalFrameCount(totalDurationMs: Long, fps: Int): Int =
    (((totalDurationMs.coerceAtLeast(1L) * fps) + 999L) / 1_000L).toInt().coerceAtLeast(1)
}
