package com.clipstudio.feature.spark

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.BrollAssetEntity
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.ClipProjectEntity
import com.clipstudio.core.data.db.ClipWithBeatsEntity
import com.clipstudio.core.data.db.StoryBeatEntity
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.SparkScriptParser
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SparkViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private lateinit var fakeLlmEngine: FakeLlmEngine
  private lateinit var fakeClipDao: InMemoryClipProjectDao
  private lateinit var clipRepository: ClipRepository
  private lateinit var savedStateHandle: SavedStateHandle
  private lateinit var draftStore: SparkDraftStore
  private lateinit var creatorStore: FakeCreatorCloneStore
  private lateinit var viewModel: SparkViewModel

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    fakeLlmEngine = FakeLlmEngine()
    fakeClipDao = InMemoryClipProjectDao()
    clipRepository = ClipRepository(fakeClipDao, InMemoryBrollAssetDao())
    savedStateHandle = SavedStateHandle()
    draftStore = SparkDraftStore()
    creatorStore = FakeCreatorCloneStore()
    viewModel = SparkViewModel(fakeLlmEngine, clipRepository, savedStateHandle, draftStore, creatorStore)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun manualScriptKeepsTheIdeaAndNeverReplacesAnEdit() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("How do trains run after dark?"))
    viewModel.onIntent(SparkIntent.WriteManually)
    val state = viewModel.uiState.value
    assertEquals(4, state.beats.size)
    assertEquals(state.ideaInput, state.beats.first().narration)
    assertEquals(4, state.beats.map { it.id }.distinct().size)
    val second = state.beats[1]
    viewModel.onIntent(SparkIntent.EditBeatNarration(second.id, "They store energy."))
    viewModel.onIntent(SparkIntent.WriteManually)
    assertEquals("They store energy.", viewModel.uiState.value.beats[1].narration)
  }

  private fun generate() {
    viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
  }

  @Test
  fun generateBeatsWithBlankIdeaShowsValidationError() = runTest(testDispatcher) {
    viewModel.uiState.test {
      val initial = awaitItem()
      assertEquals("", initial.ideaInput)

      viewModel.onIntent(SparkIntent.GenerateBeats)
      val errorState = awaitItem()
      assertNotNull(errorState.error)
      assertFalse(errorState.isGeneratingBeats)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun generateBeatsStreamsTokensAndParsesFourBroadcastBeats() = runTest(testDispatcher) {
    viewModel.uiState.test {
      awaitItem() // initial
      viewModel.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
      val withIdea = awaitItem()
      assertEquals("City launches solar-powered commuter ferries", withIdea.ideaInput)

      viewModel.onIntent(SparkIntent.GenerateBeats)
      val generating = awaitItem()
      assertTrue(generating.isGeneratingBeats)
      // The one operation pattern: the Generate control carries the readable verb.
      assertNotNull(generating.generateOperation)

      advanceUntilIdle()
      val finalState = expectMostRecentItem()
      assertFalse(finalState.isGeneratingBeats)
      assertNull(finalState.generateOperation)
      assertEquals(4, finalState.beats.size)
      assertEquals("Solar ferries hit harbor", finalState.beats[0].headline)
      assertEquals(finalState.beats, draftStore.state.value.beats)
      cancelAndIgnoreRemainingEvents()
    }
  }

  // ---- 007 Accept a rewrite -----------------------------------------------------------

  @Test
  fun rewriteProducesAnInertProposalUntilItIsAccepted() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    val hookBeatId = viewModel.uiState.value.beats.first().id
    val original = viewModel.uiState.value.beats.first().narration

    viewModel.onIntent(SparkIntent.RewriteBeat(hookBeatId, RewriteTone.PUNCHIER))
    advanceUntilIdle()

    // Nothing is applied yet: the script is exactly as it was.
    assertEquals(original, viewModel.uiState.value.beats.first { it.id == hookBeatId }.narration)
    val proposal = viewModel.uiState.value.rewriteProposals[hookBeatId]
    assertNotNull(proposal)
    assertEquals("Punchier hook rewrite on-device.", proposal!!.proposed)
    assertFalse(proposal.streaming)

    viewModel.onIntent(SparkIntent.AcceptRewrite(hookBeatId))
    advanceUntilIdle()

    val accepted = viewModel.uiState.value
    assertEquals("Punchier hook rewrite on-device.", accepted.beats.first { it.id == hookBeatId }.narration)
    assertTrue(accepted.rewriteProposals.isEmpty())
    // The previous version is preserved in edit history.
    assertEquals(listOf(original), accepted.narrationHistory[hookBeatId])
  }

  @Test
  fun rejectingAProposalLeavesTheProjectUnchanged() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    val beat = viewModel.uiState.value.beats.first()
    viewModel.onIntent(SparkIntent.RewriteBeat(beat.id, RewriteTone.CALMER))
    advanceUntilIdle()
    viewModel.onIntent(SparkIntent.RejectRewrite(beat.id))
    advanceUntilIdle()

    val state = viewModel.uiState.value
    assertEquals(beat.narration, state.beats.first { it.id == beat.id }.narration)
    assertTrue(state.rewriteProposals.isEmpty())
    assertTrue(state.narrationHistory.isEmpty())
  }

  @Test
  fun previousVersionRestoresTheWordingBeforeAnAcceptedRewrite() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    val beat = viewModel.uiState.value.beats.first()
    val original = beat.narration
    viewModel.onIntent(SparkIntent.RewriteBeat(beat.id, RewriteTone.SHORTER))
    advanceUntilIdle()
    viewModel.onIntent(SparkIntent.AcceptRewrite(beat.id))
    advanceUntilIdle()
    viewModel.onIntent(SparkIntent.RestorePreviousVersion(beat.id))
    advanceUntilIdle()

    assertEquals(original, viewModel.uiState.value.beats.first { it.id == beat.id }.narration)
  }

  @Test
  fun rapidMultiBeatRewriteTapsQueueAndCompleteWithoutCancellingEachOther() = runTest(testDispatcher) {
    fakeLlmEngine.tokenDelayMs = 20L
    generate()
    advanceUntilIdle()

    val beats = viewModel.uiState.value.beats
    assertEquals(4, beats.size)

    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.PUNCHIER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[1].id, RewriteTone.SHORTER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[2].id, RewriteTone.CALMER))

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertTrue(finalState.rewritingBeatIds.isEmpty())
    assertTrue(finalState.queuedRewriteBeatIds.isEmpty())
    assertEquals(3, finalState.rewriteProposals.size)
    // Still inert: nothing was applied to the script.
    assertEquals(beats.map { it.narration }, finalState.beats.map { it.narration })
  }

  @Test
  fun cancelSingleBeatRewriteDropsOnlyThatProposal() = runTest(testDispatcher) {
    fakeLlmEngine.tokenDelayMs = 50L
    generate()
    advanceUntilIdle()

    val beats = viewModel.uiState.value.beats
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.PUNCHIER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[1].id, RewriteTone.MORE_FORMAL))

    testScheduler.advanceTimeBy(60L)
    testScheduler.runCurrent()
    viewModel.onIntent(SparkIntent.CancelBeatRewrite(beats[0].id))

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertTrue(finalState.rewriteProposals[beats[0].id] == null)
    assertNotNull(finalState.rewriteProposals[beats[1].id])
    assertEquals(beats[0].narration, finalState.beats[0].narration)
  }

  @Test
  fun rapidRetapOnSameBeatSupersedesPreviousTone() = runTest(testDispatcher) {
    fakeLlmEngine.tokenDelayMs = 20L
    generate()
    advanceUntilIdle()

    val beats = viewModel.uiState.value.beats
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.PUNCHIER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[1].id, RewriteTone.SHORTER))
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.CALMER))

    val queuedState = viewModel.uiState.value
    assertTrue(beats[0].id in queuedState.queuedRewriteBeatIds)
    assertEquals(RewriteTone.CALMER, queuedState.activeRewriteTones[beats[0].id])

    advanceUntilIdle()
    val finalState = viewModel.uiState.value
    assertTrue(finalState.rewritingBeatIds.isEmpty())
    assertTrue(finalState.queuedRewriteBeatIds.isEmpty())
    assertEquals(
      "Calmer rewrite for ${beats[0].role.displayTitle}.",
      finalState.rewriteProposals[beats[0].id]?.proposed,
    )
  }

  @Test
  fun thinkingBlocksDuringBeatRewritesAreStrippedFromTheProposal() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    fakeLlmEngine.tokenDelayMs = 15L
    fakeLlmEngine.rewriteDeltaChunksProvider = { beat, tone ->
      listOf("<", "th", "ink>", "Drafting ${tone.label} angle...\n", "</think>\n", "Rewritten: ")
    }
    fakeLlmEngine.rewriteCompletedOverrideProvider = { beat, tone ->
      "<think>Drafting ${tone.label} angle...\n</think>\nRewritten: \"Clean ${tone.label.lowercase()} narration for ${beat.role.displayTitle}.\""
    }

    val beats = viewModel.uiState.value.beats
    viewModel.onIntent(SparkIntent.RewriteBeat(beats[0].id, RewriteTone.MORE_FORMAL))
    advanceUntilIdle()

    val proposal = viewModel.uiState.value.rewriteProposals[beats[0].id]
    assertNotNull(proposal)
    assertEquals("Clean more formal narration for ${beats[0].role.displayTitle}.", proposal!!.proposed)
  }

  // ---- 005 Move a beat ----------------------------------------------------------------

  @Test
  fun moveBeatReordersAndReindexesAndSurvivesProcessDeath() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    val originalFirstId = viewModel.uiState.value.beats[0].id
    val originalThirdId = viewModel.uiState.value.beats[2].id

    viewModel.onIntent(SparkIntent.MoveBeat(fromIndex = 2, toIndex = 0))
    val reordered = viewModel.uiState.value.beats
    assertEquals(originalThirdId, reordered[0].id)
    assertEquals(originalFirstId, reordered[1].id)
    assertEquals(listOf(0, 1, 2, 3), reordered.map { it.orderIndex })

    val restoredVm = SparkViewModel(fakeLlmEngine, clipRepository, savedStateHandle, SparkDraftStore())
    assertEquals("City launches solar-powered commuter ferries", restoredVm.uiState.value.ideaInput)
    assertEquals(4, restoredVm.uiState.value.beats.size)
    assertEquals(originalThirdId, restoredVm.uiState.value.beats[0].id)
  }

  @Test
  fun undoMoveRestoresThePreviousOrder() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    val before = viewModel.uiState.value.beats.map { it.id }
    viewModel.onIntent(SparkIntent.MoveBeat(0, 2))
    // The beat that was first now sits third; the others close the gap.
    assertEquals(before[0], viewModel.uiState.value.beats[2].id)
    assertEquals(listOf(before[1], before[2], before[0], before[3]), viewModel.uiState.value.beats.map { it.id })

    viewModel.onIntent(SparkIntent.UndoMove)
    assertEquals(before, viewModel.uiState.value.beats.map { it.id })
    assertTrue(viewModel.uiState.value.moveHistory.isEmpty())
  }

  // ---- 002 Speak the idea --------------------------------------------------------------

  @Test
  fun dictatedWordsAreAppendedAndNeverSubmitted() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("How can a train run on sunlight"))
    viewModel.onIntent(SparkIntent.StartDictation)
    viewModel.onIntent(SparkIntent.DictationPartial("after dark"))
    viewModel.onIntent(SparkIntent.DictationFinished("after dark?"))
    advanceUntilIdle()

    val reviewed = viewModel.uiState.value
    assertTrue(reviewed.dictation.ready)
    // The transcript is a draft; nothing was generated and the typed text is untouched.
    assertEquals("How can a train run on sunlight", reviewed.ideaInput)
    assertTrue(reviewed.beats.isEmpty())
    assertFalse(reviewed.isGeneratingBeats)

    viewModel.onIntent(SparkIntent.UseDictatedWords)
    advanceUntilIdle()

    val merged = viewModel.uiState.value
    assertEquals("How can a train run on sunlight after dark?", merged.ideaInput)
    assertTrue(merged.beats.isEmpty())
    assertFalse(merged.isGeneratingBeats)
  }

  @Test
  fun deniedMicrophoneKeepsTheTypedTextAndRestoresTheIdleRecorder() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("How can a train run on sunlight after dark?"))
    viewModel.onIntent(SparkIntent.DictationPermissionDenied)
    advanceUntilIdle()

    val state = viewModel.uiState.value
    assertEquals("How can a train run on sunlight after dark?", state.ideaInput)
    assertFalse(state.dictation.capturing)
    assertNotNull(state.dictation.unavailableReason)
  }

  @Test
  fun dictationDraftIsEditableBeforeItIsUsed() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.StartDictation)
    viewModel.onIntent(SparkIntent.DictationFinished("the train uses noon power"))
    viewModel.onIntent(SparkIntent.UpdateDictationDraft("the train draws on stored energy"))
    viewModel.onIntent(SparkIntent.UseDictatedWords)
    advanceUntilIdle()

    assertEquals("the train draws on stored energy", viewModel.uiState.value.ideaInput)
  }

  // ---- 003 Choose an opening -----------------------------------------------------------

  @Test
  fun anglesAreProposalsAndClosingThemChangesNothing() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("How can a train run on sunlight after dark?"))
    viewModel.onIntent(SparkIntent.OpenAngles)
    advanceUntilIdle()

    val open = viewModel.uiState.value
    assertTrue(open.anglesVisible)
    assertEquals(3, open.angleProposals.size)
    // Nothing is selected and the idea is untouched.
    assertEquals("How can a train run on sunlight after dark?", open.ideaInput)
    assertTrue(open.beats.isEmpty())

    viewModel.onIntent(SparkIntent.CloseAngles)
    advanceUntilIdle()
    val closed = viewModel.uiState.value
    assertFalse(closed.anglesVisible)
    assertTrue(closed.angleProposals.isEmpty())
    assertEquals("How can a train run on sunlight after dark?", closed.ideaInput)
    assertTrue(closed.beats.isEmpty())
  }

  @Test
  fun usingTheFirstAngleKeepsTheSourceIdeaAndLeadsToTheBeats() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("How can a train run on sunlight after dark?"))
    viewModel.onIntent(SparkIntent.OpenAngles)
    advanceUntilIdle()

    val proposal = viewModel.uiState.value.angleProposals.first()
    viewModel.onIntent(SparkIntent.UseAngle(0))
    advanceUntilIdle()

    val state = viewModel.uiState.value
    assertEquals(proposal, state.ideaInput)
    assertEquals("How can a train run on sunlight after dark?", state.anglesSourceIdea)
    assertEquals(4, state.beats.size)
  }

  @Test
  fun restoringTheOriginalIdeaUndoesAnAcceptedAngle() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("How can a train run on sunlight after dark?"))
    viewModel.onIntent(SparkIntent.OpenAngles)
    advanceUntilIdle()
    viewModel.onIntent(SparkIntent.UseAngle(1))
    advanceUntilIdle()

    viewModel.onIntent(SparkIntent.RestoreOriginalIdea)
    advanceUntilIdle()
    assertEquals("How can a train run on sunlight after dark?", viewModel.uiState.value.ideaInput)
  }

  // ---- 006 Make it speakable -----------------------------------------------------------

  @Test
  fun editingASentenceChangesOnlyThatSentence() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    val beat = viewModel.uiState.value.beats.first()
    val sentences = splitSentences(beat.narration)
    assertTrue(sentences.isNotEmpty())

    viewModel.onIntent(SparkIntent.BeginSentenceEdit(beat.id, 0))
    viewModel.onIntent(SparkIntent.EditSentence(beat.id, 0, "First electric hydrofoil leaves at dawn."))
    advanceUntilIdle()

    val updated = viewModel.uiState.value.beats.first { it.id == beat.id }
    assertTrue(updated.narration.startsWith("First electric hydrofoil leaves at dawn."))
    assertEquals(beat.narration.length - sentences[0].text.length, updated.narration.length - "First electric hydrofoil leaves at dawn.".length + 0)
  }

  @Test
  fun splittingASentenceNeverAddsABeat() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    val beat = viewModel.uiState.value.beats.first()
    val before = viewModel.uiState.value.beats.size
    viewModel.onIntent(SparkIntent.SplitSentenceHere(beat.id, 0, caret = null))
    advanceUntilIdle()

    val state = viewModel.uiState.value
    assertEquals(before, state.beats.size)
    assertTrue(splitSentences(state.beats.first { it.id == beat.id }.narration).size >= 2)
  }

  // ---- 008 Bring your own voice --------------------------------------------------------

  @Test
  fun makeMyClipAsksForTheCreatorOnlyWhenOneIsMissing() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    viewModel.onIntent(SparkIntent.MakeMyClip)
    advanceUntilIdle()

    val state = viewModel.uiState.value
    assertTrue(state.identityPromptVisible)
    assertFalse(state.hasSavedCreator)
  }

  @Test
  fun aReturningCreatorGoesStraightToGeneration() = runTest(testDispatcher) {
    creatorStore.profileState.value = CreatorCloneProfile(
      voiceRefWavPath = "/tmp/ref.wav",
      voiceSpeakerBinPath = "/tmp/ming_voice.bin",
      avatarFRefPath = "/tmp/f.bin",
      avatarMRefPath = "/tmp/m.bin",
    )
    val readyVm = SparkViewModel(fakeLlmEngine, clipRepository, SavedStateHandle(), SparkDraftStore(), creatorStore)
    readyVm.onIntent(SparkIntent.UpdateIdea("City launches solar-powered commuter ferries"))
    readyVm.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()
    assertEquals(4, readyVm.uiState.value.beats.size)
    assertTrue(readyVm.uiState.value.creatorReady)

    readyVm.effects.test {
      readyVm.onIntent(SparkIntent.MakeMyClip)
      advanceUntilIdle()
      assertTrue(awaitItem() is SparkEffect.NavigateToVoice)
      cancelAndIgnoreRemainingEvents()
    }
    assertFalse(readyVm.uiState.value.identityPromptVisible)
  }

  @Test
  fun setUpMyVoiceOpensTheMissingStepAndKeepsTheDraft() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    viewModel.effects.test {
      viewModel.onIntent(SparkIntent.MakeMyClip)
      viewModel.onIntent(SparkIntent.SetUpMyVoice)
      advanceUntilIdle()
      val effect = awaitItem()
      assertTrue(effect is SparkEffect.OpenCreatorSetup)
      assertEquals(viewModel.uiState.value.draftClipId, (effect as SparkEffect.OpenCreatorSetup).clipId)
      cancelAndIgnoreRemainingEvents()
    }
    // The draft survives the detour.
    assertEquals(4, viewModel.uiState.value.beats.size)
    assertTrue(draftStore.hasActiveDraft())
  }

  // ---- persistence ---------------------------------------------------------------------

  @Test
  fun saveAndRecordVoicePersistsClipAndEmitsNavigateToVoiceEffect() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("Neighborhood libraries launch AI coding labs"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    viewModel.effects.test {
      viewModel.onIntent(SparkIntent.SaveAndRecordVoice)
      advanceUntilIdle()
      val effect = awaitItem()
      assertTrue(effect is SparkEffect.NavigateToVoice)
      val clipId = (effect as SparkEffect.NavigateToVoice).clipId
      assertNotNull(clipRepository.getClip(clipId))
      assertEquals(4, clipRepository.getClip(clipId)?.beats?.size)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun stripThinkingAndMarkdownHandlesIncrementalPartialThinkAndUnopenedCloseTags() {
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<t"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<th"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<thi"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<thin"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<think"))
    assertEquals("", SparkScriptParser.stripThinkingAndMarkdown("<think>internal thoughts"))
    assertEquals("Clean output", SparkScriptParser.stripThinkingAndMarkdown("Clean output <thi"))
    assertEquals("Clean beat", SparkScriptParser.stripThinkingAndMarkdown("Model prefix thoughts\n</think>\nClean beat"))
    assertEquals("Price < 5 dollars", SparkScriptParser.stripThinkingAndMarkdown("Price < 5 dollars"))
  }

  @Test
  fun switchTopLevelRecreatedViewModelRestoresSparkDraftFromDraftStoreAndClearsOnlyOnEditorExit() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("City opens zero-emission ferry terminals"))
    viewModel.onIntent(SparkIntent.UpdateDeskTag("CLIMATE"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val originalState = viewModel.uiState.value
    assertEquals(4, originalState.beats.size)
    val beat0Id = originalState.beats.first().id
    viewModel.onIntent(SparkIntent.EditBeatHeadline(beat0Id, "Harbor Zero-Emission Hook"))

    val freshSavedState = SavedStateHandle()
    val recreatedVm = SparkViewModel(fakeLlmEngine, clipRepository, freshSavedState, draftStore)
    val restored = recreatedVm.uiState.value
    assertEquals(originalState.draftClipId, restored.draftClipId)
    assertEquals("City opens zero-emission ferry terminals", restored.ideaInput)
    assertEquals("CLIMATE", restored.deskTag)
    assertEquals("Harbor Zero-Emission Hook", restored.beats.first().headline)
    assertEquals(originalState.draftClipId, freshSavedState.get<String>(SparkViewModel.KEY_CLIP_ID))

    recreatedVm.effects.test {
      recreatedVm.onIntent(SparkIntent.SaveAndRecordVoice)
      advanceUntilIdle()
      val voiceEffect = awaitItem()
      assertTrue(voiceEffect is SparkEffect.NavigateToVoice)
      assertTrue(draftStore.hasActiveDraft())

      recreatedVm.onIntent(SparkIntent.SaveAndOpenEditor)
      advanceUntilIdle()
      val editorEffect = awaitItem()
      assertTrue(editorEffect is SparkEffect.NavigateToEditor)
      assertFalse(draftStore.hasActiveDraft())
      assertEquals("", recreatedVm.uiState.value.ideaInput)
      assertTrue(recreatedVm.uiState.value.beats.isEmpty())
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun dismissErrorClearsSparkValidationError() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.GenerateBeats)
    assertNotNull(viewModel.uiState.value.error)

    viewModel.onIntent(SparkIntent.DismissError)
    assertNull(viewModel.uiState.value.error)
  }

  @Test
  fun sparkViewModelRestoresSanitizedIdleStateIfClearedMidStreamAndSyncsRoomVoiceoversOnBack() = runTest(testDispatcher) {
    val activeGenerationStore = SparkDraftStore().apply {
      publish(
        SparkUiState(
          draftClipId = "clip-midstream",
          ideaInput = "Solar transit expands",
          clipTitle = "Solar transit expands",
          isGeneratingBeats = true,
          streamingPreview = "partial stream",
          rewritingBeatId = "beat-1",
          rewritingBeatIds = setOf("beat-1"),
          queuedRewriteBeatIds = setOf("beat-2"),
          activeRewriteTones = mapOf("beat-1" to RewriteTone.PUNCHIER),
          error = "transient error",
        ),
      )
    }

    val sanitizedVm = SparkViewModel(fakeLlmEngine, clipRepository, SavedStateHandle(), activeGenerationStore)
    assertFalse(sanitizedVm.uiState.value.isGeneratingBeats)
    assertEquals("", sanitizedVm.uiState.value.streamingPreview)
    assertNull(sanitizedVm.uiState.value.rewritingBeatId)
    assertTrue(sanitizedVm.uiState.value.rewritingBeatIds.isEmpty())
    assertTrue(sanitizedVm.uiState.value.queuedRewriteBeatIds.isEmpty())
    assertNull(sanitizedVm.uiState.value.error)

    viewModel.onIntent(SparkIntent.UpdateIdea("Harbor solar batteries online"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val clipId = viewModel.uiState.value.draftClipId
    viewModel.effects.test {
      viewModel.onIntent(SparkIntent.SaveAndRecordVoice)
      advanceUntilIdle()
      assertTrue(awaitItem() is SparkEffect.NavigateToVoice)

      val beats = viewModel.uiState.value.beats
      val expectedWavs = beats.mapIndexed { idx, beat ->
        val path = "/files/voiceovers/${clipId}_beat_$idx.wav"
        clipRepository.attachBeatVoiceover(clipId, beat.id, path)
        path
      }
      clipRepository.attachSourceVideo(clipId, "file:///tmp/harbor_broll.mp4")
      clipRepository.updateTrimRange(clipId, TrimRange(1_000L, 20_000L))
      clipRepository.toggleOverlay(clipId, "overlay-stat-callout")
      advanceUntilIdle()

      assertEquals(expectedWavs, viewModel.uiState.value.beats.map { it.voiceoverPath })

      viewModel.onIntent(SparkIntent.MoveBeat(0, 2))
      viewModel.onIntent(SparkIntent.EditBeatHeadline(beats[1].id, "Edited Context Beat"))
      viewModel.onIntent(SparkIntent.SaveAndOpenEditor)
      advanceUntilIdle()
      assertTrue(awaitItem() is SparkEffect.NavigateToEditor)

      val persisted = clipRepository.getClip(clipId)!!
      assertEquals(ClipStatus.READY, persisted.status)
      assertEquals("file:///tmp/harbor_broll.mp4", persisted.sourceVideoUri)
      assertEquals(TrimRange(1_000L, 20_000L), persisted.trimRange)
      assertTrue("overlay-stat-callout" in persisted.attachedOverlayIds)
      assertEquals(expectedWavs[1], persisted.beats[0].voiceoverPath)
      assertEquals("Edited Context Beat", persisted.beats[0].headline)
      assertEquals(expectedWavs[2], persisted.beats[1].voiceoverPath)
      assertEquals(expectedWavs[0], persisted.beats[2].voiceoverPath)
      assertEquals(expectedWavs[3], persisted.beats[3].voiceoverPath)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun sparkPreviewViewModelPersistsDraftAndEmitsNavigateToVoiceEffect() = runTest(testDispatcher) {
    viewModel.onIntent(SparkIntent.UpdateIdea("City libraries launch solar microgrids"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    advanceUntilIdle()

    val previewVm = SparkPreviewViewModel(draftStore, clipRepository)
    previewVm.effects.test {
      previewVm.persistDraftAndContinueToVoice()
      advanceUntilIdle()

      val effect = awaitItem()
      assertTrue(effect is SparkEffect.NavigateToVoice)
      val clipId = (effect as SparkEffect.NavigateToVoice).clipId
      assertEquals(viewModel.uiState.value.draftClipId, clipId)
      val persisted = clipRepository.getClip(clipId)
      assertNotNull(persisted)
      assertEquals(4, persisted!!.beats.size)
      cancelAndIgnoreRemainingEvents()
    }
  }

  // ---- 076 Make the next clip ----------------------------------------------------------

  @Test
  fun theNextClipStartsASecondProjectWithTheSavedCreatorAndNoPreviousWords() = runTest(testDispatcher) {
    fakeLlmEngine.setState(LlmEngineState(isReady = true))
    creatorStore.profileState.value = CreatorCloneProfile(
      voiceRefWavPath = "/tmp/ref.wav",
      voiceSpeakerBinPath = "/tmp/ming_voice.bin",
      avatarFRefPath = "/tmp/f.bin",
      avatarMRefPath = "/tmp/m.bin",
    )
    advanceUntilIdle()

    generate()
    advanceUntilIdle()
    val previous = viewModel.uiState.value
    assertEquals(4, previous.beats.size)

    // The second script is a different one, so the two projects can be told apart.
    fakeLlmEngine.sparkDeltaChunks = listOf("HOOK | Heat pumps | A heat pump moves heat. | House cutaway")
    fakeLlmEngine.sparkCompletedOverride = """
      HOOK | Heat pumps | A heat pump moves heat instead of making it. | House cutaway
      CONTEXT | One compressor | Every room shares one machine. | Compressor close-up
      PROOF | Warm all winter | The house stays warm all winter. | Thermostat
      TAKEAWAY | One machine | One machine, four rooms. | Anchor wrap
    """.trimIndent()

    viewModel.onIntent(SparkIntent.OpenNextClip)
    viewModel.onIntent(SparkIntent.UpdateNextClipIdea("How a heat pump heats a whole house"))
    viewModel.onIntent(SparkIntent.StartNextProject)
    advanceUntilIdle()

    val next = viewModel.uiState.value
    assertFalse(next.draftClipId == previous.draftClipId)
    assertEquals("How a heat pump heats a whole house", next.ideaInput)
    // The saved creator comes with the second project; no enrollment happens again.
    assertEquals(CreatorCloneProfile.DEFAULT_PROFILE_ID, next.creatorId)
    assertEquals(4, next.beats.size)
    assertTrue(next.beats.none { it.narration == previous.beats.first().narration })
    assertTrue(next.beats.all { it.clipId == next.draftClipId })
  }

  @Test
  fun aMissingCreatorOpensOnlyThatRepairAndTheReturnComesBackToThisProject() = runTest(testDispatcher) {
    fakeLlmEngine.setState(LlmEngineState(isReady = true))
    advanceUntilIdle()

    viewModel.onIntent(SparkIntent.OpenNextClip)
    viewModel.onIntent(SparkIntent.UpdateNextClipIdea("What changed in the harbour"))
    val projectBefore = viewModel.uiState.value.draftClipId

    viewModel.entryEffects.test {
      viewModel.onIntent(SparkIntent.StartNextProject)
      advanceUntilIdle()

      val effect = awaitItem()
      assertTrue(effect is SparkEntryEffect.OpenRepair)
      val repairEffect = effect as SparkEntryEffect.OpenRepair
      assertEquals(SparkEntryDependency.CREATOR_VOICE, repairEffect.repair.dependency)
      assertEquals(SparkRepairRoute.CREATOR_SETUP, repairEffect.repair.route)
      assertEquals(projectBefore, repairEffect.projectId)
      // The named return of the detour is part of the request.
      assertTrue(repairEffect.repair.returnLabel.isNotBlank())
      cancelAndIgnoreRemainingEvents()
    }

    // The project was not replaced: the repair opens first and comes back here.
    assertEquals(projectBefore, viewModel.uiState.value.draftClipId)
    assertEquals(SparkEntryDependency.CREATOR_VOICE, viewModel.uiState.value.nextClipRepair?.dependency)
  }

  @Test
  fun continuingADraftFromTheNextClipNeverResetsTheScript() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()
    val before = viewModel.uiState.value

    viewModel.onIntent(SparkIntent.OpenNextClip)
    viewModel.onIntent(SparkIntent.ContinueDraft)

    val after = viewModel.uiState.value
    assertFalse(after.nextClipVisible)
    assertEquals(before.ideaInput, after.ideaInput)
    assertEquals(before.beats, after.beats)
    assertTrue(draftStore.hasActiveDraft())
  }

  // ---- 080 Start from an Android request -------------------------------------------------

  @Test
  fun theAppFunctionEntryOpensThatExactProjectAndNeverStartsRecordingExportOrSharing() = runTest(testDispatcher) {
    val clip = ClipProject(
      id = "clip_external",
      title = "Harbor ferries go electric",
      ideaPrompt = "Harbor ferries go electric",
      deskTag = "CLIMATE",
      status = ClipStatus.SCRIPTED,
      beats = listOf(
        StoryBeat(
          id = "external-beat-1",
          clipId = "clip_external",
          orderIndex = 0,
          role = BeatRole.HOOK,
          headline = "Electric harbour",
          narration = "The first electric ferry leaves at dawn.",
          visualCue = "Harbour drone",
        ),
      ),
    )
    clipRepository.saveClip(clip)

    viewModel.onIntent(SparkIntent.OpenAppFunctionEntry("clip_external"))
    advanceUntilIdle()

    val entry = viewModel.uiState.value.appFunctionEntry
    assertNotNull(entry)
    assertEquals("clip_external", entry!!.clipId)
    assertEquals("Harbor ferries go electric", entry.title)
    assertEquals(1, entry.beats.size)
    assertTrue(entry.isScriptOnly)

    // The project is a script: nothing was recorded, exported or shared.
    val persisted = clipRepository.getClip("clip_external")
    assertNotNull(persisted)
    assertNull(persisted!!.voiceoverPath)
    assertTrue(persisted.beats.all { it.voiceoverPath.isNullOrBlank() })
    assertEquals(ClipStatus.SCRIPTED, persisted.status)

    viewModel.entryEffects.test {
      viewModel.onIntent(SparkIntent.ReviewAppFunctionDraft)
      advanceUntilIdle()

      val effect = awaitItem()
      assertTrue(effect is SparkEntryEffect.OpenAppFunctionProject)
      assertEquals("clip_external", (effect as SparkEntryEffect.OpenAppFunctionProject).clipId)
      cancelAndIgnoreRemainingEvents()
    }
  }

  // ---- the draft survives leaving the tab --------------------------------------------------

  @Test
  fun leavingAndReturningToTheSparkTabKeepsTheDraftTheSelectionAndTheScroll() = runTest(testDispatcher) {
    generate()
    advanceUntilIdle()

    val beatId = viewModel.uiState.value.beats.first().id
    viewModel.onIntent(SparkIntent.BeginSentenceEdit(beatId, 0))
    viewModel.onIntent(SparkIntent.UpdateScrollOffset(420))

    val before = viewModel.uiState.value
    assertEquals(beatId, before.sentenceEdit?.beatId)
    assertEquals(420, before.scrollOffsetPx)

    // A new Spark view model is what a tab switch or a re-entry creates.
    val recreated = SparkViewModel(fakeLlmEngine, clipRepository, SavedStateHandle(), draftStore, creatorStore)
    advanceUntilIdle()

    val restored = recreated.uiState.value
    assertEquals(before.ideaInput, restored.ideaInput)
    assertEquals(before.beats, restored.beats)
    assertEquals(beatId, restored.sentenceEdit?.beatId)
    assertEquals(420, restored.scrollOffsetPx)
    assertTrue(draftStore.hasActiveDraft())
  }
}

private class FakeCreatorCloneStore : CreatorCloneStore {
  val profileState = MutableStateFlow(CreatorCloneProfile())

  override val profile: Flow<CreatorCloneProfile> = profileState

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

  override fun resolveEffectiveAvatarProfile(clipId: String?): AvatarEnrollmentProfile? = null

  override fun resolveEffectiveAvatarPortraitFile(clipId: String?): File? = null
}

private class FakeLlmEngine : LlmEngine {
  private val mutableState = MutableStateFlow(LlmEngineState())
  override val state: StateFlow<LlmEngineState> = mutableState

  /** The test sets the engine state through this, because [state] is a read-only flow. */
  fun setState(next: LlmEngineState) {
    mutableState.value = next
  }
  var cancelled = false
  var tokenDelayMs: Long = 0L
  val rewriteCalls = mutableListOf<Pair<String, RewriteTone>>()
  var sparkDeltaChunks: List<String>? = null
  var sparkCompletedOverride: String? = null
  var rewriteDeltaChunksProvider: ((StoryBeat, RewriteTone) -> List<String>)? = null
  var rewriteCompletedOverrideProvider: ((StoryBeat, RewriteTone) -> String)? = null

  override suspend fun loadModel(
    modelId: String,
    displayName: String,
    modelPath: String,
    backend: LlmBackend,
  ): Result<Unit> = Result.success(Unit)

  override fun streamCompletion(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig,
  ): Flow<LlmTokenEvent> = flow {
    emit(
      LlmTokenEvent.Completed(
        "This train runs on sunshine after dark.\nWhere does solar power go at noon?\nWhat powers your evening commute?",
        12,
        LlmEngineMode.LITERT_ON_DEVICE,
      ),
    )
  }

  override fun streamSparkBeats(idea: String): Flow<LlmTokenEvent> = flow {
    val customChunks = sparkDeltaChunks
    if (customChunks != null) {
      for (chunk in customChunks) {
        if (tokenDelayMs > 0L) {
          kotlinx.coroutines.delay(tokenDelayMs)
        }
        emit(LlmTokenEvent.Delta(chunk))
      }
      val completedText = sparkCompletedOverride ?: customChunks.joinToString("")
      emit(LlmTokenEvent.Completed(completedText, customChunks.size, LlmEngineMode.LITERT_ON_DEVICE))
      return@flow
    }

    val full = """
      HOOK | Solar ferries hit harbor | First electric hydrofoil departs at dawn. | Harbor drone shot
      CONTEXT | Battery docks installed | Three terminals upgraded over winter. | Dock B-roll
      PROOF | 60% faster crossing | Commuters save twenty minutes each way. | Stat card
      TAKEAWAY | Five more boats next year | Full fleet goes zero-emission in 2027. | Anchor wrap
    """.trimIndent()
    emit(LlmTokenEvent.Delta("HOOK | Solar ferries hit harbor"))
    emit(LlmTokenEvent.Completed(full, 42, LlmEngineMode.LITERT_ON_DEVICE))
  }

  override fun streamBeatRewrite(
    beat: StoryBeat,
    tone: RewriteTone,
    clipTitle: String,
  ): Flow<LlmTokenEvent> = flow {
    rewriteCalls += beat.id to tone
    val customProvider = rewriteDeltaChunksProvider
    if (customProvider != null) {
      val chunks = customProvider(beat, tone)
      for (chunk in chunks) {
        if (tokenDelayMs > 0L) {
          kotlinx.coroutines.delay(tokenDelayMs)
        }
        emit(LlmTokenEvent.Delta(chunk))
      }
      val finalText = rewriteCompletedOverrideProvider?.invoke(beat, tone) ?: chunks.joinToString("")
      emit(LlmTokenEvent.Completed(finalText, chunks.size, LlmEngineMode.LITERT_ON_DEVICE))
      return@flow
    }

    if (tokenDelayMs > 0L) {
      kotlinx.coroutines.delay(tokenDelayMs)
    }
    emit(LlmTokenEvent.Delta("${tone.label} "))
    if (tokenDelayMs > 0L) {
      kotlinx.coroutines.delay(tokenDelayMs)
    }
    val finalText = if (tone == RewriteTone.PUNCHIER && tokenDelayMs == 0L) {
      "Punchier hook rewrite on-device."
    } else {
      "${tone.label} rewrite for ${beat.role.displayTitle}."
    }
    emit(LlmTokenEvent.Completed(finalText, 18, LlmEngineMode.LITERT_ON_DEVICE))
  }

  override fun cancelGeneration() {
    cancelled = true
  }

  override suspend fun unload() = Unit
}

private class InMemoryClipProjectDao : ClipProjectDao {
  private val clips = MutableStateFlow<Map<String, ClipWithBeatsEntity>>(emptyMap())

  override fun observeAllClips(): Flow<List<ClipWithBeatsEntity>> =
    clips.map { it.values.sortedByDescending { item -> item.clip.updatedAtEpochMs } }

  override fun observeClipById(clipId: String): Flow<ClipWithBeatsEntity?> =
    clips.map { it[clipId] }

  override suspend fun getClipById(clipId: String): ClipWithBeatsEntity? = clips.value[clipId]

  override suspend fun countClips(): Int = clips.value.size

  override suspend fun upsertClip(clip: ClipProjectEntity) {
    val existingBeats = clips.value[clip.id]?.beats.orEmpty()
    clips.value = clips.value + (clip.id to ClipWithBeatsEntity(clip, existingBeats))
  }

  override suspend fun upsertBeats(beats: List<StoryBeatEntity>) {
    val clipId = beats.firstOrNull()?.clipId ?: return
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(beats = beats))
  }

  override suspend fun upsertBeat(beat: StoryBeatEntity) {
    val existing = clips.value[beat.clipId] ?: return
    val next = existing.beats.filterNot { it.id == beat.id } + beat
    clips.value = clips.value + (beat.clipId to existing.copy(beats = next))
  }

  override suspend fun deleteBeatsForClip(clipId: String) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(beats = emptyList()))
  }

  override suspend fun deleteClip(clipId: String) {
    clips.value = clips.value - clipId
  }

  override suspend fun updateBeatDuration(beatId: String, durationMs: Long) = Unit
  override suspend fun updateBeatVoiceover(beatId: String, voiceoverPath: String?) {
    clips.value = clips.value.mapValues { (_, entry) ->
      entry.copy(
        beats = entry.beats.map { b -> if (b.id == beatId) b.copy(voiceoverPath = voiceoverPath) else b },
      )
    }
  }

  override suspend fun updateClipTrimRange(clipId: String, startMs: Long, endMs: Long, updatedAt: Long) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(clip = existing.clip.copy(trimStartMs = startMs, trimEndMs = endMs, updatedAtEpochMs = updatedAt)))
  }

  override suspend fun updateClipPlaybackSpeed(clipId: String, playbackSpeed: Float, updatedAt: Long) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(clip = existing.clip.copy(playbackSpeed = playbackSpeed, updatedAtEpochMs = updatedAt)))
  }

  override suspend fun updateClipAvatarStyle(clipId: String, avatarStyle: String, updatedAt: Long) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(clip = existing.clip.copy(avatarStyle = avatarStyle, updatedAtEpochMs = updatedAt)))
  }

  override suspend fun updateClipStatus(clipId: String, status: String, updatedAt: Long) {
    val existing = clips.value[clipId] ?: return
    clips.value = clips.value + (clipId to existing.copy(clip = existing.clip.copy(status = status, updatedAtEpochMs = updatedAt)))
  }
}

private class InMemoryBrollAssetDao : BrollAssetDao {
  private val items = MutableStateFlow<List<BrollAssetEntity>>(emptyList())
  override fun observeAllAssets(): Flow<List<BrollAssetEntity>> = items
  override suspend fun countAssets(): Int = items.value.size
  override suspend fun upsertAsset(asset: BrollAssetEntity) {
    items.value = items.value.filterNot { it.id == asset.id } + asset
  }
  override suspend fun upsertAssets(assets: List<BrollAssetEntity>) {
    items.value = assets
  }
  override suspend fun deleteAsset(id: String) {
    items.value = items.value.filterNot { it.id == id }
  }
}
