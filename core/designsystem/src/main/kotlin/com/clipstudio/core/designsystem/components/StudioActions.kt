package com.clipstudio.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioRadius
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord

/**
 * The primary action.
 *
 * One filled primary belongs in a single decision area. Its position stays stable across every
 * state: only the label, the fill and the line underneath change.
 *
 * * Pressed feedback is immediate and lasts only through contact (80 ms).
 * * While an operation is active the label becomes the readable verb and repeat taps are ignored.
 * * An unavailable action always carries a nearby explanation; there is no unexplained disabled
 *   state.
 */
@Composable
fun StudioPrimaryAction(
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  operation: OperationRecord? = null,
  unavailableReason: String? = null,
  enabled: Boolean = true,
  onOperationAction: (OperationAction) -> Unit = {},
  testTag: String? = null,
) {
  val colors = studioColors()
  val motion = LocalStudioMotion.current
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val isActive = operation?.isActive == true
  val available = enabled && unavailableReason == null && !isActive

  val fill by animateColorAsState(
    targetValue = when {
      !available -> colors.raised
      pressed -> colors.pressed
      else -> colors.accent
    },
    animationSpec = tween(durationMillis = motion.pressMs),
    label = "primary-fill",
  )

  Column(modifier = modifier.fillMaxWidth()) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = StudioSize.actionMin)
        .clip(RoundedCornerShape(StudioRadius.action))
        .background(fill)
        .let { base ->
          if (testTag != null) base.testTag(testTag) else base
        }
        .semantics {
          role = Role.Button
          if (!available) disabled()
          contentDescription = when {
            isActive -> operation?.verb ?: label
            else -> label
          }
        }
        .clickable(
          interactionSource = interactionSource,
          indication = null,
          enabled = available,
          onClick = onClick,
        )
        .padding(horizontal = StudioSpace.s16, vertical = StudioSpace.s12),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = if (isActive) operation?.verb ?: label else label,
        style = StudioType.action,
        color = if (available) colors.onAccent else colors.muted,
        textAlign = TextAlign.Center,
      )
    }

    if (unavailableReason != null && operation == null) {
      Text(
        text = unavailableReason,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier
          .padding(top = StudioSpace.s8)
          .testTag("primary_unavailable_reason"),
      )
    }

    StudioOperationPresenter(
      record = operation,
      onAction = onOperationAction,
      testTag = if (testTag != null) "${testTag}_operation" else null,
    )
  }
}

/**
 * The compact action that follows a valid capture, for example Save Voice.
 * It uses the success fill so it stays distinct from the primary action, and it is only enabled
 * once a valid recording or import exists.
 */
@Composable
fun StudioCompactAction(
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  unavailableReason: String? = null,
  testTag: String? = null,
) {
  val colors = studioColors()
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val available = enabled && unavailableReason == null
  Column(modifier = modifier) {
    Box(
      modifier = Modifier
        .defaultMinSize(minHeight = StudioSize.minTarget)
        .clip(RoundedCornerShape(StudioRadius.action))
        .background(
          when {
            !available -> colors.raised
            pressed -> colors.success
            else -> colors.success
          },
        )
        .let { base -> if (testTag != null) base.testTag(testTag) else base }
        .semantics {
          role = Role.Button
          if (!available) disabled()
        }
        .clickable(
          interactionSource = interactionSource,
          indication = null,
          enabled = available,
          onClick = onClick,
        )
        .padding(horizontal = StudioSpace.s16, vertical = StudioSpace.s12),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = label,
        style = StudioType.action,
        color = if (available) colors.onAccent else colors.muted,
      )
    }
    if (unavailableReason != null) {
      Text(
        text = unavailableReason,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.padding(top = StudioSpace.s8),
      )
    }
  }
}

/** A secondary action rendered as text. No box, no pill. */
@Composable
fun StudioTextAction(
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  testTag: String? = null,
) {
  val colors = studioColors()
  Text(
    text = label,
    style = StudioType.action,
    color = if (enabled) colors.ink else colors.muted,
    modifier = modifier
      .defaultMinSize(minHeight = StudioSize.minTarget)
      .let { base -> if (testTag != null) base.testTag(testTag) else base }
      .semantics { role = Role.Button }
      .clickable(enabled = enabled, onClick = onClick)
      .padding(horizontal = StudioSpace.s8, vertical = StudioSpace.s12),
  )
}

/** A destructive action. It is always a deliberate second decision, never the primary. */
@Composable
fun StudioDestructiveAction(
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String? = null,
) {
  val colors = studioColors()
  Text(
    text = label,
    style = StudioType.action,
    color = colors.error,
    modifier = modifier
      .defaultMinSize(minHeight = StudioSize.minTarget)
      .let { base -> if (testTag != null) base.testTag(testTag) else base }
      .semantics { role = Role.Button }
      .clickable(onClick = onClick)
      .padding(horizontal = StudioSpace.s8, vertical = StudioSpace.s12),
  )
}

/**
 * The visible named return every detour offers, even when a gesture also works.
 * [returnLabel] is the sentence from the request, for example "Return to sentence 4".
 */
@Composable
fun StudioReturnAction(
  returnLabel: String,
  onReturn: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String? = null,
) {
  val colors = studioColors()
  Row(
    modifier = modifier
      .defaultMinSize(minHeight = StudioSize.minTarget)
      .let { base -> if (testTag != null) base.testTag(testTag) else base }
      .semantics { role = Role.Button }
      .clickable(onClick = onReturn)
      .padding(horizontal = StudioSpace.s8, vertical = StudioSpace.s12),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(StudioSpace.s8),
  ) {
    Text(text = returnLabel, style = StudioType.action, color = colors.ink)
  }
}

/**
 * A hairline row. Used for settings and list rows; never for labels or chips.
 */
@Composable
fun StudioRow(
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val colors = studioColors()
  Box(
    modifier = modifier
      .fillMaxWidth()
      .defaultMinSize(minHeight = StudioSize.rowMin)
      .border(BorderStroke(StudioSize.hairline, colors.divider))
      .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s12),
  ) {
    content()
  }
}

/** True when an operation should still block repeat submissions on its initiating control. */
fun OperationRecord.blocksRepeatTaps(): Boolean =
  phase == OperationPhase.PRESS || phase == OperationPhase.PENDING || phase == OperationPhase.CHECKPOINT
