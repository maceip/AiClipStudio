package com.clipstudio.core.ml

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.ml.update.AppUpdateReleaseInfo
import com.clipstudio.core.ml.update.AppUpdateState
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppUpdateManagerIntegrationTest {

  private fun createLocalHttpManager(
    context: android.content.Context,
    port: Int,
  ): AppUpdateManager {
    val client = OkHttpClient.Builder()
      .connectTimeout(5, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .addInterceptor { chain ->
        val orig = chain.request()
        val path = orig.url.encodedPath
        val redirected = orig.newBuilder()
          .url("http://127.0.0.1:$port$path")
          .build()
        chain.proceed(redirected)
      }
      .build()
    return AppUpdateManager(context, client)
  }

  @Test
  fun checkForUpdatesEmitsDevAheadWhenRemoteVersionIsLowerThanInstalled() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val olderManifest = """
      {
        "versionName": "0.9.0",
        "commitSha": "124a339",
        "publishedAtIso": "2025-01-01T00:00:00Z",
        "title": "Older Release 0.9.0",
        "notes": "Old build",
        "assetName": "AiClipStudio-debug.apk",
        "downloadUrl": "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
        "sizeBytes": 160000000
      }
    """.trimIndent().toByteArray()

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { ex ->
      ex.responseHeaders.add("Content-Type", "application/json")
      ex.sendResponseHeaders(200, olderManifest.size.toLong())
      ex.responseBody.use { it.write(olderManifest) }
    }
    server.start()
    try {
      val manager = createLocalHttpManager(context, server.address.port)
      val res = manager.checkForUpdates()
      assertTrue(res.isSuccess)
      assertTrue(
        "Expected DevAhead when remote 0.9.0 < installed 1.0.0, got ${manager.state.value}",
        manager.state.value is AppUpdateState.DevAhead,
      )
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun downloadAndPrepareInstallSupportsCooperativeCancellationAndRangeResume() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val payload = ByteArray(128 * 1024) { idx -> (idx % 251).toByte() }.apply {
      this[0] = 0x50
      this[1] = 0x4B
      this[2] = 0x03
      this[3] = 0x04
    }
    val expectedSha = MessageDigest.getInstance("SHA-256")
      .digest(payload)
      .joinToString("") { "%02x".format(it) }

    val attemptCount = AtomicInteger(0)
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { ex ->
      val attempt = attemptCount.incrementAndGet()
      val rangeHeader = ex.requestHeaders.getFirst("Range")
      if (attempt == 1) {
        ex.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
        ex.sendResponseHeaders(200, payload.size.toLong())
        runCatching {
          ex.responseBody.use { out ->
            out.write(payload, 0, 16 * 1024)
            out.flush()
            Thread.sleep(4_000L)
          }
        }
      } else {
        val start = rangeHeader
          ?.removePrefix("bytes=")
          ?.substringBefore("-")
          ?.toIntOrNull()
          ?.coerceIn(0, payload.size)
          ?: 0
        if (start > 0) {
          val remaining = payload.copyOfRange(start, payload.size)
          ex.responseHeaders.add("Content-Range", "bytes $start-${payload.lastIndex}/${payload.size}")
          ex.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
          ex.sendResponseHeaders(206, remaining.size.toLong())
          ex.responseBody.use { it.write(remaining) }
        } else {
          ex.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
          ex.sendResponseHeaders(200, payload.size.toLong())
          ex.responseBody.use { it.write(payload) }
        }
      }
    }
    server.start()
    try {
      val manager = createLocalHttpManager(context, server.address.port)
      val release = AppUpdateReleaseInfo(
        versionName = "2.0.0",
        commitSha = "9f8e7d6",
        publishedAtIso = "2026-12-11T22:00:00Z",
        title = "AiClipStudio 2.0.0",
        notes = "Resume test",
        assetName = "AiClipStudio-debug.apk",
        downloadUrl = "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
        sizeBytes = payload.size.toLong(),
        sha256 = expectedSha,
        versionCode = 2L,
      )

      var caughtCancel: CancellationException? = null
      val job = launch(Dispatchers.IO) {
        try {
          manager.downloadAndPrepareInstall(release)
        } catch (c: CancellationException) {
          caughtCancel = c
          throw c
        }
      }

      delay(250L)
      withTimeout(3_000L) {
        manager.cancelDownload()
        job.join()
      }

      assertTrue("Expected CancellationException on cancelDownload", caughtCancel != null)
      assertTrue(
        "Cancelled download must revert to UpdateAvailable, not Error: ${manager.state.value}",
        manager.state.value is AppUpdateState.UpdateAvailable,
      )
      val keyedPart = File(context.cacheDir, "updates/AiClipStudio-debug.apk.9f8e7d6.part")
      assertTrue("Keyed .part file must be preserved for Range resume", keyedPart.isFile && keyedPart.length() > 0L)

      val resumed = manager.downloadAndPrepareInstall(release)
      assertTrue("Resumed APK download failed: ${resumed.exceptionOrNull()?.message}", resumed.isSuccess)
      assertTrue(
        "Expected ReadyToInstall or PermissionRequired after verified download, got ${manager.state.value}",
        manager.state.value is AppUpdateState.ReadyToInstall ||
          manager.state.value is AppUpdateState.PermissionRequired,
      )
      assertEquals(payload.size.toLong(), resumed.getOrThrow().length())
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun buildInstallIntentResultReportsMissingApkAsErrorState() {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val manager = AppUpdateManager(context, OkHttpClient())
    val missingApk = File(context.cacheDir, "updates/nonexistent.apk")

    val res = manager.buildInstallIntentResult(missingApk)
    assertTrue(res.isFailure)
    assertTrue(manager.state.value is AppUpdateState.Error)
  }
}
