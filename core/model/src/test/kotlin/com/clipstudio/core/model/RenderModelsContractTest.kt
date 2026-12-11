package com.clipstudio.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderModelsContractTest {

  private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

  @Test
  fun renderJobDefaultsPlaybackSpeedToOneAndQueuedStatus() {
    val job = RenderJob(
      id = "job-1",
      clipId = "clip-1",
      clipTitle = "Solar Update",
      createdAtEpochMs = 1_700_000_000_000L,
    )

    assertEquals(1.0f, job.playbackSpeed, 0.0001f)
    assertEquals(RenderStatus.QUEUED, job.status)
    assertEquals(0, job.progressPercent)
    assertEquals(ExportResolution.HD_1080_VERTICAL, job.resolution)
    assertEquals(ExportFrameRate.FPS_30, job.frameRate)
    assertNull(job.workRequestId)
    assertNull(job.outputPath)
    assertNull(job.errorMessage)
  }

  @Test
  fun renderJobRoundTripsCustomPlaybackSpeedViaJson() {
    val original = RenderJob(
      id = "job-2",
      clipId = "clip-2",
      clipTitle = "Transit Fast Brief",
      status = RenderStatus.COMPLETED,
      progressPercent = 100,
      resolution = ExportResolution.SQUARE_1080,
      frameRate = ExportFrameRate.FPS_60,
      outputPath = "/data/user/0/com.clipstudio/files/exports/job-2.mp4",
      createdAtEpochMs = 1_700_000_000_000L,
      playbackSpeed = 1.25f,
    )

    val encoded = json.encodeToString(original)
    val decoded = json.decodeFromString<RenderJob>(encoded)

    assertEquals(original, decoded)
    assertEquals(1.25f, decoded.playbackSpeed, 0.0001f)
  }

  @Test
  fun renderJobDeserializesLegacyJsonMissingPlaybackSpeed() {
    val full = RenderJob(
      id = "job-legacy",
      clipId = "clip-legacy",
      clipTitle = "Legacy Export",
      createdAtEpochMs = 1_700_000_000_000L,
      playbackSpeed = 1.5f,
    )
    val jsonObj = json.encodeToJsonElement(full).jsonObject
    val legacyObj = JsonObject(jsonObj.filterKeys { it != "playbackSpeed" })

    val decoded = json.decodeFromString<RenderJob>(legacyObj.toString())

    assertEquals(1.0f, decoded.playbackSpeed, 0.0001f)
    assertEquals(full.id, decoded.id)
    assertEquals(full.clipTitle, decoded.clipTitle)
  }

  @Test
  fun studioSettingsDefaultsMatchBroadcastPreset() {
    val settings = StudioSettings()

    assertEquals(ThemeMode.SYSTEM, settings.themeMode)
    assertFalse(settings.dynamicColorEnabled)
    assertEquals(MotionPreference.EXPRESSIVE, settings.motionPreference)
    assertEquals(LlmBackend.GPU, settings.preferredBackend)
    assertEquals(ExportResolution.HD_1080_VERTICAL, settings.defaultResolution)
    assertEquals(ExportFrameRate.FPS_30, settings.defaultFrameRate)
    assertTrue(settings.autoCaptionsEnabled)
    assertTrue(settings.burnInLowerThird)
  }

  @Test
  fun studioSettingsRoundTripsCustomConfigurationViaJson() {
    val custom = StudioSettings(
      themeMode = ThemeMode.DARK,
      dynamicColorEnabled = true,
      motionPreference = MotionPreference.REDUCED,
      preferredBackend = LlmBackend.CPU,
      defaultResolution = ExportResolution.HD_1080_LANDSCAPE,
      defaultFrameRate = ExportFrameRate.FPS_60,
      autoCaptionsEnabled = false,
      burnInLowerThird = false,
    )

    val decoded = json.decodeFromString<StudioSettings>(json.encodeToString(custom))
    assertEquals(custom, decoded)
  }
}
