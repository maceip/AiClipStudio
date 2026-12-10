package com.clipstudio.core.data.repository

import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.LlmModelDao
import com.clipstudio.core.data.db.RenderJobDao
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.data.db.toDomain
import com.clipstudio.core.data.db.toEntity
import com.clipstudio.core.data.prefs.StudioPreferencesDataStore
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmModelSpec
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.core.model.TrimRange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ClipRepository @Inject constructor(
  private val clipDao: ClipProjectDao,
  private val brollDao: BrollAssetDao,
) {
  private val seedMutex = Mutex()
  private var seeded = false

  suspend fun ensureSeeded() {
    if (seeded) return
    seedMutex.withLock {
      if (seeded) return
      if (clipDao.countClips() == 0) {
        StudioSeedCatalog.starterClips().forEach { clip ->
          clipDao.upsertClipWithBeats(clip.toEntity(), clip.beats.map { it.toEntity() })
        }
      }
      if (brollDao.countAssets() == 0) {
        brollDao.upsertAssets(StudioSeedCatalog.defaultBrollAssets().map { it.toEntity() })
      }
      seeded = true
    }
  }

  fun observeClips(): Flow<List<ClipProject>> =
    clipDao.observeAllClips().map { list -> list.map { it.toDomain() } }

  fun observeClip(clipId: String): Flow<ClipProject?> =
    clipDao.observeClipById(clipId).map { it?.toDomain() }

  suspend fun getClip(clipId: String): ClipProject? =
    clipDao.getClipById(clipId)?.toDomain()

  suspend fun saveClip(clip: ClipProject) {
    val updated = clip.copy(updatedAtEpochMs = System.currentTimeMillis())
    clipDao.upsertClipWithBeats(updated.toEntity(), updated.beats.map { it.toEntity() })
  }

  suspend fun updateBeat(beat: StoryBeat) {
    clipDao.upsertBeat(beat.toEntity())
    val existing = clipDao.getClipById(beat.clipId) ?: return
    clipDao.upsertClip(existing.clip.copy(updatedAtEpochMs = System.currentTimeMillis()))
  }

  suspend fun updateTrimRange(clipId: String, range: TrimRange) {
    val existing = clipDao.getClipById(clipId) ?: return
    clipDao.upsertClip(
      existing.clip.copy(
        trimStartMs = range.startMs,
        trimEndMs = range.endMs,
        updatedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  suspend fun attachVoiceover(clipId: String, filePath: String) {
    val existing = clipDao.getClipById(clipId) ?: return
    clipDao.upsertClip(
      existing.clip.copy(
        voiceoverPath = filePath,
        status = ClipStatus.VOICED.name,
        updatedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  suspend fun attachBeatVoiceover(clipId: String, beatId: String, filePath: String?) {
    clipDao.updateBeatVoiceover(beatId, filePath)
    val existing = clipDao.getClipById(clipId) ?: return
    val resolvedClipVoice = filePath ?: existing.beats.firstNotNullOfOrNull { it.voiceoverPath }
    clipDao.upsertClip(
      existing.clip.copy(
        voiceoverPath = resolvedClipVoice ?: existing.clip.voiceoverPath,
        status = if (resolvedClipVoice != null) ClipStatus.VOICED.name else existing.clip.status,
        updatedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  suspend fun replaceClipBeats(clipId: String, beats: List<StoryBeat>, trimRange: TrimRange) {
    val existing = clipDao.getClipById(clipId) ?: return
    val indexed = beats.mapIndexed { idx, beat -> beat.copy(orderIndex = idx, clipId = clipId) }
    val updatedClip = existing.clip.copy(
      trimStartMs = trimRange.startMs,
      trimEndMs = trimRange.endMs,
      updatedAtEpochMs = System.currentTimeMillis(),
    )
    clipDao.upsertClipWithBeats(updatedClip, indexed.map { it.toEntity() })
  }

  suspend fun attachSourceVideo(clipId: String, mediaUri: String) {
    val existing = clipDao.getClipById(clipId) ?: return
    clipDao.upsertClip(
      existing.clip.copy(
        sourceVideoUri = mediaUri,
        status = ClipStatus.READY.name,
        updatedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  suspend fun updateAvatarStyle(clipId: String, style: AvatarStyle) {
    val existing = clipDao.getClipById(clipId) ?: return
    clipDao.upsertClip(
      existing.clip.copy(
        avatarStyle = style.name,
        updatedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  suspend fun toggleOverlay(clipId: String, overlayId: String) {
    val existing = clipDao.getClipById(clipId)?.toDomain() ?: return
    val next = if (overlayId in existing.attachedOverlayIds) {
      existing.attachedOverlayIds - overlayId
    } else {
      existing.attachedOverlayIds + overlayId
    }
    clipDao.upsertClip(
      existing.copy(
        attachedOverlayIds = next,
        updatedAtEpochMs = System.currentTimeMillis(),
      ).toEntity(),
    )
  }

  suspend fun markClipRendered(clipId: String) {
    val existing = clipDao.getClipById(clipId) ?: return
    clipDao.upsertClip(
      existing.clip.copy(
        status = ClipStatus.RENDERED.name,
        updatedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  suspend fun deleteClip(clipId: String) {
    clipDao.deleteClip(clipId)
  }

  fun observeBrollAssets(): Flow<List<BrollAsset>> =
    brollDao.observeAllAssets().map { list -> list.map { it.toDomain() } }

  suspend fun addBrollAsset(asset: BrollAsset) {
    brollDao.upsertAsset(asset.toEntity())
  }
}

@Singleton
class RenderQueueRepository @Inject constructor(
  private val renderJobDao: RenderJobDao,
) {
  fun observeJobs(): Flow<List<RenderJob>> =
    renderJobDao.observeRenderJobs().map { list -> list.map { it.toDomain() } }

  suspend fun getJob(jobId: String): RenderJob? = renderJobDao.getRenderJob(jobId)?.toDomain()

  suspend fun upsertJob(job: RenderJob) {
    renderJobDao.upsertJob(job.toEntity())
  }

  suspend fun updateJobState(
    jobId: String,
    status: RenderStatus,
    progressPercent: Int,
    outputPath: String? = null,
    errorMessage: String? = null,
  ) {
    renderJobDao.updateJobState(
      jobId = jobId,
      status = status.name,
      progress = progressPercent,
      outputPath = outputPath,
      errorMessage = errorMessage,
    )
  }

  suspend fun deleteJob(jobId: String) {
    renderJobDao.deleteJob(jobId)
  }
}

@Singleton
class ModelRepository @Inject constructor(
  private val modelDao: LlmModelDao,
) {
  private val seedMutex = Mutex()
  private var seeded = false

  suspend fun ensureSeeded() {
    if (seeded) return
    seedMutex.withLock {
      if (seeded) return
      if (modelDao.countModels() == 0) {
        modelDao.upsertModels(StudioSeedCatalog.defaultModels().map { it.toEntity() })
      }
      seeded = true
    }
  }

  fun observeModels(): Flow<List<LlmModelSpec>> =
    modelDao.observeModels().map { list -> list.map { it.toDomain() } }

  suspend fun getModel(modelId: String): LlmModelSpec? =
    modelDao.getModel(modelId)?.toDomain()

  suspend fun selectModel(modelId: String) {
    modelDao.selectModel(modelId)
  }

  suspend fun updateModelDownload(
    modelId: String,
    status: LlmModelStatus,
    downloadedBytes: Long,
    localPath: String?,
    verifiedSha256: String? = null,
  ) {
    modelDao.updateDownloadState(
      modelId = modelId,
      status = status.name,
      downloadedBytes = downloadedBytes,
      localPath = localPath,
      verifiedSha256 = verifiedSha256,
    )
  }

  suspend fun upsertCustomModel(spec: LlmModelSpec) {
    modelDao.upsertModel(spec.toEntity())
  }

  suspend fun deleteCustomModel(modelId: String) {
    modelDao.deleteModel(modelId)
  }
}

@Singleton
class SettingsRepository @Inject constructor(
  private val dataStore: StudioPreferencesDataStore,
) {
  val settings: Flow<StudioSettings> = dataStore.settingsFlow

  suspend fun setThemeMode(mode: ThemeMode) = dataStore.updateThemeMode(mode)
  suspend fun setDynamicColor(enabled: Boolean) = dataStore.updateDynamicColor(enabled)
  suspend fun setMotionPreference(pref: MotionPreference) = dataStore.updateMotionPreference(pref)
  suspend fun setPreferredBackend(backend: LlmBackend) = dataStore.updatePreferredBackend(backend)
  suspend fun setDefaultResolution(resolution: ExportResolution) = dataStore.updateDefaultResolution(resolution)
  suspend fun setDefaultFrameRate(frameRate: ExportFrameRate) = dataStore.updateDefaultFrameRate(frameRate)
  suspend fun setAutoCaptions(enabled: Boolean) = dataStore.updateAutoCaptions(enabled)
  suspend fun setBurnInLowerThird(enabled: Boolean) = dataStore.updateBurnInLowerThird(enabled)
}
