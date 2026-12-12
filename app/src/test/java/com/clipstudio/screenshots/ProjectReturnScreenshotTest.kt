package com.clipstudio.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioRadius
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.core.model.TrimRange
import com.clipstudio.feature.library.LibraryScreenContent
import com.clipstudio.feature.library.LibraryUiState
import com.clipstudio.feature.library.ProjectDeleteScopeContent
import com.clipstudio.feature.library.projectDeleteScope
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for entry 074 (find a project again) and entry 075 (delete deliberately).
 *
 * The 074 shot holds the whole library, so it is scrolled to the three rows before it is
 * recorded: the draft that resumes writing, the unfinished work that resumes editing, and the
 * finished export that can be watched and shared.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class ProjectReturnScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun view_074_library() = capture("view_074_library.png", scrollToBottom = true) {
    LibraryScreenContent(
      uiState = LibraryUiState(
        clips = listOf(draftClip(), unfinishedClip(), finishedClip()),
        isLoading = false,
      ),
      onOpenClip = {},
      onNewSpark = {},
      onOpenModelManager = {},
      onSearchChange = {},
      onStatusFilterSelect = {},
      onDeleteClip = {},
    )
  }

  @Test
  fun view_075_delete() = capture("view_075_delete.png") {
    // The confirmation as it reads in the sheet: the project is named, the draft and its takes
    // go, the gallery copies and the shared profile stay, and running work stops only after
    // the confirmation.
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(studioColors().canvas),
    ) {
      Box(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .fillMaxWidth()
          .background(
            studioColors().raised,
            RoundedCornerShape(
              topStart = StudioRadius.sheetTop,
              topEnd = StudioRadius.sheetTop,
            ),
          )
          .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s24),
      ) {
        ProjectDeleteScopeContent(
          scope = projectDeleteScope(clip = draftClip(), hasActiveWork = false),
          onKeep = {},
          onConfirm = {},
        )
      }
    }
  }

  // ---- harness -----------------------------------------------------------------------------------

  private fun capture(
    name: String,
    scrollToBottom: Boolean = false,
    content: @Composable () -> Unit,
  ) {
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(studioColors().canvas),
        ) {
          content()
        }
      }
    }
    composeRule.waitForIdle()
    if (scrollToBottom) scrollToBottom()
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage("src/test/screenshots/" + name)
  }

  /** Scrolls the library to its end, so every row is in the frame. */
  private fun scrollToBottom() {
    if (composeRule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isEmpty()) return
    repeat(3) {
      composeRule.onAllNodes(hasScrollAction())[0].performTouchInput {
        swipeUp(startY = centerY + height * 0.22f, endY = centerY - height * 0.22f)
      }
      composeRule.waitForIdle()
    }
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  /** A draft: nothing is finished, so it resumes writing. */
  private fun draftClip() = ClipProject(
    id = "clip-return-draft",
    title = "Where the night bus gets its power",
    ideaPrompt = "How can the night bus run on sunlight after dark?",
    deskTag = "",
    status = ClipStatus.DRAFT,
    beats = listOf(
      StoryBeat(
        id = "beat-return-draft-1",
        clipId = "clip-return-draft",
        orderIndex = 0,
        role = BeatRole.HOOK,
        headline = "The bus runs on yesterday's sun",
        narration = "Every night express on the 12 line runs on power the city stored at noon.",
        visualCue = "Night street with lit bus windows.",
        durationMs = 5_000L,
      ),
      StoryBeat(
        id = "beat-return-draft-2",
        clipId = "clip-return-draft",
        orderIndex = 1,
        role = BeatRole.CONTEXT,
        headline = "Three depots bank the surplus",
        narration = "Three rail yards now keep the midday surplus for the evening rush.",
        visualCue = "Battery enclosures under floodlights.",
        durationMs = 8_000L,
      ),
    ),
    trimRange = TrimRange(startMs = 0L, endMs = 13_000L),
    accentSeed = 2,
    updatedAtEpochMs = 1_700_000_000_000L,
  )

  /** Work in progress: it resumes editing. */
  private fun unfinishedClip() = ClipProject(
    id = "clip-return-unfinished",
    title = "Solar after dark",
    ideaPrompt = "How does the city keep the trains running after sunset?",
    deskTag = "",
    status = ClipStatus.VOICED,
    beats = listOf(
      StoryBeat(
        id = "beat-return-unfinished-1",
        clipId = "clip-return-unfinished",
        orderIndex = 0,
        role = BeatRole.HOOK,
        headline = "The commute runs after dark",
        narration = "Every downtown express runs on stored daytime solar power.",
        visualCue = "Rail viaduct at dusk.",
        durationMs = 5_000L,
        voiceoverPath = "/data/user/0/com.clipstudio/beat-return-unfinished-1.wav",
      ),
      StoryBeat(
        id = "beat-return-unfinished-2",
        clipId = "clip-return-unfinished",
        orderIndex = 1,
        role = BeatRole.CONTEXT,
        headline = "The yards keep the surplus",
        narration = "Three rail yards bank surplus midday electricity for the evening rush.",
        visualCue = "Battery enclosures and a depot map.",
        durationMs = 8_000L,
        voiceoverPath = "/data/user/0/com.clipstudio/beat-return-unfinished-2.wav",
      ),
    ),
    trimRange = TrimRange(startMs = 0L, endMs = 13_000L),
    accentSeed = 3,
    updatedAtEpochMs = 1_700_000_100_000L,
  )

  /** A finished export: it can be watched and shared. */
  private fun finishedClip() = ClipProject(
    id = "clip-return-rendered",
    title = "Night markets fill Main Street",
    ideaPrompt = "What changed on Main Street when the night market reopened?",
    deskTag = "",
    status = ClipStatus.RENDERED,
    beats = listOf(
      StoryBeat(
        id = "beat-return-rendered-1",
        clipId = "clip-return-rendered",
        orderIndex = 0,
        role = BeatRole.HOOK,
        headline = "Four blocks came alive",
        narration = "Four blocks of empty commuter asphalt became the busiest dining stretch in the city.",
        visualCue = "Crowded street at night.",
        durationMs = 5_000L,
        voiceoverPath = "/data/user/0/com.clipstudio/beat-return-rendered-1.wav",
      ),
      StoryBeat(
        id = "beat-return-rendered-2",
        clipId = "clip-return-rendered",
        orderIndex = 1,
        role = BeatRole.TAKEAWAY,
        headline = "Nine thousand walkers",
        narration = "Thirty-eight independent stalls drew nine thousand walkers to Main Street.",
        visualCue = "Crowd from above with stall lights.",
        durationMs = 6_000L,
        voiceoverPath = "/data/user/0/com.clipstudio/beat-return-rendered-2.wav",
      ),
    ),
    trimRange = TrimRange(startMs = 0L, endMs = 11_000L),
    sourceVideoUri = "content://media/external/video/media/42",
    accentSeed = 5,
    updatedAtEpochMs = 1_700_000_200_000L,
  )
}
