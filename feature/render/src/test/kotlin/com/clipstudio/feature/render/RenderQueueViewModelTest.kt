package com.clipstudio.feature.render

import android.app.Application
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RenderQueueViewModelTest {

  private lateinit var container: RenderTestContainer

  @Before
  fun setUp() {
    val ctx = RenderTestEnv.acquireContext()
    ctx.resetFiles()
    container = RenderTestContainer(ctx)
    runSuspendingPumpingMain {
      RenderTestEnv.resetPreferencesDefaults(container.settingsRepository)
    }
  }

  @Test
  fun enqueueLatestClipForwardsClipPlaybackSpeedAndSettingsAutoCaptions() {
    val clip = StudioSeedCatalog.starterClips().first().copy(playbackSpeed = 1.5f)
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
      container.settingsRepository.setAutoCaptions(false)
    }

    val vm = container.createViewModel()
    val ready = awaitFlowStatePumpingMain(vm.uiState) {
      it.latestClip?.id == clip.id && !it.autoCaptionsEnabled
    }
    assertFalse(ready.autoCaptionsEnabled)

    vm.enqueueLatestClip()

    val afterEnqueue = awaitFlowStatePumpingMain(vm.uiState) { it.jobs.isNotEmpty() }
    val job = afterEnqueue.jobs.first()
    assertEquals(clip.id, job.clipId)
    assertEquals(RenderStatus.QUEUED, job.status)
    assertEquals(1.5f, job.playbackSpeed, 0.001f)
  }

  @Test
  fun retryJobForwardsClipPlaybackSpeedAndUpdatesQueue() {
    val clip = StudioSeedCatalog.starterClips().first().copy(playbackSpeed = 1.25f)
    val failedJob = RenderJob(
      id = "job_retry_1",
      clipId = clip.id,
      clipTitle = clip.title,
      status = RenderStatus.FAILED,
      errorMessage = "Transient codec reset",
      playbackSpeed = 1.0f,
      createdAtEpochMs = 1_000L,
    )
    runSuspendingPumpingMain {
      container.clipRepository.saveClip(clip)
      container.renderQueueRepository.upsertJob(failedJob)
    }

    val vm = container.createViewModel()
    awaitFlowStatePumpingMain(vm.uiState) { it.jobs.size == 1 }

    vm.retryJob(failedJob)

    val afterRetry = awaitFlowStatePumpingMain(vm.uiState) { it.jobs.size == 2 }
    val retriedJob = afterRetry.jobs.first { it.id != failedJob.id }
    assertEquals(RenderStatus.QUEUED, retriedJob.status)
    assertEquals(1.25f, retriedJob.playbackSpeed, 0.001f)
  }

  @Test
  fun deleteJobAndCancelJobUpdateRepositoryState() {
    val queuedJob = runSuspendingPumpingMain {
      container.renderScheduler.enqueueRender(
        clipId = "clip-cancel-del",
        clipTitle = "Cancel & Delete",
        resolution = com.clipstudio.core.model.ExportResolution.HD_1080_VERTICAL,
        frameRate = com.clipstudio.core.model.ExportFrameRate.FPS_30,
      )
    }

    val vm = container.createViewModel()
    awaitFlowStatePumpingMain(vm.uiState) { it.jobs.any { j -> j.id == queuedJob.id } }

    vm.cancelJob(queuedJob)
    val afterCancel = awaitFlowStatePumpingMain(vm.uiState) {
      it.jobs.firstOrNull { j -> j.id == queuedJob.id }?.status == RenderStatus.CANCELLED
    }
    assertEquals(RenderStatus.CANCELLED, afterCancel.jobs.first().status)

    vm.deleteJob(queuedJob.id)
    val afterDelete = awaitFlowStatePumpingMain(vm.uiState) {
      it.jobs.none { j -> j.id == queuedJob.id }
    }
    assertTrue(afterDelete.jobs.isEmpty())
  }

  @Test
  fun isAnimatedDittoReadyReflectsSixOfSixDiskWeights() {
    val clip = StudioSeedCatalog.starterClips().first()
    runSuspendingPumpingMain { container.clipRepository.saveClip(clip) }

    val vm1 = container.createViewModel()
    val stateWithoutDitto = awaitFlowStatePumpingMain(vm1.uiState) { it.latestClip?.id == clip.id }
    assertFalse(stateWithoutDitto.isAnimatedDittoReady)

    RenderTestEnv.stageDitto6Of6Weights(container.context)
    vm1.refreshReadiness()

    val refreshedOnExistingVm = awaitFlowStatePumpingMain(vm1.uiState) {
      it.latestClip?.id == clip.id && it.isAnimatedDittoReady
    }
    assertTrue(refreshedOnExistingVm.isAnimatedDittoReady)

    val vm2 = container.createViewModel()
    val stateWithDitto = awaitFlowStatePumpingMain(vm2.uiState) {
      it.latestClip?.id == clip.id && it.isAnimatedDittoReady
    }
    assertTrue(stateWithDitto.isAnimatedDittoReady)
  }

  @Test
  fun saveExportToGalleryAndWatchExportUpdateActionFeedbackCleanly() {
    val exportDir = File(container.context.filesDir, "exports").apply { mkdirs() }
    val mp4File = File(exportDir, "vm_export.mp4").apply {
      writeBytes(ByteArray(512) { 0x42 })
    }
    val completedJob = RenderJob(
      id = "job_completed_fb",
      clipId = "clip-1",
      clipTitle = "Completed Render",
      status = RenderStatus.COMPLETED,
      progressPercent = 100,
      outputPath = mp4File.absolutePath,
    )
    val missingJob = completedJob.copy(
      id = "job_missing_fb",
      outputPath = File(exportDir, "deleted.mp4").absolutePath,
    )

    val vm = container.createViewModel()
    awaitFlowStatePumpingMain(vm.uiState) { true }

    vm.saveExportToGallery(container.context, completedJob)
    val savedFeedback = awaitFlowStatePumpingMain(vm.uiState) { it.actionFeedback != null }
    assertTrue(
      "Expected Movies/AiClipStudio confirmation, got ${savedFeedback.actionFeedback}",
      savedFeedback.actionFeedback!!.contains("Movies/AiClipStudio"),
    )

    vm.clearActionFeedback()
    awaitFlowStatePumpingMain(vm.uiState) { it.actionFeedback == null }

    vm.watchExport(container.context, missingJob)
    val missingFeedback = awaitFlowStatePumpingMain(vm.uiState) { it.actionFeedback != null }
    assertNotNull(missingFeedback.actionFeedback)
    assertTrue(missingFeedback.actionFeedback!!.contains("missing", ignoreCase = true))
  }
}
