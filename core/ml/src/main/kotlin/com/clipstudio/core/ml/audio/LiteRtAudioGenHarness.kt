package com.clipstudio.core.ml.audio

import android.content.Context
import com.clipstudio.core.ml.audio.ming.Accelerators
import com.clipstudio.core.ml.audio.ming.Backend
import com.clipstudio.core.ml.audio.ming.HostMath
import com.clipstudio.core.ml.audio.ming.MingEngine
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.audio.ming.Placement
import com.clipstudio.core.ml.audio.ming.PromptContract
import com.clipstudio.core.ml.audio.ming.VoiceFile
import com.clipstudio.core.ml.audio.qwen3.Qwen3VoiceEncoder
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.AudioGenEngineState
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.AudioSynthesisResult
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.NeuralVoiceCapability
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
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
  private val sharedEnv: Environment by lazy {
    com.clipstudio.core.ml.harness.NpuDispatchDirectoryResolver.createEnvironment(
      context = context,
      socFamily = harnessRegistry.detectDeviceSocFamily(),
    )
  }

  internal class ActiveSynthesis(
    val cancelFlag: AtomicBoolean = AtomicBoolean(false),
    val process: AtomicReference<Process?> = AtomicReference(null),
  )

  private val activeSynthesis = AtomicReference<ActiveSynthesis?>(null)

  private var mingEngine: MingEngine? = null
  private var activeBundleDir: File? = null
  private var activeSampleRateHz: Int = HostMath.SAMPLE_RATE
  private var activeBackendResolved: LlmBackend = LlmBackend.GPU
  private var loadedRequestedBackend: LlmBackend? = null

  private val _state = MutableStateFlow(AudioGenEngineState())
  override val state: StateFlow<AudioGenEngineState> = _state.asStateFlow()

  private val voiceEnrollmentBarrier = object : MemoryManagedEngine {
    override val engineKey: String = MemoryBudgetOrchestrator.KEY_VOICE_ENROLLMENT
    override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
      if (targetPhase != ActivePipelinePhase.VOICE_ENROLLMENT && targetPhase != ActivePipelinePhase.IDLE) {
        // Wait until any in-flight voice enrollment releases the audio mutex before competing phases allocate RAM.
        withContext(dispatcher) { mutex.withLock { } }
      }
    }
  }

  init {
    memoryOrchestrator.register(this)
    memoryOrchestrator.register(voiceEnrollmentBarrier)
    val existingCreatorSpeaker = File(context.filesDir, "enrollments/voice/creator_default/$MING_VOICE_BIN")
    val existingCreatorTxt = File(context.filesDir, "enrollments/voice/creator_default/$MING_VOICE_TXT")
    val existingPath = existingCreatorSpeaker
      .takeIf { it.isFile && it.length() > 0L && existingCreatorTxt.isFile }
      ?.absolutePath
    _state.update {
      it.copy(
        enrolledSpeakerPath = existingPath,
        activeCapability = activeCapabilityFor(null),
      )
    }
  }

  private fun persistentCacheRoot(): File =
    runCatching { context.noBackupFilesDir }.getOrNull() ?: context.filesDir

  /** True when the files that turn a recording into a voice clone are on this phone. */
  override fun hasNeuralSpeakerEncoder(): Boolean =
    MingVoiceEncoder.missingFiles(harnessRegistry.resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_MING_TTS)).isEmpty()

  override fun activeCapabilityFor(
    bundleId: String?,
    languageTag: String,
  ): NeuralVoiceCapability {
    val encoderPresent = hasNeuralSpeakerEncoder()
    return when (bundleId) {
      ModelHarnessRegistry.BUNDLE_MING_TTS -> NeuralVoiceCapability(
        supportsZeroShotCloning = encoderPresent,
        builtInSpeakerLabel = if (encoderPresent) null else "Ming Built-in (${PromptContract.defaultVoiceForLanguage(languageTag)})",
        speakerEncoderPresent = encoderPresent,
      )
      ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B -> NeuralVoiceCapability(
        supportsZeroShotCloning = false,
        builtInSpeakerLabel = "Built-in Qwen3 Studio Speaker",
        speakerEncoderPresent = encoderPresent,
      )
      ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT -> {
        val qwenEncoderPresent = resolveSpeakerEncoderFile() != null
        NeuralVoiceCapability(
          supportsZeroShotCloning = qwenEncoderPresent,
          builtInSpeakerLabel = if (qwenEncoderPresent) null else "Built-in Qwen3 Studio Speaker",
          speakerEncoderPresent = qwenEncoderPresent,
        )
      }
      else -> NeuralVoiceCapability(
        supportsZeroShotCloning = false,
        builtInSpeakerLabel = null,
        speakerEncoderPresent = encoderPresent,
      )
    }
  }

  override fun cancelSynthesis() {
    activeSynthesis.get()?.let { req ->
      req.cancelFlag.set(true)
      req.process.getAndSet(null)?.let { proc ->
        runCatching { if (proc.isAlive) proc.destroyForcibly() }
      }
    }
  }

  private fun resolveSpeakerEncoderFile(): File? = listOf(
    File(harnessRegistry.resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT), Qwen3VoiceEncoder.MODEL_FILENAME),
    File(harnessRegistry.resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT), "speaker_encoder.tflite"),
    File(harnessRegistry.appModelsRoot(), Qwen3VoiceEncoder.MODEL_FILENAME),
    File(harnessRegistry.appModelsRoot(), "speaker_encoder.tflite"),
    File(File(harnessRegistry.sideloadModelsRoot(), ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT), Qwen3VoiceEncoder.MODEL_FILENAME),
    File(File(harnessRegistry.sideloadModelsRoot(), ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT), "speaker_encoder.tflite"),
  ).firstOrNull { it.isFile && ModelHarnessRegistry.hasValidTfliteHeader(it) }

  override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
    if (targetPhase == ActivePipelinePhase.TEXT_GEN && memoryOrchestrator.allowCoResidentTextAndVoice) {
      return
    }
    if (targetPhase != ActivePipelinePhase.AUDIO_TTS_SYNTH &&
      targetPhase != ActivePipelinePhase.IDLE
    ) {
      // Release only: the orchestrator is mid-transition and owns the phase state. Calling unload()
      // here re-entered MemoryBudgetOrchestrator.finishPhase() and froze avatar enrollment.
      unloadForMemoryBudget()
    }
  }

  override suspend fun loadBundle(
    bundleId: String,
    accelerator: LlmBackend,
  ): Result<Unit> = loadBundleInternal(bundleId, accelerator, skipIfAnyLoaded = false)

  override suspend fun preloadBundleIfUnloaded(
    bundleId: String,
    accelerator: LlmBackend,
  ): Result<Unit> {
    if (_state.value.isReady || _state.value.isLoading) return Result.success(Unit)
    return loadBundleInternal(bundleId, accelerator, skipIfAnyLoaded = true)
  }

  private suspend fun loadBundleInternal(
    bundleId: String,
    accelerator: LlmBackend,
    skipIfAnyLoaded: Boolean,
  ): Result<Unit> {
    if (skipIfAnyLoaded && (_state.value.isReady || _state.value.isLoading)) {
      return Result.success(Unit)
    }
    memoryOrchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
    val result = try {
      withContext(dispatcher) {
        mutex.withLock {
          if (skipIfAnyLoaded && _state.value.isReady && activeBundleDir != null) {
            return@withLock Result.success(Unit)
          }
          if (
            _state.value.isReady &&
            _state.value.activeBundleId == bundleId &&
            activeBundleDir != null &&
            (loadedRequestedBackend == accelerator || activeBackendResolved == accelerator) &&
            (bundleId != ModelHarnessRegistry.BUNDLE_MING_TTS || mingEngine != null)
          ) {
            return@withLock Result.success(Unit)
          }

          val status = harnessRegistry.inspectBundleOnDisk(bundleId)
          if (!status.ready) {
            val err = "Audio TTS bundle '$bundleId' missing ${status.missingFiles.size} file(s): ${status.missingFiles.take(4).joinToString()}"
            _state.update { it.copy(isLoading = false, lastError = err) }
            return@withLock Result.failure(IllegalStateException(err))
          }

          releaseLocked()
          _state.update { it.copy(isLoading = true, lastError = null, backend = accelerator) }
          val bundleDir = harnessRegistry.resolveBundleDirectory(bundleId)

          when (bundleId) {
            ModelHarnessRegistry.BUNDLE_MING_TTS -> {
              val loadAttempt = runCatching {
                // Tensor G6 guardrail: never run JIT NPU compilation; prefer GPU -> CPU XNNPACK (0x23)
                val placement = when (accelerator) {
                  LlmBackend.CPU -> Placement.parse(Placement.CPU_D16)
                  LlmBackend.GPU, LlmBackend.NPU -> Placement.parse(Placement.GPU_D16)
                }
                val missing = MingEngine.missingFiles(bundleDir, placement)
                require(missing.isEmpty()) {
                  "Ming-3.0 runtime files missing in ${bundleDir.absolutePath}: ${missing.joinToString()}"
                }
                for (tfliteName in placement.roles.values.map { it.file }.distinct()) {
                  val file = File(bundleDir, tfliteName)
                  require(ModelHarnessRegistry.hasValidTfliteHeader(file)) {
                    "Invalid LiteRT flatbuffer header for $tfliteName"
                  }
                }
                val xnnCacheDir = File(persistentCacheRoot(), "litert_xnnpack").apply { mkdirs() }
                val gpuCacheDir = File(persistentCacheRoot(), "litert_gpu_cache").apply { mkdirs() }
                val acc = Accelerators.fromSharedEnvironment(sharedEnv, xnnCacheDir, gpuCacheDir)
                val engine = MingEngine(
                  dir = bundleDir,
                  placement = placement,
                  shareConstants = true,
                  acc = acc,
                  decoderThread = true,
                  decoderGate = false,
                  graphFactory = { role, baseFile, roleBackend ->
                    val aotFile = if (acc.npu && accelerator != LlmBackend.CPU) {
                      harnessRegistry.resolveMingSubgraphAotFile(baseFile.name, bundleDir)
                    } else {
                      null
                    }
                    val constInputs = MingEngine.constantInputsForRole(role)
                    if (aotFile != null) {
                      runCatching {
                        com.clipstudio.core.ml.audio.ming.Graph(
                          acc = acc,
                          file = aotFile,
                          backend = Backend.NPU,
                          signatures = com.clipstudio.core.ml.audio.ming.Graph.signaturesOf(role),
                          shareConstants = true,
                          constantInputs = constInputs,
                        )
                      }.getOrElse {
                        com.clipstudio.core.ml.audio.ming.Graph(
                          acc = acc,
                          file = baseFile,
                          backend = roleBackend,
                          signatures = com.clipstudio.core.ml.audio.ming.Graph.signaturesOf(role),
                          shareConstants = true,
                          constantInputs = constInputs,
                        )
                      }
                    } else {
                      com.clipstudio.core.ml.audio.ming.Graph(
                        acc = acc,
                        file = baseFile,
                        backend = roleBackend,
                        signatures = com.clipstudio.core.ml.audio.ming.Graph.signaturesOf(role),
                        shareConstants = true,
                        constantInputs = constInputs,
                      )
                    }
                  },
                )
                val anyNpu = engine.graphs.values.any { it.resolvedBackend == Backend.NPU }
                val anyGpu = engine.graphs.values.any {
                  it.resolvedBackend == Backend.GPU ||
                    it.resolvedBackend == Backend.GPU32 ||
                    it.resolvedBackend == Backend.GPU16A32
                }
                mingEngine = engine
                activeBundleDir = bundleDir
                activeSampleRateHz = HostMath.SAMPLE_RATE
                loadedRequestedBackend = accelerator
                activeBackendResolved = when {
                  anyNpu -> LlmBackend.NPU
                  anyGpu -> LlmBackend.GPU
                  else -> LlmBackend.CPU
                }
              }
              loadAttempt.onSuccess {
                _state.update {
                  it.copy(
                    isReady = true,
                    isLoading = false,
                    activeBundleId = bundleId,
                    backend = activeBackendResolved,
                    sampleRateHz = HostMath.SAMPLE_RATE,
                    lastError = null,
                    activeCapability = activeCapabilityFor(bundleId),
                  )
                }
              }.onFailure { err ->
                releaseLocked()
                _state.update { it.copy(isReady = false, isLoading = false, lastError = err.message) }
              }
              loadAttempt
            }

            ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
            ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT,
            -> {
              val runnerPresent = isOmniRunnerPackaged()
              if (!runnerPresent) {
                releaseLocked()
                val msg = "Audio TTS bundle '$bundleId' weights present, but libomni_runner.so is not yet packaged in APK jniLibs/arm64-v8a."
                _state.update { it.copy(isReady = false, isLoading = false, lastError = msg) }
                return@withLock Result.failure(IllegalStateException(msg))
              }
              activeBundleDir = bundleDir
              activeSampleRateHz = 24_000
              loadedRequestedBackend = accelerator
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
                  activeCapability = activeCapabilityFor(bundleId),
                )
              }
              Result.success(Unit)
            }

            else -> {
              releaseLocked()
              val err = "Unsupported Audio TTS bundleId '$bundleId'. Use Ming-3.0-tts-0.5B or Qwen3-TTS LiteRT bundles."
              _state.update { it.copy(isReady = false, isLoading = false, lastError = err) }
              Result.failure(IllegalArgumentException(err))
            }
          }
        }
      }
    } catch (c: CancellationException) {
      withContext(NonCancellable) {
        if (!_state.value.isReady) {
          memoryOrchestrator.finishPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
        }
      }
      throw c
    }
    if (result.isFailure && !_state.value.isReady) {
      memoryOrchestrator.finishPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
    }
    return result
  }

  override suspend fun enrollVoiceReference(
    referenceWavPath: String,
    referenceTranscript: String,
    profileId: String,
  ): Result<File> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.VOICE_ENROLLMENT)
    return try {
      withContext(dispatcher) {
        mutex.withLock {
          runCatching {
            val wavFile = File(referenceWavPath)
            require(wavFile.isFile && wavFile.length() > 44L) {
              "Reference voice clip missing or empty: $referenceWavPath"
            }
            val decoded = PcmAudioResampler.parsePcm16MonoWav(wavFile)
            val samples44k = if (decoded.sampleRateHz == MingVoiceEncoder.SAMPLE_RATE) {
              decoded.samples
            } else {
              com.clipstudio.core.ml.avatar.talkinghead.DittoHostMath.resampleSinc(
                decoded.samples,
                decoded.sampleRateHz,
                MingVoiceEncoder.SAMPLE_RATE,
              )
            }
            // Validate non-silence, trim edge dead air if needed, and normalize quiet mic takes
            // before overwriting any existing enrollment files.
            val wave = MingVoiceEncoder.prepareReferenceWaveform(samples44k, MingVoiceEncoder.SAMPLE_RATE)

            val enrollDir = File(context.filesDir, "enrollments/voice/$profileId").apply { mkdirs() }
            val modelDir = harnessRegistry.resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_MING_TTS)
            val missing = MingVoiceEncoder.missingFiles(modelDir)
            check(missing.isEmpty()) {
              "The voice cloning model is not installed on this phone yet (missing ${missing.joinToString()})."
            }
            // Encode to temporary files so a failed run never leaves a half-written clone behind.
            val outBin = File(enrollDir, MING_VOICE_BIN)
            val required = setOf(MING_VOICE_BIN, MING_VOICE_TXT, "ref_44k.wav", "ref_transcript.txt")
            val words = referenceTranscript.trim().replace(Regex("""\s+"""), " ")
            require(words.isNotEmpty()) { "Enter the words spoken in this recording." }
            com.clipstudio.core.ml.EnrollmentFiles(enrollDir, required + QWEN3_XVECTOR_BIN).use { files ->
              val tmpBin = File(files.stage, MING_VOICE_BIN)
              val tmpTxt = File(files.stage, MING_VOICE_TXT)
              val tmpRefWav = File(files.stage, "ref_44k.wav")
              _state.update { it.copy(voiceEnrollProgress = 0f) }
              val xnnCacheDir = File(persistentCacheRoot(), "litert_xnnpack").apply { mkdirs() }
              try {
                PcmAudioResampler.writePcm16MonoWav(tmpRefWav, MingVoiceEncoder.SAMPLE_RATE, wave)
                MingVoiceEncoder.encode(
                  env = sharedEnv,
                  dir = modelDir,
                  wave = wave,
                  transcript = words,
                  outBin = tmpBin,
                  outTxt = tmpTxt,
                  xnnPackCacheDir = xnnCacheDir,
                  onProgress = { p -> _state.update { it.copy(voiceEnrollProgress = p) } },
                )
                File(files.stage, "ref_transcript.txt").writeText(words)
                // When the exported Qwen3-TTS speaker encoder is installed on device, also enroll the
                // 1024-d x-vector beside Ming's clone so Qwen3-TTS zero-shot cloning uses the same recording.
                resolveSpeakerEncoderFile()?.let { qwenEncoder ->
                  runCatching {
                    val xvec = Qwen3VoiceEncoder.enrollSpeakerEmbedding(
                      env = sharedEnv,
                      speakerEncoderFile = qwenEncoder,
                      samples = wave,
                      sampleRateHz = MingVoiceEncoder.SAMPLE_RATE,
                    )
                    Qwen3VoiceEncoder.writeEmbeddingBin(File(files.stage, QWEN3_XVECTOR_BIN), xvec)
                  }.onFailure { File(files.stage, QWEN3_XVECTOR_BIN).delete() }
                }
                files.publish(required)
              } finally {
                _state.update { it.copy(voiceEnrollProgress = null) }
              }
            }
            _state.update {
              it.copy(
                enrolledSpeakerPath = outBin.absolutePath,
                lastError = null,
                activeCapability = activeCapabilityFor(it.activeBundleId),
              )
            }
            outBin
          }
        }
      }
    } finally {
      withContext(NonCancellable) {
        memoryOrchestrator.finishPhase(ActivePipelinePhase.VOICE_ENROLLMENT)
      }
    }
  }

  private fun resolveExpectedInputFloatCount(
    handle: CompiledGraphHandle,
    fallbackCount: Int,
  ): Int {
    val firstInput = handle.inputs.firstOrNull() ?: return fallbackCount.coerceAtLeast(1)
    val bufferCount = runCatching { firstInput.readFloat().size }.getOrNull()?.takeIf { it > 0 }
    return bufferCount ?: fallbackCount.coerceAtLeast(1)
  }

  override suspend fun synthesizeBeat(request: AudioSynthesisRequest): Result<AudioSynthesisResult> {
    if (request.text.isBlank()) {
      return Result.failure(IllegalArgumentException("Synthesis text must not be blank."))
    }
    if (!_state.value.isReady || _state.value.activeBundleId == null || activeBundleDir == null) {
      return Result.failure(
        IllegalStateException("No Audio TTS bundle loaded. Call loadBundle() with Ming-3.0 or Qwen3-TTS weights first."),
      )
    }
    memoryOrchestrator.enterPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
    val result = try {
      withContext(dispatcher) {
      mutex.withLock {
        val bundleId = _state.value.activeBundleId
        val bundleDir = activeBundleDir
        if (!_state.value.isReady || bundleId == null || bundleDir == null) {
          return@withLock Result.failure(
            IllegalStateException("No Audio TTS bundle loaded. Call loadBundle() with Ming-3.0 or Qwen3-TTS weights first."),
          )
        }

        val activeReq = ActiveSynthesis()
        activeSynthesis.set(activeReq)
        val synthContext = currentCoroutineContext()
        val cancelHook = synthContext[Job]?.invokeOnCompletion { cause ->
          if (cause is CancellationException) {
            activeReq.cancelFlag.set(true)
            activeReq.process.getAndSet(null)?.let { proc ->
              runCatching { if (proc.isAlive) proc.destroyForcibly() }
            }
          }
        }

        _state.update {
          it.copy(
            isSynthesizing = true,
            lastError = null,
            activeCapability = activeCapabilityFor(bundleId, request.languageTag),
          )
        }
        val startMs = System.currentTimeMillis()
        try {
          val outDir = File(context.filesDir, "tts").apply { mkdirs() }
          val beatTag = request.beatId?.let { "_${it.takeLast(8)}" } ?: ""
          val outWav = File(outDir, "neural_${request.clipId}${beatTag}_$startMs.wav")

          when (bundleId) {
            ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
            ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT,
            -> {
              val (usedBackend, usedVoiceId) = runOmniRunnerTts(
                bundleDir = bundleDir,
                text = request.text,
                languageTag = request.languageTag,
                speakerEmbeddingPath = request.speakerEmbeddingPath,
                backend = activeBackendResolved,
                outputWav = outWav,
                activeReq = activeReq,
              )
              val decoded = PcmAudioResampler.parsePcm16MonoWav(outWav)
              val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
              val usedCloned = !usedVoiceId.isNullOrBlank()
              val speakerLabel = if (usedCloned) {
                "Cloned Speaker ($usedVoiceId)"
              } else {
                "Built-in Qwen3 Studio Speaker"
              }
              Result.success(
                AudioSynthesisResult(
                  wavPath = outWav.absolutePath,
                  sampleRateHz = decoded.sampleRateHz,
                  durationMs = decoded.durationMs,
                  modelBundleId = bundleId,
                  backendUsed = usedBackend,
                  inferenceTimeMs = elapsed,
                  usedClonedSpeaker = usedCloned,
                  speakerLabel = speakerLabel,
                ),
              )
            }

            ModelHarnessRegistry.BUNDLE_MING_TTS -> {
              val engine = mingEngine ?: error("MingEngine is not initialized for $bundleId")
              val clonedVoice = loadMingVoiceClone(request.speakerEmbeddingPath)
              val ipLabel = if (clonedVoice != null) null else PromptContract.defaultVoiceForLanguage(request.languageTag)
              val samples = engine.synthesizeToPcm(
                text = request.text,
                languageId = request.languageTag,
                ip = ipLabel,
                cancelled = { activeReq.cancelFlag.get() || !synthContext.isActive },
                voice = clonedVoice,
              )
              require(samples.isNotEmpty()) {
                "Ming-3.0 generated zero PCM samples for '${request.beatId ?: request.clipId}'."
              }
              var sumSq = 0.0
              var peak = 0f
              var nonFinite = 0
              for (s in samples) {
                if (!s.isFinite()) {
                  nonFinite++
                } else {
                  val a = kotlin.math.abs(s)
                  if (a > peak) peak = a
                  sumSq += s.toDouble() * s.toDouble()
                }
              }
              val audioRms = kotlin.math.sqrt(sumSq / samples.size.coerceAtLeast(1))
              val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
              val estDurMs = (samples.size.toLong() * 1_000L) / HostMath.SAMPLE_RATE
              runCatching {
                android.util.Log.i(
                  "Ming3TTS",
                  "synthesized clip=${request.clipId} beat=${request.beatId} durMs=$estDurMs " +
                    "rms=${"%.4f".format(java.util.Locale.US, audioRms)} peak=${"%.4f".format(java.util.Locale.US, peak)} " +
                    "nonFinite=$nonFinite cloned=${clonedVoice != null} backend=$activeBackendResolved elapsedMs=$elapsed",
                )
              }
              require(nonFinite == 0) {
                "Ming-3.0 produced $nonFinite invalid audio samples for '${request.beatId ?: request.clipId}'."
              }
              require(audioRms >= 0.001 && peak >= 0.005f) {
                "Speech synthesis produced silent audio — re-record a clear voice sample in Clones and try again."
              }
              val mastered = PcmAudioResampler.masterBroadcastSpeech(samples, HostMath.SAMPLE_RATE)
              PcmAudioResampler.writePcm16MonoWav(outWav, HostMath.SAMPLE_RATE, mastered)
              val decoded = PcmAudioResampler.parsePcm16MonoWav(outWav)
              Result.success(
                AudioSynthesisResult(
                  wavPath = outWav.absolutePath,
                  sampleRateHz = decoded.sampleRateHz,
                  durationMs = decoded.durationMs,
                  modelBundleId = bundleId,
                  backendUsed = activeBackendResolved,
                  inferenceTimeMs = elapsed,
                  usedClonedSpeaker = clonedVoice != null,
                  speakerLabel = if (clonedVoice != null) "Cloned Voice" else "Ming Built-in ($ipLabel)",
                ),
              )
            }

            else -> {
              Result.failure(IllegalStateException("Unknown active bundle $bundleId"))
            }
          }
        } catch (t: Throwable) {
          if (t is CancellationException && !synthContext.isActive) {
            throw t
          }
          _state.update { it.copy(lastError = t.message) }
          Result.failure(t)
        } finally {
          cancelHook?.dispose()
          activeSynthesis.compareAndSet(activeReq, null)
          _state.update { it.copy(isSynthesizing = false) }
        }
      }
    }
    } catch (c: CancellationException) {
      withContext(NonCancellable) {
        if (!_state.value.isReady) {
          memoryOrchestrator.finishPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
        }
      }
      throw c
    }
    if (result.isFailure && !_state.value.isReady) {
      memoryOrchestrator.finishPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
    }
    return result
  }

  /**
   * The creator's encoded voice for Ming (`ming_voice.bin` + `ming_voice.txt`, written at enrollment
   * beside the path stored in the clone profile). Null when no voice clone is enrolled, so the
   * built-in voice is used; a clone whose files are unreadable is an error, never a silent swap.
   */
  private fun loadMingVoiceClone(speakerEmbeddingPath: String?): VoiceFile? {
    if (speakerEmbeddingPath.isNullOrBlank()) return null
    val dir = File(speakerEmbeddingPath).parentFile ?: return null
    val bin = File(dir, MING_VOICE_BIN)
    val txt = File(dir, MING_VOICE_TXT)
    check(bin.isFile && txt.isFile) {
      "Your voice clone has not been encoded for Ming-3.0 yet. Re-record it in Clone Studio."
    }
    return VoiceFile.load(bin, txt)
  }

  private suspend fun runOmniRunnerTts(
    bundleDir: File,
    text: String,
    languageTag: String,
    speakerEmbeddingPath: String?,
    backend: LlmBackend,
    outputWav: File,
    activeReq: ActiveSynthesis,
  ): Pair<LlmBackend, String?> {
    val runnerArg = resolveOmniRunnerArg()
      ?: error("libomni_runner.so is not packaged in APK jniLibs/arm64-v8a or nativeLibraryDir")
    val cacheDir = File(persistentCacheRoot(), "omni_tts_cache").apply { mkdirs() }
    val litertlmFile = File(bundleDir, "qwen3_tts_int4_v2.litertlm").takeIf { it.isFile }
    if (litertlmFile != null && !speakerEmbeddingPath.isNullOrBlank()) {
      error("Qwen3-TTS 0.6B uses a built-in female preset voice and does not support cloned voices. Use Ming-3.0 for your cloned voice.")
    }
    val modelArg = litertlmFile?.absolutePath ?: bundleDir.absolutePath
    val lang = languageTag.trim().ifBlank { "en" }

    // Only pass --voice when a directory bundle carries a matching Qwen3 voice pack under voices/<id>.bin
    val voiceId = if (litertlmFile == null && !speakerEmbeddingPath.isNullOrBlank()) {
      val candidate = File(speakerEmbeddingPath)
      if (candidate.name == MING_VOICE_BIN) {
        error("Your voice clone is encoded for Ming-3.0, not Qwen3-TTS. Switch Speech Engine to Ming 3.0 to use your cloned voice.")
      }
      val voicesDir = File(bundleDir, "voices")
      val stem = candidate.nameWithoutExtension
      when {
        candidate.isFile && candidate.parentFile?.canonicalPath == voicesDir.canonicalPath -> stem
        candidate.isFile && File(bundleDir, "speaker_encoder.tflite").isFile -> {
          voicesDir.mkdirs()
          val copied = File(voicesDir, "enrolled_voice.bin")
          candidate.copyTo(copied, overwrite = true)
          "enrolled_voice"
        }
        else -> error("Selected voice file '${candidate.name}' is not compatible with Qwen3-TTS.")
      }
    } else {
      null
    }

    val attempts = when (backend) {
      LlmBackend.GPU -> listOf(LlmBackend.GPU to "gpu", LlmBackend.CPU to "cpu")
      LlmBackend.CPU, LlmBackend.NPU -> listOf(LlmBackend.CPU to "cpu")
    }

    var lastError: String? = null
    for ((resolvedBackend, backendFlag) in attempts) {
      if (activeReq.cancelFlag.get() || !currentCoroutineContext().isActive) {
        throw CancellationException("Qwen3-TTS synthesis cancelled")
      }
      if (outputWav.exists()) outputWav.delete()
      val cmd = buildList {
        add("/system/bin/linker64")
        add(runnerArg)
        add("--model_name=qwen3-tts")
        add("--model_path=$modelArg")
        add("--backend=$backendFlag")
        add("--num_threads=4")
        add("--cache_dir=${cacheDir.absolutePath}")
        add("--language=$lang")
        if (!voiceId.isNullOrBlank()) {
          add("--voice=$voiceId")
        }
        add("--text=$text")
        add("--output_path=${outputWav.absolutePath}")
      }

      val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
      val logTail = StringBuilder()
      val reader = Thread {
        runCatching {
          proc.inputStream.bufferedReader().forEachLine { line ->
            synchronized(logTail) { logTail.appendLine(line) }
          }
        }
      }.apply { isDaemon = true; start() }

      awaitProcessCooperatively(proc, reader, activeReq)
      if (proc.exitValue() == 0 && outputWav.isFile && outputWav.length() > 44L) {
        return resolvedBackend to voiceId
      }
      val tail = synchronized(logTail) { logTail.toString() }
        .lines()
        .filter { it.isNotBlank() }
        .takeLast(5)
        .joinToString(" | ")
      lastError = "Qwen3-TTS omni_runner ($backendFlag) failed (exit=${proc.exitValue()}): $tail"
    }
    error(lastError ?: "Qwen3-TTS omni_runner failed")
  }

  internal suspend fun awaitProcessCooperatively(
    proc: Process,
    reader: Thread,
    activeReq: ActiveSynthesis,
    timeoutMinutes: Long = 10L,
  ) {
    activeReq.process.set(proc)
    try {
      val deadlineNs = System.nanoTime() + TimeUnit.MINUTES.toNanos(timeoutMinutes)
      while (true) {
        if (activeReq.cancelFlag.get() || !currentCoroutineContext().isActive) {
          runCatching { proc.destroyForcibly() }
          runCatching { proc.waitFor(1_000L, TimeUnit.MILLISECONDS) }
          runCatching { reader.join(500L) }
          throw CancellationException("Audio synthesis child process cancelled")
        }
        if (proc.waitFor(100L, TimeUnit.MILLISECONDS)) {
          if (activeReq.cancelFlag.get() || !currentCoroutineContext().isActive) {
            runCatching { reader.join(500L) }
            throw CancellationException("Audio synthesis child process cancelled")
          }
          break
        }
        if (System.nanoTime() >= deadlineNs) {
          runCatching { proc.destroyForcibly() }
          runCatching { reader.join(500L) }
          error("Qwen3-TTS omni_runner timed out after $timeoutMinutes minutes")
        }
      }
      runCatching { reader.join(2_000L) }
    } finally {
      activeReq.process.compareAndSet(proc, null)
      runCatching { if (proc.isAlive) proc.destroyForcibly() }
    }
  }

  internal fun trackActiveSynthesisForTest(activeReq: ActiveSynthesis?) {
    activeSynthesis.set(activeReq)
  }

  private fun resolveOmniRunnerArg(): String? {
    val extracted = File(context.applicationInfo.nativeLibraryDir, "libomni_runner.so")
    if (extracted.isFile && extracted.length() > 0L) {
      return extracted.absolutePath
    }
    val apkPaths = buildList {
      context.applicationInfo.sourceDir?.let { add(it) }
      context.applicationInfo.splitSourceDirs?.let { addAll(it) }
    }
    for (apkPath in apkPaths) {
      val apkFile = File(apkPath)
      if (!apkFile.isFile) continue
      val hasStoredEntry = runCatching {
        ZipFile(apkFile).use { zip ->
          val entry = zip.getEntry("lib/arm64-v8a/libomni_runner.so")
          entry != null && entry.method == ZipEntry.STORED
        }
      }.getOrDefault(false)
      if (hasStoredEntry) {
        return "$apkPath!/lib/arm64-v8a/libomni_runner.so"
      }
    }
    return null
  }

  private fun isOmniRunnerPackaged(): Boolean = resolveOmniRunnerArg() != null

  private fun compileWithFallback(
    modelFile: File,
    preferred: LlmBackend,
  ): Pair<CompiledGraphHandle, LlmBackend> {
    // Tensor G6 caveat: avoid JIT NPU unless AOT-compiled; cascade GPU -> CPU
    val cascade = when (preferred) {
      LlmBackend.NPU, LlmBackend.GPU -> listOf(LlmBackend.GPU, LlmBackend.CPU)
      LlmBackend.CPU -> listOf(LlmBackend.CPU)
    }
    val xnnCacheDir = File(persistentCacheRoot(), "litert_xnnpack").apply { mkdirs() }
    val xnnCache = File(xnnCacheDir, "${modelFile.name}-v1.xnnpack_cache")
    var lastError: Throwable? = null
    for (candidate in cascade) {
      var model: CompiledModel? = null
      var inputs: List<TensorBuffer> = emptyList()
      var outputs: List<TensorBuffer> = emptyList()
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
        model = CompiledModel.create(modelFile.absolutePath, options, sharedEnv)
        inputs = model.createInputBuffers()
        outputs = model.createOutputBuffers()
        return CompiledGraphHandle(model, inputs, outputs, accel) to candidate
      } catch (t: Throwable) {
        inputs.forEach { runCatching { it.close() } }
        outputs.forEach { runCatching { it.close() } }
        runCatching { model?.close() }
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

  private suspend fun unloadForMemoryBudget() {
    cancelSynthesis()
    withContext(dispatcher) {
      mutex.withLock {
        releaseLocked()
      }
    }
  }

  override suspend fun unload() {
    unloadForMemoryBudget()
    memoryOrchestrator.finishPhase(ActivePipelinePhase.AUDIO_TTS_SYNTH)
  }

  private fun releaseLocked() {
    runCatching { mingEngine?.close() }
    mingEngine = null
    activeBundleDir = null
    loadedRequestedBackend = null
    _state.update {
      it.copy(
        isReady = false,
        isLoading = false,
        isSynthesizing = false,
        activeBundleId = null,
        activeCapability = activeCapabilityFor(null),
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

  companion object {
    internal fun fitFloatBuffer(samples: FloatArray, expectedFloatCount: Int): FloatArray {
      val targetCount = expectedFloatCount.coerceAtLeast(1)
      if (samples.size == targetCount) return samples.copyOf()
      return FloatArray(targetCount).also { dst ->
        System.arraycopy(samples, 0, dst, 0, minOf(samples.size, targetCount))
      }
    }
  }
}

internal const val MING_VOICE_BIN = "ming_voice.bin"
internal const val MING_VOICE_TXT = "ming_voice.txt"
internal const val QWEN3_XVECTOR_BIN = "qwen3_xvector.bin"
