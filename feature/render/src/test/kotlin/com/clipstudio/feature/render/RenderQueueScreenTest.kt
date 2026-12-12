package com.clipstudio.feature.render

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowLooper
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class RenderQueueScreenTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var container: RenderTestContainer

  @Before
  fun setUp() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    val ctx = RenderTestEnv.acquireContext()
    ctx.resetFiles()
    container = RenderTestContainer(ctx)
    runSuspendingPumpingMain {
      RenderTestEnv.resetPreferencesDefaults(container.settingsRepository)
    }
  }

  @Test
  fun completedJobDisplaysWatchSaveAndShareButtonsWithTestTags() {
    val clip = StudioSeedCatalog.starterClips().first()
    val outFile = File(container.context.filesDir, "exports/ui_completed.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(ByteArray(1024) { 0x1A })
    }
    val completedJob = RenderJob(
      id = "job_ui_done",
      clipId = clip.id,
      clipTitle = clip.title,
      status = RenderStatus.COMPLETED,
      progressPercent = 100,
      outputPath = outFile.absolutePath,
      createdAtEpochMs = 5_000L,
    )
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
      container.renderQueueRepository.upsertJob(completedJob)
    }

    val vm = container.createViewModel()
    composeRule.setContent {
      ClipStudioTheme {
        RenderQueueScreen(onOpenClip = {}, viewModel = vm)
      }
    }

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.jobs.isNotEmpty()
    }
    composeRule.onNodeWithTag("render_play_mp4_${completedJob.id}").assertIsDisplayed()
    composeRule.onNodeWithTag("render_save_gallery_${completedJob.id}").assertIsDisplayed()
    composeRule.onNodeWithTag("render_share_mp4_${completedJob.id}").assertIsDisplayed()
    composeRule.onNodeWithText("Watch MP4").assertIsDisplayed()
    composeRule.onNodeWithText("Save to Gallery").assertIsDisplayed()
    composeRule.onNodeWithText("Share").assertIsDisplayed()
  }

  @Test
  fun nonCompletedJobsHideWatchSaveAndShareButtons() {
    val clip = StudioSeedCatalog.starterClips().first()
    val nonCompletedStatuses = listOf(
      RenderStatus.QUEUED,
      RenderStatus.RUNNING,
      RenderStatus.FAILED,
      RenderStatus.CANCELLED,
    )
    val jobs = nonCompletedStatuses.mapIndexed { idx, status ->
      RenderJob(
        id = "job_non_done_$idx",
        clipId = clip.id,
        clipTitle = "${clip.title} ($status)",
        status = status,
        progressPercent = if (status == RenderStatus.RUNNING) 45 else 0,
        errorMessage = if (status == RenderStatus.FAILED) "Codec error" else null,
        createdAtEpochMs = (10_000L - idx * 1_000L),
      )
    }
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
      jobs.forEach { container.renderQueueRepository.upsertJob(it) }
    }

    val vm = container.createViewModel()
    composeRule.setContent {
      ClipStudioTheme {
        RenderQueueScreen(onOpenClip = {}, viewModel = vm)
      }
    }

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.jobs.size == 4
    }
    composeRule.waitForIdle()

    assertTrue(composeRule.onAllNodesWithText("Watch MP4", substring = true).fetchSemanticsNodes().isEmpty())
    assertTrue(composeRule.onAllNodesWithText("Save to Gallery", substring = true).fetchSemanticsNodes().isEmpty())
    assertTrue(composeRule.onAllNodesWithText("Share", substring = true).fetchSemanticsNodes().isEmpty())

    jobs.forEach { job ->
      assertTrue(composeRule.onAllNodes(hasTestTag("render_play_mp4_${job.id}")).fetchSemanticsNodes().isEmpty())
      assertTrue(composeRule.onAllNodes(hasTestTag("render_save_gallery_${job.id}")).fetchSemanticsNodes().isEmpty())
      assertTrue(composeRule.onAllNodes(hasTestTag("render_share_mp4_${job.id}")).fetchSemanticsNodes().isEmpty())
    }
  }

  @Test
  fun honestAvatarReadinessCopyShowsStaticStudioPortraitWithoutDitto() {
    val clip = StudioSeedCatalog.starterClips().first()
    RenderTestEnv.stageAvatarEnrollment(container.context, clip.id)
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
    }

    val vm = container.createViewModel()
    composeRule.setContent {
      ClipStudioTheme {
        RenderQueueScreen(onOpenClip = {}, viewModel = vm)
      }
    }

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.latestClip?.id == clip.id &&
        clip.id in vm.uiState.value.avatarEnrolledClipIds
    }
    composeRule.waitForIdle()

    composeRule.onNode(hasText("Still Portrait", substring = true)).assertIsDisplayed()
    assertTrue(
      "Must NOT claim Animated Avatar or Ditto Enrolled without 6/6 weights",
      composeRule.onAllNodesWithText("Ditto Enrolled", substring = true).fetchSemanticsNodes().isEmpty() &&
        composeRule.onAllNodesWithText("Ditto Avatar Enrolled", substring = true).fetchSemanticsNodes().isEmpty() &&
        composeRule.onAllNodesWithText("Animated Avatar", substring = true).fetchSemanticsNodes().isEmpty(),
    )
  }

  @Test
  fun honestAvatarReadinessCopyShowsAnimatedDittoAvatarWhenDittoStaged() {
    val clip = StudioSeedCatalog.starterClips().first()
    RenderTestEnv.stageAvatarEnrollment(container.context, clip.id)
    RenderTestEnv.stageDitto6Of6Weights(container.context)
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
    }

    val vm = container.createViewModel()
    composeRule.setContent {
      ClipStudioTheme {
        RenderQueueScreen(onOpenClip = {}, viewModel = vm)
      }
    }

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.latestClip?.id == clip.id &&
        vm.uiState.value.isAnimatedDittoReady &&
        clip.id in vm.uiState.value.avatarEnrolledClipIds
    }
    composeRule.waitForIdle()

    composeRule.onNode(hasText("Animated Avatar", substring = true)).assertIsDisplayed()
    assertTrue(
      composeRule.onAllNodesWithText("Still Portrait", substring = true).fetchSemanticsNodes().isEmpty(),
    )
  }
}
