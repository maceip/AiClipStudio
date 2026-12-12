package com.clipstudio.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.clipstudio.core.designsystem.theme.BodyFontFamily
import com.clipstudio.core.designsystem.theme.ChartreuseDeep
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioLiquidGlassTokens
import com.clipstudio.core.designsystem.theme.isLiquidGlassShaderSupported
import com.clipstudio.core.designsystem.theme.isStudioDarkTheme
import com.clipstudio.core.model.MotionPreference
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.RuntimeShader
import com.kyant.backdrop.asComposeShader
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

@Immutable
data class StudioNavDestinationItem(
  val id: String,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String = "nav_tab_${id.lowercase()}",
)

private val LocalStudioTabScale = compositionLocalOf { { 1f } }

private class StudioLiquidDragState(
  private val animationScope: CoroutineScope,
  initialValue: Float,
  private val valueRange: ClosedRange<Float>,
  private val reducedMotion: Boolean,
  private val pressedScale: Float = 78f / 56f,
) {
  private val valueSpec = spring(1f, 1000f, 0.001f)
  private val velocitySpec = spring(0.5f, 300f, 0.01f)
  private val pressSpec = spring(1f, 1000f, 0.001f)
  private val scaleXSpec = spring(0.6f, 250f, 0.001f)
  private val scaleYSpec = spring(0.7f, 250f, 0.001f)

  private val valueAnim = Animatable(initialValue, 0.001f)
  private val velocityAnim = Animatable(0f, 5f)
  private val pressProgressAnim = Animatable(0f, 0.001f)
  private val scaleXAnim = Animatable(1f, 0.001f)
  private val scaleYAnim = Animatable(1f, 0.001f)
  private val mutatorMutex = MutatorMutex()
  private val velocityTracker = VelocityTracker()

  val value: Float get() = valueAnim.value
  val targetValue: Float get() = valueAnim.targetValue
  val pressProgress: Float get() = pressProgressAnim.value
  val scaleX: Float get() = scaleXAnim.value
  val scaleY: Float get() = scaleYAnim.value
  val velocity: Float get() = velocityAnim.value

  fun press() {
    if (reducedMotion) return
    velocityTracker.resetTracking()
    animationScope.launch {
      launch { pressProgressAnim.animateTo(1f, pressSpec) }
      launch { scaleXAnim.animateTo(pressedScale, scaleXSpec) }
      launch { scaleYAnim.animateTo(pressedScale, scaleYSpec) }
    }
  }

  fun release(expectedTarget: Float? = null) {
    if (reducedMotion) return
    animationScope.launch {
      val goal = expectedTarget ?: targetValue
      if (value != goal) {
        val threshold = (valueRange.endInclusive - valueRange.start) * 0.025f
        snapshotFlow { valueAnim.value }
          .filter { abs(it - goal) < threshold }
          .first()
      }
      launch { pressProgressAnim.animateTo(0f, pressSpec) }
      launch { scaleXAnim.animateTo(1f, scaleXSpec) }
      launch { scaleYAnim.animateTo(1f, scaleYSpec) }
    }
  }

  fun scrubTo(newValue: Float, uptimeMillis: Long) {
    val clamped = newValue.coerceIn(valueRange)
    velocityTracker.addPosition(uptimeMillis, Offset(clamped, 0f))
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1f)
    val targetVel = velocityTracker.calculateVelocity().x / span
    animationScope.launch {
      if (reducedMotion) {
        valueAnim.snapTo(clamped)
        velocityAnim.snapTo(0f)
      } else {
        launch { valueAnim.animateTo(clamped, valueSpec) }
        launch { velocityAnim.animateTo(targetVel, velocitySpec) }
      }
    }
  }

  fun animateToIndex(index: Int) {
    val target = index.toFloat().coerceIn(valueRange)
    animationScope.launch {
      mutatorMutex.mutate {
        if (reducedMotion) {
          valueAnim.snapTo(target)
          velocityAnim.snapTo(0f)
          pressProgressAnim.snapTo(0f)
          scaleXAnim.snapTo(1f)
          scaleYAnim.snapTo(1f)
          return@mutate
        }
        press()
        launch { valueAnim.animateTo(target, valueSpec) }
        if (velocity != 0f) {
          launch { velocityAnim.animateTo(0f, velocitySpec) }
        }
        release(expectedTarget = target)
      }
    }
  }
}

private class StudioInteractiveHighlight(
  private val animationScope: CoroutineScope,
  private val reducedMotion: Boolean,
  private val shaderEnabled: Boolean,
  private val positionProvider: (Size, Offset) -> Offset,
) {
  private val pressSpec = spring(0.5f, 300f, 0.001f)
  private val posSpec = spring(0.5f, 300f, Offset.VisibilityThreshold)
  private val pressAnim = Animatable(0f, 0.001f)
  private val posAnim = Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)

  private val shader = if (shaderEnabled && !reducedMotion) {
    RuntimeShader(
      """
      uniform float2 size;
      layout(color) uniform half4 color;
      uniform float radius;
      uniform float2 position;

      half4 main(float2 coord) {
          float dist = distance(coord, position);
          float intensity = smoothstep(radius, radius * 0.5, dist);
          return color * intensity;
      }
      """.trimIndent(),
    )
  } else {
    null
  }

  fun onDragStart(pos: Offset) {
    if (reducedMotion) return
    animationScope.launch {
      launch { pressAnim.animateTo(1f, pressSpec) }
      launch { posAnim.snapTo(pos) }
    }
  }

  fun onDragMove(pos: Offset) {
    if (reducedMotion) return
    animationScope.launch { posAnim.snapTo(pos) }
  }

  fun onDragEnd(startPos: Offset) {
    if (reducedMotion) return
    animationScope.launch {
      launch { pressAnim.animateTo(0f, pressSpec) }
      launch { posAnim.animateTo(startPos, posSpec) }
    }
  }

  val modifier: Modifier = Modifier.drawWithContent {
    val progress = pressAnim.value
    if (progress > 0f && !reducedMotion) {
      if (shader != null) {
        drawRect(ChartreuseElectric.copy(alpha = 0.06f * progress), blendMode = BlendMode.Plus)
        val pos = positionProvider(size, posAnim.value)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setColorUniform("color", ChartreuseElectric.copy(alpha = 0.14f * progress))
        shader.setFloatUniform("radius", size.minDimension * 1.5f)
        shader.setFloatUniform(
          "position",
          pos.x.fastCoerceIn(0f, size.width),
          pos.y.fastCoerceIn(0f, size.height),
        )
        drawRect(ShaderBrush(shader.asComposeShader()), blendMode = BlendMode.Plus)
      } else {
        drawRect(ChartreuseElectric.copy(alpha = 0.14f * progress), blendMode = BlendMode.Plus)
      }
    }
    drawContent()
  }
}

/**
 * Floating obsidian-tinted, chartreuse-accented Liquid Glass navigation dock modeled after
 * Kyant0's `LiquidBottomTabs` for compact & medium viewports (`<840dp`, top-level routes ONLY).
 *
 * Render-tree contract: [backdrop] MUST record a sibling subtree (e.g., `NavDisplay`) strictly
 * disjoint from this dock composable to avoid `SIGSEGV` RenderNode recursion.
 */
@Composable
fun StudioLiquidGlassDock(
  destinations: List<StudioNavDestinationItem>,
  selectedId: String,
  onSelect: (String) -> Unit,
  backdrop: Backdrop? = null,
  modifier: Modifier = Modifier,
) {
  if (destinations.isEmpty()) return
  val isDark = isStudioDarkTheme()
  val motion = LocalStudioMotion.current
  val reducedMotion = motion.preference == MotionPreference.REDUCED
  val useAgslGlass = isLiquidGlassShaderSupported() && backdrop != null

  val selectedIndex = remember(destinations, selectedId) {
    destinations.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
  }
  val activeColor = if (isDark) ChartreuseElectric else ChartreuseDeep
  val inactiveColor = if (isDark) {
    StudioLiquidGlassTokens.InactiveTabContentDark
  } else {
    StudioLiquidGlassTokens.InactiveTabContentLight
  }
  val containerTint = if (isDark) {
    StudioLiquidGlassTokens.DockObsidianTintDark
  } else {
    StudioLiquidGlassTokens.DockMineralTintLight
  }
  val fallbackSurface = if (isDark) {
    StudioLiquidGlassTokens.DockObsidianFallbackDark
  } else {
    StudioLiquidGlassTokens.DockMineralFallbackLight
  }
  val fallbackBorder = if (isDark) {
    StudioLiquidGlassTokens.DockFallbackBorderDark
  } else {
    StudioLiquidGlassTokens.DockFallbackBorderLight
  }

  val tabsCount = destinations.size
  val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
  val animationScope = rememberCoroutineScope()

  Box(
    modifier = modifier
      .navigationBarsPadding()
      .padding(
        start = StudioLiquidGlassTokens.DockHorizontalMargin,
        end = StudioLiquidGlassTokens.DockHorizontalMargin,
        top = 8.dp,
        bottom = StudioLiquidGlassTokens.DockBottomMargin,
      )
      .widthIn(max = StudioLiquidGlassTokens.DockMaxWidth)
      .fillMaxWidth(),
    contentAlignment = Alignment.Center,
  ) {
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxWidth()
        .testTag("studio_liquid_glass_dock"),
      contentAlignment = Alignment.CenterStart,
    ) {
      val density = LocalDensity.current
      val tabWidth = with(density) {
        ((constraints.maxWidth.toFloat() - 8f.dp.toPx()).coerceAtLeast(1f)) / tabsCount
      }
      val offsetAnimation = remember { Animatable(0f) }
      val panelOffset by remember(density, reducedMotion) {
        derivedStateOf {
          if (reducedMotion) 0f else {
            val fraction = (offsetAnimation.value / constraints.maxWidth.coerceAtLeast(1)).fastCoerceIn(-1f, 1f)
            with(density) { 4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction)) }
          }
        }
      }

      val latestDestinations by androidx.compose.runtime.rememberUpdatedState(destinations)
      val latestOnSelect by androidx.compose.runtime.rememberUpdatedState(onSelect)
      val dragState = remember(animationScope, tabsCount, reducedMotion) {
        StudioLiquidDragState(
          animationScope = animationScope,
          initialValue = selectedIndex.toFloat(),
          valueRange = 0f..(tabsCount - 1).toFloat(),
          reducedMotion = reducedMotion,
        )
      }

      LaunchedEffect(selectedIndex) {
        dragState.animateToIndex(selectedIndex)
      }

      val highlight = remember(animationScope, reducedMotion, useAgslGlass) {
        StudioInteractiveHighlight(
          animationScope = animationScope,
          reducedMotion = reducedMotion,
          shaderEnabled = useAgslGlass,
        ) { size, _ ->
          Offset(
            if (isLtr) (dragState.value + 0.5f) * tabWidth + panelOffset
            else size.width - (dragState.value + 0.5f) * tabWidth + panelOffset,
            size.height / 2f,
          )
        }
      }

      val dockDragModifier = if (!reducedMotion) {
        Modifier.pointerInput(tabWidth, isLtr, tabsCount, dragState, highlight) {
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dragStarted = false
            val startPos = down.position
            horizontalDrag(down.id) { change ->
              val dx = change.positionChange().x
              if (!dragStarted && abs(change.position.x - startPos.x) > viewConfiguration.touchSlop) {
                dragStarted = true
                dragState.press()
                highlight.onDragStart(change.position)
              }
              if (dragStarted) {
                change.consume()
                val deltaTabs = dx / tabWidth * if (isLtr) 1f else -1f
                dragState.scrubTo(
                  newValue = (dragState.targetValue + deltaTabs).fastCoerceIn(0f, (tabsCount - 1).toFloat()),
                  uptimeMillis = change.uptimeMillis,
                )
                highlight.onDragMove(change.position)
                animationScope.launch { offsetAnimation.snapTo(offsetAnimation.value + dx) }
              }
            }
            if (dragStarted) {
              val snapped = dragState.targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
              dragState.animateToIndex(snapped)
              latestDestinations.getOrNull(snapped)?.let { latestOnSelect(it.id) }
              highlight.onDragEnd(startPos)
              animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f)) }
            }
          }
        }
      } else {
        Modifier
      }

      val tabSlotContent: @Composable RowScope.(tinted: Boolean, interactive: Boolean) -> Unit = { tinted, interactive ->
        destinations.forEachIndexed { index, item ->
          val isSelected = index == selectedIndex
          StudioDockTabSlot(
            item = item,
            selected = isSelected,
            tintColor = when {
              tinted -> activeColor
              isSelected -> activeColor
              else -> inactiveColor
            },
            interactive = interactive,
            onClick = {
              dragState.animateToIndex(index)
              latestOnSelect(item.id)
            },
          )
        }
      }

      if (useAgslGlass && backdrop != null) {
        val tabsBackdrop = rememberLayerBackdrop()

        // LAYER 1: Outer Liquid Glass Capsule (vibrancy + 8dp blur + 24dp edge lens + obsidian tint)
        CompositionLocalProvider(
          LocalStudioTabScale provides {
            if (reducedMotion) 1f else lerp(1f, 1.15f, dragState.pressProgress)
          },
        ) {
          Row(
            modifier = Modifier
              .then(dockDragModifier)
              .graphicsLayer { translationX = panelOffset }
              .drawBackdrop(
                backdrop = backdrop,
                shape = { Capsule() },
                effects = {
                  vibrancy()
                  blur(8f.dp.toPx())
                  lens(24f.dp.toPx(), 24f.dp.toPx())
                },
                highlight = { Highlight.Default.copy(alpha = 0.65f) },
                shadow = { Shadow(radius = 20.dp, color = Color.Black.copy(alpha = 0.42f)) },
                layerBlock = {
                  if (!reducedMotion) {
                    val scale = lerp(1f, 1f + 16f.dp.toPx() / size.width.coerceAtLeast(1f), dragState.pressProgress)
                    scaleX = scale
                    scaleY = scale
                  }
                },
                onDrawSurface = { drawRect(containerTint) },
              )
              .then(highlight.modifier)
              .height(StudioLiquidGlassTokens.DockHeight)
              .fillMaxWidth()
              .selectableGroup()
              .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            tabSlotContent(false, true)
          }

          // LAYER 2: Offscreen Chartreuse-tinted clone recorded into `tabsBackdrop` (no duplicate semantics or touch interception!)
          Row(
            modifier = Modifier
              .clearAndSetSemantics {}
              .alpha(0f)
              .layerBackdrop(tabsBackdrop)
              .graphicsLayer { translationX = panelOffset }
              .drawBackdrop(
                backdrop = backdrop,
                shape = { Capsule() },
                effects = {
                  val p = dragState.pressProgress
                  vibrancy()
                  blur(8f.dp.toPx())
                  lens(24f.dp.toPx() * p, 24f.dp.toPx() * p)
                },
                highlight = { Highlight.Default.copy(alpha = dragState.pressProgress) },
                onDrawSurface = { drawRect(containerTint) },
              )
              .then(highlight.modifier)
              .height(StudioLiquidGlassTokens.DockInnerLensHeight)
              .fillMaxWidth()
              .padding(horizontal = 4.dp)
              .graphicsLayer(colorFilter = ColorFilter.tint(activeColor)),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            tabSlotContent(true, false)
          }
        }

        // LAYER 3: Sliding Active Tab Jelly Glass Lens (rememberCombinedBackdrop + chromaticAberration)
        Box(
          modifier = Modifier
            .padding(horizontal = 4.dp)
            .graphicsLayer {
              translationX =
                if (isLtr) dragState.value * tabWidth + panelOffset
                else size.width - (dragState.value + 1f) * tabWidth + panelOffset
            }
            .drawBackdrop(
              backdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop),
              shape = { Capsule() },
              effects = {
                val p = dragState.pressProgress.coerceAtLeast(0.35f)
                lens(
                  refractionHeight = 10f.dp.toPx() * p,
                  refractionAmount = 14f.dp.toPx() * p,
                  chromaticAberration = true,
                )
              },
              highlight = {
                val p = dragState.pressProgress.coerceAtLeast(0.45f)
                Highlight.Default.copy(alpha = p)
              },
              shadow = {
                val p = dragState.pressProgress
                Shadow(radius = 12.dp, color = Color.Black.copy(alpha = 0.28f * p), alpha = p)
              },
              innerShadow = {
                val p = dragState.pressProgress
                InnerShadow(
                  radius = 8f.dp * p,
                  color = activeColor.copy(alpha = 0.28f * p),
                  alpha = p,
                )
              },
              layerBlock = {
                if (!reducedMotion) {
                  scaleX = dragState.scaleX
                  scaleY = dragState.scaleY
                  val vel = dragState.velocity / 10f
                  scaleX /= 1f - (vel * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                  scaleY *= 1f - (vel * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                }
              },
              onDrawSurface = {
                val p = dragState.pressProgress
                drawRect(activeColor.copy(alpha = 0.14f * (1f - 0.35f * p)))
                drawRect(Color.Black.copy(alpha = 0.03f * p))
              },
            )
            .height(StudioLiquidGlassTokens.DockInnerLensHeight)
            .fillMaxWidth(1f / tabsCount),
        )
      } else {
        // ROBOLECTRIC / PRE-API-33 SAFE FALLBACK: Exact Capsule() geometry & translucent Chartreuse indicator
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(StudioLiquidGlassTokens.DockHeight)
            .clip(Capsule())
            .background(fallbackSurface, Capsule())
            .border(1.dp, fallbackBorder, Capsule())
            .padding(4.dp),
          contentAlignment = Alignment.CenterStart,
        ) {
          Box(
            modifier = Modifier
              .graphicsLayer {
                translationX =
                  if (isLtr) dragState.value * tabWidth
                  else size.width - (dragState.value + 1f) * tabWidth
              }
              .height(StudioLiquidGlassTokens.DockInnerLensHeight)
              .fillMaxWidth(1f / tabsCount)
              .clip(Capsule())
              .background(activeColor.copy(alpha = 0.16f), Capsule()),
          )
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .fillMaxHeight()
              .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            tabSlotContent(false, true)
          }
        }
      }
    }
  }
}

@Composable
private fun RowScope.StudioDockTabSlot(
  item: StudioNavDestinationItem,
  selected: Boolean,
  tintColor: Color,
  interactive: Boolean = true,
  onClick: () -> Unit,
) {
  val motion = LocalStudioMotion.current
  val tabScale = LocalStudioTabScale.current
  val animatedTint by animateColorAsState(
    targetValue = tintColor,
    animationSpec = motion.effectsSpec(),
    label = "dock_tab_tint_${item.id}",
  )

  val interactiveModifier = if (interactive) {
    Modifier
      .clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = ripple(color = tintColor),
        onClick = onClick,
      )
      .semantics {
        this.selected = selected
        this.role = Role.Tab
        this.contentDescription = item.label
      }
      .testTag(item.testTag)
  } else {
    Modifier
  }

  Column(
    modifier = Modifier
      .weight(1f)
      .fillMaxHeight()
      .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
      .clip(Capsule())
      .then(interactiveModifier)
      .graphicsLayer {
        if (selected) {
          val s = tabScale()
          scaleX = s
          scaleY = s
        }
      },
    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
      imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
      contentDescription = null,
      tint = animatedTint,
      modifier = Modifier.size(20.dp),
    )
    Text(
      text = item.label,
      color = animatedTint,
      fontFamily = BodyFontFamily,
      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      fontSize = 11.sp,
      lineHeight = 13.sp,
      letterSpacing = (-0.15).sp,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/**
 * Left-anchored Liquid Glass navigation rail for expanded (`>=840dp`) tablet and desktop windows.
 * Uses `Kyant0/AndroidLiquidGlass` `drawBackdrop` with `RoundedRectangle(28.dp)` outside `NavDisplay`.
 */
@Composable
fun StudioLiquidGlassRail(
  destinations: List<StudioNavDestinationItem>,
  selectedId: String,
  onSelect: (String) -> Unit,
  backdrop: Backdrop? = null,
  modifier: Modifier = Modifier,
) {
  val isDark = isStudioDarkTheme()
  val motion = LocalStudioMotion.current
  val useAgslGlass = isLiquidGlassShaderSupported() && backdrop != null
  val railShape = remember { RoundedRectangle(StudioLiquidGlassTokens.RailCornerRadius) }
  val activeColor = if (isDark) ChartreuseElectric else ChartreuseDeep
  val inactiveColor = if (isDark) {
    StudioLiquidGlassTokens.InactiveTabContentDark
  } else {
    StudioLiquidGlassTokens.InactiveTabContentLight
  }
  val containerTint = if (isDark) {
    StudioLiquidGlassTokens.DockObsidianTintDark
  } else {
    StudioLiquidGlassTokens.DockMineralTintLight
  }
  val fallbackSurface = if (isDark) {
    StudioLiquidGlassTokens.DockObsidianFallbackDark
  } else {
    StudioLiquidGlassTokens.DockMineralFallbackLight
  }
  val fallbackBorder = if (isDark) {
    StudioLiquidGlassTokens.DockFallbackBorderDark
  } else {
    StudioLiquidGlassTokens.DockFallbackBorderLight
  }

  val railSurfaceModifier = if (useAgslGlass && backdrop != null) {
    Modifier.drawBackdrop(
      backdrop = backdrop,
      shape = { railShape },
      effects = {
        vibrancy()
        blur(8f.dp.toPx())
        lens(20f.dp.toPx(), 20f.dp.toPx(), chromaticAberration = true)
      },
      highlight = { Highlight.Default.copy(alpha = 0.65f) },
      shadow = { Shadow(radius = 20.dp, color = Color.Black.copy(alpha = 0.42f)) },
      onDrawSurface = { drawRect(containerTint) },
    )
  } else {
    Modifier
      .background(fallbackSurface, railShape)
      .border(1.dp, fallbackBorder, railShape)
  }

  Box(
    modifier = modifier
      .fillMaxHeight()
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(
        start = StudioLiquidGlassTokens.RailMargin,
        top = StudioLiquidGlassTokens.RailMargin,
        bottom = StudioLiquidGlassTokens.RailMargin,
        end = 4.dp,
      ),
  ) {
    Column(
      modifier = Modifier
        .width(StudioLiquidGlassTokens.RailWidth)
        .fillMaxHeight()
        .then(railSurfaceModifier)
        .clip(railShape)
        .verticalScroll(rememberScrollState())
        .selectableGroup()
        .padding(horizontal = 6.dp, vertical = 14.dp)
        .testTag("studio_liquid_glass_rail"),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
      destinations.forEach { item ->
        val selected = item.id == selectedId
        val tint by animateColorAsState(
          targetValue = if (selected) activeColor else inactiveColor,
          animationSpec = motion.effectsSpec(),
          label = "rail_tint_${item.id}",
        )
        val itemShape = remember { RoundedCornerShape(20.dp) }
        Surface(
          shape = itemShape,
          color = if (selected) activeColor.copy(alpha = 0.14f) else Color.Transparent,
          border = null,
          modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
            .clip(itemShape)
            .clickable { onSelect(item.id) }
            .semantics {
              this.selected = selected
              this.role = Role.Tab
              this.contentDescription = item.label
            }
            .testTag(item.testTag),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Icon(
              imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
              contentDescription = null,
              tint = tint,
              modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.height(3.dp))
            Text(
              text = item.label,
              color = tint,
              fontFamily = BodyFontFamily,
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
              fontSize = 11.sp,
              lineHeight = 13.sp,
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
