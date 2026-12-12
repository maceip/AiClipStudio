package com.clipstudio.feature.render

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ExportJobStore
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.OperationAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hosts the Render surface: entries 078, 079, 086, 087, 088 and 093.
 *
 * The queue reads the durable export records of the [ExportJobStore]. The rebuilt editor no
 * longer enqueues the legacy render job, so nothing here touches the legacy scheduler and no
 * second render queue exists.
 *
 * The boundary of this batch is deliberate and it is written down here: the encoder, the
 * verification measurements, the notification post and the export file write are not wired. Every
 * transition below writes a durable record and stops there. A retry records that the work was
 * asked for, a stop records that the task was cancelled, and nothing claims that a file was
 * written or that a notification was posted.
 */
@HiltViewModel
class RenderQueueViewModel @Inject constructor(
  private val exportJobStore: ExportJobStore,
) : ViewModel() {

  private val _uiState = MutableStateFlow(RenderQueueUiState())
  val uiState: StateFlow<RenderQueueUiState> = _uiState.asStateFlow()

  /** The rules live here, so every transition is testable without Android. */
  var session: RenderQueueSession = RenderQueueSession()
    private set

  init {
    viewModelScope.launch {
      exportJobStore.jobs.collect { records ->
        session = session.withJobs(records)
        // A task that finished after the person left updates its origin and navigates nowhere.
        records
          .filter { it.isCompleted && it.id in session.detachedJobIds && it.id !in session.originUpdatedJobIds }
          .forEach { session = session.completeDetached(it.id) }
        publish()
      }
    }
  }

  /**
   * Opens a notification: the cold start path of entry 079.
   *
   * The job ID is resolved with the one rule the export session owns. When no previous stack
   * exists, Render is rebuilt as the parent.
   *
   * The records are read first, so a cold start never resolves a job ID against an empty list
   * and never opens recovery for a job that exists.
   */
  suspend fun openNotification(notification: RenderQueueNotification, hasPreviousStack: Boolean = true) {
    val records = exportJobStore.jobs.first()
    session = session
      .withJobs(records)
      .copy(hasPreviousStack = hasPreviousStack)
      .openNotification(notification)
    publish()
  }

  fun onIntent(intent: RenderQueueIntent) {
    when (intent) {
      is RenderQueueIntent.OpenJob -> update { it.select(intent.jobId) }
      is RenderQueueIntent.ReviewFailure -> update { it.showFailure(intent.jobId) }
      is RenderQueueIntent.AskStop -> update { it.askStop(intent.jobId) }
      is RenderQueueIntent.AskResume -> update { it.askResume(intent.jobId) }
      is RenderQueueIntent.InspectSentence -> update { it.showFailure(intent.jobId) }
      RenderQueueIntent.KeepWorking -> update { it.keepWorking() }
      RenderQueueIntent.BackToRender -> update { it.backToRender() }
      RenderQueueIntent.LeaveAndResume -> update { it.leaveAndResume() }
      // Back leaves the job alone; it only marks that the person is no longer watching.
      RenderQueueIntent.Back -> update { it.leave() }
      is RenderQueueIntent.StopJob -> stopJob(intent.jobId)
      is RenderQueueIntent.RetrySentence -> retryMissingWork(intent.jobId)
      is RenderQueueIntent.ResolveGap -> resolveGap(intent.jobId, intent.sentenceId)
      is RenderQueueIntent.ResumeJob -> resumeJob(intent.jobId)
      is RenderQueueIntent.RemoveRecord -> removeRecord(intent.jobId)
      is RenderQueueIntent.Operation -> onOperationAction(intent.jobId, intent.action)
      // Everything else is a navigation decision and belongs to the host.
      else -> Unit
    }
  }

  /** Stops the current task. The project and the finished sentences stay. */
  private fun stopJob(jobId: String) {
    val before = session.job(jobId) ?: return
    session = session.stopJob(jobId)
    publish()
    val record = session.job(jobId) ?: return
    if (record != before) {
      viewModelScope.launch { exportJobStore.upsert(record) }
    }
  }

  /** Re-runs the smallest incomplete unit of one job. */
  private fun retryMissingWork(jobId: String) {
    val before = session.job(jobId) ?: return
    session = session.retryMissingWork(jobId)
    publish()
    val record = session.job(jobId) ?: return
    if (record != before) {
      viewModelScope.launch { exportJobStore.upsert(record) }
    }
  }

  /** Renders one missing sentence: the explicit resolution of a gap. */
  private fun resolveGap(jobId: String, sentenceId: String) {
    val before = session.job(jobId) ?: return
    session = session.resolveGap(jobId, sentenceId)
    publish()
    val record = session.job(jobId) ?: return
    if (record != before) {
      viewModelScope.launch { exportJobStore.upsert(record) }
    }
  }

  /** Reattaches to a job by its ID. The same record is used, so nothing is duplicated. */
  private fun resumeJob(jobId: String) {
    val before = session.job(jobId) ?: return
    session = session.resumeJob(jobId)
    publish()
    val record = session.job(jobId) ?: return
    if (record != before) {
      viewModelScope.launch { exportJobStore.upsert(record) }
    }
  }

  /**
   * Removes one record from the list.
   *
   * The project is not touched: only the record of this job leaves the queue.
   */
  private fun removeRecord(jobId: String) {
    session = session.removeRecord(jobId)
    publish()
    viewModelScope.launch { exportJobStore.delete(jobId) }
  }

  /** The action the one operation presenter of a job offers. */
  private fun onOperationAction(jobId: String, action: OperationAction) {
    when (action) {
      OperationAction.RETRY -> retryMissingWork(jobId)
      // Cancelling a retry cancels the unit, not the job: the finished sentences stay.
      OperationAction.CANCEL -> cancelRetry(jobId)
      // The presenter keeps the error on screen until it is dismissed.
      OperationAction.DISMISS -> Unit
      // Leaving keeps the work running.
      OperationAction.LEAVE -> update { it.leave(jobId) }
      else -> Unit
    }
  }

  private fun cancelRetry(jobId: String) {
    val record = session.job(jobId) ?: return
    val operation = session.operations[jobId] ?: return
    val restored = record.copy(
      status = ExportJobStatus.FAILED,
      // The reason of the failure was kept by the retry, so it comes back with it.
      failure = operation.message ?: record.failure,
      updatedAtEpochMs = System.currentTimeMillis(),
    )
    session = session.replaceJob(restored).cancelOperation(jobId)
    publish()
    viewModelScope.launch { exportJobStore.upsert(restored) }
  }

  private fun update(block: (RenderQueueSession) -> RenderQueueSession) {
    session = block(session)
    publish()
  }

  private fun publish() {
    _uiState.value = session.uiState()
  }
}

/**
 * Renders the Render surface.
 *
 * The screen is a pure function of the state the view model holds. Every navigation decision is
 * handed back to the caller: the host of this surface owns the routes, the back stack and the
 * player.
 */
@Composable
fun RenderQueueScreen(
  onOpenClip: (String) -> Unit,
  onOpenSettings: () -> Unit = {},
  notification: RenderQueueNotification? = null,
  hasPreviousStack: Boolean = true,
  onOpenResult: (String) -> Unit = {},
  onBackToSpark: () -> Unit = {},
  onCheckExport: (String) -> Unit = {},
  onProjectHistory: (String) -> Unit = {},
  onFindProject: () -> Unit = {},
  onOpenRender: () -> Unit = {},
  onBack: () -> Unit = {},
  onRebuildRenderParent: () -> Unit = {},
  viewModel: RenderQueueViewModel = hiltViewModel(),
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()

  LaunchedEffect(notification, hasPreviousStack) {
    notification?.let { viewModel.openNotification(it, hasPreviousStack) }
  }

  // A cold start with no previous stack rebuilds Render as the parent of the opened job.
  LaunchedEffect(state.rebuildRenderParent) {
    if (state.rebuildRenderParent) onRebuildRenderParent()
  }

  RenderQueueScreenContent(
    uiState = state,
    modifier = modifier,
    onIntent = { intent ->
      viewModel.onIntent(intent)
      when (intent) {
        RenderQueueIntent.OpenSettings -> onOpenSettings()
        RenderQueueIntent.BackToSpark -> onBackToSpark()
        RenderQueueIntent.OpenRender -> onOpenRender()
        RenderQueueIntent.FindProject -> onFindProject()
        RenderQueueIntent.Back -> onBack()
        is RenderQueueIntent.OpenResult -> onOpenResult(intent.jobId)
        is RenderQueueIntent.InspectSentence -> state.selected?.let { onOpenClip(it.projectId) }
        RenderQueueIntent.OpenEditor -> state.selected?.let { onOpenClip(it.projectId) }
        RenderQueueIntent.CheckTheExport -> state.subject()?.let { onCheckExport(it.id) }
        RenderQueueIntent.ProjectHistory -> state.subject()?.let { onProjectHistory(it.projectId) }
        else -> Unit
      }
    },
  )
}
