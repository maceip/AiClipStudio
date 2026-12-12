package com.clipstudio.feature.editor

import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure rules of the creator setup, 009 to 015.
 *
 * Everything here is deterministic and needs no device and no network.
 */
class CreatorSetupLogicTest {

  // ---- capture validity ------------------------------------------------------------------

  @Test
  fun aTakeShorterThanFourSecondsIsNotUsable() {
    assertFalse(VoiceCaptureValidity.isUsable(3_999L))
    assertTrue(VoiceCaptureValidity.isUsable(4_000L))
    assertTrue(VoiceCaptureValidity.isUsable(10_000L))
    assertFalse(VoiceCaptureValidity.isUsable(10_001L))
  }

  @Test
  fun anUnavailableSaveAlwaysCarriesAReasonNextToIt() {
    assertEquals(
      "Record or import a take first.",
      VoiceCaptureValidity.unavailableReason(0L, hasTake = false),
    )
    assertNull(VoiceCaptureValidity.unavailableReason(6_000L, hasTake = true))
    val tooShort = VoiceCaptureValidity.unavailableReason(1_200L, hasTake = true)
    assertNotNull(tooShort)
    assertTrue(tooShort!!.contains("4 seconds"))
    val tooLong = VoiceCaptureValidity.unavailableReason(12_000L, hasTake = true)
    assertNotNull(tooLong)
    assertTrue(tooLong!!.contains("10 seconds"))
  }

  // ---- the microphone ---------------------------------------------------------------------

  @Test
  fun theFirstTapAsksForTheMicrophoneInsteadOfRecording() {
    val decision = MicPermissionFlow.onRecordTap(MicPermissionState.UNKNOWN)
    assertTrue(decision.requestPermission)
    assertFalse(decision.startRecording)
  }

  @Test
  fun aGrantedPermissionNeverStartsTheRecorderOnItsOwn() {
    val decision = MicPermissionFlow.onRequestResult(granted = true)
    assertEquals(MicPermissionState.GRANTED, decision.state)
    assertFalse(decision.startRecording)
    assertFalse(decision.offerSettings)
  }

  @Test
  fun aDeniedPermissionOffersTheSystemSettings() {
    val decision = MicPermissionFlow.onRequestResult(granted = false)
    assertEquals(MicPermissionState.DENIED, decision.state)
    assertTrue(decision.offerSettings)
    assertNotNull(decision.message)
  }

  @Test
  fun comingBackFromTheSettingsLeavesTheRecorderIdle() {
    val decision = MicPermissionFlow.onResume(granted = true)
    assertEquals(MicPermissionState.GRANTED, decision.state)
    assertFalse(decision.startRecording)
    val denied = MicPermissionFlow.onResume(granted = false)
    assertEquals(MicPermissionState.DENIED, denied.state)
    assertFalse(denied.startRecording)
  }

  @Test
  fun theRecordControlStartsTheRecorderOnlyWhenThePermissionIsGranted() {
    val granted = MicPermissionFlow.onRecordTap(MicPermissionState.GRANTED)
    assertTrue(granted.startRecording)
    assertFalse(granted.requestPermission)
  }

  // ---- one operation at a time -------------------------------------------------------------

  @Test
  fun aRepeatTapOnARunningOperationDoesNotStartASecondOne() {
    val running = OperationRecord.pressed("voice-save-3", "3", "Saving voice…")
    assertFalse(OperationDedupe.canStart(running))
    assertTrue(OperationDedupe.canStart(null))
    assertTrue(OperationDedupe.canStart(running.copy(phase = OperationPhase.READY)))
    assertTrue(OperationDedupe.canStart(running.copy(phase = OperationPhase.FAILED)))
  }

  @Test
  fun aCompletionForAnotherOperationOrAnotherRevisionIsStale() {
    val running = OperationRecord.pressed("voice-save-3", "3", "Saving voice…")
    assertFalse(OperationDedupe.isStaleCompletion(running, "voice-save-3", "3"))
    assertTrue(OperationDedupe.isStaleCompletion(running, "voice-save-3", "4"))
    assertTrue(OperationDedupe.isStaleCompletion(running, "voice-save-2", "3"))
    assertTrue(OperationDedupe.isStaleCompletion(null, "voice-save-3", "3"))
  }

  // ---- the four import steps ----------------------------------------------------------------

  @Test
  fun anImportShowsCopiedVerifiedSelectedAndAppliedAsSeparateSteps() {
    assertEquals(AssetTransferStep.COPIED, nextTransferStep(AssetTransferStep.NONE))
    assertEquals(AssetTransferStep.VERIFIED, nextTransferStep(AssetTransferStep.COPIED))
    assertEquals(AssetTransferStep.SELECTED, nextTransferStep(AssetTransferStep.VERIFIED))
    assertEquals(AssetTransferStep.APPLIED, nextTransferStep(AssetTransferStep.SELECTED))
    assertEquals(AssetTransferStep.APPLIED, nextTransferStep(AssetTransferStep.APPLIED))
  }

  @Test
  fun theVoiceAndThePortraitNameTheirStepsDifferently() {
    assertNotEquals(
      voiceTransferLabel(AssetTransferStep.COPIED),
      portraitTransferLabel(AssetTransferStep.COPIED),
    )
    assertNull(voiceTransferLabel(AssetTransferStep.NONE))
    assertNull(portraitTransferLabel(AssetTransferStep.NONE))
    assertNotNull(voiceTransferLabel(AssetTransferStep.APPLIED))
    assertNotNull(portraitTransferLabel(AssetTransferStep.APPLIED))
  }

  // ---- the crop ------------------------------------------------------------------------------

  @Test
  fun theFaceFrameStaysInsideThePhoto() {
    val base = PortraitFrame(100, 100, 356, 356)
    val moved = PortraitFraming.pan(base, 5_000, 5_000, 512, 512)
    assertEquals(256, moved.left)
    assertEquals(256, moved.top)
    val other = PortraitFraming.pan(base, -5_000, -5_000, 512, 512)
    assertEquals(0, other.left)
    assertEquals(0, other.top)
  }

  @Test
  fun aPanKeepsTheSizeOfTheFaceFrame() {
    val base = PortraitFrame(100, 100, 356, 356)
    val moved = PortraitFraming.pan(base, 12, -8, 512, 512)
    assertEquals(base.width, moved.width)
    assertEquals(base.height, moved.height)
  }

  @Test
  fun aPanOnAPhotoSmallerThanTheFrameStillFits() {
    val base = PortraitFrame(0, 0, 256, 256)
    val moved = PortraitFraming.pan(base, 40, 40, 128, 128)
    assertTrue(moved.left + moved.width <= 128)
    assertTrue(moved.top + moved.height <= 128)
  }

  // ---- the creator version -------------------------------------------------------------------

  @Test
  fun aCreatorVersionNamesTheVoiceAndThePortraitItWasMadeFrom() {
    val version = CreatorVersionRef.create("creator_default", "/voice.wav", "/portrait.png", 42L)
    assertEquals("creator_default@42", version.id)
    assertEquals("/voice.wav", version.voiceRefWavPath)
    assertEquals("/portrait.png", version.portraitPngPath)
    assertEquals("creator_default", version.profileId)
  }

  // ---- the audition never writes the creator ----------------------------------------------------

  @Test
  fun aProjectAuditionNeverOverwritesTheGlobalAvatar() {
    assertFalse(AuditionIsolation.PROJECT_AUDITION.writesGlobalCreator)
    assertFalse(AuditionIsolation.PROJECT_AUDITION.writesProjectReference)
    assertTrue(AuditionIsolation.PORTRAIT_COMMIT.writesGlobalCreator)
    assertTrue(AuditionIsolation.PORTRAIT_COMMIT.writesProjectReference)
  }

  // ---- the tabs ---------------------------------------------------------------------------------

  @Test
  fun eachSetupStepBelongsToOneTab() {
    assertEquals(CloneStudioTab.VOICE, tabForStep(CreatorSetupStep.VOICE_SAMPLE))
    assertEquals(CloneStudioTab.VOICE, tabForStep(CreatorSetupStep.RECORDING))
    assertEquals(CloneStudioTab.VOICE, tabForStep(CreatorSetupStep.NAME_AND_SAVE))
    assertEquals(CloneStudioTab.AVATAR, tabForStep(CreatorSetupStep.CHOOSE_PORTRAIT))
    assertEquals(CloneStudioTab.AVATAR, tabForStep(CreatorSetupStep.CAMERA))
    assertEquals(CloneStudioTab.AVATAR, tabForStep(CreatorSetupStep.CROP))
    assertEquals(CloneStudioTab.AVATAR, tabForStep(CreatorSetupStep.AUDITION))
  }

  // ---- the state -----------------------------------------------------------------------------------

  @Test
  fun saveVoiceStaysUnavailableUntilAValidTakeExists() {
    val empty = CloneStudioUiState()
    assertFalse(empty.hasUsableVoiceTake)
    assertEquals("Record or import a take first.", empty.saveVoiceUnavailableReason)
    val short = empty.copy(stagedVoiceWavPath = "/take.wav", stagedVoiceDurationMs = 1_000L)
    assertFalse(short.hasUsableVoiceTake)
    assertNotNull(short.saveVoiceUnavailableReason)
    val good = empty.copy(stagedVoiceWavPath = "/take.wav", stagedVoiceDurationMs = 6_000L)
    assertTrue(good.hasUsableVoiceTake)
    assertNull(good.saveVoiceUnavailableReason)
  }

  @Test
  fun theCreatorIsReadyOnlyWithAVoiceAPortraitAndAProjectReference() {
    val profile = CreatorCloneProfile(
      voiceRefWavPath = "/voice.wav",
      voiceSpeakerBinPath = "/enrollments/ming_voice.bin",
      voiceUsesNeuralEncoder = true,
      avatarFRefPath = "/f_ref.bin",
      avatarMRefPath = "/m_ref.bin",
    )
    val state = CloneStudioUiState(cloneProfile = profile)
    assertTrue(state.hasSavedVoice)
    assertTrue(state.hasSavedPortrait)
    assertFalse(state.isCreatorReady)
    val ready = state.copy(
      creatorVersion = CreatorVersionRef.create("creator_default", "/voice.wav", "/portrait.png", 1L),
      projectCreatorVersionId = "creator_default@1",
    )
    assertTrue(ready.isCreatorReady)
  }

  @Test
  fun aSetupInAClipKeepsTheNamedReturn() {
    val state = CloneStudioUiState(setupClipId = "clip-solar", setupReturnLabel = "Return to your script")
    assertTrue(state.isInClipSetup)
    assertEquals("Return to your script", state.setupReturnLabel)
    assertFalse(CloneStudioUiState().isInClipSetup)
  }
}
