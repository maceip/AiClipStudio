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
import com.clipstudio.core.designsystem.components.StudioMicRecordButton
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioSentenceSurface
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/** The ten states of the Speech editing section, in the order of the view directory. */
enum class SpeechEditingStep {
  /** 026 - select what sounds wrong. */
  EDITOR,

  /** 027 - choose the exact range. */
  WORD,

  /** 028 - work on one sentence. */
  SENTENCE,

  /** 029 - change the wording. */
  FIX,

  /** 030 - regenerate just this line. */
  RERENDER,

  /** 031 - say it yourself. */
  RESAY,

  /** 032 - choose a performance. */
  TAKES,

  /** 033 - see what moves. */
  RETIME,

  /** 034 - listen across a pause. */
  PAUSE,

  /** 035 - review the join. */
  UNDO,
}

/** Everything the Speech editing surface renders. */
data class SpeechEditingUiState(
  val step: SpeechEditingStep,
  val session: SpeechEditingSession,
  val playheadMs: Long = 0L,
  val draftWording: String = "",
  val auditioningTakeId: String? = null,
  /** False when the transcript has no measured word timings, so word precision is unavailable. */
  val hasWordAlignment: Boolean = true,
  val isRecording: Boolean = false,
  val recordingLevel: Float? = null,
  val pauseStartMs: Long = 0L,
  val pauseEndMs: Long = 0L,
  val canUndo: Boolean = true,
  val canRedo: Boolean = false,
  val operation: OperationRecord? = null,
  val returnLabel: String? = null,
  val removedMaterialLabel: String? = null,
)

sealed interface SpeechEditingIntent {
  data class OpenStep(val step: SpeechEditingStep) : SpeechEditingIntent
  data class TapSentence(val sentenceId: String) : SpeechEditingIntent
  data class LongPressSentence(val sentenceId: String) : SpeechEditingIntent
  data class SelectRange(val sentenceId: String, val start: Int, val end: Int) : SpeechEditingIntent
  data object ClearSelection : SpeechEditingIntent
  data class ChangeWording(val value: String) : SpeechEditingIntent
  data object GenerateNewTake : SpeechEditingIntent
  data object RecordItMyself : SpeechEditingIntent
  data object KeepOriginal : SpeechEditingIntent
  data object CancelTake : SpeechEditingIntent
  data object CompareTakes : SpeechEditingIntent
  data class AuditionTake(val takeId: String) : SpeechEditingIntent
  data class UseTake(val takeId: String) : SpeechEditingIntent
  data object KeepTiming : SpeechEditingIntent
  data object ToggleRecord : SpeechEditingIntent
  data object StopAndListen : SpeechEditingIntent
  data object ShortenPause : SpeechEditingIntent
  data object RemovePause : SpeechEditingIntent
  data object KeepPause : SpeechEditingIntent
  data object LeaveNaturalBreath : SpeechEditingIntent
  data object Undo : SpeechEditingIntent
  data object Redo : SpeechEditingIntent
  data object KeepCut : SpeechEditingIntent
  data object ShowRemovedMaterial : SpeechEditingIntent
  data object OpenModelPicker : SpeechEditingIntent
  data object NamedReturn : SpeechEditingIntent
  data class AcknowledgeDifference(val key: String) : SpeechEditingIntent
  data class Operation(val action: OperationAction) : SpeechEditingIntent
}

/**
 * The Speech editing surface, entries 026 to 035.
 *
 * The portrait, the spoken text, the filmstrip and the waveform share one playhead, and every
 * state reads the same [SpeechEditingSession] the tests exercise.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeechEditingScreenContent(
  uiState: SpeechEditingUiState,
  onIntent: (SpeechEditingIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
      .testTag("speech_editing_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
  ) {
    when (uiState.step) {
      SpeechEditingStep.EDITOR -> EditorState(uiState, onIntent)
      SpeechEditingStep.WORD -> WordState(uiState, onIntent)
      SpeechEditingStep.SENTENCE -> SentenceState(uiState, onIntent)
      SpeechEditingStep.FIX -> FixState(uiState, onIntent)
      SpeechEditingStep.RERENDER -> RerenderState(uiState, onIntent)
      SpeechEditingStep.RESAY -> ResayState(uiState, onIntent)
      SpeechEditingStep.TAKES -> TakesState(uiState, onIntent)
      SpeechEditingStep.RETIME -> RetimeState(uiState, onIntent)
      SpeechEditingStep.PAUSE -> PauseState(uiState, onIntent)
      SpeechEditingStep.UNDO -> UndoState(uiState, onIntent)
    }
  }
}

// ---- shared pieces ------------------------------------------------------------------------------

/** The composition, the filmstrip and the waveform, all on the one playhead. */
@Composable
private fun SharedPlayhead(
  uiState: SpeechEditingUiState,
  caption: String,
  testTag: String,
) {
  val colors = studioColors()
  val session = uiState.session
  val total = session.totalDurationMs.coerceAtLeast(1L)
  val fraction = (uiState.playheadMs.toFloat() / total.toFloat()).coerceIn(0f, 1f)

  StudioPreviewFrame(
    caption = caption,
    secondary = "${formatSeconds(uiState.playheadMs)} / ${formatSeconds(session.totalDurationMs)}",
    height = 200.dp,
    testTag = testTag,
  )

  // Filmstrip and waveform share the playhead: one line, one position, no second scrubber.
  // Each sentence occupies the width its measured audio occupies.
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(StudioSize.minTarget)
      .background(colors.surface)
      .border(StudioSize.hairline, colors.divider)
      .testTag("${testTag}_waveform"),
  ) {
    Row(modifier = Modifier.fillMaxSize()) {
      session.timeline().forEach { span ->
        val weight = (span.durationMs.toFloat() / total.toFloat()).coerceAtLeast(0.01f)
        Box(
          modifier = Modifier
            .weight(weight)
            .fillMaxHeight()
            .padding(horizontal = StudioSize.hairline)
            .background(colors.divider),
        )
      }
    }
    Box(
      modifier = Modifier
        .fillMaxWidth(fraction)
        .fillMaxHeight()
        .background(colors.accent.copy(alpha = 0.16f)),
    )
  }
}

// ---- 026 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val selectedId = session.selection?.sentenceId

  SharedPlayhead(uiState, session.scriptText(selectedId ?: "sentence-4"), "editor_preview")

  session.sentences.sortedBy { it.orderIndex }.forEach { sentence ->
    StudioSentenceSurface(
      text = sentence.captionText,
      selection = if (sentence.id == selectedId) {
        (session.selection!!.start until session.selection!!.end)
      } else {
        null
      },
      timeLabel = formatSeconds(session.activeTake(sentence.id)?.audioDurationMs ?: 0L),
      modifier = Modifier
        .fillMaxWidth()
        .clickable { onIntent(SpeechEditingIntent.TapSentence(sentence.id)) }
        .testTag("editor_sentence_${sentence.orderIndex}"),
    )
  }

  StudioPrimaryAction(
    label = "Select a word",
    onClick = { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.WORD)) },
    operation = uiState.operation,
    unavailableReason = if (uiState.hasWordAlignment) null else "Word timings are not available for this take.",
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "editor_select_word",
  )

  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Select sentence", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.SENTENCE)) }, testTag = "editor_select_sentence")
    StudioTextAction("Edit visuals", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "editor_edit_visuals")
    StudioTextAction("Captions", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "editor_captions")
    StudioTextAction("Reframe", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "editor_reframe")
    StudioTextAction("Export", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "editor_export")
    StudioTextAction("Clean up", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "editor_cleanup")
    StudioTextAction("Project history", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.UNDO)) }, testTag = "editor_history")
    StudioTextAction("Edit by request", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "editor_by_request")
    StudioTextAction("Change voice", { onIntent(SpeechEditingIntent.OpenModelPicker) }, testTag = "editor_change_voice")
  }

  if (session.hasTemporarySelection) {
    Text(
      text = "Back clears this selection first.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("editor_selection_hint"),
    )
  }
}

// ---- 027 ----------------------------------------------------------------------------------------

@Composable
private fun WordState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val selection = session.selection
  val sentenceId = selection?.sentenceId ?: "sentence-4"

  SharedPlayhead(uiState, session.scriptText(sentenceId), "word_preview")

  StudioSentenceSurface(
    text = session.scriptText(sentenceId),
    selection = selection?.let { it.start until it.end },
    timeLabel = if (uiState.hasWordAlignment) {
      "${formatSeconds(uiState.playheadMs)}"
    } else {
      "Word timings unavailable"
    },
    modifier = Modifier.fillMaxWidth().testTag("word_selection"),
  )

  if (!uiState.hasWordAlignment) {
    Text(
      text = "Word precision is off until this take has measured timings.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("word_no_alignment"),
    )
  }

  StudioPrimaryAction(
    label = "Fix words",
    onClick = { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.FIX)) },
    operation = uiState.operation,
    unavailableReason = if (uiState.hasWordAlignment) null else "Word timings are not available for this take.",
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "word_fix_words",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Cut 0.8 seconds", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.UNDO)) }, testTag = "word_cut")
    StudioTextAction("Cover with footage", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "word_cover")
  }
}

// ---- 028 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SentenceState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val session = uiState.session
  val sentenceId = session.selection?.sentenceId ?: "sentence-4"
  val active = session.activeTake(sentenceId)

  SharedPlayhead(uiState, session.scriptText(sentenceId), "sentence_preview")

  StudioSentenceSurface(
    text = session.scriptText(sentenceId),
    selection = null,
    timeLabel = "Duration ${formatSeconds(active?.audioDurationMs ?: 0L)}",
    modifier = Modifier.fillMaxWidth().testTag("sentence_surface"),
  )

  // The original performance stays playable while an alternative is prepared.
  Text(
    text = "Take 1 is still playing.",
    style = StudioType.helper,
    color = studioColors().muted,
    modifier = Modifier.testTag("sentence_original_playable"),
  )

  StudioPrimaryAction(
    label = "Change wording",
    onClick = { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.FIX)) },
    operation = uiState.operation,
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "sentence_change_wording",
  )
  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Re-say", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.RESAY)) }, testTag = "sentence_resay")
    StudioTextAction("Compare takes", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.TAKES)) }, testTag = "sentence_compare_takes")
    StudioTextAction("Review pauses", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.PAUSE)) }, testTag = "sentence_review_pauses")
    StudioTextAction("Visuals", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "sentence_visuals")
    StudioTextAction("Check for retakes", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.TAKES)) }, testTag = "sentence_check_retakes")
  }
}

// ---- 029 ----------------------------------------------------------------------------------------

@Composable
private fun FixState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val sentenceId = session.selection?.sentenceId ?: "sentence-4"

  // The affected sentence is shown before anything is generated.
  Text(
    text = session.scriptText(sentenceId),
    style = StudioType.transcript,
    color = colors.ink,
    modifier = Modifier.testTag("fix_affected_sentence"),
  )

  StudioField(
    value = uiState.draftWording,
    onValueChange = { onIntent(SpeechEditingIntent.ChangeWording(it)) },
    placeholder = "At sunset, the train draws on stored energy.",
    testTag = "fix_wording_field",
    textStyle = StudioType.script,
    minLines = 2,
  )

  Text(
    text = "Only this sentence needs a new performance.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("fix_scope"),
  )

  StudioPrimaryAction(
    label = "Generate new take",
    onClick = { onIntent(SpeechEditingIntent.GenerateNewTake) },
    operation = uiState.operation,
    unavailableReason = if (uiState.draftWording.isBlank()) "Type the new wording first." else null,
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "fix_generate_take",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Record it myself", { onIntent(SpeechEditingIntent.RecordItMyself) }, testTag = "fix_record_myself")
    StudioTextAction("Keep original", { onIntent(SpeechEditingIntent.KeepOriginal) }, testTag = "fix_keep_original")
  }
}

// ---- 030 ----------------------------------------------------------------------------------------

@Composable
private fun RerenderState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val job = session.retake

  Text(
    text = job?.sourceText ?: session.scriptText("sentence-4"),
    style = StudioType.transcript,
    color = colors.ink,
    modifier = Modifier.testTag("rerender_sentence"),
  )

  // The operation line sits under the affected sentence, where the style guide puts it.
  StudioOperationPresenter(
    record = uiState.operation,
    onAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    placement = OperationPlacement.UNDER_SENTENCE,
    testTag = "rerender_operation",
  )

  Text(
    text = "Render 1 stays playable.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("rerender_render_one_playable"),
  )

  StudioPrimaryAction(
    label = "Compare takes",
    onClick = { onIntent(SpeechEditingIntent.CompareTakes) },
    operation = uiState.operation,
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "rerender_compare_takes",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Keep editing", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.EDITOR)) }, testTag = "rerender_keep_editing")
    StudioTextAction("Cancel take", { onIntent(SpeechEditingIntent.CancelTake) }, testTag = "rerender_cancel_take")
  }
}

// ---- 031 ----------------------------------------------------------------------------------------

@Composable
private fun ResayState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val sentenceId = session.selection?.sentenceId ?: "sentence-4"

  // A readable prompter, at transcript size, with nothing over it.
  Text(
    text = session.scriptText(sentenceId),
    style = StudioType.question,
    color = colors.ink,
    modifier = Modifier.fillMaxWidth().testTag("resay_prompter"),
  )

  StudioMicRecordButton(
    capturing = uiState.isRecording,
    onToggle = { onIntent(SpeechEditingIntent.ToggleRecord) },
    level = uiState.recordingLevel,
    testTag = "resay_mic",
  )

  Text(
    text = "The original stays until this recording is accepted and lip sync is ready.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("resay_original_kept"),
  )

  StudioPrimaryAction(
    label = "Stop and listen",
    onClick = { onIntent(SpeechEditingIntent.StopAndListen) },
    operation = uiState.operation,
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "resay_stop_and_listen",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Record again", { onIntent(SpeechEditingIntent.ToggleRecord) }, testTag = "resay_record_again")
    StudioTextAction("Cancel", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.SENTENCE)) }, testTag = "resay_cancel")
  }
}

// ---- 032 ----------------------------------------------------------------------------------------

@Composable
private fun TakesState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val job = session.retake
  val sentenceId = job?.sentenceId ?: session.selection?.sentenceId ?: "sentence-4"
  val takes = session.takesFor(sentenceId)
  val activeId = session.activeTakeIds[sentenceId]

  Text(
    text = session.scriptText(sentenceId),
    style = StudioType.transcript,
    color = colors.ink,
    modifier = Modifier.testTag("takes_sentence"),
  )

  takes.forEach { take ->
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clickable { onIntent(SpeechEditingIntent.AuditionTake(take.id)) }
        .padding(vertical = StudioSpace.s12)
        .testTag("takes_take_${take.number}"),
    ) {
      Text(
        text = "Take ${take.number} · ${formatSeconds(take.audioDurationMs)}",
        style = StudioType.action,
        color = if (take.id == activeId) colors.ink else colors.muted,
      )
      Text(
        text = take.captionText,
        style = StudioType.script,
        color = if (take.id == activeId) colors.ink else colors.muted,
      )
      if (take.id == activeId) {
        Box(
          modifier = Modifier
            .padding(top = StudioSpace.s8)
            .fillMaxWidth()
            .height(StudioSize.focus)
            .background(colors.accent),
        )
      }
    }
  }

  // Meaningful differences are shown one by one and acknowledged individually.
  session.candidateDifferences().forEach { difference ->
    Column(modifier = Modifier.fillMaxWidth().testTag("takes_difference_${difference.kind.name.lowercase()}")) {
      Text(
        text = "${difference.before.ifBlank { "—" }} → ${difference.after.ifBlank { "—" }}",
        style = StudioType.script,
        color = colors.ink,
      )
      Text(
        text = if (difference.key in session.acknowledgedDifferences) "Kept" else "Keep this change",
        style = StudioType.action,
        color = if (difference.key in session.acknowledgedDifferences) colors.muted else colors.ink,
        modifier = Modifier
          .clickable { onIntent(SpeechEditingIntent.AcknowledgeDifference(difference.key)) }
          .padding(vertical = StudioSpace.s8),
      )
    }
  }

  val candidate = session.candidateTake()
  StudioPrimaryAction(
    label = if (candidate != null) "Use take ${candidate.number}" else "Use take 2",
    onClick = { candidate?.let { onIntent(SpeechEditingIntent.UseTake(it.id)) } },
    operation = uiState.operation,
    unavailableReason = if (candidate == null) "Make a new take first." else null,
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "takes_use_take",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Keep take 1", { onIntent(SpeechEditingIntent.KeepOriginal) }, testTag = "takes_keep_take_1")
    StudioTextAction("Record another", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.RESAY)) }, testTag = "takes_record_another")
  }
}

// ---- 033 ----------------------------------------------------------------------------------------

@Composable
private fun RetimeState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val preview = session.retimePreview()

  Text(
    text = "${formatSeconds(preview.beforeMs)} → ${formatSeconds(preview.afterMs)}",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("retime_delta"),
  )

  preview.movedSpeech.forEach { moved ->
    Text(
      text = "${session.scriptText(moved.sentenceId)} moves ${formatSeconds(moved.deltaMs)} later",
      style = StudioType.script,
      color = colors.ink,
      modifier = Modifier.testTag("retime_moved_${moved.sentenceId}"),
    )
  }

  preview.overlappingFixedGraphics.forEach { anchor ->
    Text(
      text = "${anchor.label} is fixed in time and now overlaps a cut.",
      style = StudioType.helper,
      color = colors.warning,
      modifier = Modifier.testTag("retime_overlap_${anchor.id}"),
    )
  }

  StudioPrimaryAction(
    label = "Keep timing",
    onClick = { onIntent(SpeechEditingIntent.KeepTiming) },
    operation = uiState.operation,
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "retime_keep_timing",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Compare again", { onIntent(SpeechEditingIntent.OpenStep(SpeechEditingStep.TAKES)) }, testTag = "retime_compare_again")
    StudioTextAction("Undo", { onIntent(SpeechEditingIntent.Undo) }, testTag = "retime_undo")
  }
}

// ---- 034 ----------------------------------------------------------------------------------------

@Composable
private fun PauseState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()
  val session = uiState.session
  val sentenceId = session.selection?.sentenceId ?: "sentence-2"

  Text(
    text = session.scriptText(sentenceId),
    style = StudioType.transcript,
    color = colors.ink,
    modifier = Modifier.testTag("pause_sentence"),
  )
  Text(
    text = "Breath from ${formatSeconds(uiState.pauseStartMs)} to ${formatSeconds(uiState.pauseEndMs)}",
    style = StudioType.time,
    color = colors.muted,
    modifier = Modifier.testTag("pause_interval"),
  )

  StudioPrimaryAction(
    label = "Shorten pause",
    onClick = { onIntent(SpeechEditingIntent.ShortenPause) },
    operation = uiState.operation,
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "pause_shorten",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Remove pause", { onIntent(SpeechEditingIntent.RemovePause) }, testTag = "pause_remove")
    StudioTextAction("Keep pause", { onIntent(SpeechEditingIntent.KeepPause) }, testTag = "pause_keep")
    StudioTextAction("Leave a natural breath", { onIntent(SpeechEditingIntent.LeaveNaturalBreath) }, testTag = "pause_natural_breath")
  }
}

// ---- 035 ----------------------------------------------------------------------------------------

@Composable
private fun UndoState(uiState: SpeechEditingUiState, onIntent: (SpeechEditingIntent) -> Unit) {
  val colors = studioColors()

  Text(
    text = "Listen to the cut.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("undo_title"),
  )
  Text(
    text = "Looping ${formatSeconds(uiState.pauseStartMs)} to ${formatSeconds(uiState.pauseEndMs)}",
    style = StudioType.time,
    color = colors.muted,
    modifier = Modifier.testTag("undo_loop"),
  )

  StudioDivider()

  // Undo and redo stay available after the temporary confirmation disappears.
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Undo", { onIntent(SpeechEditingIntent.Undo) }, enabled = uiState.canUndo, testTag = "undo_undo")
    StudioTextAction("Redo", { onIntent(SpeechEditingIntent.Redo) }, enabled = uiState.canRedo, testTag = "undo_redo")
  }

  StudioPrimaryAction(
    label = "Keep cut",
    onClick = { onIntent(SpeechEditingIntent.KeepCut) },
    operation = uiState.operation,
    onOperationAction = { onIntent(SpeechEditingIntent.Operation(it)) },
    testTag = "undo_keep_cut",
  )

  if (uiState.removedMaterialLabel != null) {
    StudioTextAction(
      label = "Show removed material",
      onClick = { onIntent(SpeechEditingIntent.ShowRemovedMaterial) },
      testTag = "undo_show_removed",
    )
    Text(
      text = uiState.removedMaterialLabel,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("undo_removed_label"),
    )
  }

  if (uiState.returnLabel != null) {
    StudioReturnAction(
      returnLabel = uiState.returnLabel,
      onReturn = { onIntent(SpeechEditingIntent.NamedReturn) },
      testTag = "undo_return",
    )
  }
}
