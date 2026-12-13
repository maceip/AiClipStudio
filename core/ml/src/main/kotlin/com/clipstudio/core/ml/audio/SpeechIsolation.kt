package com.clipstudio.core.ml.audio

import android.content.Context
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.audio.ming.MixedRadixFft
import com.clipstudio.core.ml.avatar.talkinghead.DittoHostMath
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/** DTLN, Nils L. Westhausen (MIT, assets/dtln/LICENSE). One fresh recurrent state per take. */
object SpeechIsolation {
  private const val WINDOW = 512
  private const val HOP = 128
  private const val RATE = 16_000

  fun cleanTake(context: Context, input: File): File {
    val wav = PcmAudioResampler.parsePcm16MonoWav(input)
    require(wav.durationMs in 4000L..10000L)
    MingVoiceEncoder.prepareReference(wav) // Do not disguise a clipped or silent original.
    val samples = DittoHostMath.resampleSinc(wav.samples, wav.sampleRateHz, RATE)
    val isolated = stage(context, 1, 257) { spectral ->
      stage(context, 2, WINDOW) { temporal -> separate(samples, spectral, temporal) }
    }
    val peak = isolated.maxOf { abs(it) }
    require(peak.isFinite() && peak > 0f)
    if (peak > 1f) for (i in isolated.indices) isolated[i] /= peak
    val result = File.createTempFile("isolated-", ".wav", context.cacheDir)
    try {
      PcmAudioResampler.writePcm16MonoWav(result, RATE, isolated)
      return result
    } catch (error: Throwable) {
      result.delete()
      throw error
    }
  }

  private fun separate(
    samples: FloatArray,
    spectral: (FloatArray) -> FloatArray,
    temporal: (FloatArray) -> FloatArray,
  ): FloatArray {
    val fft = MixedRadixFft(WINDOW)
    val re = FloatArray(WINDOW)
    val im = FloatArray(WINDOW)
    val magnitude = FloatArray(WINDOW / 2 + 1)
    val result = FloatArray(samples.size)
    // DTLN uses rectangular blocks. Zero-pad both ends, discarding the 384-sample startup delay.
    for (start in HOP - WINDOW until samples.size step HOP) {
      for (i in re.indices) re[i] = samples.getOrElse(start + i) { 0f }
      im.fill(0f)
      fft.inverse(re, im) // conjugate of the forward transform of real samples
      for (i in magnitude.indices) magnitude[i] = hypot(re[i], im[i])
      val mask = spectral(magnitude)
      for (i in re.indices) {
        val gain = mask[minOf(i, WINDOW - i)]
        re[i] *= gain
        im[i] *= -gain
      }
      fft.inverse(re, im)
      for (i in re.indices) re[i] = re[i] / WINDOW
      val block = temporal(re)
      for (i in block.indices) if (start + i in result.indices) result[start + i] += block[i]
    }
    return result
  }

  private fun stage(
    context: Context,
    index: Int,
    size: Int,
    work: ((FloatArray) -> FloatArray) -> FloatArray,
  ): FloatArray {
    val file = File.createTempFile("dtln-$index-", ".tflite", context.cacheDir)
    var model: CompiledModel? = null
    var inputs = emptyList<TensorBuffer>()
    var outputs = emptyList<TensorBuffer>()
    try {
      context.assets.open("dtln/model_$index.tflite").use { src -> file.outputStream().use { src.copyTo(it) } }
      val graph = CompiledModel.create(file.absolutePath, CompiledModel.Options(Accelerator.CPU))
      model = graph
      inputs = graph.createInputBuffers()
      outputs = graph.createOutputBuffers()
      var state = FloatArray(512)
      fun run(signal: FloatArray): FloatArray {
        inputs[0].writeFloat(signal)
        inputs[1].writeFloat(state)
        graph.run(inputs, outputs)
        state = outputs[1].readFloat()
        val out = outputs[0].readFloat()
        check(out.size == size && state.size == 512 && state.all(Float::isFinite) && out.all(Float::isFinite))
        return out
      }
      run(FloatArray(size))
      state.fill(0f)
      return work(::run)
    } finally {
      (inputs + outputs).forEach { runCatching { it.close() } }
      model?.close()
      file.delete()
    }
  }
}
