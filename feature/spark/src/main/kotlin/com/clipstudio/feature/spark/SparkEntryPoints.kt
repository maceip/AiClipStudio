package com.clipstudio.feature.spark

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction

/**
 * 076 · Make the next clip.
 *
 * "What should I explain next?" A second project starts with the saved creator and fresh project
 * media, so none of the previous project's words or footage crosses over. Enrollment and routine
 * checks are skipped. If a dependency is missing, only that repair opens and the named return
 * comes back to this project.
 *
 * The surface carries no chip, badge or callout box: the question is typography, the links are
 * text actions and the one repair is a direct button with a plain sentence beside it.
 */
@Composable
fun SparkNextClipEntryContent(
  uiState: SparkUiState,
  onIntent: (SparkIntent) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("spark_next_clip_entry"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "What should I explain next?",
      style = StudioType.title,
      color = colors.ink,
    )

    StudioField(
      value = uiState.nextClipIdea,
      onValueChange = { onIntent(SparkIntent.UpdateNextClipIdea(it)) },
      placeholder = "One sentence",
      textStyle = StudioType.question,
      minLines = 2,
      maxLines = 4,
      testTag = "spark_next_clip_idea_input",
    )

    if (uiState.error != null) {
      Text(text = uiState.error, style = StudioType.helper, color = colors.error)
    }

    val repair = uiState.nextClipRepair
    if (repair != null) {
      // A missing dependency opens only that repair. The named return comes back to this project.
      Text(
        text = when (repair.dependency) {
          SparkEntryDependency.WRITING_MODEL ->
            "The writing model is not on this phone yet. Get it, then come back to this clip."
          SparkEntryDependency.CREATOR_VOICE ->
            "There is no saved creator yet. Set one up, then come back to this clip."
        },
        style = StudioType.helper,
        color = colors.muted,
      )
      StudioPrimaryAction(
        label = when (repair.dependency) {
          SparkEntryDependency.WRITING_MODEL -> "Get the writing model"
          SparkEntryDependency.CREATOR_VOICE -> "Set up my voice"
        },
        onClick = { onIntent(SparkIntent.RepairNextClipDependency) },
        testTag = "spark_next_clip_repair_button",
      )
      StudioReturnAction(
        returnLabel = repair.returnLabel,
        onReturn = { onIntent(SparkIntent.ContinueDraft) },
        testTag = "spark_next_clip_return_action",
      )
    } else {
      StudioPrimaryAction(
        label = "Generate",
        onClick = { onIntent(SparkIntent.StartNextProject) },
        operation = uiState.generateOperation,
        unavailableReason = if (uiState.nextClipIdea.isBlank()) {
          "Write what you want to explain next."
        } else {
          null
        },
        onOperationAction = { action ->
          when (action) {
            OperationAction.CANCEL -> onIntent(SparkIntent.CancelGeneration)
            OperationAction.RETRY -> onIntent(SparkIntent.GenerateBeats)
            OperationAction.DISMISS -> onIntent(SparkIntent.DismissError)
            else -> Unit
          }
        },
        testTag = "spark_next_clip_generate_button",
      )
      // The primary action presents the one shared operation presenter itself, so there is
      // never a second loading gesture on this surface.
    }

    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
      StudioTextAction(
        label = "Continue a draft",
        onClick = { onIntent(SparkIntent.ContinueDraft) },
        enabled = uiState.hasActiveDraft,
        testTag = "spark_next_clip_continue_button",
      )
      StudioTextAction(
        label = "Resume prepared draft",
        onClick = { onIntent(SparkIntent.ResumePreparedDraft) },
        enabled = uiState.preparedDraftClipId != null,
        testTag = "spark_next_clip_resume_button",
      )
    }

    // A link that cannot be used says why, so no disabled control is ever unexplained.
    if (!uiState.hasActiveDraft) {
      Text(
        text = "There is no draft to continue yet.",
        style = StudioType.helper,
        color = colors.muted,
      )
    }
    if (uiState.preparedDraftClipId == null) {
      Text(
        text = "There is no prepared draft to resume yet.",
        style = StudioType.helper,
        color = colors.muted,
      )
    }
  }
}

/**
 * 080 · Start from an Android request.
 *
 * The script an external request saved. The entry shows that exact project and offers the two
 * links of the request. It never starts recording, export or sharing on its own: there is no
 * control here that could, and the saved project carries a script and no recorded audio.
 */
@Composable
fun SparkAppFunctionEntryContent(
  entry: SparkAppFunctionEntry,
  onIntent: (SparkIntent) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("spark_app_function_entry"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    Text(
      text = "Saved from an external request",
      style = StudioType.helper,
      color = colors.muted,
    )
    Text(
      text = entry.title,
      style = StudioType.title,
      color = colors.ink,
    )
    Text(
      text = entry.beats.size.toString() + " beats · " + formatTimecode(entry.totalDurationMs) + " vertical cut",
      style = StudioType.helper,
      color = colors.muted,
    )

    StudioDivider()

    // The script only: a beat card of this surface carries the voiceover and nothing else.
    entry.beats.forEachIndexed { index, beat ->
      Text(
        text = (index + 1).toString() + ". " + beat.narration,
        style = StudioType.script,
        color = colors.ink,
        modifier = Modifier.testTag("spark_app_function_beat_$index"),
      )
    }

    StudioPrimaryAction(
      label = "Review draft",
      onClick = { onIntent(SparkIntent.ReviewAppFunctionDraft) },
      testTag = "spark_app_function_review_button",
    )
    // The visible named return of this entry, so the way back to Spark is never a gesture only.
    StudioReturnAction(
      returnLabel = "Find in Spark",
      onReturn = { onIntent(SparkIntent.FindAppFunctionInSpark) },
      testTag = "spark_app_function_find_button",
    )
  }
}
