package com.clipstudio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.data.di.DataModule
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.ModelDownloadManager
import com.clipstudio.core.ml.llm.ModelDownloadWorker
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.ModelDownloadState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Live, on-device check of the real WorkManager download path against Hugging Face:
 * download → cancel mid-flight → resume via HTTP Range → SHA-256 verify → INSTALLED.
 */
@RunWith(AndroidJUnit4::class)
class ModelDownloadResumeLiveTest {

  @Test
  fun cancelThenResumeProducesVerifiedInstalledModel() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val db = DataModule.provideClipStudioDatabase(context)
    val repository = ModelRepository(db.llmModelDao())
    val manager = ModelDownloadManager(context, repository, ModelHarnessRegistry(context))
    val workManager = WorkManager.getInstance(context)
    val workName = ModelDownloadWorker.uniqueWorkName(MODEL_ID)

    repository.ensureSeeded()
    val spec = StudioSeedCatalog.defaultModels().first { it.id == MODEL_ID }
    val modelsDir = File(context.filesDir, "models")
    val target = File(modelsDir, spec.fileName)
    val part = File(modelsDir, "${spec.fileName}.part")

    suspend fun workState(): WorkInfo.State? =
      workManager.getWorkInfosForUniqueWorkFlow(workName).first().firstOrNull()?.state

    // Clean slate
    manager.cancelDownload(MODEL_ID)
    withTimeout(30_000) { while (workState()?.isFinished == false) delay(200) }
    target.delete()
    part.delete()
    repository.updateModelDownload(MODEL_ID, LlmModelStatus.NOT_DOWNLOADED, 0L, null, null)

    try {
      // 1. Start and let real bytes arrive
      manager.enqueueResumableDownload(spec)
      withTimeout(180_000) {
        while ((repository.getModel(MODEL_ID)?.downloadedBytes ?: 0L) < MIN_BYTES_BEFORE_CANCEL) delay(250)
      }
      assertEquals(LlmModelStatus.DOWNLOADING, repository.getModel(MODEL_ID)?.status)

      // 2. Cancel: the row must leave DOWNLOADING and the .part must survive
      manager.cancelDownload(MODEL_ID)
      withTimeout(30_000) {
        while (workState() != WorkInfo.State.CANCELLED ||
          repository.getModel(MODEL_ID)?.status != LlmModelStatus.NOT_DOWNLOADED
        ) {
          delay(200)
        }
      }
      delay(1_500)
      val partBytes = part.length()
      assertTrue("Expected a retained .part file, got $partBytes bytes", partBytes >= MIN_BYTES_BEFORE_CANCEL)
      assertTrue("Cancelled download must not be complete", partBytes < spec.sizeBytes)
      assertFalse(target.exists())
      val cancelled = repository.getModel(MODEL_ID)!!
      assertEquals(LlmModelStatus.NOT_DOWNLOADED, cancelled.status)
      assertEquals(partBytes, cancelled.downloadedBytes)

      // 3. Resume and run to completion
      var resumedFrom = 0L
      val completed = withTimeout(900_000) {
        manager.enqueueResumableDownload(spec).first { state ->
          if (state is ModelDownloadState.Progress && state.resumedFromBytes > resumedFrom) {
            resumedFrom = state.resumedFromBytes
          }
          if (state is ModelDownloadState.Error) error("Download failed: ${state.message}")
          state is ModelDownloadState.Completed
        } as ModelDownloadState.Completed
      }

      assertEquals("Resume must continue from the retained .part", partBytes, resumedFrom)
      assertEquals(spec.expectedSha256, completed.sha256)
      assertEquals(target.absolutePath, completed.localPath)
      assertEquals(spec.sizeBytes, target.length())
      assertFalse(part.exists())

      val installed = repository.getModel(MODEL_ID)!!
      assertEquals(LlmModelStatus.INSTALLED, installed.status)
      assertEquals(spec.sizeBytes, installed.downloadedBytes)
      assertEquals(target.absolutePath, installed.localPath)
      assertEquals(spec.expectedSha256, installed.verifiedSha256)
    } finally {
      db.close()
    }
  }

  private companion object {
    const val MODEL_ID = "qwen3-0.6b-wi4b32-litertlm"
    const val MIN_BYTES_BEFORE_CANCEL = 16L * 1024L * 1024L
  }
}
