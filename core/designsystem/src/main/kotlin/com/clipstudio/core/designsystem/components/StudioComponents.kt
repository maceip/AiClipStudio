package com.clipstudio.core.designsystem.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measured
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.isStudioDarkTheme
import com.clipstudio.core.designsystem.theme.studioInfoAccent
import com.clipstudio.core.designsystem.theme.studioSemanticColors
import com.clipstudio.core.model.BannerSeverity
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.FeedbackBannerMessage
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ExpressivePrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  enabled: Boolean = true,
  isLoading: Boolean = false,
) {
  Button(
    onClick = onClick,
    enabled = enabled && !isLoading,
    modifier = modifier.defaultMinSize(minHeight = 48.dp),
    shape = CircleShape,
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    colors = ButtonDefaults.buttonColors(
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary,
    ),
  ) {
    if (isLoading) {
      ExpressiveLoadingBadge(
        contained = false,
        modifier = Modifier.size(18.dp),
        color = LocalContentColor.current,
      )
      Spacer(Modifier.width(StudioSpacing.xs))
    } else if (icon != null) {
      Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(StudioSpacing.xs))
    }
    Text(
      text = text,
      style = MaterialTheme.typography.labelLarge,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )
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
    Text(
      text = text,
      style = MaterialTheme.typography.labelLarge,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/**
 * Material 3 Expressive Connected ButtonGroup selector with morphing ToggleButton shapes,
 * adaptive FlowRow fallback on narrow viewports or large font scales, and per-option enablement.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun <T> ExpressiveButtonGroupSelector(
  options: List<T>,
  selectedOption: T,
  labelProvider: (T) -> String,
  onSelect: (T) -> Unit,
  modifier: Modifier = Modifier,
  testTagPrefix: String? = null,
  enabled: Boolean = true,
  isOptionEnabled: (T) -> Boolean = { true },
) {
  BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    if (options.isEmpty()) return@BoxWithConstraints
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge
    val labels = options.map(labelProvider)
    if (!constraints.hasBoundedWidth) {
      Row(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
      ) {
        options.forEachIndexed { index, option ->
          val checked = option == selectedOption
          val optionEnabled = enabled && isOptionEnabled(option)
          val shapes = when {
            options.size == 1 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
            index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
            index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
          }
          ToggleButton(
            checked = checked,
            onCheckedChange = { if (it) onSelect(option) },
            enabled = optionEnabled,
            shapes = shapes,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier
              .defaultMinSize(minHeight = 48.dp)
              .semantics { role = Role.RadioButton }
              .let { base ->
                if (testTagPrefix != null) base.testTag("${testTagPrefix}_${index}") else base
              },
          ) {
            Text(
              text = labels[index],
              style = MaterialTheme.typography.labelLarge,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
      return@BoxWithConstraints
    }
    val maxOptionTextWidthPx = labels.maxOf { label ->
      textMeasurer.measure(
        text = label,
        style = labelStyle,
        softWrap = false,
        maxLines = 1,
      ).size.width.toFloat()
    }
    val totalSpacingPx = with(density) {
      (ButtonGroupDefaults.ConnectedSpaceBetween * (options.size - 1)).roundToPx()
    }
    val slotInnerWidthPx = ((constraints.maxWidth - totalSpacingPx).toFloat() / options.size) -
      with(density) { 16.dp.toPx() }
    val useWrappedLayout = options.size >= 2 && (
      maxOptionTextWidthPx > slotInnerWidthPx ||
        (options.size >= 3 && (maxWidth < 360.dp || fontScale >= 1.3f))
      )
    if (useWrappedLayout) {
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
      ) {
        options.forEachIndexed { index, option ->
          val checked = option == selectedOption
          val optionEnabled = enabled && isOptionEnabled(option)
          ToggleButton(
            checked = checked,
            onCheckedChange = { if (it) onSelect(option) },
            enabled = optionEnabled,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier
              .defaultMinSize(minHeight = 48.dp)
              .semantics { role = Role.RadioButton }
              .let { base ->
                if (testTagPrefix != null) base.testTag("${testTagPrefix}_${index}") else base
              },
          ) {
            Text(
              text = labels[index],
              style = MaterialTheme.typography.labelLarge,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    } else {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
      ) {
        options.forEachIndexed { index, option ->
          val checked = option == selectedOption
          val optionEnabled = enabled && isOptionEnabled(option)
          val shapes = when {
            options.size == 1 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
            index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
            index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
          }
          ToggleButton(
            checked = checked,
            onCheckedChange = { if (it) onSelect(option) },
            enabled = optionEnabled,
            shapes = shapes,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier
              .weight(1f)
              .defaultMinSize(minHeight = 48.dp)
              .semantics { role = Role.RadioButton }
              .let { base ->
                if (testTagPrefix != null) base.testTag("${testTagPrefix}_${index}") else base
              },
          ) {
            Text(
              text = labels[index],
              style = MaterialTheme.typography.labelLarge,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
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
  val motion = LocalStudioMotion.current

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
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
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
            animationSpec = motion.effectsSpec(),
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
          text = {
            Text(
              text = label,
              style = MaterialTheme.typography.labelLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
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
@Deprecated("Per-feature loading gestures are prohibited. Observe an OperationRecord and use StudioOperationPresenter.")
fun ExpressiveWavyProgressBar(
  progress: Float? = null,
  modifier: Modifier = Modifier.fillMaxWidth(),
) {
  val safeProgress = progress?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
  if (safeProgress != null) {
    LinearWavyProgressIndicator(
      progress = { safeProgress },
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
@Deprecated("Per-feature loading gestures are prohibited. Observe an OperationRecord and use StudioOperationPresenter.")
fun ExpressiveLoadingBadge(
  contained: Boolean = true,
  modifier: Modifier = Modifier,
  color: Color? = null,
) {
  if (contained) {
    ContainedLoadingIndicator(
      modifier = modifier.size(40.dp),
      indicatorColor = color ?: LoadingIndicatorDefaults.containedIndicatorColor,
    )
  } else {
    LoadingIndicator(
      modifier = modifier.size(32.dp),
      color = color ?: LoadingIndicatorDefaults.indicatorColor,
    )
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
@Deprecated("Status pills are prohibited by AGENTS.md. Convey state with typography, an icon, opacity or a thin line.")
fun StatusPill(
  text: String,
  accentColor: Color,
  modifier: Modifier = Modifier,
  containerColor: Color = accentColor.copy(alpha = 0.14f),
  textColor: Color = Color.Unspecified,
) {
  val isDark = isStudioDarkTheme()
  val surface = MaterialTheme.colorScheme.surface
  val surfaceContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
  val surfaceContainerHighest = MaterialTheme.colorScheme.surfaceContainerHighest
  val resolvedTextColor = if (textColor != Color.Unspecified) {
    textColor
  } else {
    remember(
      accentColor,
      containerColor,
      surface,
      surfaceContainerHigh,
      surfaceContainerHighest,
      isDark,
    ) {
      resolveAccessiblePillTextColor(
        accentColor = accentColor,
        containerColor = containerColor,
        surface = surface,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        isDark = isDark,
      )
    }
  }

  Surface(
    modifier = modifier,
    shape = CircleShape,
    color = containerColor,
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
        color = resolvedTextColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

private fun resolveAccessiblePillTextColor(
  accentColor: Color,
  containerColor: Color,
  surface: Color,
  surfaceContainerHigh: Color,
  surfaceContainerHighest: Color,
  isDark: Boolean,
): Color {
  val containerArgb = containerColor.toArgb()
  val surfaceOpaqueArgb = surface.copy(alpha = 1f).toArgb()
  val highOpaqueArgb = surfaceContainerHigh.copy(alpha = 1f).toArgb()
  val highestOpaqueArgb = surfaceContainerHighest.copy(alpha = 1f).toArgb()
  val bgOnSurface = ColorUtils.compositeColors(containerArgb, surfaceOpaqueArgb)
  val bgOnHigh = ColorUtils.compositeColors(containerArgb, highOpaqueArgb)
  val bgOnHighest = ColorUtils.compositeColors(containerArgb, highestOpaqueArgb)

  fun passesContrast(fgArgb: Int): Boolean =
    ColorUtils.calculateContrast(fgArgb, bgOnSurface) >= 4.5 &&
      ColorUtils.calculateContrast(fgArgb, bgOnHigh) >= 4.5 &&
      ColorUtils.calculateContrast(fgArgb, bgOnHighest) >= 4.5

  val baseFgArgb = accentColor.copy(alpha = 1f).toArgb()
  if (passesContrast(baseFgArgb)) return Color(baseFgArgb)

  val preferredTarget = if (isDark) Color.White else Color.Black
  val fallbackTarget = if (isDark) Color.Black else Color.White
  val targetArgb = when {
    passesContrast(preferredTarget.toArgb()) -> preferredTarget.toArgb()
    passesContrast(fallbackTarget.toArgb()) -> fallbackTarget.toArgb()
    else -> {
      val prefMin = minOf(
        ColorUtils.calculateContrast(preferredTarget.toArgb(), bgOnSurface),
        ColorUtils.calculateContrast(preferredTarget.toArgb(), bgOnHigh),
        ColorUtils.calculateContrast(preferredTarget.toArgb(), bgOnHighest),
      )
      val fallMin = minOf(
        ColorUtils.calculateContrast(fallbackTarget.toArgb(), bgOnSurface),
        ColorUtils.calculateContrast(fallbackTarget.toArgb(), bgOnHigh),
        ColorUtils.calculateContrast(fallbackTarget.toArgb(), bgOnHighest),
      )
      if (prefMin >= fallMin) preferredTarget.toArgb() else fallbackTarget.toArgb()
    }
  }

  var low = 0f
  var high = 1f
  repeat(16) {
    val mid = (low + high) / 2f
    val blended = ColorUtils.blendARGB(baseFgArgb, targetArgb, mid)
    if (passesContrast(blended)) {
      high = mid
    } else {
      low = mid
    }
  }
  return Color(ColorUtils.blendARGB(baseFgArgb, targetArgb, high))
}

@Composable
@Deprecated("Status badges are prohibited by AGENTS.md. Convey state with typography, an icon, opacity or a thin line.")
fun ClipStatusBadge(status: ClipStatus, modifier: Modifier = Modifier) {
  val semantic = studioSemanticColors()
  val color = when (status) {
    ClipStatus.DRAFT -> MaterialTheme.colorScheme.onSurfaceVariant
    ClipStatus.SCRIPTED -> semantic.infoAccent
    ClipStatus.VOICED -> semantic.warningAccent
    ClipStatus.READY -> MaterialTheme.colorScheme.primary
    ClipStatus.RENDERED -> semantic.successAccent
  }
  StatusPill(text = status.label, accentColor = color, modifier = modifier)
}

@Composable
@Deprecated("Category chips are prohibited by AGENTS.md. Convey the beat with plain text.")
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
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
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

/**
 * Semantic feedback banner supporting INFO, SUCCESS, WARNING, and ERROR in dark & light themes
 * with 48dp accessible touch targets and responsive action placement.
 */
@Composable
@Deprecated("Callout boxes are prohibited by AGENTS.md. Use the shared operation presenter or inline text.")
fun StudioFeedbackBanner(
  message: FeedbackBannerMessage,
  modifier: Modifier = Modifier,
  onAction: (() -> Unit)? = null,
  onDismiss: (() -> Unit)? = null,
  testTag: String? = null,
) {
  val semantic = studioSemanticColors()
  val containerColor: Color
  val contentColor: Color
  val accentColor: Color
  val leadingIcon: ImageVector
  val iconContentDescription: String

  when (message.severity) {
    BannerSeverity.INFO -> {
      containerColor = semantic.infoContainer
      contentColor = semantic.infoOnContainer
      accentColor = semantic.infoAccent
      leadingIcon = Icons.Outlined.Info
      iconContentDescription = "Information"
    }
    BannerSeverity.SUCCESS -> {
      containerColor = semantic.successContainer
      contentColor = semantic.successOnContainer
      accentColor = semantic.successAccent
      leadingIcon = Icons.Outlined.CheckCircle
      iconContentDescription = "Success"
    }
    BannerSeverity.WARNING -> {
      containerColor = semantic.warningContainer
      contentColor = semantic.warningOnContainer
      accentColor = semantic.warningAccent
      leadingIcon = Icons.Outlined.WarningAmber
      iconContentDescription = "Warning"
    }
    BannerSeverity.ERROR -> {
      containerColor = semantic.errorContainer
      contentColor = semantic.errorOnContainer
      accentColor = semantic.errorAccent
      leadingIcon = Icons.Outlined.ErrorOutline
      iconContentDescription = "Error"
    }
  }

  val actionLabel = message.actionLabel
  val hasAction = !actionLabel.isNullOrBlank() && onAction != null
  val hasDismiss = message.isDismissible && onDismiss != null

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .let { if (testTag != null) it.testTag(testTag) else it }
      .semantics { liveRegion = LiveRegionMode.Polite },
    shape = RoundedCornerShape(12.dp),
    color = containerColor,
    contentColor = contentColor,
    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
  ) {
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
      val density = LocalDensity.current
      val fontScale = density.fontScale
      val textMeasurer = rememberTextMeasurer()
      val actionLabelStyle = MaterialTheme.typography.labelLarge
      val actionButtonWidthDp = if (hasAction) {
        val measuredTextWidthPx = textMeasurer.measure(
          text = actionLabel,
          style = actionLabelStyle,
          softWrap = false,
          maxLines = 1,
        ).size.width
        val measuredTextWidthDp = with(density) { measuredTextWidthPx.toDp() }
        maxOf(48.dp, measuredTextWidthDp + 24.dp)
      } else {
        0.dp
      }
      val leadingAllowance = 20.dp + 12.dp
      val dismissAllowance = if (hasDismiss) 48.dp + 4.dp else 0.dp
      val actionSpacing = if (hasAction) StudioSpacing.xs else 0.dp
      val remainingTextWidth =
        maxWidth - leadingAllowance - dismissAllowance - actionButtonWidthDp - actionSpacing
      val stackAction = hasAction && (
        maxWidth < 360.dp ||
          fontScale >= 1.3f ||
          remainingTextWidth < 160.dp
        )
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = if (stackAction) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
      ) {
        Icon(
          imageVector = leadingIcon,
          contentDescription = iconContentDescription,
          tint = accentColor,
          modifier = Modifier
            .padding(top = if (stackAction) 2.dp else 0.dp)
            .size(20.dp),
        )
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(StudioSpacing.xxs),
        ) {
          Text(
            text = message.text,
            style = MaterialTheme.typography.bodySmall,
            color = contentColor,
          )
          if (stackAction) {
            TextButton(
              onClick = onAction,
              colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .let { if (testTag != null) it.testTag("${testTag}_action") else it },
            ) {
              Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
        if (hasAction && !stackAction) {
          TextButton(
            onClick = onAction,
            colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
              .let { if (testTag != null) it.testTag("${testTag}_action") else it },
          ) {
            Text(
              text = actionLabel,
              style = MaterialTheme.typography.labelLarge,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        if (hasDismiss) {
          IconButton(
            onClick = onDismiss,
            modifier = Modifier
              .size(48.dp)
              .let { if (testTag != null) it.testTag("${testTag}_dismiss") else it },
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = "Dismiss",
              tint = contentColor,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
  }
}

/**
 * Top-level destination header (Library, Clones, Spark, Render, Settings).
 */
@Composable
fun StudioTopBar(
  title: String,
  subtitle: String? = null,
  modifier: Modifier = Modifier,
  trailing: (@Composable RowScope.() -> Unit)? = null,
) {
  BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    val maxTrailingWidth = if (constraints.hasBoundedWidth) maxWidth * 0.55f else Dp.Unspecified
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.headlineMedium,
          color = MaterialTheme.colorScheme.onBackground,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      if (trailing != null) {
        BoundedTrailingRow(
          maxTrailingWidth = maxTrailingWidth,
          content = trailing,
        )
      }
    }
  }
}

/**
 * Sub-screen / detail header (Editor, VoiceRecord, AvatarPreview, BrollLibrary, ModelManager, SparkPreview).
 */
@Composable
fun StudioDetailTopBar(
  title: String,
  subtitle: String? = null,
  onBack: (() -> Unit)? = null,
  backContentDescription: String = "Back",
  backTestTag: String? = null,
  trailing: (@Composable RowScope.() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    val maxTrailingWidth = if (constraints.hasBoundedWidth) maxWidth * 0.48f else Dp.Unspecified
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
    ) {
      if (onBack != null) {
        IconButton(
          onClick = onBack,
          modifier = Modifier
            .size(48.dp)
            .let { if (backTestTag != null) it.testTag(backTestTag) else it },
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = backContentDescription,
          )
        }
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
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
        BoundedTrailingRow(
          maxTrailingWidth = maxTrailingWidth,
          content = trailing,
        )
      }
    }
  }
}

private data class TrailingRowParentData(
  val verticalAlignment: Alignment.Vertical? = null,
)

private class TrailingVerticalAlignModifier(
  private val alignment: Alignment.Vertical,
) : ParentDataModifier {
  override fun Density.modifyParentData(parentData: Any?): Any =
    ((parentData as? TrailingRowParentData) ?: TrailingRowParentData()).copy(verticalAlignment = alignment)

  override fun equals(other: Any?): Boolean =
    this === other || (other is TrailingVerticalAlignModifier && alignment == other.alignment)

  override fun hashCode(): Int = alignment.hashCode()
}

private object StudioTrailingRowScope : RowScope {
  override fun Modifier.weight(weight: Float, fill: Boolean): Modifier {
    require(weight > 0.0f) { "invalid weight $weight; must be greater than zero" }
    return this
  }

  override fun Modifier.align(alignment: Alignment.Vertical): Modifier =
    this.then(TrailingVerticalAlignModifier(alignment))

  override fun Modifier.alignBy(alignmentLine: HorizontalAlignmentLine): Modifier = this

  override fun Modifier.alignByBaseline(): Modifier = this

  override fun Modifier.alignBy(alignmentLineBlock: (Measured) -> Int): Modifier = this
}

@Composable
private fun BoundedTrailingRow(
  maxTrailingWidth: Dp,
  modifier: Modifier = Modifier,
  content: @Composable RowScope.() -> Unit,
) {
  Layout(
    modifier = modifier,
    content = { StudioTrailingRowScope.content() },
  ) { measurables, constraints ->
    if (measurables.isEmpty()) {
      return@Layout layout(constraints.minWidth, constraints.minHeight) {}
    }
    val spacingPx = StudioSpacing.xs.roundToPx()
    val minSlotPx = 48.dp.roundToPx()
    val hasExplicitMax = maxTrailingWidth != Dp.Unspecified
    val maxTotalWidthPx = when {
      hasExplicitMax && constraints.hasBoundedWidth ->
        minOf(constraints.maxWidth, maxTrailingWidth.roundToPx())
      hasExplicitMax -> maxTrailingWidth.roundToPx()
      else -> constraints.maxWidth
    }

    val childBaseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
    val placeables = arrayOfNulls<Placeable>(measurables.size)

    if (maxTotalWidthPx == Constraints.Infinity) {
      for (i in measurables.indices) {
        placeables[i] = measurables[i].measure(
          childBaseConstraints.copy(maxWidth = Constraints.Infinity),
        )
      }
    } else {
      val itemCount = measurables.size
      val totalGapsPx = spacingPx * (itemCount - 1)
      val availableItemsPx = (maxTotalWidthPx - totalGapsPx).coerceAtLeast(0)

      val intrinsics = IntArray(itemCount) { index ->
        runCatching {
          measurables[index].maxIntrinsicWidth(Constraints.Infinity)
        }.getOrNull()?.takeIf { it >= 0 } ?: -1
      }
      val isCompact = BooleanArray(itemCount) { index ->
        intrinsics[index] in 0..minSlotPx
      }
      val floors = IntArray(itemCount) { index ->
        if (isCompact[index]) intrinsics[index] else minSlotPx
      }
      val sumFloors = floors.sum()

      if (sumFloors > availableItemsPx) {
        val compactIndices = (0 until itemCount).filter { isCompact[it] }
        val wideIndices = (0 until itemCount).filterNot { isCompact[it] }
        val allocs = distributeProportional(
          totalBudget = availableItemsPx,
          weights = floors,
          preferIndices = compactIndices + wideIndices,
        )
        var remainingBudget = availableItemsPx
        for (idx in compactIndices) {
          val budget = minOf(allocs[idx], remainingBudget).coerceAtLeast(0)
          val measured = measurables[idx].measure(
            childBaseConstraints.copy(maxWidth = budget),
          )
          placeables[idx] = measured
          remainingBudget = (remainingBudget - measured.width).coerceAtLeast(0)
        }
        if (wideIndices.isNotEmpty()) {
          val wideFloors = IntArray(wideIndices.size) { pos -> floors[wideIndices[pos]] }
          val wideAllocs = distributeProportional(
            totalBudget = remainingBudget,
            weights = wideFloors,
            preferIndices = wideIndices.indices.toList(),
          )
          wideIndices.forEachIndexed { pos, idx ->
            placeables[idx] = measurables[idx].measure(
              childBaseConstraints.copy(maxWidth = wideAllocs[pos].coerceAtLeast(0)),
            )
          }
        }
      } else {
        var remainingForWide = availableItemsPx
        var remainingFloorsAfter = sumFloors
        for (i in 0 until itemCount) {
          remainingFloorsAfter -= floors[i]
          if (isCompact[i]) {
            val maxAllowable = (remainingForWide - remainingFloorsAfter).coerceAtLeast(0)
            val targetCompact = if (intrinsics[i] < minSlotPx) {
              minOf(maxAllowable, intrinsics[i] + 2)
            } else {
              minOf(maxAllowable, minSlotPx)
            }
            val measured = measurables[i].measure(
              childBaseConstraints.copy(maxWidth = targetCompact.coerceAtLeast(0)),
            )
            placeables[i] = measured
            remainingForWide = (remainingForWide - measured.width).coerceAtLeast(0)
          }
        }

        val wideIndices = (0 until itemCount).filterNot { isCompact[it] }
        if (wideIndices.size == 1) {
          val idx = wideIndices[0]
          placeables[idx] = measurables[idx].measure(
            childBaseConstraints.copy(maxWidth = remainingForWide),
          )
        } else if (wideIndices.size > 1) {
          val unknownWide = wideIndices.filter { intrinsics[it] < 0 }
          val knownWide = wideIndices.filter { intrinsics[it] >= 0 }

          if (unknownWide.isEmpty()) {
            val totalKnownDesired = knownWide.sumOf { intrinsics[it].toLong() }
            if (totalKnownDesired <= remainingForWide) {
              val spare = (remainingForWide - totalKnownDesired.toInt()).coerceAtLeast(0)
              val slackEach = spare / knownWide.size
              val slackRem = spare % knownWide.size
              knownWide.forEachIndexed { pos, idx ->
                val itemMax = intrinsics[idx] + slackEach + if (pos < slackRem) 1 else 0
                placeables[idx] = measurables[idx].measure(
                  childBaseConstraints.copy(maxWidth = itemMax),
                )
              }
            } else {
              val wideAllocs = allocateProportionallyWithFloor(
                totalBudget = remainingForWide,
                floorPx = minSlotPx,
                targets = IntArray(wideIndices.size) { pos ->
                  minOf(intrinsics[wideIndices[pos]], remainingForWide)
                },
              )
              wideIndices.forEachIndexed { pos, idx ->
                placeables[idx] = measurables[idx].measure(
                  childBaseConstraints.copy(maxWidth = wideAllocs[pos]),
                )
              }
            }
          } else {
            val fairEstimate = maxOf(minSlotPx, remainingForWide / wideIndices.size)
            val combinedTargets = IntArray(wideIndices.size) { pos ->
              val raw = intrinsics[wideIndices[pos]]
              if (raw >= 0) minOf(raw, remainingForWide) else fairEstimate
            }
            val totalEstimated = combinedTargets.sumOf { it.toLong() }
            if (totalEstimated <= remainingForWide) {
              val spare = (remainingForWide - totalEstimated.toInt()).coerceAtLeast(0)
              val slackPerItem = spare / wideIndices.size
              var budgetLeft = remainingForWide
              knownWide.forEach { idx ->
                val maxForKnown = minOf(budgetLeft, intrinsics[idx] + slackPerItem)
                val measured = measurables[idx].measure(
                  childBaseConstraints.copy(maxWidth = maxForKnown),
                )
                placeables[idx] = measured
                budgetLeft = (budgetLeft - measured.width).coerceAtLeast(0)
              }
              val unknownAllocs = distributeProportional(
                totalBudget = budgetLeft,
                weights = IntArray(unknownWide.size) { 1 },
                preferIndices = unknownWide.indices.toList(),
              )
              unknownWide.forEachIndexed { pos, idx ->
                placeables[idx] = measurables[idx].measure(
                  childBaseConstraints.copy(maxWidth = unknownAllocs[pos]),
                )
              }
            } else {
              val wideAllocs = allocateProportionallyWithFloor(
                totalBudget = remainingForWide,
                floorPx = minSlotPx,
                targets = combinedTargets,
              )
              var actualUnknownWidth = 0
              unknownWide.forEach { idx ->
                val pos = wideIndices.indexOf(idx)
                val measured = measurables[idx].measure(
                  childBaseConstraints.copy(maxWidth = wideAllocs[pos]),
                )
                placeables[idx] = measured
                actualUnknownWidth += measured.width
              }
              val remainingForKnown = (remainingForWide - actualUnknownWidth).coerceAtLeast(0)
              if (knownWide.isNotEmpty()) {
                val totalKnownDesired = knownWide.sumOf { intrinsics[it].toLong() }
                if (totalKnownDesired <= remainingForKnown) {
                  val spare = (remainingForKnown - totalKnownDesired.toInt()).coerceAtLeast(0)
                  val slackEach = spare / knownWide.size
                  val slackRem = spare % knownWide.size
                  knownWide.forEachIndexed { pos, idx ->
                    val itemMax = intrinsics[idx] + slackEach + if (pos < slackRem) 1 else 0
                    placeables[idx] = measurables[idx].measure(
                      childBaseConstraints.copy(maxWidth = itemMax),
                    )
                  }
                } else {
                  val effectiveFloor = minOf(minSlotPx, remainingForKnown / knownWide.size)
                  val knownAllocs = allocateProportionallyWithFloor(
                    totalBudget = remainingForKnown,
                    floorPx = effectiveFloor,
                    targets = IntArray(knownWide.size) { pos ->
                      minOf(intrinsics[knownWide[pos]], remainingForKnown)
                    },
                  )
                  knownWide.forEachIndexed { pos, idx ->
                    placeables[idx] = measurables[idx].measure(
                      childBaseConstraints.copy(maxWidth = knownAllocs[pos]),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    val resolvedPlaceables = placeables.map { requireNotNull(it) }
    val totalContentWidth =
      resolvedPlaceables.sumOf { it.width } + spacingPx * (resolvedPlaceables.size - 1)
    val totalWidth = if (maxTotalWidthPx == Constraints.Infinity) {
      maxOf(constraints.minWidth, totalContentWidth)
    } else {
      totalContentWidth.coerceIn(
        constraints.minWidth.coerceAtMost(maxTotalWidthPx),
        maxTotalWidthPx,
      )
    }
    val totalHeight = resolvedPlaceables
      .maxOf { it.height }
      .coerceIn(constraints.minHeight, constraints.maxHeight)

    layout(totalWidth, totalHeight) {
      var x = 0
      resolvedPlaceables.forEachIndexed { index, placeable ->
        val parentData = measurables[index].parentData as? TrailingRowParentData
        val align = parentData?.verticalAlignment ?: Alignment.CenterVertically
        val y = align.align(placeable.height, totalHeight)
        placeable.placeRelative(x, y)
        x += placeable.width + spacingPx
      }
    }
  }
}

private fun allocateProportionallyWithFloor(
  totalBudget: Int,
  floorPx: Int,
  targets: IntArray,
): IntArray {
  val count = targets.size
  if (count == 0) return IntArray(0)
  val effectiveFloor = minOf(floorPx, totalBudget / count).coerceAtLeast(0)
  val result = IntArray(count) { effectiveFloor }
  val remaining = (totalBudget - effectiveFloor * count).coerceAtLeast(0)
  if (remaining == 0) return result

  val excessWeights = IntArray(count) { i ->
    (targets[i] - effectiveFloor).coerceAtLeast(0)
  }
  val totalWeight = excessWeights.sumOf { it.toLong() }
  if (totalWeight <= 0L) {
    val each = remaining / count
    val rem = remaining % count
    for (i in 0 until count) {
      result[i] += each + if (i < rem) 1 else 0
    }
    return result
  }

  var distributed = 0
  for (i in 0 until count) {
    val share = (remaining.toLong() * excessWeights[i] / totalWeight).toInt()
    result[i] += share
    distributed += share
  }
  var leftover = remaining - distributed
  for (i in 0 until count) {
    if (leftover <= 0) break
    if (excessWeights[i] > 0) {
      result[i]++
      leftover--
    }
  }
  var cursor = 0
  while (leftover > 0) {
    result[cursor % count]++
    leftover--
    cursor++
  }
  return result
}

private fun distributeProportional(
  totalBudget: Int,
  weights: IntArray,
  preferIndices: List<Int>,
): IntArray {
  val count = weights.size
  if (count == 0) return IntArray(0)
  val result = IntArray(count)
  if (totalBudget <= 0) return result
  val totalWeight = weights.sumOf { it.toLong() }
  if (totalWeight <= 0L) {
    val each = totalBudget / count
    val rem = totalBudget % count
    for (i in 0 until count) {
      result[i] = each + if (i < rem) 1 else 0
    }
    return result
  }
  var distributed = 0
  for (i in 0 until count) {
    val share = (totalBudget.toLong() * weights[i] / totalWeight).toInt()
    result[i] = share
    distributed += share
  }
  var leftover = totalBudget - distributed
  for (idx in preferIndices) {
    if (leftover <= 0) break
    result[idx]++
    leftover--
  }
  var cursor = 0
  while (leftover > 0) {
    result[cursor % count]++
    leftover--
    cursor++
  }
  return result
}

/**
 * Standardized empty / filtered-empty card with icon badge, copy, and responsive action row.
 */
@Composable
fun StudioEmptyStateCard(
  icon: ImageVector,
  title: String,
  subtitle: String,
  modifier: Modifier = Modifier,
  primaryActionLabel: String? = null,
  onPrimaryAction: (() -> Unit)? = null,
  primaryTestTag: String? = null,
  secondaryActionLabel: String? = null,
  onSecondaryAction: (() -> Unit)? = null,
  secondaryTestTag: String? = null,
) {
  val hasPrimary = !primaryActionLabel.isNullOrBlank() && onPrimaryAction != null
  val hasSecondary = !secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null

  StudioHairlineCard(modifier = modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(StudioSpacing.xl),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
    ) {
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        modifier = Modifier.size(56.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
          )
        }
      }
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      if (hasPrimary && hasSecondary) {
        Spacer(Modifier.height(StudioSpacing.xxs))
        ResponsiveActionRow(
          primary = { rowMod ->
            ExpressivePrimaryButton(
              text = primaryActionLabel,
              onClick = onPrimaryAction,
              modifier = rowMod.let { if (primaryTestTag != null) it.testTag(primaryTestTag) else it },
            )
          },
          secondary = { rowMod ->
            ExpressiveOutlinedPillButton(
              text = secondaryActionLabel,
              onClick = onSecondaryAction,
              modifier = rowMod.let { if (secondaryTestTag != null) it.testTag(secondaryTestTag) else it },
            )
          },
        )
      } else if (hasPrimary) {
        Spacer(Modifier.height(StudioSpacing.xxs))
        ExpressivePrimaryButton(
          text = primaryActionLabel,
          onClick = onPrimaryAction,
          modifier = if (primaryTestTag != null) Modifier.testTag(primaryTestTag) else Modifier,
        )
      } else if (hasSecondary) {
        Spacer(Modifier.height(StudioSpacing.xxs))
        ExpressiveOutlinedPillButton(
          text = secondaryActionLabel,
          onClick = onSecondaryAction,
          modifier = if (secondaryTestTag != null) Modifier.testTag(secondaryTestTag) else Modifier,
        )
      }
    }
  }
}

/**
 * Standardized multi-step / streaming / download progress row with wavy bar and cancel button.
 */
@Composable
@Deprecated("Use StudioOperationPresenter with OperationPlacement.BENEATH_QUEUE_ITEM.")
fun StudioAsyncTaskRow(
  title: String,
  detail: String? = null,
  progressFraction: Float? = null,
  onCancel: (() -> Unit)? = null,
  cancelLabel: String = "Cancel",
  modifier: Modifier = Modifier,
  cancelTestTag: String? = null,
) {
  val safeProgress = progressFraction?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!detail.isNullOrBlank()) {
          Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      if (safeProgress != null) {
        val percent = (safeProgress * 100f).roundToInt()
        Text(
          text = "$percent%",
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.SemiBold,
          color = studioInfoAccent(),
        )
      }
    }
    ExpressiveWavyProgressBar(
      progress = safeProgress,
      modifier = Modifier.fillMaxWidth(),
    )
    if (onCancel != null) {
      Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
      ) {
        ExpressiveOutlinedPillButton(
          text = cancelLabel,
          onClick = onCancel,
          icon = Icons.Outlined.Close,
          modifier = if (cancelTestTag != null) Modifier.testTag(cancelTestTag) else Modifier,
        )
      }
    }
  }
}

/**
 * Places two actions side-by-side when width and intrinsic label widths allow,
 * or stacks vertically on <360dp / fontScale >= 1.3f / intrinsic overflow.
 */
@Composable
fun ResponsiveActionRow(
  modifier: Modifier = Modifier,
  primary: @Composable (Modifier) -> Unit,
  secondary: @Composable (Modifier) -> Unit,
) {
  BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    val hasBoundedWidth = constraints.hasBoundedWidth
    val forceStack = !hasBoundedWidth || maxWidth < 360.dp || LocalDensity.current.fontScale >= 1.3f
    val spacing = StudioSpacing.xs
    val slotModifier = if (hasBoundedWidth) Modifier.fillMaxWidth() else Modifier
    Layout(
      modifier = Modifier.fillMaxWidth(),
      content = {
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
          primary(slotModifier)
        }
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
          secondary(slotModifier)
        }
      },
    ) { measurables, layoutConstraints ->
      val spacingPx = spacing.roundToPx()
      val hasBounded = layoutConstraints.hasBoundedWidth
      val halfWidth = if (hasBounded) {
        ((layoutConstraints.maxWidth - spacingPx).coerceAtLeast(0)) / 2
      } else {
        0
      }
      val primaryMeasurable = measurables[0]
      val secondaryMeasurable = measurables[1]
      val primaryIntrinsic = runCatching {
        primaryMeasurable.maxIntrinsicWidth(Constraints.Infinity)
      }.getOrNull()
      val secondaryIntrinsic = runCatching {
        secondaryMeasurable.maxIntrinsicWidth(Constraints.Infinity)
      }.getOrNull()
      val shouldStack = forceStack ||
        !hasBounded ||
        primaryIntrinsic == null ||
        secondaryIntrinsic == null ||
        primaryIntrinsic > halfWidth ||
        secondaryIntrinsic > halfWidth

      if (shouldStack) {
        val itemConstraints = layoutConstraints.copy(minWidth = 0, minHeight = 0)
        val primaryPlaceable = primaryMeasurable.measure(itemConstraints)
        val secondaryPlaceable = secondaryMeasurable.measure(itemConstraints)
        val totalWidth = maxOf(
          layoutConstraints.minWidth,
          maxOf(primaryPlaceable.width, secondaryPlaceable.width),
        )
        val totalHeight = maxOf(
          layoutConstraints.minHeight,
          primaryPlaceable.height + spacingPx + secondaryPlaceable.height,
        )
        layout(totalWidth, totalHeight) {
          primaryPlaceable.placeRelative(0, 0)
          secondaryPlaceable.placeRelative(0, primaryPlaceable.height + spacingPx)
        }
      } else {
        val itemConstraints = Constraints(
          minWidth = halfWidth,
          maxWidth = halfWidth,
          minHeight = 0,
          maxHeight = layoutConstraints.maxHeight,
        )
        val primaryPlaceable = primaryMeasurable.measure(itemConstraints)
        val secondaryPlaceable = secondaryMeasurable.measure(itemConstraints)
        val rowHeight = maxOf(
          layoutConstraints.minHeight,
          maxOf(primaryPlaceable.height, secondaryPlaceable.height),
        )
        val totalWidth = maxOf(layoutConstraints.minWidth, layoutConstraints.maxWidth)
        layout(totalWidth, rowHeight) {
          val primaryY = (rowHeight - primaryPlaceable.height) / 2
          val secondaryY = (rowHeight - secondaryPlaceable.height) / 2
          primaryPlaceable.placeRelative(0, primaryY)
          secondaryPlaceable.placeRelative(halfWidth + spacingPx, secondaryY)
        }
      }
    }
  }
}

/**
 * Concise explanatory caption placed directly below disabled controls.
 */
@Composable
fun StudioDisabledHintCaption(
  text: String,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Icon(
      imageVector = Icons.Outlined.Info,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(14.dp),
    )
    Text(
      text = text,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
  Canvas(modifier = modifier.clipToBounds()) {
    if (amplitudes.isEmpty()) {
      val lineH = 2.dp.toPx()
      drawRoundRect(
        color = inactiveColor.copy(alpha = 0.5f),
        topLeft = Offset(0f, (size.height - lineH) / 2f),
        size = Size(size.width, lineH),
        cornerRadius = CornerRadius(lineH / 2f, lineH / 2f),
      )
      return@Canvas
    }
    if (size.width <= 0f || size.height <= 0f) return@Canvas
    val samples = amplitudes
    val barCount = samples.size.coerceAtLeast(1)
    val step = size.width / barCount.toFloat()
    val maxGap = 4.dp.toPx()
    val gap = minOf(maxGap, step * 0.38f)
    val barWidth = (step - gap).coerceAtLeast(1.dp.toPx().coerceAtMost(step))
    val totalDrawnWidth = barCount * barWidth + (barCount - 1) * gap
    val startOffset = ((size.width - totalDrawnWidth) / 2f).coerceAtLeast(0f)
    val centerY = size.height / 2f

    samples.forEachIndexed { index, rawAmp ->
      val amp = rawAmp.coerceIn(0.08f, 1f)
      val barHeight = size.height * amp
      val x = startOffset + index * (barWidth + gap)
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

@Composable
@Deprecated("Use StudioUnderlineTabs, which is token-driven.")
fun <T> StudioUnderlineTabBar(
  options: List<T>,
  selectedOption: T,
  labelProvider: (T) -> String,
  onSelect: (T) -> Unit,
  modifier: Modifier = Modifier,
  testTagPrefix: String? = null,
  largeStyle: Boolean = false,
) {
  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .selectableGroup(),
      horizontalArrangement = Arrangement.spacedBy(22.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      options.forEachIndexed { idx, option ->
        val selected = option == selectedOption
        val activeColor = MaterialTheme.colorScheme.primary
        val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
        Column(
          modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clickable { onSelect(option) }
            .semantics {
              this.selected = selected
              this.role = Role.Tab
            }
            .let { base ->
              if (testTagPrefix != null) base.testTag("${testTagPrefix}_${idx}") else base
            }
            .padding(vertical = 8.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            text = labelProvider(option),
            style = if (largeStyle) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) activeColor else inactiveColor,
            maxLines = 1,
            softWrap = false,
          )
          Spacer(Modifier.height(6.dp))
          Box(
            modifier = Modifier
              .width(32.dp)
              .height(2.dp)
              .background(if (selected) activeColor else Color.Transparent),
          )
        }
      }
    }
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(1.dp)
        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    )
  }
}

@Composable
fun StudioRadioOptionRow(
  title: String,
  subtitle: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  trailingActionText: String? = null,
  trailingActionColor: Color = MaterialTheme.colorScheme.primary,
  onTrailingActionClick: (() -> Unit)? = null,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .defaultMinSize(minHeight = 48.dp)
      .clickable(onClick = onClick)
      .padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      val ringColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
      Box(
        modifier = Modifier
          .size(18.dp)
          .border(2.dp, ringColor, CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        if (selected) {
          Box(
            modifier = Modifier
              .size(9.dp)
              .background(ringColor, CircleShape),
          )
        }
      }
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    if (!trailingActionText.isNullOrBlank() && onTrailingActionClick != null) {
      Text(
        text = trailingActionText,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = trailingActionColor,
        modifier = Modifier
          .clickable(onClick = onTrailingActionClick)
          .padding(horizontal = 8.dp, vertical = 6.dp),
      )
    }
  }
}
