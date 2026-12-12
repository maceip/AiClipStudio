package com.clipstudio.navigation

import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Entry 073: "Edit a copy" creates a new project from the exact delivered revision. */
class ProjectForkTest {

  private fun source() = ClipProject(
    id = "solar",
    title = "Solar after dark",
    ideaPrompt = "How can a train run on sunlight after dark?",
    deskTag = "CLIMATE",
    status = ClipStatus.RENDERED,
    beats = listOf(
      StoryBeat(id = "beat-1", clipId = "solar", orderIndex = 0, role = com.clipstudio.core.model.BeatRole.HOOK, headline = "Hook", narration = "This train runs on sunshine.", visualCue = "", durationMs = 2_000L),
      StoryBeat(id = "beat-2", clipId = "solar", orderIndex = 1, role = com.clipstudio.core.model.BeatRole.CONTEXT, headline = "Context", narration = "At noon, solar panels charge the batteries.", visualCue = "", durationMs = 4_000L),
    ),
    trimRange = TrimRange(startMs = 0L, endMs = 6_000L),
    sourceVideoUri = "content://media/external/video/media/42",
    voiceoverPath = "/data/voice/solar.wav",
    attachedOverlayIds = listOf("overlay-lower-third-breaking"),
    accentSeed = 7,
    updatedAtEpochMs = 1_000L,
  )

  @Test
  fun theCopyIsANewDraftProjectAndTheOriginalIsUntouched() {
    val original = source()
    val copy = ProjectFork.fork(original, newId = "clip_copy1", nowEpochMs = 2_000L)

    assertEquals("clip_copy1", copy.id)
    assertNotEquals(original.id, copy.id)
    assertEquals(ClipStatus.DRAFT, copy.status)
    assertEquals("Solar after dark copy", copy.title)

    // The original keeps its identity, its earned status and its timestamp.
    assertEquals("solar", original.id)
    assertEquals(ClipStatus.RENDERED, original.status)
    assertEquals(1_000L, original.updatedAtEpochMs)
  }

  @Test
  fun theCopyCarriesTheSameScriptAndItsOwnBeatIds() {
    val original = source()
    val copy = ProjectFork.fork(original, newId = "clip_copy1", nowEpochMs = 2_000L)

    assertEquals(original.beats.map { it.narration }, copy.beats.map { it.narration })
    assertTrue(copy.beats.all { it.clipId == "clip_copy1" })
    assertTrue(copy.beats.none { beat -> original.beats.any { it.id == beat.id } })
  }
}
