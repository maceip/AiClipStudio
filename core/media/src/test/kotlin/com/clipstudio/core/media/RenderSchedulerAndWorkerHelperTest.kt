package com.clipstudio.core.media

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.clipstudio.core.data.db.RenderJobDao
import com.clipstudio.core.data.db.RenderJobEntity
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.RenderQueueRepository
import com.clipstudio.core.media.avatar.DittoStudioAvatarFrameSynthesizer
import com.clipstudio.core.media.transformer.StudioCompositionPlanner
import com.clipstudio.core.media.worker.RenderClipWorker
import com.clipstudio.core.media.worker.RenderScheduler
import com.clipstudio.core.ml.avatar.LiteRtAnimatedAvatarFrameRenderer
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

private class FakeRenderJobDao : RenderJobDao {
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
}

private class TestSuspendingWorker(
  context: Context,
  params: WorkerParameters,
) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result = awaitCancellation()
}

private class TestWorkerFactory : WorkerFactory() {
  override fun createWorker(
    appContext: Context,
    workerClassName: String,
    workerParameters: WorkerParameters,
  ): ListenableWorker? = if (workerClassName == RenderClipWorker::class.java.name) {
    TestSuspendingWorker(appContext, workerParameters)
  } else {
    null
  }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RenderSchedulerAndWorkerHelperTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private lateinit var context: Context
  private lateinit var repository: RenderQueueRepository
  private lateinit var scheduler: RenderScheduler

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    File(context.filesDir, "models").deleteRecursively()
    File(context.filesDir, "enrollments").deleteRecursively()
    if (!WorkManager.isInitialized()) {
      WorkManager.initialize(
        context,
        Configuration.Builder()
          .setMinimumLoggingLevel(Log.ERROR)
          .setWorkerFactory(TestWorkerFactory())
          .build(),
      )
    }
    repository = RenderQueueRepository(FakeRenderJobDao())
    scheduler = RenderScheduler(context, repository)
  }

  private fun writeValidTflite(file: File) {
    file.parentFile?.mkdirs()
    file.writeBytes(
      byteArrayOf(
        0x1C, 0x00, 0x00, 0x00,
        'T'.code.toByte(), 'F'.code.toByte(), 'L'.code.toByte(), '3'.code.toByte(),
        0x00,
      ),
    )
  }

  @Test
  fun enqueueRenderPersistsPlaybackSpeedAndAutoCaptionsAndCancelsCleanly() = runBlocking {
    val job = scheduler.enqueueRender(
      clipId = "clip-sched-1",
      clipTitle = "Solar Shuttle Brief",
      resolution = ExportResolution.HD_1080_VERTICAL,
      frameRate = ExportFrameRate.FPS_60,
      burnInLowerThird = false,
      playbackSpeed = 1.5f,
      autoCaptionsEnabled = false,
    )

    assertEquals(RenderStatus.QUEUED, job.status)
    assertEquals(1.5f, job.playbackSpeed, 0.001f)
    assertNotNull(job.workRequestId)

    val persisted = repository.getJob(job.id)
    assertNotNull(persisted)
    assertEquals(1.5f, persisted!!.playbackSpeed, 0.001f)

    val workInfo = WorkManager.getInstance(context).getWorkInfoById(UUID.fromString(job.workRequestId)).get()
    assertNotNull(workInfo)
    assertTrue(workInfo!!.state == WorkInfo.State.ENQUEUED || workInfo.state == WorkInfo.State.RUNNING)

    scheduler.cancelRender(job)
    val cancelled = repository.getJob(job.id)
    assertEquals(RenderStatus.CANCELLED, cancelled?.status)
  }

  @Test
  fun isAnimatedDittoReadyReflectsSixOfSixTfl3SubgraphsOnDisk() {
    assertFalse(scheduler.isAnimatedDittoReady())
    assertFalse(scheduler.isAnimatedDittoExportReady())

    val dittoDir = File(context.filesDir, "models/${ModelHarnessRegistry.BUNDLE_DITTO_LITERT}")
    DittoSubgraphSlot.entries.dropLast(1).forEach { slot ->
      writeValidTflite(File(dittoDir, slot.fileName))
    }
    assertFalse("5/6 weights must NOT mark Ditto ready", scheduler.isAnimatedDittoReady())
    assertFalse("5/6 weights must NOT mark Ditto export ready", scheduler.isAnimatedDittoExportReady())

    writeValidTflite(File(dittoDir, DittoSubgraphSlot.entries.last().fileName))
    assertTrue("6/6 valid TFL3 weights must mark Ditto ready", scheduler.isAnimatedDittoReady())
    assertTrue("6/6 valid TFL3 weights must mark Ditto export ready", scheduler.isAnimatedDittoExportReady())
  }

  @Test
  fun dittoStudioAvatarFrameSynthesizerReturnsNullGracefullyWhenDittoWeightsAbsent() = runBlocking {
    val wav = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = tempFolder.newFile("beat0.wav"),
      durationMs = 1_200L,
    )
    val clip = ClipProject(
      id = "clip-synth-fallback",
      title = "Fallback Test",
      ideaPrompt = "Test",
      deskTag = "STUDIO",
      status = ClipStatus.VOICED,
      trimRange = TrimRange(0L, 1_200L),
      beats = listOf(
        StoryBeat(
          id = "beat-0",
          clipId = "clip-synth-fallback",
          orderIndex = 0,
          role = BeatRole.HOOK,
          headline = "Hook",
          narration = "Narration",
          visualCue = "Cue",
          durationMs = 1_200L,
          voiceoverPath = wav.absolutePath,
        ),
      ),
    )
    val plan = StudioCompositionPlanner.buildPlan(clip)
    val fRef = tempFolder.newFile("f_ref.bin").apply { writeBytes(ByteArray(16)) }
    val mRef = tempFolder.newFile("m_ref.bin").apply { writeBytes(ByteArray(16)) }
    val cRef = tempFolder.newFile("c_ref.bin").apply { writeBytes(ByteArray(16)) }
    val profile = AvatarEnrollmentProfile(
      profileId = "creator_default",
      fRefPath = fRef.absolutePath,
      mRefPath = mRef.absolutePath,
      cRefPath = cRef.absolutePath,
    )

    val registry = ModelHarnessRegistry(context)
    val orchestrator = MemoryBudgetOrchestrator()
    val harness = LiteRtDittoAvatarHarness(context, registry, orchestrator)
    val cloneStore = object : CreatorCloneStore {
      override val profile: Flow<CreatorCloneProfile> = flowOf(CreatorCloneProfile())
      override suspend fun saveVoiceClone(
        profileId: String,
        displayName: String,
        refWavPath: String,
        speakerBinPath: String,
        transcript: String,
        durationMs: Long,
        usesNeuralEncoder: Boolean,
      ) = Unit
      override suspend fun clearVoiceClone() = Unit
      override suspend fun saveAvatarClone(
        profileId: String,
        displayName: String,
        portraitPngPath: String,
        fRefPath: String,
        mRefPath: String,
        cRefPath: String,
        faceDetected: Boolean,
      ) = Unit
      override suspend fun clearAvatarClone() = Unit
      override fun resolveEffectiveAvatarProfile(clipId: String?): AvatarEnrollmentProfile = profile
      override fun resolveEffectiveAvatarPortraitFile(clipId: String?): File? = null
    }
    val renderer = LiteRtAnimatedAvatarFrameRenderer(harness, registry, cloneStore)
    val synthesizer = DittoStudioAvatarFrameSynthesizer(renderer)

    val result = synthesizer.synthesizeExportFrames(
      clip = clip,
      plan = plan,
      profile = profile,
      stagingDir = tempFolder.newFolder("ditto_stage"),
    )

    assertNull("Missing Ditto weights must gracefully fall back to static portrait (null)", result)
  }

  @Test
  fun dittoStudioAvatarFrameSynthesizerMaps25FpsAnimatedTimelineToTimedFrames() = runBlocking {
    val wav0 = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = tempFolder.newFile("anim_beat0.wav"),
      durationMs = 800L,
    )
    val clip = ClipProject(
      id = "clip-synth-25fps",
      title = "25 FPS Ditto",
      ideaPrompt = "Test",
      deskTag = "STUDIO",
      status = ClipStatus.VOICED,
      trimRange = TrimRange(0L, 1_600L),
      beats = listOf(
        StoryBeat(
          id = "beat-0",
          clipId = "clip-synth-25fps",
          orderIndex = 0,
          role = BeatRole.HOOK,
          headline = "Hook",
          narration = "Narration",
          visualCue = "Cue",
          durationMs = 800L,
          voiceoverPath = wav0.absolutePath,
        ),
        StoryBeat(
          id = "beat-1",
          clipId = "clip-synth-25fps",
          orderIndex = 1,
          role = BeatRole.TAKEAWAY,
          headline = "Takeaway",
          narration = "Silent beat",
          visualCue = "Cue",
          durationMs = 800L,
          voiceoverPath = null,
        ),
      ),
    )
    val plan = StudioCompositionPlanner.buildPlan(clip)
    val fRef = tempFolder.newFile("anim_f_ref.bin").apply { writeBytes(ByteArray(16)) }
    val mRef = tempFolder.newFile("anim_m_ref.bin").apply { writeBytes(ByteArray(16)) }
    val cRef = tempFolder.newFile("anim_c_ref.bin").apply { writeBytes(ByteArray(16)) }
    val profile = AvatarEnrollmentProfile(
      profileId = "creator_default",
      fRefPath = fRef.absolutePath,
      mRefPath = mRef.absolutePath,
      cRefPath = cRef.absolutePath,
    )

    val stagingDir = tempFolder.newFolder("ditto_25fps_stage")
    val frame0 = File(stagingDir, "f0.png").apply { writeBytes(byteArrayOf(1)) }
    val frame1 = File(stagingDir, "f1.png").apply { writeBytes(byteArrayOf(2)) }
    val neutral = File(stagingDir, "neutral.png").apply { writeBytes(byteArrayOf(3)) }
    var capturedRequest: com.clipstudio.core.ml.avatar.AnimatedAvatarRenderRequest? = null
    val fakeRenderer = object : com.clipstudio.core.ml.avatar.AnimatedAvatarFrameRenderer {
      override fun isDittoReadyOnDisk(): Boolean = true
      override fun resolveEnrollmentProfile(clipId: String?): AvatarEnrollmentProfile = profile
      override suspend fun renderAnimatedFrames(
        request: com.clipstudio.core.ml.avatar.AnimatedAvatarRenderRequest,
        onProgress: (Int, Int) -> Unit,
      ): com.clipstudio.core.ml.avatar.AnimatedAvatarTimeline {
        capturedRequest = request
        onProgress(2, 4)
        onProgress(4, 4)
        return com.clipstudio.core.ml.avatar.AnimatedAvatarTimeline(
          fps = 25,
          totalDurationMs = request.totalDurationMs,
          frameFiles = listOf(frame0, frame1, neutral, neutral),
        )
      }

      override suspend fun renderFramesWithCallback(
        request: com.clipstudio.core.ml.avatar.AnimatedAvatarRenderRequest,
        onFrame: suspend (Int, Long, android.graphics.Bitmap) -> Unit,
      ): Int? = null
    }

    val synthesizer = DittoStudioAvatarFrameSynthesizer(fakeRenderer)
    val progressValues = mutableListOf<Int>()
    val result = synthesizer.synthesizeExportFrames(
      clip = clip,
      plan = plan,
      profile = profile,
      stagingDir = stagingDir,
      onProgress = { progressValues += it },
    )

    assertNotNull(result)
    assertTrue(result!!.usedDittoInference)
    assertEquals(25, capturedRequest!!.targetFps)
    assertEquals(2, capturedRequest!!.spans.size)
    assertEquals(wav0.absolutePath, capturedRequest!!.spans[0].wavPath)
    assertNull(capturedRequest!!.spans[1].wavPath)
    assertEquals(listOf(0L, 40L, 80L), result.frames.map { it.timelineMs })
    assertEquals(listOf(50, 100), progressValues)
  }
}
