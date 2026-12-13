package com.clipstudio.avatar

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FaceFrameCacheTest {
  @get:Rule val folder = TemporaryFolder()

  @Test fun inputOrderContentModelVersionAndFrameIntegrityMatter() {
    val dir = folder.newFolder()
    fun part(name: String) = File(dir, name).apply { writeText(name) }
    listOf("cropped_256.png", "f_ref.bin", "m_ref.bin", "c_ref.bin").forEach { part(it) }
    val a = part("first")
    val b = part("other")
    val graph = part("network")
    fun key() = FaceFrameCache.key(dir, listOf(a, b), listOf(graph), "1")
    val first = key()
    assertNotEquals(first, FaceFrameCache.key(dir, listOf(b, a), listOf(graph), "1"))
    assertNotEquals(first, FaceFrameCache.key(dir, listOf(a, b), listOf(graph), "2"))
    val cacheDir = folder.newFolder()
    val cache = FaceFrameCache(cacheDir)
    cache.store(first, listOf(listOf(a), listOf(a, b)))
    val output = listOf(folder.newFolder(), folder.newFolder())
    val frames = requireNotNull(cache.restore(first, output))
    assertEquals(listOf(1, 2), frames.map { it.size })
    assertEquals("other", frames[1][1].readText())
    File(cacheDir, "1.jpg").writeText("broken")
    assertNull(cache.restore(first, output))
    a.writeText("FIRST")
    assertNotEquals(first, key())
    a.writeText("first")
    File(dir, "c_ref.bin").writeText("different")
    assertNotEquals(first, key())
    part("c_ref.bin")
    graph.appendText("new")
    assertNotEquals(first, key())
  }
}
