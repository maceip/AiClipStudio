package com.clipstudio.core.model

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface StudioNavKey : NavKey {
  @Serializable
  data object Library : StudioNavKey

  @Serializable
  data class Spark(val initialIdea: String = "") : StudioNavKey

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
