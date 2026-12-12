package com.clipstudio.core.ml.audio.qwen3

import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device zero-shot voice-cloning speaker encoder for Qwen/Qwen3-TTS-12Hz-0.6B-Base.
 *
 * Implements the exact Qwen3-TTS Slaney 128-mel STFT frontend (24 kHz, n_fft=1024, hop=256,
 * fmin=0, fmax=12000, reflect padding, magnitude sqrt(re^2 + im^2 + 1e-9), log clamp 1e-5)
 * and runs the exported ECAPA-TDNN `speaker_encoder_fp32.tflite` (`[1, 300, 128] -> [1, 1024]`)
 * over overlapping 300-frame windows to produce a 1024-d x-vector speaker embedding.
 */
object Qwen3VoiceEncoder {

  const val SAMPLE_RATE_HZ = 24_000
  const val N_FFT = 1024
  const val HOP_LENGTH = 256
  const val N_MELS = 128
  const val WINDOW_FRAMES = 300
  const val EMBEDDING_DIM = 1024
  const val MODEL_FILENAME = "speaker_encoder_fp32.tflite"

  private val melBasis: Array<FloatArray> by lazy { buildSlaneyMelBasis() }
  private val hannWindow: FloatArray by lazy {
    FloatArray(N_FFT) { i -> (0.5 * (1.0 - cos(2.0 * PI * i / N_FFT))).toFloat() }
  }

  /** Computes the exact `[numFrames, 128]` Slaney log-mel spectrogram expected by `speaker_encoder_fp32.tflite`. */
  fun computeSlaneyLogMel(pcm24k: FloatArray): Array<FloatArray> {
    require(pcm24k.size >= HOP_LENGTH) { "Reference audio too short for Qwen3 speaker encoder (${pcm24k.size} samples)." }
    val pad = (N_FFT - HOP_LENGTH) / 2
    val padded = FloatArray(pcm24k.size + 2 * pad)
    // Reflect padding matching torch.nn.functional.pad(..., mode="reflect")
    for (i in 0 until pad) {
      val srcLeft = (pad - i).coerceIn(0, pcm24k.lastIndex)
      padded[i] = pcm24k[srcLeft]
      val srcRight = (pcm24k.lastIndex - 1 - i).coerceIn(0, pcm24k.lastIndex)
      padded[pad + pcm24k.size + i] = pcm24k[srcRight]
    }
    System.arraycopy(pcm24k, 0, padded, pad, pcm24k.size)

    val numFrames = ((padded.size - N_FFT) / HOP_LENGTH + 1).coerceAtLeast(1)
    val nBins = N_FFT / 2 + 1
    val re = FloatArray(N_FFT)
    val im = FloatArray(N_FFT)
    val mag = FloatArray(nBins)
    val basis = melBasis
    val win = hannWindow
    val out = Array(numFrames) { FloatArray(N_MELS) }

    for (f in 0 until numFrames) {
      val off = f * HOP_LENGTH
      for (i in 0 until N_FFT) {
        re[i] = padded[off + i] * win[i]
        im[i] = 0f
      }
      fftRadix2(re, im)
      for (b in 0 until nBins) {
        mag[b] = sqrt(re[b] * re[b] + im[b] * im[b] + 1e-9f)
      }
      val row = out[f]
      for (m in 0 until N_MELS) {
        val wRow = basis[m]
        var sum = 0f
        for (b in 0 until nBins) {
          val w = wRow[b]
          if (w != 0f) sum += w * mag[b]
        }
        row[m] = ln(max(sum, 1e-5f))
      }
    }
    return out
  }

  /** Trims silence, peak-normalizes to 0.80, and resamples arbitrary mono PCM to 24 kHz for enrollment. */
  fun prepareAudio24k(samples: FloatArray, sampleRateHz: Int): FloatArray {
    require(samples.isNotEmpty() && sampleRateHz > 0) { "Reference audio is empty." }
    var peak = 0f
    for (s in samples) {
      val a = abs(s)
      if (a > peak) peak = a
    }
    require(peak >= 0.005f) { "Reference audio is silent (peak=$peak)." }

    val win = (sampleRateHz * 0.05).toInt().coerceAtLeast(1)
    val nWin = samples.size / win
    val trimmed = if (nWin >= 4) {
      val rmsList = DoubleArray(nWin) { w ->
        var sq = 0.0
        val off = w * win
        for (i in 0 until win) {
          val v = samples[off + i].toDouble()
          sq += v * v
        }
        sqrt(sq / win)
      }
      val thresh = (rmsList.maxOrNull() ?: 0.0) * 0.12
      val first = (rmsList.indexOfFirst { it >= thresh }.takeIf { it >= 0 } ?: 0).let { (it - 1).coerceAtLeast(0) }
      val last = (rmsList.indexOfLast { it >= thresh }.takeIf { it >= 0 } ?: (nWin - 1)).let { (it + 2).coerceAtMost(nWin) }
      samples.copyOfRange((first * win).coerceIn(0, samples.size), (last * win).coerceIn(first * win + win, samples.size))
    } else {
      samples.copyOf()
    }

    val gain = min(0.80f / peak, 20f)
    for (i in trimmed.indices) trimmed[i] = (trimmed[i] * gain).coerceIn(-0.99f, 0.99f)
    return PcmAudioResampler.resampleLinear(trimmed, sampleRateHz, SAMPLE_RATE_HZ)
  }

  /** Runs `speaker_encoder_fp32.tflite` on-device to enroll a 1024-d float32 speaker x-vector. */
  fun enrollSpeakerEmbedding(
    env: Environment,
    speakerEncoderFile: File,
    samples: FloatArray,
    sampleRateHz: Int,
  ): FloatArray {
    require(speakerEncoderFile.isFile) { "Missing Qwen3 speaker encoder: ${speakerEncoderFile.absolutePath}" }
    val pcm24k = prepareAudio24k(samples, sampleRateHz)
    val mel = computeSlaneyLogMel(pcm24k)
    val opts = CompiledModel.Options(Accelerator.CPU).apply {
      cpuOptions = CompiledModel.CpuOptions(numThreads = 4, xnnPackFlags = 0x23)
    }
    return CompiledModel.create(speakerEncoderFile.absolutePath, opts, env).use { model ->
      val inBuf = model.createInputBuffer("args_0", "serving_default")
      val outBuf = model.createOutputBuffer("output_0", "serving_default")
      try {
        val inMap = mapOf("args_0" to inBuf)
        val outMap = mapOf("output_0" to outBuf)
        val chunk = FloatArray(WINDOW_FRAMES * N_MELS)
        val accum = DoubleArray(EMBEDDING_DIM)
        var windows = 0
        val maxStart = (mel.size - WINDOW_FRAMES).coerceAtLeast(0)
        var start = 0
        while (true) {
          for (t in 0 until WINDOW_FRAMES) {
            val row = mel[(start + t).coerceAtMost(mel.lastIndex)]
            System.arraycopy(row, 0, chunk, t * N_MELS, N_MELS)
          }
          inBuf.writeFloat(chunk)
          model.run(inMap, outMap, "serving_default")
          val emb = outBuf.readFloat()
          check(emb.size == EMBEDDING_DIM && emb.all { it.isFinite() }) {
            "Qwen3 speaker encoder returned invalid embedding (size=${emb.size})."
          }
          for (d in 0 until EMBEDDING_DIM) accum[d] += emb[d].toDouble()
          windows++
          if (start >= maxStart) break
          start = min(start + WINDOW_FRAMES / 2, maxStart)
        }
        FloatArray(EMBEDDING_DIM) { d -> (accum[d] / windows).toFloat() }
      } finally {
        runCatching { inBuf.close() }
        runCatching { outBuf.close() }
      }
    }
  }

  /** Saves a 1024-d float32 x-vector as little-endian float32 `.bin`. */
  fun writeEmbeddingBin(file: File, embedding: FloatArray) {
    require(embedding.size == EMBEDDING_DIM) { "Expected $EMBEDDING_DIM floats, got ${embedding.size}" }
    file.parentFile?.mkdirs()
    val buf = ByteBuffer.allocate(embedding.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (v in embedding) buf.putFloat(v)
    file.writeBytes(buf.array())
  }

  internal fun buildSlaneyMelBasis(): Array<FloatArray> {
    val nBins = N_FFT / 2 + 1
    val fMin = 0.0
    val fMax = SAMPLE_RATE_HZ / 2.0
    val fftFreqs = DoubleArray(nBins) { i -> fMax * i / (nBins - 1) }
    val melMin = hzToMelSlaney(fMin)
    val melMax = hzToMelSlaney(fMax)
    val melF = DoubleArray(N_MELS + 2) { i ->
      melToHzSlaney(melMin + (melMax - melMin) * i / (N_MELS + 1))
    }
    return Array(N_MELS) { m ->
      val f0 = melF[m]
      val f1 = melF[m + 1]
      val f2 = melF[m + 2]
      val enorm = 2.0 / (f2 - f0)
      FloatArray(nBins) { b ->
        val f = fftFreqs[b]
        val lower = (f - f0) / (f1 - f0)
        val upper = (f2 - f) / (f2 - f1)
        (max(0.0, min(lower, upper)) * enorm).toFloat()
      }
    }
  }

  private fun hzToMelSlaney(hz: Double): Double {
    val fSp = 200.0 / 3.0
    val minLogHz = 1000.0
    val minLogMel = minLogHz / fSp
    val logStep = ln(6.4) / 27.0
    return if (hz >= minLogHz) minLogMel + ln(hz / minLogHz) / logStep else hz / fSp
  }

  private fun melToHzSlaney(mel: Double): Double {
    val fSp = 200.0 / 3.0
    val minLogHz = 1000.0
    val minLogMel = minLogHz / fSp
    val logStep = ln(6.4) / 27.0
    return if (mel >= minLogMel) minLogHz * exp(logStep * (mel - minLogMel)) else mel * fSp
  }

  private fun fftRadix2(re: FloatArray, im: FloatArray) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
      var bit = n shr 1
      while (j and bit != 0) {
        j = j xor bit
        bit = bit shr 1
      }
      j = j xor bit
      if (i < j) {
        val tr = re[i]; re[i] = re[j]; re[j] = tr
        val ti = im[i]; im[i] = im[j]; im[j] = ti
      }
    }
    var len = 2
    while (len <= n) {
      val ang = -2.0 * PI / len
      val wLenRe = cos(ang).toFloat()
      val wLenIm = sin(ang).toFloat()
      var i = 0
      while (i < n) {
        var wRe = 1f
        var wIm = 0f
        val half = len shr 1
        for (k in 0 until half) {
          val uRe = re[i + k]
          val uIm = im[i + k]
          val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
          val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
          re[i + k] = uRe + vRe
          im[i + k] = uIm + vIm
          re[i + k + half] = uRe - vRe
          im[i + k + half] = uIm - vIm
          val nextWRe = wRe * wLenRe - wIm * wLenIm
          wIm = wRe * wLenIm + wIm * wLenRe
          wRe = nextWRe
        }
        i += len
      }
      len = len shl 1
    }
  }
}
