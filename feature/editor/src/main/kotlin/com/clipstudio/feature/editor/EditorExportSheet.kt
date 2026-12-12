package com.clipstudio.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabs
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution

/**
 * Export Video.
 *
 * A true Material 3 modal bottom sheet: it never stops half open and its content clears the
 * navigation bar. The choices are underline tabs; the two decisions are a text action and the
 * primary action. Nothing here is a chip, a pill or a badge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorExportSheet(
  uiState: EditorUiState,
  onSelectResolution: (ExportResolution) -> Unit,
  onSelectFrameRate: (ExportFrameRate) -> Unit,
  onDismiss: () -> Unit,
  onStartRender: () -> Unit,
) {
  val colors = studioColors()
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = colors.surface,
    scrimColor = colors.scrim,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
    ) {
      Text(text = "Export Video", style = StudioType.title, color = colors.ink)

      val voiced = uiState.voicedBeatCount
      val beats = uiState.totalBeatCount.coerceAtLeast(1)
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .testTag("editor_export_composition_summary"),
        verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
      ) {
        Text(
          text = "Video: " + uiState.selectedResolution.width + " x " + uiState.selectedResolution.height,
          style = StudioType.body,
          color = colors.muted,
        )
        Text(
          text = if (voiced > 0) {
            "Audio: " + voiced + (if (voiced == 1) " voiced beat" else " voiced beats")
          } else {
            "Audio: " + beats + (if (beats == 1) " beat" else " beats")
          },
          style = StudioType.body,
          color = colors.muted,
        )
      }

      StudioUnderlineTabs(
        options = ExportResolution.entries,
        selectedOption = uiState.selectedResolution,
        labelProvider = { resolution ->
          when (resolution) {
            ExportResolution.HD_1080_VERTICAL -> "9:16"
            ExportResolution.HD_1080_LANDSCAPE -> "16:9"
            ExportResolution.SQUARE_1080 -> "1:1"
          }
        },
        onSelect = onSelectResolution,
        testTagPrefix = "export_resolution",
      )

      StudioUnderlineTabs(
        options = ExportFrameRate.entries,
        selectedOption = uiState.selectedFrameRate,
        labelProvider = { rate -> rate.label },
        onSelect = onSelectFrameRate,
        testTagPrefix = "export_frame_rate",
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        StudioTextAction(
          label = "Cancel",
          onClick = onDismiss,
          modifier = Modifier.weight(1f),
          testTag = "editor_export_cancel_button",
        )
        StudioPrimaryAction(
          label = "Start Render",
          onClick = onStartRender,
          modifier = Modifier.weight(1f),
          enabled = !uiState.isEnqueuingRender,
          testTag = "confirm_enqueue_render_button",
        )
      }
    }
  }
}
