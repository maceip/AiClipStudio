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
  fun mainActivityBootsWithRealHiltDataModuleAndSeedsStarterClipsOnRobolectric() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      val expectedTitle = StudioSeedCatalog.starterClips().first().title
      val deadlineMs = System.currentTimeMillis() + 5_000L
      while (System.currentTimeMillis() < deadlineMs) {
        ShadowLooper.shadowMainLooper().idle()
        ShadowLooper.shadowMainLooper().idleFor(25L, TimeUnit.MILLISECONDS)
        composeRule.waitForIdle()
        val hasBadge = composeRule.onAllNodesWithTag("library_model_badge").fetchSemanticsNodes().isNotEmpty()
        val hasStarter = composeRule.onAllNodesWithText(expectedTitle).fetchSemanticsNodes().isNotEmpty()
        if (hasBadge && hasStarter) break
        Thread.sleep(15L)
      }

      assertTrue(
        "Expected LibraryScreen to load seeded starter clip '$expectedTitle' via Hilt DataModule without sqliteJni UnsatisfiedLinkError",
        composeRule.onAllNodesWithText(expectedTitle).fetchSemanticsNodes().isNotEmpty(),
      )
      composeRule.onNodeWithText(expectedTitle).assertIsDisplayed()
    } finally {
      runCatching { controller.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }
  }
}
