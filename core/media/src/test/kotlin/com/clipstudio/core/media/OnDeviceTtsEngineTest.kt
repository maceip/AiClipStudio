package com.clipstudio.core.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OnDeviceTtsEngineTest {

  private lateinit var context: Context

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    context = ApplicationProvider.getApplicationContext()
    File(context.filesDir, "tts").deleteRecursively()
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun ensureInitializedTimeoutReturnsFailureWithoutHanging() = runBlocking {
    val engine = OnDeviceTtsEngine(
      context = context,
      initTimeoutMs = 80L,
      synthTimeoutMs = 150L,
    )
    val result = withTimeout(2_000L) {
      engine.synthesizeScriptToWav(
        clipId = "clip-timeout",
        script = "Transit authority completes solar storage rollout.",
        beatId = "beat-0",
      )
    }

    assertTrue("Expected failure when TTS init listener never fires", result.isFailure)
    assertFalse(engine.isReady.value)
    assertFalse(engine.isSpeaking.value)
    engine.shutdown()
  }

  @Test
  fun blankScriptFailsImmediatelyAndShutdownResetsState() = runBlocking {
    val engine = OnDeviceTtsEngine(
      context = context,
      initTimeoutMs = 80L,
      synthTimeoutMs = 150L,
    )
    val result = engine.synthesizeScriptToWav(
      clipId = "clip-blank",
      script = "   ",
      beatId = "beat-0",
    )

    assertTrue(result.isFailure)
    engine.shutdown()
    assertFalse(engine.isReady.value)
    assertFalse(engine.isSpeaking.value)
  }
}
