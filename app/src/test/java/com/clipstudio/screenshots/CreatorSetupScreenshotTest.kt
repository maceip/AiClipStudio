package com.clipstudio.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.media.audio.VoiceRecorderState
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.feature.editor.AssetTransferStep
import com.clipstudio.feature.editor.CloneStudioScreenContent
import com.clipstudio.feature.editor.CloneStudioTab
import com.clipstudio.feature.editor.CloneStudioUiState
import com.clipstudio.feature.editor.CreatorSetupStep
import com.clipstudio.feature.editor.CreatorVersionRef
import com.clipstudio.feature.editor.PortraitFrame
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi evidence for the creator setup, entries 009 to 015.
 *
 * Every screenshot drives the real [CloneStudioScreenContent] with a fixture state, so the
 * images show the screen the app actually renders.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class CreatorSetupScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  // ---- 009 - record a voice sample ---------------------------------------------------------

  @Test
  fun view_009_voice_sample() {
    capture("view_009_voice_sample.png") {
      CloneStudioUiState(
        selectedTab = CloneStudioTab.VOICE,
        step = CreatorSetupStep.VOICE_SAMPLE,
        cloneProfile = savedProfile(),
      )
    }
  }

  // ---- 010 - hear the room -------------------------------------------------------------------

  @Test
  fun view_010_recording() {
    capture("view_010_recording.png") {
      CloneStudioUiState(
        selectedTab = CloneStudioTab.VOICE,
        step = CreatorSetupStep.RECORDING,
        cloneProfile = savedProfile(),
        recorderState = VoiceRecorderState(
          isRecording = true,
          elapsedMs = 3_400L,
          currentAmplitude = 0.62f,
          peakHoldAmplitude = 0.81f,
          currentDb = -11.2f,
          waveformHistory = List(48) { idx -> if (idx % 3 == 0) 0.55f else 0.24f },
        ),
      )
    }
  }

  // ---- 011 - name and save the voice ---------------------------------------------------------

  @Test
  fun view_011_name_and_save() {
    capture("view_011_name_and_save.png") {
      CloneStudioUiState(
        selectedTab = CloneStudioTab.VOICE,
        step = CreatorSetupStep.NAME_AND_SAVE,
        cloneProfile = savedProfile(),
        voiceName = "Maya Chen",
        stagedVoiceWavPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/take.wav",
        stagedVoiceDurationMs = 6_400L,
        voiceTransferStep = AssetTransferStep.SELECTED,
      )
    }
  }

  // ---- 012 - choose a portrait -----------------------------------------------------------------

  @Test
  fun view_012_choose_portrait() {
    capture("view_012_choose_portrait.png") {
      CloneStudioUiState(
        selectedTab = CloneStudioTab.AVATAR,
        step = CreatorSetupStep.CHOOSE_PORTRAIT,
        cloneProfile = savedProfile(),
        savedPortrait = portraitBitmap(),
      )
    }
  }

  // ---- 013 - take one photo --------------------------------------------------------------------

  @Test
  fun view_013_camera() {
    capture("view_013_camera.png") {
      CloneStudioUiState(
        selectedTab = CloneStudioTab.AVATAR,
        step = CreatorSetupStep.CAMERA,
        cloneProfile = savedProfile(),
        isCameraActive = true,
      )
    }
  }

  // ---- 014 - check the face ----------------------------------------------------------------------

  @Test
  fun view_014_crop() {
    capture("view_014_crop.png") {
      val portrait = portraitBitmap()
      CloneStudioUiState(
        selectedTab = CloneStudioTab.AVATAR,
        step = CreatorSetupStep.CROP,
        cloneProfile = savedProfile(),
        portraitPreview = portrait,
        portraitSource = portrait,
        portraitBaseFrame = PortraitFrame(0, 0, 256, 256),
        portraitFrame = PortraitFrame(0, 0, 256, 256),
        faceDetected = true,
        portraitTransferStep = AssetTransferStep.SELECTED,
      )
    }
  }

  // ---- 015 - check the pairing ---------------------------------------------------------------------

  @Test
  fun view_015_audition() {
    capture("view_015_audition.png") {
      CloneStudioUiState(
        selectedTab = CloneStudioTab.AVATAR,
        step = CreatorSetupStep.AUDITION,
        cloneProfile = savedProfile(),
        savedPortrait = portraitBitmap(),
        setupClipId = "clip-solar",
        setupReturnLabel = "Return to your script",
        creatorVersion = CreatorVersionRef.create(
          profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          voiceRefWavPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/ref_44k.wav",
          portraitPngPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/cropped_256.png",
          createdAtMs = 1_700_000_000_000L,
        ),
        projectCreatorVersionId = "creator_default@1700000000000",
        auditionOperation = OperationRecord(
          id = "audition-3",
          targetRevision = "3",
          phase = OperationPhase.READY,
          verb = "Building the sample…",
          message = "Sample ready.",
        ),
      )
    }
  }

  // ---- 077 - manage the creator ----------------------------------------------------------------

  @Test
  fun view_077_clones() {
    capture("view_077_clones.png") {
      CloneStudioUiState(
        selectedTab = CloneStudioTab.VOICE,
        step = CreatorSetupStep.VOICE_SAMPLE,
        cloneProfile = savedProfile(),
        voiceName = "Maya Chen",
      )
    }
  }

  // ---- helpers -----------------------------------------------------------------------------------

  private fun capture(name: String, state: () -> CloneStudioUiState) {
    captureRoboImage("src/test/screenshots/$name") {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        CloneStudioScreenContent(uiState = state())
      }
    }
  }

  private fun savedProfile(): CreatorCloneProfile = CreatorCloneProfile(
    voiceRefWavPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/ref_44k.wav",
    voiceSpeakerBinPath = "/data/user/0/com.clipstudio/files/enrollments/voice/creator_default/ming_voice.bin",
    voiceRefTranscript = "My train leaves at sunset, just as the city lights come on.",
    voiceRefDurationMs = 7_800L,
    voiceUsesNeuralEncoder = true,
    avatarPortraitPngPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/cropped_256.png",
    avatarFRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/f_ref.bin",
    avatarMRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/m_ref.bin",
    avatarCRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/c_ref.bin",
    avatarFaceDetected = true,
  )

  private fun portraitBitmap(): Bitmap =
    Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { bmp ->
      val canvas = Canvas(bmp)
      val paint = Paint(Paint.ANTI_ALIAS_FLAG)
      paint.color = android.graphics.Color.rgb(120, 132, 140)
      canvas.drawRect(0f, 0f, 256f, 256f, paint)
      paint.color = android.graphics.Color.rgb(196, 178, 160)
      canvas.drawCircle(128f, 104f, 52f, paint)
      canvas.drawOval(56f, 168f, 200f, 320f, paint)
    }
}
