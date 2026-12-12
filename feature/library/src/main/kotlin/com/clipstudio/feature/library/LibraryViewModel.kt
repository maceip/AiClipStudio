package com.clipstudio.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.data.repository.RenderQueueRepository
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.RenderStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
  val clips: List<ClipProject> = emptyList(),
  val searchQuery: String = "",
  val selectedStatus: ClipStatus? = null,
  val llmEngineState: LlmEngineState = LlmEngineState(),
  val isLoading: Boolean = true,
  val hasVoiceClone: Boolean = false,
  val hasVideoClone: Boolean = false,
  /**
   * The projects whose render is still queued or running.
   *
   * The delete confirmation reports this so the person can see that running work is only
   * stopped once they confirm.
   */
  val completedExports: Map<String, String> = emptyMap(),
  val activeRenderClipIds: Set<String> = emptySet(),
) {
  val filteredClips: List<ClipProject>
    get() = clips.filter { clip ->
      val matchesStatus = selectedStatus == null || clip.status == selectedStatus
      // The search of entry 074 reaches the title and the spoken text of a project.
      matchesStatus && ProjectSearch.matches(clip, searchQuery)
    }
}

sealed interface LibraryIntent {
  data class UpdateSearch(val query: String) : LibraryIntent
  data class SelectStatusFilter(val status: ClipStatus?) : LibraryIntent

  /**
   * Remove the project. This is only dispatched after the person confirmed the deletion, so
   * any render that is still running for it may stop here and nowhere else.
   */
  data class DeleteClip(val clipId: String) : LibraryIntent
}

/** The search and the filter of the library, kept together so they stay in step. */
private data class LibraryFilter(
  val query: String = "",
  val status: ClipStatus? = null,
)

@HiltViewModel
class LibraryViewModel : ViewModel {
  private val clipRepository: ClipRepository
  private val modelRepository: ModelRepository
  private val renderQueueRepository: RenderQueueRepository?
  private val filterState = MutableStateFlow(LibraryFilter())
  val uiState: StateFlow<LibraryUiState>

  @Inject
  constructor(
    clipRepository: ClipRepository,
    modelRepository: ModelRepository,
    renderQueueRepository: RenderQueueRepository,
    llmEngine: LlmEngine,
    creatorCloneStore: CreatorCloneStore,
  ) : super() {
    this.clipRepository = clipRepository
    this.modelRepository = modelRepository
    this.renderQueueRepository = renderQueueRepository
    this.uiState = buildUiState(llmEngine, creatorCloneStore)
    seedAsync()
  }

  constructor(
    clipRepository: ClipRepository,
    modelRepository: ModelRepository,
    llmEngine: LlmEngine,
    creatorCloneStore: CreatorCloneStore,
  ) : super() {
    this.clipRepository = clipRepository
    this.modelRepository = modelRepository
    this.renderQueueRepository = null
    this.uiState = buildUiState(llmEngine, creatorCloneStore)
    seedAsync()
  }

  private fun buildUiState(
    llmEngine: LlmEngine,
    creatorCloneStore: CreatorCloneStore,
  ): StateFlow<LibraryUiState> = combine(
    clipRepository.observeClips(),
    filterState,
    llmEngine.state,
    creatorCloneStore.profile,
    renderSummary(),
  ) { clips, filter, engineState, cloneProfile, summary ->
    LibraryUiState(
      clips = clips,
      searchQuery = filter.query,
      selectedStatus = filter.status,
      llmEngineState = engineState,
      isLoading = false,
      hasVoiceClone = cloneProfile.hasVoiceClone,
      hasVideoClone = cloneProfile.hasVideoClone,
      activeRenderClipIds = summary.active,
      completedExports = summary.exports,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = LibraryUiState(),
  )

  private data class RenderSummary(
    val active: Set<String> = emptySet(),
    val exports: Map<String, String> = emptyMap(),
  )

  // Progress ticks do not change the library. Keep the last completed file during a new render.
  private fun renderSummary(): Flow<RenderSummary> =
    renderQueueRepository?.observeJobs()
      ?.map { jobs ->
        RenderSummary(
          active = jobs.filter { it.status == RenderStatus.QUEUED || it.status == RenderStatus.RUNNING }
            .map { it.clipId }.toSet(),
          exports = jobs.filter { it.status == RenderStatus.COMPLETED && !it.outputPath.isNullOrBlank() }
            .sortedBy { it.createdAtEpochMs }
            .associate { it.clipId to requireNotNull(it.outputPath) },
        )
      }
      ?.distinctUntilChanged()
      ?: flowOf(RenderSummary())

  private fun seedAsync() {
    viewModelScope.launch {
      clipRepository.ensureSeeded()
      modelRepository.ensureSeeded()
    }
  }

  fun onIntent(intent: LibraryIntent) {
    when (intent) {
      is LibraryIntent.UpdateSearch -> filterState.update { it.copy(query = intent.query) }
      is LibraryIntent.SelectStatusFilter -> filterState.update { it.copy(status = intent.status) }
      is LibraryIntent.DeleteClip -> viewModelScope.launch {
        // The person confirmed, so running work for this project may stop now.
        renderQueueRepository?.deleteJobsForClip(intent.clipId)
        clipRepository.deleteClip(intent.clipId)
      }
    }
  }
}
