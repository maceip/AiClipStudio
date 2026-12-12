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
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/**
 * The recovery surfaces of entries 089, 090 and 091.
 *
 * Every surface here is stateless: it reads a session and sends intents. There is no chip, no
 * pill, no badge and no callout box. State is carried by typography, icons, opacity, inline
 * text, thin lines and direct actions.
 *
 * The platform work is not in this file. A permission is not requested here, a file is not
 * copied here, a face is not detected here and no model is loaded here: the screens turn these
 * intents into that work.
 */

// ---- 089: recover from a denial ------------------------------------------------------------------

/** Everything the permission recovery renders. */
data class PermissionRecoveryUiState(
  /** The rule model. Every decision about the permission belongs to it. */
  val session: PermissionRecoverySession = PermissionRecoverySession(),
  /** The clip the recovery belongs to. */
  val clipTitle: String = "",
  /** The operation of the import that is running, when the person chose a file. */
  val operation: OperationRecord? = null,
)

/** Every decision the permission recovery can offer. */
sealed interface PermissionRecoveryIntent {
  /** Asks Android for the permission again. */
  data object RequestPermission : PermissionRecoveryIntent

  /** Sends the person to the Android settings page of this app. */
  data object OpenSystemSettings : PermissionRecoveryIntent

  /** Opens the file route for this media kind. */
  data object ChooseFile : PermissionRecoveryIntent

  /** Cancels the recovery. The asset that was usable before stays in place. */
  data object Cancel : PermissionRecoveryIntent

  /** The person tapped the control again and the work may start. */
  data object TapToResume : PermissionRecoveryIntent

  /** An action of the operation presenter was chosen. */
  data class Operation(val action: OperationAction) : PermissionRecoveryIntent
}

/**
 * Entry 089: recover from a denial.
 *
 * The permission is rechecked when the screen comes back and the recorder is restored idle, so
 * nothing ever starts by itself. The person may change the permission in Android settings or
 * choose a file instead, and a WAV, the Photo Picker and the video picker are offered for the
 * three media kinds.
 */
@Composable
fun PermissionRecoveryScreenContent(
  uiState: PermissionRecoveryUiState,
  onIntent: (PermissionRecoveryIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val kind = session.kind
  val fileImport = session.fileImport
  val record = uiState.operation ?: fileImport?.operation()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("permission_recovery"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Allow access in Android settings or choose a file.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("permission_recovery_title"),
    )
    Text(
      text = permissionRecoveryReason(session),
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("permission_recovery_reason"),
    )

    if (session.priorAssetPath != null) {
      StudioDivider()
      Text(
        text = "Your ${kind.assetLabel.lowercase()} is still in place.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("permission_recovery_prior_asset"),
      )
    }

    if (fileImport != null) {
      Text(
        text = importStageLine(fileImport),
        style = StudioType.helper,
        color = if (fileImport.failed) colors.error else colors.muted,
        modifier = Modifier.testTag("permission_recovery_import_stage"),
      )
    }

    if (session.canOpenSystemSettings) {
      StudioPrimaryAction(
        label = "Allow access in Android settings",
        onClick = { onIntent(PermissionRecoveryIntent.OpenSystemSettings) },
        testTag = "permission_recovery_open_settings",
      )
    } else if (session.outcome == PermissionOutcome.DENIED) {
      StudioPrimaryAction(
        label = "Try again",
        onClick = { onIntent(PermissionRecoveryIntent.RequestPermission) },
        testTag = "permission_recovery_request_again",
      )
    }

    if (session.needsRecovery) {
      Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
        StudioTextAction(
          label = kind.pickerLabel,
          onClick = { onIntent(PermissionRecoveryIntent.ChooseFile) },
          testTag = "permission_recovery_choose_file",
        )
        StudioTextAction(
          label = "Cancel",
          onClick = { onIntent(PermissionRecoveryIntent.Cancel) },
          testTag = "permission_recovery_cancel",
        )
      }
    } else if (session.outcome == PermissionOutcome.GRANTED) {
      // The recorder is idle and waits for a new tap. It never starts on its own.
      Text(
        text = "Tap the record button again to continue.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("permission_recovery_new_tap_hint"),
      )
    }

    if (record != null) {
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(PermissionRecoveryIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "permission_recovery_operation",
      )
    }
  }
}

/** The sentence that names what happened, without naming a state in a chip. */
private fun permissionRecoveryReason(session: PermissionRecoverySession): String = when (session.outcome) {
  PermissionOutcome.NOT_REQUESTED ->
    "The ${session.kind.subject.lowercase()} was not opened yet."
  PermissionOutcome.GRANTED ->
    if (session.recheckedOnResume) {
      "Access is back. Nothing started on its own."
    } else {
      "Access was granted. Nothing started on its own."
    }
  PermissionOutcome.DENIED ->
    "Access to the ${session.kind.subject.lowercase()} was declined, so the ${session.kind.assetLabel.lowercase()} could not be captured."
  PermissionOutcome.PERMANENTLY_DENIED ->
    "Access to the ${session.kind.subject.lowercase()} was declined for good. Change it in Android settings, or choose a file instead."
}

/** The four stages of an import read as four different facts. */
private fun importStageLine(fileImport: ImportRecoverySession): String = when (fileImport.stage) {
  ImportStage.SELECTING -> "Choose a file for the ${fileImport.requestedBy.lowercase()}."
  ImportStage.SELECTED -> "File chosen."
  ImportStage.COPIED -> "File copied into Clip Studio storage."
  ImportStage.VERIFIED -> "File copied and verified."
  ImportStage.APPLIED -> "The ${fileImport.requestedBy.lowercase()} is back in place."
  ImportStage.CANCELLED -> "Import canceled. The original is kept."
  ImportStage.FAILED -> fileImport.failureReason ?: "The file could not be used. The original is kept."
}

// ---- 090: keep the saved face --------------------------------------------------------------------

/** Everything the face recovery renders. */
data class FaceRecoveryUiState(
  /** The rule model. Every decision about the enrollment belongs to it. */
  val session: FaceRecoverySession = FaceRecoverySession(),
  /** The clip the setup was started from. */
  val clipTitle: String = "",
)

/** Every decision the face recovery can offer. */
sealed interface FaceRecoveryIntent {
  /** The person tries another portrait. */
  data object PickAnother : FaceRecoveryIntent

  /** The person goes back to the clip the setup was started from. */
  data object ReturnToClip : FaceRecoveryIntent

  /** The person goes back to the clones screen, where the saved portrait lives. */
  data object ReturnToClones : FaceRecoveryIntent
}

/**
 * Entry 090: keep the saved face.
 *
 * The reason is named, the previous enrollment stays usable, and the person returns to the same
 * clip when the setup was requested in context.
 */
@Composable
fun FaceRecoveryScreenContent(
  uiState: FaceRecoveryUiState,
  onIntent: (FaceRecoveryIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("face_recovery"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = session.reason?.sentence.orEmpty(),
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("face_recovery_reason"),
    )
    Text(
      text = "Your previous portrait is safe.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("face_recovery_reassurance"),
    )

    if (session.previousPortraitLabel != null) {
      StudioDivider()
      Text(
        text = session.previousPortraitLabel,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("face_recovery_previous_portrait"),
      )
    }

    StudioPrimaryAction(
      label = "Pick another",
      onClick = { onIntent(FaceRecoveryIntent.PickAnother) },
      testTag = "face_recovery_pick_another",
    )

    StudioReturnAction(
      returnLabel = if (session.returnTarget == FaceReturnTarget.CLIP) {
        "Return to this clip"
      } else {
        "Return to Clones"
      },
      onReturn = {
        if (session.returnTarget == FaceReturnTarget.CLIP) {
          onIntent(FaceRecoveryIntent.ReturnToClip)
        } else {
          onIntent(FaceRecoveryIntent.ReturnToClones)
        }
      },
      testTag = "face_recovery_return",
    )
  }
}

// ---- 091: reconnect the source ------------------------------------------------------------------

/** Everything the missing source surface renders. */
data class MissingSourceUiState(
  /** The rule model. Every decision about the source belongs to it. */
  val session: MissingSourceSession = MissingSourceSession(),
  /** The clip the source belongs to. */
  val clipTitle: String = "",
  /** The name of the source that is gone, when it had one. */
  val missingSourceName: String? = null,
)

/** Every decision the missing source surface can offer. */
sealed interface MissingSourceIntent {
  /** The person opens the picker in place, to choose a replacement. */
  data object ChooseReplacement : MissingSourceIntent

  /** The person accepted the previewed replacement. */
  data object AcceptReplacement : MissingSourceIntent

  /** The person keeps editing. The missing-media state stays visible. */
  data object KeepEditing : MissingSourceIntent

  /** The person removes the source on purpose. */
  data object RemoveSource : MissingSourceIntent
}

/**
 * Entry 091: reconnect the source.
 *
 * The source trim is restored when the replacement can carry it. A replacement that cannot
 * carry it is previewed before any timing changes, and the missing-media state stays visible
 * until the clip is repaired or the source is removed on purpose.
 */
@Composable
fun MissingSourceScreenContent(
  uiState: MissingSourceUiState,
  onIntent: (MissingSourceIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("missing_source"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "The original ${uiState.missingSourceName ?: "train video"} is unavailable.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("missing_source_title"),
    )

    when (session.stage) {
      MissingSourceStage.MISSING -> {
        Text(
          text = "Choose a replacement in place. The clip keeps its voice and its sentences.",
          style = StudioType.body,
          color = colors.muted,
          modifier = Modifier.testTag("missing_source_body"),
        )
        StudioPrimaryAction(
          label = "Choose replacement",
          onClick = { onIntent(MissingSourceIntent.ChooseReplacement) },
          testTag = "missing_source_choose_replacement",
        )
        StudioTextAction(
          label = "Keep editing",
          onClick = { onIntent(MissingSourceIntent.KeepEditing) },
          testTag = "missing_source_keep_editing",
        )
      }
      MissingSourceStage.PICKING_REPLACEMENT -> {
        Text(
          text = "The replacement is being chosen. The clip still has no source.",
          style = StudioType.body,
          color = colors.muted,
          modifier = Modifier.testTag("missing_source_body"),
        )
      }
      MissingSourceStage.PREVIEWING_REPLACEMENT -> {
        Text(
          text = if (session.replacementCompatible) {
            "This replacement carries the original trim. The timing stays the same."
          } else {
            "This replacement is shorter than the original. Preview it before the timing changes."
          },
          style = StudioType.body,
          color = colors.muted,
          modifier = Modifier.testTag("missing_source_body"),
        )
        StudioPrimaryAction(
          label = "Use this replacement",
          onClick = { onIntent(MissingSourceIntent.AcceptReplacement) },
          testTag = "missing_source_accept_replacement",
        )
        StudioTextAction(
          label = "Keep editing",
          onClick = { onIntent(MissingSourceIntent.KeepEditing) },
          testTag = "missing_source_keep_editing",
        )
      }
      MissingSourceStage.REPAIRED -> {
        Text(
          text = if (session.trimRestored) {
            "The source is back and the original trim is restored."
          } else {
            "The source is back. The timing moved with the new source."
          },
          style = StudioType.body,
          color = colors.muted,
          modifier = Modifier.testTag("missing_source_body"),
        )
      }
      MissingSourceStage.REMOVED -> {
        Text(
          text = "The source was removed. The clip has no video until you choose one.",
          style = StudioType.body,
          color = colors.muted,
          modifier = Modifier.testTag("missing_source_body"),
        )
      }
    }

    if (session.failureReason != null) {
      Text(
        text = session.failureReason,
        style = StudioType.helper,
        color = colors.error,
        modifier = Modifier.testTag("missing_source_error"),
      )
    }
  }
}
