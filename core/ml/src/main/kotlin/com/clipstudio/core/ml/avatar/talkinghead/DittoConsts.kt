package com.clipstudio.core.ml.avatar.talkinghead

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One named float32 array of a little-endian blob, row-major. */
class F32Array(val shape: IntArray, val data: FloatArray) {
  val rows: Int get() = shape[0]
}

/**
 * A little-endian float32 blob plus its JSON manifest (`arrays.<name>.offset_floats`, `.shape`), the layout
 * written by the Ditto reference export (`ditto_consts_f32le.bin` + `ditto_consts_manifest.json`).
 */
class F32Blob private constructor(private val arrays: Map<String, F32Array>) {

  val names: Set<String> get() = arrays.keys

  fun array(name: String): F32Array =
    arrays[name] ?: throw IllegalArgumentException("The data file has no array named '$name'.")

  fun floats(name: String, vararg expectedShape: Int): FloatArray {
    val a = array(name)
    require(a.shape.contentEquals(expectedShape)) {
      "Array '$name' has shape ${a.shape.contentToString()}, expected ${expectedShape.contentToString()}."
    }
    return a.data
  }

  companion object {
    fun load(blob: InputStream, manifest: InputStream): F32Blob {
      val bytes = blob.readBytes()
      require(bytes.size % 4 == 0) { "The float data file has ${bytes.size} bytes, which is not a whole number of floats." }
      val all = FloatArray(bytes.size / 4)
      ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(all)

      val root = Json.parseToJsonElement(manifest.readBytes().toString(Charsets.UTF_8)).jsonObject
      val total = root.getValue("total_floats").jsonPrimitive.int
      require(total == all.size) { "The manifest lists $total floats but the data file has ${all.size}." }
      val out = LinkedHashMap<String, F32Array>()
      for ((name, entry) in root.getValue("arrays").jsonObject) {
        val obj = entry.jsonObject
        val offset = obj.getValue("offset_floats").jsonPrimitive.int
        val shape = obj.getValue("shape").jsonArray.map { it.jsonPrimitive.int }.toIntArray()
        var count = 1
        for (d in shape) count *= d
        require(offset >= 0 && count >= 0 && offset + count <= all.size) {
          "Array '$name' (offset $offset, $count floats) does not fit in the data file (${all.size} floats)."
        }
        out[name] = F32Array(shape, all.copyOfRange(offset, offset + count))
      }
      return F32Blob(out)
    }
  }
}

/**
 * The constants upstream Ditto ships inside `v0.4_hubert_cfg_pytorch.pkl`, read from the blob the reference
 * pipeline uses (`ref_pipeline.py`, argument `--consts`). Every shape is checked; nothing is defaulted.
 */
class DittoConsts(
  /** [600, 8] emotion channel, indexed by frame % 600. */
  val emoSeq: FloatArray,
  /** [265] canonical character's motion vector: first cond frame and reset value of the 63 expression dims. */
  val chCondFrame: FloatArray,
  /** [63] canonical keypoints channel. */
  val chSc: FloatArray,
  /** [2] */
  val chEyeOpen: FloatArray,
  /** [6] */
  val chEyeBall: FloatArray,
  /** Scale of the canonical character. */
  val chScale: Float,
  /** [265] lower clip bound of the generated motion. */
  val vMin: FloatArray,
  /** [265] upper clip bound of the generated motion. */
  val vMax: FloatArray,
  /** [15, 63] expression offsets of one blink. */
  val deltaEyeArr: FloatArray,
) {
  val emoRows: Int get() = emoSeq.size / EMO_DIM
  val blinkLen: Int get() = deltaEyeArr.size / 63

  /** Swap geometry as a unit: the diffusion seed, per-frame shape and relative scale must agree. */
  internal fun withSourceGeometry(condFrame: FloatArray, canonical: FloatArray): DittoConsts {
    require(condFrame.size == DittoHostMath.MOTION_DIM && canonical.size == DittoHostMath.KP_FLOATS)
    return DittoConsts(
      emoSeq = emoSeq,
      chCondFrame = condFrame.copyOf(),
      chSc = canonical.copyOf(),
      chEyeOpen = chEyeOpen,
      chEyeBall = chEyeBall,
      chScale = condFrame[0] + 1f,
      vMin = vMin,
      vMax = vMax,
      deltaEyeArr = deltaEyeArr,
    )
  }

  init {
    require(emoSeq.size == 600 * EMO_DIM && chCondFrame.size == 265 && chSc.size == 63 && chEyeOpen.size == 2 &&
      chEyeBall.size == 6 && vMin.size == 265 && vMax.size == 265 && deltaEyeArr.size == 15 * 63) {
      "The Ditto constants have unexpected sizes."
    }
    for (a in arrayOf(emoSeq, chCondFrame, chSc, chEyeOpen, chEyeBall, vMin, vMax, deltaEyeArr)) {
      for (v in a) require(v.isFinite()) { "The Ditto constants contain invalid numbers." }
    }
    require(chScale.isFinite() && chScale > 0f) { "The Ditto constants contain an invalid scale." }
    for (i in 0 until 265) require(vMin[i] <= vMax[i]) { "The Ditto motion bounds are inverted at index $i." }
  }

  companion object {
    const val EMO_DIM = 8
    const val ASSET_BLOB = "dittoref/ditto_consts.f32le"
    const val ASSET_MANIFEST = "dittoref/ditto_consts_manifest.json"

    fun load(blob: InputStream, manifest: InputStream): DittoConsts {
      val b = F32Blob.load(blob, manifest)
      return DittoConsts(
        emoSeq = b.floats("emo_seq", 600, 8),
        chCondFrame = b.floats("ch_cond_frame", 265),
        chSc = b.floats("ch_sc", 63),
        chEyeOpen = b.floats("ch_eye_open", 2),
        chEyeBall = b.floats("ch_eye_ball", 6),
        chScale = b.floats("ch_scale", 1)[0],
        vMin = b.floats("v_min", 265),
        vMax = b.floats("v_max", 265),
        deltaEyeArr = b.floats("delta_eye_arr", 15, 63),
      )
    }
  }
}
