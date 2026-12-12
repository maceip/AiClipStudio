package com.clipstudio.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioDestructiveAction
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabs
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/**
 * Everything the export and return surface renders.
 *
 * The state is a pure function of the session: the screen never remembers anything of its own.
 * A file is only ever offered once it passed its checks, so nothing here can present an
 * unverified file as delivered.
 */
data class ExportReturnUiState(
  /** Which of the six entries is on screen. */
  val step: ExportStep = ExportStep.EXPORT,
  /** The rule model. Every decision in the session belongs to it. */
  val session: ExportSession = ExportSession(projectId = ""),
  /** The name of the clip being exported. */
  val clipTitle: String = "",
  /** The name a gallery copy gets, for example "Solar after dark.mp4". */
  val copyName: String = "",
  /** True while the verification report is open. */
  val reportOpen: Boolean = false,
  /** The request "Edit a copy" makes; the host decides which fork route it opens. */
  val forkRequest: ExportForkRequest? = null,
  /** The operation record of the work in flight. */
  val operation: OperationRecord? = null,
)

/** Every decision the export and return surface can offer. */
sealed interface ExportReturnIntent {
  /** Opens the sheet over the selected version. Nothing is queued by opening it. */
  data class OpenSheet(val config: ExportConfig) : ExportReturnIntent
  data class SetCaptions(val on: Boolean) : ExportReturnIntent
  data class SetGraphics(val on: Boolean) : ExportReturnIntent
  data class SetDisclosure(val on: Boolean) : ExportReturnIntent
  data class SetResolution(val resolution: ExportResolution) : ExportReturnIntent
  data class SetFrameRate(val frameRate: ExportFrameRate) : ExportReturnIntent
  data object StartExport : ExportReturnIntent
  data object VerifyOutput : ExportReturnIntent
  data object RetryExport : ExportReturnIntent
  data object CancelExport : ExportReturnIntent
  /** The device is low on space, so the output can be chosen again in a smaller size. */
  data object LowStorage : ExportReturnIntent
  /** The file write failed. The validated render is kept and only the write retries. */
  data class FileWriteFailed(
    val reason: String,
    val requiredBytes: Long? = null,
    val availableBytes: Long? = null,
  ) : ExportReturnIntent
  data object RetryFileWrite : ExportReturnIntent
  data object ChangeOutput : ExportReturnIntent
  data object ReturnToProject : ExportReturnIntent
  data object SaveToGallery : ExportReturnIntent
  data object WatchExport : ExportReturnIntent
  data object ShareExport : ExportReturnIntent
  data object EditACopy : ExportReturnIntent
  data object ShowReport : ExportReturnIntent
  data object HideReport : ExportReturnIntent
  data object ReturnToVideo : ExportReturnIntent
  data object DoneWatching : ExportReturnIntent
  data object OpenExistingCopy : ExportReturnIntent
  data object ConfirmDuplicateSave : ExportReturnIntent
  data object DeclineDuplicateSave : ExportReturnIntent
  data object DismissMessage : ExportReturnIntent
  data object Back : ExportReturnIntent
  data object BackToSpark : ExportReturnIntent
  data class Operation(val action: OperationAction) : ExportReturnIntent
}

/**
 * The export and return surface, entries 068 to 073.
 *
 * Every state reads the same [ExportSession] the tests exercise. There is no chip, no pill, no
 * badge and no callout box here: state is carried by typography, icons, opacity, underline tabs,
 * inline text, thin lines and direct actions.
 */
@Composable
fun ExportReturnScreenContent(
  uiState: ExportReturnUiState,
  onIntent: (ExportReturnIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  // The session owns the operation of the work in flight, so every step presents the same record.
  val state = uiState.copy(operation = uiState.operation ?: session.operation)
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
      .testTag("export_return_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
  ) {
    when (state.step) {
      ExportStep.EXPORT -> ExportDecisionContent(uiState = state, onIntent = onIntent)
      ExportStep.ENCODE -> EncodeStepState(state, onIntent)
      ExportStep.READY -> ReadyStepState(state, onIntent)
      ExportStep.SAVED -> SavedStepState(state, onIntent)
      ExportStep.SHARE -> ShareStepState(state, onIntent)
      ExportStep.WATCH -> WatchStepState(state, onIntent)
      ExportStep.STORAGE -> StorageStepState(state, onIntent)
    }

    // The storage step names the reason, the kept render and the retry itself, so a failed write
    // never adds a second failure line and a second Retry underneath them.
    val storageOwnsFailure =
      state.step == ExportStep.STORAGE && session.storage.phase == FileWritePhase.FAILED
    if (state.operation != null && !storageOwnsFailure) {
      // The encode step owns the primary Retry, so the record never offers a second one.
      val record = state.operation.let { record ->
        if (state.step == ExportStep.ENCODE && state.session.job?.phase == ExportJobPhase.FAILED) {
          record.copy(allowedActions = record.allowedActions - OperationAction.RETRY)
        } else {
          record
        }
      }
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(ExportReturnIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "export_operation",
      )
    }

    // A message without an operation record is shown here; a refusal never owns a record.
    if (session.message != null && session.operation == null) {
      Text(
        text = session.message,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_message"),
      )
    }
  }
}

// ---- 068: confirm the actual output -------------------------------------------------------------

/**
 * The decision surface of entry 068.
 *
 * It shows the composition and the real duration, and keeps captions, graphics and the
 * disclosure as three separate decisions. It is shared by the sheet and by the screen, so both
 * present exactly the same facts.
 */
@Composable
fun ExportDecisionContent(
  uiState: ExportReturnUiState,
  onIntent: (ExportReturnIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  val config = session.config
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Export Video",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_title"),
    )
    if (uiState.clipTitle.isNotBlank()) {
      Text(
        text = uiState.clipTitle,
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("export_clip_title"),
      )
    }
    Text(
      text = compositionLine(config, session.expectation),
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("export_composition"),
    )

    StudioUnderlineTabs(
      options = ExportResolution.entries,
      selectedOption = config.resolution,
      labelProvider = { resolution ->
        when (resolution) {
          ExportResolution.HD_1080_VERTICAL -> "9:16"
          ExportResolution.HD_1080_LANDSCAPE -> "16:9"
          ExportResolution.SQUARE_1080 -> "1:1"
        }
      },
      onSelect = { resolution -> onIntent(ExportReturnIntent.SetResolution(resolution)) },
      testTagPrefix = "export_resolution",
    )

    StudioUnderlineTabs(
      options = ExportFrameRate.entries,
      selectedOption = config.frameRate,
      labelProvider = { rate -> rate.label },
      onSelect = { rate -> onIntent(ExportReturnIntent.SetFrameRate(rate)) },
      testTagPrefix = "export_frame_rate",
    )

    // Captions, graphics and the disclosure stay three separate decisions.
    DecisionRow(
      name = "Captions",
      on = config.captions,
      changeLabel = "Change captions",
      onChange = { onIntent(ExportReturnIntent.SetCaptions(!config.captions)) },
      testTag = "export_captions",
    )
    DecisionRow(
      name = "Graphics",
      on = config.graphics,
      changeLabel = "Change graphics",
      onChange = { onIntent(ExportReturnIntent.SetGraphics(!config.graphics)) },
      testTag = "export_graphics",
    )
    DecisionRow(
      name = "Disclosure",
      on = config.disclosure,
      changeLabel = "Change disclosure",
      onChange = { onIntent(ExportReturnIntent.SetDisclosure(!config.disclosure)) },
      testTag = "export_disclosure",
    )

    StudioPrimaryAction(
      label = "Start export",
      onClick = { onIntent(ExportReturnIntent.StartExport) },
      testTag = "export_start",
    )

    StudioTextAction(
      label = "Back to editor",
      onClick = { onIntent(ExportReturnIntent.Back) },
      testTag = "export_back_to_editor",
    )
  }
}

/** One decision: its name, its state and the action that changes it. Never a chip. */
@Composable
private fun DecisionRow(
  name: String,
  on: Boolean,
  changeLabel: String,
  onChange: () -> Unit,
  testTag: String,
) {
  val colors = studioColors()
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .testTag(testTag),
    horizontalArrangement = Arrangement.spacedBy(StudioSpace.s12),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text = name, style = StudioType.body, color = colors.muted)
    Text(
      text = if (on) "on" else "off",
      style = StudioType.body,
      color = if (on) colors.ink else colors.muted,
      modifier = Modifier.testTag(testTag + "_state"),
    )
    StudioTextAction(
      label = changeLabel,
      onClick = onChange,
      testTag = testTag + "_change",
    )
  }
}

/** The composition of the output and the duration the project really measures. */
private fun compositionLine(config: ExportConfig, expectation: ExportExpectation?): String {
  val aspect = when (config.resolution) {
    ExportResolution.HD_1080_VERTICAL -> "9:16"
    ExportResolution.HD_1080_LANDSCAPE -> "16:9"
    ExportResolution.SQUARE_1080 -> "1:1"
  }
  val size = config.resolution.width.toString() + " × " + config.resolution.height.toString()
  val frames = config.frameRate.fps.toString() + " fps"
  val duration = expectation?.let { " · " + formatSeconds(it.durationUs / 1000L) }.orEmpty()
  return aspect + " · " + size + " · " + frames + duration
}

// ---- 069: create the MP4 -------------------------------------------------------------------------

/**
 * The export is being written.
 *
 * Success is never shown here: the encoder callback only starts the verification. A failed check
 * keeps the last working export, names the check that failed and offers the smallest retry.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EncodeStepState(state: ExportReturnUiState, onIntent: (ExportReturnIntent) -> Unit) {
  val colors = studioColors()
  val session = state.session
  val job = session.job
  val expectation = session.expectation

  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    Text(
      text = state.clipTitle.ifBlank { "Writing the video file" },
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_encode_title"),
    )
    // The shared operation presenter owns the verb, the phase sentence and the failure text, so
    // this step never repeats them.
    if (expectation != null) {
      Text(
        text = "Revision " + expectation.revision + " · " +
          formatSeconds(expectation.durationUs / 1000L) + " · " +
          expectation.cutBoundariesUs.size + " cuts",
        style = StudioType.time,
        color = colors.muted,
        modifier = Modifier.testTag("export_encode_target"),
      )
    }

    if (job != null && job.phase == ExportJobPhase.FAILED) {
      // The last working export survives a failure.
      session.lastWorkingExport?.let { working ->
        Text(
          text = "The previous export still works: " + working.path.substringAfterLast('/'),
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("export_encode_previous"),
        )
      }
      Text(
        text = "The smallest step that has to run again is to " +
          ExportSession.retryLabel(job.retryScope) + ".",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_retry_scope"),
      )
      StudioPrimaryAction(
        label = "Retry",
        onClick = { onIntent(ExportReturnIntent.RetryExport) },
        testTag = "export_retry",
      )
    } else {
      StudioPrimaryAction(
        label = "Verify output",
        onClick = { onIntent(ExportReturnIntent.VerifyOutput) },
        enabled = job?.candidate != null,
        unavailableReason = if (job?.candidate == null) "The encoder has not finished yet." else null,
        testTag = "export_verify",
      )
    }

    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
    ) {
      StudioTextAction(
        label = "Continue in background",
        onClick = { onIntent(ExportReturnIntent.Operation(OperationAction.LEAVE)) },
        testTag = "export_leave",
      )
      StudioTextAction(
        label = "Low storage",
        onClick = { onIntent(ExportReturnIntent.LowStorage) },
        testTag = "export_low_storage",
      )
      StudioDestructiveAction(
        label = "Cancel",
        onClick = { onIntent(ExportReturnIntent.CancelExport) },
        testTag = "export_cancel",
      )
    }
  }
}

// ---- 070: watch, save or share ------------------------------------------------------------------

/** The file passed its checks and may be watched, saved or shared. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadyStepState(state: ExportReturnUiState, onIntent: (ExportReturnIntent) -> Unit) {
  val colors = studioColors()
  val session = state.session
  val delivered = session.delivered

  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    Text(
      text = state.clipTitle.ifBlank { "Ready" },
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_ready_title"),
    )
    if (delivered != null) {
      Text(
        text = delivered.path.substringAfterLast('/'),
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("export_ready_file"),
      )
      Text(
        text = "Revision " + delivered.revision + " · " + session.durationLabel(),
        style = StudioType.time,
        color = colors.muted,
        modifier = Modifier.testTag("export_ready_revision"),
      )
      Text(
        text = "The file passed its checks.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_ready_verified"),
      )
    }

    if (state.reportOpen) {
      VerificationReportContent(delivered?.report ?: session.job?.report)
    }

    StudioPrimaryAction(
      label = "Save to gallery",
      onClick = { onIntent(ExportReturnIntent.SaveToGallery) },
      enabled = delivered != null,
      unavailableReason = if (delivered == null) "Nothing has passed its checks yet." else null,
      testTag = "export_save",
    )

    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
    ) {
      StudioTextAction(
        label = "Watch",
        onClick = { onIntent(ExportReturnIntent.WatchExport) },
        enabled = delivered != null,
        testTag = "export_watch",
      )
      StudioTextAction(
        label = "Share",
        onClick = { onIntent(ExportReturnIntent.ShareExport) },
        enabled = delivered != null,
        testTag = "export_share",
      )
      StudioTextAction(
        label = "Edit a copy",
        onClick = { onIntent(ExportReturnIntent.EditACopy) },
        testTag = "export_edit_copy",
      )
      StudioTextAction(
        label = if (state.reportOpen) "Hide report" else "See verification report",
        onClick = {
          onIntent(
            if (state.reportOpen) ExportReturnIntent.HideReport else ExportReturnIntent.ShowReport,
          )
        },
        testTag = "export_report",
      )
    }
  }
}

// ---- 071: know where it went ---------------------------------------------------------------------

/** The gallery write is reported only after it was finalized. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedStepState(state: ExportReturnUiState, onIntent: (ExportReturnIntent) -> Unit) {
  val colors = studioColors()
  val session = state.session
  val gallery = session.gallery

  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    Text(
      text = gallery.displayName ?: state.copyName.ifBlank { state.clipTitle },
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_saved_title"),
    )

    when (gallery.phase) {
      GalleryPhase.SAVING -> {
        Text(
          text = "Saving a copy…",
          style = StudioType.body,
          color = colors.muted,
          modifier = Modifier.testTag("export_saved_saving"),
        )
      }
      GalleryPhase.SAVED -> {
        Text(
          text = "Saved to your gallery.",
          style = StudioType.body,
          color = colors.ink,
          modifier = Modifier.testTag("export_saved_done"),
        )
      }
      GalleryPhase.FAILED -> {
        Text(
          text = gallery.failure ?: "The copy was not saved.",
          style = StudioType.body,
          color = colors.error,
          modifier = Modifier.testTag("export_saved_failed"),
        )
        Text(
          text = "The project is unchanged.",
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("export_saved_project_kept"),
        )
      }
      GalleryPhase.NONE -> {
        Text(
          text = "The copy was not saved.",
          style = StudioType.body,
          color = colors.muted,
          modifier = Modifier.testTag("export_saved_none"),
        )
      }
    }

    if (gallery.duplicatePending) {
      // A second tap opens the copy that is already saved, or asks before saving a duplicate.
      Text(
        text = "A copy is already saved.",
        style = StudioType.body,
        color = colors.ink,
        modifier = Modifier.testTag("export_duplicate_notice"),
      )
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
        verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
      ) {
        StudioTextAction(
          label = "Open the saved copy",
          onClick = { onIntent(ExportReturnIntent.OpenExistingCopy) },
          testTag = "export_open_existing",
        )
        StudioTextAction(
          label = "Save another copy",
          onClick = { onIntent(ExportReturnIntent.ConfirmDuplicateSave) },
          testTag = "export_confirm_duplicate",
        )
        StudioTextAction(
          label = "Not now",
          onClick = { onIntent(ExportReturnIntent.DeclineDuplicateSave) },
          testTag = "export_decline_duplicate",
        )
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Back to Spark",
        onClick = { onIntent(ExportReturnIntent.BackToSpark) },
        testTag = "export_back_to_spark",
      )
      StudioTextAction(
        label = "Share",
        onClick = { onIntent(ExportReturnIntent.ShareExport) },
        testTag = "export_saved_share",
      )
      StudioTextAction(
        label = "Watch",
        onClick = { onIntent(ExportReturnIntent.WatchExport) },
        testTag = "export_saved_watch",
      )
    }
  }
}

// ---- 072: hand off deliberately -------------------------------------------------------------------

/** The share sheet is open. Opening it never proves that a recipient received anything. */
@Composable
private fun ShareStepState(state: ExportReturnUiState, onIntent: (ExportReturnIntent) -> Unit) {
  val colors = studioColors()
  val session = state.session

  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    Text(
      text = session.share.fileName ?: state.copyName,
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_share_title"),
    )
    Text(
      text = "Your share sheet is open with a temporary read grant. Nothing is sent until you " +
        "choose an app.",
      style = StudioType.body,
      color = colors.muted,
      modifier = Modifier.testTag("export_share_notice"),
    )
    Text(
      text = "No recipient has received it.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("export_share_no_claim"),
    )

    StudioTextAction(
      label = "Return to video",
      onClick = { onIntent(ExportReturnIntent.ReturnToVideo) },
      testTag = "export_return_to_video",
    )
  }
}

// ---- 073: watch an existing file -----------------------------------------------------------------

/** Playback of the file that was exported. Back returns to the source with its position. */
@Composable
private fun WatchStepState(state: ExportReturnUiState, onIntent: (ExportReturnIntent) -> Unit) {
  val colors = studioColors()
  val session = state.session
  val watch = session.watch
  val durationUs = session.expectation?.durationUs ?: 0L

  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    Text(
      text = session.delivered?.path?.substringAfterLast('/') ?: state.copyName,
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_watch_title"),
    )
    Text(
      text = formatClock(watch.positionMs * Timebase.US_PER_MS) + " / " +
        formatClock(durationUs),
      style = StudioType.time,
      color = colors.muted,
      modifier = Modifier.testTag("export_watch_position"),
    )

    // The position of the playback is a thin line, never a labelled bar.
    val total = durationUs.coerceAtLeast(1L)
    val played = (watch.positionMs * Timebase.US_PER_MS).coerceIn(0L, total)
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(StudioSize.progress)
        .background(colors.divider)
        .testTag("export_watch_line"),
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth(played.toFloat() / total.toFloat())
          .fillMaxHeight()
          .background(colors.accent),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Done",
        onClick = { onIntent(ExportReturnIntent.DoneWatching) },
        testTag = "export_watch_done",
      )
      StudioTextAction(
        label = "Edit a copy",
        onClick = { onIntent(ExportReturnIntent.EditACopy) },
        testTag = "export_watch_edit_copy",
      )
    }
  }
}

// ---- 092: recover an interrupted export ----------------------------------------------------------

/**
 * The file could not be written, so the validated render is still here.
 *
 * The retry re-runs the write alone: nothing is generated again and no user file is removed to
 * make room. The output can also be chosen again, for example in a smaller size.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageStepState(state: ExportReturnUiState, onIntent: (ExportReturnIntent) -> Unit) {
  val colors = studioColors()
  val session = state.session
  val storage = session.storage

  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    Text(
      text = "The video could not be saved. Your project is safe.",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_storage_title"),
    )
    storage.reason?.let { reason ->
      Text(
        text = reason,
        style = StudioType.body,
        color = colors.error,
        modifier = Modifier.testTag("export_storage_reason"),
      )
    }
    // The validated render is named, so the person can see that nothing was lost.
    session.lastWorkingExport?.let { working ->
      Text(
        text = "The checked render is kept: " + working.path.substringAfterLast('/'),
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_storage_kept_render"),
      )
    }
    if (storage.requiredBytes != null && storage.availableBytes != null) {
      Text(
        text = "This file needs " + formatBytes(storage.requiredBytes) +
          " and " + formatBytes(storage.availableBytes) + " is free.",
        style = StudioType.time,
        color = colors.muted,
        modifier = Modifier.testTag("export_storage_space"),
      )
    }
    if (!storage.canRetryNow) {
      Text(
        text = "Free some space, then retry. Nothing of yours was removed.",
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_storage_wait"),
      )
    }

    StudioPrimaryAction(
      label = "Retry export",
      onClick = { onIntent(ExportReturnIntent.RetryFileWrite) },
      enabled = storage.canRetryNow,
      unavailableReason = if (storage.canRetryNow) null else "There is not enough space yet.",
      testTag = "export_storage_retry",
    )

    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s4),
    ) {
      StudioTextAction(
        label = "Change output",
        onClick = { onIntent(ExportReturnIntent.ChangeOutput) },
        testTag = "export_storage_change_output",
      )
      StudioTextAction(
        label = "Return to project",
        onClick = { onIntent(ExportReturnIntent.ReturnToProject) },
        testTag = "export_storage_return",
      )
    }
  }
}

/** A byte count in words, without inventing a precision the platform did not report. */
private fun formatBytes(bytes: Long): String {
  val megabytes = bytes / 1_048_576L
  return if (megabytes >= 1L) megabytes.toString() + " MB" else bytes.toString() + " bytes"
}

// ---- the verification report ----------------------------------------------------------------------

/**
 * The measured checks and the human judgments, kept apart.
 *
 * The measurements come from the file. The judgments are the ones only a person can make, so they
 * are never presented as passed.
 */
@Composable
private fun VerificationReportContent(report: VerificationReport?) {
  val colors = studioColors()
  if (report == null) {
    Text(
      text = "The file has not been checked yet.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("export_report_empty"),
    )
    return
  }
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s12)) {
    Text(
      text = "Verification report",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("export_report_title"),
    )

    Text(
      text = "Measured from the file",
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("export_report_measured_header"),
    )
    report.results.forEach { result ->
      Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s4)) {
        Text(
          text = checkLabel(result.check),
          style = StudioType.body,
          color = if (result.passed) colors.ink else colors.error,
          modifier = Modifier.testTag("export_report_check_" + result.check.name.lowercase()),
        )
        Text(
          text = result.detail,
          style = StudioType.helper,
          color = colors.muted,
        )
      }
    }

    StudioDivider()

    Text(
      text = "Yours to judge",
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("export_report_human_header"),
    )
    report.humanReview.forEach { item ->
      Text(
        text = item,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("export_report_human_" + item.lowercase().replace(' ', '_')),
      )
    }
  }
}

/** The readable name of a measured check. */
private fun checkLabel(check: VerificationCheck): String = when (check) {
  VerificationCheck.TRACKS -> "Tracks"
  VerificationCheck.DURATION -> "Duration"
  VerificationCheck.CUT_BOUNDARIES -> "Cut boundaries"
  VerificationCheck.FINAL_SPEECH -> "Final spoken words"
}

/** The measured duration of the export, when the project knows it. */
private fun ExportSession.durationLabel(): String =
  expectation?.let { formatSeconds(it.durationUs / 1000L) } ?: ""
