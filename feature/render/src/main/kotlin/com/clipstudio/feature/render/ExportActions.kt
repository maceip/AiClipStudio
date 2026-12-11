package com.clipstudio.feature.render

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** What the user can do with a finished video: watch it, send it, keep it in the phone's gallery. */
object ExportActions {
  private fun uriFor(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

  fun play(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_VIEW)
      .setDataAndType(uriFor(context, file), "video/mp4")
      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Play video"))
  }

  fun share(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_SEND)
      .setType("video/mp4")
      .putExtra(Intent.EXTRA_STREAM, uriFor(context, file))
      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Share video"))
  }

  /** Copies the video into Movies/ClipStudio; returns the name it was saved under. */
  suspend fun saveToGallery(context: Context, file: File): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val resolver = context.contentResolver
      val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ClipStudio")
        put(MediaStore.Video.Media.IS_PENDING, 1)
      }
      val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: error("The gallery refused the video.")
      try {
        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
      } catch (t: Throwable) {
        resolver.delete(uri, null, null)
        throw t
      }
      "Movies/ClipStudio/${file.name}"
    }
  }
}
