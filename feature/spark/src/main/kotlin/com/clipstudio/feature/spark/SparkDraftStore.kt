package com.clipstudio.feature.spark

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-scoped live relay synchronizing [SparkViewModel] (main pane) and
 * [SparkLivePreviewPane] (supporting pane via Navigation 3 `SupportingPaneSceneStrategy`)
 * so edits, streaming rewrites, and drag-and-drop beat reorders update the live preview immediately.
 */
@Singleton
class SparkDraftStore @Inject constructor() {
  private val _state = MutableStateFlow(SparkUiState())
  val state: StateFlow<SparkUiState> = _state.asStateFlow()

  fun hasActiveDraft(): Boolean {
    val current = _state.value
    return current.ideaInput.isNotBlank() ||
      current.clipTitle.isNotBlank() ||
      current.beats.isNotEmpty()
  }

  fun publish(uiState: SparkUiState) {
    _state.value = uiState
  }

  fun clear() {
    _state.value = SparkUiState()
  }
}
