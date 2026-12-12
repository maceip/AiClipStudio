package com.clipstudio.core.designsystem.operation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class OperationPresenterTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun record(
    phase: OperationPhase,
    fraction: Float? = null,
    durable: Boolean = false,
    actions: Set<OperationAction> = emptySet(),
    message: String? = null,
  ) = OperationRecord(
    id = "op-1",
    targetRevision = "rev-7",
    phase = phase,
    verb = "Saving voice…",
    measuredFraction = fraction,
    allowedActions = actions,
    message = message,
    checkpointDurable = durable,
  )

  @Test
  fun pressShowsNoLineAndNoSentence() {
    composeRule.setContent {
      ClipStudioTheme { StudioOperationPresenter(record(OperationPhase.PRESS), {}) }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("operation_line").assertDoesNotExist()
    composeRule.onNodeWithTag("operation_message").assertDoesNotExist()
  }

  @Test
  fun pendingShowsTheLineOnlyAfterTheDelay() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      ClipStudioTheme { StudioOperationPresenter(record(OperationPhase.PENDING), {}) }
    }
    composeRule.mainClock.advanceTimeBy(150)
    composeRule.onNodeWithTag("operation_line").assertDoesNotExist()

    composeRule.mainClock.advanceTimeBy(100)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("operation_line").assertIsDisplayed()
    composeRule.onNodeWithText("Saving voice…").assertIsDisplayed()
  }

  @Test
  fun checkpointOnlyPromisesLeavingOnceTheCheckpointIsDurable() {
    assertFalse(record(OperationPhase.CHECKPOINT, durable = false).mayLeave)
    assertTrue(record(OperationPhase.CHECKPOINT, durable = true).mayLeave)

    composeRule.setContent {
      ClipStudioTheme {
        StudioOperationPresenter(
          record(OperationPhase.CHECKPOINT, durable = true, message = "Choice saved. Loading voice…"),
          {},
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Choice saved. Loading voice… You can leave.").assertIsDisplayed()
  }

  @Test
  fun measuredProgressIsUsedOnlyWhenTheFractionIsReliable() {
    assertTrue(record(OperationPhase.PENDING, fraction = 0.4f).hasReliableFraction)
    assertFalse(record(OperationPhase.PENDING, fraction = 1.4f).hasReliableFraction)
    assertFalse(record(OperationPhase.PENDING, fraction = null).hasReliableFraction)
  }

  @Test
  fun reducedMotionKeepsAStillLineAndTheLiveVerb() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      ClipStudioTheme(motionPreference = MotionPreference.REDUCED) {
        StudioOperationPresenter(record(OperationPhase.PENDING), {})
      }
    }
    composeRule.mainClock.advanceTimeBy(250)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("operation_line").assertIsDisplayed()
    composeRule.onNodeWithText("Saving voice…").assertIsDisplayed()
  }

  @Test
  fun readyAndCanceledSpeakOnce() {
    assertEquals("Voice active.", record(OperationPhase.READY, message = "Voice active.").let(::operationSentence))
    assertEquals(
      "Import canceled. Original kept.",
      record(OperationPhase.CANCELED, message = "Import canceled. Original kept.").let(::operationSentence),
    )
    assertEquals(null, record(OperationPhase.PRESS).let(::operationSentence))
  }

  @Test
  fun anErrorStaysUntilItIsDismissed() {
    composeRule.setContent {
      ClipStudioTheme {
        StudioOperationPresenter(
          record(
            OperationPhase.FAILED,
            actions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
            message = "Couldn’t load voice. Maya is still active.",
          ),
          {},
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Couldn’t load voice. Maya is still active.").assertIsDisplayed()
    composeRule.onNodeWithTag("operation_action_retry").assertIsDisplayed()

    composeRule.onNodeWithTag("operation_action_dismiss").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("operation_message").assertDoesNotExist()
  }

  @Test
  fun theLiveRegionSitsOnThePhaseSentenceAndNotOnTheLine() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      ClipStudioTheme {
        Column {
          StudioOperationPresenter(record(OperationPhase.PENDING), {})
        }
      }
    }
    composeRule.mainClock.advanceTimeBy(250)
    composeRule.waitForIdle()
    // The line exists but carries no announcement of its own.
    composeRule.onNodeWithTag("operation_line").assertIsDisplayed()
    val message = composeRule.onNodeWithTag("operation_message").fetchSemanticsNode()
    assertTrue(
      "the phase sentence must be a live region",
      message.config.contains(androidx.compose.ui.semantics.SemanticsProperties.LiveRegion),
    )
    val line = composeRule.onNodeWithTag("operation_line").fetchSemanticsNode()
    assertFalse(
      "the progress line must not announce every tick",
      line.config.contains(androidx.compose.ui.semantics.SemanticsProperties.LiveRegion),
    )
  }

  @Test
  fun everyPhaseIsRepresented() {
    assertEquals(6, OperationPhase.entries.size)
    assertEquals(
      listOf(
        OperationPhase.PRESS,
        OperationPhase.PENDING,
        OperationPhase.CHECKPOINT,
        OperationPhase.READY,
        OperationPhase.FAILED,
        OperationPhase.CANCELED,
      ),
      OperationPhase.entries.toList(),
    )
  }

  @Test
  fun repeatSubmissionsAreBlockedFromPressOnwards() {
    listOf(OperationPhase.PRESS, OperationPhase.PENDING, OperationPhase.CHECKPOINT).forEach { phase ->
      assertTrue("$phase must block repeat taps", record(phase).isActive)
    }
    listOf(OperationPhase.READY, OperationPhase.FAILED, OperationPhase.CANCELED).forEach { phase ->
      assertFalse("$phase must not block", record(phase).isActive)
    }
  }

  @Test
  fun onlyFailedKeepsAnErrorUntilDismissed() {
    assertTrue(record(OperationPhase.FAILED).keepsErrorUntilDismissed)
    assertFalse(record(OperationPhase.READY).keepsErrorUntilDismissed)
  }

  @Test
  fun aPressedRecordStartsWithCancelOnly() {
    val pressed = OperationRecord.pressed(id = "op-2", targetRevision = "rev-7", verb = "Importing video…")
    assertEquals(OperationPhase.PRESS, pressed.phase)
    assertEquals(setOf(OperationAction.CANCEL), pressed.allowedActions)
    assertFalse(pressed.showsProgressLine)
  }
}
