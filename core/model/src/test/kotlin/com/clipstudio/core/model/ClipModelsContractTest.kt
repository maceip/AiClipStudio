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

class ClipModelsContractTest {

  private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

  private fun minimalProject(
    beats: List<StoryBeat> = emptyList(),
    playbackSpeed: Float = 1.0f,
    avatarProfileId: String? = null,
  ): ClipProject = ClipProject(
    id = "clip-1",
    title = "Solar Grid Update",
    ideaPrompt = "Neighborhood microgrid cuts peak costs",
    deskTag = "ENERGY",
    status = ClipStatus.SCRIPTED,
    beats = beats,
    updatedAtEpochMs = 1_700_000_000_000L,
    playbackSpeed = playbackSpeed,
    avatarProfileId = avatarProfileId,
  )

  @Test
  fun clipProjectDefaultsPlaybackSpeedToOneAndAvatarProfileIdToNull() {
    val project = ClipProject(
      id = "clip-default",
      title = "Title",
      ideaPrompt = "Idea",
      deskTag = "BREAKING",
      status = ClipStatus.DRAFT,
      updatedAtEpochMs = 1_700_000_000_000L,
    )

    assertEquals(1.0f, project.playbackSpeed, 0.0001f)
    assertNull(project.avatarProfileId)
    assertEquals(TrimRange(0L, 28_000L), project.trimRange)
  }

  @Test
  fun clipProjectRoundTripsPlaybackSpeedAndAvatarProfileIdViaJson() {
    val original = minimalProject(
      playbackSpeed = 1.5f,
      avatarProfileId = "clip_override_1",
    )

    val encoded = json.encodeToString(original)
    val decoded = json.decodeFromString<ClipProject>(encoded)

    assertEquals(original, decoded)
    assertEquals(1.5f, decoded.playbackSpeed, 0.0001f)
    assertEquals("clip_override_1", decoded.avatarProfileId)
  }

  @Test
  fun clipProjectDeserializesLegacyJsonMissingNewFields() {
    val full = minimalProject(
      playbackSpeed = 1.25f,
      avatarProfileId = "legacy_avatar",
    )
    val jsonObject = json.encodeToJsonElement(full).jsonObject
    val legacyObject = JsonObject(
      jsonObject.filterKeys { it != "playbackSpeed" && it != "avatarProfileId" },
    )

    val decoded = json.decodeFromString<ClipProject>(legacyObject.toString())

    assertEquals(1.0f, decoded.playbackSpeed, 0.0001f)
    assertNull(decoded.avatarProfileId)
    assertEquals(full.id, decoded.id)
    assertEquals(full.title, decoded.title)
  }

  @Test
  fun clipProjectTotalDurationAndVoicedBeatCountHold() {
    val emptyBeatsProject = minimalProject(beats = emptyList())
    assertEquals(10_000L, emptyBeatsProject.totalDurationMs)
    assertEquals(0, emptyBeatsProject.voicedBeatCount)

    val beats = listOf(
      StoryBeat(
        id = "b1",
        clipId = "clip-1",
        orderIndex = 0,
        role = BeatRole.HOOK,
        headline = "Hook",
        narration = "Line 1",
        visualCue = "Studio",
        durationMs = 6_000L,
        voiceoverPath = "/tmp/b1.wav",
      ),
      StoryBeat(
        id = "b2",
        clipId = "clip-1",
        orderIndex = 1,
        role = BeatRole.CONTEXT,
        headline = "Context",
        narration = "Line 2",
        visualCue = "Map",
        durationMs = 7_500L,
        voiceoverPath = "   ",
      ),
      StoryBeat(
        id = "b3",
        clipId = "clip-1",
        orderIndex = 2,
        role = BeatRole.PROOF,
        headline = "Proof",
        narration = "Line 3",
        visualCue = "Chart",
        durationMs = 5_500L,
        voiceoverPath = null,
      ),
    )

    val voicedProject = minimalProject(beats = beats)
    assertEquals(19_000L, voicedProject.totalDurationMs)
    assertEquals(1, voicedProject.voicedBeatCount)
  }

  @Test
  fun brollKindAndOverlayKindMaintainOneToOneOverlayParity() {
    assertTrue(BrollKind.entries.contains(BrollKind.SOURCE_STAMP))

    assertTrue(BrollKind.CAMERA_CAPTURE.isMediaCapture)
    assertFalse(BrollKind.CAMERA_CAPTURE.isOverlay)
    assertNull(BrollKind.CAMERA_CAPTURE.toOverlayKind())

    assertTrue(BrollKind.MEDIA_PICKER.isMediaCapture)
    assertFalse(BrollKind.MEDIA_PICKER.isOverlay)
    assertNull(BrollKind.MEDIA_PICKER.toOverlayKind())

    val overlayKinds = listOf(
      BrollKind.LOWER_THIRD,
      BrollKind.TICKER,
      BrollKind.STAT_CARD,
      BrollKind.SOURCE_STAMP,
    )
    assertEquals(OverlayKind.entries.size, overlayKinds.size)

    overlayKinds.forEach { brollKind ->
      assertFalse(brollKind.isMediaCapture)
      assertTrue(brollKind.isOverlay)
      val overlay = brollKind.toOverlayKind()
      assertEquals(brollKind.label, overlay?.label)
      assertEquals(brollKind, overlay?.toBrollKind())
    }

    OverlayKind.entries.forEach { overlayKind ->
      assertEquals(overlayKind, overlayKind.toBrollKind().toOverlayKind())
    }
  }

  @Test
  fun brollAssetDefaultsMimeTypeAndDetectsImageMedia() {
    val defaultAsset = BrollAsset(
      id = "broll-1",
      title = "Street Cam",
      kind = BrollKind.MEDIA_PICKER,
      durationMs = 4_000L,
      mediaUri = "content://media/1",
    )
    assertNull(defaultAsset.mimeType)
    assertFalse(defaultAsset.isImageMedia)

    val pngAsset = defaultAsset.copy(mimeType = "image/png")
    assertTrue(pngAsset.isImageMedia)

    val uppercaseJpegAsset = defaultAsset.copy(mimeType = "IMAGE/JPEG")
    assertTrue(uppercaseJpegAsset.isImageMedia)

    val videoAsset = defaultAsset.copy(mimeType = "video/mp4")
    assertFalse(videoAsset.isImageMedia)

    val fullJson = json.encodeToJsonElement(pngAsset).jsonObject
    val legacyJson = JsonObject(fullJson.filterKeys { it != "mimeType" })
    val decodedLegacy = json.decodeFromString<BrollAsset>(legacyJson.toString())
    assertNull(decodedLegacy.mimeType)
    assertFalse(decodedLegacy.isImageMedia)
  }
}
