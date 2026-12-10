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
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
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

  private var engine: Engine? = null
  private var activeConversation: Conversation? = null

  // Per-request cancellation flag prevents cancelling request N from killing queued request N+1
  private val activeRequestCancelFlag = AtomicReference<AtomicBoolean?>(null)

  private val _state = MutableStateFlow(LlmEngineState())
  override val state: StateFlow<LlmEngineState> = _state.asStateFlow()

  init {
    memoryOrchestrator.register(this)
  }

  override suspend fun releaseForMemoryBudget(targetPhase: ActivePipelinePhase) {
    if (targetPhase == ActivePipelinePhase.AVATAR_ENROLLMENT ||
      targetPhase == ActivePipelinePhase.VIDEO_AVATAR_RENDER ||
      targetPhase == ActivePipelinePhase.VOICE_ENROLLMENT
    ) {
      unload()
    }
  }

  override suspend fun autoLoadInstalledModel(preferredBackend: LlmBackend): Result<Unit> {
    if (_state.value.isReady && engine != null) {
      return Result.success(Unit)
    }
    val orderedCandidates = listOf(
      "Qwen3-0.6B.litertlm" to ("qwen3-0.6b-litertlm" to "Qwen3 0.6B (Fast Rewriter)"),
      "gemma-4-E2B-it.litertlm" to ("gemma-4-e2b-it-litertlm" to "Gemma 4 E2B IT (Studio Pro)"),
      "gemma-4-E2B-it_Google_Tensor_G6.litertlm" to ("gemma-4-e2b-it-tensor-g6-litertlm" to "Gemma 4 E2B IT (Tensor G6 AOT)"),
      "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm" to ("qwen3-0.6b-wi4b32-litertlm" to "Qwen3 0.6B (Compact)"),
    )
    for ((fileName, meta) in orderedCandidates) {
      val file = harnessRegistry.resolveSingleFileModel(fileName)
      if (file != null) {
        return loadModel(
          modelId = meta.first,
          displayName = meta.second,
          modelPath = file.absolutePath,
          backend = preferredBackend,
        )
      }
    }
    val anyLitertlm = listOf(harnessRegistry.appModelsRoot(), harnessRegistry.sideloadModelsRoot())
      .flatMap { dir -> dir.walkTopDown().maxDepth(2).filter { it.isFile && it.extension == "litertlm" }.toList() }
      .firstOrNull()
    if (anyLitertlm != null) {
      return loadModel(
        modelId = anyLitertlm.nameWithoutExtension,
        displayName = anyLitertlm.name,
        modelPath = anyLitertlm.absolutePath,
        backend = preferredBackend,
      )
    }
    return Result.failure(IllegalStateException("No installed .litertlm weights found on device"))
  }

  override suspend fun loadModel(
    modelId: String,
    displayName: String,
    modelPath: String,
    backend: LlmBackend,
  ): Result<Unit> {
    memoryOrchestrator.enterPhase(ActivePipelinePhase.TEXT_GEN)
    return withContext(engineDispatcher) {
      mutex.withLock {
        val file = File(modelPath)
        if (!file.exists() || file.length() <= 0L) {
          val message = "Model file missing on device: ${file.name}. Download it in Model Manager."
          _state.update { it.copy(isLoading = false, lastError = message) }
          return@withContext Result.failure(IllegalArgumentException(message))
        }

        if (engine?.engineConfig?.modelPath == modelPath && _state.value.backend == backend && _state.value.isReady) {
          return@withContext Result.success(Unit)
        }

        releaseLocked()
        _state.update {
          it.copy(
            isLoading = true,
            lastError = null,
            backend = backend,
          )
        }

        // Attempt preferred backend, falling back safely to GPU -> CPU if hardware delegate unavailable
        val candidateBackends = when (backend) {
          LlmBackend.NPU -> listOf(LlmBackend.NPU, LlmBackend.GPU, LlmBackend.CPU)
          LlmBackend.GPU -> listOf(LlmBackend.GPU, LlmBackend.CPU)
          LlmBackend.CPU -> listOf(LlmBackend.CPU)
        }

        var lastThrowable: Throwable? = null
        for (candidate in candidateBackends) {
          try {
            val litertBackend = mapBackend(candidate)
            val config = EngineConfig(
              modelPath = file.absolutePath,
              backend = litertBackend,
              cacheDir = context.cacheDir.absolutePath,
            )
            val initializedEngine = Engine(config).also { it.initialize() }
            engine = initializedEngine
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
            return@withContext Result.success(Unit)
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
  }

  private fun mapBackend(backend: LlmBackend): Backend = when (backend) {
    LlmBackend.CPU -> Backend.CPU()
    LlmBackend.GPU -> Backend.GPU()
    LlmBackend.NPU -> Backend.NPU(nativeLibraryDir = context.applicationInfo.nativeLibraryDir)
  }

  override fun streamCompletion(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
  ): Flow<LlmTokenEvent> = streamCompletionInternal(
    prompt = prompt,
    systemInstruction = systemInstruction,
    samplerConfig = samplerConfig,
    sanitizeRewrite = false,
  )

  private fun streamCompletionInternal(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
    sanitizeRewrite: Boolean,
  ): Flow<LlmTokenEvent> = callbackFlow {
    val myCancelFlag = AtomicBoolean(false)
    val job = launch(engineDispatcher) {
      mutex.withLock {
        val loadedEngine = engine
        if (loadedEngine == null || !_state.value.isReady) {
          trySend(LlmTokenEvent.Failed("No on-device LiteRT-LM weights loaded"))
          close()
          return@withLock
        }

        activeRequestCancelFlag.set(myCancelFlag)
        _state.update { it.copy(isGenerating = true, lastError = null) }
        val startNs = System.nanoTime()
        val builder = StringBuilder()
        var chunkCount = 0

        try {
          activeConversation?.close()
          val conversation = loadedEngine.createConversation(
            ConversationConfig(
              systemInstruction = Contents.of(systemInstruction),
              samplerConfig = SamplerConfig(
                topK = samplerConfig.topK,
                topP = samplerConfig.topP,
                temperature = samplerConfig.temperature,
              ),
            ),
          )
          activeConversation = conversation

          conversation.sendMessageAsync(prompt).collect { message ->
            if (myCancelFlag.get()) {
              conversation.cancelProcess()
              throw CancellationException("Generation cancelled by user")
            }
            val delta = message.toString()
            if (delta.isNotEmpty()) {
              builder.append(delta)
              chunkCount += 1
              val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000f).coerceAtLeast(0.05f)
              val tps = chunkCount / elapsedSec
              _state.update { it.copy(tokensPerSecond = tps) }
              trySend(LlmTokenEvent.Delta(delta, tps))
            }
          }

          val rawFull = builder.toString().trim()
          val finalText = if (sanitizeRewrite) {
            SparkScriptParser.cleanRewriteOutput(rawFull)
          } else {
            rawFull
          }

          trySend(
            LlmTokenEvent.Completed(
              fullText = finalText,
              totalTokens = chunkCount,
              mode = LlmEngineMode.LITERT_ON_DEVICE,
            ),
          )
        } catch (e: CancellationException) {
          activeConversation?.cancelProcess()
          throw e
        } catch (e: Exception) {
          _state.update { it.copy(lastError = e.message) }
          trySend(LlmTokenEvent.Failed(e.message ?: "LiteRT-LM inference failed"))
        } finally {
          runCatching { activeConversation?.close() }
          activeConversation = null
          activeRequestCancelFlag.compareAndSet(myCancelFlag, null)
          _state.update { it.copy(isGenerating = false) }
          close()
        }
      }
    }

    awaitClose {
      myCancelFlag.set(true)
      if (activeRequestCancelFlag.get() === myCancelFlag) {
        executor.execute {
          runCatching { activeConversation?.cancelProcess() }
        }
      }
      job.cancel()
    }
  }

  override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> {
    if (_state.value.isReady && engine != null) {
      val systemPrompt =
        "You are a concise broadcast news producer. Return exactly 4 lines formatted as: " +
          "ROLE|HEADLINE|NARRATION|VISUAL_CUE where ROLE is HOOK, CONTEXT, PROOF, TAKEAWAY. " +
          "Do not wrap in markdown or think tags."
      val userPrompt =
        "Turn this single-sentence story spark into 4 short-form vertical news video beats:\n$idea"
      return streamCompletionInternal(userPrompt, systemPrompt, LlmSamplerConfig(), sanitizeRewrite = false)
    }

    return streamStructuredFallback(buildFallbackSparkOutput(idea))
  }

  override fun streamBeatRewrite(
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
      return streamCompletionInternal(userPrompt, systemPrompt, LlmSamplerConfig(), sanitizeRewrite = true)
    }

    return streamStructuredFallback(buildFallbackBeatRewrite(beat, tone))
  }

  private fun streamStructuredFallback(text: String): Flow<LlmTokenEvent> = flow {
    val myCancelFlag = AtomicBoolean(false)
    mutex.withLock {
      activeRequestCancelFlag.set(myCancelFlag)
      _state.update { it.copy(isGenerating = true, mode = LlmEngineMode.STRUCTURED_FALLBACK) }
      val words = text.split(" ")
      val startNs = System.nanoTime()
      val accumulated = StringBuilder()
      try {
        words.forEachIndexed { idx, word ->
          if (myCancelFlag.get()) throw CancellationException("Cancelled")
          val piece = if (idx == words.lastIndex) word else "$word "
          accumulated.append(piece)
          val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000f).coerceAtLeast(0.05f)
          val tps = (idx + 1) / elapsedSec
          _state.update { it.copy(tokensPerSecond = tps) }
          emit(LlmTokenEvent.Delta(piece, tps))
          delay(22L)
        }
        emit(
          LlmTokenEvent.Completed(
            fullText = accumulated.toString().trim(),
            totalTokens = words.size,
            mode = LlmEngineMode.STRUCTURED_FALLBACK,
          ),
        )
      } finally {
        activeRequestCancelFlag.compareAndSet(myCancelFlag, null)
        _state.update { it.copy(isGenerating = false) }
      }
    }
  }.flowOn(engineDispatcher)

  override fun cancelGeneration() {
    activeRequestCancelFlag.get()?.set(true)
    executor.execute {
      runCatching { activeConversation?.cancelProcess() }
    }
  }

  override suspend fun unload() {
    cancelGeneration()
    withContext(engineDispatcher) {
      mutex.withLock {
        releaseLocked()
      }
    }
  }

  private fun releaseLocked() {
    activeRequestCancelFlag.get()?.set(true)
    _state.update { it.copy(isReady = false) }
    runCatching { activeConversation?.cancelProcess() }
    runCatching { activeConversation?.close() }
    activeConversation = null
    runCatching { engine?.close() }
    engine = null
    _state.update {
      it.copy(
        isReady = false,
        isLoading = false,
        isGenerating = false,
        activeModelId = null,
        activeModelName = "No weights loaded (Structured Studio Fallback)",
        mode = LlmEngineMode.STRUCTURED_FALLBACK,
      )
    }
  }

  private fun buildFallbackSparkOutput(idea: String): String {
    val clean = idea.trim().removeSuffix(".")
    val focus = clean.ifBlank { "New local transit upgrade cuts commute times across downtown" }
    return listOf(
      "${BeatRole.HOOK.name}|Breaking shift hits today|Here is what just changed: $focus, and residents will feel it immediately.|Punchy opening frame with chartreuse headline lower-third.",
      "${BeatRole.CONTEXT.name}|How we got here|Behind the headline, planners spent months aligning local infrastructure, funding, and neighborhood logistics around this rollout.|Mid-shot B-roll cutaway with clean timeline callout.",
      "${BeatRole.PROOF.name}|The numbers that matter|Early rollout telemetry confirms measurable gains in speed, reliability, and day-to-day cost savings across participating blocks.|Data proof overlay card with source verification badge.",
      "${BeatRole.TAKEAWAY.name}|What happens next|Watch the next thirty days closely as neighboring districts decide whether to adopt the exact same playbook.|Anchor close-up with closing news ticker.",
    ).joinToString("\n")
  }

  private fun buildFallbackBeatRewrite(beat: StoryBeat, tone: RewriteTone): String {
    val base = beat.narration.trim()
    return when (tone) {
      RewriteTone.PUNCHIER -> "Right now: ${base.replaceFirstChar { it.lowercase() }} — and the impact starts immediately."
      RewriteTone.CALMER -> "Stepping back, ${base.replaceFirstChar { it.lowercase() }} with a steady transition planned for residents."
      RewriteTone.SHORTER -> base.split(" ").take(12).joinToString(" ").trimEnd(',', ';', '.') + "."
      RewriteTone.MORE_FORMAL -> "According to official reports, ${base.replaceFirstChar { it.lowercase() }}"
    }
  }
}

object SparkScriptParser {
  private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
  private val UNCLOSED_THINK_REGEX = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)
  private val CODE_FENCE_REGEX = Regex("```[a-zA-Z0-9_-]*")
  private val LIST_PREFIX_REGEX = Regex("^(?:\\d+[.)]|[-*•])\\s+")

  fun stripThinkingAndMarkdown(raw: String): String {
    var cleaned = raw.replace(THINK_BLOCK_REGEX, "")
    cleaned = cleaned.replace(UNCLOSED_THINK_REGEX, "")
    cleaned = cleaned.replace(CODE_FENCE_REGEX, "")
    return cleaned.trim()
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

    if (parsedLines.size == 4) return parsedLines
    if (parsedLines.size > 4) return parsedLines.take(4)

    val fallbackRoles = listOf(BeatRole.HOOK, BeatRole.CONTEXT, BeatRole.PROOF, BeatRole.TAKEAWAY)
    val sentences = cleaned.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
    return fallbackRoles.mapIndexed { idx, role ->
      parsedLines.getOrNull(idx)?.copy(orderIndex = idx, role = role) ?: StoryBeat(
        id = "beat_${clipId}_${idx + 1}",
        clipId = clipId,
        orderIndex = idx,
        role = role,
        headline = "${role.displayTitle} beat",
        narration = sentences.getOrNull(idx)?.trim()
          ?: cleaned.take(140).ifBlank { "Draft ${role.displayTitle.lowercase()} narration." },
        visualCue = "Visual cue for ${role.displayTitle.lowercase()} segment.",
        durationMs = role.defaultDurationMs,
      )
    }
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
      visualCue = parts.getOrNull(3).orEmpty().ifBlank { "Cut to studio B-roll with lower-third." },
      durationMs = role.defaultDurationMs,
    )
  }
}
