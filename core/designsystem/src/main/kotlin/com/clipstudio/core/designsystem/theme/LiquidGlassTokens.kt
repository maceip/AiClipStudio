package com.clipstudio.core.designsystem.theme

import android.os.Build
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop

/**
 * Bottom clearance in [Dp] reserved for the floating [StudioLiquidGlassDock] on `<840dp`
 * top-level tabs (`104.dp + navigationBars` bottom inset when dock is visible; `0.dp` on
 * sub-screens where dock is hidden and on `>=840dp` expanded viewports using the left rail).
 */
val LocalStudioBottomBarClearance = compositionLocalOf<Dp> { 0.dp }

/**
 * Returns true on real Android 13+ (API 33+) devices where AGSL RuntimeShader and
 * RenderEffect backdrop recording execute natively, and false on pre-API-33 or Robolectric JVMs.
 */
fun isLiquidGlassShaderSupported(): Boolean =
  Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    !Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

/**
 * Safely attaches `Modifier.layerBackdrop(backdrop)` when AGSL liquid glass is supported.
 * CRITICAL: Never place any `Modifier.drawBackdrop(...)` inside this composable's subtree.
 */
fun Modifier.studioBackdropSource(backdrop: LayerBackdrop?): Modifier =
  if (backdrop != null && isLiquidGlassShaderSupported()) {
    this.layerBackdrop(backdrop)
  } else {
    this
  }

object StudioLiquidGlassTokens {
  val DockBaseClearance: Dp = 104.dp
  val DockHeight: Dp = 64.dp
  val DockInnerLensHeight: Dp = 56.dp
  val DockMaxWidth: Dp = 340.dp
  val DockHorizontalMargin: Dp = 20.dp
  val DockBottomMargin: Dp = 16.dp

  val RailWidth: Dp = 84.dp
  val RailCornerRadius: Dp = 28.dp
  val RailMargin: Dp = 12.dp

  // Dark Mode (Obsidian Glass >= 4.5:1 foreground contrast)
  val DockObsidianTintDark = Color(0xFF0E1210).copy(alpha = 0.62f)
  val DockObsidianFallbackDark = Color(0xFF121518).copy(alpha = 0.92f)
  val DockFallbackBorderDark = ChartreuseTonalPalette.NeutralVariant30
  val InactiveTabContentDark = Color(0xFFD0D6CB)

  // Light Mode (Mineral Glass >= 4.5:1 foreground contrast)
  val DockMineralTintLight = Color(0xFFF5F7F4).copy(alpha = 0.68f)
  val DockMineralFallbackLight = Color(0xFFFAFBF9).copy(alpha = 0.94f)
  val DockFallbackBorderLight = ChartreuseTonalPalette.NeutralVariant80
  val InactiveTabContentLight = Color(0xFF343A30)
}
