package com.clipstudio

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.e2e.E2eFixtures
import com.clipstudio.e2e.E2eStudioContainer
import com.clipstudio.e2e.E2eThemedSurface
import com.clipstudio.e2e.scrollUntilNodeExists
import com.clipstudio.feature.editor.SpeechEditingHost
import com.clipstudio.feature.editor.SpeechEditingStep
import com.clipstudio.feature.editor.SpeechFlowViewModel
import com.clipstudio.feature.editor.TakeStatus
import com.clipstudio.feature.editor.VoiceRecordScreen
import com.clipstudio.feature.editor.VoiceRecordViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class BeatEditingUiFlowTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var container: E2eStudioContainer

  @Before
  fun setUp() {
    container = E2eStudioContainer()
  }

  @Test
  fun voiceBoothInlineEditPersistsBeatAndClearsStaleWavOnlyOnEditedBeat() {
    val wav0 = File(container.context.filesDir, "tts/beat0.wav").apply {
      parentFile?.mkdirs()
      writeBytes(ByteArray(128) { 1 })
    }
    val wav1 = File(container.context.filesDir, "tts/beat1.wav").apply {
      parentFile?.mkdirs()
      writeBytes(ByteArray(128) { 2 })
    }
    val starter = StudioSeedCatalog.starterClips().first()
    val seeded = starter.copy(
      id = "clip-voice-edit-test",
      beats = starter.beats.mapIndexed { idx, beat ->
        when (idx) {
          0 -> beat.copy(clipId = "clip-voice-edit-test", voiceoverPath = wav0.absolutePath)
          1 -> beat.copy(clipId = "clip-voice-edit-test", voiceoverPath = wav1.absolutePath)
          else -> beat.copy(clipId = "clip-voice-edit-test")
        }
      },
    )
    runBlocking { container.clipRepository.saveClip(seeded) }

    val vm = VoiceRecordViewModel(
      clipRepository = container.clipRepository,
      creatorCloneStore = container.creatorCloneStore,
      settingsRepository = container.settingsRepository,
      voiceRecorder = container.voiceRecorder,
      ttsEngine = container.ttsEngine,
      audioGenEngine = container.audioGenHarness,
      harnessRegistry = container.harnessRegistry,
    )

    composeRule.setContent {
      E2eThemedSurface {
        VoiceRecordScreen(
          clipId = seeded.id,
          onBack = {},
          viewModel = vm,
        )
      }
    }

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.clip?.id == seeded.id
    }

    composeRule.onNodeWithTag("voice_edit_beat_0").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("voice_beat_edit_input_0").assertIsDisplayed()
    composeRule.onNodeWithTag("voice_beat_edit_input_0").performTextClearance()
    composeRule.onNodeWithTag("voice_beat_edit_input_0").performTextInput("Updated beat zero spoken script")
    composeRule.onNodeWithTag("voice_beat_save_0").performClick()

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.clip?.beats?.firstOrNull()?.narration == "Updated beat zero spoken script"
    }

    val persisted = runBlocking { container.clipRepository.getClip(seeded.id)!! }
    assertEquals("Updated beat zero spoken script", persisted.beats[0].narration)
    assertNull("Edited beat must clear stale voiceover audio", persisted.beats[0].voiceoverPath)
    assertEquals("Untouched beat must preserve existing voiceover audio", wav1.absolutePath, persisted.beats[1].voiceoverPath)
  }

  @Test
  fun speechEditingSheetEditsTheScriptAndKeepsTheOriginalTake() {
    val wav0 = E2eFixtures.writeValidPcm16MonoWav(
      File(container.context.cacheDir, "speech_beat0.wav"),
      durationMs = 2_000L,
    )
    val starter = StudioSeedCatalog.starterClips().first()
    val seeded = starter.copy(
      id = "clip-speech-edit-test",
      beats = starter.beats.mapIndexed { idx, beat ->
        when (idx) {
          0 -> beat.copy(clipId = "clip-speech-edit-test", voiceoverPath = wav0.absolutePath)
          else -> beat.copy(clipId = "clip-speech-edit-test")
        }
      },
    )
    runBlocking { container.clipRepository.saveClip(seeded) }

    val vm = SpeechFlowViewModel(
      clipRepository = container.clipRepository,
      creatorCloneStore = container.creatorCloneStore,
      savedStateHandle = SavedStateHandle(),
    )

    composeRule.setContent {
      E2eThemedSurface {
        SpeechEditingHost(clipId = seeded.id, viewModel = vm)
      }
    }

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.speech != null
    }

    // The first sentence of the script is the one that is edited.
    scrollUntilNodeExists(composeRule, hasTestTag("editor_sentence_0"))
    composeRule.onNodeWithTag("editor_sentence_0").assertIsDisplayed().performClick()
    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.speech?.selection?.sentenceId != null
    }

    scrollUntilNodeExists(composeRule, hasTestTag("editor_select_sentence"))
    composeRule.onNodeWithTag("editor_select_sentence").performClick()
    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.speechStep == SpeechEditingStep.SENTENCE
    }
    scrollUntilNodeExists(composeRule, hasTestTag("sentence_change_wording"))
    composeRule.onNodeWithTag("sentence_change_wording").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("fix_wording_field").assertIsDisplayed()
    composeRule.onNodeWithTag("fix_wording_field").performTextClearance()
    composeRule.onNodeWithTag("fix_wording_field").performTextInput("Edited inside the rebuilt editor")
    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.draftWording == "Edited inside the rebuilt editor"
    }

    composeRule.onNodeWithTag("fix_generate_take").performClick()
    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.speech?.candidateTake() != null
    }

    val session = vm.uiState.value.speech!!
    val sentenceId = session.selection!!.sentenceId
    // The script now says the new wording.
    assertEquals("Edited inside the rebuilt editor", session.scriptText(sentenceId))

    // A candidate is never the active performance: the original keeps playing.
    val candidate = session.candidateTake()!!
    assertEquals(TakeStatus.PENDING, candidate.status)
    assertEquals("Edited inside the rebuilt editor", candidate.captionText)
    assertNotEquals(candidate.id, session.activeTakeIds[sentenceId])
    val active = session.activeTake(sentenceId)
    assertNotNull("The edited sentence keeps its original performance", active)
    assertNotEquals("Edited inside the rebuilt editor", active!!.captionText)

    // The working revision is not committed yet, and the other sentences keep their take.
    assertEquals(1, session.revision)
    session.sentences.filter { it.id != sentenceId }.forEach { other ->
      assertEquals(session.firstRenderTakeIds[other.id], session.activeTakeIds[other.id])
    }

    // The work in flight is reported, and the stored project is never silently rewritten.
    assertNotNull(vm.uiState.value.operation)
    val persisted = runBlocking { container.clipRepository.getClip(seeded.id)!! }
    assertEquals(seeded.beats.first().narration, persisted.beats.first().narration)
  }
}
