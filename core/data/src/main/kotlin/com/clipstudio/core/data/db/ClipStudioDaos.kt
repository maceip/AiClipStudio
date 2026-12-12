package com.clipstudio.core.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ClipProjectDao {
  @Transaction
  @Query("SELECT * FROM clip_projects ORDER BY updatedAtEpochMs DESC")
  fun observeAllClips(): Flow<List<ClipWithBeatsEntity>>

  @Transaction
  @Query("SELECT * FROM clip_projects WHERE id = :clipId")
  fun observeClipById(clipId: String): Flow<ClipWithBeatsEntity?>

  @Transaction
  @Query("SELECT * FROM clip_projects WHERE id = :clipId")
  suspend fun getClipById(clipId: String): ClipWithBeatsEntity?

  @Query("SELECT COUNT(*) FROM clip_projects")
  suspend fun countClips(): Int

  // @Upsert, not INSERT OR REPLACE: REPLACE deletes the clip row first, and the story_beats
  // foreign key (ON DELETE CASCADE) then wipes every beat of the clip on each clip update.
  @Upsert
  suspend fun upsertClip(clip: ClipProjectEntity)

  @Upsert
  suspend fun upsertBeats(beats: List<StoryBeatEntity>)

  @Upsert
  suspend fun upsertBeat(beat: StoryBeatEntity)

  @Query("DELETE FROM story_beats WHERE clipId = :clipId")
  suspend fun deleteBeatsForClip(clipId: String)

  @Query("DELETE FROM clip_projects WHERE id = :clipId")
  suspend fun deleteClip(clipId: String)

  @Query("UPDATE clip_projects SET trimStartMs = :startMs, trimEndMs = :endMs, updatedAtEpochMs = :updatedAt WHERE id = :clipId")
  suspend fun updateClipTrimRange(clipId: String, startMs: Long, endMs: Long, updatedAt: Long)

  @Query("UPDATE clip_projects SET playbackSpeed = :playbackSpeed, updatedAtEpochMs = :updatedAt WHERE id = :clipId")
  suspend fun updateClipPlaybackSpeed(clipId: String, playbackSpeed: Float, updatedAt: Long)

  @Query("UPDATE clip_projects SET avatarStyle = :avatarStyle, updatedAtEpochMs = :updatedAt WHERE id = :clipId")
  suspend fun updateClipAvatarStyle(clipId: String, avatarStyle: String, updatedAt: Long)

  @Query("UPDATE clip_projects SET status = :status, updatedAtEpochMs = :updatedAt WHERE id = :clipId")
  suspend fun updateClipStatus(clipId: String, status: String, updatedAt: Long)

  @Query("UPDATE story_beats SET voiceoverPath = :voiceoverPath WHERE id = :beatId")
  suspend fun updateBeatVoiceover(beatId: String, voiceoverPath: String?)

  @Query("UPDATE story_beats SET durationMs = :durationMs WHERE id = :beatId")
  suspend fun updateBeatDuration(beatId: String, durationMs: Long)

  @Transaction
  suspend fun upsertClipWithBeats(clip: ClipProjectEntity, beats: List<StoryBeatEntity>) {
    upsertClip(clip)
    deleteBeatsForClip(clip.id)
    upsertBeats(beats)
  }
}

@Dao
interface BrollAssetDao {
  @Query("SELECT * FROM broll_assets ORDER BY kind ASC, title ASC")
  fun observeAllAssets(): Flow<List<BrollAssetEntity>>

  @Query("SELECT COUNT(*) FROM broll_assets")
  suspend fun countAssets(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAsset(asset: BrollAssetEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAssets(assets: List<BrollAssetEntity>)

  @Query("DELETE FROM broll_assets WHERE id = :id")
  suspend fun deleteAsset(id: String)
}

@Dao
interface RenderJobDao {
  @Query("SELECT * FROM render_jobs ORDER BY createdAtEpochMs DESC")
  fun observeRenderJobs(): Flow<List<RenderJobEntity>>

  @Query("SELECT * FROM render_jobs WHERE id = :jobId")
  suspend fun getRenderJob(jobId: String): RenderJobEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertJob(job: RenderJobEntity)

  @Query("UPDATE render_jobs SET status = :status, progressPercent = :progress, outputPath = :outputPath, errorMessage = :errorMessage WHERE id = :jobId")
  suspend fun updateJobState(
    jobId: String,
    status: String,
    progress: Int,
    outputPath: String? = null,
    errorMessage: String? = null,
  )

  @Query("DELETE FROM render_jobs WHERE id = :jobId")
  suspend fun deleteJob(jobId: String)

  @Query("DELETE FROM render_jobs WHERE clipId = :clipId")
  suspend fun deleteJobsForClip(clipId: String)
}

@Dao
interface LlmModelDao {
  @Query("SELECT * FROM llm_models ORDER BY sizeBytes ASC")
  fun observeModels(): Flow<List<LlmModelEntity>>

  @Query("SELECT * FROM llm_models WHERE id = :modelId")
  suspend fun getModel(modelId: String): LlmModelEntity?

  @Query("SELECT COUNT(*) FROM llm_models")
  suspend fun countModels(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertModels(models: List<LlmModelEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertModel(model: LlmModelEntity)

  @Query("UPDATE llm_models SET isSelected = (id = :modelId)")
  suspend fun setSelectedModelFlag(modelId: String)

  @Transaction
  suspend fun selectModel(modelId: String) {
    if (getModel(modelId) != null) {
      setSelectedModelFlag(modelId)
    }
  }

  @Query("SELECT COUNT(*) FROM llm_models WHERE isSelected = 1")
  suspend fun countSelectedModels(): Int

  @Query("UPDATE llm_models SET status = 'INSTALLED' WHERE status = 'LOADED' AND id != :activeModelId")
  suspend fun demoteOtherLoadedModels(activeModelId: String)

  @Query(
    """
    UPDATE llm_models
    SET status = :status,
        downloadedBytes = :downloadedBytes,
        localPath = :localPath,
        verifiedSha256 = :verifiedSha256
    WHERE id = :modelId
    """,
  )
  suspend fun updateDownloadState(
    modelId: String,
    status: String,
    downloadedBytes: Long,
    localPath: String?,
    verifiedSha256: String? = null,
  )

  @Query("DELETE FROM llm_models WHERE id = :modelId")
  suspend fun deleteModel(modelId: String)
}
