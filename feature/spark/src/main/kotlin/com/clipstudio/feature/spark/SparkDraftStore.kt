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
 *
 * The relay carries the whole state, so the draft text, the selection and the scroll position
 * survive leaving the Spark tab: re-entering Spark restores this state instead of resetting it.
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

  /**
   * The draft as it was left, or null when there is none.
   *
   * A new Spark view model restores this, so a script is never silently reset by re-entering
   * the Spark tab.
   */
  fun restoredDraft(): SparkUiState? = _state.value.takeIf { hasActiveDraft() }

  fun publish(uiState: SparkUiState) {
    _state.value = uiState
  }

  fun clear() {
    _state.value = SparkUiState()
  }
}
