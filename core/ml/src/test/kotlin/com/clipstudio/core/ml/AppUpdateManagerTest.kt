package com.clipstudio.core.ml

import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.ml.update.AppUpdateReleaseInfo
import com.clipstudio.core.ml.update.UpdateCheckVerdict
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

  @Test
  fun parseManifestJsonExtractsExpectedMetadata() {
    val json = """
      {
        "versionName": "1.0.0",
        "versionCode": 42,
        "commitSha": "a1b2c3d",
        "publishedAtIso": "2026-12-11T18:00:00Z",
        "title": "AiClipStudio Direct Build (a1b2c3d)",
        "notes": "Direct HTTPS delivery with Clone Studio & Ditto weights.",
        "assetName": "AiClipStudio-debug.apk",
        "downloadUrl": "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
        "sizeBytes": 168427520,
        "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
      }
    """.trimIndent()

    val info = AppUpdateManager.parseManifestJson(json)
    assertNotNull(info)
    assertEquals("1.0.0", info!!.versionName)
    assertEquals(42L, info.versionCode)
    assertEquals("a1b2c3d", info.commitSha)
    assertEquals("2026-12-11T18:00:00Z", info.publishedAtIso)
    assertEquals("AiClipStudio-debug.apk", info.assetName)
    assertEquals(168_427_520L, info.sizeBytes)
    assertEquals(
      "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
      info.downloadUrl,
    )
    assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", info.sha256)
  }

  @Test
  fun parseManifestJsonReturnsNullOnMalformedOrMissingCommit() {
    assertNull(AppUpdateManager.parseManifestJson("<html>404 Not Found</html>"))
    assertNull(AppUpdateManager.parseManifestJson("""{"versionName":"1.0.0"}"""))
  }

  @Test
  fun isNewerBuildHandlesShortLongShaPrefixesAndDevPlaceholder() {
    assertTrue(AppUpdateManager.isNewerBuild("dev", "a1b2c3d"))
    assertTrue(AppUpdateManager.isNewerBuild(null, "a1b2c3d"))
    assertTrue(AppUpdateManager.isNewerBuild("sha-1c5bd1b", "a1b2c3d"))
    assertFalse(AppUpdateManager.isNewerBuild("sha-a1b2c3d", "a1b2c3d"))
    assertFalse(AppUpdateManager.isNewerBuild("A1B2C3D", "a1b2c3d4e5f6"))
    assertFalse(AppUpdateManager.isNewerBuild("a1b2c3d", ""))
  }

  @Test
  fun evaluateReleasePreventsDowngradeLoopWithMonotonicSemVerVersionCodeTimestampAndDevBuild() {
    fun release(
      versionName: String = "1.0.0",
      versionCode: Long? = null,
      commitSha: String = "124a339",
      publishedAtIso: String = "2026-12-11T18:00:00Z",
    ) = AppUpdateReleaseInfo(
      versionName = versionName,
      commitSha = commitSha,
      publishedAtIso = publishedAtIso,
      title = "AiClipStudio $versionName",
      notes = "",
      assetName = "AiClipStudio-debug.apk",
      downloadUrl = "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
      sizeBytes = 100L,
      sha256 = null,
      versionCode = versionCode,
    )

    // Remote 0.9.0 vs installed 1.0.0 -> DEV_AHEAD (even when installed commit is "dev" or different SHA)
    assertEquals(
      UpdateCheckVerdict.DEV_AHEAD,
      AppUpdateManager.evaluateRelease(
        installedVersionName = "1.0.0",
        installedVersionCode = 1L,
        installedCommit = "dev",
        installedPublishedAtIso = null,
        release = release(versionName = "0.9.0", commitSha = "124a339"),
      ),
    )

    // Lower remote versionCode -> DEV_AHEAD
    assertEquals(
      UpdateCheckVerdict.DEV_AHEAD,
      AppUpdateManager.evaluateRelease(
        installedVersionName = "1.0.0",
        installedVersionCode = 5L,
        installedCommit = "e1ac66f",
        installedPublishedAtIso = null,
        release = release(versionName = "1.0.0", versionCode = 4L, commitSha = "124a339"),
      ),
    )

    // Higher remote versionCode -> UPDATE_AVAILABLE
    assertEquals(
      UpdateCheckVerdict.UPDATE_AVAILABLE,
      AppUpdateManager.evaluateRelease(
        installedVersionName = "1.0.0",
        installedVersionCode = 1L,
        installedCommit = "dev",
        installedPublishedAtIso = null,
        release = release(versionName = "1.0.0", versionCode = 2L, commitSha = "9f8e7d6"),
      ),
    )

    // Higher remote SemVer -> UPDATE_AVAILABLE
    assertEquals(
      UpdateCheckVerdict.UPDATE_AVAILABLE,
      AppUpdateManager.evaluateRelease(
        installedVersionName = "1.0.0",
        installedVersionCode = 1L,
        installedCommit = "dev",
        installedPublishedAtIso = null,
        release = release(versionName = "1.1.0", commitSha = "9f8e7d6"),
      ),
    )

    // Matching commit prefix -> UP_TO_DATE
    assertEquals(
      UpdateCheckVerdict.UP_TO_DATE,
      AppUpdateManager.evaluateRelease(
        installedVersionName = "1.0.0",
        installedVersionCode = 1L,
        installedCommit = "sha-e1ac66f",
        installedPublishedAtIso = null,
        release = release(versionName = "1.0.0", commitSha = "e1ac66f12345"),
      ),
    )

    // Local untagged "dev" build at matching version -> DEV_AHEAD
    assertEquals(
      UpdateCheckVerdict.DEV_AHEAD,
      AppUpdateManager.evaluateRelease(
        installedVersionName = "1.0.0",
        installedVersionCode = 1L,
        installedCommit = "dev",
        installedPublishedAtIso = null,
        release = release(versionName = "1.0.0", commitSha = "e1ac66f"),
      ),
    )

    // Build timestamp older or equal on same version & different tagged commit -> DEV_AHEAD; newer -> UPDATE_AVAILABLE
    assertEquals(
      UpdateCheckVerdict.DEV_AHEAD,
      AppUpdateManager.evaluateRelease(
        installedVersionName = "1.0.0",
        installedVersionCode = 1L,
        installedCommit = "e1ac66f",
        installedPublishedAtIso = "2026-12-11T20:00:00Z",
        release = release(
          versionName = "1.0.0",
          commitSha = "124a339",
          publishedAtIso = "2026-12-11T18:00:00Z",
        ),
      ),
    )
    assertEquals(
      UpdateCheckVerdict.UPDATE_AVAILABLE,
      AppUpdateManager.evaluateRelease(
        installedVersionName = "1.0.0",
        installedVersionCode = 1L,
        installedCommit = "124a339",
        installedPublishedAtIso = "2026-12-11T18:00:00Z",
        release = release(
          versionName = "1.0.0",
          commitSha = "e1ac66f",
          publishedAtIso = "2026-12-11T20:00:00Z",
        ),
      ),
    )
  }

  @Test
  fun hasValidApkZipHeaderAndSha256DistinguishApkFromHtmlError() {
    val dir = Files.createTempDirectory("app_update_test").toFile()
    try {
      val validApk = File(dir, "valid.apk").apply {
        writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00))
      }
      val htmlError = File(dir, "error.apk").apply {
        writeText("<html><body>502 Bad Gateway</body></html>")
      }
      assertTrue(AppUpdateManager.hasValidApkZipHeader(validApk))
      assertFalse(AppUpdateManager.hasValidApkZipHeader(htmlError))

      val sha = AppUpdateManager.computeFileSha256(validApk)
      assertEquals(64, sha.length)
      assertTrue(Regex("^[0-9a-f]{64}$").matches(sha))
    } finally {
      dir.deleteRecursively()
    }
  }
}
