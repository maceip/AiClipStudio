package com.clipstudio.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the generated tokens against docs/super-story/system/tokens.json.
 *
 * The dark scheme must be the file verbatim. The light scheme is derived, so it is checked against
 * the contrast rules the style guide states instead of against literal values.
 */
class StudioTokensParityTest {

  private val tokens: Map<String, Any> by lazy {
    val file = findRepoFile("docs/super-story/system/tokens.json")
    // The generator and this test read the same JSON; a tiny reader keeps the module dependency-free.
    parseJsonObject(file.readText())
  }

  @Test
  fun darkSchemeMatchesTokensJsonVerbatim() {
    val color = tokens["color"] as Map<*, *>
    val dark = StudioDarkColors
    assertEquals(color["canvas"], hexOf(dark.canvas))
    assertEquals(color["surface"], hexOf(dark.surface))
    assertEquals(color["raised"], hexOf(dark.raised))
    assertEquals(color["ink"], hexOf(dark.ink))
    assertEquals(color["muted"], hexOf(dark.muted))
    assertEquals(color["divider"], hexOf(dark.divider))
    assertEquals(color["outline"], hexOf(dark.outline))
    assertEquals(color["accent"], hexOf(dark.accent))
    assertEquals(color["pressed"], hexOf(dark.pressed))
    assertEquals(color["onAccent"], hexOf(dark.onAccent))
    assertEquals(color["success"], hexOf(dark.success))
    assertEquals(color["warning"], hexOf(dark.warning))
    assertEquals(color["error"], hexOf(dark.error))
    // tokens.json writes the scrim as #RRGGBBAA.
    assertEquals(color["scrim"], rrggbbaaOf(dark.scrim))
  }

  @Test
  fun typeScaleMatchesTokensJson() {
    val type = tokens["typeSp"] as Map<*, *>
    val styles = mapOf(
      "question" to StudioType.question,
      "transcript" to StudioType.transcript,
      "title" to StudioType.title,
      "script" to StudioType.script,
      "body" to StudioType.body,
      "action" to StudioType.action,
      "helper" to StudioType.helper,
      "time" to StudioType.time,
    )
    styles.forEach { (name, style) ->
      val triple = type[name] as List<*>
      assertEquals("$name size", (triple[0] as Number).toFloat(), style.fontSize.value, 0.01f)
      assertEquals("$name line height", (triple[1] as Number).toFloat(), style.lineHeight.value, 0.01f)
      assertEquals("$name weight", (triple[2] as Number).toInt(), style.fontWeight?.weight)
    }
    // Time uses tabular figures.
    assertEquals("tnum", StudioType.time.fontFeatureSettings)
  }

  @Test
  fun spacingRadiusSizeAndMotionMatchTokensJson() {
    val space = tokens["spaceDp"] as List<*>
    assertEquals(space.size, 8)
    assertEquals(4f, StudioSpace.s4.value, 0.01f)
    assertEquals(48f, StudioSpace.s48.value, 0.01f)

    val radius = tokens["radiusDp"] as Map<*, *>
    assertEquals((radius["thumbnail"] as Number).toFloat(), StudioRadius.thumbnail.value, 0.01f)
    assertEquals((radius["action"] as Number).toFloat(), StudioRadius.action.value, 0.01f)
    assertEquals((radius["preview"] as Number).toFloat(), StudioRadius.preview.value, 0.01f)
    assertEquals((radius["sheetTop"] as Number).toFloat(), StudioRadius.sheetTop.value, 0.01f)

    val size = tokens["sizeDp"] as Map<*, *>
    assertEquals((size["hairline"] as Number).toFloat(), StudioSize.hairline.value, 0.01f)
    assertEquals((size["progress"] as Number).toFloat(), StudioSize.progress.value, 0.01f)
    assertEquals((size["focus"] as Number).toFloat(), StudioSize.focus.value, 0.01f)
    assertEquals((size["icon"] as Number).toFloat(), StudioSize.icon.value, 0.01f)
    assertEquals((size["iconStroke"] as Number).toFloat(), StudioSize.iconStroke.value, 0.01f)
    assertEquals((size["minTarget"] as Number).toFloat(), StudioSize.minTarget.value, 0.01f)
    assertEquals((size["actionMin"] as Number).toFloat(), StudioSize.actionMin.value, 0.01f)
    assertEquals((size["rowMin"] as Number).toFloat(), StudioSize.rowMin.value, 0.01f)
    assertEquals((size["mic"] as Number).toFloat(), StudioSize.mic.value, 0.01f)
    assertEquals((size["gutter"] as Number).toFloat(), StudioSize.gutter.value, 0.01f)
    assertEquals((size["trimGrip"] as Number).toFloat(), StudioSize.trimGrip.value, 0.01f)

    val motion = tokens["motionMs"] as Map<*, *>
    assertEquals((motion["press"] as Number).toInt(), StudioMotion.pressMs)
    assertEquals((motion["selection"] as Number).toInt(), StudioMotion.selectionMs)
    assertEquals((motion["sheet"] as Number).toInt(), StudioMotion.sheetMs)
    assertEquals((motion["progressDelay"] as Number).toInt(), StudioMotion.progressDelayMs)
    assertEquals((motion["indeterminate"] as Number).toInt(), StudioMotion.indeterminateMs)
  }

  @Test
  fun componentTokensResolveFromTheScheme() {
    val dark = studioComponentTokens(StudioDarkColors)
    assertEquals(StudioDarkColors.accent, dark.primaryFill)
    assertEquals(StudioDarkColors.onAccent, dark.primaryText)
    assertEquals(StudioSize.actionMin, dark.primaryHeight)
    assertEquals(StudioRadius.action, dark.primaryRadius)
    assertEquals(StudioDarkColors.success, dark.saveVoiceFill)
    assertEquals(StudioSize.minTarget, dark.saveVoiceMinHeight)
    assertEquals(StudioDarkColors.outline, dark.fieldUnderline)
    assertEquals(StudioDarkColors.accent, dark.fieldFocus)
    assertEquals(StudioDarkColors.divider, dark.progressTrack)
    assertEquals(StudioSize.progress, dark.progressHeight)
    assertEquals(StudioDarkColors.raised, dark.sheetFill)
    assertEquals(StudioRadius.sheetTop, dark.sheetTopRadius)
  }

  @Test
  fun darkSchemeMeetsTheStyleGuideContrastThresholds() {
    val canvas = StudioDarkColors.canvas.toArgb()
    val surface = StudioDarkColors.surface.toArgb()
    // Normal text at 4.5:1 or better.
    listOf(
      "ink" to StudioDarkColors.ink,
      "muted" to StudioDarkColors.muted,
      "success" to StudioDarkColors.success,
      "warning" to StudioDarkColors.warning,
      "error" to StudioDarkColors.error,
    ).forEach { (name, color) ->
      assertTrue(
        "$name must reach 4.5:1 on the canvas",
        contrastRatio(color, StudioDarkColors.canvas) >= 4.5,
      )
      assertTrue(
        "$name must reach 4.5:1 on the surface",
        contrastRatio(color, StudioDarkColors.surface) >= 4.5,
      )
    }
    // A meaningful control at 3:1 or better.
    assertTrue(
      "accent must reach 3:1 on the canvas",
      contrastRatio(StudioDarkColors.accent, StudioDarkColors.canvas) >= 3.0,
    )
    assertTrue(
      "onAccent must reach 4.5:1 on the accent fill",
      contrastRatio(StudioDarkColors.onAccent, StudioDarkColors.accent) >= 4.5,
    )
  }

  @Test
  fun derivedLightSchemeMeetsTheSameThresholds() {
    val canvas = StudioLightColors.canvas.toArgb()
    val surface = StudioLightColors.surface.toArgb()
    listOf(
      "ink" to StudioLightColors.ink,
      "muted" to StudioLightColors.muted,
      "success" to StudioLightColors.success,
      "warning" to StudioLightColors.warning,
      "error" to StudioLightColors.error,
    ).forEach { (name, color) ->
      assertTrue(
        "light $name must reach 4.5:1 on the canvas",
        contrastRatio(color, StudioLightColors.canvas) >= 4.5,
      )
      assertTrue(
        "light $name must reach 4.5:1 on the surface",
        contrastRatio(color, StudioLightColors.surface) >= 4.5,
      )
    }
    assertTrue(
      "light accent must reach 3:1 on the canvas",
      contrastRatio(StudioLightColors.accent, StudioLightColors.canvas) >= 3.0,
    )
    assertTrue(
      "light onAccent must reach 4.5:1 on the accent fill",
      contrastRatio(StudioLightColors.onAccent, StudioLightColors.accent) >= 4.5,
    )
    // The scrim stays the same on both schemes.
    assertEquals(StudioDarkColors.scrim, StudioLightColors.scrim)
  }

  private fun hexOf(color: Color): String =
    String.format("#%06X", 0xFFFFFF and color.toArgb())

  private fun rrggbbaaOf(color: Color): String {
    val argb = color.toArgb()
    return String.format("#%06X%02X", 0xFFFFFF and argb, (argb ushr 24) and 0xFF)
  }

  /** WCAG relative luminance contrast, computed here so the test does not depend on a helper. */
  private fun contrastRatio(a: Color, b: Color): Double {
    fun channel(value: Int): Double {
      val v = value / 255.0
      return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
    fun luminance(color: Color): Double {
      val argb = color.toArgb()
      return 0.2126 * channel((argb shr 16) and 0xFF) +
        0.7152 * channel((argb shr 8) and 0xFF) +
        0.0722 * channel(argb and 0xFF)
    }
    val la = luminance(a)
    val lb = luminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
  }

  private fun findRepoFile(relative: String): File {
    var dir: File? = File(System.getProperty("user.dir")).absoluteFile
    while (dir != null) {
      val candidate = File(dir, relative)
      if (candidate.exists()) return candidate
      dir = dir.parentFile
    }
    throw AssertionError("Could not find $relative from ${System.getProperty("user.dir")}")
  }

  /** Minimal JSON reader for the flat token document. */
  private fun parseJsonObject(text: String): Map<String, Any> {
    var index = 0

    fun skipSpace() {
      while (index < text.length && text[index].isWhitespace()) index++
    }

    fun readString(): String {
      skipSpace()
      require(text[index] == '"') { "expected a string at $index" }
      index++
      val builder = StringBuilder()
      while (text[index] != '"') {
        if (text[index] == '\\') index++
        builder.append(text[index])
        index++
      }
      index++
      return builder.toString()
    }

    fun expectChar(char: Char) {
      skipSpace()
      require(text[index] == char) { "expected $char at $index" }
      index++
    }

    fun readValue(): Any {
      skipSpace()
      return when (val char = text[index]) {
        '{' -> {
          index++
          val map = LinkedHashMap<String, Any>()
          skipSpace()
          if (text[index] == '}') {
            index++
            return map
          }
          while (true) {
            skipSpace()
            val key = readString()
            expectChar(':')
            map[key] = readValue()
            skipSpace()
            when (text[index]) {
              ',' -> index++
              '}' -> {
                index++
                return map
              }
              else -> error("unexpected ${text[index]} at $index")
            }
          }
        }
        '[' -> {
          index++
          val list = ArrayList<Any>()
          skipSpace()
          if (text[index] == ']') {
            index++
            return list
          }
          while (true) {
            list.add(readValue())
            skipSpace()
            when (text[index]) {
              ',' -> index++
              ']' -> {
                index++
                return list
              }
              else -> error("unexpected ${text[index]} at $index")
            }
          }
        }
        '"' -> readString()
        else -> {
          val start = index
          while (index < text.length && (text[index].isDigit() || text[index] == '.' || text[index] == '-' || text[index] == 'e' || text[index] == 'E')) {
            index++
          }
          require(start != index) { "unexpected $char at $index" }
          text.substring(start, index).toDouble()
        }
      }
    }

    return readValue() as Map<String, Any>
  }
}
