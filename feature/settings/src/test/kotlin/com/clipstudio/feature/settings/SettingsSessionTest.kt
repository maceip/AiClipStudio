package com.clipstudio.feature.settings

import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.SpeechEnginePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of entry 082: change a default.
 */
class SettingsSessionTest {

  @Test
  fun standaloneEntryReturnsToItsTabWithQueryAndScrollIntact() {
    val session = SettingsSession(
      entry = SettingsEntryContext.standalone(
        originRoute = "home",
        returnLabel = "Back to Home",
        query = "solar",
        scrollIndex = 4,
        scrollOffsetPx = 120,
      ),
    )

    val returned = session.returnContext()
    assertEquals("home", returned.originRoute)
    assertEquals("solar", returned.query)
    assertEquals(4, returned.scrollIndex)
    assertEquals(120, returned.scrollOffsetPx)
  }

  @Test
  fun standaloneEntryNeverInventsAProject() {
    val session = SettingsSession(entry = SettingsEntryContext.standalone())

    assertNull(session.entry.projectId)
    assertNull(session.returnRequest().projectId)
    assertNull(session.returnContext().projectId)
  }

  @Test(expected = IllegalArgumentException::class)
  fun aStandaloneEntryCannotCarryAProject() {
    SettingsEntryContext(
      origin = SettingsOrigin.STANDALONE,
      originRoute = "home",
      returnLabel = "Back to Home",
      projectId = "clip-1",
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun everyDetourNamesItsReturn() {
    SettingsEntryContext(
      origin = SettingsOrigin.STANDALONE,
      originRoute = "home",
      returnLabel = "",
    )
  }

  @Test
  fun aProjectRequestReturnsToItsExactSelection() {
    val session = SettingsSession(
      entry = SettingsEntryContext.forProject(
        projectId = "clip-solar",
        revisionId = "rev-16",
        returnLabel = "Return to sentence 4",
        selectionStart = 12,
        selectionEnd = 40,
        scrollIndex = 2,
      ),
    )

    val request = session.returnRequest()
    assertEquals("clip-solar", request.projectId)
    assertEquals("rev-16", request.revisionId)
    assertEquals(12, request.selectionStart)
    assertEquals(40, request.selectionEnd)
    assertEquals("Return to sentence 4", request.returnLabel)
    assertTrue(request.durable)
  }

  @Test
  fun changingADefaultAffectsFutureWorkOnly() {
    val session = SettingsSession(
      entry = SettingsEntryContext.forProject("clip-solar", "rev-16"),
      savedPerformance = SavedPerformance(
        projectId = "clip-solar",
        revisionId = "rev-16",
        beatId = "beat-1",
        voiceoverPath = "voices/beat-1.wav",
      ),
    )

    val changed = session.changeSpeechEngine(SpeechEnginePreference.QWEN3_TTS)

    assertEquals(SpeechEnginePreference.QWEN3_TTS, changed.choice.engine)
    // The clip and its saved performance are untouched.
    assertEquals(session.savedPerformance, changed.savedPerformance)
    assertFalse(changed.canApplyToClip)
  }

  @Test
  fun aDefaultIsAppliedToTheClipOnlyWhenItIsAskedFor() {
    val session = SettingsSession(entry = SettingsEntryContext.forProject("clip-solar", "rev-16"))
    assertTrue(session.canApplyToClip)

    val applied = session.applySpeechEngineToClip(SpeechEnginePreference.MING_3_0)

    assertEquals(OperationPhase.PENDING, applied.operation?.phase)
    assertEquals(SpeechEnginePreference.MING_3_0, applied.choice.engine)
    assertNotNull(applied.operation?.verb)
  }

  @Test
  fun aNewDefaultNeverRewritesASavedPerformance() {
    val saved = SavedPerformance(
      projectId = "clip-solar",
      revisionId = "rev-16",
      beatId = "beat-1",
      voiceoverPath = "voices/beat-1.wav",
    )
    val session = SettingsSession(
      entry = SettingsEntryContext.forProject("clip-solar", "rev-16"),
      savedPerformance = saved,
    )

    val applied = session.applySpeechEngineToClip(SpeechEnginePreference.QWEN3_TTS)

    assertEquals(saved, applied.savedPerformance)
    assertNull(applied.operation)
    assertTrue(applied.message?.contains("already has a saved voice") == true)
  }

  @Test
  fun aFailedApplyKeepsThePreviousChoiceAndOffersARetry() {
    val session = SettingsSession(entry = SettingsEntryContext.forProject("clip-solar", "rev-16"))
    val applying = session.applySpeechEngineToClip(SpeechEnginePreference.MING_3_0)

    val failed = applying.applyFailed("The engine could not be loaded.")

    assertEquals(OperationPhase.FAILED, failed.operation?.phase)
    assertTrue(failed.operation?.allows(com.clipstudio.core.model.OperationAction.RETRY) == true)
    assertEquals("The engine could not be loaded.", failed.message)
  }

  @Test
  fun theCaptionsAndAspectDefaultsAreForFutureWorkToo() {
    val session = SettingsSession()

    val captions = session.setCaptions(false)
    val aspect = captions.setAspectRatio(ExportResolution.SQUARE_1080)

    assertFalse(aspect.captionsEnabled)
    assertEquals(ExportResolution.SQUARE_1080, aspect.aspectRatio)
    assertTrue(aspect.message?.contains("Future") == true)
  }
}
