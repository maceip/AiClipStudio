package com.clipstudio.feature.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.SavedStateHandle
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
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class TimelineSnapshot(
  val beats: List<StoryBeat>,
  val trimRange: TrimRange,
)

data class EditorUiState(
  val clip: ClipProject? = null,
  val isLoaded: Boolean = false,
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
  val avatarPortraitBitmap: Bitmap? = null,
  val autoCaptionsEnabled: Boolean = true,
  val dittoAnimatedExportReady: Boolean = false,
  val waveformPeaks: List<Float> = emptyList(),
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
  data object CommitTrimAndExit : EditorIntent
  data class SetZoomScale(val scale: Float) : EditorIntent
  data class SelectBeat(val beatId: String?) : EditorIntent
  data object SplitAtPlayhead : EditorIntent
  data class RippleDeleteBeat(val beatId: String) : EditorIntent
  data object Undo : EditorIntent
  data object Redo : EditorIntent
  data class SetExportSheetVisible(val visible: Boolean) : EditorIntent
  data class SelectResolution(val resolution: ExportResolution) : EditorIntent
  data class SelectFrameRate(val frameRate: ExportFrameRate) : EditorIntent
  data class SetBurnInLowerThird(val enabled: Boolean) : EditorIntent
  data class SetAutoCaptions(val enabled: Boolean) : EditorIntent
  data class UpdateBeats(val beats: List<StoryBeat>) : EditorIntent
  data object EnqueueRender : EditorIntent
  data object ClearMessage : EditorIntent
}

sealed interface EditorEffect {
  data object NavigateToRenderQueue : EditorEffect
  data object NavigateBack : EditorEffect
}

@HiltViewModel
class EditorViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  private val creatorCloneStore: CreatorCloneStore,
  private val settingsRepository: SettingsRepository,
  val playerController: ClipPlayerController,
  private val filmstripExtractor: FilmstripExtractor,
  private val renderScheduler: RenderScheduler,
  private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

  constructor(
    clipRepository: ClipRepository,
    creatorCloneStore: CreatorCloneStore,
    settingsRepository: SettingsRepository,
    playerController: ClipPlayerController,
    filmstripExtractor: FilmstripExtractor,
    renderScheduler: RenderScheduler,
  ) : this(
    clipRepository = clipRepository,
    creatorCloneStore = creatorCloneStore,
    settingsRepository = settingsRepository,
    playerController = playerController,
    filmstripExtractor = filmstripExtractor,
    renderScheduler = renderScheduler,
    savedStateHandle = SavedStateHandle(),
  )

  private val _uiState = MutableStateFlow(EditorUiState())
  val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

  private val _effects = MutableSharedFlow<EditorEffect>()
  val effects: SharedFlow<EditorEffect> = _effects.asSharedFlow()

  private var boundClipId: String? = null
  private var observeJob: Job? = null
  private var filmstripJob: Job? = null
  private var lastExtractedUri: String? = null
  private var lastCloneProfile: CreatorCloneProfile? = null
  private var lastDecodedPortraitKey: String? = null

  private val undoStack = ArrayDeque<TimelineSnapshot>()
  private val redoStack = ArrayDeque<TimelineSnapshot>()

  init {
    val savedZoom = savedStateHandle.get<Float>(KEY_ZOOM_SCALE)?.coerceIn(1f, 4f) ?: 1f
    val savedBeatId = savedStateHandle.get<String>(KEY_SELECTED_BEAT_ID)
    val savedUnsaved = savedStateHandle.get<Boolean>(KEY_HAS_UNSAVED_TRIM) == true
    val resOverridden = savedStateHandle.get<Boolean>(KEY_RES_OVERRIDDEN) == true
    val fpsOverridden = savedStateHandle.get<Boolean>(KEY_FPS_OVERRIDDEN) == true
    val savedRes = if (resOverridden) {
      savedStateHandle.get<String>(KEY_RESOLUTION)?.let { name ->
        runCatching { ExportResolution.valueOf(name) }.getOrNull()
      }
    } else {
      null
    }
    val savedFps = if (fpsOverridden) {
      savedStateHandle.get<String>(KEY_FRAME_RATE)?.let { name ->
        runCatching { ExportFrameRate.valueOf(name) }.getOrNull()
      }
    } else {
      null
    }
    _uiState.update {
      it.copy(
        zoomScale = savedZoom,
        selectedBeatId = savedBeatId,
        hasUnsavedTrim = savedUnsaved,
        selectedResolution = savedRes ?: it.selectedResolution,
        selectedFrameRate = savedFps ?: it.selectedFrameRate,
      )
    }

    viewModelScope.launch {
      settingsRepository.settings.collect { settings ->
        val isResOverridden = savedStateHandle.get<Boolean>(KEY_RES_OVERRIDDEN) == true
        val isFpsOverridden = savedStateHandle.get<Boolean>(KEY_FPS_OVERRIDDEN) == true
        _uiState.update { current ->
          current.copy(
            selectedResolution = if (isResOverridden) current.selectedResolution else settings.defaultResolution,
            selectedFrameRate = if (isFpsOverridden) current.selectedFrameRate else settings.defaultFrameRate,
            burnInLowerThird = settings.burnInLowerThird,
            autoCaptionsEnabled = settings.autoCaptionsEnabled,
          )
        }
        refreshCompositionMetadata()
      }
    }

    savedStateHandle.get<String>(KEY_CLIP_ID)?.takeIf { it.isNotBlank() }?.let { savedClipId ->
      bindClip(savedClipId)
    }
  }

  fun onIntent(intent: EditorIntent) {
    when (intent) {
      is EditorIntent.BindClip -> bindClip(intent.clipId)
      EditorIntent.TogglePlayPause -> playerController.togglePlayPause()
      is EditorIntent.SeekTo -> playerController.seekTo(intent.positionMs)
      is EditorIntent.SetPlaybackSpeed -> setPlaybackSpeed(intent.speed)
      is EditorIntent.SetTrimHandleActive -> _uiState.update { it.copy(isTrimHandleActive = intent.active) }
      is EditorIntent.UpdateTrimRange -> updateTrimRange(intent.startMs, intent.endMs, intent.recordUndo)
      EditorIntent.CommitTrimRange -> commitTrimRange(navigateBackOnComplete = false)
      EditorIntent.CommitTrimAndExit -> commitTrimRange(navigateBackOnComplete = true)
      is EditorIntent.SetZoomScale -> {
        val clamped = intent.scale.coerceIn(1f, 4f)
        savedStateHandle[KEY_ZOOM_SCALE] = clamped
        _uiState.update { it.copy(zoomScale = clamped) }
      }
      is EditorIntent.SelectBeat -> {
        savedStateHandle[KEY_SELECTED_BEAT_ID] = intent.beatId
        _uiState.update { it.copy(selectedBeatId = intent.beatId) }
      }
      EditorIntent.SplitAtPlayhead -> splitBeatAtPlayhead()
      is EditorIntent.RippleDeleteBeat -> rippleDeleteBeat(intent.beatId)
      EditorIntent.Undo -> performUndo()
      EditorIntent.Redo -> performRedo()
      is EditorIntent.SetExportSheetVisible -> {
        _uiState.update { it.copy(showExportSheet = intent.visible) }
        if (intent.visible) refreshCompositionMetadata()
      }
      is EditorIntent.SelectResolution -> {
        savedStateHandle[KEY_RESOLUTION] = intent.resolution.name
        savedStateHandle[KEY_RES_OVERRIDDEN] = true
        _uiState.update { it.copy(selectedResolution = intent.resolution) }
        refreshCompositionMetadata()
      }
      is EditorIntent.SelectFrameRate -> {
        savedStateHandle[KEY_FRAME_RATE] = intent.frameRate.name
        savedStateHandle[KEY_FPS_OVERRIDDEN] = true
        _uiState.update { it.copy(selectedFrameRate = intent.frameRate) }
        refreshCompositionMetadata()
      }
      is EditorIntent.SetBurnInLowerThird -> {
        _uiState.update { it.copy(burnInLowerThird = intent.enabled) }
        viewModelScope.launch {
          settingsRepository.setBurnInLowerThird(intent.enabled)
        }
      }
      is EditorIntent.SetAutoCaptions -> {
        _uiState.update { it.copy(autoCaptionsEnabled = intent.enabled) }
        viewModelScope.launch {
          settingsRepository.setAutoCaptions(intent.enabled)
        }
      }
      is EditorIntent.UpdateBeats -> updateBeats(intent.beats)
      EditorIntent.EnqueueRender -> enqueueRender()
      EditorIntent.ClearMessage -> _uiState.update { it.copy(statusMessage = null) }
    }
  }

  private fun updateBeats(editedBeats: List<StoryBeat>) {
    val clip = _uiState.value.clip ?: return
    if (editedBeats.isEmpty()) return
    val oldById = clip.beats.associateBy { it.id }
    val changedNarrationIds = editedBeats.filter { beat ->
      val prev = oldById[beat.id]
      prev != null && prev.narration.trim() != beat.narration.trim()
    }.map { it.id }.toSet()
    val sanitized = editedBeats.mapIndexed { idx, beat ->
      val cleanNarration = beat.narration.trim().ifBlank { oldById[beat.id]?.narration.orEmpty() }
      val cleanHeadline = beat.headline.trim().ifBlank {
        cleanNarration.split(Regex("\\s+")).take(6).joinToString(" ").ifBlank { beat.role.displayTitle }
      }
      beat.copy(
        orderIndex = idx,
        headline = cleanHeadline,
        narration = cleanNarration,
        voiceoverPath = if (beat.id in changedNarrationIds) null else beat.voiceoverPath,
      )
    }
    viewModelScope.launch {
      withContext(NonCancellable) {
        clipRepository.updateClipScriptPreservingMedia(
          clipId = clip.id,
          title = clip.title,
          ideaPrompt = clip.ideaPrompt,
          deskTag = clip.deskTag,
          beats = sanitized,
          clearVoiceoverBeatIds = changedNarrationIds,
        )
      }
      _uiState.update {
        it.copy(
          statusMessage = if (changedNarrationIds.isNotEmpty()) {
            "Beats saved — re-speak edited beats in Voice"
          } else {
            "Beats saved"
          },
        )
      }
      refreshCompositionMetadata()
    }
  }

  private fun setPlaybackSpeed(speed: Float) {
    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
    playerController.setPlaybackSpeed(safeSpeed)
    savedStateHandle[KEY_PLAYBACK_SPEED] = safeSpeed
    val currentClip = _uiState.value.clip
    if (currentClip != null) {
      _uiState.update { state ->
        state.copy(clip = state.clip?.copy(playbackSpeed = safeSpeed))
      }
      viewModelScope.launch {
        withContext(NonCancellable) {
          clipRepository.updatePlaybackSpeed(currentClip.id, safeSpeed)
        }
        refreshCompositionMetadata()
      }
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

  private fun clampTrimRange(startMs: Long, endMs: Long, totalDurationMs: Long): TrimRange {
    val safeTotal = totalDurationMs.coerceAtLeast(1_000L)
    val clampedStart = startMs.coerceIn(0L, (safeTotal - 1_000L).coerceAtLeast(0L))
    val minEnd = (clampedStart + 1_000L).coerceAtMost(safeTotal)
    val clampedEnd = endMs.coerceIn(minEnd, safeTotal)
    return TrimRange(clampedStart, clampedEnd)
  }

  private fun updateTrimRange(startMs: Long, endMs: Long, recordUndo: Boolean) {
    val state = _uiState.value
    val total = state.clip?.totalDurationMs ?: 28_000L
    val step = state.frameStepMs
    if (recordUndo) {
      pushUndoSnapshot()
    }
    val snappedStart = (startMs / step) * step
    val snappedEnd = (endMs / step) * step
    val range = clampTrimRange(snappedStart, snappedEnd, total)
    savedStateHandle[KEY_TRIM_START_MS] = range.startMs
    savedStateHandle[KEY_TRIM_END_MS] = range.endMs
    savedStateHandle[KEY_HAS_UNSAVED_TRIM] = true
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
      headline = target.headline,
      durationMs = firstDuration,
    )
    val secondHalf = target.copy(
      id = "beat_split_${UUID.randomUUID().toString().take(6)}",
      headline = target.headline,
      durationMs = secondDuration,
      voiceoverPath = null,
    )

    val updatedBeats = buildList {
      addAll(clip.beats.take(targetIdx))
      add(firstHalf)
      add(secondHalf)
      addAll(clip.beats.drop(targetIdx + 1))
    }.mapIndexed { idx, b -> b.copy(orderIndex = idx) }

    val newTotal = updatedBeats.sumOf { it.durationMs }.coerceAtLeast(1_000L)
    val safeTrim = clampTrimRange(state.trimRange.startMs, state.trimRange.endMs, newTotal)

    viewModelScope.launch {
      withContext(NonCancellable) {
        clipRepository.replaceClipBeats(clip.id, updatedBeats, safeTrim)
      }
      savedStateHandle[KEY_SELECTED_BEAT_ID] = secondHalf.id
      savedStateHandle[KEY_TRIM_START_MS] = safeTrim.startMs
      savedStateHandle[KEY_TRIM_END_MS] = safeTrim.endMs
      savedStateHandle[KEY_HAS_UNSAVED_TRIM] = false
      playerController.loadMedia(
        uriString = clip.sourceVideoUri,
        trimRange = safeTrim,
        fallbackDurationMs = newTotal,
        beats = updatedBeats,
        clipVoiceoverPath = clip.voiceoverPath,
      )
      _uiState.update {
        it.copy(
          trimRange = safeTrim,
          hasUnsavedTrim = false,
          isTrimHandleActive = false,
          selectedBeatId = secondHalf.id,
          statusMessage = "Split beat at ${playhead / 1000.0}s",
        )
      }
      refreshCompositionMetadata()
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
    val adjustedTrim = clampTrimRange(
      startMs = state.trimRange.startMs,
      endMs = state.trimRange.endMs - removed.durationMs,
      totalDurationMs = newTotal,
    )
    val nextSelectedId = remaining.getOrNull(removedIndex.coerceAtMost(remaining.lastIndex))?.id

    viewModelScope.launch {
      withContext(NonCancellable) {
        clipRepository.replaceClipBeats(clip.id, remaining, adjustedTrim)
      }
      savedStateHandle[KEY_SELECTED_BEAT_ID] = nextSelectedId
      savedStateHandle[KEY_TRIM_START_MS] = adjustedTrim.startMs
      savedStateHandle[KEY_TRIM_END_MS] = adjustedTrim.endMs
      savedStateHandle[KEY_HAS_UNSAVED_TRIM] = false
      playerController.loadMedia(
        uriString = clip.sourceVideoUri,
        trimRange = adjustedTrim,
        fallbackDurationMs = newTotal,
        beats = remaining,
        clipVoiceoverPath = clip.voiceoverPath,
      )
      _uiState.update {
        it.copy(
          trimRange = adjustedTrim,
          hasUnsavedTrim = false,
          isTrimHandleActive = false,
          selectedBeatId = nextSelectedId,
          statusMessage = "Ripple-deleted \"${removed.headline}\" (−${removed.durationMs / 1000L}s)",
        )
      }
      refreshCompositionMetadata()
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
      withContext(NonCancellable) {
        clipRepository.replaceClipBeats(clip.id, snapshot.beats, snapshot.trimRange)
      }
      val total = snapshot.beats.sumOf { it.durationMs }.coerceAtLeast(1_000L)
      savedStateHandle[KEY_TRIM_START_MS] = snapshot.trimRange.startMs
      savedStateHandle[KEY_TRIM_END_MS] = snapshot.trimRange.endMs
      savedStateHandle[KEY_HAS_UNSAVED_TRIM] = false
      playerController.loadMedia(
        uriString = clip.sourceVideoUri,
        trimRange = snapshot.trimRange,
        fallbackDurationMs = total,
        beats = snapshot.beats,
        clipVoiceoverPath = clip.voiceoverPath,
      )
      _uiState.update {
        it.copy(
          trimRange = snapshot.trimRange,
          hasUnsavedTrim = false,
          isTrimHandleActive = false,
          statusMessage = label,
        )
      }
      refreshCompositionMetadata()
    }
  }

  private fun bindClip(clipId: String) {
    if (boundClipId == clipId) {
      refreshCompositionMetadata()
      return
    }
    val previousSavedClipId = savedStateHandle.get<String>(KEY_CLIP_ID)
    if (previousSavedClipId != null && previousSavedClipId != clipId) {
      savedStateHandle[KEY_HAS_UNSAVED_TRIM] = false
      savedStateHandle.remove<Long>(KEY_TRIM_START_MS)
      savedStateHandle.remove<Long>(KEY_TRIM_END_MS)
      savedStateHandle.remove<String>(KEY_SELECTED_BEAT_ID)
      savedStateHandle.remove<Float>(KEY_PLAYBACK_SPEED)
    }
    savedStateHandle[KEY_CLIP_ID] = clipId
    boundClipId = clipId
    undoStack.clear()
    redoStack.clear()
    lastCloneProfile = null
    observeJob?.cancel()
    observeJob = viewModelScope.launch {
      combine(
        clipRepository.observeClip(clipId),
        clipRepository.observeBrollAssets(),
        playerController.state,
        creatorCloneStore.profile,
      ) { clip, assets, playerState, cloneProfile ->
        BoundTuple(clip, assets, playerState, cloneProfile)
      }.collect { (clip, assets, playerState, cloneProfile) ->
        if (clip == null) {
          _uiState.update { it.copy(clip = null, isLoaded = true, playerState = playerState) }
        } else {
          val previousClip = _uiState.value.clip
          val savedUnsaved = savedStateHandle.get<Boolean>(KEY_HAS_UNSAVED_TRIM) == true
          val savedStart = savedStateHandle.get<Long>(KEY_TRIM_START_MS)
          val savedEnd = savedStateHandle.get<Long>(KEY_TRIM_END_MS)
          val resolvedTrim = when {
            _uiState.value.hasUnsavedTrim -> clampTrimRange(
              _uiState.value.trimRange.startMs,
              _uiState.value.trimRange.endMs,
              clip.totalDurationMs,
            )
            savedUnsaved && savedStart != null && savedEnd != null -> clampTrimRange(
              savedStart,
              savedEnd,
              clip.totalDurationMs,
            )
            else -> clampTrimRange(clip.trimRange.startMs, clip.trimRange.endMs, clip.totalDurationMs)
          }

          val mediaChanged = previousClip == null ||
            previousClip.sourceVideoUri != clip.sourceVideoUri ||
            previousClip.beats != clip.beats ||
            previousClip.voiceoverPath != clip.voiceoverPath
          if (mediaChanged) {
            playerController.loadMedia(
              uriString = clip.sourceVideoUri,
              trimRange = resolvedTrim,
              fallbackDurationMs = clip.totalDurationMs,
              beats = clip.beats,
              clipVoiceoverPath = clip.voiceoverPath,
            )
            if (previousClip == null) {
              val restoredSpeed = savedStateHandle.get<Float>(KEY_PLAYBACK_SPEED) ?: clip.playbackSpeed
              playerController.setPlaybackSpeed(restoredSpeed)
            }
          }

          val attached = assets.filter {
            it.id in clip.attachedOverlayIds ||
              (!clip.sourceVideoUri.isNullOrBlank() && it.mediaUri == clip.sourceVideoUri)
          }

          val needsMetadataRefresh = previousClip != clip ||
            _uiState.value.trimRange != resolvedTrim ||
            _uiState.value.compositionSummary == null ||
            lastCloneProfile != cloneProfile

          val metadata = if (needsMetadataRefresh) {
            lastCloneProfile = cloneProfile
            resolveAvatarAndComposition(
              clip = clip,
              resolvedTrim = resolvedTrim,
              cloneProfile = cloneProfile,
              resolution = _uiState.value.selectedResolution,
              frameRate = _uiState.value.selectedFrameRate,
              playbackSpeed = playerState.playbackSpeed,
            )
          } else {
            null
          }

          _uiState.update { current ->
            val nextSelectedBeat = current.selectedBeatId?.takeIf { id ->
              clip.beats.any { it.id == id }
            } ?: clip.beats.firstOrNull()?.id
            current.copy(
              clip = clip,
              isLoaded = true,
              playerState = playerState,
              trimRange = resolvedTrim,
              hasUnsavedTrim = current.hasUnsavedTrim || savedUnsaved,
              attachedAssets = attached,
              selectedBeatId = nextSelectedBeat,
              avatarEnrolledOnDisk = metadata?.enrolled ?: current.avatarEnrolledOnDisk,
              avatarPortraitPngPath = if (metadata != null) metadata.portraitPath else current.avatarPortraitPngPath,
              avatarPortraitBitmap = if (metadata != null) metadata.portraitBitmap else current.avatarPortraitBitmap,
              dittoAnimatedExportReady = metadata?.dittoReady ?: current.dittoAnimatedExportReady,
              voiceCloneReady = cloneProfile.hasVoiceClone,
              compositionSummary = metadata?.plan ?: current.compositionSummary,
              waveformPeaks = metadata?.waveformPeaks ?: current.waveformPeaks,
            )
          }
        }
      }
    }
  }

  private suspend fun resolveAvatarAndComposition(
    clip: ClipProject,
    resolvedTrim: TrimRange,
    cloneProfile: CreatorCloneProfile,
    resolution: ExportResolution,
    frameRate: ExportFrameRate,
    playbackSpeed: Float,
  ): AvatarAndPlanMetadata = withContext(Dispatchers.IO) {
    val effectiveProfile = creatorCloneStore.resolveEffectiveAvatarProfile(clip.id)
    val portraitFile = creatorCloneStore.resolveEffectiveAvatarPortraitFile(clip.id)
    val clonePortrait = cloneProfile.avatarPortraitPngPath?.takeIf { File(it).isFile }
    val enrolled = effectiveProfile != null || cloneProfile.hasVideoClone
    val portraitPath = portraitFile?.absolutePath ?: clonePortrait
    val portraitCacheKey = portraitPath?.let { path ->
      val f = File(path)
      "$path:${f.lastModified()}:${f.length()}"
    }
    val portraitBitmap = when {
      portraitPath == null -> {
        lastDecodedPortraitKey = null
        null
      }
      portraitCacheKey == lastDecodedPortraitKey &&
        _uiState.value.avatarPortraitBitmap?.let { !it.isRecycled } == true -> {
        _uiState.value.avatarPortraitBitmap
      }
      else -> {
        val decoded = runCatching { BitmapFactory.decodeFile(portraitPath) }.getOrNull()
        lastDecodedPortraitKey = portraitCacheKey
        decoded
      }
    }
    val dittoReady = renderScheduler.isAnimatedDittoExportReady()
    val builtPlan = StudioFrameCanvasGenerator.buildCompositionPlan(
      clip = clip.copy(trimRange = resolvedTrim),
      resolution = resolution,
      frameRate = frameRate,
      playbackSpeed = playbackSpeed,
    )
    val waveformPeaks = extractRealClipWaveformPeaks(clip, barCount = 16)
    AvatarAndPlanMetadata(
      enrolled = enrolled,
      portraitPath = portraitPath,
      portraitBitmap = portraitBitmap,
      dittoReady = dittoReady,
      plan = builtPlan,
      waveformPeaks = waveformPeaks,
    )
  }

  private fun refreshCompositionMetadata() {
    val state = _uiState.value
    val clip = state.clip ?: return
    viewModelScope.launch {
      val cloneProfile = creatorCloneStore.profile.first()
      lastCloneProfile = cloneProfile
      val metadata = resolveAvatarAndComposition(
        clip = clip,
        resolvedTrim = state.trimRange,
        cloneProfile = cloneProfile,
        resolution = state.selectedResolution,
        frameRate = state.selectedFrameRate,
        playbackSpeed = state.playerState.playbackSpeed,
      )
      _uiState.update {
        it.copy(
          avatarEnrolledOnDisk = metadata.enrolled,
          avatarPortraitPngPath = metadata.portraitPath,
          avatarPortraitBitmap = metadata.portraitBitmap,
          dittoAnimatedExportReady = metadata.dittoReady,
          voiceCloneReady = cloneProfile.hasVoiceClone,
          compositionSummary = metadata.plan,
          waveformPeaks = metadata.waveformPeaks,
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

  private fun commitTrimRange(navigateBackOnComplete: Boolean) {
    val clip = _uiState.value.clip ?: return
    val range = _uiState.value.trimRange
    viewModelScope.launch {
      withContext(NonCancellable) {
        clipRepository.updateTrimRange(clip.id, range)
      }
      savedStateHandle[KEY_TRIM_START_MS] = range.startMs
      savedStateHandle[KEY_TRIM_END_MS] = range.endMs
      savedStateHandle[KEY_HAS_UNSAVED_TRIM] = false
      playerController.loadMedia(
        uriString = clip.sourceVideoUri,
        trimRange = range,
        fallbackDurationMs = clip.totalDurationMs,
        beats = clip.beats,
        clipVoiceoverPath = clip.voiceoverPath,
      )
      _uiState.update {
        it.copy(
          hasUnsavedTrim = false,
          isTrimHandleActive = false,
          statusMessage = "Trim saved (${range.durationMs / 1000.0}s)",
        )
      }
      refreshCompositionMetadata()
      if (navigateBackOnComplete) {
        _effects.emit(EditorEffect.NavigateBack)
      }
    }
  }

  private fun enqueueRender() {
    val current = _uiState.value
    val clip = current.clip ?: return
    if (current.isEnqueuingRender) return
    val speed = current.playerState.playbackSpeed.coerceIn(0.5f, 2.0f)
    val burnInLowerThird = current.burnInLowerThird
    val autoCaptionsEnabled = current.autoCaptionsEnabled
    val resolution = current.selectedResolution
    val frameRate = current.selectedFrameRate
    val trimToCommit = if (current.hasUnsavedTrim) current.trimRange else null
    _uiState.update { it.copy(isEnqueuingRender = true) }
    viewModelScope.launch {
      try {
        withContext(NonCancellable) {
          if (trimToCommit != null) {
            clipRepository.updateTrimRange(clip.id, trimToCommit)
          }
          if (clip.playbackSpeed != speed) {
            clipRepository.updatePlaybackSpeed(clip.id, speed)
          }
          renderScheduler.enqueueRender(
            clipId = clip.id,
            clipTitle = clip.title,
            resolution = resolution,
            frameRate = frameRate,
            burnInLowerThird = burnInLowerThird,
            playbackSpeed = speed,
            autoCaptionsEnabled = autoCaptionsEnabled,
          )
        }
        savedStateHandle[KEY_HAS_UNSAVED_TRIM] = false
        _uiState.update {
          it.copy(
            isEnqueuingRender = false,
            hasUnsavedTrim = false,
            isTrimHandleActive = false,
            showExportSheet = false,
            burnInLowerThird = burnInLowerThird,
            autoCaptionsEnabled = autoCaptionsEnabled,
            statusMessage = "Render queued in WorkManager",
          )
        }
        _effects.emit(EditorEffect.NavigateToRenderQueue)
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            isEnqueuingRender = false,
            statusMessage = t.message ?: "Failed to queue render",
          )
        }
      }
    }
  }

  override fun onCleared() {
    playerController.release()
    super.onCleared()
  }

  private data class BoundTuple(
    val clip: ClipProject?,
    val assets: List<BrollAsset>,
    val playerState: ClipPlayerState,
    val cloneProfile: CreatorCloneProfile,
  )

  private data class AvatarAndPlanMetadata(
    val enrolled: Boolean,
    val portraitPath: String?,
    val portraitBitmap: Bitmap?,
    val dittoReady: Boolean,
    val plan: StudioCompositionPlan,
    val waveformPeaks: List<Float>,
  )

  private fun extractRealClipWaveformPeaks(clip: ClipProject, barCount: Int): List<Float> {
    val wavFiles = clip.beats
      .sortedBy { it.orderIndex }
      .mapNotNull { it.voiceoverPath?.let(::File)?.takeIf { f -> f.isFile && f.length() > 44L } }
      .ifEmpty {
        listOfNotNull(clip.voiceoverPath?.let(::File)?.takeIf { f -> f.isFile && f.length() > 44L })
      }
    if (wavFiles.isEmpty()) return emptyList()
    val allSamples = ArrayList<Short>()
    for (file in wavFiles) {
      runCatching {
        val bytes = file.readBytes()
        if (bytes.size <= 44) return@runCatching
        val pcmStart = findWavDataOffset(bytes)
        val totalSamples = (bytes.size - pcmStart) / 2
        val stride = (totalSamples / 2048).coerceAtLeast(1)
        var i = pcmStart
        while (i + 1 < bytes.size) {
          val lo = bytes[i].toInt() and 0xFF
          val hi = bytes[i + 1].toInt()
          allSamples.add(((hi shl 8) or lo).toShort())
          i += 2 * stride
        }
      }
    }
    if (allSamples.isEmpty()) return emptyList()
    val bins = barCount.coerceAtLeast(4)
    val chunk = (allSamples.size / bins).coerceAtLeast(1)
    val raw = FloatArray(bins) { b ->
      val start = b * chunk
      val end = if (b == bins - 1) allSamples.size else ((b + 1) * chunk).coerceAtMost(allSamples.size)
      if (start >= end) {
        0f
      } else {
        var sumSq = 0.0
        for (k in start until end) {
          val n = allSamples[k].toDouble() / Short.MAX_VALUE.toDouble()
          sumSq += n * n
        }
        kotlin.math.sqrt(sumSq / (end - start)).toFloat()
      }
    }
    val maxPeak = raw.maxOrNull()?.coerceAtLeast(0.05f) ?: 1f
    return raw.map { (it / maxPeak).coerceIn(0.08f, 1f) }
  }

  private fun findWavDataOffset(bytes: ByteArray): Int {
    var pos = 12
    while (pos + 8 <= bytes.size) {
      if (
        bytes[pos] == 'd'.code.toByte() &&
        bytes[pos + 1] == 'a'.code.toByte() &&
        bytes[pos + 2] == 't'.code.toByte() &&
        bytes[pos + 3] == 'a'.code.toByte()
      ) {
        return pos + 8
      }
      val sz = (bytes[pos + 4].toInt() and 0xFF) or
        ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
        ((bytes[pos + 6].toInt() and 0xFF) shl 16) or
        ((bytes[pos + 7].toInt() and 0xFF) shl 24)
      if (sz < 0) break
      pos += 8 + sz + (sz and 1)
    }
    return 44.coerceAtMost(bytes.size)
  }

  companion object {
    private const val MAX_UNDO_HISTORY = 24
    private const val MIN_SPLIT_PART_MS = 1_000L

    private const val KEY_CLIP_ID = "editor_clip_id"
    private const val KEY_TRIM_START_MS = "editor_trim_start_ms"
    private const val KEY_TRIM_END_MS = "editor_trim_end_ms"
    private const val KEY_HAS_UNSAVED_TRIM = "editor_has_unsaved_trim"
    private const val KEY_SELECTED_BEAT_ID = "editor_selected_beat_id"
    private const val KEY_ZOOM_SCALE = "editor_zoom_scale"
    private const val KEY_PLAYBACK_SPEED = "editor_playback_speed"
    private const val KEY_RESOLUTION = "editor_resolution"
    private const val KEY_FRAME_RATE = "editor_frame_rate"
    private const val KEY_RES_OVERRIDDEN = "editor_res_overridden"
    private const val KEY_FPS_OVERRIDDEN = "editor_fps_overridden"
  }
}
