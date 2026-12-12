package com.clipstudio.core.ml

import android.app.Application
import android.content.pm.ServiceInfo
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.ForegroundUpdater
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import androidx.work.workDataOf
import com.clipstudio.core.data.db.LlmModelDao
import com.clipstudio.core.data.db.LlmModelEntity
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.ml.harness.DeviceSocFamily
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.ml.llm.LaunchAutoDownloadResult
import com.clipstudio.core.ml.llm.ModelDownloadManager
import com.clipstudio.core.ml.llm.ModelDownloadWorker
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.ModelDownloadState
import com.google.common.util.concurrent.ListenableFuture
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModelDownloadQuotaAndManifestTest {

  private class RecordingLlmModelDao : LlmModelDao {
    private val rows = MutableStateFlow<Map<String, LlmModelEntity>>(emptyMap())
    val updateCalls = CopyOnWriteArrayList<Pair<String, String>>()

    override fun observeModels(): Flow<List<LlmModelEntity>> =
      rows.map { it.values.sortedBy { row -> row.sizeBytes } }

    override suspend fun getModel(modelId: String): LlmModelEntity? = rows.value[modelId]

    override suspend fun countModels(): Int = rows.value.size

    override suspend fun upsertModels(models: List<LlmModelEntity>) {
      rows.update { cur -> cur + models.associateBy { it.id } }
    }

    override suspend fun upsertModel(model: LlmModelEntity) {
      rows.update { cur -> cur + (model.id to model) }
    }

    override suspend fun setSelectedModelFlag(modelId: String) {
      rows.update { cur -> cur.mapValues { (id, e) -> e.copy(isSelected = id == modelId) } }
    }

    override suspend fun countSelectedModels(): Int = rows.value.values.count { it.isSelected }

    override suspend fun demoteOtherLoadedModels(activeModelId: String) {
      rows.update { cur ->
        cur.mapValues { (id, e) ->
          if (id != activeModelId && e.status == "LOADED") e.copy(status = "INSTALLED") else e
        }
      }
    }

    override suspend fun selectModel(modelId: String) {
      if (getModel(modelId) == null) return
      setSelectedModelFlag(modelId)
    }

    override suspend fun updateDownloadState(
      modelId: String,
      status: String,
      downloadedBytes: Long,
      localPath: String?,
      verifiedSha256: String?,
    ) {
      updateCalls += modelId to status
      rows.update { cur ->
        val existing = cur[modelId] ?: return@update cur
        cur + (
          modelId to existing.copy(
            status = status,
            downloadedBytes = downloadedBytes,
            localPath = localPath,
            verifiedSha256 = verifiedSha256,
          )
        )
      }
    }

    override suspend fun deleteModel(modelId: String) {
      rows.update { it - modelId }
    }
  }

  private fun immediateVoidFuture(): ListenableFuture<Void> = object : ListenableFuture<Void> {
    override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
    override fun isCancelled(): Boolean = false
    override fun isDone(): Boolean = true
    override fun get(): Void? = null
    override fun get(timeout: Long, unit: TimeUnit): Void? = null
    override fun addListener(listener: Runnable, executor: Executor) {
      executor.execute(listener)
    }
  }

  private fun createWorkerParams(input: Data): WorkerParameters {
    val exec = Executors.newSingleThreadExecutor()
    return WorkerParameters(
      UUID.randomUUID(),
      input,
      emptyList(),
      WorkerParameters.RuntimeExtras(),
      0,
      0,
      exec,
      Dispatchers.IO,
      WorkManagerTaskExecutor(exec),
      object : WorkerFactory() {
        override fun createWorker(
          appContext: android.content.Context,
          workerClassName: String,
          workerParameters: WorkerParameters,
        ): ListenableWorker? = null
      },
      ProgressUpdater { _, _, _ -> immediateVoidFuture() },
      ForegroundUpdater { _, _, _ -> immediateVoidFuture() },
    )
  }

  private fun resolveRepoFile(relativePath: String): File {
    val candidates = listOf(
      File(relativePath),
      File("../$relativePath"),
      File("../../$relativePath"),
    )
    return candidates.firstOrNull { it.isFile }
      ?: error("Unable to locate $relativePath from cwd=${File(".").absolutePath}")
  }

  @Test
  fun manifestsEnableDittoDownloadByDefaultAndMatchByteForByte() {
    val pipelineManifest = resolveRepoFile("tools/model-pipeline/models-manifest.json")
    val assetsManifest = resolveRepoFile("core/ml/src/main/assets/models-manifest.json")

    val pipelineText = pipelineManifest.readText()
    val assetsText = assetsManifest.readText()
    assertEquals(
      "tools/model-pipeline/models-manifest.json and core/ml/src/main/assets/models-manifest.json must be identical",
      pipelineText,
      assetsText,
    )
    assertTrue(pipelineText.contains("gemma-4-E2B-it_Google_Tensor_G6.litertlm"))
    assertTrue(pipelineText.contains("gemma-4-E2B-it_MediaTek_MT6991.litertlm"))
    assertTrue(pipelineText.contains("audio-tts-ming-mt6991"))
    assertTrue(pipelineText.contains("ditto-talkinghead-litert-mt6991"))

    val root = Json.parseToJsonElement(pipelineText).jsonObject
    val groups = root["groups"]!!.jsonArray
    val dittoGroup = groups
      .map { it.jsonObject }
      .firstOrNull { it["id"]?.jsonPrimitive?.content == ModelHarnessRegistry.BUNDLE_DITTO_LITERT }
    assertNotNull("ditto-talkinghead-litert group must exist", dittoGroup)

    val files = dittoGroup!!["files"]!!.jsonArray
    assertEquals(6, files.size)
    files.forEach { elem ->
      val obj = elem.jsonObject
      assertTrue(
        "Ditto subgraph ${obj["id"]} must have downloadByDefault == true",
        obj["downloadByDefault"]!!.jsonPrimitive.boolean,
      )
      assertTrue(obj["url"]!!.jsonPrimitive.content.startsWith("https://"))
    }
  }

  @Test
  fun resolveDittoSubgraphFileSkipsCorruptNonTfl3File() {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val modelsDir = File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}").apply {
      deleteRecursively()
      mkdirs()
    }
    val avatarDir = File(context.filesDir, "avatar_models").apply {
      deleteRecursively()
      mkdirs()
    }

    val corruptFile = File(modelsDir, DittoSubgraphSlot.APPEARANCE_EXTRACTOR.fileName).apply {
      writeText("<html>corrupt non-TFL3 file</html>")
    }
    val validFallback = File(avatarDir, DittoSubgraphSlot.APPEARANCE_EXTRACTOR.fileName).apply {
      writeBytes(byteArrayOf(0x1C, 0x00, 0x00, 0x00, 'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(), 0x01))
    }

    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val resolved = registry.resolveDittoSubgraphFile(DittoSubgraphSlot.APPEARANCE_EXTRACTOR)
    assertNotNull(resolved)
    assertEquals(validFallback.absolutePath, resolved!!.absolutePath)
    assertTrue(corruptFile.exists())
  }

  @Test
  fun aggregateStorageHelpersAndBundleFallbackCopyEnforceCombinedQuota() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    File(context.filesDir, "models").deleteRecursively()
    val dao = RecordingLlmModelDao()
    val repo = ModelRepository(dao)
    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val manager = ModelDownloadManager(context, repo, registry)

    val qwen = StudioSeedCatalog.defaultModels().first { it.id == ModelHarnessRegistry.BUNDLE_QWEN3_0_6B }
    val ming = registry.findBundle(ModelHarnessRegistry.BUNDLE_MING_TTS)!!
    val ditto = registry.findBundle(ModelHarnessRegistry.BUNDLE_DITTO_LITERT)!!

    // 1000 MB free: Qwen3 alone (~585 + 256 MB) fits, combined Qwen3 + Ming + Ditto (~3.8 GB + 256 MB) fails!
    val modelsRoot = File(context.filesDir, "models").apply { mkdirs() }
    val blocks1000 = ((1_000L * 1024L * 1024L) / ShadowStatFs.BLOCK_SIZE).toInt()
    ShadowStatFs.registerStats(modelsRoot, blocks1000 * 2, blocks1000, blocks1000)

    val qwenOnly = manager.checkAggregateStorage(listOf(qwen), emptyList())
    assertTrue(qwenOnly.hasSpace)

    val combined1000 = manager.checkAggregateStorage(listOf(qwen), listOf(ming, ditto))
    assertFalse(combined1000.hasSpace)
    assertTrue(combined1000.requiredWithHeadroomMb > 3_500L)
    assertTrue(manager.remainingBytesForModel(qwen) == qwen.sizeBytes)
    assertTrue(manager.remainingBytesForBundle(ming) == ming.defaultTotalBytes)
    assertTrue(manager.remainingBytesForBundle(ditto) == ditto.defaultTotalBytes)

    // 5000 MB free: combined download fits
    val blocks5000 = ((5_000L * 1024L * 1024L) / ShadowStatFs.BLOCK_SIZE).toInt()
    ShadowStatFs.registerStats(modelsRoot, blocks5000 * 2, blocks5000, blocks5000)
    val combined5000 = manager.checkAggregateStorage(listOf(qwen), listOf(ming, ditto))
    assertTrue(combined5000.hasSpace)

    // Already-installed model has 0 remaining bytes
    assertEquals(0L, manager.remainingBytesForModel(qwen.copy(status = LlmModelStatus.INSTALLED)))

    // Non-HTTPS bundle copy has zero adb push developer text
    val localOnlyBundle = registry.findBundle(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT)!!
    val errMap = manager.enqueueBundleDownload(localOnlyBundle).first()
    val err = errMap[localOnlyBundle.id] as ModelDownloadState.Error
    assertFalse(err.message.contains("adb push", ignoreCase = true))
  }

  @Test
  fun socAutoDownloadHookPlansAndEnqueuesWithoutDuplicatesOrMt6991Builds(): Unit = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    if (!WorkManager.isInitialized()) {
      val testFactory = object : WorkerFactory() {
        override fun createWorker(
          appContext: android.content.Context,
          workerClassName: String,
          workerParameters: WorkerParameters,
        ): ListenableWorker = object : CoroutineWorker(appContext, workerParameters) {
          override suspend fun doWork(): Result {
            kotlinx.coroutines.awaitCancellation()
          }
        }
      }
      WorkManager.initialize(
        context,
        Configuration.Builder()
          .setMinimumLoggingLevel(Log.ERROR)
          .setWorkerFactory(testFactory)
          .build(),
      )
    }
    val wm = WorkManager.getInstance(context)
    wm.cancelAllWork().result.get(5, TimeUnit.SECONDS)
    wm.pruneWork().result.get(5, TimeUnit.SECONDS)

    File(context.filesDir, "models").deleteRecursively()
    val dao = RecordingLlmModelDao()
    val repo = ModelRepository(dao)
    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val manager = ModelDownloadManager(context, repo, registry)

    // SoC detection covers Tensor G6, Dimensity MT6991, and Generic ARM64 safely
    assertEquals(
      DeviceSocFamily.TENSOR_G6,
      registry.detectDeviceSocFamily("Google", "Tensor G6", "laguna", "frankel", "laguna"),
    )
    assertEquals(
      DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991,
      registry.detectDeviceSocFamily("Mediatek", "MT6991", "mt6991", "klimt", "klimt"),
    )
    assertEquals(
      DeviceSocFamily.GENERIC_ARM64,
      registry.detectDeviceSocFamily("Qualcomm", "SM8750", "sun", "generic", "sun"),
    )

    // Requirement plan uses only Phase-1 verified HTTPS + downloadByDefault=true artifacts (no MT6991 builds)
    val mtPlan = registry.resolveDeviceModelRequirementPlan(DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991)
    assertEquals(
      listOf(
        ModelHarnessRegistry.BUNDLE_QWEN3_0_6B,
        ModelHarnessRegistry.BUNDLE_MING_TTS,
        ModelHarnessRegistry.BUNDLE_DITTO_LITERT,
      ),
      mtPlan.requiredBundleIds,
    )
    assertFalse(mtPlan.allRequiredReady)
    assertTrue(mtPlan.missingArtifactUrls.all { it.startsWith("https://") })
    assertEquals(
      com.clipstudio.core.model.LlmBackend.NPU,
      com.clipstudio.core.ml.llm.LiteRtLlmEngine.sanitizeBackendForFile(
        "gemma-4-E2B-it_MediaTek_MT6991.litertlm",
        com.clipstudio.core.model.LlmBackend.GPU,
      ),
    )
    assertEquals(
      com.clipstudio.core.model.LlmBackend.NPU,
      com.clipstudio.core.ml.llm.LiteRtLlmEngine.sanitizeBackendForFile(
        "gemma-4-E2B-it_Google_Tensor_G6.litertlm",
        com.clipstudio.core.model.LlmBackend.GPU,
      ),
    )
    assertTrue(
      StudioSeedCatalog.defaultModels().any {
        it.id == ModelHarnessRegistry.BUNDLE_GEMMA_4_E2B_MT6991 &&
          it.fileName == "gemma-4-E2B-it_MediaTek_MT6991.litertlm"
      },
    )
    assertTrue(mtPlan.missingArtifactUrls.any { it.contains("tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/") })

    val models = StudioSeedCatalog.defaultModels()
    val modelsRoot = File(context.filesDir, "models").apply { mkdirs() }

    // 1. Insufficient aggregate free space (1000 MB) blocks launch auto-download with zero queued jobs
    val blocks1000 = ((1_000L * 1024L * 1024L) / ShadowStatFs.BLOCK_SIZE).toInt()
    ShadowStatFs.registerStats(modelsRoot, blocks1000 * 2, blocks1000, blocks1000)
    val blocked = manager.enqueueRequiredDeviceModelsOnLaunch(models = models, socFamily = DeviceSocFamily.TENSOR_G6)
    assertTrue(blocked is LaunchAutoDownloadResult.InsufficientStorage)
    assertTrue(wm.getWorkInfosByTag(ModelDownloadWorker.TAG_MODEL_DOWNLOAD).get().isEmpty())

    // 2. Sufficient free space (6000 MB) enqueues Qwen3 + Ming (incl. voice encoders) + Ditto (1 + 17 + 6 = 24 jobs)
    val blocks6000 = ((6_000L * 1024L * 1024L) / ShadowStatFs.BLOCK_SIZE).toInt()
    ShadowStatFs.registerStats(modelsRoot, blocks6000 * 2, blocks6000, blocks6000)
    val firstRun = manager.enqueueRequiredDeviceModelsOnLaunch(models = models, socFamily = DeviceSocFamily.TENSOR_G6)
    assertTrue(firstRun is LaunchAutoDownloadResult.Enqueued)
    val enqueued = firstRun as LaunchAutoDownloadResult.Enqueued
    assertEquals(listOf(ModelHarnessRegistry.BUNDLE_QWEN3_0_6B), enqueued.enqueuedSingleModels)
    assertEquals(
      listOf(ModelHarnessRegistry.BUNDLE_MING_TTS, ModelHarnessRegistry.BUNDLE_DITTO_LITERT),
      enqueued.enqueuedBundles,
    )

    val firstWorkIds = wm.getWorkInfosByTag(ModelDownloadWorker.TAG_MODEL_DOWNLOAD)
      .get()
      .filter { it.state != WorkInfo.State.CANCELLED }
      .map { it.id }
      .toSet()
    assertEquals(24, firstWorkIds.size)

    val secondRun = manager.enqueueRequiredDeviceModelsOnLaunch(models = models, socFamily = DeviceSocFamily.TENSOR_G6)
    assertTrue(secondRun is LaunchAutoDownloadResult.Enqueued)
    val secondWorkIds = wm.getWorkInfosByTag(ModelDownloadWorker.TAG_MODEL_DOWNLOAD)
      .get()
      .filter { it.state != WorkInfo.State.CANCELLED }
      .map { it.id }
      .toSet()
    assertEquals(firstWorkIds, secondWorkIds)

    wm.cancelAllWork().result.get(5, TimeUnit.SECONDS)
    Unit
  }

  @Test
  fun importLocalModelValidatesExtensionAndContainerMagicAndDeletesFailedDest() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    File(context.filesDir, "models").deleteRecursively()
    val repo = ModelRepository(RecordingLlmModelDao())
    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    val manager = ModelDownloadManager(context, repo, registry)

    val txtFile = File(context.cacheDir, "notes.txt").apply {
      writeText("plain text notes, not a model")
    }
    val txtResult = manager.importLocalModel(Uri.fromFile(txtFile), "local_alias.litertlm")
    assertTrue("Expected .txt URI to be rejected", txtResult.isFailure)
    assertFalse(File(context.filesDir, "models/local_alias.litertlm").exists())

    val fakeContentLitert = File(context.cacheDir, "bad_payload.litertlm").apply {
      writeText("<html><body>502 Bad Gateway</body></html>")
    }
    val fakeResult = manager.importLocalModel(Uri.fromFile(fakeContentLitert), "bad_payload.litertlm")
    assertTrue("Expected non-binary header .litertlm to be rejected", fakeResult.isFailure)
    assertFalse(
      "Failed import must delete destination file",
      File(context.filesDir, "models/bad_payload.litertlm").exists(),
    )

    val emptyLitert = File(context.cacheDir, "empty.litertlm").apply { writeBytes(ByteArray(0)) }
    assertTrue(manager.importLocalModel(Uri.fromFile(emptyLitert), "empty.litertlm").isFailure)
    assertFalse(File(context.filesDir, "models/empty.litertlm").exists())

    // Valid LITERTLM header
    val litertLmFile = File(context.cacheDir, "valid_header.litertlm").apply {
      writeBytes("LITERTLM".toByteArray(Charsets.US_ASCII) + byteArrayOf(1, 2, 3, 4))
    }
    val okLitert = manager.importLocalModel(Uri.fromFile(litertLmFile), "")
    assertTrue("Expected valid LITERTLM header to succeed: ${okLitert.exceptionOrNull()?.message}", okLitert.isSuccess)
    val (destLitert, sha1) = okLitert.getOrThrow()
    assertTrue(destLitert.isFile)
    assertEquals(ModelDownloadWorker.computeSha256(destLitert), sha1)

    // Valid ZIP header (PK\u0003\u0004)
    val zipContainer = File(context.cacheDir, "zip_container.litertlm").apply {
      writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00, 0x01))
    }
    assertTrue(manager.importLocalModel(Uri.fromFile(zipContainer), "zip_container.litertlm").isSuccess)

    // Valid TFL3 offset-4 header
    val tfl3Container = File(context.cacheDir, "tfl3_container.litertlm").apply {
      writeBytes(byteArrayOf(0x1C, 0x00, 0x00, 0x00, 'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(), 0x00))
    }
    assertTrue(manager.importLocalModel(Uri.fromFile(tfl3Container), "tfl3_container.litertlm").isSuccess)
  }

  @Test
  fun modelDownloadWorkerSkipsDbUpdatesForBundleSubdirAndSupportsForegroundAndCooperativeCancel() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Application>()
    File(context.filesDir, "models").deleteRecursively()
    val modelsRoot = File(context.filesDir, "models").apply { mkdirs() }
    val blocks2048 = ((2_048L * 1024L * 1024L) / ShadowStatFs.BLOCK_SIZE).toInt()
    ShadowStatFs.registerStats(modelsRoot, blocks2048 * 2, blocks2048, blocks2048)

    val dao = RecordingLlmModelDao()
    dao.upsertModels(StudioSeedCatalog.defaultModels().map {
      LlmModelEntity(
        id = it.id,
        displayName = it.displayName,
        repoId = it.repoId,
        fileName = it.fileName,
        sizeBytes = it.sizeBytes,
        contextLength = it.contextLength,
        quantization = it.quantization,
        supportedBackendsCsv = it.supportedBackends.joinToString(",") { b -> b.name },
        downloadUrl = it.downloadUrl,
        expectedSha256 = it.expectedSha256,
        verifiedSha256 = null,
        localPath = null,
        status = it.status.name,
        downloadedBytes = 0L,
        isSelected = it.isSelected,
      )
    })
    val repo = ModelRepository(dao)

    val payload = byteArrayOf(
      0x1C, 0x00, 0x00, 0x00,
      'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(),
    ) + ByteArray(4096) { 0x5A }
    val sha = MessageDigest.getInstance("SHA-256")
      .digest(payload)
      .joinToString("") { "%02x".format(it) }

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/fast") { ex ->
      ex.sendResponseHeaders(200, payload.size.toLong())
      ex.responseBody.use { it.write(payload) }
    }
    val slowStarted = java.util.concurrent.CountDownLatch(1)
    server.createContext("/slow") { ex ->
      ex.sendResponseHeaders(200, (payload.size * 4).toLong())
      runCatching {
        ex.responseBody.use { out ->
          out.write(payload)
          out.flush()
          slowStarted.countDown()
          Thread.sleep(2_000L)
        }
      }
    }
    server.start()
    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val client = OkHttpClient.Builder().readTimeout(15, TimeUnit.SECONDS).build()

      // 1. Bundle artifact (subdir != null) -> zero LlmModelDao updateDownloadState calls!
      dao.updateCalls.clear()
      val bundleWorker = ModelDownloadWorker(
        appContext = context,
        params = createWorkerParams(
          workDataOf(
            ModelDownloadWorker.KEY_MODEL_ID to "ditto-talkinghead-litert__ditto-litert-appearance",
            ModelDownloadWorker.KEY_DOWNLOAD_URL to "$baseUrl/fast",
            ModelDownloadWorker.KEY_FILE_NAME to "appearance_extractor.tflite",
            ModelDownloadWorker.KEY_SUBDIR to ModelHarnessRegistry.BUNDLE_DITTO_LITERT,
            ModelDownloadWorker.KEY_EXPECTED_SIZE to payload.size.toLong(),
            ModelDownloadWorker.KEY_EXPECTED_SHA256 to sha,
          ),
        ),
        okHttpClient = client,
        modelRepository = repo,
      )

      val fgInfo: ForegroundInfo = bundleWorker.getForegroundInfo()
      assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, fgInfo.foregroundServiceType)

      val bundleResult = bundleWorker.doWork()
      assertTrue("Expected bundle worker success, got $bundleResult", bundleResult is ListenableWorker.Result.Success)
      assertTrue(
        File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}/appearance_extractor.tflite").isFile,
      )
      assertTrue(
        "Bundle download (subdir != null) must skip llm_models DB updates, got ${dao.updateCalls}",
        dao.updateCalls.isEmpty(),
      )

      // 2. Single model (subdir == null) -> writes DOWNLOADING -> VERIFYING -> INSTALLED to LlmModelDao!
      dao.updateCalls.clear()
      val singleWorker = ModelDownloadWorker(
        appContext = context,
        params = createWorkerParams(
          workDataOf(
            ModelDownloadWorker.KEY_MODEL_ID to ModelHarnessRegistry.BUNDLE_QWEN3_0_6B,
            ModelDownloadWorker.KEY_DOWNLOAD_URL to "$baseUrl/fast",
            ModelDownloadWorker.KEY_FILE_NAME to "Qwen3-0.6B.litertlm",
            ModelDownloadWorker.KEY_EXPECTED_SIZE to payload.size.toLong(),
            ModelDownloadWorker.KEY_EXPECTED_SHA256 to sha,
          ),
        ),
        okHttpClient = client,
        modelRepository = repo,
      )
      val singleResult = singleWorker.doWork()
      assertTrue(singleResult is ListenableWorker.Result.Success)
      assertEquals(
        listOf(
          ModelHarnessRegistry.BUNDLE_QWEN3_0_6B to LlmModelStatus.DOWNLOADING.name,
          ModelHarnessRegistry.BUNDLE_QWEN3_0_6B to LlmModelStatus.DOWNLOADING.name,
          ModelHarnessRegistry.BUNDLE_QWEN3_0_6B to LlmModelStatus.VERIFYING.name,
          ModelHarnessRegistry.BUNDLE_QWEN3_0_6B to LlmModelStatus.INSTALLED.name,
        ),
        dao.updateCalls.toList(),
      )

      // 3. Cooperative OkHttp cancellation on slow stream aborts promptly and preserves .part
      val slowWorker = ModelDownloadWorker(
        appContext = context,
        params = createWorkerParams(
          workDataOf(
            ModelDownloadWorker.KEY_MODEL_ID to ModelHarnessRegistry.BUNDLE_QWEN3_0_6B,
            ModelDownloadWorker.KEY_DOWNLOAD_URL to "$baseUrl/slow",
            ModelDownloadWorker.KEY_FILE_NAME to "SlowModel.litertlm",
            ModelDownloadWorker.KEY_EXPECTED_SIZE to (payload.size * 4).toLong(),
          ),
        ),
        okHttpClient = client,
        modelRepository = repo,
      )
      var sawCancel = false
      val job = launch(Dispatchers.IO) {
        try {
          slowWorker.doWork()
        } catch (c: CancellationException) {
          sawCancel = true
          throw c
        }
      }
      kotlinx.coroutines.withContext(Dispatchers.IO) {
        slowStarted.await(5, TimeUnit.SECONDS)
      }
      delay(100L)
      withTimeout(5_000L) {
        job.cancel()
        job.join()
      }
      assertTrue("Expected CancellationException when cancelling ModelDownloadWorker", sawCancel)
      assertTrue(File(context.filesDir, "models/SlowModel.litertlm.part").isFile)
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun npuDispatchDirectoryResolverIsolatesSingleVendorAndMt6991SubgraphsResolveCleanly() {
    val context = ApplicationProvider.getApplicationContext<Application>()
    val fakeNativeLibDir = File(context.cacheDir, "fake_native_lib").apply {
      deleteRecursively()
      mkdirs()
    }
    File(fakeNativeLibDir, "libLiteRtDispatch_MediaTek.so").writeBytes(ByteArray(64) { 0x11 })
    File(fakeNativeLibDir, "libLiteRtDispatch_GoogleTensor.so").writeBytes(ByteArray(64) { 0x22 })
    File(fakeNativeLibDir, "libLiteRtCompilerPlugin_MediaTek.so").writeBytes(ByteArray(64) { 0x33 })
    File(fakeNativeLibDir, "libLiteRtCompilerPlugin_GoogleTensor.so").writeBytes(ByteArray(64) { 0x44 })

    val staging = File(context.cacheDir, "npu_dispatch_test").apply { deleteRecursively() }

    val mtkDir = com.clipstudio.core.ml.harness.NpuDispatchDirectoryResolver.resolveFromLibDir(
      sourceLibDir = fakeNativeLibDir,
      stagingRoot = staging,
      socFamily = DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991,
    )
    assertNotNull(mtkDir)
    assertEquals(
      listOf("libLiteRtDispatch_MediaTek.so"),
      File(mtkDir!!).listFiles()?.map { it.name }?.sorted(),
    )

    val g6Dir = com.clipstudio.core.ml.harness.NpuDispatchDirectoryResolver.resolveFromLibDir(
      sourceLibDir = fakeNativeLibDir,
      stagingRoot = staging,
      socFamily = DeviceSocFamily.TENSOR_G6,
    )
    assertNotNull(g6Dir)
    assertEquals(
      listOf("libLiteRtDispatch_GoogleTensor.so"),
      File(g6Dir!!).listFiles()?.map { it.name }?.sorted(),
    )

    assertEquals(
      null,
      com.clipstudio.core.ml.harness.NpuDispatchDirectoryResolver.resolveFromLibDir(
        sourceLibDir = fakeNativeLibDir,
        stagingRoot = staging,
        socFamily = DeviceSocFamily.GENERIC_ARM64,
      ),
    )

    // Verify Ditto + Ming MT6991 subgraph resolution (APPEARANCE_EXTRACTOR uses MT6991 AOT; DECODER_STITCH stays GPU FP32 base)
    val tfl3Header = byteArrayOf(0x1C, 0x00, 0x00, 0x00, 'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(), 0x01)
    File(context.filesDir, "models").deleteRecursively()
    val dittoBaseDir = File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}").apply { mkdirs() }
    val dittoMtkDir = File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT_MT6991}").apply { mkdirs() }
    val mingBaseDir = File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_MING_TTS}").apply { mkdirs() }
    val mingMtkDir = File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_MING_TTS_MT6991}").apply { mkdirs() }

    val baseAppearance = File(dittoBaseDir, "appearance_extractor.tflite").apply { writeBytes(tfl3Header) }
    val mtkAppearance = File(dittoMtkDir, "appearance_extractor_MediaTek_MT6991.tflite").apply { writeBytes(tfl3Header) }
    val baseDecoder = File(dittoBaseDir, "decoder_stitch.tflite").apply { writeBytes(tfl3Header) }
    val mtkDecoder = File(dittoMtkDir, "decoder_stitch_MediaTek_MT6991.tflite").apply { writeBytes(tfl3Header) }
    val mtkMingSpk = File(mingMtkDir, "spk_wav44k_fp32_MediaTek_MT6991.tflite").apply { writeBytes(tfl3Header) }

    val registry = ModelHarnessRegistry(context, PlayAiPackDeliveryManager(context))
    assertEquals(
      mtkAppearance.canonicalPath,
      registry.resolveDittoSubgraphFile(
        slot = DittoSubgraphSlot.APPEARANCE_EXTRACTOR,
        socFamily = DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991,
      )?.canonicalPath,
    )
    assertEquals(
      baseAppearance.canonicalPath,
      registry.resolveDittoSubgraphFile(
        slot = DittoSubgraphSlot.APPEARANCE_EXTRACTOR,
        socFamily = DeviceSocFamily.GENERIC_ARM64,
      )?.canonicalPath,
    )
    assertEquals(
      baseDecoder.canonicalPath,
      registry.resolveDittoSubgraphFile(
        slot = DittoSubgraphSlot.DECODER_STITCH,
        socFamily = DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991,
      )?.canonicalPath,
    )
    assertEquals(
      baseDecoder.canonicalPath,
      registry.resolveDittoSubgraphFile(
        slot = DittoSubgraphSlot.DECODER_STITCH,
        socFamily = DeviceSocFamily.GENERIC_ARM64,
      )?.canonicalPath,
    )
    assertEquals(
      mtkMingSpk.canonicalPath,
      registry.resolveMingSubgraphAotFile(
        baseFileName = "spk_wav44k_fp32.tflite",
        baseDir = mingBaseDir,
        socFamily = DeviceSocFamily.MEDIATEK_DIMENSITY_MT6991,
      )?.canonicalPath,
    )
  }
}
