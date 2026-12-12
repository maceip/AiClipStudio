package com.clipstudio.navigation

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Builds the app's real navigation graph from source and fails when any destination
 * cannot be reached by a user starting from the app's launch roots.
 *
 * Nodes  = every subtype declared in `StudioNavKey`.
 * Edges  = every `StudioNavKey.Y` referenced inside the `entry<StudioNavKey.X> { ... }`
 *          block of the app shell (i.e. something on screen X can open Y).
 * Roots  = the launch key, the bottom-dock tabs, and keys pushed by the shell outside any
 *          entry block (e.g. crash-restore on launch).
 *
 * Screenshot and session tests render screens directly, so they cannot catch a screen that
 * is built but never opened. This test can.
 */
class NavigationReachabilityTest {

  private fun repoFile(relative: String): File {
    val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
    return candidates.firstOrNull { it.isFile } ?: error("Cannot find $relative from ${File(".").absolutePath}")
  }

  private val navKeyRef = Regex("""StudioNavKey\.([A-Z][A-Za-z0-9]*)""")

  private fun declaredKeys(): Set<String> {
    val src = repoFile("core/model/src/main/kotlin/com/clipstudio/core/model/StudioNavKey.kt").readText()
    return Regex("""data\s+(?:object|class)\s+([A-Z][A-Za-z0-9]*)[^\n]*:\s*StudioNavKey""")
      .findAll(src).map { it.groupValues[1] }.toSet()
  }

  private data class Graph(
    val entries: Set<String>,
    val edges: Map<String, Set<String>>,
    val outsideRefs: Set<String>,
  )

  private fun buildGraph(): Graph {
    val shell = repoFile("app/src/main/java/com/clipstudio/navigation/ClipStudioAppShell.kt").readText()
    val entryStart = Regex("""entry<StudioNavKey\.([A-Z][A-Za-z0-9]*)>""")
    val ranges = mutableListOf<Triple<String, Int, Int>>()
    for (m in entryStart.findAll(shell)) {
      val open = shell.indexOf('{', m.range.last)
      var depth = 0
      var end = open
      for (i in open until shell.length) {
        when (shell[i]) {
          '{' -> depth++
          '}' -> { depth--; if (depth == 0) { end = i; break } }
        }
      }
      ranges += Triple(m.groupValues[1], m.range.first, end)
    }
    val edges = ranges.associate { (key, start, end) ->
      val body = shell.substring(start, end + 1).replace(Regex("""entry<StudioNavKey\.[A-Za-z0-9]+>"""), "")
      key to navKeyRef.findAll(body).map { it.groupValues[1] }.filter { it != key }.toSet()
    }
    // References outside every entry block, excluding `is StudioNavKey.X` type checks.
    val outside = StringBuilder()
    var cursor = 0
    for ((_, start, end) in ranges.sortedBy { it.second }) {
      if (start > cursor) outside.append(shell, cursor, start)
      cursor = maxOf(cursor, end + 1)
    }
    if (cursor < shell.length) outside.append(shell, cursor, shell.length)
    val outsideRefs = navKeyRef.findAll(outside.toString().replace(Regex("""is\s+StudioNavKey\.[A-Za-z0-9]+"""), ""))
      .map { it.groupValues[1] }.toSet()
    return Graph(ranges.map { it.first }.toSet(), edges, outsideRefs)
  }

  private fun dockRoots(): Set<String> {
    val src = repoFile("app/src/main/java/com/clipstudio/navigation/ClipStudioBackStackController.kt").readText()
    return navKeyRef.findAll(src).map { it.groupValues[1] }.toSet()
  }

  @Test
  fun everyDeclaredDestinationHasAnEntry() {
    val missing = declaredKeys() - buildGraph().entries
    assertTrue("StudioNavKey destinations with no entry<> in the app shell: $missing", missing.isEmpty())
  }

  @Test
  fun everyDestinationIsReachableFromLaunch() {
    val graph = buildGraph()
    val roots = setOf("Home") + dockRoots() + graph.outsideRefs
    val seen = mutableSetOf<String>()
    val queue = ArrayDeque(roots)
    while (queue.isNotEmpty()) {
      val k = queue.removeFirst()
      if (seen.add(k)) graph.edges[k].orEmpty().forEach(queue::addLast)
    }
    val unreachable = (declaredKeys() - seen).sorted()
    val report = buildString {
      appendLine("Unreachable destinations (built but no user path opens them): $unreachable")
      appendLine("Roots: ${roots.sorted()}")
      graph.edges.toSortedMap().forEach { (k, v) -> appendLine("  $k -> ${v.sorted()}") }
    }
    println(report)
    assertTrue(report, unreachable.isEmpty())
  }
}
