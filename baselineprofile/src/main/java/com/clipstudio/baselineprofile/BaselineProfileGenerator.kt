package com.clipstudio.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates an ART Baseline Profile covering Clip Studio's critical user journeys:
 * 1. Cold startup to unified Home (TTFD via ReportDrawnWhen)
 * 2. Spark tab: idea input focus + beat list composition
 * 3. Opening a past clip into the Timeline Editor and scrubbing/flinging the multi-track
 *    timeline (the heaviest recomposition hot path in the app)
 * 4. Render Queue + Settings / Model Manager
 *
 * Navigation targets use Compose testTags (exported as resource ids via testTagsAsResourceId).
 *
 * Run with: `./gradlew :app:generateBaselineProfile`
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

  @get:Rule
  val rule = BaselineProfileRule()

  @Test
  fun generateClipStudioProfile() {
    val packageName = InstrumentationRegistry.getArguments().getString("targetAppId")
      ?: "com.clipstudio"

    rule.collect(
      packageName = packageName,
      includeInStartupProfile = true,
    ) {
      pressHome()
      startActivityAndWait()

      // 1. Unified Home: wait for the Spark input row to render
      device.wait(Until.hasObject(By.res("home_spark_input")), 8_000L)
      device.waitForIdle()

      // 2. Spark tab: focus the idea input and enter a story spark (text input composition path)
      device.findObject(By.res("nav_tab_spark"))?.click()
      device.wait(Until.hasObject(By.res("spark_idea_input")), 5_000L)
      device.findObject(By.res("spark_idea_input"))?.let { input ->
        input.click()
        device.waitForIdle()
        runCatching { input.text = "A neighborhood bakery gives away free bread every Friday" }
        device.waitForIdle()
      }
      pressBack()
      device.waitForIdle()

      // 3. Open the first past clip into the Timeline Editor, then scrub the multi-track
      // timeline horizontally and scroll the beats column: the app's densest recomposition path.
      device.wait(Until.hasObject(By.res("home_spark_input")), 5_000L)
      val clipCard = device.wait(
        Until.findObject(By.res(java.util.regex.Pattern.compile("^clip_card_.*"))),
        5_000L,
      )
      if (clipCard != null) {
        clipCard.click()
        device.wait(Until.hasObject(By.res("editor_timeline_card")), 8_000L)
        device.waitForIdle()

        // Scrub the timeline canvas back and forth (gesture-driven recomposition + preview frames)
        device.findObject(By.res("timeline_scrub_canvas"))?.let { canvas ->
          repeat(3) {
            canvas.scroll(Direction.RIGHT, 0.8f)
            device.waitForIdle()
          }
          repeat(3) {
            canvas.scroll(Direction.LEFT, 0.8f)
            device.waitForIdle()
          }
        }

        // Transport play/pause once to cover the preview playback composition path
        device.findObject(By.res("editor_play_pause_button"))?.click()
        device.waitForIdle()
        device.findObject(By.res("editor_play_pause_button"))?.click()
        device.waitForIdle()

        // Open the beat editor sheet (list composition), then close it
        device.findObject(By.res("editor_beats_chip"))?.click()
        device.wait(Until.hasObject(By.res("editor_beats_modal_sheet")), 4_000L)
        device.waitForIdle()
        pressBack()
        device.waitForIdle()

        // Back out to Home
        device.findObject(By.res("editor_back_button"))?.click() ?: pressBack()
        device.waitForIdle()
      }

      // 4. Render Queue tab + Settings / Model Manager browse
      device.findObject(By.res("nav_tab_render"))?.click()
      device.waitForIdle()
      device.findObject(By.res("library_settings_button"))?.click()
      device.waitForIdle()
      pressBack()
      device.waitForIdle()
    }
  }
}
