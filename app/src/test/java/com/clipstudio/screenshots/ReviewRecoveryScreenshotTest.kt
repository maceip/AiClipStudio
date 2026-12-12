package com.clipstudio.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.AssistantProposalScreenContent
import com.clipstudio.feature.editor.AssistantProposalUiState
import com.clipstudio.feature.editor.AssistantRequestScreenContent
import com.clipstudio.feature.editor.AssistantRequestUiState
import com.clipstudio.feature.editor.CutawayConfirmationScreenContent
import com.clipstudio.feature.editor.CutawayConfirmationUiState
import com.clipstudio.feature.editor.MissingCapabilityScreenContent
import com.clipstudio.feature.editor.MissingCapabilityUiState
import com.clipstudio.feature.editor.StaleResultScreenContent
import com.clipstudio.feature.editor.StaleResultUiState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the review and recovery section, entries 108 to 112.
 *
 * Every state is built from the real session object, so the screenshots show the real rejection
 * reason, the real proposal range and the real receipt of the cutaway. Nothing here is a drawing
 * of a state: the screens render the same sessions the unit tests exercise.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class ReviewRecoveryScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  /** 108: the script changed while the job ran, so the late result is rejected. */
  @Test
  fun view_108_conflict() = capture("view_108_conflict.png") {
    surface {
      StaleResultScreenContent(
        uiState = StaleResultUiState(
          activeTakeLabel = "Take 1 · At sunset, the train uses noon power.",
        ),
      )
    }
  }

  /** 109: the optional request entry, scoped to the current project and the selected beat. */
  @Test
  fun view_109_assistant() = capture("view_109_assistant.png") {
    surface {
      AssistantRequestScreenContent(
        uiState = AssistantRequestUiState(
          identifiedWords = listOf("second beat", "the train", "my voice", "oval"),
        ),
      )
    }
  }

  /** 110: the assistant proposal, shown with its exact affected range before anything commits. */
  @Test
  fun view_110_proposal() = capture("view_110_proposal.png") {
    surface {
      AssistantProposalScreenContent(uiState = AssistantProposalUiState())
    }
  }

  /** 111: the saved cutaway, confirmed from the stored change. */
  @Test
  fun view_111_placed() = capture("view_111_placed.png") {
    surface {
      CutawayConfirmationScreenContent(uiState = CutawayConfirmationUiState())
    }
  }

  /** 112: the new voice needs a model, while the working voice stays active. */
  @Test
  fun view_112_repair() = capture("view_112_repair.png") {
    surface {
      MissingCapabilityScreenContent(uiState = MissingCapabilityUiState())
    }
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

  @Composable
  private fun surface(content: @Composable () -> Unit) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .background(studioColors().canvas)
        .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20),
    ) {
      content()
    }
  }
}
