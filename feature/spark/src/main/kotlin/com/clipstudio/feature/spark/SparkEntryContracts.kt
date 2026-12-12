package com.clipstudio.feature.spark

import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.StoryBeat

/** A dependency a Spark entry may be missing. */
enum class SparkEntryDependency(val id: String) {
  /** The on-device writing model that writes the beats. */
  WRITING_MODEL("writing_model"),

  /** The saved creator the next clip uses. */
  CREATOR_VOICE("creator_voice"),
}

/** Where the one repair of a missing dependency lives. */
enum class SparkRepairRoute(val route: String) {
  AI_MODELS("ModelManager"),
  CREATOR_SETUP("CloneStudio"),
}

/**
 * The one repair a missing dependency needs.
 *
 * A detour opens only this repair, and its named return brings the person back to this project.
 */
data class SparkRepair(
  val dependency: SparkEntryDependency,
  val route: SparkRepairRoute,
  val returnLabel: String,
)

/**
 * The plan of the next clip.
 *
 * Enrollment and routine checks are skipped: a saved creator is enough to start a second project.
 * Only a dependency that is genuinely missing opens a repair, and only that repair.
 */
object SparkEntryPlan {

  /** The named return every repair of the next clip carries. */
  const val NEXT_CLIP_RETURN_LABEL = "Return to your next clip"

  /**
   * The repair the next clip needs, or null when it may start.
   *
   * The writing model comes first: without it there is no beat to write at all.
   */
  fun repairFor(
    hasSavedCreator: Boolean,
    hasWritingModel: Boolean,
  ): SparkRepair? = when {
    !hasWritingModel -> SparkRepair(
      dependency = SparkEntryDependency.WRITING_MODEL,
      route = SparkRepairRoute.AI_MODELS,
      returnLabel = NEXT_CLIP_RETURN_LABEL,
    )
    !hasSavedCreator -> SparkRepair(
      dependency = SparkEntryDependency.CREATOR_VOICE,
      route = SparkRepairRoute.CREATOR_SETUP,
      returnLabel = NEXT_CLIP_RETURN_LABEL,
    )
    else -> null
  }
}

/**
 * The outcomes of a Spark entry point.
 *
 * These are separate from [SparkEffect] on purpose: the script flow keeps its own effects, and
 * the entry points own theirs.
 */
sealed interface SparkEntryEffect {
  /**
   * The one repair a missing dependency needs.
   *
   * Only that repair opens, and its named return comes back to this project.
   */
  data class OpenRepair(val repair: SparkRepair, val projectId: String) : SparkEntryEffect

  /** The exact project an external request saved. */
  data class OpenAppFunctionProject(val clipId: String) : SparkEntryEffect

  /** Find the exact project an external request saved, in Spark. */
  data class FindInSpark(val clipId: String) : SparkEntryEffect

  /** The prepared draft to resume. */
  data class OpenPreparedDraft(val clipId: String) : SparkEntryEffect
}

/**
 * The scripted clip an external request saved.
 *
 * The entry carries the script and nothing else. An external request never starts recording,
 * export or sharing, so there is nothing here that could.
 */
data class SparkAppFunctionEntry(
  val clipId: String,
  val title: String,
  val deskTag: String,
  val beats: List<StoryBeat>,
  val totalDurationMs: Long,
) {
  /** True when the saved project carries no recorded audio. */
  val isScriptOnly: Boolean
    get() = beats.all { it.voiceoverPath.isNullOrBlank() }

  companion object {
    /** Reads the exact project an external request saved. */
    fun of(clip: ClipProject): SparkAppFunctionEntry = SparkAppFunctionEntry(
      clipId = clip.id,
      title = clip.title,
      deskTag = clip.deskTag,
      beats = clip.beats,
      totalDurationMs = clip.totalDurationMs,
    )
  }
}
