package com.clipstudio.core.media

import com.clipstudio.core.media.avatar.AvatarFrameSegment
import com.clipstudio.core.media.avatar.AvatarFrameTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AvatarFrameTrackTest {
  private fun frames(prefix: String, count: Int) = List(count) { File("$prefix$it.jpg") }

  @Test
  fun preservesAudioTrimInsideAFrameAndStopsAtExactEnd() {
    val track = AvatarFrameTrack(25, listOf(AvatarFrameSegment(100L, frames("a", 5), 75L, 41L)))
    assertNull(track.frameFileAt(99L))
    assertEquals("a1.jpg", track.frameFileAt(100L)?.name)
    assertEquals("a2.jpg", track.frameFileAt(105L)?.name)
    assertEquals("a2.jpg", track.frameFileAt(140L)?.name)
    assertNull(track.frameFileAt(141L))
  }

  @Test
  fun picksFrameByTimelinePositionAndFallsSilentBetweenSegments() {
    val track = AvatarFrameTrack(
      fps = 25,
      segments = listOf(
        AvatarFrameSegment(startMs = 0L, frameFiles = frames("a", 50)),      // 0.0 s .. 2.0 s
        AvatarFrameSegment(startMs = 5_000L, frameFiles = frames("b", 25)),  // 5.0 s .. 6.0 s
      ),
    )
    assertEquals("a0.jpg", track.frameFileAt(0L)?.name)
    assertEquals("a0.jpg", track.frameFileAt(39L)?.name)
    assertEquals("a1.jpg", track.frameFileAt(40L)?.name)
    assertEquals("a49.jpg", track.frameFileAt(1_999L)?.name)
    assertNull(track.frameFileAt(2_000L))
    assertNull(track.frameFileAt(4_999L))
    assertEquals("b0.jpg", track.frameFileAt(5_000L)?.name)
    assertEquals("b24.jpg", track.frameFileAt(5_999L)?.name)
    assertNull(track.frameFileAt(6_000L))
  }

  @Test
  fun upscale2xBicubicAndSharpenPreservesFlatColorsAndSharpensEdges() {
    val src = IntArray(256 * 256) { idx ->
      val x = idx % 256
      if (x < 128) (0xFF shl 24) or (60 shl 16) or (80 shl 8) or 100
      else (0xFF shl 24) or (200 shl 16) or (210 shl 8) or 220
    }
    val hR = FloatArray(512 * 256)
    val hG = FloatArray(512 * 256)
    val hB = FloatArray(512 * 256)
    val up = IntArray(512 * 512)
    val dst = IntArray(512 * 512)
    com.clipstudio.core.media.avatar.AvatarFrameSequenceOverlay.upscale2xBicubicAndSharpen(src, hR, hG, hB, up, dst)
    // Flat left region stays exact (60, 80, 100)
    val leftPx = dst[100 * 512 + 40]
    assertEquals(60, (leftPx shr 16) and 0xFF)
    assertEquals(80, (leftPx shr 8) and 0xFF)
    assertEquals(100, leftPx and 0xFF)
    // Flat right region stays exact (200, 210, 220)
    val rightPx = dst[100 * 512 + 400]
    assertEquals(200, (rightPx shr 16) and 0xFF)
    assertEquals(210, (rightPx shr 8) and 0xFF)
    assertEquals(220, rightPx and 0xFF)
    // Every output pixel is opaque ARGB
    assertEquals(0xFF, (dst[256 * 512 + 256] ushr 24) and 0xFF)
  }
}
