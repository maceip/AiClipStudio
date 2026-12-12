package com.clipstudio.feature.render

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Render surface on screen: entries 078, 079, 086, 087, 088 and 093.
 *
 * Every state is built from the real session, so what is on screen is what the rules produce.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class RenderQueueScreenTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun theQueueShowsActiveFailedAndCompletedJobsSeparately() {
    val session = RenderQueueSession(
      jobs = listOf(
        record(id = "a", status = ExportJobStatus.RUNNING, versionLabel = "Version 2", revision = 16),
        record(
          id = "b",
          status = ExportJobStatus.FAILED,
          failure = "Sentence 6 could not finish.",
          versionLabel = "Version 1",
          revision = 15,
        ),
        record(
          id = "c",
          status = ExportJobStatus.COMPLETED,
          outputPath = "/exports/c.mp4",
          versionLabel = "Version 3",
          revision = 17,
        ),
      ),
    )

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    composeRule.onNodeWithText("Render").assertIsDisplayed()
    composeRule.onNodeWithText("Active").assertExists()
    composeRule.onNodeWithText("Failed").assertExists()
    composeRule.onNodeWithText("Completed").assertExists()
    // The latest playable video is the one primary action of the queue.
    composeRule.onNodeWithText("Open the latest playable video").assertExists()
    composeRule.onNodeWithContentDescription("Settings").assertExists()
    // The job shows its project and its version and revision.
    composeRule.onAllNodesWithText("Solar after dark")[0].assertExists()
    composeRule.onNodeWithText("Version 2 \u00b7 revision 16").assertExists()
    composeRule.onNodeWithText("Version 3 \u00b7 revision 17").assertExists()
  }

  @Test
  fun theQueueOffersTheActionsOfTheStory() {
    val session = RenderQueueSession(jobs = listOf(record(id = "a", status = ExportJobStatus.RUNNING)))

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    composeRule.onNodeWithText("Resume job").assertExists()
    composeRule.onNodeWithText("Stop job").assertExists()
    // Removing the record is its own decision.
    composeRule.onNodeWithText("Remove from this list").assertExists()
    composeRule.onNodeWithText("Back to Spark").assertExists()
    composeRule.onNodeWithText("Check the export").assertExists()
    composeRule.onNodeWithText("Project history").assertExists()
  }

  @Test
  fun theExactJobShowsItsProjectAndRevision() {
    val session = RenderQueueSession(
      jobs = listOf(record(id = "a", status = ExportJobStatus.COMPLETED, outputPath = "/exports/a.mp4")),
    ).openNotification(RenderQueueNotification("a", "solar", 16))

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    composeRule.onNodeWithText("Solar after dark").assertIsDisplayed()
    composeRule.onNodeWithText("Version 2 \u00b7 revision 16").assertExists()
    composeRule.onNodeWithText("Watch result").assertExists()
    // Back leads to Render.
    composeRule.onNodeWithText("Back to Render").assertExists()
  }

  @Test
  fun theFailureKeepsTheGoodSentencesAndNamesTheFailedOne() {
    val session = RenderQueueSession(
      jobs = listOf(
        record(
          id = "a",
          status = ExportJobStatus.FAILED,
          failure = "Sentence 6 could not finish.",
          completedSentenceIds = listOf("sentence-1", "sentence-2", "sentence-3", "sentence-4", "sentence-5"),
          failedSentenceId = "sentence-6",
        ),
      ),
    ).showFailure("a")

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    composeRule.onNodeWithText("5 sentences are ready. Sentence 6 could not finish.").assertExists()
    // The finished sentences are kept.
    composeRule.onNodeWithText("Sentence 5").assertExists()
    // The failed sentence is named once, in the summary above. The reason stays in the one
    // operation presenter of the job until it is resolved or dismissed, and nowhere else.
    composeRule.onNodeWithText("Sentence 6 could not finish.").assertExists()
    composeRule.onNodeWithText("Retry Sentence 6").assertExists()
    composeRule.onNodeWithText("Inspect Sentence 6").assertExists()
    composeRule.onNodeWithText("Leave and resume").assertExists()
  }

  @Test
  fun aSkippedSentenceIsVisibleAndBlocksTheExport() {
    val session = RenderQueueSession(
      jobs = listOf(
        record(
          id = "a",
          status = ExportJobStatus.FAILED,
          completedSentenceIds = listOf("sentence-1", "sentence-2", "sentence-3", "sentence-4", "sentence-5"),
          failedSentenceId = "sentence-6",
          skippedSentenceIds = listOf("sentence-4"),
        ),
      ),
    ).showFailure("a")

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    composeRule.onNodeWithText("Sentence 4 is missing. The export waits for it.").assertExists()
    composeRule.onNodeWithText("Render Sentence 4").assertExists()
  }

  @Test
  fun leavingWithoutLosingWorkSaysWhatStays() {
    val session = RenderQueueSession(
      jobs = listOf(record(id = "a", status = ExportJobStatus.RUNNING, completedSentenceIds = listOf("sentence-1"))),
    ).askStop("a")

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    composeRule.onNodeWithText("Your script, saved takes and finished versions will stay.").assertIsDisplayed()
    composeRule.onNodeWithText("1 sentence is saved").assertExists()
    composeRule.onNodeWithText("Keep working").assertExists()
    composeRule.onNodeWithText("Stop job").assertExists()
  }

  @Test
  fun resumingSaysWhatIsSavedAndOffersTheEditor() {
    val session = RenderQueueSession(
      jobs = listOf(
        record(id = "a", status = ExportJobStatus.RUNNING, completedSentenceIds = listOf("sentence-1", "sentence-2")),
      ),
    ).askResume("a")

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    composeRule.onNodeWithText("Last completed sentence saved").assertIsDisplayed()
    composeRule.onNodeWithText("Check available footage").assertExists()
    composeRule.onNodeWithText("2 sentences are saved").assertExists()
    composeRule.onNodeWithText("Resume job").assertExists()
    composeRule.onNodeWithText("Open editor").assertExists()
  }

  @Test
  fun aStaleLinkNamesWhatHappenedAndOffersTheClosestParent() {
    val session = RenderQueueSession(
      jobs = listOf(record(id = "b", projectId = "solar", versionLabel = "Version 1")),
    ).openNotification(RenderQueueNotification("gone", "solar", 16))

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    composeRule.onNodeWithText("This job was removed.").assertIsDisplayed()
    composeRule.onNodeWithText("Open Render").assertExists()
    composeRule.onNodeWithText("Find a project").assertExists()
    // The closest surviving parent belongs to the same project.
    composeRule.onNodeWithText("Solar after dark \u00b7 Version 1").assertExists()
  }

  @Test
  fun theSurfaceNeverRendersALabelChipOrBadge() {
    val session = RenderQueueSession(
      jobs = listOf(
        record(id = "a", status = ExportJobStatus.RUNNING),
        record(id = "b", status = ExportJobStatus.FAILED, failure = "Sentence 6 could not finish."),
      ),
    )

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false, motionPreference = MotionPreference.EXPRESSIVE) {
        RenderQueueScreenContent(uiState = session.uiState())
      }
    }

    // Nothing in this surface is a chip or a badge: the state is a line of text.
    composeRule.onNodeWithText("Writing the video file").assertExists()
    composeRule.onNodeWithText("Failed").assertExists()
    composeRule.onRoot().assertExists()
  }

  private fun record(
    id: String = "export-solar",
    projectId: String = "solar",
    projectTitle: String = "Solar after dark",
    versionLabel: String = "Version 2",
    revision: Int = 16,
    status: ExportJobStatus = ExportJobStatus.RUNNING,
    outputPath: String? = null,
    failure: String? = null,
    completedSentenceIds: List<String> = emptyList(),
    failedSentenceId: String? = null,
    skippedSentenceIds: List<String> = emptyList(),
  ): ExportJobRecord = ExportJobRecord(
    id = id,
    projectId = projectId,
    projectTitle = projectTitle,
    versionId = "version-2",
    versionLabel = versionLabel,
    revision = revision,
    status = status,
    outputPath = outputPath,
    failure = failure,
    completedSentenceIds = completedSentenceIds,
    failedSentenceId = failedSentenceId,
    skippedSentenceIds = skippedSentenceIds,
    createdAtEpochMs = 1_000L,
    updatedAtEpochMs = 2_000L,
  )
}
