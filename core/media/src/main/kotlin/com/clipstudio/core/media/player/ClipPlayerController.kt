package com.clipstudio.core.media.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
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
import javax.inject.Inject

data class ClipPlayerState(
  val isPlaying: Boolean = false,
  val positionMs: Long = 0L,
  val durationMs: Long = 28_000L,
  val playbackSpeed: Float = 1f,
  val hasMedia: Boolean = false,
)

class ClipPlayerController @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var exoPlayer: ExoPlayer? = null
  private var tickerJob: Job? = null
  private var currentTrimRange = TrimRange()

  private val _state = MutableStateFlow(ClipPlayerState())
  val state: StateFlow<ClipPlayerState> = _state.asStateFlow()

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
          }

          override fun onPlaybackStateChanged(playbackState: Int) {
            val dur = player.duration.takeIf { it > 0 } ?: _state.value.durationMs
            _state.update { it.copy(durationMs = dur) }
          }
        },
      )
      startPositionTicker(player)
    }
  }

  @OptIn(UnstableApi::class)
  fun loadMedia(uriString: String?, trimRange: TrimRange, fallbackDurationMs: Long) {
    currentTrimRange = trimRange
    if (uriString.isNullOrBlank()) {
      _state.update {
        it.copy(
          hasMedia = false,
          durationMs = fallbackDurationMs.coerceAtLeast(1_000L),
          positionMs = trimRange.startMs.coerceIn(0L, fallbackDurationMs),
        )
      }
      return
    }
    val player = getOrCreatePlayer()
    val clippedItem = MediaItem.Builder()
      .setUri(Uri.parse(uriString))
      .setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder()
          .setStartPositionMs(trimRange.startMs.coerceAtLeast(0L))
          .setEndPositionMs(trimRange.endMs.coerceAtLeast(trimRange.startMs + 500L))
          .build(),
      )
      .build()
    player.setMediaItem(clippedItem)
    player.prepare()
    _state.update { it.copy(hasMedia = true, durationMs = fallbackDurationMs) }
  }

  fun togglePlayPause() {
    val player = exoPlayer
    if (player != null && _state.value.hasMedia) {
      if (player.isPlaying) player.pause() else player.play()
    } else {
      val nextPlaying = !_state.value.isPlaying
      _state.update { it.copy(isPlaying = nextPlaying) }
      if (nextPlaying) startVirtualPlaybackTicker() else tickerJob?.cancel()
    }
  }

  fun seekTo(positionMs: Long) {
    val clamped = positionMs.coerceIn(currentTrimRange.startMs, currentTrimRange.endMs)
    val player = exoPlayer
    if (player != null && _state.value.hasMedia) {
      player.seekTo((clamped - currentTrimRange.startMs).coerceAtLeast(0L))
    }
    _state.update { it.copy(positionMs = clamped) }
  }

  fun setPlaybackSpeed(speed: Float) {
    exoPlayer?.setPlaybackSpeed(speed)
    _state.update { it.copy(playbackSpeed = speed) }
  }

  fun updateTrimBounds(trimRange: TrimRange) {
    currentTrimRange = trimRange
    val clamped = _state.value.positionMs.coerceIn(trimRange.startMs, trimRange.endMs)
    _state.update { it.copy(positionMs = clamped) }
  }

  private fun startPositionTicker(player: ExoPlayer) {
    tickerJob?.cancel()
    tickerJob = scope.launch {
      while (isActive) {
        if (player.isPlaying) {
          _state.update {
            it.copy(positionMs = (currentTrimRange.startMs + player.currentPosition).coerceAtMost(currentTrimRange.endMs))
          }
        }
        delay(60L)
      }
    }
  }

  private fun startVirtualPlaybackTicker() {
    tickerJob?.cancel()
    tickerJob = scope.launch {
      while (isActive && _state.value.isPlaying) {
        delay(50L)
        val step = (50L * _state.value.playbackSpeed).toLong().coerceAtLeast(16L)
        _state.update { current ->
          val next = current.positionMs + step
          val wrapped = if (next >= currentTrimRange.endMs) currentTrimRange.startMs else next
          current.copy(positionMs = wrapped)
        }
      }
    }
  }

  fun release() {
    tickerJob?.cancel()
    tickerJob = null
    exoPlayer?.release()
    exoPlayer = null
    _state.update { it.copy(isPlaying = false) }
  }
}
