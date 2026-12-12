package com.clipstudio.core.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import com.clipstudio.core.media.avatar.AnimatedAvatarFrameBitmapOverlay
import com.clipstudio.core.media.avatar.BeatCaptionBitmapOverlay
import com.clipstudio.core.media.avatar.LowerThirdBitmapOverlay
import com.clipstudio.core.media.avatar.NewsTickerBitmapOverlay
import com.clipstudio.core.media.avatar.SourceStampBitmapOverlay
import com.clipstudio.core.media.avatar.StatCardBitmapOverlay
import com.clipstudio.core.media.avatar.TimedAvatarFrameFile
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.StoryBeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class BroadcastOverlaysTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun sampleBeats(): List<StoryBeat> = listOf(
    StoryBeat(
      id = "b0",
      clipId = "c1",
      orderIndex = 0,
      role = BeatRole.HOOK,
      headline = "Solar Rail Launches",
      narration = "Every express train now runs on daytime solar.",
      visualCue = "98% Clean Energy",
      durationMs = 5_000L,
    ),
    StoryBeat(
      id = "b1",
      clipId = "c1",
      orderIndex = 1,
      role = BeatRole.PROOF,
      headline = "Three Megabatteries Online",
      narration = "Station storage banks supply peak evening demand.",
      visualCue = "3.2 GWh Storage",
      durationMs = 8_000L,
    ),
  )

  private fun assertValidBitmap(bmp: Bitmap) {
    assertFalse(bmp.isRecycled)
    assertTrue(bmp.width > 0)
    assertTrue(bmp.height > 0)
    assertEquals(Bitmap.Config.ARGB_8888, bmp.config)
  }

  @OptIn(UnstableApi::class)
  @Test
  fun lowerThirdOverlayOmitsNarrationCaptionsWhenShowCaptionsFalse() {
    val beats = sampleBeats()
    val onOverlay = LowerThirdBitmapOverlay(
      deskTag = "CLIMATE DESK",
      clipTitle = "Solar Rail",
      beats = beats,
      trimStartMs = 0L,
      showCaptions = true,
    )
    val offOverlay = LowerThirdBitmapOverlay(
      deskTag = "CLIMATE DESK",
      clipTitle = "Solar Rail",
      beats = beats,
      trimStartMs = 0L,
      showCaptions = false,
    )

    val bmpOn = onOverlay.getBitmap(1_000_000L)
    val bmpOff = offOverlay.getBitmap(1_000_000L)
    assertValidBitmap(bmpOn)
    assertValidBitmap(bmpOff)
    assertFalse(
      "FP-06: LowerThirdBitmapOverlay must differ visibly when showCaptions=false",
      bmpOn.sameAs(bmpOff),
    )

    onOverlay.release()
    offOverlay.release()
  }

  @OptIn(UnstableApi::class)
  @Test
  fun lowerThirdOverlayScalesTimestampsByPlaybackSpeed() {
    val beats = sampleBeats()
    val overlay1x = LowerThirdBitmapOverlay(
      deskTag = "CLIMATE",
      clipTitle = "Solar Rail",
      beats = beats,
      trimStartMs = 0L,
      playbackSpeed = 1.0f,
    )
    val overlay15x = LowerThirdBitmapOverlay(
      deskTag = "CLIMATE",
      clipTitle = "Solar Rail",
      beats = beats,
      trimStartMs = 0L,
      playbackSpeed = 1.5f,
    )

    // At 4.0s output time: 1.0x -> 4.0s (Beat 0), 1.5x -> 6.0s (Beat 1)
    val bmp1x = overlay1x.getBitmap(4_000_000L)
    val bmp15x = overlay15x.getBitmap(4_000_000L)
    assertFalse("1.5x speed at 4s must advance into Beat 1", bmp1x.sameAs(bmp15x))

    // Kinetic captions must visibly highlight words as playback progresses inside Beat 0
    val bmpEarly = overlay1x.getBitmap(200_000L)
    val bmpMid = overlay1x.getBitmap(2_500_000L)
    assertFalse("Kinetic captions must advance active word highlight inside a beat", bmpEarly.sameAs(bmpMid))

    overlay1x.release()
    overlay15x.release()
  }

  @OptIn(UnstableApi::class)
  @Test
  fun tickerStatStampCaptionAndAnimatedAvatarOverlaysRenderValidBitmapsAndRecycleCleanly() {
    val beats = sampleBeats()

    val frame0File = tempFolder.newFile("ditto_0.png")
    val frame1File = tempFolder.newFile("ditto_1.png")
    val fallbackPortrait = createBitmap(256, 256).apply {
      Canvas(this).drawColor(Color.DKGRAY)
    }

    val src0 = createBitmap(256, 256).apply { Canvas(this).drawColor(Color.BLUE) }
    val src1 = createBitmap(256, 256).apply { Canvas(this).drawColor(Color.GREEN) }
    FileOutputStream(frame0File).use { src0.compress(Bitmap.CompressFormat.PNG, 100, it) }
    FileOutputStream(frame1File).use { src1.compress(Bitmap.CompressFormat.PNG, 100, it) }
    src0.recycle()
    src1.recycle()

    val ticker = NewsTickerBitmapOverlay("CLIMATE", beats, trimStartMs = 0L, playbackSpeed = 1.25f)
    val stat = StatCardBitmapOverlay(beats, trimStartMs = 0L, playbackSpeed = 1.25f)
    val stamp = SourceStampBitmapOverlay("CLIMATE", trimStartMs = 0L, playbackSpeed = 1.0f)
    val caption = BeatCaptionBitmapOverlay(beats, trimStartMs = 0L, playbackSpeed = 1.0f)
    val avatar = AnimatedAvatarFrameBitmapOverlay(
      frames = listOf(
        TimedAvatarFrameFile(0L, frame0File),
        TimedAvatarFrameFile(400L, frame1File),
      ),
      fallbackPortrait = fallbackPortrait,
      trimStartMs = 0L,
      playbackSpeed = 1.0f,
      isPipMode = true,
    )

    val frameSize = Size(1080, 1920)
    listOf(ticker, stat, stamp, caption, avatar).forEach { it.configure(frameSize) }

    val tickerBmp0 = ticker.getBitmap(0L)
    assertValidBitmap(tickerBmp0)
    val tickerBmp1 = ticker.getBitmap(600_000L)
    assertValidBitmap(tickerBmp1)

    val statBmp = stat.getBitmap(1_000_000L)
    assertValidBitmap(statBmp)

    val stampBmp0 = stamp.getBitmap(500_000L)
    assertValidBitmap(stampBmp0)
    val stamp0Copy = stampBmp0.copy(Bitmap.Config.ARGB_8888, false)
    val stampBmp1 = stamp.getBitmap(2_500_000L)
    assertValidBitmap(stampBmp1)
    assertFalse("Source stamp should update seconds cleanly", stamp0Copy.sameAs(stampBmp1))
    stamp0Copy.recycle()

    val captionBmp = caption.getBitmap(1_000_000L)
    assertValidBitmap(captionBmp)

    val avatarBmp0 = avatar.getBitmap(100_000L)
    assertValidBitmap(avatarBmp0)
    val avatar0Copy = avatarBmp0.copy(Bitmap.Config.ARGB_8888, false)
    val avatarBmp1 = avatar.getBitmap(500_000L)
    assertValidBitmap(avatarBmp1)
    assertFalse("Animated avatar frames must advance across timestamps", avatar0Copy.sameAs(avatarBmp1))
    avatar0Copy.recycle()
    assertEquals(0.30f, avatar.getOverlaySettings(0L).scale.first, 0.01f)

    listOf(ticker, stat, stamp, caption, avatar).forEach { it.release() }
    assertFalse("Caller fallback portrait must not be recycled by overlay release", fallbackPortrait.isRecycled)
    fallbackPortrait.recycle()
  }
}
