package com.clipstudio.core.data.db

import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Relation
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmModelSpec
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange

@Entity(tableName = "clip_projects")
data class ClipProjectEntity(
  @PrimaryKey val id: String,
  val title: String,
  val ideaPrompt: String,
  val deskTag: String,
  val status: String,
  val trimStartMs: Long,
  val trimEndMs: Long,
  val sourceVideoUri: String?,
  val voiceoverPath: String?,
  val attachedOverlayIdsCsv: String,
  val avatarStyle: String,
  val accentSeed: Int,
  val updatedAtEpochMs: Long,
  val playbackSpeed: Float = 1.0f,
  val avatarProfileId: String? = null,
)

@Entity(
  tableName = "story_beats",
  foreignKeys = [
    ForeignKey(
      entity = ClipProjectEntity::class,
      parentColumns = ["id"],
      childColumns = ["clipId"],
      onDelete = ForeignKey.CASCADE,
    ),
  ],
  indices = [Index(value = ["clipId"])],
)
data class StoryBeatEntity(
  @PrimaryKey val id: String,
  val clipId: String,
  val orderIndex: Int,
  val role: String,
  val headline: String,
  val narration: String,
  val visualCue: String,
  val durationMs: Long,
  val voiceoverPath: String? = null,
)

data class ClipWithBeatsEntity(
  @Embedded val clip: ClipProjectEntity,
  @Relation(
    parentColumns = ["id"],
    entityColumns = ["clipId"],
  )
  val beats: List<StoryBeatEntity>,
)

@Entity(tableName = "broll_assets")
data class BrollAssetEntity(
  @PrimaryKey val id: String,
  val title: String,
  val kind: String,
  val durationMs: Long,
  val mediaUri: String?,
  val subtitle: String,
  val accentColorHex: Long,
  val mimeType: String? = null,
)

@Entity(tableName = "render_jobs")
data class RenderJobEntity(
  @PrimaryKey val id: String,
  val clipId: String,
  val clipTitle: String,
  val workRequestId: String?,
  val status: String,
  val progressPercent: Int,
  val resolution: String,
  val frameRate: String,
  val outputPath: String?,
  val errorMessage: String?,
  val createdAtEpochMs: Long,
  val playbackSpeed: Float = 1.0f,
)

@Entity(tableName = "llm_models")
data class LlmModelEntity(
  @PrimaryKey val id: String,
  val displayName: String,
  val repoId: String,
  val fileName: String,
  val sizeBytes: Long,
  val contextLength: Int,
  val quantization: String,
  val supportedBackendsCsv: String,
  val downloadUrl: String,
  val expectedSha256: String?,
  val verifiedSha256: String?,
  val localPath: String?,
  val status: String,
  val downloadedBytes: Long,
  val isSelected: Boolean,
)

fun StoryBeatEntity.toDomain(): StoryBeat = StoryBeat(
  id = id,
  clipId = clipId,
  orderIndex = orderIndex,
  role = runCatching { BeatRole.valueOf(role) }.getOrDefault(BeatRole.HOOK),
  headline = headline,
  narration = narration,
  visualCue = visualCue,
  durationMs = durationMs,
  voiceoverPath = voiceoverPath,
)

fun StoryBeat.toEntity(): StoryBeatEntity = StoryBeatEntity(
  id = id,
  clipId = clipId,
  orderIndex = orderIndex,
  role = role.name,
  headline = headline,
  narration = narration,
  visualCue = visualCue,
  durationMs = durationMs,
  voiceoverPath = voiceoverPath,
)

fun ClipWithBeatsEntity.toDomain(): ClipProject = ClipProject(
  id = clip.id,
  title = clip.title,
  ideaPrompt = clip.ideaPrompt,
  deskTag = clip.deskTag,
  status = runCatching { ClipStatus.valueOf(clip.status) }.getOrDefault(ClipStatus.DRAFT),
  beats = beats.sortedBy { it.orderIndex }.map { it.toDomain() },
  trimRange = TrimRange(startMs = clip.trimStartMs, endMs = clip.trimEndMs),
  sourceVideoUri = clip.sourceVideoUri,
  voiceoverPath = clip.voiceoverPath,
  attachedOverlayIds = clip.attachedOverlayIdsCsv
    .split(",")
    .map { it.trim() }
    .filter { it.isNotEmpty() },
  avatarStyle = runCatching { AvatarStyle.valueOf(clip.avatarStyle) }.getOrDefault(AvatarStyle.NEWSROOM_ANCHOR),
  accentSeed = clip.accentSeed,
  updatedAtEpochMs = clip.updatedAtEpochMs,
  playbackSpeed = clip.playbackSpeed,
  avatarProfileId = clip.avatarProfileId,
)

fun ClipProject.toEntity(): ClipProjectEntity = ClipProjectEntity(
  id = id,
  title = title,
  ideaPrompt = ideaPrompt,
  deskTag = deskTag,
  status = status.name,
  trimStartMs = trimRange.startMs,
  trimEndMs = trimRange.endMs,
  sourceVideoUri = sourceVideoUri,
  voiceoverPath = voiceoverPath,
  attachedOverlayIdsCsv = attachedOverlayIds.joinToString(","),
  avatarStyle = avatarStyle.name,
  accentSeed = accentSeed,
  updatedAtEpochMs = updatedAtEpochMs,
  playbackSpeed = playbackSpeed,
  avatarProfileId = avatarProfileId,
)

fun BrollAssetEntity.toDomain(): BrollAsset = BrollAsset(
  id = id,
  title = title,
  kind = runCatching { BrollKind.valueOf(kind) }.getOrDefault(BrollKind.LOWER_THIRD),
  durationMs = durationMs,
  mediaUri = mediaUri,
  subtitle = subtitle,
  accentColorHex = accentColorHex,
  mimeType = mimeType,
)

fun BrollAsset.toEntity(): BrollAssetEntity = BrollAssetEntity(
  id = id,
  title = title,
  kind = kind.name,
  durationMs = durationMs,
  mediaUri = mediaUri,
  subtitle = subtitle,
  accentColorHex = accentColorHex,
  mimeType = mimeType,
)

fun RenderJobEntity.toDomain(): RenderJob = RenderJob(
  id = id,
  clipId = clipId,
  clipTitle = clipTitle,
  workRequestId = workRequestId,
  status = runCatching { RenderStatus.valueOf(status) }.getOrDefault(RenderStatus.QUEUED),
  progressPercent = progressPercent,
  resolution = runCatching { ExportResolution.valueOf(resolution) }.getOrDefault(ExportResolution.HD_1080_VERTICAL),
  frameRate = runCatching { ExportFrameRate.valueOf(frameRate) }.getOrDefault(ExportFrameRate.FPS_30),
  outputPath = outputPath,
  errorMessage = errorMessage,
  createdAtEpochMs = createdAtEpochMs,
  playbackSpeed = playbackSpeed,
)

fun RenderJob.toEntity(): RenderJobEntity = RenderJobEntity(
  id = id,
  clipId = clipId,
  clipTitle = clipTitle,
  workRequestId = workRequestId,
  status = status.name,
  progressPercent = progressPercent,
  resolution = resolution.name,
  frameRate = frameRate.name,
  outputPath = outputPath,
  errorMessage = errorMessage,
  createdAtEpochMs = createdAtEpochMs,
  playbackSpeed = playbackSpeed,
)

fun LlmModelEntity.toDomain(): LlmModelSpec = LlmModelSpec(
  id = id,
  displayName = displayName,
  repoId = repoId,
  fileName = fileName,
  sizeBytes = sizeBytes,
  contextLength = contextLength,
  quantization = quantization,
  supportedBackends = supportedBackendsCsv
    .split(",")
    .mapNotNull { name -> runCatching { LlmBackend.valueOf(name.trim()) }.getOrNull() }
    .ifEmpty { listOf(LlmBackend.CPU) },
  downloadUrl = downloadUrl,
  expectedSha256 = expectedSha256,
  verifiedSha256 = verifiedSha256,
  localPath = localPath,
  status = runCatching { LlmModelStatus.valueOf(status) }.getOrDefault(LlmModelStatus.NOT_DOWNLOADED),
  downloadedBytes = downloadedBytes,
  isSelected = isSelected,
)

fun LlmModelSpec.toEntity(): LlmModelEntity = LlmModelEntity(
  id = id,
  displayName = displayName,
  repoId = repoId,
  fileName = fileName,
  sizeBytes = sizeBytes,
  contextLength = contextLength,
  quantization = quantization,
  supportedBackendsCsv = supportedBackends.joinToString(",") { it.name },
  downloadUrl = downloadUrl,
  expectedSha256 = expectedSha256,
  verifiedSha256 = verifiedSha256,
  localPath = localPath,
  status = status.name,
  downloadedBytes = downloadedBytes,
  isSelected = isSelected,
)
