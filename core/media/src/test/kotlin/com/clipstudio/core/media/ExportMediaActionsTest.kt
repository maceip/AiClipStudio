package com.clipstudio.core.media

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.media.export.ExportMediaActions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ExportMediaActionsTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
  }

  @Test
  fun playExportIntentSetsActionViewVideoMp4AndRejectsMissingFile() {
    val mp4File = tempFolder.newFile("sample_export.mp4").apply {
      writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
    }
    val expectedUri = Uri.parse("content://com.clipstudio.fileprovider/clip_exports/${mp4File.name}")

    val intent = ExportMediaActions.playExportIntent(
      context = context,
      file = mp4File,
      uriResolver = { _, _ -> expectedUri },
    )

    assertEquals(Intent.ACTION_VIEW, intent.action)
    assertEquals("video/mp4", intent.type)
    assertEquals(expectedUri, intent.data)
    assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

    val missing = File(tempFolder.root, "missing.mp4")
    val threw = runCatching {
      ExportMediaActions.playExportIntent(context, missing) { _, _ -> expectedUri }
    }.isFailure
    assertTrue(threw)
  }

  @Test
  fun shareExportIntentCreatesChooserWithExtraStreamClipDataAndGrantFlag() {
    val mp4File = tempFolder.newFile("share_export.mp4").apply {
      writeBytes(ByteArray(128) { 0x2A })
    }
    val expectedUri = Uri.parse("content://com.clipstudio.fileprovider/clip_exports/${mp4File.name}")

    val chooser = ExportMediaActions.shareExportIntent(
      context = context,
      file = mp4File,
      chooserTitle = "Share Clip",
      uriResolver = { _, _ -> expectedUri },
    )

    assertEquals(Intent.ACTION_CHOOSER, chooser.action)
    assertTrue((chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

    @Suppress("DEPRECATION")
    val wrapped = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
    assertNotNull(wrapped)
    assertEquals(Intent.ACTION_SEND, wrapped!!.action)
    assertEquals("video/mp4", wrapped.type)

    @Suppress("DEPRECATION")
    val streamUri = wrapped.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
    assertEquals(expectedUri, streamUri)
    assertNotNull(wrapped.clipData)
    assertEquals(expectedUri, wrapped.clipData!!.getItemAt(0).uri)
    assertTrue((wrapped.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
  }

  @Test
  fun saveExportToGalleryWritesExactMp4BytesToMediaStoreAndFailsOnMissingFile() = runBlocking {
    val payload = ByteArray(256) { idx -> (idx % 127).toByte() }
    val mp4File = tempFolder.newFile("gallery_export.mp4").apply {
      writeBytes(payload)
    }

    val result = ExportMediaActions.saveExportToGallery(context, mp4File)
    assertTrue("Expected gallery export success, got ${result.exceptionOrNull()}", result.isSuccess)
    val savedUri = result.getOrThrow()

    val writtenBytes = context.contentResolver.openInputStream(savedUri)?.use { it.readBytes() }
    assertNotNull(writtenBytes)
    assertArrayEquals(payload, writtenBytes)

    context.contentResolver.query(
      savedUri,
      arrayOf(MediaStore.Video.Media.IS_PENDING, MediaStore.Video.Media.DISPLAY_NAME),
      null,
      null,
      null,
    )?.use { cursor ->
      assertTrue(cursor.moveToFirst())
      assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Video.Media.IS_PENDING)))
      assertEquals("gallery_export.mp4", cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)))
    }

    val missingResult = ExportMediaActions.saveExportToGallery(context, File(tempFolder.root, "absent.mp4"))
    assertTrue(missingResult.isFailure)
  }
}
