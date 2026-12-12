package com.clipstudio.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioDestructiveAction
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/**
 * The surfaces of entries 108 to 112.
 *
 * Every surface here is stateless: it reads a session and sends intents. There is no chip, no
 * pill, no badge and no callout box. State is carried by typography, thin lines, inline text and
 * direct actions.
 *
 * The platform work is not in this file. No media engine resolves a frame here, no assistant is
 * asked here, no generation runs here and no model is activated here: the screens turn these
 * intents into that work.
 */

// ---- 108: resolve an outdated edit -------------------------------------------------------------

/** Everything the outdated edit surface renders. */
data class StaleResultUiState(
  /** The rule model. Every decision about the late result belongs to it. */
  val session: StaleResultSession = StaleResultSession(),
  /** The take that is still active. */
  val activeTakeLabel: String = "",
  /** The operation of the regeneration that is running or has finished. */
  val operation: OperationRecord? = null,
)

/** Every decision the outdated edit surface can offer. */
sealed interface StaleResultIntent {
  /** The person compares the candidate with the take that is active. */
  data object ReviewCurrentTake : StaleResultIntent

  /** The person keeps the current version. Nothing changes. */
  data object KeepCurrentVersion : StaleResultIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : StaleResultIntent
}

/**
 * Entry 108: resolve an outdated edit.
 *
 * The late result is rejected, the previous take stays active and no change is applied. The
 * candidate is kept for comparison only when it can be identified safely, and a result that
 * cannot be identified is discarded, and that is said in plain text.
 */
@Composable
fun StaleResultScreenContent(
  uiState: StaleResultUiState,
  onIntent: (StaleResultIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation ?: session.operation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("stale_result"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = session.rejectionReason ?: "The script changed during processing.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("stale_result_title"),
    )
    Text(
      text = "The previous take is still active.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("stale_result_previous_take"),
    )
    Text(
      text = "No change applied.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("stale_result_no_change"),
    )

    if (uiState.activeTakeLabel.isNotBlank()) {
      Text(
        text = uiState.activeTakeLabel,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("stale_result_active_take"),
      )
    }

    if (session.comparisonCandidate != null) {
      StudioDivider()
      Text(
        text = session.comparisonCandidate?.candidateLabel
          ?: "The candidate is kept for comparison only.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("stale_result_candidate"),
      )
    }

    if (session.discardReason != null) {
      Text(
        text = session.discardReason.orEmpty(),
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("stale_result_discarded"),
      )
    }

    StudioPrimaryAction(
      label = "Review current take",
      onClick = { onIntent(StaleResultIntent.ReviewCurrentTake) },
      testTag = "stale_result_review_current_take",
    )
    StudioTextAction(
      label = "Keep current version",
      onClick = { onIntent(StaleResultIntent.KeepCurrentVersion) },
      testTag = "stale_result_keep_current_version",
    )

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(StaleResultIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "stale_result_operation",
      )
    }
  }
}

// ---- 109: describe a specific change ----------------------------------------------------------

/** Everything the assistant request surface renders. */
data class AssistantRequestUiState(
  /** The rule model. Every decision about the request belongs to it. */
  val session: AssistantRequestSession = AssistantRequestSession(),
  /** The words the person asked for, in their own words. */
  val requestText: String = "Cover the second beat with the train. Keep my voice and show my face in an oval.",
  /** The beat the request belongs to. */
  val beatLabel: String = "beat 2",
  /** The words the assistant matched in the transcript. */
  val identifiedWords: List<String> = emptyList(),
  /** The operation of the assistant's work, when it runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the assistant request surface can offer. */
sealed interface AssistantRequestIntent {
  /** The person looks at the proposed edit. */
  data object ReviewProposedEdit : AssistantRequestIntent

  /** The person edits the beat by hand instead. */
  data object EditManually : AssistantRequestIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : AssistantRequestIntent
}

/**
 * Entry 109: describe a specific change.
 *
 * The request is optional and uses the current project and the selected beat only. The assistant
 * names the words it matched and the intent it understood, and nothing is published or shared.
 */
@Composable
fun AssistantRequestScreenContent(
  uiState: AssistantRequestUiState,
  onIntent: (AssistantRequestIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation ?: session.operation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("assistant_request"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = uiState.requestText,
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("assistant_request_text"),
    )
    Text(
      text = if (uiState.identifiedWords.isEmpty()) {
        "The request uses the current project and " + uiState.beatLabel + " only."
      } else {
        "The assistant matched \"" + uiState.identifiedWords.joinToString(" ") + "\" in " +
          uiState.beatLabel + "."
      },
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("assistant_request_identified"),
    )
    Text(
      text = "Nothing is published or shared.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("assistant_request_no_publish"),
    )

    StudioPrimaryAction(
      label = "Review proposed edit",
      onClick = { onIntent(AssistantRequestIntent.ReviewProposedEdit) },
      testTag = "assistant_request_review_proposed_edit",
    )
    StudioTextAction(
      label = "Edit manually",
      onClick = { onIntent(AssistantRequestIntent.EditManually) },
      testTag = "assistant_request_edit_manually",
    )

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(AssistantRequestIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "assistant_request_operation",
      )
    }
  }
}

// ---- 110: inspect an assistant edit ------------------------------------------------------------

/** Everything the assistant proposal surface renders. */
data class AssistantProposalUiState(
  /** The rule model. Every decision about the proposal belongs to it. */
  val session: AssistantProposalSession = AssistantProposalSession(),
  /** The beat the proposal belongs to. */
  val beatLabel: String = "Beat 2",
  /** The name of the asset the footage comes from. */
  val assetLabel: String = "train.mov",
  /** How the presenter appears while the footage plays. */
  val layoutLabel: String = "Oval presenter",
  /** What happens to the narration under the footage. */
  val narrationLabel: String = "Original narration",
  /** The range of the project the proposal would change, as it is shown before a preview exists. */
  val affectedRangeLabel: String = "0:06–0:12",
  /** The range of the source media, as it is shown before a preview exists. */
  val sourceRangeLabel: String = "0:23–0:29",
  /** The action that applies the change to the beat. */
  val applyLabel: String = "Apply to beat 2",
  /** The operation of the commit, when it runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the assistant proposal surface can offer. */
sealed interface AssistantProposalIntent {
  /** The person selects the proposal. An unselected proposal is inert. */
  data object Select : AssistantProposalIntent

  /** The person applies the proposal to the beat. */
  data object Apply : AssistantProposalIntent

  /** The person changes the timing of the proposal. */
  data object AdjustTiming : AssistantProposalIntent

  /** The person rejects the proposal. The project stays unchanged. */
  data object Reject : AssistantProposalIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : AssistantProposalIntent
}

/**
 * Entry 110: inspect an assistant edit.
 *
 * The preview and the exact affected range are on screen before anything is committed. The
 * proposal starts unselected, so it is inert. A rejected proposal never touches the history, and
 * a change of the original selection invalidates it.
 */
@Composable
fun AssistantProposalScreenContent(
  uiState: AssistantProposalUiState,
  onIntent: (AssistantProposalIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation ?: session.operation()

  val affected = session.affectedRange
  val affectedText = if (affected != null) formatRange(affected) else uiState.affectedRangeLabel
  val source = session.sourceRange
  val sourceText = if (source != null) formatRange(source) else uiState.sourceRangeLabel

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("assistant_proposal"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = uiState.beatLabel + " · " + affectedText,
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("assistant_proposal_range"),
    )
    Text(
      text = uiState.assetLabel + " · " + sourceText,
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("assistant_proposal_source"),
    )
    Text(
      text = uiState.layoutLabel + " · " + uiState.narrationLabel,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("assistant_proposal_layout"),
    )

    if (session.invalidated) {
      Text(
        text = "Original selection changed.",
        style = StudioType.helper,
        color = colors.error,
        modifier = Modifier.testTag("assistant_proposal_invalidated"),
      )
    }

    StudioPrimaryAction(
      label = uiState.applyLabel,
      onClick = { onIntent(AssistantProposalIntent.Apply) },
      enabled = session.canApply,
      unavailableReason = when {
        session.canApply -> null
        session.invalidated -> "The original selection changed."
        else -> "The proposal is not selected yet."
      },
      testTag = "assistant_proposal_apply",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = if (session.selected) "Selected" else "Select this change",
        onClick = { onIntent(AssistantProposalIntent.Select) },
        enabled = !session.selected && !session.invalidated,
        testTag = "assistant_proposal_select",
      )
      StudioTextAction(
        label = "Adjust timing",
        onClick = { onIntent(AssistantProposalIntent.AdjustTiming) },
        enabled = session.canAdjustTiming,
        testTag = "assistant_proposal_adjust_timing",
      )
      StudioDestructiveAction(
        label = "Reject",
        onClick = { onIntent(AssistantProposalIntent.Reject) },
        testTag = "assistant_proposal_reject",
      )
    }

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(AssistantProposalIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "assistant_proposal_operation",
      )
    }
  }
}

// ---- 111: confirm the cutaway ------------------------------------------------------------------

/** Everything the cutaway confirmation surface renders. */
data class CutawayConfirmationUiState(
  /** The rule model. Every decision about the cutaway belongs to it. */
  val session: CutawayConfirmationSession = CutawayConfirmationSession(),
  /** The name of the footage that was placed. */
  val footageLabel: String = "Train footage",
  /** The range of the project the footage covers, as it is shown before the change is saved. */
  val destinationLabel: String = "0:06–0:12",
  /** The time the full presenter returns, as it is shown before the change is saved. */
  val presenterReturnLabel: String = "0:12",
  /** The operation of the save, when it runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the cutaway confirmation surface can offer. */
sealed interface CutawayConfirmationIntent {
  /** The person replays the join between the footage and the presenter. */
  data object ReplayJoin : CutawayConfirmationIntent

  /** The person opens the history of the project. */
  data object ViewHistory : CutawayConfirmationIntent

  /** The person undoes the cutaway. */
  data object Undo : CutawayConfirmationIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : CutawayConfirmationIntent
}

/**
 * Entry 111: confirm the cutaway.
 *
 * The placement, the layout and the narration policy are saved together, the receipt refers to
 * the actual source and destination ranges, and the project duration stays fixed.
 */
@Composable
fun CutawayConfirmationScreenContent(
  uiState: CutawayConfirmationUiState,
  onIntent: (CutawayConfirmationIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation ?: session.operation()

  val destination = session.destinationRange
  val destinationText = if (destination != null) formatRange(destination) else uiState.destinationLabel
  val returnText = if (destination != null) formatTime(destination.endUs) else uiState.presenterReturnLabel

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("cutaway_confirmation"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = destinationText + " · " + uiState.footageLabel,
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("cutaway_confirmation_range"),
    )
    Text(
      text = if (session.narrationPolicy == NarrationPolicy.UNCHANGED) {
        "Narration unchanged"
      } else {
        "Narration replaced by the footage"
      },
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("cutaway_confirmation_narration"),
    )
    Text(
      text = "Full presenter returns at " + returnText,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("cutaway_confirmation_presenter"),
    )

    StudioPrimaryAction(
      label = "Replay the join",
      onClick = { onIntent(CutawayConfirmationIntent.ReplayJoin) },
      testTag = "cutaway_confirmation_replay_join",
    )

    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = "View history",
        onClick = { onIntent(CutawayConfirmationIntent.ViewHistory) },
        testTag = "cutaway_confirmation_view_history",
      )
      // The operation record already offers Undo while its confirmation is on screen.
      if (record?.allows(OperationAction.UNDO) != true) {
        StudioTextAction(
          label = "Undo",
          onClick = { onIntent(CutawayConfirmationIntent.Undo) },
          testTag = "cutaway_confirmation_undo",
        )
      }
    }

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(CutawayConfirmationIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "cutaway_confirmation_operation",
      )
    }
  }
}

// ---- 112: fix a missing capability ------------------------------------------------------------

/** Everything the missing capability surface renders. */
data class MissingCapabilityUiState(
  /** The rule model. Every decision about the repair belongs to it. */
  val session: MissingCapabilitySession = MissingCapabilitySession(),
  /** The voice that is still active. */
  val workingVoiceLabel: String = "Ming",
  /** The operation of the activation, when it runs. */
  val operation: OperationRecord? = null,
)

/** Every decision the missing capability surface can offer. */
sealed interface MissingCapabilityIntent {
  /** The person retries the activation and returns to the action that asked for it. */
  data object RetryAndReturn : MissingCapabilityIntent

  /** The person opens the model list. */
  data object ReviewModels : MissingCapabilityIntent

  /** The person keeps the voice that already works. */
  data object KeepCurrentVoice : MissingCapabilityIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : MissingCapabilityIntent
}

/**
 * Entry 112: fix a missing capability.
 *
 * The capability is named in the context of the action that needed it, only the remedy that fits
 * it is offered, the working voice stays active, the draft stays saved and the person returns to
 * the requesting action by its ID. No accelerator is named and onboarding is not repeated.
 */
@Composable
fun MissingCapabilityScreenContent(
  uiState: MissingCapabilityUiState,
  onIntent: (MissingCapabilityIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val record = uiState.operation ?: session.operation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("missing_capability"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "The new voice needs " + session.capabilityLabel + ".",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("missing_capability_title"),
    )
    Text(
      text = uiState.workingVoiceLabel + " is still active.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("missing_capability_working_voice"),
    )
    Text(
      text = "Your draft is saved.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("missing_capability_draft"),
    )

    StudioPrimaryAction(
      label = "Retry and return",
      onClick = { onIntent(MissingCapabilityIntent.RetryAndReturn) },
      testTag = "missing_capability_retry_and_return",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = "Review models",
        onClick = { onIntent(MissingCapabilityIntent.ReviewModels) },
        testTag = "missing_capability_review_models",
      )
      StudioTextAction(
        label = "Keep current voice",
        onClick = { onIntent(MissingCapabilityIntent.KeepCurrentVoice) },
        testTag = "missing_capability_keep_current_voice",
      )
    }

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(MissingCapabilityIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "missing_capability_operation",
      )
    }
  }
}

// ---- shared -------------------------------------------------------------------------------------

/** The time of an instant, in the form the surfaces use: "0:06". */
private fun formatTime(us: Long): String {
  val totalSeconds = us / Timebase.US_PER_SECOND
  val minutes = totalSeconds / 60L
  val seconds = totalSeconds % 60L
  val secondsText = if (seconds < 10L) "0" + seconds.toString() else seconds.toString()
  return minutes.toString() + ":" + secondsText
}

/** A range, in the form the surfaces use: "0:06–0:12". */
private fun formatRange(range: TimeRange): String =
  formatTime(range.startUs) + "–" + formatTime(range.endUs)
