package com.clipstudio.e2e

import android.app.Application
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.BrollAssetEntity
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.ClipProjectEntity
import com.clipstudio.core.data.db.ClipWithBeatsEntity
import com.clipstudio.core.data.db.LlmModelDao
import com.clipstudio.core.data.db.LlmModelEntity
import com.clipstudio.core.data.db.RenderJobDao
import com.clipstudio.core.data.db.RenderJobEntity
import com.clipstudio.core.data.db.StoryBeatEntity
import com.clipstudio.core.data.prefs.StudioPreferencesDataStore
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.DataStoreExportJobStore
import com.clipstudio.core.data.repository.DataStoreSessionCheckpointStore
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.data.repository.RenderQueueRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.audio.VoiceRecorderEngine
import com.clipstudio.core.media.player.ClipPlayerController
import com.clipstudio.core.media.player.FilmstripExtractor
import com.clipstudio.core.media.worker.RenderClipWorker
import com.clipstudio.core.media.worker.RenderScheduler
import com.clipstudio.core.ml.audio.LiteRtAudioGenHarness
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.Backend
import com.clipstudio.core.ml.audio.ming.CharClasses
import com.clipstudio.core.ml.audio.ming.GraphCall
import com.clipstudio.core.ml.audio.ming.HostMath
import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.avatar.LiteRtAvatarLipSyncPipeline
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.harness.PlayAiPackDeliveryManager
import com.clipstudio.core.ml.llm.LiteRtLlmEngine
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.ModelDownloadManager
import com.clipstudio.core.ml.llm.ModelDownloadWorker
import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.ThemeMode
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowStatFs
import org.robolectric.shadows.util.DataSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * JUnit rule for NON-Compose coroutine tests only.
 * NEVER apply this rule in tests using `createComposeRule()`, so Robolectric's Looper
 * drives Compose frames and `waitUntil` naturally.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
  val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
  override fun starting(description: Description) {
    Dispatchers.setMain(dispatcher)
  }

  override fun finished(description: Description) {
    Dispatchers.resetMain()
  }
}

/**
 * JVM-lifetime ContextWrapper isolating Jetpack DataStore and WorkManager file paths
 * from Robolectric's per-test temporary Application dir teardown, while dynamically
 * forwarding packageManager / contentResolver / resources to the current test Application.
 */
class E2eStableContextWrapper(
  initialBase: Context,
  private val stableRoot: File,
) : MutableContextWrapper(initialBase) {

  private val stableFilesDir = File(stableRoot, "files").apply { mkdirs() }
  private val stableCacheDir = File(stableRoot, "cache").apply { mkdirs() }
  private val stableCodeCacheDir = File(stableRoot, "code_cache").apply { mkdirs() }
  private val stableNoBackupDir = File(stableRoot, "no_backup").apply { mkdirs() }
  private val stableDatabasesDir = File(stableRoot, "databases").apply { mkdirs() }

  override fun getApplicationContext(): Context = this

  override fun getFilesDir(): File = stableFilesDir.apply { mkdirs() }

  override fun getCacheDir(): File = stableCacheDir.apply { mkdirs() }

  override fun getCodeCacheDir(): File = stableCodeCacheDir.apply { mkdirs() }

  override fun getNoBackupFilesDir(): File = stableNoBackupDir.apply { mkdirs() }

  override fun getDataDir(): File = stableRoot

  override fun getDatabasePath(name: String): File = File(stableDatabasesDir.apply { mkdirs() }, name)

  fun clearAppFilesPreservingInfra() {
    stableFilesDir.listFiles()?.forEach { child ->
      if (child.name != "datastore") {
        child.deleteRecursively()
      }
    }
    stableCacheDir.listFiles()?.forEach { it.deleteRecursively() }
    stableCodeCacheDir.listFiles()?.forEach { it.deleteRecursively() }
  }
}

/**
 * Test WorkerFactory used by Robolectric WorkManager so enqueued HiltWorkers
 * (`ModelDownloadWorker`, `RenderClipWorker`) suspend cleanly until cancelled rather than
 * failing with `NoSuchMethodException` on host JVM without Hilt.
 */
private class E2eSuspendingTestWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
  override suspend fun doWork(): Result {
    val modelId = inputData.getString(ModelDownloadWorker.KEY_MODEL_ID)
    val jobId = inputData.getString(RenderClipWorker.KEY_JOB_ID)
    if (modelId != null) {
      val total = inputData.getLong(ModelDownloadWorker.KEY_EXPECTED_SIZE, 1L)
      setProgress(
        workDataOf(
          ModelDownloadWorker.KEY_MODEL_ID to modelId,
          ModelDownloadWorker.KEY_DOWNLOADED_BYTES to 0L,
          ModelDownloadWorker.KEY_TOTAL_BYTES to total,
          ModelDownloadWorker.KEY_STAGE to "Downloading",
        ),
      )
    } else if (jobId != null) {
      setProgress(
        workDataOf(
          RenderClipWorker.KEY_JOB_ID to jobId,
          RenderClipWorker.KEY_PROGRESS to 10,
          RenderClipWorker.KEY_STAGE to "Compositing",
        ),
      )
    }
    awaitCancellation()
  }
}

private class E2eTestWorkerFactory : WorkerFactory() {
  override fun createWorker(
    appContext: Context,
    workerClassName: String,
    workerParameters: WorkerParameters,
  ): ListenableWorker? = when (workerClassName) {
    ModelDownloadWorker::class.java.name,
    RenderClipWorker::class.java.name,
    -> E2eSuspendingTestWorker(appContext, workerParameters)
    else -> null
  }
}

/**
 * Shared singleton process harness coordinating DataStore, WorkManager, Robolectric shadows,
 * and deterministic test cleanup across all E2E test suites.
 */
object E2eTestEnv {
  private val lock = Any()
  private var stableWrapper: E2eStableContextWrapper? = null
  private var dataStoreSingleton: StudioPreferencesDataStore? = null

  fun acquireStableAppContext(): E2eStableContextWrapper = synchronized(lock) {
    val currentRoboApp = ApplicationProvider.getApplicationContext<Application>()
    val existing = stableWrapper
    if (existing != null) {
      existing.baseContext = currentRoboApp
      return existing
    }
    val root = Files.createTempDirectory("clipstudio-e2e-stable-").toFile().apply {
      deleteOnExit()
    }
    val created = E2eStableContextWrapper(currentRoboApp, root)
    stableWrapper = created
    if (!WorkManager.isInitialized()) {
      val wmExecutor = Executors.newCachedThreadPool(
        ThreadFactory { runnable ->
          Thread(runnable, "clipstudio-e2e-wm-exec").apply { isDaemon = true }
        },
      )
      val wmTaskExecutor = Executors.newSingleThreadExecutor(
        ThreadFactory { runnable ->
          Thread(runnable, "clipstudio-e2e-wm-task").apply { isDaemon = true }
        },
      )
      WorkManager.initialize(
        created,
        Configuration.Builder()
          .setMinimumLoggingLevel(Log.ERROR)
          .setExecutor(wmExecutor)
          .setTaskExecutor(wmTaskExecutor)
          .setWorkerFactory(E2eTestWorkerFactory())
          .build(),
      )
    }
    created
  }

  fun preferencesDataStore(context: Context = acquireStableAppContext()): StudioPreferencesDataStore =
    synchronized(lock) {
      dataStoreSingleton ?: StudioPreferencesDataStore(acquireStableAppContext()).also {
        dataStoreSingleton = it
      }
    }

  /**
   * Empties the durable stores the app shell owns: the session checkpoint and the export jobs.
   *
   * They live in the app's own DataStore, which no other reset reaches, and a test that simulates
   * a cold start has to begin from a clean install: a checkpoint left behind by an earlier journey
   * would offer the restore surface instead of the Home surface, and an old job would sit in the
   * Render queue.
   */
  fun resetDurableStores() {
    val appContext = ApplicationProvider.getApplicationContext<Application>()
    runSuspendingPumpingMain(timeoutMs = 15_000L) {
      DataStoreSessionCheckpointStore(appContext).clear()
      val jobs = DataStoreExportJobStore(appContext)
      jobs.jobs.first().forEach { record -> jobs.delete(record.id) }
    }
  }

  fun resetAll(context: E2eStableContextWrapper = acquireStableAppContext()) {
    ShadowStatFs.reset()
    ShadowAudioRecord.clearSource()
    ShadowMediaPlayer.resetStaticState()
    runCatching {
      val wm = WorkManager.getInstance(context)
      wm.cancelAllWork().result.get(2, TimeUnit.SECONDS)
      wm.pruneWork().result.get(2, TimeUnit.SECONDS)
    }
    val store = preferencesDataStore(context)
    runSuspendingPumpingMain(timeoutMs = 15_000L) {
      store.updateThemeMode(ThemeMode.SYSTEM)
      store.updateDynamicColor(false)
      store.updateMotionPreference(MotionPreference.EXPRESSIVE)
      store.updatePreferredBackend(LlmBackend.GPU)
      store.updateDefaultResolution(ExportResolution.HD_1080_VERTICAL)
      store.updateDefaultFrameRate(ExportFrameRate.FPS_30)
      store.updateAutoCaptions(true)
      store.updateBurnInLowerThird(true)
      store.clearVoiceClone()
      store.clearAvatarClone()
    }
    resetDurableStores()
    context.clearAppFilesPreservingInfra()
  }
}

/**
 * In-memory Room DAO adapter preserving SQLite ordering, cascade-on-delete, and optional
 * `INSERT OR REPLACE` foreign-key cascade bug simulation (`simulateCascadeBug = true`).
 */
class E2eClipProjectDao(
  var simulateCascadeBug: Boolean = false,
) : ClipProjectDao {
  private val lock = Any()
  private val clipsFlow = MutableStateFlow<Map<String, ClipProjectEntity>>(emptyMap())
  private val beatsFlow = MutableStateFlow<Map<String, StoryBeatEntity>>(emptyMap())

  override fun observeAllClips(): Flow<List<ClipWithBeatsEntity>> =
    combine(clipsFlow, beatsFlow) { clips, beats ->
      val beatsByClip = beats.values.groupBy { it.clipId }
      clips.values
        .sortedByDescending { it.updatedAtEpochMs }
        .map { clip ->
          ClipWithBeatsEntity(
            clip = clip,
            beats = beatsByClip[clip.id].orEmpty().sortedBy { it.orderIndex },
          )
        }
    }

  override fun observeClipById(clipId: String): Flow<ClipWithBeatsEntity?> =
    observeAllClips().map { list -> list.firstOrNull { it.clip.id == clipId } }

  override suspend fun getClipById(clipId: String): ClipWithBeatsEntity? = synchronized(lock) {
    val clip = clipsFlow.value[clipId] ?: return null
    val beats = beatsFlow.value.values
      .filter { it.clipId == clipId }
      .sortedBy { it.orderIndex }
    ClipWithBeatsEntity(clip = clip, beats = beats)
  }

  override suspend fun countClips(): Int = clipsFlow.value.size

  override suspend fun upsertClip(clip: ClipProjectEntity) = synchronized(lock) {
    val existed = clipsFlow.value.containsKey(clip.id)
    if (simulateCascadeBug && existed) {
      beatsFlow.update { current -> current.filterValues { it.clipId != clip.id } }
    }
    clipsFlow.update { it + (clip.id to clip) }
  }

  override suspend fun upsertBeats(beats: List<StoryBeatEntity>) = synchronized(lock) {
    beatsFlow.update { current ->
      val next = current.toMutableMap()
      beats.forEach { next[it.id] = it }
      next
    }
  }

  override suspend fun upsertBeat(beat: StoryBeatEntity) = synchronized(lock) {
    beatsFlow.update { it + (beat.id to beat) }
  }

  override suspend fun deleteBeatsForClip(clipId: String) = synchronized(lock) {
    beatsFlow.update { current -> current.filterValues { it.clipId != clipId } }
  }

  override suspend fun deleteClip(clipId: String) = synchronized(lock) {
    clipsFlow.update { it - clipId }
    beatsFlow.update { current -> current.filterValues { it.clipId != clipId } }
  }

  override suspend fun updateBeatVoiceover(beatId: String, voiceoverPath: String?) = synchronized(lock) {
    beatsFlow.update { current ->
      val existing = current[beatId] ?: return@update current
      current + (beatId to existing.copy(voiceoverPath = voiceoverPath))
    }
  }

  override suspend fun updateBeatDuration(beatId: String, durationMs: Long) = synchronized(lock) {
    beatsFlow.update { current ->
      val existing = current[beatId] ?: return@update current
      current + (beatId to existing.copy(durationMs = durationMs))
    }
  }

  override suspend fun updateClipTrimRange(clipId: String, startMs: Long, endMs: Long, updatedAt: Long) = synchronized(lock) {
    clipsFlow.update { current ->
      val existing = current[clipId] ?: return@update current
      current + (clipId to existing.copy(trimStartMs = startMs, trimEndMs = endMs, updatedAtEpochMs = updatedAt))
    }
  }

  override suspend fun updateClipPlaybackSpeed(clipId: String, playbackSpeed: Float, updatedAt: Long) = synchronized(lock) {
    clipsFlow.update { current ->
      val existing = current[clipId] ?: return@update current
      current + (clipId to existing.copy(playbackSpeed = playbackSpeed, updatedAtEpochMs = updatedAt))
    }
  }

  override suspend fun updateClipAvatarStyle(clipId: String, avatarStyle: String, updatedAt: Long) = synchronized(lock) {
    clipsFlow.update { current ->
      val existing = current[clipId] ?: return@update current
      current + (clipId to existing.copy(avatarStyle = avatarStyle, updatedAtEpochMs = updatedAt))
    }
  }

  override suspend fun updateClipStatus(clipId: String, status: String, updatedAt: Long) = synchronized(lock) {
    clipsFlow.update { current ->
      val existing = current[clipId] ?: return@update current
      current + (clipId to existing.copy(status = status, updatedAtEpochMs = updatedAt))
    }
  }

  override suspend fun upsertClipWithBeats(clip: ClipProjectEntity, beats: List<StoryBeatEntity>) {
    synchronized(lock) {
      upsertClipSync(clip)
      beatsFlow.update { current ->
        val filtered = current.filterValues { it.clipId != clip.id }.toMutableMap()
        beats.forEach { filtered[it.id] = it }
        filtered
      }
    }
  }

  private fun upsertClipSync(clip: ClipProjectEntity) {
    val existed = clipsFlow.value.containsKey(clip.id)
    if (simulateCascadeBug && existed) {
      beatsFlow.update { current -> current.filterValues { it.clipId != clip.id } }
    }
    clipsFlow.update { it + (clip.id to clip) }
  }
}

class E2eBrollAssetDao : BrollAssetDao {
  private val assetsFlow = MutableStateFlow<Map<String, BrollAssetEntity>>(emptyMap())

  override fun observeAllAssets(): Flow<List<BrollAssetEntity>> =
    assetsFlow.map { map ->
      map.values.sortedWith(compareBy<BrollAssetEntity> { it.kind }.thenBy { it.title })
    }

  override suspend fun countAssets(): Int = assetsFlow.value.size

  override suspend fun upsertAsset(asset: BrollAssetEntity) {
    assetsFlow.update { it + (asset.id to asset) }
  }

  override suspend fun upsertAssets(assets: List<BrollAssetEntity>) {
    assetsFlow.update { current ->
      val next = current.toMutableMap()
      assets.forEach { next[it.id] = it }
      next
    }
  }

  override suspend fun deleteAsset(id: String) {
    assetsFlow.update { it - id }
  }
}

class E2eRenderJobDao : RenderJobDao {
  private val jobsFlow = MutableStateFlow<Map<String, RenderJobEntity>>(emptyMap())

  override fun observeRenderJobs(): Flow<List<RenderJobEntity>> =
    jobsFlow.map { map -> map.values.sortedByDescending { it.createdAtEpochMs } }

  override suspend fun getRenderJob(jobId: String): RenderJobEntity? = jobsFlow.value[jobId]

  override suspend fun upsertJob(job: RenderJobEntity) {
    jobsFlow.update { it + (job.id to job) }
  }

  override suspend fun updateJobState(
    jobId: String,
    status: String,
    progress: Int,
    outputPath: String?,
    errorMessage: String?,
  ) {
    jobsFlow.update { current ->
      val existing = current[jobId] ?: return@update current
      current + (
        jobId to existing.copy(
          status = status,
          progressPercent = progress,
          outputPath = outputPath ?: existing.outputPath,
          errorMessage = errorMessage,
        )
      )
    }
  }

  override suspend fun deleteJob(jobId: String) {
    jobsFlow.update { it - jobId }
  }

  override suspend fun deleteJobsForClip(clipId: String) {
    jobsFlow.update { cur -> cur.filterValues { it.clipId != clipId } }
  }
}

class E2eLlmModelDao : LlmModelDao {
  private val modelsFlow = MutableStateFlow<Map<String, LlmModelEntity>>(emptyMap())

  override fun observeModels(): Flow<List<LlmModelEntity>> =
    modelsFlow.map { map -> map.values.sortedBy { it.sizeBytes } }

  override suspend fun getModel(modelId: String): LlmModelEntity? = modelsFlow.value[modelId]

  override suspend fun countModels(): Int = modelsFlow.value.size

  override suspend fun upsertModels(models: List<LlmModelEntity>) {
    modelsFlow.update { current ->
      val next = current.toMutableMap()
      models.forEach { next[it.id] = it }
      next
    }
  }

  override suspend fun upsertModel(model: LlmModelEntity) {
    modelsFlow.update { it + (model.id to model) }
  }

  override suspend fun setSelectedModelFlag(modelId: String) {
    modelsFlow.update { current ->
      current.mapValues { (id, entity) -> entity.copy(isSelected = id == modelId) }
    }
  }

  override suspend fun countSelectedModels(): Int = modelsFlow.value.values.count { it.isSelected }

  override suspend fun demoteOtherLoadedModels(activeModelId: String) {
    modelsFlow.update { current ->
      current.mapValues { (id, entity) ->
        if (id != activeModelId && entity.status == "LOADED") entity.copy(status = "INSTALLED") else entity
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
    modelsFlow.update { current ->
      val existing = current[modelId] ?: return@update current
      current + (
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
    modelsFlow.update { it - modelId }
  }
}

/**
 * Container wiring real production repositories, engines, and managers over our SQL-semantics
 * DAO adapters and stable Robolectric Context.
 */
class E2eStudioContainer(
  val context: E2eStableContextWrapper = E2eTestEnv.acquireStableAppContext(),
  simulateCascadeBug: Boolean = false,
) {
  val clipDao = E2eClipProjectDao(simulateCascadeBug = simulateCascadeBug)
  val brollDao = E2eBrollAssetDao()
  val renderJobDao = E2eRenderJobDao()
  val llmModelDao = E2eLlmModelDao()

  val preferencesDataStore = E2eTestEnv.preferencesDataStore(context)
  val settingsRepository = SettingsRepository(preferencesDataStore)
  val clipRepository = ClipRepository(clipDao, brollDao)
  val renderQueueRepository = RenderQueueRepository(renderJobDao)
  val modelRepository = ModelRepository(llmModelDao)
  val creatorCloneStore: CreatorCloneStore = CreatorCloneRepository(preferencesDataStore, context)

  val playAiPackDeliveryManager = PlayAiPackDeliveryManager(context)
  val harnessRegistry = ModelHarnessRegistry(context, playAiPackDeliveryManager)
  val memoryOrchestrator = MemoryBudgetOrchestrator()
  val llmEngine = LiteRtLlmEngine(context, memoryOrchestrator, harnessRegistry)
  val audioGenHarness = LiteRtAudioGenHarness(context, harnessRegistry, memoryOrchestrator)
  val dittoHarness = LiteRtDittoAvatarHarness(context, harnessRegistry, memoryOrchestrator)
  val lipSyncPipeline = LiteRtAvatarLipSyncPipeline(context)
  val modelDownloadManager = ModelDownloadManager(context, modelRepository, harnessRegistry)

  val voiceRecorder = VoiceRecorderEngine(context)
  val ttsEngine = OnDeviceTtsEngine(context)
  val playerController = ClipPlayerController(context)
  val filmstripExtractor = FilmstripExtractor(context)
  val renderScheduler = RenderScheduler(context, renderQueueRepository)

  fun createAppUpdateManager(): AppUpdateManager = E2eOkHttpFactory.createAppUpdateManager(context)
}

/**
 * Reflection factory instantiating real `AppUpdateManager` with real `okhttp3.OkHttpClient`
 * (which is on `debugUnitTestRuntimeClasspath` via `:core:ml` even though invisible on
 * `:app` `debugUnitTestCompileClasspath`).
 */
object E2eOkHttpFactory {
  fun createAppUpdateManager(context: Context): AppUpdateManager {
    val okHttpClass = Class.forName("okhttp3.OkHttpClient")
    val okHttpInstance = okHttpClass.getDeclaredConstructor().newInstance()
    val ctor = AppUpdateManager::class.java.getDeclaredConstructor(Context::class.java, okHttpClass)
    return ctor.newInstance(context, okHttpInstance)
  }

  fun createFailingAppUpdateManager(
    context: Context,
    errorMessage: String = "Simulated offline CDN failure",
  ): AppUpdateManager {
    val okHttpClass = Class.forName("okhttp3.OkHttpClient")
    val builderClass = Class.forName("okhttp3.OkHttpClient\$Builder")
    val interceptorClass = Class.forName("okhttp3.Interceptor")
    val builder = builderClass.getDeclaredConstructor().newInstance()
    val interceptorProxy = Proxy.newProxyInstance(
      interceptorClass.classLoader,
      arrayOf(interceptorClass),
    ) { _, method, _ ->
      if (method.name == "intercept") {
        throw IOException(errorMessage)
      }
      null
    }
    builderClass.getMethod("addInterceptor", interceptorClass).invoke(builder, interceptorProxy)
    val okHttpInstance = builderClass.getMethod("build").invoke(builder)
    val ctor = AppUpdateManager::class.java.getDeclaredConstructor(Context::class.java, okHttpClass)
    return ctor.newInstance(context, okHttpInstance)
  }

  /**
   * Routes OkHttp requests made by real [AppUpdateManager] to a local JVM `HttpServer`
   * on `127.0.0.1` so `checkForUpdates()` and `downloadAndPrepareInstall()` exercise full
   * real HTTP/JSON/APK-header/SHA-256 verification without touching external internet.
   */
  fun withLocalHttpAppUpdateManager(
    context: Context,
    handler: (path: String) -> LocalHttpResponse,
    block: suspend (AppUpdateManager) -> Unit,
  ) {
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { exchange ->
      val resp = handler(exchange.requestURI.path)
      exchange.responseHeaders.add("Content-Type", resp.contentType)
      exchange.sendResponseHeaders(resp.statusCode, resp.body.size.toLong())
      exchange.responseBody.use { it.write(resp.body) }
    }
    server.start()
    try {
      val port = server.address.port
      val okHttpClass = Class.forName("okhttp3.OkHttpClient")
      val builderClass = Class.forName("okhttp3.OkHttpClient\$Builder")
      val interceptorClass = Class.forName("okhttp3.Interceptor")
      val chainClass = Class.forName("okhttp3.Interceptor\$Chain")
      val requestClass = Class.forName("okhttp3.Request")
      val requestBuilderClass = Class.forName("okhttp3.Request\$Builder")
      val httpUrlClass = Class.forName("okhttp3.HttpUrl")

      val builder = builderClass.getDeclaredConstructor().newInstance()
      val interceptorProxy = Proxy.newProxyInstance(
        interceptorClass.classLoader,
        arrayOf(interceptorClass),
      ) { _, method, args ->
        if (method.name == "intercept") {
          val chain = args!![0]
          val origRequest = chainClass.getMethod("request").invoke(chain)
          val origUrl = requestClass.getMethod("url").invoke(origRequest)
          val encodedPath = httpUrlClass.getMethod("encodedPath").invoke(origUrl) as String
          val reqBuilder = requestClass.getMethod("newBuilder").invoke(origRequest)
          requestBuilderClass.getMethod("url", String::class.java)
            .invoke(reqBuilder, "http://127.0.0.1:$port$encodedPath")
          val redirected = requestBuilderClass.getMethod("build").invoke(reqBuilder)
          return@newProxyInstance chainClass.getMethod("proceed", requestClass).invoke(chain, redirected)
        }
        null
      }
      builderClass.getMethod("addInterceptor", interceptorClass).invoke(builder, interceptorProxy)
      val okHttpInstance = builderClass.getMethod("build").invoke(builder)
      val ctor = AppUpdateManager::class.java.getDeclaredConstructor(Context::class.java, okHttpClass)
      val manager = ctor.newInstance(context, okHttpInstance)
      runBlocking { block(manager) }
    } finally {
      server.stop(0)
    }
  }
}

data class LocalHttpResponse(
  val statusCode: Int,
  val body: ByteArray,
  val contentType: String = "application/json",
)

/**
 * Configurable [LlmEngine] test implementation for testing `ClipStudioAppFunctionService`
 * custom stream / failure paths and `ModelManagerViewModel` loaded-state UI behavior.
 */
class E2eConfigurableLlmEngine(
  initialState: LlmEngineState = LlmEngineState(),
  private val onStreamSpark: (String) -> Flow<LlmTokenEvent> = { idea ->
    flow {
      val text = listOf(
        "HOOK|Custom Headline|Opening line for $idea|Shot 1",
        "CONTEXT|Custom Context|Background details|Shot 2",
        "PROOF|Custom Proof|Metric proof line|Shot 3",
        "TAKEAWAY|Custom Takeaway|Closing line|Shot 4",
      ).joinToString("\n")
      emit(LlmTokenEvent.Delta(text, 24f))
      emit(LlmTokenEvent.Completed(text, 24, LlmEngineMode.LITERT_ON_DEVICE))
    }
  },
) : LlmEngine {
  private val _state = MutableStateFlow(initialState)
  override val state: StateFlow<LlmEngineState> = _state.asStateFlow()

  override suspend fun loadModel(
    modelId: String,
    displayName: String,
    modelPath: String,
    backend: LlmBackend,
  ): Result<Unit> {
    _state.update {
      it.copy(
        isReady = true,
        isLoading = false,
        activeModelId = modelId,
        activeModelName = displayName,
        backend = backend,
        mode = LlmEngineMode.LITERT_ON_DEVICE,
        lastError = null,
      )
    }
    return Result.success(Unit)
  }

  /**
   * The JVM host has no `.litertlm` weights, so the fake reports a successful auto-load
   * instead of the real engine's "not installed" failure.
   */
  override suspend fun autoLoadInstalledModel(preferredBackend: LlmBackend): Result<Unit> =
    Result.success(Unit)

  override fun streamCompletion(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
  ): Flow<LlmTokenEvent> = onStreamSpark(prompt)

  override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> = onStreamSpark(idea)

  override fun streamBeatRewrite(
    beat: StoryBeat,
    tone: RewriteTone,
    clipTitle: String,
  ): Flow<LlmTokenEvent> = flow {
    val rewritten = "Rewritten ${beat.narration}"
    emit(LlmTokenEvent.Delta(rewritten, 20f))
    emit(LlmTokenEvent.Completed(rewritten, 5, LlmEngineMode.LITERT_ON_DEVICE))
  }

  override fun cancelGeneration() {
    _state.update { it.copy(isGenerating = false) }
  }

  override suspend fun unload() {
    _state.update {
      it.copy(
        isReady = false,
        activeModelId = null,
        mode = LlmEngineMode.STRUCTURED_FALLBACK,
      )
    }
  }
}

/**
 * Stagers & Fixture Generators for PCM16 WAVs, 256x256 Portrait Bitmaps,
 * Ditto 9-byte TFL3 subgraphs, sparse large model bundles, and MingEngine host assets.
 */
object E2eFixtures {

  fun writeValidTfliteFile(file: File): File {
    file.parentFile?.mkdirs()
    file.writeBytes(
      byteArrayOf(
        0x1C, 0x00, 0x00, 0x00,
        'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(),
        0x00,
      ),
    )
    return file
  }

  fun stageDitto6Of6Weights(context: Context): File {
    val dir = File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}").apply {
      mkdirs()
    }
    DittoSubgraphSlot.entries.forEach { slot ->
      writeValidTfliteFile(File(dir, slot.fileName))
    }
    return dir
  }

  fun stageSparseBundle(context: Context, bundleId: String): File {
    if (bundleId == ModelHarnessRegistry.BUNDLE_DITTO_LITERT) {
      return stageDitto6Of6Weights(context)
    }
    val spec = ModelHarnessRegistry.allBundles().first { it.id == bundleId }
    val bundleDir = File(context.filesDir, "models/$bundleId").apply { mkdirs() }
    spec.defaultFiles.forEach { artifact ->
      val target = File(bundleDir, artifact.localRelPath).apply { parentFile?.mkdirs() }
      RandomAccessFile(target, "rw").use { it.setLength(artifact.sizeBytes) }
    }
    return bundleDir
  }

  fun writeValidPcm16MonoWav(
    file: File,
    durationMs: Long = 1_200L,
    sampleRateHz: Int = 44_100,
    frequencyHz: Float = 440f,
    amplitude: Float = 0.35f,
  ): File {
    val count = ((durationMs * sampleRateHz) / 1_000L).toInt().coerceAtLeast(1)
    val samples = FloatArray(count) { i ->
      amplitude * sin(2.0 * PI * frequencyHz * i / sampleRateHz).toFloat()
    }
    PcmAudioResampler.writePcm16MonoWav(file, sampleRateHz, samples)
    return file
  }

  fun createValidPortraitBitmap(
    width: Int = 256,
    height: Int = 256,
    style: AvatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
  ): Bitmap {
    val exampleFile = File("artifacts/ditto-talkinghead/example/image.png").takeIf { it.isFile }
      ?: File("../artifacts/ditto-talkinghead/example/image.png").takeIf { it.isFile }
    val decoded = exampleFile?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath) }
    if (decoded != null) {
      return if (width == PortraitCropper.TARGET_SIZE && height == PortraitCropper.TARGET_SIZE) {
        PortraitCropper.cropPortrait256(decoded).also { decoded.recycle() }
      } else {
        Bitmap.createScaledBitmap(decoded, width, height, true).also { decoded.recycle() }
      }
    }
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(style.studioPaletteHex.toInt())
    return bmp
  }

  fun writeValidPortraitPng(
    file: File,
    width: Int = 256,
    height: Int = 256,
    style: AvatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
  ): File {
    file.parentFile?.mkdirs()
    val bmp = createValidPortraitBitmap(width, height, style)
    try {
      FileOutputStream(file).use { out ->
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
      }
    } finally {
      bmp.recycle()
    }
    return file
  }

  /**
   * True only when the real on-device Ming-3.0 voice encoder is installed. The shipped encoder
   * graph is ~858 MB, so the sparse placeholder bundle staged by the fixtures never satisfies
   * this: voice enrollment needs the Android LiteRT runtime and real weights, neither of which
   * exist on the JVM test host.
   */
  /**
   * True only when the real on-device Ditto talking-head runtime is installed. The harness stages
   * 9-byte TFL3 header placeholders, so the LiteRT runtime cannot open a graph and the
   * talking-head preview cannot produce a frame on the JVM test host.
   */
  fun onDeviceDittoTalkingHeadRuntimeInstalled(harnessRegistry: ModelHarnessRegistry): Boolean =
    DittoSubgraphSlot.entries.all { slot ->
      val file = harnessRegistry.resolveDittoSubgraphFile(slot) ?: return@all false
      file.isFile && file.length() >= 1_000_000L
    }

  fun onDeviceMingVoiceEncoderInstalled(harnessRegistry: ModelHarnessRegistry): Boolean {
    val encoder = File(
      harnessRegistry.resolveBundleDirectory(ModelHarnessRegistry.BUNDLE_MING_TTS),
      MingVoiceEncoder.ENCODER_FILE,
    )
    return encoder.isFile && encoder.length() >= 800_000_000L
  }

  fun stageCreatorVoiceEnrollment(
    context: Context,
    profileId: String = CreatorCloneProfile.DEFAULT_PROFILE_ID,
    durationMs: Long = 1_600L,
  ): File {
    val dir = File(context.filesDir, "enrollments/voice/$profileId").apply { mkdirs() }
    // CreatorCloneRepository discovers an enrollment as ref_44k.wav + ming_voice.bin + ming_voice.txt.
    val wav = writeValidPcm16MonoWav(File(dir, "ref_44k.wav"), durationMs = durationMs, sampleRateHz = 44_100)
    writeFloatArrayBin(File(dir, "ming_voice.bin"), FloatArray(1024) { 0.1f })
    File(dir, "ming_voice.txt").writeText("Studio voice calibration sample.")
    File(dir, "ref_transcript.txt").writeText("Studio voice calibration sample.")
    return wav
  }

  fun stageCreatorAvatarEnrollment(
    context: Context,
    profileId: String = CreatorCloneProfile.DEFAULT_PROFILE_ID,
  ): File {
    val dir = File(context.filesDir, "enrollments/avatar/$profileId").apply { mkdirs() }
    val png = writeValidPortraitPng(File(dir, "cropped_256.png"), 256, 256)
    writeFloatArrayBin(File(dir, "f_ref.bin"), FloatArray(64) { 0.2f })
    writeFloatArrayBin(File(dir, "m_ref.bin"), FloatArray(64) { 0.3f })
    writeFloatArrayBin(File(dir, "c_ref.bin"), FloatArray(126) { 0.1f })
    return png
  }

  fun writeFloatArrayBin(file: File, values: FloatArray): File {
    file.parentFile?.mkdirs()
    val bb = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    values.forEach { bb.putFloat(it) }
    file.writeBytes(bb.array())
    return file
  }

  fun registerShadowAudioSource(amplitudeShort: Short = 3_200) {
    ShadowAudioRecord.setSource(
      object : ShadowAudioRecord.AudioRecordSource {
        override fun readInShortArray(
          audioData: ShortArray,
          offsetInShorts: Int,
          sizeInShorts: Int,
          isBlocking: Boolean,
        ): Int {
          for (i in 0 until sizeInShorts) {
            audioData[offsetInShorts + i] = ((sin(i * 0.15) * amplitudeShort).toInt()).toShort()
          }
          Thread.sleep(20L)
          return sizeInShorts
        }
      },
    )
  }

  fun registerPlayableWavWithShadowMediaPlayer(file: File, durationMs: Int = 1_500) {
    ShadowMediaPlayer.addMediaInfo(
      DataSource.toDataSource(file.absolutePath),
      ShadowMediaPlayer.MediaInfo(durationMs, 0),
    )
  }

  fun registerModelsFreeDiskMb(context: Context, freeMb: Long) {
    val modelsRoot = File(context.filesDir, "models").apply { mkdirs() }
    val blocks = ((freeMb * 1024L * 1024L) / ShadowStatFs.BLOCK_SIZE).toInt().coerceAtLeast(1)
    val totalBlocks = (blocks * 2).coerceAtLeast(blocks + 1)
    ShadowStatFs.registerStats(modelsRoot, totalBlocks, blocks, blocks)
    ShadowStatFs.registerStats(context.filesDir, totalBlocks, blocks, blocks)
  }

  /**
   * Stages minimal pure-JVM host assets for [com.clipstudio.core.ml.audio.ming.MingEngine]
   * so `synthesizeToPcm` executes the real TextFrontend -> QwenTokenizer -> PromptContract ->
   * MingEngine -> StopHead -> Istft -> SilenceTrimmer pipeline without JNI.
   */
  fun stageSyntheticMingHostDir(dir: File): File {
    dir.mkdirs()

    // 1. char_classes.bin covering 0..0x10FFFF
    val runs = mutableListOf<Pair<Int, Int>>()
    var lastBits = -1
    for (cp in 0..0x10FFFF) {
      var b = 0
      if (Character.isLetter(cp)) b = b or CharClasses.L
      if (Character.isDigit(cp)) {
        b = b or CharClasses.N or CharClasses.PY_DIGIT
      }
      if (Character.isWhitespace(cp)) {
        b = b or CharClasses.WS or CharClasses.PY_SPACE
      }
      if (Character.isLetterOrDigit(cp)) {
        b = b or CharClasses.PY_ALNUM
      }
      if (b != lastBits) {
        runs.add(cp to b)
        lastBits = b
      }
    }
    val ccBytes = ByteBuffer.allocate(4 + runs.size * 8).order(ByteOrder.LITTLE_ENDIAN)
    ccBytes.putInt(runs.size)
    runs.forEach { (start, bits) ->
      ccBytes.putInt(start)
      ccBytes.putInt(bits)
    }
    File(dir, "char_classes.bin").writeBytes(ccBytes.array())

    // 2. GPT-2 bytes_to_unicode 256 vocab entries + merges + added tokens
    val bs = ArrayList<Int>()
    for (b in '!'.code..'~'.code) bs.add(b)
    for (b in 0xA1..0xAC) bs.add(b)
    for (b in 0xAE..0xFF) bs.add(b)
    val cs = ArrayList(bs)
    var extra = 0
    for (b in 0 until 256) {
      if (b !in bs) {
        bs.add(b)
        cs.add(256 + extra)
        extra++
      }
    }
    val byteChar = IntArray(256)
    for (i in bs.indices) byteChar[bs[i]] = cs[i]
    val vocabLines = (0 until 256).map { b -> String(Character.toChars(byteChar[b])) }
    File(dir, "tokenizer_vocab.txt").writeText(vocabLines.joinToString("\n") + "\n")
    File(dir, "tokenizer_merges.txt").writeText("")
    val addedTokens = listOf(
      256 to "<|im_start|>",
      257 to "<|im_end|>",
      258 to "<|vision_start|>",
      259 to "<|vision_pad|>",
      260 to "<|vision_end|>",
      261 to "<audio>",
      262 to "<audioPatch>",
    )
    File(dir, "tokenizer_added.txt").writeText(
      addedTokens.joinToString("\n") { (id, tok) -> "$id\t$tok" } + "\n",
    )

    // 3. embed_tokens_f16.bin: 263 tokens * HIDDEN(896) * 2 bytes
    val embedCount = 263 * HostMath.HIDDEN
    val embedBuf = ByteBuffer.allocate(embedCount * 2).order(ByteOrder.LITTLE_ENDIAN)
    repeat(embedCount) { embedBuf.putShort(0x3800.toShort()) } // 0.5 in fp16
    File(dir, "embed_tokens_f16.bin").writeBytes(embedBuf.array())

    // 4. temb_epss10.bin: FLOW_STEPS(10) * TEMB(1024) floats
    HostMath.writeF32(File(dir, "temb_epss10.bin"), FloatArray(HostMath.FLOW_STEPS * HostMath.TEMB) { 0.1f })

    // 5. istft_window.bin: 3528 Hann window floats
    val window = FloatArray(3528) { i ->
      (0.5 * (1.0 - cos(2.0 * PI * i / 3528.0))).toFloat()
    }
    HostMath.writeF32(File(dir, "istft_window.bin"), window)

    // 6. stop_head.bin: 2 * HIDDEN(896) + 2 floats (b0 = -2f, b1 = 2f -> stops cleanly at step 4)
    val stopFloats = FloatArray(2 * HostMath.HIDDEN + 2)
    stopFloats[2 * HostMath.HIDDEN] = -2.0f
    stopFloats[2 * HostMath.HIDDEN + 1] = 2.0f
    HostMath.writeF32(File(dir, "stop_head.bin"), stopFloats)

    return dir
  }

  fun createSyntheticMingGraphFactory(
    onStep: () -> Unit = {},
  ): (String, File, Backend) -> GraphCall = { role, _, backend ->
    object : GraphCall {
      override val compileMs: Double = 1.0
      override val lastWriteMs: Double = 0.5
      override val resolvedBackend: Backend = backend

      override fun call(sig: String, inputs: Array<FloatArray>, read: IntArray?): Array<FloatArray?> =
        when (sig) {
          "prefill" -> arrayOf(
            null,
            FloatArray(HostMath.KV * 64 * 64),
            FloatArray(HostMath.KV * 64 * 64),
          )
          "step" -> {
            onStep()
            arrayOf(
              FloatArray(HostMath.HIDDEN) { 0.05f },
              FloatArray(HostMath.KV * 64),
              FloatArray(HostMath.KV * 64),
            )
          }
          "flow" -> arrayOf(FloatArray(HostMath.LATENT) { 0.1f })
          "agg" -> arrayOf(FloatArray(HostMath.HIDDEN) { 0.05f })
          "dec" -> {
            val frames = 4 * HostMath.DEC_CHUNK
            val head = FloatArray(frames * HostMath.HEAD_WIDTH) { -8f }
            val half = 1765
            // Inject audible energy on low harmonic bin 24 so SilenceTrimmer keeps audio
            for (r in 0 until frames) {
              val base = r * HostMath.HEAD_WIDTH
              head[base + 24] = 1.2f
              head[base + half + 24] = (r * 0.4f)
            }
            arrayOf(
              head,
              FloatArray(HostMath.KV * HostMath.DEC_PAST * HostMath.HEAD_DIM),
              FloatArray(HostMath.KV * HostMath.DEC_PAST * HostMath.HEAD_DIM),
            )
          }
          else -> error("Unexpected Ming graph signature $role/$sig")
        }

      override fun close() = Unit
    }
  }
}

/**
 * Wraps Compose test content inside [ClipStudioTheme] with configurable [MotionPreference]
 * and [fontScale] for adaptive/accessibility verification (`360dp @ fontScale = 1.5f`).
 */
@Composable
fun E2eThemedSurface(
  themeMode: ThemeMode = ThemeMode.DARK,
  dynamicColor: Boolean = false,
  motionPreference: MotionPreference = MotionPreference.EXPRESSIVE,
  fontScale: Float = 1f,
  content: @Composable () -> Unit,
) {
  val baseDensity = LocalDensity.current
  CompositionLocalProvider(
    LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale),
  ) {
    ClipStudioTheme(
      themeMode = themeMode,
      dynamicColor = dynamicColor,
      motionPreference = motionPreference,
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        content()
      }
    }
  }
}

/**
 * Checks whether two unclipped root bounding boxes overlap horizontally and vertically
 * (ignoring < 0.5dp rounding tolerance).
 */
fun dpRectsOverlap(a: DpRect, b: DpRect): Boolean {
  val tol = 0.5f
  val horiz = a.left.value < (b.right.value - tol) && b.left.value < (a.right.value - tol)
  val vert = a.top.value < (b.bottom.value - tol) && b.top.value < (a.bottom.value - tol)
  return horiz && vert
}

/**
 * Wall-clock async polling helper safe for components dispatching work onto `Dispatchers.IO`
 * or single-thread native executors (`LiteRtAudioGenHarness`, `VoiceRecorderEngine`, `CreatorCloneStore`).
 */
suspend fun awaitCondition(
  timeoutMs: Long = 5_000L,
  pollIntervalMs: Long = 15L,
  description: String = "condition",
  predicate: suspend () -> Boolean,
) {
  withTimeout(timeoutMs) {
    while (!predicate()) {
      delay(pollIntervalMs)
    }
  }
}

suspend fun <T> awaitStateValue(
  flow: StateFlow<T>,
  timeoutMs: Long = 5_000L,
  predicate: (T) -> Boolean,
): T {
  awaitCondition(timeoutMs = timeoutMs) { predicate(flow.value) }
  return flow.value
}

/**
 * Pumps Robolectric's main Looper while waiting for background `Dispatchers.IO` / `Executors`
 * work or `Dispatchers.Main.immediate` ViewModel coroutines to satisfy [predicate].
 * Safe to call inside Compose test classes (does not replace `Dispatchers.Main`).
 */
fun pumpMainUntil(
  timeoutMs: Long = 5_000L,
  pollIntervalMs: Long = 15L,
  description: String = "condition",
  predicate: () -> Boolean,
) {
  val deadline = System.currentTimeMillis() + timeoutMs
  while (!predicate()) {
    val shadowMain = org.robolectric.shadows.ShadowLooper.shadowMainLooper()
    shadowMain.idle()
    shadowMain.idleFor(pollIntervalMs, TimeUnit.MILLISECONDS)
    if (predicate()) return
    if (System.currentTimeMillis() > deadline) {
      throw AssertionError("Timed out after ${timeoutMs}ms waiting for $description")
    }
    Thread.sleep(pollIntervalMs)
  }
}

/**
 * Activates a `SharingStarted.WhileSubscribed` [StateFlow] on `Dispatchers.Main.immediate`
 * and pumps Robolectric's main Looper until [predicate] becomes true.
 */
fun <T> awaitFlowStatePumpingMain(
  flow: StateFlow<T>,
  timeoutMs: Long = 5_000L,
  description: String = "StateFlow condition",
  predicate: (T) -> Boolean,
): T {
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  val collector = scope.launch { flow.collect {} }
  try {
    pumpMainUntil(timeoutMs = timeoutMs, description = description) { predicate(flow.value) }
    return flow.value
  } finally {
    collector.cancel()
    org.robolectric.shadows.ShadowLooper.shadowMainLooper().idle()
  }
}

/**
 * Runs a suspending [block] on `Dispatchers.Default` while pumping Robolectric's main Looper
 * so continuations jumping between `Dispatchers.Main` and `Dispatchers.IO` never deadlock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> runSuspendingPumpingMain(
  timeoutMs: Long = 15_000L,
  block: suspend CoroutineScope.() -> T,
): T {
  val deferred = CoroutineScope(SupervisorJob() + Dispatchers.Default).async(block = block)
  try {
    pumpMainUntil(timeoutMs = timeoutMs, description = "suspending block completion") {
      deferred.isCompleted
    }
    return deferred.getCompleted()
  } finally {
    if (!deferred.isCompleted) deferred.cancel()
  }
}

/**
 * Scrolls the primary scrollable container (`LazyColumn` / `verticalScroll`) until a node
 * matching [matcher] is composed AND genuinely displayed in the viewport.
 */
fun scrollUntilNodeExists(
  composeRule: ComposeContentTestRule,
  matcher: SemanticsMatcher,
  maxSwipes: Int = 18,
) {
  org.robolectric.shadows.ShadowLooper.shadowMainLooper().idleFor(25L, TimeUnit.MILLISECONDS)
  composeRule.waitForIdle()
  val lazyLists = composeRule.onAllNodes(hasScrollToIndexAction())
  if (lazyLists.fetchSemanticsNodes().isNotEmpty()) {
    runCatching { lazyLists[0].performScrollToNode(matcher) }
    composeRule.waitForIdle()
  }
  repeat(maxSwipes) {
    val nodes = composeRule.onAllNodes(matcher, useUnmergedTree = true)
    if (nodes.fetchSemanticsNodes().isNotEmpty()) {
      runCatching { nodes[0].performScrollTo() }
      composeRule.waitForIdle()
      val displayed = runCatching {
        nodes[0].assertIsDisplayed()
      }.isSuccess
      if (displayed) return
    }
    val scrollables = composeRule.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
    if (scrollables.isEmpty()) return
    composeRule.onAllNodes(hasScrollAction())[0].performTouchInput {
      swipeUp(startY = centerY + height * 0.22f, endY = centerY - height * 0.22f)
    }
    org.robolectric.shadows.ShadowLooper.shadowMainLooper().idleFor(15L, TimeUnit.MILLISECONDS)
    composeRule.waitForIdle()
  }
}

/**
 * The real app graph keeps its repositories inside the generated Hilt component. A Robolectric
 * test cannot declare a Hilt entry point in the test source set (the entry point would never be
 * added to the application component), so the generated component is read reflectively to reach
 * the very same singletons the app shell uses.
 */
fun realAppClipRepository(): com.clipstudio.core.data.repository.ClipRepository? = runCatching {
  val app = androidx.test.core.app.ApplicationProvider
    .getApplicationContext<com.clipstudio.ClipStudioApplication>()
  // The Hilt bytecode transform adds the component holder to the application at build time, so
  // the generated component is reached reflectively.
  val holderInterface = Class.forName("dagger.hilt.internal.GeneratedComponentManagerHolder")
  val component = holderInterface.getMethod("generatedComponent").invoke(app)
  var type: Class<*>? = component.javaClass
  while (type != null) {
    val field = type.declaredFields.firstOrNull { it.name == "clipRepositoryProvider" }
    if (field != null) {
      field.isAccessible = true
      @Suppress("UNCHECKED_CAST")
      val provider = field.get(component) as javax.inject.Provider<com.clipstudio.core.data.repository.ClipRepository>
      return provider.get()
    }
    type = type.superclass
  }
  null
}.getOrNull()

/**
 * The Unified Home lists only user-made clips (the legacy sample stories are deleted on launch),
 * so app-shell journeys stage their own clip in the real Room database under a fresh id.
 */
fun seedRealAppClip(clipId: String) {
  val repository = realAppClipRepository()
    ?: error("The real app graph is not available in this Robolectric environment.")
  kotlinx.coroutines.runBlocking {
    repository.saveClip(com.clipstudio.core.data.db.StudioSeedCatalog.starterClips().first().copy(id = clipId))
  }
}

/** True only when the real on-device `.litertlm` writing model is installed on this host. */
fun onDeviceWritingModelInstalled(): Boolean {
  val app = androidx.test.core.app.ApplicationProvider
    .getApplicationContext<com.clipstudio.ClipStudioApplication>()
  val selected = kotlinx.coroutines.runBlocking {
    app.modelRepository.observeModels().first().firstOrNull { it.isSelected }
  }
  val path = selected?.localPath?.takeIf { it.isNotBlank() } ?: return false
  return File(path).isFile && File(path).length() > 0L
}
