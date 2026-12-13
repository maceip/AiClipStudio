package com.clipstudio.core.media.worker

import java.util.Optional
import com.clipstudio.core.media.transformer.StudioAudioSegmentKind
import com.clipstudio.core.media.transformer.StudioFrameCanvasGenerator
import com.clipstudio.core.media.avatar.VoicedStretch
import com.clipstudio.core.media.avatar.AvatarFrameTrackRenderer
import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.RenderQueueRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.media.R
import com.clipstudio.core.media.transformer.ClipTransformerEngine
import com.clipstudio.core.media.transformer.StudioCompositionExportRequest
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.TrimRange
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class WorkRenderProgress(
  val jobId: String,
  val progressPercent: Int,
  val stage: String,
  val workState: WorkInfo.State,
)

@HiltWorker
class RenderClipWorker @AssistedInject constructor(
  @Assisted appContext: Context,
  @Assisted params: WorkerParameters,
  private val clipRepository: ClipRepository,
  private val renderQueueRepository: RenderQueueRepository,
  private val transformerEngine: ClipTransformerEngine,
  private val avatarFrameTrackRenderer: Optional<AvatarFrameTrackRenderer>,
  private val creatorCloneStore: CreatorCloneStore,
  private val settingsRepository: SettingsRepository,
) : CoroutineWorker(appContext, params) {

  override suspend fun getForegroundInfo(): ForegroundInfo {
    val title = inputData.getString(KEY_CLIP_TITLE) ?: "Clip Studio Export"
    return createForegroundInfo(title, 0, "Getting ready")
  }

  override suspend fun doWork(): Result {
    val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
    val clipId = inputData.getString(KEY_CLIP_ID) ?: return Result.failure()
    val resolutionName = inputData.getString(KEY_RESOLUTION) ?: ExportResolution.HD_1080_VERTICAL.name
    val resolution = runCatching { ExportResolution.valueOf(resolutionName) }
      .getOrDefault(ExportResolution.HD_1080_VERTICAL)
    val frameRateName = inputData.getString(KEY_FRAME_RATE) ?: ExportFrameRate.FPS_30.name
    val frameRate = runCatching { ExportFrameRate.valueOf(frameRateName) }
      .getOrDefault(ExportFrameRate.FPS_30)

    val clip = clipRepository.getClip(clipId) ?: run {
      renderQueueRepository.updateJobState(jobId, RenderStatus.FAILED, 0, errorMessage = "Clip not found")
      return Result.failure(workDataOf(KEY_JOB_ID to jobId, KEY_STAGE to "Clip not found"))
    }

    val settings = runCatching { settingsRepository.settings.first() }.getOrNull()
    val burnInLowerThird = if (inputData.keyValueMap.containsKey(KEY_BURN_IN_LOWER_THIRD)) {
      inputData.getBoolean(KEY_BURN_IN_LOWER_THIRD, true)
    } else {
      settings?.burnInLowerThird ?: true
    }
    val autoCaptionsEnabled = if (inputData.keyValueMap.containsKey(KEY_AUTO_CAPTIONS)) {
      inputData.getBoolean(KEY_AUTO_CAPTIONS, true)
    } else {
      settings?.autoCaptionsEnabled ?: true
    }
    val playbackSpeed = inputData.getFloat(KEY_PLAYBACK_SPEED, clip.playbackSpeed).coerceIn(0.5f, 2.0f)

    val initialStage = "Getting ready"

    val dbMutex = Mutex()
    val terminalStateWritten = AtomicBoolean(false)

    promoteToForeground(clip.title, 0, initialStage)
    emitProgress(jobId, clip.title, 0, initialStage, dbMutex, terminalStateWritten)

    if (isStopped) {
      terminalStateWritten.set(true)
      dbMutex.withLock {
        renderQueueRepository.updateJobState(jobId, RenderStatus.CANCELLED, 0)
      }
      return Result.failure(workDataOf(KEY_JOB_ID to jobId, KEY_STAGE to "Cancelled"))
    }

    val exportDir = File(applicationContext.filesDir, "exports").apply { mkdirs() }
    val outputFile = File(exportDir, "clip_${clip.id}_${System.currentTimeMillis()}.mp4")

    val (portraitBitmap, sourcePortraitPair, sourceMediaMimeType) = withContext(Dispatchers.IO) {
      val portraitFile = creatorCloneStore.resolveEffectiveAvatarPortraitFile(clip.id)
        ?: resolvePortraitPngFile(applicationContext, clip.id)
      val bmp: Bitmap? = portraitFile?.let { file ->
        runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
      }
      val pasteBack: Pair<Bitmap, Rect>? = portraitFile?.parentFile?.let { enrollDir ->
        loadFullResPasteBack(enrollDir)
          ?: bmp?.let { com.clipstudio.core.ml.avatar.PortraitAcquisition.recoverLegacy(applicationContext, enrollDir, it) }
      }
      val uriStr = clip.sourceVideoUri?.trim()?.takeIf { it.isNotEmpty() }
      val mime = if (uriStr != null) {
        val assetMime = runCatching { clipRepository.observeBrollAssets().first() }
          .getOrDefault(emptyList())
          .firstOrNull { it.mediaUri == uriStr }
          ?.mimeType
        assetMime ?: runCatching { applicationContext.contentResolver.getType(uriStr.toUri()) }.getOrNull()
      } else {
        null
      }
      Triple(bmp, pasteBack, mime)
    }

    val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    var lastDbUpdateJob: Job? = null

    val stagingDir = File(applicationContext.cacheDir, "render_staging/$jobId/avatar")

    fun scheduleDbProgress(pct: Int, stage: String, forceForeground: Boolean) {
      setProgressAsync(
        workDataOf(
          KEY_JOB_ID to jobId,
          KEY_CLIP_ID to clipId,
          KEY_PROGRESS to pct,
          KEY_STAGE to stage,
        ),
      )
      if (forceForeground) {
        runCatching {
          setForegroundAsync(createForegroundInfo(clip.title, pct, stage))
        }
      }
      if (pct < 100 && !terminalStateWritten.get()) {
        val previous = lastDbUpdateJob
        lastDbUpdateJob = progressScope.launch {
          previous?.join()
          dbMutex.withLock {
            if (!terminalStateWritten.get() && !isStopped) {
              renderQueueRepository.updateJobState(jobId, RenderStatus.RUNNING, pct)
            }
          }
        }
      }
    }

    return try {
      // Tighten awkward dead air & apply warm studio broadcast mastering to voiced beat WAVs into staging
      // before both Ditto talking-head animation and Media3 composition so audio, lips, and captions lock 1:1.
      val exportClip = withContext(Dispatchers.IO) {
        val audioStageDir = File(stagingDir.parentFile, "audio").apply { mkdirs() }
        val orderedBeats = clip.beats.sortedBy { it.orderIndex }
        val rawTotalMs = orderedBeats.sumOf { it.durationMs.coerceAtLeast(500L) }
        val wasUntrimmedAtEnd = orderedBeats.isNotEmpty() && clip.trimRange.endMs >= rawTotalMs - 250L
        var anyPolished = false
        val updatedBeats = orderedBeats.mapIndexed { idx, beat ->
          val srcPath = beat.voiceoverPath?.trim()?.takeIf { it.isNotEmpty() }
          val srcFile = srcPath?.let { File(it) }?.takeIf { it.isFile && it.length() > 44L }
          if (srcFile == null) {
            beat
          } else {
            val stagedWav = File(audioStageDir, "beat_${idx}_master.wav")
            val polishedMs = runCatching {
              PcmAudioResampler.polishWavFileForExport(srcFile, stagedWav)
            }.getOrNull()
            if (polishedMs != null && stagedWav.isFile && stagedWav.length() > 44L) {
              anyPolished = true
              beat.copy(voiceoverPath = stagedWav.absolutePath, durationMs = polishedMs)
            } else {
              beat
            }
          }
        }
        if (!anyPolished) {
          clip
        } else {
          val newTotalMs = updatedBeats.sumOf { it.durationMs.coerceAtLeast(500L) }
          val newTrimRange = if (wasUntrimmedAtEnd && clip.trimRange.startMs == 0L) {
            TrimRange(0L, newTotalMs)
          } else {
            TrimRange(
              startMs = clip.trimRange.startMs.coerceIn(0L, (newTotalMs - 500L).coerceAtLeast(0L)),
              endMs = clip.trimRange.endMs.coerceIn((clip.trimRange.startMs + 500L).coerceAtMost(newTotalMs), newTotalMs),
            )
          }
          clip.copy(beats = updatedBeats, trimRange = newTrimRange)
        }
      }

      val plan = StudioFrameCanvasGenerator.buildCompositionPlan(
        clip = exportClip,
        resolution = resolution,
        frameRate = frameRate,
        playbackSpeed = playbackSpeed,
      )
      // Step 1: ALWAYS animate the creator's face using the verified 25 fps TalkingHeadRenderer
      // for both Studio Stage backdrop AND B-Roll PiP exports (never fall back to legacy 5-step harness).
      val stretches = plan.audioSegments
        .filter { it.kind == StudioAudioSegmentKind.VOICEOVER_WAV && !it.sourceAudioPath.isNullOrBlank() }
        .map { VoicedStretch(it.beatIndex, it.startMs, File(it.sourceAudioPath!!), it.clipStartOffsetMs, it.clipEndOffsetMs) }
      val faceRenderer = avatarFrameTrackRenderer.orElse(null)
      val animateWithTrack = faceRenderer != null && stretches.isNotEmpty() && portraitBitmap != null
      val renderedTrack = if (animateWithTrack) {
        var lastFacePct = -1
        faceRenderer!!.render(exportClip.id, stretches, stagingDir) { done, total ->
          val facePct = if (total > 0) (done * 100 / total).coerceIn(0, 100) else 0
          if (facePct != lastFacePct && !isStopped) {
            lastFacePct = facePct
            val stage = if (done == 0) {
              "Step 1 of 2 · Preparing avatar animation…"
            } else {
              "Step 1 of 2 · Animating your face ($facePct%)"
            }
            val overall = facePct / 2
            scheduleDbProgress(overall, stage, facePct % 5 == 0)
          }
        }
      } else {
        null
      }

      if (isStopped) throw CancellationException("stopped")

      val steps = if (renderedTrack != null) 2 else 1
      var lastNotifiedPct = -1

      transformerEngine.exportStudioComposition(
        request = StudioCompositionExportRequest(
          clip = exportClip,
          resolution = resolution,
          frameRate = frameRate,
          outputFile = outputFile,
          burnInLowerThird = burnInLowerThird,
          avatarPortraitBitmap = portraitBitmap,
          avatarFrameTrack = renderedTrack,
          playbackSpeed = playbackSpeed,
          autoCaptionsEnabled = autoCaptionsEnabled,
          attachedOverlayIds = exportClip.attachedOverlayIds,
          sourceMediaMimeType = sourceMediaMimeType,
          sourcePortraitBitmap = sourcePortraitPair?.first,
          sourceCropRect = sourcePortraitPair?.second,
        ),
        onProgress = { stepPct ->
          val pct = if (steps == 2) 50 + stepPct / 2 else stepPct
          if (!isStopped && pct != lastNotifiedPct) {
            val shouldNotifyForeground = pct - lastNotifiedPct >= 4 || pct == 100
            lastNotifiedPct = pct
            val stage = if (steps == 2) {
              "Step 2 of 2: putting the video together ($stepPct%)"
            } else {
              "Putting the video together ($stepPct%)"
            }
            scheduleDbProgress(pct, stage, shouldNotifyForeground)
          }
        },
      )

      terminalStateWritten.set(true)
      lastDbUpdateJob?.cancelAndJoin()
      if (!outputFile.isFile || outputFile.length() <= 0L) {
        runCatching { outputFile.delete() }
        error("The video file came out empty. Try exporting again.")
      }

      emitProgress(
        jobId = jobId,
        clipTitle = clip.title,
        pct = 100,
        stage = "Finishing",
        dbMutex = dbMutex,
        terminalStateWritten = terminalStateWritten,
      )
      dbMutex.withLock {
        renderQueueRepository.updateJobState(
          jobId = jobId,
          status = RenderStatus.COMPLETED,
          progressPercent = 100,
          outputPath = outputFile.absolutePath,
        )
      }
      clipRepository.markClipRendered(clip.id)
      Result.success(
        workDataOf(
          KEY_JOB_ID to jobId,
          KEY_PROGRESS to 100,
          KEY_STAGE to "Completed",
          KEY_OUTPUT_PATH to outputFile.absolutePath,
        ),
      )
    } catch (c: CancellationException) {
      terminalStateWritten.set(true)
      runCatching { outputFile.delete() }
      withContext(NonCancellable) {
        runCatching { lastDbUpdateJob?.cancelAndJoin() }
        dbMutex.withLock {
          renderQueueRepository.updateJobState(jobId, RenderStatus.CANCELLED, 0, errorMessage = "Cancelled by user")
        }
      }
      throw c
    } catch (e: Exception) {
      terminalStateWritten.set(true)
      runCatching { outputFile.delete() }
      withContext(NonCancellable) {
        runCatching { lastDbUpdateJob?.cancelAndJoin() }
        val status = if (isStopped) RenderStatus.CANCELLED else RenderStatus.FAILED
        dbMutex.withLock {
          renderQueueRepository.updateJobState(
            jobId = jobId,
            status = status,
            progressPercent = 0,
            errorMessage = e.message ?: "Export failed",
          )
        }
      }
      Result.failure(workDataOf(KEY_JOB_ID to jobId, KEY_STAGE to (e.message ?: "Export failed")))
    } finally {
      runCatching { portraitBitmap?.recycle() }
      runCatching { sourcePortraitPair?.first?.recycle() }
      runCatching { stagingDir.parentFile?.deleteRecursively() }
      progressScope.cancel()
    }
  }

  private suspend fun promoteToForeground(clipTitle: String, progress: Int, stage: String) {
    try {
      setForeground(createForegroundInfo(clipTitle, progress, stage))
    } catch (e: ForegroundServiceStartNotAllowedException) {
      Log.w(TAG, "Foreground mediaProcessing service start blocked by OS state; continuing worker", e)
    }
  }

  private suspend fun emitProgress(
    jobId: String,
    clipTitle: String,
    pct: Int,
    stage: String,
    dbMutex: Mutex,
    terminalStateWritten: AtomicBoolean,
  ) {
    setProgress(
      workDataOf(
        KEY_JOB_ID to jobId,
        KEY_PROGRESS to pct,
        KEY_STAGE to stage,
      ),
    )
    promoteToForeground(clipTitle, pct, stage)
    if (pct < 100) {
      dbMutex.withLock {
        if (!terminalStateWritten.get()) {
          renderQueueRepository.updateJobState(jobId, RenderStatus.RUNNING, pct)
        }
      }
    }
  }

  private fun createForegroundInfo(clipTitle: String, progress: Int, stage: String): ForegroundInfo {
    val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel = NotificationChannel(
      CHANNEL_ID,
      "Clip Studio Renders",
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = "Live progress for Media3 on-device video exports"
    }
    manager.createNotificationChannel(channel)

    val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
    val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
      .setContentTitle("Rendering $clipTitle")
      .setContentText(stage)
      .setSmallIcon(R.drawable.ic_notif_render)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
      .addAction(R.drawable.ic_notif_cancel, "Cancel Render", cancelIntent)
      .build()

    return ForegroundInfo(
      NOTIFICATION_BASE_ID + (id.hashCode() and 0xFF),
      notification,
      ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
    )
  }

  companion object {
    private const val TAG = "RenderClipWorker"
    const val KEY_JOB_ID = "job_id"
    const val KEY_CLIP_ID = "clip_id"
    const val KEY_CLIP_TITLE = "clip_title"
    const val KEY_RESOLUTION = "resolution"
    const val KEY_FRAME_RATE = "frame_rate"
    const val KEY_BURN_IN_LOWER_THIRD = "burn_in_lower_third"
    const val KEY_PLAYBACK_SPEED = "playback_speed"
    const val KEY_AUTO_CAPTIONS = "auto_captions"
    const val KEY_PROGRESS = "progress"
    const val KEY_STAGE = "stage"
    const val KEY_OUTPUT_PATH = "output_path"
    const val TAG_CLIP_RENDER = "clipstudio_render"
    private const val CHANNEL_ID = "clip_studio_renders"
    private const val NOTIFICATION_BASE_ID = 4400

    fun resolvePortraitPngFile(context: Context, clipId: String?): File? {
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

    fun loadFullResPasteBack(enrollDir: File): Pair<Bitmap, Rect>? {
      val srcFile = File(enrollDir, PortraitCropper.SOURCE_PORTRAIT_FILE)
      val metaFile = File(enrollDir, PortraitCropper.CROP_META_FILE)
      if (!srcFile.isFile || !metaFile.isFile) return null
      return runCatching {
        val parts = metaFile.readText().trim().split(',').map { it.trim().toInt() }
        if (parts.size != 6) return@runCatching null
        val rect = Rect(parts[0], parts[1], parts[2], parts[3])
        if (rect.isEmpty || rect.width() != rect.height() ||
          !Rect(0, 0, parts[4], parts[5]).contains(rect)) return@runCatching null
        val bmp = BitmapFactory.decodeFile(srcFile.absolutePath) ?: return@runCatching null
        if (bmp.width != parts[4] || bmp.height != parts[5]) {
          bmp.recycle()
          return@runCatching null
        }
        bmp to rect
      }.getOrNull()
    }
  }
}

@Singleton
class RenderScheduler @Inject constructor(
  @ApplicationContext private val context: Context,
  private val renderQueueRepository: RenderQueueRepository,
  private val harnessRegistry: ModelHarnessRegistry,
) {
  constructor(
    context: Context,
    renderQueueRepository: RenderQueueRepository,
  ) : this(context, renderQueueRepository, ModelHarnessRegistry(context))

  fun isAnimatedDittoReady(): Boolean =
    harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_DITTO_LITERT).ready

  fun isAnimatedDittoExportReady(): Boolean = isAnimatedDittoReady()

  fun isAvatarEnrolled(clipId: String): Boolean =
    listOf(clipId, CreatorCloneProfile.DEFAULT_PROFILE_ID).any { id ->
      val dir = File(context.filesDir, "enrollments/avatar/$id")
      File(dir, "f_ref.bin").isFile && File(dir, "m_ref.bin").isFile
    }

  fun resolveAvatarPortraitFile(clipId: String): File? =
    RenderClipWorker.resolvePortraitPngFile(context, clipId)

  suspend fun enqueueRender(
    clipId: String,
    clipTitle: String,
    resolution: ExportResolution,
    frameRate: ExportFrameRate,
    burnInLowerThird: Boolean = true,
    playbackSpeed: Float = 1.0f,
    autoCaptionsEnabled: Boolean = true,
  ): RenderJob {
    val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
    val jobId = "render_${UUID.randomUUID().toString().take(8)}"
    val input = Data.Builder()
      .putString(RenderClipWorker.KEY_JOB_ID, jobId)
      .putString(RenderClipWorker.KEY_CLIP_ID, clipId)
      .putString(RenderClipWorker.KEY_CLIP_TITLE, clipTitle)
      .putString(RenderClipWorker.KEY_RESOLUTION, resolution.name)
      .putString(RenderClipWorker.KEY_FRAME_RATE, frameRate.name)
      .putBoolean(RenderClipWorker.KEY_BURN_IN_LOWER_THIRD, burnInLowerThird)
      .putFloat(RenderClipWorker.KEY_PLAYBACK_SPEED, safeSpeed)
      .putBoolean(RenderClipWorker.KEY_AUTO_CAPTIONS, autoCaptionsEnabled)
      .build()

    val request = OneTimeWorkRequestBuilder<RenderClipWorker>()
      .setInputData(input)
      .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
      .addTag(RenderClipWorker.TAG_CLIP_RENDER)
      .addTag("clip_render_$clipId")
      .addTag("job_$jobId")
      .build()

    val job = RenderJob(
      id = jobId,
      clipId = clipId,
      clipTitle = clipTitle,
      workRequestId = request.id.toString(),
      status = RenderStatus.QUEUED,
      progressPercent = 0,
      resolution = resolution,
      frameRate = frameRate,
      playbackSpeed = safeSpeed,
    )
    renderQueueRepository.upsertJob(job)
    WorkManager.getInstance(context).enqueueUniqueWork(
      "render_$jobId",
      ExistingWorkPolicy.REPLACE,
      request,
    )
    return job
  }

  fun observeWorkProgressByJobId(): Flow<Map<String, WorkRenderProgress>> =
    WorkManager.getInstance(context)
      .getWorkInfosByTagFlow(RenderClipWorker.TAG_CLIP_RENDER)
      .map { infos ->
        buildMap {
          infos.forEach { info ->
            val jobId = info.progress.getString(RenderClipWorker.KEY_JOB_ID)
              ?: info.outputData.getString(RenderClipWorker.KEY_JOB_ID)
              ?: info.tags.firstOrNull { it.startsWith("job_") }?.removePrefix("job_")
              ?: return@forEach
            val progress = info.progress.getInt(
              RenderClipWorker.KEY_PROGRESS,
              info.outputData.getInt(RenderClipWorker.KEY_PROGRESS, 0),
            )
            val stage = info.progress.getString(RenderClipWorker.KEY_STAGE)
              ?: info.outputData.getString(RenderClipWorker.KEY_STAGE)
              ?: info.state.name.lowercase().replaceFirstChar { it.uppercase() }
            put(
              jobId,
              WorkRenderProgress(
                jobId = jobId,
                progressPercent = progress,
                stage = stage,
                workState = info.state,
              ),
            )
          }
        }
      }

  suspend fun cancelRender(job: RenderJob) {
    job.workRequestId?.let { uuidStr ->
      runCatching {
        WorkManager.getInstance(context).cancelWorkById(UUID.fromString(uuidStr))
      }
    }
    renderQueueRepository.updateJobState(job.id, RenderStatus.CANCELLED, job.progressPercent)
  }
}
