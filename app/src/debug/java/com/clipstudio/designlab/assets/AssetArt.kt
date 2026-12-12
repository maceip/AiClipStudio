package com.clipstudio.designlab.assets

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * Deterministic procedural thumbnail art for concept assets — a real rendering
 * keyed off the asset id so every generated tile is visually distinct without
 * shipping image files.
 */
fun assetArtBrush(id: String): Brush {
  val h = abs(id.hashCode())
  val hue1 = (h % 360).toFloat()
  val hue2 = (hue1 + 52f) % 360f
  return Brush.linearGradient(
    listOf(
      Color.hsl(hue1, 0.52f, 0.48f),
      Color.hsl(hue2, 0.58f, 0.30f),
    ),
  )
}

val assetTabTitles = listOf("B-Roll", "Overlays", "Outfits")
