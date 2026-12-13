package com.clipstudio

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.WindowManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real camera/microphone creator-capture flow on a physical phone. Nothing is saved to the
 * creator profile: every asset this test creates lives in the private cache and is deleted here.
 */
@RunWith(AndroidJUnit4::class)
class CloneCaptureLiveTest {
  @get:Rule val rule = createAndroidComposeRule<MainActivity>()

  private val context = InstrumentationRegistry.getInstrumentation().targetContext

  private fun scanDir() = File(context.cacheDir, "avatar-scans")

  private fun enrollmentSnapshot(): Map<String, Pair<Long, Long>> {
    val root = File(context.filesDir, "enrollments")
    val out = sortedMapOf<String, Pair<Long, Long>>()
    root.walkTopDown().filter { it.isFile }.forEach { out[it.absolutePath] = it.length() to it.lastModified() }
    return out
  }

  private fun scanFiles(): Set<String> = scanDir().listFiles()?.map { it.absolutePath }?.toSet() ?: emptySet()

  private fun click(tag: String) {
    runCatching { rule.onNodeWithTag(tag).performScrollTo() }
    rule.onNodeWithTag(tag).performClick()
  }

  private fun keepScreenAwake() {
    rule.runOnUiThread {
      val activity = rule.activity
      activity.setShowWhenLocked(true)
      activity.setTurnScreenOn(true)
      activity.window.addFlags(
        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
          WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
          WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
      )
      val keyguard = activity.getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
      keyguard.requestDismissKeyguard(activity, null)
    }
  }

  private fun waitTag(tag: String, timeoutMs: Long = 20_000) {
    rule.waitUntil(timeoutMs) {
      runCatching { rule.onNodeWithTag(tag).assertExists() }.isSuccess
    }
  }

  private fun anyTagExists(vararg tags: String): String? = tags.firstOrNull {
    runCatching { rule.onNodeWithTag(it).assertExists() }.isSuccess
  }

  @Test fun cameraScanAndVoiceGuidanceNeverTouchTheProfile() {
    assumeTrue(InstrumentationRegistry.getArguments().getString("captureLive") == "true")
    keepScreenAwake()
    val enrollmentBefore = enrollmentSnapshot()
    val scansBefore = scanFiles()
    val createdScans = mutableSetOf<String>()
    try {
      // Real Clones tab, then the Avatar tab of the creator setup.
      waitTag("nav_tab_clones", 30_000)
      click("nav_tab_clones")
      waitTag("clone_studio_screen")
      waitTag("clone_studio_tab_1")
      click("clone_studio_tab_1")
      waitTag("clone_portrait_selfie")

      // 1. Photo camera: open, live guidance from real frames appears, then leave without capture.
      click("clone_portrait_selfie")
      waitTag("clone_camera_capture")
      waitTag("clone_scan_beam")
      waitTag("clone_live_guidance", 25_000)
      click("clone_camera_back")
      waitTag("clone_portrait_video")

      // 2. Speaking video scan: six seconds, video only, private cache staging.
      click("clone_portrait_video")
      waitTag("clone_camera_capture")
      waitTag("clone_live_guidance", 25_000)
      click("clone_camera_capture")
      // The scan ends by itself at the six-second duration limit.
      var scanFile: File? = null
      rule.waitUntil(90_000) {
        val fresh = scanFiles() - scansBefore
        scanFile = fresh.map(::File).firstOrNull { it.extension == "mp4" && it.length() > 0 }
        scanFile != null && anyTagExists("clone_portrait_crop", "clone_portrait_error") != null
      }
      createdScans += scanFiles() - scansBefore
      val scan = requireNotNull(scanFile) { "The scan never produced a video file." }
      val reader = MediaMetadataRetriever()
      try {
        reader.setDataSource(scan.absolutePath)
        assertEquals("yes", reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))
        assertTrue("The scan must never record the microphone",
          reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes")
        assertNotNull("Scan frames must decode", reader.getFrameAtTime(1_000_000))
      } finally {
        reader.release()
      }
      // The outcome on screen is either the crop review or a real face rejection. Never a save.
      val outcome = anyTagExists("clone_portrait_crop", "clone_portrait_error")
      assertNotNull("Scan must end in crop review or an honest rejection", outcome)
      if (outcome == "clone_portrait_crop") {
        click("clone_portrait_choose_another")
        waitTag("clone_portrait_pick")
      }

      // 3. Photo capture when a camera is bound: same honest outcome, no save.
      click("clone_portrait_selfie")
      waitTag("clone_camera_capture")
      waitTag("clone_live_guidance", 25_000)
      click("clone_camera_capture")
      rule.waitUntil(60_000) { anyTagExists("clone_portrait_crop", "clone_portrait_error") != null }
      createdScans += scanFiles() - scansBefore
      if (anyTagExists("clone_portrait_crop") != null) {
        click("clone_portrait_choose_another")
        waitTag("clone_portrait_pick")
      }

      // 4. Voice recording shows live measured guidance, then is discarded.
      click("clone_studio_tab_0")
      waitTag("clone_voice_record")
      click("clone_voice_record")
      waitTag("clone_voice_guidance")
      waitTag("recording_elapsed")
      Thread.sleep(1500)
      click("clone_voice_discard")
      waitTag("clone_voice_record", 10_000)

      // 5. The saved creator enrollment is byte-identical before and after.
      assertEquals(enrollmentBefore, enrollmentSnapshot())
    } finally {
      for (path in createdScans) {
        if (path !in scansBefore) runCatching { File(path).delete() }
      }
    }
  }

  @Test fun speechIsolationRoundTripsTheOriginalTake() {
    assumeTrue(InstrumentationRegistry.getArguments().getString("captureLive") == "true")
    keepScreenAwake()
    val enrolledRef = File(context.filesDir, "enrollments/voice/creator_default/ref_44k.wav")
    assumeTrue("No enrolled reference recording on this phone", enrolledRef.isFile)
    val enrollmentBefore = enrollmentSnapshot()
    try {
      waitTag("nav_tab_clones", 30_000)
      click("nav_tab_clones")
      waitTag("clone_studio_screen")
      val viewModel = rule.runOnUiThread {
        androidx.lifecycle.ViewModelProvider(rule.activity)[com.clipstudio.feature.editor.CloneStudioViewModel::class.java]
      }
      rule.runOnUiThread {
        viewModel.importVoiceWavUri(Uri.fromFile(enrolledRef))
      }
      rule.waitUntil(30_000) {
        val state = viewModel.uiState.value
        state.stagedVoiceWavPath != null && state.voiceOperation?.isActive != true &&
          state.step == com.clipstudio.feature.editor.CreatorSetupStep.NAME_AND_SAVE
      }
      val original = requireNotNull(viewModel.uiState.value.stagedVoiceWavPath)
      assertTrue(File(original).isFile)

      // Reduce background noise: the staged take becomes a real processed WAV, original retained.
      rule.runOnUiThread { viewModel.toggleIsolation() }
      rule.waitUntil(60_000) { viewModel.uiState.value.unprocessedTake != null }
      val cleaned = viewModel.uiState.value.stagedVoiceWavPath
      assertNotNull(cleaned)
      assertTrue(cleaned != original)
      val cleanedFile = File(cleaned!!)
      assertTrue(cleanedFile.isFile && cleanedFile.length() > 44)
      val wav = com.clipstudio.core.ml.audio.PcmAudioResampler.parsePcm16MonoWav(cleanedFile)
      assertTrue(wav.samples.isNotEmpty())
      assertEquals(original, viewModel.uiState.value.unprocessedTake)

      // Play the cleaned take through the real preview backend, then restore the original.
      rule.runOnUiThread { viewModel.playTake(cleaned) }
      rule.waitUntil(10_000) { viewModel.uiState.value.recorderState.isPlayingPreview || !viewModel.uiState.value.recorderState.isRecording }
      rule.runOnUiThread { viewModel.stopRecordingSafely() }

      rule.runOnUiThread { viewModel.toggleIsolation() }
      rule.waitUntil(20_000) {
        viewModel.uiState.value.unprocessedTake == null && viewModel.uiState.value.stagedVoiceWavPath == original
      }
      assertEquals(original, viewModel.uiState.value.stagedVoiceWavPath)

      // Discard the imported staging so the profile directory is exactly as before.
      rule.runOnUiThread { viewModel.discardRecording() }
      rule.waitUntil(10_000) { viewModel.uiState.value.stagedVoiceWavPath == null }
      assertEquals(enrollmentBefore, enrollmentSnapshot())
    } finally {
      assertEquals(enrollmentBefore, enrollmentSnapshot())
    }
  }
}
