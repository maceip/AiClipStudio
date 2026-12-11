package com.clipstudio.core.ml.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarFrameState
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device lip-sync avatar pipeline powered by LiteRT CompiledModel (GPU/NPU/CPU).
 * Maps audio log-mel / viseme feature frames into 96x64 RGBA mouth-region Bitmaps
 * suitable for real-time Media3 OverlayEffect + GlShaderProgram compositing over a base portrait.
 */
interface AvatarLipSyncPipeline {
  val frameState: StateFlow<AvatarFrameState>
  val isModelLoaded: StateFlow<Boolean>
  val selectedAccelerator: StateFlow<AvatarAccelerator>

  /** Thread-safe handle to the latest synthesized 96x64 mouth-region Bitmap for Media3 OverlayEffect. */
  fun latestMouthRegionBitmap(): Bitmap?

  suspend fun setAccelerator(accelerator: AvatarAccelerator): Result<Unit>
  suspend fun importAndLoadAvatarModel(uri: Uri, accelerator: AvatarAccelerator = selectedAccelerator.value): Result<String>
  suspend fun loadAvatarModel(modelPath: String, accelerator: AvatarAccelerator = selectedAccelerator.value): Result<Unit>
  suspend fun extractMelEnvelopeFromWav(wavFilePath: String, targetFrames: Int = 180): FloatArray
  suspend fun inferFrame(
    melBands: FloatArray,
    audioRms: Float,
    timeSeconds: Float,
    phonemeHint: Char = ' ',
  ): AvatarFrameState
  suspend fun close()
}

@Singleton
class LiteRtAvatarLipSyncPipeline @Inject constructor(
  @ApplicationContext private val context: Context,
) : AvatarLipSyncPipeline {

  private val executor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "clipstudio-litert-avatar")
  }
  private val dispatcher = executor.asCoroutineDispatcher()
  private val mutex = Mutex()

  private var compiledModel: CompiledModel? = null
  private var inputBuffers: List<TensorBuffer> = emptyList()
  private var outputBuffers: List<TensorBuffer> = emptyList()
  private var loadedModelPath: String? = null
  private var loadedModelName: String? = null

  private val mouthBitmapRef = AtomicReference<Bitmap?>(null)

  private val _selectedAccelerator = MutableStateFlow(AvatarAccelerator.GPU)
  override val selectedAccelerator: StateFlow<AvatarAccelerator> = _selectedAccelerator.asStateFlow()

  private val _frameState = MutableStateFlow(AvatarFrameState())
  override val frameState: StateFlow<AvatarFrameState> = _frameState.asStateFlow()

  private val _isModelLoaded = MutableStateFlow(false)
  override val isModelLoaded: StateFlow<Boolean> = _isModelLoaded.asStateFlow()

  override fun latestMouthRegionBitmap(): Bitmap? = mouthBitmapRef.get()

  override suspend fun setAccelerator(accelerator: AvatarAccelerator): Result<Unit> {
    _selectedAccelerator.value = accelerator
    val path = loadedModelPath
    return if (path != null) {
      loadAvatarModel(path, accelerator)
    } else {
      _frameState.value = _frameState.value.copy(activeAccelerator = accelerator)
      Result.success(Unit)
    }
  }

  override suspend fun importAndLoadAvatarModel(
    uri: Uri,
    accelerator: AvatarAccelerator,
  ): Result<String> = withContext(dispatcher) {
    val avatarDir = File(context.filesDir, "avatar_models").apply { mkdirs() }
    val destFile = File(avatarDir, "avatar_lipsync_${System.currentTimeMillis()}.tflite")
    val copyResult = runCatching {
      context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(destFile).use { output -> input.copyTo(output, 64 * 1024) }
      } ?: error("Unable to open .tflite URI")
    }
    if (copyResult.isFailure) {
      return@withContext Result.failure(copyResult.exceptionOrNull()!!)
    }
    loadAvatarModel(destFile.absolutePath, accelerator).map { destFile.name }
  }

  override suspend fun loadAvatarModel(
    modelPath: String,
    accelerator: AvatarAccelerator,
  ): Result<Unit> = withContext(dispatcher) {
    mutex.withLock {
      val file = File(modelPath)
      if (!file.exists()) {
        return@withContext Result.failure(IllegalArgumentException("Avatar LiteRT .tflite file not found"))
      }
      releaseLocked()
      _selectedAccelerator.value = accelerator
      try {
        val options = when (accelerator) {
          AvatarAccelerator.NPU -> CompiledModel.Options(Accelerator.NPU, Accelerator.GPU, Accelerator.CPU)
          AvatarAccelerator.GPU -> CompiledModel.Options(Accelerator.GPU, Accelerator.CPU)
          AvatarAccelerator.CPU -> CompiledModel.Options(Accelerator.CPU)
        }
        val model = CompiledModel.create(file.absolutePath, options)
        val inputs = model.createInputBuffers()
        val outputs = model.createOutputBuffers()
        // Warm-up inference to compile delegate kernels off the main thread
        // Zero the inputs first: fresh buffers are uninitialised native memory.
        inputs.forEach { buf -> buf.writeFloat(FloatArray(buf.readFloat().size)) }
        model.run(inputs, outputs)
        compiledModel = model
        inputBuffers = inputs
        outputBuffers = outputs
        loadedModelPath = file.absolutePath
        loadedModelName = file.name
        _isModelLoaded.value = true
        _frameState.value = _frameState.value.copy(
          usingLiteRtModel = true,
          activeAccelerator = accelerator,
          loadedModelName = file.name,
          fallbackReason = null,
        )
        Result.success(Unit)
      } catch (t: Throwable) {
        releaseLocked()
        _frameState.value = _frameState.value.copy(
          usingLiteRtModel = false,
          activeAccelerator = accelerator,
          fallbackReason = "LiteRT ${accelerator.label} init failed (${t.message ?: "unsupported model"}) — fallback active",
        )
        Result.failure(t)
      }
    }
  }

  /**
   * Computes normalized frame-by-frame acoustic energy from a recorded 16-bit mono PCM WAV file.
   */
  override suspend fun extractMelEnvelopeFromWav(
    wavFilePath: String,
    targetFrames: Int,
  ): FloatArray = withContext(dispatcher) {
    val file = File(wavFilePath)
    if (!file.exists() || file.length() <= 44L) return@withContext FloatArray(0)
    runCatching {
      val bytes = FileInputStream(file).use { input ->
        input.skip(44L) // Standard RIFF WAV header
        input.readBytes()
      }
      val sampleCount = bytes.size / 2
      if (sampleCount == 0) return@withContext FloatArray(0)
      val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
      val frameCount = targetFrames.coerceAtLeast(16)
      val samplesPerFrame = (sampleCount / frameCount).coerceAtLeast(1)
      FloatArray(frameCount) { frameIdx ->
        val start = frameIdx * samplesPerFrame
        val end = ((frameIdx + 1) * samplesPerFrame).coerceAtMost(sampleCount)
        var sumSq = 0.0
        for (i in start until end) {
          val s = bb.getShort(i * 2).toDouble() / Short.MAX_VALUE.toDouble()
          sumSq += s * s
        }
        val rms = sqrt(sumSq / (end - start).coerceAtLeast(1)).toFloat()
        (rms * 3.8f).coerceIn(0f, 1f)
      }
    }.getOrDefault(FloatArray(0))
  }

  override suspend fun inferFrame(
    melBands: FloatArray,
    audioRms: Float,
    timeSeconds: Float,
    phonemeHint: Char,
  ): AvatarFrameState = withContext(dispatcher) {
    val startNs = System.nanoTime()
    val clampedRms = audioRms.coerceIn(0f, 1f)
    val melEnergy = if (melBands.isNotEmpty()) {
      melBands.average().toFloat().coerceIn(0f, 1f)
    } else {
      clampedRms
    }
    val model = compiledModel

    val frame = if (model != null && inputBuffers.isNotEmpty() && outputBuffers.isNotEmpty()) {
      try {
        // Build 16-band log-mel + viseme feature vector for LiteRT CompiledModel
        val features = FloatArray(MEL_FEATURE_DIM) { idx ->
          when {
            idx < melBands.size -> ln(1f + melBands[idx].coerceAtLeast(0f) * 9f) / ln(10f)
            idx == 16 -> clampedRms
            idx == 17 -> phonemeOpennessFactor(phonemeHint)
            idx == 18 -> if (phonemeHint in "aeiouAEIOU") 1f else 0f
            else -> sin(timeSeconds * (2.5f + idx * 0.25f))
          }
        }
        inputBuffers[0].writeFloat(features)
        model.run(inputBuffers, outputBuffers)
        val out = outputBuffers[0].readFloat()
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f

        val mouthOpen = out.getOrElse(0) { clampedRms }.coerceIn(0.04f, 1f)
        val jawDrop = out.getOrElse(1) { clampedRms * 0.8f }.coerceIn(0.02f, 1f)
        val smileWeight = out.getOrElse(2) { 0.25f }.coerceIn(0f, 1f)
        val browRaise = out.getOrElse(3) { clampedRms * 0.45f }.coerceIn(0f, 1f)

        // If the LiteRT model outputs a full 96x64 RGB mouth patch tensor (>= 96*64*3 floats), decode it directly;
        // otherwise rasterize the LiteRT-predicted blendshape mouth patch into the 96x64 RGBA overlay bitmap.
        val mouthBitmap = if (out.size >= MOUTH_PATCH_W * MOUTH_PATCH_H * 3) {
          decodeRgbTensorToMouthBitmap(out)
        } else {
          renderMouthRegionBitmap(mouthOpen, jawDrop, smileWeight, isLiteRt = true)
        }
        mouthBitmapRef.set(mouthBitmap)

        AvatarFrameState(
          mouthOpenness = mouthOpen,
          jawDrop = jawDrop,
          smileWeight = smileWeight,
          browRaise = browRaise,
          headYawDeg = sin(timeSeconds * 0.9f) * 5.5f,
          headPitchDeg = sin(timeSeconds * 1.4f) * 3.0f,
          blinkClosed = (timeSeconds % 4.4f) > 4.26f,
          visemeLabel = visemeCodeFor(phonemeHint, clampedRms),
          inferenceTimeMs = elapsedMs,
          usingLiteRtModel = true,
          activeAccelerator = _selectedAccelerator.value,
          melEnergy = melEnergy,
          loadedModelName = loadedModelName,
          fallbackReason = null,
        )
      } catch (e: Exception) {
        fallbackFrame(
          rms = clampedRms,
          melEnergy = melEnergy,
          timeSeconds = timeSeconds,
          phonemeHint = phonemeHint,
          startNs = startNs,
          reason = "LiteRT tensor shape mismatch (${e.message ?: "runtime fallback"}) — acoustic viseme fallback",
        )
      }
    } else {
      fallbackFrame(
        rms = clampedRms,
        melEnergy = melEnergy,
        timeSeconds = timeSeconds,
        phonemeHint = phonemeHint,
        startNs = startNs,
        reason = "Fallback Mode: No .tflite lip-sync model loaded — acoustic viseme synth active",
      )
    }

    _frameState.value = frame
    frame
  }

  private fun fallbackFrame(
    rms: Float,
    melEnergy: Float,
    timeSeconds: Float,
    phonemeHint: Char,
    startNs: Long,
    reason: String,
  ): AvatarFrameState {
    val vowelFactor = phonemeOpennessFactor(phonemeHint)
    val speechPulse = abs(sin(timeSeconds * PI.toFloat() * 3.4f))
    val mouth = (0.06f + rms * 0.65f + vowelFactor * rms * 0.34f + speechPulse * melEnergy * 0.14f)
      .coerceIn(0.05f, 1f)
    val jaw = (mouth * 0.85f).coerceIn(0.04f, 0.95f)
    val smile = (0.22f + (1f - mouth) * 0.18f).coerceIn(0f, 1f)
    mouthBitmapRef.set(renderMouthRegionBitmap(mouth, jaw, smile, isLiteRt = false))
    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f
    return AvatarFrameState(
      mouthOpenness = mouth,
      jawDrop = jaw,
      smileWeight = smile,
      browRaise = (0.12f + rms * 0.55f).coerceIn(0f, 1f),
      headYawDeg = sin(timeSeconds * 0.85f) * 5.2f,
      headPitchDeg = sin(timeSeconds * 1.35f) * 2.8f + rms * 1.8f,
      blinkClosed = (timeSeconds % 4.2f) > 4.07f,
      visemeLabel = visemeCodeFor(phonemeHint, rms),
      inferenceTimeMs = elapsedMs,
      usingLiteRtModel = false,
      activeAccelerator = _selectedAccelerator.value,
      melEnergy = melEnergy,
      loadedModelName = loadedModelName,
      fallbackReason = reason,
    )
  }

  private fun decodeRgbTensorToMouthBitmap(tensor: FloatArray): Bitmap {
    val bmp = Bitmap.createBitmap(MOUTH_PATCH_W, MOUTH_PATCH_H, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(MOUTH_PATCH_W * MOUTH_PATCH_H)
    var offset = 0
    for (y in 0 until MOUTH_PATCH_H) {
      for (x in 0 until MOUTH_PATCH_W) {
        val r = (tensor[offset++].coerceIn(0f, 1f) * 255f).toInt()
        val g = (tensor[offset++].coerceIn(0f, 1f) * 255f).toInt()
        val b = (tensor[offset++].coerceIn(0f, 1f) * 255f).toInt()
        // Elliptical alpha feather so the mouth patch blends smoothly onto the portrait video
        val nx = (x - MOUTH_PATCH_W / 2f) / (MOUTH_PATCH_W / 2f)
        val ny = (y - MOUTH_PATCH_H / 2f) / (MOUTH_PATCH_H / 2f)
        val dist = sqrt(nx * nx + ny * ny)
        val alpha = ((1f - ((dist - 0.65f) / 0.35f)).coerceIn(0f, 1f) * 255f).toInt()
        pixels[y * MOUTH_PATCH_W + x] = Color.argb(alpha, r, g, b)
      }
    }
    bmp.setPixels(pixels, 0, MOUTH_PATCH_W, 0, 0, MOUTH_PATCH_W, MOUTH_PATCH_H)
    return bmp
  }

  private fun renderMouthRegionBitmap(
    mouthOpen: Float,
    jawDrop: Float,
    smileWeight: Float,
    isLiteRt: Boolean,
  ): Bitmap {
    val bmp = Bitmap.createBitmap(MOUTH_PATCH_W, MOUTH_PATCH_H, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = MOUTH_PATCH_W / 2f
    val cy = MOUTH_PATCH_H / 2f + jawDrop * 3f

    // Soft feathered skin backdrop matching mouth region
    val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.argb(215, 224, 182, 154)
    }
    canvas.drawOval(RectF(6f, 6f, MOUTH_PATCH_W - 6f, MOUTH_PATCH_H - 6f), skinPaint)

    val halfW = 16f + smileWeight * 12f
    val halfH = 3f + mouthOpen * 16f

    // Inner oral cavity
    val cavityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(66, 25, 28) }
    canvas.drawOval(RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH), cavityPaint)

    // Upper teeth hint when open
    if (mouthOpen > 0.28f) {
      val teethPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(245, 242, 236) }
      canvas.drawRoundRect(
        RectF(cx - halfW * 0.65f, cy - halfH + 1.5f, cx + halfW * 0.65f, cy - halfH + 6f),
        3f,
        3f,
        teethPaint,
      )
    }

    // Lip border
    val lipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = if (isLiteRt) Color.rgb(186, 92, 90) else Color.rgb(176, 90, 88)
      style = Paint.Style.STROKE
      strokeWidth = 3.2f
    }
    canvas.drawOval(RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH), lipPaint)
    return bmp
  }

  private fun phonemeOpennessFactor(ch: Char): Float = when (ch.lowercaseChar()) {
    'a', 'o' -> 0.95f
    'e', 'u' -> 0.72f
    'i', 'y' -> 0.52f
    'm', 'b', 'p' -> 0.08f
    'f', 'v' -> 0.25f
    else -> 0.38f
  }

  private fun visemeCodeFor(ch: Char, rms: Float): String {
    if (rms < 0.08f) return "SIL"
    return when (ch.lowercaseChar()) {
      'a' -> "AA"
      'e' -> "EH"
      'i' -> "IY"
      'o' -> "OW"
      'u' -> "UW"
      'm', 'b', 'p' -> "MBP"
      'f', 'v' -> "FV"
      's', 'z', 'c' -> "SZ"
      't', 'd', 'n', 'l' -> "TDL"
      else -> "AH"
    }
  }

  override suspend fun close() = withContext(dispatcher) {
    mutex.withLock {
      releaseLocked()
    }
  }

  private fun releaseLocked() {
    inputBuffers.forEach { runCatching { it.close() } }
    outputBuffers.forEach { runCatching { it.close() } }
    inputBuffers = emptyList()
    outputBuffers = emptyList()
    runCatching { compiledModel?.close() }
    compiledModel = null
    loadedModelPath = null
    loadedModelName = null
    _isModelLoaded.value = false
  }

  companion object {
    const val MEL_FEATURE_DIM = 20
    const val MOUTH_PATCH_W = 96
    const val MOUTH_PATCH_H = 64

    fun synthesizeMelBands(rms: Float, timeSec: Float, phonemeHint: Char): FloatArray =
      FloatArray(16) { band ->
        val harmonic = 0.5f + 0.5f * cos((timeSec * (4f + band * 0.9f)) + phonemeHint.code * 0.1f)
        val bandWeight = 1f - (band / 20f)
        (rms * harmonic * bandWeight).coerceIn(0f, 1f)
      }
  }
}
