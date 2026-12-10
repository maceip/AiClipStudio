package com.clipstudio.core.ml.llm

import android.content.Context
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
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LiteRtLlmEngine @Inject constructor(
  @ApplicationContext private val context: Context,
) : LlmEngine {

  // Single-thread executor owns LiteRT-LM Engine & Conversation per SDK threading contract
  private val executor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "clipstudio-litertlm")
  }
  private val engineDispatcher = executor.asCoroutineDispatcher()
  private val mutex = Mutex()

  private var engine: Engine? = null
  private var activeConversation: Conversation? = null
  private val cancelRequested = AtomicBoolean(false)

  private val _state = MutableStateFlow(LlmEngineState())
  override val state: StateFlow<LlmEngineState> = _state.asStateFlow()

  override suspend fun loadModel(
    modelId: String,
    displayName: String,
    modelPath: String,
    backend: LlmBackend,
  ): Result<Unit> = withContext(engineDispatcher) {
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

  private fun mapBackend(backend: LlmBackend): Backend = when (backend) {
    LlmBackend.CPU -> Backend.CPU()
    LlmBackend.GPU -> Backend.GPU()
    LlmBackend.NPU -> Backend.NPU(nativeLibraryDir = context.applicationInfo.nativeLibraryDir)
  }

  override fun streamCompletion(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
  ): Flow<LlmTokenEvent> = callbackFlow {
    cancelRequested.set(false)
    val job = launch(engineDispatcher) {
      mutex.withLock {
        val loadedEngine = engine
        if (loadedEngine == null || !_state.value.isReady) {
          trySend(LlmTokenEvent.Failed("No on-device LiteRT-LM weights loaded"))
          close()
          return@withLock
        }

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
            if (cancelRequested.get()) {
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

          trySend(
            LlmTokenEvent.Completed(
              fullText = builder.toString().trim(),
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
          _state.update { it.copy(isGenerating = false) }
          close()
        }
      }
    }

    awaitClose {
      cancelGeneration()
      job.cancel()
    }
  }

  override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> {
    if (_state.value.isReady && engine != null) {
      val systemPrompt =
        "You are a concise broadcast news producer. Return exactly 4 lines formatted as: " +
          "ROLE|HEADLINE|NARRATION|VISUAL_CUE where ROLE is HOOK, CONTEXT, PROOF, TAKEAWAY."
      val userPrompt =
        "Turn this single-sentence story spark into 4 short-form vertical news video beats:\n$idea"
      return streamCompletion(userPrompt, systemPrompt)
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
        "You rewrite a single short-form news video beat. Output only the rewritten narration sentence."
      val userPrompt =
        "Story: $clipTitle\nBeat role: ${beat.role.displayTitle}\nCurrent line: ${beat.narration}\n" +
          "Rewrite style: ${tone.instruction}"
      return streamCompletion(userPrompt, systemPrompt)
    }

    return streamStructuredFallback(buildFallbackBeatRewrite(beat, tone))
  }

  private fun streamStructuredFallback(text: String): Flow<LlmTokenEvent> = flow {
    cancelRequested.set(false)
    _state.update { it.copy(isGenerating = true, mode = LlmEngineMode.STRUCTURED_FALLBACK) }
    val words = text.split(" ")
    val startNs = System.nanoTime()
    val accumulated = StringBuilder()
    try {
      words.forEachIndexed { idx, word ->
        if (cancelRequested.get()) throw CancellationException("Cancelled")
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
      _state.update { it.copy(isGenerating = false) }
    }
  }.flowOn(engineDispatcher)

  override fun cancelGeneration() {
    cancelRequested.set(true)
    executor.execute {
      runCatching { activeConversation?.cancelProcess() }
    }
  }

  override suspend fun unload() = withContext(engineDispatcher) {
    mutex.withLock {
      releaseLocked()
    }
  }

  private suspend fun releaseLocked() {
    cancelRequested.set(true)
    _state.update { it.copy(isReady = false) }
    while (_state.value.isGenerating) {
      runCatching { activeConversation?.cancelProcess() }
      delay(60L)
    }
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
  fun parseBeats(clipId: String, rawOutput: String): List<StoryBeat> {
    val parsedLines = rawOutput.lines()
      .map { it.trim() }
      .filter { it.contains("|") }
      .mapIndexedNotNull { idx, line ->
        val parts = line.split("|").map { it.trim() }
        if (parts.size < 3) return@mapIndexedNotNull null
        val role = BeatRole.entries.firstOrNull {
          it.name.equals(parts[0], ignoreCase = true) ||
            it.displayTitle.equals(parts[0], ignoreCase = true)
        } ?: BeatRole.entries.getOrElse(idx) { BeatRole.TAKEAWAY }
        StoryBeat(
          id = "beat_${clipId}_${idx + 1}",
          clipId = clipId,
          orderIndex = idx,
          role = role,
          headline = parts[1].ifBlank { role.displayTitle },
          narration = parts[2],
          visualCue = parts.getOrNull(3).orEmpty().ifBlank { "Cut to studio B-roll with lower-third." },
          durationMs = role.defaultDurationMs,
        )
      }

    if (parsedLines.size == 4) return parsedLines

    val fallbackRoles = listOf(BeatRole.HOOK, BeatRole.CONTEXT, BeatRole.PROOF, BeatRole.TAKEAWAY)
    val sentences = rawOutput.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
    return fallbackRoles.mapIndexed { idx, role ->
      StoryBeat(
        id = "beat_${clipId}_${idx + 1}",
        clipId = clipId,
        orderIndex = idx,
        role = role,
        headline = "${role.displayTitle} beat",
        narration = sentences.getOrNull(idx) ?: rawOutput.take(140).ifBlank { "Draft ${role.displayTitle.lowercase()} narration." },
        visualCue = "Visual cue for ${role.displayTitle.lowercase()} segment.",
        durationMs = role.defaultDurationMs,
      )
    }
  }
}
