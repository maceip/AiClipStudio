package com.clipstudio.feature.spark

import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.StoryBeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The contracts of the two other entry points, 076 and 080.
 *
 * Everything here is pure: the rule for a second project, the one repair a missing dependency
 * needs, and the scripted project an external request saved.
 */
class SparkEntryPointsTest {

  // ---- 076 · Make the next clip ------------------------------------------------------

  @Test
  fun aSecondProjectStartsWithTheSavedCreatorAndNeverWithThePreviousWords() {
    val previous = SparkPreviousProject(
      projectId = "clip_old",
      ideaInput = "Solar ferries hit harbor",
      clipTitle = "Solar ferries hit harbor",
      beats = listOf(beat("b1", "This train runs on sunshine.")),
      sourceVideoUri = "content://media/external/old.mp4",
    )

    val draft = SparkNextProject.start("clip_new", "creator_default", previous)

    assertEquals("clip_new", draft.projectId)
    assertEquals("creator_default", draft.creatorId)
    assertEquals("", draft.ideaInput)
    assertEquals("", draft.clipTitle)
    assertTrue(draft.beats.isEmpty())
    assertNull(draft.sourceVideoUri)
    assertTrue(draft.hasFreshMedia)
  }

  @Test
  fun aSecondProjectCarriesNoRecordedAudioAndNoCreatorWhenThereIsNone() {
    val previous = SparkPreviousProject(
      projectId = "clip_old",
      beats = listOf(beat("b1", "Narration.", voiceoverPath = "/tmp/take-1.wav")),
    )

    val draft = SparkNextProject.start("clip_new", null, previous)

    assertNull(draft.creatorId)
    assertTrue(draft.hasFreshMedia)
    assertTrue(draft.beats.all { it.voiceoverPath.isNullOrBlank() })
  }

  @Test
  fun aMissingWritingModelOpensOnlyTheModelRepair() {
    val repair = SparkEntryPlan.repairFor(hasSavedCreator = true, hasWritingModel = false)

    assertNotNull(repair)
    assertEquals(SparkEntryDependency.WRITING_MODEL, repair!!.dependency)
    assertEquals(SparkRepairRoute.AI_MODELS, repair.route)
    assertEquals(SparkEntryPlan.NEXT_CLIP_RETURN_LABEL, repair.returnLabel)
  }

  @Test
  fun aMissingCreatorOpensOnlyTheCreatorRepairAndTheReturnComesBack() {
    val repair = SparkEntryPlan.repairFor(hasSavedCreator = false, hasWritingModel = true)

    assertNotNull(repair)
    assertEquals(SparkEntryDependency.CREATOR_VOICE, repair!!.dependency)
    assertEquals(SparkRepairRoute.CREATOR_SETUP, repair.route)
    assertTrue(repair.returnLabel.isNotBlank())
  }

  @Test
  fun aSavedCreatorAndAReadyModelNeedNoRepairAtAll() {
    assertNull(SparkEntryPlan.repairFor(hasSavedCreator = true, hasWritingModel = true))
  }

  // ---- 080 · Start from an Android request --------------------------------------------

  @Test
  fun theAppFunctionEntryReadsTheExactSavedProjectAndStartsNoWork() {
    val clip = ClipProject(
      id = "clip_external",
      title = "Harbor ferries go electric",
      ideaPrompt = "Harbor ferries go electric",
      deskTag = "CLIMATE",
      status = ClipStatus.SCRIPTED,
      beats = listOf(beat("b1", "The first electric ferry leaves at dawn.")),
    )

    val entry = SparkAppFunctionEntry.of(clip)

    assertEquals("clip_external", entry.clipId)
    assertEquals("Harbor ferries go electric", entry.title)
    assertEquals("CLIMATE", entry.deskTag)
    assertEquals(1, entry.beats.size)
    // A scripted project only: nothing was recorded, exported or shared.
    assertTrue(entry.isScriptOnly)
    assertNull(clip.voiceoverPath)
    assertEquals(ClipStatus.SCRIPTED, clip.status)
  }

  private fun beat(id: String, narration: String, voiceoverPath: String? = null) = StoryBeat(
    id = id,
    clipId = "clip",
    orderIndex = 0,
    role = BeatRole.HOOK,
    headline = "Headline",
    narration = narration,
    visualCue = "Cue",
    voiceoverPath = voiceoverPath,
  )
}
