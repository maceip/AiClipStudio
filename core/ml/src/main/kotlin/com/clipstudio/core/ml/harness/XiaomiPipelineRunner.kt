package com.clipstudio.core.ml.harness

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.Accelerators
import com.clipstudio.core.ml.audio.ming.Backend
import com.clipstudio.core.ml.audio.ming.Graph
import com.clipstudio.core.ml.audio.ming.HostMath
import com.clipstudio.core.ml.audio.ming.MingEngine
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.audio.ming.Placement
import com.clipstudio.core.ml.audio.ming.PromptContract
import com.clipstudio.core.ml.audio.ming.Request
import com.clipstudio.core.ml.audio.ming.SilenceTrimmer
import com.clipstudio.core.ml.audio.ming.VoiceFile
import com.clipstudio.core.ml.avatar.talkinghead.DittoConsts
import com.clipstudio.core.ml.avatar.talkinghead.DittoHostMath
import com.clipstudio.core.ml.avatar.talkinghead.LmdmPrediction
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.Random
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Real-hardware diagnostic & end-to-end verification runner invoked via `/system/bin/app_process64`
 * on connected physical Android phones (e.g., Xiaomi Dimensity MT6991).
 */
object XiaomiPipelineRunner {

  private const val SHORT_SENTENCE = "Buttered toast falls down. Five-second rule fails."

  @JvmStatic
  fun main(args: Array<String>) {
    val mode = args.getOrNull(0) ?: "diag_ming"
    val rawLibDir = args.getOrNull(1) ?: "/data/local/tmp/clipstudio/lib64"
    val modelsRoot = args.getOrNull(2) ?: "/data/local/tmp/clipstudio/models"
    val clonesRoot = args.getOrNull(3) ?: "/data/local/tmp/clipstudio/ryan_clones"
    val outRoot = File(args.getOrNull(4) ?: "/data/local/tmp/clipstudio/diag").apply { mkdirs() }
    val apkPath = args.getOrNull(5) ?: "/data/local/tmp/clipstudio/app-debug.apk"

    println("=== XiaomiPipelineRunner mode=$mode device=${Build.MODEL} soc=${Build.SOC_MODEL} ===")
    when (mode) {
      "diag_ming" -> runDiagMing(rawLibDir, modelsRoot, clonesRoot, outRoot)
      "diag_pixel" -> runDiagPixel(rawLibDir, modelsRoot, clonesRoot, outRoot)
      "diag_ryan_voice" -> runDiagRyanVoice(rawLibDir, modelsRoot, clonesRoot, outRoot)
      "bench_ditto" -> runBenchDitto(rawLibDir, modelsRoot, clonesRoot, outRoot, apkPath)
      "bench_gpu_safe" -> runBenchGpuSafe(rawLibDir, modelsRoot, clonesRoot, outRoot, apkPath)
      "bench_lmdm_gpu_safe" -> runBenchLmdmGpuSafe(rawLibDir, modelsRoot, clonesRoot, outRoot, apkPath)
      "bench_speed" -> runBenchSpeed(rawLibDir, modelsRoot, clonesRoot, outRoot, apkPath)
      "bench_pipe" -> runBenchPipe(rawLibDir, modelsRoot, clonesRoot, outRoot, apkPath)
      "bench_fast_warp" -> runBenchFastWarp(rawLibDir, modelsRoot, clonesRoot, outRoot, apkPath)
      "synth_toast_audio" -> runSynthToastAudio(rawLibDir, modelsRoot, clonesRoot, outRoot)
      "render_toast_video" -> runRenderToastVideo(rawLibDir, modelsRoot, clonesRoot, outRoot, apkPath)
      "recomposite_toast" -> runRecompositeToast(outRoot)
      "full_toast" -> runFullToast(rawLibDir, modelsRoot, clonesRoot, outRoot, apkPath)
      else -> error("Unknown mode: $mode")
    }
  }

  private fun trimAndNormalize(samples: FloatArray, sampleRate: Int, targetPeak: Float = 0.85f): FloatArray {
    // Trim leading/trailing low-energy regions using 50ms windows relative to peak RMS
    val win = (sampleRate * 0.05).toInt().coerceAtLeast(1)
    val nWin = samples.size / win
    if (nWin < 4) return normalizePeak(samples, targetPeak)
    val rmsList = DoubleArray(nWin) { w ->
      var s = 0.0
      val off = w * win
      for (i in 0 until win) {
        val v = samples[off + i].toDouble()
        s += v * v
      }
      sqrt(s / win)
    }
    val maxRms = rmsList.maxOrNull() ?: 0.0
    val thresh = maxRms * 0.15
    val first = (rmsList.indexOfFirst { it >= thresh }.takeIf { it >= 0 } ?: 0).let { (it - 2).coerceAtLeast(0) }
    val last = (rmsList.indexOfLast { it >= thresh }.takeIf { it >= 0 } ?: (nWin - 1)).let { (it + 3).coerceAtMost(nWin) }
    val startIdx = (first * win).coerceIn(0, samples.size)
    val endIdx = (last * win).coerceIn(startIdx + sampleRate, samples.size)
    return normalizePeak(samples.copyOfRange(startIdx, endIdx), targetPeak)
  }

  private fun normalizePeak(samples: FloatArray, targetPeak: Float = 0.85f): FloatArray {
    val peak = samples.maxOfOrNull { abs(it) } ?: 0f
    if (peak < 1e-5f) return samples.copyOf()
    val gain = (targetPeak / peak).coerceAtMost(20f)
    return FloatArray(samples.size) { (samples[it] * gain).coerceIn(-0.99f, 0.99f) }
  }

  private fun runDiagRyanVoice(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
  ) {
    val mingDir = File(modelsRoot, "audio-tts-ming")
    val mingMtDir = File(modelsRoot, "audio-tts-ming-mt6991")
    val refWavFile = File(clonesRoot, "voice/ryan_real_ref_44k.wav")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }

    val decoded = PcmAudioResampler.parsePcm16MonoWav(refWavFile)
    val rawClip = if (decoded.samples.size > MingVoiceEncoder.MAX_SAMPLES) {
      decoded.samples.copyOf(MingVoiceEncoder.MAX_SAMPLES)
    } else {
      decoded.samples
    }
    val normClip = normalizePeak(rawClip, 0.85f)
    val trimNormClip = trimAndNormalize(rawClip, decoded.sampleRateHz, 0.85f)
    val origPrompt = "Hi, I am recording my studio voice sample for AiClipStudio. Clear pacing and steady breath capture my natural tone cleanly."
    val exactPrompt = "Hi, I'm recording my studio voice sample for AI Clip Studio. Clear pacing and steady breath capture my natural tone cleanly. "

    println(
      "Prepared Ryan clips: raw=${rawClip.size / 44100.0}s rms=${"%.4f".format(Locale.US, rms(rawClip))} | " +
        "norm=${normClip.size / 44100.0}s rms=${"%.4f".format(Locale.US, rms(normClip))} | " +
        "trimNorm=${trimNormClip.size / 44100.0}s rms=${"%.4f".format(Locale.US, rms(trimNormClip))}",
    )

    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      val refEmb = MingVoiceEncoder.speakerEmbedding(env, mingDir, trimNormClip)

      fun encode(tag: String, wave: FloatArray, transcript: String): VoiceFile {
        val bin = File(outRoot, "${tag}_voice.bin")
        val txt = File(outRoot, "${tag}_voice.txt")
        MingVoiceEncoder.encode(env, mingDir, wave, transcript, bin, txt, null)
        return VoiceFile.load(bin, txt)
      }

      val vRaw = encode("v1_raw", rawClip, origPrompt)
      val vNorm = encode("v2_norm", normClip, origPrompt)
      val vTrimNorm = encode("v3_trimnorm", trimNormClip, exactPrompt)

      // 1) Raw Ryan on MT6991 NPU
      runMingCase("v1_npu_raw_ryan", env, mingDir, mingMtDir, true, false, false, false, false, vRaw, refEmb, outRoot)
      // 2) Normalized Ryan on MT6991 NPU
      runMingCase("v2_npu_norm_ryan", env, mingDir, mingMtDir, true, false, false, false, false, vNorm, refEmb, outRoot)
      // 3) Trimmed + Normalized + exact transcript on MT6991 NPU
      runMingCase("v3_npu_trimnorm_ryan", env, mingDir, mingMtDir, true, false, false, false, false, vTrimNorm, refEmb, outRoot)
      // 4) Trimmed + Normalized on Xiaomi Mali GPU (clean)
      runMingCase("v4_gpu_trimnorm_ryan", env, mingDir, null, false, false, false, false, false, vTrimNorm, refEmb, outRoot)
      // 5) Trimmed + Normalized on Xiaomi Mali GPU WITH d6d96ad opts (constantInputs + gpuCache + decoderThread)
      runMingCase("v5_gpu_d6d96ad_trimnorm_ryan", env, mingDir, null, false, false, true, true, true, vTrimNorm, refEmb, outRoot)
    } finally {
      runCatching { env.close() }
    }
  }

  private fun runDiagPixel(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
  ) {
    val mingDir = File(modelsRoot, "audio-tts-ming")
    val refWavFile = File(clonesRoot, "voice/ryan_real_ref_44k.wav")
    val promptText = "Hi, I am recording my studio voice sample for AiClipStudio. Clear pacing and steady breath capture my natural tone cleanly."
    val refWav = PcmAudioResampler.parsePcm16MonoWav(refWavFile)
    val refClip = if (refWav.samples.size > MingVoiceEncoder.MAX_SAMPLES) {
      refWav.samples.copyOf(MingVoiceEncoder.MAX_SAMPLES)
    } else {
      refWav.samples
    }
    println("Loaded Ryan REAL ref wav (${refWav.durationMs}ms, rms=${"%.5f".format(Locale.US, rms(refClip))})")
    val env = Environment.create()
    try {
      val refEmb = MingVoiceEncoder.speakerEmbedding(env, mingDir, refClip)
      val freshBin = File(outRoot, "ryan_real_ming_voice.bin")
      val freshTxt = File(outRoot, "ryan_real_ming_voice.txt")
      val tEnc = System.currentTimeMillis()
      MingVoiceEncoder.encode(
        env = env,
        dir = mingDir,
        wave = refClip,
        transcript = promptText,
        outBin = freshBin,
        outTxt = freshTxt,
        xnnPackCacheDir = null,
      )
      println("Encoded Ryan REAL voice in ${System.currentTimeMillis() - tEnc}ms")
      val ryanVoice = VoiceFile.load(freshBin, freshTxt)

      // P1: Clean GPU (NO constantInputs, NO gpuCache, decoderThread=true -> exact 14:09 config!)
      runMingCase(
        label = "p1_clean_gpu_ryan",
        env = env,
        mingDir = mingDir,
        mtDir = null,
        useNpu = false,
        useCpu = false,
        useConstantInputs = false,
        useGpuCache = false,
        decoderThread = true,
        voice = ryanVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )

      // P2: GPU + constantInputs ONLY
      runMingCase(
        label = "p2_const_inputs_only",
        env = env,
        mingDir = mingDir,
        mtDir = null,
        useNpu = false,
        useCpu = false,
        useConstantInputs = true,
        useGpuCache = false,
        decoderThread = true,
        voice = ryanVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )

      // P3a & P3b: GPU + gpuCache ONLY (cold write + warm reload!)
      val sharedCacheDir = File(outRoot, "shared_gpu_cache").apply {
        deleteRecursively()
        mkdirs()
      }
      runMingCaseWithCacheDir(
        label = "p3a_gpu_cache_cold",
        env = env,
        mingDir = mingDir,
        useConstantInputs = false,
        gpuCacheDir = sharedCacheDir,
        decoderThread = true,
        voice = ryanVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )
      runMingCaseWithCacheDir(
        label = "p3b_gpu_cache_warm",
        env = env,
        mingDir = mingDir,
        useConstantInputs = false,
        gpuCacheDir = sharedCacheDir,
        decoderThread = true,
        voice = ryanVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )
    } finally {
      runCatching { env.close() }
    }
  }

  private fun runMingCaseWithCacheDir(
    label: String,
    env: Environment,
    mingDir: File,
    useConstantInputs: Boolean,
    gpuCacheDir: File?,
    decoderThread: Boolean,
    voice: VoiceFile?,
    refEmb: FloatArray,
    outRoot: File,
  ) {
    println("\n--- Running $label ---")
    val t0 = System.currentTimeMillis()
    val placement = Placement.parse(Placement.GPU_D16)
    val acc = Accelerators.fromSharedEnvironment(
      env = env,
      xnnPackCacheDir = null,
      gpuCacheDir = gpuCacheDir,
      npuAvailable = false,
    )
    var engine: MingEngine? = null
    try {
      engine = MingEngine(
        dir = mingDir,
        placement = placement,
        shareConstants = true,
        acc = acc,
        decoderThread = decoderThread,
        decoderGate = false,
        graphFactory = { role, baseFile, roleBackend ->
          val constInputs = if (useConstantInputs) MingEngine.constantInputsForRole(role) else emptyMap()
          Graph(
            acc = acc,
            file = baseFile,
            backend = roleBackend,
            signatures = Graph.signaturesOf(role),
            shareConstants = true,
            constantInputs = constInputs,
          )
        },
      )
      val loadMs = System.currentTimeMillis() - t0
      val backends = engine.graphs.entries.joinToString { "${it.key}=${it.value.resolvedBackend.label}" }
      val tSynth = System.currentTimeMillis()
      val chunks = ArrayList<FloatArray>()
      var total = 0
      val lock = Any()
      val trimmer = SilenceTrimmer(HostMath.SAMPLE_RATE) { pcm ->
        synchronized(lock) {
          chunks.add(pcm)
          total += pcm.size
        }
      }
      val st = engine.generate(
        req = Request(
          text = SHORT_SENTENCE,
          languageId = "en",
          ip = if (voice != null) null else PromptContract.defaultVoiceForLanguage("en"),
          voice = voice,
        ),
        noise = MingEngine.gaussianNoise(HostMath.DEFAULT_SEED),
        onPcm = { trimmer.push(it) },
        keepLatents = true,
        maxDecodeSteps = 100,
      )
      trimmer.finish()
      val pcm = FloatArray(total)
      var off = 0
      for (c in chunks) {
        System.arraycopy(c, 0, pcm, off, c.size)
        off += c.size
      }
      val synthMs = System.currentTimeMillis() - tSynth
      val wavFile = File(outRoot, "$label.wav")
      PcmAudioResampler.writePcm16MonoWav(wavFile, HostMath.SAMPLE_RATE, pcm)
      val durSec = pcm.size.toDouble() / HostMath.SAMPLE_RATE
      val audioRms = rms(pcm)
      val audioPeak = pcm.maxOfOrNull { abs(it) } ?: 0f
      val maxStopP1 = st.stopP1.maxOrNull() ?: 0f
      val latMin = st.latents?.minOfOrNull { arr -> arr.minOrNull() ?: 0f } ?: 0f
      val latMax = st.latents?.maxOfOrNull { arr -> arr.maxOrNull() ?: 0f } ?: 0f
      val spkSim = if (pcm.size >= MingVoiceEncoder.MIN_SAMPLES) {
        val clip = if (pcm.size > MingVoiceEncoder.MAX_SAMPLES) pcm.copyOf(MingVoiceEncoder.MAX_SAMPLES) else pcm
        runCatching { cosine(MingVoiceEncoder.speakerEmbedding(env, mingDir, clip), refEmb) }.getOrDefault(Double.NaN)
      } else {
        Double.NaN
      }
      println(
        "[RESULT $label] backends=[$backends] load=${loadMs}ms synth=${synthMs}ms " +
          "steps=${st.steps} stopped=${st.stopped} maxStopP1=${"%.3f".format(Locale.US, maxStopP1)} " +
          "dur=${"%.2f".format(Locale.US, durSec)}s rms=${"%.4f".format(Locale.US, audioRms)} " +
          "peak=${"%.4f".format(Locale.US, audioPeak)} lat=[${"%.2f".format(Locale.US, latMin)},${"%.2f".format(Locale.US, latMax)}] " +
          "spkSim=${"%.4f".format(Locale.US, spkSim)}",
      )
    } catch (t: Throwable) {
      println("[ERROR $label] ${t.javaClass.simpleName}: ${t.message}")
      t.printStackTrace()
    } finally {
      runCatching { engine?.close() }
    }
  }

  private fun createSocEnv(rawLibDir: String, cacheRoot: File): Environment {
    val socFamily = ModelHarnessRegistry.classifyDeviceSoc(
      socManufacturer = Build.SOC_MANUFACTURER,
      socModel = Build.SOC_MODEL,
      hardware = Build.HARDWARE,
      board = Build.BOARD,
      device = Build.DEVICE,
    )
    val dispatchDir = NpuDispatchDirectoryResolver.resolveFromLibDir(
      sourceLibDir = File(rawLibDir),
      stagingRoot = File(cacheRoot, "npu_dispatch"),
      socFamily = socFamily,
    )
    println("socFamily=$socFamily dispatchDir=$dispatchDir")
    return if (dispatchDir != null) {
      Environment.create(mapOf(Environment.Option.DispatchLibraryDir to dispatchDir))
    } else {
      Environment.create()
    }
  }

  private fun runDiagMing(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
  ) {
    val mingDir = File(modelsRoot, "audio-tts-ming")
    val mingMtDir = File(modelsRoot, "audio-tts-ming-mt6991")
    val voiceDir = File(clonesRoot, "voice")
    val refWavFile = File(voiceDir, "ref_44k.wav")
    val existingBin = File(voiceDir, "ming_voice.bin")
    val existingTxt = File(voiceDir, "ming_voice.txt")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }

    val refWav = PcmAudioResampler.parsePcm16MonoWav(refWavFile)
    val refClip = if (refWav.samples.size > MingVoiceEncoder.MAX_SAMPLES) {
      refWav.samples.copyOf(MingVoiceEncoder.MAX_SAMPLES)
    } else {
      refWav.samples
    }

    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      val refEmb = MingVoiceEncoder.speakerEmbedding(env, mingDir, refClip)
      println("Loaded ref_44k.wav (${refWav.durationMs}ms, rms=${"%.4f".format(Locale.US, rms(refClip))})")

      val existingVoice = VoiceFile.load(existingBin, existingTxt)
      println("Loaded existing ming_voice.bin (steps=${existingVoice.steps}, prompt='${existingVoice.promptText.take(60)}...')")

      // Re-encode Ryan's voice cleanly (CPU, no xnnpack cache) to compare against Pixel's ming_voice.bin
      val freshBin = File(outRoot, "fresh_ming_voice.bin")
      val freshTxt = File(outRoot, "fresh_ming_voice.txt")
      val tEnc = System.currentTimeMillis()
      MingVoiceEncoder.encode(
        env = env,
        dir = mingDir,
        wave = refClip,
        transcript = existingVoice.promptText,
        outBin = freshBin,
        outTxt = freshTxt,
        xnnPackCacheDir = null,
      )
      println("Re-encoded Ryan voice fresh in ${System.currentTimeMillis() - tEnc}ms")
      val freshVoice = VoiceFile.load(freshBin, freshTxt)
      println(
        "Voice comparison (Pixel vs Fresh): " +
          "latentCos=${"%.5f".format(Locale.US, cosine(existingVoice.promptLatent, freshVoice.promptLatent))} " +
          "rowsCos=${"%.5f".format(Locale.US, cosine(existingVoice.latentRows, freshVoice.latentRows))} " +
          "spkCos=${"%.5f".format(Locale.US, cosine(existingVoice.speakerRow, freshVoice.speakerRow))}",
      )

      // Experiment 1: NPU MT6991 clean (no constantInputs, no gpuCache, decoderThread=false, built-in voice)
      runMingCase(
        label = "exp1_npu_builtin",
        env = env,
        mingDir = mingDir,
        mtDir = mingMtDir,
        useNpu = true,
        useCpu = false,
        useConstantInputs = false,
        useGpuCache = false,
        decoderThread = false,
        voice = null,
        refEmb = refEmb,
        outRoot = outRoot,
      )

      // Experiment 2: NPU MT6991 clean + Ryan's EXISTING ming_voice.bin
      runMingCase(
        label = "exp2_npu_ryan_existing",
        env = env,
        mingDir = mingDir,
        mtDir = mingMtDir,
        useNpu = true,
        useCpu = false,
        useConstantInputs = false,
        useGpuCache = false,
        decoderThread = false,
        voice = existingVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )

      // Experiment 3: NPU MT6991 clean + Ryan's FRESH re-encoded voice
      runMingCase(
        label = "exp3_npu_ryan_fresh",
        env = env,
        mingDir = mingDir,
        mtDir = mingMtDir,
        useNpu = true,
        useCpu = false,
        useConstantInputs = false,
        useGpuCache = false,
        decoderThread = false,
        voice = freshVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )

      // Experiment 4: CPU clean (no constantInputs, no gpuCache, decoderThread=false) + Ryan fresh voice
      runMingCase(
        label = "exp4_cpu_ryan_fresh",
        env = env,
        mingDir = mingDir,
        mtDir = null,
        useNpu = false,
        useCpu = true,
        useConstantInputs = false,
        useGpuCache = false,
        decoderThread = false,
        voice = freshVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )

      // Experiment 5: GPU clean (no constantInputs, no gpuCache, decoderThread=false) + Ryan fresh voice
      runMingCase(
        label = "exp5_gpu_clean_ryan",
        env = env,
        mingDir = mingDir,
        mtDir = null,
        useNpu = false,
        useCpu = false,
        useConstantInputs = false,
        useGpuCache = false,
        decoderThread = false,
        voice = freshVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )

      // Experiment 6: GPU with d6d96ad opts (constantInputs=true, gpuCache=true, decoderThread=true) + Ryan fresh voice
      runMingCase(
        label = "exp6_gpu_d6d96ad_ryan",
        env = env,
        mingDir = mingDir,
        mtDir = null,
        useNpu = false,
        useCpu = false,
        useConstantInputs = true,
        useGpuCache = true,
        decoderThread = true,
        voice = freshVoice,
        refEmb = refEmb,
        outRoot = outRoot,
      )
    } finally {
      runCatching { env.close() }
    }
  }

  private fun runMingCase(
    label: String,
    env: Environment,
    mingDir: File,
    mtDir: File?,
    useNpu: Boolean,
    useCpu: Boolean,
    useConstantInputs: Boolean,
    useGpuCache: Boolean,
    decoderThread: Boolean,
    voice: VoiceFile?,
    refEmb: FloatArray,
    outRoot: File,
  ) {
    println("\n--- Running $label ---")
    val t0 = System.currentTimeMillis()
    val placement = if (useCpu) Placement.parse(Placement.CPU_D16) else Placement.parse(Placement.GPU_D16)
    val gpuCache = if (useGpuCache) File(outRoot, "gpu_cache_$label").apply { mkdirs() } else null
    val acc = Accelerators.fromSharedEnvironment(
      env = env,
      xnnPackCacheDir = null,
      gpuCacheDir = gpuCache,
      npuAvailable = useNpu,
    )
    var engine: MingEngine? = null
    try {
      engine = MingEngine(
        dir = mingDir,
        placement = placement,
        shareConstants = true,
        acc = acc,
        decoderThread = decoderThread,
        decoderGate = false,
        graphFactory = { role, baseFile, roleBackend ->
          val constInputs = if (useConstantInputs) MingEngine.constantInputsForRole(role) else emptyMap()
          val mtName = baseFile.name.removeSuffix(".tflite") + "_MediaTek_MT6991.tflite"
          val mtFile = if (useNpu && mtDir != null) File(mtDir, mtName).takeIf { it.isFile } else null
          if (mtFile != null) {
            Graph(
              acc = acc,
              file = mtFile,
              backend = Backend.NPU,
              signatures = Graph.signaturesOf(role),
              shareConstants = true,
              constantInputs = constInputs,
            )
          } else {
            Graph(
              acc = acc,
              file = baseFile,
              backend = roleBackend,
              signatures = Graph.signaturesOf(role),
              shareConstants = true,
              constantInputs = constInputs,
            )
          }
        },
      )
      val loadMs = System.currentTimeMillis() - t0
      val backends = engine.graphs.entries.joinToString { "${it.key}=${it.value.resolvedBackend.label}" }

      val tSynth = System.currentTimeMillis()
      val chunks = ArrayList<FloatArray>()
      var total = 0
      val lock = Any()
      val trimmer = SilenceTrimmer(HostMath.SAMPLE_RATE) { pcm ->
        synchronized(lock) {
          chunks.add(pcm)
          total += pcm.size
        }
      }
      val st = engine.generate(
        req = Request(
          text = SHORT_SENTENCE,
          languageId = "en",
          ip = if (voice != null) null else PromptContract.defaultVoiceForLanguage("en"),
          voice = voice,
        ),
        noise = MingEngine.gaussianNoise(HostMath.DEFAULT_SEED),
        onPcm = { trimmer.push(it) },
        keepLatents = true,
        maxDecodeSteps = 120,
      )
      trimmer.finish()
      val pcm = FloatArray(total)
      var off = 0
      for (c in chunks) {
        System.arraycopy(c, 0, pcm, off, c.size)
        off += c.size
      }
      val synthMs = System.currentTimeMillis() - tSynth
      val wavFile = File(outRoot, "$label.wav")
      PcmAudioResampler.writePcm16MonoWav(wavFile, HostMath.SAMPLE_RATE, pcm)
      val durSec = pcm.size.toDouble() / HostMath.SAMPLE_RATE
      val audioRms = rms(pcm)
      val audioPeak = pcm.maxOfOrNull { abs(it) } ?: 0f
      val maxStopP1 = st.stopP1.maxOrNull() ?: 0f
      val latMin = st.latents?.minOfOrNull { arr -> arr.minOrNull() ?: 0f } ?: 0f
      val latMax = st.latents?.maxOfOrNull { arr -> arr.maxOrNull() ?: 0f } ?: 0f
      val spkSim = if (pcm.size >= MingVoiceEncoder.MIN_SAMPLES) {
        val clip = if (pcm.size > MingVoiceEncoder.MAX_SAMPLES) pcm.copyOf(MingVoiceEncoder.MAX_SAMPLES) else pcm
        runCatching { cosine(MingVoiceEncoder.speakerEmbedding(env, mingDir, clip), refEmb) }.getOrDefault(Double.NaN)
      } else {
        Double.NaN
      }
      println(
        "[RESULT $label] backends=[$backends] load=${loadMs}ms synth=${synthMs}ms " +
          "steps=${st.steps} stopped=${st.stopped} maxStopP1=${"%.3f".format(Locale.US, maxStopP1)} " +
          "dur=${"%.2f".format(Locale.US, durSec)}s rms=${"%.4f".format(Locale.US, audioRms)} " +
          "peak=${"%.4f".format(Locale.US, audioPeak)} lat=[${"%.2f".format(Locale.US, latMin)},${"%.2f".format(Locale.US, latMax)}] " +
          "spkSim=${"%.4f".format(Locale.US, spkSim)}",
      )
    } catch (t: Throwable) {
      println("[ERROR $label] ${t.javaClass.simpleName}: ${t.message}")
      t.printStackTrace()
    } finally {
      runCatching { engine?.close() }
    }
  }

  private fun runBenchDitto(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
    apkPath: String,
  ) {
    val dittoDir = File(modelsRoot, "ditto-talkinghead-litert")
    val dittoMtDir = File(modelsRoot, "ditto-talkinghead-litert-mt6991")
    val avatarDir = File(clonesRoot, "avatar")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }

    val consts = ZipFile(apkPath).use { zip ->
      val blobEntry = zip.getEntry("assets/${DittoConsts.ASSET_BLOB}")
        ?: error("Missing ${DittoConsts.ASSET_BLOB} in $apkPath")
      val manifestEntry = zip.getEntry("assets/${DittoConsts.ASSET_MANIFEST}")
        ?: error("Missing ${DittoConsts.ASSET_MANIFEST} in $apkPath")
      zip.getInputStream(blobEntry).use { blob ->
        zip.getInputStream(manifestEntry).use { manifest -> DittoConsts.load(blob, manifest) }
      }
    }

    val fS = readFloatFile(File(avatarDir, "f_ref.bin"), 512 * 64 * 64)
    val condFrame = readFloatFile(File(avatarDir, "m_ref.bin"), DittoHostMath.MOTION_DIM)
    val cRef = readFloatFile(File(avatarDir, "c_ref.bin"), 2 * DittoHostMath.KP_FLOATS)
    val kpCanonical = cRef.copyOfRange(DittoHostMath.KP_FLOATS, 2 * DittoHostMath.KP_FLOATS)
    val src = DittoHostMath.makeSource(condFrame, kpCanonical)
    val scaleRatio = DittoHostMath.scaleRatio(consts, src)
    println("Loaded Ryan portrait fS=${fS.size} scaleRatio=$scaleRatio")

    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      // Benchmark warp_network on CPU (4t), CPU (8t), and Mali GPU (FP32) + compare output diffs!
      val warpFile = File(dittoDir, "warp_network_2d_sliced.tflite")
      val featFloats = 256 * 64 * 64
      val xD = src.xS.copyOf()
      xD[1] += 0.02f // slight jaw/expression shift

      val cpu4Out = benchWarp("CPU-4t", env, warpFile, Accelerator.CPU, 4, fS, xD, src.xS, featFloats)

      // Benchmark decoder_stitch on MT6991 NPU vs GPU-FP32 vs CPU-6t and save PNGs of Ryan's face!
      val feat = cpu4Out
      val decMtFile = File(dittoMtDir, "decoder_stitch_MediaTek_MT6991.tflite")
      val decGenFile = File(dittoDir, "decoder_stitch.tflite")
      val decNpuOut = runCatching {
        benchDecoder("NPU-MT6991", env, decMtFile, Accelerator.NPU, feat)
      }.onFailure {
        println("[DEC NPU-MT6991 FAILED] ${it.javaClass.simpleName}: ${it.message}")
      }.getOrNull()
      val decGpuOut = runCatching {
        benchDecoder("GPU-FP32", env, decGenFile, Accelerator.GPU, feat)
      }.onFailure {
        println("[DEC GPU-FP32 FAILED] ${it.javaClass.simpleName}: ${it.message}")
      }.getOrNull()
      val decCpuOut = runCatching {
        benchDecoder("CPU-6t", env, decGenFile, Accelerator.CPU, feat)
      }.onFailure {
        println("[DEC CPU-6t FAILED] ${it.javaClass.simpleName}: ${it.message}")
      }.getOrNull()
      if (decNpuOut != null && decGpuOut != null) {
        println("Decoder NPU vs GPU maxDiff=${maxAbsDiff(decNpuOut, decGpuOut)} cos=${"%.6f".format(Locale.US, cosine(decNpuOut, decGpuOut))}")
      }
      if (decNpuOut != null && decCpuOut != null) {
        println("Decoder NPU vs CPU maxDiff=${maxAbsDiff(decNpuOut, decCpuOut)} cos=${"%.6f".format(Locale.US, cosine(decNpuOut, decCpuOut))}")
      }
      if (decGpuOut != null && decCpuOut != null) {
        println("Decoder GPU vs CPU maxDiff=${maxAbsDiff(decGpuOut, decCpuOut)} cos=${"%.6f".format(Locale.US, cosine(decGpuOut, decCpuOut))}")
      }
      decNpuOut?.let { saveRgbPng(it, File(outRoot, "ditto_dec_npu.png")) }
      decGpuOut?.let { saveRgbPng(it, File(outRoot, "ditto_dec_gpu.png")) }
      decCpuOut?.let { saveRgbPng(it, File(outRoot, "ditto_dec_cpu.png")) }
    } finally {
      runCatching { env.close() }
    }
  }

  private fun runBenchGpuSafe(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
    apkPath: String,
  ) {
    val dittoDir = File(modelsRoot, "ditto-talkinghead-litert")
    val avatarDir = File(clonesRoot, "avatar")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val fS = readFloatFile(File(avatarDir, "f_ref.bin"), 512 * 64 * 64)
    val condFrame = readFloatFile(File(avatarDir, "m_ref.bin"), DittoHostMath.MOTION_DIM)
    val cRef = readFloatFile(File(avatarDir, "c_ref.bin"), 2 * DittoHostMath.KP_FLOATS)
    val kpCanonical = cRef.copyOfRange(DittoHostMath.KP_FLOATS, 2 * DittoHostMath.KP_FLOATS)
    val src = DittoHostMath.makeSource(condFrame, kpCanonical)
    val xD = src.xS.copyOf().also { it[1] += 0.02f }
    val featFloats = 256 * 64 * 64
    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      val warpFile = File(dittoDir, "warp_network_2d_sliced.tflite")
      val warpCpu = benchWarp("CPU-6t", env, warpFile, Accelerator.CPU, 6, fS, xD, src.xS, featFloats)
      val warpGpu = runCatching {
        benchWarp("GPU-FP32", env, warpFile, Accelerator.GPU, 6, fS, xD, src.xS, featFloats)
      }.onFailure {
        println("[WARP GPU-FP32 FAILED] ${it.javaClass.simpleName}: ${it.message}")
      }.getOrNull()
      if (warpGpu != null) {
        println("Warp GPU vs CPU maxDiff=${maxAbsDiff(warpCpu, warpGpu)} cos=${"%.6f".format(Locale.US, cosine(warpCpu, warpGpu))}")
      }

      val lmdmFile = File(dittoDir, "lmdm_step.tflite")
      val lmdmCpu = benchLmdm("CPU-6t", env, lmdmFile, Accelerator.CPU, 6)
      val lmdmGpu = runCatching {
        benchLmdm("GPU-FP32", env, lmdmFile, Accelerator.GPU, 6)
      }.onFailure {
        println("[LMDM GPU-FP32 FAILED] ${it.javaClass.simpleName}: ${it.message}")
      }.getOrNull()
      if (lmdmGpu != null) {
        println("LMDM x_start GPU vs CPU maxDiff=${maxAbsDiff(lmdmCpu.first, lmdmGpu.first)} cos=${"%.6f".format(Locale.US, cosine(lmdmCpu.first, lmdmGpu.first))}")
        println("LMDM pred_noise GPU vs CPU maxDiff=${maxAbsDiff(lmdmCpu.second, lmdmGpu.second)} cos=${"%.6f".format(Locale.US, cosine(lmdmCpu.second, lmdmGpu.second))}")
      }
    } finally {
      runCatching { env.close() }
    }
  }

  private fun runBenchLmdmGpuSafe(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
    apkPath: String,
  ) {
    val dittoDir = File(modelsRoot, "ditto-talkinghead-litert")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      val lmdmFile = File(dittoDir, "lmdm_step.tflite")
      val cpu = benchLmdm("CPU-6t", env, lmdmFile, Accelerator.CPU, 6)
      val gpu = benchLmdm("GPU-FP32", env, lmdmFile, Accelerator.GPU, 6)
      println("LMDM x_start GPU vs CPU maxDiff=${maxAbsDiff(cpu.first, gpu.first)} cos=${"%.6f".format(Locale.US, cosine(cpu.first, gpu.first))}")
      println("LMDM pred_noise GPU vs CPU maxDiff=${maxAbsDiff(cpu.second, gpu.second)} cos=${"%.6f".format(Locale.US, cosine(cpu.second, gpu.second))}")
    } finally {
      runCatching { env.close() }
    }
  }

  private fun benchLmdm(
    label: String,
    env: Environment,
    file: File,
    accel: Accelerator,
    threads: Int,
  ): Pair<FloatArray, FloatArray> {
    val opts = CompiledModel.Options(accel).apply {
      if (accel == Accelerator.GPU) {
        gpuOptions = CompiledModel.GpuOptions(precision = CompiledModel.GpuOptions.Precision.FP32)
      } else {
        cpuOptions = CompiledModel.CpuOptions(numThreads = threads, xnnPackFlags = 0x23)
      }
    }
    val x = FloatArray(DittoHostMath.SEQ_FRAMES * DittoHostMath.MOTION_DIM) { (it % 97) * 0.001f - 0.048f }
    val condFrame = FloatArray(DittoHostMath.MOTION_DIM) { (it % 31) * 0.002f - 0.03f }
    val cond = FloatArray(DittoHostMath.SEQ_FRAMES * DittoHostMath.COND_DIM) { (it % 53) * 0.0005f - 0.013f }
    val timeCond = floatArrayOf(999.0f)
    val tLoad0 = System.currentTimeMillis()
    CompiledModel.create(file.absolutePath, opts, env).use { model ->
      val loadMs = System.currentTimeMillis() - tLoad0
      val ins = (0..3).map { model.createInputBuffer("args_$it", "serving_default") }
      val outs = (0..1).map { model.createOutputBuffer("output_$it", "serving_default") }
      try {
        val inMap = ins.indices.associate { "args_$it" to ins[it] }
        val outMap = outs.indices.associate { "output_$it" to outs[it] }
        fun writeInputs() {
          ins[0].writeFloat(x)
          ins[1].writeFloat(condFrame)
          ins[2].writeFloat(cond)
          ins[3].writeFloat(timeCond)
        }
        writeInputs()
        model.run(inMap, outMap, "serving_default")
        val times = LongArray(3)
        var lastXStart = FloatArray(0)
        var lastNoise = FloatArray(0)
        for (i in 0 until 3) {
          val t0 = System.currentTimeMillis()
          writeInputs()
          model.run(inMap, outMap, "serving_default")
          lastXStart = outs[0].readFloat()
          lastNoise = outs[1].readFloat()
          times[i] = System.currentTimeMillis() - t0
        }
        val finite = lastXStart.all { it.isFinite() } && lastNoise.all { it.isFinite() }
        println("[LMDM $label] load=${loadMs}ms runs=${times.joinToString()}ms finite=$finite xStartRms=${"%.4f".format(Locale.US, rms(lastXStart))} noiseRms=${"%.4f".format(Locale.US, rms(lastNoise))}")
        check(finite) { "Invalid LMDM output" }
        return lastXStart to lastNoise
      } finally {
        ins.forEach { runCatching { it.close() } }
        outs.forEach { runCatching { it.close() } }
      }
    }
  }

  private fun runBenchSpeed(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
    apkPath: String,
  ) {
    val dittoDir = File(modelsRoot, "ditto-talkinghead-litert")
    val avatarDir = File(clonesRoot, "avatar")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val fS = readFloatFile(File(avatarDir, "f_ref.bin"), 512 * 64 * 64)
    val condFrame = readFloatFile(File(avatarDir, "m_ref.bin"), DittoHostMath.MOTION_DIM)
    val cRef = readFloatFile(File(avatarDir, "c_ref.bin"), 2 * DittoHostMath.KP_FLOATS)
    val kpCanonical = cRef.copyOfRange(DittoHostMath.KP_FLOATS, 2 * DittoHostMath.KP_FLOATS)
    val src = DittoHostMath.makeSource(condFrame, kpCanonical)
    val xD = src.xS.copyOf().also { it[1] += 0.02f }
    val warpFile = File(dittoDir, "warp_network_2d_sliced.tflite")
    val decGenFile = File(dittoDir, "decoder_stitch.tflite")
    val featFloats = 256 * 64 * 64

    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      // 1) Baseline Warp CPU-4t FP32 (0x23) vs XNNPACK FORCE_FP16 (0x27) across thread counts
      val refWarp = benchWarpFlags("CPU-4t-0x23", env, warpFile, 4, 0x23, fS, xD, src.xS, featFloats)
      for ((threads, flags) in listOf(4 to 0x27, 6 to 0x27, 8 to 0x27, 6 to 0x23, 2 to 0x27, 4 to 0x05, 6 to 0x05)) {
        runCatching {
          val out = benchWarpFlags("CPU-${threads}t-0x${flags.toString(16)}", env, warpFile, threads, flags, fS, xD, src.xS, featFloats)
          println("  vs FP32: maxDiff=${maxAbsDiff(refWarp, out)} cos=${"%.6f".format(Locale.US, cosine(refWarp, out))}")
        }.onFailure {
          println("  [WARP CPU-${threads}t-0x${flags.toString(16)} FAILED] ${it.message}")
        }
      }

      // 2) Decoder Mali GPU FP32 vs FP16 vs DEFAULT
      val decFp32 = benchDecoderPrec("GPU-FP32", env, decGenFile, CompiledModel.GpuOptions.Precision.FP32, refWarp)
      saveRgbPng(decFp32, File(outRoot, "speed_dec_gpu_fp32.png"))
      runCatching {
        val decFp16 = benchDecoderPrec("GPU-FP16", env, decGenFile, CompiledModel.GpuOptions.Precision.FP16, refWarp)
        println("  DEC GPU-FP16 vs FP32: maxDiff=${maxAbsDiff(decFp32, decFp16)} cos=${"%.6f".format(Locale.US, cosine(decFp32, decFp16))}")
        saveRgbPng(decFp16, File(outRoot, "speed_dec_gpu_fp16.png"))
      }.onFailure { println("  [DEC GPU-FP16 FAILED] ${it.message}") }
      runCatching {
        val decDef = benchDecoderPrec("GPU-DEFAULT", env, decGenFile, CompiledModel.GpuOptions.Precision.DEFAULT, refWarp)
        println("  DEC GPU-DEFAULT vs FP32: maxDiff=${maxAbsDiff(decFp32, decDef)} cos=${"%.6f".format(Locale.US, cosine(decFp32, decDef))}")
        saveRgbPng(decDef, File(outRoot, "speed_dec_gpu_default.png"))
      }.onFailure { println("  [DEC GPU-DEFAULT FAILED] ${it.message}") }
    } finally {
      runCatching { env.close() }
    }
  }

  private fun benchWarpFlags(
    label: String,
    env: Environment,
    file: File,
    threads: Int,
    flags: Int,
    fS: FloatArray,
    xD: FloatArray,
    xS: FloatArray,
    featFloats: Int,
  ): FloatArray {
    val opts = CompiledModel.Options(Accelerator.CPU).apply {
      cpuOptions = CompiledModel.CpuOptions(numThreads = threads, xnnPackFlags = flags)
    }
    val tLoad0 = System.currentTimeMillis()
    CompiledModel.create(file.absolutePath, opts, env).use { model ->
      val loadMs = System.currentTimeMillis() - tLoad0
      val ins = (0..2).map { model.createInputBuffer("args_$it", "serving_default") }
      val out = model.createOutputBuffer("output_0", "serving_default")
      try {
        val inMap = ins.indices.associate { "args_$it" to ins[it] }
        val outMap = mapOf("output_0" to out)
        ins[0].writeFloat(fS)
        ins[1].writeFloat(xD)
        ins[2].writeFloat(xS)
        model.run(inMap, outMap, "serving_default")
        val times = LongArray(3)
        var last = FloatArray(0)
        for (i in 0 until 3) {
          val t0 = System.currentTimeMillis()
          ins[1].writeFloat(xD)
          model.run(inMap, outMap, "serving_default")
          last = out.readFloat()
          times[i] = System.currentTimeMillis() - t0
        }
        val finite = last.all { it.isFinite() }
        println("[WARP $label] load=${loadMs}ms runs=${times.joinToString()}ms finite=$finite rms=${"%.4f".format(Locale.US, rms(last))}")
        check(last.size == featFloats && finite) { "Invalid warp output" }
        return last
      } finally {
        ins.forEach { runCatching { it.close() } }
        runCatching { out.close() }
      }
    }
  }

  private fun benchDecoderPrec(
    label: String,
    env: Environment,
    file: File,
    prec: CompiledModel.GpuOptions.Precision,
    feat: FloatArray,
  ): FloatArray {
    val opts = CompiledModel.Options(Accelerator.GPU).apply {
      gpuOptions = CompiledModel.GpuOptions(precision = prec)
    }
    val tLoad0 = System.currentTimeMillis()
    CompiledModel.create(file.absolutePath, opts, env).use { model ->
      val loadMs = System.currentTimeMillis() - tLoad0
      val inBuf = model.createInputBuffer("args_0", "serving_default")
      val outBuf = model.createOutputBuffer("output_0", "serving_default")
      try {
        val inMap = mapOf("args_0" to inBuf)
        val outMap = mapOf("output_0" to outBuf)
        inBuf.writeFloat(feat)
        model.run(inMap, outMap, "serving_default")
        val times = LongArray(3)
        var last = FloatArray(0)
        for (i in 0 until 3) {
          val t0 = System.currentTimeMillis()
          inBuf.writeFloat(feat)
          model.run(inMap, outMap, "serving_default")
          last = outBuf.readFloat()
          times[i] = System.currentTimeMillis() - t0
        }
        val finite = last.all { it.isFinite() }
        println("[DEC $label] load=${loadMs}ms runs=${times.joinToString()}ms finite=$finite rms=${"%.4f".format(Locale.US, rms(last))}")
        return last
      } finally {
        runCatching { inBuf.close() }
        runCatching { outBuf.close() }
      }
    }
  }

  private fun runBenchFastWarp(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
    apkPath: String,
  ) {
    val dittoDir = File(modelsRoot, "ditto-talkinghead-litert")
    val fastDir = File(modelsRoot, "test_fast")
    val avatarDir = File(clonesRoot, "avatar")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val fS = readFloatFile(File(avatarDir, "f_ref.bin"), 512 * 64 * 64)
    val condFrame = readFloatFile(File(avatarDir, "m_ref.bin"), DittoHostMath.MOTION_DIM)
    val cRef = readFloatFile(File(avatarDir, "c_ref.bin"), 2 * DittoHostMath.KP_FLOATS)
    val kpCanonical = cRef.copyOfRange(DittoHostMath.KP_FLOATS, 2 * DittoHostMath.KP_FLOATS)
    val src = DittoHostMath.makeSource(condFrame, kpCanonical)
    val xD = src.xS.copyOf().also { it[1] += 0.02f }
    val decFile = File(dittoDir, "decoder_stitch.tflite")
    val featFloats = 256 * 64 * 64
    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      val refFeat = benchWarpFlags("FP32-6t", env, File(dittoDir, "warp_network_2d_sliced.tflite"), 6, 0x23, fS, xD, src.xS, featFloats)
      val refImg = benchDecoderPrec("DEC-REF", env, decFile, CompiledModel.GpuOptions.Precision.FP32, refFeat)
      saveRgbPng(refImg, File(outRoot, "fast_ref.png"))

      for (name in listOf("warp_network_dyn_wi8.tflite", "warp_network_wo_wi8.tflite")) {
        val f = File(fastDir, name)
        if (!f.isFile) continue
        for (threads in listOf(4, 6, 8)) {
          val feat = benchWarpFlags("$name-${threads}t", env, f, threads, 0x23, fS, xD, src.xS, featFloats)
          println("  feat vs FP32: maxDiff=${maxAbsDiff(refFeat, feat)} cos=${"%.6f".format(Locale.US, cosine(refFeat, feat))}")
          if (threads == 6) {
            val img = benchDecoderPrec("DEC-$name", env, decFile, CompiledModel.GpuOptions.Precision.FP32, feat)
            println("  IMG vs FP32: maxDiff=${maxAbsDiff(refImg, img)} cos=${"%.6f".format(Locale.US, cosine(refImg, img))}")
            saveRgbPng(img, File(outRoot, "fast_${name.removeSuffix(".tflite")}.png"))
          }
        }
      }
    } finally {
      runCatching { env.close() }
    }
  }

  private fun runBenchPipe(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
    apkPath: String,
  ) {
    val dittoDir = File(modelsRoot, "ditto-talkinghead-litert")
    val avatarDir = File(clonesRoot, "avatar")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val fS = readFloatFile(File(avatarDir, "f_ref.bin"), 512 * 64 * 64)
    val condFrame = readFloatFile(File(avatarDir, "m_ref.bin"), DittoHostMath.MOTION_DIM)
    val cRef = readFloatFile(File(avatarDir, "c_ref.bin"), 2 * DittoHostMath.KP_FLOATS)
    val kpCanonical = cRef.copyOfRange(DittoHostMath.KP_FLOATS, 2 * DittoHostMath.KP_FLOATS)
    val src = DittoHostMath.makeSource(condFrame, kpCanonical)
    val warpFile = File(dittoDir, "warp_network_2d_sliced.tflite")
    val decFile = File(dittoDir, "decoder_stitch.tflite")
    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      for ((workers, threads) in listOf(2 to 4, 3 to 2, 4 to 2)) {
        val nFrames = 12
        val t0 = System.currentTimeMillis()
        val results = arrayOfNulls<FloatArray>(nFrames)
        val queue = java.util.concurrent.ArrayBlockingQueue<Pair<Int, FloatArray>>(workers * 2)
        val nextIdx = java.util.concurrent.atomic.AtomicInteger(0)
        val err = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val decOpts = CompiledModel.Options(Accelerator.GPU).apply {
          gpuOptions = CompiledModel.GpuOptions(precision = CompiledModel.GpuOptions.Precision.FP32)
        }
        val tLoad0 = System.currentTimeMillis()
        CompiledModel.create(decFile.absolutePath, decOpts, env).use { decModel ->
          val dIn = decModel.createInputBuffer("args_0", "serving_default")
          val dOut = decModel.createOutputBuffer("output_0", "serving_default")
          val dInMap = mapOf("args_0" to dIn)
          val dOutMap = mapOf("output_0" to dOut)
          val workerThreads = (0 until workers).map { w ->
            Thread(
              {
                try {
                  val wOpts = CompiledModel.Options(Accelerator.CPU).apply {
                    cpuOptions = CompiledModel.CpuOptions(numThreads = threads, xnnPackFlags = 0x23)
                  }
                  CompiledModel.create(warpFile.absolutePath, wOpts, env).use { wModel ->
                    val wIns = (0..2).map { wModel.createInputBuffer("args_$it", "serving_default") }
                    val wOut = wModel.createOutputBuffer("output_0", "serving_default")
                    val wInMap = wIns.indices.associate { "args_$it" to wIns[it] }
                    val wOutMap = mapOf("output_0" to wOut)
                    try {
                      wIns[0].writeFloat(fS)
                      wIns[2].writeFloat(src.xS)
                      while (err.get() == null) {
                        val idx = nextIdx.getAndIncrement()
                        if (idx >= nFrames) break
                        val xD = src.xS.copyOf().also { it[1] += 0.005f * idx }
                        wIns[1].writeFloat(xD)
                        wModel.run(wInMap, wOutMap, "serving_default")
                        queue.put(idx to wOut.readFloat())
                      }
                    } finally {
                      wIns.forEach { runCatching { it.close() } }
                      runCatching { wOut.close() }
                    }
                  }
                } catch (t: Throwable) {
                  err.compareAndSet(null, t)
                }
              },
              "warp-w$w",
            ).apply { start() }
          }
          val tRun0 = System.currentTimeMillis()
          try {
            var done = 0
            while (done < nFrames && err.get() == null) {
              val item = queue.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
              dIn.writeFloat(item.second)
              decModel.run(dInMap, dOutMap, "serving_default")
              results[item.first] = dOut.readFloat()
              done++
            }
          } finally {
            workerThreads.forEach { it.join() }
            runCatching { dIn.close() }
            runCatching { dOut.close() }
          }
          err.get()?.let { throw it }
          val totalMs = System.currentTimeMillis() - t0
          val runMs = System.currentTimeMillis() - tRun0
          val msPerFrame = runMs.toDouble() / nFrames
          val okCount = results.count { it != null && it.all { v -> v.isFinite() } }
          println("[PIPE ${workers}w x ${threads}t + GPU-FP32] ok=$okCount/$nFrames load=${tRun0 - tLoad0}ms run=${runMs}ms (${"%.0f".format(Locale.US, msPerFrame)} ms/frame, ${"%.2f".format(Locale.US, 1000.0 / msPerFrame)} fps) total=${totalMs}ms")
        }
      }
    } finally {
      runCatching { env.close() }
    }
  }

  private fun benchWarp(
    label: String,
    env: Environment,
    file: File,
    accel: Accelerator,
    threads: Int,
    fS: FloatArray,
    xD: FloatArray,
    xS: FloatArray,
    featFloats: Int,
  ): FloatArray {
    val opts = CompiledModel.Options(accel).apply {
      if (accel == Accelerator.GPU) {
        gpuOptions = CompiledModel.GpuOptions(precision = CompiledModel.GpuOptions.Precision.FP32)
      } else {
        cpuOptions = CompiledModel.CpuOptions(numThreads = threads, xnnPackFlags = 0x23)
      }
    }
    val tLoad0 = System.currentTimeMillis()
    CompiledModel.create(file.absolutePath, opts, env).use { model ->
      val loadMs = System.currentTimeMillis() - tLoad0
      val ins = (0..2).map { model.createInputBuffer("args_$it", "serving_default") }
      val out = model.createOutputBuffer("output_0", "serving_default")
      try {
        val inMap = ins.indices.associate { "args_$it" to ins[it] }
        val outMap = mapOf("output_0" to out)
        ins[0].writeFloat(fS)
        ins[1].writeFloat(xD)
        ins[2].writeFloat(xS)
        // warmup
        model.run(inMap, outMap, "serving_default")
        val times = LongArray(3)
        var last = FloatArray(0)
        for (i in 0 until 3) {
          val t0 = System.currentTimeMillis()
          ins[1].writeFloat(xD)
          model.run(inMap, outMap, "serving_default")
          last = out.readFloat()
          times[i] = System.currentTimeMillis() - t0
        }
        val finite = last.all { it.isFinite() }
        println("[WARP $label] load=${loadMs}ms runs=${times.joinToString()}ms size=${last.size} finite=$finite rms=${"%.4f".format(Locale.US, rms(last))}")
        check(last.size == featFloats && finite) { "Invalid warp output" }
        return last
      } finally {
        ins.forEach { runCatching { it.close() } }
        runCatching { out.close() }
      }
    }
  }

  private fun benchDecoder(
    label: String,
    env: Environment,
    file: File,
    accel: Accelerator,
    feat: FloatArray,
  ): FloatArray {
    val opts = CompiledModel.Options(accel).apply {
      if (accel == Accelerator.GPU) {
        gpuOptions = CompiledModel.GpuOptions(precision = CompiledModel.GpuOptions.Precision.FP32)
      } else {
        cpuOptions = CompiledModel.CpuOptions(numThreads = 4, xnnPackFlags = 0x23)
      }
    }
    val tLoad0 = System.currentTimeMillis()
    CompiledModel.create(file.absolutePath, opts, env).use { model ->
      val loadMs = System.currentTimeMillis() - tLoad0
      val inBuf = model.createInputBuffer("args_0", "serving_default")
      val outBuf = model.createOutputBuffer("output_0", "serving_default")
      try {
        val inMap = mapOf("args_0" to inBuf)
        val outMap = mapOf("output_0" to outBuf)
        inBuf.writeFloat(feat)
        model.run(inMap, outMap, "serving_default")
        val times = LongArray(3)
        var last = FloatArray(0)
        for (i in 0 until 3) {
          val t0 = System.currentTimeMillis()
          inBuf.writeFloat(feat)
          model.run(inMap, outMap, "serving_default")
          last = outBuf.readFloat()
          times[i] = System.currentTimeMillis() - t0
        }
        val finite = last.all { it.isFinite() }
        println("[DEC $label] load=${loadMs}ms runs=${times.joinToString()}ms size=${last.size} finite=$finite rms=${"%.4f".format(Locale.US, rms(last))}")
        return last
      } finally {
        runCatching { inBuf.close() }
        runCatching { outBuf.close() }
      }
    }
  }

  private data class ToastBeatSpec(
    val headline: String,
    val narration: String,
    val ttsText: String = narration,
  )

  private val BUTTERED_TOAST_BEATS = listOf(
    ToastBeatSpec(
      headline = "Five-Second Rule Fails",
      narration = "Buttered toast falls down. Carpet lint sticks to the jam. Five-second rule fails.",
      ttsText = "Buttered toast falls down. Carpet lint sticks to the jam. Five-second rule fails.",
    ),
    ToastBeatSpec(
      headline = "Kitchen Floor Breaking News",
      narration = "Good evening. I'm at the desk with breaking developments from a kitchen floor just moments ago, where an unattended slice of sourdough slipped past the counter's edge at roughly 8:14 PM.",
      ttsText = "Good evening. I'm at the desk with breaking developments from a kitchen floor just moments ago, where an unattended slice of sourdough slipped past the counter's edge at roughly eight fourteen P M.",
    ),
    ToastBeatSpec(
      headline = "Forensic Rug Examination",
      narration = "Initial projections from hungry bystanders gave the breakfast item a fifty-fifty chance of landing crust-side down. Those hopes ended upon impact. Forensic examination of the rug confirms full raspberry-preserve contact with high-pile synthetic fibers, along with trace amounts of Tuesday's vacuum debris.",
      ttsText = "Initial projections from hungry bystanders gave the breakfast item a fifty-fifty chance of landing crust-side down. Those hopes ended upon impact. Forensic examination of the rug confirms full raspberry preserve contact with high-pile synthetic fibers, along with trace amounts of Tuesday's vacuum debris.",
    ),
    ToastBeatSpec(
      headline = "Five-Second Statute Overruled",
      narration = "Household leadership briefly invoked the informal five-second statute in an attempt to salvage the meal. Independent observers on the scene, however, immediately overruled the claim, citing visible stray hairs already embedded in the butter layer at the two-second mark.",
      ttsText = "Household leadership briefly invoked the informal five-second statute in an attempt to salvage the meal. Independent observers on the scene, however, immediately overruled the claim, citing visible stray hairs already embedded in the butter layer at the two-second mark.",
    ),
    ToastBeatSpec(
      headline = "Toast Declared Total Loss",
      narration = "The toast has been declared a total loss and transferred to the compost bin. We will bring you updates from the toaster as the second slice goes down.",
      ttsText = "The toast has been declared a total loss and transferred to the compost bin. We will bring you updates from the toaster as the second slice goes down.",
    ),
  )

  private fun runSynthToastAudio(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
  ) {
    val mingDir = File(modelsRoot, "audio-tts-ming")
    val mingMtDir = File(modelsRoot, "audio-tts-ming-mt6991")
    val voiceDir = File(clonesRoot, "voice")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val refWavFile = listOf(
      File(voiceDir, "ryan_uploaded_44k.wav"),
      File(voiceDir, "ryan_real_ref_44k.wav"),
    ).firstOrNull { it.isFile && it.length() > 44L }
      ?: error("Missing Ryan reference voice WAV in $voiceDir")
    val exactPrompt = "Hi, I'm recording my studio voice sample for AI Clip Studio. Clear pacing and steady breath capture my natural tone cleanly."
    val rawDecoded = PcmAudioResampler.parsePcm16MonoWav(refWavFile)
    val conditionedRef = MingVoiceEncoder.prepareReferenceWaveform(rawDecoded.samples, rawDecoded.sampleRateHz)
    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      val refEmb = MingVoiceEncoder.speakerEmbedding(env, mingDir, conditionedRef)
      val voiceBin = File(outRoot, "ryan_toast_voice.bin")
      val voiceTxt = File(outRoot, "ryan_toast_voice.txt")
      if (!voiceBin.isFile || !voiceTxt.isFile) {
        MingVoiceEncoder.encode(env, mingDir, conditionedRef, exactPrompt, voiceBin, voiceTxt, null)
      }
      val ryanVoice = VoiceFile.load(voiceBin, voiceTxt)
      val acc = Accelerators.fromSharedEnvironment(env, xnnPackCacheDir = null, gpuCacheDir = null, npuAvailable = true)
      val ming = MingEngine(
        dir = mingDir,
        placement = Placement.parse(Placement.GPU_D16),
        shareConstants = true,
        acc = acc,
        decoderThread = false,
        decoderGate = false,
        graphFactory = { role, baseFile, roleBackend ->
          val mtName = baseFile.name.removeSuffix(".tflite") + "_MediaTek_MT6991.tflite"
          val mtFile = File(mingMtDir, mtName).takeIf { it.isFile }
          if (mtFile != null) Graph(acc, mtFile, Backend.NPU, Graph.signaturesOf(role), shareConstants = true)
          else Graph(acc, baseFile, roleBackend, Graph.signaturesOf(role), shareConstants = true)
        },
      )
      try {
        val beatPcms = ArrayList<FloatArray>()
        val beatStartFrames = IntArray(BUTTERED_TOAST_BEATS.size)
        val beatEndFrames = IntArray(BUTTERED_TOAST_BEATS.size)
        for ((idx, beat) in BUTTERED_TOAST_BEATS.withIndex()) {
          val existing = File(outRoot, "beat_${idx + 1}.wav")
          // Reuse already ear-verified beats 1, 2, 3, and 5 if present; re-synthesize beat 4 with fixed TextFrontend
          val finalBeat = if (idx != 3 && existing.isFile && existing.length() > 10_000L) {
            val loaded = PcmAudioResampler.parsePcm16MonoWav(existing).samples
            val mastered = masterBroadcastSpeech(loaded, HostMath.SAMPLE_RATE)
            PcmAudioResampler.writePcm16MonoWav(existing, HostMath.SAMPLE_RATE, mastered)
            val clip = if (mastered.size > MingVoiceEncoder.MAX_SAMPLES) mastered.copyOf(MingVoiceEncoder.MAX_SAMPLES) else mastered
            val sim = cosine(MingVoiceEncoder.speakerEmbedding(env, mingDir, clip), refEmb)
            println("  [BEAT ${idx + 1} REUSED+MASTERED] dur=${"%.2f".format(Locale.US, mastered.size / 44100.0)}s rms=${"%.4f".format(Locale.US, rms(mastered))} spkSimToRyan=${"%.4f".format(Locale.US, sim)}")
            mastered
          } else {
            val seed = HostMath.DEFAULT_SEED + idx * 29L + 7L
            val t0 = System.currentTimeMillis()
            val raw = ming.synthesizeToPcm(text = beat.ttsText, languageId = "en", ip = null, seed = seed, voice = ryanVoice)
            val mastered = masterBroadcastSpeech(raw, HostMath.SAMPLE_RATE)
            PcmAudioResampler.writePcm16MonoWav(existing, HostMath.SAMPLE_RATE, mastered)
            val clip = if (mastered.size > MingVoiceEncoder.MAX_SAMPLES) mastered.copyOf(MingVoiceEncoder.MAX_SAMPLES) else mastered
            val sim = cosine(MingVoiceEncoder.speakerEmbedding(env, mingDir, clip), refEmb)
            println("  [BEAT ${idx + 1} SYNTH+MASTERED] ${System.currentTimeMillis() - t0}ms seed=$seed dur=${"%.2f".format(Locale.US, mastered.size / 44100.0)}s rms=${"%.4f".format(Locale.US, rms(mastered))} spkSimToRyan=${"%.4f".format(Locale.US, sim)}")
            mastered
          }
          beatPcms += finalBeat
        }
        val pauseSizes = intArrayOf(
          (HostMath.SAMPLE_RATE * 0.42).toInt(),
          (HostMath.SAMPLE_RATE * 0.30).toInt(),
          (HostMath.SAMPLE_RATE * 0.30).toInt(),
          (HostMath.SAMPLE_RATE * 0.24).toInt(),
        )
        val totalSamples = beatPcms.sumOf { it.size } + pauseSizes.take((beatPcms.size - 1).coerceAtLeast(0)).sum()
        val fullPcm = FloatArray(totalSamples)
        var cursor = 0
        for ((idx, b) in beatPcms.withIndex()) {
          beatStartFrames[idx] = ((cursor.toDouble() / HostMath.SAMPLE_RATE) * DittoHostMath.FPS).toInt()
          System.arraycopy(b, 0, fullPcm, cursor, b.size)
          cursor += b.size
          beatEndFrames[idx] = ((cursor.toDouble() / HostMath.SAMPLE_RATE) * DittoHostMath.FPS).toInt()
          if (idx < beatPcms.lastIndex) cursor += pauseSizes[idx]
        }
        PcmAudioResampler.writePcm16MonoWav(File(outRoot, "full_narration_44k.wav"), HostMath.SAMPLE_RATE, fullPcm)
        File(outRoot, "beat_frames.txt").writeText(
          beatStartFrames.indices.joinToString("\n") { i -> "${beatStartFrames[i]},${beatEndFrames[i]}" },
        )
        println("SAVED full_narration_44k.wav (${"%.2f".format(Locale.US, fullPcm.size / 44100.0)}s, ${(fullPcm.size.toDouble() / 44100.0 * 25.0).toInt()} frames)")
      } finally {
        runCatching { ming.close() }
      }
    } finally {
      runCatching { env.close() }
    }
  }

  private fun runRenderToastVideo(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
    apkPath: String,
  ) {
    val totalT0 = System.currentTimeMillis()
    val dittoDir = File(modelsRoot, "ditto-talkinghead-litert")
    val avatarDir = File(clonesRoot, "avatar")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val framesDir = File(outRoot, "frames").apply { mkdirs() }
    val report = StringBuilder()
    fun log(msg: String) {
      println(msg)
      report.append(msg).append('\n')
    }
    val fullPcm = PcmAudioResampler.parsePcm16MonoWav(File(outRoot, "full_narration_44k.wav")).samples
    val fullAudioSec = fullPcm.size.toDouble() / HostMath.SAMPLE_RATE
    val frameBounds = File(outRoot, "beat_frames.txt").readLines().filter { it.isNotBlank() }.map {
      val p = it.split(",")
      p[0].toInt() to p[1].toInt()
    }
    val beatStartFrames = frameBounds.map { it.first }.toIntArray()
    val beatEndFrames = frameBounds.map { it.second }.toIntArray()

    val consts = ZipFile(apkPath).use { zip ->
      val blobEntry = zip.getEntry("assets/${DittoConsts.ASSET_BLOB}") ?: error("Missing ${DittoConsts.ASSET_BLOB}")
      val manifestEntry = zip.getEntry("assets/${DittoConsts.ASSET_MANIFEST}") ?: error("Missing ${DittoConsts.ASSET_MANIFEST}")
      zip.getInputStream(blobEntry).use { blob ->
        zip.getInputStream(manifestEntry).use { manifest -> DittoConsts.load(blob, manifest) }
      }
    }
    val fS = readFloatFile(File(avatarDir, "f_ref.bin"), 512 * 64 * 64)
    val condFrame = readFloatFile(File(avatarDir, "m_ref.bin"), DittoHostMath.MOTION_DIM)
    val cRef = readFloatFile(File(avatarDir, "c_ref.bin"), 2 * DittoHostMath.KP_FLOATS)
    val kpCanonical = cRef.copyOfRange(DittoHostMath.KP_FLOATS, 2 * DittoHostMath.KP_FLOATS)
    val src = DittoHostMath.makeSource(condFrame, kpCanonical)
    val scaleRatio = DittoHostMath.scaleRatio(consts, src)

    val pcm16k = DittoHostMath.resampleSinc(fullPcm, HostMath.SAMPLE_RATE)
    val numFrames = DittoHostMath.numVideoFrames(pcm16k.size)
    log("STAGE 3 [DITTO TALKING HEAD] rendering $numFrames frames (${"%.2f".format(Locale.US, numFrames / 25.0)}s @ 25fps)")

    val env = createSocEnv(rawLibDir, cacheRoot)
    try {
      // S3: HuBERT CPU
      val tHub = System.currentTimeMillis()
      val hubertFile = File(dittoDir, "hubert_streaming.tflite")
      val audFeat = runCompiledModelSingle(env, hubertFile, Accelerator.CPU, 4) { model ->
        val inBuf = model.createInputBuffer("args_0", "serving_default")
        val outBuf = model.createOutputBuffer("output_0", "serving_default")
        val inMap = mapOf("args_0" to inBuf)
        val outMap = mapOf("output_0" to outBuf)
        try {
          DittoHostMath.hubertFeatures(pcm16k, numFrames) { chunk ->
            inBuf.writeFloat(chunk)
            model.run(inMap, outMap, "serving_default")
            outBuf.readFloat()
          }
        } finally {
          runCatching { inBuf.close() }
          runCatching { outBuf.close() }
        }
      }
      val condAll = DittoHostMath.buildCond(audFeat, consts)
      log("  HuBERT audio features done in ${System.currentTimeMillis() - tHub}ms")

      // S5: LMDM 50 DDIM steps (full upstream reference fidelity!)
      val tLmdm = System.currentTimeMillis()
      val rng = Random(42L)
      val samplingSteps = 50
      val schedule = DittoHostMath.ddimSchedule(samplingSteps)
      val windowSize = DittoHostMath.SEQ_FRAMES * DittoHostMath.MOTION_DIM
      val lmdmFile = File(dittoDir, "lmdm_step.tflite")
      val a2m = runCompiledModelSingle(env, lmdmFile, Accelerator.CPU, 6) { model ->
        val ins = (0..3).map { model.createInputBuffer("args_$it", "serving_default") }
        val outs = (0..1).map { model.createOutputBuffer("output_$it", "serving_default") }
        val inMap = ins.indices.associate { "args_$it" to ins[it] }
        val outMap = outs.indices.associate { "output_$it" to outs[it] }
        val tBuf = FloatArray(1)
        try {
          DittoHostMath.audio2MotionOffline(
            condAll = condAll,
            lmdm = { x, cf, cond, t ->
              tBuf[0] = t
              ins[0].writeFloat(x)
              ins[1].writeFloat(cf)
              ins[2].writeFloat(cond)
              ins[3].writeFloat(tBuf)
              model.run(inMap, outMap, "serving_default")
              LmdmPrediction(outs[0].readFloat(), outs[1].readFloat())
            },
            consts = consts,
            schedule = schedule,
            noise = { FloatArray(windowSize) { rng.nextGaussian().toFloat() } },
          )
        } finally {
          ins.forEach { runCatching { it.close() } }
          outs.forEach { runCatching { it.close() } }
        }
      }
      val motion = DittoHostMath.clipMotion(a2m.motion, consts)
      val blink = DittoHostMath.blinkSchedule(numFrames, consts.blinkLen) {
        DittoHostMath.BLINK_OPEN_MIN + rng.nextInt(DittoHostMath.BLINK_OPEN_MAX - DittoHostMath.BLINK_OPEN_MIN + 1)
      }
      val d0 = DittoHostMath.splitMotion(motion, 0)
      log("  LMDM motion planning (${a2m.windows} windows, $samplingSteps DDIM steps) done in ${System.currentTimeMillis() - tLmdm}ms")

      // S7 + S8: 2-thread pipelined CPU-6t INT8 Warp || Mali GPU-FP32 Decoder -> lossless PNG frames
      val fastWarpFile = File(modelsRoot, "test_fast/warp_network_dyn_wi8.tflite")
      val warpFile = if (fastWarpFile.isFile) fastWarpFile else File(dittoDir, "warp_network_2d_sliced.tflite")
      val decFile = File(dittoDir, "decoder_stitch.tflite")
      log("  Drawing $numFrames lossless PNG frames pipelined: warp=CPU-6t(${warpFile.name}) || decoder=GPU-FP32(${decFile.name})")

      val tDraw = System.currentTimeMillis()
      val size = DittoHostMath.NET_SIZE
      val frameFiles = Array<File?>(numFrames) { null }
      val featQueue = java.util.concurrent.ArrayBlockingQueue<Pair<Int, FloatArray>>(3)
      val ioQueue = java.util.concurrent.ArrayBlockingQueue<Pair<Int, FloatArray>>(3)
      val endSentinel = -1 to FloatArray(0)
      val pipeErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)

      val warpThread = Thread(
        {
          try {
            runCompiledModelSingle(env, warpFile, Accelerator.CPU, 6) { warpModel ->
              val wIns = (0..2).map { warpModel.createInputBuffer("args_$it", "serving_default") }
              val wOut = warpModel.createOutputBuffer("output_0", "serving_default")
              val wInMap = wIns.indices.associate { "args_$it" to wIns[it] }
              val wOutMap = mapOf("output_0" to wOut)
              try {
                wIns[0].writeFloat(fS)
                wIns[2].writeFloat(src.xS)
                for (i in 0 until numFrames) {
                  if (pipeErr.get() != null) break
                  val row = blink[i % blink.size]
                  val deltaEye = consts.deltaEyeArr.copyOfRange(row * DittoHostMath.KP_FLOATS, (row + 1) * DittoHostMath.KP_FLOATS)
                  val xD = DittoHostMath.driveFrame(src, DittoHostMath.splitMotion(motion, i), d0, deltaEye, scaleRatio)
                  wIns[1].writeFloat(xD)
                  warpModel.run(wInMap, wOutMap, "serving_default")
                  featQueue.put(i to wOut.readFloat())
                }
              } finally {
                wIns.forEach { runCatching { it.close() } }
                runCatching { wOut.close() }
              }
            }
          } catch (t: Throwable) {
            pipeErr.compareAndSet(null, t)
          } finally {
            runCatching { featQueue.put(endSentinel) }
          }
        },
        "ditto-warp-cpu",
      )

      val ioThread = Thread(
        {
          val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
          try {
            while (pipeErr.get() == null) {
              val item = ioQueue.take()
              if (item.first < 0) break
              val argb = DittoHostMath.renderToArgb(item.second, size, size)
              bmp.setPixels(argb, 0, size, 0, 0, size, size)
              val frameFile = File(framesDir, String.format(Locale.US, "%05d.png", item.first))
              FileOutputStream(frameFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
              frameFiles[item.first] = frameFile
            }
          } catch (t: Throwable) {
            pipeErr.compareAndSet(null, t)
          } finally {
            bmp.recycle()
          }
        },
        "ditto-png-io",
      )

      runCompiledModelSingle(env, decFile, Accelerator.GPU, 4) { decModel ->
        val dIn = decModel.createInputBuffer("args_0", "serving_default")
        val dOut = decModel.createOutputBuffer("output_0", "serving_default")
        val dInMap = mapOf("args_0" to dIn)
        val dOutMap = mapOf("output_0" to dOut)
        warpThread.start()
        ioThread.start()
        try {
          var done = 0
          while (pipeErr.get() == null) {
            val item = featQueue.take()
            if (item.first < 0) break
            dIn.writeFloat(item.second)
            decModel.run(dInMap, dOutMap, "serving_default")
            ioQueue.put(item.first to dOut.readFloat())
            done++
            if (done % 25 == 0 || done == numFrames) {
              val elapsedSec = (System.currentTimeMillis() - tDraw) / 1000.0
              val fpsNow = done / elapsedSec.coerceAtLeast(0.01)
              val etaSec = ((numFrames - done) / fpsNow.coerceAtLeast(0.01)).toInt()
              log("    rendered $done/$numFrames frames (${"%.1f".format(Locale.US, elapsedSec)}s, ${"%.2f".format(Locale.US, fpsNow)} fps, ETA ${etaSec}s)")
            }
          }
        } finally {
          runCatching { ioQueue.put(endSentinel) }
          warpThread.join()
          ioThread.join()
          runCatching { dIn.close() }
          runCatching { dOut.close() }
        }
      }
      pipeErr.get()?.let { throw it }
      val orderedFrameFiles = frameFiles.mapIndexed { idx, f -> checkNotNull(f) { "Missing frame $idx" } }

      val mp4File = File(outRoot, "buttered_toast_talking_head.mp4")
      val tEncMp4 = System.currentTimeMillis()
      encodeTalkingHeadMp4V2(
        frameFiles = orderedFrameFiles,
        beatStartFrames = beatStartFrames,
        beatEndFrames = beatEndFrames,
        pcm44k = fullPcm,
        fps = DittoHostMath.FPS,
        outMp4 = mp4File,
      )
      log("STAGE 4 [MP4 ENCODE V2] ${mp4File.name} (${mp4File.length() / 1024} KB) encoded in ${System.currentTimeMillis() - tEncMp4}ms")
      runCatching { verifyAndBuildProofSheets(mp4File, fullAudioSec, outRoot, ::log) }
        .onFailure { log("  verifyAndBuildProofSheets note: ${it.message}") }
      log("=== TOTAL VIDEO PIPELINE TIME: ${(System.currentTimeMillis() - totalT0) / 1000}s ===")
    } finally {
      runCatching { env.close() }
      File(outRoot, "toast_report.txt").writeText(report.toString())
    }
  }

  private fun runRecompositeToast(outRoot: File) {
    val framesDir = File(outRoot, "frames")
    val frameFiles = framesDir.listFiles { f -> f.isFile && (f.name.endsWith(".png") || f.name.endsWith(".jpg")) }
      ?.sortedBy { it.name }
      ?: error("No rendered frames in ${framesDir.absolutePath}")
    val fullPcm = PcmAudioResampler.parsePcm16MonoWav(File(outRoot, "full_narration_44k.wav")).samples
    val frameBounds = File(outRoot, "beat_frames.txt").readLines().filter { it.isNotBlank() }.map {
      val p = it.split(",")
      p[0].toInt() to p[1].toInt()
    }
    val mp4File = File(outRoot, "buttered_toast_talking_head_v2.mp4")
    val report = StringBuilder()
    fun log(msg: String) {
      println(msg)
      report.append(msg).append('\n')
    }
    val t0 = System.currentTimeMillis()
    encodeTalkingHeadMp4V2(
      frameFiles = frameFiles,
      beatStartFrames = frameBounds.map { it.first }.toIntArray(),
      beatEndFrames = frameBounds.map { it.second }.toIntArray(),
      pcm44k = fullPcm,
      fps = DittoHostMath.FPS,
      outMp4 = mp4File,
    )
    log("RECOMPOSITED V2 ${mp4File.name} (${mp4File.length() / 1024} KB) in ${System.currentTimeMillis() - t0}ms")
    verifyAndBuildProofSheets(mp4File, fullPcm.size.toDouble() / HostMath.SAMPLE_RATE, outRoot, ::log)
    File(outRoot, "toast_v2_report.txt").writeText(report.toString())
  }

  /**
   * On-device studio broadcast vocal mastering:
   *  - 75 Hz 1st-order high-pass filter (removes sub-bass rumble / DC offset)
   *  - Subtle +2 dB presence boost (~3.2 kHz biquad peaking EQ) for studio vocal crispness
   *  - Broadcast loudness leveling (RMS = 0.145) + soft-knee limiter (-1 dBFS) + 10 ms de-click fades
   */
  private fun masterBroadcastSpeech(samples: FloatArray, sampleRate: Int): FloatArray {
    if (samples.isEmpty()) return samples
    // 1. 75 Hz high-pass filter
    val rc = 1.0 / (2.0 * Math.PI * 75.0)
    val dt = 1.0 / sampleRate
    val alpha = (rc / (rc + dt)).toFloat()
    val hp = FloatArray(samples.size)
    var prevX = 0f
    var prevY = 0f
    for (i in samples.indices) {
      val x = samples[i]
      val y = alpha * (prevY + x - prevX)
      hp[i] = y
      prevX = x
      prevY = y
    }
    // 2. Gentle peaking presence EQ (+1.8 dB @ 3200 Hz, Q = 1.1)
    val f0 = 3200.0
    val q = 1.1
    val dbGain = 1.8
    val aAmp = Math.pow(10.0, dbGain / 40.0)
    val w0 = 2.0 * Math.PI * f0 / sampleRate
    val cosW = kotlin.math.cos(w0)
    val sinW = kotlin.math.sin(w0)
    val bwAlpha = sinW / (2.0 * q)
    val a0 = 1.0 + bwAlpha / aAmp
    val b0 = ((1.0 + bwAlpha * aAmp) / a0).toFloat()
    val b1 = ((-2.0 * cosW) / a0).toFloat()
    val b2 = ((1.0 - bwAlpha * aAmp) / a0).toFloat()
    val a1 = ((-2.0 * cosW) / a0).toFloat()
    val a2 = ((1.0 - bwAlpha / aAmp) / a0).toFloat()
    val eq = FloatArray(hp.size)
    var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f
    for (i in hp.indices) {
      val x0 = hp[i]
      val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
      eq[i] = y0
      x2 = x1; x1 = x0; y2 = y1; y1 = y0
    }
    // 3. Broadcast RMS leveling + soft-knee tanh peak limiter (-1 dBFS ~ 0.89)
    val curRms = rms(eq).coerceAtLeast(1e-5)
    val gain = (0.145 / curRms).toFloat().coerceAtMost(8.0f)
    val out = FloatArray(eq.size) { i ->
      val v = eq[i] * gain
      // Linear up to 0.78, smooth soft-knee limiting above 0.78 -> max 0.92
      val av = abs(v)
      if (av <= 0.78f) v else {
        val sign = if (v >= 0f) 1f else -1f
        sign * (0.78f + 0.14f * kotlin.math.tanh(((av - 0.78f) / 0.14f).toDouble()).toFloat())
      }
    }
    val fade = minOf((sampleRate * 0.010).toInt(), out.size / 4)
    for (i in 0 until fade) {
      val w = 0.5f * (1f - kotlin.math.cos(Math.PI * i / fade).toFloat())
      out[i] *= w
      out[out.size - 1 - i] *= w
    }
    return out
  }

  private fun runFullToast(
    rawLibDir: String,
    modelsRoot: String,
    clonesRoot: String,
    outRoot: File,
    apkPath: String,
  ) {
    val totalT0 = System.currentTimeMillis()
    val mingDir = File(modelsRoot, "audio-tts-ming")
    val mingMtDir = File(modelsRoot, "audio-tts-ming-mt6991")
    val dittoDir = File(modelsRoot, "ditto-talkinghead-litert")
    val dittoMtDir = File(modelsRoot, "ditto-talkinghead-litert-mt6991")
    val voiceDir = File(clonesRoot, "voice")
    val avatarDir = File(clonesRoot, "avatar")
    val cacheRoot = File("/data/local/tmp/clipstudio/cache").apply { mkdirs() }
    val framesDir = File(outRoot, "frames").apply { deleteRecursively(); mkdirs() }
    val report = StringBuilder()
    fun log(msg: String) {
      println(msg)
      report.append(msg).append('\n')
    }

    // Prefer Ryan's newly uploaded crisp voice clip; fall back to ryan_real_ref_44k.wav
    val refWavFile = listOf(
      File(voiceDir, "ryan_uploaded_44k.wav"),
      File(voiceDir, "ryan_real_ref_44k.wav"),
    ).firstOrNull { it.isFile && it.length() > 44L }
      ?: error("Missing Ryan reference voice WAV in $voiceDir")

    val exactPrompt = "Hi, I'm recording my studio voice sample for AI Clip Studio. Clear pacing and steady breath capture my natural tone cleanly."
    val rawDecoded = PcmAudioResampler.parsePcm16MonoWav(refWavFile)
    val conditionedRef = MingVoiceEncoder.prepareReferenceWaveform(rawDecoded.samples, rawDecoded.sampleRateHz)
    PcmAudioResampler.writePcm16MonoWav(File(outRoot, "ryan_conditioned_ref_44k.wav"), HostMath.SAMPLE_RATE, conditionedRef)
    log(
      "STAGE 1 [VOICE CLONE] source=${refWavFile.name} rawDur=${"%.2f".format(Locale.US, rawDecoded.samples.size / 44100.0)}s " +
        "rawRms=${"%.5f".format(Locale.US, rms(rawDecoded.samples))} -> " +
        "condDur=${"%.2f".format(Locale.US, conditionedRef.size / 44100.0)}s " +
        "condRms=${"%.4f".format(Locale.US, rms(conditionedRef))} " +
        "condPeak=${"%.4f".format(Locale.US, conditionedRef.maxOf { abs(it) })}",
    )

    val env = createSocEnv(rawLibDir, cacheRoot)
    val beatPcms = ArrayList<FloatArray>()
    val beatStartFrames = IntArray(BUTTERED_TOAST_BEATS.size)
    val beatEndFrames = IntArray(BUTTERED_TOAST_BEATS.size)
    var fullPcm = FloatArray(0)
    try {
      val refEmb = MingVoiceEncoder.speakerEmbedding(env, mingDir, conditionedRef)
      val voiceBin = File(outRoot, "ryan_toast_voice.bin")
      val voiceTxt = File(outRoot, "ryan_toast_voice.txt")
      val tEnc = System.currentTimeMillis()
      MingVoiceEncoder.encode(env, mingDir, conditionedRef, exactPrompt, voiceBin, voiceTxt, null)
      val ryanVoice = VoiceFile.load(voiceBin, voiceTxt)
      log("Enrolled Ryan voice clone in ${System.currentTimeMillis() - tEnc}ms (steps=${ryanVoice.steps})")

      // Stage 2: Synthesize built-in comparison + all 4 beats in Ryan's cloned voice on MT6991 NPU
      val acc = Accelerators.fromSharedEnvironment(env, xnnPackCacheDir = null, gpuCacheDir = null, npuAvailable = true)
      val placement = Placement.parse(Placement.GPU_D16)
      val tLoadMing = System.currentTimeMillis()
      val ming = MingEngine(
        dir = mingDir,
        placement = placement,
        shareConstants = true,
        acc = acc,
        decoderThread = false,
        decoderGate = false,
        graphFactory = { role, baseFile, roleBackend ->
          val mtName = baseFile.name.removeSuffix(".tflite") + "_MediaTek_MT6991.tflite"
          val mtFile = File(mingMtDir, mtName).takeIf { it.isFile }
          if (mtFile != null) {
            Graph(acc, mtFile, Backend.NPU, Graph.signaturesOf(role), shareConstants = true)
          } else {
            Graph(acc, baseFile, roleBackend, Graph.signaturesOf(role), shareConstants = true)
          }
        },
      )
      try {
        val mingBackends = ming.graphs.entries.joinToString { "${it.key}=${it.value.resolvedBackend.label}" }
        log("STAGE 2 [MING-3.0 TTS] loaded [$mingBackends] in ${System.currentTimeMillis() - tLoadMing}ms")

        // Built-in female baseline on Beat 1 for empirical speaker-identity proof
        val builtinPcm = ming.synthesizeToPcm(
          text = BUTTERED_TOAST_BEATS[0].narration,
          languageId = "en",
          ip = PromptContract.defaultVoiceForLanguage("en"),
          seed = HostMath.DEFAULT_SEED,
          voice = null,
        )
        PcmAudioResampler.writePcm16MonoWav(File(outRoot, "baseline_builtin_female.wav"), HostMath.SAMPLE_RATE, builtinPcm)
        val builtinClip = if (builtinPcm.size > MingVoiceEncoder.MAX_SAMPLES) builtinPcm.copyOf(MingVoiceEncoder.MAX_SAMPLES) else builtinPcm
        val simBuiltin = cosine(MingVoiceEncoder.speakerEmbedding(env, mingDir, builtinClip), refEmb)
        log(
          "Baseline built-in female voice: dur=${"%.2f".format(Locale.US, builtinPcm.size / 44100.0)}s " +
            "rms=${"%.4f".format(Locale.US, rms(builtinPcm))} spkSimToRyan=${"%.4f".format(Locale.US, simBuiltin)}",
        )

        // Synthesize all 4 beats in Ryan's cloned voice (with automatic seed retry if stop/energy guard fails)
        for ((idx, beat) in BUTTERED_TOAST_BEATS.withIndex()) {
          var chosenPcm: FloatArray? = null
          var chosenSim = Double.NaN
          var bestSeed = HostMath.DEFAULT_SEED + idx * 17L
          for (attempt in 0 until 3) {
            val seed = HostMath.DEFAULT_SEED + idx * 17L + attempt * 101L
            val tBeat = System.currentTimeMillis()
            val candidate = ming.synthesizeToPcm(
              text = beat.ttsText,
              languageId = "en",
              ip = null,
              seed = seed,
              voice = ryanVoice,
            )
            val candRms = rms(candidate)
            val candDur = candidate.size.toDouble() / HostMath.SAMPLE_RATE
            val candClip = if (candidate.size > MingVoiceEncoder.MAX_SAMPLES) candidate.copyOf(MingVoiceEncoder.MAX_SAMPLES) else candidate
            val candSim = if (candClip.size >= MingVoiceEncoder.MIN_SAMPLES) {
              cosine(MingVoiceEncoder.speakerEmbedding(env, mingDir, candClip), refEmb)
            } else {
              Double.NaN
            }
            log(
              "  Beat ${idx + 1} attempt ${attempt + 1} (seed=$seed): ${System.currentTimeMillis() - tBeat}ms " +
                "dur=${"%.2f".format(Locale.US, candDur)}s rms=${"%.4f".format(Locale.US, candRms)} " +
                "spkSimToRyan=${"%.4f".format(Locale.US, candSim)} (vs builtin=${"%.4f".format(Locale.US, simBuiltin)})",
            )
            if (candRms >= 0.01 && candDur >= 1.5 && (candSim.isNaN() || candSim > simBuiltin + 0.15)) {
              chosenPcm = candidate
              chosenSim = candSim
              bestSeed = seed
              break
            }
            if (chosenPcm == null || candRms > rms(chosenPcm)) {
              chosenPcm = candidate
              chosenSim = candSim
              bestSeed = seed
            }
          }
          val rawBeat = checkNotNull(chosenPcm) { "Beat ${idx + 1} produced no audio" }
          val finalBeat = levelBeatBroadcast(rawBeat, HostMath.SAMPLE_RATE)
          val wavOut = File(outRoot, "beat_${idx + 1}.wav")
          PcmAudioResampler.writePcm16MonoWav(wavOut, HostMath.SAMPLE_RATE, finalBeat)
          beatPcms += finalBeat
          log(
            "  [BEAT ${idx + 1} LOCKED] seed=$bestSeed file=${wavOut.name} " +
              "dur=${"%.2f".format(Locale.US, finalBeat.size / 44100.0)}s rms=${"%.4f".format(Locale.US, rms(finalBeat))} spkSimToRyan=${"%.4f".format(Locale.US, chosenSim)}",
          )
        }
      } finally {
        runCatching { ming.close() }
      }

      // Concatenate all 4 beats with crisp broadcast pauses (420ms after opening haiku, 320ms between paragraphs)
      val pauseSizes = intArrayOf(
        (HostMath.SAMPLE_RATE * 0.42).toInt(),
        (HostMath.SAMPLE_RATE * 0.32).toInt(),
        (HostMath.SAMPLE_RATE * 0.32).toInt(),
      )
      val totalSamples = beatPcms.sumOf { it.size } + pauseSizes.take((beatPcms.size - 1).coerceAtLeast(0)).sum()
      fullPcm = FloatArray(totalSamples)
      var cursor = 0
      for ((idx, b) in beatPcms.withIndex()) {
        beatStartFrames[idx] = ((cursor.toDouble() / HostMath.SAMPLE_RATE) * DittoHostMath.FPS).toInt()
        System.arraycopy(b, 0, fullPcm, cursor, b.size)
        cursor += b.size
        beatEndFrames[idx] = ((cursor.toDouble() / HostMath.SAMPLE_RATE) * DittoHostMath.FPS).toInt()
        if (idx < beatPcms.lastIndex) cursor += pauseSizes[idx]
      }
      val fullWavFile = File(outRoot, "full_narration_44k.wav")
      PcmAudioResampler.writePcm16MonoWav(fullWavFile, HostMath.SAMPLE_RATE, fullPcm)
      val fullAudioSec = fullPcm.size.toDouble() / HostMath.SAMPLE_RATE
      log("Full narration WAV: ${fullWavFile.name} (${"%.2f".format(Locale.US, fullAudioSec)}s)")

      // Stage 3: Ditto TalkingHead 25fps rendering (ONE shared Environment!)
      val consts = ZipFile(apkPath).use { zip ->
        val blobEntry = zip.getEntry("assets/${DittoConsts.ASSET_BLOB}") ?: error("Missing ${DittoConsts.ASSET_BLOB}")
        val manifestEntry = zip.getEntry("assets/${DittoConsts.ASSET_MANIFEST}") ?: error("Missing ${DittoConsts.ASSET_MANIFEST}")
        zip.getInputStream(blobEntry).use { blob ->
          zip.getInputStream(manifestEntry).use { manifest -> DittoConsts.load(blob, manifest) }
        }
      }
      val fS = readFloatFile(File(avatarDir, "f_ref.bin"), 512 * 64 * 64)
      val condFrame = readFloatFile(File(avatarDir, "m_ref.bin"), DittoHostMath.MOTION_DIM)
      val cRef = readFloatFile(File(avatarDir, "c_ref.bin"), 2 * DittoHostMath.KP_FLOATS)
      val kpCanonical = cRef.copyOfRange(DittoHostMath.KP_FLOATS, 2 * DittoHostMath.KP_FLOATS)
      val src = DittoHostMath.makeSource(condFrame, kpCanonical)
      val scaleRatio = DittoHostMath.scaleRatio(consts, src)

      val pcm16k = DittoHostMath.resampleSinc(fullPcm, HostMath.SAMPLE_RATE)
      val numFrames = DittoHostMath.numVideoFrames(pcm16k.size)
      log("STAGE 3 [DITTO TALKING HEAD] rendering $numFrames frames (${"%.2f".format(Locale.US, numFrames / 25.0)}s @ 25fps)")

      // S3: HuBERT CPU
      val tHub = System.currentTimeMillis()
      val hubertFile = File(dittoDir, "hubert_streaming.tflite")
      val audFeat = runCompiledModelSingle(env, hubertFile, Accelerator.CPU, 4) { model ->
        val inBuf = model.createInputBuffer("args_0", "serving_default")
        val outBuf = model.createOutputBuffer("output_0", "serving_default")
        val inMap = mapOf("args_0" to inBuf)
        val outMap = mapOf("output_0" to outBuf)
        try {
          DittoHostMath.hubertFeatures(pcm16k, numFrames) { chunk ->
            inBuf.writeFloat(chunk)
            model.run(inMap, outMap, "serving_default")
            outBuf.readFloat()
          }
        } finally {
          runCatching { inBuf.close() }
          runCatching { outBuf.close() }
        }
      }
      val condAll = DittoHostMath.buildCond(audFeat, consts)
      log("  HuBERT audio features done in ${System.currentTimeMillis() - tHub}ms")

      // S5: LMDM motion diffusion at full upstream reference 50 DDIM steps (CPU 6t)
      val tLmdm = System.currentTimeMillis()
      val rng = Random(42L)
      val samplingSteps = 50
      val schedule = DittoHostMath.ddimSchedule(samplingSteps)
      val windowSize = DittoHostMath.SEQ_FRAMES * DittoHostMath.MOTION_DIM
      val lmdmFile = File(dittoDir, "lmdm_step.tflite")
      val a2m = runCompiledModelSingle(env, lmdmFile, Accelerator.CPU, 6) { model ->
        val ins = (0..3).map { model.createInputBuffer("args_$it", "serving_default") }
        val outs = (0..1).map { model.createOutputBuffer("output_$it", "serving_default") }
        val inMap = ins.indices.associate { "args_$it" to ins[it] }
        val outMap = outs.indices.associate { "output_$it" to outs[it] }
        val tBuf = FloatArray(1)
        try {
          DittoHostMath.audio2MotionOffline(
            condAll = condAll,
            lmdm = { x, cf, cond, t ->
              tBuf[0] = t
              ins[0].writeFloat(x)
              ins[1].writeFloat(cf)
              ins[2].writeFloat(cond)
              ins[3].writeFloat(tBuf)
              model.run(inMap, outMap, "serving_default")
              LmdmPrediction(outs[0].readFloat(), outs[1].readFloat())
            },
            consts = consts,
            schedule = schedule,
            noise = { FloatArray(windowSize) { rng.nextGaussian().toFloat() } },
          )
        } finally {
          ins.forEach { runCatching { it.close() } }
          outs.forEach { runCatching { it.close() } }
        }
      }
      val motion = DittoHostMath.clipMotion(a2m.motion, consts)
      val blink = DittoHostMath.blinkSchedule(numFrames, consts.blinkLen) {
        DittoHostMath.BLINK_OPEN_MIN + rng.nextInt(DittoHostMath.BLINK_OPEN_MAX - DittoHostMath.BLINK_OPEN_MIN + 1)
      }
      val d0 = DittoHostMath.splitMotion(motion, 0)
      log("  LMDM motion planning (${a2m.windows} windows, $samplingSteps DDIM steps) done in ${System.currentTimeMillis() - tLmdm}ms")

      // S7 + S8: 2-thread pipelined CPU-6t INT8 Warp (967ms/f, cos=0.9995) + Mali GPU-FP32 Decoder (1080ms/f, cos=1.0000, zero stripes!)
      val fastWarpFile = File(modelsRoot, "test_fast/warp_network_dyn_wi8.tflite")
      val warpFile = if (fastWarpFile.isFile) fastWarpFile else File(dittoDir, "warp_network_2d_sliced.tflite")
      val decFile = File(dittoDir, "decoder_stitch.tflite")
      log("  Drawing $numFrames lossless PNG frames pipelined: warp=CPU-6t(${warpFile.name}) || decoder=GPU-FP32(${decFile.name})")

      val tDraw = System.currentTimeMillis()
      val size = DittoHostMath.NET_SIZE
      val frameFiles = Array<File?>(numFrames) { null }
      val featQueue = java.util.concurrent.ArrayBlockingQueue<Pair<Int, FloatArray>>(3)
      val ioQueue = java.util.concurrent.ArrayBlockingQueue<Pair<Int, FloatArray>>(3)
      val endSentinel = -1 to FloatArray(0)
      val pipeErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)

      // Thread 1 (CPU-6t): Warp network producer (concurrent with GPU-FP32 decoder!)
      val warpThread = Thread(
        {
          try {
            runCompiledModelSingle(env, warpFile, Accelerator.CPU, 6) { warpModel ->
              val wIns = (0..2).map { warpModel.createInputBuffer("args_$it", "serving_default") }
              val wOut = warpModel.createOutputBuffer("output_0", "serving_default")
              val wInMap = wIns.indices.associate { "args_$it" to wIns[it] }
              val wOutMap = mapOf("output_0" to wOut)
              try {
                wIns[0].writeFloat(fS)
                wIns[2].writeFloat(src.xS)
                for (i in 0 until numFrames) {
                  if (pipeErr.get() != null) break
                  val row = blink[i % blink.size]
                  val deltaEye = consts.deltaEyeArr.copyOfRange(row * DittoHostMath.KP_FLOATS, (row + 1) * DittoHostMath.KP_FLOATS)
                  val xD = DittoHostMath.driveFrame(src, DittoHostMath.splitMotion(motion, i), d0, deltaEye, scaleRatio)
                  wIns[1].writeFloat(xD)
                  warpModel.run(wInMap, wOutMap, "serving_default")
                  featQueue.put(i to wOut.readFloat())
                }
              } finally {
                wIns.forEach { runCatching { it.close() } }
                runCatching { wOut.close() }
              }
            }
          } catch (t: Throwable) {
            pipeErr.compareAndSet(null, t)
          } finally {
            runCatching { featQueue.put(endSentinel) }
          }
        },
        "ditto-warp-cpu",
      )

      // Thread 3 (I/O): Lossless PNG writer
      val ioThread = Thread(
        {
          val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
          try {
            while (pipeErr.get() == null) {
              val item = ioQueue.take()
              if (item.first < 0) break
              val argb = DittoHostMath.renderToArgb(item.second, size, size)
              bmp.setPixels(argb, 0, size, 0, 0, size, size)
              val frameFile = File(framesDir, String.format(Locale.US, "%05d.png", item.first))
              FileOutputStream(frameFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
              frameFiles[item.first] = frameFile
            }
          } catch (t: Throwable) {
            pipeErr.compareAndSet(null, t)
          } finally {
            bmp.recycle()
          }
        },
        "ditto-png-io",
      )

      // Main Thread (GPU creator thread affinity): GPU-FP32 decoder
      runCompiledModelSingle(env, decFile, Accelerator.GPU, 4) { decModel ->
        val dIn = decModel.createInputBuffer("args_0", "serving_default")
        val dOut = decModel.createOutputBuffer("output_0", "serving_default")
        val dInMap = mapOf("args_0" to dIn)
        val dOutMap = mapOf("output_0" to dOut)
        warpThread.start()
        ioThread.start()
        try {
          var done = 0
          while (pipeErr.get() == null) {
            val item = featQueue.take()
            if (item.first < 0) break
            dIn.writeFloat(item.second)
            decModel.run(dInMap, dOutMap, "serving_default")
            val rgb = dOut.readFloat()
            ioQueue.put(item.first to rgb)
            done++
            if (done % 25 == 0 || done == numFrames) {
              val elapsedSec = (System.currentTimeMillis() - tDraw) / 1000.0
              val fpsNow = done / elapsedSec.coerceAtLeast(0.01)
              val etaSec = ((numFrames - done) / fpsNow.coerceAtLeast(0.01)).toInt()
              log("    rendered $done/$numFrames frames (${"%.1f".format(Locale.US, elapsedSec)}s, ${"%.2f".format(Locale.US, fpsNow)} fps, ETA ${etaSec}s)")
            }
          }
        } finally {
          runCatching { ioQueue.put(endSentinel) }
          warpThread.join()
          ioThread.join()
          runCatching { dIn.close() }
          runCatching { dOut.close() }
        }
      }
      pipeErr.get()?.let { throw it }
      val orderedFrameFiles = frameFiles.mapIndexed { idx, f -> checkNotNull(f) { "Missing frame $idx" } }

      // Stage 4: Composite 1080x1920 Studio Broadcast Video + 44.1kHz AAC Audio -> MP4 via MediaCodec + MediaMuxer
      val mp4File = File(outRoot, "buttered_toast_talking_head.mp4")
      val tEncMp4 = System.currentTimeMillis()
      encodeTalkingHeadMp4(
        frameFiles = orderedFrameFiles,
        beatStartFrames = beatStartFrames,
        beatEndFrames = beatEndFrames,
        pcm44k = fullPcm,
        fps = DittoHostMath.FPS,
        outMp4 = mp4File,
      )
      log("STAGE 4 [MP4 ENCODE] ${mp4File.name} (${mp4File.length() / 1024} KB) encoded in ${System.currentTimeMillis() - tEncMp4}ms")

      // Stage 5: Empirically verify finished MP4 (tracks, duration, lip-ROI motion, visual proof sheets)
      verifyAndBuildProofSheets(mp4File, fullAudioSec, outRoot, ::log)
      log("=== TOTAL PIPELINE TIME: ${(System.currentTimeMillis() - totalT0) / 1000}s ===")
    } finally {
      runCatching { env.close() }
      File(outRoot, "toast_report.txt").writeText(report.toString())
    }
  }

  private fun levelBeatBroadcast(samples: FloatArray, sampleRate: Int): FloatArray {
    if (samples.isEmpty()) return samples
    val curRms = rms(samples).coerceAtLeast(1e-5)
    val peak = samples.maxOfOrNull { abs(it) }?.coerceAtLeast(1e-5f) ?: 1f
    val targetRms = 0.135
    val gain = minOf((targetRms / curRms).toFloat(), 0.92f / peak, 8.0f)
    val out = FloatArray(samples.size) { i -> (samples[i] * gain).coerceIn(-0.98f, 0.98f) }
    val fade = minOf((sampleRate * 0.010).toInt(), out.size / 4)
    for (i in 0 until fade) {
      val w = 0.5f * (1f - kotlin.math.cos(Math.PI * i / fade).toFloat())
      out[i] *= w
      out[out.size - 1 - i] *= w
    }
    return out
  }

  private fun <T> runCompiledModelSingle(
    env: Environment,
    file: File,
    accel: Accelerator,
    cpuThreads: Int,
    block: (CompiledModel) -> T,
  ): T {
    val opts = CompiledModel.Options(accel).apply {
      if (accel == Accelerator.GPU) {
        gpuOptions = CompiledModel.GpuOptions(precision = CompiledModel.GpuOptions.Precision.FP32)
      } else {
        cpuOptions = CompiledModel.CpuOptions(numThreads = cpuThreads, xnnPackFlags = 0x23)
      }
    }
    return CompiledModel.create(file.absolutePath, opts, env).use(block)
  }

  /**
   * V2 Studio Broadcast Master compositor (100% on-device):
   *  - 10 Mbps H.264 / 192 kbps AAC with 1024-sample AAC-LC priming offset compensation
   *  - 2x Catmull-Rom bicubic + edge-aware luminance USM (0.62) + gentle low-motion background stabilization
   *  - Cinematic radial studio backlight + subtle inner portrait edge vignette
   *  - Real audio-envelope-synced word-by-word kinetic chartreuse captions (skips silent pauses!)
   *  - Real 48-bar audio-reactive RMS waveform ribbon driven directly by each frame's 40ms PCM audio
   */
  private fun encodeTalkingHeadMp4V2(
    frameFiles: List<File>,
    beatStartFrames: IntArray,
    beatEndFrames: IntArray,
    pcm44k: FloatArray,
    fps: Int,
    outMp4: File,
  ) {
    val width = 1080
    val height = 1920
    if (outMp4.exists()) outMp4.delete()

    val samplesPerFrame = HostMath.SAMPLE_RATE / fps // 1764 samples @ 44.1kHz / 25fps
    // Precompute real active-speech cumulative timeline per beat for accurate word-level caption sync
    val beatWordByFrame = HashMap<Int, IntArray>()
    for (bIdx in beatStartFrames.indices) {
      val bStart = beatStartFrames[bIdx].coerceIn(0, frameFiles.size)
      val bEnd = beatEndFrames[bIdx].coerceIn(bStart + 1, frameFiles.size)
      val beat = BUTTERED_TOAST_BEATS[bIdx.coerceIn(0, BUTTERED_TOAST_BEATS.lastIndex)]
      val words = beat.narration.split(Regex("\\s+")).filter { it.isNotBlank() }
      val wordCum = DoubleArray(words.size)
      var wSum = 0.0
      for (w in words.indices) {
        val rawW = words[w]
        val alphaLen = rawW.count { it.isLetterOrDigit() }.coerceAtLeast(2).toDouble()
        val punctPause = when {
          rawW.endsWith(".") || rawW.endsWith("!") || rawW.endsWith("?") -> 2.5
          rawW.endsWith(",") || rawW.endsWith(";") -> 1.2
          else -> 0.0
        }
        wSum += alphaLen + punctPause
        wordCum[w] = wSum
      }
      val nBeatFrames = bEnd - bStart
      val frameActivity = DoubleArray(nBeatFrames)
      var totalAct = 0.0
      for (f in 0 until nBeatFrames) {
        val s0 = ((bStart + f) * samplesPerFrame).coerceIn(0, pcm44k.size)
        val s1 = (s0 + samplesPerFrame).coerceIn(s0, pcm44k.size)
        var sq = 0.0
        for (k in s0 until s1) {
          val v = pcm44k[k].toDouble()
          sq += v * v
        }
        val fRms = if (s1 > s0) sqrt(sq / (s1 - s0)) else 0.0
        // Active speech contributes proportional weight; silent pauses contribute tiny baseline so caption holds cleanly
        val act = if (fRms >= 0.022) (0.35 + minOf(fRms * 4.0, 1.0)) else 0.05
        totalAct += act
        frameActivity[f] = totalAct
      }
      val map = IntArray(nBeatFrames) { f ->
        val progress = if (totalAct > 0.0) (frameActivity[f] / totalAct) * wSum else 0.0
        val idx = wordCum.indexOfFirst { it >= progress }.takeIf { it >= 0 } ?: (words.size - 1)
        idx.coerceIn(0, words.lastIndex)
      }
      beatWordByFrame[bIdx] = map
    }

    val muxer = MediaMuxer(outMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
      setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
      setInteger(MediaFormat.KEY_BIT_RATE, 10_000_000)
      setInteger(MediaFormat.KEY_FRAME_RATE, fps)
      setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }
    val audioFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, HostMath.SAMPLE_RATE, 1).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
      setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
    }

    val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    vCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    aCodec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    vCodec.start()
    aCodec.start()

    var vTrack = -1
    var aTrack = -1
    var muxerStarted = false
    val pendingVideo = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
    val pendingAudio = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()

    fun maybeStartMuxer() {
      if (!muxerStarted && vTrack >= 0 && aTrack >= 0) {
        muxer.start()
        muxerStarted = true
        for ((bytes, info) in pendingVideo) muxer.writeSampleData(vTrack, ByteBuffer.wrap(bytes), info)
        pendingVideo.clear()
        for ((bytes, info) in pendingAudio) muxer.writeSampleData(aTrack, ByteBuffer.wrap(bytes), info)
        pendingAudio.clear()
      }
    }

    fun drainEncoder(codec: MediaCodec, isVideo: Boolean, endOfStream: Boolean) {
      val info = MediaCodec.BufferInfo()
      while (true) {
        val outIdx = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
        when {
          outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
          outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            if (isVideo) vTrack = muxer.addTrack(codec.outputFormat) else aTrack = muxer.addTrack(codec.outputFormat)
            maybeStartMuxer()
          }
          outIdx >= 0 -> {
            val outBuf = codec.getOutputBuffer(outIdx)
            if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
              outBuf.position(info.offset)
              outBuf.limit(info.offset + info.size)
              if (muxerStarted) {
                muxer.writeSampleData(if (isVideo) vTrack else aTrack, outBuf, info)
              } else {
                val copy = ByteArray(info.size)
                outBuf.get(copy)
                val copyInfo = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                if (isVideo) pendingVideo += copy to copyInfo else pendingAudio += copy to copyInfo
              }
            }
            codec.releaseOutputBuffer(outIdx, false)
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
          }
        }
      }
    }

    val primeShiftUs = (1024L * 1_000_000L) / HostMath.SAMPLE_RATE // +23.2 ms video offset matches AAC-LC priming without clipping initial syllable
    val pcm16 = ShortArray(pcm44k.size) { i ->
      (pcm44k[i].coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    }
    var aCursor = 0
    val samplesPerChunk = 1024
    val audioChunkBytes = ByteArray(samplesPerChunk * 2)
    while (aCursor < pcm16.size) {
      val inIdx = aCodec.dequeueInputBuffer(10_000L)
      if (inIdx >= 0) {
        val inBuf = aCodec.getInputBuffer(inIdx)!!
        inBuf.clear()
        val count = minOf(samplesPerChunk, pcm16.size - aCursor, inBuf.capacity() / 2)
        val bb = ByteBuffer.wrap(audioChunkBytes, 0, count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (k in 0 until count) bb.putShort(pcm16[aCursor + k])
        inBuf.put(audioChunkBytes, 0, count * 2)
        val ptsUs = (aCursor.toLong() * 1_000_000L) / HostMath.SAMPLE_RATE
        aCodec.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
        aCursor += count
      }
      drainEncoder(aCodec, isVideo = false, endOfStream = false)
    }
    while (true) {
      val inIdx = aCodec.dequeueInputBuffer(10_000L)
      if (inIdx >= 0) {
        val ptsUs = (pcm16.size.toLong() * 1_000_000L) / HostMath.SAMPLE_RATE
        aCodec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        break
      }
      drainEncoder(aCodec, isVideo = false, endOfStream = false)
    }
    drainEncoder(aCodec, isVideo = false, endOfStream = true)

    val canvasBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(canvasBmp)
    val argbBuf = IntArray(width * height)
    val bgPaint = Paint().apply {
      shader = LinearGradient(
        0f, 0f, 0f, height.toFloat(),
        intArrayOf(Color.parseColor("#090B0D"), Color.parseColor("#11161B"), Color.parseColor("#07090B")),
        floatArrayOf(0f, 0.52f, 1f),
        Shader.TileMode.CLAMP,
      )
    }
    val portraitSide = 920f
    val portraitLeft = (width - portraitSide) / 2f
    val portraitTop = 196f
    val portraitRect = RectF(portraitLeft, portraitTop, portraitLeft + portraitSide, portraitTop + portraitSide)
    val clipPath = Path().apply { addRoundRect(portraitRect, 56f, 56f, Path.Direction.CW) }
    val ambientGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = RadialGradient(
        portraitRect.centerX(),
        portraitRect.centerY(),
        portraitSide * 0.68f,
        intArrayOf(Color.argb(42, 196, 248, 42), Color.argb(14, 196, 248, 42), Color.TRANSPARENT),
        floatArrayOf(0.55f, 0.78f, 1.0f),
        Shader.TileMode.CLAMP,
      )
    }
    val portraitVignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = RadialGradient(
        portraitRect.centerX(),
        portraitRect.centerY() - 20f,
        portraitSide * 0.64f,
        intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(54, 8, 10, 14)),
        floatArrayOf(0f, 0.72f, 1.0f),
        Shader.TileMode.CLAMP,
      )
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 2.5f
      color = Color.argb(175, 196, 248, 42)
    }
    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C4F82A") }
    val waveDimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(75, 196, 248, 42) }
    val progressTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(36, 255, 255, 255) }
    val (regularTf, boldTf) = loadStudioTypefaces()
    val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#C4F82A")
      textSize = 50f
      typeface = boldTf
    }
    val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#E8EFEA")
      textSize = 48f
      typeface = regularTf
    }
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#8F99A0")
      textSize = 30f
      letterSpacing = 0.08f
      typeface = boldTf
    }
    val timecodePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#8F99A0")
      textSize = 30f
      letterSpacing = 0.06f
      textAlign = Paint.Align.RIGHT
      typeface = boldTf
    }

    val dstSide = 920
    val enhancedBmp = Bitmap.createBitmap(dstSide, dstSide, Bitmap.Config.ARGB_8888)
    val src256 = IntArray(256 * 256)
    val prev256 = IntArray(256 * 256)
    val stab256 = IntArray(256 * 256)
    var hasPrev = false
    val hR = FloatArray(256 * dstSide)
    val hG = FloatArray(256 * dstSide)
    val hB = FloatArray(256 * dstSide)
    val upDst = IntArray(dstSide * dstSide)
    val sharpDst = IntArray(dstSide * dstSide)
    val lumDst = FloatArray(dstSide * dstSide)
    val tmpDst = FloatArray(dstSide * dstSide)
    val fineDst = FloatArray(dstSide * dstSide)
    val medDst = FloatArray(dstSide * dstSide)
    val tapIdx = IntArray(dstSide * 6)
    val tapW = FloatArray(dstSide * 6)
    buildLanczos3Table(256, dstSide, tapIdx, tapW)
    val nWaveBars = 48
    val smoothBars = FloatArray(nWaveBars) { 0f }

    try {
      for (i in frameFiles.indices) {
        val activeBeatIdx = beatStartFrames.indices.lastOrNull { i >= beatStartFrames[it] } ?: 0
        val beat = BUTTERED_TOAST_BEATS[activeBeatIdx.coerceIn(0, BUTTERED_TOAST_BEATS.lastIndex)]
        val faceBmp = BitmapFactory.decodeFile(frameFiles[i].absolutePath) ?: continue
        try {
          if (faceBmp.width == 256 && faceBmp.height == 256) {
            faceBmp.getPixels(src256, 0, 256, 0, 0, 256, 256)
            // Motion-gated gentle background stabilization (zero blur on moving mouth/eyes/head)
            if (hasPrev) {
              for (p in src256.indices) {
                val c = src256[p]
                val pc = prev256[p]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                val pr = (pc shr 16) and 0xFF; val pg = (pc shr 8) and 0xFF; val pb = pc and 0xFF
                val diff = abs(r - pr) + abs(g - pg) + abs(b - pb)
                stab256[p] = if (diff < 16) {
                  val nr = (r * 85 + pr * 15) / 100
                  val ng = (g * 85 + pg * 15) / 100
                  val nb = (b * 85 + pb * 15) / 100
                  (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                } else {
                  c
                }
              }
            } else {
              System.arraycopy(src256, 0, stab256, 0, src256.size)
              hasPrev = true
            }
            System.arraycopy(src256, 0, prev256, 0, src256.size)
            upscaleLanczos3AndClarify(stab256, 256, dstSide, tapIdx, tapW, hR, hG, hB, upDst, lumDst, tmpDst, fineDst, medDst, sharpDst)
            enhancedBmp.setPixels(sharpDst, 0, dstSide, 0, 0, dstSide, dstSide)
          }

          canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
          canvas.drawRect(0f, 110f, width.toFloat(), portraitRect.bottom + 140f, ambientGlowPaint)
          canvas.drawText("KITCHEN FLOOR DESK · 8:14 PM", 80f, 152f, titlePaint)
          val curSec = i / fps
          val totSec = (frameFiles.size / fps).coerceAtLeast(1)
          canvas.drawText(
            String.format(Locale.US, "%02d:%02d / %02d:%02d", curSec / 60, curSec % 60, totSec / 60, totSec % 60),
            width - 80f,
            152f,
            timecodePaint,
          )

          canvas.save()
          canvas.clipPath(clipPath)
          val drawTarget = if (faceBmp.width == 256 && faceBmp.height == 256) enhancedBmp else faceBmp
          canvas.drawBitmap(drawTarget, null, portraitRect, bmpPaint)
          canvas.drawRect(portraitRect, portraitVignettePaint)
          canvas.restore()
          canvas.drawRoundRect(portraitRect, 56f, 56f, borderPaint)

          // Real 48-bar audio-reactive studio waveform ribbon driven by frame i's actual 40ms PCM audio
          val waveCenterY = portraitRect.bottom + 56f
          val sStart = (i * samplesPerFrame).coerceIn(0, pcm44k.size)
          val subLen = (samplesPerFrame / nWaveBars).coerceAtLeast(1)
          val barStep = 920f / nWaveBars
          val barW = barStep * 0.56f
          for (b in 0 until nWaveBars) {
            val a0 = (sStart + b * subLen).coerceIn(0, pcm44k.size)
            val a1 = (a0 + subLen).coerceIn(a0, pcm44k.size)
            var sq = 0.0
            for (k in a0 until a1) {
              val v = pcm44k[k].toDouble()
              sq += v * v
            }
            val barRms = if (a1 > a0) sqrt(sq / (a1 - a0)).toFloat() else 0f
            val targetH = (barRms * 165f).coerceIn(2f, 34f)
            smoothBars[b] = if (targetH > smoothBars[b]) targetH else smoothBars[b] * 0.58f + targetH * 0.42f
            val bx = 80f + b * barStep
            val hh = smoothBars[b]
            val paintToUse = if (hh > 7f) accentPaint else waveDimPaint
            canvas.drawRoundRect(bx, waveCenterY - hh, bx + barW, waveCenterY + hh, barW / 2f, barW / 2f, paintToUse)
          }

          // Clean broadcast lower-third headline + envelope-synced kinetic word-highlighted caption
          val textTop = portraitRect.bottom + 118f
          canvas.drawText(beat.headline, 80f, textTop + 46f, headlinePaint)

          val bStart = beatStartFrames[activeBeatIdx]
          val words = beat.narration.split(Regex("\\s+")).filter { it.isNotBlank() }
          val beatMap = beatWordByFrame[activeBeatIdx]
          val localF = (i - bStart).coerceAtLeast(0)
          val activeWordIdx = if (beatMap != null && beatMap.isNotEmpty()) {
            beatMap[localF.coerceIn(0, beatMap.lastIndex)]
          } else {
            0
          }
          val chunkSize = 10
          val chunkStart = (activeWordIdx / chunkSize) * chunkSize
          val chunkEnd = minOf(chunkStart + chunkSize, words.size)
          val ssb = SpannableStringBuilder()
          for (wIdx in chunkStart until chunkEnd) {
            if (ssb.isNotEmpty()) ssb.append(' ')
            val wStart = ssb.length
            ssb.append(words[wIdx])
            if (wIdx == activeWordIdx) {
              ssb.setSpan(ForegroundColorSpan(Color.parseColor("#C4F82A")), wStart, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
              ssb.setSpan(TypefaceSpan(boldTf), wStart, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
          }
          val layout = StaticLayout.Builder.obtain(ssb, 0, ssb.length, captionPaint, width - 160)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(16f, 1f)
            .setMaxLines(4)
            .build()
          canvas.save()
          canvas.translate(80f, textTop + 98f)
          layout.draw(canvas)
          canvas.restore()

          val overallFrac = (i.toFloat() / (frameFiles.size - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
          val barY = height - 88f
          canvas.drawRect(80f, barY, width - 80f, barY + 4f, progressTrackPaint)
          canvas.drawRect(80f, barY, 80f + 920f * overallFrac, barY + 4f, accentPaint)
        } finally {
          faceBmp.recycle()
        }

        canvasBmp.getPixels(argbBuf, 0, width, 0, 0, width, height)
        var queued = false
        while (!queued) {
          val inIdx = vCodec.dequeueInputBuffer(10_000L)
          if (inIdx >= 0) {
            val image = vCodec.getInputImage(inIdx)
              ?: error("MediaCodec returned null input Image for COLOR_FormatYUV420Flexible")
            writeArgbToYuvImage(argbBuf, width, height, image)
            image.close()
            val ptsUs = (i.toLong() * 1_000_000L) / fps + primeShiftUs
            vCodec.queueInputBuffer(inIdx, 0, width * height * 3 / 2, ptsUs, 0)
            queued = true
          }
          drainEncoder(vCodec, isVideo = true, endOfStream = false)
        }
        if ((i + 1) % 200 == 0 || i == frameFiles.lastIndex) {
          println("  [V2 MP4] encoded ${i + 1}/${frameFiles.size} frames")
        }
      }
      while (true) {
        val inIdx = vCodec.dequeueInputBuffer(10_000L)
        if (inIdx >= 0) {
          val ptsUs = (frameFiles.size.toLong() * 1_000_000L) / fps + primeShiftUs
          vCodec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
          break
        }
        drainEncoder(vCodec, isVideo = true, endOfStream = false)
      }
      drainEncoder(vCodec, isVideo = true, endOfStream = true)
    } finally {
      enhancedBmp.recycle()
      canvasBmp.recycle()
      runCatching { vCodec.stop(); vCodec.release() }
      runCatching { aCodec.stop(); aCodec.release() }
      if (muxerStarted) runCatching { muxer.stop() }
      runCatching { muxer.release() }
    }
  }

  private fun buildLanczos3Table(srcSize: Int, dstSize: Int, tapIdx: IntArray, tapW: FloatArray) {
    val scale = srcSize.toDouble() / dstSize.toDouble()
    for (d in 0 until dstSize) {
      val center = (d + 0.5) * scale - 0.5
      val left = kotlin.math.floor(center).toInt() - 2
      var sum = 0.0
      val base = d * 6
      for (k in 0 until 6) {
        val s = left + k
        val ax = abs(center - s)
        val w = when {
          ax < 1e-8 -> 1.0
          ax >= 3.0 -> 0.0
          else -> {
            val pix = Math.PI * ax
            val pix3 = pix / 3.0
            (kotlin.math.sin(pix) / pix) * (kotlin.math.sin(pix3) / pix3)
          }
        }
        tapIdx[base + k] = s.coerceIn(0, srcSize - 1)
        tapW[base + k] = w.toFloat()
        sum += w
      }
      if (sum > 1e-9) {
        val inv = (1.0 / sum).toFloat()
        for (k in 0 until 6) tapW[base + k] *= inv
      }
    }
  }

  private fun upscaleLanczos3AndClarify(
    srcPx: IntArray,
    srcSize: Int,
    dstSize: Int,
    tapIdx: IntArray,
    tapW: FloatArray,
    hR: FloatArray,
    hG: FloatArray,
    hB: FloatArray,
    upPx: IntArray,
    lum: FloatArray,
    tmp1: FloatArray,
    blurFine: FloatArray,
    blurMed: FloatArray,
    dstPx: IntArray,
  ) {
    for (y in 0 until srcSize) {
      val sRow = y * srcSize
      val hRow = y * dstSize
      for (dx in 0 until dstSize) {
        val tb = dx * 6
        var r = 0f; var g = 0f; var b = 0f
        for (k in 0 until 6) {
          val px = srcPx[sRow + tapIdx[tb + k]]
          val w = tapW[tb + k]
          r += ((px shr 16) and 0xFF) * w
          g += ((px shr 8) and 0xFF) * w
          b += (px and 0xFF) * w
        }
        hR[hRow + dx] = r; hG[hRow + dx] = g; hB[hRow + dx] = b
      }
    }
    for (dy in 0 until dstSize) {
      val tb = dy * 6
      val r0 = tapIdx[tb] * dstSize; val w0 = tapW[tb]
      val r1 = tapIdx[tb + 1] * dstSize; val w1 = tapW[tb + 1]
      val r2 = tapIdx[tb + 2] * dstSize; val w2 = tapW[tb + 2]
      val r3 = tapIdx[tb + 3] * dstSize; val w3 = tapW[tb + 3]
      val r4 = tapIdx[tb + 4] * dstSize; val w4 = tapW[tb + 4]
      val r5 = tapIdx[tb + 5] * dstSize; val w5 = tapW[tb + 5]
      val dRow = dy * dstSize
      for (dx in 0 until dstSize) {
        val rv = (hR[r0 + dx] * w0 + hR[r1 + dx] * w1 + hR[r2 + dx] * w2 + hR[r3 + dx] * w3 + hR[r4 + dx] * w4 + hR[r5 + dx] * w5).toInt().coerceIn(0, 255)
        val gv = (hG[r0 + dx] * w0 + hG[r1 + dx] * w1 + hG[r2 + dx] * w2 + hG[r3 + dx] * w3 + hG[r4 + dx] * w4 + hG[r5 + dx] * w5).toInt().coerceIn(0, 255)
        val bv = (hB[r0 + dx] * w0 + hB[r1 + dx] * w1 + hB[r2 + dx] * w2 + hB[r3 + dx] * w3 + hB[r4 + dx] * w4 + hB[r5 + dx] * w5).toInt().coerceIn(0, 255)
        upPx[dRow + dx] = (0xFF shl 24) or (rv shl 16) or (gv shl 8) or bv
        lum[dRow + dx] = 0.299f * rv + 0.587f * gv + 0.114f * bv
      }
    }
    separableBoxBlur(lum, tmp1, blurFine, dstSize, radius = 2)
    separableBoxBlur(blurFine, tmp1, blurMed, dstSize, radius = 3)
    val total = dstSize * dstSize
    for (i in 0 until total) {
      val dFine = lum[i] - blurFine[i]
      val dMed = lum[i] - blurMed[i]
      val mask = ((abs(dFine) - 1.8f) / 3.0f).coerceIn(0f, 1f)
      val delta = (0.85f * dFine * mask + 0.22f * dMed).coerceIn(-22f, 22f).toInt()
      if (delta == 0) {
        dstPx[i] = upPx[i]
      } else {
        val c = upPx[i]
        val nr = (((c shr 16) and 0xFF) + delta).coerceIn(0, 255)
        val ng = (((c shr 8) and 0xFF) + delta).coerceIn(0, 255)
        val nb = ((c and 0xFF) + delta).coerceIn(0, 255)
        dstPx[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
      }
    }
  }

  private fun separableBoxBlur(src: FloatArray, tmp: FloatArray, dst: FloatArray, n: Int, radius: Int) {
    val inv = 1f / (2 * radius + 1)
    for (y in 0 until n) {
      val row = y * n
      var sum = src[row] * (radius + 1)
      for (k in 1..radius) sum += src[row + k.coerceAtMost(n - 1)]
      for (x in 0 until n) {
        tmp[row + x] = sum * inv
        sum += src[row + (x + radius + 1).coerceAtMost(n - 1)] - src[row + (x - radius).coerceAtLeast(0)]
      }
    }
    for (x in 0 until n) {
      var sum = tmp[x] * (radius + 1)
      for (k in 1..radius) sum += tmp[k.coerceAtMost(n - 1) * n + x]
      for (y in 0 until n) {
        dst[y * n + x] = sum * inv
        sum += tmp[(y + radius + 1).coerceAtMost(n - 1) * n + x] - tmp[(y - radius).coerceAtLeast(0) * n + x]
      }
    }
  }

  private fun encodeTalkingHeadMp4(
    frameFiles: List<File>,
    beatStartFrames: IntArray,
    beatEndFrames: IntArray,
    pcm44k: FloatArray,
    fps: Int,
    outMp4: File,
  ) {
    val width = 1080
    val height = 1920
    if (outMp4.exists()) outMp4.delete()

    val muxer = MediaMuxer(outMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
      setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
      setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
      setInteger(MediaFormat.KEY_FRAME_RATE, fps)
      setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }
    val audioFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, HostMath.SAMPLE_RATE, 1).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
      setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
    }

    val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    vCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    aCodec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    vCodec.start()
    aCodec.start()

    var vTrack = -1
    var aTrack = -1
    var muxerStarted = false
    val pendingVideo = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
    val pendingAudio = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()

    fun maybeStartMuxer() {
      if (!muxerStarted && vTrack >= 0 && aTrack >= 0) {
        muxer.start()
        muxerStarted = true
        for ((bytes, info) in pendingVideo) muxer.writeSampleData(vTrack, ByteBuffer.wrap(bytes), info)
        pendingVideo.clear()
        for ((bytes, info) in pendingAudio) muxer.writeSampleData(aTrack, ByteBuffer.wrap(bytes), info)
        pendingAudio.clear()
      }
    }

    fun drainEncoder(codec: MediaCodec, isVideo: Boolean, endOfStream: Boolean) {
      val info = MediaCodec.BufferInfo()
      while (true) {
        val outIdx = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
        when {
          outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
          outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            if (isVideo) vTrack = muxer.addTrack(codec.outputFormat) else aTrack = muxer.addTrack(codec.outputFormat)
            maybeStartMuxer()
          }
          outIdx >= 0 -> {
            val outBuf = codec.getOutputBuffer(outIdx)
            if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
              outBuf.position(info.offset)
              outBuf.limit(info.offset + info.size)
              if (muxerStarted) {
                muxer.writeSampleData(if (isVideo) vTrack else aTrack, outBuf, info)
              } else {
                val copy = ByteArray(info.size)
                outBuf.get(copy)
                val copyInfo = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                if (isVideo) pendingVideo += copy to copyInfo else pendingAudio += copy to copyInfo
              }
            }
            codec.releaseOutputBuffer(outIdx, false)
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
          }
        }
      }
    }

    // Encode all audio samples first (buffered until both tracks register, or interleaved once started)
    val primeShiftUs = (1024L * 1_000_000L) / HostMath.SAMPLE_RATE
    val pcm16 = ShortArray(pcm44k.size) { i ->
      (pcm44k[i].coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    }
    var aCursor = 0
    val samplesPerChunk = 1024
    val audioChunkBytes = ByteArray(samplesPerChunk * 2)
    while (aCursor < pcm16.size) {
      val inIdx = aCodec.dequeueInputBuffer(10_000L)
      if (inIdx >= 0) {
        val inBuf = aCodec.getInputBuffer(inIdx)!!
        inBuf.clear()
        val count = minOf(samplesPerChunk, pcm16.size - aCursor, inBuf.capacity() / 2)
        val bb = ByteBuffer.wrap(audioChunkBytes, 0, count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (k in 0 until count) bb.putShort(pcm16[aCursor + k])
        inBuf.put(audioChunkBytes, 0, count * 2)
        val ptsUs = (aCursor.toLong() * 1_000_000L) / HostMath.SAMPLE_RATE
        aCodec.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
        aCursor += count
      }
      drainEncoder(aCodec, isVideo = false, endOfStream = false)
    }
    while (true) {
      val inIdx = aCodec.dequeueInputBuffer(10_000L)
      if (inIdx >= 0) {
        val ptsUs = (pcm16.size.toLong() * 1_000_000L) / HostMath.SAMPLE_RATE
        aCodec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        break
      }
      drainEncoder(aCodec, isVideo = false, endOfStream = false)
    }
    drainEncoder(aCodec, isVideo = false, endOfStream = true)

    // Pre-draw static Obsidian + Chartreuse Studio canvas backdrop & compose each 25fps talking-head frame
    val canvasBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(canvasBmp)
    val argbBuf = IntArray(width * height)
    val bgPaint = Paint().apply {
      shader = LinearGradient(
        0f, 0f, 0f, height.toFloat(),
        intArrayOf(Color.parseColor("#0B0D0F"), Color.parseColor("#11171B"), Color.parseColor("#080A0C")),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
      )
    }
    val portraitSide = 860f
    val portraitLeft = (width - portraitSide) / 2f
    val portraitTop = 220f
    val portraitRect = RectF(portraitLeft, portraitTop, portraitLeft + portraitSide, portraitTop + portraitSide)
    val clipPath = Path().apply { addRoundRect(portraitRect, 52f, 52f, Path.Direction.CW) }
    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 14f
      color = Color.argb(38, 196, 248, 42)
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 3f
      color = Color.argb(190, 196, 248, 42)
    }
    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val accentLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C4F82A") }
    val progressTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 255, 255, 255) }
    val (regularTf, boldTf) = loadStudioTypefaces()
    val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#C4F82A")
      textSize = 46f
      typeface = boldTf
    }
    val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#F4F7F5")
      textSize = 42f
      typeface = regularTf
    }
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#9BA3A9")
      textSize = 30f
      typeface = boldTf
    }
    val enhancedBmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    val src256 = IntArray(256 * 256)
    val up512 = IntArray(512 * 512)
    val sharp512 = IntArray(512 * 512)

    try {
      for (i in frameFiles.indices) {
        val activeBeatIdx = beatStartFrames.indices.lastOrNull { i >= beatStartFrames[it] } ?: 0
        val beat = BUTTERED_TOAST_BEATS[activeBeatIdx.coerceIn(0, BUTTERED_TOAST_BEATS.lastIndex)]
        val faceBmp = BitmapFactory.decodeFile(frameFiles[i].absolutePath) ?: continue
        try {
          if (faceBmp.width == 256 && faceBmp.height == 256) {
            faceBmp.getPixels(src256, 0, 256, 0, 0, 256, 256)
            upscale2xBicubicAndSharpen(src256, up512, sharp512)
            enhancedBmp.setPixels(sharp512, 0, 512, 0, 0, 512, 512)
          }
          canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
          canvas.drawText("KITCHEN FLOOR DESK · 8:14 PM", 110f, 168f, titlePaint)
          canvas.drawRoundRect(portraitRect, 52f, 52f, glowPaint)
          canvas.save()
          canvas.clipPath(clipPath)
          val drawTarget = if (faceBmp.width == 256 && faceBmp.height == 256) enhancedBmp else faceBmp
          canvas.drawBitmap(drawTarget, null, portraitRect, bmpPaint)
          canvas.restore()
          canvas.drawRoundRect(portraitRect, 52f, 52f, borderPaint)

          // Clean broadcast lower-third (zero chips/pills/badges)
          val textTop = portraitRect.bottom + 76f
          canvas.drawRect(110f, textTop, 970f, textTop + 4f, accentLinePaint)
          canvas.drawText(beat.headline, 110f, textTop + 72f, headlinePaint)

          // Show active caption window synced to progress within this beat
          val bStart = beatStartFrames[activeBeatIdx]
          val bEnd = beatEndFrames[activeBeatIdx].coerceAtLeast(bStart + 1)
          val words = beat.narration.split(Regex("\\s+")).filter { it.isNotBlank() }
          val frac = ((i - bStart).toFloat() / (bEnd - bStart).toFloat()).coerceIn(0f, 0.999f)
          val wordIdx = (frac * words.size).toInt()
          val chunkSize = 11
          val chunkStart = (wordIdx / chunkSize) * chunkSize
          val captionText = words.subList(chunkStart, minOf(chunkStart + chunkSize, words.size)).joinToString(" ")
          val layout = StaticLayout.Builder.obtain(captionText, 0, captionText.length, captionPaint, width - 220)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(12f, 1f)
            .setMaxLines(4)
            .build()
          canvas.save()
          canvas.translate(110f, textTop + 114f)
          layout.draw(canvas)
          canvas.restore()

          // Subtle 4px broadcast timeline progress bar at bottom
          val overallFrac = (i.toFloat() / (frameFiles.size - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
          val barY = height - 96f
          canvas.drawRect(110f, barY, 970f, barY + 4f, progressTrackPaint)
          canvas.drawRect(110f, barY, 110f + 860f * overallFrac, barY + 4f, accentLinePaint)
        } finally {
          faceBmp.recycle()
        }

        canvasBmp.getPixels(argbBuf, 0, width, 0, 0, width, height)
        var queued = false
        while (!queued) {
          val inIdx = vCodec.dequeueInputBuffer(10_000L)
          if (inIdx >= 0) {
            val image = vCodec.getInputImage(inIdx)
              ?: error("MediaCodec returned null input Image for COLOR_FormatYUV420Flexible")
            writeArgbToYuvImage(argbBuf, width, height, image)
            image.close()
            val ptsUs = (i.toLong() * 1_000_000L) / fps + primeShiftUs
            vCodec.queueInputBuffer(inIdx, 0, width * height * 3 / 2, ptsUs, 0)
            queued = true
          }
          drainEncoder(vCodec, isVideo = true, endOfStream = false)
        }
        if ((i + 1) % 200 == 0 || i == frameFiles.lastIndex) {
          println("  [V2 MP4] encoded ${i + 1}/${frameFiles.size} frames")
        }
      }
      while (true) {
        val inIdx = vCodec.dequeueInputBuffer(10_000L)
        if (inIdx >= 0) {
          val ptsUs = (frameFiles.size.toLong() * 1_000_000L) / fps + primeShiftUs
          vCodec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
          break
        }
        drainEncoder(vCodec, isVideo = true, endOfStream = false)
      }
      drainEncoder(vCodec, isVideo = true, endOfStream = true)
    } finally {
      enhancedBmp.recycle()
      canvasBmp.recycle()
      runCatching { vCodec.stop(); vCodec.release() }
      runCatching { aCodec.stop(); aCodec.release() }
      if (muxerStarted) runCatching { muxer.stop() }
      runCatching { muxer.release() }
    }
  }

  /**
   * On-device 2x Catmull-Rom bicubic upscale (256->512) + subtle edge-aware luminance unsharp mask
   * (amount=0.45, threshold=4) to restore eye, beard, teeth, and lip crispness without ringing.
   */
  private fun upscale2xBicubicAndSharpen(src: IntArray, up: IntArray, dst: IntArray) {
    val sw = 256
    val sh = 256
    val dw = 512
    val dh = 512
    // Precompute Catmull-Rom weights for the two half-pixel phases (0.25 and 0.75)
    fun crWeight(t: Float): FloatArray {
      val t2 = t * t
      val t3 = t2 * t
      return floatArrayOf(
        -0.5f * t + t2 - 0.5f * t3,
        1.0f - 2.5f * t2 + 1.5f * t3,
        0.5f * t + 2.0f * t2 - 1.5f * t3,
        -0.5f * t2 + 0.5f * t3,
      )
    }
    val w25 = crWeight(0.25f)
    val w75 = crWeight(0.75f)
    // Horizontal pass: 256x256 -> 512x256 (stored as packed float RGB? Use IntArray temp 512x256)
    val hR = FloatArray(dw * sh)
    val hG = FloatArray(dw * sh)
    val hB = FloatArray(dw * sh)
    for (y in 0 until sh) {
      val sRow = y * sw
      val hRow = y * dw
      for (x in 0 until sw) {
        val x0 = (x - 1).coerceAtLeast(0)
        val x1 = x
        val x2 = (x + 1).coerceAtMost(sw - 1)
        val x3 = (x + 2).coerceAtMost(sw - 1)
        val c0 = src[sRow + x0]; val c1 = src[sRow + x1]; val c2 = src[sRow + x2]; val c3 = src[sRow + x3]
        val r0 = ((c0 shr 16) and 0xFF).toFloat(); val g0 = ((c0 shr 8) and 0xFF).toFloat(); val b0 = (c0 and 0xFF).toFloat()
        val r1 = ((c1 shr 16) and 0xFF).toFloat(); val g1 = ((c1 shr 8) and 0xFF).toFloat(); val b1 = (c1 and 0xFF).toFloat()
        val r2 = ((c2 shr 16) and 0xFF).toFloat(); val g2 = ((c2 shr 8) and 0xFF).toFloat(); val b2 = (c2 and 0xFF).toFloat()
        val r3 = ((c3 shr 16) and 0xFF).toFloat(); val g3 = ((c3 shr 8) and 0xFF).toFloat(); val b3 = (c3 and 0xFF).toFloat()
        val dx0 = x shl 1
        // phase 0.25 (left subpixel: shift back by 0.25 -> sample centered around x-0.25 => use x-1..x+2 at t=0.75? Simpler: exact Catmull-Rom at x+0.25 and x+0.75)
        hR[hRow + dx0] = r0 * w25[0] + r1 * w25[1] + r2 * w25[2] + r3 * w25[3]
        hG[hRow + dx0] = g0 * w25[0] + g1 * w25[1] + g2 * w25[2] + g3 * w25[3]
        hB[hRow + dx0] = b0 * w25[0] + b1 * w25[1] + b2 * w25[2] + b3 * w25[3]
        hR[hRow + dx0 + 1] = r0 * w75[0] + r1 * w75[1] + r2 * w75[2] + r3 * w75[3]
        hG[hRow + dx0 + 1] = g0 * w75[0] + g1 * w75[1] + g2 * w75[2] + g3 * w75[3]
        hB[hRow + dx0 + 1] = b0 * w75[0] + b1 * w75[1] + b2 * w75[2] + b3 * w75[3]
      }
    }
    // Vertical pass: 512x256 -> 512x512
    for (y in 0 until sh) {
      val y0 = (y - 1).coerceAtLeast(0) * dw
      val y1 = y * dw
      val y2 = (y + 1).coerceAtMost(sh - 1) * dw
      val y3 = (y + 2).coerceAtMost(sh - 1) * dw
      val dRow0 = (y shl 1) * dw
      val dRow1 = ((y shl 1) + 1) * dw
      for (x in 0 until dw) {
        val r0 = (hR[y0 + x] * w25[0] + hR[y1 + x] * w25[1] + hR[y2 + x] * w25[2] + hR[y3 + x] * w25[3]).toInt().coerceIn(0, 255)
        val g0 = (hG[y0 + x] * w25[0] + hG[y1 + x] * w25[1] + hG[y2 + x] * w25[2] + hG[y3 + x] * w25[3]).toInt().coerceIn(0, 255)
        val b0 = (hB[y0 + x] * w25[0] + hB[y1 + x] * w25[1] + hB[y2 + x] * w25[2] + hB[y3 + x] * w25[3]).toInt().coerceIn(0, 255)
        up[dRow0 + x] = (0xFF shl 24) or (r0 shl 16) or (g0 shl 8) or b0
        val r1 = (hR[y0 + x] * w75[0] + hR[y1 + x] * w75[1] + hR[y2 + x] * w75[2] + hR[y3 + x] * w75[3]).toInt().coerceIn(0, 255)
        val g1 = (hG[y0 + x] * w75[0] + hG[y1 + x] * w75[1] + hG[y2 + x] * w75[2] + hG[y3 + x] * w75[3]).toInt().coerceIn(0, 255)
        val b1 = (hB[y0 + x] * w75[0] + hB[y1 + x] * w75[1] + hB[y2 + x] * w75[2] + hB[y3 + x] * w75[3]).toInt().coerceIn(0, 255)
        up[dRow1 + x] = (0xFF shl 24) or (r1 shl 16) or (g1 shl 8) or b1
      }
    }
    // Subtle edge-aware 3x3 luminance Unsharp Mask (sharpens eyes/teeth/lips/beard without color fringing)
    System.arraycopy(up, 0, dst, 0, dw * dh)
    val amount = 0.55f
    for (y in 1 until dh - 1) {
      val row = y * dw
      val upRow = (y - 1) * dw
      val dnRow = (y + 1) * dw
      for (x in 1 until dw - 1) {
        val c = up[row + x]
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val lum = 0.299f * r + 0.587f * g + 0.114f * b
        fun luma(px: Int): Float = 0.299f * ((px shr 16) and 0xFF) + 0.587f * ((px shr 8) and 0xFF) + 0.114f * (px and 0xFF)
        val blur = (
          luma(up[upRow + x - 1]) + 2f * luma(up[upRow + x]) + luma(up[upRow + x + 1]) +
            2f * luma(up[row + x - 1]) + 4f * lum + 2f * luma(up[row + x + 1]) +
            luma(up[dnRow + x - 1]) + 2f * luma(up[dnRow + x]) + luma(up[dnRow + x + 1])
          ) / 16f
        val diff = lum - blur
        if (abs(diff) > 2.5f) {
          val delta = (diff * amount).toInt()
          val nr = (r + delta).coerceIn(0, 255)
          val ng = (g + delta).coerceIn(0, 255)
          val nb = (b + delta).coerceIn(0, 255)
          dst[row + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
      }
    }
  }

  private fun loadStudioTypefaces(): Pair<Typeface, Typeface> {
    runCatching {
      Typeface::class.java.getMethod("loadPreinstalledSystemFontMap").invoke(null)
    }
    val vfCandidates = listOf(
      File("/system/fonts/RobotoFlex-Regular.ttf"),
      File("/system/fonts/Roboto-Regular.ttf"),
      File("/product/fonts/MiSansLatinVF.ttf"),
    )
    for (vf in vfCandidates) {
      if (vf.isFile) {
        val built = runCatching {
          val reg = Typeface.Builder(vf).setFontVariationSettings("'wght' 450").build()
          val bold = Typeface.Builder(vf).setFontVariationSettings("'wght' 700").build()
          if (reg != null && bold != null) reg to bold else null
        }.getOrNull()
        if (built != null) return built
      }
    }
    val staticReg = File("/system/fonts/RobotoStatic-Regular.ttf")
    if (staticReg.isFile) {
      val tf = Typeface.createFromFile(staticReg)
      return tf to tf
    }
    return Typeface.DEFAULT to Typeface.DEFAULT_BOLD
  }

  private val yRowScratch = ByteArray(1080)
  private val uRowScratch = ByteArray(540)
  private val vRowScratch = ByteArray(540)

  private fun writeArgbToYuvImage(argb: IntArray, width: Int, height: Int, image: android.media.Image) {
    val planes = image.planes
    val yBuf = planes[0].buffer
    val uBuf = planes[1].buffer
    val vBuf = planes[2].buffer
    val yRowStride = planes[0].rowStride
    val yPixStride = planes[0].pixelStride
    val uRowStride = planes[1].rowStride
    val uPixStride = planes[1].pixelStride
    val vRowStride = planes[2].rowStride
    val vPixStride = planes[2].pixelStride
    val yRow = if (width <= yRowScratch.size) yRowScratch else ByteArray(width)
    val halfW = width shr 1
    val uRow = if (halfW <= uRowScratch.size) uRowScratch else ByteArray(halfW)
    val vRow = if (halfW <= vRowScratch.size) vRowScratch else ByteArray(halfW)

    for (j in 0 until height) {
      val rowOff = j * width
      val yRowBase = j * yRowStride
      val isEvenRow = (j and 1) == 0
      if (yPixStride == 1) {
        for (i in 0 until width) {
          val c = argb[rowOff + i]
          val r = (c shr 16) and 0xFF
          val g = (c shr 8) and 0xFF
          val b = c and 0xFF
          yRow[i] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255).toByte()
        }
        yBuf.position(yRowBase)
        yBuf.put(yRow, 0, width)
      } else {
        for (i in 0 until width) {
          val c = argb[rowOff + i]
          val r = (c shr 16) and 0xFF
          val g = (c shr 8) and 0xFF
          val b = c and 0xFF
          val y = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
          yBuf.put(yRowBase + i * yPixStride, y.toByte())
        }
      }
      if (isEvenRow) {
        val uvRow = j shr 1
        val uRowBase = uvRow * uRowStride
        val vRowBase = uvRow * vRowStride
        if (uPixStride == 1 && vPixStride == 1) {
          for (col in 0 until halfW) {
            val c = argb[rowOff + (col shl 1)]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            uRow[col] = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
            vRow[col] = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
          }
          uBuf.position(uRowBase)
          uBuf.put(uRow, 0, halfW)
          vBuf.position(vRowBase)
          vBuf.put(vRow, 0, halfW)
        } else {
          for (col in 0 until halfW) {
            val c = argb[rowOff + (col shl 1)]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
            val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
            uBuf.put(uRowBase + col * uPixStride, u.toByte())
            vBuf.put(vRowBase + col * vPixStride, v.toByte())
          }
        }
      }
    }
  }

  private fun verifyAndBuildProofSheets(
    mp4File: File,
    expectedAudioSec: Double,
    outRoot: File,
    log: (String) -> Unit,
  ) {
    val extractor = MediaExtractor()
    val mimes = ArrayList<String>()
    try {
      extractor.setDataSource(mp4File.absolutePath)
      for (t in 0 until extractor.trackCount) {
        mimes += extractor.getTrackFormat(t).getString(MediaFormat.KEY_MIME).orEmpty()
      }
    } finally {
      extractor.release()
    }
    val mmr = MediaMetadataRetriever()
    val extracted = ArrayList<Bitmap>()
    try {
      mmr.setDataSource(mp4File.absolutePath)
      val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
      val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
      val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
      log(
        "STAGE 5 [MP4 VERIFY] tracks=$mimes res=${w}x${h} dur=${"%.2f".format(Locale.US, durMs / 1000.0)}s " +
          "(expectedSpeech=${"%.2f".format(Locale.US, expectedAudioSec)}s)",
      )
      check(mimes.any { it.startsWith("video/") }) { "MP4 missing video track" }
      check(mimes.any { it.startsWith("audio/") }) { "MP4 missing audio track" }
      check(durMs >= (expectedAudioSec * 1000.0 - 1500.0)) { "MP4 cut off speech: $durMs ms < ${expectedAudioSec}s" }

      val count = 12
      for (k in 0 until count) {
        val tUs = ((durMs * (k + 0.5) / count) * 1000.0).toLong().coerceIn(0L, (durMs * 1000L - 40_000L).coerceAtLeast(0L))
        mmr.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)?.let { extracted += it }
      }
      // Compute mouth-region MAD across consecutive extracted MP4 frames
      // Portrait sits at x=[100..980], y=[210..1090]; mouth/lips sit at ~x=[340..720], y=[530..760]
      val diffs = ArrayList<Double>()
      for (k in 1 until extracted.size) {
        diffs += regionMad(extracted[k - 1], extracted[k], 340, 530, 720, 760)
      }
      val meanMad = if (diffs.isNotEmpty()) diffs.average() else 0.0
      val maxMad = diffs.maxOrNull() ?: 0.0
      log(
        "  MP4 Lip-ROI Motion (12 frames): meanMAD=${"%.2f".format(Locale.US, meanMad)} " +
          "maxMAD=${"%.2f".format(Locale.US, maxMad)} perStep=${diffs.joinToString { "%.1f".format(Locale.US, it) }}",
      )

      // Save 4x3 full-frame contact sheet & 4x3 zoomed mouth crop grid
      if (extracted.isNotEmpty()) {
        val cols = 4
        val rows = 3
        val cellW = 270
        val cellH = 480
        val sheet = Bitmap.createBitmap(cols * cellW, rows * cellH, Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet)
        sc.drawColor(Color.BLACK)
        val mouthSheet = Bitmap.createBitmap(cols * 260, rows * 200, Bitmap.Config.ARGB_8888)
        val mc = Canvas(mouthSheet)
        mc.drawColor(Color.BLACK)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val mouthSrc = Rect(340, 530, 720, 760)
        for ((idx, b) in extracted.take(cols * rows).withIndex()) {
          val c = idx % cols
          val r = idx / cols
          sc.drawBitmap(b, null, Rect(c * cellW, r * cellH, (c + 1) * cellW, (r + 1) * cellH), p)
          mc.drawBitmap(b, mouthSrc, Rect(c * 260, r * 200, (c + 1) * 260, (r + 1) * 200), p)
        }
        FileOutputStream(File(outRoot, "mp4_contact_sheet.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 95, it) }
        FileOutputStream(File(outRoot, "mp4_mouth_zoom.png")).use { mouthSheet.compress(Bitmap.CompressFormat.PNG, 95, it) }
        sheet.recycle()
        mouthSheet.recycle()
      }
    } finally {
      extracted.forEach { runCatching { it.recycle() } }
      mmr.release()
    }
  }

  private fun regionMad(a: Bitmap, b: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int): Double {
    val sx0 = x0.coerceIn(0, minOf(a.width, b.width) - 1)
    val sy0 = y0.coerceIn(0, minOf(a.height, b.height) - 1)
    val sx1 = x1.coerceIn(sx0 + 1, minOf(a.width, b.width))
    val sy1 = y1.coerceIn(sy0 + 1, minOf(a.height, b.height))
    var sum = 0L
    var count = 0L
    for (y in sy0 until sy1 step 2) {
      for (x in sx0 until sx1 step 2) {
        val pa = a.getPixel(x, y)
        val pb = b.getPixel(x, y)
        sum += abs(((pa shr 16) and 0xFF) - ((pb shr 16) and 0xFF))
        sum += abs(((pa shr 8) and 0xFF) - ((pb shr 8) and 0xFF))
        sum += abs((pa and 0xFF) - (pb and 0xFF))
        count += 3
      }
    }
    return if (count == 0L) 0.0 else sum.toDouble() / count
  }

  private fun saveRgbPng(rgb: FloatArray, out: File) {
    val size = DittoHostMath.NET_SIZE
    val argb = DittoHostMath.renderToArgb(rgb, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    try {
      bmp.setPixels(argb, 0, size, 0, 0, size, size)
      FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    } finally {
      bmp.recycle()
    }
  }

  private fun readFloatFile(file: File, expected: Int): FloatArray {
    val out = FloatArray(expected)
    ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
    return out
  }

  private fun rms(x: FloatArray): Double {
    if (x.isEmpty()) return 0.0
    var sum = 0.0
    for (v in x) sum += v.toDouble() * v.toDouble()
    return sqrt(sum / x.size)
  }

  private fun maxAbsDiff(a: FloatArray, b: FloatArray): Float {
    var m = 0f
    for (i in a.indices) {
      val d = abs(a[i] - b[i])
      if (d > m) m = d
    }
    return m
  }

  private fun cosine(a: FloatArray, b: FloatArray): Double {
    var ab = 0.0
    var aa = 0.0
    var bb = 0.0
    for (i in a.indices) {
      ab += a[i].toDouble() * b[i].toDouble()
      aa += a[i].toDouble() * a[i].toDouble()
      bb += b[i].toDouble() * b[i].toDouble()
    }
    return if (aa == 0.0 || bb == 0.0) 0.0 else ab / (sqrt(aa) * sqrt(bb))
  }
}
