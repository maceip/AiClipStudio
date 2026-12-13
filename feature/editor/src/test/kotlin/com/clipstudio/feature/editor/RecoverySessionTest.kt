package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The recovery rules of entries 089, 090 and 091.
 *
 * These tests exercise the rules without a device: no camera is opened, no recorder is started,
 * no file is copied and no model is loaded. They are the contract the screens are built on.
 */
class RecoverySessionTest {

  // ---- 089: recover from a denial ---------------------------------------------------------------

  @Test
  fun the_permission_is_rechecked_on_return_and_the_recorder_is_restored_idle() {
    val denied = PermissionRecoverySession(kind = RecoveryMediaKind.VOICE_WAV)
      .requestPermission()
      .onPermissionResult(granted = false, canAskAgain = true)

    assertTrue(denied.needsRecovery)

    val returned = denied.recheckOnResume(granted = false, canAskAgain = true)

    assertTrue("The permission is rechecked when the screen comes back", returned.recheckedOnResume)
    assertTrue("The recorder is restored idle", returned.idle)
    assertFalse("Nothing is armed, so nothing can start", returned.armedByNewTap)
  }

  @Test
  fun recording_never_starts_by_itself_and_only_a_new_tap_starts_it() {
    val granted = PermissionRecoverySession(kind = RecoveryMediaKind.VOICE_WAV)
      .requestPermission()
      .onPermissionResult(granted = true, canAskAgain = true)

    assertTrue("A granted permission leaves the recorder idle", granted.idle)
    assertFalse(granted.armedByNewTap)

    val withoutTap = granted.startOnNewTap()
    assertTrue("Without a new tap nothing starts", withoutTap.idle)
    assertFalse(withoutTap.armedByNewTap)

    val recording = granted.tapToResume().startOnNewTap()
    assertFalse("After a new tap the work may start", recording.idle)
    assertFalse(recording.armedByNewTap)
  }

  @Test
  fun returning_from_android_settings_restores_the_recorder_idle_and_never_records() {
    val permanentlyDenied = PermissionRecoverySession(kind = RecoveryMediaKind.BROLL_VIDEO)
      .requestPermission()
      .onPermissionResult(granted = false, canAskAgain = false)

    assertEquals(PermissionOutcome.PERMANENTLY_DENIED, permanentlyDenied.outcome)
    assertTrue(permanentlyDenied.canOpenSystemSettings)

    val returned = permanentlyDenied.recheckOnResume(granted = true, canAskAgain = false)

    assertEquals(PermissionOutcome.GRANTED, returned.outcome)
    assertTrue(returned.idle)
    assertFalse(returned.armedByNewTap)
    assertTrue("Still idle: the recorder never starts on its own", returned.startOnNewTap().idle)
  }

  @Test
  fun a_permission_that_was_never_asked_for_never_claims_a_recheck() {
    val fresh = PermissionRecoverySession(kind = RecoveryMediaKind.AVATAR_PHOTO)

    val returned = fresh.recheckOnResume(granted = false, canAskAgain = true)

    assertFalse(returned.recheckedOnResume)
    assertFalse(returned.visible)
    assertFalse(returned.needsRecovery)
  }

  @Test
  fun a_denied_permission_keeps_the_asset_that_was_usable_before() {
    val denied = PermissionRecoverySession(
      kind = RecoveryMediaKind.VOICE_WAV,
      priorAssetPath = "/takes/beat-2.wav",
    )
      .requestPermission()
      .onPermissionResult(granted = false, canAskAgain = true)

    assertEquals("/takes/beat-2.wav", denied.priorAssetPath)
    assertTrue(denied.priorAssetPreserved)
  }

  @Test
  fun a_permanently_denied_permission_keeps_the_asset_that_was_usable_before() {
    val denied = PermissionRecoverySession(
      kind = RecoveryMediaKind.BROLL_VIDEO,
      priorAssetPath = "/media/depot.mp4",
    )
      .requestPermission()
      .onPermissionResult(granted = false, canAskAgain = false)

    assertEquals("/media/depot.mp4", denied.priorAssetPath)
    assertTrue(denied.priorAssetPreserved)
  }

  @Test
  fun cancelling_the_recovery_keeps_the_asset_that_was_usable_before() {
    val cancelled = PermissionRecoverySession(
      kind = RecoveryMediaKind.VOICE_WAV,
      priorAssetPath = "/takes/beat-2.wav",
    )
      .requestPermission()
      .onPermissionResult(granted = false, canAskAgain = true)
      .cancel()

    assertEquals("/takes/beat-2.wav", cancelled.priorAssetPath)
    assertFalse(cancelled.needsRecovery)
    assertTrue(cancelled.idle)
  }

  @Test
  fun unusable_media_keeps_the_asset_that_was_usable_before() {
    val failed = PermissionRecoverySession(
      kind = RecoveryMediaKind.VOICE_WAV,
      priorAssetPath = "/takes/beat-2.wav",
    )
      .startImport(requestedBy = "Beat 2 voiceover")
      .importSelected()
      .importCopied("/takes/copy.wav")
      .importFailed("The file could not be read.")

    assertEquals("/takes/beat-2.wav", failed.priorAssetPath)
    assertEquals(ImportStage.FAILED, failed.fileImport!!.stage)
    assertTrue(failed.fileImport!!.previousAssetPreserved)
    assertNull(failed.fileImport!!.appliedAssetPath)
    assertTrue(failed.priorAssetPreserved)
  }

  @Test
  fun an_import_distinguishes_selected_copied_verified_and_applied() {
    val started = PermissionRecoverySession(kind = RecoveryMediaKind.BROLL_VIDEO)
      .startImport(requestedBy = "Clip source video")

    assertEquals(ImportStage.SELECTING, started.fileImport!!.stage)

    val selected = started.importSelected()
    assertEquals(ImportStage.SELECTED, selected.fileImport!!.stage)

    val copied = selected.importCopied("/media/copy.mp4")
    assertEquals(ImportStage.COPIED, copied.fileImport!!.stage)
    assertEquals("/media/copy.mp4", copied.fileImport!!.localCopyPath)

    val verified = copied.importVerified()
    assertEquals(ImportStage.VERIFIED, verified.fileImport!!.stage)

    val applied = verified.importApplied()
    assertEquals(ImportStage.APPLIED, applied.fileImport!!.stage)
    assertEquals("/media/copy.mp4", applied.fileImport!!.appliedAssetPath)
  }

  @Test
  fun an_import_returns_the_asset_to_the_control_that_asked_for_it() {
    val applied = PermissionRecoverySession(kind = RecoveryMediaKind.VOICE_WAV)
      .startImport(requestedBy = "Beat 2 voiceover")
      .importSelected()
      .importCopied("/takes/copy.wav")
      .importVerified()
      .importApplied()

    assertEquals("Beat 2 voiceover", applied.fileImport!!.requestedBy)
    assertTrue(applied.fileImport!!.returnsToRequestingControl)
  }

  @Test
  fun a_cancelled_import_keeps_the_previous_asset() {
    val cancelled = PermissionRecoverySession(
      kind = RecoveryMediaKind.VOICE_WAV,
      priorAssetPath = "/takes/beat-2.wav",
    )
      .startImport(requestedBy = "Beat 2 voiceover")
      .importSelected()
      .importCancelled()

    assertEquals(ImportStage.CANCELLED, cancelled.fileImport!!.stage)
    assertEquals("/takes/beat-2.wav", cancelled.fileImport!!.previousAssetPath)
    assertTrue(cancelled.fileImport!!.previousAssetPreserved)
    assertNull(cancelled.fileImport!!.appliedAssetPath)
  }

  @Test
  fun a_failed_import_keeps_its_error_until_it_is_resolved_or_dismissed() {
    val record = ImportRecoverySession(
      requestId = "import-beat-2",
      kind = RecoveryMediaKind.VOICE_WAV,
      requestedBy = "Beat 2 voiceover",
    ).fail("The file could not be read.").operation()

    assertNotNull(record)
    assertEquals(OperationPhase.FAILED, record!!.phase)
    assertTrue(record.keepsErrorUntilDismissed)
    assertTrue(record.allows(OperationAction.RETRY))
    assertTrue(record.allows(OperationAction.DISMISS))
  }

  @Test
  fun the_media_kinds_offer_the_route_the_super_story_names() {
    assertEquals("Choose a WAV file", RecoveryMediaKind.VOICE_WAV.pickerLabel)
    assertEquals("Choose a photo", RecoveryMediaKind.AVATAR_PHOTO.pickerLabel)
    assertEquals("Choose a video", RecoveryMediaKind.BROLL_VIDEO.pickerLabel)
  }

  // ---- 090: keep the saved face -----------------------------------------------------------------

  @Test
  fun the_reason_is_named_and_the_previous_portrait_stays_usable() {
    val session = FaceRecoverySession(
      reason = FaceFailureReason.NO_FACE_FOUND,
      previousPortraitPath = "/portrait/cropped_256.png",
      requestedInClipContext = true,
      clipId = "solar",
    )

    assertEquals("No clear face was found.", session.reason!!.sentence)
    assertTrue(session.previousEnrollmentUsable)
    assertTrue(session.visible)
  }

  @Test
  fun a_setup_that_was_requested_in_context_returns_to_the_same_clip() {
    val session = FaceRecoverySession(
      reason = FaceFailureReason.NO_FACE_FOUND,
      previousPortraitPath = "/portrait/cropped_256.png",
      requestedInClipContext = true,
      clipId = "solar",
    )

    assertEquals(FaceReturnTarget.CLIP, session.returnTarget)
  }

  @Test
  fun a_setup_that_was_not_requested_in_context_returns_to_clones() {
    val session = FaceRecoverySession(
      reason = FaceFailureReason.NO_FACE_FOUND,
      previousPortraitPath = "/portrait/cropped_256.png",
    )

    assertEquals(FaceReturnTarget.CLONES, session.returnTarget)
  }

  @Test
  fun picking_another_portrait_keeps_the_reason_and_the_previous_portrait() {
    val session = FaceRecoverySession(
      reason = FaceFailureReason.NO_FACE_FOUND,
      previousPortraitPath = "/portrait/cropped_256.png",
    ).pickAnother()

    assertTrue(session.capturing)
    assertEquals(FaceFailureReason.NO_FACE_FOUND, session.reason)
    assertTrue(session.previousEnrollmentUsable)
  }

  @Test
  fun nothing_is_shown_while_no_portrait_failed() {
    assertFalse(FaceRecoverySession().visible)
  }

  // ---- 091: reconnect the source ----------------------------------------------------------------

  @Test
  fun a_new_clip_without_media_does_not_need_recovery() {
    assertFalse(MissingSourceSession().missingMediaVisible)
    assertFalse(MissingSourceSession(missingUri = " ").missingMediaVisible)
  }

  @Test
  fun a_missing_source_is_recovered_through_a_picker_in_place() {
    val missing = MissingSourceSession(
      stage = MissingSourceStage.MISSING,
      missingUri = "file:///media/gone.mp4",
      sourceTrim = SourceTrim(0L, 12_000L),
    )

    assertTrue(missing.missingMediaVisible)

    val picking = missing.startPicking()

    assertEquals(MissingSourceStage.PICKING_REPLACEMENT, picking.stage)
    assertTrue("The missing-media state stays visible while a replacement is chosen", picking.missingMediaVisible)
  }

  @Test
  fun the_missing_media_state_stays_visible_until_the_clip_is_repaired_or_the_source_is_removed() {
    val missing = MissingSourceSession(
      missingUri = "file:///media/gone.mp4",
      sourceTrim = SourceTrim(0L, 12_000L),
    )

    assertTrue(missing.missingMediaVisible)
    assertTrue("Keeping editing does not repair the source", missing.keepEditing().missingMediaVisible)

    val repaired = missing.startPicking()
      .replacementChosen("file:///media/new.mp4", durationMs = 12_000L, compatible = true)
      .acceptPreview()
    assertEquals(MissingSourceStage.REPAIRED, repaired.stage)
    assertFalse(repaired.missingMediaVisible)

    val removed = missing.removeSource()
    assertEquals(MissingSourceStage.REMOVED, removed.stage)
    assertFalse(removed.missingMediaVisible)
  }

  @Test
  fun a_replacement_is_previewed_before_the_timing_changes() {
    val previewing = MissingSourceSession(
      missingUri = "file:///media/gone.mp4",
      sourceTrim = SourceTrim(0L, 12_000L),
    )
      .startPicking()
      .replacementChosen("file:///media/short.mp4", durationMs = 4_000L, compatible = false)

    assertEquals(MissingSourceStage.PREVIEWING_REPLACEMENT, previewing.stage)
    assertTrue(previewing.awaitsPreviewAcceptance)
    assertNull("The timing does not change before the preview is accepted", previewing.restoredTrim)
    assertFalse(previewing.timingChanged)

    val accepted = previewing.acceptPreview()

    assertEquals(MissingSourceStage.REPAIRED, accepted.stage)
    assertTrue(accepted.timingChanged)
    assertEquals(SourceTrim(0L, 4_000L), accepted.restoredTrim)
  }

  @Test
  fun a_compatible_replacement_restores_the_source_trim() {
    val accepted = MissingSourceSession(
      missingUri = "file:///media/gone.mp4",
      sourceTrim = SourceTrim(2_000L, 12_000L),
    )
      .startPicking()
      .replacementChosen("file:///media/new.mp4", durationMs = 20_000L, compatible = true)
      .acceptPreview()

    assertTrue(accepted.trimRestored)
    assertFalse(accepted.timingChanged)
    assertEquals(SourceTrim(2_000L, 12_000L), accepted.restoredTrim)
  }

  @Test
  fun a_duration_that_was_never_measured_is_never_invented() {
    val accepted = MissingSourceSession(
      missingUri = "file:///media/gone.mp4",
      sourceTrim = SourceTrim(2_000L, 12_000L),
    )
      .startPicking()
      .replacementChosen("file:///media/new.mp4", durationMs = null, compatible = false)
      .acceptPreview()

    assertEquals(SourceTrim(2_000L, 12_000L), accepted.restoredTrim)
    assertFalse(accepted.timingChanged)
  }

  @Test
  fun an_unusable_replacement_keeps_the_missing_media_state_visible() {
    val failed = MissingSourceSession(
      missingUri = "file:///media/gone.mp4",
      sourceTrim = SourceTrim(0L, 12_000L),
    ).startPicking().fail("The file could not be read.")

    assertEquals(MissingSourceStage.MISSING, failed.stage)
    assertTrue(failed.missingMediaVisible)
    assertEquals("The file could not be read.", failed.failureReason)
  }
}
