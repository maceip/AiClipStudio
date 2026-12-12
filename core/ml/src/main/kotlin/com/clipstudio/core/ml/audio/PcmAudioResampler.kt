package com.clipstudio.core.ml.audio

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.roundToInt

data class DecodedMonoWav(
  val sampleRateHz: Int,
  val samples: FloatArray,
) {
  val durationMs: Long
    get() = if (sampleRateHz > 0) (samples.size * 1000L) / sampleRateHz else 0L
}

/**
 * Pure-Kotlin PCM WAV I/O and linear/polyphase resampling utilities bridging:
 *  - Qwen3-TTS (24 kHz mono) / Ming-3.0-tts (44.1 kHz mono) / VoiceRecorderEngine (44.1 kHz WAV)
 *  - Ditto HuBERT streaming (`[1, 6400]` float32 @ 16 kHz = 0.4 s chunks).
 */
object PcmAudioResampler {

  const val HUBERT_SAMPLE_RATE_HZ = 16_000
  const val HUBERT_WINDOW_SAMPLES = 6_400

  fun parsePcm16MonoWav(file: File): DecodedMonoWav {
    val bytes = file.readBytes()
    require(bytes.size > 44) { "WAV file too small (${bytes.size} bytes): ${file.name}" }
    require(
      String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
        String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE",
    ) { "Invalid RIFF/WAVE header: ${file.name}" }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var sampleRate = 0
    var channels = 1
    var audioFormat = 1
    var bitsPerSample = 16
    var dataOffset = -1
    var dataLength = bytes.size - 44

    var pos = 12L
    val totalLen = bytes.size.toLong()
    while (pos + 8L <= totalLen) {
      val posInt = pos.toInt()
      val id = String(bytes, posInt, 4, Charsets.US_ASCII)
      val size = buf.getInt(posInt + 4).toLong() and 0xFFFFFFFFL
      val body = pos + 8L
      if (id == "fmt " && size >= 16L && body + 16L <= totalLen) {
        val bodyInt = body.toInt()
        audioFormat = buf.getShort(bodyInt).toInt() and 0xFFFF
        channels = buf.getShort(bodyInt + 2).toInt()
        sampleRate = buf.getInt(bodyInt + 4)
        bitsPerSample = buf.getShort(bodyInt + 14).toInt() and 0xFFFF
      } else if (id == "data" && body <= totalLen) {
        dataOffset = body.toInt()
        require(size <= totalLen - body) { "The WAV recording is incomplete." }
        dataLength = size.toInt()
        break
      }
      pos = body + size + (size and 1L)
    }
    require(audioFormat == 1 && bitsPerSample == 16) {
      "Unsupported WAV encoding (format=$audioFormat, bits=$bitsPerSample); expected 16-bit PCM"
    }

    require(sampleRate in 8_000..96_000 && channels in 1..2) { "Choose a mono or stereo PCM WAV at 8 to 96 kHz." }
    require(dataOffset >= 0 && dataLength > 0 && dataLength % (2 * channels) == 0) { "Missing or incomplete WAV audio." }
    val totalFrames = dataLength / (2 * channels)
    val out = FloatArray(totalFrames)
    for (i in 0 until totalFrames) {
      val byteIdx = dataOffset + i * 2 * channels
      if (channels == 1) {
        out[i] = (buf.getShort(byteIdx).toFloat() / 32768f).coerceIn(-1f, 1f)
      } else {
        val left = buf.getShort(byteIdx).toFloat() / 32768f
        val right = buf.getShort(byteIdx + 2).toFloat() / 32768f
        out[i] = ((left + right) * 0.5f).coerceIn(-1f, 1f)
      }
    }
    return DecodedMonoWav(sampleRateHz = sampleRate, samples = out)
  }

  fun writePcm16MonoWav(file: File, sampleRateHz: Int, samples: FloatArray) {
    file.parentFile?.mkdirs()
    val pcmBytes = ByteArray(samples.size * 2)
    val pcmBuf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
    for (s in samples) {
      val clamped = (s.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
      pcmBuf.putShort(clamped)
    }

    val byteRate = sampleRateHz * 2
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
      put("RIFF".toByteArray(Charsets.US_ASCII))
      putInt(36 + pcmBytes.size)
      put("WAVE".toByteArray(Charsets.US_ASCII))
      put("fmt ".toByteArray(Charsets.US_ASCII))
      putInt(16)
      putShort(1) // PCM
      putShort(1) // Mono
      putInt(sampleRateHz)
      putInt(byteRate)
      putShort(2) // Block align
      putShort(16) // Bits per sample
      put("data".toByteArray(Charsets.US_ASCII))
      putInt(pcmBytes.size)
    }
    FileOutputStream(file).use { out ->
      out.write(header.array())
      out.write(pcmBytes)
    }
  }

  /**
   * Resamples mono float PCM from [srcRateHz] (e.g., 24_000 or 44_100) to [dstRateHz] (e.g., 16_000)
   * using linear interpolation with strict bounds clamping.
   */
  fun resampleLinear(
    samples: FloatArray,
    srcRateHz: Int,
    dstRateHz: Int,
  ): FloatArray {
    if (samples.isEmpty() || srcRateHz <= 0 || dstRateHz <= 0) return FloatArray(0)
    if (srcRateHz == dstRateHz) return samples.copyOf()

    val outLen = ((samples.size.toDouble() * dstRateHz.toDouble()) / srcRateHz.toDouble())
      .roundToInt()
      .coerceAtLeast(1)
    val out = FloatArray(outLen)
    val step = srcRateHz.toDouble() / dstRateHz.toDouble()
    val lastIdx = samples.lastIndex

    for (i in 0 until outLen) {
      val srcPos = i * step
      val idx0 = floor(srcPos).toInt().coerceIn(0, lastIdx)
      val idx1 = (idx0 + 1).coerceAtMost(lastIdx)
      val frac = (srcPos - idx0).toFloat()
      out[i] = samples[idx0] + (samples[idx1] - samples[idx0]) * frac
    }
    return out
  }

  /**
   * Resamples a WAV file directly to 16 kHz mono and splits/pads it into fixed 6,400-sample
   * (`0.4 s`) windows ready for Ditto's `hubert_streaming.tflite` input `[1, 6400]`.
   */
  fun wavToHubertWindows(wavFile: File): List<FloatArray> {
    val decoded = parsePcm16MonoWav(wavFile)
    val pcm16k = resampleLinear(decoded.samples, decoded.sampleRateHz, HUBERT_SAMPLE_RATE_HZ)
    if (pcm16k.isEmpty()) return emptyList()

    val windows = mutableListOf<FloatArray>()
    var offset = 0
    while (offset < pcm16k.size) {
      val win = FloatArray(HUBERT_WINDOW_SAMPLES)
      val copyLen = minOf(HUBERT_WINDOW_SAMPLES, pcm16k.size - offset)
      System.arraycopy(pcm16k, offset, win, 0, copyLen)
      windows += win
      offset += HUBERT_WINDOW_SAMPLES
    }
    return windows
  }

  /**
   * Tightens unnatural dead air in synthesized speech without clipping breath/consonants:
   *  - Trims leading silence down to [maxLeadMs] (default 45 ms)
   *  - Trims trailing silence down to [maxTrailMs] (default 85 ms)
   *  - Compresses excessive internal pauses longer than [maxInternalPauseMs] (default 340 ms)
   *    down to [targetInternalPauseMs] (default 220 ms) with 20 ms cosine crossfades
   */
  fun tightenSpeechPauses(
    samples: FloatArray,
    sampleRateHz: Int,
    maxLeadMs: Int = 45,
    maxTrailMs: Int = 85,
    maxInternalPauseMs: Int = 340,
    targetInternalPauseMs: Int = 220,
    silenceRmsThreshold: Float = 0.012f,
  ): FloatArray {
    if (samples.isEmpty() || sampleRateHz <= 0) return samples.copyOf()
    val hop = ((sampleRateHz * 20L) / 1_000L).toInt().coerceAtLeast(1)
    val nFrames = samples.size / hop
    if (nFrames <= 4) return samples.copyOf()

    val frameActive = BooleanArray(nFrames)
    var firstActive = -1
    var lastActive = -1
    for (f in 0 until nFrames) {
      val start = f * hop
      val end = minOf(start + hop, samples.size)
      var sumSq = 0.0
      for (i in start until end) {
        val v = samples[i].toDouble()
        sumSq += v * v
      }
      val rms = kotlin.math.sqrt(sumSq / (end - start).coerceAtLeast(1)).toFloat()
      if (rms >= silenceRmsThreshold) {
        frameActive[f] = true
        if (firstActive < 0) firstActive = f
        lastActive = f
      }
    }
    if (firstActive < 0) return samples.copyOf()

    val leadFrames = (maxLeadMs / 20).coerceAtLeast(1)
    val trailFrames = (maxTrailMs / 20).coerceAtLeast(1)
    val startSample = ((firstActive - leadFrames).coerceAtLeast(0) * hop).coerceIn(0, samples.size)
    val endSample = (((lastActive + 1 + trailFrames).coerceAtMost(nFrames)) * hop).coerceIn(startSample, samples.size)

    // Collect kept spans, compressing long internal pauses smoothly
    val maxPauseFrames = (maxInternalPauseMs / 20).coerceAtLeast(6)
    val keepHalfPauseSamples = (((targetInternalPauseMs / 2L) * sampleRateHz) / 1_000L).toInt().coerceAtLeast(1)
    val xfade = ((sampleRateHz * 20L) / 1_000L).toInt().coerceAtLeast(1)

    val spans = ArrayList<IntRange>()
    var curStart = startSample
    var f = firstActive
    while (f <= lastActive) {
      if (!frameActive[f]) {
        val pauseStart = f
        while (f <= lastActive && !frameActive[f]) f++
        val pauseLen = f - pauseStart
        if (pauseLen > maxPauseFrames) {
          val cutStart = minOf(pauseStart * hop + keepHalfPauseSamples, endSample)
          val cutEnd = maxOf(f * hop - keepHalfPauseSamples, cutStart)
          if (cutEnd > cutStart + xfade * 2) {
            if (cutStart > curStart) spans += curStart until cutStart
            curStart = cutEnd
          }
        }
      } else {
        f++
      }
    }
    if (endSample > curStart) spans += curStart until endSample

    if (spans.size == 1 && spans[0].first == 0 && spans[0].last == samples.size - 1) {
      return samples.copyOf()
    }
    if (spans.isEmpty()) return samples.copyOf()

    var totalLen = 0
    for ((idx, sp) in spans.withIndex()) {
      val len = sp.last - sp.first + 1
      totalLen += if (idx == 0) len else (len - minOf(xfade, len / 2)).coerceAtLeast(0)
    }
    if (totalLen <= 0) return samples.copyOf()

    val out = FloatArray(totalLen)
    var dstPos = 0
    for ((idx, sp) in spans.withIndex()) {
      val len = sp.last - sp.first + 1
      if (idx == 0) {
        System.arraycopy(samples, sp.first, out, 0, len)
        dstPos = len
      } else {
        val ov = minOf(xfade, dstPos, len / 2)
        for (k in 0 until ov) {
          val w = 0.5f * (1f - kotlin.math.cos(Math.PI * k / ov).toFloat())
          val oIdx = dstPos - ov + k
          out[oIdx] = out[oIdx] * (1f - w) + samples[sp.first + k] * w
        }
        val rem = len - ov
        if (rem > 0) {
          System.arraycopy(samples, sp.first + ov, out, dstPos, rem)
          dstPos += rem
        }
      }
    }
    return if (dstPos == out.size) out else out.copyOf(dstPos)
  }

  private fun applyPeakingEq(
    input: FloatArray,
    sampleRateHz: Int,
    f0Hz: Double,
    q: Double,
    dbGain: Double,
  ): FloatArray {
    if (input.isEmpty() || sampleRateHz <= 0 || f0Hz >= sampleRateHz * 0.48) return input.copyOf()
    val aAmp = Math.pow(10.0, dbGain / 40.0)
    val w0 = 2.0 * Math.PI * f0Hz / sampleRateHz
    val cosW = kotlin.math.cos(w0)
    val sinW = kotlin.math.sin(w0)
    val bwAlpha = sinW / (2.0 * q)
    val a0 = 1.0 + bwAlpha / aAmp
    val b0 = ((1.0 + bwAlpha * aAmp) / a0).toFloat()
    val b1 = ((-2.0 * cosW) / a0).toFloat()
    val b2 = ((1.0 - bwAlpha * aAmp) / a0).toFloat()
    val a1 = ((-2.0 * cosW) / a0).toFloat()
    val a2 = ((1.0 - bwAlpha / aAmp) / a0).toFloat()
    val out = FloatArray(input.size)
    var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f
    for (i in input.indices) {
      val x0 = input[i]
      val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
      out[i] = y0
      x2 = x1; x1 = x0; y2 = y1; y1 = y0
    }
    return out
  }

  /**
   * Studio broadcast speech mastering applied to synthesized voiceover beats:
   *  - Smart edge & long-stall silence tightening (preserves natural breaths, trims dead air)
   *  - 75 Hz high-pass filter (removes DC offset & sub-bass rumble)
   *  - +1.4 dB @ 175 Hz subtle vocal chest warmth + +1.2 dB @ 2.9 kHz intelligibility
   *  - -1.8 dB @ 6.4 kHz neural vocoder de-harsh smoothing
   *  - Consistent broadcast RMS leveling (0.155) + soft-knee limiter (-1.2 dBFS) + 10 ms de-click fades
   */
  fun masterBroadcastSpeech(samples: FloatArray, sampleRateHz: Int): FloatArray {
    if (samples.isEmpty() || sampleRateHz <= 0) return samples.copyOf()
    val tightened = tightenSpeechPauses(samples, sampleRateHz)
    val rc = 1.0 / (2.0 * Math.PI * 75.0)
    val dt = 1.0 / sampleRateHz
    val alpha = (rc / (rc + dt)).toFloat()
    val hp = FloatArray(tightened.size)
    var prevX = 0f
    var prevY = 0f
    for (i in tightened.indices) {
      val x = tightened[i]
      val y = alpha * (prevY + x - prevX)
      hp[i] = y
      prevX = x
      prevY = y
    }

    val warm = applyPeakingEq(hp, sampleRateHz, f0Hz = 175.0, q = 0.9, dbGain = 1.4)
    val present = applyPeakingEq(warm, sampleRateHz, f0Hz = 2900.0, q = 1.1, dbGain = 1.2)
    val eq = applyPeakingEq(present, sampleRateHz, f0Hz = 6400.0, q = 1.2, dbGain = -1.8)

    var sumSq = 0.0
    for (v in eq) sumSq += v.toDouble() * v.toDouble()
    val curRms = kotlin.math.sqrt(sumSq / eq.size.coerceAtLeast(1)).coerceAtLeast(1e-5)
    val gain = (0.155 / curRms).toFloat().coerceAtMost(8.0f)
    val out = FloatArray(eq.size) { i ->
      val v = eq[i] * gain
      val av = kotlin.math.abs(v)
      if (av <= 0.78f) {
        v
      } else {
        val sign = if (v >= 0f) 1f else -1f
        sign * (0.78f + 0.14f * kotlin.math.tanh(((av - 0.78f) / 0.14f).toDouble()).toFloat())
      }
    }
    val fade = minOf((sampleRateHz * 0.010).toInt(), out.size / 4)
    for (i in 0 until fade) {
      val w = 0.5f * (1f - kotlin.math.cos(Math.PI * i / fade).toFloat())
      out[i] *= w
      out[out.size - 1 - i] *= w
    }
    return out
  }

  /**
   * Tightens dead air and applies studio broadcast voice polish to an existing beat WAV,
   * writing the polished WAV to [outputWav] and returning its exact duration in milliseconds.
   */
  fun polishWavFileForExport(inputWav: File, outputWav: File): Long {
    val decoded = parsePcm16MonoWav(inputWav)
    val polished = masterBroadcastSpeech(decoded.samples, decoded.sampleRateHz)
    writePcm16MonoWav(outputWav, decoded.sampleRateHz, polished)
    return ((polished.size.toLong() * 1_000L) / decoded.sampleRateHz.coerceAtLeast(1)).coerceAtLeast(500L)
  }
}
