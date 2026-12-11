package com.clipstudio.core.data.db

import androidx.room3.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.clipstudio.core.data.di.DataModule
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import com.clipstudio.core.model.TrimRange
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
  private lateinit var clipRepository: ClipRepository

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
    clipRepository = ClipRepository(clipDao, brollDao)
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
      playbackSpeed = 1.5f,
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
    assertEquals(1.5f, stored.toDomain().playbackSpeed, 0.01f)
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

  @Test
  fun clipRepositoryPartialUpdatesPreserveAllFourBeatsAndVoiceoversInRealRoom() = runTest {
    val starter = StudioSeedCatalog.starterClips()[1].copy(
      id = "clip-p0-upsert",
      status = ClipStatus.SCRIPTED,
      beats = StudioSeedCatalog.starterClips()[1].beats.mapIndexed { idx, beat ->
        beat.copy(id = "beat-p0-$idx", clipId = "clip-p0-upsert")
      },
    )
    clipRepository.saveClip(starter)

    val wav0 = "/data/user/0/com.clipstudio/files/voiceovers/beat_0.wav"
    val wav1 = "/data/user/0/com.clipstudio/files/voiceovers/beat_1.wav"

    clipRepository.attachBeatVoiceover(starter.id, "beat-p0-0", wav0)
    assertEquals(4, clipRepository.getClip(starter.id)!!.beats.size)

    clipRepository.attachBeatVoiceover(starter.id, "beat-p0-1", wav1)
    assertEquals(4, clipRepository.getClip(starter.id)!!.beats.size)

    clipRepository.updateTrimRange(starter.id, TrimRange(startMs = 500L, endMs = 20_000L))
    var current = clipRepository.getClip(starter.id)!!
    assertEquals(4, current.beats.size)
    assertEquals(500L, current.trimRange.startMs)
    assertEquals(20_000L, current.trimRange.endMs)

    clipRepository.attachSourceVideo(starter.id, "file:///tmp/broll.mp4")
    current = clipRepository.getClip(starter.id)!!
    assertEquals(4, current.beats.size)
    assertEquals("file:///tmp/broll.mp4", current.sourceVideoUri)
    assertEquals(ClipStatus.READY, current.status)

    clipRepository.toggleOverlay(starter.id, "overlay-stat-callout")
    current = clipRepository.getClip(starter.id)!!
    assertEquals(4, current.beats.size)
    assertTrue("overlay-stat-callout" in current.attachedOverlayIds)

    clipRepository.attachVoiceover(starter.id, "/tmp/master_voice.wav")
    current = clipRepository.getClip(starter.id)!!
    assertEquals(4, current.beats.size)
    assertEquals("/tmp/master_voice.wav", current.voiceoverPath)

    clipRepository.updateBeat(current.beats[2].copy(headline = "Updated Proof Headline"))
    current = clipRepository.getClip(starter.id)!!
    assertEquals(4, current.beats.size)
    assertEquals("Updated Proof Headline", current.beats[2].headline)

    clipRepository.updateAvatarStyle(starter.id, AvatarStyle.FIELD_REPORTER)
    current = clipRepository.getClip(starter.id)!!
    assertEquals(4, current.beats.size)
    assertEquals(AvatarStyle.FIELD_REPORTER, current.avatarStyle)

    clipRepository.updatePlaybackSpeed(starter.id, 1.5f)
    current = clipRepository.getClip(starter.id)!!
    assertEquals(4, current.beats.size)
    assertEquals(1.5f, current.playbackSpeed, 0.01f)

    clipRepository.markClipRendered(starter.id)
    current = clipRepository.getClip(starter.id)!!
    assertEquals(4, current.beats.size)
    assertEquals(ClipStatus.RENDERED, current.status)
    assertEquals(wav0, current.beats[0].voiceoverPath)
    assertEquals(wav1, current.beats[1].voiceoverPath)

    // Detaching B-roll source video clears URI cleanly without losing beats or WAVs
    clipRepository.attachSourceVideo(starter.id, null)
    current = clipRepository.getClip(starter.id)!!
    assertNull(current.sourceVideoUri)
    assertEquals(4, current.beats.size)
    assertEquals(wav0, current.beats[0].voiceoverPath)
  }

  @Test
  fun updateClipScriptPreservingMediaRetainsWavsTrimOverlaysAndStatusAcrossEditsAndReorders() = runTest {
    val base = StudioSeedCatalog.starterClips().first().copy(
      id = "clip-spark-sync",
      status = ClipStatus.SCRIPTED,
      attachedOverlayIds = listOf("overlay-lower-third-breaking"),
      playbackSpeed = 1.25f,
      avatarStyle = AvatarStyle.MINIMAL_BRIEF,
      avatarProfileId = "creator_default",
      beats = StudioSeedCatalog.starterClips().first().beats.mapIndexed { idx, beat ->
        beat.copy(id = "beat-sync-$idx", clipId = "clip-spark-sync")
      },
    )
    clipRepository.saveClip(base)

    val wav0 = "/files/voiceovers/sync_0.wav"
    val wav2 = "/files/voiceovers/sync_2.wav"
    clipRepository.attachBeatVoiceover(base.id, "beat-sync-0", wav0)
    clipRepository.attachBeatVoiceover(base.id, "beat-sync-2", wav2)
    clipRepository.updateTrimRange(base.id, TrimRange(startMs = 1_200L, endMs = 19_500L))
    clipRepository.toggleOverlay(base.id, "overlay-stat-callout")
    clipRepository.attachSourceVideo(base.id, "file:///tmp/attached_broll.mp4")

    // Simulate Spark reordering beat 2 before beat 0 with edited script and null voiceoverPaths
    val reorderedIncoming = listOf(
      base.beats[2].copy(headline = "Edited Proof First", narration = "Edited proof narration", voiceoverPath = null),
      base.beats[1].copy(voiceoverPath = null),
      base.beats[0].copy(headline = "Moved Hook Third", voiceoverPath = null),
      base.beats[3].copy(voiceoverPath = null),
    )

    val merged = clipRepository.updateClipScriptPreservingMedia(
      clipId = base.id,
      title = "Updated Solar Title",
      ideaPrompt = base.ideaPrompt,
      deskTag = "TECH BRIEF",
      beats = reorderedIncoming,
    )

    assertEquals("Updated Solar Title", merged.title)
    assertEquals("TECH BRIEF", merged.deskTag)
    assertEquals(ClipStatus.READY, merged.status)
    assertEquals("file:///tmp/attached_broll.mp4", merged.sourceVideoUri)
    assertEquals(TrimRange(startMs = 1_200L, endMs = 19_500L), merged.trimRange)
    assertEquals(listOf("overlay-lower-third-breaking", "overlay-stat-callout"), merged.attachedOverlayIds)
    assertEquals(AvatarStyle.MINIMAL_BRIEF, merged.avatarStyle)
    assertEquals(1.25f, merged.playbackSpeed, 0.01f)
    assertEquals("creator_default", merged.avatarProfileId)

    // Beat WAVs follow each beat's ID across reorder!
    assertEquals("beat-sync-2", merged.beats[0].id)
    assertEquals(wav2, merged.beats[0].voiceoverPath)
    assertEquals("beat-sync-0", merged.beats[2].id)
    assertEquals(wav0, merged.beats[2].voiceoverPath)
    assertEquals(listOf(0, 1, 2, 3), merged.beats.map { it.orderIndex })

    // Re-read from Room to verify persistence
    val persisted = clipRepository.getClip(base.id)!!
    assertEquals(wav2, persisted.beats[0].voiceoverPath)
    assertEquals(wav0, persisted.beats[2].voiceoverPath)
    assertEquals(ClipStatus.READY, persisted.status)
  }

  @Test
  fun dataModuleProvidesDatabaseUnderRobolectricWithoutUnsatisfiedLinkError() = runTest {
    val db = DataModule.provideClipStudioDatabase(ApplicationProvider.getApplicationContext())
    try {
      val repo = ClipRepository(db.clipProjectDao(), db.brollAssetDao())
      repo.ensureSeeded()
      assertEquals(3, db.clipProjectDao().countClips())
      assertEquals(4, db.brollAssetDao().countAssets())
    } finally {
      db.close()
    }
  }
}
