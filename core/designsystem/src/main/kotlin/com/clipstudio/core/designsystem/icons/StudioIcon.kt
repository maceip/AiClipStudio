package com.clipstudio.core.designsystem.icons

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.studioColors

private const val GLYPH_VIEWPORT = 24f

/**
 * Builds the [ImageVector] for [glyph].
 *
 * The glyphs are 24 dp on a 24 unit canvas with a 2 dp round stroke. The object layer is drawn in
 * [objectColor] and the operation layer in [operationColor]; pass the same colour for both to get
 * the one-colour version the style guide asks for on filled actions.
 */
fun studioGlyphVector(
  glyph: StudioGlyph,
  objectColor: Color,
  operationColor: Color,
): ImageVector {
  val builder = ImageVector.Builder(
    name = "StudioGlyph.${glyph.name}",
    defaultWidth = GLYPH_VIEWPORT.dp,
    defaultHeight = GLYPH_VIEWPORT.dp,
    viewportWidth = GLYPH_VIEWPORT,
    viewportHeight = GLYPH_VIEWPORT,
  )
  val parser = PathParser()
  glyph.objectPathData.forEach { data ->
    builder.addPath(
      pathData = parser.pathStringToNodes(data),
      stroke = SolidColor(objectColor),
      strokeLineWidth = 2f,
      strokeLineCap = StrokeCap.Round,
      strokeLineJoin = StrokeJoin.Round,
    )
  }
  glyph.operationPathData.forEach { data ->
    builder.addPath(
      pathData = parser.pathStringToNodes(data),
      stroke = SolidColor(operationColor),
      strokeLineWidth = 2f,
      strokeLineCap = StrokeCap.Round,
      strokeLineJoin = StrokeJoin.Round,
    )
  }
  return builder.build()
}

/**
 * Draws one editor glyph.
 *
 * @param contentDescription defaults to the glyph's spoken action name, which the style guide
 *   requires for every icon.
 */
@Composable
fun StudioIcon(
  glyph: StudioGlyph,
  modifier: Modifier = Modifier,
  contentDescription: String? = glyph.spokenName,
  objectColor: Color = studioColors().ink,
  operationColor: Color = studioColors().accent,
  size: Dp = StudioSize.icon,
) {
  val vector = remember(glyph, objectColor, operationColor) {
    studioGlyphVector(glyph, objectColor, operationColor)
  }
  Icon(
    imageVector = vector,
    contentDescription = contentDescription,
    tint = Color.Unspecified,
    modifier = modifier.size(size),
  )
}
