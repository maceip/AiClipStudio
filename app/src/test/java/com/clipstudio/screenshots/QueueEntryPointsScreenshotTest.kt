package com.clipstudio.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.render.RenderQueueNotification
import com.clipstudio.feature.render.RenderQueueScreenContent
import com.clipstudio.feature.render.RenderQueueSession
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the entry points of the Render surface: entries 078 and 079.
 *
 * Every state is built from the real session and the real export records, so the screenshots
 * show the project, the version and the revision the records really carry.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class QueueEntryPointsScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  /** 078 - find ongoing work: the active, the failed and the finished jobs, separately. */
  @Test
  fun view_078_queue() = capture("view_078_queue.png") {
    RenderQueueScreenContent(uiState = queue().uiState())
  }

  /** 079 - open the exact job: the notification carries the project, the revision and the job. */
  @Test
  fun view_079_notification() = capture("view_079_notification.png") {
    RenderQueueScreenContent(uiState = notification().uiState())
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private fun capture(name: String, content: @Composable () -> Unit) {
    captureRoboImage("src/test/screenshots/" + name) {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        content()
      }
    }
  }

  /** The queue of the story: one running job, one failure and one finished video. */
  private fun queue(): RenderQueueSession = RenderQueueSession(
    jobs = listOf(
      running(),
      failed(),
      finished(),
    ),
  )

  /** The notification of the finished job opens that exact job. */
  private fun notification(): RenderQueueSession = RenderQueueSession(
    jobs = listOf(running(), failed(), finished()),
  ).openNotification(RenderQueueNotification(jobId = FINISHED_JOB_ID, projectId = PROJECT_ID, revision = 16))

  private fun running(): ExportJobRecord = ExportJobRecord(
    id = RUNNING_JOB_ID,
    projectId = PROJECT_ID,
    projectTitle = PROJECT_TITLE,
    versionId = VERSION_ID,
    versionLabel = "Version 2",
    revision = 16,
    status = ExportJobStatus.RUNNING,
    candidatePath = "/data/exports/solar-r16.candidate.mp4",
    completedSentenceIds = listOf("sentence-1", "sentence-2", "sentence-3"),
    createdAtEpochMs = 1_700_000_000_000L,
    updatedAtEpochMs = 1_700_000_060_000L,
  )

  private fun failed(): ExportJobRecord = ExportJobRecord(
    id = FAILED_JOB_ID,
    projectId = PROJECT_ID,
    projectTitle = PROJECT_TITLE,
    versionId = VERSION_ID,
    versionLabel = "Version 2",
    revision = 16,
    status = ExportJobStatus.FAILED,
    failure = "Sentence 6 could not finish.",
    retryLabel = "render sentence 6 again",
    completedSentenceIds = listOf("sentence-1", "sentence-2", "sentence-3", "sentence-4", "sentence-5"),
    failedSentenceId = "sentence-6",
    createdAtEpochMs = 1_700_000_000_000L,
    updatedAtEpochMs = 1_700_000_030_000L,
  )

  private fun finished(): ExportJobRecord = ExportJobRecord(
    id = FINISHED_JOB_ID,
    projectId = PROJECT_ID,
    projectTitle = PROJECT_TITLE,
    versionId = VERSION_ID,
    versionLabel = "Version 2",
    revision = 16,
    status = ExportJobStatus.COMPLETED,
    outputPath = "/data/exports/solar-r16.mp4",
    completedSentenceIds = listOf("sentence-1", "sentence-2", "sentence-3", "sentence-4", "sentence-5", "sentence-6"),
    createdAtEpochMs = 1_700_000_000_000L,
    updatedAtEpochMs = 1_700_000_090_000L,
  )

  private companion object {
    const val PROJECT_ID = "solar"
    const val PROJECT_TITLE = "Solar after dark"
    const val VERSION_ID = "version-2"
    const val RUNNING_JOB_ID = "export-solar-version-2-running"
    const val FAILED_JOB_ID = "export-solar-version-2-failed"
    const val FINISHED_JOB_ID = "export-solar-version-2"
  }
}
