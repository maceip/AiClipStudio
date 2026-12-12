package com.clipstudio.feature.editor

import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord

/**
 * Second render: entries 062 to 067 of the view directory.
 *
 * The rules this file owns:
 *
 * * Render 2 reuses the unchanged performances and composites only what changed; the five
 *   unchanged sentences are never rendered again;
 * * the duration of a version comes from the measured audio, never from an estimate;
 * * a new revision is written and the known-good video is never overwritten;
 * * a version only becomes playable once every dependency it needs has passed its check, and
 *   until then the earlier version keeps playing;
 * * a failed render leaves Render 1 and the editable project intact;
 * * comparison is by sentence anchor, never by raw seconds, because the duration changed;
 * * choosing a version for export never deletes the other version or uncommitted edits;
 * * export stays a separate explicit decision: nothing here ever writes to the gallery;
 * * a result that arrives for a superseded request is ignored.
 */
enum class SecondRenderStep {
  /** 062 - review the difference. */
  REVISION,

  /** 063 - Render 2 begins. */
  RENDER2,

  /** 064 - watch the finished change. */
  SECOND,

  /** 065 - compare matching moments. */
  COMPARE,

  /** 066 - revisit the original. */
  ORIGINAL,

  /** 067 - start a second interpretation. */
  ANOTHER,
}

enum class VersionStatus {
  /** The version is being composited. It is not playable yet. */
  RENDERING,

  /** Every dependency passed its check, so the version can be played. */
  PLAYABLE,

  /** The render failed. The earlier version and the editable project are untouched. */
  FAILED,
}

/** One rendered version of the project. Versions are never overwritten. */
data class RenderVersion(
  val id: String,
  /** The project revision this version was rendered from. */
  val revision: Int,
  /** The request this version was rendered for; a result for any other request is stale. */
  val requestId: String,
  /** The composition this version shows. */
  val state: ProjectState,
  val status: VersionStatus,
  /** The rendered assets that had to be made again. */
  val recomposited: List<String> = emptyList(),
  /** The rendered assets that were reused unchanged. */
  val reused: List<String> = emptyList(),
  val failure: String? = null,
) {
  /** Measured from the audio of this version. */
  val durationUs: Long get() = state.durationUs

  val playable: Boolean get() = status == VersionStatus.PLAYABLE
}

/** One dependency a version needs before it may be called playable. */
data class DependencyCheck(val assetId: String, val passed: Boolean, val failure: String? = null)

/** The same sentence in two versions, matched by anchor rather than by seconds. */
data class SentenceComparison(
  val sentenceId: String,
  val firstText: String,
  val secondText: String,
  val firstStartUs: Long,
  val secondStartUs: Long,
  val firstDurationUs: Long,
  val secondDurationUs: Long,
) {
  val changed: Boolean get() = firstText != secondText || firstDurationUs != secondDurationUs

  /** How far the sentence moved between the two versions. */
  val shiftUs: Long get() = secondStartUs - firstStartUs
}

/** A copy of a version, with its own working state. */
data class ForkedProject(
  val projectId: String,
  val state: ProjectState,
  val creatorId: String?,
  /** Every take that exists, preserved in the copy. */
  val takeIds: List<String>,
  val sourceAssetIds: List<String>,
)

/**
 * The whole second render surface.
 *
 * [working] is the editable project; [versions] are the rendered versions, oldest first. Render 1
 * is always the first version and is never replaced.
 */
data class SecondRenderSession(
  val projectId: String,
  val working: ProjectState,
  val versions: List<RenderVersion>,
  val activeVersionId: String,
  val step: SecondRenderStep = SecondRenderStep.REVISION,
  /** The version currently being composited, if any. */
  val pendingVersionId: String? = null,
  val checks: List<DependencyCheck> = emptyList(),
  /** The version the person is considering making active. Nothing changes until it is confirmed. */
  val proposedActiveVersionId: String? = null,
  /** The version chosen for export. Choosing one never deletes the other. */
  val exportVersionId: String? = null,
  /** The version a copy would be made from, while the choice is being made. */
  val forkSourceVersionId: String? = null,
  val creatorId: String? = null,
  val message: String? = null,
  val operation: OperationRecord? = null,
) {

  fun version(id: String?): RenderVersion? = versions.firstOrNull { it.id == id }

  fun activeVersion(): RenderVersion? = version(activeVersionId)

  /** Render 1. It stays available for as long as the project exists. */
  fun render1(): RenderVersion? = versions.firstOrNull()

  fun pendingVersion(): RenderVersion? = version(pendingVersionId)

  /** The duration of the working version, measured from its audio. */
  val workingDurationUs: Long get() = working.durationUs

  /**
   * Export is a separate explicit decision. This session never writes a file to the gallery.
   */
  val wroteToGallery: Boolean get() = false

  // ---- navigation -------------------------------------------------------------------------------

  fun open(step: SecondRenderStep): SecondRenderSession = copy(step = step, message = null)

  /** The actual caller always overrides a default return route. */
  fun returnedTo(step: SecondRenderStep): SecondRenderSession = copy(step = step)

  // ---- 062: the difference ----------------------------------------------------------------------

  /** What changed between Render 1 and the working version, in the creator's words. */
  fun difference(): List<String> {
    val first = render1()?.state ?: return emptyList()
    val facts = mutableListOf<String>()
    val changedSpeech = working.speech.filter { segment ->
      val before = first.segment(segment.sentenceId)
      before == null || before.takeId != segment.takeId || before.durationUs != segment.durationUs
    }
    if (changedSpeech.isNotEmpty()) {
      facts += if (changedSpeech.size == 1) "One new take" else changedSpeech.size.toString() + " new takes"
    }
    val newShots = working.shots.filter { first.shot(it.id) == null }
    if (newShots.isNotEmpty()) {
      facts += if (newShots.size == 1) "One cutaway" else newShots.size.toString() + " cutaways"
    }
    val newGraphics = working.graphics.filter { first.graphic(it.id) == null }
    if (newGraphics.isNotEmpty()) {
      facts += if (newGraphics.size == 1) "One headline" else newGraphics.size.toString() + " headlines"
    }
    return facts
  }

  /**
   * The performances whose take did not change. A performance that only moved because an earlier
   * sentence changed length is still reused: only the composition has to be made again.
   */
  fun reusedPerformances(): List<String> = render1()?.let { first ->
    working.speech
      .filter { segment -> !changedTakes(first.state, working).contains(segment.sentenceId) }
      .map { "voice-" + it.sentenceId }
  } ?: emptyList()

  /** The sentences whose take or measured length changed, so their performance is made again. */
  private fun changedTakes(before: ProjectState, after: ProjectState): List<String> =
    after.speech.filter { segment ->
      val earlier = before.segment(segment.sentenceId)
      earlier == null || earlier.takeId != segment.takeId || earlier.durationUs != segment.durationUs
    }.map { it.sentenceId }

  // ---- 063: Render 2 begins ---------------------------------------------------------------------

  /**
   * Starts Render 2 from the working revision.
   *
   * A new version is written; the known-good video is never overwritten. Only the assets the
   * commit invalidated are made again, and the unchanged performances are reused. A repeated tap
   * with the same request ID does not start a second job.
   */
  fun beginRender2(requestId: String, versionId: String = "version-2"): SecondRenderSession {
    if (versions.any { it.requestId == requestId }) {
      // A repeated submission produces the same job, never a duplicate.
      return copy(message = "This render is already running.")
    }
    val first = render1()?.state ?: working
    val plan = EditEngine.renderPlan(first, working)
    val changed = changedTakes(first, working)
    // Only the performances whose take changed are made again. Everything the commit invalidated
    // beyond them is picture or composition, and a changed sentence still requires the
    // composition to be made again even though the other performances are reused.
    val recomposited = plan.invalidated.filterNot { it.startsWith("voice-") } +
      changed.map { "voice-" + it }
    val reused = reusedPerformances() + plan.preserved.filterNot { it.startsWith("voice-") }
    val version = RenderVersion(
      id = versionId,
      revision = working.revision,
      requestId = requestId,
      state = working,
      status = VersionStatus.RENDERING,
      recomposited = recomposited.distinct(),
      reused = reused.distinct(),
    )
    return copy(
      versions = versions + version,
      pendingVersionId = versionId,
      checks = emptyList(),
      step = SecondRenderStep.RENDER2,
      message = "Combining the new take and footage",
      operation = OperationRecord(
        id = requestId,
        targetRevision = working.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Rendering version 2…",
        allowedActions = setOf(OperationAction.CANCEL, OperationAction.LEAVE),
        recoveryDestination = "SecondRender",
      ),
    )
  }

  /** Records the result of one dependency check. Earlier assets keep playing whatever happens. */
  fun recordCheck(check: DependencyCheck): SecondRenderSession =
    copy(checks = checks.filterNot { it.assetId == check.assetId } + check)

  /** The dependencies this version still needs before it may be called playable. */
  fun missingDependencies(): List<String> {
    val pending = pendingVersion() ?: return emptyList()
    return pending.recomposited.filter { assetId -> checks.none { it.assetId == assetId && it.passed } }
  }

  /**
   * Marks Render 2 playable, but only when every dependency it needs has passed its check and the
   * result belongs to the request that is still current.
   */
  fun completeRender2(requestId: String): SecondRenderSession {
    val pending = pendingVersion()
    if (pending == null || pending.requestId != requestId) {
      // A late result for a superseded request is ignored, including its success.
      return copy(message = "That render finished late and was ignored.")
    }
    val missing = missingDependencies()
    if (missing.isNotEmpty()) {
      return copy(message = "Checking " + missing.size.toString() + " more before this version can play.")
    }
    val updated = versions.map {
      if (it.id == pending.id) it.copy(status = VersionStatus.PLAYABLE, failure = null) else it
    }
    return copy(
      versions = updated,
      pendingVersionId = null,
      checks = emptyList(),
      activeVersionId = pending.id,
      step = SecondRenderStep.SECOND,
      message = "Version 2 is ready. Render 1 is still available.",
      operation = OperationRecord(
        id = requestId,
        targetRevision = pending.revision.toString(),
        phase = OperationPhase.READY,
        verb = "Rendering version 2…",
        message = "Version 2 is ready.",
        allowedActions = setOf(OperationAction.DISMISS),
        recoveryDestination = "SecondRender",
      ),
    )
  }

  /** A failed render leaves Render 1 and the editable project intact. */
  fun failRender2(requestId: String, failure: String): SecondRenderSession {
    val pending = pendingVersion() ?: return copy(message = failure)
    if (pending.requestId != requestId) return this
    return copy(
      versions = versions.map {
        if (it.id == pending.id) it.copy(status = VersionStatus.FAILED, failure = failure) else it
      },
      pendingVersionId = null,
      message = failure + " Render 1 and this project are unchanged.",
      operation = OperationRecord(
        id = requestId,
        targetRevision = pending.revision.toString(),
        phase = OperationPhase.FAILED,
        verb = "Rendering version 2…",
        message = failure,
        allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
        recoveryDestination = "SecondRender",
      ),
    )
  }

  /** Retry re-runs only the dependencies that failed; the ones that passed are kept. */
  fun retryFailedDependencies(newRequestId: String): SecondRenderSession {
    val failed = versions.firstOrNull { it.status == VersionStatus.FAILED } ?: return this
    if (versions.any { it.requestId == newRequestId }) return this
    val keptChecks = checks.filter { it.passed }
    val updated = versions.map {
      if (it.id == failed.id) it.copy(status = VersionStatus.RENDERING, requestId = newRequestId, failure = null) else it
    }
    return copy(
      versions = updated,
      pendingVersionId = failed.id,
      checks = keptChecks,
      message = "Only the failed parts are being made again.",
      operation = OperationRecord(
        id = newRequestId,
        targetRevision = failed.revision.toString(),
        phase = OperationPhase.PENDING,
        verb = "Retrying version 2…",
        allowedActions = setOf(OperationAction.CANCEL, OperationAction.LEAVE),
        recoveryDestination = "SecondRender",
      ),
    )
  }

  fun cancelRender2(): SecondRenderSession {
    val pending = pendingVersion() ?: return this
    return copy(
      versions = versions.filterNot { it.id == pending.id },
      pendingVersionId = null,
      checks = emptyList(),
      message = "Render canceled. Render 1 is unchanged.",
      operation = null,
    )
  }

  // ---- 065: compare by sentence anchor ----------------------------------------------------------

  /**
   * Compares one sentence across two versions. The anchor is the sentence itself, so the
   * comparison still matches after the duration changed.
   */
  fun compare(sentenceId: String, firstId: String? = null, secondId: String? = null): SentenceComparison? {
    val first = version(firstId ?: render1()?.id) ?: return null
    val second = version(secondId ?: activeVersionId) ?: return null
    val a = first.state.segment(sentenceId) ?: return null
    val b = second.state.segment(sentenceId) ?: return null
    return SentenceComparison(
      sentenceId = sentenceId,
      firstText = first.state.captionOf(sentenceId),
      secondText = second.state.captionOf(sentenceId),
      firstStartUs = a.startUs,
      secondStartUs = b.startUs,
      firstDurationUs = a.durationUs,
      secondDurationUs = b.durationUs,
    )
  }

  /** Every sentence, matched by anchor across the two versions. */
  fun comparisons(firstId: String? = null, secondId: String? = null): List<SentenceComparison> {
    val first = version(firstId ?: render1()?.id) ?: return emptyList()
    val second = version(secondId ?: activeVersionId) ?: return emptyList()
    return second.state.speech.mapNotNull { segment -> compare(segment.sentenceId, first.id, second.id) }
  }

  // ---- 064 to 066: which version is active ------------------------------------------------------

  /** Proposes a version. The active version does not change until the choice is confirmed. */
  fun proposeActive(versionId: String): SecondRenderSession {
    val version = version(versionId) ?: return copy(message = "That version does not exist.")
    if (!version.playable) return copy(message = "That version is not playable yet.")
    return copy(proposedActiveVersionId = versionId, message = null)
  }

  /** Selection changes the active version only after confirmation. Both renders are preserved. */
  fun confirmActive(): SecondRenderSession {
    val proposed = proposedActiveVersionId ?: return this
    val version = version(proposed) ?: return this
    return copy(
      activeVersionId = proposed,
      proposedActiveVersionId = null,
      message = "Version " + version.id + " is now active. Both renders are kept.",
    )
  }

  fun cancelActiveProposal(): SecondRenderSession =
    copy(proposedActiveVersionId = null, message = "Nothing changed.")

  /** Reverting to Render 1 is the same deliberate two-step choice. */
  fun revertToOriginal(): SecondRenderSession =
    render1()?.let { proposeActive(it.id) } ?: this

  /**
   * Chooses a version for export. Choosing the original for export does not delete version 2 or
   * any uncommitted edit.
   */
  fun chooseForExport(versionId: String): SecondRenderSession {
    val version = version(versionId) ?: return copy(message = "That version does not exist.")
    if (!version.playable) return copy(message = "That version is not playable yet.")
    return copy(
      exportVersionId = versionId,
      message = "Version " + versionId + " is selected for export. Nothing is deleted.",
    )
  }

  // ---- 067: a second interpretation -------------------------------------------------------------

  /** Starts choosing which version a copy would be made from. Nothing is created yet. */
  fun beginFork(versionId: String): SecondRenderSession {
    val version = version(versionId) ?: return copy(message = "That version does not exist.")
    return copy(forkSourceVersionId = version.id, step = SecondRenderStep.ANOTHER, message = null)
  }

  /** The copy that would be made: its own working state, with footage, creator and takes kept. */
  fun forkCandidate(): ForkedProject? {
    val source = version(forkSourceVersionId) ?: return null
    val copyId = projectId + "-copy-" + (versions.size)
    return ForkedProject(
      projectId = copyId,
      state = source.state.copy(projectId = copyId, revision = 1),
      creatorId = creatorId,
      takeIds = source.state.speech.map { it.takeId },
      sourceAssetIds = source.state.assets.map { it.id },
    )
  }

  /** Creates the copy. The original project is untouched. */
  fun confirmFork(): SecondRenderSession {
    val candidate = forkCandidate() ?: return copy(message = "Choose a version to copy first.")
    return copy(
      forkSourceVersionId = null,
      message = "A copy was created as " + candidate.projectId + ". This project is unchanged.",
    )
  }

  fun cancelFork(): SecondRenderSession =
    copy(forkSourceVersionId = null, message = "No copy was created.")

  // ---- history ----------------------------------------------------------------------------------

  fun dismissOperation(): SecondRenderSession = copy(operation = null, message = null)
}
