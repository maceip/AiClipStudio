package com.clipstudio.feature.library

import app.cash.turbine.test
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.BrollAssetEntity
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.ClipProjectEntity
import com.clipstudio.core.data.db.ClipWithBeatsEntity
import com.clipstudio.core.data.db.LlmModelDao
import com.clipstudio.core.data.db.LlmModelEntity
import com.clipstudio.core.data.db.StoryBeatEntity
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private lateinit var clipDao: FakeLibraryClipDao
  private lateinit var viewModel: LibraryViewModel
  private lateinit var clipRepository: ClipRepository

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    clipDao = FakeLibraryClipDao()
    clipRepository = ClipRepository(clipDao, FakeLibraryBrollDao())
    val modelRepository = ModelRepository(FakeLibraryModelDao())
    viewModel = LibraryViewModel(clipRepository, modelRepository, StubLlmEngine(), StubCreatorCloneStore())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun freshLibraryIsEmptyAndFiltersTheUsersOwnClips() = runTest(testDispatcher) {
    viewModel.uiState.test {
      awaitItem() // initial loading state
      advanceUntilIdle()
      val fresh = expectMostRecentItem()
      assertFalse(fresh.isLoading)
      assertEquals("a new library must not contain clips the user did not make", 0, fresh.clips.size)

      StudioSeedCatalog.starterClips().forEach { clipRepository.saveClip(it.copy(id = "user-" + it.id)) }
      advanceUntilIdle()
      assertEquals(3, expectMostRecentItem().clips.size)

      viewModel.onIntent(LibraryIntent.UpdateSearch("Solar"))
      advanceUntilIdle()
      val searchFiltered = expectMostRecentItem()
      assertEquals(1, searchFiltered.filteredClips.size)
      assertTrue(searchFiltered.filteredClips.first().title.contains("Solar"))

      viewModel.onIntent(LibraryIntent.UpdateSearch(""))
      viewModel.onIntent(LibraryIntent.SelectStatusFilter(ClipStatus.VOICED))
      advanceUntilIdle()
      val statusFiltered = expectMostRecentItem()
      assertEquals(1, statusFiltered.filteredClips.size)
      assertEquals(ClipStatus.VOICED, statusFiltered.filteredClips.first().status)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun deleteClipRemovesItemFromObservedLibrary() = runTest(testDispatcher) {
    viewModel.uiState.test {
      awaitItem()
      advanceUntilIdle()
      StudioSeedCatalog.starterClips().forEach { clipRepository.saveClip(it.copy(id = "user-" + it.id)) }
      advanceUntilIdle()
      val loaded = expectMostRecentItem()
      val targetId = loaded.clips.first().id

      viewModel.onIntent(LibraryIntent.DeleteClip(targetId))
      advanceUntilIdle()

      val afterDelete = expectMostRecentItem()
      assertEquals(loaded.clips.size - 1, afterDelete.clips.size)
      assertTrue(afterDelete.clips.none { it.id == targetId })
      cancelAndIgnoreRemainingEvents()
    }
  }
}

private class StubCreatorCloneStore : CreatorCloneStore {
  override val profile: Flow<CreatorCloneProfile> = MutableStateFlow(CreatorCloneProfile())
  override suspend fun saveVoiceClone(profileId: String, displayName: String, refWavPath: String, speakerBinPath: String, transcript: String, durationMs: Long, usesNeuralEncoder: Boolean) = Unit
  override suspend fun clearVoiceClone() = Unit
  override suspend fun saveAvatarClone(profileId: String, displayName: String, portraitPngPath: String, fRefPath: String, mRefPath: String, cRefPath: String, faceDetected: Boolean) = Unit
  override suspend fun clearAvatarClone() = Unit
  override fun resolveEffectiveAvatarProfile(clipId: String?): AvatarEnrollmentProfile? = null
  override fun resolveEffectiveAvatarPortraitFile(clipId: String?): File? = null
}

private class StubLlmEngine : LlmEngine {
  override val state: StateFlow<LlmEngineState> = MutableStateFlow(LlmEngineState())
  override suspend fun loadModel(modelId: String, displayName: String, modelPath: String, backend: LlmBackend) = Result.success(Unit)
  override fun streamCompletion(prompt: String, systemInstruction: String, samplerConfig: LlmSamplerConfig): Flow<LlmTokenEvent> = emptyFlow()
  override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> = emptyFlow()
  override fun streamBeatRewrite(beat: StoryBeat, tone: RewriteTone, clipTitle: String): Flow<LlmTokenEvent> = emptyFlow()
  override fun cancelGeneration() = Unit
  override suspend fun unload() = Unit
}

private class FakeLibraryClipDao : ClipProjectDao {
  private val data = MutableStateFlow<Map<String, ClipWithBeatsEntity>>(emptyMap())
  override fun observeAllClips(): Flow<List<ClipWithBeatsEntity>> =
    data.map { it.values.sortedByDescending { item -> item.clip.updatedAtEpochMs } }
  override fun observeClipById(clipId: String): Flow<ClipWithBeatsEntity?> = data.map { it[clipId] }
  override suspend fun getClipById(clipId: String): ClipWithBeatsEntity? = data.value[clipId]
  override suspend fun countClips(): Int = data.value.size
  override suspend fun upsertClip(clip: ClipProjectEntity) {
    val beats = data.value[clip.id]?.beats.orEmpty()
    data.value = data.value + (clip.id to ClipWithBeatsEntity(clip, beats))
  }
  override suspend fun upsertBeats(beats: List<StoryBeatEntity>) {
    val clipId = beats.firstOrNull()?.clipId ?: return
    val existing = data.value[clipId] ?: return
    data.value = data.value + (clipId to existing.copy(beats = beats))
  }
  override suspend fun upsertBeat(beat: StoryBeatEntity) {
    val existing = data.value[beat.clipId] ?: return
    data.value = data.value + (beat.clipId to existing.copy(beats = existing.beats + beat))
  }
  override suspend fun deleteBeatsForClip(clipId: String) {
    val existing = data.value[clipId] ?: return
    data.value = data.value + (clipId to existing.copy(beats = emptyList()))
  }
  override suspend fun deleteClip(clipId: String) {
    data.value = data.value - clipId
  }
  override suspend fun updateBeatDuration(beatId: String, durationMs: Long) = Unit
  override suspend fun updateBeatVoiceover(beatId: String, voiceoverPath: String?) = Unit
  override suspend fun updateClipTrimRange(clipId: String, startMs: Long, endMs: Long, updatedAt: Long) {
    val existing = data.value[clipId] ?: return
    data.value = data.value + (clipId to existing.copy(clip = existing.clip.copy(trimStartMs = startMs, trimEndMs = endMs, updatedAtEpochMs = updatedAt)))
  }
  override suspend fun updateClipPlaybackSpeed(clipId: String, playbackSpeed: Float, updatedAt: Long) {
    val existing = data.value[clipId] ?: return
    data.value = data.value + (clipId to existing.copy(clip = existing.clip.copy(playbackSpeed = playbackSpeed, updatedAtEpochMs = updatedAt)))
  }
  override suspend fun updateClipAvatarStyle(clipId: String, avatarStyle: String, updatedAt: Long) {
    val existing = data.value[clipId] ?: return
    data.value = data.value + (clipId to existing.copy(clip = existing.clip.copy(avatarStyle = avatarStyle, updatedAtEpochMs = updatedAt)))
  }
  override suspend fun updateClipStatus(clipId: String, status: String, updatedAt: Long) {
    val existing = data.value[clipId] ?: return
    data.value = data.value + (clipId to existing.copy(clip = existing.clip.copy(status = status, updatedAtEpochMs = updatedAt)))
  }
}

private class FakeLibraryBrollDao : BrollAssetDao {
  private val items = MutableStateFlow<List<BrollAssetEntity>>(emptyList())
  override fun observeAllAssets(): Flow<List<BrollAssetEntity>> = items
  override suspend fun countAssets(): Int = items.value.size
  override suspend fun upsertAsset(asset: BrollAssetEntity) { items.value = items.value + asset }
  override suspend fun upsertAssets(assets: List<BrollAssetEntity>) { items.value = assets }
  override suspend fun deleteAsset(id: String) { items.value = items.value.filterNot { it.id == id } }
}

private class FakeLibraryModelDao : LlmModelDao {
  private val items = MutableStateFlow<List<LlmModelEntity>>(emptyList())
  override fun observeModels(): Flow<List<LlmModelEntity>> = items
  override suspend fun getModel(modelId: String): LlmModelEntity? = items.value.firstOrNull { it.id == modelId }
  override suspend fun countModels(): Int = items.value.size
  override suspend fun upsertModels(models: List<LlmModelEntity>) { items.value = models }
  override suspend fun upsertModel(model: LlmModelEntity) { items.value = items.value + model }
  override suspend fun setSelectedModelFlag(modelId: String) {
    items.value = items.value.map { it.copy(isSelected = it.id == modelId) }
  }
  override suspend fun countSelectedModels(): Int = items.value.count { it.isSelected }
  override suspend fun demoteOtherLoadedModels(activeModelId: String) {
    items.value = items.value.map { if (it.id != activeModelId && it.status == "LOADED") it.copy(status = "INSTALLED") else it }
  }
  override suspend fun selectModel(modelId: String) {
    if (getModel(modelId) == null) return
    setSelectedModelFlag(modelId)
  }
  override suspend fun updateDownloadState(modelId: String, status: String, downloadedBytes: Long, localPath: String?, verifiedSha256: String?) = Unit
  override suspend fun deleteModel(modelId: String) { items.value = items.value.filterNot { it.id == modelId } }
}
