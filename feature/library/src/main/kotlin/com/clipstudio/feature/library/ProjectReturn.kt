package com.clipstudio.feature.library

import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus

/**
 * The rules behind two entries of the home rebuild.
 *
 * * 074 "Find a project again": the next useful action of a project that was found again, and
 *   the text a search has to reach.
 * * 075 "Delete deliberately": what a deletion removes, what it leaves alone, and when running
 *   work may be stopped.
 *
 * Everything here is plain Kotlin over the domain model, so the rules can be tested without
 * Android and the screen only has to render what these decide.
 */

/**
 * The next useful action for a project that was found again.
 */
enum class ProjectReturnAction(val label: String) {
  /** A draft has nothing written yet, so it goes back to writing. */
  OPEN_DRAFT("Open draft"),

  /** Work in progress goes back to the editor. */
  RESUME_EDIT("Resume edit"),

  /** A finished file can be watched, and shared. */
  WATCH_EXPORT("Watch export"),
}

/**
 * What one row of the library offers for one project.
 *
 * [offersShare] is true only for a project whose file is finished. Sharing a draft would share
 * nothing.
 */
data class ProjectReturnPlan(
  val action: ProjectReturnAction,
  val offersShare: Boolean,
) {
  val label: String get() = action.label
}

/**
 * The next useful action for [clip].
 *
 * * [ClipStatus.DRAFT] has no script yet: it resumes writing.
 * * [ClipStatus.SCRIPTED] and [ClipStatus.VOICED] are unfinished: they resume editing.
 * * [ClipStatus.READY] has its source file attached and [ClipStatus.RENDERED] has a finished
 *   export, so both can be watched and shared.
 */
fun projectReturnPlan(clip: ClipProject): ProjectReturnPlan = when (clip.status) {
  ClipStatus.DRAFT -> ProjectReturnPlan(ProjectReturnAction.OPEN_DRAFT, offersShare = false)
  ClipStatus.SCRIPTED, ClipStatus.VOICED ->
    ProjectReturnPlan(ProjectReturnAction.RESUME_EDIT, offersShare = false)
  ClipStatus.READY, ClipStatus.RENDERED ->
    ProjectReturnPlan(ProjectReturnAction.WATCH_EXPORT, offersShare = true)
}

/**
 * The search of entry 074: the title of a project and the text that is spoken in it.
 */
object ProjectSearch {

  /** Everything that is not a letter or a digit separates two words. */
  private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

  /** Runs of whitespace. */
  private val WHITESPACE = Regex("\\s+")

  /** True when [clip] is found by [query]. A blank query finds every project. */
  fun matches(clip: ClipProject, query: String): Boolean {
    val needle = normalize(query)
    if (needle.isEmpty()) return true
    val fields = searchableFields(clip)
    if (fields.any { it.contains(needle) }) return true
    // A phrase that runs across two beats is also found with the whitespace removed, so a
    // sentence that is split mid-phrase is still one match.
    val squashed = squash(needle)
    return fields.any { squash(it).contains(squashed) }
  }

  /** The projects of [clips] that [query] finds. */
  fun matching(clips: List<ClipProject>, query: String): List<ClipProject> =
    clips.filter { matches(it, query) }

  /**
   * The spoken text of every beat of [clip], in order.
   *
   * The beats are joined into one transcript, so a sentence that runs across two beats is found
   * as the one phrase it is.
   */
  fun spokenText(clip: ClipProject): String = clip.beats.joinToString(" ") { it.narration }

  /** The normalised text a project can be found by. */
  private fun searchableFields(clip: ClipProject): List<String> = listOf(
    clip.title,
    clip.ideaPrompt,
    clip.deskTag,
    spokenText(clip),
    clip.beats.joinToString(" ") { it.headline },
  ).map { normalize(it) }

  /** Lower case, and every separator between words turned into a single space. */
  private fun normalize(value: String): String =
    value.lowercase().replace(SEPARATORS, " ").trim().replace(WHITESPACE, " ")

  /** The text with every space taken out. */
  private fun squash(value: String): String = value.filter { !it.isWhitespace() }
}

/**
 * What deleting one project removes, and what it deliberately leaves alone.
 *
 * The scope is built before the person answers, so the confirmation can name the project and
 * say exactly what goes and what stays.
 */
data class ProjectDeleteScope(
  val projectTitle: String,
  val heading: String,
  val removedSummary: String,
  val survivingSummary: String,
  val activeWorkSummary: String,
  /** True when a render is still queued or running for this project. */
  val hasActiveWork: Boolean,
)

/**
 * The scope of deleting [clip].
 *
 * The scope names the project, says what goes (the draft and its takes) and what stays (gallery
 * copies already on the phone, the shared creator profile, other projects). Running work is
 * reported, never acted on here: it stops only after the person confirms.
 */
fun projectDeleteScope(clip: ClipProject, hasActiveWork: Boolean = false): ProjectDeleteScope {
  val takeCount = clip.beats.size
  val removedSummary = when (takeCount) {
    0 -> "The draft is removed from this phone."
    1 -> "The draft and its 1 take are removed from this phone."
    else -> "The draft and its $takeCount takes are removed from this phone."
  }
  return ProjectDeleteScope(
    projectTitle = clip.title,
    heading = "Remove this draft and its takes?",
    removedSummary = removedSummary,
    survivingSummary = "Gallery copies already saved on this phone stay. " +
      "Your shared creator profile and your other projects are not touched.",
    activeWorkSummary = if (hasActiveWork) {
      "A render is still running for this project. It stops only after you confirm."
    } else {
      "Any render still running for this project stops only after you confirm."
    },
    hasActiveWork = hasActiveWork,
  )
}

/**
 * The decision the delete confirmation collects.
 */
sealed interface ProjectDeleteDecision {
  /** Keep the project. Nothing is removed and no running work is stopped. */
  data object Keep : ProjectDeleteDecision

  /** Confirm the deletion. Only now may running work be stopped. */
  data class Confirm(val scope: ProjectDeleteScope) : ProjectDeleteDecision
}

/** The effects a decision authorises. */
data class ProjectDeleteEffects(
  val deleteProject: Boolean,
  val stopActiveWork: Boolean,
)

/**
 * The effects of this decision.
 *
 * Keeping the project authorises nothing at all. Confirming removes the project, and only then
 * may the work that was still running for it be stopped.
 */
fun ProjectDeleteDecision.effects(): ProjectDeleteEffects = when (this) {
  ProjectDeleteDecision.Keep -> ProjectDeleteEffects(deleteProject = false, stopActiveWork = false)
  is ProjectDeleteDecision.Confirm ->
    ProjectDeleteEffects(deleteProject = true, stopActiveWork = scope.hasActiveWork)
}
