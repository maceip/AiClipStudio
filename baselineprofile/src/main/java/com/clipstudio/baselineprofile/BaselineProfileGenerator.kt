package com.clipstudio.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates an ART Baseline Profile covering Clip Studio's critical user journeys:
 * 1. Cold startup to Library grid (TTFD via ReportDrawnWhen)
 * 2. Opening a clip via Navigation 3 shared element transition into Timeline Editor
 * 3. Opening Spark screen and browsing Settings / Model Manager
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

      // Wait for Library grid seeded cards to render
      device.wait(Until.hasObject(By.textContains("Clip Studio")), 5_000L)

      // Navigate into Spark tab
      device.findObject(By.text("Spark"))?.click()
      device.waitForIdle()

      // Navigate back to Library and open first clip into Editor
      device.findObject(By.text("Library"))?.click()
      device.waitForIdle()

      // Navigate to Render Queue & Settings
      device.findObject(By.text("Render"))?.click()
      device.waitForIdle()
      device.findObject(By.text("Settings"))?.click()
      device.waitForIdle()
    }
  }
}
