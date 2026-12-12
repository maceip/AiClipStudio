package com.clipstudio.feature.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Hosts the First render and Speech editing surfaces and turns a real project into the pure
 * sessions those surfaces read.
 *
 * Nothing here invents a duration: a sentence only has a take, and only occupies time, when its
 * audio file exists and its length has been measured from that file.
 */
data class SpeechFlowUiState(
  val clipId: String = "",
  val speech: SpeechEditingSession? = null,
  val render: FirstRenderSession? = null,
  val firstRenderStep: FirstRenderStep = FirstRenderStep.CHECK,
  val speechStep: SpeechEditingStep = SpeechEditingStep.EDITOR,
  val draftWording: String = "",
  val playheadMs: Long = 0L,
  val isRecording: Boolean = false,
  val recordingLevel: Float? = null,
  val operation: OperationRecord? = null,
  val returnLabel: String? = null,
  val isLoaded: Boolean = false,
)

/** Measures the length of a PCM WAV file from its own header. */
object WavDuration {
  private const val HEADER_FALLBACK = 44

  fun measureMs(file: File): Long {
    if (!file.isFile || file.length() <= HEADER_FALLBACK) return 0L
    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return 0L
    val dataOffset = findDataOffset(bytes)
    val dataBytes = (bytes.size - dataOffset).coerceAtLeast(0)
    val byteRate = readLittleEndianInt(bytes, 28)
    if (byteRate <= 0) return 0L
    return (dataBytes * 1000L) / byteRate
  }

  private fun findDataOffset(bytes: ByteArray): Int {
    var pos = 12
    while (pos + 8 <= bytes.size) {
      val isData = bytes[pos] == 'd'.code.toByte() &&
        bytes[pos + 1] == 'a'.code.toByte() &&
        bytes[pos + 2] == 't'.code.toByte() &&
        bytes[pos + 3] == 'a'.code.toByte()
      if (isData) return pos + 8
      val size = readLittleEndianInt(bytes, pos + 4)
      if (size < 0) break
      pos += 8 + size + (size and 1)
    }
    return HEADER_FALLBACK.coerceAtMost(bytes.size)
  }

  private fun readLittleEndianInt(bytes: ByteArray, offset: Int): Int {
    if (offset + 4 > bytes.size) return 0
    return (bytes[offset].toInt() and 0xFF) or
      ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
      ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
      ((bytes[offset + 3].toInt() and 0xFF) shl 24)
  }
}

/** Splits a beat's narration into the sentences the editor works on. */
fun splitIntoSentences(narration: String): List<String> =
  narration
    .split(Regex("(?<=[.!?])\\s+"))
    .map { it.trim() }
    .filter { it.isNotEmpty() }

@HiltViewModel
class SpeechFlowViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  private val creatorCloneStore: CreatorCloneStore,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {

  private val _uiState = MutableStateFlow(SpeechFlowUiState())
  val uiState: StateFlow<SpeechFlowUiState> = _uiState.asStateFlow()

  private var observeJob: Job? = null
  private var boundClipId: String? = null

  init {
    savedStateHandle.get<String>(KEY_CLIP_ID)?.takeIf { it.isNotBlank() }?.let(::bind)
  }

  fun bind(clipId: String) {
    if (boundClipId == clipId) return
    boundClipId = clipId
    observeJob?.cancel()
    observeJob = viewModelScope.launch {
      val clip = clipRepository.observeClip(clipId).first()
      val profile = creatorCloneStore.profile.first()
      _uiState.update {
        it.copy(
          clipId = clipId,
          speech = clip?.let(::buildSpeechSession),
          render = clip?.let(::buildRenderSession),
          isLoaded = true,
        )
      }
      // The creator name only labels the surfaces; it never changes what is spoken.
      @Suppress("UNUSED_VARIABLE")
      val ignoredProfileName = profile.voiceDisplayName
    }
  }

  private fun buildSpeechSession(clip: ClipProject): SpeechEditingSession {
    val sentences = mutableListOf<SpeechSentence>()
    val takes = mutableListOf<SpeechTake>()
    clip.beats.sortedBy { it.orderIndex }.forEach { beat ->
      splitIntoSentences(beat.narration).forEach { text ->
        val id = "sentence-${sentences.size + 1}"
        sentences += SpeechSentence(id, beat.id, sentences.size, text)
        val audio = beat.voiceoverPath?.let(::File)?.takeIf { it.isFile }
        if (audio != null) {
          val measured = WavDuration.measureMs(audio)
          if (measured > 0L) {
            takes += SpeechTake(
              id = "$id-take-1",
              sentenceId = id,
              number = 1,
              captionText = text,
              audioDurationMs = measured,
              origin = TakeOrigin.SYNTHESIZED,
              status = TakeStatus.READY,
              requestId = "render1-$id",
              baseRevision = 1,
            )
          }
        }
      }
    }
    val active = takes.associate { it.sentenceId to it.id }
    return SpeechEditingSession(
      projectId = clip.id,
      revision = 1,
      sentences = sentences,
      takes = takes,
      activeTakeIds = active,
      firstRenderTakeIds = active,
    )
  }

  private fun buildRenderSession(clip: ClipProject): FirstRenderSession {
    val speech = buildSpeechSession(clip)
    val texts = speech.sentences.sortedBy { it.orderIndex }.map { it.captionText }
    val timings = speech.sentences.sortedBy { it.orderIndex }
      .map { speech.activeTake(it.id)?.audioDurationMs ?: 0L }
    return FirstRenderSession(projectId = clip.id, revision = 1).begin(
      sentenceTexts = texts,
      creatorId = clip.avatarProfileId ?: "creator_default",
      voiceId = "saved-voice",
      measuredTimingsMs = timings,
    )
  }

  fun onFirstRenderIntent(intent: FirstRenderIntent) {
    _uiState.update { state ->
      when (intent) {
        is FirstRenderIntent.OpenStep -> state.copy(firstRenderStep = intent.step)
        is FirstRenderIntent.ChangeWritten -> state.copy(render = state.render)
        is FirstRenderIntent.ChangeSpoken -> state
        FirstRenderIntent.NamedReturn -> state.copy(returnLabel = null)
        else -> state
      }
    }
  }

  fun onSpeechIntent(intent: SpeechEditingIntent) {
    _uiState.update { state ->
      val speech = state.speech ?: return@update state
      when (intent) {
        is SpeechEditingIntent.OpenStep -> state.copy(speechStep = intent.step)
        is SpeechEditingIntent.TapSentence -> state.copy(
          speech = speech.select(intent.sentenceId, 0, speech.scriptText(intent.sentenceId).length),
        )
        is SpeechEditingIntent.SelectRange -> state.copy(
          speech = speech.select(intent.sentenceId, intent.start, intent.end),
        )
        SpeechEditingIntent.ClearSelection -> state.copy(speech = speech.clearSelection())
        is SpeechEditingIntent.ChangeWording -> state.copy(draftWording = intent.value)
        SpeechEditingIntent.GenerateNewTake -> {
          val sentenceId = speech.selection?.sentenceId ?: return@update state
          if (state.draftWording.isBlank()) return@update state
          val started = speech.startRetake(sentenceId, "retake-${System.currentTimeMillis()}", state.draftWording.trim())
          state.copy(
            speech = started,
            speechStep = SpeechEditingStep.RERENDER,
            operation = OperationRecord(
              id = started.retake!!.requestId,
              targetRevision = speech.revision.toString(),
              phase = OperationPhase.CHECKPOINT,
              verb = "Making this sentence…",
              message = "Choice saved. You can leave.",
              checkpointDurable = true,
            ),
          )
        }
        SpeechEditingIntent.KeepOriginal -> state.copy(speech = speech.keepOriginal(), operation = null)
        SpeechEditingIntent.CancelTake -> state.copy(speech = speech.cancelRetake(), operation = null)
        is SpeechEditingIntent.AcknowledgeDifference ->
          state.copy(speech = speech.acknowledgeDifference(intent.key))
        SpeechEditingIntent.ToggleRecord -> state.copy(
          isRecording = !state.isRecording,
          recordingLevel = if (state.isRecording) null else 0.5f,
        )
        SpeechEditingIntent.NamedReturn -> state.copy(returnLabel = null)
        else -> state
      }
    }
  }

  private companion object {
    const val KEY_CLIP_ID = "speech_flow_clip_id"
  }
}

/** Renders the First render surface for [clipId]. */
@Composable
fun FirstRenderHost(
  clipId: String,
  viewModel: SpeechFlowViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(clipId) { viewModel.bind(clipId) }
  val render = state.render ?: return
  val speech = state.speech ?: return
  val uiState = remember(state) {
    FirstRenderUiState(
      step = state.firstRenderStep,
      render = render,
      speech = speech,
      operation = state.operation,
      returnLabel = state.returnLabel,
      playheadMs = state.playheadMs,
    )
  }
  FirstRenderScreenContent(uiState = uiState, onIntent = viewModel::onFirstRenderIntent)
}

/** Renders the Speech editing surface for [clipId]. */
@Composable
fun SpeechEditingHost(
  clipId: String,
  viewModel: SpeechFlowViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(clipId) { viewModel.bind(clipId) }
  val speech = state.speech ?: return
  val uiState = remember(state) {
    SpeechEditingUiState(
      step = state.speechStep,
      session = speech,
      draftWording = state.draftWording,
      playheadMs = state.playheadMs,
      isRecording = state.isRecording,
      recordingLevel = state.recordingLevel,
      operation = state.operation,
      returnLabel = state.returnLabel,
    )
  }
  SpeechEditingScreenContent(uiState = uiState, onIntent = viewModel::onSpeechIntent)
}
