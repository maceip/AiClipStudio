package com.clipstudio.feature.settings

import com.clipstudio.core.model.OperationPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of entry 085: return after an update.
 */
class UpdateSessionTest {

  @Test
  fun theDraftIsSavedBeforeTheInstallationIsAskedFor() {
    val session = UpdateSession(installedVersion = "1.0.0")

    val asking = session.requestInstallPermission(projectId = "clip-solar", revisionId = "rev-16")

    assertNotNull(asking.checkpoint)
    assertEquals("clip-solar", asking.checkpoint?.projectId)
    assertEquals("rev-16", asking.checkpoint?.revisionId)
    assertTrue(asking.draftSaved)
    assertEquals(UpdatePhase.PERMISSION_REQUIRED, asking.phase)
  }

  @Test
  fun thePermissionIsResolvedBackToTheRequestThatAskedForIt() {
    val asking = UpdateSession().requestInstallPermission()

    val granted = asking.permissionResolved(UpdateSession.PERMISSION_REQUEST_ID, true)

    assertTrue(granted.permissionGranted == true)
    assertEquals(UpdatePhase.READY_TO_INSTALL, granted.phase)
  }

  @Test
  fun aPermissionAnswerForAnotherRequestIsIgnored() {
    val asking = UpdateSession().requestInstallPermission()

    val ignored = asking.permissionResolved("another-request", true)

    assertNull(ignored.permissionGranted)
    assertEquals(UpdatePhase.PERMISSION_REQUIRED, ignored.phase)
    assertTrue(ignored.message?.contains("ignored") == true)
  }

  @Test
  fun aRefusedPermissionKeepsTheDraftAndOffersARetry() {
    val asking = UpdateSession().requestInstallPermission(projectId = "clip-solar", revisionId = "rev-16")

    val refused = asking.permissionResolved(UpdateSession.PERMISSION_REQUEST_ID, false)

    assertEquals(UpdatePhase.FAILED, refused.phase)
    assertTrue(refused.draftSaved)
    assertEquals(OperationPhase.FAILED, refused.operation?.phase)
    assertTrue(refused.operation?.allows(com.clipstudio.core.model.OperationAction.RETRY) == true)
  }

  @Test
  fun theSavedCheckpointIsReopenedAfterARestart() {
    val saved = UpdateSession().saveDraft("clip-solar", "rev-16", savedAtMs = 42L)

    val restarted = saved.restartDetected()

    assertTrue(restarted.resumedAfterRestart)
    assertEquals("clip-solar", restarted.checkpoint?.projectId)
    assertEquals(42L, restarted.checkpoint?.savedAtMs)
    assertEquals(UpdatePhase.READY_TO_INSTALL, restarted.phase)
  }

  @Test
  fun backNeverCancelsTheUpdate() {
    val downloading = UpdateSession()
      .updateAvailable("1.2.0")
      .downloadStarted()
      .downloadProgress(0.4f)

    val left = downloading.leave()

    assertEquals(UpdatePhase.DOWNLOADING, left.phase)
    assertEquals(0.4f, left.downloadProgress)
    assertNotNull(left.operation)
  }

  @Test
  fun theSystemInstallerIsAskedForAndNothingMoreIsClaimed() {
    val ready = UpdateSession()
      .saveDraft("clip-solar", "rev-16", savedAtMs = 1L)
      .requestInstallPermission()
      .permissionResolved(UpdateSession.PERMISSION_REQUEST_ID, true)

    val requested = ready.installRequested()

    assertEquals(UpdatePhase.INSTALL_REQUESTED, requested.phase)
    assertTrue(requested.draftSaved)
    assertTrue(requested.message?.contains("saved") == true)
  }

  @Test
  fun aFailedDownloadKeepsTheSavedDraft() {
    val saved = UpdateSession().saveDraft("clip-solar", "rev-16", savedAtMs = 1L)

    val failed = saved.failed("The download did not finish.")

    assertEquals(UpdatePhase.FAILED, failed.phase)
    assertTrue(failed.draftSaved)
    assertFalse(failed.operation?.allows(com.clipstudio.core.model.OperationAction.CANCEL) == true)
  }
}
