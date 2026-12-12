package com.clipstudio.core.media.player

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.clipstudio.core.media.transformer.ClipTransformerEngine
import com.clipstudio.core.media.transformer.StudioAudioSegmentKind
import com.clipstudio.core.media.transformer.StudioAudioSegmentPlan
import com.clipstudio.core.media.transformer.StudioCompositionPlanner
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import kotlin.math.abs

data class ClipPlayerState(
  val isPlaying: Boolean = false,
  val positionMs: Long = 0L,
  val durationMs: Long = 28_000L,
  val playbackSpeed: Float = 1f,
  val hasMedia: Boolean = false,
  val activeAudioBeatId: String? = null,
  val hasVoiceoverAudio: Boolean = false,
)

class ClipPlayerController @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var exoPlayer: ExoPlayer? = null
  private var tickerJob: Job? = null
  private var currentTrimRange = TrimRange()
  private var currentMediaUri: String? = null
  private var currentIsImageMedia: Boolean = false
  private var currentHasBeats: Boolean = false
  private var currentResolvedDurationMs: Long = 28_000L

  private var audioSegments: List<StudioAudioSegmentPlan> = emptyList()
  private var beatAudioPlayer: MediaPlayer? = null
  private var activeAudioSegmentKey: Pair<String, String>? = null
  private var completedSegmentKey: Pair<String, String>? = null

  private val _state = MutableStateFlow(ClipPlayerState())
  val state: StateFlow<ClipPlayerState> = _state.asStateFlow()

  internal fun currentBeatMediaPlayer(): MediaPlayer? = beatAudioPlayer

  fun getOrCreatePlayer(): ExoPlayer {
    val existing = exoPlayer
    if (existing != null) return existing
    return ExoPlayer.Builder(context).build().also { player ->
      exoPlayer = player
      player.repeatMode = Player.REPEAT_MODE_ONE
      player.addListener(
        object : Player.Listener {
          override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            syncAudioAtPosition(_state.value.positionMs, isPlaying = isPlaying)
          }

          override fun onPlaybackStateChanged(playbackState: Int) {
            if (!currentHasBeats && !currentIsImageMedia) {
              val dur = player.duration.takeIf { it > 0 } ?: return
              val nextDuration = maxOf(currentResolvedDurationMs, dur)
              _state.update { it.copy(durationMs = nextDuration) }
            }
          }
        },
      )
      startPositionTicker(player)
    }
  }

  fun loadComposition(
    clip: ClipProject,
    trimRange: TrimRange = clip.trimRange,
  ) {
    loadMedia(
      uriString = clip.sourceVideoUri,
      trimRange = trimRange,
      fallbackDurationMs = clip.totalDurationMs,
      beats = clip.beats,
      clipVoiceoverPath = clip.voiceoverPath,
    )
  }

  @OptIn(UnstableApi::class)
  fun loadMedia(
    uriString: String?,
    trimRange: TrimRange,
    fallbackDurationMs: Long,
    beats: List<StoryBeat> = emptyList(),
    clipVoiceoverPath: String? = null,
  ) {
    val rawTotal = if (beats.isNotEmpty()) {
      beats.sumOf { it.durationMs.coerceAtLeast(500L) }
    } else {
      fallbackDurationMs.coerceAtLeast(1_000L)
    }

    val timelinePlan = if (beats.isNotEmpty() || !clipVoiceoverPath.isNullOrBlank()) {
      val planClip = ClipProject(
        id = "player_timeline",
        title = "",
        ideaPrompt = "",
        deskTag = "",
        status = ClipStatus.READY,
        beats = beats,
        trimRange = TrimRange(0L, maxOf(rawTotal, fallbackDurationMs, 1_000L)),
        sourceVideoUri = uriString,
        voiceoverPath = clipVoiceoverPath,
      )
      StudioCompositionPlanner.buildPlan(planClip)
    } else {
      null
    }

    audioSegments = timelinePlan?.audioSegments.orEmpty()
    val hasVoiceover = audioSegments.any { it.kind == StudioAudioSegmentKind.VOICEOVER_WAV }
    val resolvedDurationMs = if (beats.isNotEmpty() && timelinePlan != null) {
      timelinePlan.totalDurationMs.coerceAtLeast(1_000L)
    } else {
      maxOf(fallbackDurationMs, timelinePlan?.totalDurationMs ?: 0L).coerceAtLeast(1_000L)
    }

    val effectiveTrimStart = trimRange.startMs.coerceIn(0L, (resolvedDurationMs - 500L).coerceAtLeast(0L))
    val effectiveTrimEnd = if (beats.isNotEmpty() && trimRange.endMs >= rawTotal && resolvedDurationMs > trimRange.endMs) {
      resolvedDurationMs
    } else {
      val upperBound = maxOf(resolvedDurationMs, trimRange.endMs, effectiveTrimStart + 500L)
      trimRange.endMs.coerceIn(effectiveTrimStart + 500L, upperBound)
    }
    currentTrimRange = TrimRange(effectiveStartMs = effectiveTrimStart, effectiveEndMs = effectiveTrimEnd)
    currentHasBeats = beats.isNotEmpty()
    currentResolvedDurationMs = resolvedDurationMs

    completedSegmentKey = null
    stopBeatAudio(clearCompleted = true)

    if (uriString.isNullOrBlank()) {
      currentMediaUri = null
      currentIsImageMedia = false
      tickerJob?.cancel()
      tickerJob = null
      exoPlayer?.let { player ->
        runCatching {
          player.pause()
          player.clearMediaItems()
        }
      }
      _state.update {
        it.copy(
          hasMedia = false,
          durationMs = resolvedDurationMs,
          positionMs = currentTrimRange.startMs.coerceIn(0L, resolvedDurationMs),
          hasVoiceoverAudio = hasVoiceover,
          activeAudioBeatId = null,
        )
      }
      if (_state.value.isPlaying) {
        syncAudioAtPosition(_state.value.positionMs, isPlaying = true)
        startVirtualPlaybackTicker()
      }
      return
    }

    val wasPlaying = _state.value.isPlaying
    val resolvedUri = resolvePreviewUri(uriString)
    val resolverMime = runCatching { context.contentResolver.getType(resolvedUri) }.getOrNull()
    val imageMime = ClipTransformerEngine.inferImageMimeType(uriString, resolverMimeType = resolverMime)
    currentMediaUri = uriString
    currentIsImageMedia = imageMime != null

    val player = getOrCreatePlayer()
    val mediaItem = buildPreviewMediaItem(resolvedUri, imageMime, currentTrimRange)
    player.setMediaItem(mediaItem)
    player.volume = if (hasVoiceover) 0f else 1f
    player.setPlaybackSpeed(_state.value.playbackSpeed)
    player.prepare()
    if (!wasPlaying) {
      player.pause()
    } else {
      player.play()
    }
    startPositionTicker(player)
    _state.update {
      it.copy(
        hasMedia = true,
        isPlaying = wasPlaying && player.isPlaying,
        durationMs = resolvedDurationMs,
        positionMs = currentTrimRange.startMs.coerceIn(0L, resolvedDurationMs),
        hasVoiceoverAudio = hasVoiceover,
        activeAudioBeatId = null,
      )
    }
    if (_state.value.isPlaying) {
      syncAudioAtPosition(_state.value.positionMs, isPlaying = true)
    }
  }

  private fun resolvePreviewUri(pathOrUri: String): Uri =
    if (
      pathOrUri.startsWith("content://") ||
      pathOrUri.startsWith("file://") ||
      pathOrUri.startsWith("android.resource://") ||
      pathOrUri.startsWith("http://") ||
      pathOrUri.startsWith("https://")
    ) {
      pathOrUri.toUri()
    } else {
      Uri.fromFile(File(pathOrUri))
    }

  @OptIn(UnstableApi::class)
  private fun buildPreviewMediaItem(
    uri: Uri,
    imageMime: String?,
    trim: TrimRange,
  ): MediaItem = if (imageMime != null) {
    MediaItem.Builder()
      .setUri(uri)
      .setMimeType(imageMime)
      .setImageDurationMs(trim.durationMs.coerceAtLeast(1_000L))
      .build()
  } else {
    MediaItem.Builder()
      .setUri(uri)
      .setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder()
          .setStartPositionMs(trim.startMs.coerceAtLeast(0L))
          .setEndPositionMs(trim.endMs.coerceAtLeast(trim.startMs + 500L))
          .build(),
      )
      .build()
  }

  private fun TrimRange(effectiveStartMs: Long, effectiveEndMs: Long): TrimRange =
    TrimRange(startMs = effectiveStartMs, endMs = effectiveEndMs)

  fun togglePlayPause() {
    val player = exoPlayer
    if (player != null && _state.value.hasMedia) {
      if (player.isPlaying) {
        player.pause()
        stopBeatAudio(clearCompleted = false)
      } else {
        player.play()
        syncAudioAtPosition(_state.value.positionMs, isPlaying = true)
      }
    } else {
      val nextPlaying = !_state.value.isPlaying
      _state.update { it.copy(isPlaying = nextPlaying) }
      if (nextPlaying) {
        syncAudioAtPosition(_state.value.positionMs, isPlaying = true)
        startVirtualPlaybackTicker()
      } else {
        tickerJob?.cancel()
        stopBeatAudio(clearCompleted = false)
      }
    }
  }

  fun seekTo(positionMs: Long) {
    val clamped = positionMs.coerceIn(currentTrimRange.startMs, currentTrimRange.endMs)
    completedSegmentKey = null
    val player = exoPlayer
    if (player != null && _state.value.hasMedia) {
      player.seekTo((clamped - currentTrimRange.startMs).coerceAtLeast(0L))
    }
    _state.update { it.copy(positionMs = clamped) }
    syncAudioAtPosition(clamped, isPlaying = _state.value.isPlaying)
  }

  fun setPlaybackSpeed(speed: Float) {
    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
    exoPlayer?.setPlaybackSpeed(safeSpeed)
    runCatching {
      beatAudioPlayer?.let { mp ->
        if (mp.isPlaying) {
          mp.playbackParams = PlaybackParams().setSpeed(safeSpeed)
        }
      }
    }
    _state.update { it.copy(playbackSpeed = safeSpeed) }
  }

  fun pause() {
    val player = exoPlayer
    if (player != null && _state.value.hasMedia) {
      if (player.isPlaying) {
        player.pause()
      }
    } else {
      tickerJob?.cancel()
    }
    stopBeatAudio(clearCompleted = false)
    _state.update { it.copy(isPlaying = false) }
  }

  @OptIn(UnstableApi::class)
  fun updateTrimBounds(trimRange: TrimRange) {
    val previousTrim = currentTrimRange
    currentTrimRange = trimRange
    val clamped = _state.value.positionMs.coerceIn(trimRange.startMs, trimRange.endMs)
    val player = exoPlayer
    val mediaUri = currentMediaUri
    if (player != null && _state.value.hasMedia && mediaUri != null && previousTrim != trimRange) {
      val wasPlaying = player.isPlaying
      val resolvedUri = resolvePreviewUri(mediaUri)
      val imageMime = if (currentIsImageMedia) {
        val resolverMime = runCatching { context.contentResolver.getType(resolvedUri) }.getOrNull()
        ClipTransformerEngine.inferImageMimeType(mediaUri, resolverMimeType = resolverMime)
      } else {
        null
      }
      player.setMediaItem(buildPreviewMediaItem(resolvedUri, imageMime, trimRange))
      player.prepare()
      player.seekTo((clamped - trimRange.startMs).coerceAtLeast(0L))
      if (wasPlaying) player.play()
    }
    _state.update { it.copy(positionMs = clamped) }
    if (_state.value.isPlaying) {
      syncAudioAtPosition(clamped, isPlaying = true)
    }
  }

  private fun syncAudioAtPosition(positionMs: Long, isPlaying: Boolean) {
    if (!isPlaying) {
      stopBeatAudio(clearCompleted = false)
      return
    }
    if (audioSegments.isEmpty()) return

    val seg = audioSegments.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs }
    if (seg?.kind != StudioAudioSegmentKind.VOICEOVER_WAV || seg.sourceAudioPath.isNullOrBlank()) {
      completedSegmentKey = null
      stopBeatAudio(clearCompleted = false)
      return
    }

    val segKey = seg.beatId to seg.sourceAudioPath
    val playedIntoSeg = (positionMs - seg.startMs).coerceAtLeast(0L)
    val maxPlayable = (seg.clipEndOffsetMs - seg.clipStartOffsetMs).coerceAtLeast(0L)
    val wavFile = File(seg.sourceAudioPath)

    if (playedIntoSeg >= maxPlayable || !wavFile.isFile) {
      stopBeatAudio(clearCompleted = false)
      return
    }

    if (completedSegmentKey == segKey) {
      if (_state.value.activeAudioBeatId != null) {
        _state.update { it.copy(activeAudioBeatId = null) }
      }
      return
    }

    val targetSeek = (seg.clipStartOffsetMs + playedIntoSeg).toInt()
    val existingMp = beatAudioPlayer
    if (existingMp == null || activeAudioSegmentKey != segKey) {
      stopBeatAudio(clearCompleted = false)
      val speed = _state.value.playbackSpeed.coerceIn(0.5f, 2.0f)
      var created: MediaPlayer? = null
      val started = runCatching {
        created = MediaPlayer().apply {
          val self = this
          setDataSource(wavFile.absolutePath)
          setOnCompletionListener {
            if (beatAudioPlayer === self) {
              completedSegmentKey = segKey
              stopBeatAudio(clearCompleted = false)
            }
          }
          setOnErrorListener { _, _, _ ->
            if (beatAudioPlayer === self) {
              completedSegmentKey = segKey
              stopBeatAudio(clearCompleted = false)
            }
            true
          }
          prepare()
          if (targetSeek > 0) {
            seekTo(targetSeek)
          }
          runCatching {
            playbackParams = PlaybackParams().setSpeed(speed)
          }
          start()
        }
      }.isSuccess

      if (started && created != null) {
        beatAudioPlayer = created
        activeAudioSegmentKey = segKey
        completedSegmentKey = null
        _state.update { it.copy(activeAudioBeatId = seg.beatId) }
      } else {
        runCatching { created?.release() }
        beatAudioPlayer = null
        activeAudioSegmentKey = null
        _state.update { it.copy(activeAudioBeatId = null) }
      }
    } else {
      runCatching {
        if (!existingMp.isPlaying) {
          existingMp.seekTo(targetSeek)
          runCatching {
            existingMp.playbackParams = PlaybackParams().setSpeed(_state.value.playbackSpeed.coerceIn(0.5f, 2.0f))
          }
          existingMp.start()
        } else if (abs(existingMp.currentPosition - targetSeek) > 300) {
          existingMp.seekTo(targetSeek)
        }
      }
      if (_state.value.activeAudioBeatId != seg.beatId) {
        _state.update { it.copy(activeAudioBeatId = seg.beatId) }
      }
    }
  }

  private fun stopBeatAudio(clearCompleted: Boolean = true) {
    val active = beatAudioPlayer
    beatAudioPlayer = null
    activeAudioSegmentKey = null
    if (clearCompleted) {
      completedSegmentKey = null
    }
    if (active != null) {
      runCatching { active.stop() }
      runCatching { active.release() }
    }
    if (_state.value.activeAudioBeatId != null) {
      _state.update { it.copy(activeAudioBeatId = null) }
    }
  }

  private fun startPositionTicker(player: ExoPlayer) {
    tickerJob?.cancel()
    tickerJob = scope.launch {
      var prevPos = currentTrimRange.startMs
      while (isActive) {
        if (player.isPlaying) {
          val pos = (currentTrimRange.startMs + player.currentPosition).coerceAtMost(currentTrimRange.endMs)
          if (pos < prevPos) {
            completedSegmentKey = null
          }
          prevPos = pos
          _state.update { it.copy(positionMs = pos) }
          syncAudioAtPosition(pos, isPlaying = true)
        }
        delay(60L)
      }
    }
  }

  private fun startVirtualPlaybackTicker() {
    tickerJob?.cancel()
    tickerJob = scope.launch {
      var lastTickMs = SystemClock.elapsedRealtime()
      while (isActive && _state.value.isPlaying) {
        delay(50L)
        val nowMs = SystemClock.elapsedRealtime()
        val elapsedMs = (nowMs - lastTickMs).coerceIn(16L, 250L)
        lastTickMs = nowMs
        val step = (elapsedMs * _state.value.playbackSpeed).toLong().coerceAtLeast(16L)
        var wrappedToStart = false
        var updatedPos = _state.value.positionMs
        _state.update { current ->
          val next = current.positionMs + step
          val wrapped = if (next >= currentTrimRange.endMs) {
            wrappedToStart = true
            currentTrimRange.startMs
          } else {
            next
          }
          updatedPos = wrapped
          current.copy(positionMs = wrapped)
        }
        if (wrappedToStart) {
          completedSegmentKey = null
        }
        syncAudioAtPosition(updatedPos, isPlaying = true)
      }
    }
  }

  fun release() {
    tickerJob?.cancel()
    tickerJob = null
    stopBeatAudio(clearCompleted = true)
    exoPlayer?.release()
    exoPlayer = null
    _state.update { it.copy(isPlaying = false, activeAudioBeatId = null) }
  }
}
