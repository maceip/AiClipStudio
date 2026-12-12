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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioInlineAction
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioSentenceSurface
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioRadius
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationRecord

/** The ten states of the First render section, in the order of the view directory. */
enum class FirstRenderStep {
  /** 016 - listen before animating. */
  LISTEN,

  /** 017 - teach a pronunciation. */
  PRONOUNCE,

  /** 018 - direct one line. */
  DELIVERY,

  /** 019 - start with saved defaults. */
  CHECK,

  /** 020 - set the starting look. */
  LOOK,

  /** 021 - resolve only real issues. */
  WARNING,

  /** 022 - Render 1 begins. */
  RENDER1,

  /** 023 - watch while it finishes. */
  PARTIAL,

  /** 024 - see yourself first. */
  REVEAL,

  /** 025 - keep a good first take. */
  VERDICT,
}

/** Everything the First render surface renders. */
data class FirstRenderUiState(
  val step: FirstRenderStep,
  val render: FirstRenderSession,
  val speech: SpeechEditingSession,
  val voice: VoiceChoice? = null,
  val auditioningSentenceId: String? = null,
  val writtenForm: String = "",
  val spokenForm: String = "",
  val rememberForFutureScripts: Boolean = false,
  val deliveryDraft: DeliveryDirective? = null,
  val selectedBackground: String? = null,
  val playheadMs: Long = 0L,
  val controlsVisible: Boolean = false,
  val operation: OperationRecord? = null,
  val returnLabel: String? = null,
  /** False when no creator voice exists yet, so setup or the device voice is offered. */
  val hasCreatorVoice: Boolean = true,
)

sealed interface FirstRenderIntent {
  data class OpenStep(val step: FirstRenderStep) : FirstRenderIntent
  data class Audition(val sentenceId: String) : FirstRenderIntent
  data object SoundsRight : FirstRenderIntent
  data class ChangeWritten(val value: String) : FirstRenderIntent
  data class ChangeSpoken(val value: String) : FirstRenderIntent
  data object ToggleRemember : FirstRenderIntent
  data object HearPronunciation : FirstRenderIntent
  data object UsePronunciationForThisClip : FirstRenderIntent
  data class SetPace(val pace: DeliveryPace) : FirstRenderIntent
  data class SetPauseBeforeWord(val word: String) : FirstRenderIntent
  data object HearThisVersion : FirstRenderIntent
  data object GenerateVideo : FirstRenderIntent
  data object ChangeAppearance : FirstRenderIntent
  data object ListenFirst : FirstRenderIntent
  data class SelectBackground(val background: String) : FirstRenderIntent
  data object UseThisLook : FirstRenderIntent
  data object AdjustFraming : FirstRenderIntent
  data object EditTheSentence : FirstRenderIntent
  data object KeepIt : FirstRenderIntent
  data object CheckDownloads : FirstRenderIntent
  data object WatchTheFirstLine : FirstRenderIntent
  data object ContinueInBackground : FirstRenderIntent
  data object CancelRender : FirstRenderIntent
  data object WatchFullDraft : FirstRenderIntent
  data object EditReadySentence : FirstRenderIntent
  data object SeeProgress : FirstRenderIntent
  data object ToggleControls : FirstRenderIntent
  data object FinishWatching : FirstRenderIntent
  data object EditNow : FirstRenderIntent
  data object Export : FirstRenderIntent
  data object EditVideo : FirstRenderIntent
  data object ExportThisVersion : FirstRenderIntent
  data object MakeAnotherVersion : FirstRenderIntent
  data object NamedReturn : FirstRenderIntent
  data class Operation(val action: OperationAction) : FirstRenderIntent
}

/**
 * The First render surface, entries 016 to 025.
 *
 * Every state is rendered from the pure [FirstRenderSession] and [SpeechEditingSession], so what
 * is on screen is exactly what the rules produce. The one loading gesture is the shared
 * presenter; nothing here draws its own progress.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FirstRenderScreenContent(
  uiState: FirstRenderUiState,
  onIntent: (FirstRenderIntent) -> Unit = {},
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
      .testTag("first_render_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
  ) {
    when (uiState.step) {
      FirstRenderStep.LISTEN -> ListenState(uiState, onIntent)
      FirstRenderStep.PRONOUNCE -> PronounceState(uiState, onIntent)
      FirstRenderStep.DELIVERY -> DeliveryState(uiState, onIntent)
      FirstRenderStep.CHECK -> CheckState(uiState, onIntent)
      FirstRenderStep.LOOK -> LookState(uiState, onIntent)
      FirstRenderStep.WARNING -> WarningState(uiState, onIntent)
      FirstRenderStep.RENDER1 -> RenderOneState(uiState, onIntent)
      FirstRenderStep.PARTIAL -> PartialState(uiState, onIntent)
      FirstRenderStep.REVEAL -> RevealState(uiState, onIntent)
      FirstRenderStep.VERDICT -> VerdictState(uiState, onIntent)
    }
  }
}

// ---- 016 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListenState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val speech = uiState.speech

  if (uiState.returnLabel != null) {
    StudioReturnAction(
      returnLabel = uiState.returnLabel,
      onReturn = { onIntent(FirstRenderIntent.NamedReturn) },
      testTag = "first_render_return",
    )
  }

  speech.sentences.sortedBy { it.orderIndex }.forEach { sentence ->
    val active = speech.activeTake(sentence.id)
    val auditioning = uiState.auditioningSentenceId == sentence.id
    StudioSentenceSurface(
      text = sentence.captionText,
      selection = null,
      timeLabel = if (auditioning) {
        "Playing ${formatSeconds(active?.audioDurationMs ?: 0L)}"
      } else {
        formatSeconds(active?.audioDurationMs ?: 0L)
      },
      modifier = Modifier
        .fillMaxWidth()
        .clickable { onIntent(FirstRenderIntent.Audition(sentence.id)) }
        .testTag("listen_sentence_${sentence.orderIndex}"),
    )
  }

  if (!uiState.hasCreatorVoice) {
    Text(
      text = "No saved voice yet.",
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("listen_no_voice"),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction("Set up my voice", { onIntent(FirstRenderIntent.OpenStep(FirstRenderStep.CHECK)) }, testTag = "listen_setup_voice")
      StudioTextAction("Use the device voice", { onIntent(FirstRenderIntent.SoundsRight) }, testTag = "listen_device_voice")
    }
  }

  StudioPrimaryAction(
    label = "Sounds right",
    onClick = { onIntent(FirstRenderIntent.SoundsRight) },
    operation = uiState.operation,
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "listen_sounds_right",
  )

  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Fix pronunciation", { onIntent(FirstRenderIntent.OpenStep(FirstRenderStep.PRONOUNCE)) }, testTag = "listen_fix_pronunciation")
    StudioTextAction("Change delivery", { onIntent(FirstRenderIntent.OpenStep(FirstRenderStep.DELIVERY)) }, testTag = "listen_change_delivery")
    StudioTextAction("Record a line", { onIntent(FirstRenderIntent.HearThisVersion) }, testTag = "listen_record_line")
  }
}

// ---- 017 ----------------------------------------------------------------------------------------

@Composable
private fun PronounceState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val speech = uiState.speech
  val sentence = speech.sentences.firstOrNull()

  Text(
    text = "Read",
    style = StudioType.helper,
    color = colors.muted,
  )
  StudioField(
    value = uiState.writtenForm,
    onValueChange = { onIntent(FirstRenderIntent.ChangeWritten(it)) },
    placeholder = "7 PM",
    testTag = "pronounce_written",
    textStyle = StudioType.transcript,
  )
  Text(
    text = "as",
    style = StudioType.helper,
    color = colors.muted,
  )
  StudioField(
    value = uiState.spokenForm,
    onValueChange = { onIntent(FirstRenderIntent.ChangeSpoken(it)) },
    placeholder = "seven P M",
    testTag = "pronounce_spoken",
    textStyle = StudioType.transcript,
  )

  if (sentence != null) {
    // The caption keeps the written spelling; only the engine input changes.
    Text(
      text = sentence.captionText,
      style = StudioType.script,
      color = colors.ink,
      modifier = Modifier.testTag("pronounce_caption_unchanged"),
    )
    Text(
      text = speech.speechInputFor(sentence.captionText),
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("pronounce_engine_input"),
    )
  }

  StudioPrimaryAction(
    label = "Use for this clip",
    onClick = { onIntent(FirstRenderIntent.UsePronunciationForThisClip) },
    operation = uiState.operation,
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "pronounce_use",
  )

  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Hear the sentence", { onIntent(FirstRenderIntent.HearPronunciation) }, testTag = "pronounce_hear")
    StudioTextAction(
      label = if (uiState.rememberForFutureScripts) "Remembered for future scripts" else "Remember for future scripts",
      onClick = { onIntent(FirstRenderIntent.ToggleRemember) },
      testTag = "pronounce_remember",
    )
    StudioTextAction("Cancel", { onIntent(FirstRenderIntent.OpenStep(FirstRenderStep.LISTEN)) }, testTag = "pronounce_cancel")
  }
}

// ---- 018 ----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeliveryState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val speech = uiState.speech
  val sentenceId = uiState.deliveryDraft?.sentenceId ?: speech.sentences.firstOrNull()?.id.orEmpty()
  val directive = uiState.deliveryDraft ?: DeliveryDirective(sentenceId)

  Text(
    text = speech.scriptText(sentenceId),
    style = StudioType.transcript,
    color = colors.ink,
    modifier = Modifier.testTag("delivery_sentence"),
  )

  FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    uiState.render.supportedPaces().forEach { pace ->
      StudioTextAction(
        label = pace.name.lowercase().replaceFirstChar { it.uppercase() },
        onClick = { onIntent(FirstRenderIntent.SetPace(pace)) },
        enabled = directive.pace == pace,
        testTag = "delivery_pace_${pace.name.lowercase()}",
      )
    }
  }

  if (uiState.render.canPauseBeforeWord()) {
    StudioField(
      value = directive.pauseBeforeWord.orEmpty(),
      onValueChange = { onIntent(FirstRenderIntent.SetPauseBeforeWord(it)) },
      placeholder = "Pause before a word",
      testTag = "delivery_pause_word",
    )
  }

  StudioPrimaryAction(
    label = "Hear this version",
    onClick = { onIntent(FirstRenderIntent.HearThisVersion) },
    operation = uiState.operation,
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "delivery_hear",
  )
  StudioTextAction("Use my recording", { onIntent(FirstRenderIntent.HearThisVersion) }, testTag = "delivery_use_recording")
}

// ---- 019 ----------------------------------------------------------------------------------------

@Composable
private fun CheckState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val render = uiState.render
  val voice = uiState.voice

  Text(
    text = "${voice?.activeVoiceLabel ?: "Maya Chen"} · ${uiState.speech.sentences.count { it.beatId.isNotBlank() }} beats · ${uiState.speech.sentences.size} sentences",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("check_summary"),
  )

  render.notices.forEach { notice ->
    Text(
      text = notice.text,
      style = StudioType.helper,
      color = if (notice.blocking) colors.error else colors.warning,
      modifier = Modifier.testTag("check_notice_${notice.id}"),
    )
  }

  StudioPrimaryAction(
    label = "Generate video",
    onClick = { onIntent(FirstRenderIntent.GenerateVideo) },
    operation = uiState.operation,
    unavailableReason = if (render.blocks("Generate video")) "The voice model is not downloaded yet." else null,
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "check_generate_video",
  )

  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Change appearance", { onIntent(FirstRenderIntent.OpenStep(FirstRenderStep.LOOK)) }, testTag = "check_change_appearance")
    StudioTextAction("Listen first", { onIntent(FirstRenderIntent.OpenStep(FirstRenderStep.LISTEN)) }, testTag = "check_listen_first")
    if (render.notices.isNotEmpty()) {
      StudioTextAction("Needs attention", { onIntent(FirstRenderIntent.OpenStep(FirstRenderStep.WARNING)) }, testTag = "check_needs_attention")
    }
  }
}

// ---- 020 ----------------------------------------------------------------------------------------

@Composable
private fun LookState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val look = uiState.render.look

  StudioPreviewFrame(
    caption = look.background,
    secondary = look.crop,
    height = 220.dp,
    testTag = "look_preview",
  )

  Text(
    text = "${look.background} · ${look.crop}",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("look_summary"),
  )

  listOf("Home studio", "Night platform", "Field report").forEach { background ->
    val selected = (uiState.selectedBackground ?: look.background) == background
    Text(
      text = background,
      style = StudioType.action,
      color = if (selected) colors.ink else colors.muted,
      modifier = Modifier
        .fillMaxWidth()
        .clickable { onIntent(FirstRenderIntent.SelectBackground(background)) }
        .padding(vertical = StudioSpace.s12)
        .testTag("look_background_${background.replace(" ", "_").lowercase()}"),
    )
    if (selected) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(StudioSize.focus)
          .background(colors.accent),
      )
    }
  }

  StudioPrimaryAction(
    label = "Use this look",
    onClick = { onIntent(FirstRenderIntent.UseThisLook) },
    operation = uiState.operation,
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "look_use",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Adjust framing", { onIntent(FirstRenderIntent.AdjustFraming) }, testTag = "look_adjust_framing")
    StudioTextAction("Cancel", { onIntent(FirstRenderIntent.OpenStep(FirstRenderStep.CHECK)) }, testTag = "look_cancel")
  }
}

// ---- 021 ----------------------------------------------------------------------------------------

@Composable
private fun WarningState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val render = uiState.render

  render.advisories.forEach { advisory ->
    Text(
      text = advisory.text,
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("warning_advisory_${advisory.id}"),
    )
  }
  render.blockers.forEach { blocker ->
    Text(
      text = blocker.text,
      style = StudioType.body,
      color = colors.error,
      modifier = Modifier.testTag("warning_blocker_${blocker.id}"),
    )
  }

  StudioPrimaryAction(
    label = "Edit the sentence",
    onClick = { onIntent(FirstRenderIntent.EditTheSentence) },
    operation = uiState.operation,
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "warning_edit_sentence",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Keep it", { onIntent(FirstRenderIntent.KeepIt) }, testTag = "warning_keep_it")
    if (render.blockers.isNotEmpty()) {
      StudioTextAction("Check downloads", { onIntent(FirstRenderIntent.CheckDownloads) }, testTag = "warning_check_downloads")
    }
  }
}

// ---- 022 ----------------------------------------------------------------------------------------

@Composable
private fun RenderOneState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val render = uiState.render

  Text(
    text = render.message ?: "Animating the first sentence",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("render1_message"),
  )

  StudioPreviewFrame(
    caption = uiState.speech.sentences.firstOrNull()?.captionText.orEmpty(),
    secondary = null,
    height = 180.dp,
    testTag = "render1_preview",
  )

  StudioOperationPresenter(
    record = uiState.operation,
    onAction = { onIntent(FirstRenderIntent.Operation(it)) },
    placement = OperationPlacement.BELOW_ACTION,
    testTag = "render1_operation",
  )

  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Watch the first line", { onIntent(FirstRenderIntent.WatchTheFirstLine) }, testTag = "render1_watch_first_line")
    StudioTextAction("Continue in background", { onIntent(FirstRenderIntent.ContinueInBackground) }, testTag = "render1_background")
    StudioTextAction("Cancel", { onIntent(FirstRenderIntent.CancelRender) }, testTag = "render1_cancel")
  }
}

// ---- 023 ----------------------------------------------------------------------------------------

@Composable
private fun PartialState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val render = uiState.render

  Text(
    text = "${render.readyCount} of ${render.totalCount} sentences are ready.",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("partial_summary"),
  )

  // Playback stops at the unfinished boundary; the boundary itself is drawn, never a black frame.
  StudioPreviewFrame(
    caption = "Playback stops at ${formatSeconds(render.playableBoundaryMs())}",
    secondary = null,
    height = 180.dp,
    testTag = "partial_preview",
  )

  render.segments.forEach { segment ->
    Column(modifier = Modifier.fillMaxWidth().testTag("partial_segment_${segment.sentenceId}")) {
      Text(
        text = segment.sourceText,
        style = StudioType.script,
        color = if (segment.status == SegmentStatus.READY) colors.ink else colors.muted,
      )
      Box(
        modifier = Modifier
          .padding(top = StudioSpace.s8)
          .fillMaxWidth()
          .height(StudioSize.progress)
          .background(if (segment.status == SegmentStatus.READY) colors.accent else colors.divider),
      )
    }
  }

  StudioPrimaryAction(
    label = "Watch the full draft",
    onClick = { onIntent(FirstRenderIntent.WatchFullDraft) },
    operation = uiState.operation,
    unavailableReason = if (render.isComplete) null else "The rest of the sentences are still being made.",
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "partial_watch_full",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Edit a ready sentence", { onIntent(FirstRenderIntent.EditReadySentence) }, testTag = "partial_edit_ready")
    StudioTextAction("See progress", { onIntent(FirstRenderIntent.SeeProgress) }, testTag = "partial_see_progress")
  }
}

// ---- 024 ----------------------------------------------------------------------------------------

@Composable
private fun RevealState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()

  // Edge to edge, sound on, controls only on tap. No editor panel obscures the first viewing.
  StudioPreviewFrame(
    caption = uiState.speech.sentences.firstOrNull()?.captionText.orEmpty(),
    secondary = null,
    height = 320.dp,
    testTag = "reveal_preview",
    onTap = { onIntent(FirstRenderIntent.ToggleControls) },
  )

  if (uiState.controlsVisible) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = formatSeconds(uiState.playheadMs),
        style = StudioType.time,
        color = colors.muted,
        modifier = Modifier.testTag("reveal_time"),
      )
      Text(
        text = formatSeconds(uiState.render.totalDurationMs),
        style = StudioType.time,
        color = colors.muted,
      )
    }
    StudioDivider()
  }

  StudioPrimaryAction(
    label = "Finish watching",
    onClick = { onIntent(FirstRenderIntent.FinishWatching) },
    operation = uiState.operation,
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "reveal_finish",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Edit now", { onIntent(FirstRenderIntent.EditNow) }, testTag = "reveal_edit_now")
    StudioTextAction("Export", { onIntent(FirstRenderIntent.Export) }, testTag = "reveal_export")
  }
}

// ---- 025 ----------------------------------------------------------------------------------------

@Composable
private fun VerdictState(uiState: FirstRenderUiState, onIntent: (FirstRenderIntent) -> Unit) {
  val colors = studioColors()
  val render = uiState.render

  Text(
    text = "${render.totalDurationMs / 1000} seconds · ${render.totalCount} sentences",
    style = StudioType.title,
    color = colors.ink,
    modifier = Modifier.testTag("verdict_summary"),
  )
  Text(
    text = "Render 1 stays available.",
    style = StudioType.helper,
    color = colors.muted,
    modifier = Modifier.testTag("verdict_kept"),
  )

  StudioPrimaryAction(
    label = "Edit video",
    onClick = { onIntent(FirstRenderIntent.EditVideo) },
    operation = uiState.operation,
    onOperationAction = { onIntent(FirstRenderIntent.Operation(it)) },
    testTag = "verdict_edit_video",
  )
  Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
    StudioTextAction("Export this version", { onIntent(FirstRenderIntent.ExportThisVersion) }, testTag = "verdict_export")
    StudioTextAction("Make another version", { onIntent(FirstRenderIntent.MakeAnotherVersion) }, testTag = "verdict_another_version")
  }
}

// ---- shared -------------------------------------------------------------------------------------

/** The video surface: canvas behind footage, ink for reading, no chrome on top of the picture. */
@Composable
fun StudioPreviewFrame(
  caption: String,
  secondary: String?,
  height: Dp,
  modifier: Modifier = Modifier,
  testTag: String? = null,
  onTap: (() -> Unit)? = null,
) {
  val colors = studioColors()
  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(height)
      .clip(RoundedCornerShape(StudioRadius.preview))
      .background(colors.surface)
      .border(StudioSize.hairline, colors.divider, RoundedCornerShape(StudioRadius.preview))
      .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
      .let { base -> if (testTag != null) base.testTag(testTag) else base }
      .padding(StudioSpace.s20),
    contentAlignment = Alignment.BottomStart,
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
      Text(
        text = caption,
        style = StudioType.script,
        color = colors.ink,
        textAlign = TextAlign.Start,
      )
      if (secondary != null) {
        Text(text = secondary, style = StudioType.time, color = colors.muted)
      }
    }
  }
}

/** Seconds with one decimal, tabular figures. Time always comes from measured audio. */
fun formatSeconds(durationMs: Long): String {
  val seconds = durationMs / 1000L
  val tenths = (durationMs % 1000L) / 100L
  return "$seconds.$tenths s"
}

/** A row of inline actions the sentence surface can host. */
fun inlineActions(vararg pairs: Pair<String, String>): List<StudioInlineAction> =
  pairs.map { (id, label) -> StudioInlineAction(id, label) }

