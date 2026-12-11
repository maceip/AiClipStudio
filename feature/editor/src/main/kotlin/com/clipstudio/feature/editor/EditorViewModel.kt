package com.clipstudio.feature.editor

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.media.player.ClipPlayerController
import com.clipstudio.core.media.player.ClipPlayerState
import com.clipstudio.core.media.player.FilmstripExtractor
import com.clipstudio.core.media.transformer.StudioCompositionPlan
import com.clipstudio.core.media.transformer.StudioFrameCanvasGenerator
import com.clipstudio.core.media.worker.RenderScheduler
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

data class TimelineSnapshot(
  val beats: List<StoryBeat>,
  val trimRange: TrimRange,
)

data class EditorUiState(
  val clip: ClipProject? = null,
  val playerState: ClipPlayerState = ClipPlayerState(),
  val trimRange: TrimRange = TrimRange(),
  val attachedAssets: List<BrollAsset> = emptyList(),
  val filmstripFrames: List<Bitmap> = emptyList(),
  val zoomScale: Float = 1f,
  val isTrimHandleActive: Boolean = false,
  val selectedBeatId: String? = null,
  val canUndo: Boolean = false,
  val canRedo: Boolean = false,
  val hasUnsavedTrim: Boolean = false,
  val showExportSheet: Boolean = false,
  val selectedResolution: ExportResolution = ExportResolution.HD_1080_VERTICAL,
  val selectedFrameRate: ExportFrameRate = ExportFrameRate.FPS_30,
  val isEnqueuingRender: Boolean = false,
  val statusMessage: String? = null,
  val avatarEnrolledOnDisk: Boolean = false,
  val avatarPortraitPngPath: String? = null,
  val voiceCloneReady: Boolean = false,
  val burnInLowerThird: Boolean = true,
  val compositionSummary: StudioCompositionPlan? = null,
) {
  val frameStepMs: Long
    get() = (1_000L / selectedFrameRate.fps).coerceAtLeast(16L)

  val hasSourceVideo: Boolean
    get() = !clip?.sourceVideoUri.isNullOrBlank()

  val voicedBeatCount: Int
    get() = clip?.voicedBeatCount ?: 0

  val totalBeatCount: Int
    get() = clip?.beats?.size ?: 0

  val activeBeat: StoryBeat?
    get() {
      val beats = clip?.beats ?: return null
      if (beats.isEmpty()) return null
      var cursor = 0L
      for (beat in beats) {
        cursor += beat.durationMs
        if (playerState.positionMs <= cursor) return beat
      }
      return beats.last()
    }
}

sealed interface EditorIntent {
  data class BindClip(val clipId: String) : EditorIntent
  data object TogglePlayPause : EditorIntent
  data class SeekTo(val positionMs: Long) : EditorIntent
  data class SetPlaybackSpeed(val speed: Float) : EditorIntent
  data class SetTrimHandleActive(val active: Boolean) : EditorIntent
  data class UpdateTrimRange(val startMs: Long, val endMs: Long, val recordUndo: Boolean = false) : EditorIntent
  data object CommitTrimRange : EditorIntent
  data class SetZoomScale(val scale: Float) : EditorIntent
  data class SelectBeat(val beatId: String?) : EditorIntent
  data object SplitAtPlayhead : EditorIntent
  data class RippleDeleteBeat(val beatId: String) : EditorIntent
  data object Undo : EditorIntent
  data object Redo : EditorIntent
  data class SetExportSheetVisible(val visible: Boolean) : EditorIntent
  data class SelectResolution(val resolution: ExportResolution) : EditorIntent
  data class SelectFrameRate(val frameRate: ExportFrameRate) : EditorIntent
  data object EnqueueRender : EditorIntent
  data object ClearMessage : EditorIntent
}

sealed interface EditorEffect {
  data object NavigateToRenderQueue : EditorEffect
}

@HiltViewModel
class EditorViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  private val creatorCloneStore: CreatorCloneStore,
  private val settingsRepository: SettingsRepository,
  val playerController: ClipPlayerController,
  private val filmstripExtractor: FilmstripExtractor,
  private val renderScheduler: RenderScheduler,
) : ViewModel() {

  private val _uiState = MutableStateFlow(EditorUiState())
  val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

  private val _effects = MutableSharedFlow<EditorEffect>()
  val effects: SharedFlow<EditorEffect> = _effects.asSharedFlow()

  private var boundClipId: String? = null
  private var observeJob: Job? = null
  private var filmstripJob: Job? = null
  private var lastExtractedUri: String? = null

  private val undoStack = ArrayDeque<TimelineSnapshot>()
  private val redoStack = ArrayDeque<TimelineSnapshot>()

  init {
    viewModelScope.launch {
      val settings = settingsRepository.settings.first()
      _uiState.update {
        it.copy(
          selectedResolution = settings.defaultResolution,
          selectedFrameRate = settings.defaultFrameRate,
          burnInLowerThird = settings.burnInLowerThird,
        )
      }
      refreshCompositionMetadata()
    }
  }

  fun onIntent(intent: EditorIntent) {
    when (intent) {
      is EditorIntent.BindClip -> bindClip(intent.clipId)
      EditorIntent.TogglePlayPause -> playerController.togglePlayPause()
      is EditorIntent.SeekTo -> playerController.seekTo(intent.positionMs)
      is EditorIntent.SetPlaybackSpeed -> playerController.setPlaybackSpeed(intent.speed)
      is EditorIntent.SetTrimHandleActive -> _uiState.update { it.copy(isTrimHandleActive = intent.active) }
      is EditorIntent.UpdateTrimRange -> updateTrimRange(intent.startMs, intent.endMs, intent.recordUndo)
      EditorIntent.CommitTrimRange -> commitTrimRange()
      is EditorIntent.SetZoomScale -> _uiState.update {
        it.copy(zoomScale = intent.scale.coerceIn(1f, 4f))
      }
      is EditorIntent.SelectBeat -> _uiState.update { it.copy(selectedBeatId = intent.beatId) }
      EditorIntent.SplitAtPlayhead -> splitBeatAtPlayhead()
      is EditorIntent.RippleDeleteBeat -> rippleDeleteBeat(intent.beatId)
      EditorIntent.Undo -> performUndo()
      EditorIntent.Redo -> performRedo()
      is EditorIntent.SetExportSheetVisible -> {
        _uiState.update { it.copy(showExportSheet = intent.visible) }
        if (intent.visible) refreshCompositionMetadata()
      }
      is EditorIntent.SelectResolution -> {
        _uiState.update { it.copy(selectedResolution = intent.resolution) }
        refreshCompositionMetadata()
      }
      is EditorIntent.SelectFrameRate -> {
        _uiState.update { it.copy(selectedFrameRate = intent.frameRate) }
        refreshCompositionMetadata()
      }
      EditorIntent.EnqueueRender -> enqueueRender()
      EditorIntent.ClearMessage -> _uiState.update { it.copy(statusMessage = null) }
    }
  }

  private fun pushUndoSnapshot() {
    val clip = _uiState.value.clip ?: return
    val snap = TimelineSnapshot(
      beats = clip.beats,
      trimRange = _uiState.value.trimRange,
    )
    if (undoStack.lastOrNull() == snap) return
    if (undoStack.size >= MAX_UNDO_HISTORY) undoStack.removeFirst()
    undoStack.addLast(snap)
    redoStack.clear()
    syncUndoFlags()
  }

  private fun syncUndoFlags() {
    _uiState.update {
      it.copy(
        canUndo = undoStack.isNotEmpty(),
        canRedo = redoStack.isNotEmpty(),
      )
    }
  }

  private fun updateTrimRange(startMs: Long, endMs: Long, recordUndo: Boolean) {
    val state = _uiState.value
    val total = state.clip?.totalDurationMs ?: 28_000L
    val step = state.frameStepMs
    if (recordUndo) {
      pushUndoSnapshot()
    }
    val snappedStart = ((startMs / step) * step).coerceIn(0L, (total - 1_000L).coerceAtLeast(0L))
    val snappedEnd = ((endMs / step) * step).coerceIn(snappedStart + 1_000L, total)
    val range = TrimRange(snappedStart, snappedEnd)
    playerController.updateTrimBounds(range)
    _uiState.update {
      it.copy(
        trimRange = range,
        hasUnsavedTrim = true,
        isTrimHandleActive = true,
      )
    }
    refreshCompositionMetadata()
  }

  private fun splitBeatAtPlayhead() {
    val state = _uiState.value
    val clip = state.clip ?: return
    if (clip.beats.isEmpty()) return

    val playhead = state.playerState.positionMs.coerceIn(0L, clip.totalDurationMs)
    var cursor = 0L
    val targetIdx = clip.beats.indexOfFirst { beat ->
      val end = cursor + beat.durationMs
      val inside = playhead in (cursor + MIN_SPLIT_PART_MS)..(end - MIN_SPLIT_PART_MS)
      cursor = end
      inside
    }

    if (targetIdx < 0) {
      _uiState.update {
        it.copy(statusMessage = "Move playhead inside a beat (at least 1s from edges) to split")
      }
      return
    }

    pushUndoSnapshot()
    val beatStart = clip.beats.take(targetIdx).sumOf { it.durationMs }
    val target = clip.beats[targetIdx]
    val firstDuration = (playhead - beatStart).coerceAtLeast(MIN_SPLIT_PART_MS)
    val secondDuration = (target.durationMs - firstDuration).coerceAtLeast(MIN_SPLIT_PART_MS)

    val firstHalf = target.copy(
      headline = "${target.headline} (Pt 1)",
      durationMs = firstDuration,
    )
    val secondHalf = target.copy(
      id = "beat_split_${UUID.randomUUID().toString().take(6)}",
      headline = "${target.headline} (Pt 2)",
      durationMs = secondDuration,
      voiceoverPath = null,
    )

    val updatedBeats = buildList {
      addAll(clip.beats.take(targetIdx))
      add(firstHalf)
      add(secondHalf)
      addAll(clip.beats.drop(targetIdx + 1))
    }.mapIndexed { idx, b -> b.copy(orderIndex = idx) }

    val newTotal = updatedBeats.sumOf { it.durationMs }.coerceAtLeast(10_000L)
    val safeTrim = TrimRange(
      startMs = state.trimRange.startMs.coerceIn(0L, newTotal - 1_000L),
      endMs = state.trimRange.endMs.coerceIn(1_000L, newTotal),
    )

    viewModelScope.launch {
      clipRepository.replaceClipBeats(clip.id, updatedBeats, safeTrim)
      _uiState.update {
        it.copy(
          selectedBeatId = secondHalf.id,
          statusMessage = "Split beat at ${playhead / 1000.0}s",
        )
      }
    }
  }

  private fun rippleDeleteBeat(beatId: String) {
    val state = _uiState.value
    val clip = state.clip ?: return
    if (clip.beats.size <= 1) {
      _uiState.update { it.copy(statusMessage = "Timeline must keep at least 1 story beat") }
      return
    }
    val removedIndex = clip.beats.indexOfFirst { it.id == beatId }
    if (removedIndex < 0) return

    pushUndoSnapshot()
    val removed = clip.beats[removedIndex]
    val remaining = clip.beats.filterNot { it.id == beatId }
      .mapIndexed { idx, b -> b.copy(orderIndex = idx) }
    val newTotal = remaining.sumOf { it.durationMs }.coerceAtLeast(1_000L)
    val adjustedTrim = TrimRange(
      startMs = state.trimRange.startMs.coerceIn(0L, (newTotal - 1_000L).coerceAtLeast(0L)),
      endMs = (state.trimRange.endMs - removed.durationMs).coerceIn(1_000L, newTotal),
    )

    viewModelScope.launch {
      clipRepository.replaceClipBeats(clip.id, remaining, adjustedTrim)
      playerController.loadMedia(clip.sourceVideoUri, adjustedTrim, newTotal)
      _uiState.update {
        it.copy(
          trimRange = adjustedTrim,
          selectedBeatId = remaining.getOrNull(removedIndex.coerceAtMost(remaining.lastIndex))?.id,
          statusMessage = "Ripple-deleted \"${removed.headline}\" (−${removed.durationMs / 1000L}s)",
        )
      }
    }
  }

  private fun performUndo() {
    val clip = _uiState.value.clip ?: return
    val previous = undoStack.removeLastOrNull() ?: return
    redoStack.addLast(TimelineSnapshot(beats = clip.beats, trimRange = _uiState.value.trimRange))
    syncUndoFlags()
    applySnapshot(clip, previous, "Undid last timeline edit")
  }

  private fun performRedo() {
    val clip = _uiState.value.clip ?: return
    val next = redoStack.removeLastOrNull() ?: return
    undoStack.addLast(TimelineSnapshot(beats = clip.beats, trimRange = _uiState.value.trimRange))
    syncUndoFlags()
    applySnapshot(clip, next, "Redid timeline edit")
  }

  private fun applySnapshot(clip: ClipProject, snapshot: TimelineSnapshot, label: String) {
    viewModelScope.launch {
      clipRepository.replaceClipBeats(clip.id, snapshot.beats, snapshot.trimRange)
      val total = snapshot.beats.sumOf { it.durationMs }.coerceAtLeast(10_000L)
      playerController.loadMedia(clip.sourceVideoUri, snapshot.trimRange, total)
      _uiState.update {
        it.copy(
          trimRange = snapshot.trimRange,
          hasUnsavedTrim = false,
          statusMessage = label,
        )
      }
    }
  }

  private fun bindClip(clipId: String) {
    if (boundClipId == clipId) {
      refreshCompositionMetadata()
      return
    }
    boundClipId = clipId
    undoStack.clear()
    redoStack.clear()
    observeJob?.cancel()
    observeJob = viewModelScope.launch {
      combine(
        clipRepository.observeClip(clipId),
        clipRepository.observeBrollAssets(),
        playerController.state,
        creatorCloneStore.profile,
      ) { clip, assets, playerState, cloneProfile ->
        listOf(clip, assets, playerState, cloneProfile)
      }.collect { tuple ->
        val clip = tuple[0] as ClipProject?
        @Suppress("UNCHECKED_CAST")
        val assets = tuple[1] as List<BrollAsset>
        val playerState = tuple[2] as ClipPlayerState
        val cloneProfile = tuple[3] as com.clipstudio.core.model.CreatorCloneProfile
        if (clip != null) {
          val previousClip = _uiState.value.clip
          val previousUri = previousClip?.sourceVideoUri
          val resolvedTrim = if (_uiState.value.hasUnsavedTrim) {
            _uiState.value.trimRange
          } else {
            TrimRange(
              startMs = clip.trimRange.startMs.coerceIn(0L, (clip.totalDurationMs - 1_000L).coerceAtLeast(0L)),
              endMs = clip.trimRange.endMs.coerceIn(1_000L, clip.totalDurationMs),
            )
          }
          if (previousUri != clip.sourceVideoUri || previousClip == null) {
            playerController.loadMedia(clip.sourceVideoUri, resolvedTrim, clip.totalDurationMs)
          }
          val clearedFilmstrip = if (clip.sourceVideoUri.isNullOrBlank()) {
            lastExtractedUri = null
            emptyList()
          } else {
            if (clip.sourceVideoUri != lastExtractedUri) {
              lastExtractedUri = clip.sourceVideoUri
              extractFilmstrip(clip.sourceVideoUri, clip.totalDurationMs)
            }
            _uiState.value.filmstripFrames
          }
          val attached = assets.filter { it.id in clip.attachedOverlayIds }
          val needsMetadataRefresh = previousClip != clip ||
            _uiState.value.trimRange != resolvedTrim ||
            _uiState.value.compositionSummary == null
          val (avatarEnrolled, portraitPath, plan) = if (needsMetadataRefresh) {
            withContext(Dispatchers.IO) {
              val enrolled = renderScheduler.isAvatarEnrolled(clip.id) || cloneProfile.hasVideoClone
              val portrait = renderScheduler.resolveAvatarPortraitFile(clip.id)?.absolutePath
                ?: cloneProfile.avatarPortraitPngPath
              val currentRes = _uiState.value.selectedResolution
              val currentFps = _uiState.value.selectedFrameRate
              val builtPlan = StudioFrameCanvasGenerator.buildCompositionPlan(
                clip = clip.copy(trimRange = resolvedTrim),
                resolution = currentRes,
                frameRate = currentFps,
              )
              Triple(enrolled, portrait, builtPlan)
            }
          } else {
            Triple(
              _uiState.value.avatarEnrolledOnDisk || cloneProfile.hasVideoClone,
              _uiState.value.avatarPortraitPngPath ?: cloneProfile.avatarPortraitPngPath,
              _uiState.value.compositionSummary,
            )
          }
          _uiState.update {
            it.copy(
              clip = clip,
              playerState = playerState,
              trimRange = resolvedTrim,
              attachedAssets = attached,
              filmstripFrames = clearedFilmstrip,
              selectedBeatId = it.selectedBeatId ?: clip.beats.firstOrNull()?.id,
              avatarEnrolledOnDisk = avatarEnrolled,
              avatarPortraitPngPath = portraitPath,
              voiceCloneReady = cloneProfile.hasVoiceClone,
              compositionSummary = plan,
            )
          }
        }
      }
    }
  }

  private fun refreshCompositionMetadata() {
    val state = _uiState.value
    val clip = state.clip ?: return
    viewModelScope.launch {
      val cloneProfile = creatorCloneStore.profile.first()
      val (enrolled, portraitPath, plan) = withContext(Dispatchers.IO) {
        val avatarEnrolled = renderScheduler.isAvatarEnrolled(clip.id) || cloneProfile.hasVideoClone
        val portrait = renderScheduler.resolveAvatarPortraitFile(clip.id)?.absolutePath
          ?: cloneProfile.avatarPortraitPngPath
        val builtPlan = StudioFrameCanvasGenerator.buildCompositionPlan(
          clip = clip.copy(trimRange = state.trimRange),
          resolution = state.selectedResolution,
          frameRate = state.selectedFrameRate,
        )
        Triple(avatarEnrolled, portrait, builtPlan)
      }
      _uiState.update {
        it.copy(
          avatarEnrolledOnDisk = enrolled,
          avatarPortraitPngPath = portraitPath,
          voiceCloneReady = cloneProfile.hasVoiceClone,
          compositionSummary = plan,
        )
      }
    }
  }

  private fun extractFilmstrip(uri: String?, durationMs: Long) {
    filmstripJob?.cancel()
    filmstripJob = viewModelScope.launch {
      val frames = filmstripExtractor.extractThumbnails(uri, durationMs, frameCount = 10)
      _uiState.update { it.copy(filmstripFrames = frames) }
    }
  }

  private fun commitTrimRange() {
    val clip = _uiState.value.clip ?: return
    val range = _uiState.value.trimRange
    viewModelScope.launch {
      clipRepository.updateTrimRange(clip.id, range)
      playerController.loadMedia(clip.sourceVideoUri, range, clip.totalDurationMs)
      _uiState.update {
        it.copy(
          hasUnsavedTrim = false,
          isTrimHandleActive = false,
          statusMessage = "Trim saved (${range.durationMs / 1000.0}s)",
        )
      }
      refreshCompositionMetadata()
    }
  }

  private fun enqueueRender() {
    val clip = _uiState.value.clip ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isEnqueuingRender = true) }
      if (_uiState.value.hasUnsavedTrim) {
        clipRepository.updateTrimRange(clip.id, _uiState.value.trimRange)
      }
      val settings = settingsRepository.settings.first()
      renderScheduler.enqueueRender(
        clipId = clip.id,
        clipTitle = clip.title,
        resolution = _uiState.value.selectedResolution,
        frameRate = _uiState.value.selectedFrameRate,
        burnInLowerThird = settings.burnInLowerThird,
      )
      _uiState.update {
        it.copy(
          isEnqueuingRender = false,
          hasUnsavedTrim = false,
          isTrimHandleActive = false,
          showExportSheet = false,
          burnInLowerThird = settings.burnInLowerThird,
          statusMessage = "Render queued in WorkManager",
        )
      }
      _effects.emit(EditorEffect.NavigateToRenderQueue)
    }
  }

  override fun onCleared() {
    playerController.release()
    super.onCleared()
  }

  companion object {
    private const val MAX_UNDO_HISTORY = 24
    private const val MIN_SPLIT_PART_MS = 1_000L
  }
}
