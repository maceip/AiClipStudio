package com.clipstudio.core.ml.avatar.talkinghead

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * Checks [DittoHostMath] against vectors produced by the numpy reference `ref_pipeline.py` (see
 * `src/test/resources/dittoref/dump_port_vectors.py`, which imports the reference and dumps its results):
 *  - `smoke_*`: a real run of the six graphs on portrait.png + speech_3s.wav (6 frames, 5 sampling steps)
 *  - `syn*`:    the reference's own sliding-window driver around a closed-form float32 step function, so several
 *               windows (fusion, smoothing, next cond frame, clipping, blinks) are covered without the graphs
 */
class DittoHostMathTest {

  // ---------------------------------------------------------------------------------------------- fixtures

  private companion object {
    const val REL = 1e-4
    const val ABS_FLOOR = 1e-6
    const val WINDOW = DittoHostMath.SEQ_FRAMES * DittoHostMath.MOTION_DIM

    fun resource(name: String): InputStream =
      checkNotNull(DittoHostMathTest::class.java.classLoader?.getResourceAsStream("dittoref/$name")) { "missing test resource dittoref/$name" }

    val vectors: F32Blob by lazy { resource("vectors.f32le").use { b -> resource("vectors_manifest.json").use { m -> F32Blob.load(b, m) } } }

    val meta: JsonObject by lazy {
      Json.parseToJsonElement(resource("vectors_manifest.json").use { it.readBytes().toString(Charsets.UTF_8) }).jsonObject.getValue("meta").jsonObject
    }

    val consts: DittoConsts by lazy {
      val dir = listOf("src/main/assets/dittoref", "core/ml/src/main/assets/dittoref").map(::File).first { it.isDirectory }
      File(dir, "ditto_consts.f32le").inputStream().use { b -> File(dir, "ditto_consts_manifest.json").inputStream().use { m -> DittoConsts.load(b, m) } }
    }

    fun v(name: String): FloatArray = vectors.array(name).data

    fun rows(name: String, row: Int, rowSize: Int): FloatArray = v(name).copyOfRange(row * rowSize, (row + 1) * rowSize)

    /** |actual - expected| <= REL * |expected| + ABS_FLOOR for every element; prints the worst error. */
    fun assertClose(what: String, expected: FloatArray, actual: FloatArray, rel: Double = REL, absFloor: Double = ABS_FLOOR) {
      assertEquals("$what: size", expected.size, actual.size)
      var worstAbs = 0.0
      var worstRel = 0.0
      for (i in expected.indices) {
        val e = expected[i].toDouble()
        val a = actual[i].toDouble()
        assertTrue("$what[$i] is not finite", a.isFinite())
        val d = abs(a - e)
        if (d > rel * abs(e) + absFloor) throw AssertionError("$what[$i]: expected $e, got $a (diff $d)")
        worstAbs = max(worstAbs, d)
        if (abs(e) > 1e-3) worstRel = max(worstRel, d / abs(e))
      }
      println("DITTO_PORT_CHECK $what: ${expected.size} values, max abs err %.3e, max rel err %.3e".format(worstAbs, worstRel))
    }

    /** The closed-form step function of dump_port_vectors.py (`syn_step`), same float32 operation order. */
    val synStep = LmdmStepFn { x, condFrame, cond, t ->
      val xs = FloatArray(WINDOW)
      val pn = FloatArray(WINDOW)
      val tt = t * 1e-4f
      for (f in 0 until DittoHostMath.SEQ_FRAMES) for (j in 0 until DittoHostMath.MOTION_DIM) {
        val k = f * DittoHostMath.MOTION_DIM + j
        xs[k] = ((0.5f * x[k] + 0.25f * condFrame[j]) + 0.01f * cond[f * DittoHostMath.COND_DIM + j]) + tt
        pn[k] = 0.3f * x[k] - 0.02f * cond[f * DittoHostMath.COND_DIM + 838 + j]
      }
      LmdmPrediction(xs, pn)
    }

    fun noiseFrom(name: String, vararg order: Int): () -> FloatArray {
      var i = 0
      return { rows(name, order[i++], WINDOW) }
    }

    fun smokeSource(): DittoSource = DittoHostMath.makeSource(v("smoke_src_cond_frame"), v("smoke_kp_canonical"))
  }

  // ---------------------------------------------------------------------------------------------- consts

  @Test
  fun `constants blob loads with the reference shapes and sums`() {
    val sums = meta.getValue("consts_sums").jsonObject
    fun check(name: String, a: FloatArray) {
      val expected = sums.getValue(name).jsonPrimitive.double
      val got = a.sumOf { it.toDouble() }
      assertEquals(name, expected, got, 1e-9 * max(1.0, abs(expected)))
    }
    check("emo_seq", consts.emoSeq); check("ch_cond_frame", consts.chCondFrame); check("ch_sc", consts.chSc)
    check("ch_eye_open", consts.chEyeOpen); check("ch_eye_ball", consts.chEyeBall); check("ch_scale", floatArrayOf(consts.chScale))
    check("v_min", consts.vMin); check("v_max", consts.vMax); check("delta_eye_arr", consts.deltaEyeArr)
    assertEquals(600, consts.emoRows)
    assertEquals(15, consts.blinkLen)
  }

  @Test
  fun `constants loader rejects a truncated blob`() {
    val dir = listOf("src/main/assets/dittoref", "core/ml/src/main/assets/dittoref").map(::File).first { it.isDirectory }
    val bytes = File(dir, "ditto_consts.f32le").readBytes()
    val manifest = File(dir, "ditto_consts_manifest.json").readBytes()
    assertThrows(IllegalArgumentException::class.java) {
      DittoConsts.load(bytes.copyOf(bytes.size - 400).inputStream(), manifest.inputStream())
    }
  }

  // ---------------------------------------------------------------------------------------------- S0 audio

  @Test
  fun `speech wav is read and resampled to 16 kHz like the reference`() {
    val wav = DittoHostMath.readWavMono(resource("speech_3s.wav").use { it.readBytes() })
    val info = meta.getValue("speech_3s").jsonObject
    assertEquals(info.getValue("sr").jsonPrimitive.int, wav.sampleRate)
    assertEquals(info.getValue("n_in").jsonPrimitive.int, wav.samples.size)
    val pcm16k = DittoHostMath.resampleSinc(wav.samples, wav.sampleRate)
    assertEquals(info.getValue("n_out").jsonPrimitive.int, pcm16k.size)
    assertClose("resample 24k->16k (speech_3s)", v("smoke_pcm16k"), pcm16k, absFloor = 1e-7)
    assertEquals(77, DittoHostMath.numVideoFrames(pcm16k.size))
  }

  @Test
  fun `resampler matches the reference for 44100, 48000 and 8000 Hz input`() {
    assertClose("resample 44.1k->16k", v("rs44_out"), DittoHostMath.resampleSinc(v("rs44_in"), 44_100), absFloor = 1e-7)
    assertClose("resample 48k->16k", v("rs48_out"), DittoHostMath.resampleSinc(v("rs48_in"), 48_000), absFloor = 1e-7)
    assertClose("resample 8k->16k", v("rs8_out"), DittoHostMath.resampleSinc(v("rs8_in"), 8_000), absFloor = 1e-7)
    val same = floatArrayOf(0.1f, -0.2f, 0.3f)
    assertArrayEquals(same, DittoHostMath.resampleSinc(same, 16_000), 0f)
  }

  private fun wavBytes(format: Int, channels: Int, rate: Int, bits: Int, data: ByteArray, extraChunk: Boolean = false): ByteArray {
    val extra = if (extraChunk) 8 + 3 + 1 else 0
    val bb = ByteBuffer.allocate(44 + extra + data.size).order(ByteOrder.LITTLE_ENDIAN)
    bb.put("RIFF".toByteArray()); bb.putInt(36 + extra + data.size); bb.put("WAVE".toByteArray())
    bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(format.toShort()); bb.putShort(channels.toShort())
    bb.putInt(rate); bb.putInt(rate * channels * bits / 8); bb.putShort((channels * bits / 8).toShort()); bb.putShort(bits.toShort())
    if (extraChunk) { bb.put("LIST".toByteArray()); bb.putInt(3); bb.put(byteArrayOf(1, 2, 3, 0)) } // odd size + pad byte
    bb.put("data".toByteArray()); bb.putInt(data.size); bb.put(data)
    return bb.array()
  }

  @Test
  fun `wav reader scales every integer sample width like the reference and averages channels`() {
    val s16 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putShort(-32768).putShort(16384).putShort(32767).putShort(0).array()
    val stereo = DittoHostMath.readWavMono(wavBytes(1, 2, 44_100, 16, s16, extraChunk = true))
    assertEquals(44_100, stereo.sampleRate)
    assertArrayEquals(floatArrayOf((-1f + 0.5f) / 2f, (32767f / 32768f + 0f) / 2f), stereo.samples, 0f)
    assertArrayEquals(floatArrayOf(-1f, 0.5f, 32767f / 32768f, 0f), DittoHostMath.readWavMono(wavBytes(1, 1, 16_000, 16, s16)).samples, 0f)

    val u8 = byteArrayOf(0, 128.toByte(), 255.toByte())
    assertArrayEquals(floatArrayOf(-1f, 0f, 127f / 128f), DittoHostMath.readWavMono(wavBytes(1, 1, 8_000, 8, u8)).samples, 0f)

    val s24 = byteArrayOf(0, 0, 0x80.toByte(), 0, 0, 0x40, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
    assertArrayEquals(floatArrayOf(-1f, 0.5f, -1f / 8388608f), DittoHostMath.readWavMono(wavBytes(1, 1, 48_000, 24, s24)).samples, 0f)

    val s32 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(Int.MIN_VALUE).putInt(1 shl 30).array()
    assertArrayEquals(floatArrayOf(-1f, 0.5f), DittoHostMath.readWavMono(wavBytes(1, 1, 24_000, 32, s32)).samples, 0f)
  }

  @Test
  fun `wav reader refuses files it cannot decode instead of guessing`() {
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.readWavMono(wavBytes(3, 1, 16_000, 32, ByteArray(8))) } // float WAV
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.readWavMono(wavBytes(1, 1, 16_000, 16, ByteArray(0))) } // no audio
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.readWavMono(ByteArray(100)) } // not a WAV
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.readWavMono(wavBytes(1, 1, 0, 16, ByteArray(8))) } // no sample rate
  }

  // ---------------------------------------------------------------------------------------------- S3 HuBERT plan

  @Test
  fun `hubert chunk plan matches the reference on edge lengths`() {
    for (entry in meta.getValue("plan").jsonArray) {
      val e = entry.jsonObject
      val samples = e.getValue("samples").jsonPrimitive.int
      val frames = e.getValue("frames").jsonPrimitive.int
      val what = "plan for $samples samples"
      assertEquals("$what: frames", frames, DittoHostMath.numVideoFrames(samples))
      assertEquals("$what: hubert calls", e.getValue("hubert_calls").jsonPrimitive.int, DittoHostMath.hubertCallCount(frames))
      assertArrayEquals("$what: window starts", e.getValue("window_starts").jsonArray.map { it.jsonPrimitive.int }.toIntArray(), DittoHostMath.windowStarts(frames))

      val ramp = FloatArray(samples) { ((it % 977) / 977.0 - 0.5).toFloat() }
      val seen = ArrayList<FloatArray>()
      val feat = DittoHostMath.hubertFeatures(ramp, frames) { chunk ->
        seen += chunk
        FloatArray(DittoHostMath.HUBERT_ENC_FRAMES * DittoHostMath.HUBERT_DIM)
      }
      assertEquals("$what: feature rows", e.getValue("feat_rows").jsonPrimitive.int, feat.size / DittoHostMath.HUBERT_DIM)
      val stats = e.getValue("chunk_stats").jsonArray
      assertEquals("$what: chunks", stats.size, seen.size)
      for ((c, st) in stats.withIndex()) {
        val s = st.jsonArray
        val chunk = seen[c]
        assertEquals("$what: chunk $c size", DittoHostMath.HUBERT_TFLITE_IN, chunk.size)
        assertEquals("$what: chunk $c sum", s[0].jsonPrimitive.double, chunk.sumOf { it.toDouble() }, 1e-9)
        assertEquals("$what: chunk $c first", s[1].jsonPrimitive.double, chunk.first().toDouble(), 0.0)
        assertEquals("$what: chunk $c last", s[2].jsonPrimitive.double, chunk.last().toDouble(), 0.0)
        assertEquals("$what: chunk $c non-zero samples", s[3].jsonPrimitive.int, chunk.count { it != 0f })
      }
    }
  }

  @Test
  fun `hubert chunks and 25 fps features match the real smoke run`() {
    val pcm = v("smoke_pcm16k")
    val n = 6
    assertEquals(2, DittoHostMath.hubertCallCount(n))
    var call = 0
    val feat = DittoHostMath.hubertFeatures(pcm, n) { chunk ->
      assertArrayEquals("hubert input of call $call", rows("smoke_hubert_in", call, DittoHostMath.HUBERT_TFLITE_IN), chunk, 0f)
      rows("smoke_hubert_enc", call++, DittoHostMath.HUBERT_ENC_FRAMES * DittoHostMath.HUBERT_DIM) // recorded graph output
    }
    assertEquals(2, call)
    assertClose("aud_feat from recorded encoder frames", v("smoke_aud_feat"), feat)
  }

  @Test
  fun `hubert plan details - lead pad, kept encoder frames, frame limits`() {
    val pcm = FloatArray(20_000) { (it + 1).toFloat() }
    val c0 = DittoHostMath.hubertChunk(pcm, 0)
    assertTrue((0 until 2000).all { c0[it] == 0f })          // 2000 zeros lead
    assertEquals(1f, c0[2000], 0f); assertEquals(4400f, c0[6399], 0f)
    val c1 = DittoHostMath.hubertChunk(pcm, 1)                // starts 3200 later
    assertEquals(1201f, c1[0], 0f); assertEquals(7600f, c1[6399], 0f)

    val enc = FloatArray(19 * 1024) { (it / 1024).toFloat() } // row index as value
    val five = DittoHostMath.hubertFramesFromEncoder(enc)
    assertArrayEquals(floatArrayOf(6.5f, 8.5f, 10.5f, 12.5f, 14.5f), FloatArray(5) { five[it * 1024 + 17] }, 0f)

    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.hubertFramesFromEncoder(FloatArray(20 * 1024)) }
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.hubertFeatures(FloatArray(640), 2) { FloatArray(19 * 1024) } }
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.hubertFeatures(FloatArray(0), 0) { FloatArray(19 * 1024) } }
  }

  // ---------------------------------------------------------------------------------------------- S4

  @Test
  fun `build_cond matches the reference condition`() {
    assertClose("cond_all", v("smoke_cond_all"), DittoHostMath.buildCond(v("smoke_aud_feat"), consts), rel = 0.0, absFloor = 0.0)
  }

  @Test fun `source conditioning preserves speech and uses the same portrait for shape and motion scale`() {
    val reference = v("smoke_cond_all")
    val frame = v("smoke_src_cond_frame")
    val kp = v("smoke_kp_canonical")
    val personalized = consts.withSourceGeometry(frame, kp)
    val actual = DittoHostMath.buildCond(v("smoke_aud_feat"), personalized)
    assertArrayEquals(frame, personalized.chCondFrame, 0f)
    assertEquals(1f, DittoHostMath.scaleRatio(personalized, smokeSource()), 0f)
    for (start in actual.indices step DittoHostMath.COND_DIM) {
      val end = start + DittoHostMath.COND_DIM
      val shape = end - DittoHostMath.KP_FLOATS
      assertArrayEquals(reference.copyOfRange(start, shape), actual.copyOfRange(start, shape), 0f)
      assertArrayEquals(kp, actual.copyOfRange(shape, end), 0f)
    }
  }

  // ---------------------------------------------------------------------------------------------- S5 schedule

  @Test
  fun `cosine schedule and ddim tables match the reference`() {
    val ac = DittoHostMath.alphasCumprod()
    val ref = meta.getValue("alphas_cumprod").jsonArray
    assertEquals(ref.size, ac.size)
    for (i in ac.indices) {
      val e = ref[i].jsonPrimitive.double
      assertEquals("alphas_cumprod[$i]", e, ac[i], 1e-11 * e + 1e-300)
    }
    for ((stepsKey, entry) in meta.getValue("ddim").jsonObject) {
      val steps = stepsKey.toInt()
      val e = entry.jsonObject
      assertArrayEquals("ddim_times($steps)", e.getValue("times").jsonArray.map { it.jsonPrimitive.int }.toIntArray(), DittoHostMath.ddimTimes(steps))
      val sched = DittoHostMath.ddimSchedule(steps)
      val rowsRef = e.getValue("rows").jsonArray
      assertEquals(rowsRef.size, sched.size)
      for ((i, r) in rowsRef.withIndex()) {
        val row = r.jsonArray
        val s = sched[i]
        assertEquals(row[0].jsonPrimitive.int, s.t)
        assertEquals(row[1].jsonPrimitive.int, s.tNext)
        if (row[2] is JsonNull) {
          assertTrue(s.isLast && i == sched.size - 1)
        } else {
          for ((col, got) in listOf(2 to s.sqrtAlphaNext, 3 to s.c, 4 to s.sigma)) {
            val exp = row[col].jsonPrimitive.double
            assertEquals("ddim_schedule($steps)[$i][$col]", exp, got.toDouble(), 1e-6 * abs(exp))
          }
        }
      }
      assertEquals(steps - 1, DittoHostMath.stepNoiseCount(sched))
    }
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.ddimSchedule(0) }
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.ddimSchedule(1001) }
  }

  // ---------------------------------------------------------------------------------------------- S5 real smoke window

  /** Replays the recorded outputs of the real lmdm_step graph and checks every input the sampler builds for it. */
  private fun smokeReplay(checked: IntArray): LmdmStepFn {
    val times = meta.getValue("smoke_t").jsonArray.map { it.jsonPrimitive.int }
    val expectedCond = DittoHostMath.padWindow(v("smoke_cond_all"), 0)
    return LmdmStepFn { x, condFrame, cond, t ->
      val i = checked[0]++
      assertEquals("timestep of call $i", times[i].toFloat(), t, 0f)
      assertArrayEquals("cond_frame of call $i", v("smoke_win0_cond_frame"), condFrame, 0f)
      assertArrayEquals("cond of call $i", expectedCond, cond, 0f)
      assertClose("x fed to lmdm at step $i (t=${times[i]})", rows("smoke_win0_step_x", i, WINDOW), x)
      LmdmPrediction(rows("smoke_win0_step_x_start", i, WINDOW), rows("smoke_win0_step_pred_noise", i, WINDOW))
    }
  }

  @Test
  fun `ddim sampler reproduces every intermediate x of the real smoke window`() {
    val calls = intArrayOf(0)
    val pred = DittoHostMath.ddimSampleWindow(
      lmdm = smokeReplay(calls),
      condFrame = consts.chCondFrame,
      cond = DittoHostMath.padWindow(v("smoke_cond_all"), 0),
      xInit = v("smoke_win0_x_init"),
      stepNoise = List(4) { rows("smoke_step_noise", it, WINDOW) },
      schedule = DittoHostMath.ddimSchedule(5),
    )
    assertEquals(5, calls[0])
    assertClose("win0_pred", v("smoke_win0_pred"), pred)
    val smoothed = pred.copyOf().also { DittoHostMath.smoothPose(it, 0, DittoHostMath.SEQ_FRAMES) }
    assertClose("win0_res_after (first smoothing pass)", v("smoke_win0_res_after"), smoothed)
  }

  @Test
  fun `smoke run end to end - features to motion to driving keypoints`() {
    val calls = intArrayOf(0)
    val condAll = DittoHostMath.buildCond(v("smoke_aud_feat"), consts)
    var noiseDraws = 0
    val a2m = DittoHostMath.audio2MotionOffline(
      condAll = condAll,
      lmdm = smokeReplay(calls),
      consts = consts,
      schedule = DittoHostMath.ddimSchedule(5),
      noise = { // reference order: 4 shared step noises first, then the window's start noise
        val i = noiseDraws++
        if (i < 4) rows("smoke_step_noise", i, WINDOW) else v("smoke_win0_x_init").also { assertEquals(4, i) }
      },
    )
    assertEquals(5, calls[0]); assertEquals(5, noiseDraws)
    assertEquals(1, a2m.windows); assertEquals(6, a2m.frames)
    assertClose("res_kp_seq", v("smoke_res_kp_seq"), a2m.motion)

    val motion = DittoHostMath.clipMotion(a2m.motion, consts)
    assertClose("motion_clipped", v("smoke_motion_clipped"), motion)

    val src = smokeSource()
    assertClose("x_s", v("smoke_x_s"), src.xS)
    assertClose("x_s vs the motion extractor graph's own keypoints", v("smoke_kp_source_graph"), src.xS)
    assertClose("source pose degrees", v("smoke_src_pose_deg"), floatArrayOf(src.pitchDeg, src.yawDeg, src.rollDeg))
    val ratio = DittoHostMath.scaleRatio(consts, src)
    val ratioRef = meta.getValue("smoke_scale_ratio").jsonPrimitive.double
    assertEquals(ratioRef, ratio.toDouble(), 1e-6 * ratioRef)

    val blink = meta.getValue("smoke_blink_idx").jsonArray.map { it.jsonPrimitive.int }
    val d0 = DittoHostMath.splitMotion(motion, 0)
    val xd = FloatArray(6 * 63)
    for (i in 0 until 6) {
      val eye = consts.deltaEyeArr.copyOfRange(blink[i] * 63, blink[i] * 63 + 63)
      DittoHostMath.driveFrame(src, DittoHostMath.splitMotion(motion, i), d0, eye, ratio).copyInto(xd, i * 63)
    }
    assertClose("x_d_prestitch", v("smoke_x_d_prestitch"), xd)
  }

  // ---------------------------------------------------------------------------------------------- S5/S6 several windows

  private fun synRun(n: Int, condFrames: MutableList<FloatArray>? = null): Audio2MotionResult {
    val condAll = DittoHostMath.buildCond(v("syn_aud_feat").copyOf(n * DittoHostMath.HUBERT_DIM), consts)
    val steps = meta.getValue("syn_steps").jsonPrimitive.int
    var draws = 0
    val res = DittoHostMath.audio2MotionOffline(
      condAll = condAll,
      lmdm = { x, condFrame, cond, t ->
        if (t == 999f) condFrames?.add(condFrame.copyOf())
        synStep.predict(x, condFrame, cond, t)
      },
      consts = consts,
      schedule = DittoHostMath.ddimSchedule(steps),
      noise = { rows("syn_noise_log", draws++, WINDOW) },
    )
    assertEquals("noise tensors drawn for $n frames", (steps - 1) + res.windows, draws)
    return res
  }

  @Test
  fun `sliding window driver matches the reference for one, exactly one and several windows`() {
    val src = smokeSource()
    val ratio = DittoHostMath.scaleRatio(consts, src)
    val synMeta = meta.getValue("syn").jsonObject
    for (n in intArrayOf(1, 6, 70, 71, 80, 150)) {
      val m = synMeta.getValue(n.toString()).jsonObject
      val condFrames = ArrayList<FloatArray>()
      val a2m = synRun(n, condFrames)
      assertEquals("windows for $n frames", m.getValue("windows").jsonPrimitive.int, a2m.windows)
      assertArrayEquals(m.getValue("starts").jsonArray.map { it.jsonPrimitive.int }.toIntArray(), DittoHostMath.windowStarts(n))
      assertEquals(n, a2m.frames)
      assertClose("syn$n motion (fusion + smoothing)", v("syn${n}_res"), a2m.motion)

      val motion = DittoHostMath.clipMotion(a2m.motion, consts)
      assertEquals("clipped elements for $n frames", m.getValue("clipped_elems").jsonPrimitive.int, motion.indices.count { motion[it] != a2m.motion[it] })
      val blink = if (n == 150) meta.getValue("syn150_blink_idx").jsonArray.map { it.jsonPrimitive.int } else List(n) { 0 }
      val d0 = DittoHostMath.splitMotion(motion, 0)
      val xd = FloatArray(n * 63)
      for (i in 0 until n) {
        val eye = consts.deltaEyeArr.copyOfRange(blink[i] * 63, blink[i] * 63 + 63)
        DittoHostMath.driveFrame(src, DittoHostMath.splitMotion(motion, i), d0, eye, ratio).copyInto(xd, i * 63)
      }
      assertClose("syn$n driving keypoints", v("syn${n}_xd"), xd)

      if (n == 150) {
        assertClose("syn150 clipped motion", v("syn150_motion_clipped"), motion)
        assertEquals(3, condFrames.size)
        for (w in 0 until 3) assertClose("syn150 cond frame of window $w", rows("syn150_cond_frames", w, 265), condFrames[w])
        assertTrue("the 150-frame case must contain a blink", blink.any { it != 0 })
      }
    }
  }

  @Test
  fun `window arithmetic on edge lengths`() {
    assertArrayEquals(intArrayOf(0), DittoHostMath.windowStarts(1))
    assertArrayEquals(intArrayOf(0), DittoHostMath.windowStarts(70))
    assertArrayEquals(intArrayOf(0, 70), DittoHostMath.windowStarts(71))
    assertArrayEquals(intArrayOf(0, 70), DittoHostMath.windowStarts(80))    // an 80-frame clip still needs a second window
    assertArrayEquals(intArrayOf(0, 70), DittoHostMath.windowStarts(140))
    assertArrayEquals(intArrayOf(0, 70, 140), DittoHostMath.windowStarts(141))
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.windowStarts(0) }

    // pad_window: a short tail repeats its last real row
    val cond = FloatArray(3 * DittoHostMath.COND_DIM) { (it / DittoHostMath.COND_DIM + 1).toFloat() }
    val w = DittoHostMath.padWindow(cond, 1)
    assertEquals(2f, w[0], 0f); assertEquals(3f, w[DittoHostMath.COND_DIM], 0f)
    assertTrue((2 until 80).all { w[it * DittoHostMath.COND_DIM + 5] == 3f })
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.padWindow(cond, 3) }

    // fuse_windows: 80 + 80 -> 150 rows, cross-fade weights 0/10 .. 9/10 on the 10 shared rows
    val a = FloatArray(WINDOW) { 1f }
    val b = FloatArray(WINDOW) { 3f }
    val fused = DittoHostMath.fuseWindows(a, b)
    assertEquals(150 * 265, fused.size)
    assertEquals(1f, fused[69 * 265], 0f)
    for (j in 0 until 10) assertEquals(1f * (1f - j / 10f) + 3f * (j / 10f), fused[(70 + j) * 265 + 7], 0f)
    assertEquals(3f, fused[80 * 265], 0f)

    // next_cond_frame: pose dims from row len-11, expression dims from the base
    val res = FloatArray(150 * 265) { (it / 265).toFloat() }
    val cf = DittoHostMath.nextCondFrame(res, FloatArray(265) { -1f })
    assertEquals(139f, cf[0], 0f); assertEquals(139f, cf[201], 0f); assertEquals(-1f, cf[202], 0f); assertEquals(-1f, cf[264], 0f)

    // smooth_pose: centred mean of 3, truncated at both ends, pose dims only
    val s = FloatArray(4 * 265) { (it / 265).toFloat() * 3f }  // rows 0,3,6,9
    DittoHostMath.smoothPose(s, 0, 4)
    assertArrayEquals(floatArrayOf(1.5f, 3f, 6f, 7.5f), FloatArray(4) { s[it * 265 + 10] }, 0f)
    assertArrayEquals(floatArrayOf(0f, 3f, 6f, 9f), FloatArray(4) { s[it * 265 + 202] }, 0f)
  }

  @Test
  fun `sampler refuses wrong tensor sizes`() {
    val sched = DittoHostMath.ddimSchedule(2)
    val cond = FloatArray(80 * 1103)
    val noise = listOf(FloatArray(WINDOW))
    assertThrows(IllegalArgumentException::class.java) {
      DittoHostMath.ddimSampleWindow({ _, _, _, _ -> LmdmPrediction(FloatArray(10), FloatArray(WINDOW)) }, FloatArray(265), cond, FloatArray(WINDOW), noise, sched)
    }
    assertThrows(IllegalArgumentException::class.java) {
      DittoHostMath.ddimSampleWindow(synStep, FloatArray(265), FloatArray(79 * 1103), FloatArray(WINDOW), noise, sched)
    }
    assertThrows(IllegalArgumentException::class.java) {
      DittoHostMath.ddimSampleWindow(synStep, FloatArray(265), cond, FloatArray(WINDOW), emptyList(), sched)
    }
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.clipMotion(FloatArray(265) { Float.NaN }, consts) }
  }

  // ---------------------------------------------------------------------------------------------- blinks

  @Test
  fun `blink schedule matches the reference for the same random draws`() {
    for (case in meta.getValue("blink_cases").jsonArray) {
      val c = case.jsonObject
      val n = c.getValue("n").jsonPrimitive.int
      val draws = c.getValue("draws").jsonArray.map { it.jsonPrimitive.int }
      var i = 0
      val idx = DittoHostMath.blinkSchedule(n, consts.blinkLen) { draws[i++] }
      assertEquals("draws used for $n frames", draws.size, i)
      assertArrayEquals("blink rows for $n frames", c.getValue("idx").jsonArray.map { it.jsonPrimitive.int }.toIntArray(), idx)
    }
  }

  // ---------------------------------------------------------------------------------------------- pixels

  @Test
  fun `decoder tensor to RGB matches the reference rounding`() {
    val dec = v("render_dec_crop")
    assertClose("render_to_hwc (64x64 crop of a real decoder output)", v("render_f32_crop"), DittoHostMath.renderToHwc255(dec, 64, 64))
    val argb = DittoHostMath.renderToArgb(dec, 64, 64)
    val u8 = v("render_u8_crop")
    for (i in argb.indices) {
      assertEquals(0xFF, argb[i] ushr 24)
      assertEquals("R of pixel $i", u8[i * 3].toInt(), (argb[i] shr 16) and 0xFF)
      assertEquals("G of pixel $i", u8[i * 3 + 1].toInt(), (argb[i] shr 8) and 0xFF)
      assertEquals("B of pixel $i", u8[i * 3 + 2].toInt(), argb[i] and 0xFF)
    }
    // out-of-range values are clipped like np.clip, NaN is refused
    val odd = FloatArray(3 * 4) { 0.5f }.also { it[0] = -0.3f; it[1] = 1.7f; it[2] = 0.6f / 255f; it[3] = 0.4f / 255f }
    val px = DittoHostMath.renderToArgb(odd, 2, 2)
    assertArrayEquals(intArrayOf(0, 255, 1, 0), IntArray(4) { (px[it] shr 16) and 0xFF })
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.renderToArgb(FloatArray(12) { Float.NaN }, 2, 2) }
    assertThrows(IllegalArgumentException::class.java) { DittoHostMath.renderToArgb(FloatArray(11), 2, 2) }
  }

  @Test
  fun `portrait pixels to network input match the reference`() {
    val rgb = v("rgb256_crop") // [8, 8, 3] as floats 0..255
    val pixels = IntArray(64) { (0xFF shl 24) or (rgb[it * 3].toInt() shl 16) or (rgb[it * 3 + 1].toInt() shl 8) or rgb[it * 3 + 2].toInt() }
    assertClose("to_nchw01", v("net_in_crop"), DittoHostMath.argbToNchw01(pixels), rel = 0.0, absFloor = 0.0)
  }

  @Test
  fun `driveFrameExpressive unfreezes upper face keypoints and preserves lip sharpness when smoothed`() {
    val src = smokeSource()
    val ratio = DittoHostMath.scaleRatio(consts, src)
    val zeroEye = FloatArray(63)
    val m0 = FloatArray(DittoHostMath.MOTION_DIM) { i -> if (i == 0) 0.2f else 0f }
    val m1 = m0.copyOf()
    // Perturb brow/cheek keypoint 2 and lip keypoint 19
    m1[DittoHostMath.POSE_DIMS + 2 * 3 + 1] = 0.05f
    m1[DittoHostMath.POSE_DIMS + 19 * 3 + 1] = 0.08f
    val d0 = DittoHostMath.splitMotion(m0, 0)
    val d1 = DittoHostMath.splitMotion(m1, 0)

    val baseline0 = DittoHostMath.driveFrame(src, d0, d0, zeroEye, ratio)
    val baseline1 = DittoHostMath.driveFrame(src, d1, d0, zeroEye, ratio)
    val expr0 = DittoHostMath.driveFrameExpressive(src, d0, d0, zeroEye, ratio)
    val expr1 = DittoHostMath.driveFrameExpressive(src, d1, d0, zeroEye, ratio)

    // Baseline hard-freezes keypoint 2; expressive unfreezes it while keeping all outputs finite
    assertEquals(baseline0[2 * 3 + 1], baseline1[2 * 3 + 1], 1e-6f)
    assertTrue("Expressive driver must animate upper-face kp 2", kotlin.math.abs(expr1[2 * 3 + 1] - expr0[2 * 3 + 1]) > 0.01f)
    assertTrue("Expressive driver must animate lip kp 19", kotlin.math.abs(expr1[19 * 3 + 1] - expr0[19 * 3 + 1]) > 0.02f)
    assertTrue(expr1.all { it.isFinite() })

    // smoothMotionExpressive smooths non-lip kp 2 impulse while leaving lip kp 19 impulse crisp
    val seq = FloatArray(5 * DittoHostMath.MOTION_DIM)
    seq[2 * DittoHostMath.MOTION_DIM + DittoHostMath.POSE_DIMS + 2 * 3 + 1] = 1.0f
    seq[2 * DittoHostMath.MOTION_DIM + DittoHostMath.POSE_DIMS + 19 * 3 + 1] = 1.0f
    val smoothed = DittoHostMath.smoothMotionExpressive(seq)
    assertEquals(0.5f, smoothed[2 * DittoHostMath.MOTION_DIM + DittoHostMath.POSE_DIMS + 2 * 3 + 1], 1e-5f)
    assertEquals(1.0f, smoothed[2 * DittoHostMath.MOTION_DIM + DittoHostMath.POSE_DIMS + 19 * 3 + 1], 1e-5f)
  }
}
