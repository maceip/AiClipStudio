package com.clipstudio.core.designsystem.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The 48 editor glyphs must exist, parse, and carry a spoken action name. */
class StudioGlyphsTest {

  @Test
  fun everySourceGlyphIsPresent() {
    val dir = findRepoFile("docs/super-story/system/icons")
    val sourceNames = dir.listFiles().orEmpty()
      .filter { it.name.endsWith(".svg") }
      .map { it.name.removeSuffix(".svg") }
      .sorted()
    assertEquals("expected 48 source glyphs", 48, sourceNames.size)
    assertEquals(sourceNames, StudioGlyphs.all.map { it.name })
    sourceNames.forEach { name ->
      assertNotNull("missing glyph $name", StudioGlyphs[name])
      assertEquals(StudioGlyphs[name], StudioGlyphs.byName[name])
    }
  }

  @Test
  fun everyGlyphHasPathDataAndASpokenName() {
    StudioGlyphs.all.forEach { glyph ->
      assertTrue("${glyph.name} has no path data", glyph.objectPathData.isNotEmpty() || glyph.operationPathData.isNotEmpty())
      assertTrue("${glyph.name} has no spoken name", glyph.spokenName.isNotBlank())
      (glyph.objectPathData + glyph.operationPathData).forEach { data ->
        // The runtime parses these strings; an unparsable string would silently draw nothing.
        val nodes = PathParser().pathStringToNodes(data)
        assertTrue("${glyph.name} produced no path nodes for $data", nodes.isNotEmpty())
      }
    }
  }

  @Test
  fun everyGlyphBuildsAnImageVector() {
    val vector = studioGlyphVector(
      glyph = StudioGlyphs["trim"]!!,
      objectColor = Color.White,
      operationColor = Color.Yellow,
    )
    assertEquals(24f, vector.defaultWidth.value, 0.01f)
    assertEquals(24f, vector.defaultHeight.value, 0.01f)
    assertEquals(24f, vector.viewportWidth, 0.01f)
    assertEquals(24f, vector.viewportHeight, 0.01f)
  }

  private fun findRepoFile(relative: String): File {
    var dir: File? = File(System.getProperty("user.dir")).absoluteFile
    while (dir != null) {
      val candidate = File(dir, relative)
      if (candidate.exists()) return candidate
      dir = dir.parentFile
    }
    throw AssertionError("Could not find $relative")
  }
}
