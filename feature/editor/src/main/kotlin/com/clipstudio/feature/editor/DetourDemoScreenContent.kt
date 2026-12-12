package com.clipstudio.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioSentenceSurface
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/**
 * Everything the detour demo renders.
 *
 * The detour is entry 094: a live simulation that changes a voice model, imports a video or saves
 * a preference. The person may leave while the work runs and may force a failure. The same
 * sentence, the same playhead and the same working text have to survive all of it.
 */
data class DetourDemoUiState(
  /** The rule model. Every decision about the detour belongs to it. */
  val session: DetourDemoSession,
  /** The time of the sentence, for example "0:12.0". */
  val timeLabel: String = "",
  /** The operation that is running inside the detour. */
  val operation: OperationRecord? = null,
)

/** Every decision the detour demo can offer. */
sealed interface DetourDemoIntent {
  /** The person asks for another voice model. */
  data class RequestVoiceModel(val voiceId: String, val voiceLabel: String) : DetourDemoIntent

  /** The person asks for a video to be imported. */
  data object ImportVideo : DetourDemoIntent

  /** The person saves a preference. */
  data object SavePreference : DetourDemoIntent

  /** The person forces the running operation to fail, so the failure path can be tried. */
  data object ForceFailure : DetourDemoIntent

  /** The person takes the visible named return. */
  data object ReturnToEditor : DetourDemoIntent

  /** The person leaves with the system back gesture. The activation is not cancelled. */
  data object Back : DetourDemoIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : DetourDemoIntent
}

/**
 * Entry 094: test a detour.
 *
 * The sentence, the playhead and the working text are on screen the whole time, so it is visible
 * that they survive the detour. The named return is always there, even when the back gesture
 * works too, and the back gesture never cancels a running activation.
 */
@Composable
fun DetourDemoScreenContent(
  uiState: DetourDemoUiState,
  onIntent: (DetourDemoIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation ?: session.choice.operation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("detour_demo"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "At sunset, the train draws on stored energy.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("detour_demo_title"),
    )

    StudioSentenceSurface(
      text = session.workingText,
      selection = session.checkpoint.caret,
      timeLabel = uiState.timeLabel,
      modifier = Modifier.testTag("detour_demo_sentence"),
    )

    Text(
      text = "The playhead stays at ${session.playheadMs} ms.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("detour_demo_playhead"),
    )

    if (session.choice.savedCloneVoiceId != null) {
      Text(
        text = "Still using ${session.choice.activeVoiceLabel}. A saved take is never rewritten.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("detour_demo_active_voice"),
      )
    }

    StudioPrimaryAction(
      label = "Change voice model",
      onClick = {
        onIntent(
          DetourDemoIntent.RequestVoiceModel(
            voiceId = session.choice.activeVoiceId,
            voiceLabel = session.choice.activeVoiceLabel,
          ),
        )
      },
      unavailableReason = if (record?.isActive == true) "The voice is loading." else null,
      testTag = "detour_demo_change_voice",
    )

    StudioTextAction(
      label = "Import a video",
      onClick = { onIntent(DetourDemoIntent.ImportVideo) },
      testTag = "detour_demo_import_video",
    )

    StudioTextAction(
      label = "Save a preference",
      onClick = { onIntent(DetourDemoIntent.SavePreference) },
      testTag = "detour_demo_save_preference",
    )

    // The simulation lets the person force a failure, so the failure path can be tried without
    // breaking a real model. Only a running operation can be failed.
    StudioTextAction(
      label = "Force a failure",
      onClick = { onIntent(DetourDemoIntent.ForceFailure) },
      enabled = record?.isActive == true,
      testTag = "detour_demo_force_failure",
    )

    // The named return is always visible, even when the back gesture also works.
    StudioReturnAction(
      returnLabel = session.returnLabel,
      onReturn = { onIntent(DetourDemoIntent.ReturnToEditor) },
      testTag = "detour_demo_return",
    )

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(DetourDemoIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "detour_demo_operation",
      )
    }
  }
}
