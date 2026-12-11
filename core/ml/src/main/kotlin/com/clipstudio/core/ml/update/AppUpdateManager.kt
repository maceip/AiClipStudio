package com.clipstudio.core.ml.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class AppUpdateReleaseInfo(
  val versionName: String,
  val commitSha: String,
  val publishedAtIso: String,
  val title: String,
  val notes: String,
  val assetName: String,
  val downloadUrl: String,
  val sizeBytes: Long,
  val sha256: String?,
)

sealed interface AppUpdateState {
  data object Idle : AppUpdateState
  data object Checking : AppUpdateState
  data class UpToDate(val installedCommit: String, val release: AppUpdateReleaseInfo) : AppUpdateState
  data class UpdateAvailable(val installedCommit: String, val release: AppUpdateReleaseInfo) : AppUpdateState
  data class Downloading(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val progressPercent: Int,
  ) : AppUpdateState

  data class ReadyToInstall(val apkFile: File, val release: AppUpdateReleaseInfo) : AppUpdateState
  data class PermissionRequired(
    val apkFile: File,
    val release: AppUpdateReleaseInfo,
    val message: String,
  ) : AppUpdateState

  data class Error(val message: String) : AppUpdateState
}

@Singleton
class AppUpdateManager @Inject constructor(
  @ApplicationContext private val context: Context,
  private val okHttpClient: OkHttpClient,
) {
  private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
  val state: StateFlow<AppUpdateState> = _state.asStateFlow()

  fun installedCommitSha(): String {
    val raw = runCatching {
      val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getApplicationInfo(
          context.packageName,
          PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
        )
      } else {
        @Suppress("DEPRECATION")
        context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
      }
      appInfo.metaData?.getString(META_BUILD_COMMIT)
    }.getOrNull().orEmpty().trim()
    val stripped = raw.removePrefix("sha-").trim()
    return stripped.ifBlank { "dev" }
  }

  fun installedVersionName(): String = runCatching {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.PackageInfoFlags.of(0L),
      )
    } else {
      @Suppress("DEPRECATION")
      context.packageManager.getPackageInfo(context.packageName, 0)
    }
    info.versionName
  }.getOrNull()?.takeIf { it.isNotBlank() } ?: "1.0.0"

  fun canInstallPackages(): Boolean = runCatching {
    context.packageManager.canRequestPackageInstalls()
  }.getOrDefault(true)

  suspend fun checkForUpdates(): Result<AppUpdateReleaseInfo> = withContext(Dispatchers.IO) {
    _state.value = AppUpdateState.Checking
    runCatching {
      val req = Request.Builder()
        .url(UPDATE_MANIFEST_URL)
        .header("Cache-Control", "no-cache")
        .header("User-Agent", USER_AGENT)
        .get()
        .build()

      okHttpClient.newCall(req).execute().use { response ->
        if (!response.isSuccessful) {
          error(
            if (response.code == 404) {
              "No published direct APK found yet (HTTP 404)."
            } else {
              "Update check failed (HTTP ${response.code})."
            },
          )
        }
        val body = response.body.string()
        val release = parseManifestJson(body)
          ?: error("Invalid update manifest received from CDN.")
        val installed = installedCommitSha()
        _state.value = if (isNewerBuild(installed, release.commitSha)) {
          AppUpdateState.UpdateAvailable(installedCommit = installed, release = release)
        } else {
          AppUpdateState.UpToDate(installedCommit = installed, release = release)
        }
        release
      }
    }.onFailure { err ->
      _state.value = AppUpdateState.Error(err.message ?: "Unable to check for direct APK updates.")
    }
  }

  suspend fun downloadAndPrepareInstall(release: AppUpdateReleaseInfo): Result<File> =
    withContext(Dispatchers.IO) {
      val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
      val targetFile = File(updatesDir, release.assetName)
      val partFile = File(updatesDir, "${release.assetName}.part")
      if (partFile.exists()) {
        partFile.delete()
      }

      _state.value = AppUpdateState.Downloading(
        downloadedBytes = 0L,
        totalBytes = release.sizeBytes.coerceAtLeast(1L),
        progressPercent = 0,
      )

      runCatching {
        val req = Request.Builder()
          .url(release.downloadUrl)
          .header("Cache-Control", "no-cache")
          .header("User-Agent", USER_AGENT)
          .get()
          .build()

        okHttpClient.newCall(req).execute().use { response ->
          if (!response.isSuccessful) {
            error("APK download failed (HTTP ${response.code}).")
          }
          val body = response.body
          val contentLen = body.contentLength()
          val totalBytes = if (contentLen > 0L) contentLen else release.sizeBytes.coerceAtLeast(1L)
          val buffer = ByteArray(64 * 1024)
          var downloaded = 0L
          var lastEmit = 0L

          body.byteStream().use { input ->
            FileOutputStream(partFile).use { output ->
              while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                downloaded += read
                if (downloaded - lastEmit >= 256 * 1024L || downloaded >= totalBytes) {
                  lastEmit = downloaded
                  val pct = ((downloaded * 100L) / totalBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
                  _state.value = AppUpdateState.Downloading(
                    downloadedBytes = downloaded,
                    totalBytes = totalBytes,
                    progressPercent = pct,
                  )
                }
              }
            }
          }
        }

        if (!hasValidApkZipHeader(partFile)) {
          partFile.delete()
          error("Downloaded update failed ZIP/APK magic header check.")
        }
        if (release.sizeBytes > 0L && partFile.length() != release.sizeBytes) {
          val got = partFile.length()
          partFile.delete()
          error("Incomplete APK download ($got / ${release.sizeBytes} bytes).")
        }
        val expectedSha = release.sha256?.trim()?.takeIf { it.isNotBlank() }
        if (expectedSha != null) {
          val actualSha = computeFileSha256(partFile)
          if (!actualSha.equals(expectedSha, ignoreCase = true)) {
            partFile.delete()
            error("APK SHA-256 checksum mismatch (expected ${expectedSha.take(12)}…, got ${actualSha.take(12)}…).")
          }
        }

        if (targetFile.exists()) {
          targetFile.delete()
        }
        if (!partFile.renameTo(targetFile)) {
          partFile.copyTo(targetFile, overwrite = true)
          partFile.delete()
        }

        _state.value = if (canInstallPackages()) {
          AppUpdateState.ReadyToInstall(apkFile = targetFile, release = release)
        } else {
          AppUpdateState.PermissionRequired(
            apkFile = targetFile,
            release = release,
            message = "Allow AiClipStudio to install updates in Android Settings, then tap Install Update Now.",
          )
        }
        targetFile
      }.onFailure { err ->
        if (partFile.exists()) partFile.delete()
        _state.value = AppUpdateState.Error(err.message ?: "Failed to download direct APK update.")
      }
    }

  fun refreshInstallPermissionState() {
    val cur = _state.value
    if (cur is AppUpdateState.PermissionRequired && canInstallPackages()) {
      _state.value = AppUpdateState.ReadyToInstall(apkFile = cur.apkFile, release = cur.release)
    } else if (cur is AppUpdateState.ReadyToInstall && !canInstallPackages()) {
      _state.value = AppUpdateState.PermissionRequired(
        apkFile = cur.apkFile,
        release = cur.release,
        message = "Allow AiClipStudio to install updates in Android Settings, then tap Install Update Now.",
      )
    }
  }

  fun buildInstallIntent(apkFile: File): Intent {
    val uri = FileProvider.getUriForFile(
      context,
      "${context.packageName}.fileprovider",
      apkFile,
    )
    return Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, "application/vnd.android.package-archive")
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  fun buildUnknownSourcesSettingsIntent(): Intent =
    Intent(
      Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
      Uri.parse("package:${context.packageName}"),
    ).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

  companion object {
    const val UPDATE_MANIFEST_URL =
      "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/latest.json"
    const val DIRECT_INSTALL_PAGE_URL =
      "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/install.html"
    const val DIRECT_APK_URL =
      "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk"
    const val APK_ASSET_NAME = "AiClipStudio-debug.apk"
    const val META_BUILD_COMMIT = "com.clipstudio.BUILD_COMMIT"
    private const val USER_AGENT = "AiClipStudio-Android"

    fun parseManifestJson(jsonText: String): AppUpdateReleaseInfo? = runCatching {
      val root: JsonObject = Json.parseToJsonElement(jsonText).jsonObject
      val commitSha = root["commitSha"]?.jsonPrimitive?.contentOrNull?.trim()
        ?.takeIf { it.isNotBlank() } ?: return@runCatching null
      val downloadUrl = root["downloadUrl"]?.jsonPrimitive?.contentOrNull?.trim()
        ?.takeIf { it.isNotBlank() } ?: DIRECT_APK_URL
      val versionName = root["versionName"]?.jsonPrimitive?.contentOrNull?.trim()
        ?.takeIf { it.isNotBlank() } ?: "1.0.0"
      val publishedAtIso = root["publishedAtIso"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
      val title = root["title"]?.jsonPrimitive?.contentOrNull?.trim()
        ?.takeIf { it.isNotBlank() } ?: "AiClipStudio ($commitSha)"
      val notes = root["notes"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
      val assetName = root["assetName"]?.jsonPrimitive?.contentOrNull?.trim()
        ?.takeIf { it.isNotBlank() } ?: APK_ASSET_NAME
      val sizeBytes = root["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L
      val sha256 = root["sha256"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }

      AppUpdateReleaseInfo(
        versionName = versionName,
        commitSha = commitSha,
        publishedAtIso = publishedAtIso,
        title = title,
        notes = notes,
        assetName = assetName,
        downloadUrl = downloadUrl,
        sizeBytes = sizeBytes,
        sha256 = sha256,
      )
    }.getOrNull()

    fun isNewerBuild(installedCommit: String?, remoteCommit: String?): Boolean {
      val remote = remoteCommit?.trim()?.removePrefix("sha-")?.trim().orEmpty()
      if (remote.isBlank()) return false
      val installed = installedCommit?.trim()?.removePrefix("sha-")?.trim().orEmpty()
      if (installed.isBlank() || installed.equals("dev", ignoreCase = true)) return true
      return !remote.startsWith(installed, ignoreCase = true) &&
        !installed.startsWith(remote, ignoreCase = true)
    }

    fun hasValidApkZipHeader(file: File): Boolean {
      if (!file.isFile || file.length() < 4L) return false
      return runCatching {
        FileInputStream(file).use { input ->
          val magic = ByteArray(4)
          val read = input.read(magic)
          read == 4 &&
            magic[0] == 0x50.toByte() &&
            magic[1] == 0x4B.toByte() &&
            magic[2] == 0x03.toByte() &&
            magic[3] == 0x04.toByte()
        }
      }.getOrDefault(false)
    }

    fun computeFileSha256(file: File): String {
      val digest = MessageDigest.getInstance("SHA-256")
      val buf = ByteArray(64 * 1024)
      FileInputStream(file).use { input ->
        while (true) {
          val read = input.read(buf)
          if (read == -1) break
          digest.update(buf, 0, read)
        }
      }
      return digest.digest().joinToString("") { "%02x".format(it) }
    }
  }
}
