package com.clipstudio.avatar

import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Motion is computed over the ordered utterances together. An edit to any one invalidates
 * the batch. Output trim, resolution and captions do not change the generated face frames.
 */
internal class FaceFrameCache(private val root: File) {
  companion object {
    private fun digest(parts: List<File>, version: String): String {
      val hash = MessageDigest.getInstance("SHA-256")
      hash.update(version.toByteArray())
      val buffer = ByteArray(65536)
      for (file in parts) {
        require(file.isFile && file.length() > 0)
        hash.update(":${file.length()}:".toByteArray())
        file.inputStream().use { input ->
          while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            hash.update(buffer, 0, n)
          }
        }
      }
      return hash.digest().joinToString("") { "%02x".format(it) }
    }

    fun key(profile: File, audio: List<File>, models: List<File>, version: String): String {
      val graphStamp = models.joinToString("|") { "${it.absolutePath}:${it.length()}:${it.lastModified()}" }
      val subject = listOf("cropped_256.png", "f_ref.bin", "m_ref.bin", "c_ref.bin").map { File(profile, it) }
      return digest(subject + audio, "ditto-batch-v1|$version|$graphStamp")
    }
  }

  fun store(key: String, frames: List<List<File>>) {
    val temp = File(root.parentFile, ".frames-${UUID.randomUUID()}")
    try {
      check(temp.mkdirs())
      val counts = frames.map { it.size }
      require(counts.isNotEmpty() && counts.all { it > 0 })
      val files = frames.flatten().mapIndexed { i, src -> src.copyTo(File(temp, "$i.jpg")) }
      val header = key + "\n" + counts.joinToString(",")
      File(temp, "manifest").writeText(header + "\n" + digest(files, header))
      synchronized(FaceFrameCache::class.java) {
        if (root.exists()) check(root.deleteRecursively())
        check(temp.renameTo(root))
      }
    } finally {
      if (temp.exists()) temp.deleteRecursively()
    }
  }

  /** Copy to the requesting render's staging area, so cache eviction can't disrupt playback. */
  fun restore(key: String, directories: List<File>): List<List<File>>? = runCatching {
    val manifest = File(root, "manifest").readLines()
    require(manifest.size == 3 && manifest[0] == key)
    val counts = manifest[1].split(",").map { it.toInt() }
    require(counts.size == directories.size && counts.all { it in 1..100_000 })
    var index = 0
    val result = directories.mapIndexed { i, dir ->
      dir.mkdirs()
      List(counts[i]) { j ->
        File(root, "${index++}.jpg").copyTo(File(dir, "$j.jpg"), overwrite = true)
      }
    }
    require(digest(result.flatten(), key + "\n" + manifest[1]) == manifest[2])
    result
  }.getOrNull()
}
