package com.clipstudio.core.model

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface StudioNavKey : NavKey {
  @Serializable
  data object Library : StudioNavKey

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

  @Serializable
  data class VoiceRecord(val clipId: String) : StudioNavKey

  @Serializable
  data class AvatarPreview(val clipId: String) : StudioNavKey

  @Serializable
  data class BrollLibrary(val clipId: String) : StudioNavKey

  @Serializable
  data object RenderQueue : StudioNavKey

  @Serializable
  data object Settings : StudioNavKey

  @Serializable
  data object ModelManager : StudioNavKey

  @Serializable
  data class CloneStudio(val initialTab: Int = 0) : StudioNavKey
}
