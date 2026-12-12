package com.clipstudio.core.ml

import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.audio.ming.Backend
import com.clipstudio.core.ml.audio.ming.CharClasses
import com.clipstudio.core.ml.audio.ming.HostMath
import com.clipstudio.core.ml.audio.ming.Istft
import com.clipstudio.core.ml.audio.ming.MingEngine
import com.clipstudio.core.ml.audio.ming.Placement
import com.clipstudio.core.ml.audio.ming.PromptContract
import com.clipstudio.core.ml.audio.ming.QwenTokenizer
import com.clipstudio.core.ml.audio.ming.SilenceTrimmer
import com.clipstudio.core.ml.audio.ming.StopHead
import com.clipstudio.core.ml.audio.ming.TextFrontend
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

class MingAudioFrontendTest {

  private fun findMingArtifactsDir(): File? {
    val candidates = listOf(
      File("artifacts/models/audio-tts-ming"),
      File("../artifacts/models/audio-tts-ming"),
      File("../../artifacts/models/audio-tts-ming"),
    )
    return candidates.firstOrNull { dir ->
      dir.isDirectory &&
        File(dir, "char_classes.bin").isFile &&
        File(dir, "tokenizer_vocab.txt").isFile &&
        File(dir, "tokenizer_merges.txt").isFile &&
        File(dir, "tokenizer_added.txt").isFile &&
        File(dir, "istft_window.bin").isFile
    }
  }

  private fun buildSyntheticCharClasses(): CharClasses {
    // Runs covering ASCII: [0..8]=0, [9..13]=WS|PY_SPACE, [32]=WS|PY_SPACE,
    // [48..57]=N|PY_ALNUM|PY_DIGIT, [65..90]=L|PY_ALNUM, [97..122]=L|PY_ALNUM, [123..]=0
    val runs = listOf(
      0 to 0,
      9 to (CharClasses.WS or CharClasses.PY_SPACE),
      14 to 0,
      32 to (CharClasses.WS or CharClasses.PY_SPACE),
      33 to 0,
      48 to (CharClasses.N or CharClasses.PY_ALNUM or CharClasses.PY_DIGIT),
      58 to 0,
      65 to (CharClasses.L or CharClasses.PY_ALNUM),
      91 to 0,
      97 to (CharClasses.L or CharClasses.PY_ALNUM),
      123 to 0,
    )
    val bb = ByteBuffer.allocate(4 + runs.size * 8).order(ByteOrder.LITTLE_ENDIAN)
    bb.putInt(runs.size)
    for ((start, bits) in runs) {
      bb.putInt(start)
      bb.putInt(bits)
    }
    return CharClasses.parse(bb.array())
  }

  @Test
  fun hostMathMasksRopeHalfFloatAndPlacementsAreConsistent() {
    val cos = FloatArray(2 * 64)
    val sin = FloatArray(2 * 64)
    HostMath.rope(0, 2, cos, sin)
    for (j in 0 until 64) {
      assertEquals(1.0f, cos[j], 1e-5f)
      assertEquals(0.0f, sin[j], 1e-5f)
      assertTrue(cos[64 + j].isFinite() && sin[64 + j].isFinite())
    }

    val mask = HostMath.lmMask(start = 4, nq = 2)
    val rowWidth = HostMath.LM_PAST + 2
    assertEquals(0f, mask[0], 1e-6f)
    assertEquals(HostMath.MASK_NEG, mask[4], 1e-6f)
    assertEquals(0f, mask[HostMath.LM_PAST], 1e-6f)
    assertEquals(HostMath.MASK_NEG, mask[HostMath.LM_PAST + 1], 1e-6f)
    assertEquals(0f, mask[rowWidth + HostMath.LM_PAST + 1], 1e-6f)

    assertEquals(0f, HostMath.halfToFloat(0x0000), 0f)
    assertEquals(1f, HostMath.halfToFloat(0x3C00), 0f)
    assertEquals(-1f, HostMath.halfToFloat(0xBC00), 0f)
    assertEquals(1.5f, HostMath.halfToFloat(0x3E00), 0f)

    assertFalse(HostMath.stopDecision(0f, 10f, step = 3).first)
    assertTrue(HostMath.stopDecision(0f, 10f, step = 4).first)

    val gpuPlacement = Placement.parse(Placement.GPU_D16)
    val cpuPlacement = Placement.parse(Placement.CPU_D16)
    assertFalse(gpuPlacement.usesNpu)
    assertFalse(cpuPlacement.usesNpu)
    assertEquals(16, gpuPlacement.roles.getValue("dec").decChunk)
    assertEquals("dec_c16_wfp16.tflite", gpuPlacement.roles.getValue("dec").file)
    assertFalse(Placement.parse("Q2D16").withoutNpu().usesNpu)
    assertEquals(Backend.CPU, cpuPlacement.roles.getValue("lm").backend)
  }

  @Test
  fun textFrontendCutsAndNormalizesWithSyntheticCharClasses() {
    val cc = buildSyntheticCharClasses()
    val frontend = TextFrontend(cc)
    assertEquals(emptyList<String>(), frontend.prepare("   \t  ", "en"))
    assertEquals(
      listOf("Hello world."),
      frontend.prepare("  Hello `world`  ", "en"),
    )

    val longText = "Transit crews upgraded four substations across downtown overnight, " +
      "delivering 3.14 megawatts of fast depot power while U.S.A. regulators confirmed zero delays, " +
      "and morning commuters boarded electric express buses along every major corridor."
    val fragments = frontend.prepare(longText, "en", maxLength = 24)
    assertTrue("Expected multi-fragment cut, got $fragments", fragments.size >= 2)
    assertTrue(fragments.all { frontend.semanticLength(it) <= 24 })
    assertTrue(fragments.any { it.contains("3.14") })
    assertTrue(fragments.any { it.contains("U.S.A") })
  }

  @Test
  fun istftStreamAndResamplerProduceValid44kWavAnd16kHubertWindows() {
    val n = 3528
    val hann = FloatArray(n) { i ->
      (0.5 * (1.0 - cos(2.0 * PI * i / n))).toFloat()
    }
    val istft = Istft(hann)
    val stream = istft.Stream()
    val headRow = FloatArray(HostMath.HEAD_WIDTH) { -20f }
    val half = n / 2 + 1
    // Put audible energy across a narrow band (bins 36..44) with zero phase
    for (bin in 36..44) {
      headRow[bin] = ln(60.0f)
    }
    for (k in 0 until half) {
      headRow[half + k] = 0f
    }

    val emitted = ArrayList<Float>()
    val frameBuf = FloatArray(n)
    val frameCount = 12
    for (f in 0 until frameCount) {
      istft.frame(headRow, 0, frameBuf)
      stream.push(frameBuf)
    }
    stream.flush { chunk -> chunk.forEach { emitted.add(it) } }
    stream.finish { chunk -> chunk.forEach { emitted.add(it) } }

    val expectedSamples = (frameCount - 1) * istft.hop + n - 2 * istft.pad
    assertEquals(expectedSamples, emitted.size)

    val rawPcm = emitted.toFloatArray()
    assertTrue(rawPcm.all { it.isFinite() })
    val rms = sqrt(rawPcm.map { (it * it).toDouble() }.average())
    assertTrue("Expected non-trivial ISTFT RMS, got $rms", rms > 0.01)

    // Verify SilenceTrimmer retains active audio and drops trailing dead silence
    val trimmed = ArrayList<Float>()
    val trimmer = SilenceTrimmer(HostMath.SAMPLE_RATE) { chunk -> chunk.forEach { trimmed.add(it) } }
    trimmer.push(rawPcm)
    trimmer.push(FloatArray(HostMath.SAMPLE_RATE)) // 1.0 s trailing zeros
    trimmer.finish()
    assertTrue(trimmed.size < rawPcm.size + HostMath.SAMPLE_RATE / 2)
    assertTrue(trimmed.size >= rawPcm.size / 2)

    // Normalize into [-0.9, 0.9] and test WAV write -> parse -> HuBERT 16 kHz windows
    val peak = rawPcm.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-6f)
    val normalized = FloatArray(rawPcm.size) { (rawPcm[it] / peak) * 0.5f }
    val tempWav = Files.createTempFile("ming_istft_test", ".wav").toFile()
    try {
      PcmAudioResampler.writePcm16MonoWav(tempWav, HostMath.SAMPLE_RATE, normalized)
      val bytes = tempWav.readBytes()
      assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
      assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))

      val decoded = PcmAudioResampler.parsePcm16MonoWav(tempWav)
      assertEquals(HostMath.SAMPLE_RATE, decoded.sampleRateHz)
      assertTrue(decoded.durationMs > 200L)

      val windows = PcmAudioResampler.wavToHubertWindows(tempWav)
      assertTrue(windows.isNotEmpty())
      assertTrue(windows.all { it.size == PcmAudioResampler.HUBERT_WINDOW_SAMPLES })
    } finally {
      tempWav.delete()
    }
  }

  @Test
  fun realMingArtifactsLoadTokenizerContractAndIstftWindowCleanly() {
    val dir = findMingArtifactsDir()
    Assume.assumeTrue("artifacts/models/audio-tts-ming not present on disk", dir != null)
    val mingDir = dir!!

    // 1. Validate contract.json via pure Kotlin kotlinx.serialization.json
    val contractFile = File(mingDir, "contract.json")
    assertTrue(contractFile.isFile)
    val contractJson = Json.parseToJsonElement(contractFile.readText()).jsonObject
    assertEquals(44_100, contractJson["sample_rate"]?.jsonPrimitive?.int)
    val graphsObj = contractJson["graphs"]!!.jsonObject
    for (tfliteName in listOf("lm2_wfp16.tflite", "agg_r4b_wfp16.tflite", "flow_r4b_s10_wfp16.tflite", "dec_c16_wfp16.tflite")) {
      val expectedBytes = graphsObj[tfliteName]!!.jsonObject["bytes"]!!.jsonPrimitive.long
      val diskFile = File(mingDir, tfliteName)
      assertTrue("Missing $tfliteName in ${mingDir.absolutePath}", diskFile.isFile)
      assertEquals("Size mismatch for $tfliteName", expectedBytes, diskFile.length())
    }
    assertEquals(emptyList<String>(), MingEngine.missingFiles(mingDir, Placement.parse(Placement.GPU_D16)))

    // 2. Load real CharClasses + TextFrontend
    val cc = CharClasses.load(File(mingDir, "char_classes.bin"))
    assertTrue(cc.isLetter('A'.code))
    assertTrue(cc.isLetter('中'.code))
    assertTrue(cc.isPySpace('\u00a0'.code))
    assertEquals("hello", cc.pyStrip("\u00a0 hello \u0085"))

    val frontend = TextFrontend(cc)
    val frags = frontend.prepare(
      "Good morning! Downtown express buses switched to clean depot chargers tonight, cutting winter fuel spend by 38 percent.",
      "en",
    )
    assertTrue(frags.isNotEmpty())
    assertTrue(frags.all { frontend.semanticLength(it) <= 24 })

    // Regression: completed sentence must NEVER absorb a partial opening comma-clause of the next sentence
    val toastFrags = frontend.prepare(
      "Household leadership briefly invoked the informal five-second statute in an attempt to salvage the meal. Independent observers on the scene, however, immediately overruled the claim, citing visible stray hairs already embedded in the butter layer at the two-second mark.",
      "en",
    )
    assertTrue("Expected first fragment to end cleanly at sentence 1, got $toastFrags", toastFrags.first().contains("salvage the meal"))
    assertFalse("Sentence 1 must not orphan the subject clause of sentence 2: $toastFrags", toastFrags.first().contains("Independent observers"))
    assertTrue("Sentence 2 fragment must begin with Independent observers: $toastFrags", toastFrags[1].startsWith("Independent observers"))

    // 3. Load real QwenTokenizer and verify contract token IDs + PromptContract
    val tok = QwenTokenizer(
      vocabFile = File(mingDir, "tokenizer_vocab.txt"),
      mergesFile = File(mingDir, "tokenizer_merges.txt"),
      addedFile = File(mingDir, "tokenizer_added.txt"),
      cc = cc,
    )
    val expectedTokenIds = contractJson["constants"]!!.jsonObject["token_ids"]!!.jsonObject
    for ((token, idElem) in expectedTokenIds) {
      assertEquals("Token ID mismatch for $token", idElem.jsonPrimitive.int, tok.tokenId(token))
    }

    val promptIds = PromptContract.buildInputIds(
      tok = tok,
      prompt = PromptContract.ttsPrompt("en"),
      text = frags.first(),
      instruction = PromptContract.ipInstruction(PromptContract.defaultVoiceForLanguage("en")),
    )
    assertTrue(promptIds.ids.isNotEmpty())
    assertTrue(promptIds.ids.size < HostMath.MAX_CACHE_LEN - 1)
    assertEquals(1, promptIds.speakerPositions.size)
    assertEquals(tok.tokenId("<|vision_pad|>"), promptIds.ids[promptIds.speakerPositions[0]])
    assertEquals(tok.tokenId("<audio>"), promptIds.ids.last())

    // 4. Load real istft_window.bin, stop_head.bin, temb_epss10.bin
    val window = HostMath.readF32(File(mingDir, "istft_window.bin"))
    assertEquals(3528, window.size)
    val istft = Istft(window)
    val head = FloatArray(HostMath.HEAD_WIDTH) { -12f }.apply {
      this[20] = ln(2.5f)
      this[1765 + 20] = 0f
    }
    val frameOut = FloatArray(3528)
    val stream = istft.Stream()
    repeat(8) {
      istft.frame(head, 0, frameOut)
      stream.push(frameOut)
    }
    val pcmChunks = ArrayList<FloatArray>()
    stream.flush { pcmChunks.add(it) }
    stream.finish { pcmChunks.add(it) }
    val totalSamples = pcmChunks.sumOf { it.size }
    assertTrue(totalSamples > 4000)
    assertTrue(pcmChunks.all { chunk -> chunk.all { it.isFinite() } })

    val stopHead = StopHead(File(mingDir, "stop_head.bin"))
    val logits = stopHead.logits(FloatArray(HostMath.HIDDEN))
    assertEquals(2, logits.size)
    assertTrue(logits[0].isFinite() && logits[1].isFinite())

    val temb = HostMath.readF32(File(mingDir, "temb_epss10.bin"))
    assertEquals(HostMath.FLOW_STEPS * HostMath.TEMB, temb.size)
  }

  @Test
  fun prepareReferenceWaveformRejectsSilenceAndNormalizesQuietMicTakes() {
    val sr = com.clipstudio.core.ml.audio.ming.MingVoiceEncoder.SAMPLE_RATE
    val silent = FloatArray(sr * 5) { 0f }
    val silentResult = runCatching {
      com.clipstudio.core.ml.audio.ming.MingVoiceEncoder.prepareReferenceWaveform(silent, sr)
    }
    assertTrue("Expected silent take to be rejected", silentResult.isFailure)

    val studio = FloatArray(sr * 3) { i -> (0.65 * kotlin.math.sin(2.0 * kotlin.math.PI * 220.0 * i / sr)).toFloat() }
    val studioOut = com.clipstudio.core.ml.audio.ming.MingVoiceEncoder.prepareReferenceWaveform(studio, sr)
    assertEquals(studio.size, studioOut.size)
    assertEquals(studio[1000], studioOut[1000], 1e-6f)

    val quiet = FloatArray(sr * 11) { 0f }
    for (i in (sr * 2) until (sr * 8)) {
      quiet[i] = (0.10 * kotlin.math.sin(2.0 * kotlin.math.PI * 180.0 * i / sr)).toFloat()
    }
    val quietOut = com.clipstudio.core.ml.audio.ming.MingVoiceEncoder.prepareReferenceWaveform(quiet, sr)
    assertTrue("Expected trimmed quiet clip <= 10s, got ${quietOut.size}", quietOut.size <= com.clipstudio.core.ml.audio.ming.MingVoiceEncoder.MAX_SAMPLES)
    assertTrue("Expected dead air trimmed (< 8s), got ${quietOut.size / sr.toDouble()}s", quietOut.size < sr * 8)
    val outPeak = quietOut.maxOf { kotlin.math.abs(it) }
    assertTrue("Expected normalized peak near 0.80, got $outPeak", outPeak in 0.75f..0.85f)
  }

  @Test
  fun masterBroadcastSpeechLevelsQuietSignalRemovesDcAndSoftLimitsPeaks() {
    val sr = 44_100
    val quietWithDc = FloatArray(sr) { i ->
      (0.05 + 0.04 * kotlin.math.sin(2.0 * kotlin.math.PI * 300.0 * i / sr)).toFloat()
    }
    val mastered = PcmAudioResampler.masterBroadcastSpeech(quietWithDc, sr)
    assertEquals(quietWithDc.size, mastered.size)
    assertTrue(mastered.all { it.isFinite() })
    val mean = mastered.drop(sr / 4).average()
    assertTrue("Expected DC offset removed (< 0.01), got $mean", kotlin.math.abs(mean) < 0.01)
    val rms = kotlin.math.sqrt(mastered.sumOf { it.toDouble() * it.toDouble() } / mastered.size)
    assertTrue("Expected broadcast RMS near 0.14, got $rms", rms in 0.10..0.20)
    val peak = mastered.maxOf { kotlin.math.abs(it) }
    assertTrue("Expected soft-limited peak <= 0.94, got $peak", peak <= 0.94f)
    assertEquals(0f, mastered.first(), 1e-5f)
  }

  @Test
  fun tightenSpeechPausesTrimsLeadingTrailingDeadAirAndCompressesLongStalls() {
    val sr = 16_000
    // 500ms dead lead + 600ms speech + 700ms stall + 600ms speech + 400ms dead tail = 2.8s
    val total = (sr * 2.8).toInt()
    val sig = FloatArray(total)
    fun fillSpeech(startSec: Double, endSec: Double) {
      val s = (sr * startSec).toInt()
      val e = (sr * endSec).toInt()
      for (i in s until e) {
        sig[i] = (0.25 * kotlin.math.sin(2.0 * kotlin.math.PI * 240.0 * i / sr)).toFloat()
      }
    }
    fillSpeech(0.50, 1.10)
    fillSpeech(1.80, 2.40)

    val tightened = PcmAudioResampler.tightenSpeechPauses(sig, sr)
    val durSec = tightened.size.toDouble() / sr
    assertTrue("Expected dead air & 700ms stall trimmed (1.3s..1.9s), got ${durSec}s", durSec in 1.30..1.90)
    assertTrue(tightened.all { it.isFinite() })
  }
}
