package com.clipstudio.core.ml.llm

import android.content.Context
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.MemoryManagedEngine
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LiteRtLlmEngine @Inject constructor(
  @ApplicationContext private val context: Context,
  private val memoryOrchestrator: MemoryBudgetOrchestrator,
  private val harnessRegistry: ModelHarnessRegistry,
) : LlmEngine, MemoryManagedEngine {

  override val engineKey: String = MemoryBudgetOrchestrator.KEY_LLM

  // Single-thread executor owns LiteRT-LM Engine & Conversation per SDK threading contract
  private val executor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "clipstudio-litertlm")
  }
  private val engineDispatcher = executor.asCoroutineDispatcher()
  private val mutex = Mutex()

  private class ActiveRequest(
    val cancelFlag: AtomicBoolean = AtomicBoolean(false),
    val conversation: AtomicReference<Conversation?> = AtomicReference(null),
  )

  private val autoLoadMutex = Mutex()
  private var engine: Engine? = null
  private var loadedRequestedBackend: LlmBackend? = null

  // Rewrite conversations are keyed by clip and reused across beats so the fixed system
  // instruction stays resident in the KV cache instead of being re-prefilled per rewrite.
  private var cachedRewriteConversation: Conversation? = null
  private var cachedRewriteConversationKey: String? = null
  private var cachedRewriteTurns: Int = 0

  // Per-request handle prevents cancelling request N from killing queued or subsequent request N+1
  private val activeRequest = AtomicReference<ActiveRequest?>(null)

  private val _state = MutableStateFlow(LlmEngineState())
  override val state: StateFlow<LlmEngineState> = _state.asStateFlow()

  init {
    memoryOrchestrator.register(this)
  }

  override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
    if (targetPhase == ActivePipelinePhase.AUDIO_TTS_SYNTH && memoryOrchestrator.allowCoResidentTextAndVoice) {
      return
    }
    if (targetPhase != ActivePipelinePhase.TEXT_GEN &&
      targetPhase != ActivePipelinePhase.IDLE
    ) {
      unloadForMemoryBudget()
    }
  }

  companion object {
    /** Max rewrites served by one cached conversation before its KV history is reset. */
    private const val MAX_REWRITE_TURNS_PER_CONVERSATION = 4

    fun isTensorG6AotModel(fileName: String): Boolean =
      fileName.contains("Tensor_G6", ignoreCase = true) ||
        fileName.contains("-tensor-g6", ignoreCase = true) ||
        fileName.contains("_G6", ignoreCase = true)

    fun isMediaTekAotModel(fileName: String): Boolean =
      fileName.contains("MediaTek_MT6991", ignoreCase = true) ||
        fileName.contains("-mediatek-mt6991", ignoreCase = true) ||
        fileName.contains("_MT6991", ignoreCase = true) ||
        fileName.contains(".mediatek.", ignoreCase = true)

    fun isNpuAotModel(fileName: String): Boolean =
      isTensorG6AotModel(fileName) || isMediaTekAotModel(fileName)

    fun sanitizeBackendForFile(fileName: String, requested: LlmBackend): LlmBackend = when {
      isNpuAotModel(fileName) -> LlmBackend.NPU
      requested == LlmBackend.NPU -> LlmBackend.GPU
      else -> requested
    }
  }

  private fun isNpuAotModel(file: File): Boolean = isNpuAotModel(file.name)

  private fun resolvePersistentCacheDir(): File {
    val baseDir = runCatching { context.noBackupFilesDir }.getOrNull() ?: context.filesDir
    val target = File(baseDir, "litert_lm_cache").apply { mkdirs() }
    // Preserve any already-compiled OpenCL/mldrift shader & weight caches from legacy cacheDir so
    // users never pay a 60-second cold recompile after upgrading.
    runCatching {
      context.cacheDir.listFiles { f ->
        f.isFile && (f.name.contains("mldrift", ignoreCase = true) || f.name.endsWith(".xnnpack_cache"))
      }?.forEach { legacy ->
        val dest = File(target, legacy.name)
        if (!dest.exists() || dest.length() == 0L) {
          legacy.renameTo(dest)
        }
      }
    }
    return target
  }

  private fun sanitizeBackendForFile(requested: LlmBackend, file: File): LlmBackend =
    sanitizeBackendForFile(fileName = file.name, requested = requested)

  override suspend fun autoLoadInstalledModel(preferredBackend: LlmBackend): Result<Unit> =
    autoLoadMutex.withLock {
      if (_state.value.isReady && engine != null) {
        return@withLock Result.success(Unit)
      }
      val socFamily = harnessRegistry.detectDeviceSocFamily()
      val orderedCandidates = buildList {
        // Gemma first: Qwen3 0.6B is too small to follow the 4-beat format and produced one-word
        // fields and echoed the format template when it was the default.
        if (socFamily == com.clipstudio.core.ml.harness.DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991) {
          add("gemma-4-E2B-it_MediaTek_MT6991.litertlm" to ("gemma-4-e2b-it-mediatek-mt6991-litertlm" to "Gemma 4 E2B IT (Dimensity MT6991 AOT)"))
        }
        if (socFamily == com.clipstudio.core.ml.harness.DeviceSocFamily.TENSOR_G6) {
          add("gemma-4-E2B-it_Google_Tensor_G6.litertlm" to ("gemma-4-e2b-it-tensor-g6-litertlm" to "Gemma 4 E2B IT (Tensor G6 AOT)"))
        }
        add("gemma-4-E2B-it.litertlm" to ("gemma-4-e2b-it-litertlm" to "Gemma 4 E2B IT (Studio Pro)"))
        add("Qwen3-0.6B.litertlm" to ("qwen3-0.6b-litertlm" to "Qwen3 0.6B (Fast Rewriter)"))
        add("Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm" to ("qwen3-0.6b-wi4b32-litertlm" to "Qwen3 0.6B (Compact)"))
      }
      var lastFailure: Result<Unit>? = null
      for ((fileName, meta) in orderedCandidates) {
        val file = harnessRegistry.resolveSingleFileModel(fileName)
        if (file != null) {
          val attempt = loadModel(
            modelId = meta.first,
            displayName = meta.second,
            modelPath = file.absolutePath,
            backend = sanitizeBackendForFile(preferredBackend, file),
          )
          if (attempt.isSuccess) {
            return@withLock attempt
          }
          lastFailure = attempt
        }
      }
      val anyLitertlm = listOf(harnessRegistry.appModelsRoot(), harnessRegistry.sideloadModelsRoot())
        .flatMap { dir ->
          dir.walkTopDown()
            .maxDepth(2)
            .filter { file ->
              file.isFile &&
                file.extension.equals("litertlm", ignoreCase = true) &&
                !file.name.contains("tts", ignoreCase = true) &&
                file.parentFile?.name?.startsWith("audio-", ignoreCase = true) != true &&
                file.parentFile?.name?.startsWith("video-", ignoreCase = true) != true &&
                (!isTensorG6AotModel(file.name) || socFamily == com.clipstudio.core.ml.harness.DeviceSocFamily.TENSOR_G6) &&
                (!isMediaTekAotModel(file.name) || socFamily == com.clipstudio.core.ml.harness.DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991)
            }
            .toList()
        }
      for (candidate in anyLitertlm) {
        val attempt = loadModel(
          modelId = candidate.nameWithoutExtension,
          displayName = candidate.name,
          modelPath = candidate.absolutePath,
          backend = sanitizeBackendForFile(preferredBackend, candidate),
        )
        if (attempt.isSuccess) {
          return@withLock attempt
        }
        lastFailure = attempt
      }
      lastFailure ?: Result.failure(IllegalStateException("No installed .litertlm weights found on device"))
    }

  override suspend fun loadModel(
    modelId: String,
    displayName: String,
    modelPath: String,
    backend: LlmBackend,
  ): Result<Unit> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.TEXT_GEN)
    val result = try {
      withContext(engineDispatcher) {
        mutex.withLock {
          val file = File(modelPath)
          if (!file.exists() || file.length() <= 0L) {
            val message = "Model file missing on device: ${file.name}. Download it in Model Manager."
            _state.update { it.copy(isLoading = false, lastError = message) }
            return@withLock Result.failure(IllegalArgumentException(message))
          }

          val effectiveBackend = sanitizeBackendForFile(backend, file)
          if (
            engine?.engineConfig?.modelPath == file.absolutePath &&
            (_state.value.backend == effectiveBackend || loadedRequestedBackend == effectiveBackend) &&
            _state.value.isReady
          ) {
            return@withLock Result.success(Unit)
          }

          releaseLocked()
          _state.update {
            it.copy(
              isLoading = true,
              lastError = null,
              backend = effectiveBackend,
            )
          }

          // SoC AOT containers (Google Tensor G6 / MediaTek Dimensity MT6991) hold compiled NPU
          // graphs and do not expose GPU/CPU `decode` signatures; run them strictly on NPU.
          val candidateBackends = when {
            isNpuAotModel(file.name) -> listOf(LlmBackend.NPU)
            effectiveBackend == LlmBackend.NPU -> listOf(LlmBackend.NPU, LlmBackend.GPU, LlmBackend.CPU)
            effectiveBackend == LlmBackend.GPU -> listOf(LlmBackend.GPU, LlmBackend.CPU)
            else -> listOf(LlmBackend.CPU)
          }

          val persistentCacheDir = resolvePersistentCacheDir()
          var lastThrowable: Throwable? = null
          for (candidate in candidateBackends) {
            try {
              val litertBackend = mapBackend(candidate)
              val config = EngineConfig(
                modelPath = file.absolutePath,
                backend = litertBackend,
                cacheDir = persistentCacheDir.absolutePath,
              )
              val initializedEngine = Engine(config).also { it.initialize() }
              engine = initializedEngine
              loadedRequestedBackend = effectiveBackend
              _state.update {
                it.copy(
                  isReady = true,
                  isLoading = false,
                  activeModelId = modelId,
                  activeModelName = displayName,
                  backend = candidate,
                  mode = LlmEngineMode.LITERT_ON_DEVICE,
                  lastError = null,
                )
              }
              return@withLock Result.success(Unit)
            } catch (t: Throwable) {
              lastThrowable = t
              releaseLocked()
            }
          }

          val err = lastThrowable?.message ?: "Failed to initialize LiteRT-LM engine"
          _state.update {
            it.copy(
              isReady = false,
              isLoading = false,
              mode = LlmEngineMode.STRUCTURED_FALLBACK,
              lastError = err,
            )
          }
          Result.failure(lastThrowable ?: IllegalStateException(err))
        }
      }
    } catch (c: CancellationException) {
      withContext(NonCancellable) {
        if (!_state.value.isReady) {
          memoryOrchestrator.finishPhase(ActivePipelinePhase.TEXT_GEN)
        }
      }
      throw c
    }
    if (result.isFailure && !_state.value.isReady) {
      memoryOrchestrator.finishPhase(ActivePipelinePhase.TEXT_GEN)
    }
    return result
  }

  private fun mapBackend(backend: LlmBackend): Backend = when (backend) {
    LlmBackend.CPU -> Backend.CPU()
    LlmBackend.GPU -> Backend.GPU()
    LlmBackend.NPU -> {
      val isolatedDispatchDir = com.clipstudio.core.ml.harness.NpuDispatchDirectoryResolver.resolve(
        context = context,
        socFamily = harnessRegistry.detectDeviceSocFamily(),
      ) ?: context.applicationInfo.nativeLibraryDir
      Backend.NPU(nativeLibraryDir = isolatedDispatchDir)
    }
  }

  override fun streamCompletion(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
  ): Flow<LlmTokenEvent> = streamCompletionInternal(
    prompt = prompt,
    systemInstruction = systemInstruction,
    samplerConfig = samplerConfig,
    stripThinking = true,
    sanitizeRewrite = false,
  )

  private fun streamCompletionInternal(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
    stripThinking: Boolean,
    sanitizeRewrite: Boolean,
    reuseConversationKey: String? = null,
  ): Flow<LlmTokenEvent> = callbackFlow {
    val myRequest = ActiveRequest()
    val job = launch(engineDispatcher) {
      mutex.withLock {
        if (myRequest.cancelFlag.get()) {
          throw CancellationException("Generation cancelled before start")
        }
        val loadedEngine = engine
        if (loadedEngine == null || !_state.value.isReady) {
          trySend(LlmTokenEvent.Failed("No on-device LiteRT-LM weights loaded"))
          close()
          return@withLock
        }

        activeRequest.set(myRequest)
        _state.update { it.copy(isGenerating = true, lastError = null) }
        val startNs = System.nanoTime()
        val rawBuilder = StringBuilder()
        var chunkCount = 0
        var lastTps = 0f
        var conversation: Conversation? = null
        // A reused conversation keeps the system instruction and prior turns in the KV cache, so
        // only the new user message is prefilled. Dropped on cancel/error: post-cancel state is
        // undefined, and a poisoned cache would leak into later rewrites.
        var keepConversationCached = false

        try {
          val effectiveReuseKey = reuseConversationKey?.let {
            "$it|${systemInstruction.hashCode()}|$samplerConfig"
          }
          val cached = cachedRewriteConversation
          conversation = if (
            effectiveReuseKey != null && cached != null &&
            cachedRewriteConversationKey == effectiveReuseKey &&
            cachedRewriteTurns < MAX_REWRITE_TURNS_PER_CONVERSATION && cached.isAlive
          ) {
            cachedRewriteTurns++
            keepConversationCached = true
            cached
          } else {
            if (cached != null) {
              runCatching { cached.close() }
              cachedRewriteConversation = null
              cachedRewriteConversationKey = null
              cachedRewriteTurns = 0
            }
            loadedEngine.createConversation(
              ConversationConfig(
                systemInstruction = Contents.of(systemInstruction),
                samplerConfig = SamplerConfig(
                  topK = samplerConfig.topK,
                  topP = samplerConfig.topP,
                  temperature = samplerConfig.temperature,
                ),
              ),
            ).also { created ->
              if (effectiveReuseKey != null) {
                cachedRewriteConversation = created
                cachedRewriteConversationKey = effectiveReuseKey
                cachedRewriteTurns = 1
                keepConversationCached = true
              }
            }
          }
          myRequest.conversation.set(conversation)
          if (myRequest.cancelFlag.get()) {
            runCatching { if (conversation.isAlive) conversation.cancelProcess() }
            throw CancellationException("Generation cancelled by user")
          }

          val stripper = if (stripThinking) SparkScriptParser.ThinkingStreamStripper() else null
          conversation.sendMessageAsync(prompt).collect { message ->
            if (myRequest.cancelFlag.get()) {
              runCatching { if (conversation.isAlive) conversation.cancelProcess() }
              throw CancellationException("Generation cancelled by user")
            }
            val rawDelta = message.toString()
            if (rawDelta.isNotEmpty()) {
              rawBuilder.append(rawDelta)
              chunkCount += 1
              val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000f).coerceAtLeast(0.05f)
              val tps = chunkCount / elapsedSec
              lastTps = tps
              _state.update { it.copy(tokensPerSecond = tps) }

              if (stripper != null) {
                val cleanDelta = stripper.accept(rawDelta)
                if (cleanDelta.isNotEmpty()) {
                  trySend(LlmTokenEvent.Delta(cleanDelta, tps))
                }
              } else {
                trySend(LlmTokenEvent.Delta(rawDelta, tps))
              }
            }
          }
          if (stripper != null) {
            val tail = stripper.finish()
            if (tail.isNotEmpty()) trySend(LlmTokenEvent.Delta(tail, lastTps))
          }

          val rawFull = rawBuilder.toString().trim()
          val finalText = when {
            sanitizeRewrite -> SparkScriptParser.cleanRewriteOutput(rawFull)
            stripThinking -> SparkScriptParser.stripThinkingAndMarkdown(rawFull)
            else -> rawFull
          }

          trySend(
            LlmTokenEvent.Completed(
              fullText = finalText,
              totalTokens = chunkCount,
              mode = LlmEngineMode.LITERT_ON_DEVICE,
            ),
          )
        } catch (e: CancellationException) {
          conversation?.let { conv ->
            runCatching { if (conv.isAlive) conv.cancelProcess() }
          }
          // A cancelled process leaves conversation state undefined: never reuse it. The single
          // close happens in finally (keepConversationCached now false).
          if (conversation != null && conversation === cachedRewriteConversation) {
            cachedRewriteConversation = null
            cachedRewriteConversationKey = null
            cachedRewriteTurns = 0
            keepConversationCached = false
          }
          throw e
        } catch (e: Exception) {
          // A failed turn leaves the cached conversation's KV state uncertain: never reuse it.
          if (conversation != null && conversation === cachedRewriteConversation) {
            cachedRewriteConversation = null
            cachedRewriteConversationKey = null
            cachedRewriteTurns = 0
            keepConversationCached = false
          }
          _state.update { it.copy(lastError = e.message) }
          trySend(LlmTokenEvent.Failed(e.message ?: "LiteRT-LM inference failed"))
        } finally {
          myRequest.conversation.set(null)
          if (keepConversationCached) {
            conversation?.let { conv ->
              if (conv === cachedRewriteConversation && conv.isAlive) {
                // healthy: stays open for the next rewrite of this clip
              } else {
                runCatching { conv.close() }
                if (cachedRewriteConversation === conv) {
                  cachedRewriteConversation = null
                  cachedRewriteConversationKey = null
                  cachedRewriteTurns = 0
                }
              }
            }
          } else {
            conversation?.let { conv ->
              runCatching { conv.close() }
            }
          }
          activeRequest.compareAndSet(myRequest, null)
          _state.update { it.copy(isGenerating = false) }
          close()
        }
      }
    }

    awaitClose {
      myRequest.cancelFlag.set(true)
      val conv = myRequest.conversation.get()
      if (conv != null && activeRequest.get() === myRequest) {
        executor.execute {
          val liveConv = myRequest.conversation.get()
          if (liveConv != null && liveConv.isAlive) {
            runCatching { liveConv.cancelProcess() }
          }
        }
      }
      job.cancel()
    }
  }

  override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> = withModelLoaded { sparkBeatsFlow(idea) }

  private fun sparkBeatsFlow(idea: String): Flow<LlmTokenEvent> {
    if (_state.value.isReady && engine != null) {
      val systemPrompt =
        "You are a broadcast news producer. Write exactly 4 lines, one per beat, in this order: " +
          "HOOK, CONTEXT, PROOF, TAKEAWAY. Each line has four parts separated by the | character: " +
          "the role name, a headline of 3 to 6 words, one or two complete narration sentences for " +
          "the voiceover, and a short description of what the video shows. Write real content " +
          "about the story. Never output the placeholder words HEADLINE, NARRATION or VISUAL_CUE. " +
          "No markdown, no think tags, no extra lines.\n" +
          "Example for the story \"A bakery gives away bread on Fridays\":\n" +
          "HOOK|Free bread every Friday|A neighborhood bakery is now handing out fresh loaves " +
          "every Friday, no questions asked.|Close-up of warm loaves passed across a counter."
      val userPrompt =
        "Turn this single-sentence story spark into 4 short-form vertical news video beats:\n$idea"
      return streamCompletionInternal(
        prompt = userPrompt,
        systemInstruction = systemPrompt,
        samplerConfig = LlmSamplerConfig(),
        stripThinking = true,
        sanitizeRewrite = false,
      )
    }

    return noModelLoaded()
  }

  override fun streamBeatRewrite(
    beat: StoryBeat,
    tone: RewriteTone,
    clipTitle: String,
  ): Flow<LlmTokenEvent> = withModelLoaded { beatRewriteFlow(beat, tone, clipTitle) }

  /**
   * The text model is unloaded whenever voice or avatar work needs the memory, and is not loaded
   * yet right after the app starts. Load the installed model first instead of reporting it missing.
   */
  private fun withModelLoaded(block: () -> Flow<LlmTokenEvent>): Flow<LlmTokenEvent> = flow {
    if (!(_state.value.isReady && engine != null)) {
      val loaded = autoLoadInstalledModel(LlmBackend.GPU)
      if (loaded.isFailure) {
        emit(LlmTokenEvent.Failed(loaded.exceptionOrNull()?.message ?: "The writing model could not be loaded."))
        return@flow
      }
    }
    emitAll(block())
  }

  private fun beatRewriteFlow(
    beat: StoryBeat,
    tone: RewriteTone,
    clipTitle: String,
  ): Flow<LlmTokenEvent> {
    if (_state.value.isReady && engine != null) {
      val systemPrompt =
        "You rewrite a single short-form news video beat. Output only the rewritten narration sentence with no quotes or preamble."
      val userPrompt =
        "Story: $clipTitle\nBeat role: ${beat.role.displayTitle}\nCurrent line: ${beat.narration}\n" +
          "Rewrite style: ${tone.instruction}"
      return streamCompletionInternal(
        prompt = userPrompt,
        systemInstruction = systemPrompt,
        samplerConfig = LlmSamplerConfig(),
        stripThinking = true,
        sanitizeRewrite = true,
        reuseConversationKey = beat.clipId,
      )
    }

    return noModelLoaded()
  }

  /** No text model on the device means no script: report it instead of inventing one. */
  private fun noModelLoaded(): Flow<LlmTokenEvent> = flow {
    emit(LlmTokenEvent.Failed("No text model is loaded on this phone. Open Models to install one."))
  }

  override fun cancelGeneration() {
    val current = activeRequest.get() ?: return
    current.cancelFlag.set(true)
    executor.execute {
      val conv = current.conversation.get()
      if (conv != null && conv.isAlive) {
        runCatching { conv.cancelProcess() }
      }
    }
  }

  private suspend fun unloadForMemoryBudget() {
    cancelGeneration()
    withContext(engineDispatcher) {
      mutex.withLock {
        releaseLocked()
      }
    }
  }

  override suspend fun unload() {
    unloadForMemoryBudget()
    memoryOrchestrator.finishPhase(ActivePipelinePhase.TEXT_GEN)
  }

  private fun releaseLocked() {
    activeRequest.getAndSet(null)?.let { current ->
      current.cancelFlag.set(true)
      current.conversation.getAndSet(null)?.let { conv ->
        runCatching { if (conv.isAlive) conv.cancelProcess() }
        if (conv !== cachedRewriteConversation) runCatching { conv.close() }
      }
    }
    cachedRewriteConversation?.let { runCatching { it.close() } }
    cachedRewriteConversation = null
    cachedRewriteConversationKey = null
    cachedRewriteTurns = 0
    _state.update { it.copy(isReady = false) }
    runCatching { engine?.close() }
    engine = null
    _state.update {
      it.copy(
        isReady = false,
        isLoading = false,
        isGenerating = false,
        activeModelId = null,
        activeModelName = "No script model loaded",
        mode = LlmEngineMode.UNINITIALIZED,
      )
    }
  }
}

object SparkScriptParser {
  private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
  private val UNOPENED_THINK_PREFIX_REGEX = Regex("^[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
  private val UNCLOSED_THINK_REGEX = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)
  private val PARTIAL_OPEN_THINK_SUFFIX_REGEX = Regex(
    "<(?:t(?:h(?:i(?:n(?:k)?)?)?)?)?$",
    RegexOption.IGNORE_CASE,
  )
  private val CODE_FENCE_REGEX = Regex("```[a-zA-Z0-9_-]*")
  private val TEMPLATE_PLACEHOLDERS = setOf("ROLE", "HEADLINE", "NARRATION", "VISUAL_CUE")
  private val LIST_PREFIX_REGEX = Regex("^(?:\\d+[.)]|[-*•])\\s+")

  fun stripThinkingAndMarkdown(raw: String): String {
    var cleaned = raw.replace(THINK_BLOCK_REGEX, "")
    if (cleaned.contains("</think>", ignoreCase = true)) {
      cleaned = cleaned.replace(UNOPENED_THINK_PREFIX_REGEX, "")
    }
    cleaned = cleaned.replace(UNCLOSED_THINK_REGEX, "")
    cleaned = cleaned.replace(PARTIAL_OPEN_THINK_SUFFIX_REGEX, "")
    cleaned = cleaned.replace(CODE_FENCE_REGEX, "")
    return cleaned.trim()
  }

  internal fun stripThinkingForStreamDelta(raw: String): String {
    var cleaned = raw.replace(THINK_BLOCK_REGEX, "")
    cleaned = cleaned.replace(UNCLOSED_THINK_REGEX, "")
    cleaned = cleaned.replace(PARTIAL_OPEN_THINK_SUFFIX_REGEX, "")
    cleaned = cleaned.replace(CODE_FENCE_REGEX, "")
    return cleaned.trimStart()
  }

  /**
   * Incremental equivalent of [stripThinkingForStreamDelta]: feed each raw model delta once and
   * receive only the newly emittable clean text. Runs in O(delta) per call (vs the O(output)
   * regex rescan of the whole stream the per-chunk batch call needed), holding back at most a few
   * characters that might complete a `<think>` / `</think>` tag or code fence in the next delta.
   * Emission matches the batch version: complete think blocks dropped, fence info strings dropped,
   * trailing partial tags dropped on [finish], leading whitespace trimmed before the first token.
   */
  class ThinkingStreamStripper {
    private val buf = StringBuilder()
    private var inThink = false
    private var strippingFenceInfo = false
    private var started = false

    fun accept(delta: String): String = process(delta, finalFlush = false)

    /** Flush at end of stream: emit held-back lone backticks, drop any partial tag tail. */
    fun finish(): String = process("", finalFlush = true)

    private fun process(delta: String, finalFlush: Boolean): String {
      buf.append(delta)
      val out = StringBuilder()
      var pos = 0
      var hold = 0
      val len = buf.length
      while (pos < len - hold) {
        if (inThink) {
          val close = indexOfIgnoreCase(buf, CLOSE_THINK, pos)
          if (close >= 0) {
            pos = close + CLOSE_THINK.length
            inThink = false
            continue
          }
          if (!finalFlush) hold = suffixPrefixOverlap(buf, CLOSE_THINK)
          pos = len - hold
          break
        }
        val c = buf[pos]
        if (strippingFenceInfo) {
          if (c.isLetterOrDigit() || c == '_' || c == '-') {
            pos++
            continue
          }
          strippingFenceInfo = false
        }
        if (c == '`') {
          var run = 0
          while (pos + run < len - hold && buf[pos + run] == '`') run++
          when {
            run >= 3 -> {
              strippingFenceInfo = true
              pos += run
            }
            pos + run == len && !finalFlush -> {
              hold += run
              pos = len - hold
            }
            else -> {
              if (emitChar(out, '`')) repeat(run - 1) { out.append('`') }
              pos += run
            }
          }
          continue
        }
        if (c == '<') {
          val rest = len - hold - pos
          when {
            rest >= OPEN_THINK.length &&
              buf.regionMatches(pos, OPEN_THINK, 0, OPEN_THINK.length, ignoreCase = true) -> {
              inThink = true
              pos += OPEN_THINK.length
            }
            !finalFlush && rest < OPEN_THINK.length &&
              OPEN_THINK.regionMatches(0, buf, pos, rest, ignoreCase = true) -> {
              hold += rest
              pos = len - hold
            }
            else -> {
              emitChar(out, c)
              pos++
            }
          }
          continue
        }
        emitChar(out, c)
        pos++
      }
      buf.delete(0, pos)
      if (finalFlush) buf.clear()
      return out.toString()
    }

    /** Leading whitespace is dropped until the first visible character, mirroring trimStart(). */
    private fun emitChar(out: StringBuilder, c: Char): Boolean {
      if (!started && c.isWhitespace()) return false
      started = true
      out.append(c)
      return true
    }

    companion object {
      private const val OPEN_THINK = "<think>"
      private const val CLOSE_THINK = "</think>"

      private fun indexOfIgnoreCase(sb: StringBuilder, needle: String, from: Int): Int {
        val max = sb.length - needle.length
        var i = from
        while (i <= max) {
          if (sb.regionMatches(i, needle, 0, needle.length, ignoreCase = true)) return i
          i++
        }
        return -1
      }

      /** Length of the longest suffix of [sb] that is a proper prefix of [needle]. */
      private fun suffixPrefixOverlap(sb: StringBuilder, needle: String): Int {
        val maxLen = minOf(sb.length, needle.length - 1)
        for (l in maxLen downTo 1) {
          if (needle.regionMatches(0, sb, sb.length - l, l, ignoreCase = true)) return l
        }
        return 0
      }
    }
  }

  fun cleanRewriteOutput(raw: String): String {
    val stripped = stripThinkingAndMarkdown(raw)
      .lines()
      .map { it.trim().replace("**", "") }
      .filter { it.isNotBlank() }
      .joinToString(" ")
      .replace(Regex("^(?:Rewritten|Narration|Output|Rewrite)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
      .trim()
    return stripped.removeSurrounding("\"").removeSurrounding("'").trim()
  }

  fun parsePartialBeats(clipId: String, partialOutput: String): List<StoryBeat> {
    val cleaned = stripThinkingAndMarkdown(partialOutput)
    val completedLines = cleaned.lines().dropLast(if (partialOutput.endsWith("\n")) 0 else 1)
    return completedLines
      .map { normalizeBeatLine(it) }
      .filter { it.contains("|") }
      .mapIndexedNotNull { idx, line -> parseSinglePipeLine(clipId, idx, line) }
  }

  fun parseBeats(clipId: String, rawOutput: String): List<StoryBeat> {
    val cleaned = stripThinkingAndMarkdown(rawOutput)
    val parsedLines = cleaned.lines()
      .map { normalizeBeatLine(it) }
      .filter { it.contains("|") }
      .mapIndexedNotNull { idx, line -> parseSinglePipeLine(clipId, idx, line) }

    // Only beats the model actually wrote; the caller reports a short script as a failure.
    return parsedLines.take(4)
  }

  private fun normalizeBeatLine(line: String): String {
    var trimmed = line.trim()
    trimmed = trimmed.replace(LIST_PREFIX_REGEX, "")
    trimmed = trimmed.replace("**", "")
    return trimmed.trim()
  }

  private fun parseSinglePipeLine(clipId: String, idx: Int, line: String): StoryBeat? {
    val parts = line.split("|").map { it.trim() }
    if (parts.size < 3) return null
    // A model that echoes the format template instead of writing content is not a beat.
    if (parts.drop(1).any { it.uppercase().replace(' ', '_') in TEMPLATE_PLACEHOLDERS }) return null
    val role = BeatRole.entries.firstOrNull {
      it.name.equals(parts[0], ignoreCase = true) ||
        it.displayTitle.equals(parts[0], ignoreCase = true)
    } ?: BeatRole.entries.getOrElse(idx) { BeatRole.TAKEAWAY }
    val narration = parts[2].ifBlank { return null }
    return StoryBeat(
      id = "beat_${clipId}_${idx + 1}",
      clipId = clipId,
      orderIndex = idx,
      role = role,
      headline = parts[1].ifBlank { role.displayTitle },
      narration = narration,
      visualCue = parts.getOrNull(3).orEmpty(),
      durationMs = role.defaultDurationMs,
    )
  }
}
