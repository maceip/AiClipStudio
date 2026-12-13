package com.clipstudio.core.ml.audio.ming

import com.clipstudio.core.ml.audio.DecodedMonoWav
import com.clipstudio.core.ml.avatar.talkinghead.DittoHostMath
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

/**
 * Turns a recording of the creator into a Ming-3.0 voice ([VoiceFile] layout): the upstream audio
 * encoder gives the prompt latents, the shipped aggregator turns each latent into an 896 row, and
 * the CAM++ speaker graph gives the speaker row. Layout rules follow the upstream
 * `MingTTS._pad_prompt_waveform` and `spkemb_extractor` (see hostref.py of the conversion).
 */
object MingVoiceEncoder {
  const val ENCODER_FILE = "enc_ref_wfp16.tflite"
  const val SPEAKER_FILE = "spk_wav44k_fp32.tflite"
  const val AGGREGATOR_FILE = "agg_r4b_wfp16.tflite"

  const val SAMPLE_RATE = 44_100
  const val SAMPLES_PER_STEP = 3_528
  const val MAX_STEPS = 125
  const val MAX_SAMPLES = MAX_STEPS * SAMPLES_PER_STEP // 10.0 s
  const val MIN_SAMPLES = SAMPLE_RATE // 1.0 s
  const val MAX_FBANK_FRAMES = 998
  const val LATENT = 64
  const val HIDDEN = 896

  fun missingFiles(dir: File): List<String> =
    listOf(ENCODER_FILE, SPEAKER_FILE, AGGREGATOR_FILE).filter { !hasValidTfliteHeader(File(dir, it)) }

  fun numSteps(samples: Int): Int = (samples + SAMPLES_PER_STEP - 1) / SAMPLES_PER_STEP

  /** Encoder input: zeros in FRONT up to a multiple of 3528 samples, the clip, zeros to 441000. */
  fun layoutEncoder(wave: FloatArray): FloatArray {
    val front = numSteps(wave.size) * SAMPLES_PER_STEP - wave.size
    return FloatArray(MAX_SAMPLES).also { wave.copyInto(it, front) }
  }

  /** Valid CAM++ fbank frames for a 44.1 kHz clip of [samples] samples (16 kHz, 25 ms / 10 ms). */
  fun fbankFrames(samples: Int): Int {
    val n16 = (samples.toLong() * 160 + 440) / 441
    return (1 + (n16 - 400) / 160).toInt()
  }

  /**
   * Validates and conditions a 44.1 kHz mono reference voice clip before encoding:
   *  - Rejects silent / zeroed mic takes so an audio capture glitch never overwrites a real clone.
   *  - Leaves studio-level clips (`peak >= 0.25f` and `<= 10 s`) untouched for exact parity with
   *    reference fixtures (e.g. LJ Speech).
   *  - For quiet raw-mic recordings (`peak < 0.25f`) or takes longer than 10 s, trims leading and
   *    trailing dead air and normalizes peak amplitude into Ming-3.0's trained dynamic range.
   */
  fun prepareReference(wav: DecodedMonoWav): FloatArray {
    require(wav.sampleRateHz in 8000..96000) { "Choose a recording at 8 to 96 kHz." }
    if (wav.sampleRateHz == SAMPLE_RATE) return prepareReferenceWaveform(wav.samples)
    // Resampling can smooth away clipping that already damaged the take.
    require(wav.samples.count { kotlin.math.abs(it) >= 0.999f } * 100L < wav.samples.size) {
      "The recording is distorted. Move away from the microphone and try again."
    }
    return prepareReferenceWaveform(DittoHostMath.resampleSinc(wav.samples, wav.sampleRateHz, SAMPLE_RATE))
  }

  fun prepareReferenceWaveform(
    rawSamples: FloatArray,
    sampleRate: Int = SAMPLE_RATE,
  ): FloatArray {
    require(rawSamples.size >= MIN_SAMPLES) { "The recording must be at least 1 second long." }
    var clipped = 0
    var sum = 0.0
    var sumSq = 0.0
    var peak = 0f
    for (s in rawSamples) {
      require(s.isFinite()) { "The voice sample contains invalid audio." }
      if (kotlin.math.abs(s) >= 0.999f) clipped++
      sum += s
      val a = kotlin.math.abs(s)
      if (a > peak) peak = a
      sumSq += s.toDouble() * s.toDouble()
    }
    require(clipped * 100L < rawSamples.size) { "The recording is distorted. Move away from the microphone and try again." }
    val dc = sum / rawSamples.size
    val rms = kotlin.math.sqrt((sumSq / rawSamples.size - dc * dc).coerceAtLeast(0.0))
    require(rms >= MIN_SPEECH_RMS && peak >= MIN_SPEECH_PEAK) {
      "Your recording was silent — check microphone access and speak clearly."
    }

    val centered = if (kotlin.math.abs(dc) > 0.001) {
      FloatArray(rawSamples.size) { (rawSamples[it] - dc.toFloat()).coerceIn(-1f, 1f) }
    } else rawSamples
    var conditioned = trimEdgeSilence(centered, sampleRate)
    require(conditioned.size <= MAX_SAMPLES) {
      "The spoken sample exceeds 10 seconds. Record a shorter sentence and match its transcript."
    }

    var trimmedPeak = 0f
    for (s in conditioned) {
      val a = kotlin.math.abs(s)
      if (a > trimmedPeak) trimmedPeak = a
    }
    if (trimmedPeak in MIN_SPEECH_PEAK..QUIET_PEAK_THRESHOLD) {
      val gain = (TARGET_NORM_PEAK / trimmedPeak).coerceAtMost(MAX_NORM_GAIN)
      conditioned = FloatArray(conditioned.size) { i ->
        (conditioned[i] * gain).coerceIn(-0.98f, 0.98f)
      }
    }
    return conditioned
  }

  private fun trimEdgeSilence(samples: FloatArray, sampleRate: Int): FloatArray {
    val win = (sampleRate * 0.05).toInt().coerceAtLeast(1)
    val nWin = (samples.size + win - 1) / win
    if (nWin < 6) return if (samples.size > MAX_SAMPLES) samples.copyOf(MAX_SAMPLES) else samples
    val winRms = DoubleArray(nWin) { w ->
      var acc = 0.0
      val off = w * win
      val count = minOf(win, samples.size - off)
      for (i in 0 until count) {
        val v = samples[off + i].toDouble()
        acc += v * v
      }
      kotlin.math.sqrt(acc / count)
    }
    val maxRms = winRms.maxOrNull() ?: return samples
    if (maxRms <= 0.0) return samples
    val thresh = maxRms * 0.025
    val firstActive = winRms.indexOfFirst { it >= thresh }
    val lastActive = winRms.indexOfLast { it >= thresh }
    if (firstActive < 0 || lastActive < firstActive) return samples
    val startWin = (firstActive - 3).coerceAtLeast(0)
    val endWin = (lastActive + 4).coerceAtMost(nWin)
    val startIdx = (startWin * win).coerceIn(0, (samples.size - MIN_SAMPLES).coerceAtLeast(0))
    val endIdx = (endWin * win).coerceIn((startIdx + MIN_SAMPLES).coerceAtMost(samples.size), samples.size)
    return samples.copyOfRange(startIdx, endIdx)
  }

  private const val MIN_SPEECH_RMS = 0.0005
  private const val MIN_SPEECH_PEAK = 0.005f
  private const val QUIET_PEAK_THRESHOLD = 0.25f
  private const val TARGET_NORM_PEAK = 0.80f
  private const val MAX_NORM_GAIN = 18f

  /**
   * @param wave mono 44.1 kHz samples in [-1, 1), 1 to 10 seconds
   * @param onProgress fraction of the work done, 0..1
   */
  fun encode(
    env: Environment,
    dir: File,
    wave: FloatArray,
    transcript: String,
    outBin: File,
    outTxt: File,
    xnnPackCacheDir: File? = null,
    onProgress: (Float) -> Unit = {},
  ) {
    require(wave.size in MIN_SAMPLES..MAX_SAMPLES) { "The recording must be 1 to 10 seconds long." }
    require(transcript.isNotBlank() && '\t' !in transcript && '\n' !in transcript) { "The sentence you read is needed." }
    val steps = numSteps(wave.size)
    onProgress(0.02f)

    val meanStd = run1(env, File(dir, ENCODER_FILE), "enc", mapOf("wave" to layoutEncoder(wave)), 2, xnnPackCacheDir)
    val mean = meanStd[0]
    val std = meanStd[1]
    check(mean.size == MAX_STEPS * LATENT && std.size == MAX_STEPS * LATENT) { "Unexpected encoder output size ${mean.size}" }
    onProgress(0.45f)

    // Upstream samples the latent from the encoder's posterior: mean + std * N(0, 1).
    val rng = Random()
    val promptLatent = FloatArray(steps * LATENT) { mean[it] + std[it] * rng.nextGaussian().toFloat() }

    val speakerIn = FloatArray(MAX_SAMPLES).also { wave.copyInto(it, 0) }
    val frames = fbankFrames(wave.size)
    val mask = FloatArray(MAX_FBANK_FRAMES) { if (it < frames) 1f else 0f }
    val speakerRow = run1(env, File(dir, SPEAKER_FILE), "spk_wav", mapOf("wave" to speakerIn, "mask" to mask), 2, xnnPackCacheDir)[1]
    check(speakerRow.size == HIDDEN) { "Unexpected speaker row size ${speakerRow.size}" }
    onProgress(0.55f)

    val latentRows = FloatArray(steps * HIDDEN)
    open(env, File(dir, AGGREGATOR_FILE), xnnPackCacheDir).use { agg ->
      var input: com.google.ai.edge.litert.TensorBuffer? = null
      var output: com.google.ai.edge.litert.TensorBuffer? = null
      try {
        val inBuf = agg.createInputBuffer("args_0", "agg").also { input = it }
        val outBuf = agg.createOutputBuffer("output_0", "agg").also { output = it }
        for (i in 0 until steps) {
          inBuf.writeFloat(promptLatent.copyOfRange(i * LATENT, (i + 1) * LATENT))
          agg.run(mapOf("args_0" to inBuf), mapOf("output_0" to outBuf), "agg")
          val row = outBuf.readFloat()
          check(row.size == HIDDEN) { "Unexpected aggregator output size ${row.size}" }
          row.copyInto(latentRows, i * HIDDEN)
          onProgress(0.55f + 0.43f * (i + 1) / steps)
        }
      } finally {
        runCatching { input?.close() }
        runCatching { output?.close() }
      }
    }

    for (v in promptLatent) check(v.isFinite()) { "Voice encoder produced invalid numbers." }
    for (v in latentRows) check(v.isFinite()) { "Voice encoder produced invalid numbers." }
    for (v in speakerRow) check(v.isFinite()) { "Voice encoder produced invalid numbers." }

    val buf = ByteBuffer.allocate(4 * (promptLatent.size + latentRows.size + speakerRow.size)).order(ByteOrder.LITTLE_ENDIAN)
    buf.asFloatBuffer().apply { put(promptLatent); put(latentRows); put(speakerRow) }
    outBin.writeBytes(buf.array())
    outTxt.writeText("prompt_text\t$transcript\nprompt_latent\t$steps,$LATENT\n")
    onProgress(1f)
  }

  /** CAM++ speaker embedding (192 floats) of a 1 to 10 s mono 44.1 kHz clip; used to check whose voice a clip is. */
  fun speakerEmbedding(env: Environment, dir: File, wave: FloatArray): FloatArray {
    require(wave.size in MIN_SAMPLES..MAX_SAMPLES) { "The clip must be 1 to 10 seconds long." }
    val input = FloatArray(MAX_SAMPLES).also { wave.copyInto(it, 0) }
    val frames = fbankFrames(wave.size)
    val mask = FloatArray(MAX_FBANK_FRAMES) { if (it < frames) 1f else 0f }
    return run1(env, File(dir, SPEAKER_FILE), "spk_wav", mapOf("wave" to input, "mask" to mask), 2)[0]
  }

  fun speakerEmbedding(dir: File, wave: FloatArray): FloatArray {
    val env = Environment.create()
    return try { speakerEmbedding(env, dir, wave) } finally { runCatching { env.close() } }
  }

  private fun open(env: Environment, file: File, xnnPackCacheDir: File? = null): CompiledModel {
    require(hasValidTfliteHeader(file)) { "The voice cloning model is not installed on this phone yet (${file.name})." }
    val cachePath = xnnPackCacheDir?.apply { mkdirs() }?.let { dir ->
      File(dir, "${file.name}-v1.xnnpack_cache").absolutePath
    }
    val opts = CompiledModel.Options(Accelerator.CPU).also {
      it.cpuOptions = CompiledModel.CpuOptions(numThreads = 4, xnnPackFlags = 0x23, xnnPackWeightCachePath = cachePath)
    }
    return CompiledModel.create(file.absolutePath, opts, env)
  }

  private fun run1(
    env: Environment,
    file: File,
    sig: String,
    inputs: Map<String, FloatArray>,
    outputs: Int,
    xnnPackCacheDir: File? = null,
  ): List<FloatArray> =
    open(env, file, xnnPackCacheDir).use { model ->
      val allocated = ArrayList<com.google.ai.edge.litert.TensorBuffer>()
      try {
        val ins = LinkedHashMap<String, com.google.ai.edge.litert.TensorBuffer>()
        for (name in inputs.keys) {
          ins[name] = model.createInputBuffer(name, sig).also { allocated += it }
        }
        val outs = LinkedHashMap<String, com.google.ai.edge.litert.TensorBuffer>()
        for (idx in 0 until outputs) {
          outs["output_$idx"] = model.createOutputBuffer("output_$idx", sig).also { allocated += it }
        }
        for ((name, data) in inputs) ins.getValue(name).writeFloat(data)
        model.run(ins, outs, sig)
        (0 until outputs).map { outs.getValue("output_$it").readFloat() }
      } finally {
        allocated.forEach { runCatching { it.close() } }
      }
    }
}
