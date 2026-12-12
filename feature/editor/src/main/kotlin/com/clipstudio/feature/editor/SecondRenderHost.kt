package com.clipstudio.feature.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.OperationAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Hosts the second render surface: entries 062 to 067.
 *
 * The rendering engines are not wired here. Voice synthesis, lip sync, video generation and
 * compositing stay with the existing engines and are out of scope for this surface: this view
 * model only reads the clip, builds the session and moves between the steps. Nothing it does
 * writes a file to the gallery, and export stays a separate, explicit decision that the caller
 * owns through [SecondRenderHost].
 */
@HiltViewModel
class SecondRenderViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {

  private val _uiState = MutableStateFlow(SecondRenderUiState())
  val uiState: StateFlow<SecondRenderUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null

  /** The request of the render that is running, so a repeated tap never starts a second job. */
  private var activeRequestId: String? = null

  /** Counts the render requests, so every attempt has its own id. */
  private var renderCounter = 0

  init {
    savedStateHandle.get<String>(KEY_CLIP_ID)?.takeIf { it.isNotBlank() }?.let(::bind)
  }

  fun bind(clipId: String) {
    if (boundClipId == clipId) return
    boundClipId = clipId
    viewModelScope.launch {
      val clip = clipRepository.observeClip(clipId).first()
      _uiState.update { state ->
        state.copy(
          session = clip?.let(::buildSession),
          step = SecondRenderStep.REVISION,
          loaded = true,
        )
      }
    }
  }

  /**
   * The session of a clip: its sentences, the measured length of every recording, its captions
   * and one playable version. Render 1 is the clip as it was last rendered; the working
   * revision is what the editor holds now.
   */
  private fun buildSession(clip: ClipProject): SecondRenderSession {
    val sentences = mutableListOf<Pair<String, String>>()
    val recordings = mutableListOf<String?>()
    clip.beats.sortedBy { it.orderIndex }.forEach { beat ->
      val parts = splitIntoSentences(beat.narration)
      parts.forEachIndexed { index, text ->
        sentences += ("sentence-" + (sentences.size + 1)) to text
        // One recording covers one beat, so only the first sentence of a beat carries it.
        recordings += if (index == 0) beat.voiceoverPath else null
      }
    }

    // A sentence only occupies time when its recording really exists and was measured.
    var cursor = 0L
    val speech = sentences.mapIndexedNotNull { index, sentence ->
      val recording = recordings[index]?.let(::File)?.takeIf { it.isFile }
      val measured = recording?.let(WavDuration::measureMs) ?: 0L
      if (measured <= 0L) return@mapIndexedNotNull null
      val segment = SpeechSegment(
        sentenceId = sentence.first,
        takeId = sentence.first + "-take-1",
        startUs = cursor,
        endUs = cursor + measured * Timebase.US_PER_MS,
      )
      cursor += measured * Timebase.US_PER_MS
      segment
    }

    val state = ProjectState(
      projectId = clip.id,
      revision = 1,
      speech = speech,
      assets = emptyList(),
      captionText = sentences.toMap(),
      captions = speech.map { segment ->
        CaptionCue(
          id = "cue-" + segment.sentenceId,
          sentenceId = segment.sentenceId,
          text = sentences.first { it.first == segment.sentenceId }.second,
          startUs = segment.startUs,
          endUs = segment.endUs,
        )
      },
    )

    return SecondRenderSession(
      projectId = clip.id,
      working = state,
      versions = listOf(
        RenderVersion(
          id = "version-1",
          revision = state.revision,
          requestId = "render1",
          state = state,
          status = VersionStatus.PLAYABLE,
        ),
      ),
      activeVersionId = "version-1",
      creatorId = clip.avatarProfileId,
    )
  }

  fun onIntent(intent: SecondRenderIntent) {
    _uiState.update { state ->
      val session = state.session ?: return@update state
      var next = session
      var historyOpen = state.historyOpen
      when (intent) {
        is SecondRenderIntent.OpenStep -> next = session.open(intent.step)
        SecondRenderIntent.RenderVersion2 -> {
          // The same request id is reused while a render runs, so a repeated tap is ignored.
          val requestId = activeRequestId ?: newRequestId().also { activeRequestId = it }
          next = session.beginRender2(requestId)
        }
        SecondRenderIntent.BackToEdit -> next = session.returnedTo(SecondRenderStep.REVISION)
        is SecondRenderIntent.WatchVersion -> {
          val target = session.version(intent.versionId)
          next = when {
            target == null -> session
            target.id == session.render1()?.id -> session.open(SecondRenderStep.ORIGINAL)
            else -> session.open(SecondRenderStep.SECOND)
          }
        }
        SecondRenderIntent.ProjectHistory -> historyOpen = !historyOpen
        SecondRenderIntent.ContinueInBackground -> next = session
        SecondRenderIntent.CancelRender -> {
          next = session.cancelRender2()
          activeRequestId = null
        }
        SecondRenderIntent.RetryRender -> {
          val requestId = newRequestId()
          activeRequestId = requestId
          next = session.retryFailedDependencies(requestId)
        }
        is SecondRenderIntent.ChooseVersion -> next = session.proposeActive(intent.versionId)
        is SecondRenderIntent.KeepVersion -> {
          // The first tap makes the choice, the second confirms it. The active version only
          // changes on the confirmation, and both renders are kept either way.
          next = if (session.proposedActiveVersionId == intent.versionId) {
            session.confirmActive()
          } else {
            session.proposeActive(intent.versionId)
          }
        }
        SecondRenderIntent.CancelProposal -> next = session.cancelActiveProposal()
        is SecondRenderIntent.ExportVersion -> next = session.chooseForExport(intent.versionId)
        SecondRenderIntent.ReviseAgain -> next = session.open(SecondRenderStep.REVISION)
        SecondRenderIntent.StartAnother -> next = session.beginFork(session.activeVersionId)
        SecondRenderIntent.CreateCopy -> next = session.confirmFork()
        SecondRenderIntent.CancelCopy -> next = session.cancelFork()
        is SecondRenderIntent.Operation -> {
          next = when (intent.action) {
            OperationAction.CANCEL -> {
              activeRequestId = null
              session.cancelRender2()
            }
            OperationAction.RETRY -> {
              val requestId = newRequestId()
              activeRequestId = requestId
              session.retryFailedDependencies(requestId)
            }
            OperationAction.DISMISS -> session.dismissOperation()
            OperationAction.LEAVE -> session
            else -> session
          }
        }
      }
      state.copy(session = next, step = next.step, historyOpen = historyOpen)
    }
  }

  /** A request id of its own, so a retry is never the request that failed. */
  private fun newRequestId(): String = "render2-" + (++renderCounter)

  private companion object {
    const val KEY_CLIP_ID = "second_render_clip_id"
  }
}

/**
 * Renders the second render surface for a clip.
 *
 * [onOpenExport] is called with the clip id once a version has been chosen for export; the
 * export itself belongs to the caller. [onBack] leaves the surface, either for the editor or
 * because a long render is left running in the background.
 */
@Composable
fun SecondRenderHost(
  clipId: String,
  onOpenExport: (String) -> Unit = {},
  onBack: () -> Unit = {},
  viewModel: SecondRenderViewModel = hiltViewModel(),
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(clipId) { viewModel.bind(clipId) }

  SecondRenderScreenContent(
    uiState = state,
    modifier = modifier,
    onIntent = { intent ->
      viewModel.onIntent(intent)
      when (intent) {
        SecondRenderIntent.BackToEdit -> onBack()
        SecondRenderIntent.ContinueInBackground -> onBack()
        is SecondRenderIntent.Operation -> if (intent.action == OperationAction.LEAVE) onBack()
        is SecondRenderIntent.ExportVersion -> onOpenExport(clipId)
        else -> Unit
      }
    },
  )
}
