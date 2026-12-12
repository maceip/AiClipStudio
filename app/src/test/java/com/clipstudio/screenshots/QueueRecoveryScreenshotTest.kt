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
 * Roborazzi evidence for the recovery of the Render surface: entries 086, 087, 088 and 093.
 *
 * Every state is built from the real session and the real export records, so the screenshots show
 * the sentences that are saved, the sentence that failed and the gap that blocks the export.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class QueueRecoveryScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  /** 086 - keep the good sentences: five are ready and sentence 6 could not finish. */
  @Test
  fun view_086_failed() = capture("view_086_failed.png") {
    RenderQueueScreenContent(uiState = failedSession().showFailure(FAILED_JOB_ID).uiState())
  }

  /** 087 - leave without losing work: the script, the takes and the finished versions stay. */
  @Test
  fun view_087_cancel() = capture("view_087_cancel.png") {
    RenderQueueScreenContent(uiState = runningSession().askStop(RUNNING_JOB_ID).uiState())
  }

  /** 088 - resume safely: the last completed sentence is saved and the footage is checked. */
  @Test
  fun view_088_resume() = capture("view_088_resume.png") {
    RenderQueueScreenContent(uiState = runningSession().askResume(RUNNING_JOB_ID).uiState())
  }

  /** 093 - handle a stale link: the job was removed and the closest parent is offered. */
  @Test
  fun view_093_gone() = capture("view_093_gone.png") {
    RenderQueueScreenContent(uiState = goneSession().uiState())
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

  /** The failed job of the story. */
  private fun failedSession(): RenderQueueSession = RenderQueueSession(jobs = listOf(failed()))

  /** The running job of the story. */
  private fun runningSession(): RenderQueueSession = RenderQueueSession(jobs = listOf(running()))

  /** The job was removed; the first version of the same project survived. */
  private fun goneSession(): RenderQueueSession = RenderQueueSession(jobs = listOf(surviving())).openNotification(
    RenderQueueNotification(jobId = "export-solar-version-9", projectId = PROJECT_ID, revision = 16),
  )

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

  private fun surviving(): ExportJobRecord = ExportJobRecord(
    id = "export-solar-version-1",
    projectId = PROJECT_ID,
    projectTitle = PROJECT_TITLE,
    versionId = "version-1",
    versionLabel = "Version 1",
    revision = 11,
    status = ExportJobStatus.COMPLETED,
    outputPath = "/data/exports/solar-r11.mp4",
    createdAtEpochMs = 1_699_000_000_000L,
    updatedAtEpochMs = 1_699_000_090_000L,
  )

  private companion object {
    const val PROJECT_ID = "solar"
    const val PROJECT_TITLE = "Solar after dark"
    const val VERSION_ID = "version-2"
    const val RUNNING_JOB_ID = "export-solar-version-2-running"
    const val FAILED_JOB_ID = "export-solar-version-2-failed"
  }
}
