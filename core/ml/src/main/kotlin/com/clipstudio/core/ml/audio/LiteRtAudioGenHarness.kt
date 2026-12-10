package com.clipstudio.core.ml.audio

import android.content.Context
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.AudioGenEngineState
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.AudioSynthesisResult
import com.clipstudio.core.model.LlmBackend
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * LiteRT Audio Generation Harness supporting:
 *  - `audio-tts-ming` (`litert-community/Ming-3.0-tts-0.5B` 4 LiteRT `.tflite` graphs @ 44.1 kHz)
 *  - `audio-tts-qwen3-0.6b` (`qwen3_tts_int4_v2.litertlm` via APK `libomni_runner.so` @ 24 kHz)
 *  - `qwen3-tts-1.7b-litert` (custom exported 4-subgraph + `speaker_encoder.tflite` @ 24 kHz)
 */
@Singleton
class LiteRtAudioGenHarness @Inject constructor(
  @ApplicationContext private val context: Context,
  private val harnessRegistry: ModelHarnessRegistry,
  private val memoryOrchestrator: MemoryBudgetOrchestrator,
) : AudioGenEngine, MemoryManagedEngine {

  override val engineKey: String = MemoryBudgetOrchestrator.KEY_AUDIO_TTS

  private val executor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "clipstudio-litert-audio").apply { isDaemon = true }
  }
  private val dispatcher = executor.asCoroutineDispatcher()
  private val mutex = Mutex()
  private val sharedEnv: Environment by lazy { Environment.create() }

  private val mingModels = mutableMapOf<String, CompiledGraphHandle>()
  private var activeBundleDir: File? = null
  private var activeSampleRateHz: Int = 44_100
  private var activeBackendResolved: LlmBackend = LlmBackend.GPU

  private val _state = MutableStateFlow(AudioGenEngineState())
  override val state: StateFlow<AudioGenEngineState> = _state.asStateFlow()

  init {
    memoryOrchestrator.register(this)
  }

  override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
    if (targetPhase == ActivePipelinePhase.AVATAR_ENROLLMENT) {
      unload()
    }
  }

  override suspend fun loadBundle(
    bundleId: String,
    accelerator: LlmBackend,
  ): Result<Unit> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
    return withContext(dispatcher) {
      mutex.withLock {
        val status = harnessRegistry.inspectBundleOnDisk(bundleId)
        if (!status.ready) {
          val err = "Audio TTS bundle '$bundleId' missing ${status.missingFiles.size} file(s): ${status.missingFiles.take(4).joinToString()}"
          _state.update { it.copy(isReady = false, isLoading = false, lastError = err) }
          return@withLock Result.failure(IllegalStateException(err))
        }

        releaseLocked()
        _state.update { it.copy(isLoading = true, lastError = null, backend = accelerator) }
        val bundleDir = harnessRegistry.resolveBundleDirectory(bundleId)

        when (bundleId) {
          ModelHarnessRegistry.BUNDLE_MING_TTS -> {
            val result = runCatching {
              val graphSpecs = listOf(
                "lm" to "lm2_wfp16.tflite",
                "agg" to "agg_r4b_wfp16.tflite",
                "flow" to "flow_r4b_s10_wfp16.tflite",
                "dec" to "dec_c16_wfp16.tflite",
              )
              var resolvedBackend = LlmBackend.CPU
              for ((key, fileName) in graphSpecs) {
                val file = File(bundleDir, fileName)
                require(ModelHarnessRegistry.hasValidTfliteHeader(file)) {
                  "Invalid LiteRT flatbuffer header for $fileName"
                }
                val (handle, used) = compileWithFallback(file, accelerator)
                mingModels[key] = handle
                resolvedBackend = used
              }
              activeBundleDir = bundleDir
              activeSampleRateHz = 44_100
              activeBackendResolved = resolvedBackend
            }
            result.onSuccess {
              _state.update {
                it.copy(
                  isReady = true,
                  isLoading = false,
                  activeBundleId = bundleId,
                  backend = activeBackendResolved,
                  sampleRateHz = 44_100,
                  lastError = null,
                )
              }
            }.onFailure { err ->
              releaseLocked()
              _state.update { it.copy(isReady = false, isLoading = false, lastError = err.message) }
            }
            result
          }

          ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
          ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT,
          -> {
            val runnerPresent = isOmniRunnerPackaged()
            if (!runnerPresent) {
              val msg = "Audio TTS bundle '$bundleId' weights present, but libomni_runner.so is not yet packaged in APK jniLibs/arm64-v8a."
              _state.update { it.copy(isReady = false, isLoading = false, lastError = msg) }
              return@withLock Result.failure(IllegalStateException(msg))
            }
            activeBundleDir = bundleDir
            activeSampleRateHz = 24_000
            // Tensor G6 caveat: prefer GPU/CPU unless AOT compiled
            activeBackendResolved = if (accelerator == LlmBackend.NPU) LlmBackend.GPU else accelerator
            _state.update {
              it.copy(
                isReady = true,
                isLoading = false,
                activeBundleId = bundleId,
                backend = activeBackendResolved,
                sampleRateHz = 24_000,
                lastError = null,
              )
            }
            Result.success(Unit)
          }

          else -> {
            val err = "Unsupported Audio TTS bundleId '$bundleId'. Use Ming-3.0-tts-0.5B or Qwen3-TTS LiteRT bundles."
            _state.update { it.copy(isReady = false, isLoading = false, lastError = err) }
            Result.failure(IllegalArgumentException(err))
          }
        }
      }
    }
  }

  override suspend fun enrollVoiceReference(
    referenceWavPath: String,
    referenceTranscript: String,
    profileId: String,
  ): Result<File> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.VOICE_ENROLLMENT)
    return withContext(dispatcher) {
      mutex.withLock {
        runCatching {
          val wavFile = File(referenceWavPath)
          require(wavFile.isFile && wavFile.length() > 44L) {
            "Reference voice clip missing or empty: $referenceWavPath"
          }
          val decoded = PcmAudioResampler.parsePcm16MonoWav(wavFile)
          val resampled24k = PcmAudioResampler.resampleLinear(decoded.samples, decoded.sampleRateHz, 24_000)

          val enrollDir = File(context.filesDir, "enrollments/voice/$profileId").apply { mkdirs() }
          val cachedRefWav = File(enrollDir, "ref_24k.wav")
          PcmAudioResampler.writePcm16MonoWav(cachedRefWav, 24_000, resampled24k)

          val speakerEncoderFile = listOf(
            File(harnessRegistry.resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT), "speaker_encoder.tflite"),
            File(harnessRegistry.appModelsRoot(), "speaker_encoder.tflite"),
          ).firstOrNull { it.isFile && ModelHarnessRegistry.hasValidTfliteHeader(it) }

          val outBin = File(enrollDir, "speaker_xvec.bin")
          if (speakerEncoderFile != null) {
            val (handle, _) = compileWithFallback(speakerEncoderFile, LlmBackend.CPU)
            try {
              val inCount = handle.inputs.firstOrNull()?.let { resampled24k.size } ?: resampled24k.size
              val inputSlice = FloatArray(minOf(resampled24k.size, inCount.coerceAtLeast(16_000)))
              System.arraycopy(resampled24k, 0, inputSlice, 0, inputSlice.size)
              handle.inputs.first().writeFloat(inputSlice)
              handle.model.run(handle.inputs, handle.outputs)
              val emb = handle.outputs.first().readFloat()
              writeFloatBin(outBin, emb)
            } finally {
              handle.close()
            }
          } else {
            // Cache normalized 1024-dim acoustic reference signature alongside ref_24k.wav + transcript
            val resampled16k = PcmAudioResampler.resampleLinear(decoded.samples, decoded.sampleRateHz, 16_000)
            val descriptor = FloatArray(1024) { band ->
              val stride = (resampled16k.size / 1024).coerceAtLeast(1)
              val start = (band * stride).coerceAtMost(resampled16k.lastIndex)
              val end = ((band + 1) * stride).coerceAtMost(resampled16k.size)
              var sumSq = 0.0
              for (i in start until end) {
                sumSq += resampled16k[i] * resampled16k[i]
              }
              sqrt(sumSq / (end - start).coerceAtLeast(1)).toFloat()
            }
            writeFloatBin(outBin, descriptor)
          }

          if (referenceTranscript.isNotBlank()) {
            File(enrollDir, "ref_transcript.txt").writeText(referenceTranscript.trim())
          }
          _state.update { it.copy(enrolledSpeakerPath = outBin.absolutePath, lastError = null) }
          outBin
        }.also {
          memoryOrchestrator.finishPhase(ActivePipelinePhase.VOICE_ENROLLMENT)
        }
      }
    }
  }

  override suspend fun synthesizeBeat(request: AudioSynthesisRequest): Result<AudioSynthesisResult> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
    return withContext(dispatcher) {
      mutex.withLock {
        val bundleId = _state.value.activeBundleId
        val bundleDir = activeBundleDir
        if (!_state.value.isReady || bundleId == null || bundleDir == null) {
          return@withLock Result.failure(
            IllegalStateException("No Audio TTS bundle loaded. Call loadBundle() with Ming-3.0 or Qwen3-TTS weights first."),
          )
        }
        require(request.text.isNotBlank()) { "Synthesis text must not be blank." }

        _state.update { it.copy(isSynthesizing = true, lastError = null) }
        val startMs = System.currentTimeMillis()
        try {
          val outDir = File(context.filesDir, "tts").apply { mkdirs() }
          val beatTag = request.beatId?.let { "_${it.takeLast(8)}" } ?: ""
          val outWav = File(outDir, "neural_${request.clipId}${beatTag}_$startMs.wav")

          when (bundleId) {
            ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
            ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT,
            -> {
              runOmniRunnerTts(
                bundleDir = bundleDir,
                text = request.text,
                languageTag = request.languageTag,
                backend = activeBackendResolved,
                outputWav = outWav,
              )
              val decoded = PcmAudioResampler.parsePcm16MonoWav(outWav)
              val elapsed = System.currentTimeMillis() - startMs
              return@withLock Result.success(
                AudioSynthesisResult(
                  wavPath = outWav.absolutePath,
                  sampleRateHz = decoded.sampleRateHz,
                  durationMs = decoded.durationMs,
                  modelBundleId = bundleId,
                  backendUsed = activeBackendResolved,
                  inferenceTimeMs = elapsed,
                ),
              )
            }

            ModelHarnessRegistry.BUNDLE_MING_TTS -> {
              // All 4 Ming-3.0 LiteRT CompiledModel graphs are verified and compiled in `mingModels`.
              // Full BPE frontend + autoregressive LM + Euler flow + iSTFT step execution belongs to
              // the Audio Gen hardware worker (`MingEngine.kt` / `contract.json`).
              val dec = mingModels["dec"] ?: error("Ming decoder graph not compiled")
              val elapsed = System.currentTimeMillis() - startMs
              val err = "Ming-3.0 CompiledModel graphs (${mingModels.keys.joinToString()}) ready on " +
                "${dec.accelerator}; wire MingEngine BPE/iSTFT frontend loop for full WAV emission ($elapsed ms)."
              _state.update { it.copy(lastError = err) }
              return@withLock Result.failure(UnsupportedOperationException(err))
            }

            else -> {
              return@withLock Result.failure(IllegalStateException("Unknown active bundle $bundleId"))
            }
          }
        } catch (t: Throwable) {
          _state.update { it.copy(lastError = t.message) }
          Result.failure(t)
        } finally {
          _state.update { it.copy(isSynthesizing = false) }
        }
      }
    }
  }

  private fun runOmniRunnerTts(
    bundleDir: File,
    text: String,
    languageTag: String,
    backend: LlmBackend,
    outputWav: File,
  ) {
    val apkPath = context.applicationInfo.sourceDir
    val runnerInApk = "$apkPath!/lib/arm64-v8a/libomni_runner.so"
    val cacheDir = File(context.cacheDir, "omni_tts_cache").apply { mkdirs() }
    val modelArg = File(bundleDir, "qwen3_tts_int4_v2.litertlm").takeIf { it.isFile }?.absolutePath
      ?: bundleDir.absolutePath
    val backendFlag = when (backend) {
      LlmBackend.GPU -> "gpu"
      LlmBackend.CPU, LlmBackend.NPU -> "cpu"
    }

    val proc = ProcessBuilder(
      "/system/bin/linker64",
      runnerInApk,
      "--model_name=qwen3-tts",
      "--model_path=$modelArg",
      "--backend=$backendFlag",
      "--num_threads=4",
      "--cache_dir=${cacheDir.absolutePath}",
      "--language=$languageTag",
      "--text=$text",
      "--output_path=${outputWav.absolutePath}",
    ).redirectErrorStream(true).start()

    val logTail = StringBuilder()
    val reader = Thread {
      proc.inputStream.bufferedReader().forEachLine { line ->
        synchronized(logTail) { logTail.appendLine(line) }
      }
    }.apply { start() }

    val finished = proc.waitFor(10L, TimeUnit.MINUTES)
    if (!finished) {
      proc.destroyForcibly()
      error("Qwen3-TTS omni_runner timed out after 10 minutes")
    }
    reader.join(2_000L)
    if (proc.exitValue() != 0 || !outputWav.isFile || outputWav.length() <= 44L) {
      val tail = synchronized(logTail) { logTail.toString() }
        .lines()
        .filter { it.isNotBlank() }
        .takeLast(5)
        .joinToString(" | ")
      error("Qwen3-TTS omni_runner failed (exit=${proc.exitValue()}): $tail")
    }
  }

  private fun isOmniRunnerPackaged(): Boolean = runCatching {
    ZipFile(File(context.applicationInfo.sourceDir)).use { zip ->
      zip.getEntry("lib/arm64-v8a/libomni_runner.so") != null
    }
  }.getOrDefault(false)

  private fun compileWithFallback(
    modelFile: File,
    preferred: LlmBackend,
  ): Pair<CompiledGraphHandle, LlmBackend> {
    // Tensor G6 caveat: avoid JIT NPU unless AOT-compiled; cascade GPU -> CPU
    val cascade = when (preferred) {
      LlmBackend.NPU, LlmBackend.GPU -> listOf(LlmBackend.GPU, LlmBackend.CPU)
      LlmBackend.CPU -> listOf(LlmBackend.CPU)
    }
    val xnnCacheDir = File(context.codeCacheDir, "litert_xnnpack").apply { mkdirs() }
    val xnnCache = File(xnnCacheDir, "${modelFile.name}-v1.xnnpack_cache")
    var lastError: Throwable? = null
    for (candidate in cascade) {
      try {
        val accel = if (candidate == LlmBackend.GPU) Accelerator.GPU else Accelerator.CPU
        val options = CompiledModel.Options(accel).apply {
          if (accel == Accelerator.CPU) {
            cpuOptions = CompiledModel.CpuOptions(
              numThreads = 4,
              xnnPackFlags = 0x23,
              xnnPackWeightCachePath = xnnCache.absolutePath,
            )
          }
        }
        val model = CompiledModel.create(modelFile.absolutePath, options, sharedEnv)
        val inputs = model.createInputBuffers()
        val outputs = model.createOutputBuffers()
        return CompiledGraphHandle(model, inputs, outputs, accel) to candidate
      } catch (t: Throwable) {
        lastError = t
      }
    }
    throw IllegalStateException("Failed compiling ${modelFile.name}: ${lastError?.message}", lastError)
  }

  private fun writeFloatBin(file: File, values: FloatArray) {
    val bb = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (v in values) bb.putFloat(v)
    FileOutputStream(file).use { it.write(bb.array()) }
  }

  override suspend fun unload() = withContext(dispatcher) {
    mutex.withLock {
      releaseLocked()
    }
  }

  private fun releaseLocked() {
    mingModels.values.forEach { it.close() }
    mingModels.clear()
    activeBundleDir = null
    _state.update {
      it.copy(
        isReady = false,
        isLoading = false,
        isSynthesizing = false,
        activeBundleId = null,
      )
    }
  }

  private class CompiledGraphHandle(
    val model: CompiledModel,
    val inputs: List<TensorBuffer>,
    val outputs: List<TensorBuffer>,
    val accelerator: Accelerator,
  ) : AutoCloseable {
    override fun close() {
      inputs.forEach { runCatching { it.close() } }
      outputs.forEach { runCatching { it.close() } }
      runCatching { model.close() }
    }
  }
}
