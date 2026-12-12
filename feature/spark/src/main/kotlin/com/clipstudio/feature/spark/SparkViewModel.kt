package com.clipstudio.feature.spark

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.SparkScriptParser
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

data class SparkUiState(
  val draftClipId: String = "clip_${UUID.randomUUID().toString().take(8)}",
  val ideaInput: String = "",
  val deskTag: String = "BREAKING",
  val clipTitle: String = "",
  val beats: List<StoryBeat> = emptyList(),
  val isGeneratingBeats: Boolean = false,
  val streamingPreview: String = "",
  val rewritingBeatId: String? = null,
  val engineState: LlmEngineState = LlmEngineState(),
  val error: String? = null,
  val rewritingBeatIds: Set<String> = emptySet(),
  val queuedRewriteBeatIds: Set<String> = emptySet(),
  val activeRewriteTones: Map<String, RewriteTone> = emptyMap(),
  val beatErrors: Map<String, String> = emptyMap(),
)

sealed interface SparkIntent {
  data class SetInitialIdea(val idea: String) : SparkIntent
  data class UpdateIdea(val idea: String) : SparkIntent
  data class UpdateDeskTag(val tag: String) : SparkIntent
  data object GenerateBeats : SparkIntent
  data object CancelGeneration : SparkIntent
  data class CancelBeatRewrite(val beatId: String) : SparkIntent
  data class EditBeatHeadline(val beatId: String, val headline: String) : SparkIntent
  data class EditBeatNarration(val beatId: String, val narration: String) : SparkIntent
  data class EditBeatVisualCue(val beatId: String, val visualCue: String) : SparkIntent
  data class RewriteBeat(val beatId: String, val tone: RewriteTone) : SparkIntent
  data class MoveBeat(val fromIndex: Int, val toIndex: Int) : SparkIntent
  data object SaveAndOpenEditor : SparkIntent
  data object SaveAndRecordVoice : SparkIntent
  data object StartNewStory : SparkIntent
  data object DismissError : SparkIntent
}

sealed interface SparkEffect {
  data class NavigateToEditor(val clipId: String) : SparkEffect
  data class NavigateToVoice(val clipId: String) : SparkEffect
}

private data class QueuedRewriteRequest(
  val requestId: String,
  val beatId: String,
  val tone: RewriteTone,
  val clipTitle: String,
)

@HiltViewModel
class SparkViewModel : ViewModel {
  private val llmEngine: LlmEngine
  private val clipRepository: ClipRepository
  private val savedStateHandle: SavedStateHandle
  private val draftStore: SparkDraftStore
  private val modelRepository: ModelRepository?
  private val settingsRepository: SettingsRepository?

  private val json = Json { ignoreUnknownKeys = true }

  private val _uiState: MutableStateFlow<SparkUiState>
  val uiState: StateFlow<SparkUiState>

  private val _effects = MutableSharedFlow<SparkEffect>()
  val effects: SharedFlow<SparkEffect> = _effects.asSharedFlow()

  private var sparkGenerationJob: Job? = null
  private var activeRewriteJob: Job? = null
  private var activeRewritingBeatId: String? = null
  private var generationEpoch: Long = 0L
  private var isDraftClearedOnExit: Boolean = false
  private var isPersisting: Boolean = false

  private val rewriteChannel = Channel<QueuedRewriteRequest>(Channel.UNLIMITED)
  private val latestQueuedTokenByBeat = ConcurrentHashMap<String, String>()
  private val cancelledBeatIds = ConcurrentHashMap.newKeySet<String>()
  private val narrationModifiedBeatIds = ConcurrentHashMap.newKeySet<String>()

  @Inject
  constructor(
    llmEngine: LlmEngine,
    clipRepository: ClipRepository,
    savedStateHandle: SavedStateHandle,
    draftStore: SparkDraftStore,
    modelRepository: ModelRepository,
    settingsRepository: SettingsRepository,
  ) : super() {
    this.llmEngine = llmEngine
    this.clipRepository = clipRepository
    this.savedStateHandle = savedStateHandle
    this.draftStore = draftStore
    this.modelRepository = modelRepository
    this.settingsRepository = settingsRepository
    this._uiState = MutableStateFlow(restoreState(savedStateHandle, draftStore))
    this.uiState = _uiState.asStateFlow()
    initializeViewModel()
  }

  constructor(
    llmEngine: LlmEngine,
    clipRepository: ClipRepository,
    savedStateHandle: SavedStateHandle,
    draftStore: SparkDraftStore,
  ) : super() {
    this.llmEngine = llmEngine
    this.clipRepository = clipRepository
    this.savedStateHandle = savedStateHandle
    this.draftStore = draftStore
    this.modelRepository = null
    this.settingsRepository = null
    this._uiState = MutableStateFlow(restoreState(savedStateHandle, draftStore))
    this.uiState = _uiState.asStateFlow()
    initializeViewModel()
  }

  private fun initializeViewModel() {
    draftStore.publish(_uiState.value)
    viewModelScope.launch {
      llmEngine.state.collect { engine ->
        updateState(persist = false) { it.copy(engineState = engine) }
      }
    }
    viewModelScope.launch {
      if (!llmEngine.state.value.isReady && !llmEngine.state.value.isLoading) {
        val preferredBackend = runCatching {
          settingsRepository?.settings?.first()?.preferredBackend
        }.getOrNull() ?: LlmBackend.GPU
        val selectedModel = runCatching {
          modelRepository?.observeModels()?.first()?.firstOrNull { it.isSelected }
        }.getOrNull()
        val selectedFile = selectedModel?.localPath?.takeIf { it.isNotBlank() }?.let(::File)
          ?.takeIf { it.isFile && it.length() > 0L }
        if (selectedModel != null && selectedFile != null) {
          llmEngine.loadModel(
            modelId = selectedModel.id,
            displayName = selectedModel.displayName,
            modelPath = selectedFile.absolutePath,
            backend = preferredBackend,
          )
        } else {
          llmEngine.autoLoadInstalledModel(preferredBackend)
        }
      }
    }
    observeRoomVoiceoverSync()
    startRewriteQueueConsumer()
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  private fun observeRoomVoiceoverSync() {
    viewModelScope.launch {
      _uiState
        .map { it.draftClipId }
        .distinctUntilChanged()
        .flatMapLatest { clipId -> clipRepository.observeClip(clipId) }
        .collect { clip ->
          if (isDraftClearedOnExit) return@collect
          if (clip == null || clip.beats.isEmpty()) return@collect
          val current = _uiState.value
          if (current.isGeneratingBeats || current.beats.isEmpty()) return@collect

          val voiceByBeatId = clip.beats.associate { it.id to it.voiceoverPath }
          val hasVoiceChanges = current.beats.any { localBeat ->
            voiceByBeatId.containsKey(localBeat.id) &&
              localBeat.voiceoverPath != voiceByBeatId[localBeat.id]
          }
          if (hasVoiceChanges) {
            updateState(persist = true) { latest ->
              latest.copy(
                beats = latest.beats.map { localBeat ->
                  if (voiceByBeatId.containsKey(localBeat.id)) {
                    localBeat.copy(voiceoverPath = voiceByBeatId[localBeat.id])
                  } else {
                    localBeat
                  }
                },
              )
            }
          }
        }
    }
  }

  private fun startRewriteQueueConsumer() {
    viewModelScope.launch {
      for (request in rewriteChannel) {
        val latestToken = latestQueuedTokenByBeat[request.beatId]
        if (latestToken != null && latestToken != request.requestId) {
          continue
        }
        if (latestToken == null || cancelledBeatIds.remove(request.beatId)) {
          updateState(persist = false) { state ->
            state.copy(
              queuedRewriteBeatIds = state.queuedRewriteBeatIds - request.beatId,
              activeRewriteTones = if (request.beatId !in state.rewritingBeatIds) {
                state.activeRewriteTones - request.beatId
              } else {
                state.activeRewriteTones
              },
            )
          }
          continue
        }

        val currentTarget = _uiState.value.beats.firstOrNull { it.id == request.beatId }
        if (currentTarget == null) {
          updateState(persist = false) { state ->
            state.copy(
              queuedRewriteBeatIds = state.queuedRewriteBeatIds - request.beatId,
              activeRewriteTones = state.activeRewriteTones - request.beatId,
            )
          }
          continue
        }

        val originalNarration = currentTarget.narration
        val runEpoch = generationEpoch
        activeRewritingBeatId = request.beatId
        updateState(persist = false) { state ->
          val nextRewriting = state.rewritingBeatIds + request.beatId
          state.copy(
            queuedRewriteBeatIds = state.queuedRewriteBeatIds - request.beatId,
            rewritingBeatIds = nextRewriting,
            rewritingBeatId = nextRewriting.firstOrNull(),
            activeRewriteTones = state.activeRewriteTones + (request.beatId to request.tone),
            beatErrors = state.beatErrors - request.beatId,
            error = null,
          )
        }

        val job = viewModelScope.launch {
          val streamed = StringBuilder()
          var succeeded = false
          var failed = false
          try {
            llmEngine.streamBeatRewrite(currentTarget, request.tone, request.clipTitle).collect { event ->
              when (event) {
                is LlmTokenEvent.Delta -> {
                  streamed.append(event.text)
                  val rawSoFar = streamed.toString()
                  val previewText = SparkScriptParser.stripThinkingAndMarkdown(rawSoFar)
                  if (previewText.isNotBlank()) {
                    updateBeat(request.beatId, persist = false) { it.copy(narration = previewText) }
                  } else if (rawSoFar.contains("</think>", ignoreCase = true)) {
                    updateBeat(request.beatId, persist = false) { it.copy(narration = originalNarration) }
                  }
                }
                is LlmTokenEvent.Completed -> {
                  val cleaned = SparkScriptParser.cleanRewriteOutput(
                    event.fullText.ifBlank { streamed.toString() },
                  ).ifBlank { originalNarration }
                  succeeded = true
                  if (cleaned != originalNarration) {
                    narrationModifiedBeatIds.add(request.beatId)
                  }
                  updateBeat(request.beatId, persist = true) { beat ->
                    beat.copy(
                      narration = cleaned,
                      voiceoverPath = if (cleaned != originalNarration) null else beat.voiceoverPath,
                    )
                  }
                }
                is LlmTokenEvent.Failed -> {
                  failed = true
                  updateBeat(request.beatId, persist = false) { it.copy(narration = originalNarration) }
                  updateState(persist = false) { state ->
                    state.copy(beatErrors = state.beatErrors + (request.beatId to event.message))
                  }
                }
              }
            }
            if (!succeeded && !failed && generationEpoch == runEpoch) {
              updateBeat(request.beatId, persist = false) { it.copy(narration = originalNarration) }
            }
          } catch (c: CancellationException) {
            if (!succeeded && generationEpoch == runEpoch) {
              updateBeat(request.beatId, persist = false) { it.copy(narration = originalNarration) }
            }
            throw c
          } catch (t: Throwable) {
            if (!succeeded) {
              if (generationEpoch == runEpoch) {
                updateBeat(request.beatId, persist = false) { it.copy(narration = originalNarration) }
              }
              updateState(persist = false) { state ->
                state.copy(
                  beatErrors = state.beatErrors + (request.beatId to (t.message ?: "Rewrite failed")),
                )
              }
            }
          } finally {
            activeRewritingBeatId = null
            activeRewriteJob = null
            latestQueuedTokenByBeat.remove(request.beatId, request.requestId)
            updateState(persist = false) { state ->
              val nextRewriting = state.rewritingBeatIds - request.beatId
              val stillQueued = request.beatId in state.queuedRewriteBeatIds
              state.copy(
                rewritingBeatIds = nextRewriting,
                rewritingBeatId = nextRewriting.firstOrNull(),
                activeRewriteTones = if (stillQueued) state.activeRewriteTones else state.activeRewriteTones - request.beatId,
              )
            }
          }
        }
        activeRewriteJob = job
        job.join()
      }
    }
  }

  fun onIntent(intent: SparkIntent) {
    when (intent) {
      is SparkIntent.SetInitialIdea -> {
        isDraftClearedOnExit = false
        val trimmed = intent.idea.trim()
        val current = _uiState.value
        if (trimmed.isNotBlank()) {
          if (current.ideaInput.trim() != trimmed) {
            if (current.beats.isNotEmpty() || current.isGeneratingBeats) {
              cancelAllGenerationAndRewrites()
              narrationModifiedBeatIds.clear()
              draftStore.clear()
              updateState {
                SparkUiState(
                  ideaInput = trimmed,
                  engineState = it.engineState,
                )
              }
            } else {
              updateState { it.copy(ideaInput = trimmed, error = null) }
            }
            generateFourBeats()
          } else if (current.beats.isEmpty() && !current.isGeneratingBeats) {
            generateFourBeats()
          }
        }
      }
      SparkIntent.StartNewStory -> {
        isDraftClearedOnExit = false
        cancelAllGenerationAndRewrites()
        narrationModifiedBeatIds.clear()
        draftStore.clear()
        updateState { SparkUiState(engineState = it.engineState) }
      }
      is SparkIntent.UpdateIdea -> {
        isDraftClearedOnExit = false
        updateState { it.copy(ideaInput = intent.idea, error = null) }
      }
      is SparkIntent.UpdateDeskTag -> {
        isDraftClearedOnExit = false
        updateState { it.copy(deskTag = intent.tag) }
      }
      SparkIntent.GenerateBeats -> {
        isDraftClearedOnExit = false
        generateFourBeats()
      }
      SparkIntent.CancelGeneration -> {
        cancelAllGenerationAndRewrites()
      }
      is SparkIntent.CancelBeatRewrite -> cancelSingleBeatRewrite(intent.beatId)
      is SparkIntent.EditBeatHeadline -> {
        isDraftClearedOnExit = false
        updateBeat(intent.beatId) { it.copy(headline = intent.headline) }
      }
      is SparkIntent.EditBeatNarration -> {
        isDraftClearedOnExit = false
        val prev = _uiState.value.beats.firstOrNull { it.id == intent.beatId }?.narration
        val changed = prev != null && prev != intent.narration
        if (changed) {
          narrationModifiedBeatIds.add(intent.beatId)
        }
        updateBeat(intent.beatId) { beat ->
          beat.copy(
            narration = intent.narration,
            voiceoverPath = if (changed) null else beat.voiceoverPath,
          )
        }
      }
      is SparkIntent.EditBeatVisualCue -> {
        isDraftClearedOnExit = false
        updateBeat(intent.beatId) { it.copy(visualCue = intent.visualCue) }
      }
      is SparkIntent.RewriteBeat -> {
        isDraftClearedOnExit = false
        enqueueBeatRewrite(intent.beatId, intent.tone)
      }
      is SparkIntent.MoveBeat -> {
        isDraftClearedOnExit = false
        moveBeat(intent.fromIndex, intent.toIndex)
      }
      SparkIntent.SaveAndOpenEditor -> persistAndNavigate(toVoice = false)
      SparkIntent.SaveAndRecordVoice -> persistAndNavigate(toVoice = true)
      SparkIntent.DismissError -> updateState(persist = false) { it.copy(error = null) }
    }
  }

  private fun cancelAllGenerationAndRewrites() {
    latestQueuedTokenByBeat.clear()
    cancelledBeatIds.addAll(_uiState.value.queuedRewriteBeatIds)
    cancelledBeatIds.addAll(_uiState.value.rewritingBeatIds)
    llmEngine.cancelGeneration()
    sparkGenerationJob?.cancel()
    activeRewriteJob?.cancel()
    updateState(persist = false) {
      it.copy(
        isGeneratingBeats = false,
        rewritingBeatId = null,
        rewritingBeatIds = emptySet(),
        queuedRewriteBeatIds = emptySet(),
        activeRewriteTones = emptyMap(),
      )
    }
  }

  private fun cancelSingleBeatRewrite(beatId: String) {
    latestQueuedTokenByBeat.remove(beatId)
    cancelledBeatIds.add(beatId)
    if (activeRewritingBeatId == beatId) {
      llmEngine.cancelGeneration()
      activeRewriteJob?.cancel()
      updateState(persist = false) { state ->
        state.copy(
          queuedRewriteBeatIds = state.queuedRewriteBeatIds - beatId,
        )
      }
    } else {
      updateState(persist = false) { state ->
        state.copy(
          queuedRewriteBeatIds = state.queuedRewriteBeatIds - beatId,
          activeRewriteTones = state.activeRewriteTones - beatId,
        )
      }
    }
  }

  private fun moveBeat(fromIndex: Int, toIndex: Int) {
    val current = _uiState.value.beats
    if (fromIndex == toIndex) return
    if (fromIndex !in current.indices || toIndex !in current.indices) return
    val mutable = current.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    val reindexed = mutable.mapIndexed { idx, beat -> beat.copy(orderIndex = idx) }
    updateState { it.copy(beats = reindexed) }
  }

  private fun generateFourBeats() {
    val idea = _uiState.value.ideaInput.trim()
    if (idea.isBlank()) {
      updateState(persist = false) { it.copy(error = "Enter a one-sentence story spark first.") }
      return
    }
    cancelAllGenerationAndRewrites()
    generationEpoch += 1L
    val clipId = _uiState.value.draftClipId
    val suggestedTitle = idea.split(" ").take(8).joinToString(" ").replaceFirstChar { it.uppercase() }
    updateState {
      it.copy(
        isGeneratingBeats = true,
        streamingPreview = "",
        clipTitle = suggestedTitle,
        error = null,
        beatErrors = emptyMap(),
      )
    }

    sparkGenerationJob = viewModelScope.launch {
      val rawStream = StringBuilder()
      var completedOrFailed = false
      try {
        llmEngine.streamSparkBeats(idea).collect { event ->
          when (event) {
            is LlmTokenEvent.Delta -> {
              rawStream.append(event.text)
              val sanitizedPreview = SparkScriptParser.stripThinkingAndMarkdown(rawStream.toString())
              updateState(persist = false) {
                it.copy(streamingPreview = sanitizedPreview)
              }
            }
            is LlmTokenEvent.Completed -> {
              completedOrFailed = true
              val rawOutput = event.fullText.ifBlank { rawStream.toString() }
              val parsed = SparkScriptParser.parseBeats(clipId, rawOutput)
              updateState {
                it.copy(
                  beats = parsed,
                  isGeneratingBeats = false,
                  streamingPreview = "",
                  error = incompleteScriptError(parsed.size),
                )
              }
            }
            is LlmTokenEvent.Failed -> {
              completedOrFailed = true
              updateState(persist = false) { it.copy(isGeneratingBeats = false, error = event.message) }
            }
          }
        }
        if (!completedOrFailed && _uiState.value.isGeneratingBeats) {
          val fallbackText = rawStream.toString()
          if (fallbackText.isNotBlank()) {
            val parsed = SparkScriptParser.parseBeats(clipId, fallbackText)
            updateState {
              it.copy(
                beats = parsed,
                isGeneratingBeats = false,
                streamingPreview = "",
                error = incompleteScriptError(parsed.size),
              )
            }
          } else {
            updateState(persist = false) {
              it.copy(isGeneratingBeats = false, streamingPreview = "")
            }
          }
        }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateState(persist = false) {
          it.copy(isGeneratingBeats = false, error = t.message ?: "Spark generation failed")
        }
      }
    }
  }

  private fun enqueueBeatRewrite(beatId: String, tone: RewriteTone) {
    if (_uiState.value.beats.none { it.id == beatId }) return
    if (_uiState.value.isGeneratingBeats) return

    cancelledBeatIds.remove(beatId)
    val requestId = UUID.randomUUID().toString()
    latestQueuedTokenByBeat[beatId] = requestId

    // If re-tapped on the currently active beat, cancel just that beat's in-flight run so new tone takes over
    if (activeRewritingBeatId == beatId) {
      llmEngine.cancelGeneration()
      activeRewriteJob?.cancel()
    }

    updateState(persist = false) { state ->
      state.copy(
        queuedRewriteBeatIds = state.queuedRewriteBeatIds + beatId,
        activeRewriteTones = state.activeRewriteTones + (beatId to tone),
        beatErrors = state.beatErrors - beatId,
        error = null,
      )
    }

    rewriteChannel.trySend(
      QueuedRewriteRequest(
        requestId = requestId,
        beatId = beatId,
        tone = tone,
        clipTitle = _uiState.value.clipTitle,
      ),
    )
  }

  private fun updateBeat(
    beatId: String,
    persist: Boolean = true,
    transform: (StoryBeat) -> StoryBeat,
  ) {
    updateState(persist = persist) { state ->
      state.copy(
        beats = state.beats.map { beat -> if (beat.id == beatId) transform(beat) else beat },
      )
    }
  }

  private fun persistAndNavigate(toVoice: Boolean) {
    val state = _uiState.value
    if (state.beats.isEmpty() || state.isGeneratingBeats || isPersisting) return
    if (state.rewritingBeatIds.isNotEmpty() || state.queuedRewriteBeatIds.isNotEmpty()) {
      cancelAllGenerationAndRewrites()
    }
    val settledState = _uiState.value
    if (settledState.beats.isEmpty()) return
    isPersisting = true
    val modifiedBeatIdsSnapshot = narrationModifiedBeatIds.toSet()
    viewModelScope.launch {
      try {
        val safeBeats = settledState.beats.map { beat ->
          val safeHeadline = beat.headline.trim().ifBlank {
            beat.narration.trim()
              .split(Regex("\\s+"))
              .filter { it.isNotBlank() }
              .take(6)
              .joinToString(" ")
              .ifBlank { beat.role.displayTitle }
          }
          val safeVisualCue = beat.visualCue.trim().ifBlank {
            "Studio frame for ${beat.role.displayTitle.lowercase()}"
          }
          beat.copy(headline = safeHeadline, visualCue = safeVisualCue)
        }
        val saved = withContext(NonCancellable) {
          clipRepository.updateClipScriptPreservingMedia(
            clipId = settledState.draftClipId,
            title = settledState.clipTitle.ifBlank { settledState.ideaInput.take(48) },
            ideaPrompt = settledState.ideaInput.trim(),
            deskTag = settledState.deskTag.ifBlank { "BREAKING" },
            beats = safeBeats,
            clearVoiceoverBeatIds = modifiedBeatIdsSnapshot,
          )
        }
        narrationModifiedBeatIds.removeAll(modifiedBeatIdsSnapshot)
        if (toVoice) {
          _effects.emit(SparkEffect.NavigateToVoice(saved.id))
        } else {
          isDraftClearedOnExit = true
          draftStore.clear()
          _effects.emit(SparkEffect.NavigateToEditor(saved.id))
          val fresh = SparkUiState(engineState = _uiState.value.engineState)
          _uiState.value = fresh
          persistToSavedState(fresh)
        }
      } finally {
        isPersisting = false
      }
    }
  }

  private fun updateState(
    persist: Boolean = true,
    transform: (SparkUiState) -> SparkUiState,
  ) {
    val updated = _uiState.updateAndGet(transform)
    if (!isDraftClearedOnExit) {
      draftStore.publish(updated)
      if (persist) {
        persistToSavedState(updated)
      }
    }
  }

  private fun persistToSavedState(state: SparkUiState) {
    savedStateHandle[KEY_CLIP_ID] = state.draftClipId
    savedStateHandle[KEY_IDEA] = state.ideaInput
    savedStateHandle[KEY_DESK_TAG] = state.deskTag
    savedStateHandle[KEY_TITLE] = state.clipTitle
    savedStateHandle[KEY_BEATS_JSON] = runCatching {
      json.encodeToString(state.beats)
    }.getOrDefault("[]")
  }

  private fun restoreState(
    handle: SavedStateHandle,
    draftStore: SparkDraftStore,
  ): SparkUiState {
    if (handle.contains(KEY_CLIP_ID)) {
      val savedId = handle.get<String>(KEY_CLIP_ID) ?: "clip_${UUID.randomUUID().toString().take(8)}"
      val savedIdea = handle.get<String>(KEY_IDEA).orEmpty()
      val savedDesk = handle.get<String>(KEY_DESK_TAG) ?: "BREAKING"
      val savedTitle = handle.get<String>(KEY_TITLE).orEmpty()
      val savedBeatsJson = handle.get<String>(KEY_BEATS_JSON)
      val savedBeats = if (!savedBeatsJson.isNullOrBlank()) {
        runCatching { json.decodeFromString<List<StoryBeat>>(savedBeatsJson) }.getOrDefault(emptyList())
      } else {
        emptyList()
      }
      return SparkUiState(
        draftClipId = savedId,
        ideaInput = savedIdea,
        deskTag = savedDesk,
        clipTitle = savedTitle,
        beats = savedBeats,
      )
    }

    if (draftStore.hasActiveDraft()) {
      val restored = draftStore.state.value.copy(
        isGeneratingBeats = false,
        streamingPreview = "",
        rewritingBeatId = null,
        rewritingBeatIds = emptySet(),
        queuedRewriteBeatIds = emptySet(),
        activeRewriteTones = emptyMap(),
        error = null,
        beatErrors = emptyMap(),
      )
      persistToSavedState(restored)
      return restored
    }

    return SparkUiState()
  }

  private fun <T> MutableStateFlow<T>.updateAndGet(function: (T) -> T): T {
    while (true) {
      val prev = value
      val next = function(prev)
      if (compareAndSet(prev, next)) return next
    }
  }

  override fun onCleared() {
    rewriteChannel.close()
    if (!isDraftClearedOnExit) {
      val current = _uiState.value
      if (
        current.isGeneratingBeats ||
        current.rewritingBeatId != null ||
        current.rewritingBeatIds.isNotEmpty() ||
        current.queuedRewriteBeatIds.isNotEmpty()
      ) {
        draftStore.publish(
          current.copy(
            isGeneratingBeats = false,
            streamingPreview = "",
            rewritingBeatId = null,
            rewritingBeatIds = emptySet(),
            queuedRewriteBeatIds = emptySet(),
            activeRewriteTones = emptyMap(),
          ),
        )
      }
    }
    super.onCleared()
  }

  companion object {
    const val KEY_CLIP_ID = "spark_draft_clip_id"
    const val KEY_IDEA = "spark_idea_input"
    const val KEY_DESK_TAG = "spark_desk_tag"
    const val KEY_TITLE = "spark_clip_title"
    const val KEY_BEATS_JSON = "spark_beats_json"
  }

  private fun incompleteScriptError(beatCount: Int): String? =
    if (beatCount >= 4) null else "The model wrote $beatCount of 4 beats. Tap Generate to try again."
}
