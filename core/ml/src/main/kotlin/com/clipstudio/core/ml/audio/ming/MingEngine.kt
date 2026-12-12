/*
 * Ported from inclusionAI/Ming-3.0-tts / litert-community/Ming-3.0-tts-0.5B (MIT License).
 */
package com.clipstudio.core.ml.audio.ming

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale
import java.util.Random
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import kotlin.math.min

/** One graph of a placement: where it runs and which file it loads. */
class RoleSpec(val backend: Backend, val file: String) {
  /** Latents per decoder call: `dec_c<N>_*.tflite` decodes `N` (default 16 for `dec_c16_wfp16.tflite`). */
  val decChunk: Int get() = Regex("dec_c(\\d+)").find(file)?.groupValues?.get(1)?.toInt() ?: HostMath.DEC_CHUNK
}

/**
 * Where each graph runs. Split = LM (`lm2_wfp16.tflite` with `prefill` + `step`) + `flow` + `agg`
 * with the stop head on the host, plus the VAE decoder (`dec_c16_wfp16.tflite`).
 */
class Placement(val name: String, val roles: Map<String, RoleSpec>) {
  val fused = "frame" in roles
  val usesNpu = roles.values.any { it.backend == Backend.NPU }

  fun summary(): String {
    val parts = ArrayList<String>()
    for ((role, r) in roles) {
      val pair = if (role == "prefill") "step" else if (role == "step") "prefill" else null
      if (pair != null && roles[pair]?.backend == r.backend) {
        if (role == "prefill") parts.add("${ROLE_NAMES.getValue("lm")} ${r.backend.label}")
      } else {
        parts.add("${ROLE_NAMES.getValue(role)} ${r.backend.label}")
      }
    }
    return parts.joinToString(" · ")
  }

  val npuRoles: List<String> get() = roles.filterValues { it.backend == Backend.NPU }.keys.toList()

  fun describe() = name + ": " + roles.entries.joinToString(", ") { (role, r) ->
    "$role ${r.backend.label}" + if (r.file != defaultFile(role)) " (${r.file})" else ""
  }

  /** The same placement with every NPU graph moved to the GPU. */
  fun withoutNpu(): Placement {
    if (!usesNpu) return this
    val out = LinkedHashMap<String, RoleSpec>()
    for ((role, r) in roles) {
      if (r.backend != Backend.NPU) {
        out[role] = r
        continue
      }
      when (role) {
        "prefill", "step" -> out["lm"] = RoleSpec(Backend.GPU32, defaultFile("lm"))
        "flow", "dec" -> out[role] = RoleSpec(Backend.GPU, r.file)
        else -> out[role] = RoleSpec(Backend.GPU32, r.file)
      }
    }
    return Placement("$name-gpu", out)
  }

  fun requiredFiles(): List<String> = roles.values.map { it.file }.distinct() + HOST_FILES

  companion object {
    const val GPU_D16 = "Q1D16"
    const val CPU_D16 = "Q5D16"
    const val DEFAULT = GPU_D16
    const val FAST = "Q4D16"

    val FILES = mapOf(
      "frame" to "frame2_wfp16.tflite",
      "lm" to "lm2_wfp16.tflite",
      "prefill" to "lm2_epsdiv_prefill_wfp16.tflite",
      "step" to "lm2_epsdiv_step_wfp16.tflite",
      "flow" to "flow_r4b_s10_wfp16.tflite",
      "agg" to "agg_r4b_wfp16.tflite",
      "dec" to "dec_c16_wfp16.tflite",
    )

    fun defaultFile(role: String) = FILES.getValue(role)

    val ROLE_NAMES = mapOf(
      "frame" to "LM step + flow",
      "lm" to "language model",
      "prefill" to "LM prefill",
      "step" to "LM step",
      "flow" to "flow",
      "agg" to "aggregator",
      "dec" to "decoder",
    )

    val PRESETS = mapOf(
      "P1" to "frame:gpu32,dec:gpu",
      "P2" to "lm:gpu32,flow:gpu32@flow_wfp16.tflite,agg:gpu32@agg_wfp16.tflite,dec:gpu",
      "P3" to "lm:cpu,flow:gpu32@flow_wfp16.tflite,agg:gpu32@agg_wfp16.tflite,dec:gpu",
      "P4" to "frame:gpu16a32,dec:gpu",
      "P5" to "lm:gpu32,flow:gpu@flow_wfp16.tflite,agg:gpu32@agg_wfp16.tflite,dec:gpu",
      "Q1" to "lm:gpu32,flow:gpu,agg:gpu32,dec:gpu",
      "Q1D16" to "lm:gpu32,flow:gpu,agg:gpu32,dec:gpu@dec_c16_wfp16.tflite",
      "Q1C" to "lm:gpu32,flow:gpu,agg:gpu32,dec:cpu@dec_c16_wfp16.tflite",
      "Q2" to "lm:gpu32,flow:npu,agg:gpu32,dec:gpu@dec_c16_wfp16.tflite",
      "Q2C" to "lm:gpu32,flow:npu,agg:gpu32,dec:cpu@dec_c16_wfp16.tflite",
      "Q2D16" to "lm:gpu32,flow:npu,agg:gpu32,dec:gpu@dec_c16_wfp16.tflite",
      "Q4" to "prefill:npu,step:npu,flow:npu,agg:npu,dec:npu@dec_c16_wfp16.tflite",
      "Q4D16" to "prefill:npu,step:npu,flow:npu,agg:npu,dec:npu@dec_c16_wfp16.tflite",
      "Q5" to "lm:cpu,flow:cpu,agg:cpu,dec:cpu",
      "Q5D16" to "lm:cpu,flow:cpu,agg:cpu,dec:cpu@dec_c16_wfp16.tflite",
    )

    fun parse(s: String?): Placement {
      val key = (s ?: DEFAULT).uppercase(Locale.US)
      val spec = PRESETS[key] ?: s!!
      val roles = LinkedHashMap<String, RoleSpec>()
      for (part in spec.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
        val (role, rest) = part.split(':', limit = 2)
        require(role in FILES) { "unknown graph role '$role'" }
        val at = rest.indexOf('@')
        val be = Backend.parse(if (at < 0) rest else rest.substring(0, at))
        roles[role] = RoleSpec(be, if (at < 0) defaultFile(role) else rest.substring(at + 1))
      }
      val lm = "lm" in roles || ("prefill" in roles && "step" in roles)
      require(("frame" in roles) != (lm && "flow" in roles && "agg" in roles)) {
        "a placement needs either frame, or lm (or prefill + step) + flow + agg"
      }
      require(!("lm" in roles && ("prefill" in roles || "step" in roles))) { "lm and prefill / step exclude each other" }
      require("dec" in roles) { "a placement needs dec" }
      return Placement(if (key in PRESETS) key else "custom", roles)
    }

    val HOST_FILES = listOf(
      "embed_tokens_f16.bin",
      "temb_epss10.bin",
      "istft_window.bin",
      "stop_head.bin",
      "char_classes.bin",
      "tokenizer_vocab.txt",
      "tokenizer_merges.txt",
      "tokenizer_added.txt",
    )
  }
}

/** A pre-encoded voice fixture (prompt latents + projected rows + speaker row). */
class VoiceFile(
  val promptText: String,
  val steps: Int,
  val promptLatent: FloatArray,
  val latentRows: FloatArray,
  val speakerRow: FloatArray,
) {
  companion object {
    fun load(bin: File, txt: File): VoiceFile {
      val meta = txt.readLines(Charsets.UTF_8).filter { it.isNotEmpty() }.associate {
        val t = it.indexOf('\t')
        it.substring(0, t) to it.substring(t + 1)
      }
      val steps = meta.getValue("prompt_latent").split(',')[0].toInt()
      val all = HostMath.readF32(bin)
      val a = steps * HostMath.LATENT
      val b = a + steps * HostMath.HIDDEN
      return VoiceFile(
        meta.getValue("prompt_text"),
        steps,
        all.copyOfRange(0, a),
        all.copyOfRange(a, b),
        all.copyOfRange(b, b + HostMath.HIDDEN),
      )
    }
  }
}

/** One synthesis request: a built-in (IP) voice, or a [VoiceFile]. */
class Request(val text: String, val languageId: String, val ip: String?, val voice: VoiceFile? = null)

/** Per-fragment measurements (ms are wall times). */
class FragmentStats {
  var promptTokens = 0
  var steps = 0
  var stopped = false
  var samples = 0
  var prefillMs = 0.0
  var frameMs = ArrayList<Double>()
  var frameWriteMs = ArrayList<Double>()
  var lmMs = ArrayList<Double>()
  var flowMs = ArrayList<Double>()
  var aggMs = ArrayList<Double>()
  var decMs = ArrayList<Double>()
  var istftMs = ArrayList<Double>()
  var firstPcmMs = -1.0
  var framesEndMs = 0.0
  var totalMs = 0.0
  val stopP1 = ArrayList<Float>()
  var ids: IntArray = IntArray(0)
  var latents: ArrayList<FloatArray>? = null
}

/**
 * Ming-3.0-tts-0.5B on LiteRT 2.3.0 [com.google.ai.edge.litert.CompiledModel].
 *
 * Host loop matches `contract.json`: prompt ids -> embedding rows -> prefill in 64-token chunks ->
 * one frame per 80 ms latent -> VAE decoder every [decChunk] latents -> streaming ISTFT -> 44.1 kHz
 * mono float PCM.
 */
class MingEngine(
  private val dir: File,
  val placement: Placement,
  shareConstants: Boolean = true,
  acc: Accelerators? = null,
  val decoderThread: Boolean = true,
  val decoderGate: Boolean = false,
  graphFactory: ((role: String, file: File, backend: Backend) -> GraphCall)? = null,
) : Closeable {
  val cc = CharClasses.load(File(dir, "char_classes.bin"))
  val tokenizer = QwenTokenizer(
    File(dir, "tokenizer_vocab.txt"),
    File(dir, "tokenizer_merges.txt"),
    File(dir, "tokenizer_added.txt"),
    cc,
  )
  val frontend = TextFrontend(cc)
  private val embedChannel = RandomAccessFile(File(dir, "embed_tokens_f16.bin"), "r").channel
  private val embed: MappedByteBuffer =
    embedChannel.map(FileChannel.MapMode.READ_ONLY, 0, embedChannel.size()).also {
      it.order(ByteOrder.LITTLE_ENDIAN)
    }
  private val temb = HostMath.readF32(File(dir, "temb_epss10.bin"))
  val istft = Istft(HostMath.readF32(File(dir, "istft_window.bin")))
  private val stopHead = StopHead(File(dir, "stop_head.bin"))
  private val decExec: ExecutorService? =
    if (decoderThread) Executors.newSingleThreadExecutor { Thread(it, "ming3tts-decoder") } else null

  val graphs = LinkedHashMap<String, GraphCall>()

  /** Dedicated decoder-only LiteRT environment so GPU decode overlaps LM/flow GPU work. */
  private var decoderAccelerators: Accelerators? = null

  /** Released when a flow call starts; a gated decoder chunk waits for it. */
  private val flowWindow = Semaphore(0)

  init {
    try {
      require(temb.size == HostMath.FLOW_STEPS * HostMath.TEMB) {
        "temb_epss10.bin length ${temb.size}, expected ${HostMath.FLOW_STEPS * HostMath.TEMB}"
      }
      require(graphFactory != null || acc != null) { "MingEngine requires Accelerators or graphFactory" }
      val order = placement.roles.entries.sortedBy { if (it.value.backend == Backend.NPU) 0 else 1 }
      for ((role, r) in order) {
        val file = File(dir, r.file)
        graphs[role] = graphFactory?.invoke(role, file, r.backend)
          ?: run {
            // The decoder runs on its own thread; giving a GPU decoder its own Environment + GPU
            // lock lets decode overlap the next LM/flow frame instead of serializing behind them.
            // NPU AOT decoders keep the shared Environment so the isolated NPU dispatch dir applies.
            val graphAcc = if (role == "dec" && decoderThread && r.backend != Backend.CPU && r.backend != Backend.NPU) {
              Accelerators.isolatedDecoderEnvironment(acc!!.xnnPackCacheDir, acc.gpuCacheDir).also { decoderAccelerators = it }
            } else {
              acc!!
            }
            Graph(graphAcc, file, r.backend, Graph.signaturesOf(role), shareConstants, constantInputsForRole(role))
          }
      }
    } catch (t: Throwable) {
      close()
      throw t
    }
  }

  val compileMs: Map<String, Double> get() = graphs.mapValues { it.value.compileMs }

  /** Latents per decoder call of this placement's decoder file. */
  val decChunk = placement.roles.getValue("dec").decChunk

  // ---- host state, reused across fragments ------------------------------
  private val pk = FloatArray(HostMath.KV * HostMath.LM_PAST * HostMath.HEAD_DIM)
  private val pv = FloatArray(pk.size)
  private val cos64 = FloatArray(64 * 64)
  private val sin64 = FloatArray(64 * 64)
  private val cos1 = FloatArray(64)
  private val sin1 = FloatArray(64)
  private val mask1 = FloatArray(HostMath.LM_PAST + 1)

  fun embedRow(id: Int, out: FloatArray, off: Int) {
    var b = id * HostMath.HIDDEN * 2
    for (j in 0 until HostMath.HIDDEN) {
      out[off + j] = HostMath.halfToFloat(embed.getShort(b).toInt() and 0xffff)
      b += 2
    }
  }

  /** Synthesize full multi-fragment text into normalized 44.1 kHz mono PCM samples. */
  fun synthesizeToPcm(
    text: String,
    languageId: String?,
    ip: String? = PromptContract.defaultVoiceForLanguage(languageId),
    seed: Long = HostMath.DEFAULT_SEED,
    cancelled: () -> Boolean = { false },
    voice: VoiceFile? = null,
  ): FloatArray {
    val fragments = frontend.prepare(text, languageId)
    require(fragments.isNotEmpty()) { "Synthesis text contains no speakable content." }

    val chunks = ArrayList<FloatArray>()
    var totalSamples = 0
    val lock = Any()

    for ((idx, frag) in fragments.withIndex()) {
      val trimmer = SilenceTrimmer(HostMath.SAMPLE_RATE) { pcm ->
        synchronized(lock) {
          chunks.add(pcm)
          totalSamples += pcm.size
        }
      }
      generate(
        // A cloned voice replaces the built-in voice instruction (host_mirror.fixture_request).
        req = Request(frag, languageId ?: "en", if (voice != null) null else ip, voice),
        noise = gaussianNoise(seed + idx),
        onPcm = { trimmer.push(it) },
        cancelled = cancelled,
      )
      trimmer.finish()
    }

    val out = FloatArray(totalSamples)
    var offset = 0
    synchronized(lock) {
      for (chunk in chunks) {
        System.arraycopy(chunk, 0, out, offset, chunk.size)
        offset += chunk.size
      }
    }
    return out
  }

  private inner class Decoder(private val st: FragmentStats, private val sink: (FloatArray) -> Unit) {
    val lats = ArrayList<FloatArray>()
    private val chunk = decChunk
    private val positions = HostMath.POS_PER_LATENT * chunk
    private var a = 0
    private var dpk = FloatArray(HostMath.KV * HostMath.DEC_PAST * HostMath.HEAD_DIM)
    private var dpv = FloatArray(dpk.size)
    private val stream = istft.Stream()
    private val cosC = FloatArray(positions * 64)
    private val sinC = FloatArray(positions * 64)
    private val window = FloatArray((chunk + 2) * HostMath.LATENT)
    private val frameBuf = FloatArray(3528)
    private val dec = graphs.getValue("dec")

    fun drain(last: Boolean) {
      while (lats.size >= a + chunk + 1 || (last && a < lats.size)) {
        if (decoderGate && !last) {
          flowWindow.drainPermits()
          flowWindow.acquire()
        }
        val td = System.nanoTime()
        HostMath.decLatentWindow(lats, a, chunk, window)
        HostMath.rope(4 * a, positions, cosC, sinC)
        val o = dec.call("dec", arrayOf(window, cosC, sinC, HostMath.decMask(4 * a, positions), dpk, dpv))
        dpk = o[1]!!
        dpv = o[2]!!
        val head = o[0]!!
        val ti = System.nanoTime()
        st.decMs.add((ti - td) / 1e6)
        val real = if (last) min(chunk, lats.size - a) else chunk
        for (r in 0 until 4 * real) {
          istft.frame(head, r * HostMath.HEAD_WIDTH, frameBuf)
          stream.push(frameBuf)
        }
        stream.flush(sink)
        st.istftMs.add((System.nanoTime() - ti) / 1e6)
        a += chunk
      }
    }

    fun finish() = stream.finish(sink)
  }

  private class DecoderFeed(private val d: Decoder, private val window: Semaphore) {
    private val queue = LinkedBlockingQueue<FloatArray>()
    @Volatile private var abort = false
    lateinit var future: Future<*>

    fun start(exec: ExecutorService) {
      future = exec.submit(
        Runnable {
          while (true) {
            val x = queue.take()
            if (abort) break
            if (x === END) {
              d.drain(true)
              d.finish()
              break
            }
            d.lats.add(x)
            d.drain(false)
          }
        },
      )
    }

    fun add(latent: FloatArray) {
      if (future.isDone) await()
      queue.put(latent)
    }

    fun end() {
      queue.put(END)
      window.release()
    }

    fun abort() {
      abort = true
      queue.put(END)
      window.release()
      runCatching { future.get() }
    }

    fun await() {
      try {
        future.get()
      } catch (e: ExecutionException) {
        throw e.cause ?: e
      }
    }

    companion object {
      private val END = FloatArray(0)
    }
  }

  /**
   * Synthesize one fragment. [noise] gives the 64 Gaussian values of frame `step`; [onPcm] receives
   * final 44.1 kHz samples as they become available; [cancelled] is polled per frame.
   */
  fun generate(
    req: Request,
    noise: (Int) -> FloatArray,
    onPcm: (FloatArray) -> Unit,
    cancelled: () -> Boolean = { false },
    keepLatents: Boolean = false,
    maxDecodeSteps: Int = 1000,
  ): FragmentStats {
    val st = FragmentStats()
    val t0 = System.nanoTime()
    fun ms(a: Long, b: Long) = (b - a) / 1e6
    val v = req.voice
    val built = PromptContract.buildInputIds(
      tokenizer,
      PromptContract.ttsPrompt(req.languageId),
      req.text,
      req.ip?.let { PromptContract.ipInstruction(it) },
      v?.promptText,
      v?.steps ?: 0,
    )
    val ids = built.ids
    val l = ids.size
    st.ids = ids
    st.promptTokens = l
    require(l < HostMath.MAX_CACHE_LEN - 1) { "prompt of $l tokens leaves no room to speak" }
    val h = HostMath.HIDDEN
    val rows = FloatArray(l * h)
    for (i in 0 until l) embedRow(ids[i], rows, i * h)
    for (p in built.speakerPositions) {
      if (v == null) rows.fill(0f, p * h, (p + 1) * h) else System.arraycopy(v.speakerRow, 0, rows, p * h, h)
    }
    if (v != null) System.arraycopy(v.latentRows, 0, rows, built.latentStart * h, v.steps * h)

    // ---- prefill rows[0 : L-1] in 64-token chunks
    pk.fill(0f)
    pv.fill(0f)
    val pre = graphs["frame"] ?: graphs["lm"] ?: graphs.getValue("prefill")
    val x64 = FloatArray(64 * h)
    val slot = HostMath.LM_PAST * HostMath.HEAD_DIM
    var start = 0
    while (start < l - 1) {
      val n = min(64, l - 1 - start)
      x64.fill(0f)
      System.arraycopy(rows, start * h, x64, 0, n * h)
      HostMath.rope(start, 64, cos64, sin64)
      val out = pre.call("prefill", arrayOf(x64, cos64, sin64, HostMath.lmMask(start, 64), pk, pv), intArrayOf(1, 2))
      val k = out[1]!!
      val vv = out[2]!!
      for (g in 0 until HostMath.KV) {
        System.arraycopy(k, g * 64 * 64, pk, g * slot + start * 64, n * 64)
        System.arraycopy(vv, g * 64 * 64, pv, g * slot + start * 64, n * 64)
      }
      start += 64
      if (cancelled()) throw CancellationException("cancelled")
    }
    val tPre = System.nanoTime()
    st.prefillMs = ms(t0, tPre)

    // ---- frames
    var hist = if (v != null) v.promptLatent.copyOfRange((v.steps - 1) * 64, v.steps * 64) else FloatArray(64)
    var x = rows.copyOfRange((l - 1) * h, l * h)
    val lats = ArrayList<FloatArray>()
    val budget = HostMath.MAX_CACHE_LEN - l
    val maxSteps = min(maxDecodeSteps, budget)
    val sink: (FloatArray) -> Unit = { pcm ->
      if (st.firstPcmMs < 0) st.firstPcmMs = ms(t0, System.nanoTime())
      st.samples += pcm.size
      onPcm(pcm)
    }
    val decoder = Decoder(st, sink)
    flowWindow.drainPermits()
    val feed = decExec?.let { DecoderFeed(decoder, flowWindow).also { f -> f.start(it) } }
    val stepGraph = graphs["lm"] ?: graphs["step"]
    try {
      for (step in 0 until maxSteps) {
        if (cancelled()) throw CancellationException("cancelled")
        val pos = l - 1 + step
        HostMath.rope(pos, 1, cos1, sin1)
        HostMath.lmMask(pos, 1, mask1)
        val nz = noise(step)
        val tf = System.nanoTime()
        val latent: FloatArray
        var eNext: FloatArray? = null
        val logits: FloatArray
        var writeMs: Double
        if (placement.fused) {
          val g = graphs.getValue("frame")
          val out = g.call("frame", arrayOf(x, hist, nz, temb, cos1, sin1, mask1, pk, pv))[0]!!
          writeMs = g.lastWriteMs
          latent = out.copyOfRange(HostMath.OUT_LATENT, HostMath.OUT_LATENT + 64)
          eNext = out.copyOfRange(HostMath.OUT_ENEXT, HostMath.OUT_ENEXT + h)
          logits = out.copyOfRange(HostMath.OUT_STOP, HostMath.OUT_STOP + 2)
          for (gi in 0 until HostMath.KV) {
            System.arraycopy(out, HostMath.OUT_K + gi * 64, pk, gi * slot + pos * 64, 64)
            System.arraycopy(out, HostMath.OUT_V + gi * 64, pv, gi * slot + pos * 64, 64)
          }
        } else {
          val lm = stepGraph!!
          val o = lm.call("step", arrayOf(x, cos1, sin1, mask1, pk, pv))
          writeMs = lm.lastWriteMs
          val z = o[0]!!
          val k = o[1]!!
          val vv = o[2]!!
          for (gi in 0 until HostMath.KV) {
            System.arraycopy(k, gi * 64, pk, gi * slot + pos * 64, 64)
            System.arraycopy(vv, gi * 64, pv, gi * slot + pos * 64, 64)
          }
          logits = stopHead.logits(z)
          val tl = System.nanoTime()
          st.lmMs.add(ms(tf, tl))
          val fl = graphs.getValue("flow")
          if (decoderGate) flowWindow.release()
          latent = fl.call("flow", arrayOf(z, hist, nz, temb))[0]!!
          st.flowMs.add(ms(tl, System.nanoTime()))
          writeMs += fl.lastWriteMs
        }
        var frameMs = ms(tf, System.nanoTime())
        lats.add(latent)
        val (stop, p1) = HostMath.stopDecision(logits[0], logits[1], step)
        st.stopP1.add(p1)
        val last = stop || step == maxSteps - 1
        if (feed != null) {
          feed.add(latent)
          if (last) feed.end()
        } else {
          decoder.lats.add(latent)
          decoder.drain(last)
        }
        if (stop) {
          st.stopped = true
          st.frameMs.add(frameMs)
          st.frameWriteMs.add(writeMs)
          break
        }
        if (!last) {
          if (eNext == null) {
            val ta = System.nanoTime()
            val ag = graphs.getValue("agg")
            eNext = ag.call("agg", arrayOf(latent))[0]!!
            val aggMs = ms(ta, System.nanoTime())
            st.aggMs.add(aggMs)
            frameMs += aggMs
            writeMs += ag.lastWriteMs
          }
          x = eNext
          hist = latent
        }
        st.frameMs.add(frameMs)
        st.frameWriteMs.add(writeMs)
      }
      st.framesEndMs = ms(t0, System.nanoTime())
      if (feed != null) feed.await() else decoder.finish()
    } catch (e: Throwable) {
      feed?.abort()
      throw e
    }
    st.steps = lats.size
    if (keepLatents) st.latents = lats
    st.totalMs = ms(t0, System.nanoTime())
    safeLogInfo(
      Graph.TAG,
      "fragment: $l prompt tokens, ${st.steps} steps (stop=${st.stopped}), " +
        "${st.samples} samples, prefill ${"%.0f".format(Locale.US, st.prefillMs)} ms, " +
        "frame median ${"%.1f".format(Locale.US, median(st.frameMs))} ms, total ${"%.0f".format(Locale.US, st.totalMs)} ms",
    )
    return st
  }

  override fun close() {
    decExec?.shutdown()
    graphs.values.forEach { runCatching { it.close() } }
    graphs.clear()
    runCatching { decoderAccelerators?.close() }
    decoderAccelerators = null
    runCatching { embedChannel.close() }
  }

  companion object {
    /** `temb` (the 10-step time-embedding table) never changes: upload it to each graph once. */
    internal fun constantInputsForRole(role: String): Map<String, Set<Int>> = when (role) {
      "frame" -> mapOf("frame" to setOf(3))
      "flow" -> mapOf("flow" to setOf(3))
      else -> emptyMap()
    }

    fun median(a: List<Double>): Double {
      if (a.isEmpty()) return Double.NaN
      val s = a.sorted()
      return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** Files of [placement] that are not in [dir]. */
    fun missingFiles(dir: File, placement: Placement): List<String> {
      val have = dir.list()?.toSet() ?: emptySet()
      return placement.requiredFiles().filter { it !in have }
    }

    /** Frame noise for normal synthesis: N(0, 1), one 64-vector per frame. */
    fun gaussianNoise(seed: Long): (Int) -> FloatArray {
      val r = Random(seed)
      return { FloatArray(64) { r.nextGaussian().toFloat() } }
    }
  }
}
