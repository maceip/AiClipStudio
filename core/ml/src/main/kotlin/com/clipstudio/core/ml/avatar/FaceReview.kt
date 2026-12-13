package com.clipstudio.core.ml.avatar

data class FaceReview(val problem: String? = null, val advice: String? = null, val score: Double = 0.0) {
  companion object {
    const val GUIDE = "Face a window, hold the camera at eye level and relax your lips. Keep your chin and both eyes visible."
    fun evaluate(faces: Int, distance: Float, x: Float, y: Float, extremes: Double, detail: Double, confidence: Float, preview: Boolean = false): FaceReview {
      val problem = when {
        faces > 1 -> "Use a photo or video with only you in view."
        !preview && distance < 32 -> "Move closer so your face fills more of the picture."
        x !in 0.30f..0.70f || y !in 0.20f..0.60f -> "Center your face and leave room above your head and below your chin."
        else -> null
      }
      val advice = when {
        extremes > 0.18 -> "Try softer light from in front of you to keep detail in shadows and highlights."
        !preview && distance < 85 -> "Move closer or use a higher resolution original for more facial detail."
        detail < 22 -> "This looks soft. Hold still and focus on your eyes."
        else -> null
      }
      val score = if (problem != null) -1.0 else
        confidence * (1 - extremes) * kotlin.math.ln(1 + detail) * (if (advice == null) 1.0 else 0.6)
      return FaceReview(problem, advice, score)
    }
  }
}
