package com.clipstudio.core.ml.harness

import android.content.Context
import android.system.Os
import com.google.ai.edge.litert.Environment
import java.io.File

/**
 * Prepares a clean, single-vendor NPU dispatch directory for LiteRT / LiteRT-LM AOT execution:
 *  - Isolates `libLiteRtDispatch_MediaTek.so` on [DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991] and
 *    `libLiteRtDispatch_GoogleTensor.so` on [DeviceSocFamily.TENSOR_G6] so LiteRT's directory
 *    scanner never encounters competing vendor dispatch `.so` candidates in `nativeLibraryDir`.
 *  - Ensures zero `libLiteRtCompilerPlugin_*.so` files are exposed in the dispatch directory so
 *    LiteRT-LM never triggers runtime JIT re-compilation of CPU-only auxiliary subgraphs.
 */
object NpuDispatchDirectoryResolver {

  fun dispatchLibraryNameForSoc(socFamily: DeviceSocFamily): String? = when (socFamily) {
    DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991 -> "libLiteRtDispatch_MediaTek.so"
    DeviceSocFamily.TENSOR_G6 -> "libLiteRtDispatch_GoogleTensor.so"
    DeviceSocFamily.GENERIC_ARM64 -> null
  }

  fun resolve(
    context: Context,
    socFamily: DeviceSocFamily,
  ): String? {
    val nativeLibDir = runCatching { context.applicationInfo.nativeLibraryDir }.getOrNull()
    val cacheRoot = runCatching { File(context.codeCacheDir, "npu_dispatch") }.getOrNull()
    if (nativeLibDir.isNullOrBlank() || cacheRoot == null) return null
    return resolveFromLibDir(
      sourceLibDir = File(nativeLibDir),
      stagingRoot = cacheRoot,
      socFamily = socFamily,
    )
  }

  @Synchronized
  fun resolveFromLibDir(
    sourceLibDir: File,
    stagingRoot: File,
    socFamily: DeviceSocFamily,
  ): String? {
    val soName = dispatchLibraryNameForSoc(socFamily) ?: return null
    val srcFile = File(sourceLibDir, soName)
    if (!srcFile.isFile || srcFile.length() <= 0L) return null

    val socDir = File(stagingRoot, socFamily.name).apply { mkdirs() }
    val targetFile = File(socDir, soName)

    socDir.listFiles()?.forEach { existing ->
      if (existing.name != soName) {
        runCatching { existing.delete() }
      }
    }

    val needsRefresh = !targetFile.exists() || runCatching {
      targetFile.canonicalFile != srcFile.canonicalFile && targetFile.length() != srcFile.length()
    }.getOrDefault(true)

    if (needsRefresh) {
      runCatching { targetFile.delete() }
      val linked = runCatching {
        Os.symlink(srcFile.absolutePath, targetFile.absolutePath)
        targetFile.exists() && targetFile.length() > 0L
      }.getOrDefault(false)
      if (!linked) {
        runCatching { srcFile.copyTo(targetFile, overwrite = true) }
      }
    }

    return if (targetFile.exists() && targetFile.length() > 0L) socDir.absolutePath else null
  }

  fun createEnvironment(
    context: Context,
    socFamily: DeviceSocFamily,
  ): Environment {
    val dispatchDir = resolve(context, socFamily)
    if (!dispatchDir.isNullOrBlank()) {
      return runCatching {
        Environment.create(
          context,
          mapOf(Environment.Option.DispatchLibraryDir to dispatchDir),
        )
      }.getOrElse { Environment.create() }
    }
    return Environment.create()
  }
}
