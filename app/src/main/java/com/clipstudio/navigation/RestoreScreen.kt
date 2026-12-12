package com.clipstudio.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ExportJobStore
import com.clipstudio.core.data.repository.SessionCheckpointStore
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioSentenceSurface
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.RestoreDecision
import com.clipstudio.core.model.SessionCheckpoint
import com.clipstudio.core.model.SessionRestore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Entry 081: reopen after an interruption.
 *
 * The rules live in [SessionRestore]. This screen only presents them: the checkpoint is rehydrated
 * first, the saved job IDs are reconciled before any progress is shown, and a person who
 * deliberately opened another project is never redirected.
 */
data class RestoreUiState(
  val decision: RestoreDecision = RestoreDecision.NoCheckpoint,
  val busy: Boolean = true,
)

sealed interface RestoreIntent {
  /** Back into the sentence that was being edited, with its text, time and selection. */
  data object ResumeSentence : RestoreIntent

  /** Reattach to the pending job by ID. Unavailable when every saved ID is stale. */
  data object ResumePendingJob : RestoreIntent

  data object OpenSpark : RestoreIntent

  data object OpenHistory : RestoreIntent

  /** The saved project is opened deliberately, from the surface that explains the choice. */
  data object OpenSavedProject : RestoreIntent
}

@HiltViewModel
class RestoreViewModel @Inject constructor(
  private val checkpointStore: SessionCheckpointStore,
  private val exportJobStore: ExportJobStore,
) : ViewModel() {

  private val _uiState = MutableStateFlow(RestoreUiState())
  val uiState: StateFlow<RestoreUiState> = _uiState.asStateFlow()

  /**
   * Rehydrates the checkpoint and reconciles the saved job IDs.
   *
   * [deliberatelyOpenedProjectId] is the project the person opened on purpose, if any. When it
   * differs from the checkpoint, nothing is restored and no redirect is forced.
   */
  fun load(deliberatelyOpenedProjectId: String? = null) {
    viewModelScope.launch {
      val checkpoint = checkpointStore.read()
      val knownJobIds = exportJobStore.jobs.first().map { it.id }.toSet()
      _uiState.update {
        it.copy(
          decision = SessionRestore.decide(checkpoint, knownJobIds, deliberatelyOpenedProjectId),
          busy = false,
        )
      }
    }
  }
}

@Composable
fun RestoreHost(
  deliberatelyOpenedProjectId: String? = null,
  onResumeSentence: (SessionCheckpoint) -> Unit = {},
  onResumeJob: (String) -> Unit = {},
  onOpenSpark: () -> Unit = {},
  onOpenHistory: (String) -> Unit = {},
  onOpenSavedProject: (String) -> Unit = {},
  viewModel: RestoreViewModel = hiltViewModel(),
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(deliberatelyOpenedProjectId) { viewModel.load(deliberatelyOpenedProjectId) }

  RestoreScreenContent(
    uiState = state,
    onIntent = { intent ->
      when (intent) {
        RestoreIntent.ResumeSentence -> (state.decision as? RestoreDecision.Restore)
          ?.let { onResumeSentence(it.checkpoint) }
        RestoreIntent.ResumePendingJob -> (state.decision as? RestoreDecision.Restore)
          ?.liveJobIds?.firstOrNull()?.let(onResumeJob)
        RestoreIntent.OpenSpark -> onOpenSpark()
        RestoreIntent.OpenHistory -> (state.decision as? RestoreDecision.Restore)
          ?.let { onOpenHistory(it.checkpoint.projectId) }
        RestoreIntent.OpenSavedProject -> when (val decision = state.decision) {
          is RestoreDecision.Restore -> onOpenSavedProject(decision.checkpoint.projectId)
          is RestoreDecision.DeliberateOtherProject -> onOpenSavedProject(decision.checkpointProjectId)
          RestoreDecision.NoCheckpoint -> Unit
        }
      }
    },
    modifier = modifier,
  )
}

@Composable
fun RestoreScreenContent(
  uiState: RestoreUiState,
  onIntent: (RestoreIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
      .testTag("restore_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
  ) {
    when (val decision = uiState.decision) {
      RestoreDecision.NoCheckpoint -> {
        Text(
          text = "There is nothing to restore.",
          style = StudioType.title,
          color = colors.ink,
          modifier = Modifier.testTag("restore_empty"),
        )
        StudioTextAction(
          label = "Open Spark",
          onClick = { onIntent(RestoreIntent.OpenSpark) },
          testTag = "restore_open_spark",
        )
      }

      is RestoreDecision.DeliberateOtherProject -> {
        Text(
          text = "You opened another project. Your saved work is still here.",
          style = StudioType.title,
          color = colors.ink,
          modifier = Modifier.testTag("restore_other_project"),
        )
        Text(
          text = "Nothing was redirected.",
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("restore_no_redirect"),
        )
        StudioTextAction(
          label = "Open the saved project",
          onClick = { onIntent(RestoreIntent.OpenSavedProject) },
          testTag = "restore_open_saved",
        )
        StudioTextAction(
          label = "Open Spark",
          onClick = { onIntent(RestoreIntent.OpenSpark) },
          testTag = "restore_open_spark",
        )
      }

      is RestoreDecision.Restore -> {
        val checkpoint = decision.checkpoint
        Text(
          text = "Pick up where you left off",
          style = StudioType.title,
          color = colors.ink,
          modifier = Modifier.testTag("restore_title"),
        )
        StudioSentenceSurface(
          text = checkpoint.unsavedText.ifBlank { "Nothing was being typed." },
          selection = if (checkpoint.hasSelection) {
            (checkpoint.selectionStart ?: 0)..(checkpoint.selectionEnd ?: 0)
          } else {
            null
          },
          timeLabel = "Revision " + checkpoint.revision + " · " + formatPlayhead(checkpoint.playheadMs),
          modifier = Modifier.fillMaxWidth(),
          testTag = "restore_sentence",
        )
        if (checkpoint.activeSheet != null) {
          Text(
            text = "The " + checkpoint.activeSheet + " sheet was open.",
            style = StudioType.helper,
            color = colors.muted,
            modifier = Modifier.testTag("restore_sheet"),
          )
        }
        if (decision.staleJobIds.isNotEmpty()) {
          Text(
            text = "That job is no longer available.",
            style = StudioType.body,
            color = colors.error,
            modifier = Modifier.testTag("restore_stale_job"),
          )
        }

        StudioPrimaryAction(
          label = "Resume " + (checkpoint.sentenceId ?: "this sentence"),
          onClick = { onIntent(RestoreIntent.ResumeSentence) },
          testTag = "restore_resume_sentence",
        )
        StudioTextAction(
          label = "Resume pending job",
          onClick = { onIntent(RestoreIntent.ResumePendingJob) },
          enabled = decision.liveJobIds.isNotEmpty(),
          testTag = "restore_resume_job",
        )
        if (decision.liveJobIds.isEmpty()) {
          Text(
            text = "No saved job is still running.",
            style = StudioType.helper,
            color = colors.muted,
            modifier = Modifier.testTag("restore_no_live_job"),
          )
        }
        StudioTextAction(
          label = "Open Spark",
          onClick = { onIntent(RestoreIntent.OpenSpark) },
          testTag = "restore_open_spark",
        )
        StudioTextAction(
          label = "Project history",
          onClick = { onIntent(RestoreIntent.OpenHistory) },
          testTag = "restore_open_history",
        )
      }
    }
  }
}

/** The playhead in the tabular form the style guide asks for: 0:13.2. */
internal fun formatPlayhead(playheadMs: Long): String {
  val totalTenths = (playheadMs.coerceAtLeast(0L) / 100L)
  val minutes = totalTenths / 600
  val seconds = (totalTenths / 10) % 60
  val tenths = totalTenths % 10
  return minutes.toString() + ":" + seconds.toString().padStart(2, '0') + "." + tenths
}
