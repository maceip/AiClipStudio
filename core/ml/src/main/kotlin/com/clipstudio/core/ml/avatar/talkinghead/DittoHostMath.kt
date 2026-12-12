package com.clipstudio.core.ml.avatar.talkinghead

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Mono PCM in [-1, 1) and its sample rate. */
class WavAudio(val samples: FloatArray, val sampleRate: Int)

/** One row of the DDIM schedule. For the last step [tNext] is -1 and the three factors are unused (NaN). */
class DdimStep(val t: Int, val tNext: Int, val sqrtAlphaNext: Float, val c: Float, val sigma: Float) {
  val isLast: Boolean get() = tNext < 0
}

/** Output of one `lmdm_step` graph call: both [1, 80, 265], flattened row-major. */
class LmdmPrediction(val xStart: FloatArray, val predNoise: FloatArray)

/** `(x [80*265], cond_frame [265], cond [80*1103], t) -> (x_start, pred_noise)`; the only neural part of S5. */
fun interface LmdmStepFn {
  fun predict(x: FloatArray, condFrame: FloatArray, cond: FloatArray, t: Float): LmdmPrediction
}

/** A 265-vector split into its parts (upstream `_cvt_LP_motion_info`). [scale] already has the +1 applied. */
class DittoMotion(
  val scale: Float,
  val pitch: FloatArray,
  val yaw: FloatArray,
  val roll: FloatArray,
  val t: FloatArray,
  val exp: FloatArray,
)

/** What the driver needs from the motion extractor outputs of the portrait (`make_source`). */
class DittoSource(
  val motion: DittoMotion,
  /** canonical keypoints [21*3] */
  val kp: FloatArray,
  val pitchDeg: Float,
  val yawDeg: Float,
  val rollDeg: Float,
  /** source keypoints x_s [21*3] */
  val xS: FloatArray,
)

class Audio2MotionResult(
  /** [frames * 265] */
  val motion: FloatArray,
  val frames: Int,
  val windows: Int,
)

/**
 * Host math of the Ditto talking-head loop: a function-by-function port of the numpy reference `ref_pipeline.py`
 * (stages S0, S3..S6, S8). No Android, no LiteRT. All tensors are flat row-major float arrays.
 *
 * float32 / float64 choices follow the reference line by line, because the diffusion schedule is only stable in
 * float64 and everything else is defined in float32.
 */
object DittoHostMath {
  const val SAMPLE_RATE = 16_000
  const val FPS = 25
  const val SAMPLES_PER_FRAME = 640
  const val HUBERT_CHUNK = 6_480
  const val HUBERT_TFLITE_IN = 6_400
  const val HUBERT_LEAD_PAD = 2_000
  const val HUBERT_FRAMES_PER_CALL = 5
  const val HUBERT_ENC_FRAMES = 19
  const val HUBERT_DIM = 1_024
  const val HUBERT_VALID_LO = 6
  const val HUBERT_VALID_HI = 16
  const val SEQ_FRAMES = 80
  const val OVERLAP = 10
  const val VALID_CLIP_LEN = SEQ_FRAMES - OVERLAP
  const val MOTION_DIM = 265
  const val POSE_DIMS = 202
  const val COND_DIM = 1_103
  const val N_TIMESTEPS = 1_000
  // 25 DDIM steps halve LMDM diffusion time versus the upstream reference default of 50; the
  // interactive preview path already renders at 20 steps, so export stays at/above proven quality.
  const val DEFAULT_SAMPLING_STEPS = 25
  const val SMO_K_D = 3
  const val DELTA_PITCH_DEG = 2.0f
  const val GAZE_X_RATIO = 0.26f
  const val GAZE_Y_RATIO = 0.28f
  const val BLINK_OPEN_MIN = 60
  const val BLINK_OPEN_MAX = 100
  const val EXPRESSIVE_BLINK_OPEN_MIN = 45
  const val EXPRESSIVE_BLINK_OPEN_MAX = 85
  const val NET_SIZE = 256
  const val KP_FLOATS = 63

  private val LIP_KP = intArrayOf(6, 12, 14, 17, 19, 20)
  private val EYE_KP = intArrayOf(11, 13, 15, 16, 18)
  private const val PI_F = Math.PI.toFloat()

  // ------------------------------------------------------------------------------------------------------------
  // S0  audio
  // ------------------------------------------------------------------------------------------------------------

  /**
   * `read_wav_mono`: PCM WAV (8/16/24/32-bit integer) -> float32 mono in [-1, 1). Channels are averaged.
   * Anything else (float WAV, compressed WAV, missing chunks) is rejected with a plain message.
   */
  fun readWavMono(bytes: ByteArray): WavAudio {
    require(bytes.size >= 12 && tag(bytes, 0) == "RIFF" && tag(bytes, 8) == "WAVE") { "This is not a WAV file." }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var channels = 0
    var sampleRate = 0
    var bits = 0
    var blockAlign = 0
    var haveFmt = false
    var dataOffset = -1
    var dataLength = 0
    var pos = 12
    while (pos + 8 <= bytes.size) {
      val id = tag(bytes, pos)
      val size = buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL
      val body = pos + 8
      if (id == "fmt ") {
        require(size >= 16 && body + 16 <= bytes.size) { "The WAV file has a damaged format header." }
        var format = buf.getShort(body).toInt() and 0xFFFF
        channels = buf.getShort(body + 2).toInt() and 0xFFFF
        sampleRate = buf.getInt(body + 4)
        blockAlign = buf.getShort(body + 12).toInt() and 0xFFFF
        bits = buf.getShort(body + 14).toInt() and 0xFFFF
        if (format == 0xFFFE) { // WAVE_FORMAT_EXTENSIBLE: the real format is the first 2 bytes of the sub-format GUID
          require(size >= 40 && body + 40 <= bytes.size) { "The WAV file has a damaged format header." }
          format = buf.getShort(body + 24).toInt() and 0xFFFF
        }
        require(format == 1) { "Only uncompressed integer PCM WAV files are supported (this file uses format $format)." }
        haveFmt = true
      } else if (id == "data") {
        require(haveFmt) { "The WAV file has audio data before its format header." }
        dataOffset = body
        dataLength = min(size, (bytes.size - body).toLong()).toInt()
        break
      }
      val next = body.toLong() + size + (size and 1L)
      if (next > bytes.size) break
      pos = next.toInt()
    }
    require(haveFmt) { "The WAV file has no format header." }
    require(dataOffset >= 0) { "The WAV file has no audio data." }
    require(channels >= 1) { "The WAV file reports $channels channels." }
    require(sampleRate > 0) { "The WAV file reports a sample rate of $sampleRate Hz." }
    require(bits == 8 || bits == 16 || bits == 24 || bits == 32) { "Unsupported WAV sample size: $bits bits." }
    val sw = bits / 8
    require(blockAlign == sw * channels) { "The WAV file has an inconsistent format header." }
    val frames = dataLength / blockAlign
    require(frames > 0) { "The WAV file contains no audio." }

    val out = FloatArray(frames)
    val chF = channels.toFloat()
    for (i in 0 until frames) {
      var sum = 0f
      for (c in 0 until channels) {
        val p = dataOffset + (i * channels + c) * sw
        val v = when (sw) {
          2 -> buf.getShort(p).toFloat() / 32768.0f
          4 -> buf.getInt(p).toFloat() / 2147483648.0f
          3 -> {
            val u = (bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8) or ((bytes[p + 2].toInt() and 0xFF) shl 16)
            (u - ((u and 0x800000) shl 1)).toFloat() / 8388608.0f
          }
          else -> ((bytes[p].toInt() and 0xFF).toFloat() - 128.0f) / 128.0f
        }
        sum += v
      }
      out[i] = if (channels == 1) sum else sum / chF
    }
    return WavAudio(out, sampleRate)
  }

  private fun tag(bytes: ByteArray, pos: Int): String = String(bytes, pos, 4, Charsets.US_ASCII)

  /** Modified Bessel function I0 by its power series (40 terms, like the reference; stops once terms no longer change the sum). */
  internal fun besselI0(x: Double): Double {
    var s = 1.0
    var term = 1.0
    val q = (x / 2.0) * (x / 2.0)
    for (k in 1 until 40) {
      term = term * q / (k.toDouble() * k.toDouble())
      val next = s + term
      if (next == s && k.toDouble() * k.toDouble() > q) break // later terms are smaller still: identical result
      s = next
    }
    return s
  }

  /**
   * `resample_sinc`: Kaiser-windowed sinc resampler. out[n] = sum_k x[k] * h(n * srIn / srOut - k), output length
   * ceil(len * srOut / srIn). Computed in float64 and rounded to float32 at the end.
   */
  fun resampleSinc(
    x: FloatArray,
    srIn: Int,
    srOut: Int = SAMPLE_RATE,
    zeros: Int = 32,
    rolloff: Double = 0.945,
    beta: Double = 14.769656459379492,
  ): FloatArray {
    require(srIn > 0 && srOut > 0) { "Invalid sample rate ($srIn Hz -> $srOut Hz)." }
    if (srIn == srOut) return x.copyOf()
    val ratio = srOut / srIn.toDouble()
    val fc = min(1.0, ratio) * rolloff
    val half = ceil(zeros / min(1.0, ratio)).toInt()
    val nOut = ceil(x.size * ratio).toInt()
    val i0b = besselI0(beta)
    val halfD = half.toDouble()
    val out = FloatArray(nOut)
    for (n in 0 until nOut) {
      val t = n / ratio
      val k0 = floor(t).toLong()
      var acc = 0.0
      for (off in -half + 1..half) {
        val idx = k0 + off
        if (idx < 0 || idx >= x.size) continue
        val d = t - idx
        if (abs(d) >= halfD) continue
        val r = d / halfD
        val w = besselI0(beta * sqrt((1.0 - r * r).coerceIn(0.0, 1.0))) / i0b
        acc += x[idx.toInt()].toDouble() * (fc * sinc(fc * d) * w)
      }
      out[n] = acc.toFloat()
    }
    return out
  }

  private fun sinc(x: Double): Double {
    if (x == 0.0) return 1.0
    val y = Math.PI * x
    return sin(y) / y
  }

  /** `num_video_frames`: 25 fps frames covering the audio, last partial frame included. */
  fun numVideoFrames(nSamples16k: Int): Int = ceil(nSamples16k / SAMPLE_RATE.toDouble() * FPS).toInt()

  // ------------------------------------------------------------------------------------------------------------
  // S3  HuBERT features @ 25 fps
  // ------------------------------------------------------------------------------------------------------------

  /** Number of `hubert_streaming` calls for [nFrames] video frames (one call yields 5 frames). */
  fun hubertCallCount(nFrames: Int): Int = (nFrames + HUBERT_FRAMES_PER_CALL - 1) / HUBERT_FRAMES_PER_CALL

  /**
   * The [1, 6400] input of HuBERT call [call] (0-based). The reference pads the audio with 2000 zeros in front and
   * 6480 behind and reads 6400 samples starting at `call * 5 * 640`; i.e. the chunk starts 2000 samples before the
   * first of the 5 frames it produces. Samples outside the audio are zero, exactly as in the reference.
   */
  fun hubertChunk(pcm16k: FloatArray, call: Int): FloatArray {
    require(call >= 0) { "Negative HuBERT call index." }
    val start = call.toLong() * HUBERT_FRAMES_PER_CALL * SAMPLES_PER_FRAME
    // the reference's padded buffer is [2000 zeros | pcm | 6480 zeros]; a chunk must lie inside it
    require(start + HUBERT_TFLITE_IN <= HUBERT_LEAD_PAD.toLong() + pcm16k.size + HUBERT_CHUNK) {
      "HuBERT call $call reads past the end of the audio (${pcm16k.size} samples)."
    }
    val out = FloatArray(HUBERT_TFLITE_IN)
    val srcFrom = start - HUBERT_LEAD_PAD // index into pcm16k of out[0]
    val lo = max(0L, srcFrom)
    val hi = min(pcm16k.size.toLong(), srcFrom + HUBERT_TFLITE_IN)
    if (hi > lo) System.arraycopy(pcm16k, lo.toInt(), out, (lo - srcFrom).toInt(), (hi - lo).toInt())
    return out
  }

  /** Encoder output [19, 1024] of one call -> [5, 1024]: encoder frames 6..15 averaged in pairs. */
  fun hubertFramesFromEncoder(enc: FloatArray): FloatArray {
    require(enc.size == HUBERT_ENC_FRAMES * HUBERT_DIM) {
      "HuBERT returned ${enc.size} values, expected ${HUBERT_ENC_FRAMES * HUBERT_DIM}."
    }
    val out = FloatArray(HUBERT_FRAMES_PER_CALL * HUBERT_DIM)
    for (f in 0 until HUBERT_FRAMES_PER_CALL) {
      val a = (HUBERT_VALID_LO + 2 * f) * HUBERT_DIM
      val b = a + HUBERT_DIM
      val o = f * HUBERT_DIM
      for (d in 0 until HUBERT_DIM) out[o + d] = (enc[a + d] + enc[b + d]) / 2f
    }
    return out
  }

  /** `hubert_features`: PCM @ 16 kHz -> [nFrames, 1024]. [chunkFn] is the graph: [6400] -> [19 * 1024]. */
  fun hubertFeatures(pcm16k: FloatArray, nFrames: Int, chunkFn: (FloatArray) -> FloatArray): FloatArray {
    require(nFrames in 1..numVideoFrames(pcm16k.size)) {
      "Asked for $nFrames video frames but the audio (${pcm16k.size} samples) covers ${numVideoFrames(pcm16k.size)}."
    }
    val out = FloatArray(nFrames * HUBERT_DIM)
    for (call in 0 until hubertCallCount(nFrames)) {
      val five = hubertFramesFromEncoder(chunkFn(hubertChunk(pcm16k, call)))
      val first = call * HUBERT_FRAMES_PER_CALL
      val keep = min(HUBERT_FRAMES_PER_CALL, nFrames - first)
      System.arraycopy(five, 0, out, first * HUBERT_DIM, keep * HUBERT_DIM)
    }
    return out
  }

  // ------------------------------------------------------------------------------------------------------------
  // S4  LMDM condition
  // ------------------------------------------------------------------------------------------------------------

  /** `build_cond`: [n, 1024] -> [n, 1103] = [hubert | emo_seq[i % 600] | eye_open 2 | eye_ball 6 | sc 63]. */
  fun buildCond(audFeat: FloatArray, consts: DittoConsts): FloatArray {
    require(audFeat.isNotEmpty() && audFeat.size % HUBERT_DIM == 0) { "Audio features have an unexpected size (${audFeat.size})." }
    val n = audFeat.size / HUBERT_DIM
    val out = FloatArray(n * COND_DIM)
    for (i in 0 until n) {
      var o = i * COND_DIM
      System.arraycopy(audFeat, i * HUBERT_DIM, out, o, HUBERT_DIM); o += HUBERT_DIM
      System.arraycopy(consts.emoSeq, (i % consts.emoRows) * DittoConsts.EMO_DIM, out, o, DittoConsts.EMO_DIM); o += DittoConsts.EMO_DIM
      System.arraycopy(consts.chEyeOpen, 0, out, o, 2); o += 2
      System.arraycopy(consts.chEyeBall, 0, out, o, 6); o += 6
      System.arraycopy(consts.chSc, 0, out, o, 63)
    }
    return out
  }

  // ------------------------------------------------------------------------------------------------------------
  // S5  diffusion sampler + sliding window
  // ------------------------------------------------------------------------------------------------------------

  /** `alphas_cumprod`: cosine schedule in float64. */
  fun alphasCumprod(n: Int = N_TIMESTEPS, cosineS: Double = 8e-3): DoubleArray {
    val a = DoubleArray(n + 1)
    for (i in 0..n) {
      val ts = i.toDouble() / n + cosineS
      val c = cos(ts / (1 + cosineS) * Math.PI / 2)
      a[i] = c * c
    }
    val a0 = a[0]
    for (i in 0..n) a[i] = a[i] / a0
    val out = DoubleArray(n)
    var cum = 1.0
    for (i in 0 until n) {
      val beta = (1 - a[i + 1] / a[i]).coerceIn(0.0, 0.999)
      cum *= (1.0 - beta)
      out[i] = cum
    }
    return out
  }

  /** `ddim_times`: torch.linspace(-1, n-1, steps+1).int(), reversed (float32 arithmetic, truncation toward zero). */
  fun ddimTimes(steps: Int, n: Int = N_TIMESTEPS): IntArray {
    require(steps in 1..n) { "Sampling steps must be between 1 and $n (got $steps)." }
    val start = -1.0f
    val end = (n - 1).toFloat()
    val step = (end - start) / steps.toFloat()
    val half = (steps + 1) / 2
    val out = IntArray(steps + 1)
    for (i in 0..steps) {
      val v = if (i < half) start + step * i.toFloat() else end - step * (steps - i).toFloat()
      out[steps - i] = v.toInt()
    }
    return out
  }

  /** `ddim_schedule`: eta = 1; factors computed in float64 and rounded to float32. */
  fun ddimSchedule(steps: Int): List<DdimStep> {
    val ac = alphasCumprod()
    val times = ddimTimes(steps)
    val out = ArrayList<DdimStep>(steps)
    for (i in 0 until steps) {
      val t = times[i]
      val tn = times[i + 1]
      check(t in 0 until N_TIMESTEPS && tn < t) { "Invalid diffusion step $t -> $tn for $steps sampling steps." }
      if (tn < 0) {
        check(i == steps - 1) { "Invalid diffusion schedule for $steps sampling steps." }
        out += DdimStep(t, tn, Float.NaN, Float.NaN, Float.NaN)
        continue
      }
      val a = ac[t]
      val an = ac[tn]
      val sigma = sqrt(max(0.0, (1 - a / an) * (1 - an) / (1 - a)))
      val c = sqrt(max(0.0, 1 - an - sigma * sigma))
      out += DdimStep(t, tn, sqrt(an).toFloat(), c.toFloat(), sigma.toFloat())
    }
    check(out.last().isLast) { "Invalid diffusion schedule for $steps sampling steps." }
    return out
  }

  /** Number of noise tensors [stepNoise] the schedule needs (one per step except the last). */
  fun stepNoiseCount(schedule: List<DdimStep>): Int = schedule.count { !it.isLast }

  /**
   * `ddim_sample_window`: one 80-frame window. [xInit] [80*265] ~ N(0,1); [stepNoise] `[i]` is the noise added after
   * step i (drawn once, shared by all windows). Returns [80*265].
   */
  fun ddimSampleWindow(
    lmdm: LmdmStepFn,
    condFrame: FloatArray,
    cond: FloatArray,
    xInit: FloatArray,
    stepNoise: List<FloatArray>,
    schedule: List<DdimStep>,
  ): FloatArray {
    val size = SEQ_FRAMES * MOTION_DIM
    require(xInit.size == size) { "Start noise has ${xInit.size} values, expected $size." }
    require(condFrame.size == MOTION_DIM) { "Cond frame has ${condFrame.size} values, expected $MOTION_DIM." }
    require(cond.size == SEQ_FRAMES * COND_DIM) { "Window condition has ${cond.size} values, expected ${SEQ_FRAMES * COND_DIM}." }
    require(stepNoise.size == stepNoiseCount(schedule)) { "Got ${stepNoise.size} noise tensors, the schedule needs ${stepNoiseCount(schedule)}." }
    var x = xInit.copyOf()
    for ((i, s) in schedule.withIndex()) {
      val p = lmdm.predict(x, condFrame, cond, s.t.toFloat())
      require(p.xStart.size == size && p.predNoise.size == size) {
        "The motion model returned ${p.xStart.size} and ${p.predNoise.size} values, expected $size each."
      }
      if (s.isLast) {
        x = p.xStart.copyOf()
      } else {
        val noise = stepNoise[i]
        require(noise.size == size) { "Noise tensor $i has ${noise.size} values, expected $size." }
        val nx = FloatArray(size)
        for (k in 0 until size) nx[k] = p.xStart[k] * s.sqrtAlphaNext + s.c * p.predNoise[k] + s.sigma * noise[k]
        x = nx
      }
    }
    return x
  }

  /** `smooth_pose`: in-place centred mean filter (k = 3, truncated at the ends) on dims [0, 202) for rows s..e-1. */
  fun smoothPose(res: FloatArray, s: Int, e: Int, k: Int = SMO_K_D) {
    if (k <= 1) return
    val n = res.size / MOTION_DIM
    require(res.size == n * MOTION_DIM && s >= 0 && e <= n) { "Smoothing range $s..$e is outside the $n generated frames." }
    val src = res.copyOf()
    val h = k / 2
    for (i in s until e) {
      val lo = max(0, i - h)
      val hi = min(n, i + h + 1)
      val count = (hi - lo).toFloat()
      for (d in 0 until POSE_DIMS) {
        var sum = src[lo * MOTION_DIM + d]
        for (r in lo + 1 until hi) sum += src[r * MOTION_DIM + d]
        res[i * MOTION_DIM + d] = sum / count
      }
    }
  }

  /** `fuse_windows`: cross-fade the last 10 rows of [res] with the first 10 of [pred], then append pred's other 70. */
  fun fuseWindows(res: FloatArray, pred: FloatArray): FloatArray {
    require(pred.size == SEQ_FRAMES * MOTION_DIM) { "Window has ${pred.size} values, expected ${SEQ_FRAMES * MOTION_DIM}." }
    val rows = res.size / MOTION_DIM
    require(res.size == rows * MOTION_DIM && rows >= OVERLAP) { "Cannot fuse a window onto $rows frames." }
    val out = FloatArray(res.size + VALID_CLIP_LEN * MOTION_DIM)
    System.arraycopy(res, 0, out, 0, res.size)
    for (j in 0 until OVERLAP) {
      val alpha = j.toFloat() / OVERLAP.toFloat()
      val ro = (rows - OVERLAP + j) * MOTION_DIM
      val po = j * MOTION_DIM
      for (d in 0 until MOTION_DIM) out[ro + d] = res[ro + d] * (1f - alpha) + pred[po + d] * alpha
    }
    System.arraycopy(pred, OVERLAP * MOTION_DIM, out, res.size, VALID_CLIP_LEN * MOTION_DIM)
    return out
  }

  /** `next_cond_frame`: pose dims from the last non-overlap row of [res], expression dims from [baseCondFrame]. */
  fun nextCondFrame(res: FloatArray, baseCondFrame: FloatArray): FloatArray {
    val rows = res.size / MOTION_DIM
    require(rows > OVERLAP) { "Cannot take the next cond frame from $rows frames." }
    val cf = baseCondFrame.copyOf()
    System.arraycopy(res, (rows - OVERLAP - 1) * MOTION_DIM, cf, 0, POSE_DIMS)
    return cf
  }

  /** `pad_window`: rows idx..idx+79 of [condAll]; missing rows repeat the last real one. */
  fun padWindow(condAll: FloatArray, idx: Int): FloatArray {
    val n = condAll.size / COND_DIM
    require(condAll.size == n * COND_DIM && idx in 0 until n) { "Window start $idx is outside the $n condition frames." }
    val out = FloatArray(SEQ_FRAMES * COND_DIM)
    for (f in 0 until SEQ_FRAMES) {
      val srcRow = min(idx + f, n - 1)
      System.arraycopy(condAll, srcRow * COND_DIM, out, f * COND_DIM, COND_DIM)
    }
    return out
  }

  /** Window starts 0, 70, 140, ... while start < nFrames. */
  fun windowStarts(nFrames: Int): IntArray {
    require(nFrames >= 1) { "No frames to generate." }
    return IntArray((nFrames + VALID_CLIP_LEN - 1) / VALID_CLIP_LEN) { it * VALID_CLIP_LEN }
  }

  /**
   * `audio2motion_offline`: [condAll] [n, 1103] -> motion [n, 265]. [noise] returns the next N(0,1) tensor
   * [80*265]; it is called `steps - 1` times up front (shared step noise), then once per window (start noise),
   * the same order as the reference. [onWindow] is called before each window with (index, count).
   */
  fun audio2MotionOffline(
    condAll: FloatArray,
    lmdm: LmdmStepFn,
    consts: DittoConsts,
    schedule: List<DdimStep>,
    noise: () -> FloatArray,
    onWindow: (window: Int, windows: Int) -> Unit = { _, _ -> },
  ): Audio2MotionResult {
    require(condAll.isNotEmpty() && condAll.size % COND_DIM == 0) { "Condition has an unexpected size (${condAll.size})." }
    val n = condAll.size / COND_DIM
    val stepNoise = List(stepNoiseCount(schedule)) { noise() }
    val base = consts.chCondFrame
    var condFrame = base.copyOf()
    var res: FloatArray? = null
    val starts = windowStarts(n)
    for ((w, idx) in starts.withIndex()) {
      onWindow(w, starts.size)
      val cond = padWindow(condAll, idx)
      val xInit = noise()
      val pred = ddimSampleWindow(lmdm, condFrame, cond, xInit, stepNoise, schedule)
      val cur = res
      val next = if (cur == null) {
        pred.copyOf().also { smoothPose(it, 0, SEQ_FRAMES) }
      } else {
        fuseWindows(cur, pred).also {
          val len = it.size / MOTION_DIM
          smoothPose(it, len - VALID_CLIP_LEN - OVERLAP, len - VALID_CLIP_LEN + 1)
        }
      }
      res = next
      condFrame = nextCondFrame(next, base)
    }
    val out = checkNotNull(res).copyOf(n * MOTION_DIM)
    smoothPose(out, 0, n) // second, global pass, as upstream
    return Audio2MotionResult(out, n, starts.size)
  }

  // ------------------------------------------------------------------------------------------------------------
  // S2 / S6  motion container, keypoints
  // ------------------------------------------------------------------------------------------------------------

  /** `clip_motion`: clamp every 265-row to [v_min, v_max]. Returns a new array. */
  fun clipMotion(res: FloatArray, consts: DittoConsts): FloatArray {
    require(res.size % MOTION_DIM == 0) { "Motion has an unexpected size (${res.size})." }
    val out = FloatArray(res.size)
    for (i in res.indices) {
      val d = i % MOTION_DIM
      val v = res[i]
      require(!v.isNaN()) { "The motion model produced invalid numbers." }
      out[i] = min(max(v, consts.vMin[d]), consts.vMax[d])
    }
    return out
  }

  /** `split_motion` of row [row] of a [n, 265] array. */
  fun splitMotion(motion: FloatArray, row: Int = 0): DittoMotion {
    val o = row * MOTION_DIM
    require(row >= 0 && o + MOTION_DIM <= motion.size) { "Motion row $row is outside the array (${motion.size} values)." }
    return DittoMotion(
      scale = motion[o] + 1.0f,
      pitch = motion.copyOfRange(o + 1, o + 67),
      yaw = motion.copyOfRange(o + 67, o + 133),
      roll = motion.copyOfRange(o + 133, o + 199),
      t = motion.copyOfRange(o + 199, o + 202),
      exp = motion.copyOfRange(o + 202, o + 265),
    )
  }

  /** `bin66_to_degree`: deg = sum(softmax(logits) * [0..65]) * 3 - 97.5 */
  fun bin66ToDegree(logits66: FloatArray): Float {
    require(logits66.size == 66) { "Expected 66 pose bins, got ${logits66.size}." }
    var mx = logits66[0]
    for (v in logits66) if (v > mx) mx = v
    val e = FloatArray(66)
    var sum = 0f
    for (i in 0 until 66) {
      e[i] = exp((logits66[i] - mx).toDouble()).toFloat()
      sum += e[i]
    }
    var acc = 0f
    for (i in 0 until 66) acc += (e[i] / sum) * i.toFloat()
    return acc * 3.0f - 97.5f
  }

  /** `rotation_matrix`: (Rz(roll) @ Ry(yaw) @ Rx(pitch)).T as 9 floats row-major; keypoints are row vectors: kp @ R. */
  fun rotationMatrix(pitchDeg: Float, yawDeg: Float, rollDeg: Float): FloatArray {
    val x = pitchDeg / 180.0f * PI_F
    val y = yawDeg / 180.0f * PI_F
    val z = rollDeg / 180.0f * PI_F
    val cx = cos(x.toDouble()).toFloat(); val sx = sin(x.toDouble()).toFloat()
    val cy = cos(y.toDouble()).toFloat(); val sy = sin(y.toDouble()).toFloat()
    val cz = cos(z.toDouble()).toFloat(); val sz = sin(z.toDouble()).toFloat()
    val rx = floatArrayOf(1f, 0f, 0f, 0f, cx, -sx, 0f, sx, cx)
    val ry = floatArrayOf(cy, 0f, sy, 0f, 1f, 0f, -sy, 0f, cy)
    val rz = floatArrayOf(cz, -sz, 0f, sz, cz, 0f, 0f, 0f, 1f)
    val m = matmul3(matmul3(rz, ry), rx)
    return floatArrayOf(m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8])
  }

  private fun matmul3(a: FloatArray, b: FloatArray): FloatArray {
    val o = FloatArray(9)
    for (i in 0 until 3) for (j in 0 until 3) {
      o[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j]
    }
    return o
  }

  /** `transform_keypoint`: x = scale * (kp @ R + exp); x[:, :2] += t[:2] (t_z is ignored). Returns [21*3]. */
  fun transformKeypoint(
    kp63: FloatArray,
    pitchDeg: Float,
    yawDeg: Float,
    rollDeg: Float,
    t3: FloatArray,
    exp63: FloatArray,
    scale: Float,
  ): FloatArray {
    require(kp63.size == KP_FLOATS && exp63.size == KP_FLOATS && t3.size == 3) { "Keypoint inputs have unexpected sizes." }
    val r = rotationMatrix(pitchDeg, yawDeg, rollDeg)
    val out = FloatArray(KP_FLOATS)
    for (k in 0 until 21) {
      val b = k * 3
      for (j in 0 until 3) {
        val rot = kp63[b] * r[j] + kp63[b + 1] * r[3 + j] + kp63[b + 2] * r[6 + j]
        out[b + j] = (rot + exp63[b + j]) * scale
      }
      out[b] += t3[0]
      out[b + 1] += t3[1]
    }
    return out
  }

  /** `make_source`: from the motion extractor's cond_frame [265] and canonical keypoints [63]. */
  fun makeSource(condFrame265: FloatArray, kpCanonical63: FloatArray): DittoSource {
    require(condFrame265.size == MOTION_DIM) { "Source motion has ${condFrame265.size} values, expected $MOTION_DIM." }
    require(kpCanonical63.size == KP_FLOATS) { "Source keypoints have ${kpCanonical63.size} values, expected $KP_FLOATS." }
    val m = splitMotion(condFrame265)
    val kp = kpCanonical63.copyOf()
    val p = bin66ToDegree(m.pitch)
    val y = bin66ToDegree(m.yaw)
    val r = bin66ToDegree(m.roll)
    return DittoSource(m, kp, p, y, r, transformKeypoint(kp, p, y, r, m.t, m.exp, m.scale))
  }

  /** `scale_ratio = ch_scale / source scale` */
  fun scaleRatio(consts: DittoConsts, src: DittoSource): Float = consts.chScale / src.motion.scale

  /**
   * `blink_schedule` (upstream `_set_eye_blink_idx(N, 15, open_n=0)`): for every frame the row of `delta_eye_arr`
   * to add (0 = open). [nextOpenFrames] must return a uniform integer in 60..100; it is called in the reference's
   * order (start gap, end gap, then one gap after each blink).
   */
  fun blinkSchedule(nFrames: Int, blinkLen: Int, nextOpenFrames: () -> Int): IntArray {
    val idx = IntArray(nFrames)
    val startN = nextOpenFrames()
    val endN = nextOpenFrames()
    val maxI = nFrames - max(endN, blinkLen)
    var cur = startN
    while (cur < maxI) {
      for (j in 0 until blinkLen) if (cur + j < nFrames) idx[cur + j] = j
      cur = cur + blinkLen + nextOpenFrames()
    }
    return idx
  }

  /**
   * `drive_frame` (MotionStitch for an image source, default cfg): [d] / [d0] are the clipped current / FIRST
   * generated frames. Returns x_d [21*3] before the stitching MLP (which lives inside the warp graph).
   */
  fun driveFrame(src: DittoSource, d: DittoMotion, d0: DittoMotion, deltaEye63: FloatArray, scaleRatio: Float): FloatArray {
    require(deltaEye63.size == KP_FLOATS) { "Blink offsets have ${deltaEye63.size} values, expected $KP_FLOATS." }
    val s = src.motion
    val r = scaleRatio
    val pitch = FloatArray(66) { s.pitch[it] + (d.pitch[it] - d0.pitch[it]) * r }
    val yaw = FloatArray(66) { s.yaw[it] + (d.yaw[it] - d0.yaw[it]) * r }
    val roll = FloatArray(66) { s.roll[it] + (d.roll[it] - d0.roll[it]) * r }
    val t = FloatArray(3) { s.t[it] + (d.t[it] - d0.t[it]) }
    val exp = FloatArray(KP_FLOATS)
    for (k in 0 until 21) {
      val lip = k in LIP_KP
      val eye = k in EYE_KP
      for (j in 0 until 3) {
        val i = k * 3 + j
        exp[i] = when {
          lip -> s.exp[i] + (d.exp[i] - d0.exp[i]) * r // only the 6 lip keypoints follow the audio
          eye -> s.exp[i] + deltaEye63[i]
          else -> s.exp[i]
        }
      }
    }
    val pitchDeg = bin66ToDegree(pitch) + DELTA_PITCH_DEG
    val yawDeg = bin66ToDegree(yaw)
    val rollDeg = bin66ToDegree(roll)
    val dx = (yawDeg - src.yawDeg) * GAZE_X_RATIO // gaze compensation
    val dy = (pitchDeg - src.pitchDeg) * GAZE_Y_RATIO
    if (dx > 0f) {
      exp[33] += dx * 0.0007f; exp[45] += dx * 0.001f
    } else {
      exp[33] += dx * 0.001f; exp[45] += dx * 0.0007f
    }
    exp[34] += dy * -0.001f
    exp[46] += dy * -0.001f
    return transformKeypoint(src.kp, pitchDeg, yawDeg, rollDeg, t, exp, s.scale)
  }

  /**
   * Smooths continuous clip motion to eliminate head-pose jitter while preserving crisp lip sync:
   * - 5-tap Gaussian kernel `[0.12, 0.22, 0.32, 0.22, 0.12]` on pose dims `[0, 202)`
   * - 3-tap triangular kernel `[0.25, 0.50, 0.25]` on non-lip expression dims (brows, cheeks, eyes)
   * Lip keypoints (`LIP_KP`) stay completely unsmoothed so fast plosives remain razor-sharp.
   */
  fun smoothMotionExpressive(motion: FloatArray): FloatArray {
    val n = motion.size / MOTION_DIM
    require(motion.size == n * MOTION_DIM) { "Motion has an unexpected size (${motion.size})." }
    if (n <= 2) return motion.copyOf()
    val out = motion.copyOf()
    val w5 = floatArrayOf(0.12f, 0.22f, 0.32f, 0.22f, 0.12f)
    for (i in 0 until n) {
      val dstBase = i * MOTION_DIM
      // 5-tap pose smoothing
      for (d in 0 until POSE_DIMS) {
        var acc = 0f
        for (o in -2..2) {
          val r = (i + o).coerceIn(0, n - 1)
          acc += motion[r * MOTION_DIM + d] * w5[o + 2]
        }
        out[dstBase + d] = acc
      }
      // 3-tap upper-face / brow / cheek expression smoothing (lips untouched)
      val rPrev = (i - 1).coerceAtLeast(0)
      val rNext = (i + 1).coerceAtMost(n - 1)
      for (k in 0 until 21) {
        if (k in LIP_KP) continue
        val kpBase = POSE_DIMS + k * 3
        for (j in 0 until 3) {
          val d = kpBase + j
          out[dstBase + d] = 0.25f * motion[rPrev * MOTION_DIM + d] +
            0.50f * motion[i * MOTION_DIM + d] +
            0.25f * motion[rNext * MOTION_DIM + d]
        }
      }
    }
    return out
  }

  /** Computes a neutral reference motion frame by averaging the first few frames of a continuous clip. */
  fun meanMotionReference(motion: FloatArray, sampleCount: Int = 5): DittoMotion {
    val n = motion.size / MOTION_DIM
    require(n >= 1 && motion.size == n * MOTION_DIM) { "Motion has an unexpected size (${motion.size})." }
    val count = min(sampleCount.coerceAtLeast(1), n)
    if (count == 1) return splitMotion(motion, 0)
    val avg = FloatArray(MOTION_DIM)
    val inv = 1f / count.toFloat()
    for (r in 0 until count) {
      val base = r * MOTION_DIM
      for (d in 0 until MOTION_DIM) avg[d] += motion[base + d] * inv
    }
    return splitMotion(avg, 0)
  }

  /**
   * Expressive full-face talking-head keypoint driver:
   * - True degree-space head pitch/yaw/roll deltas (no logit-peak dampening) with natural gaze tracking
   * - Unfreezes upper-face, eyebrow, cheek, and jaw contour keypoints (`0.65x`) + subtle eye crinkle (`0.35x`)
   *   alongside crisp lip articulation (`1.08x`) so the face moves organically rather than mouth-only.
   */
  fun driveFrameExpressive(
    src: DittoSource,
    d: DittoMotion,
    d0: DittoMotion,
    deltaEye63: FloatArray,
    scaleRatio: Float,
  ): FloatArray {
    require(deltaEye63.size == KP_FLOATS) { "Blink offsets have ${deltaEye63.size} values, expected $KP_FLOATS." }
    val s = src.motion
    val r = scaleRatio.coerceIn(0.65f, 1.35f)
    val dPitchDeg = bin66ToDegree(d.pitch) - bin66ToDegree(d0.pitch)
    val dYawDeg = bin66ToDegree(d.yaw) - bin66ToDegree(d0.yaw)
    val dRollDeg = bin66ToDegree(d.roll) - bin66ToDegree(d0.roll)
    val pitchDeg = (src.pitchDeg + dPitchDeg * 1.25f + DELTA_PITCH_DEG)
      .coerceIn(src.pitchDeg - 13f, src.pitchDeg + 13f)
    val yawDeg = (src.yawDeg + dYawDeg * 1.25f)
      .coerceIn(src.yawDeg - 15f, src.yawDeg + 15f)
    val rollDeg = (src.rollDeg + dRollDeg * 1.15f)
      .coerceIn(src.rollDeg - 9f, src.rollDeg + 9f)
    val t = floatArrayOf(
      s.t[0] + ((d.t[0] - d0.t[0]) * 0.85f).coerceIn(-0.055f, 0.055f),
      s.t[1] + ((d.t[1] - d0.t[1]) * 0.85f).coerceIn(-0.055f, 0.055f),
      s.t[2],
    )
    val exp = FloatArray(KP_FLOATS)
    for (k in 0 until 21) {
      val lip = k in LIP_KP
      val eye = k in EYE_KP
      for (j in 0 until 3) {
        val i = k * 3 + j
        val delta = (d.exp[i] - d0.exp[i]) * r
        exp[i] = when {
          lip -> s.exp[i] + delta * 1.08f
          eye -> s.exp[i] + deltaEye63[i] + delta * 0.35f
          else -> s.exp[i] + delta * 0.65f
        }
      }
    }
    val dx = (yawDeg - src.yawDeg) * GAZE_X_RATIO
    val dy = (pitchDeg - src.pitchDeg) * GAZE_Y_RATIO
    if (dx > 0f) {
      exp[33] += dx * 0.0007f; exp[45] += dx * 0.001f
    } else {
      exp[33] += dx * 0.001f; exp[45] += dx * 0.0007f
    }
    exp[34] += dy * -0.001f
    exp[46] += dy * -0.001f
    return transformKeypoint(src.kp, pitchDeg, yawDeg, rollDeg, t, exp, s.scale)
  }

  // ------------------------------------------------------------------------------------------------------------
  // S1 / S8  pixels
  // ------------------------------------------------------------------------------------------------------------

  /** `to_nchw01`: ARGB pixels (row-major, [h*w]) -> [1, 3, h, w] float32 in 0..1, no mean/std. */
  fun argbToNchw01(pixels: IntArray): FloatArray {
    val plane = pixels.size
    val out = FloatArray(3 * plane)
    for (i in 0 until plane) {
      val px = pixels[i]
      out[i] = ((px shr 16) and 0xFF).toFloat() / 255.0f
      out[plane + i] = ((px shr 8) and 0xFF).toFloat() / 255.0f
      out[2 * plane + i] = (px and 0xFF).toFloat() / 255.0f
    }
    return out
  }

  /** `render_to_hwc`: decoder output [1, 3, h, w] -> [h, w, 3] float32 0..255 (clip to 0..1, times 255, not rounded). */
  fun renderToHwc255(dec: FloatArray, height: Int = NET_SIZE, width: Int = NET_SIZE): FloatArray {
    val plane = height * width
    require(dec.size == 3 * plane) { "The decoder returned ${dec.size} values, expected ${3 * plane}." }
    val out = FloatArray(3 * plane)
    for (i in 0 until plane) {
      for (c in 0 until 3) {
        val v = dec[c * plane + i]
        require(!v.isNaN()) { "The face decoder produced invalid numbers." }
        out[i * 3 + c] = min(max(v, 0.0f), 1.0f) * 255.0f
      }
    }
    return out
  }

  /** The reference's uint8 frame: floor(render + 0.5) clipped to 0..255, packed as opaque ARGB pixels [h*w]. */
  fun renderToArgb(dec: FloatArray, height: Int = NET_SIZE, width: Int = NET_SIZE): IntArray {
    val hwc = renderToHwc255(dec, height, width)
    val out = IntArray(height * width)
    for (i in out.indices) {
      val r = toU8(hwc[i * 3])
      val g = toU8(hwc[i * 3 + 1])
      val b = toU8(hwc[i * 3 + 2])
      out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
    return out
  }

  private fun toU8(v: Float): Int = floor(v + 0.5f).toInt().coerceIn(0, 255)
}
