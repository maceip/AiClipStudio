package com.clipstudio.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabs
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/** Everything the picture and sound surface renders. */
data class PictureSoundUiState(
  val step: PictureSoundStep,
  val session: PictureSoundSession,
  val operation: OperationRecord? = null,
  val returnLabel: String? = null,
)

sealed interface PictureSoundIntent {
  data class OpenStep(val step: PictureSoundStep) : PictureSoundIntent
  data class SelectWords(val sentenceId: String, val start: Int, val end: Int) : PictureSoundIntent
  data object BeginImport : PictureSoundIntent
  data object ChooseVideo : PictureSoundIntent
  data object Record : PictureSoundIntent
  data object Generate : PictureSoundIntent
  data object ImportAndReturn : PictureSoundIntent
  data object Cancel : PictureSoundIntent
  data class ChooseSourceSeconds(val inUs: Long, val outUs: Long) : PictureSoundIntent
  data object PlaceInClip : PictureSoundIntent
  data object SnapToSpeech : PictureSoundIntent
  data object UseOval : PictureSoundIntent
  data object HidePresenter : PictureSoundIntent
  data class ChooseLayout(val layout: PresenterLayout) : PictureSoundIntent
  data class MovePresenter(val x: Float, val y: Float, val scale: Float) : PictureSoundIntent
  data object ResetPosition : PictureSoundIntent
  data class SetGain(val gain: Float) : PictureSoundIntent
  data object SaveCutaway : PictureSoundIntent
  data class ChooseTransition(val transition: TransitionKind) : PictureSoundIntent
  data object ReplayBothCuts : PictureSoundIntent
  data class ChooseOutfit(val outfitId: String, val scope: OutfitScope) : PictureSoundIntent
  data object ApplyOutfit : PictureSoundIntent
  data object CreateAlternateVersion : PictureSoundIntent
  data class WriteGraphic(val text: String, val secondLine: String) : PictureSoundIntent
  data class WriteTicker(val text: String) : PictureSoundIntent
  data object SetTiming : PictureSoundIntent
  data object KeepStyle : PictureSoundIntent
  data object LinkToShot : PictureSoundIntent
  data object KeepIndependent : PictureSoundIntent
  data class WriteCaption(val text: String) : PictureSoundIntent
  data object SaveCaption : PictureSoundIntent
  data class SetFraming(val framing: Framing) : PictureSoundIntent
  data object Apply : PictureSoundIntent
  data object CancelProposal : PictureSoundIntent
  data object Undo : PictureSoundIntent
  data object History : PictureSoundIntent
  data object NamedReturn : PictureSoundIntent
  /** Leaves the section and returns to the editor that opened it. */
  data object BackToEdit : PictureSoundIntent
  data class Operation(val action: OperationAction) : PictureSoundIntent
}

/**
 * The picture and sound surface, entries 036 to 061.
 *
 * The composition, the filmstrip and the playhead are shared by every state, and every state reads
 * the same [PictureSoundSession] the tests exercise.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PictureSoundScreenContent(
  uiState: PictureSoundUiState,
  onIntent: (PictureSoundIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  // The session owns the operation of the edit in flight, so every step presents the same record.
  val state = uiState.copy(operation = uiState.operation ?: session.operation)
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
      .testTag("picture_sound_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
  ) {
    Composition(session, state, "picture")

    when (uiState.step) {
      PictureSoundStep.VISUAL -> VisualState(state, onIntent)
      PictureSoundStep.SOURCE -> SourceState(state, onIntent)
      PictureSoundStep.IMPORT -> ImportState(state, onIntent)
      PictureSoundStep.CAPTURE -> CaptureState(state, onIntent)
      PictureSoundStep.GENERATE -> GenerateState(state, onIntent)
      PictureSoundStep.TRIM -> TrimState(state, onIntent)
      PictureSoundStep.PLACE -> PlaceState(state, onIntent)
      PictureSoundStep.SNAP -> SnapState(state, onIntent)
      PictureSoundStep.PRESENTER -> PresenterState(state, onIntent)
      PictureSoundStep.HIDE -> HideState(state, onIntent)
      PictureSoundStep.LAYOUTS -> LayoutsState(state, onIntent)
      PictureSoundStep.POSITION -> PositionState(state, onIntent)
      PictureSoundStep.MIX -> MixState(state, onIntent)
      PictureSoundStep.SOUND -> SoundState(state, onIntent)
      PictureSoundStep.TRANSITION -> TransitionState(state, onIntent)
      PictureSoundStep.REVIEWCUT -> ReviewCutState(state, onIntent)
      PictureSoundStep.OUTFIT -> OutfitState(state, onIntent)
      PictureSoundStep.SCOPE -> ScopeState(state, onIntent)
      PictureSoundStep.GRAPHIC -> GraphicState(state, onIntent)
      PictureSoundStep.STYLE -> StyleState(state, onIntent)
      PictureSoundStep.TICKER -> TickerState(state, onIntent)
      PictureSoundStep.GTIME -> GTimeState(state, onIntent)
      PictureSoundStep.LINKED -> LinkedState(state, onIntent)
      PictureSoundStep.CAPTIONS -> CaptionsState(state, onIntent)
      PictureSoundStep.CAPTIONTEXT -> CaptionTextState(state, onIntent)
      PictureSoundStep.FRAME -> FrameState(state, onIntent)
    }

    // A confirmation belongs to the operation record, which also offers Undo. Refusals have no
    // record, so they are shown here.
    if (session.message != null && session.operation == null) {
      Text(
        text = session.message,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("picture_message"),
      )
    }

    // After persistence the creator can undo the last edit or read the history of this project.
    if (session.ledger.transactions.isNotEmpty()) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      ) {
        // The operation record already offers Undo while its confirmation is on screen.
        if (session.operation?.allowedActions?.contains(OperationAction.UNDO) != true) {
          StudioTextAction(
            label = "Undo",
            onClick = { onIntent(PictureSoundIntent.Undo) },
            testTag = "picture_undo",
          )
        }
        StudioTextAction(
          label = if (session.historyOpen) "Close history" else "History",
          onClick = { onIntent(PictureSoundIntent.History) },
          testTag = "picture_history",
        )
      }
    }

    if (session.historyOpen) {
      session.ledger.transactions.reversed().forEach { transaction ->
        val receipt = session.ledger.receiptFor(transaction.requestId)
        Text(
          text = "Revision " + transaction.revision + " · " + (receipt?.operation ?: "edit") +
            " · " + transaction.actor.name.lowercase(),
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier.testTag("picture_history_" + transaction.id),
        )
      }
    }

    if (state.returnLabel != null) {
      StudioReturnAction(
        returnLabel = state.returnLabel,
        onReturn = { onIntent(PictureSoundIntent.NamedReturn) },
        testTag = "picture_return",
      )
    }
  }
}

// ---- shared -------------------------------------------------------------------------------------

/** The composition and the filmstrip, on the one playhead. */
@Composable
private fun Composition(session: PictureSoundSession, uiState: PictureSoundUiState, tag: String) {
  val colors = studioColors()
  val caption = session.state.captionOf(session.selection?.sentenceId ?: "sentence-3")
  StudioPreviewFrame(
    caption = caption,
    secondary = formatClock(session.playheadUs) + " / " + formatClock(session.durationUs),
    height = 220.dp,
    testTag = tag + "_preview",
  )

  // Every sentence occupies the width its measured audio occupies, and a cutaway is drawn over
  // the narration it covers. Nothing here is derived from text length.
  val total = session.durationUs.coerceAtLeast(1L)
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(StudioSize.minTarget)
      .background(colors.surface)
      .border(StudioSize.hairline, colors.divider)
      .testTag(tag + "_filmstrip"),
  ) {
    Row(modifier = Modifier.fillMaxSize()) {
      session.state.speech.forEach { segment ->
        val weight = (segment.durationUs.toFloat() / total.toFloat()).coerceAtLeast(0.01f)
        Box(
          modifier = Modifier
            .weight(weight)
            .fillMaxHeight()
            .padding(horizontal = StudioSize.hairline)
            .background(colors.divider),
        )
      }
    }
    // A cutaway is drawn over the narration it covers, at its real position.
    session.state.shots.forEach { shot ->
      val start = (shot.destination.startUs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
      val width = (shot.destination.durationUs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
      val rest = (1f - start - width).coerceAtLeast(0f)
      Row(modifier = Modifier.fillMaxSize()) {
        if (start > 0f) Box(modifier = Modifier.weight(start).fillMaxHeight())
        Box(
          modifier = Modifier
            .weight(width.coerceAtLeast(0.001f))
            .fillMaxHeight()
            .background(colors.accent.copy(alpha = 0.20f))
            .testTag(tag + "_shot_" + shot.id),
        )
        if (rest > 0f) Box(modifier = Modifier.weight(rest).fillMaxHeight())
      }
    }
    // A graphic is drawn as a thin line at its own times, so a headline that crosses a cut is visible.
    session.state.graphics.forEach { graphic ->
      val start = (graphic.range.startUs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
      val width = (graphic.range.durationUs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
      val rest = (1f - start - width).coerceAtLeast(0f)
      Row(modifier = Modifier.fillMaxSize()) {
        if (start > 0f) Box(modifier = Modifier.weight(start).fillMaxHeight())
        Box(
          modifier = Modifier
            .weight(width.coerceAtLeast(0.001f))
            .fillMaxHeight()
            .padding(vertical = StudioSpace.s16)
            .background(colors.accent)
            .testTag(tag + "_graphic_" + graphic.id),
        )
        if (rest > 0f) Box(modifier = Modifier.weight(rest).fillMaxHeight())
      }
    }
    Box(
      modifier = Modifier
        .fillMaxWidth((session.playheadUs.toFloat() / total.toFloat()).coerceIn(0f, 1f))
        .fillMaxHeight()
        .background(colors.accent.copy(alpha = 0.12f)),
    )
  }

  val measured = session.selectedRange()
  if (measured != null) {
    Text(
      text = formatClock(measured.range.startUs) + " to " + formatClock(measured.range.endUs) +
        " · " + measured.source.name.lowercase().replace('_', ' '),
      style = StudioType.time,
      color = colors.muted,
      modifier = Modifier.testTag(tag + "_range"),
    )
  }
  if (!session.alignmentAvailable) {
    Text(
      text = "Word timings are unavailable, so the sentence boundary is used.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag(tag + "_no_alignment"),
    )
  }
}

/** The preview of a change, before anything is written. */
@Composable
private fun PreviewFacts(uiState: PictureSoundUiState, tag: String) {
  val colors = studioColors()
  val preview = uiState.session.preview ?: return
  Column(
    modifier = Modifier.fillMaxWidth().testTag(tag + "_preview_facts"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
  ) {
    Text(
      text = "Range " + formatClock(preview.measuredRange?.range?.startUs ?: 0L) + " to " +
        formatClock(preview.measuredRange?.range?.endUs ?: 0L),
      style = StudioType.script,
      color = colors.ink,
    )
    Text(
      text = "Time change " + formatSeconds(preview.timeDeltaUs / 1_000L),
      style = StudioType.time,
      color = colors.muted,
    )
    Text(
      text = "Affects " + preview.affectedIds.joinToString(", "),
      style = StudioType.helper,
      color = colors.muted,
    )
    Text(
      text = "Preserved " + preview.preservedIds.joinToString(", "),
      style = StudioType.helper,
      color = colors.muted,
    )
    preview.changedFacts.forEach { fact ->
      Text(text = fact, style = StudioType.helper, color = colors.ink)
    }
  }
}

@Composable
private fun OperationLine(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit, tag: String) {
  StudioOperationPresenter(
    record = uiState.operation ?: uiState.session.operation,
    onAction = { onIntent(PictureSoundIntent.Operation(it)) },
    placement = OperationPlacement.BELOW_ACTION,
    testTag = tag + "_operation",
  )
}

// ---- 036 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisualState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  Text(
    text = session.state.captionOf(session.selection?.sentenceId ?: "sentence-3"),
    style = StudioType.transcript,
    color = colors.ink,
    modifier = Modifier.testTag("visual_sentence"),
  )
  Text(
    text = "The base presenter and narration continue underneath.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("visual_base_continues"),
  )

  StudioPrimaryAction(
    label = "Add B-roll",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SOURCE)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "visual_add_broll",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Edit presenter", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.PRESENTER)) }, testTag = "visual_presenter")
    StudioTextAction("Add graphic", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.GRAPHIC)) }, testTag = "visual_graphic")
    StudioTextAction("Change outfit", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.OUTFIT)) }, testTag = "visual_outfit")
    StudioTextAction("Back to edit", { onIntent(PictureSoundIntent.BackToEdit) }, testTag = "visual_back")
    StudioTextAction("Describe a change", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SOURCE)) }, testTag = "visual_describe")
  }
}

// ---- 037 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  Text(
    text = "A train passing solar panels at sunset",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("source_suggestion"),
  )
  Text(
    text = "Previews are muted. The selection is kept while a picker or camera is open.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("source_muted_preview"),
  )

  StudioPrimaryAction(
    label = "Choose video",
    onClick = { onIntent(PictureSoundIntent.ChooseVideo) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "source_choose_video",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Generate footage", { onIntent(PictureSoundIntent.Generate) }, testTag = "source_generate")
    StudioTextAction("Record footage", { onIntent(PictureSoundIntent.Record) }, testTag = "source_record")
    StudioTextAction("Use suggested shot", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.TRIM)) }, testTag = "source_suggested")
  }
}

// ---- 038 ----------------------------------------------------------------------------------------

@Composable
private fun ImportState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val import = uiState.session.import

  Text(
    text = (import.displayName ?: "train.mov") + " · 45 seconds",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("import_file"),
  )
  Text(
    text = when (import.phase) {
      ImportPhase.PICKER_OPEN -> "Choose a video in Android's picker."
      ImportPhase.COPYING -> "Copying the file. You can leave; the copy resumes."
      ImportPhase.VERIFYING -> "Checking that the video decodes."
      ImportPhase.SAVED -> "File saved. Importing alone never inserts a shot."
      ImportPhase.FAILED -> import.failure ?: "The file could not be imported."
      ImportPhase.CANCELED -> "Import canceled. The previous video is kept."
      ImportPhase.IDLE -> "Choose a video."
    },
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("import_phase"),
  )

  OperationLine(uiState, onIntent, "import")

  StudioPrimaryAction(
    label = "Import and return",
    onClick = { onIntent(PictureSoundIntent.ImportAndReturn) },
    operation = uiState.operation,
    unavailableReason = if (import.phase == ImportPhase.SAVED) null else "The file is not saved yet.",
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "import_and_return",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("File unavailable", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SOURCE)) }, testTag = "import_unavailable")
    StudioTextAction("Cancel", { onIntent(PictureSoundIntent.Cancel) }, testTag = "import_cancel")
  }
}

// ---- 039 ----------------------------------------------------------------------------------------

@Composable
private fun CaptureState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  Text(
    text = "Frame the train and tap record.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("capture_prompt"),
  )
  Text(
    text = "Back releases the camera. An unsaved recording is never discarded without asking.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("capture_release"),
  )
  StudioPrimaryAction(
    label = "Use recording",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.TRIM)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "capture_use",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Retake", { onIntent(PictureSoundIntent.Record) }, testTag = "capture_retake")
    StudioTextAction("Cancel", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SOURCE)) }, testTag = "capture_cancel")
  }
}

// ---- 040 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenerateState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  Text(
    text = "A silver train passing a solar farm at sunset.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("generate_prompt"),
  )
  session.generatedCandidates.forEach { candidate ->
    Text(
      text = candidate.prompt,
      style = StudioType.script,
      color = colors.muted,
      modifier = Modifier.testTag("generate_candidate_" + candidate.id),
    )
  }
  Text(
    text = "Every candidate is kept. Preview before inserting.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("generate_keep"),
  )

  if (session.generationAvailable) {
    StudioPrimaryAction(
      label = "Use this result",
      onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.TRIM)) },
      operation = uiState.operation,
      onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
      testTag = "generate_use",
    )
  } else {
    // A device that cannot generate footage offers the real alternatives instead of a dead action.
    StudioPrimaryAction(
      label = "Record footage",
      onClick = { onIntent(PictureSoundIntent.Record) },
      operation = uiState.operation,
      onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
      testTag = "generate_record",
    )
    StudioTextAction("Choose video", { onIntent(PictureSoundIntent.ChooseVideo) }, testTag = "generate_choose_video")
  }
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    if (session.generationAvailable) {
      StudioTextAction("Try another", { onIntent(PictureSoundIntent.Generate) }, testTag = "generate_another")
    }
    StudioTextAction("Cancel", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SOURCE)) }, testTag = "generate_cancel")
  }
}

// ---- 041 ----------------------------------------------------------------------------------------

@Composable
private fun TrimState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val trim = session.sourceTrim

  Text(
    text = if (trim == null) {
      "Use 0:23–0:29 of the 0:45 recording."
    } else {
      "Use " + formatClock(trim.startUs) + "–" + formatClock(trim.endUs) + " of the 0:45 recording."
    },
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("trim_range"),
  )
  Text(
    text = "This selects which frames to use. The project timeline does not change yet.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("trim_not_yet"),
  )

  // The source seconds are set here. Without a saved video there is nothing to trim.
  val asset = session.state.asset(session.import.assetId.orEmpty())
  val durationUs = asset?.durationUs ?: 0L
  val inUs = trim?.startUs ?: 23_000_000L
  val outUs = trim?.endUs ?: 29_000_000L
  val second = 1_000_000L

  if (asset == null) {
    Text(
      text = "Choose a video first.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("trim_needs_video"),
    )
  } else {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "In " + formatClock(inUs),
        style = StudioType.time,
        color = colors.ink,
        modifier = Modifier.testTag("trim_in_value"),
      )
      StudioTextAction(
        label = "Earlier",
        onClick = { onIntent(PictureSoundIntent.ChooseSourceSeconds((inUs - second).coerceAtLeast(0L), outUs)) },
        enabled = inUs - second >= 0L,
        testTag = "trim_in_earlier",
      )
      StudioTextAction(
        label = "Later",
        onClick = { onIntent(PictureSoundIntent.ChooseSourceSeconds(inUs + second, outUs)) },
        enabled = inUs + second < outUs,
        testTag = "trim_in_later",
      )
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "Out " + formatClock(outUs),
        style = StudioType.time,
        color = colors.ink,
        modifier = Modifier.testTag("trim_out_value"),
      )
      StudioTextAction(
        label = "Earlier",
        onClick = { onIntent(PictureSoundIntent.ChooseSourceSeconds(inUs, outUs - second)) },
        enabled = outUs - second > inUs,
        testTag = "trim_out_earlier",
      )
      StudioTextAction(
        label = "Later",
        onClick = { onIntent(PictureSoundIntent.ChooseSourceSeconds(inUs, (outUs + second).coerceAtMost(durationUs))) },
        enabled = outUs + second <= durationUs,
        testTag = "trim_out_later",
      )
    }
  }

  StudioPrimaryAction(
    label = "Place in clip",
    onClick = { onIntent(PictureSoundIntent.PlaceInClip) },
    operation = uiState.operation,
    unavailableReason = when {
      asset == null -> "Choose a video first."
      trim == null -> "Choose the source seconds first."
      else -> null
    },
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "trim_place",
  )
  StudioTextAction("Different video", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SOURCE)) }, testTag = "trim_different")
}

// ---- 042 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val shot = session.shot()

  Text(
    text = if (shot == null) {
      "Cut in 0:06 · Back to you 0:12"
    } else {
      "Cut in " + formatClock(shot.destination.startUs) + " · Back to you " + formatClock(shot.destination.endUs)
    },
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("place_cut"),
  )
  Text(
    text = "The upper track covers the narration it sits over. A short source asks for a trim instead of freezing.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("place_short_source"),
  )

  PreviewFacts(uiState, "place")
  OperationLine(uiState, onIntent, "place")

  StudioPrimaryAction(
    label = if (session.preview != null) "Apply" else "Choose presenter",
    onClick = {
      if (session.preview != null) {
        onIntent(PictureSoundIntent.Apply)
      } else {
        onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.PRESENTER))
      }
    },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "place_primary",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Snap to speech", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SNAP)) }, testTag = "place_snap")
    StudioTextAction("Replace footage", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SOURCE)) }, testTag = "place_replace")
    if (session.preview != null) {
      StudioTextAction("Cancel", { onIntent(PictureSoundIntent.CancelProposal) }, testTag = "place_cancel")
    }
  }
}

// ---- 043 ----------------------------------------------------------------------------------------

@Composable
private fun SnapState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val measured = uiState.session.selectedRange()

  Text(
    text = "From “At noon” to just before “At sunset”",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("snap_phrase"),
  )
  Text(
    text = if (measured == null) {
      "Select the words first."
    } else {
      "Boundaries " + formatClock(measured.range.startUs) + " and " + formatClock(measured.range.endUs) +
        " · " + measured.source.name.lowercase().replace('_', ' ')
    },
    style = StudioType.time,
    color = colors.muted,
    modifier = Modifier.testTag("snap_boundaries"),
  )
  Text(
    text = "Snapping moves the picture cut only. Splitting video and deleting speech stay separate.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("snap_picture_only"),
  )

  StudioPrimaryAction(
    label = "Use these boundaries",
    onClick = { onIntent(PictureSoundIntent.SnapToSpeech) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "snap_use",
  )
  StudioTextAction("Adjust by hand", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.PLACE)) }, testTag = "snap_manual")
}

// ---- 044 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresenterState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  Text(
    text = "Show my face over the train.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("presenter_request"),
  )
  Text(
    text = "Outside the cutaway the presenter fills the frame. Voice stays audible in every layout.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("presenter_voice"),
  )

  StudioPrimaryAction(
    label = "Use oval",
    onClick = { onIntent(PictureSoundIntent.UseOval) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "presenter_use_oval",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Hide presenter", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.HIDE)) }, testTag = "presenter_hide")
    StudioTextAction("Other layouts", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.LAYOUTS)) }, testTag = "presenter_layouts")
    StudioTextAction("Reposition", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.POSITION)) }, testTag = "presenter_reposition")
  }
  if (session.shot()?.layout == PresenterLayout.OVAL) {
    Text(
      text = "Oval is in use for this shot.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("presenter_current"),
    )
  }
}

// ---- 045 ----------------------------------------------------------------------------------------

@Composable
private fun HideState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  Text(
    text = "Your voice continues over the footage.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("hide_voice"),
  )
  Text(
    text = "Only the image is hidden. At 0:12 the uninterrupted presenter track returns on its own.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("hide_return"),
  )
  StudioPrimaryAction(
    label = "Use full footage",
    onClick = { onIntent(PictureSoundIntent.HidePresenter) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "hide_use",
  )
  StudioTextAction("Show me again", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.PRESENTER)) }, testTag = "hide_show_again")
}

// ---- 046 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayoutsState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val offered = buildList {
    add(PresenterLayout.OVAL)
    if (session.segmentationAvailable) add(PresenterLayout.CUTOUT)
    add(PresenterLayout.SIDE_BY_SIDE)
  }

  StudioUnderlineTabs(
    options = offered,
    selectedOption = session.shot()?.layout ?: PresenterLayout.OVAL,
    labelProvider = { layout ->
      when (layout) {
        PresenterLayout.OVAL -> "Circle"
        PresenterLayout.CUTOUT -> "Cutout"
        PresenterLayout.SIDE_BY_SIDE -> "Side by side"
        PresenterLayout.HIDDEN -> "Full footage"
      }
    },
    onSelect = { onIntent(PictureSoundIntent.ChooseLayout(it)) },
    testTagPrefix = "layouts_tab",
  )
  Text(
    text = if (session.segmentationAvailable) {
      "Each composition is previewed with the selected media."
    } else {
      "Cutout needs background removal, which this device does not have."
    },
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("layouts_availability"),
  )

  StudioPrimaryAction(
    label = "Keep oval",
    onClick = { onIntent(PictureSoundIntent.ChooseLayout(PresenterLayout.OVAL)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "layouts_keep_oval",
  )
  StudioTextAction("Adjust position", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.POSITION)) }, testTag = "layouts_position")
}

// ---- 047 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PositionState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val position = uiState.session.shot()?.position ?: PresenterPosition()

  Text(
    text = "Drag to move. Pinch to resize.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("position_prompt"),
  )
  Text(
    text = "Position " + position.xFraction.toString() + " · " + position.yFraction.toString() +
      " · size " + position.scale.toString(),
    style = StudioType.time,
    color = colors.muted,
    modifier = Modifier.testTag("position_values"),
  )
  Text(
    text = if (position.keepsFaceClear) {
      "The face stays clear of captions and the lower third."
    } else {
      "This position overlaps the caption band. Move it up."
    },
    style = StudioType.helper,
    color = if (position.keepsFaceClear) colors.muted else colors.warning,
    modifier = Modifier.testTag("position_clear"),
  )

  StudioPrimaryAction(
    label = "Apply to this shot",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.MIX)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "position_apply",
  )
  // Accessible alternatives to the gesture reach the same result.
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Move up", { onIntent(PictureSoundIntent.MovePresenter(position.xFraction, position.yFraction - 0.1f, position.scale)) }, testTag = "position_up")
    StudioTextAction("Move down", { onIntent(PictureSoundIntent.MovePresenter(position.xFraction, position.yFraction + 0.1f, position.scale)) }, testTag = "position_down")
    StudioTextAction("Larger", { onIntent(PictureSoundIntent.MovePresenter(position.xFraction, position.yFraction, position.scale + 0.05f)) }, testTag = "position_larger")
    StudioTextAction("Smaller", { onIntent(PictureSoundIntent.MovePresenter(position.xFraction, position.yFraction, position.scale - 0.05f)) }, testTag = "position_smaller")
    StudioTextAction("Reset", { onIntent(PictureSoundIntent.ResetPosition) }, testTag = "position_reset")
  }
}

// ---- 048 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MixState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val shot = uiState.session.shot()
  val gain = shot?.sourceAudioGain ?: 0f

  Text(
    text = "Voice 100% / Train sound " + (gain * 100).toInt() + "% / Straight cut",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("mix_levels"),
  )
  Text(
    text = "Source audio starts muted and the spoken audio is preserved. Entry and exit are previewed at their real positions.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("mix_muted_default"),
  )

  StudioPrimaryAction(
    label = "Save cutaway",
    onClick = { onIntent(PictureSoundIntent.SaveCutaway) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "mix_save",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Adjust sound", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SOUND)) }, testTag = "mix_sound")
    StudioTextAction("Change transition", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.TRANSITION)) }, testTag = "mix_transition")
  }
}

// ---- 049 ----------------------------------------------------------------------------------------

@Composable
private fun SoundState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val gain = uiState.session.shot()?.sourceAudioGain ?: 0f

  Text(
    text = "Voice 100% / Train sound " + (gain * 100).toInt() + "%",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("sound_levels"),
  )
  Text(
    text = "Audition the sound under the speech. The footage never replaces the narration.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("sound_under_speech"),
  )

  StudioPrimaryAction(
    label = "Keep mix",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.MIX)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "sound_keep",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Train sound 12%", { onIntent(PictureSoundIntent.SetGain(0.12f)) }, testTag = "sound_twelve")
    StudioTextAction("Mute footage", { onIntent(PictureSoundIntent.SetGain(0f)) }, testTag = "sound_mute")
  }
}

// ---- 050 ----------------------------------------------------------------------------------------

@Composable
private fun TransitionState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val transition = uiState.session.shot()?.transition ?: TransitionKind.STRAIGHT_CUT
  val options = listOf(TransitionKind.STRAIGHT_CUT, TransitionKind.DISSOLVE, TransitionKind.SLIDE)

  StudioUnderlineTabs(
    options = options,
    selectedOption = transition,
    labelProvider = { kind ->
      when (kind) {
        TransitionKind.STRAIGHT_CUT -> "Straight cut"
        TransitionKind.DISSOLVE -> "Dissolve"
        TransitionKind.SLIDE -> "Slide"
      }
    },
    onSelect = { onIntent(PictureSoundIntent.ChooseTransition(it)) },
    testTagPrefix = "transition_tab",
  )
  // A straight cut has zero duration, so only the joins that need one show a duration.
  if (transition.durationUs > 0L) {
    Text(
      text = "Join length " + formatSeconds(transition.durationUs / 1_000L),
      style = StudioType.time,
      color = colors.muted,
      modifier = Modifier.testTag("transition_duration"),
    )
  }
  Text(
    text = "The join loops. Spoken time stays fixed.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("transition_spoken_fixed"),
  )

  StudioPrimaryAction(
    label = "Keep straight cut",
    onClick = { onIntent(PictureSoundIntent.ChooseTransition(TransitionKind.STRAIGHT_CUT)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "transition_keep",
  )
  StudioTextAction("Back to sound", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.MIX)) }, testTag = "transition_back")
}

// ---- 051 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewCutState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val shot = session.shot()

  Text(
    text = formatClock(shot?.destination?.endUs ?: 12_000_000L) + " · Back to Maya",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("reviewcut_return"),
  )
  Text(
    text = "At six seconds the train appears. At twelve seconds Maya fills the frame again and the oval is gone.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("reviewcut_oval_gone"),
  )
  Text(
    text = "Narration is continuous across both cuts.",
    style = StudioType.helper,
    color = colors.ink,
    modifier = Modifier.testTag("reviewcut_audio"),
  )

  StudioPrimaryAction(
    label = "Add headline",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.GRAPHIC)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "reviewcut_headline",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Replay from 0:05", { onIntent(PictureSoundIntent.ReplayBothCuts) }, testTag = "reviewcut_replay")
    StudioTextAction("Edit video", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.VISUAL)) }, testTag = "reviewcut_edit")
  }
}

// ---- 052 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutfitState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  Text(
    text = "A rust canvas jacket",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("outfit_name"),
  )
  Text(
    text = "Identity and audio are preserved. The existing version stays until the new one is accepted.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("outfit_preserve"),
  )

  StudioPrimaryAction(
    label = "Apply to this shot",
    onClick = { onIntent(PictureSoundIntent.ChooseOutfit("rust-canvas", OutfitScope.THIS_SHOT)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "outfit_apply_shot",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Apply to all presenter shots", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.SCOPE)) }, testTag = "outfit_all")
    StudioTextAction("Cancel", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.VISUAL)) }, testTag = "outfit_cancel")
  }
  if (session.outfitId != null) {
    Text(
      text = "Candidate chosen. Nothing is applied until you confirm.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("outfit_candidate"),
    )
  }
}

// ---- 053 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScopeState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  Text(
    text = "This will change every shot where Maya appears.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("scope_statement"),
  )
  session.shotsAffectedByOutfit().forEach { id ->
    Text(
      text = "Affected: " + id,
      style = StudioType.script,
      color = colors.muted,
      modifier = Modifier.testTag("scope_affected_" + id),
    )
  }
  Text(
    text = "The current version is preserved and the saved global creator is never changed from the project.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("scope_preserve"),
  )

  StudioPrimaryAction(
    label = "Create alternate version",
    onClick = { onIntent(PictureSoundIntent.CreateAlternateVersion) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "scope_alternate",
  )
  StudioTextAction("Only this shot", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.VISUAL)) }, testTag = "scope_only_this")
}

// ---- 054 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GraphicState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  StudioField(
    value = session.draftGraphicText,
    onValueChange = { onIntent(PictureSoundIntent.WriteGraphic(it, session.draftGraphicSecondLine)) },
    placeholder = "Solar after dark",
    testTag = "graphic_headline",
    textStyle = StudioType.script,
  )
  StudioField(
    value = session.draftGraphicSecondLine,
    onValueChange = { onIntent(PictureSoundIntent.WriteGraphic(session.draftGraphicText, it)) },
    placeholder = "Maya Chen · Transit",
    testTag = "graphic_second_line",
  )
  Text(
    text = "The graphic is independent of the captions and of the spoken transcript.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("graphic_independent"),
  )

  StudioPrimaryAction(
    label = "Set timing",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.GTIME)) },
    operation = uiState.operation,
    unavailableReason = if (session.draftGraphicText.isBlank()) "Write the headline first." else null,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "graphic_set_timing",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Change style", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.STYLE)) }, testTag = "graphic_style")
    StudioTextAction("Ticker or logo", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.TICKER)) }, testTag = "graphic_ticker")
  }
}

// ---- 055 ----------------------------------------------------------------------------------------

@Composable
private fun StyleState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val style = uiState.session.state.graphic("graphic-lower-third")?.style ?: GraphicStyle()

  Text(
    text = (if (style.alignment == GraphicAlignment.LEFT) "Left aligned" else "Centered") +
      " / " + (if (style.highContrast) "White text" else "Soft text") +
      " / " + (if (style.rule) "Chartreuse rule" else "No rule"),
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("style_summary"),
  )
  Text(
    text = "Size " + style.sizeSp + " sp. Test over both the presenter and the train, and keep the speaker's mouth visible.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("style_mouth"),
  )

  StudioPrimaryAction(
    label = "Keep style",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.GRAPHIC)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "style_keep",
  )
  StudioTextAction("Reset", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.GRAPHIC)) }, testTag = "style_reset")
}

// ---- 056 ----------------------------------------------------------------------------------------

@Composable
private fun TickerState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  StudioField(
    value = session.draftTickerText,
    onValueChange = { onIntent(PictureSoundIntent.WriteTicker(it)) },
    placeholder = "Evening service · Solar storage",
    testTag = "ticker_text",
  )
  Text(
    text = "Each graphic has its own position, duration and visibility. No claim or watermark is invented.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("ticker_own_timing"),
  )

  StudioPrimaryAction(
    label = "Set its timing",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.GTIME)) },
    operation = uiState.operation,
    unavailableReason = if (session.draftTickerText.isBlank()) "Write the ticker text first." else null,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "ticker_timing",
  )
  StudioTextAction("Cancel", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.GRAPHIC)) }, testTag = "ticker_cancel")
}

// ---- 057 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GTimeState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val graphic = uiState.session.state.graphic("graphic-lower-third")

  Text(
    text = if (graphic == null) {
      "Show 0:02–0:07 · Fade out"
    } else {
      "Show " + formatClock(graphic.range.startUs) + "–" + formatClock(graphic.range.endUs) +
        (if (graphic.fadeOut) " · Fade out" else "")
    },
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("gtime_range"),
  )
  Text(
    text = "The headline starts over Maya and stays for the first second of train footage. Preview the join before committing.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("gtime_crosses_cut"),
  )

  StudioPrimaryAction(
    label = "Keep independent",
    onClick = { onIntent(PictureSoundIntent.KeepIndependent) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "gtime_independent",
  )
  StudioTextAction("Link to B-roll", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.LINKED)) }, testTag = "gtime_link")
}

// ---- 058 ----------------------------------------------------------------------------------------

@Composable
private fun LinkedState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val shot = uiState.session.shot()

  Text(
    text = if (shot == null) {
      "Follow B-roll from 0:06 to 0:12."
    } else {
      "Follow B-roll from " + formatClock(shot.destination.startUs) + " to " + formatClock(shot.destination.endUs) + "."
    },
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("linked_range"),
  )
  Text(
    text = "The shot reference is stored, so the graphic follows a cut that moves. Removing the shot asks whether to keep the graphic at its last times.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("linked_reference"),
  )

  StudioPrimaryAction(
    label = "Link to shot",
    onClick = { onIntent(PictureSoundIntent.LinkToShot) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "linked_link",
  )
  StudioTextAction("Keep independent", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.GTIME)) }, testTag = "linked_independent")
}

// ---- 059 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptionsState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  session.state.captions.forEach { cue ->
    Text(
      text = cue.text,
      style = StudioType.script,
      color = colors.ink,
      modifier = Modifier.testTag("captions_cue_" + cue.id),
    )
  }
  Text(
    text = "Phrases break at cuts and stay away from the oval and the headline. Spoken pronunciations never overwrite caption spelling.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("captions_rules"),
  )

  StudioPrimaryAction(
    label = "Review framing",
    onClick = { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.FRAME)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "captions_framing",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Edit caption text", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.CAPTIONTEXT)) }, testTag = "captions_edit")
    StudioTextAction("Review changes", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.CAPTIONS)) }, testTag = "captions_review")
  }
}

// ---- 060 ----------------------------------------------------------------------------------------

@Composable
private fun CaptionTextState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session

  StudioField(
    value = session.draftCaptionText,
    onValueChange = { onIntent(PictureSoundIntent.WriteCaption(it)) },
    placeholder = "At sunset, the train draws on stored energy.",
    testTag = "captiontext_field",
    textStyle = StudioType.script,
    minLines = 2,
  )
  Text(
    text = "Caption edits affect displayed text only. A different performance is a change in the sentence editor.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("captiontext_display_only"),
  )

  StudioPrimaryAction(
    label = "Save caption",
    onClick = { onIntent(PictureSoundIntent.SaveCaption) },
    operation = uiState.operation,
    unavailableReason = if (session.draftCaptionText.isBlank()) "Type the caption text first." else null,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "captiontext_save",
  )
  StudioTextAction("Change speech instead", { onIntent(PictureSoundIntent.OpenStep(PictureSoundStep.CAPTIONS)) }, testTag = "captiontext_speech")
}

// ---- 061 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FrameState(uiState: PictureSoundUiState, onIntent: (PictureSoundIntent) -> Unit) {
  val colors = studioColors()
  val framing = uiState.session.state.framing

  Text(
    text = framing.ratio.label + " / " + (if (framing.followFace) "Follow face" else "Locked framing"),
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("frame_ratio"),
  )
  Text(
    text = "This is the true output ratio. Switching ratio asks for the text and presenter safe areas to be checked again.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("frame_safe_areas"),
  )

  StudioPrimaryAction(
    label = "Use this framing",
    onClick = { onIntent(PictureSoundIntent.SetFraming(framing)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(PictureSoundIntent.Operation(it)) },
    testTag = "frame_use",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("9:16", { onIntent(PictureSoundIntent.SetFraming(Framing(AspectRatio.NINE_SIXTEEN, framing.followFace))) }, testTag = "frame_9_16")
    StudioTextAction("1:1", { onIntent(PictureSoundIntent.SetFraming(Framing(AspectRatio.ONE_ONE, framing.followFace))) }, testTag = "frame_1_1")
    StudioTextAction("16:9", { onIntent(PictureSoundIntent.SetFraming(Framing(AspectRatio.SIXTEEN_NINE, framing.followFace))) }, testTag = "frame_16_9")
    StudioTextAction("Follow face", { onIntent(PictureSoundIntent.SetFraming(framing.copy(followFace = true))) }, testTag = "frame_follow")
    StudioTextAction("Lock framing", { onIntent(PictureSoundIntent.SetFraming(framing.copy(followFace = false))) }, testTag = "frame_lock")
    StudioTextAction("Return to edit", { onIntent(PictureSoundIntent.BackToEdit) }, testTag = "frame_return")
  }
}
