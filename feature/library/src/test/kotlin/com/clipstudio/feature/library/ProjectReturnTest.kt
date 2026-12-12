package com.clipstudio.feature.library

import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of entry 074 (find a project again) and entry 075 (delete deliberately).
 *
 * These are plain JVM tests: the rules carry no Android dependency.
 */
class ProjectReturnTest {

  // ---- 074: the next useful action ------------------------------------------------------------

  @Test
  fun aDraftResumesWriting() {
    val plan = projectReturnPlan(clip(id = "draft", status = ClipStatus.DRAFT))

    assertEquals(ProjectReturnAction.OPEN_DRAFT, plan.action)
    assertEquals("Open draft", plan.label)
    assertFalse("A draft has no file to share", plan.offersShare)
  }

  @Test
  fun unfinishedWorkResumesEditing() {
    val scripted = projectReturnPlan(clip(id = "scripted", status = ClipStatus.SCRIPTED))
    val voiced = projectReturnPlan(clip(id = "voiced", status = ClipStatus.VOICED))

    assertEquals(ProjectReturnAction.RESUME_EDIT, scripted.action)
    assertEquals("Resume edit", scripted.label)
    assertFalse(scripted.offersShare)
    assertEquals(ProjectReturnAction.RESUME_EDIT, voiced.action)
    assertEquals("Resume edit", voiced.label)
    assertFalse(voiced.offersShare)
  }

  @Test
  fun aFinishedFileOffersWatchAndShare() {
    val ready = projectReturnPlan(clip(id = "ready", status = ClipStatus.READY))
    val rendered = projectReturnPlan(clip(id = "rendered", status = ClipStatus.RENDERED))

    assertEquals(ProjectReturnAction.WATCH_EXPORT, ready.action)
    assertEquals("Watch export", ready.label)
    assertTrue(ready.offersShare)
    assertEquals(ProjectReturnAction.WATCH_EXPORT, rendered.action)
    assertEquals("Watch export", rendered.label)
    assertTrue(rendered.offersShare)
  }

  // ---- 074: the search ------------------------------------------------------------------------

  @Test
  fun theSearchFindsTheTitle() {
    val clip = clip(id = "solar", title = "City Rail Shifts to Solar Storage", status = ClipStatus.READY)

    assertTrue(ProjectSearch.matches(clip, "Solar Storage"))
    assertTrue(ProjectSearch.matches(clip, "solar"))
    assertFalse(ProjectSearch.matches(clip, "night markets"))
  }

  @Test
  fun theSearchFindsTheSpokenText() {
    val clip = clip(
      id = "spoken",
      title = "Night markets reopen Main Street",
      status = ClipStatus.VOICED,
      beats = listOf(
        beat(clipId = "spoken", index = 0, narration = "Four blocks of empty commuter asphalt became the busiest dining stretch."),
      ),
    )

    assertTrue(ProjectSearch.matches(clip, "busiest dining stretch"))
    assertTrue(ProjectSearch.matches(clip, "commuter asphalt"))
    assertFalse(ProjectSearch.matches(clip, "solar arrays"))
  }

  @Test
  fun theSearchFindsAPhraseSplitAcrossTwoBeats() {
    val clip = clip(
      id = "split",
      title = "Where the night bus gets its power",
      status = ClipStatus.VOICED,
      beats = listOf(
        beat(clipId = "split", index = 0, narration = "Every downtown express runs on stored daytime solar"),
        beat(clipId = "split", index = 1, narration = "storage, long after the sun has gone down."),
      ),
    )

    assertTrue(
      "A sentence that runs across two beats is one phrase",
      ProjectSearch.matches(clip, "solar storage"),
    )
    assertTrue(ProjectSearch.matches(clip, "solarstorage"))
  }

  @Test
  fun theSearchIgnoresCaseAndExtraSpace() {
    val clip = clip(
      id = "case",
      title = "Night markets",
      status = ClipStatus.VOICED,
      beats = listOf(beat(clipId = "case", index = 0, narration = "Thirty eight independent stalls drew nine thousand walkers.")),
    )

    assertTrue(ProjectSearch.matches(clip, "  THIRTY   eight  "))
    assertTrue(ProjectSearch.matches(clip, "stalls drew"))
  }

  @Test
  fun aBlankSearchFindsEveryProject() {
    val clip = clip(id = "any", title = "Anything", status = ClipStatus.DRAFT)

    assertTrue(ProjectSearch.matches(clip, ""))
    assertTrue(ProjectSearch.matches(clip, "   "))
    assertEquals(1, ProjectSearch.matching(listOf(clip), "").size)
  }

  @Test
  fun theLibraryFiltersByTheSpokenText() {
    val clips = listOf(
      clip(id = "draft", title = "Solar after dark", status = ClipStatus.DRAFT),
      clip(
        id = "spoken",
        title = "Night markets reopen Main Street",
        status = ClipStatus.VOICED,
        beats = listOf(beat(clipId = "spoken", index = 0, narration = "The trains run on stored daytime solar power.")),
      ),
    )

    val state = LibraryUiState(clips = clips, searchQuery = "stored daytime solar", isLoading = false)

    assertEquals(1, state.filteredClips.size)
    assertEquals("spoken", state.filteredClips.first().id)
  }

  // ---- 075: the scope of a deletion ------------------------------------------------------------

  @Test
  fun theScopeNamesTheProject() {
    val scope = projectDeleteScope(clip(id = "named", title = "City Rail Shifts to Solar Storage"))

    assertEquals("City Rail Shifts to Solar Storage", scope.projectTitle)
    assertEquals("Remove this draft and its takes?", scope.heading)
  }

  @Test
  fun theScopeStatesWhatIsRemovedAndWhatSurvives() {
    val scope = projectDeleteScope(
      clip(
        id = "scope",
        title = "City Rail Shifts to Solar Storage",
        status = ClipStatus.VOICED,
        beats = listOf(
          beat(clipId = "scope", index = 0, narration = "One."),
          beat(clipId = "scope", index = 1, narration = "Two."),
          beat(clipId = "scope", index = 2, narration = "Three."),
        ),
      ),
    )

    assertTrue(
      "The scope says the draft and its takes are removed: ${scope.removedSummary}",
      scope.removedSummary.contains("draft") && scope.removedSummary.contains("3 takes"),
    )
    assertTrue(
      "The scope says gallery copies stay: ${scope.survivingSummary}",
      scope.survivingSummary.contains("Gallery copies"),
    )
    assertTrue(
      "The scope says the shared creator profile survives: ${scope.survivingSummary}",
      scope.survivingSummary.contains("creator profile"),
    )
    assertTrue(
      "The scope says other projects survive: ${scope.survivingSummary}",
      scope.survivingSummary.contains("other projects"),
    )
  }

  @Test
  fun theScopeReportsRunningWorkWithoutStoppingIt() {
    val idle = projectDeleteScope(clip(id = "idle", title = "Idle"), hasActiveWork = false)
    val running = projectDeleteScope(clip(id = "running", title = "Running"), hasActiveWork = true)

    assertFalse(idle.hasActiveWork)
    assertTrue(idle.activeWorkSummary.contains("stops only after you confirm"))
    assertTrue(running.hasActiveWork)
    assertTrue(running.activeWorkSummary.contains("still running"))
    assertTrue(running.activeWorkSummary.contains("stops only after you confirm"))
  }

  @Test
  fun keepingTheProjectAuthorisesNothing() {
    val effects = ProjectDeleteDecision.Keep.effects()

    assertFalse("Keeping must not remove the project", effects.deleteProject)
    assertFalse("Keeping must not stop running work", effects.stopActiveWork)
  }

  @Test
  fun confirmingRemovesTheProjectAndStopsRunningWork() {
    val scope = projectDeleteScope(clip(id = "confirmed", title = "Confirmed"), hasActiveWork = true)
    val effects = ProjectDeleteDecision.Confirm(scope).effects()

    assertTrue(effects.deleteProject)
    assertTrue("Running work stops only after the confirmation", effects.stopActiveWork)
  }

  @Test
  fun confirmingWithoutRunningWorkStopsNothing() {
    val scope = projectDeleteScope(clip(id = "quiet", title = "Quiet"), hasActiveWork = false)
    val effects = ProjectDeleteDecision.Confirm(scope).effects()

    assertTrue(effects.deleteProject)
    assertFalse(effects.stopActiveWork)
  }

  // ---- fixtures ----------------------------------------------------------------------------------

  private fun clip(
    id: String,
    status: ClipStatus = ClipStatus.SCRIPTED,
    title: String = "A project",
    beats: List<StoryBeat> = emptyList(),
  ): ClipProject = ClipProject(
    id = id,
    title = title,
    ideaPrompt = "",
    deskTag = "",
    status = status,
    beats = beats,
    trimRange = TrimRange(startMs = 0L, endMs = 20_000L),
  )

  private fun beat(
    clipId: String,
    index: Int,
    narration: String,
    headline: String = "",
  ): StoryBeat = StoryBeat(
    id = "beat-${clipId}-${index}",
    clipId = clipId,
    orderIndex = index,
    role = BeatRole.CONTEXT,
    headline = headline,
    narration = narration,
    visualCue = "",
  )
}
