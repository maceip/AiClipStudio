package com.clipstudio.feature.spark

/**
 * Pure text tools for the Spark surface.
 *
 * Everything here is deterministic and side-effect free so the sentence editing, the changed-word
 * highlight and the opening proposals can be unit tested without a device or a model.
 */

/** One sentence inside a beat narration, with the character range it occupies. */
data class SentenceSpan(val text: String, val start: Int, val end: Int)

/** Splits a narration into sentences. Punctuation stays with its sentence; blank input yields none. */
fun splitSentences(text: String): List<SentenceSpan> {
  if (text.isBlank()) return emptyList()
  val spans = mutableListOf<SentenceSpan>()
  var start = 0
  var index = 0
  while (index < text.length) {
    val char = text[index]
    val endsSentence = char == '.' || char == '!' || char == '?'
    val nextIsBoundary = index + 1 >= text.length || text[index + 1].isWhitespace()
    if (endsSentence && nextIsBoundary) {
      val end = index + 1
      val slice = text.substring(start, end)
      val leading = slice.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
      val trimmedStart = start + leading
      if (trimmedStart < end) {
        spans += SentenceSpan(text.substring(trimmedStart, end), trimmedStart, end)
      }
      start = end
    }
    index++
  }
  if (start < text.length) {
    val slice = text.substring(start)
    val leading = slice.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
    val trimmedStart = start + leading
    if (trimmedStart < text.length) {
      spans += SentenceSpan(text.substring(trimmedStart), trimmedStart, text.length)
    }
  }
  return spans
}

/** Replaces one sentence of [text] with [replacement], keeping every other sentence untouched. */
fun replaceSentence(text: String, span: SentenceSpan, replacement: String): String {
  val before = text.substring(0, span.start)
  val after = text.substring(span.end)
  val needsSpaceAfter = after.isNotEmpty() && !after.first().isWhitespace() && replacement.isNotEmpty()
  return before + replacement.trim() + (if (needsSpaceAfter) " " else "") + after
}

/**
 * Splits one sentence into two at [caret] (a character offset inside [span]). Without a caret the
 * sentence is split at the word boundary nearest its middle. Splitting never adds a story beat.
 */
fun splitSentenceAt(text: String, span: SentenceSpan, caret: Int?): String {
  val sentence = span.text
  if (sentence.count { !it.isWhitespace() } < 2) return text
  val relative = (caret?.minus(span.start))?.coerceIn(1, sentence.length - 1)
  val boundary = relative?.takeIf { candidate ->
    candidate > 0 && candidate < sentence.length && !sentence[candidate].isWhitespace() &&
      sentence[candidate - 1].isWhitespace()
  } ?: midpointWordBoundary(sentence)
  if (boundary <= 0 || boundary >= sentence.length) return text
  val first = sentence.substring(0, boundary).trim()
  val second = sentence.substring(boundary).trim()
  if (first.isEmpty() || second.isEmpty()) return text
  val firstSentence = if (first.last() == '.' || first.last() == '!' || first.last() == '?') first else "$first."
  val secondSentence = second.replaceFirstChar { it.uppercase() }
  return replaceSentence(text, span, "$firstSentence $secondSentence")
}

private fun midpointWordBoundary(sentence: String): Int {
  val middle = sentence.length / 2
  var best = -1
  var bestDistance = Int.MAX_VALUE
  for (i in 1 until sentence.length) {
    if (sentence[i - 1].isWhitespace() && !sentence[i].isWhitespace()) {
      val distance = kotlin.math.abs(i - middle)
      if (distance < bestDistance) {
        best = i
        bestDistance = distance
      }
    }
  }
  return best
}

/** A word of [current] with the character range it occupies. */
private data class WordToken(val text: String, val start: Int, val end: Int)

private fun tokenize(text: String): List<WordToken> {
  val tokens = mutableListOf<WordToken>()
  var index = 0
  while (index < text.length) {
    if (text[index].isWhitespace()) {
      index++
      continue
    }
    val start = index
    while (index < text.length && !text[index].isWhitespace()) index++
    tokens += WordToken(text.substring(start, index), start, index)
  }
  return tokens
}

/**
 * The character ranges of [current] that differ from [baseline], word by word.
 *
 * Only the changed words are highlighted; an unchanged sentence highlights nothing.
 */
fun changedWordRanges(baseline: String, current: String): List<IntRange> {
  if (baseline == current) return emptyList()
  val before = tokenize(baseline)
  val after = tokenize(current)
  if (after.isEmpty()) return emptyList()
  val table = Array(before.size + 1) { IntArray(after.size + 1) }
  for (i in before.indices.reversed()) {
    for (j in after.indices.reversed()) {
      table[i][j] = if (before[i].text == after[j].text) {
        table[i + 1][j + 1] + 1
      } else {
        maxOf(table[i + 1][j], table[i][j + 1])
      }
    }
  }
  val changed = mutableListOf<IntRange>()
  var i = 0
  var j = 0
  while (i < before.size && j < after.size) {
    when {
      before[i].text == after[j].text -> {
        i++
        j++
      }
      table[i + 1][j] >= table[i][j + 1] -> i++
      else -> {
        changed += after[j].start until after[j].end
        j++
      }
    }
  }
  while (j < after.size) {
    changed += after[j].start until after[j].end
    j++
  }
  return changed
}

/** True when a sentence is long enough to offer "Split here". */
fun isLongBreathGroup(sentence: String, wordLimit: Int = 14): Boolean =
  sentence.split(Regex("\\s+")).count { it.isNotBlank() } > wordLimit

/**
 * The three optional openings.
 *
 * The model writes them when it is ready; otherwise these deterministic rewrites of the same idea
 * are used, so the state is always available and never invents a fact.
 */
object SparkAngles {
  private val questionPrefixes = listOf(
    "how can ", "how does ", "how do ", "why does ", "why do ", "why can ", "what makes ",
    "what is ", "what are ", "when does ", "where does ", "who can ",
  )

  /** Parses a model answer into at most three openings, ignoring bullets, numbering and prose. */
  fun parse(modelText: String): List<String> = modelText
    .lineSequence()
    .map { it.trim() }
    .filter { it.isNotBlank() }
    .map { line ->
      line
        .removePrefix("-").removePrefix("*").removePrefix("•").trim()
        .replace(Regex("^\\d+[.)]\\s*"), "")
        .trim()
        .trim('"')
    }
    .filter { it.isNotBlank() && it.length <= 140 }
    .distinct()
    .take(3)
    .toList()

  /** The deterministic proposals used when the writing model is not available. */
  fun fallback(idea: String): List<String> {
    val trimmed = idea.trim().trimEnd('.', '?', '!')
    if (trimmed.isBlank()) return emptyList()
    val lower = trimmed.lowercase()
    val prefix = questionPrefixes.firstOrNull { lower.startsWith(it) }
    val core = if (prefix != null) trimmed.substring(prefix.length) else trimmed
    val statement = core.replaceFirstChar { it.uppercase() } + "."
    val mechanism = if (prefix != null) {
      "What makes " + core.replaceFirstChar { it.lowercase() } + "?"
    } else {
      "How does " + core.replaceFirstChar { it.lowercase() } + "?"
    }
    val audience = "What does this mean for you?"
    return listOf(statement, mechanism, audience).distinct()
  }
}
