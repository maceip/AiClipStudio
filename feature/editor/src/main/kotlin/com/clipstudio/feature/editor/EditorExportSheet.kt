package com.clipstudio.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.studioColors

/**
 * Export Video.
 *
 * A true Material 3 modal bottom sheet: it never stops half open, its content clears the
 * navigation bar and it scrolls above the navigation insets. It shows the real composition and
 * the real duration of the selected version, and keeps captions, graphics and the disclosure as
 * three separate decisions.
 *
 * Back and dismissal close the sheet without starting a job, and the sheet never claims that
 * anything succeeded. Nothing here is a chip, a pill or a badge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorExportSheet(
  uiState: ExportReturnUiState,
  onIntent: (ExportReturnIntent) -> Unit = {},
  onDismiss: () -> Unit,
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
        .verticalScroll(rememberScrollState())
        .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20)
        .testTag("editor_export_sheet"),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
    ) {
      ExportDecisionContent(uiState = uiState, onIntent = onIntent)
    }
  }
}
