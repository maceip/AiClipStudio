package com.clipstudio.core.media.export

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object ExportMediaActions {

  fun resolveExportUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(
      context,
      "${context.packageName}.fileprovider",
      file,
    )

  fun playExportIntent(
    context: Context,
    file: File,
    uriResolver: (Context, File) -> Uri = ::resolveExportUri,
  ): Intent {
    require(file.isFile && file.length() > 0L) {
      "Exported video missing or empty: ${file.absolutePath}"
    }
    val uri = uriResolver(context, file)
    return Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, "video/mp4")
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  fun shareExportIntent(
    context: Context,
    file: File,
    chooserTitle: String = "Share rendered clip",
    uriResolver: (Context, File) -> Uri = ::resolveExportUri,
  ): Intent {
    require(file.isFile && file.length() > 0L) {
      "Exported video missing or empty: ${file.absolutePath}"
    }
    val uri = uriResolver(context, file)
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
      type = "video/mp4"
      putExtra(Intent.EXTRA_STREAM, uri)
      clipData = ClipData.newRawUri(file.name, uri)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(sendIntent, chooserTitle).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  suspend fun saveExportToGallery(
    context: Context,
    file: File,
    displayName: String = file.name,
  ): Result<Uri> = withContext(Dispatchers.IO) {
    if (!file.isFile || file.length() <= 0L) {
      return@withContext Result.failure(
        IllegalArgumentException("Exported video missing or empty: ${file.absolutePath}"),
      )
    }
    val resolver = context.contentResolver
    val values = ContentValues().apply {
      put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
      put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AiClipStudio")
        put(MediaStore.Video.Media.IS_PENDING, 1)
      }
    }
    var insertedUri: Uri? = null
    try {
      insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        ?: return@withContext Result.failure(IllegalStateException("MediaStore rejected video gallery insert"))
      val outStream = resolver.openOutputStream(insertedUri)
        ?: error("Unable to open MediaStore gallery stream")
      outStream.use { out ->
        file.inputStream().use { input ->
          input.copyTo(out)
        }
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val publishValues = ContentValues().apply {
          put(MediaStore.Video.Media.IS_PENDING, 0)
        }
        resolver.update(insertedUri, publishValues, null, null)
      }
      Result.success(insertedUri)
    } catch (c: CancellationException) {
      insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
      throw c
    } catch (t: Throwable) {
      insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
      Result.failure(t)
    }
  }

  fun launchPlayExport(
    context: Context,
    file: File,
    uriResolver: (Context, File) -> Uri = ::resolveExportUri,
  ): Result<Unit> = runCatching {
    val intent = playExportIntent(context, file, uriResolver)
    try {
      context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
      throw IllegalStateException("No external video player installed to open ${file.name}")
    }
  }

  fun launchShareExport(
    context: Context,
    file: File,
    chooserTitle: String = "Share rendered clip",
    uriResolver: (Context, File) -> Uri = ::resolveExportUri,
  ): Result<Unit> = runCatching {
    val intent = shareExportIntent(context, file, chooserTitle, uriResolver)
    try {
      context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
      throw IllegalStateException("No share target available for ${file.name}")
    }
  }
}
