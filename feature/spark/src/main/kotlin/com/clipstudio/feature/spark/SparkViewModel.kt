package com.clipstudio.feature.spark

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.SparkScriptParser
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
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

/** The dictation state. A transcript is always a draft the person reviews; nothing is submitted. */
data class DictationState(
  val capturing: Boolean = false,
  val draft: String = "",
  val ready: Boolean = false,
  val unavailableReason: String? = null,
)

/** A rewrite the model proposed. It is inert until the person accepts it. */
data class RewriteProposal(
  val beatId: String,
  val tone: RewriteTone,
  val original: String,
  val proposed: String,
  val streaming: Boolean,
)

/** The sentence currently being typed, and the wording it started from. */
data class SentenceEditState(
  val beatId: String,
  val sentenceIndex: Int,
  val baseline: String,
)

/** One reorder, kept so it can be undone. */
data class MoveRecord(val fromIndex: Int, val toIndex: Int)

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
  // The one operation pattern: every slow action is presented by the shared presenter.
  val generateOperation: OperationRecord? = null,
  val anglesOperation: OperationRecord? = null,
  val saveOperation: OperationRecord? = null,
  val rewriteOperations: Map<String, OperationRecord> = emptyMap(),
  // 002 Speak the idea
  val dictation: DictationState = DictationState(),
  // 003 Choose an opening
  val anglesVisible: Boolean = false,
  val angleProposals: List<String> = emptyList(),
  val anglesSourceIdea: String = "",
  // 006 Make it speakable
  val sentenceEdit: SentenceEditState? = null,
  // 006/007: the wording each beat was generated with, so only changed words are highlighted
  val originalNarrations: Map<String, String> = emptyMap(),
  // 007 Accept a rewrite
  val rewriteProposals: Map<String, RewriteProposal> = emptyMap(),
  val narrationHistory: Map<String, List<String>> = emptyMap(),
  // 005 Move a beat
  val moveHistory: List<MoveRecord> = emptyList(),
  // 008 Bring your own voice
  val identityPromptVisible: Boolean = false,
  val creatorReady: Boolean = false,
  val hasSavedCreator: Boolean = false,
  val creatorDisplayName: String = "",
  // 076 Make the next clip
  val nextClipVisible: Boolean = false,
  val nextClipIdea: String = "",
  val nextClipRepair: SparkRepair? = null,
  val preparedDraftClipId: String? = null,
  // 080 Start from an Android request
  val appFunctionEntry: SparkAppFunctionEntry? = null,
  val appFunctionLoading: Boolean = false,
  // The saved creator a second project starts with.
  val creatorId: String? = null,
  // The scroll position survives leaving the Spark tab.
  val scrollOffsetPx: Int = 0,
) {
  /** True when there is a draft to continue. */
  val hasActiveDraft: Boolean
    get() = ideaInput.isNotBlank() || clipTitle.isNotBlank() || beats.isNotEmpty()
}

sealed interface SparkIntent {
  data class SetInitialIdea(val idea: String) : SparkIntent
  data class UpdateIdea(val idea: String) : SparkIntent
  data class UpdateDeskTag(val tag: String) : SparkIntent
  data object GenerateBeats : SparkIntent
  data object WriteManually : SparkIntent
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

  // 002 Speak the idea
  data object StartDictation : SparkIntent
  data class DictationPartial(val text: String) : SparkIntent
  data class DictationFinished(val text: String) : SparkIntent
  data class DictationFailed(val reason: String) : SparkIntent
  data object DictationPermissionDenied : SparkIntent
  data class UpdateDictationDraft(val text: String) : SparkIntent
  data object UseDictatedWords : SparkIntent
  data object DiscardDictation : SparkIntent

  // 003 Choose an opening
  data object OpenAngles : SparkIntent
  data object CloseAngles : SparkIntent
  data class UseAngle(val index: Int) : SparkIntent
  data object RestoreOriginalIdea : SparkIntent

  // 005 Move a beat
  data object UndoMove : SparkIntent

  // 006 Make it speakable
  data class BeginSentenceEdit(val beatId: String, val sentenceIndex: Int) : SparkIntent
  data class EditSentence(val beatId: String, val sentenceIndex: Int, val text: String) : SparkIntent
  data object EndSentenceEdit : SparkIntent
  data class SplitSentenceHere(val beatId: String, val sentenceIndex: Int, val caret: Int? = null) : SparkIntent

  // 007 Accept a rewrite
  data class AcceptRewrite(val beatId: String) : SparkIntent
  data class RejectRewrite(val beatId: String) : SparkIntent
  data class RestorePreviousVersion(val beatId: String) : SparkIntent

  // 008 Bring your own voice
  data object MakeMyClip : SparkIntent
  data object SetUpMyVoice : SparkIntent
  data object UseSavedCreator : SparkIntent
  data object BackToScript : SparkIntent

  // 076 Make the next clip
  data object OpenNextClip : SparkIntent
  data object CloseNextClip : SparkIntent
  data class UpdateNextClipIdea(val idea: String) : SparkIntent
  data object StartNextProject : SparkIntent
  data object RepairNextClipDependency : SparkIntent
  data object ContinueDraft : SparkIntent
  data object ResumePreparedDraft : SparkIntent

  // 080 Start from an Android request
  data class OpenAppFunctionEntry(val clipId: String) : SparkIntent
  data object CloseAppFunctionEntry : SparkIntent
  data object ReviewAppFunctionDraft : SparkIntent
  data object FindAppFunctionInSpark : SparkIntent

  // The scroll position survives leaving the Spark tab.
  data class UpdateScrollOffset(val offsetPx: Int) : SparkIntent
}

sealed interface SparkEffect {
  data class NavigateToEditor(val clipId: String) : SparkEffect
  data class NavigateToVoice(val clipId: String) : SparkEffect

  /** Open the missing creator setup step from the project, keeping the draft and the return address. */
  data class OpenCreatorSetup(val clipId: String) : SparkEffect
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
  private val creatorCloneStore: CreatorCloneStore?

  private val json = Json { ignoreUnknownKeys = true }

  private val _uiState: MutableStateFlow<SparkUiState>
  val uiState: StateFlow<SparkUiState>

  private val _effects = MutableSharedFlow<SparkEffect>()
  val effects: SharedFlow<SparkEffect> = _effects.asSharedFlow()

  private val _entryEffects = MutableSharedFlow<SparkEntryEffect>()
  val entryEffects: SharedFlow<SparkEntryEffect> = _entryEffects.asSharedFlow()

  private var sparkGenerationJob: Job? = null
  private var activeRewriteJob: Job? = null
  private var activeRewritingBeatId: String? = null
  private var anglesJob: Job? = null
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
    creatorCloneStore: CreatorCloneStore,
  ) : super() {
    this.llmEngine = llmEngine
    this.clipRepository = clipRepository
    this.savedStateHandle = savedStateHandle
    this.draftStore = draftStore
    this.modelRepository = modelRepository
    this.settingsRepository = settingsRepository
    this.creatorCloneStore = creatorCloneStore
    this._uiState = MutableStateFlow(restoreState(savedStateHandle, draftStore))
    this.uiState = _uiState.asStateFlow()
    initializeViewModel()
  }

  constructor(
    llmEngine: LlmEngine,
    clipRepository: ClipRepository,
    savedStateHandle: SavedStateHandle,
    draftStore: SparkDraftStore,
    creatorCloneStore: CreatorCloneStore? = null,
  ) : super() {
    this.llmEngine = llmEngine
    this.clipRepository = clipRepository
    this.savedStateHandle = savedStateHandle
    this.draftStore = draftStore
    this.modelRepository = null
    this.settingsRepository = null
    this.creatorCloneStore = creatorCloneStore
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
      creatorCloneStore?.profile?.collect { profile ->
        val saved = profile.hasVoiceClone || profile.hasVideoClone
        updateState(persist = false) {
          it.copy(
            creatorReady = profile.hasVoiceClone && profile.hasVideoClone,
            hasSavedCreator = saved,
            creatorDisplayName = profile.voiceDisplayName,
            // A second project starts with the saved creator, never with a new enrollment.
            creatorId = if (saved) profile.avatarProfileId else null,
          )
        }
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
              rewriteProposals = state.rewriteProposals - request.beatId,
              rewriteOperations = state.rewriteOperations - request.beatId,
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

        // The proposal starts from the wording as it is now. Nothing is applied until it is accepted.
        val originalNarration = currentTarget.narration
        val runEpoch = generationEpoch
        val operationId = "rewrite-${request.beatId}-${request.requestId}"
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
            rewriteProposals = state.rewriteProposals + (
              request.beatId to RewriteProposal(
                beatId = request.beatId,
                tone = request.tone,
                original = originalNarration,
                proposed = "",
                streaming = true,
              )
              ),
            rewriteOperations = state.rewriteOperations + (
              request.beatId to OperationRecord(
                id = operationId,
                targetRevision = state.draftClipId,
                phase = OperationPhase.PENDING,
                verb = "Writing a ${request.tone.label.lowercase()} version…",
                allowedActions = setOf(OperationAction.CANCEL),
              )
              ),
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
                    updateProposal(request.beatId) { it.copy(proposed = previewText, streaming = true) }
                  }
                }
                is LlmTokenEvent.Completed -> {
                  val cleaned = SparkScriptParser.cleanRewriteOutput(
                    event.fullText.ifBlank { streamed.toString() },
                  ).ifBlank { originalNarration }
                  succeeded = true
                  updateProposal(request.beatId) { it.copy(proposed = cleaned, streaming = false) }
                  updateState(persist = false) { state ->
                    state.copy(
                      rewriteOperations = state.rewriteOperations - request.beatId,
                    )
                  }
                }
                is LlmTokenEvent.Failed -> {
                  failed = true
                  updateState(persist = false) { state ->
                    state.copy(
                      beatErrors = state.beatErrors + (request.beatId to event.message),
                      rewriteProposals = state.rewriteProposals - request.beatId,
                      rewriteOperations = state.rewriteOperations + (
                        request.beatId to OperationRecord(
                          id = operationId,
                          targetRevision = state.draftClipId,
                          phase = OperationPhase.FAILED,
                          verb = "Writing a ${request.tone.label.lowercase()} version…",
                          message = "Couldn’t write that version. Your wording is unchanged.",
                          allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
                        )
                        ),
                    )
                  }
                }
              }
            }
            if (!succeeded && !failed && generationEpoch == runEpoch) {
              updateState(persist = false) { state ->
                state.copy(rewriteProposals = state.rewriteProposals - request.beatId)
              }
            }
          } catch (c: CancellationException) {
            if (!succeeded && generationEpoch == runEpoch) {
              updateState(persist = false) { state ->
                state.copy(rewriteProposals = state.rewriteProposals - request.beatId)
              }
            }
            throw c
          } catch (t: Throwable) {
            if (!succeeded) {
              updateState(persist = false) { state ->
                state.copy(
                  beatErrors = state.beatErrors + (request.beatId to (t.message ?: "Rewrite failed")),
                  rewriteProposals = state.rewriteProposals - request.beatId,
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
                rewriteOperations = if (succeeded) state.rewriteOperations - request.beatId else state.rewriteOperations,
              )
            }
          }
        }
        activeRewriteJob = job
        job.join()
      }
    }
  }

  private fun updateProposal(beatId: String, transform: (RewriteProposal) -> RewriteProposal) {
    updateState(persist = false) { state ->
      val current = state.rewriteProposals[beatId] ?: return@updateState state
      state.copy(rewriteProposals = state.rewriteProposals + (beatId to transform(current)))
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
                  creatorReady = it.creatorReady,
                  hasSavedCreator = it.hasSavedCreator,
                  creatorDisplayName = it.creatorDisplayName,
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
        updateState {
          SparkUiState(
            engineState = it.engineState,
            creatorReady = it.creatorReady,
            hasSavedCreator = it.hasSavedCreator,
            creatorDisplayName = it.creatorDisplayName,
          )
        }
      }
      is SparkIntent.UpdateIdea -> {
        isDraftClearedOnExit = false
        updateState { it.copy(ideaInput = intent.idea, error = null) }
      }
      is SparkIntent.UpdateDeskTag -> {
        isDraftClearedOnExit = false
        updateState { it.copy(deskTag = intent.tag) }
      }
      SparkIntent.WriteManually -> {
        val state = _uiState.value
        if (state.beats.isNotEmpty() || state.isGeneratingBeats || state.ideaInput.isBlank()) return
        isDraftClearedOnExit = false
        val beats = com.clipstudio.core.model.BeatRole.entries.mapIndexed { index, role ->
          StoryBeat(
            id = "manual-${UUID.randomUUID()}",
            clipId = state.draftClipId,
            orderIndex = index,
            role = role,
            headline = "",
            narration = if (index == 0) state.ideaInput.trim() else "",
            visualCue = "",
          )
        }
        updateState {
          it.copy(beats = beats, generateOperation = null, error = null, streamingPreview = "", anglesVisible = false)
        }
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
      SparkIntent.DismissError -> updateState(persist = false) { it.copy(error = null, generateOperation = null) }

      // 002 Speak the idea --------------------------------------------------------------
      SparkIntent.StartDictation -> updateState(persist = false) {
        it.copy(dictation = DictationState(capturing = true, draft = "", ready = false, unavailableReason = null))
      }
      is SparkIntent.DictationPartial -> updateState(persist = false) { state ->
        if (!state.dictation.capturing) state
        else state.copy(dictation = state.dictation.copy(draft = intent.text))
      }
      is SparkIntent.DictationFinished -> updateState(persist = false) { state ->
        state.copy(
          dictation = DictationState(
            capturing = false,
            draft = intent.text.trim(),
            ready = intent.text.isNotBlank(),
            unavailableReason = null,
          ),
        )
      }
      is SparkIntent.DictationFailed -> updateState(persist = false) { state ->
        state.copy(dictation = state.dictation.copy(capturing = false, unavailableReason = intent.reason))
      }
      SparkIntent.DictationPermissionDenied -> updateState(persist = false) { state ->
        state.copy(
          dictation = state.dictation.copy(
            capturing = false,
            unavailableReason = "Microphone access is off. Allow it in Android settings, or type instead.",
          ),
        )
      }
      is SparkIntent.UpdateDictationDraft -> updateState(persist = false) { state ->
        state.copy(dictation = state.dictation.copy(draft = intent.text, ready = intent.text.isNotBlank()))
      }
      SparkIntent.UseDictatedWords -> {
        val words = _uiState.value.dictation.draft.trim()
        if (words.isNotBlank()) {
          // Typed text is never replaced: the transcript is appended to what is already there.
          updateState { state ->
            val existing = state.ideaInput.trim()
            val merged = if (existing.isBlank()) words else "$existing $words"
            state.copy(ideaInput = merged, error = null, dictation = DictationState())
          }
        } else {
          updateState(persist = false) { it.copy(dictation = DictationState()) }
        }
      }
      SparkIntent.DiscardDictation -> updateState(persist = false) { it.copy(dictation = DictationState()) }

      // 003 Choose an opening ------------------------------------------------------------
      SparkIntent.OpenAngles -> openAngles()
      SparkIntent.CloseAngles -> updateState(persist = false) {
        it.copy(anglesVisible = false, angleProposals = emptyList(), anglesOperation = null)
      }
      is SparkIntent.UseAngle -> {
        val proposal = _uiState.value.angleProposals.getOrNull(intent.index)
        if (proposal != null) {
          val hadBeats = _uiState.value.beats.isNotEmpty()
          updateState { state ->
            state.copy(
              ideaInput = proposal,
              anglesVisible = false,
              angleProposals = emptyList(),
              anglesOperation = null,
              error = null,
            )
          }
          // The first angle leads straight to the beats. With beats already written, the opening is
          // only substituted: replacing a script is never silent.
          if (!hadBeats) generateFourBeats()
        }
      }
      SparkIntent.RestoreOriginalIdea -> updateState { state ->
        if (state.anglesSourceIdea.isBlank()) state
        else state.copy(ideaInput = state.anglesSourceIdea, anglesVisible = false, angleProposals = emptyList())
      }

      // 005 Move a beat ------------------------------------------------------------------
      SparkIntent.UndoMove -> {
        val last = _uiState.value.moveHistory.lastOrNull()
        if (last != null) {
          updateState { it.copy(moveHistory = it.moveHistory.dropLast(1)) }
          moveBeat(last.toIndex, last.fromIndex, record = false)
        }
      }

      // 006 Make it speakable ------------------------------------------------------------
      is SparkIntent.BeginSentenceEdit -> {
        val beat = _uiState.value.beats.firstOrNull { it.id == intent.beatId }
        val span = beat?.let { splitSentences(it.narration).getOrNull(intent.sentenceIndex) }
        if (span != null) {
          updateState(persist = false) {
            it.copy(sentenceEdit = SentenceEditState(intent.beatId, intent.sentenceIndex, span.text))
          }
        }
      }
      is SparkIntent.EditSentence -> {
        val beat = _uiState.value.beats.firstOrNull { it.id == intent.beatId } ?: return
        val spans = splitSentences(beat.narration)
        val span = spans.getOrNull(intent.sentenceIndex) ?: return
        val updated = replaceSentence(beat.narration, span, intent.text)
        if (updated != beat.narration) {
          narrationModifiedBeatIds.add(intent.beatId)
          updateBeat(intent.beatId) { it.copy(narration = updated, voiceoverPath = null) }
        }
      }
      SparkIntent.EndSentenceEdit -> updateState(persist = false) { it.copy(sentenceEdit = null) }
      is SparkIntent.SplitSentenceHere -> {
        val beat = _uiState.value.beats.firstOrNull { it.id == intent.beatId } ?: return
        val span = splitSentences(beat.narration).getOrNull(intent.sentenceIndex) ?: return
        val updated = splitSentenceAt(beat.narration, span, intent.caret)
        if (updated != beat.narration) {
          narrationModifiedBeatIds.add(intent.beatId)
          updateBeat(intent.beatId) { it.copy(narration = updated, voiceoverPath = null) }
        }
        // The beat count never changes; the sentence indexes do, so the editor closes.
        updateState(persist = false) { it.copy(sentenceEdit = null) }
      }

      // 007 Accept a rewrite -------------------------------------------------------------
      is SparkIntent.AcceptRewrite -> {
        val proposal = _uiState.value.rewriteProposals[intent.beatId] ?: return
        narrationModifiedBeatIds.add(intent.beatId)
        updateBeat(intent.beatId) { beat ->
          beat.copy(narration = proposal.proposed, voiceoverPath = null)
        }
        updateState { state ->
          state.copy(
            rewriteProposals = state.rewriteProposals - intent.beatId,
            rewriteOperations = state.rewriteOperations - intent.beatId,
            narrationHistory = state.narrationHistory +
              (intent.beatId to (state.narrationHistory[intent.beatId].orEmpty() + proposal.original)),
          )
        }
      }
      is SparkIntent.RejectRewrite -> updateState { state ->
        // Rejecting a proposal leaves the project exactly as it was.
        state.copy(
          rewriteProposals = state.rewriteProposals - intent.beatId,
          rewriteOperations = state.rewriteOperations - intent.beatId,
        )
      }
      is SparkIntent.RestorePreviousVersion -> {
        val previous = _uiState.value.narrationHistory[intent.beatId]?.lastOrNull() ?: return
        val beat = _uiState.value.beats.firstOrNull { it.id == intent.beatId } ?: return
        narrationModifiedBeatIds.add(intent.beatId)
        updateBeat(intent.beatId) { it.copy(narration = previous, voiceoverPath = null) }
        updateState { state ->
          state.copy(
            narrationHistory = state.narrationHistory +
              (intent.beatId to (state.narrationHistory[intent.beatId].orEmpty().dropLast(1) + beat.narration)),
          )
        }
      }

      // 008 Bring your own voice ---------------------------------------------------------
      SparkIntent.MakeMyClip -> {
        val state = _uiState.value
        if (state.beats.isEmpty() || state.isGeneratingBeats) return
        if (state.creatorReady) {
          // A returning creator with a working voice and portrait goes straight to generation.
          persistAndNavigate(toVoice = true)
        } else {
          updateState(persist = false) { it.copy(identityPromptVisible = true) }
        }
      }
      SparkIntent.SetUpMyVoice -> {
        updateState(persist = false) { it.copy(identityPromptVisible = false) }
        viewModelScope.launch { _effects.emit(SparkEffect.OpenCreatorSetup(_uiState.value.draftClipId)) }
      }
      SparkIntent.UseSavedCreator -> {
        if (!_uiState.value.hasSavedCreator) return
        updateState(persist = false) { it.copy(identityPromptVisible = false) }
        persistAndNavigate(toVoice = true)
      }
      SparkIntent.BackToScript -> updateState(persist = false) { it.copy(identityPromptVisible = false) }

      // 076 Make the next clip -----------------------------------------------------------
      SparkIntent.OpenNextClip -> {
        updateState(persist = false) { it.copy(nextClipVisible = true, nextClipRepair = null, error = null) }
        loadPreparedDraft()
      }
      SparkIntent.CloseNextClip ->
        updateState(persist = false) { it.copy(nextClipVisible = false, nextClipRepair = null) }
      is SparkIntent.UpdateNextClipIdea ->
        updateState(persist = false) { it.copy(nextClipIdea = intent.idea, error = null) }
      SparkIntent.ContinueDraft ->
        // The draft in progress is never touched: continuing it restores exactly what was there.
        updateState(persist = false) { it.copy(nextClipVisible = false, nextClipRepair = null) }
      SparkIntent.StartNextProject -> startNextProject()
      SparkIntent.RepairNextClipDependency -> {
        val repair = _uiState.value.nextClipRepair ?: return
        viewModelScope.launch { _entryEffects.emit(SparkEntryEffect.OpenRepair(repair, _uiState.value.draftClipId)) }
      }
      SparkIntent.ResumePreparedDraft -> {
        val prepared = _uiState.value.preparedDraftClipId ?: return
        viewModelScope.launch { _entryEffects.emit(SparkEntryEffect.OpenPreparedDraft(prepared)) }
      }

      // 080 Start from an Android request --------------------------------------------------
      is SparkIntent.OpenAppFunctionEntry -> {
        updateState(persist = false) { it.copy(appFunctionEntry = null, appFunctionLoading = true) }
        viewModelScope.launch {
          // The exact project the external request saved, and nothing else.
          val clip = clipRepository.getClip(intent.clipId)
          updateState(persist = false) {
            it.copy(
              appFunctionEntry = clip?.let(SparkAppFunctionEntry::of),
              appFunctionLoading = false,
            )
          }
        }
      }
      SparkIntent.CloseAppFunctionEntry ->
        updateState(persist = false) { it.copy(appFunctionEntry = null, appFunctionLoading = false) }
      SparkIntent.ReviewAppFunctionDraft -> {
        val clipId = _uiState.value.appFunctionEntry?.clipId ?: return
        viewModelScope.launch { _entryEffects.emit(SparkEntryEffect.OpenAppFunctionProject(clipId)) }
      }
      SparkIntent.FindAppFunctionInSpark -> {
        val clipId = _uiState.value.appFunctionEntry?.clipId ?: return
        viewModelScope.launch { _entryEffects.emit(SparkEntryEffect.FindInSpark(clipId)) }
      }

      // The scroll position survives leaving the Spark tab.
      is SparkIntent.UpdateScrollOffset ->
        updateState(persist = true) { it.copy(scrollOffsetPx = intent.offsetPx.coerceAtLeast(0)) }
    }
  }

  /**
   * Starts the second project.
   *
   * A second project starts with the saved creator and fresh project media: none of the previous
   * project's words or footage crosses over. If a dependency is missing, only that repair opens
   * and the named return comes back to this project.
   */
  private fun startNextProject() {
    val state = _uiState.value
    val modelAvailable = state.engineState.isReady || state.engineState.isLoading
    val repair = SparkEntryPlan.repairFor(
      hasSavedCreator = state.hasSavedCreator,
      hasWritingModel = modelAvailable,
    )
    if (repair != null) {
      updateState(persist = false) { it.copy(nextClipRepair = repair, nextClipVisible = true) }
      viewModelScope.launch { _entryEffects.emit(SparkEntryEffect.OpenRepair(repair, state.draftClipId)) }
      return
    }

    val idea = state.nextClipIdea.trim()
    if (idea.isBlank()) {
      updateState(persist = false) { it.copy(error = "Write what you want to explain next.") }
      return
    }

    val draft = SparkNextProject.start(
      projectId = "clip_" + UUID.randomUUID().toString().take(8),
      savedCreatorId = state.creatorId,
      previous = SparkPreviousProject(
        projectId = state.draftClipId,
        ideaInput = state.ideaInput,
        clipTitle = state.clipTitle,
        beats = state.beats,
        sourceVideoUri = null,
      ),
    )

    cancelAllGenerationAndRewrites()
    narrationModifiedBeatIds.clear()
    draftStore.clear()
    updateState {
      SparkUiState(
        draftClipId = draft.projectId,
        ideaInput = idea,
        engineState = it.engineState,
        creatorReady = it.creatorReady,
        hasSavedCreator = it.hasSavedCreator,
        creatorDisplayName = it.creatorDisplayName,
        creatorId = it.creatorId,
      )
    }
    generateFourBeats()
  }

  /** The prepared draft the next clip may resume, if the library holds one. */
  private fun loadPreparedDraft() {
    viewModelScope.launch {
      val prepared = clipRepository.observeClips()
        .first()
        .firstOrNull { clip -> clip.status == ClipStatus.SCRIPTED && clip.beats.isNotEmpty() }
      updateState(persist = false) { it.copy(preparedDraftClipId = prepared?.id) }
    }
  }

  private fun openAngles() {
    val idea = _uiState.value.ideaInput.trim()
    if (idea.isBlank()) {
      updateState(persist = false) { it.copy(error = "Enter a one-sentence story spark first.") }
      return
    }
    anglesJob?.cancel()
    updateState(persist = false) {
      it.copy(
        anglesVisible = true,
        anglesSourceIdea = it.ideaInput,
        angleProposals = emptyList(),
        anglesOperation = OperationRecord(
          id = "angles-${UUID.randomUUID()}",
          targetRevision = it.draftClipId,
          phase = OperationPhase.PENDING,
          verb = "Writing three openings…",
          allowedActions = setOf(OperationAction.CANCEL),
        ),
      )
    }
    anglesJob = viewModelScope.launch {
      var proposals = emptyList<String>()
      try {
        llmEngine.streamCompletion(
          prompt = "Idea: $idea\nWrite three different one-sentence openings for a short vertical explainer, " +
            "each with a different emphasis. One line each. No bullets, no numbering, no quotes.",
          systemInstruction = "You write short, plain openings for a vertical video script.",
        ).collect { event ->
          if (event is LlmTokenEvent.Completed) {
            proposals = SparkAngles.parse(event.fullText)
          }
        }
      } catch (c: CancellationException) {
        throw c
      } catch (_: Throwable) {
        proposals = emptyList()
      }
      if (proposals.size < 2) {
        // The model is not available or answered badly: the deterministic rewrites keep the state usable.
        proposals = SparkAngles.fallback(idea)
      }
      updateState(persist = false) {
        it.copy(angleProposals = proposals, anglesOperation = null)
      }
    }
  }

  private fun cancelAllGenerationAndRewrites() {
    latestQueuedTokenByBeat.clear()
    cancelledBeatIds.addAll(_uiState.value.queuedRewriteBeatIds)
    cancelledBeatIds.addAll(_uiState.value.rewritingBeatIds)
    llmEngine.cancelGeneration()
    sparkGenerationJob?.cancel()
    activeRewriteJob?.cancel()
    anglesJob?.cancel()
    updateState(persist = false) {
      it.copy(
        isGeneratingBeats = false,
        rewritingBeatId = null,
        rewritingBeatIds = emptySet(),
        queuedRewriteBeatIds = emptySet(),
        activeRewriteTones = emptyMap(),
        rewriteProposals = emptyMap(),
        rewriteOperations = emptyMap(),
        generateOperation = null,
        anglesOperation = null,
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
          rewriteProposals = state.rewriteProposals - beatId,
          rewriteOperations = state.rewriteOperations - beatId,
        )
      }
    } else {
      updateState(persist = false) { state ->
        state.copy(
          queuedRewriteBeatIds = state.queuedRewriteBeatIds - beatId,
          activeRewriteTones = state.activeRewriteTones - beatId,
          rewriteProposals = state.rewriteProposals - beatId,
          rewriteOperations = state.rewriteOperations - beatId,
        )
      }
    }
  }

  private fun moveBeat(fromIndex: Int, toIndex: Int, record: Boolean = true) {
    val current = _uiState.value.beats
    if (fromIndex == toIndex) return
    if (fromIndex !in current.indices || toIndex !in current.indices) return
    val mutable = current.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    val reindexed = mutable.mapIndexed { idx, beat -> beat.copy(orderIndex = idx) }
    updateState {
      it.copy(
        beats = reindexed,
        moveHistory = if (record) it.moveHistory + MoveRecord(fromIndex, toIndex) else it.moveHistory,
      )
    }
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
    val operationId = "generate-$clipId-$generationEpoch"
    updateState {
      it.copy(
        isGeneratingBeats = true,
        streamingPreview = "",
        clipTitle = suggestedTitle,
        error = null,
        beatErrors = emptyMap(),
        sentenceEdit = null,
        rewriteProposals = emptyMap(),
        generateOperation = OperationRecord(
          id = operationId,
          targetRevision = clipId,
          phase = OperationPhase.PENDING,
          verb = if (it.engineState.isLoading) "Loading the writing model…" else "Writing four beats…",
          allowedActions = setOf(OperationAction.CANCEL),
        ),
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
                  generateOperation = null,
                  moveHistory = emptyList(),
                  narrationHistory = emptyMap(),
                  originalNarrations = parsed.associate { beat -> beat.id to beat.narration },
                )
              }
            }
            is LlmTokenEvent.Failed -> {
              completedOrFailed = true
              updateState(persist = false) {
                it.copy(
                  isGeneratingBeats = false,
                  error = event.message,
                  generateOperation = OperationRecord(
                    id = operationId,
                    targetRevision = clipId,
                    phase = OperationPhase.FAILED,
                    verb = "Writing four beats…",
                    message = if (event.message.contains("weights", ignoreCase = true) ||
                      event.message.contains("not installed", ignoreCase = true)) {
                      "The writing model isn’t installed. Download it or write the four beats yourself."
                    } else "Couldn’t write the beats. Try again or write them yourself.",
                    allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
                  ),
                )
              }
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
                generateOperation = null,
                originalNarrations = parsed.associate { beat -> beat.id to beat.narration },
              )
            }
          } else {
            updateState(persist = false) { it.copy(isGeneratingBeats = false, streamingPreview = "", generateOperation = null) }
          }
        }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        updateState(persist = false) {
          it.copy(
            isGeneratingBeats = false,
            error = t.message ?: "Spark generation failed",
            generateOperation = OperationRecord(
              id = operationId,
              targetRevision = clipId,
              phase = OperationPhase.FAILED,
              verb = "Writing four beats…",
              message = "Couldn’t write the beats. Your draft is safe.",
              allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
          )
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
    val saveOperationId = "save-${settledState.draftClipId}-${System.currentTimeMillis()}"
    updateState(persist = false) {
      it.copy(
        saveOperation = OperationRecord(
          id = saveOperationId,
          targetRevision = it.draftClipId,
          phase = OperationPhase.PENDING,
          verb = "Saving your script…",
        ),
      )
    }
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
        updateState(persist = false) { it.copy(saveOperation = null) }
        if (toVoice) {
          _effects.emit(SparkEffect.NavigateToVoice(saved.id))
        } else {
          isDraftClearedOnExit = true
          draftStore.clear()
          _effects.emit(SparkEffect.NavigateToEditor(saved.id))
          val fresh = SparkUiState(
            engineState = _uiState.value.engineState,
            creatorReady = _uiState.value.creatorReady,
            hasSavedCreator = _uiState.value.hasSavedCreator,
            creatorDisplayName = _uiState.value.creatorDisplayName,
          )
          _uiState.value = fresh
          persistToSavedState(fresh)
        }
      } finally {
        isPersisting = false
        updateState(persist = false) { it.copy(saveOperation = null) }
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
    // The selection and the scroll position survive leaving the Spark tab.
    savedStateHandle[KEY_SCROLL_OFFSET] = state.scrollOffsetPx
    savedStateHandle[KEY_EDITED_BEAT] = state.sentenceEdit?.beatId
    savedStateHandle[KEY_EDITED_SENTENCE] = state.sentenceEdit?.sentenceIndex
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
        scrollOffsetPx = handle.get<Int>(KEY_SCROLL_OFFSET) ?: 0,
        sentenceEdit = handle.get<String>(KEY_EDITED_BEAT)?.let { beatId ->
          SentenceEditState(
            beatId = beatId,
            sentenceIndex = handle.get<Int>(KEY_EDITED_SENTENCE) ?: 0,
            baseline = "",
          )
        },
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
        generateOperation = null,
        anglesOperation = null,
        saveOperation = null,
        rewriteOperations = emptyMap(),
        rewriteProposals = emptyMap(),
        dictation = DictationState(),
        anglesVisible = false,
        angleProposals = emptyList(),
        identityPromptVisible = false,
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
            generateOperation = null,
            rewriteOperations = emptyMap(),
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
    const val KEY_SCROLL_OFFSET = "spark_scroll_offset"
    const val KEY_EDITED_BEAT = "spark_edited_beat"
    const val KEY_EDITED_SENTENCE = "spark_edited_sentence"
  }

  private fun incompleteScriptError(beatCount: Int): String? =
    if (beatCount >= 4) null else "The model wrote $beatCount of 4 beats. Tap Generate to try again."
}
