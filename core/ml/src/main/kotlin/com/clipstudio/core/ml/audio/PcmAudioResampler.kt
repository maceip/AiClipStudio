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
    var sampleRate = 24_000
    var channels = 1
    var audioFormat = 1
    var bitsPerSample = 16
    var dataOffset = 44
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
        channels = buf.getShort(bodyInt + 2).toInt().coerceIn(1, 2)
        sampleRate = buf.getInt(bodyInt + 4).coerceIn(8_000, 96_000)
        bitsPerSample = buf.getShort(bodyInt + 14).toInt() and 0xFFFF
      } else if (id == "data" && body <= totalLen) {
        dataOffset = body.toInt()
        dataLength = minOf(size, totalLen - body).toInt()
        break
      }
      pos = body + size + (size and 1L)
    }
    require(audioFormat == 1 && bitsPerSample == 16) {
      "Unsupported WAV encoding (format=$audioFormat, bits=$bitsPerSample); expected 16-bit PCM"
    }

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
}
