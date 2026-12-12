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
      var model: CompiledModel? = null
      var inputs: List<TensorBuffer> = emptyList()
      var outputs: List<TensorBuffer> = emptyList()
      try {
        val options = when (accelerator) {
          AvatarAccelerator.NPU -> CompiledModel.Options(Accelerator.NPU, Accelerator.GPU, Accelerator.CPU)
          AvatarAccelerator.GPU -> CompiledModel.Options(Accelerator.GPU, Accelerator.CPU)
          AvatarAccelerator.CPU -> CompiledModel.Options(Accelerator.CPU)
        }
        val createdModel = CompiledModel.create(file.absolutePath, options)
        model = createdModel
        val createdInputs = createdModel.createInputBuffers()
        inputs = createdInputs
        val createdOutputs = createdModel.createOutputBuffers()
        outputs = createdOutputs
        // Warm-up inference to compile delegate kernels off the main thread
        // Zero the inputs first: fresh buffers are uninitialised native memory.
        synchronized(com.clipstudio.core.ml.harness.LiteRtGpuGate) {
          createdInputs.forEach { buf -> buf.writeFloat(FloatArray(buf.readFloat().size)) }
          createdModel.run(createdInputs, createdOutputs)
        }
        compiledModel = createdModel
        inputBuffers = createdInputs
        outputBuffers = createdOutputs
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
        inputs.forEach { runCatching { it.close() } }
        outputs.forEach { runCatching { it.close() } }
        runCatching { model?.close() }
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
      val decoded = com.clipstudio.core.ml.audio.PcmAudioResampler.parsePcm16MonoWav(file)
      val samples = decoded.samples
      val sampleCount = samples.size
      if (sampleCount == 0) return@withContext FloatArray(0)
      val frameCount = targetFrames.coerceAtLeast(16)
      val samplesPerFrame = (sampleCount / frameCount).coerceAtLeast(1)
      FloatArray(frameCount) { frameIdx ->
        val start = frameIdx * samplesPerFrame
        val end = ((frameIdx + 1) * samplesPerFrame).coerceAtMost(sampleCount)
        var sumSq = 0.0
        for (i in start until end) {
          val s = samples[i].toDouble()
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
            else -> 0f
          }
        }
        val out = synchronized(com.clipstudio.core.ml.harness.LiteRtGpuGate) {
          inputBuffers[0].writeFloat(features)
          model.run(inputBuffers, outputBuffers)
          outputBuffers[0].readFloat()
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f

        val mouthOpen = out.getOrElse(0) { clampedRms }.coerceIn(0.04f, 1f)
        val jawDrop = out.getOrElse(1) { clampedRms * 0.8f }.coerceIn(0.02f, 1f)
        val smileWeight = out.getOrElse(2) { 0.25f }.coerceIn(0f, 1f)
        val browRaise = out.getOrElse(3) { clampedRms * 0.45f }.coerceIn(0f, 1f)

        val mouthBitmap = if (out.size >= MOUTH_PATCH_W * MOUTH_PATCH_H * 3) {
          decodeRgbTensorToMouthBitmap(out)
        } else {
          null
        }
        mouthBitmapRef.set(mouthBitmap)

        AvatarFrameState(
          mouthOpenness = mouthOpen,
          jawDrop = jawDrop,
          smileWeight = smileWeight,
          browRaise = browRaise,
          headYawDeg = 0f,
          headPitchDeg = 0f,
          blinkClosed = false,
          visemeLabel = visemeCodeFor(phonemeHint, clampedRms),
          inferenceTimeMs = elapsedMs,
          usingLiteRtModel = true,
          activeAccelerator = _selectedAccelerator.value,
          melEnergy = melEnergy,
          loadedModelName = loadedModelName,
          fallbackReason = null,
        )
      } catch (e: Exception) {
        mouthBitmapRef.set(null)
        AvatarFrameState(
          mouthOpenness = 0f,
          jawDrop = 0f,
          smileWeight = 0f,
          browRaise = 0f,
          usingLiteRtModel = false,
          activeAccelerator = _selectedAccelerator.value,
          melEnergy = melEnergy,
          loadedModelName = loadedModelName,
          fallbackReason = "LiteRT inference failed: ${e.message ?: "runtime error"}",
        )
      }
    } else {
      mouthBitmapRef.set(null)
      AvatarFrameState(
        mouthOpenness = 0f,
        jawDrop = 0f,
        smileWeight = 0f,
        browRaise = 0f,
        usingLiteRtModel = false,
        activeAccelerator = _selectedAccelerator.value,
        melEnergy = melEnergy,
        loadedModelName = loadedModelName,
        fallbackReason = "No lip-sync model loaded",
      )
    }

    _frameState.value = frame
    frame
  }

  // Reused per-frame decode buffers: the alpha feather is constant, so recomputing per-pixel
  // sqrt and allocating a fresh Bitmap + IntArray every frame was pure GC churn at 25 fps.
  // Double-buffered and lazily allocated on first decode so singleton init never allocates bitmaps.
  private val mouthPixels = IntArray(MOUTH_PATCH_W * MOUTH_PATCH_H)
  private val mouthBitmaps = arrayOfNulls<Bitmap>(2)
  private var mouthBitmapParity = 0

  private fun decodeRgbTensorToMouthBitmap(tensor: FloatArray): Bitmap {
    val pixels = mouthPixels
    var offset = 0
    for (y in 0 until MOUTH_PATCH_H) {
      val rowAlpha = MOUTH_ALPHA_ROWS[y]
      for (x in 0 until MOUTH_PATCH_W) {
        val r = (tensor[offset++].coerceIn(0f, 1f) * 255f).toInt()
        val g = (tensor[offset++].coerceIn(0f, 1f) * 255f).toInt()
        val b = (tensor[offset++].coerceIn(0f, 1f) * 255f).toInt()
        pixels[y * MOUTH_PATCH_W + x] = Color.argb(rowAlpha[x], r, g, b)
      }
    }
    val existing = mouthBitmaps[mouthBitmapParity]
    val bmp = if (existing != null && !existing.isRecycled) {
      existing
    } else {
      Bitmap.createBitmap(MOUTH_PATCH_W, MOUTH_PATCH_H, Bitmap.Config.ARGB_8888).also {
        mouthBitmaps[mouthBitmapParity] = it
      }
    }
    mouthBitmapParity = 1 - mouthBitmapParity
    bmp.setPixels(pixels, 0, MOUTH_PATCH_W, 0, 0, MOUTH_PATCH_W, MOUTH_PATCH_H)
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
    mouthBitmapRef.set(null)
    for (i in mouthBitmaps.indices) {
      mouthBitmaps[i]?.let { if (!it.isRecycled) it.recycle() }
      mouthBitmaps[i] = null
    }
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

    /** Constant elliptical alpha feather [row][x], precomputed once instead of per frame. */
    private val MOUTH_ALPHA_ROWS: Array<IntArray> = Array(MOUTH_PATCH_H) { y ->
      val ny = (y - MOUTH_PATCH_H / 2f) / (MOUTH_PATCH_H / 2f)
      IntArray(MOUTH_PATCH_W) { x ->
        val nx = (x - MOUTH_PATCH_W / 2f) / (MOUTH_PATCH_W / 2f)
        val dist = sqrt(nx * nx + ny * ny)
        ((1f - ((dist - 0.65f) / 0.35f)).coerceIn(0f, 1f) * 255f).toInt()
      }
    }
  }
}
