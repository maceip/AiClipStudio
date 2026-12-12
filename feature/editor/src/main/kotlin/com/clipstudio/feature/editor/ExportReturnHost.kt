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
import com.clipstudio.core.data.repository.ExportJobStore
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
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
 * Hosts the export and return surface for a clip.
 *
 * The platform boundary is deliberate and it is written down here:
 *
 * * the duration, the cut boundaries and the end of the last spoken interval are real. They come
 *   from the WAV files of the project, measured by [WavDuration], never from an estimate;
 * * the encoder is not wired. Encoding, the verification measurements, the gallery write and the
 *   share chooser are driven by intents and stay state only. No file path is invented and no
 *   delivery is claimed before the session says so;
 * * the delivery itself is left to the session state, so nothing here can present an unverified
 *   file as ready to share.
 */
@HiltViewModel
class ExportReturnViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  private val exportJobStore: ExportJobStore,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {

  private val _uiState = MutableStateFlow(ExportReturnUiState())
  val uiState: StateFlow<ExportReturnUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null

  /** The configuration the sheet was opened with, applied once the project is measured. */
  private var pendingConfig: ExportConfig? = null

  init {
    savedStateHandle.get<String>(KEY_CLIP_ID)?.takeIf { it.isNotBlank() }?.let(::bind)
  }

  fun bind(clipId: String) {
    if (boundClipId == clipId) return
    boundClipId = clipId
    viewModelScope.launch {
      val clip = clipRepository.observeClip(clipId).first()
      val built = clip?.let(::buildSession) ?: ExportSession(projectId = clipId)
      val opened = pendingConfig?.let { config ->
        val expectation = built.expectation
        if (expectation == null) {
          built
        } else {
          built.openSheet(config.copy(versionId = expectation.versionId), expectation)
        }
      } ?: built
      _uiState.update { state ->
        state.copy(
          session = opened,
          clipTitle = clip?.title.orEmpty(),
          copyName = copyNameOf(clip?.title),
        )
      }
    }
  }

  /**
   * Builds the session of a clip from its measured speech.
   *
   * The sentences come from the beats, the length of every sentence comes from the WAV file that
   * was really produced, and the cut boundaries and the final spoken interval are derived from
   * those measurements.
   */
  private fun buildSession(clip: ClipProject): ExportSession {
    val sentences = mutableListOf<Triple<String, String, String?>>()
    clip.beats.sortedBy { it.orderIndex }.forEach { beat ->
      splitIntoSentences(beat.narration).forEach { text ->
        sentences += Triple("sentence-" + (sentences.size + 1), text, beat.voiceoverPath)
      }
    }

    // A sentence only occupies time when its audio file really exists and was measured.
    val measured = mutableMapOf<String, Long>()
    var cursor = 0L
    val speech = sentences.mapNotNull { (id, _, voicePath) ->
      val milliseconds = measured.getOrPut(id) {
        val file = voicePath?.let(::File)?.takeIf { it.isFile }
        file?.let(WavDuration::measureMs) ?: 0L
      }
      if (milliseconds <= 0L) return@mapNotNull null
      val segment = SpeechSegment(
        sentenceId = id,
        takeId = id + "-take-1",
        startUs = cursor,
        endUs = cursor + milliseconds * Timebase.US_PER_MS,
      )
      cursor += milliseconds * Timebase.US_PER_MS
      segment
    }

    val state = ProjectState(
      projectId = clip.id,
      revision = 1,
      speech = speech,
      assets = emptyList(),
      captionText = sentences.associate { it.first to it.second },
    )

    val versionId = clip.id
    val expectation = ExportExpectation(
      versionId = versionId,
      revision = state.revision,
      durationUs = state.durationUs,
      cutBoundariesUs = state.cutBoundaries,
      finalSpeechEndUs = state.durationUs,
      frameRate = FrameRate(30),
    )

    return ExportSession(
      projectId = clip.id,
      config = ExportConfig(versionId = versionId),
      expectation = expectation,
    )
  }

  /** The fork request was handed to the host; it is offered exactly once. */
  fun clearForkRequest() {
    _uiState.update { it.copy(forkRequest = null) }
  }

  fun onIntent(intent: ExportReturnIntent) {
    val state = _uiState.value
    val session = state.session
    var reportOpen = state.reportOpen
    var forkRequest = state.forkRequest

    val next = when (intent) {
      is ExportReturnIntent.OpenSheet -> {
        pendingConfig = intent.config
        val expectation = session.expectation
        if (expectation == null) {
          session
        } else {
          session.openSheet(intent.config.copy(versionId = expectation.versionId), expectation)
        }
      }
      is ExportReturnIntent.SetCaptions -> session.setCaptions(intent.on)
      is ExportReturnIntent.SetGraphics -> session.setGraphics(intent.on)
      is ExportReturnIntent.SetDisclosure -> session.setDisclosure(intent.on)
      is ExportReturnIntent.SetResolution -> session.setResolution(intent.resolution)
      is ExportReturnIntent.SetFrameRate -> session.setFrameRate(intent.frameRate)
      ExportReturnIntent.StartExport -> session.startExport()
      ExportReturnIntent.VerifyOutput -> session.verify()
      ExportReturnIntent.RetryExport -> session.retry()
      ExportReturnIntent.CancelExport -> session.cancelExport()
      // The output can be chosen again in a smaller size. The job itself is not touched here.
      ExportReturnIntent.LowStorage -> session.dismissSheet()
      ExportReturnIntent.SaveToGallery ->
        session.beginGallerySave(state.copyName.ifBlank { copyNameOf(state.clipTitle) })
      ExportReturnIntent.WatchExport -> session.watchExport()
      ExportReturnIntent.ShareExport -> session.openShare()
      ExportReturnIntent.EditACopy -> {
        // The session names the exact project, version and revision the copy starts from. The
        // host decides which route opens; nothing is created here.
        forkRequest = session.forkRequest()
        session
      }
      is ExportReturnIntent.FileWriteFailed ->
        session.failFileWrite(intent.reason, intent.requiredBytes, intent.availableBytes)
      ExportReturnIntent.RetryFileWrite -> session.retryFileWrite()
      ExportReturnIntent.ChangeOutput -> session.changeOutput()
      ExportReturnIntent.ShowReport -> {
        reportOpen = true
        session
      }
      ExportReturnIntent.HideReport -> {
        reportOpen = false
        session
      }
      ExportReturnIntent.ReturnToVideo -> session.dismissShare()
      ExportReturnIntent.DoneWatching -> session.finishWatching()
      ExportReturnIntent.OpenExistingCopy -> session.openExistingGalleryCopy()
      ExportReturnIntent.ConfirmDuplicateSave -> session.confirmDuplicateSave()
      ExportReturnIntent.DeclineDuplicateSave -> session.declineDuplicateSave()
      ExportReturnIntent.DismissMessage -> session.dismissOperation()
      ExportReturnIntent.Back -> session
      ExportReturnIntent.BackToSpark -> session
      // Leaving the surface is the host's decision, so the session itself does nothing here.
      ExportReturnIntent.ReturnToProject -> session
      is ExportReturnIntent.Operation -> when (intent.action) {
        OperationAction.CANCEL -> session.cancelExport()
        OperationAction.RETRY -> session.retry()
        OperationAction.DISMISS, OperationAction.LEAVE -> session.dismissOperation()
        else -> session
      }
    }

    _uiState.update {
      it.copy(session = next, reportOpen = reportOpen, forkRequest = forkRequest)
    }
    publishJobRecord(next)
  }

  /**
   * Publishes the job of this session to the durable job store, so the Render queue can show it
   * and a notification or a cold launch can resolve its ID to the exact project and revision.
   *
   * Only the record is written; the encoder, the measurements and the file write stay outside this
   * host, so no record ever claims an output the session has not verified.
   */
  private fun publishJobRecord(session: ExportSession) {
    val job = session.job ?: return
    val record = ExportJobRecord(
      id = job.id,
      projectId = session.projectId,
      projectTitle = _uiState.value.clipTitle.ifBlank { session.projectId },
      versionId = job.config.versionId,
      versionLabel = job.config.versionId,
      revision = job.revision,
      status = job.phase.toJobStatus(),
      resolution = job.config.resolution,
      frameRate = job.config.frameRate,
      captions = job.config.captions,
      graphics = job.config.graphics,
      disclosure = job.config.disclosure,
      outputPath = session.lastWorkingExport?.path,
      candidatePath = job.candidate?.path,
      failure = job.failure,
      retryLabel = ExportSession.retryLabel(job.retryScope),
      attempt = job.attempt,
      createdAtEpochMs = jobRecordCreatedAt,
      updatedAtEpochMs = System.currentTimeMillis(),
    )
    viewModelScope.launch { exportJobStore.upsert(record) }
  }

  private var jobRecordCreatedAt: Long = System.currentTimeMillis()

  private companion object {
    const val KEY_CLIP_ID = "export_return_clip_id"
  }
}

/**
 * Renders the export and return surface for a clip.
 *
 * The screen is a pure function of the state the view model holds. Leaving the surface, going
 * back to Spark and opening the editor for a fork are the host's decisions, so they are handed
 * back to the caller.
 */
@Composable
fun ExportReturnHost(
  clipId: String,
  onBack: () -> Unit = {},
  onBackToSpark: () -> Unit = {},
  onOpenFork: (ExportForkRequest) -> Unit = {},
  viewModel: ExportReturnViewModel = hiltViewModel(),
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(clipId) { viewModel.bind(clipId) }

  // The encoder finishing begins validation: the verification surfaces take over while the job
  // is being checked, and the export surface comes back once the checks are done.
  if (state.session.job?.phase == ExportJobPhase.VERIFYING) {
    ExportVerificationHost(
      projectId = clipId,
      onBack = onBack,
      modifier = modifier,
    )
    return
  }

  ExportReturnScreenContent(
    uiState = state,
    onIntent = { intent ->
      when (intent) {
        ExportReturnIntent.Back -> onBack()
        ExportReturnIntent.BackToSpark -> onBackToSpark()
        // Returning to the project is the same decision as leaving the export surface.
        ExportReturnIntent.ReturnToProject -> onBack()
        else -> viewModel.onIntent(intent)
      }
    },
    modifier = modifier,
  )

  // "Edit a copy" reaches the host once the session named the exact revision to fork from.
  val fork = state.forkRequest
  LaunchedEffect(fork) {
    if (fork != null) {
      viewModel.clearForkRequest()
      onOpenFork(fork)
    }
  }
}

/** Maps the session's job phase onto the durable status the queue groups by. */
private fun ExportJobPhase.toJobStatus(): ExportJobStatus = when (this) {
  ExportJobPhase.IDLE, ExportJobPhase.QUEUED -> ExportJobStatus.QUEUED
  ExportJobPhase.ENCODING, ExportJobPhase.ENCODED -> ExportJobStatus.RUNNING
  ExportJobPhase.VERIFYING -> ExportJobStatus.VERIFYING
  ExportJobPhase.VERIFIED -> ExportJobStatus.COMPLETED
  ExportJobPhase.FAILED -> ExportJobStatus.FAILED
  ExportJobPhase.CANCELED -> ExportJobStatus.CANCELED
}

/** The name a gallery copy gets: "Solar after dark.mp4". */
private fun copyNameOf(title: String?): String {
  val trimmed = title?.trim().orEmpty()
  if (trimmed.isEmpty()) return ""
  return if (trimmed.endsWith(".mp4")) trimmed else trimmed + ".mp4"
}
