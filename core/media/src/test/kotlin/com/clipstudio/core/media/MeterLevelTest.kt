package com.clipstudio.core.media

import com.clipstudio.core.media.audio.meterLevelFromDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterLevelTest {
  @Test
  fun quietSpeechMovesTheMeterWellOffTheFloor() {
    assertEquals(0f, meterLevelFromDb(-60f), 0f)
    assertEquals(0f, meterLevelFromDb(-55f), 0f)
    // Normal speech at arm's length (~-35 dBFS) must read as clearly visible, not a flat line.
    assertTrue(meterLevelFromDb(-35f) > 0.4f)
    assertEquals(1f, meterLevelFromDb(-10f), 0f)
    assertEquals(1f, meterLevelFromDb(0f), 0f)
  }
}
