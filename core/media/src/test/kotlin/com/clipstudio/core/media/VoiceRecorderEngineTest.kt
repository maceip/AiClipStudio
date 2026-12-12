package com.clipstudio.core.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.media.audio.VoiceRecorderEngine
import com.clipstudio.core.media.transformer.StudioCompositionPlanner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class VoiceRecorderEngineTest {

  private lateinit var context: Context
  private lateinit var engine: VoiceRecorderEngine

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    File(context.filesDir, "recordings").deleteRecursively()
    ShadowAudioRecord.clearSource()
    ShadowMediaPlayer.resetStaticState()
    engine = VoiceRecorderEngine(context)
  }

  @After
  fun tearDown() {
    engine.stopRecording()
    engine.stopPreview()
    ShadowAudioRecord.clearSource()
    ShadowMediaPlayer.resetStaticState()
  }

  private fun registerToneSource(amplitude: Short = 3_600) {
    ShadowAudioRecord.setSource(
      object : ShadowAudioRecord.AudioRecordSource {
        override fun readInShortArray(
          audioData: ShortArray,
          offsetInShorts: Int,
          sizeInShorts: Int,
          isBlocking: Boolean,
        ): Int {
          for (i in 0 until sizeInShorts) {
            audioData[offsetInShorts + i] = (sin(i * 0.15) * amplitude).toInt().toShort()
          }
          Thread.sleep(15L)
          return sizeInShorts
        }
      },
    )
  }

  private fun waitUntil(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!predicate()) {
      if (System.currentTimeMillis() > deadline) {
        throw AssertionError("Timed out after ${timeoutMs}ms waiting for VoiceRecorderEngine state")
      }
      Thread.sleep(15L)
    }
  }

  @Test
  fun stopRecordingFinalizesValidRiffWavBeforeReturning() {
    registerToneSource()

    engine.startRecording(clipId = "clip-barrier", beatId = "beat-0")
    waitUntil { engine.state.value.isRecording && engine.state.value.elapsedMs >= 30L }

    engine.stopRecording()

    val state = engine.state.value
    assertFalse(state.isRecording)
    assertFalse(state.isPaused)
    assertFalse(state.isFinalizingTake)
    assertNull(state.activeClipId)
    assertNull(state.activeBeatId)
    assertNotNull(state.lastRecordedPath)
    assertNotNull(state.lastRecordedTake)

    val wavFile = File(state.lastRecordedPath!!)
    assertTrue("Expected WAV file to exist", wavFile.isFile)
    assertTrue("Expected WAV length > 44 bytes, got ${wavFile.length()}", wavFile.length() > 44L)
    val bytes = wavFile.readBytes()
    assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
    assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
  }

  @Test
  fun rapidStopAndStartRecordingSucceedsCleanlyForRetakeScenario() {
    registerToneSource()

    engine.startRecording(clipId = "clip-retake", beatId = "beat-1")
    waitUntil { engine.state.value.isRecording && engine.state.value.elapsedMs >= 25L }
    engine.stopRecording()
    val firstPath = engine.state.value.lastRecordedPath
    assertNotNull(firstPath)

    // Immediately start retake without manual delay
    engine.startRecording(clipId = "clip-retake", beatId = "beat-1")
    waitUntil { engine.state.value.isRecording && engine.state.value.elapsedMs >= 25L }
    engine.stopRecording()
    val secondPath = engine.state.value.lastRecordedPath
    assertNotNull(secondPath)
    assertNotEquals(firstPath, secondPath)
    assertNull(engine.state.value.error)
    assertTrue(File(secondPath!!).length() > 44L)
  }

  @Test
  fun stateForOwnerMasksRecordingIndicatorsForDifferentClipOwners() {
    registerToneSource()

    engine.startRecording(clipId = "clip_voice_booth", beatId = "beat-0")
    waitUntil { engine.state.value.isRecording && engine.state.value.elapsedMs >= 25L }

    assertTrue(engine.isRecordingFor("clip_voice_booth"))
    assertFalse(engine.isRecordingFor("clone_voice_sample"))

    val ownerState = engine.stateForOwner("clip_voice_booth")
    assertTrue(ownerState.isRecording)
    assertEquals("clip_voice_booth", ownerState.activeClipId)

    val otherOwnerState = engine.stateForOwner("clone_voice_sample")
    assertFalse(otherOwnerState.isRecording)
    assertFalse(otherOwnerState.isPaused)
    assertFalse(otherOwnerState.isFinalizingTake)
    assertNull(otherOwnerState.activeClipId)
    assertNull(otherOwnerState.activeBeatId)
    assertEquals(0L, otherOwnerState.elapsedMs)
    assertEquals(-60f, otherOwnerState.currentDb, 0.01f)

    // Other owner must not stop active owner
    engine.stopRecordingIfOwnedBy("clone_voice_sample")
    assertTrue(engine.isRecordingFor("clip_voice_booth"))

    // Active owner stops cleanly
    engine.stopRecordingIfOwnedBy("clip_voice_booth")
    assertFalse(engine.state.value.isRecording)
  }

  @Test
  fun stopRecordingRejectsAllZeroSilentCaptureWithoutEmittingTake() {
    ShadowAudioRecord.setSource(
      object : ShadowAudioRecord.AudioRecordSource {
        override fun readInShortArray(
          audioData: ShortArray,
          offsetInShorts: Int,
          sizeInShorts: Int,
          isBlocking: Boolean,
        ): Int {
          java.util.Arrays.fill(audioData, offsetInShorts, offsetInShorts + sizeInShorts, 0.toShort())
          Thread.sleep(15L)
          return sizeInShorts
        }
      },
    )

    engine.startRecording(clipId = "clip-silent", beatId = "beat-0")
    waitUntil { engine.state.value.isRecording && engine.state.value.elapsedMs >= 30L }
    engine.stopRecording()

    val state = engine.state.value
    assertFalse(state.isRecording)
    assertNull("Silent capture must not publish a recorded path", state.lastRecordedPath)
    assertNull("Silent capture must not emit a RecordedTake", state.lastRecordedTake)
    assertNotNull("Silent capture must surface an actionable error", state.error)
    assertTrue(state.error!!.contains("silence", ignoreCase = true))
  }

  @Test
  fun togglePreviewPlaybackTogglesCleanlyAndHandlesMissingFile() {
    val wav = File(context.cacheDir, "preview_test.wav")
    StudioCompositionPlanner.writeSilentPcm16MonoWav(wav, durationMs = 1_200L)
    ShadowMediaPlayer.addMediaInfo(
      DataSource.toDataSource(wav.absolutePath),
      ShadowMediaPlayer.MediaInfo(1_200, 0),
    )

    engine.togglePreviewPlayback(wav.absolutePath)
    assertTrue(engine.state.value.isPlayingPreview)
    assertEquals(wav.absolutePath, engine.state.value.playingPath)
    assertNull(engine.state.value.error)

    engine.togglePreviewPlayback(wav.absolutePath)
    assertFalse(engine.state.value.isPlayingPreview)
    assertNull(engine.state.value.playingPath)

    engine.togglePreviewPlayback(File(context.cacheDir, "nonexistent_preview.wav").absolutePath)
    assertFalse(engine.state.value.isPlayingPreview)
    assertNotNull(engine.state.value.error)
  }

  @Test
  fun emptyTakeDoesNotReuseStaleLastRecordedTakeFromEarlierRecording() {
    registerToneSource()
    engine.startRecording(clipId = "clip-stale-check", beatId = "beat-0")
    waitUntil { engine.state.value.isRecording && engine.state.value.elapsedMs >= 25L }
    engine.stopRecording()
    assertNotNull(engine.state.value.lastRecordedTake)

    ShadowAudioRecord.setSource(
      object : ShadowAudioRecord.AudioRecordSource {
        override fun readInShortArray(
          audioData: ShortArray,
          offsetInShorts: Int,
          sizeInShorts: Int,
          isBlocking: Boolean,
        ): Int {
          Thread.sleep(5L)
          return 0
        }
      },
    )
    engine.startRecording(clipId = "clip-stale-check", beatId = "beat-1")
    waitUntil { engine.state.value.isRecording }
    val emptyTake = kotlinx.coroutines.runBlocking { engine.stopRecordingAsync() }
    assertNull(emptyTake)
    assertNull(engine.state.value.lastRecordedPath)
  }
}
