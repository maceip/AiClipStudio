package com.clipstudio.core.designsystem.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipStatus
import java.util.Locale

@Composable
fun ExpressivePrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  enabled: Boolean = true,
) {
  Button(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.defaultMinSize(minHeight = 48.dp),
    shape = CircleShape,
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    colors = ButtonDefaults.buttonColors(
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary,
    ),
  ) {
    if (icon != null) {
      Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(StudioSpacing.xs))
    }
    Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
  }
}

@Composable
fun ExpressiveOutlinedPillButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  enabled: Boolean = true,
) {
  OutlinedButton(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.defaultMinSize(minHeight = 48.dp),
    shape = CircleShape,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
  ) {
    if (icon != null) {
      Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(StudioSpacing.xs))
    }
    Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
  }
}

/**
 * Material 3 Expressive Connected ButtonGroup selector with morphing ToggleButton shapes.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> ExpressiveButtonGroupSelector(
  options: List<T>,
  selectedOption: T,
  labelProvider: (T) -> String,
  onSelect: (T) -> Unit,
  modifier: Modifier = Modifier,
  testTagPrefix: String? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
  ) {
    options.forEachIndexed { index, option ->
      val checked = option == selectedOption
      val shapes = when {
        options.size == 1 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
        index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
        index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
      }
      ToggleButton(
        checked = checked,
        onCheckedChange = { if (it) onSelect(option) },
        shapes = shapes,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        modifier = Modifier
          .weight(1f)
          .defaultMinSize(minHeight = 48.dp)
          .semantics { role = Role.RadioButton }
          .let { base ->
            if (testTagPrefix != null) base.testTag("${testTagPrefix}_${index}") else base
          },
      ) {
        Text(
          text = labelProvider(option),
          style = MaterialTheme.typography.labelMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

/**
 * Material 3 Expressive SplitButtonLayout with leading primary action and trailing menu trigger.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveSplitActionButton(
  primaryLabel: String,
  primaryIcon: ImageVector,
  onPrimaryClick: () -> Unit,
  menuItems: List<Pair<String, () -> Unit>>,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  primaryTestTag: String? = null,
) {
  var expanded by rememberSaveable { mutableStateOf(false) }

  Box(modifier = modifier) {
    SplitButtonLayout(
      leadingButton = {
        SplitButtonDefaults.LeadingButton(
          onClick = onPrimaryClick,
          enabled = enabled,
          modifier = if (primaryTestTag != null) Modifier.testTag(primaryTestTag) else Modifier,
        ) {
          Icon(
            imageVector = primaryIcon,
            contentDescription = null,
            modifier = Modifier.size(SplitButtonDefaults.LeadingIconSize),
          )
          Spacer(Modifier.size(ButtonDefaults.IconSpacing))
          Text(
            text = primaryLabel,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
          )
        }
      },
      trailingButton = {
        SplitButtonDefaults.TrailingButton(
          checked = expanded,
          onCheckedChange = { expanded = it },
          enabled = enabled && menuItems.isNotEmpty(),
          modifier = Modifier.semantics {
            stateDescription = if (expanded) "Expanded" else "Collapsed"
            contentDescription = "More $primaryLabel options"
          },
        ) {
          val rotation by animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            label = "split_button_chevron",
          )
          Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier
              .size(SplitButtonDefaults.TrailingIconSize)
              .graphicsLayer { rotationZ = rotation },
          )
        }
      },
    )

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
    ) {
      menuItems.forEach { (label, action) ->
        DropdownMenuItem(
          text = { Text(label) },
          onClick = {
            expanded = false
            action()
          },
        )
      }
    }
  }
}

/**
 * Material 3 Expressive Wavy Linear Progress indicator (determinate or indeterminate).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveWavyProgressBar(
  progress: Float? = null,
  modifier: Modifier = Modifier.fillMaxWidth(),
) {
  if (progress != null) {
    LinearWavyProgressIndicator(
      progress = { progress.coerceIn(0f, 1f) },
      modifier = modifier,
    )
  } else {
    LinearWavyProgressIndicator(modifier = modifier)
  }
}

/**
 * Material 3 Expressive morphing polygon LoadingIndicator.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveLoadingBadge(
  contained: Boolean = true,
  modifier: Modifier = Modifier,
) {
  if (contained) {
    ContainedLoadingIndicator(modifier = modifier.size(40.dp))
  } else {
    LoadingIndicator(modifier = modifier.size(32.dp))
  }
}

/**
 * Material 3 Expressive ButtonGroup action strip with adaptive overflow.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveActionButtonGroup(
  items: List<Pair<String, () -> Unit>>,
  modifier: Modifier = Modifier,
) {
  ButtonGroup(
    overflowIndicator = { menuState ->
      OutlinedButton(
        onClick = { if (menuState.isShowing) menuState.dismiss() else menuState.show() },
        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
      ) {
        Text("More")
      }
    },
    modifier = modifier.fillMaxWidth(),
  ) {
    items.forEach { (label, onClick) ->
      clickableItem(
        onClick = onClick,
        label = label,
      )
    }
  }
}

@Composable
fun StudioHairlineCard(
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
  containerColor: Color = MaterialTheme.colorScheme.surface,
  content: @Composable () -> Unit,
) {
  val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
  if (onClick != null) {
    Card(
      onClick = onClick,
      modifier = modifier,
      shape = MaterialTheme.shapes.medium,
      colors = CardDefaults.cardColors(containerColor = containerColor),
      border = border,
      elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
      content()
    }
  } else {
    Card(
      modifier = modifier,
      shape = MaterialTheme.shapes.medium,
      colors = CardDefaults.cardColors(containerColor = containerColor),
      border = border,
      elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
      content()
    }
  }
}

@Composable
fun StatusPill(
  text: String,
  accentColor: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = CircleShape,
    color = accentColor.copy(alpha = 0.14f),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(
        modifier = Modifier
          .size(6.dp)
          .clip(CircleShape)
          .background(accentColor),
      )
      Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = accentColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun ClipStatusBadge(status: ClipStatus, modifier: Modifier = Modifier) {
  val color = when (status) {
    ClipStatus.DRAFT -> MaterialTheme.colorScheme.onSurfaceVariant
    ClipStatus.SCRIPTED -> StudioInfo
    ClipStatus.VOICED -> StudioWarning
    ClipStatus.READY -> MaterialTheme.colorScheme.primary
    ClipStatus.RENDERED -> StudioSuccess
  }
  StatusPill(text = status.label, accentColor = color, modifier = modifier)
}

@Composable
fun BeatRoleChip(role: BeatRole, modifier: Modifier = Modifier) {
  val container = when (role) {
    BeatRole.HOOK -> MaterialTheme.colorScheme.primaryContainer
    BeatRole.CONTEXT -> MaterialTheme.colorScheme.secondaryContainer
    BeatRole.PROOF -> MaterialTheme.colorScheme.tertiaryContainer
    BeatRole.TAKEAWAY -> MaterialTheme.colorScheme.surfaceContainerHigh
  }
  val content = when (role) {
    BeatRole.HOOK -> MaterialTheme.colorScheme.onPrimaryContainer
    BeatRole.CONTEXT -> MaterialTheme.colorScheme.onSecondaryContainer
    BeatRole.PROOF -> MaterialTheme.colorScheme.onTertiaryContainer
    BeatRole.TAKEAWAY -> MaterialTheme.colorScheme.onSurface
  }
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = container,
  ) {
    Text(
      text = role.displayTitle.uppercase(Locale.US),
      style = MaterialTheme.typography.labelSmall,
      color = content,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
  }
}

@Composable
fun StudioSectionHeader(
  title: String,
  subtitle: String? = null,
  trailing: (@Composable () -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (subtitle != null) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    if (trailing != null) {
      Spacer(Modifier.width(StudioSpacing.xs))
      trailing()
    }
  }
}

@Composable
fun WaveformVisualizer(
  amplitudes: List<Float>,
  activeColor: Color = MaterialTheme.colorScheme.primary,
  inactiveColor: Color = MaterialTheme.colorScheme.outlineVariant,
  progressFraction: Float = 1f,
  modifier: Modifier = Modifier
    .fillMaxWidth()
    .height(56.dp),
) {
  Canvas(modifier = modifier) {
    val samples = if (amplitudes.isEmpty()) List(36) { 0.15f } else amplitudes
    val barCount = samples.size.coerceAtLeast(1)
    val gap = 4.dp.toPx()
    val totalGap = gap * (barCount - 1)
    val barWidth = ((size.width - totalGap) / barCount).coerceAtLeast(2.dp.toPx())
    val centerY = size.height / 2f

    samples.forEachIndexed { index, rawAmp ->
      val amp = rawAmp.coerceIn(0.08f, 1f)
      val barHeight = size.height * amp
      val x = index * (barWidth + gap)
      val ratio = index.toFloat() / barCount.toFloat()
      val color = if (ratio <= progressFraction) activeColor else inactiveColor
      drawRoundRect(
        color = color,
        topLeft = Offset(x, centerY - barHeight / 2f),
        size = Size(barWidth, barHeight),
        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
      )
    }
  }
}

fun clipArtworkBrush(seed: Int): Brush {
  val palettes = listOf(
    listOf(Color(0xFF1A2506), Color(0xFF395206), Color(0xFF0E140B)),
    listOf(Color(0xFF0E212B), Color(0xFF194B63), Color(0xFF0C1419)),
    listOf(Color(0xFF1F241E), Color(0xFF42542D), Color(0xFF121611)),
    listOf(Color(0xFF281D0F), Color(0xFF5A4015), Color(0xFF14110D)),
  )
  val colors = palettes[Math.floorMod(seed, palettes.size)]
  return Brush.linearGradient(colors = colors)
}

fun formatTimecode(ms: Long): String {
  val clamped = ms.coerceAtLeast(0L)
  val totalSeconds = clamped / 1000L
  val minutes = totalSeconds / 60L
  val seconds = totalSeconds % 60L
  val tenths = (clamped % 1000L) / 100L
  return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
}
