package com.clipstudio.core.ml

import com.clipstudio.core.ml.audio.DecodedMonoWav
import com.clipstudio.core.ml.audio.VoiceTakeReview
import com.clipstudio.core.ml.avatar.FaceReview
import kotlin.math.sin
import org.junit.Assert.assertThrows
import org.junit.Assert.*
import org.junit.Test

class CaptureReviewTest {
  @Test fun faceRanking() {
    fun review(count: Int = 1, distance: Float = 120f, y: Float = 0.44f, detail: Double = 100.0) =
      FaceReview.evaluate(count, distance, 0.5f, y, 0.01, detail, 0.9f)
    assertNotNull(review(count = 2).problem)
    assertNotNull(review(distance = 15f).problem)
    assertNotNull(review(y = 0.8f).problem)
    assertTrue(review().score > review(detail = 10.0).score)
    assertNull(review().advice)
  }

  @Test fun rejectSilenceAndClippingButOnlyAdviseForQuietSpeech() {
    fun review(peak: Float) = VoiceTakeReview.inspect(DecodedMonoWav(44100,
      FloatArray(44100 * 5) { if (it % 44100 < 33000) sin(it * 0.04).toFloat() * peak else 0f }))
    assertNotNull(review(0f).problem)
    assertNotNull(review(1f).problem)
    assertNull(review(0.012f).problem)
    assertNotNull(review(0.012f).advice)
    assertNull(review(0.15f).advice)
  }

  @Test fun checkClippingBeforeDownsampling() {
    val samples = FloatArray(96000 * 5) { if (it % 50 == 0) 1f else sin(it * 0.04).toFloat() * 0.15f }
    val wav = DecodedMonoWav(96000, samples)
    assertTrue(VoiceTakeReview.inspect(wav).problem.orEmpty().contains("distorted"))
    assertThrows(IllegalArgumentException::class.java) { com.clipstudio.core.ml.audio.ming.MingVoiceEncoder.prepareReference(wav) }
  }
}
