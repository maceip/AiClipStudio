package com.clipstudio.core.ml.harness

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
import android.text.StaticLayout
import android.text.TextPaint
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
      val cpu8Out = benchWarp("CPU-8t", env, warpFile, Accelerator.CPU, 8, fS, xD, src.xS, featFloats)
      val gpuOut = runCatching {
        benchWarp("GPU-FP32", env, warpFile, Accelerator.GPU, 4, fS, xD, src.xS, featFloats)
      }.onFailure {
        println("[WARP GPU-FP32 FAILED] ${it.javaClass.simpleName}: ${it.message}")
      }.getOrNull()

      if (cpu4Out != null && cpu8Out != null) {
        println("Warp CPU-4t vs CPU-8t maxDiff=${maxAbsDiff(cpu4Out, cpu8Out)}")
      }
      if (cpu4Out != null && gpuOut != null) {
        println("Warp CPU-4t vs GPU-FP32 maxDiff=${maxAbsDiff(cpu4Out, gpuOut)} cos=${"%.6f".format(Locale.US, cosine(cpu4Out, gpuOut))}")
      }

      // Benchmark decoder_stitch on MT6991 NPU vs GPU-FP32 and save PNG of Ryan's face!
      val feat = cpu4Out ?: gpuOut ?: error("No warp output produced")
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
      if (decNpuOut != null && decGpuOut != null) {
        println("Decoder NPU vs GPU maxDiff=${maxAbsDiff(decNpuOut, decGpuOut)} cos=${"%.6f".format(Locale.US, cosine(decNpuOut, decGpuOut))}")
      }
      decNpuOut?.let { saveRgbPng(it, File(outRoot, "ditto_dec_npu.png")) }
      decGpuOut?.let { saveRgbPng(it, File(outRoot, "ditto_dec_gpu.png")) }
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
  )

  private val BUTTERED_TOAST_BEATS = listOf(
    ToastBeatSpec(
      headline = "Five-Second Rule Fails",
      narration = "Buttered toast falls down. Carpet lint sticks to the jam. Five-second rule fails.",
    ),
    ToastBeatSpec(
      headline = "Kitchen Floor Breaking News",
      narration = "Good evening. I'm at the desk with breaking developments from a kitchen floor just moments ago, where an unattended slice of sourdough slipped past the counter's edge at roughly 8:14 PM.",
    ),
    ToastBeatSpec(
      headline = "Forensic Rug Examination",
      narration = "Initial projections from hungry bystanders gave the breakfast item a fifty-fifty chance of landing crust-side down. Those hopes ended upon impact. Forensic examination of the rug confirms full raspberry-preserve contact with high-pile synthetic fibers, along with trace amounts of Tuesday's vacuum debris.",
    ),
    ToastBeatSpec(
      headline = "Toast Declared Total Loss",
      narration = "Household leadership briefly invoked the informal five-second statute in an attempt to salvage the meal. Independent observers on the scene, however, immediately overruled the claim, citing visible stray hairs already embedded in the butter layer at the two-second mark. The toast has been declared a total loss and transferred to the compost bin. We will bring you updates from the toaster as the second slice goes down.",
    ),
  )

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
              text = beat.narration,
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
          val finalBeat = checkNotNull(chosenPcm) { "Beat ${idx + 1} produced no audio" }
          val wavOut = File(outRoot, "beat_${idx + 1}.wav")
          PcmAudioResampler.writePcm16MonoWav(wavOut, HostMath.SAMPLE_RATE, finalBeat)
          beatPcms += finalBeat
          log(
            "  [BEAT ${idx + 1} LOCKED] seed=$bestSeed file=${wavOut.name} " +
              "dur=${"%.2f".format(Locale.US, finalBeat.size / 44100.0)}s spkSimToRyan=${"%.4f".format(Locale.US, chosenSim)}",
          )
        }
      } finally {
        runCatching { ming.close() }
      }

      // Concatenate all 4 beats with crisp 250ms broadcast pauses
      val pauseSamples = (HostMath.SAMPLE_RATE * 0.25).toInt()
      val totalSamples = beatPcms.sumOf { it.size } + pauseSamples * (beatPcms.size - 1)
      fullPcm = FloatArray(totalSamples)
      var cursor = 0
      for ((idx, b) in beatPcms.withIndex()) {
        beatStartFrames[idx] = ((cursor.toDouble() / HostMath.SAMPLE_RATE) * DittoHostMath.FPS).toInt()
        System.arraycopy(b, 0, fullPcm, cursor, b.size)
        cursor += b.size
        beatEndFrames[idx] = ((cursor.toDouble() / HostMath.SAMPLE_RATE) * DittoHostMath.FPS).toInt()
        if (idx < beatPcms.lastIndex) cursor += pauseSamples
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

      // S5: LMDM motion diffusion (CPU 4t = 80ms/step, faster than NPU 156ms!)
      val tLmdm = System.currentTimeMillis()
      val rng = Random(42L)
      val schedule = DittoHostMath.ddimSchedule(DittoHostMath.DEFAULT_SAMPLING_STEPS)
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
      log("  LMDM motion planning (${a2m.windows} windows, ${DittoHostMath.DEFAULT_SAMPLING_STEPS} DDIM steps) done in ${System.currentTimeMillis() - tLmdm}ms")

      // S7 + S8: Pick fastest accurate Warp backend (try Mali GPU FP32 first, fallback to CPU 6t) + MT6991 NPU Decoder
      val warpFile = File(dittoDir, "warp_network_2d_sliced.tflite")
      val decMtFile = File(dittoMtDir, "decoder_stitch_MediaTek_MT6991.tflite")
      val decGenFile = File(dittoDir, "decoder_stitch.tflite")
      val warpProbeGpu = runCatching {
        val xTest = src.xS.copyOf().also { it[1] += 0.01f }
        val out = benchWarp("PROBE-GPU", env, warpFile, Accelerator.GPU, 6, fS, xTest, src.xS, 256 * 64 * 64)
        out.all { it.isFinite() } && rms(out) > 1e-3
      }.getOrDefault(false)
      val warpAccel = if (warpProbeGpu) Accelerator.GPU else Accelerator.CPU
      val decFile = if (decMtFile.isFile) decMtFile else decGenFile
      val decAccel = if (decMtFile.isFile) Accelerator.NPU else Accelerator.GPU
      log("  Drawing $numFrames frames with warp=$warpAccel decoder=$decAccel (${decFile.name})")

      val tDraw = System.currentTimeMillis()
      val size = DittoHostMath.NET_SIZE
      val frameFiles = ArrayList<File>(numFrames)
      runCompiledModelSingle(env, warpFile, warpAccel, 6) { warpModel ->
        runCompiledModelSingle(env, decFile, decAccel, 4) { decModel ->
          val wIns = (0..2).map { warpModel.createInputBuffer("args_$it", "serving_default") }
          val wOut = warpModel.createOutputBuffer("output_0", "serving_default")
          val wInMap = wIns.indices.associate { "args_$it" to wIns[it] }
          val wOutMap = mapOf("output_0" to wOut)
          val dIn = decModel.createInputBuffer("args_0", "serving_default")
          val dOut = decModel.createOutputBuffer("output_0", "serving_default")
          val dInMap = mapOf("args_0" to dIn)
          val dOutMap = mapOf("output_0" to dOut)
          val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
          try {
            wIns[0].writeFloat(fS)
            wIns[2].writeFloat(src.xS)
            for (i in 0 until numFrames) {
              val row = blink[i % blink.size]
              val deltaEye = consts.deltaEyeArr.copyOfRange(row * DittoHostMath.KP_FLOATS, (row + 1) * DittoHostMath.KP_FLOATS)
              val xD = DittoHostMath.driveFrame(src, DittoHostMath.splitMotion(motion, i), d0, deltaEye, scaleRatio)
              wIns[1].writeFloat(xD)
              warpModel.run(wInMap, wOutMap, "serving_default")
              val feat = wOut.readFloat()
              dIn.writeFloat(feat)
              decModel.run(dInMap, dOutMap, "serving_default")
              val rgb = dOut.readFloat()
              val argb = DittoHostMath.renderToArgb(rgb, size, size)
              bmp.setPixels(argb, 0, size, 0, 0, size, size)
              val frameFile = File(framesDir, String.format(Locale.US, "%05d.jpg", i))
              FileOutputStream(frameFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 96, it) }
              frameFiles += frameFile
              if ((i + 1) % 50 == 0 || i == numFrames - 1) {
                val elapsedSec = (System.currentTimeMillis() - tDraw) / 1000.0
                log("    rendered ${i + 1}/$numFrames frames (${"%.1f".format(Locale.US, elapsedSec)}s, ${"%.2f".format(Locale.US, (i + 1) / elapsedSec.coerceAtLeast(0.01))} fps)")
              }
            }
          } finally {
            bmp.recycle()
            wIns.forEach { runCatching { it.close() } }
            runCatching { wOut.close() }
            runCatching { dIn.close() }
            runCatching { dOut.close() }
          }
        }
      }

      // Stage 4: Composite 1080x1920 Studio Broadcast Video + 44.1kHz AAC Audio -> MP4 via MediaCodec + MediaMuxer
      val mp4File = File(outRoot, "buttered_toast_talking_head.mp4")
      val tEncMp4 = System.currentTimeMillis()
      encodeTalkingHeadMp4(
        frameFiles = frameFiles,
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
      setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
      setInteger(MediaFormat.KEY_FRAME_RATE, fps)
      setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }
    val audioFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, HostMath.SAMPLE_RATE, 1).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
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
    val portraitSide = 820f
    val portraitLeft = (width - portraitSide) / 2f
    val portraitTop = 260f
    val portraitRect = RectF(portraitLeft, portraitTop, portraitLeft + portraitSide, portraitTop + portraitSide)
    val clipPath = Path().apply { addRoundRect(portraitRect, 56f, 56f, Path.Direction.CW) }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 5f
      color = Color.parseColor("#C4F82A")
    }
    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val accentLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C4F82A") }
    val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#C4F82A")
      textSize = 48f
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#F4F7F5")
      textSize = 44f
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#9BA3A9")
      textSize = 32f
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    try {
      for (i in frameFiles.indices) {
        val activeBeatIdx = beatStartFrames.indices.lastOrNull { i >= beatStartFrames[it] } ?: 0
        val beat = BUTTERED_TOAST_BEATS[activeBeatIdx]
        val faceBmp = BitmapFactory.decodeFile(frameFiles[i].absolutePath) ?: continue
        try {
          canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
          canvas.drawText("KITCHEN FLOOR DESK · 8:14 PM", 90f, 185f, titlePaint)
          canvas.save()
          canvas.clipPath(clipPath)
          canvas.drawBitmap(faceBmp, null, portraitRect, bmpPaint)
          canvas.restore()
          canvas.drawRoundRect(portraitRect, 56f, 56f, borderPaint)

          // Clean broadcast lower-third (zero chips/pills/badges)
          val textTop = portraitRect.bottom + 84f
          canvas.drawRect(90f, textTop, 990f, textTop + 4f, accentLinePaint)
          canvas.drawText(beat.headline, 90f, textTop + 74f, headlinePaint)

          // Show active caption window synced to progress within this beat
          val bStart = beatStartFrames[activeBeatIdx]
          val bEnd = beatEndFrames[activeBeatIdx].coerceAtLeast(bStart + 1)
          val words = beat.narration.split(Regex("\\s+")).filter { it.isNotBlank() }
          val frac = ((i - bStart).toFloat() / (bEnd - bStart).toFloat()).coerceIn(0f, 0.999f)
          val wordIdx = (frac * words.size).toInt()
          val chunkSize = 10
          val chunkStart = (wordIdx / chunkSize) * chunkSize
          val captionText = words.subList(chunkStart, minOf(chunkStart + chunkSize, words.size)).joinToString(" ")
          val layout = StaticLayout.Builder.obtain(captionText, 0, captionText.length, captionPaint, width - 180)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(10f, 1f)
            .setMaxLines(4)
            .build()
          canvas.save()
          canvas.translate(90f, textTop + 114f)
          layout.draw(canvas)
          canvas.restore()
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
            val ptsUs = (i.toLong() * 1_000_000L) / fps
            vCodec.queueInputBuffer(inIdx, 0, width * height * 3 / 2, ptsUs, 0)
            queued = true
          }
          drainEncoder(vCodec, isVideo = true, endOfStream = false)
        }
      }
      while (true) {
        val inIdx = vCodec.dequeueInputBuffer(10_000L)
        if (inIdx >= 0) {
          val ptsUs = (frameFiles.size.toLong() * 1_000_000L) / fps
          vCodec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
          break
        }
        drainEncoder(vCodec, isVideo = true, endOfStream = false)
      }
      drainEncoder(vCodec, isVideo = true, endOfStream = true)
    } finally {
      canvasBmp.recycle()
      runCatching { vCodec.stop(); vCodec.release() }
      runCatching { aCodec.stop(); aCodec.release() }
      if (muxerStarted) runCatching { muxer.stop() }
      runCatching { muxer.release() }
    }
  }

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

    for (j in 0 until height) {
      val rowOff = j * width
      val yRowBase = j * yRowStride
      val uvRow = j shr 1
      val uRowBase = uvRow * uRowStride
      val vRowBase = uvRow * vRowStride
      for (i in 0 until width) {
        val c = argb[rowOff + i]
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val y = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
        yBuf.put(yRowBase + i * yPixStride, y.toByte())
        if ((j and 1) == 0 && (i and 1) == 0) {
          val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
          val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
          val uvCol = i shr 1
          uBuf.put(uRowBase + uvCol * uPixStride, u.toByte())
          vBuf.put(vRowBase + uvCol * vPixStride, v.toByte())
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
      // Portrait sits at x=[130..950], y=[260..1080]; mouth region inside portrait is ~x=[360..720], y=[710..950]
      val diffs = ArrayList<Double>()
      for (k in 1 until extracted.size) {
        diffs += regionMad(extracted[k - 1], extracted[k], 360, 710, 720, 950)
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
        val mouthSrc = Rect(350, 680, 730, 970)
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
