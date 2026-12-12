package com.clipstudio.core.data.repository

import android.content.Context
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.LlmModelDao
import com.clipstudio.core.data.db.RenderJobDao
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.data.db.toDomain
import com.clipstudio.core.data.db.toEntity
import com.clipstudio.core.data.prefs.StudioPreferencesDataStore
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmModelSpec
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.core.model.TrimRange
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ClipRepository @Inject constructor(
  private val clipDao: ClipProjectDao,
  private val brollDao: BrollAssetDao,
) {
  private val BEAT_TAIL_MS = 350L
  private val seedMutex = Mutex()
  private val sparkSyncMutex = Mutex()
  private var seeded = false
  private val LEGACY_SAMPLE_CLIP_IDS = listOf("clip-metro-solar", "clip-ondevice-ai", "clip-night-markets")

  suspend fun ensureSeeded() {
    if (seeded) return
    seedMutex.withLock {
      if (seeded) return
      // The library only ever holds clips the user made. Earlier builds inserted three sample
      // stories; remove them from existing installs.
      LEGACY_SAMPLE_CLIP_IDS.forEach { clipDao.deleteClip(it) }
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

  /**
   * Synchronizes Spark script edits/reorders back into Room without overwriting existing
   * beat voiceover WAV paths, attached B-roll source media, trim range, overlays, avatar settings,
   * playback speed, or earned [ClipStatus] (`VOICED` / `READY` / `RENDERED`).
   */
  suspend fun updateClipScriptPreservingMedia(
    clipId: String,
    title: String,
    ideaPrompt: String,
    deskTag: String,
    beats: List<StoryBeat>,
  ): ClipProject = sparkSyncMutex.withLock {
    val now = System.currentTimeMillis()
    val indexedIncoming = beats.mapIndexed { idx, beat ->
      beat.copy(clipId = clipId, orderIndex = idx)
    }
    val newTotalDuration = indexedIncoming.sumOf { it.durationMs }.coerceAtLeast(12_000L)
    val existing = clipDao.getClipById(clipId)?.toDomain()
    if (existing == null) {
      val hasIncomingVoice = indexedIncoming.any { !it.voiceoverPath.isNullOrBlank() }
      val created = ClipProject(
        id = clipId,
        title = title.ifBlank { ideaPrompt.take(48) },
        ideaPrompt = ideaPrompt.trim(),
        deskTag = deskTag,
        status = if (hasIncomingVoice) ClipStatus.VOICED else ClipStatus.SCRIPTED,
        beats = indexedIncoming,
        trimRange = TrimRange(startMs = 0L, endMs = newTotalDuration),
        voiceoverPath = indexedIncoming.firstNotNullOfOrNull { it.voiceoverPath },
        attachedOverlayIds = listOf("overlay-lower-third-breaking"),
        accentSeed = clipId.hashCode(),
        updatedAtEpochMs = now,
      )
      clipDao.upsertClipWithBeats(created.toEntity(), created.beats.map { it.toEntity() })
      return@withLock created
    }

    val existingBeatsById = existing.beats.associateBy { it.id }
    val mergedBeats = indexedIncoming.map { incoming ->
      val preservedVoice = incoming.voiceoverPath?.takeIf { it.isNotBlank() }
        ?: existingBeatsById[incoming.id]?.voiceoverPath
      incoming.copy(voiceoverPath = preservedVoice)
    }

    val existingSum = existing.beats.sumOf { it.durationMs }
    val existingSumCoerced12 = existingSum.coerceAtLeast(12_000L)
    val existingSumCoerced10 = existing.totalDurationMs
    val isDefaultFullTrim = existing.trimRange.startMs == 0L &&
      (existing.trimRange.endMs == existingSum ||
        existing.trimRange.endMs == existingSumCoerced12 ||
        existing.trimRange.endMs == existingSumCoerced10)
    val resolvedTrim = if (isDefaultFullTrim) {
      TrimRange(startMs = 0L, endMs = newTotalDuration)
    } else {
      val maxEnd = mergedBeats.sumOf { it.durationMs }.coerceAtLeast(10_000L)
      val clampedStart = existing.trimRange.startMs.coerceIn(0L, (maxEnd - 500L).coerceAtLeast(0L))
      val clampedEnd = existing.trimRange.endMs.coerceIn((clampedStart + 500L).coerceAtMost(maxEnd), maxEnd)
      TrimRange(startMs = clampedStart, endMs = clampedEnd)
    }

    val resolvedClipVoice = existing.voiceoverPath?.takeIf { it.isNotBlank() }
      ?: mergedBeats.firstNotNullOfOrNull { it.voiceoverPath }
    val hasAnyVoice = !resolvedClipVoice.isNullOrBlank() ||
      mergedBeats.any { !it.voiceoverPath.isNullOrBlank() }
    val resolvedStatus = when {
      existing.status == ClipStatus.RENDERED -> ClipStatus.RENDERED
      existing.status == ClipStatus.READY -> ClipStatus.READY
      existing.status == ClipStatus.VOICED || hasAnyVoice -> ClipStatus.VOICED
      else -> ClipStatus.SCRIPTED
    }

    val merged = existing.copy(
      title = title.ifBlank { existing.title.ifBlank { ideaPrompt.take(48) } },
      ideaPrompt = ideaPrompt.trim(),
      deskTag = deskTag,
      status = resolvedStatus,
      beats = mergedBeats,
      trimRange = resolvedTrim,
      voiceoverPath = resolvedClipVoice,
      updatedAtEpochMs = now,
    )
    clipDao.upsertClipWithBeats(merged.toEntity(), merged.beats.map { it.toEntity() })
    merged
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
    // A spoken beat lasts as long as its recording (plus a short breath), so speech is never cut off.
    filePath?.let { wavDurationMs(java.io.File(it)) }?.let { audioMs ->
      clipDao.updateBeatDuration(beatId, audioMs + BEAT_TAIL_MS)
    }
    val existing = clipDao.getClipById(clipId) ?: return
    val voiced = existing.beats.count { !it.voiceoverPath.isNullOrBlank() }
    val allVoiced = existing.beats.isNotEmpty() && voiced == existing.beats.size
    clipDao.upsertClip(
      existing.clip.copy(
        voiceoverPath = existing.beats.sortedBy { it.orderIndex }.firstNotNullOfOrNull { it.voiceoverPath },
        status = when {
          allVoiced && existing.clip.status == ClipStatus.SCRIPTED.name -> ClipStatus.VOICED.name
          !allVoiced && existing.clip.status == ClipStatus.VOICED.name -> ClipStatus.SCRIPTED.name
          else -> existing.clip.status
        },
        trimStartMs = 0L,
        trimEndMs = existing.beats.sumOf { it.durationMs },
        updatedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  /** Length of a PCM WAV from its header (bytes of audio / bytes per second); null if unreadable. */
  private fun wavDurationMs(file: java.io.File): Long? = runCatching {
    if (!file.isFile || file.length() <= 44L) return null
    val header = ByteArray(44)
    file.inputStream().use { check(it.read(header) == 44) }
    val bb = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    val byteRate = bb.getInt(28)
    if (byteRate <= 0) null else (file.length() - 44L) * 1000L / byteRate
  }.getOrNull()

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

  suspend fun attachSourceVideo(clipId: String, mediaUri: String?) {
    val existing = clipDao.getClipById(clipId) ?: return
    val sanitizedUri = mediaUri?.takeIf { it.isNotBlank() }
    val hasVoice = !existing.clip.voiceoverPath.isNullOrBlank() ||
      existing.beats.any { !it.voiceoverPath.isNullOrBlank() }
    val nextStatus = when {
      sanitizedUri != null -> ClipStatus.READY.name
      existing.clip.status == ClipStatus.READY.name ->
        if (hasVoice) ClipStatus.VOICED.name else ClipStatus.SCRIPTED.name
      else -> existing.clip.status
    }
    clipDao.upsertClip(
      existing.clip.copy(
        sourceVideoUri = sanitizedUri,
        status = nextStatus,
        updatedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  suspend fun updatePlaybackSpeed(clipId: String, playbackSpeed: Float) {
    val existing = clipDao.getClipById(clipId) ?: return
    clipDao.upsertClip(
      existing.clip.copy(
        playbackSpeed = playbackSpeed.coerceIn(0.5f, 2.0f),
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
      val defaults = StudioSeedCatalog.defaultModels()
      if (modelDao.countModels() == 0) {
        modelDao.upsertModels(defaults.map { it.toEntity() })
      } else {
        val missingDefaults = defaults.filter { modelDao.getModel(it.id) == null }
        if (missingDefaults.isNotEmpty()) {
          modelDao.upsertModels(missingDefaults.map { it.toEntity() })
        }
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
  suspend fun setSpeechEngine(engine: SpeechEnginePreference) = dataStore.updateSpeechEngine(engine)
  suspend fun setSelectedVoiceBundleId(bundleId: String) = dataStore.updateSelectedVoiceBundleId(bundleId)
}

interface CreatorCloneStore {
  val profile: Flow<CreatorCloneProfile>

  suspend fun saveVoiceClone(
    profileId: String = CreatorCloneProfile.DEFAULT_PROFILE_ID,
    displayName: String = "My Voice Clone",
    refWavPath: String,
    speakerBinPath: String,
    transcript: String,
    durationMs: Long,
    usesNeuralEncoder: Boolean,
  )

  suspend fun updateVoiceDisplayName(displayName: String) = Unit

  suspend fun clearVoiceClone()

  suspend fun saveAvatarClone(
    profileId: String = CreatorCloneProfile.DEFAULT_PROFILE_ID,
    displayName: String = "My Video Clone",
    portraitPngPath: String,
    fRefPath: String,
    mRefPath: String,
    cRefPath: String,
    faceDetected: Boolean,
  )

  suspend fun clearAvatarClone()

  fun resolveEffectiveAvatarProfile(clipId: String?): AvatarEnrollmentProfile?

  fun resolveEffectiveAvatarPortraitFile(clipId: String?): File?
}

@Singleton
class CreatorCloneRepository @Inject constructor(
  private val dataStore: StudioPreferencesDataStore,
  @ApplicationContext private val context: Context,
) : CreatorCloneStore {

  override val profile: Flow<CreatorCloneProfile> = dataStore.creatorCloneFlow.map { stored ->
    val validatedWav = stored.voiceRefWavPath?.takeIf { File(it).isFile }
    val validatedBin = stored.voiceSpeakerBinPath?.takeIf {
      File(it).isFile && it.endsWith("/ming_voice.bin") && File(File(it).parentFile, "ming_voice.txt").isFile
    }

    // Discover existing creator_default files if preferences were unset after migration
    val fallbackVoiceDir = File(context.filesDir, "enrollments/voice/${CreatorCloneProfile.DEFAULT_PROFILE_ID}")
    val discoveredWav = validatedWav ?: File(fallbackVoiceDir, "ref_44k.wav").takeIf { it.isFile }?.absolutePath
    val discoveredBin = validatedBin ?: File(fallbackVoiceDir, "ming_voice.bin").takeIf { it.isFile }?.absolutePath
    val discoveredTranscript = if (stored.voiceRefTranscript.isNotBlank()) {
      stored.voiceRefTranscript
    } else {
      File(fallbackVoiceDir, "ref_transcript.txt").takeIf { it.isFile }?.let {
        runCatching { it.readText().trim() }.getOrDefault("")
      }.orEmpty()
    }

    val validatedF = stored.avatarFRefPath?.takeIf { File(it).isFile }
    val validatedM = stored.avatarMRefPath?.takeIf { File(it).isFile }
    val validatedC = stored.avatarCRefPath?.takeIf { File(it).isFile }
    val validatedPortrait = stored.avatarPortraitPngPath?.takeIf { File(it).isFile }

    val fallbackAvatarDir = File(context.filesDir, "enrollments/avatar/${CreatorCloneProfile.DEFAULT_PROFILE_ID}")
    val discoveredF = validatedF ?: File(fallbackAvatarDir, "f_ref.bin").takeIf { it.isFile }?.absolutePath
    val discoveredM = validatedM ?: File(fallbackAvatarDir, "m_ref.bin").takeIf { it.isFile }?.absolutePath
    val discoveredC = validatedC ?: File(fallbackAvatarDir, "c_ref.bin").takeIf { it.isFile }?.absolutePath
    val discoveredPortrait = validatedPortrait ?: File(fallbackAvatarDir, "cropped_256.png").takeIf { it.isFile }?.absolutePath

    stored.copy(
      voiceRefWavPath = discoveredWav,
      voiceSpeakerBinPath = discoveredBin,
      voiceRefTranscript = discoveredTranscript,
      avatarPortraitPngPath = discoveredPortrait,
      avatarFRefPath = discoveredF,
      avatarMRefPath = discoveredM,
      avatarCRefPath = discoveredC,
    )
  }

  override suspend fun saveVoiceClone(
    profileId: String,
    displayName: String,
    refWavPath: String,
    speakerBinPath: String,
    transcript: String,
    durationMs: Long,
    usesNeuralEncoder: Boolean,
  ) {
    dataStore.saveVoiceClone(
      profileId = profileId,
      displayName = displayName,
      refWavPath = refWavPath,
      speakerBinPath = speakerBinPath,
      transcript = transcript,
      durationMs = durationMs,
      usesNeuralEncoder = usesNeuralEncoder,
      enrolledAtMs = System.currentTimeMillis(),
    )
  }

  override suspend fun updateVoiceDisplayName(displayName: String) {
    dataStore.updateVoiceDisplayName(displayName.trim().ifBlank { "My Voice Clone" })
  }

  override suspend fun clearVoiceClone() {
    withContext(Dispatchers.IO) {
      File(context.filesDir, "enrollments/voice/${CreatorCloneProfile.DEFAULT_PROFILE_ID}").deleteRecursively()
    }
    dataStore.clearVoiceClone()
  }

  override suspend fun saveAvatarClone(
    profileId: String,
    displayName: String,
    portraitPngPath: String,
    fRefPath: String,
    mRefPath: String,
    cRefPath: String,
    faceDetected: Boolean,
  ) {
    dataStore.saveAvatarClone(
      profileId = profileId,
      displayName = displayName,
      portraitPngPath = portraitPngPath,
      fRefPath = fRefPath,
      mRefPath = mRefPath,
      cRefPath = cRefPath,
      faceDetected = faceDetected,
      enrolledAtMs = System.currentTimeMillis(),
    )
  }

  override suspend fun clearAvatarClone() {
    withContext(Dispatchers.IO) {
      File(context.filesDir, "enrollments/avatar/${CreatorCloneProfile.DEFAULT_PROFILE_ID}").deleteRecursively()
    }
    dataStore.clearAvatarClone()
  }

  override fun resolveEffectiveAvatarProfile(clipId: String?): AvatarEnrollmentProfile? {
    val candidates = buildList {
      if (!clipId.isNullOrBlank()) add(clipId)
      add(CreatorCloneProfile.DEFAULT_PROFILE_ID)
    }
    for (id in candidates) {
      val dir = File(context.filesDir, "enrollments/avatar/$id")
      val fRef = File(dir, "f_ref.bin")
      val mRef = File(dir, "m_ref.bin")
      val cRef = File(dir, "c_ref.bin")
      if (fRef.isFile && mRef.isFile) {
        val portrait = File(dir, "cropped_256.png").takeIf { it.isFile }?.absolutePath
        return AvatarEnrollmentProfile(
          profileId = id,
          fRefPath = fRef.absolutePath,
          mRefPath = mRef.absolutePath,
          cRefPath = cRef.absolutePath,
          portraitPngPath = portrait,
        )
      }
    }
    return null
  }

  override fun resolveEffectiveAvatarPortraitFile(clipId: String?): File? {
    val candidates = buildList {
      if (!clipId.isNullOrBlank()) add(clipId)
      add(CreatorCloneProfile.DEFAULT_PROFILE_ID)
    }
    for (id in candidates) {
      val portrait = File(context.filesDir, "enrollments/avatar/$id/cropped_256.png")
      if (portrait.isFile && portrait.length() > 0L) return portrait
    }
    return null
  }
}
