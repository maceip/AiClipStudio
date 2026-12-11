package com.clipstudio

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The whole product, driven through the real screens of the installed app on a real phone, the
 * way a user does it: every tab, write a 4-beat script, rewrite a beat, clone the voice, hear it,
 * set up the avatar, speak every beat in the cloned voice, export, find the video, share it, and
 * find the project again in the library.
 *
 * It asserts results, not button presses: the beat audio must sound like the cloned voice, the
 * MP4 must have picture and sound of the right length, and the face in it must move.
 * Nothing is skipped: a missing model or an unbuilt feature fails the run with a plain reason.
 *
 * Every step is recorded in `Android/data/com.clipstudio/files/e2e/every_feature_report.txt`.
 */
@RunWith(AndroidJUnit4::class)
class EveryFeatureOnDeviceTest {
  private val instr = InstrumentationRegistry.getInstrumentation()
  private val context = instr.targetContext
  private val device = UiDevice.getInstance(instr)
  private val pkg = "com.clipstudio"
  private val outDir by lazy { File(context.getExternalFilesDir(null), "e2e").apply { mkdirs() } }
  private val report = StringBuilder()
  private val failures = ArrayList<String>()
  private val idea = "A pigeon steals a slice of pizza and becomes mayor of the town"

  @Test
  fun everyFeatureAUserTouchesWorksOnThisPhone() {
    val startMs = System.currentTimeMillis()
    for (p in listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS)) {
      instr.uiAutomation.grantRuntimePermission(pkg, p)
    }
    context.startActivity(
      context.packageManager.getLaunchIntentForPackage(pkg)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
    )
    assertTrue("app did not open", device.wait(Until.hasObject(By.pkg(pkg).depth(0)), 20_000))

    try {
      step("1 every tab opens") {
        for ((tab, landmark) in listOf(
          "Library" to By.res("header_new_spark_button"),
          "Spark" to By.res("spark_idea_input"),
          "Voice" to By.text("Your voice"),
          "Avatar" to By.text("Your avatar"),
          "Clip" to By.text("Your videos"),
          "Settings" to By.textContains("Settings"),
        )) {
          tab(tab)
          need(landmark, 10_000, "the $tab tab did not show its screen")
        }
      }

      step("2 one sentence becomes 4 beats") {
        tab("Spark")
        val input = need(By.res("spark_idea_input"), 10_000, "no idea field")
        input.text = idea
        hideKeyboard()
        tapText(listOf("Generate 4 Beats", "Regenerate Beats"), 10_000)
        scrollUntil(By.res("spark_beat_summary_3"), 300_000, "the model did not finish 4 beats in 5 minutes")
        for (i in 0..3) {
          val card = scrollUntil(By.res("spark_beat_summary_$i"), 20_000, "beat ${i + 1} is missing")
          val text = card.children.joinToString(" ") { it.text.orEmpty() } + card.text.orEmpty()
          note("beat ${i + 1}: ${text.take(140)}")
          check(text.trim().length > 20) { "beat ${i + 1} is empty" }
        }
      }

      step("3 rewrite a beat") {
        scrollUntil(By.res("spark_beat_edit_toggle_0"), 20_000, "no Edit on beat 1").click()
        if (!device.wait(Until.hasObject(By.res("beat_narration_0")), 3_000)) {
          note("tapping the Edit tag did not open the beat; tapping the word Edit instead")
          device.findObject(By.text("Edit"))?.click()
        }
        val before = scrollUntil(By.res("beat_narration_0"), 10_000, "beat 1 has no narration field").text.orEmpty()
        val chip = device.wait(Until.findObject(By.res(java.util.regex.Pattern.compile("rewrite_beat_0_.*"))), 10_000)
          ?: error("no rewrite choices on beat 1")
        chip.click()
        val changed = waitFor(180_000) {
          val now = device.findObject(By.res("beat_narration_0"))?.text.orEmpty()
          now.isNotBlank() && now != before && device.findObject(By.res("cancel_rewrite_beat_0")) == null
        }
        check(changed) { "the rewrite never changed beat 1" }
        device.findObject(By.res("spark_beat_edit_toggle_0"))?.click()
      }

      step("4 voice is cloned") {
        tab("Voice")
        if (device.wait(Until.hasObject(By.res("voice_clone_done")), 5_000)) {
          note("a voice clone already exists; kept (not re-recorded so the owner's voice is not replaced)")
        } else {
          // No clone yet: record real speech (played through the loudspeaker into the microphone).
          val speech = File("/data/local/tmp/clipstudio/testdata/lj_44k.wav")
          check(speech.isFile) { "speech sample for the microphone is missing: $speech" }
          need(By.res("voice_clone_record"), 10_000, "no Record button").click()
          val player = MediaPlayer().apply { setDataSource(speech.absolutePath); prepare(); start() }
          Thread.sleep(8_800)
          player.release()
          device.findObject(By.res("voice_clone_record"))?.click()
          need(By.res("voice_clone_working"), 15_000, "no 'Cloning your voice' progress was shown")
          need(By.res("voice_clone_done"), 240_000, "cloning did not finish: " + errorText("voice_clone_error"))
        }
        val dir = File(context.filesDir, "enrollments/voice/creator_default")
        check(File(dir, "ming_voice.bin").length() > 896 * 4 && File(dir, "ming_voice.txt").isFile) { "the clone was not saved" }
      }

      step("5 hear my voice") {
        need(By.res("voice_clone_hear"), 10_000, "no 'Hear my voice' button").click()
        Thread.sleep(1_500)
        val done = waitFor(240_000) { device.findObject(By.res("voice_test_working")) == null }
        check(done) { "speaking the test phrase never finished" }
        check(device.findObject(By.res("voice_clone_error")) == null) { "hear my voice failed: " + errorText("voice_clone_error") }
        Thread.sleep(2_000)
        device.findObject(By.text("Stop"))?.click()
      }

      step("6 avatar is set up") {
        tab("Avatar")
        check(device.wait(Until.hasObject(By.res("avatar_clone_done")), 8_000)) {
          "no avatar yet — choose a photo of a face once on the Avatar tab (a test cannot pick a real face for you). " +
            errorText("avatar_clone_error")
        }
        val preview = device.findObject(By.res("avatar_preview"))
        check(preview != null) { "no 'See it talk' button on the avatar" }
        preview!!.click()
        Thread.sleep(20_000)
        check(device.findObject(By.res("avatar_clone_error")) == null) { "talking preview failed: " + errorText("avatar_clone_error") }
        device.findObject(By.res("avatar_preview"))?.click()
      }

      var beatWavs: List<File> = emptyList()
      step("7 every beat is spoken in the cloned voice") {
        tab("Spark")
        scrollUntil(By.res("spark_to_voice_button"), 20_000, "no way from the script to the voice step").click()
        need(By.res("voice_bake_all_button"), 15_000, "no button to speak all beats").click()
        val t0 = System.currentTimeMillis()
        need(By.res("voice_speaking_progress"), 15_000, "no progress was shown while speaking: " + errorText("voice_audio_engine_error"))
        val voiced = waitFor(900_000) { device.hasObject(By.res("voice_all_done")) || device.hasObject(By.res("voice_audio_engine_error")) }
        check(voiced && device.hasObject(By.res("voice_all_done"))) {
          "not all 4 beats were spoken: " + errorText("voice_audio_engine_error")
        }
        check(device.hasObject(By.textContains("4 of 4 beats spoken"))) { "the screen does not confirm 4 of 4 beats spoken" }
        note("speaking 4 beats took ${(System.currentTimeMillis() - t0) / 1000} s")
        beatWavs = (context.filesDir.walkTopDown() + context.cacheDir.walkTopDown())
          .filter { it.isFile && it.name.startsWith("neural_") && it.extension == "wav" && it.lastModified() >= t0 }
          .sortedBy { it.lastModified() }.toList().takeLast(4)
        check(beatWavs.size == 4) { "expected 4 new beat recordings, found ${beatWavs.size}" }
        val modelDir = ModelHarnessRegistry(context).resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_MING_TTS)
        val ref = embed(modelDir, File(context.filesDir, "enrollments/voice/creator_default/ref_44k.wav"))
        beatWavs.forEachIndexed { i, wav ->
          wav.copyTo(File(outDir, "beat_${i + 1}.wav"), overwrite = true)
          val sim = cosine(embed(modelDir, wav), ref)
          note("beat ${i + 1}: ${PcmAudioResampler.parsePcm16MonoWav(wav).durationMs} ms, similarity to the cloned voice $sim")
          check(sim > 0.45) { "beat ${i + 1} does not sound like the cloned voice (similarity $sim)" }
        }
      }

      var mp4: File? = null
      step("8 export the video") {
        need(By.res("voice_next_button"), 10_000, "no button from the voice step on to the video").click()
        need(By.desc("Open Export Sheet"), 15_000, "no export button in the editor").click()
        val t0 = System.currentTimeMillis()
        need(By.res("confirm_enqueue_render_button"), 10_000, "no button to start the export").click()
        // The app opens the list of exports by itself after the export starts.
        need(By.text("Your videos"), 15_000, "the list of exports did not open after starting the export")
        val exports = File(context.filesDir, "exports")
        // Finished means: a new MP4 exists and nothing in the list is still being made.
        val ok = waitFor(2_400_000) {
          val f = exports.listFiles()?.filter { it.extension == "mp4" && it.lastModified() >= t0 }?.maxByOrNull { it.lastModified() }
          val busy = device.hasObject(By.text("Rendering")) || device.hasObject(By.text("Queued"))
          if (!busy && System.currentTimeMillis() - t0 > 30_000 && (f == null || f.length() == 0L)) {
            error("the export ended without a video: " + (device.findObject(By.res(java.util.regex.Pattern.compile("render_error_.*")))?.text ?: "see screenshot"))
          }
          if (f != null && !busy && System.currentTimeMillis() - t0 > 5_000 && device.hasObject(By.text("Completed"))) { mp4 = f; true } else false
        }
        check(ok && mp4 != null) { "the export did not finish in 40 minutes" }
        mp4!!.copyTo(File(outDir, "export.mp4"), overwrite = true)
      }

      step("9 the video has picture, sound and a moving face") {
        val f = mp4 ?: error("no exported video to check")
        val mmr = MediaMetadataRetriever().apply { setDataSource(f.absolutePath) }
        val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        val ex = MediaExtractor().apply { setDataSource(f.absolutePath) }
        val mimes = (0 until ex.trackCount).map { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty() }
        ex.release()
        check(mimes.any { it.startsWith("video/") }) { "the MP4 has no picture" }
        check(mimes.any { it.startsWith("audio/") }) { "the MP4 has no sound" }
        val speechMs = beatWavs.sumOf { PcmAudioResampler.parsePcm16MonoWav(it).durationMs }
        note("video ${durMs} ms, ${f.length() / 1024} KB, tracks $mimes, speech ${speechMs} ms")
        check(speechMs == 0L || durMs >= speechMs - 500) { "the video ($durMs ms) is shorter than the speech ($speechMs ms): narration is cut off" }
        // The face must move while a beat is spoken: compare frames 0.4 s apart in the picture area.
        val frames = listOf(1_000L, 1_400L, 1_800L, 2_200L).map { t ->
          mmr.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST) ?: error("could not read a frame at $t ms")
        }
        frames.forEachIndexed { i, b -> File(outDir, "frame_$i.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val motion = (1 until frames.size).maxOf { faceAreaDiff(frames[it - 1], frames[it]) }
        mmr.release()
        note("largest change between frames in the face area: $motion (0 = frozen picture)")
        check(motion > 0.5) { "the face in the video does not move (frozen photo, change $motion)" }
      }

      step("10 the finished video can be shared") {
        check(device.wait(Until.hasObject(By.textContains("Share")), 5_000) || device.hasObject(By.descContains("Share"))) {
          "there is no Share button on the finished video"
        }
      }

      step("11 the project is in the library") {
        tab("Library")
        need(By.res(java.util.regex.Pattern.compile("clip_card_.*")), 10_000, "the library has no saved project")
        check(device.hasObject(By.textContains("4 beats"))) { "no project with 4 beats is listed in the library" }
      }
    } finally {
      report.append("\ntotal ${(System.currentTimeMillis() - startMs) / 1000} s, ${failures.size} failed step(s)\n")
      File(outDir, "every_feature_report.txt").writeText(report.toString())
      Log.i("EveryFeature", report.toString())
    }
    if (failures.isNotEmpty()) fail("${failures.size} step(s) failed:\n" + failures.joinToString("\n"))
  }

  // ---------------------------------------------------------------------------------------------

  /** Runs one step; a failure is recorded with a screenshot and the next steps still run. */
  private fun step(name: String, body: () -> Unit) {
    val t0 = System.currentTimeMillis()
    try {
      body()
      report.append("PASS  $name  (${(System.currentTimeMillis() - t0) / 1000} s)\n")
    } catch (t: Throwable) {
      val shot = File(outDir, "fail_${name.take(2).trim()}.png")
      runCatching { device.takeScreenshot(shot) }
      val line = "FAIL  $name: ${t.message}"
      failures.add(line)
      report.append("$line  (${(System.currentTimeMillis() - t0) / 1000} s, screenshot ${shot.name})\n")
    }
    Log.i("EveryFeature", report.lines().lastOrNull { it.isNotBlank() }.orEmpty())
  }

  /** Back closes the keyboard only when one is showing; otherwise it would leave the screen. */
  private fun hideKeyboard() {
    if (device.executeShellCommand("dumpsys input_method").contains("mInputShown=true")) device.pressBack()
  }

  private fun note(s: String) { report.append("      $s\n") }

  private fun tab(label: String) {
    // The floating bar hides while scrolling down; a small scroll up brings it back.
    var t = device.findObject(By.text(label).pkg(pkg))
    if (t == null) {
      device.swipe(device.displayWidth / 2, device.displayHeight / 3, device.displayWidth / 2, device.displayHeight * 2 / 3, 12)
      t = device.wait(Until.findObject(By.text(label).pkg(pkg)), 5_000)
    }
    (t ?: error("the $label tab is not on screen")).click()
    device.waitForIdle(1_500)
  }

  private fun need(sel: BySelector, timeoutMs: Long, why: String): UiObject2 =
    device.wait(Until.findObject(sel), timeoutMs) ?: error(why)

  private fun tapText(options: List<String>, timeoutMs: Long) {
    val ok = waitFor(timeoutMs) { options.any { o -> device.findObject(By.text(o))?.also { it.click() } != null } }
    check(ok) { "none of the buttons $options is on screen" }
  }

  /** Waits for [sel], scrolling the page down a little at a time (long lists, generated content). */
  private fun scrollUntil(sel: BySelector, timeoutMs: Long, why: String): UiObject2 {
    val end = System.currentTimeMillis() + timeoutMs
    var swipes = 0
    while (System.currentTimeMillis() < end) {
      if (device.findObject(sel) != null) {
        // Let any scroll settle, then take a fresh handle so a tap lands where the control now is.
        Thread.sleep(700)
        device.findObject(sel)?.let { return it }
      }
      Thread.sleep(1_000)
      if (device.findObject(sel) == null && swipes++ % 3 == 2) {
        val up = (swipes / 18) % 2 == 1
        val (y0, y1) = if (up) 0.35 to 0.7 else 0.7 to 0.35
        device.swipe(device.displayWidth / 2, (device.displayHeight * y0).toInt(), device.displayWidth / 2, (device.displayHeight * y1).toInt(), 20)
      }
    }
    error(why)
  }

  private fun waitFor(timeoutMs: Long, cond: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < end) {
      if (cond()) return true
      Thread.sleep(1_000)
    }
    return false
  }

  private fun errorText(tag: String): String = device.findObject(By.res(tag))?.text?.let { "the screen says: \"$it\"" } ?: "no error shown on screen"

  private fun embed(modelDir: File, wav: File): FloatArray {
    val pcm = PcmAudioResampler.parsePcm16MonoWav(wav)
    assertEquals("${wav.name} sample rate", 44_100, pcm.sampleRateHz)
    val x = if (pcm.samples.size > MingVoiceEncoder.MAX_SAMPLES) pcm.samples.copyOf(MingVoiceEncoder.MAX_SAMPLES) else pcm.samples
    return MingVoiceEncoder.speakerEmbedding(modelDir, x)
  }

  private fun cosine(a: FloatArray, b: FloatArray): Double {
    var ab = 0.0; var aa = 0.0; var bb = 0.0
    for (i in a.indices) { ab += a[i] * b[i].toDouble(); aa += a[i] * a[i].toDouble(); bb += b[i] * b[i].toDouble() }
    return ab / (sqrt(aa) * sqrt(bb))
  }

  /** Mean absolute pixel change (0..255) in the upper-middle of the frame, where the presenter is. */
  private fun faceAreaDiff(a: Bitmap, b: Bitmap): Double {
    assertNotNull(a); assertNotNull(b)
    val x0 = a.width / 5; val x1 = a.width * 4 / 5; val y0 = a.height / 8; val y1 = a.height * 11 / 20
    var sum = 0L; var n = 0
    for (y in y0 until y1 step 4) for (x in x0 until x1 step 4) {
      val p = a.getPixel(x, y); val q = b.getPixel(x, y)
      sum += abs((p shr 16 and 255) - (q shr 16 and 255)) + abs((p shr 8 and 255) - (q shr 8 and 255)) + abs((p and 255) - (q and 255))
      n += 3
    }
    return sum.toDouble() / n
  }
}
