package com.clipstudio.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.SavedStateHandle
import com.clipstudio.appfunctions.ClipStudioAppFunctionService
import com.clipstudio.appfunctions.CreateSparkParams
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.e2e.E2eBrollAssetDao
import com.clipstudio.e2e.E2eClipProjectDao
import com.clipstudio.e2e.E2eConfigurableLlmEngine
import com.clipstudio.feature.spark.SparkAppFunctionEntryContent
import com.clipstudio.feature.spark.SparkDraftStore
import com.clipstudio.feature.spark.SparkIntent
import com.clipstudio.feature.spark.SparkNextClipEntryContent
import com.clipstudio.feature.spark.SparkViewModel
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Roborazzi evidence for the other entry points, 076 and 080.
 *
 * Every state is built from the real objects: the Spark view model over the real clip
 * repository, and the real `createSparkFromIdea` app function for the script an external
 * request saved.
 *
 * The on-device writing model behind `createSparkFromIdea` and any real media are not wired
 * into these surfaces in this UI batch: the model here is the deterministic test engine and the
 * project holds a script only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class SparkEntryPointsScreenshotTest {

  @get:Rule
  val composeRule = createComposeRule()

  /** The id the app function gave the project it saved. */
  private var externalClipId: String = ""

  // ---- 076 · Make the next clip --------------------------------------------------------

  @Test
  fun view_076_returning() {
    val viewModel = returningCreatorWithAScriptInProgress()

    capture("view_076_returning.png") {
      val state by viewModel.uiState.collectAsState()
      assertTrue("the script in progress is the draft to continue", state.hasActiveDraft)
      assertTrue("a saved creator needs no repair", state.nextClipRepair == null)
      assertEquals("How a heat pump heats a whole house", state.nextClipIdea)
      Column(
        modifier = Modifier
          .fillMaxSize()
          .background(studioColors().surface)
          .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20),
      ) {
        SparkNextClipEntryContent(uiState = state, onIntent = { })
      }
    }
  }

  // ---- 080 · Start from an Android request ----------------------------------------------

  @Test
  fun view_080_function() {
    val viewModel = savedScriptOfAnExternalRequest()

    capture("view_080_function.png") {
      val state by viewModel.uiState.collectAsState()
      val entry = state.appFunctionEntry
      assertNotNull("the exact project is open", entry)
      val saved = entry!!
      assertEquals(externalClipId, saved.clipId)
      assertTrue("the project is a script", saved.isScriptOnly)
      Column(
        modifier = Modifier
          .fillMaxSize()
          .background(studioColors().surface)
          .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s20),
      ) {
        SparkAppFunctionEntryContent(entry = saved, onIntent = { })
      }
    }
  }

  // ---- fixtures ------------------------------------------------------------------------

  private fun capture(name: String, content: @Composable () -> Unit) {
    captureRoboImage("src/test/screenshots/" + name) {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        dynamicColor = false,
        motionPreference = MotionPreference.EXPRESSIVE,
      ) {
        content()
      }
    }
  }

  /**
   * A returning creator with a script already in progress asks what to explain next.
   *
   * The second project starts with the saved creator, so no repair is offered here and no
   * enrollment happens again.
   */
  private fun returningCreatorWithAScriptInProgress(): SparkViewModel {
    val viewModel = SparkViewModel(
      llmEngine = readyEngine(),
      clipRepository = ClipRepository(E2eClipProjectDao(), E2eBrollAssetDao()),
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
      creatorCloneStore = SavedCreatorStore(),
    )

    // The clip that was made before, and the question about the next one.
    viewModel.onIntent(SparkIntent.UpdateIdea("Solar ferries hit harbor"))
    viewModel.onIntent(SparkIntent.GenerateBeats)
    viewModel.onIntent(SparkIntent.OpenNextClip)
    viewModel.onIntent(SparkIntent.UpdateNextClipIdea("How a heat pump heats a whole house"))
    return viewModel
  }

  /**
   * The script an external request saved.
   *
   * The real app function writes it, and the Spark surface opens that exact project. The entry
   * never starts recording, export or sharing: the project stays a script.
   */
  private fun savedScriptOfAnExternalRequest(): SparkViewModel {
    val repository = ClipRepository(E2eClipProjectDao(), E2eBrollAssetDao())
    val service = ClipStudioAppFunctionService().apply {
      llmEngine = readyEngine()
      clipRepository = repository
    }

    val created = runBlocking {
      service.createSparkFromIdea(CreateSparkParams("Harbor ferries go electric", "CLIMATE"))
    }
    assertNotNull(created.clipId)
    externalClipId = created.clipId

    val persisted = runBlocking { repository.getClip(created.clipId) }
    assertNotNull(persisted)
    assertEquals(ClipStatus.SCRIPTED, persisted!!.status)
    assertNull("nothing was recorded", persisted.voiceoverPath)
    assertTrue(persisted.beats.all { it.voiceoverPath.isNullOrBlank() })

    val viewModel = SparkViewModel(
      llmEngine = readyEngine(),
      clipRepository = repository,
      savedStateHandle = SavedStateHandle(),
      draftStore = SparkDraftStore(),
    )
    viewModel.onIntent(SparkIntent.OpenAppFunctionEntry(created.clipId))
    return viewModel
  }

  private fun readyEngine(): E2eConfigurableLlmEngine = E2eConfigurableLlmEngine(
    initialState = LlmEngineState(isReady = true, mode = LlmEngineMode.LITERT_ON_DEVICE),
  )
}

/**
 * A creator that is already saved.
 *
 * The second project starts with it, so enrollment and the routine checks are skipped.
 */
private class SavedCreatorStore : CreatorCloneStore {
  private val profileState = MutableStateFlow(
    CreatorCloneProfile(
      voiceProfileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      voiceDisplayName = "Maya Chen",
      voiceRefWavPath = "/enrollments/voice/ref_44k.wav",
      voiceSpeakerBinPath = "/enrollments/voice/ming_voice.bin",
      voiceRefTranscript = "Solar ferries hit harbor",
      voiceRefDurationMs = 2_400L,
      voiceUsesNeuralEncoder = true,
      avatarProfileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      avatarDisplayName = "Maya Chen",
      avatarPortraitPngPath = "/enrollments/avatar/cropped_256.png",
      avatarFRefPath = "/enrollments/avatar/f_ref.bin",
      avatarMRefPath = "/enrollments/avatar/m_ref.bin",
      avatarCRefPath = "/enrollments/avatar/c_ref.bin",
      avatarFaceDetected = true,
    ),
  )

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
