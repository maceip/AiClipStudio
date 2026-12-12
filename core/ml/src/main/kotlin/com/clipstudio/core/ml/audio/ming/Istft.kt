/*
 * Ported from inclusionAI/Ming-3.0-tts / litert-community/Ming-3.0-tts-0.5B (MIT License).
 */
package com.clipstudio.core.ml.audio.ming

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * The VAE decoder's ISTFT head on the host: a head row `[3530]` = 1765 log-magnitudes + 1765
 * phases -> `mag = min(exp(.), 100)` -> complex spectrum -> 3528-point inverse real FFT (float64)
 * -> times the checkpoint's window (bf16-rounded Hann, NOT an exact Hann) -> overlap-add with hop
 * 882 and "same" padding (1323 samples trimmed at the start and at the end of the utterance).
 *
 * The stream emits every sample as soon as no later frame can touch it, with the same float32 adds
 * in the same order as the whole-utterance fold, so streamed and offline audio are equal.
 */
class Istft(private val window: FloatArray) {
  val n = window.size              // 3528
  val hop = 882
  val pad = (n - hop) / 2          // 1323
  private val half = n / 2 + 1     // 1765
  private val fft = MixedRadixFft(n)
  private val re = FloatArray(n)
  private val im = FloatArray(n)
  private val w2 = FloatArray(n) { window[it] * window[it] }

  init {
    require(n == 3528) { "window length $n" }
  }

  /** One head row -> one windowed frame [3528] (float32). */
  fun frame(head: FloatArray, off: Int, out: FloatArray) {
    for (k in 0 until half) {
      val mag = min(exp(head[off + k].toDouble()).toFloat(), 100f)
      val p = head[off + half + k].toDouble()
      re[k] = mag * cos(p).toFloat()
      im[k] = mag * sin(p).toFloat()
    }
    // irfft: Hermitian extension; the imaginary parts of bins 0 and n/2 are ignored
    im[0] = 0f
    im[half - 1] = 0f
    for (k in 1 until half - 1) {
      re[n - k] = re[k]
      im[n - k] = -im[k]
    }
    fft.inverse(re, im)
    val scale = 1f / n
    for (t in 0 until n) out[t] = re[t] * scale * window[t]
  }

  /** Streaming overlap-add of windowed frames; [flush] / [finish] emit finalized samples. */
  inner class Stream {
    private var y = FloatArray(4 * n)
    private var env = FloatArray(4 * n)
    private var used = 0         // valid length of y / env
    private var frames = 0       // frames pushed
    private var done = 0         // fold-coordinate samples already emitted (incl. the pad)

    fun push(frame: FloatArray) {
      val need = frames * hop + n - done
      if (y.size < need) {
        y = y.copyOf(need * 2)
        env = env.copyOf(need * 2)
      }
      if (used < need) used = need
      val o = frames * hop - done
      for (t in 0 until n) {
        y[o + t] += frame[t]
        env[o + t] += w2[t]
      }
      frames++
    }

    /** Emit the samples before the next frame's start (call after a batch of [push]). */
    fun flush(sink: (FloatArray) -> Unit) = emit(frames * hop, sink)

    fun finish(sink: (FloatArray) -> Unit) {
      if (frames == 0) return
      emit((frames - 1) * hop + n - pad, sink)
    }

    private fun emit(upto: Int, sink: (FloatArray) -> Unit) {
      val k = upto - done
      if (k <= 0) return
      val lo = maxOf(0, pad - done)
      if (lo < k) {
        sink(
          FloatArray(k - lo) { idx ->
            val denom = env[lo + idx]
            if (denom > 1e-12f) y[lo + idx] / denom else 0f
          },
        )
      }
      System.arraycopy(y, k, y, 0, used - k)
      System.arraycopy(env, k, env, 0, used - k)
      java.util.Arrays.fill(y, used - k, used, 0f)
      java.util.Arrays.fill(env, used - k, used, 0f)
      used -= k
      done = upto
    }
  }
}

/**
 * In-place complex FFT for any n factored into small primes (here 3528 = 2^3 * 3^2 * 7^2).
 * float32 throughout: half the memory bandwidth of the original float64 version, with rounding
 * error (~1e-6 relative) far below the FP16 decoder output noise this FFT serves.
 */
class MixedRadixFft(private val n: Int) {
  private val factors = IntList()
  private val cosT = FloatArray(n) { cos(2.0 * PI * it / n).toFloat() }
  private val sinT = FloatArray(n) { sin(2.0 * PI * it / n).toFloat() }
  private val tr = FloatArray(n)
  private val ti = FloatArray(n)
  private val sr = FloatArray(64)
  private val si = FloatArray(64)

  init {
    var m = n
    var p = 2
    while (m > 1) {
      while (m % p == 0) {
        factors.add(p)
        m /= p
      }
      p++
      require(p <= 64 || m == 1) { "n=$n has a large prime factor" }
    }
  }

  /** x <- sum_k x[k] exp(+2 pi i k t / n) (no 1/n). */
  fun inverse(re: FloatArray, im: FloatArray) {
    System.arraycopy(re, 0, tr, 0, n)
    System.arraycopy(im, 0, ti, 0, n)
    rec(tr, ti, 0, 1, re, im, 0, n, 0)
  }

  // Decimation in time: out[outOff .. outOff+len) = DFT of in[inOff + j*stride], j < len.
  private fun rec(
    inR: FloatArray,
    inI: FloatArray,
    inOff: Int,
    stride: Int,
    outR: FloatArray,
    outI: FloatArray,
    outOff: Int,
    len: Int,
    fi: Int,
  ) {
    if (len == 1) {
      outR[outOff] = inR[inOff]
      outI[outOff] = inI[inOff]
      return
    }
    val p = factors[fi]
    val m = len / p
    for (r in 0 until p) {
      rec(inR, inI, inOff + r * stride, stride * p, outR, outI, outOff + r * m, m, fi + 1)
    }
    val tw = n / len
    for (k in 0 until m) {
      for (r in 0 until p) {
        sr[r] = outR[outOff + r * m + k]
        si[r] = outI[outOff + r * m + k]
      }
      for (q in 0 until p) {
        val idx = k + q * m
        var accR = 0f
        var accI = 0f
        for (r in 0 until p) {
          val e = (r.toLong() * idx % len).toInt() * tw
          val c = cosT[e]
          val s = sinT[e]
          accR += sr[r] * c - si[r] * s
          accI += sr[r] * s + si[r] * c
        }
        outR[outOff + idx] = accR
        outI[outOff + idx] = accI
      }
    }
  }
}

/**
 * Streaming form of upstream `trim_trailing_silence` (ming_tts.py), one per fragment: scores
 * 0.1 s frames by mean |x|, keeps everything up to the last frame above 1e-3 plus a 0.3 s tail,
 * drops the sub-frame remainder.
 */
class SilenceTrimmer(sampleRate: Int, private val out: (FloatArray) -> Unit) {
  private val frame = (sampleRate * 0.1).toInt().coerceAtLeast(1)
  private val tail = (sampleRate * 0.3).toInt().coerceAtLeast(1)
  private val cur = FloatArray(frame)
  private var curN = 0
  private val held = ArrayList<FloatArray>()
  private var frames = 0
  private var keepUpTo = tail.toLong()
  private var emitted = 0L
  private val head = ArrayList<FloatArray>()

  fun push(pcm: FloatArray) {
    if (frames == 0) head.add(pcm.copyOf())
    var i = 0
    while (i < pcm.size) {
      val n = minOf(frame - curN, pcm.size - i)
      System.arraycopy(pcm, i, cur, curN, n)
      curN += n
      i += n
      if (curN == frame) completeFrame()
    }
  }

  private fun completeFrame() {
    var s = 0.0
    for (v in cur) s += abs(v)
    val loud = s / frame > 1e-3
    val f = cur.copyOf()
    val startSample = frames.toLong() * frame
    frames++
    curN = 0
    head.clear()
    if (loud) {
      for (h in held) emit(h)
      held.clear()
      keepUpTo = startSample + frame + tail
      emit(f)
      return
    }
    val keep = (keepUpTo - startSample).coerceIn(0L, frame.toLong()).toInt()
    if (held.isEmpty() && keep == frame) {
      emit(f)
    } else if (held.isEmpty() && keep > 0) {
      emit(f.copyOfRange(0, keep))
      held.add(f.copyOfRange(keep, frame))
    } else {
      held.add(f)
    }
  }

  private fun emit(a: FloatArray) {
    if (a.isEmpty()) return
    emitted += a.size
    out(a)
  }

  /** End of the fragment. */
  fun finish() {
    if (frames == 0) {
      for (h in head) emit(h)
    }
    held.clear()
    head.clear()
  }
}
