package com.clipstudio.core.media

import com.clipstudio.core.media.avatar.LowerThirdBeatLookup
import com.clipstudio.core.media.transformer.StudioAudioSegmentKind
import com.clipstudio.core.media.transformer.StudioCompositionPlanner
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class StudioCompositionPlannerTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun sampleClip(
    sourceVideoUri: String? = null,
    voiceoverPath: String? = null,
    trimRange: TrimRange = TrimRange(0L, 28_000L),
    beatVoiceovers: Map<Int, String?> = emptyMap(),
  ): ClipProject {
    val clipId = "clip-planner-test"
    val durations = listOf(5_000L, 8_000L, 9_000L, 6_000L)
    val roles = listOf(BeatRole.HOOK, BeatRole.CONTEXT, BeatRole.PROOF, BeatRole.TAKEAWAY)
    val beats = roles.mapIndexed { idx, role ->
      StoryBeat(
        id = "beat-$idx",
        clipId = clipId,
        orderIndex = idx,
        role = role,
        headline = "Headline ${role.displayTitle}",
        narration = "Narration line for ${role.displayTitle}",
        visualCue = "Cue $idx",
        durationMs = durations[idx],
        voiceoverPath = beatVoiceovers[idx],
      )
    }
    return ClipProject(
      id = clipId,
      title = "Solar Transit Breakthrough",
      ideaPrompt = "Transit goes solar",
      deskTag = "CLIMATE DESK",
      status = ClipStatus.READY,
      beats = beats,
      trimRange = trimRange,
      sourceVideoUri = sourceVideoUri,
      voiceoverPath = voiceoverPath,
      avatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
    )
  }

  @Test
  fun sparkOnlyPlanComputesContiguousTimelineDurationsAndBackdropSegment() {
    val clip = sampleClip()
    val plan = StudioCompositionPlanner.buildPlan(
      clip = clip,
      resolution = ExportResolution.HD_1080_VERTICAL,
      frameRate = ExportFrameRate.FPS_30,
    )

    assertEquals(28_000L, plan.totalDurationMs)
    assertTrue(plan.videoSegment.usesGeneratedBackdrop)
    assertNull(plan.videoSegment.sourceVideoUri)
    assertEquals(1080, plan.videoSegment.width)
    assertEquals(1920, plan.videoSegment.height)
    assertEquals(30, plan.videoSegment.fps)
    assertEquals(28_000L, plan.videoSegment.durationMs)

    assertEquals(4, plan.audioSegments.size)
    assertEquals(0, plan.voicedSegmentCount)
    assertEquals(4, plan.silentSegmentCount)
    assertEquals(28_000L, plan.audioSegments.sumOf { it.durationMs })

    assertEquals(0L, plan.audioSegments[0].startMs)
    assertEquals(5_000L, plan.audioSegments[0].endMs)
    assertEquals(5_000L, plan.audioSegments[1].startMs)
    assertEquals(13_000L, plan.audioSegments[1].endMs)
    assertEquals(13_000L, plan.audioSegments[2].startMs)
    assertEquals(22_000L, plan.audioSegments[2].endMs)
    assertEquals(22_000L, plan.audioSegments[3].startMs)
    assertEquals(28_000L, plan.audioSegments[3].endMs)
  }

  @Test
  fun trimmedPlanSlicesBeatsAndRespectsVideoUriAndFrameRate() {
    val clip = sampleClip(
      sourceVideoUri = "content://media/external/video/42",
      trimRange = TrimRange(startMs = 2_000L, endMs = 17_000L),
    )
    val plan = StudioCompositionPlanner.buildPlan(
      clip = clip,
      resolution = ExportResolution.HD_1080_LANDSCAPE,
      frameRate = ExportFrameRate.FPS_60,
    )

    assertFalse(plan.videoSegment.usesGeneratedBackdrop)
    assertEquals("content://media/external/video/42", plan.videoSegment.sourceVideoUri)
    assertEquals(1920, plan.videoSegment.width)
    assertEquals(1080, plan.videoSegment.height)
    assertEquals(60, plan.videoSegment.fps)
    assertEquals(2_000L, plan.videoSegment.trimStartMs)
    assertEquals(17_000L, plan.videoSegment.trimEndMs)
    assertEquals(15_000L, plan.totalDurationMs)

    assertEquals(3, plan.audioSegments.size)
    assertEquals(15_000L, plan.audioSegments.sumOf { it.durationMs })
    assertEquals("beat-0", plan.audioSegments[0].beatId)
    assertEquals(3_000L, plan.audioSegments[0].durationMs)
    assertEquals("beat-1", plan.audioSegments[1].beatId)
    assertEquals(8_000L, plan.audioSegments[1].durationMs)
    assertEquals("beat-2", plan.audioSegments[2].beatId)
    assertEquals(4_000L, plan.audioSegments[2].durationMs)
  }

  @Test
  fun beatAudioAssignmentDistinguishesValidWavsMissingFilesAndTrailingSilencePadding() {
    val beat0Wav = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = tempFolder.newFile("beat0.wav"),
      durationMs = 5_000L,
    )
    val beat3ShortWav = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = tempFolder.newFile("beat3_short.wav"),
      durationMs = 2_500L,
    )
    val missingWavPath = File(tempFolder.root, "does_not_exist.wav").absolutePath

    val clip = sampleClip(
      voiceoverPath = beat0Wav.absolutePath,
      beatVoiceovers = mapOf(
        0 to beat0Wav.absolutePath,
        1 to null,
        2 to missingWavPath,
        3 to beat3ShortWav.absolutePath,
      ),
    )

    val plan = StudioCompositionPlanner.buildPlan(clip)
    assertEquals(4, plan.audioSegments.size)
    assertEquals(2, plan.voicedSegmentCount)
    assertEquals(2, plan.silentSegmentCount)

    // Beat 0: exact 5000 ms WAV
    val seg0 = plan.audioSegments[0]
    assertEquals(StudioAudioSegmentKind.VOICEOVER_WAV, seg0.kind)
    assertEquals(beat0Wav.absolutePath, seg0.sourceAudioPath)
    assertEquals(0L, seg0.clipStartOffsetMs)
    assertEquals(5_000L, seg0.clipEndOffsetMs)
    assertEquals(0L, seg0.trailingSilenceMs)

    // Beat 1: null -> silence WAV
    val seg1 = plan.audioSegments[1]
    assertEquals(StudioAudioSegmentKind.SILENCE_WAV, seg1.kind)
    assertNull(seg1.sourceAudioPath)
    assertEquals(8_000L, seg1.durationMs)

    // Beat 2: non-existent path -> silence WAV fallback
    val seg2 = plan.audioSegments[2]
    assertEquals(StudioAudioSegmentKind.SILENCE_WAV, seg2.kind)
    assertNull(seg2.sourceAudioPath)
    assertEquals(9_000L, seg2.durationMs)

    // Beat 3: 2500 ms WAV inside 6000 ms beat -> 2500 ms audio + 3500 ms trailing silence
    val seg3 = plan.audioSegments[3]
    assertEquals(StudioAudioSegmentKind.VOICEOVER_WAV, seg3.kind)
    assertEquals(beat3ShortWav.absolutePath, seg3.sourceAudioPath)
    assertEquals(0L, seg3.clipStartOffsetMs)
    assertEquals(2_500L, seg3.clipEndOffsetMs)
    assertEquals(3_500L, seg3.trailingSilenceMs)
  }

  @Test
  fun clipFallbackVoiceoverSpansBeatsOnlyWhenNoBeatVoiceoverExists() {
    val clipLevelWav = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = tempFolder.newFile("clip_level.wav"),
      durationMs = 10_000L,
    )
    val clip = sampleClip(voiceoverPath = clipLevelWav.absolutePath)

    val plan = StudioCompositionPlanner.buildPlan(clip)
    // Beat 0 (0..5000ms) -> 5000ms voice, Beat 1 (5000..13000ms) -> 5000ms voice + 3000ms silence, Beats 2..3 -> silence
    assertEquals(2, plan.voicedSegmentCount)
    assertEquals(2, plan.silentSegmentCount)
    assertEquals(0L, plan.audioSegments[0].clipStartOffsetMs)
    assertEquals(5_000L, plan.audioSegments[0].clipEndOffsetMs)
    assertEquals(5_000L, plan.audioSegments[1].clipStartOffsetMs)
    assertEquals(10_000L, plan.audioSegments[1].clipEndOffsetMs)
    assertEquals(3_000L, plan.audioSegments[1].trailingSilenceMs)
    assertEquals(StudioAudioSegmentKind.SILENCE_WAV, plan.audioSegments[2].kind)
    assertEquals(StudioAudioSegmentKind.SILENCE_WAV, plan.audioSegments[3].kind)
  }

  @Test
  fun lowerThirdBeatLookupResolvesBeatByPresentationTimeUsAndTrimOffset() {
    val beats = sampleClip().beats.reversed() // Intentionally reversed to verify orderIndex sorting

    assertEquals("beat-0", LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 0L)?.id)
    assertEquals("beat-0", LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 4_999_999L)?.id)
    assertEquals("beat-1", LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 5_000_000L)?.id)
    assertEquals("beat-1", LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 12_999_000L)?.id)
    assertEquals("beat-2", LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 13_000_000L)?.id)
    assertEquals("beat-3", LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 22_000_000L)?.id)
    assertEquals("beat-3", LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, 99_000_000L)?.id)

    // With 6,000ms trim start, presentationTimeUs = 0 maps to 6,000ms -> Beat 1 (5,000..13,000ms)
    assertEquals(
      "beat-1",
      LowerThirdBeatLookup.resolveBeatAtTimeUs(beats, presentationTimeUs = 0L, trimStartMs = 6_000L)?.id,
    )
    assertNull(LowerThirdBeatLookup.resolveBeatAtTimeUs(emptyList(), 0L))
  }

  @Test
  fun silentPcm16MonoWavWritesExactRiffHeaderAndZeroPayload() {
    val outFile = File(tempFolder.root, "silence_1500ms.wav")
    StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = outFile,
      durationMs = 1_500L,
      sampleRateHz = 44_100,
    )

    val expectedSamples = (1_500L * 44_100L) / 1_000L // 66,150 samples
    val expectedDataBytes = (expectedSamples * 2L).toInt() // 132,300 bytes
    assertTrue(outFile.isFile)
    assertEquals(44L + expectedDataBytes, outFile.length())

    val bytes = outFile.readBytes()
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
    assertEquals(36 + expectedDataBytes, buf.getInt(4))
    assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
    assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
    assertEquals(16, buf.getInt(16))
    assertEquals(1.toShort(), buf.getShort(20)) // PCM
    assertEquals(1.toShort(), buf.getShort(22)) // Mono
    assertEquals(44_100, buf.getInt(24)) // Sample rate
    assertEquals(88_200, buf.getInt(28)) // Byte rate
    assertEquals(2.toShort(), buf.getShort(32)) // Block align
    assertEquals(16.toShort(), buf.getShort(34)) // Bits per sample
    assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
    assertEquals(expectedDataBytes, buf.getInt(40))

    for (i in 44 until bytes.size) {
      assertEquals("Expected zero PCM payload byte at index $i", 0.toByte(), bytes[i])
    }

    assertEquals(1_500L, StudioCompositionPlanner.readWavDurationMs(outFile))
  }

  @Test
  fun perBeatLongWavExpandsAudioSegmentAndEffectiveBeatWithoutTruncation() {
    val longBeat0Wav = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = tempFolder.newFile("long_beat0_9s.wav"),
      durationMs = 9_000L,
    )
    val clip = sampleClip(
      trimRange = TrimRange(0L, 28_000L),
      beatVoiceovers = mapOf(0 to longBeat0Wav.absolutePath),
    )

    val plan = StudioCompositionPlanner.buildPlan(clip)

    assertEquals(9_000L, plan.effectiveBeats[0].durationMs)
    assertEquals(32_000L, plan.totalDurationMs)
    assertEquals(32_000L, plan.videoSegment.trimEndMs)
    assertEquals(9_000L, plan.audioSegments[0].durationMs)
    assertEquals(0L, plan.audioSegments[0].clipStartOffsetMs)
    assertEquals(9_000L, plan.audioSegments[0].clipEndOffsetMs)
    assertEquals(0L, plan.audioSegments[0].trailingSilenceMs)
    assertEquals(9_000L, plan.audioSegments[1].startMs)
    assertEquals(17_000L, plan.audioSegments[1].endMs)
  }

  @Test
  fun explicitShorterTrimRangeStillRespectsTrimEndWhilePreservingExpandedBeat() {
    val longBeat0Wav = StudioCompositionPlanner.writeSilentPcm16MonoWav(
      outputFile = tempFolder.newFile("long_beat0_trimmed.wav"),
      durationMs = 9_000L,
    )
    val clip = sampleClip(
      trimRange = TrimRange(0L, 12_000L),
      beatVoiceovers = mapOf(0 to longBeat0Wav.absolutePath),
    )

    val plan = StudioCompositionPlanner.buildPlan(clip)

    assertEquals(12_000L, plan.totalDurationMs)
    assertEquals(12_000L, plan.videoSegment.trimEndMs)
    assertEquals(2, plan.audioSegments.size)
    assertEquals(9_000L, plan.audioSegments[0].durationMs)
    assertEquals(9_000L, plan.audioSegments[0].clipEndOffsetMs)
    assertEquals(3_000L, plan.audioSegments[1].durationMs)
  }

  @Test
  fun playbackSpeedScalesEffectiveDurationMsCleanly() {
    val clip = sampleClip().copy(playbackSpeed = 1.5f)
    val plan = StudioCompositionPlanner.buildPlan(clip)

    assertEquals(1.5f, plan.playbackSpeed, 0.001f)
    assertEquals((28_000L / 1.5f).toLong(), plan.effectiveDurationMs)
  }

  @Test
  fun resolveOverlaySelectionHandlesAllBroadcastOverlayIdsAndCaptions() {
    val selection = com.clipstudio.core.media.avatar.resolveOverlaySelection(
      burnInLowerThird = false,
      autoCaptionsEnabled = true,
      attachedOverlayIds = listOf(
        "overlay-ticker-metro",
        "overlay-stat-callout",
        "overlay-source-stamp",
      ),
    )
    assertFalse(selection.showLowerThird)
    assertTrue(selection.showStandaloneCaptions)
    assertFalse(selection.showLowerThirdCaptions)
    assertTrue(selection.showTicker)
    assertTrue(selection.showStatCard)
    assertTrue(selection.showSourceStamp)

    val lowerThirdOffCaptions = com.clipstudio.core.media.avatar.resolveOverlaySelection(
      burnInLowerThird = true,
      autoCaptionsEnabled = false,
      attachedOverlayIds = listOf("TICKER", "STAT_CARD", "SOURCE_STAMP"),
    )
    assertTrue(lowerThirdOffCaptions.showLowerThird)
    assertFalse(lowerThirdOffCaptions.showStandaloneCaptions)
    assertFalse(lowerThirdOffCaptions.showLowerThirdCaptions)
    assertTrue(lowerThirdOffCaptions.showTicker)
    assertTrue(lowerThirdOffCaptions.showStatCard)
    assertTrue(lowerThirdOffCaptions.showSourceStamp)
  }

  @Test
  fun inferImageMimeTypeDetectsImageExtensionsAndMimeTypesVsVideo() {
    assertEquals(
      "image/jpeg",
      com.clipstudio.core.media.transformer.ClipTransformerEngine.inferImageMimeType("content://media/photo.JPG?size=full"),
    )
    assertEquals(
      "image/png",
      com.clipstudio.core.media.transformer.ClipTransformerEngine.inferImageMimeType("file:///tmp/slide.png"),
    )
    assertEquals(
      "image/webp",
      com.clipstudio.core.media.transformer.ClipTransformerEngine.inferImageMimeType("file:///tmp/still.webp"),
    )
    assertEquals(
      "image/heic",
      com.clipstudio.core.media.transformer.ClipTransformerEngine.inferImageMimeType("file:///tmp/cam.heic"),
    )
    assertEquals(
      "image/png",
      com.clipstudio.core.media.transformer.ClipTransformerEngine.inferImageMimeType(
        pathOrUri = "content://media/external/images/media/99",
        explicitMimeType = "image/png",
      ),
    )
    assertNull(
      com.clipstudio.core.media.transformer.ClipTransformerEngine.inferImageMimeType(
        pathOrUri = "content://media/external/video/42",
        explicitMimeType = "video/mp4",
      ),
    )
    assertNull(
      com.clipstudio.core.media.transformer.ClipTransformerEngine.inferImageMimeType("file:///tmp/clip.mp4"),
    )
  }
}
