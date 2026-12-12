package com.clipstudio.core.ml.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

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
  val versionCode: Long? = null,
) {
  constructor(
    versionName: String,
    commitSha: String,
    publishedAtIso: String,
    title: String,
    notes: String,
    assetName: String,
    downloadUrl: String,
    sizeBytes: Long,
    sha256: String?,
  ) : this(
    versionName = versionName,
    commitSha = commitSha,
    publishedAtIso = publishedAtIso,
    title = title,
    notes = notes,
    assetName = assetName,
    downloadUrl = downloadUrl,
    sizeBytes = sizeBytes,
    sha256 = sha256,
    versionCode = null,
  )
}

enum class UpdateCheckVerdict {
  UP_TO_DATE,
  DEV_AHEAD,
  UPDATE_AVAILABLE,
}

sealed interface AppUpdateState {
  data object Idle : AppUpdateState
  data object Checking : AppUpdateState
  data class UpToDate(val installedCommit: String, val release: AppUpdateReleaseInfo) : AppUpdateState
  data class DevAhead(val installedCommit: String, val release: AppUpdateReleaseInfo) : AppUpdateState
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

  private val activeCall = AtomicReference<Call?>(null)
  private val activeDownloadJob = AtomicReference<Job?>(null)
  private val downloadMutex = Mutex()

  fun installedCommitSha(): String {
    val raw = runCatching {
      val appInfo = context.packageManager.getApplicationInfo(
        context.packageName,
        PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
      )
      appInfo.metaData?.getString(META_BUILD_COMMIT)
    }.getOrNull().orEmpty().trim()
    val stripped = raw.removePrefix("sha-").trim()
    return stripped.ifBlank { "dev" }
  }

  fun installedVersionName(): String = runCatching {
    val info = context.packageManager.getPackageInfo(
      context.packageName,
      PackageManager.PackageInfoFlags.of(0L),
    )
    info.versionName
  }.getOrNull()?.takeIf { it.isNotBlank() } ?: "1.0.0"

  fun installedVersionCode(): Long = runCatching {
    val info = context.packageManager.getPackageInfo(
      context.packageName,
      PackageManager.PackageInfoFlags.of(0L),
    )
    info.longVersionCode
  }.getOrDefault(0L)

  fun installedBuildTimestampIso(): String? = runCatching {
    val appInfo = context.packageManager.getApplicationInfo(
      context.packageName,
      PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
    )
    appInfo.metaData?.getString(META_BUILD_TIMESTAMP)?.trim()?.takeIf { it.isNotBlank() }
  }.getOrNull()

  fun canInstallPackages(): Boolean = runCatching {
    context.packageManager.canRequestPackageInstalls()
  }.getOrDefault(true)

  fun cancelDownload() {
    activeCall.getAndSet(null)?.cancel()
    activeDownloadJob.getAndSet(null)?.cancel()
  }

  suspend fun checkForUpdates(): Result<AppUpdateReleaseInfo> = withContext(Dispatchers.IO) {
    _state.value = AppUpdateState.Checking
    val req = Request.Builder()
      .url(UPDATE_MANIFEST_URL)
      .header("Cache-Control", "no-cache")
      .header("User-Agent", USER_AGENT)
      .get()
      .build()

    val call = okHttpClient.newCall(req)
    try {
      coroutineScope {
        val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
          try {
            awaitCancellation()
          } finally {
            call.cancel()
          }
        }
        try {
          call.execute().use { response ->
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
            val installedSha = installedCommitSha()
            val installedVersion = installedVersionName()
            val installedCode = installedVersionCode()
            val installedTimestamp = installedBuildTimestampIso()
            _state.value = when (
              evaluateRelease(
                installedVersionName = installedVersion,
                installedVersionCode = installedCode,
                installedCommit = installedSha,
                installedPublishedAtIso = installedTimestamp,
                release = release,
              )
            ) {
              UpdateCheckVerdict.UPDATE_AVAILABLE ->
                AppUpdateState.UpdateAvailable(installedCommit = installedSha, release = release)
              UpdateCheckVerdict.UP_TO_DATE ->
                AppUpdateState.UpToDate(installedCommit = installedSha, release = release)
              UpdateCheckVerdict.DEV_AHEAD ->
                AppUpdateState.DevAhead(installedCommit = installedSha, release = release)
            }
            Result.success(release)
          }
        } finally {
          cancelWatcher.cancel()
        }
      }
    } catch (c: CancellationException) {
      call.cancel()
      if (_state.value is AppUpdateState.Checking) {
        _state.value = AppUpdateState.Idle
      }
      throw c
    } catch (err: Throwable) {
      _state.value = AppUpdateState.Error(err.message ?: "Unable to check for direct APK updates.")
      Result.failure(err)
    }
  }

  suspend fun downloadAndPrepareInstall(release: AppUpdateReleaseInfo): Result<File> =
    withContext(Dispatchers.IO) {
      downloadMutex.withLock {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeAssetName = File(release.assetName).name.ifBlank { "AiClipStudio-debug.apk" }
        val targetFile = File(updatesDir, safeAssetName)
        val commitKey = release.commitSha.trim().removePrefix("sha-")
          .replace(Regex("[^A-Za-z0-9._-]"), "_")
          .take(12)
          .ifBlank { "latest" }
        val partFile = File(updatesDir, "$safeAssetName.$commitKey.part")

        // Remove stale .part files from other releases so partial blobs never mix across commits
        updatesDir.listFiles()?.forEach { file ->
          if (file.isFile && file.name.endsWith(".part") && file.name != partFile.name) {
            file.delete()
          }
        }

        if (partFile.isFile && release.sizeBytes > 0L && partFile.length() > release.sizeBytes) {
          partFile.delete()
        }

        var existingBytes = if (partFile.isFile) partFile.length() else 0L
        val expectedTotal = release.sizeBytes.coerceAtLeast(1L)
        val initialPct = if (existingBytes > 0L && release.sizeBytes > 0L) {
          ((existingBytes * 100L) / expectedTotal).toInt().coerceIn(0, 100)
        } else {
          0
        }

        _state.value = AppUpdateState.Downloading(
          downloadedBytes = existingBytes,
          totalBytes = expectedTotal,
          progressPercent = initialPct,
        )

        val currentJob = currentCoroutineContext()[Job]
        activeDownloadJob.set(currentJob)
        var activeNetCall: Call? = null

        try {
          // Fast-path promote if a keyed .part file already holds the full verified APK
          if (release.sizeBytes > 0L && existingBytes == release.sizeBytes && hasValidApkZipHeader(partFile)) {
            val expectedSha = release.sha256?.trim()?.takeIf { it.isNotBlank() }
            if (expectedSha == null || computeFileSha256(partFile).equals(expectedSha, ignoreCase = true)) {
              promoteApkPart(partFile, targetFile)
              val certMismatch = checkSigningCertificateCompatibility(targetFile, release)
              if (certMismatch != null) {
                error(certMismatch)
              }
              emitReadyOrPermissionState(targetFile, release)
              return@withLock Result.success(targetFile)
            }
            partFile.delete()
            existingBytes = 0L
          }

          val reqBuilder = Request.Builder()
            .url(release.downloadUrl)
            .header("Cache-Control", "no-cache")
            .header("User-Agent", USER_AGENT)
          if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
          }
          val call = okHttpClient.newCall(reqBuilder.get().build())
          activeNetCall = call
          activeCall.set(call)

          val earlyResult: Result<File>? = coroutineScope {
            val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
              try {
                awaitCancellation()
              } finally {
                call.cancel()
              }
            }
            try {
              call.execute().use { response ->
                if (response.code == 416) {
                  if (release.sizeBytes > 0L && partFile.isFile && partFile.length() == release.sizeBytes && hasValidApkZipHeader(partFile)) {
                    val expectedSha = release.sha256?.trim()?.takeIf { it.isNotBlank() }
                    if (expectedSha == null || computeFileSha256(partFile).equals(expectedSha, ignoreCase = true)) {
                      promoteApkPart(partFile, targetFile)
                      val certMismatch = checkSigningCertificateCompatibility(targetFile, release)
                      if (certMismatch != null) {
                        error(certMismatch)
                      }
                      emitReadyOrPermissionState(targetFile, release)
                      return@coroutineScope Result.success(targetFile)
                    }
                  }
                  partFile.delete()
                  error("Update resume offset expired (HTTP 416). Retry download.")
                }

                if (!response.isSuccessful) {
                  error("APK download failed (HTTP ${response.code}).")
                }
                val contentRange = response.header("Content-Range")
                val isPartialResume = response.code == 206 &&
                  existingBytes > 0L &&
                  (contentRange == null || contentRange.startsWith("bytes $existingBytes-"))
                val body = response.body
                val contentLen = body.contentLength()
                val totalBytes = when {
                  isPartialResume && contentLen > 0L -> existingBytes + contentLen
                  contentLen > 0L -> contentLen
                  else -> release.sizeBytes.coerceAtLeast(1L)
                }
                val buffer = ByteArray(64 * 1024)
                var downloaded = if (isPartialResume) existingBytes else 0L
                var lastEmit = downloaded

                body.byteStream().use { input ->
                  FileOutputStream(partFile, isPartialResume).use { output ->
                    while (true) {
                      currentCoroutineContext().ensureActive()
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
              null
            } finally {
              cancelWatcher.cancel()
            }
          }
          if (earlyResult != null) return@withLock earlyResult

          if (!hasValidApkZipHeader(partFile)) {
            partFile.delete()
            error("Downloaded update failed ZIP/APK magic header check.")
          }
          if (release.sizeBytes > 0L && partFile.length() != release.sizeBytes) {
            val got = partFile.length()
            if (got > release.sizeBytes) partFile.delete()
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

          promoteApkPart(partFile, targetFile)
          val certMismatch = checkSigningCertificateCompatibility(targetFile, release)
          if (certMismatch != null) {
            error(certMismatch)
          }
          emitReadyOrPermissionState(targetFile, release)
          Result.success(targetFile)
        } catch (c: CancellationException) {
          activeNetCall?.cancel()
          _state.value = AppUpdateState.UpdateAvailable(
            installedCommit = installedCommitSha(),
            release = release,
          )
          throw c
        } catch (err: Throwable) {
          if (activeNetCall?.isCanceled() == true || !currentCoroutineContext().isActive) {
            _state.value = AppUpdateState.UpdateAvailable(
              installedCommit = installedCommitSha(),
              release = release,
            )
            throw CancellationException("Direct APK download cancelled", err)
          }
          if (err !is IOException && partFile.exists() && release.sizeBytes > 0L && partFile.length() >= release.sizeBytes) {
            partFile.delete()
          }
          _state.value = AppUpdateState.Error(err.message ?: "Failed to download direct APK update.")
          Result.failure(err)
        } finally {
          activeNetCall?.let { activeCall.compareAndSet(it, null) }
          activeDownloadJob.compareAndSet(currentJob, null)
        }
      }
    }

  private fun promoteApkPart(partFile: File, targetFile: File) {
    if (targetFile.exists()) {
      targetFile.delete()
    }
    if (!partFile.renameTo(targetFile)) {
      partFile.copyTo(targetFile, overwrite = true)
      partFile.delete()
    }
  }

  private fun checkSigningCertificateCompatibility(
    apkFile: File,
    release: AppUpdateReleaseInfo,
  ): String? = runCatching {
    val pm = context.packageManager
    val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
    val installedSigs = pm.getPackageInfo(context.packageName, flags)
      .signingInfo
      ?.apkContentsSigners
      ?.map { sha256Hex(it.toByteArray()) }
      ?.toSet()
      .orEmpty()
    val archiveSigs = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
      ?.signingInfo
      ?.apkContentsSigners
      ?.map { sha256Hex(it.toByteArray()) }
      ?.toSet()
      .orEmpty()
    if (installedSigs.isNotEmpty() && archiveSigs.isNotEmpty() && installedSigs.intersect(archiveSigs).isEmpty()) {
      val installedFp = installedSigs.first().take(12)
      val remoteFp = archiveSigs.first().take(12)
      "Signing certificate mismatch: published APK (${release.commitSha}, key $remoteFp…) was signed with a different keystore than this installed build (key $installedFp…). Republish with the same keystore or uninstall before installing."
    } else {
      null
    }
  }.getOrNull()

  private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

  private fun emitReadyOrPermissionState(targetFile: File, release: AppUpdateReleaseInfo) {
    _state.value = if (canInstallPackages()) {
      AppUpdateState.ReadyToInstall(apkFile = targetFile, release = release)
    } else {
      AppUpdateState.PermissionRequired(
        apkFile = targetFile,
        release = release,
        message = "Allow AiClipStudio to install updates in Android Settings to continue.",
      )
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
        message = "Allow AiClipStudio to install updates in Android Settings to continue.",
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

  fun buildInstallIntentResult(apkFile: File): Result<Intent> = runCatching {
    require(apkFile.isFile && apkFile.length() > 0L) {
      "Update APK file is missing or empty (${apkFile.name}). Re-download the update."
    }
    buildInstallIntent(apkFile)
  }.onFailure { err ->
    reportInstallError(err.message ?: "Unable to launch Android APK installer.")
  }

  fun reportInstallError(message: String) {
    _state.value = AppUpdateState.Error(message.ifBlank { "Unable to launch Android APK installer." })
  }

  fun buildUnknownSourcesSettingsIntent(): Intent =
    Intent(
      Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
      "package:${context.packageName}".toUri(),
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
    const val META_BUILD_TIMESTAMP = "com.clipstudio.BUILD_TIMESTAMP"
    private const val USER_AGENT = "AiClipStudio-Android"

    fun parseManifestJson(jsonText: String): AppUpdateReleaseInfo? = runCatching {
      val root: JsonObject = Json.parseToJsonElement(jsonText).jsonObject
      val commitSha = root["commitSha"]?.jsonPrimitive?.contentOrNull?.trim()
        ?.takeIf { it.isNotBlank() } ?: return@runCatching null
      val downloadUrl = root["downloadUrl"]?.jsonPrimitive?.contentOrNull?.trim()
        ?.takeIf { it.isNotBlank() } ?: DIRECT_APK_URL
      val versionName = root["versionName"]?.jsonPrimitive?.contentOrNull?.trim()
        ?.takeIf { it.isNotBlank() } ?: "1.0.0"
      val versionCode = root["versionCode"]?.jsonPrimitive?.longOrNull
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
        versionCode = versionCode,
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

    internal fun parseSemVerSegments(versionName: String?): List<Int>? {
      val cleaned = versionName?.trim()
        ?.removePrefix("v")
        ?.removePrefix("V")
        ?.substringBefore('-')
        ?.substringBefore('+')
        ?.takeIf { it.isNotBlank() }
        ?: return null
      val parts = cleaned.split('.')
      if (parts.isEmpty()) return null
      return parts.map { part -> part.toIntOrNull() ?: return null }
    }

    fun compareVersionNames(a: String?, b: String?): Int? {
      val segA = parseSemVerSegments(a) ?: return null
      val segB = parseSemVerSegments(b) ?: return null
      val maxLen = maxOf(segA.size, segB.size)
      for (i in 0 until maxLen) {
        val va = segA.getOrElse(i) { 0 }
        val vb = segB.getOrElse(i) { 0 }
        if (va != vb) return va.compareTo(vb)
      }
      return 0
    }

    fun evaluateRelease(
      installedVersionName: String,
      installedVersionCode: Long,
      installedCommit: String?,
      installedPublishedAtIso: String?,
      release: AppUpdateReleaseInfo,
    ): UpdateCheckVerdict {
      val remoteSha = release.commitSha.trim().removePrefix("sha-").trim()
      if (remoteSha.isBlank()) return UpdateCheckVerdict.UP_TO_DATE

      val installedSha = installedCommit?.trim()?.removePrefix("sha-")?.trim().orEmpty()
      val isDevPlaceholder = installedSha.isBlank() || installedSha.equals("dev", ignoreCase = true)
      if (!isDevPlaceholder &&
        (
          remoteSha.startsWith(installedSha, ignoreCase = true) ||
            installedSha.startsWith(remoteSha, ignoreCase = true)
          )
      ) {
        return UpdateCheckVerdict.UP_TO_DATE
      }

      val remoteCode = release.versionCode
      if (remoteCode != null && remoteCode > 0L && installedVersionCode > 0L) {
        if (remoteCode < installedVersionCode) return UpdateCheckVerdict.DEV_AHEAD
        if (remoteCode > installedVersionCode) return UpdateCheckVerdict.UPDATE_AVAILABLE
      }

      val verCmp = compareVersionNames(release.versionName, installedVersionName)
      if (verCmp != null) {
        if (verCmp < 0) return UpdateCheckVerdict.DEV_AHEAD
        if (verCmp > 0) return UpdateCheckVerdict.UPDATE_AVAILABLE
      }

      if (isDevPlaceholder) {
        return UpdateCheckVerdict.DEV_AHEAD
      }

      val installedTime = installedPublishedAtIso?.takeIf { it.isNotBlank() }
        ?.let { runCatching { Instant.parse(it.trim()) }.getOrNull() }
      val remoteTime = release.publishedAtIso.takeIf { it.isNotBlank() }
        ?.let { runCatching { Instant.parse(it.trim()) }.getOrNull() }
      if (installedTime != null && remoteTime != null) {
        return if (remoteTime <= installedTime) {
          UpdateCheckVerdict.DEV_AHEAD
        } else {
          UpdateCheckVerdict.UPDATE_AVAILABLE
        }
      }

      return UpdateCheckVerdict.UPDATE_AVAILABLE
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
