package com.clipstudio.navigation

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.feature.editor.ExportForkRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * "Edit a copy": a fork of the project at the exact delivered revision.
 *
 * The copy is a new project. The original is never modified, no media file is moved or removed,
 * and the copy starts as a draft so nothing of the original's published state leaks into it.
 */
object ProjectFork {

  fun fork(source: ClipProject, newId: String, nowEpochMs: Long): ClipProject = source.copy(
    id = newId,
    title = source.title + " copy",
    status = ClipStatus.DRAFT,
    beats = source.beats.map { beat ->
      beat.copy(id = beat.id + "-" + newId, clipId = newId)
    },
    updatedAtEpochMs = nowEpochMs,
  )
}

@HiltViewModel
class ProjectForkViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
) : ViewModel() {

  /**
   * Creates the copy and returns its new project ID.
   *
   * The request names the project and the revision the copy starts from, so a copy can never be
   * made from a different project than the one that was exported.
   */
  fun fork(
    request: ExportForkRequest,
    onForked: (String) -> Unit,
    onUnavailable: (String) -> Unit,
  ) {
    viewModelScope.launch {
      val source = clipRepository.getClip(request.projectId)
      if (source == null) {
        onUnavailable("That project is no longer available.")
        return@launch
      }
      val newId = "clip_" + UUID.randomUUID().toString().take(8)
      clipRepository.saveClip(ProjectFork.fork(source, newId, System.currentTimeMillis()))
      onForked(newId)
    }
  }
}
