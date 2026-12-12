package com.clipstudio.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.clipstudio.ClipStudioApplication
import com.clipstudio.MainActivity
import com.clipstudio.core.data.db.StudioSeedCatalog
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
class AppDataModuleRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun mainActivityBootsWithRealHiltDataModuleWithoutFakeStarterClips() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      val forbiddenStarterTitle = StudioSeedCatalog.starterClips().first().title
      val deadlineMs = System.currentTimeMillis() + 5_000L
      while (System.currentTimeMillis() < deadlineMs) {
        ShadowLooper.shadowMainLooper().idle()
        ShadowLooper.shadowMainLooper().idleFor(25L, TimeUnit.MILLISECONDS)
        composeRule.waitForIdle()
        val hasHomeInput = composeRule.onAllNodesWithText("Spark", substring = true).fetchSemanticsNodes().isNotEmpty()
        if (hasHomeInput) break
        Thread.sleep(15L)
      }

      assertTrue(
        "Expected MainActivity to boot Unified Home via Hilt DataModule without sqliteJni UnsatisfiedLinkError",
        composeRule.onAllNodesWithText("Spark", substring = true).fetchSemanticsNodes().isNotEmpty(),
      )
      assertTrue(
        "Must NOT inject fake starter clip '$forbiddenStarterTitle' into empty library",
        composeRule.onAllNodesWithText(forbiddenStarterTitle).fetchSemanticsNodes().isEmpty(),
      )
    } finally {
      runCatching { controller.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }
  }
}
