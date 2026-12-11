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
}
