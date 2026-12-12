package com.clipstudio

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.e2e.E2eStudioContainer
import com.clipstudio.e2e.E2eThemedSurface
import com.clipstudio.feature.editor.EditorScreen
import com.clipstudio.feature.editor.EditorViewModel
import com.clipstudio.feature.editor.VoiceRecordScreen
import com.clipstudio.feature.editor.VoiceRecordViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
  fun editorBeatSheetEditsAndPersistsBeatScriptInRoom() {
    val wav0 = File(container.context.filesDir, "tts/editor_beat0.wav").apply {
      parentFile?.mkdirs()
      writeBytes(ByteArray(128) { 1 })
    }
    val wav1 = File(container.context.filesDir, "tts/editor_beat1.wav").apply {
      parentFile?.mkdirs()
      writeBytes(ByteArray(128) { 2 })
    }
    val starter = StudioSeedCatalog.starterClips().first()
    val seeded = starter.copy(
      id = "clip-editor-edit-test",
      beats = starter.beats.mapIndexed { idx, beat ->
        when (idx) {
          0 -> beat.copy(clipId = "clip-editor-edit-test", voiceoverPath = wav0.absolutePath)
          1 -> beat.copy(clipId = "clip-editor-edit-test", voiceoverPath = wav1.absolutePath)
          else -> beat.copy(clipId = "clip-editor-edit-test")
        }
      },
    )
    runBlocking { container.clipRepository.saveClip(seeded) }

    val vm = EditorViewModel(
      clipRepository = container.clipRepository,
      creatorCloneStore = container.creatorCloneStore,
      settingsRepository = container.settingsRepository,
      playerController = container.playerController,
      filmstripExtractor = container.filmstripExtractor,
      renderScheduler = container.renderScheduler,
      savedStateHandle = SavedStateHandle(),
    )

    composeRule.setContent {
      E2eThemedSurface {
        EditorScreen(
          clipId = seeded.id,
          onNavigateBack = {},
          onOpenVoice = {},
          onOpenAvatar = {},
          onOpenBroll = {},
          onOpenRenderQueue = {},
          viewModel = vm,
        )
      }
    }

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.clip?.id == seeded.id
    }

    composeRule.onNodeWithTag("editor_beats_chip").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("editor_beats_modal_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("editor_beat_edit_input_0", useUnmergedTree = true).performTextClearance()
    composeRule.onNodeWithTag("editor_beat_edit_input_0", useUnmergedTree = true).performTextInput("Edited inside timeline editor")
    composeRule.onNodeWithTag("editor_save_beats_button").performClick()

    composeRule.waitUntil(5_000L) {
      ShadowLooper.shadowMainLooper().idle()
      vm.uiState.value.clip?.beats?.firstOrNull()?.narration == "Edited inside timeline editor"
    }

    val persisted = runBlocking { container.clipRepository.getClip(seeded.id)!! }
    assertEquals("Edited inside timeline editor", persisted.beats[0].narration)
    assertNull("Edited beat must clear stale voiceover audio", persisted.beats[0].voiceoverPath)
    assertEquals("Untouched beat must keep its voiceover", wav1.absolutePath, persisted.beats[1].voiceoverPath)
  }
}
