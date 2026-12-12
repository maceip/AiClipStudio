package com.clipstudio.core.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.icons.StudioGlyphs
import com.clipstudio.core.designsystem.icons.StudioIcon
import com.clipstudio.core.designsystem.theme.StudioRadius
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors

/**
 * An underlined field.
 *
 * The style guide defines the field as ink text on an outline underline that turns accent on
 * focus. There is no box and no label chip.
 */
@Composable
fun StudioField(
  value: String,
  onValueChange: (String) -> Unit,
  modifier: Modifier = Modifier,
  placeholder: String? = null,
  enabled: Boolean = true,
  testTag: String? = null,
  textStyle: androidx.compose.ui.text.TextStyle = StudioType.body,
  minLines: Int = 1,
  maxLines: Int = Int.MAX_VALUE,
) {
  val colors = studioColors()
  val interactionSource = remember { MutableInteractionSource() }
  val focused by interactionSource.collectIsFocusedAsState()
  val selectionColors = TextSelectionColors(
    handleColor = colors.accent,
    backgroundColor = colors.accent.copy(alpha = 0.28f),
  )
  Column(modifier = modifier.fillMaxWidth()) {
    CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
      BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        textStyle = textStyle.copy(color = colors.ink),
        minLines = minLines,
        maxLines = maxLines,
        interactionSource = interactionSource,
        modifier = Modifier
          .fillMaxWidth()
          .let { base -> if (testTag != null) base.testTag(testTag) else base }
          .padding(vertical = StudioSpace.s12),
        decorationBox = { inner ->
          if (value.isEmpty() && placeholder != null) {
            Text(text = placeholder, style = textStyle, color = colors.muted)
          }
          inner()
        },
      )
    }
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(if (focused) StudioSize.focus else StudioSize.hairline)
        .background(if (focused) colors.accent else colors.outline),
    )
  }
}

/**
 * Underline tabs. The style guide allows simple underline tabs and nothing else for mode
 * switching: no chips, no pills, no boxed names.
 */
@Composable
fun <T> StudioUnderlineTabs(
  options: List<T>,
  selectedOption: T,
  labelProvider: (T) -> String,
  onSelect: (T) -> Unit,
  modifier: Modifier = Modifier,
  testTagPrefix: String? = null,
) {
  val colors = studioColors()
  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s24),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      options.forEachIndexed { index, option ->
        val selected = option == selectedOption
        Column(
          modifier = Modifier
            .clickable { onSelect(option) }
            .semantics {
              this.role = Role.Tab
              this.selected = selected
            }
            .let { base ->
              if (testTagPrefix != null) base.testTag("${testTagPrefix}_${index}") else base
            }
            .padding(vertical = StudioSpace.s12),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            text = labelProvider(option),
            style = StudioType.action,
            color = if (selected) colors.ink else colors.muted,
          )
          Box(
            modifier = Modifier
              .padding(top = StudioSpace.s8)
              .width(StudioSpace.s32)
              .height(StudioSize.focus)
              .background(if (selected) colors.accent else androidx.compose.ui.graphics.Color.Transparent),
          )
        }
      }
    }
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(StudioSize.hairline)
        .background(colors.divider),
    )
  }
}

/**
 * The circular record control. It is the one round exception in the system: 88 dp, no box, no
 * label. The meter is only shown while capturing.
 */
@Composable
fun StudioMicRecordButton(
  capturing: Boolean,
  onToggle: () -> Unit,
  modifier: Modifier = Modifier,
  level: Float? = null,
  testTag: String? = null,
) {
  val colors = studioColors()
  val glyph = StudioGlyphs["record"]
  Column(
    modifier = modifier,
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Box(
      modifier = Modifier
        .size(StudioSize.mic)
        .clip(CircleShape)
        .background(if (capturing) colors.pressed else colors.accent)
        .let { base -> if (testTag != null) base.testTag(testTag) else base }
        .semantics {
          role = Role.Button
          contentDescription = if (capturing) "Stop recording" else "Record"
        }
        .clickable(onClick = onToggle),
      contentAlignment = Alignment.Center,
    ) {
      if (glyph != null) {
        StudioIcon(
          glyph = glyph,
          objectColor = colors.onAccent,
          operationColor = colors.onAccent,
          contentDescription = null,
        )
      }
    }
    if (capturing && level != null) {
      StudioLevelMeter(level = level, modifier = Modifier.testTag("level_meter"))
    }
  }
}

/** The input level, shown only while capturing. */
@Composable
fun StudioLevelMeter(
  level: Float,
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val clamped = level.coerceIn(0f, 1f)
  Box(
    modifier = modifier
      .width(StudioSize.mic * 2)
      .height(StudioSize.progress)
      .background(colors.divider),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth(clamped)
        .height(StudioSize.progress)
        .background(colors.accent),
    )
  }
}

/** An inline action offered next to a sentence. */
data class StudioInlineAction(val id: String, val label: String)

/**
 * A sentence with its selection, its time read-out and the actions that apply to it.
 *
 * The selection is shown as a text highlight, never as a chip. Time uses tabular figures.
 */
@Composable
fun StudioSentenceSurface(
  text: String,
  selection: IntRange?,
  timeLabel: String,
  modifier: Modifier = Modifier,
  actions: List<StudioInlineAction> = emptyList(),
  onAction: (StudioInlineAction) -> Unit = {},
  testTag: String? = null,
) {
  val colors = studioColors()
  val annotated = buildAnnotatedString {
    if (selection == null || selection.isEmpty()) {
      append(text)
    } else {
      val start = selection.first.coerceIn(0, text.length)
      val end = (selection.last + 1).coerceIn(start, text.length)
      append(text.substring(0, start))
      withStyle(SpanStyle(background = colors.accent.copy(alpha = 0.28f))) {
        append(text.substring(start, end))
      }
      append(text.substring(end))
    }
  }
  Column(
    modifier = modifier
      .fillMaxWidth()
      .let { base -> if (testTag != null) base.testTag(testTag) else base },
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    Text(text = annotated, style = StudioType.transcript, color = colors.ink)
    Text(text = timeLabel, style = StudioType.time, color = colors.muted)
    if (actions.isNotEmpty()) {
      Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
        actions.forEach { action ->
          Text(
            text = action.label,
            style = StudioType.action,
            color = colors.ink,
            modifier = Modifier
              .clickable { onAction(action) }
              .padding(vertical = StudioSpace.s12),
          )
        }
      }
    }
  }
}

/**
 * The one bottom sheet.
 *
 * Android uses a scrollable Material 3 ModalBottomSheet with skipPartiallyExpanded and navigation
 * bar insets, filled with the raised role and the 28 dp sheet-top radius.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioSheet(
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
  sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  content: @Composable () -> Unit,
) {
  val colors = studioColors()
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = colors.raised,
    contentColor = colors.ink,
    shape = RoundedCornerShape(topStart = StudioRadius.sheetTop, topEnd = StudioRadius.sheetTop),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s24),
    ) {
      content()
    }
  }
}

/** A hairline separator between rows. */
@Composable
fun StudioDivider(modifier: Modifier = Modifier) {
  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(StudioSize.hairline)
      .background(studioColors().divider),
  )
}

/** Focus outline for an interactive edge, used where a shape alone is not enough. */
@Composable
fun Modifier.studioOutline(): Modifier {
  val colors = studioColors()
  return this.border(StudioSize.hairline, colors.outline)
}
