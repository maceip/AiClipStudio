package com.clipstudio.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The second render beats of the super story, exercised on the pure session.
 */
class SecondRenderSessionTest {

  private val train = SourceAsset("train.mov", 45_000_000L, "sha256:train")

  private fun render1State(): ProjectState {
    val texts = listOf(
      "This train runs on sunshine.",
      "Even after dark.",
      "At noon, solar panels charge the batteries for later.",
      "At sunset, the train uses noon power.",
      "The sun is down.",
      "Your ride home runs on stored daylight.",
    )
    val durations = listOf(4_000_000L, 2_000_000L, 6_000_000L, 4_000_000L, 2_000_000L, 6_000_000L)
    var cursor = 0L
    val speech = texts.mapIndexed { index, _ ->
      val segment = SpeechSegment(
        "sentence-" + (index + 1),
        "sentence-" + (index + 1) + "-take-1",
        cursor,
        cursor + durations[index],
      )
      cursor += durations[index]
      segment
    }
    return ProjectState(
      projectId = "solar",
      revision = 16,
      speech = speech,
      assets = emptyList(),
      captionText = texts.mapIndexed { index, text -> "sentence-" + (index + 1) to text }.toMap(),
    )
  }

  /** The working version: a new take for sentence four, one cutaway and one headline. */
  private fun workingState(): ProjectState {
    val first = render1State()
    val retimed = EditEngine.retime(first, "sentence-4", 4_500_000L, "sentence-4-take-2")
    return retimed.copy(
      revision = 17,
      assets = listOf(train),
      captionText = retimed.captionText + ("sentence-4" to "At sunset, the train draws on stored energy."),
      shots = listOf(
        Shot(
          id = "shot-train",
          assetId = "train.mov",
          source = TimeRange(23_000_000L, 29_000_000L),
          destination = TimeRange(6_000_000L, 12_000_000L),
          layout = PresenterLayout.OVAL,
        ),
      ),
      graphics = listOf(
        Graphic(
          id = "graphic-lower-third",
          kind = GraphicKind.LOWER_THIRD,
          text = "Solar after dark",
          range = TimeRange(2_000_000L, 7_000_000L),
        ),
      ),
    )
  }

  private fun session(): SecondRenderSession = SecondRenderSession(
    projectId = "solar",
    working = workingState(),
    versions = listOf(
      RenderVersion(
        id = "version-1",
        revision = 16,
        requestId = "render1",
        state = render1State(),
        status = VersionStatus.PLAYABLE,
      ),
    ),
    activeVersionId = "version-1",
    creatorId = "maya",
  )

  @Test
  fun render1IsStillTwentyFourSecondsAndTheWorkingVersionIsTwentyFourAndAHalf() {
    val current = session()
    assertEquals(24_000_000L, current.render1()!!.durationUs)
    // The duration comes from the audio of the new take, never from an estimate.
    assertEquals(24_500_000L, current.workingDurationUs)
  }

  @Test
  fun theDifferenceIsOneNewTakeOneCutawayAndOneHeadline() {
    assertEquals(listOf("One new take", "One cutaway", "One headline"), session().difference())
  }

  @Test
  fun render2ReusesTheFiveUnchangedPerformancesAndRecompositesOnlyWhatChanged() {
    val started = session().beginRender2("render2-1")
    val version = started.version("version-2")!!
    // Only the new take is made again; the other five performances are reused.
    assertTrue(version.recomposited.contains("voice-sentence-4"))
    assertEquals(5, version.reused.count { it.startsWith("voice-") })
    assertFalse(version.recomposited.contains("voice-sentence-5"))
    // The picture and the composition are made again.
    assertTrue(version.recomposited.contains("shot-shot-train"))
    assertTrue(version.recomposited.contains("graphic-graphic-lower-third"))
    assertTrue(version.recomposited.contains("composition"))
    // The source footage is never rendered again.
    assertTrue(version.reused.contains("source-train.mov"))
  }

  @Test
  fun aRepeatedTapDoesNotStartASecondJob() {
    val once = session().beginRender2("render2-1")
    val twice = once.beginRender2("render2-1")
    assertEquals(2, twice.versions.size)
    assertEquals(once.pendingVersionId, twice.pendingVersionId)
  }

  @Test
  fun aVersionIsPlayableOnlyAfterEveryDependencyPassed() {
    val started = session().beginRender2("render2-1")
    val recomposited = started.version("version-2")!!.recomposited
    val partial = started.recordCheck(DependencyCheck(recomposited.first(), true))
    val refused = partial.completeRender2("render2-1")
    assertEquals(VersionStatus.RENDERING, refused.version("version-2")!!.status)
    assertNotNull(refused.message)

    // Earlier assets stay playable while the replacement is still being checked.
    assertTrue(refused.render1()!!.playable)

    val complete = recomposited.fold(started) { acc, assetId ->
      acc.recordCheck(DependencyCheck(assetId, true))
    }.completeRender2("render2-1")
    assertEquals(VersionStatus.PLAYABLE, complete.version("version-2")!!.status)
    assertEquals("version-2", complete.activeVersionId)
  }

  @Test
  fun aFailedRenderLeavesRender1AndTheEditableProjectIntact() {
    val failed = session().beginRender2("render2-1").failRender2("render2-1", "The encoder stopped.")
    assertEquals(VersionStatus.FAILED, failed.version("version-2")!!.status)
    assertTrue(failed.render1()!!.playable)
    assertEquals(workingState(), failed.working)
  }

  @Test
  fun aResultForASupersededRequestIsIgnored() {
    val started = session().beginRender2("render2-1")
    val ignored = started.completeRender2("render2-0")
    assertEquals(VersionStatus.RENDERING, ignored.version("version-2")!!.status)
    assertNotNull(ignored.message)
  }

  @Test
  fun retryRerunsOnlyTheDependenciesThatFailed() {
    val started = session().beginRender2("render2-1")
    val recomposited = started.version("version-2")!!.recomposited
    val checked = started
      .recordCheck(DependencyCheck(recomposited[0], true))
      .recordCheck(DependencyCheck(recomposited[1], false, "The take failed."))
      .failRender2("render2-1", "The take failed.")
    val retried = checked.retryFailedDependencies("render2-2")
    // The check that passed is kept; only the failed one has to be made again.
    assertEquals(1, retried.checks.size)
    assertTrue(retried.checks.single().passed)
    assertEquals("render2-2", retried.version("version-2")!!.requestId)
  }

  @Test
  fun comparisonIsBySentenceAnchorAfterTheDurationChanged() {
    val ready = session()
      .beginRender2("render2-1")
      .let { started ->
        started.version("version-2")!!.recomposited.fold(started) { acc, id ->
          acc.recordCheck(DependencyCheck(id, true))
        }
      }
      .completeRender2("render2-1")

    val fourth = ready.compare("sentence-4")!!
    assertEquals("At sunset, the train uses noon power.", fourth.firstText)
    assertEquals("At sunset, the train draws on stored energy.", fourth.secondText)
    assertTrue(fourth.changed)

    // The same sentence is matched by anchor, not by raw seconds: it moved half a second later.
    val fifth = ready.compare("sentence-5")!!
    assertEquals(16_000_000L, fifth.firstStartUs)
    assertEquals(16_500_000L, fifth.secondStartUs)
    assertEquals(500_000L, fifth.shiftUs)
    assertFalse(fifth.changed)
  }

  @Test
  fun selectionChangesTheActiveVersionOnlyAfterConfirmation() {
    val ready = session()
      .beginRender2("render2-1")
      .let { started ->
        started.version("version-2")!!.recomposited.fold(started) { acc, id ->
          acc.recordCheck(DependencyCheck(id, true))
        }
      }
      .completeRender2("render2-1")

    val proposed = ready.revertToOriginal()
    assertEquals("version-2", proposed.activeVersionId)
    assertEquals("version-1", proposed.proposedActiveVersionId)

    val confirmed = proposed.confirmActive()
    assertEquals("version-1", confirmed.activeVersionId)
    // Both renders are preserved.
    assertEquals(2, confirmed.versions.size)
  }

  @Test
  fun choosingTheOriginalForExportDoesNotDeleteVersion2OrUncommittedEdits() {
    val ready = session()
      .beginRender2("render2-1")
      .let { started ->
        started.version("version-2")!!.recomposited.fold(started) { acc, id ->
          acc.recordCheck(DependencyCheck(id, true))
        }
      }
      .completeRender2("render2-1")
    val chosen = ready.chooseForExport("version-1")
    assertEquals("version-1", chosen.exportVersionId)
    assertEquals(2, chosen.versions.size)
    assertEquals(workingState(), chosen.working)
  }

  @Test
  fun nothingGoesToTheGalleryBeforeExport() {
    val ready = session().beginRender2("render2-1")
    assertFalse(ready.wroteToGallery)
  }

  /** The same project once version 2 has been rendered from the working revision. */
  private fun withVersion2(): SecondRenderSession = session().copy(
    versions = session().versions + RenderVersion(
      id = "version-2",
      revision = 17,
      requestId = "render2-1",
      state = workingState(),
      status = VersionStatus.PLAYABLE,
    ),
    activeVersionId = "version-2",
  )

  @Test
  fun aCopyKeepsFootageCreatorAndTakesAndGetsItsOwnWorkingState() {
    val started = withVersion2().beginFork("version-2")
    val candidate = started.forkCandidate()!!
    assertEquals("solar-copy-2", candidate.projectId)
    assertEquals("maya", candidate.creatorId)
    // Every take that exists is preserved, including the new one.
    assertEquals(6, candidate.takeIds.size)
    assertTrue(candidate.takeIds.contains("sentence-4-take-2"))
    // The source footage is preserved, not copied into a new asset.
    assertEquals(listOf("train.mov"), candidate.sourceAssetIds)
    // The copy has its own working state.
    assertEquals("solar-copy-2", candidate.state.projectId)
    assertEquals(1, candidate.state.revision)
    // The original project is untouched by making the copy.
    assertEquals("solar", started.projectId)
    assertNull(started.cancelFork().forkSourceVersionId)
  }
}
