package com.clipstudio.core.model

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface StudioNavKey : NavKey {
  /**
   * The unified Home surface: Spark create on top, search and past clips below. The route used to
   * be called Library; the view step renamed it so the route matches the tab it belongs to.
   */
  @Serializable
  data object Home : StudioNavKey

  /**
   * The Spark surface. Navigation arguments carry stable references only, so the draft text lives
   * in the durable draft store and the request ledger, never in the key.
   */
  @Serializable
  data object Spark : StudioNavKey

  @Serializable
  data object SparkPreview : StudioNavKey

  @Serializable
  data class Editor(val clipId: String) : StudioNavKey

  /** The First render section, entries 016 to 025. */
  @Serializable
  data class FirstRender(val clipId: String) : StudioNavKey

  /** The Speech editing section, entries 026 to 035. */
  @Serializable
  data class SpeechEditing(val clipId: String) : StudioNavKey

  @Serializable
  data class VoiceRecord(val clipId: String) : StudioNavKey

  @Serializable
  data class AvatarPreview(val clipId: String) : StudioNavKey

  @Serializable
  data class BrollLibrary(val clipId: String) : StudioNavKey

  /** The Second render section, entries 062 to 067. */
  @Serializable
  data class SecondRender(val clipId: String) : StudioNavKey

  /** The Export and return section, entries 068 to 073. */
  @Serializable
  data class ExportFlow(val clipId: String) : StudioNavKey

  @Serializable
  data object RenderQueue : StudioNavKey

  /**
   * Entry 079: a notification opens one exact job. Only the stable IDs travel; the record itself
   * lives in the durable export job store.
   */
  @Serializable
  data class RenderJob(val jobId: String, val projectId: String, val revision: Int) : StudioNavKey

  /** Entry 094: the detour demo. A clip is set when the detour returns to an editor. */
  @Serializable
  data class DetourDemo(val clipId: String? = null) : StudioNavKey

  @Serializable
  data object Settings : StudioNavKey

  @Serializable
  data object ModelManager : StudioNavKey

  @Serializable
  data class CloneStudio(val initialTab: Int = 0) : StudioNavKey

  /** Entry 081: reopen after an interruption. Only the stable project reference travels. */
  @Serializable
  data class Restore(val projectId: String) : StudioNavKey
}
