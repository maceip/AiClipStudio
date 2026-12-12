package com.clipstudio.feature.render

import android.app.Application
import android.content.Context
import android.content.MutableContextWrapper
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.BrollAssetEntity
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.ClipProjectEntity
import com.clipstudio.core.data.db.ClipWithBeatsEntity
import com.clipstudio.core.data.db.RenderJobDao
import com.clipstudio.core.data.db.RenderJobEntity
import com.clipstudio.core.data.db.StoryBeatEntity
import com.clipstudio.core.data.prefs.StudioPreferencesDataStore
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.RenderQueueRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.media.worker.RenderClipWorker
import com.clipstudio.core.media.worker.RenderScheduler
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class FakeRenderClipProjectDao : ClipProjectDao {
  private val clips = MutableStateFlow<Map<String, ClipProjectEntity>>(emptyMap())
  private val beats = MutableStateFlow<Map<String, List<StoryBeatEntity>>>(emptyMap())

  override fun observeAllClips(): Flow<List<ClipWithBeatsEntity>> =
    kotlinx.coroutines.flow.combine(clips, beats) { cMap, bMap ->
      cMap.values.sortedByDescending { it.updatedAtEpochMs }.map { clip ->
        ClipWithBeatsEntity(clip = clip, beats = bMap[clip.id].orEmpty())
      }
    }

  override fun observeClipById(clipId: String): Flow<ClipWithBeatsEntity?> =
    kotlinx.coroutines.flow.combine(clips, beats) { cMap, bMap ->
      cMap[clipId]?.let { ClipWithBeatsEntity(clip = it, beats = bMap[clipId].orEmpty()) }
    }

  override suspend fun getClipById(clipId: String): ClipWithBeatsEntity? =
    clips.value[clipId]?.let { ClipWithBeatsEntity(clip = it, beats = beats.value[clipId].orEmpty()) }

  override suspend fun countClips(): Int = clips.value.size

  override suspend fun upsertClip(clip: ClipProjectEntity) {
    clips.update { it + (clip.id to clip) }
  }

  override suspend fun upsertBeats(beats: List<StoryBeatEntity>) {
    this.beats.update { current ->
      val next = current.toMutableMap()
      beats.groupBy { it.clipId }.forEach { (cid, list) ->
        val existing = next[cid].orEmpty().associateBy { it.id }.toMutableMap()
        list.forEach { existing[it.id] = it }
        next[cid] = existing.values.sortedBy { it.orderIndex }
      }
      next
    }
  }

  override suspend fun upsertBeat(beat: StoryBeatEntity) {
    upsertBeats(listOf(beat))
  }

  override suspend fun deleteBeatsForClip(clipId: String) {
    beats.update { it - clipId }
  }

  override suspend fun deleteClip(clipId: String) {
    clips.update { it - clipId }
    beats.update { it - clipId }
  }

  override suspend fun updateBeatVoiceover(beatId: String, voiceoverPath: String?) {
    beats.update { current ->
      current.mapValues { (_, list) ->
        list.map { if (it.id == beatId) it.copy(voiceoverPath = voiceoverPath) else it }
      }
    }
  }

  override suspend fun updateBeatDuration(beatId: String, durationMs: Long) {
    beats.update { current ->
      current.mapValues { (_, list) ->
        list.map { if (it.id == beatId) it.copy(durationMs = durationMs) else it }
      }
    }
  }

  override suspend fun updateClipTrimRange(clipId: String, startMs: Long, endMs: Long, updatedAt: Long) {
    clips.update { cur ->
      val existing = cur[clipId] ?: return@update cur
      cur + (clipId to existing.copy(trimStartMs = startMs, trimEndMs = endMs, updatedAtEpochMs = updatedAt))
    }
  }

  override suspend fun updateClipPlaybackSpeed(clipId: String, playbackSpeed: Float, updatedAt: Long) {
    clips.update { cur ->
      val existing = cur[clipId] ?: return@update cur
      cur + (clipId to existing.copy(playbackSpeed = playbackSpeed, updatedAtEpochMs = updatedAt))
    }
  }

  override suspend fun updateClipAvatarStyle(clipId: String, avatarStyle: String, updatedAt: Long) {
    clips.update { cur ->
      val existing = cur[clipId] ?: return@update cur
      cur + (clipId to existing.copy(avatarStyle = avatarStyle, updatedAtEpochMs = updatedAt))
    }
  }

  override suspend fun updateClipStatus(clipId: String, status: String, updatedAt: Long) {
    clips.update { cur ->
      val existing = cur[clipId] ?: return@update cur
      cur + (clipId to existing.copy(status = status, updatedAtEpochMs = updatedAt))
    }
  }

  fun clear() {
    clips.value = emptyMap()
    beats.value = emptyMap()
  }
}

internal class FakeRenderBrollAssetDao : BrollAssetDao {
  private val assets = MutableStateFlow<Map<String, BrollAssetEntity>>(emptyMap())
  override fun observeAllAssets(): Flow<List<BrollAssetEntity>> = assets.map { it.values.toList() }
  override suspend fun countAssets(): Int = assets.value.size
  override suspend fun upsertAsset(asset: BrollAssetEntity) {
    assets.update { it + (asset.id to asset) }
  }
  override suspend fun upsertAssets(assets: List<BrollAssetEntity>) {
    this.assets.update { cur -> cur + assets.associateBy { it.id } }
  }
  override suspend fun deleteAsset(id: String) {
    assets.update { it - id }
  }
  fun clear() {
    assets.value = emptyMap()
  }
}

internal class FakeRenderJobDao : RenderJobDao {
  private val jobs = MutableStateFlow<Map<String, RenderJobEntity>>(emptyMap())

  override fun observeRenderJobs(): Flow<List<RenderJobEntity>> =
    jobs.map { map -> map.values.sortedByDescending { it.createdAtEpochMs } }

  override suspend fun getRenderJob(jobId: String): RenderJobEntity? = jobs.value[jobId]

  override suspend fun upsertJob(job: RenderJobEntity) {
    jobs.update { it + (job.id to job) }
  }

  override suspend fun updateJobState(
    jobId: String,
    status: String,
    progress: Int,
    outputPath: String?,
    errorMessage: String?,
  ) {
    jobs.update { current ->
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
    jobs.update { it - jobId }
  }

  override suspend fun deleteJobsForClip(clipId: String) {
    jobs.update { cur -> cur.filterValues { it.clipId != clipId } }
  }

  fun clear() {
    jobs.value = emptyMap()
  }
}

internal class StableRenderContextWrapper(
  initialBase: Context,
  private val rootDir: File,
) : MutableContextWrapper(initialBase) {
  private val files = File(rootDir, "files").apply { mkdirs() }
  private val cache = File(rootDir, "cache").apply { mkdirs() }

  override fun getApplicationContext(): Context = this
  override fun getFilesDir(): File = files.apply { mkdirs() }
  override fun getCacheDir(): File = cache.apply { mkdirs() }
  override fun getDataDir(): File = rootDir

  fun resetFiles() {
    files.listFiles()?.forEach { child ->
      if (child.name != "datastore") child.deleteRecursively()
    }
    cache.listFiles()?.forEach { it.deleteRecursively() }
  }
}

private class RenderTestSuspendingWorker(
  context: Context,
  params: WorkerParameters,
) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result = awaitCancellation()
}

private class RenderTestWorkerFactory : WorkerFactory() {
  override fun createWorker(
    appContext: Context,
    workerClassName: String,
    workerParameters: WorkerParameters,
  ): ListenableWorker? = if (workerClassName == RenderClipWorker::class.java.name) {
    RenderTestSuspendingWorker(appContext, workerParameters)
  } else {
    null
  }
}

internal object RenderTestEnv {
  private val lock = Any()
  private var stableContext: StableRenderContextWrapper? = null
  private var dataStore: StudioPreferencesDataStore? = null

  fun acquireContext(): StableRenderContextWrapper = synchronized(lock) {
    val currentApp = ApplicationProvider.getApplicationContext<Application>()
    val existing = stableContext
    if (existing != null) {
      existing.baseContext = currentApp
      return existing
    }
    val root = Files.createTempDirectory("render-feature-test-").toFile().apply { deleteOnExit() }
    val wrapper = StableRenderContextWrapper(currentApp, root)
    stableContext = wrapper
    if (!WorkManager.isInitialized()) {
      WorkManager.initialize(
        wrapper,
        Configuration.Builder()
          .setMinimumLoggingLevel(Log.ERROR)
          .setExecutor(Executors.newCachedThreadPool())
          .setTaskExecutor(Executors.newSingleThreadExecutor())
          .setWorkerFactory(RenderTestWorkerFactory())
          .build(),
      )
    }
    wrapper
  }

  fun preferencesDataStore(): StudioPreferencesDataStore = synchronized(lock) {
    dataStore ?: StudioPreferencesDataStore(acquireContext()).also { dataStore = it }
  }

  suspend fun resetPreferencesDefaults(repo: SettingsRepository) {
    repo.setThemeMode(ThemeMode.SYSTEM)
    repo.setDynamicColor(false)
    repo.setMotionPreference(MotionPreference.EXPRESSIVE)
    repo.setPreferredBackend(LlmBackend.GPU)
    repo.setDefaultResolution(ExportResolution.HD_1080_VERTICAL)
    repo.setDefaultFrameRate(ExportFrameRate.FPS_30)
    repo.setAutoCaptions(true)
    repo.setBurnInLowerThird(true)
  }

  fun stageAvatarEnrollment(context: Context, profileId: String = CreatorCloneProfile.DEFAULT_PROFILE_ID) {
    val dir = File(context.filesDir, "enrollments/avatar/$profileId").apply { mkdirs() }
    File(dir, "f_ref.bin").writeBytes(ByteArray(32) { 0x11 })
    File(dir, "m_ref.bin").writeBytes(ByteArray(32) { 0x22 })
    File(dir, "c_ref.bin").writeBytes(ByteArray(32) { 0x33 })
    File(dir, "cropped_256.png").writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
  }

  fun stageDitto6Of6Weights(context: Context) {
    val dir = File(context.filesDir, "models/ditto-talkinghead-litert").apply { mkdirs() }
    val bytes = byteArrayOf(
      0x1C, 0x00, 0x00, 0x00,
      'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(),
      0x00,
    )
    DittoSubgraphSlot.entries.forEach { slot ->
      File(dir, slot.fileName).writeBytes(bytes)
    }
  }
}

internal class RenderTestContainer(
  val context: StableRenderContextWrapper = RenderTestEnv.acquireContext(),
) {
  val clipDao = FakeRenderClipProjectDao()
  val brollDao = FakeRenderBrollAssetDao()
  val renderJobDao = FakeRenderJobDao()

  val clipRepository = ClipRepository(clipDao, brollDao)
  val renderQueueRepository = RenderQueueRepository(renderJobDao)
  val settingsRepository = SettingsRepository(RenderTestEnv.preferencesDataStore())
  val renderScheduler = RenderScheduler(context, renderQueueRepository)

  fun createViewModel(): RenderQueueViewModel = RenderQueueViewModel(
    renderQueueRepository = renderQueueRepository,
    clipRepository = clipRepository,
    settingsRepository = settingsRepository,
    renderScheduler = renderScheduler,
  )
}

internal fun pumpMainUntil(
  timeoutMs: Long = 5_000L,
  pollMs: Long = 15L,
  description: String = "condition",
  predicate: () -> Boolean,
) {
  val deadline = System.currentTimeMillis() + timeoutMs
  while (!predicate()) {
    ShadowLooper.shadowMainLooper().idle()
    ShadowLooper.shadowMainLooper().idleFor(pollMs, TimeUnit.MILLISECONDS)
    if (predicate()) return
    if (System.currentTimeMillis() > deadline) {
      throw AssertionError("Timed out after ${timeoutMs}ms waiting for $description")
    }
    Thread.sleep(pollMs)
  }
}

internal fun <T> awaitFlowStatePumpingMain(
  flow: StateFlow<T>,
  timeoutMs: Long = 5_000L,
  predicate: (T) -> Boolean,
): T {
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  val collector = scope.launch { flow.collect {} }
  try {
    pumpMainUntil(timeoutMs = timeoutMs, description = "StateFlow predicate") { predicate(flow.value) }
    return flow.value
  } finally {
    collector.cancel()
    ShadowLooper.shadowMainLooper().idle()
  }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> runSuspendingPumpingMain(
  timeoutMs: Long = 10_000L,
  block: suspend CoroutineScope.() -> T,
): T {
  val deferred = CoroutineScope(SupervisorJob() + Dispatchers.Default).async(block = block)
  try {
    pumpMainUntil(timeoutMs = timeoutMs, description = "suspending block") { deferred.isCompleted }
    return deferred.getCompleted()
  } finally {
    if (!deferred.isCompleted) deferred.cancel()
  }
}
