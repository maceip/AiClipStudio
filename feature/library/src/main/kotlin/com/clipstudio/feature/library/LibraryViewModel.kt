package com.clipstudio.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.LlmEngineState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
) {
  val filteredClips: List<ClipProject>
    get() = clips.filter { clip ->
      val matchesStatus = selectedStatus == null || clip.status == selectedStatus
      val matchesQuery = searchQuery.isBlank() ||
        clip.title.contains(searchQuery, ignoreCase = true) ||
        clip.deskTag.contains(searchQuery, ignoreCase = true) ||
        clip.ideaPrompt.contains(searchQuery, ignoreCase = true)
      matchesStatus && matchesQuery
    }
}

sealed interface LibraryIntent {
  data class UpdateSearch(val query: String) : LibraryIntent
  data class SelectStatusFilter(val status: ClipStatus?) : LibraryIntent
  data class DeleteClip(val clipId: String) : LibraryIntent
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  private val modelRepository: ModelRepository,
  llmEngine: LlmEngine,
  creatorCloneStore: CreatorCloneStore,
) : ViewModel() {

  private val filterState = MutableStateFlow(Pair("", null as ClipStatus?))

  val uiState: StateFlow<LibraryUiState> = combine(
    clipRepository.observeClips(),
    filterState,
    llmEngine.state,
    creatorCloneStore.profile,
  ) { clips, (query, status), engineState, cloneProfile ->
    LibraryUiState(
      clips = clips,
      searchQuery = query,
      selectedStatus = status,
      llmEngineState = engineState,
      isLoading = false,
      hasVoiceClone = cloneProfile.hasVoiceClone,
      hasVideoClone = cloneProfile.hasVideoClone,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = LibraryUiState(),
  )

  init {
    viewModelScope.launch {
      clipRepository.ensureSeeded()
      modelRepository.ensureSeeded()
    }
  }

  fun onIntent(intent: LibraryIntent) {
    when (intent) {
      is LibraryIntent.UpdateSearch -> filterState.update { it.copy(first = intent.query) }
      is LibraryIntent.SelectStatusFilter -> filterState.update { it.copy(second = intent.status) }
      is LibraryIntent.DeleteClip -> viewModelScope.launch {
        clipRepository.deleteClip(intent.clipId)
      }
    }
  }
}
