package com.clipstudio.core.ml

import com.clipstudio.core.ml.audio.qwen3.Qwen3VoiceEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class Qwen3VoiceEncoderTest {

  @Test
  fun slaneyLogMelMatchesQwen3SpeakerEncoderShapeAndRejectsSilence() {
    val sr = 24_000
    val tone = FloatArray(sr * 4) { i -> (0.35 * sin(2.0 * PI * 440.0 * i / sr)).toFloat() }
    val mel = Qwen3VoiceEncoder.computeSlaneyLogMel(tone)
    // 4s * 24000 / 256 = 375 frames
    assertTrue("Expected ~375 frames, got ${mel.size}", mel.size in 370..380)
    assertEquals(Qwen3VoiceEncoder.N_MELS, mel[0].size)
    assertTrue(mel.all { row -> row.all { it.isFinite() && it >= -12.0f && it <= 12.0f } })

    // Peak energy for 440 Hz should sit in lower-mid mel bins (< 30), not high bins (> 100)
    val midFrame = mel[mel.size / 2]
    val lowPeak = (0 until 30).maxOf { midFrame[it] }
    val highMean = (100 until 128).map { midFrame[it] }.average().toFloat()
    assertTrue("Expected 440Hz energy concentrated in low mel bins (lowPeak=$lowPeak vs highMean=$highMean)", lowPeak > highMean + 3.0f)

    // prepareAudio24k rejects silent audio and resamples 44.1kHz cleanly to 24kHz
    val silent = FloatArray(44_100) { 0f }
    assertTrue(runCatching { Qwen3VoiceEncoder.prepareAudio24k(silent, 44_100) }.isFailure)
    val quiet44k = FloatArray(44_100 * 3) { i -> (0.08 * sin(2.0 * PI * 200.0 * i / 44_100)).toFloat() }
    val resampled24k = Qwen3VoiceEncoder.prepareAudio24k(quiet44k, 44_100)
    assertTrue("Expected ~72000 samples at 24kHz, got ${resampled24k.size}", resampled24k.size in 65_000..75_000)
    val peak = resampled24k.maxOf { kotlin.math.abs(it) }
    assertTrue("Expected peak normalized near 0.80, got $peak", peak in 0.72f..0.85f)
  }
}
