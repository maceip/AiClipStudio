package com.clipstudio.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.library.LibraryScreenContent
import com.clipstudio.feature.library.LibraryUiState
import com.clipstudio.feature.spark.DictationState
import com.clipstudio.feature.spark.MoveRecord
import com.clipstudio.feature.spark.RewriteProposal
import com.clipstudio.feature.spark.SentenceEditState
import com.clipstudio.feature.spark.SparkScreenContent
import com.clipstudio.feature.spark.SparkUiState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the First launch views 001-007 and the first Creator setup view 008.
 *
 * Every state is driven from a fixed fixture, so the recorded image is the state the style guide
 * describes and never depends on a model, a clock or a network.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class FirstLaunchScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val question = "How can a train run on sunlight after dark?"

  private fun beat(
    id: String,
    order: Int,
    role: BeatRole,
    narration: String,
    durationMs: Long,
  ) = StoryBeat(
    id = id,
    clipId = CLIP,
    orderIndex = order,
    role = role,
    headline = "",
    narration = narration,
    visualCue = "",
    durationMs = durationMs,
  )

  private val hook = beat("beat_1", 0, BeatRole.HOOK, "This train runs on sunshine after dark.", 4_000L)
  private val context = beat(
    "beat_2",
    1,
    BeatRole.CONTEXT,
    "At noon, solar panels charge the batteries. They store energy for later.",
    7_000L,
  )
  private val proof = beat(
    "beat_3",
    2,
    BeatRole.PROOF,
    "The battery bank holds enough power for the whole evening run. Engineers measured it across a full month.",
    8_000L,
  )
  private val takeaway = beat("beat_4", 3, BeatRole.TAKEAWAY, "So the answer is stored sunlight.", 5_000L)

  /** Six sentences across four beats, 24 seconds in total. */
  private val fourBeats = listOf(hook, context, proof, takeaway)

  private val originals = fourBeats.associate { it.id to it.narration }

  private val homeState = SparkUiState(draftClipId = CLIP, ideaInput = question)

  private val pastClips = listOf(
    ClipProject(
      id = "clip_old_1",
      title = "Why the harbour tide moved twice",
      ideaPrompt = "Why does the harbour tide move twice a day?",
      deskTag = "LOCAL DESK",
      status = ClipStatus.RENDERED,
      beats = listOf(hook.copy(id = "old_1", clipId = "clip_old_1", orderIndex = 0)),
      updatedAtEpochMs = 1_700_000_000_000L,
    ),
    ClipProject(
      id = "clip_old_2",
      title = "Where the night bus gets its power",
      ideaPrompt = "Where does the night bus get its power?",
      deskTag = "TECH BRIEF",
      status = ClipStatus.SCRIPTED,
      beats = listOf(context.copy(id = "old_2", clipId = "clip_old_2", orderIndex = 0)),
      updatedAtEpochMs = 1_700_000_100_000L,
    ),
  )

  private fun record(fileName: String, content: @Composable () -> Unit) {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.fillMaxSize().background(studioColors().canvas)) {
          content()
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage("src/test/screenshots/" + fileName)
  }

  /**
   * Records a Spark state on its own.
   *
   * In the app the create card sits inside the Home surface, which owns the 20 dp gutter, so the
   * harness supplies the same gutter instead of capturing the card edge to edge.
   */
  private fun recordSpark(fileName: String, content: @Composable () -> Unit) {
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(studioColors().canvas)
            .padding(horizontal = StudioSpace.s20),
        ) {
          content()
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage("src/test/screenshots/" + fileName)
  }

  // ---- 001 Start with the story --------------------------------------------------------

  @Test
  fun view_001_home() = record("view_001_home.png") {
    LibraryScreenContent(
      uiState = LibraryUiState(clips = pastClips, isLoading = false),
      onOpenClip = {},
      onNewSpark = {},
      onOpenModelManager = {},
      onSearchChange = {},
      onStatusFilterSelect = {},
      onDeleteClip = {},
      showPersonaAndWatchActions = true,
      createSection = {
        SparkScreenContent(
          uiState = homeState,
          onIntent = {},
          onOpenModelManager = {},
          embedded = true,
        )
      },
    )
  }

  // ---- 002 Speak the idea --------------------------------------------------------------

  @Test
  fun view_002_dictate() = recordSpark("view_002_dictate.png") {
    SparkScreenContent(
      uiState = homeState.copy(
        dictation = DictationState(
          capturing = false,
          draft = "How can a train run on sunlight after dark, and who pays for it?",
          ready = true,
        ),
      ),
      onIntent = {},
      onOpenModelManager = {},
      embedded = true,
    )
  }

  // ---- 003 Choose an opening -----------------------------------------------------------

  @Test
  fun view_003_angles() = recordSpark("view_003_angles.png") {
    SparkScreenContent(
      uiState = homeState.copy(
        anglesVisible = true,
        anglesSourceIdea = question,
        angleProposals = listOf(
          "This train runs on sunshine after dark.",
          "Where does solar power go at noon?",
          "What powers your evening commute?",
        ),
      ),
      onIntent = {},
      onOpenModelManager = {},
      embedded = true,
    )
  }

  // ---- 004 Read all four beats ---------------------------------------------------------

  @Test
  @Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
  fun view_004_beats() = recordSpark("view_004_beats.png") {
    SparkScreenContent(
      uiState = homeState.copy(
        beats = fourBeats,
        originalNarrations = originals,
        clipTitle = "Solar after dark",
      ),
      onIntent = {},
      onOpenModelManager = {},
      embedded = true,
    )
  }

  // ---- 005 Move a beat -----------------------------------------------------------------

  @Test
  @Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
  fun view_005_order() = recordSpark("view_005_order.png") {
    val moved = listOf(
      hook,
      proof.copy(orderIndex = 1),
      context.copy(orderIndex = 2),
      takeaway,
    )
    SparkScreenContent(
      uiState = homeState.copy(
        beats = moved,
        originalNarrations = originals,
        clipTitle = "Solar after dark",
        moveHistory = listOf(MoveRecord(fromIndex = 1, toIndex = 2)),
      ),
      onIntent = {},
      onOpenModelManager = {},
      embedded = true,
    )
  }

  // ---- 006 Make it speakable -----------------------------------------------------------

  @Test
  @Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
  fun view_006_draft() = recordSpark("view_006_draft.png") {
    val edited = context.copy(
      narration = "At noon, solar panels charge batteries and hold them until the evening run, " +
        "when the train finally draws on what the sun stored hours before. They store energy for later.",
    )
    SparkScreenContent(
      uiState = homeState.copy(
        beats = listOf(hook, edited, proof, takeaway),
        originalNarrations = originals,
        clipTitle = "Solar after dark",
        sentenceEdit = SentenceEditState(
          beatId = context.id,
          sentenceIndex = 0,
          baseline = "At noon, solar panels charge the batteries.",
        ),
      ),
      onIntent = {},
      onOpenModelManager = {},
      embedded = true,
    )
  }

  // ---- 007 Accept a rewrite ------------------------------------------------------------

  @Test
  @Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
  fun view_007_short() = recordSpark("view_007_short.png") {
    SparkScreenContent(
      uiState = homeState.copy(
        beats = fourBeats,
        originalNarrations = originals,
        clipTitle = "Solar after dark",
        rewriteProposals = mapOf(
          context.id to RewriteProposal(
            beatId = context.id,
            tone = RewriteTone.SHORTER,
            original = context.narration,
            proposed = "At noon, solar panels charge batteries. They store energy for later.",
            streaming = false,
          ),
        ),
      ),
      onIntent = {},
      onOpenModelManager = {},
      embedded = true,
    )
  }

  // ---- 008 Bring your own voice --------------------------------------------------------

  @Test
  @Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
  fun view_008_identity() = recordSpark("view_008_identity.png") {
    SparkScreenContent(
      uiState = homeState.copy(
        beats = fourBeats,
        originalNarrations = originals,
        clipTitle = "Solar after dark",
        identityPromptVisible = true,
        creatorReady = false,
        hasSavedCreator = false,
      ),
      onIntent = {},
      onOpenModelManager = {},
      embedded = true,
    )
  }

  private companion object {
    const val CLIP = "clip_demo"
  }
}
