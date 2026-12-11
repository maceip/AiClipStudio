package com.clipstudio.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass

/**
 * Hides the floating tab bar while the page scrolls towards its end and brings it back on the way
 * up, so the bar never sits on top of the last controls of a page.
 */
class TabBarScrollVisibility : NestedScrollConnection {
  /** 0 = fully shown, 1 = fully hidden. */
  var hiddenFraction by mutableFloatStateOf(0f)
    private set

  fun show() {
    hiddenFraction = 0f
  }

  override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
    // consumed.y < 0: the content moved up (finger dragging up, reading further down the page).
    if (consumed.y < -SCROLL_SLOP_PX) hiddenFraction = 1f
    // Pulling down brings the bar back even when the list is already at its top.
    if (consumed.y > SCROLL_SLOP_PX || available.y > SCROLL_SLOP_PX) hiddenFraction = 0f
    return Offset.Zero
  }

  private companion object {
    const val SCROLL_SLOP_PX = 6f
  }
}

private val BarShape = RoundedCornerShape(32.dp)

@Composable
fun FloatingGlassTabBar(
  destinations: List<TopLevelDestination>,
  active: TopLevelDestination,
  hazeState: HazeState,
  hiddenFraction: Float,
  onSelect: (TopLevelDestination) -> Unit,
  modifier: Modifier = Modifier,
) {
  val hidden by animateFloatAsState(
    targetValue = hiddenFraction,
    animationSpec = spring(dampingRatio = 0.9f, stiffness = 380f),
    label = "tabBarHidden",
  )
  val glass = remember {
    GlassStyle.regular.then {
      shape(BarShape)
      tint(Color(0x66101410))
    }
  }
  Row(
    modifier = modifier
      .windowInsetsPadding(WindowInsets.navigationBars)
      .padding(horizontal = 16.dp, vertical = 10.dp)
      .graphicsLayer {
        translationY = hidden * (size.height + 48.dp.toPx())
        alpha = 1f - hidden
      }
      .widthIn(max = 560.dp)
      .clip(BarShape)
      .hazeGlass(input = HazeInput.Sources(hazeState), style = glass)
      .padding(horizontal = 6.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    destinations.forEach { dest ->
      val selected = dest == active
      val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
      Column(
        modifier = Modifier
          .weight(1f)
          .clip(RoundedCornerShape(24.dp))
          .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            role = Role.Tab,
            enabled = hidden < 0.5f,
          ) { onSelect(dest) }
          .semantics { this.selected = selected }
          .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(
          imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
          contentDescription = null,
          tint = tint,
        )
        Text(
          text = dest.label,
          style = MaterialTheme.typography.labelSmall,
          color = tint,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
