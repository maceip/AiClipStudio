package com.clipstudio.core.ml

import java.io.File
import java.util.UUID

/** Keep the last good enrollment intact through inference. Only replace files we own. */
internal class EnrollmentFiles(private val root: File, private val names: Set<String>) : AutoCloseable {
  val stage = File(root, ".pending-${UUID.randomUUID()}").also { check(it.mkdirs()) }
  private val backup = File(stage, "previous")
  private var preserve = false

  fun publish(required: Set<String>) {
    require(names.containsAll(required))
    check(required.all { File(stage, it).let { f -> f.isFile && f.length() > 0 } }) {
      "Incomplete enrollment. Your previous sample was kept."
    }
    check(backup.mkdir())
    val displaced = mutableListOf<String>()
    val installed = mutableListOf<String>()
    try {
      for (name in names) {
        val target = File(root, name)
        if (target.exists()) {
          check(target.isFile && target.renameTo(File(backup, name)))
          displaced.add(name)
        }
        val next = File(stage, name)
        if (next.isFile) {
          check(next.renameTo(target))
          installed.add(name)
        }
      }
    } catch (error: Throwable) {
      installed.forEach { if (!File(root, it).delete()) preserve = true }
      displaced.forEach { if (!File(backup, it).renameTo(File(root, it))) preserve = true }
      throw error
    }
  }

  override fun close() {
    if (!preserve) stage.deleteRecursively()
  }
}
