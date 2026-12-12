package com.clipstudio.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelHarnessModelsContractTest {

  private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

  @Test
  fun neuralVoiceCapabilityDefaultsAreHonestAndNonCloning() {
    val capability = NeuralVoiceCapability()

    assertFalse(capability.supportsZeroShotCloning)
    assertNull(capability.builtInSpeakerLabel)
    assertFalse(capability.speakerEncoderPresent)
  }

  @Test
  fun neuralVoiceCapabilityRoundTripsEngineCapabilityMatricesViaJson() {
    val matrices = listOf(
      NeuralVoiceCapability(
        supportsZeroShotCloning = false,
        builtInSpeakerLabel = "US_Emma",
        speakerEncoderPresent = false,
      ),
      NeuralVoiceCapability(
        supportsZeroShotCloning = false,
        builtInSpeakerLabel = "Qwen3 Built-in",
        speakerEncoderPresent = false,
      ),
      NeuralVoiceCapability(
        supportsZeroShotCloning = true,
        builtInSpeakerLabel = null,
        speakerEncoderPresent = true,
      ),
    )

    matrices.forEach { capability ->
      val decoded = json.decodeFromString<NeuralVoiceCapability>(json.encodeToString(capability))
      assertEquals(capability, decoded)
    }
  }

  @Test
  fun audioGenEngineStateDefaultsCapabilityAndDecodesLegacyJson() {
    val defaultState = AudioGenEngineState()
    assertEquals(NeuralVoiceCapability(), defaultState.activeCapability)

    val customState = AudioGenEngineState(
      isReady = true,
      activeBundleId = "audio-tts-ming",
      activeCapability = NeuralVoiceCapability(
        supportsZeroShotCloning = false,
        builtInSpeakerLabel = "US_Emma",
        speakerEncoderPresent = false,
      ),
    )
    val encodedRoundTrip = json.decodeFromString<AudioGenEngineState>(json.encodeToString(customState))
    assertEquals(customState, encodedRoundTrip)

    val fullObj = json.encodeToJsonElement(customState).jsonObject
    val legacyObj = JsonObject(fullObj.filterKeys { it != "activeCapability" })
    val decodedLegacy = json.decodeFromString<AudioGenEngineState>(legacyObj.toString())
    assertEquals(NeuralVoiceCapability(), decodedLegacy.activeCapability)
    assertTrue(decodedLegacy.isReady)
    assertEquals("audio-tts-ming", decodedLegacy.activeBundleId)
  }

  @Test
  fun audioSynthesisResultDefaultsAndRoundTrip() {
    val minimal = AudioSynthesisResult(
      wavPath = "/tmp/out.wav",
      sampleRateHz = 44_100,
      durationMs = 2_400L,
      modelBundleId = "audio-tts-ming",
      backendUsed = LlmBackend.GPU,
      inferenceTimeMs = 410L,
    )
    assertFalse(minimal.usedClonedSpeaker)
    assertNull(minimal.speakerLabel)

    val cloned = minimal.copy(
      usedClonedSpeaker = true,
      speakerLabel = "Creator Voice",
    )
    val decoded = json.decodeFromString<AudioSynthesisResult>(json.encodeToString(cloned))
    assertEquals(cloned, decoded)

    val fullObj = json.encodeToJsonElement(cloned).jsonObject
    val legacyObj = JsonObject(
      fullObj.filterKeys { it != "usedClonedSpeaker" && it != "speakerLabel" },
    )
    val decodedLegacy = json.decodeFromString<AudioSynthesisResult>(legacyObj.toString())
    assertFalse(decodedLegacy.usedClonedSpeaker)
    assertNull(decodedLegacy.speakerLabel)
  }

  @Test
  fun creatorCloneProfileReadinessPropertiesAndDefaultId() {
    assertEquals("creator_default", CreatorCloneProfile.DEFAULT_PROFILE_ID)

    val empty = CreatorCloneProfile()
    assertFalse(empty.hasVoiceClone)
    assertFalse(empty.hasVideoClone)

    val blankVoicePaths = empty.copy(
      voiceRefWavPath = " ",
      voiceSpeakerBinPath = "/tmp/speaker.bin",
    )
    assertFalse(blankVoicePaths.hasVoiceClone)

    val missingSpeakerBin = empty.copy(
      voiceRefWavPath = "/tmp/ref.wav",
      voiceSpeakerBinPath = null,
    )
    assertFalse(missingSpeakerBin.hasVoiceClone)

    val legacySpeakerBin = empty.copy(
      voiceRefWavPath = "/tmp/ref.wav",
      voiceSpeakerBinPath = "/tmp/speaker.bin",
    )
    assertFalse(legacySpeakerBin.hasVoiceClone)

    val readyVoice = empty.copy(
      voiceRefWavPath = "/tmp/ref.wav",
      voiceSpeakerBinPath = "/tmp/ming_voice.bin",
    )
    assertTrue(readyVoice.hasVoiceClone)
    assertFalse(readyVoice.hasVideoClone)

    val partialVideo = readyVoice.copy(
      avatarFRefPath = "/tmp/f_ref.bin",
      avatarMRefPath = "",
    )
    assertFalse(partialVideo.hasVideoClone)

    val readyBoth = partialVideo.copy(
      avatarMRefPath = "/tmp/m_ref.bin",
    )
    assertTrue(readyBoth.hasVoiceClone)
    assertTrue(readyBoth.hasVideoClone)
  }

  @Test
  fun storageQuotaInfoEnforcesHeadroomBoundary() {
    val headroom = 256L * 1024L * 1024L
    val required = 585L * 1024L * 1024L

    val exactBoundary = StorageQuotaInfo(
      availableBytes = required + headroom,
      modelsUsedBytes = 512L * 1024L * 1024L,
      minHeadroomBytes = headroom,
    )
    assertTrue(exactBoundary.hasSpaceFor(required))
    assertEquals(841L, exactBoundary.availableMb)
    assertEquals(512L, exactBoundary.modelsUsedMb)

    val oneByteShort = exactBoundary.copy(availableBytes = required + headroom - 1L)
    assertFalse(oneByteShort.hasSpaceFor(required))
  }
}
