package com.clipstudio.feature.spark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SparkTextToolsTest {

  @Test
  fun splitSentencesKeepsPunctuationAndOrder() {
    val text = "This train runs on sunshine. Even after dark. At noon, solar panels charge the batteries."
    val spans = splitSentences(text)
    assertEquals(3, spans.size)
    assertEquals("This train runs on sunshine.", spans[0].text)
    assertEquals("Even after dark.", spans[1].text)
    assertEquals("At noon, solar panels charge the batteries.", spans[2].text)
    assertEquals(text, spans.joinToString(" ") { it.text })
  }

  @Test
  fun replaceSentenceLeavesEveryOtherSentenceUntouched() {
    val text = "At noon, solar panels charge the batteries. They store energy for later."
    val span = splitSentences(text)[0]
    val updated = replaceSentence(text, span, "At noon, solar panels charge batteries.")
    assertEquals("At noon, solar panels charge batteries. They store energy for later.", updated)
  }

  @Test
  fun splitSentenceHereAddsASentenceWithoutAddingABeat() {
    val text = "At noon, solar panels charge the batteries for the evening commute."
    val span = splitSentences(text)[0]
    val updated = splitSentenceAt(text, span, caret = null)
    val sentences = splitSentences(updated)
    assertEquals(2, sentences.size)
    assertTrue(sentences[0].text.endsWith("."))
    assertTrue(sentences[1].text.first().isUpperCase())
  }

  @Test
  fun splitSentenceAtACaretUsesTheWordBoundary() {
    val text = "At noon solar panels charge the batteries for later."
    val span = splitSentences(text)[0]
    val caret = text.indexOf("charge")
    val updated = splitSentenceAt(text, span, caret)
    assertEquals("At noon solar panels. Charge the batteries for later.", updated)
  }

  @Test
  fun onlyChangedWordsAreHighlighted() {
    val baseline = "At noon, solar panels charge the batteries."
    val current = "At noon, solar panels charge the cells."
    val ranges = changedWordRanges(baseline, current)
    assertEquals(1, ranges.size)
    assertEquals("cells.", current.substring(ranges[0].first, ranges[0].last + 1))
  }

  @Test
  fun aRemovedWordIsMarkedOnTheEarlierVersion() {
    val baseline = "At noon, solar panels charge the batteries."
    val current = "At noon, solar panels charge batteries."
    // Nothing is left to mark in the sentence as it stands now.
    assertTrue(changedWordRanges(baseline, current).isEmpty())
    // The earlier version shows exactly which word went.
    val earlier = changedWordRanges(current, baseline)
    assertEquals(1, earlier.size)
    assertEquals("the", baseline.substring(earlier[0].first, earlier[0].last + 1))
  }

  @Test
  fun unchangedTextHighlightsNothing() {
    assertTrue(changedWordRanges("Same words.", "Same words.").isEmpty())
  }

  @Test
  fun longBreathGroupIsOfferedSplit() {
    assertTrue(
      isLongBreathGroup(
        "At noon, solar panels charge the batteries that carry the evening commute all the way home.",
      ),
    )
    assertTrue(!isLongBreathGroup("Even after dark."))
  }

  @Test
  fun anglesParseIgnoresBulletsAndNumbering() {
    val parsed = SparkAngles.parse(
      """
      1. This train runs on sunshine after dark.
      - Where does solar power go at noon?
      • What powers your evening commute?
      """.trimIndent(),
    )
    assertEquals(3, parsed.size)
    assertEquals("This train runs on sunshine after dark.", parsed[0])
  }

  @Test
  fun anglesFallbackKeepsTheIdeaAndChangesOnlyTheEmphasis() {
    val proposals = SparkAngles.fallback("How can a train run on sunlight after dark?")
    assertEquals(3, proposals.size)
    assertTrue(proposals[0].contains("train", ignoreCase = true))
    assertTrue(proposals.none { it.isBlank() })
  }
}
