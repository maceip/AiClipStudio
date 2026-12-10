package com.clipstudio.core.data.db

import androidx.room3.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClipStudioDaoTest {

  private lateinit var database: ClipStudioDatabase
  private lateinit var clipDao: ClipProjectDao
  private lateinit var modelDao: LlmModelDao
  private lateinit var renderDao: RenderJobDao
  private lateinit var brollDao: BrollAssetDao

  @Before
  fun setUp() {
    database = Room.inMemoryDatabaseBuilder<ClipStudioDatabase>(
      context = ApplicationProvider.getApplicationContext(),
    )
      .allowMainThreadQueries()
      .build()
    clipDao = database.clipProjectDao()
    modelDao = database.llmModelDao()
    renderDao = database.renderJobDao()
    brollDao = database.brollAssetDao()
  }

  @After
  fun tearDown() {
    database.close()
  }

  @Test
  fun clipProjectDaoUpsertsObservesAndCascadesBeatDelete() = runTest {
    val starter = StudioSeedCatalog.starterClips().first()

    clipDao.observeAllClips().test {
      assertEquals(0, awaitItem().size)

      clipDao.upsertClipWithBeats(starter.toEntity(), starter.beats.map { it.toEntity() })
      val loaded = awaitItem()
      assertEquals(1, loaded.size)
      assertEquals(starter.id, loaded.first().clip.id)
      assertEquals(4, loaded.first().beats.size)

      clipDao.deleteClip(starter.id)
      assertEquals(0, awaitItem().size)
      assertNull(clipDao.getClipById(starter.id))
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun llmModelDaoUpdatesResumableProgressSha256AndSelection() = runTest {
    val models = StudioSeedCatalog.defaultModels()
    modelDao.upsertModels(models.map { it.toEntity() })

    assertEquals(models.size, modelDao.countModels())
    val secondId = models[1].id
    modelDao.selectModel(secondId)
    modelDao.updateDownloadState(
      modelId = secondId,
      status = LlmModelStatus.INSTALLED.name,
      downloadedBytes = 123456L,
      localPath = "/data/user/0/com.clipstudio/files/models/gemma.litertlm",
      verifiedSha256 = "abcdef0123456789",
    )

    val fetched = modelDao.getModel(secondId)
    assertNotNull(fetched)
    assertTrue(fetched!!.isSelected)
    assertEquals(LlmModelStatus.INSTALLED.name, fetched.status)
    assertEquals("abcdef0123456789", fetched.verifiedSha256)
  }

  @Test
  fun renderJobDaoTracksMedia3ForegroundProgressAndOutputPath() = runTest {
    val job = RenderJob(
      id = "job-1",
      clipId = "clip-metro-solar",
      clipTitle = "City Rail Shifts to 100% Solar Storage",
      workRequestId = "uuid-123",
      status = RenderStatus.QUEUED,
      progressPercent = 0,
    )
    renderDao.upsertJob(job.toEntity())
    renderDao.updateJobState(
      jobId = job.id,
      status = RenderStatus.COMPLETED.name,
      progress = 100,
      outputPath = "/exports/clip.mp4",
      errorMessage = null,
    )

    val stored = renderDao.getRenderJob(job.id)
    assertNotNull(stored)
    assertEquals(RenderStatus.COMPLETED.name, stored!!.status)
    assertEquals(100, stored.progressPercent)
    assertEquals("/exports/clip.mp4", stored.outputPath)
  }

  @Test
  fun brollAssetDaoSeedsAndDeletesAssets() = runTest {
    val assets = StudioSeedCatalog.defaultBrollAssets()
    brollDao.upsertAssets(assets.map { it.toEntity() })
    assertEquals(assets.size, brollDao.countAssets())

    brollDao.deleteAsset(assets.first().id)
    assertEquals(assets.size - 1, brollDao.countAssets())
  }

  @Test
  fun clipProjectDaoLinksPerBeatVoiceoverAudioFile() = runTest {
    val starter = StudioSeedCatalog.starterClips().first()
    clipDao.upsertClipWithBeats(starter.toEntity(), starter.beats.map { it.toEntity() })
    val beatId = starter.beats[1].id
    val wavPath = "/data/user/0/com.clipstudio/files/voiceovers/${starter.id}_${beatId}.wav"

    clipDao.updateBeatVoiceover(beatId, wavPath)
    val loaded = clipDao.getClipById(starter.id)
    assertNotNull(loaded)
    val domain = loaded!!.toDomain()
    assertEquals(wavPath, domain.beats[1].voiceoverPath)
    assertEquals(1, domain.voicedBeatCount)
  }
}
