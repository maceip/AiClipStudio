package com.clipstudio.core.ml.audio

import com.clipstudio.core.ml.audio.ming.MingVoiceEncoder
import com.clipstudio.core.ml.avatar.talkinghead.DittoHostMath
import kotlin.math.sqrt

/** Amplitude checks cannot distinguish noise from words. Keep subjective advice optional. */
data class VoiceTakeReview(val problem: String? = null, val advice: String? = null) {
  companion object {
    fun inspect(wav: DecodedMonoWav): VoiceTakeReview {
      if (wav.durationMs !in 4000L..10000L) return VoiceTakeReview(problem = "Record 4 to 10 seconds.")
      val samples = wav.samples
      val rate = wav.sampleRateHz
      val reference = if (rate == MingVoiceEncoder.SAMPLE_RATE) samples else
        DittoHostMath.resampleSinc(samples, rate, MingVoiceEncoder.SAMPLE_RATE)
      try {
        MingVoiceEncoder.prepareReferenceWaveform(reference)
      } catch (e: IllegalArgumentException) {
        return VoiceTakeReview(problem = e.message ?: "Record another take.")
      }
      // 25 ms AC levels before normalization. Percentiles ignore isolated clicks and pauses.
      val size = rate / 40
      val levels = DoubleArray(samples.size / size) { window ->
        var sum = 0.0
        var squares = 0.0
        for (i in window * size until (window + 1) * size) {
          val sample = samples[i].toDouble()
          sum += sample
          squares += sample * sample
        }
        val mean = sum / size
        sqrt((squares / size - mean * mean).coerceAtLeast(0.0))
      }
      val last = levels.last()
      levels.sort()
      val loud = levels[levels.size * 9 / 10]
      val quiet = levels[levels.size / 10]
      val advice = when {
        samples.count { kotlin.math.abs(it) >= 0.998f } > samples.size / 1000 ->
          "Some peaks may distort. Move the phone farther away and try again."
        loud < 0.016 -> "Your voice may sound faint. Move closer and speak at your normal volume."
        quiet > loud * 0.35 -> "Check for steady background sound. Try a quieter room and pause briefly at each end."
        last > loud * 0.5 -> "Listen for a cut-off ending. Leave a short pause after the last word."
        levels.count { it > loud * 0.2 } < 80 -> "There is little sustained sound. Read the full sentence without long pauses."
        else -> null
      }
      return VoiceTakeReview(advice = advice)
    }
  }
}
