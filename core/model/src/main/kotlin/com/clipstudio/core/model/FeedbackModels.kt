package com.clipstudio.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class BannerSeverity {
  INFO,
  SUCCESS,
  WARNING,
  ERROR,
}

@Serializable
data class FeedbackBannerMessage(
  val text: String,
  val severity: BannerSeverity,
  val actionLabel: String? = null,
  val isDismissible: Boolean = false,
)
