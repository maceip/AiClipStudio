package com.clipstudio

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.AvatarPreviewScreenContent
import com.clipstudio.feature.editor.AvatarPreviewUiState
import com.clipstudio.feature.editor.BrollLibraryScreenContent
import com.clipstudio.feature.editor.BrollLibraryUiState
import com.clipstudio.feature.editor.ClipEditorTools
import com.clipstudio.feature.editor.EditorExportSheet
import com.clipstudio.feature.editor.ExportReturnIntent
import com.clipstudio.feature.editor.ExportReturnUiState
import com.clipstudio.feature.editor.ExportSession
import com.clipstudio.feature.editor.VoiceRecordScreenContent
import com.clipstudio.feature.editor.VoiceRecordUiState
import com.clipstudio.feature.settings.SettingsScreenContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class ProposedControlsWiringTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun sampleVoicedClip(): Pair<ClipProject, File> {
    val tmpWav = File.createTempFile("beat_test_", ".wav").apply {
      writeBytes(ByteArray(128))
      deleteOnExit()
    }
    val beats = listOf(
      StoryBeat(
        id = "b1",
        clipId = "c1",
        orderIndex = 0,
        role = BeatRole.HOOK,
        headline = "Beat 1",
        narration = "Solar trains depart.",
        visualCue = "",
        durationMs = 6000L,
        voiceoverPath = tmpWav.absolutePath,
      ),
      StoryBeat(
        id = "b2",
        clipId = "c1",
        orderIndex = 1,
        role = BeatRole.CONTEXT,
        headline = "Beat 2",
        narration = "Midday storage banks.",
        visualCue = "",
        durationMs = 6000L,
        voiceoverPath = tmpWav.absolutePath,
      ),
    )
    return ClipProject(
      id = "c1",
      title = "Solar Commuter Rail",
      ideaPrompt = "Solar trains",
      deskTag = "CLIMATE",
      status = ClipStatus.VOICED,
      beats = beats,
    ) to tmpWav
  }

  @Test
  fun proposedSettingsSpeechTest_dispatchesRealCallback() {
    var speechAuditionClicks = 0
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
        SettingsScreenContent(
          settings = StudioSettings(),
          showSpeechTestAction = true,
          onTestSelectedSpeechEngine = { speechAuditionClicks++ },
        )
      }
    }
    composeRule.onNodeWithText("Test Voice").performClick()
    assertEquals(1, speechAuditionClicks)
  }

  @Test
  fun proposedAvatarBeatTabsAndOpenEditor_dispatchRealActions() {
    val (clip, _) = sampleVoicedClip()
    var avatarOpenEditorClicks = 0
    var selectedBeatId: String? = null

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
        AvatarPreviewScreenContent(
          uiState = AvatarPreviewUiState(clip = clip, selectedBeatId = "b1"),
          onBack = {},
          onSelectBeatForDitto = { selectedBeatId = it },
          onOpenEditor = { avatarOpenEditorClicks++ },
          showBeatTabsAndEditorAction = true,
        )
      }
    }
    composeRule.onNodeWithText("Beat 2").performClick()
    assertEquals("b2", selectedBeatId)
    composeRule.onNodeWithTag("avatar_open_editor_button").performClick()
    assertEquals(1, avatarOpenEditorClicks)
  }

  @Test
  fun proposedVoiceBoothAnimateAvatar_dispatchesRealAction() {
    val (clip, tmpWav) = sampleVoicedClip()
    val cloneDir = java.nio.file.Files.createTempDirectory("ming_clone_").toFile().apply { deleteOnExit() }
    val mingBin = File(cloneDir, "ming_voice.bin").apply { writeBytes(ByteArray(64)); deleteOnExit() }
    File(cloneDir, "ming_voice.txt").apply { writeText("Calibration sample"); deleteOnExit() }
    var voiceOpenAvatarClicks = 0

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
        VoiceRecordScreenContent(
          uiState = VoiceRecordUiState(
            clip = clip,
            creatorCloneProfile = CreatorCloneProfile(
              voiceRefWavPath = tmpWav.absolutePath,
              voiceSpeakerBinPath = mingBin.absolutePath,
            ),
            hasNeuralSpeakerEncoder = true,
          ),
          onBack = {},
          onOpenAvatar = { voiceOpenAvatarClicks++ },
          showAvatarStepAction = true,
        )
      }
    }
    composeRule.onNodeWithTag("voice_animate_avatar_button").performClick()
    assertEquals(1, voiceOpenAvatarClicks)
  }

  @Test
  fun proposedBrollReturnToTimeline_dispatchesRealAction() {
    val (clip, _) = sampleVoicedClip()
    var brollReturnClicks = 0

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
        BrollLibraryScreenContent(
          uiState = BrollLibraryUiState(
            clip = clip,
            assets = listOf(
              BrollAsset(
                id = "a1",
                title = "Depot Cutaway",
                kind = BrollKind.MEDIA_PICKER,
                durationMs = 5000L,
                mediaUri = "file:///tmp/depot.mp4",
              ),
            ),
          ),
          onBack = { brollReturnClicks++ },
          showReturnToTimelineCta = true,
        )
      }
    }
    composeRule.onNodeWithTag("broll_done_return_timeline").performClick()
    assertEquals(1, brollReturnClicks)
  }

  @Test
  fun proposedExportSheetCaptionDecision_dispatchesSetCaptionsIntent() {
    val (clip, _) = sampleVoicedClip()
    val dispatchedExportIntents = mutableListOf<ExportReturnIntent>()

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
        EditorExportSheet(
          uiState = ExportReturnUiState(
            clipTitle = clip.title,
            session = ExportSession(projectId = clip.id),
          ),
          onIntent = { dispatchedExportIntents.add(it) },
          onDismiss = {},
        )
      }
    }
    composeRule.onNodeWithTag("export_composition").assertExists()
    composeRule.onNodeWithTag("export_captions").assertExists()
    composeRule.onNodeWithTag("export_graphics").assertExists()
    composeRule.onNodeWithTag("export_disclosure").assertExists()
    assertTrue(dispatchedExportIntents.isEmpty())

    // Captions, graphics and the disclosure stay three separate decisions.
    composeRule.onNodeWithTag("export_captions_change").performClick()
    assertTrue(dispatchedExportIntents.contains(ExportReturnIntent.SetCaptions(false)))
  }

  @Test
  fun proposedEditorTools_dispatchRealActions() {
    var backClicks = 0
    var exportClicks = 0
    var pictureAndSoundClicks = 0

    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
        ClipEditorTools(
          onBack = { backClicks++ },
          onExport = { exportClicks++ },
          onSecondRender = {},
          onPictureSound = { pictureAndSoundClicks++ },
          onVoice = {},
          onAvatar = {},
          onBroll = {},
        )
      }
    }
    composeRule.onNodeWithTag("editor_back_action").performClick()
    composeRule.onNodeWithTag("editor_export_button").performClick()
    composeRule.onNodeWithTag("editor_picture_and_sound").performClick()
    assertEquals(1, backClicks)
    assertEquals(1, exportClicks)
    assertEquals(1, pictureAndSoundClicks)
  }
}
