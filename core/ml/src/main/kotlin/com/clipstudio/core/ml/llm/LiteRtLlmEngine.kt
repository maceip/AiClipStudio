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

  private class ActiveRequest(
    val cancelFlag: AtomicBoolean = AtomicBoolean(false),
    val conversation: AtomicReference<Conversation?> = AtomicReference(null),
  )

  private val autoLoadMutex = Mutex()
  private var engine: Engine? = null

  // Per-request handle prevents cancelling request N from killing queued or subsequent request N+1
  private val activeRequest = AtomicReference<ActiveRequest?>(null)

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

  private fun isTensorG6AotModel(file: File): Boolean =
    file.name.contains("Tensor_G6", ignoreCase = true) || file.name.contains("_G6", ignoreCase = true)

  private fun sanitizeBackendForFile(requested: LlmBackend, file: File): LlmBackend =
    if (requested == LlmBackend.NPU && !isTensorG6AotModel(file)) LlmBackend.GPU else requested

  override suspend fun autoLoadInstalledModel(preferredBackend: LlmBackend): Result<Unit> =
    autoLoadMutex.withLock {
      if (_state.value.isReady && engine != null) {
        return@withLock Result.success(Unit)
      }
      val orderedCandidates = listOf(
        // Gemma first: Qwen3 0.6B is too small to follow the 4-beat format and produced one-word
        // fields and echoed the format template when it was the default.
        "gemma-4-E2B-it.litertlm" to ("gemma-4-e2b-it-litertlm" to "Gemma 4 E2B IT (Studio Pro)"),
        "gemma-4-E2B-it_Google_Tensor_G6.litertlm" to ("gemma-4-e2b-it-tensor-g6-litertlm" to "Gemma 4 E2B IT (Tensor G6 AOT)"),
        "Qwen3-0.6B.litertlm" to ("qwen3-0.6b-litertlm" to "Qwen3 0.6B (Fast Rewriter)"),
        "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm" to ("qwen3-0.6b-wi4b32-litertlm" to "Qwen3 0.6B (Compact)"),
      )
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
                file.parentFile?.name?.startsWith("video-", ignoreCase = true) != true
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
    return withContext(engineDispatcher) {
      mutex.withLock {
        val file = File(modelPath)
        if (!file.exists() || file.length() <= 0L) {
          val message = "Model file missing on device: ${file.name}. Download it in Model Manager."
          _state.update { it.copy(isLoading = false, lastError = message) }
          return@withContext Result.failure(IllegalArgumentException(message))
        }

        val effectiveBackend = sanitizeBackendForFile(backend, file)
        if (engine?.engineConfig?.modelPath == file.absolutePath && _state.value.backend == effectiveBackend && _state.value.isReady) {
          return@withContext Result.success(Unit)
        }

        releaseLocked()
        _state.update {
          it.copy(
            isLoading = true,
            lastError = null,
            backend = effectiveBackend,
          )
        }

        // Attempt preferred backend, falling back safely to GPU -> CPU if hardware delegate unavailable
        val candidateBackends = when (effectiveBackend) {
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
    stripThinking = true,
    sanitizeRewrite = false,
  )

  private fun streamCompletionInternal(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
    stripThinking: Boolean,
    sanitizeRewrite: Boolean,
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
        var emittedCleanLength = 0
        var chunkCount = 0
        var conversation: Conversation? = null

        try {
          conversation = loadedEngine.createConversation(
            ConversationConfig(
              systemInstruction = Contents.of(systemInstruction),
              samplerConfig = SamplerConfig(
                topK = samplerConfig.topK,
                topP = samplerConfig.topP,
                temperature = samplerConfig.temperature,
              ),
            ),
          )
          myRequest.conversation.set(conversation)
          if (myRequest.cancelFlag.get()) {
            runCatching { if (conversation.isAlive) conversation.cancelProcess() }
            throw CancellationException("Generation cancelled by user")
          }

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
              _state.update { it.copy(tokensPerSecond = tps) }

              if (stripThinking) {
                val cleanSoFar = SparkScriptParser.stripThinkingForStreamDelta(rawBuilder.toString())
                if (cleanSoFar.length > emittedCleanLength) {
                  val safeDelta = cleanSoFar.substring(emittedCleanLength)
                  emittedCleanLength = cleanSoFar.length
                  trySend(LlmTokenEvent.Delta(safeDelta, tps))
                }
              } else {
                trySend(LlmTokenEvent.Delta(rawDelta, tps))
              }
            }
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
          throw e
        } catch (e: Exception) {
          _state.update { it.copy(lastError = e.message) }
          trySend(LlmTokenEvent.Failed(e.message ?: "LiteRT-LM inference failed"))
        } finally {
          myRequest.conversation.set(null)
          conversation?.let { conv ->
            runCatching { conv.close() }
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

  override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> {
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
      return streamCompletionInternal(
        prompt = userPrompt,
        systemInstruction = systemPrompt,
        samplerConfig = LlmSamplerConfig(),
        stripThinking = true,
        sanitizeRewrite = true,
      )
    }

    return streamStructuredFallback(buildFallbackBeatRewrite(beat, tone))
  }

  private fun streamStructuredFallback(text: String): Flow<LlmTokenEvent> = flow {
    val myRequest = ActiveRequest()
    mutex.withLock {
      if (myRequest.cancelFlag.get()) throw CancellationException("Cancelled")
      activeRequest.set(myRequest)
      _state.update { it.copy(isGenerating = true, mode = LlmEngineMode.STRUCTURED_FALLBACK) }
      val words = text.split(" ")
      val startNs = System.nanoTime()
      val accumulated = StringBuilder()
      try {
        words.forEachIndexed { idx, word ->
          if (myRequest.cancelFlag.get()) throw CancellationException("Cancelled")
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
        activeRequest.compareAndSet(myRequest, null)
        _state.update { it.copy(isGenerating = false) }
      }
    }
  }.flowOn(engineDispatcher)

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

  override suspend fun unload() {
    cancelGeneration()
    withContext(engineDispatcher) {
      mutex.withLock {
        releaseLocked()
      }
    }
  }

  private fun releaseLocked() {
    activeRequest.getAndSet(null)?.let { current ->
      current.cancelFlag.set(true)
      current.conversation.getAndSet(null)?.let { conv ->
        runCatching { if (conv.isAlive) conv.cancelProcess() }
        runCatching { conv.close() }
      }
    }
    _state.update { it.copy(isReady = false) }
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
      visualCue = parts.getOrNull(3).orEmpty().ifBlank { "Cut to studio B-roll with lower-third." },
      durationMs = role.defaultDurationMs,
    )
  }
}
