package com.clipstudio.core.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.media.player.ClipPlayerController
import com.clipstudio.core.media.transformer.StudioCompositionPlanner
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ClipPlayerControllerTest {

  private lateinit var context: Context
  private lateinit var controller: ClipPlayerController

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    ShadowMediaPlayer.reset()
    controller = ClipPlayerController(context)
  }

  @After
  fun tearDown() {
    controller.release()
    ShadowMediaPlayer.reset()
  }

  private fun pumpMainUntil(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!predicate()) {
      ShadowLooper.shadowMainLooper().idle()
      ShadowLooper.shadowMainLooper().idleFor(25L, TimeUnit.MILLISECONDS)
      if (predicate()) return
      if (System.currentTimeMillis() > deadline) {
        throw AssertionError("Timed out waiting for ClipPlayerController condition")
      }
      Thread.sleep(20L)
    }
  }

  @Test
  fun loadCompositionSequencesVoicedAndSilentBeatsAtNormalAndSpedUpPlayback() {
    val wav0 = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = File(context.cacheDir, "player_beat0.wav"),
      durationMs = 1_200L,
    )
    val wav2 = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = File(context.cacheDir, "player_beat2.wav"),
      durationMs = 1_500L,
    )
    ShadowMediaPlayer.addMediaInfo(
      DataSource.toDataSource(wav0.absolutePath),
      ShadowMediaPlayer.MediaInfo(1_200, 0),
    )
    ShadowMediaPlayer.addMediaInfo(
      DataSource.toDataSource(wav2.absolutePath),
      ShadowMediaPlayer.MediaInfo(1_500, 0),
    )

    val clip = ClipProject(
      id = "clip-player-test",
      title = "Player Timeline Test",
      ideaPrompt = "Solar trains",
      deskTag = "TRANSIT",
      status = ClipStatus.VOICED,
      sourceVideoUri = null,
      trimRange = TrimRange(0L, 4_000L),
      beats = listOf(
        StoryBeat(
          id = "beat-0",
          clipId = "clip-player-test",
          orderIndex = 0,
          role = BeatRole.HOOK,
          headline = "Beat 0",
          narration = "Beat 0 narration",
          visualCue = "Cue 0",
          durationMs = 1_200L,
          voiceoverPath = wav0.absolutePath,
        ),
        StoryBeat(
          id = "beat-1",
          clipId = "clip-player-test",
          orderIndex = 1,
          role = BeatRole.CONTEXT,
          headline = "Beat 1",
          narration = "Beat 1 silent",
          visualCue = "Cue 1",
          durationMs = 1_300L,
          voiceoverPath = null,
        ),
        StoryBeat(
          id = "beat-2",
          clipId = "clip-player-test",
          orderIndex = 2,
          role = BeatRole.PROOF,
          headline = "Beat 2",
          narration = "Beat 2 narration",
          visualCue = "Cue 2",
          durationMs = 1_500L,
          voiceoverPath = wav2.absolutePath,
        ),
      ),
    )

    controller.loadComposition(clip)
    val loaded = controller.state.value
    assertFalse("Stage/avatar preview mode must keep hasMedia = false", loaded.hasMedia)
    assertTrue(loaded.hasVoiceoverAudio)
    assertEquals(4_000L, loaded.durationMs)

    controller.togglePlayPause()
    assertTrue(controller.state.value.isPlaying)
    assertEquals("beat-0", controller.state.value.activeAudioBeatId)
    val mp0 = controller.currentBeatMediaPlayer()
    assertNotNull(mp0)
    assertTrue(Shadows.shadowOf(mp0!!).isPlaying)

    // Advance virtual playback ticker at 1.5x speed
    controller.setPlaybackSpeed(1.5f)
    assertEquals(1.5f, controller.state.value.playbackSpeed, 0.01f)
    pumpMainUntil { controller.state.value.positionMs >= 150L }

    // Seek into silent Beat 1 -> stops beat MediaPlayer cleanly
    controller.seekTo(1_500L)
    assertNull(controller.state.value.activeAudioBeatId)
    assertNull(controller.currentBeatMediaPlayer())

    // Seek into voiced Beat 2 -> activates beat-2 MediaPlayer
    controller.seekTo(2_700L)
    assertEquals("beat-2", controller.state.value.activeAudioBeatId)
    val mp2 = controller.currentBeatMediaPlayer()
    assertNotNull(mp2)
    assertTrue(Shadows.shadowOf(mp2!!).isPlaying)

    controller.release()
    assertFalse(controller.state.value.isPlaying)
    assertNull(controller.state.value.activeAudioBeatId)
    assertNull(controller.currentBeatMediaPlayer())
  }
}
