package com.clipstudio.feature.spark

import com.clipstudio.core.model.StoryBeat

/**
 * The words and the footage of the project a person is leaving.
 *
 * It exists so the next project can be proven to carry none of it.
 */
data class SparkPreviousProject(
  val projectId: String,
  val ideaInput: String = "",
  val clipTitle: String = "",
  val beats: List<StoryBeat> = emptyList(),
  val sourceVideoUri: String? = null,
)

/**
 * A project that starts fresh.
 *
 * The saved creator comes with it. The previous project's words and footage do not.
 */
data class SparkNextProjectDraft(
  val projectId: String,
  val creatorId: String?,
  val ideaInput: String = "",
  val clipTitle: String = "",
  val beats: List<StoryBeat> = emptyList(),
  val sourceVideoUri: String? = null,
) {
  /** True when the draft carries no footage at all. */
  val hasFreshMedia: Boolean
    get() = sourceVideoUri == null && beats.all { it.voiceoverPath.isNullOrBlank() }
}

/**
 * The rule for the next clip.
 *
 * feature/spark does not depend on feature/editor, so the editor's rule is mirrored here rather
 * than imported. Both say the same thing: a new project starts with the saved creator and never
 * with the previous project's words or footage.
 */
object SparkNextProject {

  /**
   * Starts a second project.
   *
   * [previous] is deliberately never read: nothing of it crosses over, not the idea, not the
   * title, not the beats and not the recorded audio.
   */
  fun start(
    projectId: String,
    savedCreatorId: String?,
    previous: SparkPreviousProject?,
  ): SparkNextProjectDraft = SparkNextProjectDraft(
    projectId = projectId,
    creatorId = savedCreatorId,
  )
}
