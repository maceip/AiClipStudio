package com.clipstudio.core.media.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.log10
import kotlin.math.sqrt

data class RecordedTake(
  val clipId: String,
  val beatId: String?,
  val filePath: String,
  val durationMs: Long,
)

data class VoiceRecorderState(
  val isRecording: Boolean = false,
  val isPaused: Boolean = false,
  val activeBeatId: String? = null,
  val elapsedMs: Long = 0L,
  val currentAmplitude: Float = 0f,
  val peakHoldAmplitude: Float = 0f,
  val currentDb: Float = -60f,
  val waveformHistory: List<Float> = List(48) { 0f },
  val lastRecordedPath: String? = null,
  val lastRecordedTake: RecordedTake? = null,
  val playingPath: String? = null,
  val isPlayingPreview: Boolean = false,
  val error: String? = null,
  val activeClipId: String? = null,
  val isFinalizingTake: Boolean = false,
  /** Samples at full-scale (abs >= 32760) in the current take, measured on raw PCM. */
  val clippedSampleCount: Int = 0,
  /** Raw (unboosted) decibel levels of recent read windows, newest last, capped. */
  val dbHistory: List<Float> = emptyList(),
)

@Singleton
class VoiceRecorderEngine @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val recordLifecycleLock = Any()
  private val playbackLock = Any()

  private var recordJob: Job? = null
  private var audioRecord: AudioRecord? = null
  private var mediaPlayer: MediaPlayer? = null
  private val pausedFlag = AtomicBoolean(false)
  private val stopRequested = AtomicBoolean(false)

  private val _state = MutableStateFlow(VoiceRecorderState())
  val state: StateFlow<VoiceRecorderState> = _state.asStateFlow()

  fun isRecordingFor(clipId: String): Boolean {
    val current = _state.value
    return current.isRecording && current.activeClipId == clipId
  }

  fun stateForOwner(clipId: String): VoiceRecorderState {
    val current = _state.value
    if (current.activeClipId == null || current.activeClipId == clipId) {
      return current
    }
    return current.copy(
      isRecording = false,
      isPaused = false,
      activeClipId = null,
      activeBeatId = null,
      isFinalizingTake = false,
      elapsedMs = 0L,
      currentAmplitude = 0f,
      peakHoldAmplitude = 0f,
      currentDb = -60f,
      waveformHistory = List(48) { 0f },
      clippedSampleCount = 0,
      dbHistory = emptyList(),
    )
  }

  fun stopRecordingIfOwnedBy(clipId: String) {
    val shouldStop = synchronized(recordLifecycleLock) {
      _state.value.activeClipId == clipId && (_state.value.isRecording || recordJob?.isActive == true)
    }
    if (shouldStop) {
      stopRecording()
    }
  }

  @SuppressLint("MissingPermission")
  fun startRecording(clipId: String, beatId: String? = null, maxDurationMs: Long? = null) {
    var attempts = 0
    while (attempts++ < 3) {
      val hasActivePriorJob = synchronized(recordLifecycleLock) {
        if (_state.value.isRecording && _state.value.activeClipId == clipId && _state.value.activeBeatId == beatId) {
          return
        }
        recordJob?.isActive == true || _state.value.isRecording
      }
      if (!hasActivePriorJob) break
      stopRecording()
    }
    stopPreview()

    val sampleRate = 44_100
    val channelConfig = AudioFormat.CHANNEL_IN_MONO
    val audioFormat = AudioFormat.ENCODING_PCM_16BIT
    val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
      .coerceAtLeast(4096)

    synchronized(recordLifecycleLock) {
      pausedFlag.set(false)
      stopRequested.set(false)

      val recorder = try {
        AudioRecord(
          MediaRecorder.AudioSource.MIC,
          sampleRate,
          channelConfig,
          audioFormat,
          minBuffer * 2,
        )
      } catch (e: Exception) {
        _state.update { it.copy(error = e.message ?: "Unable to initialize AudioRecord") }
        return
      }

      if (recorder.state != AudioRecord.STATE_INITIALIZED) {
        runCatching { recorder.release() }
        _state.update { it.copy(error = "Microphone hardware unavailable on this device") }
        return
      }

      audioRecord = recorder
      _state.update {
        it.copy(
          isRecording = true,
          isPaused = false,
          activeClipId = clipId,
          activeBeatId = beatId,
          isFinalizingTake = false,
          elapsedMs = 0L,
          currentAmplitude = 0f,
          peakHoldAmplitude = 0f,
          currentDb = -60f,
          waveformHistory = List(48) { 0f },
          clippedSampleCount = 0,
          dbHistory = emptyList(),
          lastRecordedPath = null,
          lastRecordedTake = null,
          error = null,
        )
      }

      recordJob = scope.launch {
        val pcmBytes = ByteArrayOutputStream()
        val shortBuffer = ShortArray(minBuffer / 2)
        val maxSamples = maxDurationMs?.let { it * sampleRate / 1000L } ?: Long.MAX_VALUE
        val byteBuf = ByteBuffer.allocate(shortBuffer.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        var interrupted = false
        var peakHold = 0f
        var maxAbsSample = 0
        var clippedSamples = 0

        try {
          if (!stopRequested.get()) {
            recorder.startRecording()
          }
          while (isActive && !stopRequested.get()) {
            if (pausedFlag.get()) {
              // Drain mic buffer while paused so hardware stays warm without recording audio
              recorder.read(shortBuffer, 0, shortBuffer.size)
              peakHold = peakHold * 0.92f
              _state.update { current ->
                current.copy(
                  currentAmplitude = 0f,
                  peakHoldAmplitude = peakHold,
                  currentDb = -60f,
                )
              }
              delay(35L)
              continue
            }

            val remaining = maxSamples - pcmBytes.size() / 2
            if (remaining <= 0) break
            val read = recorder.read(shortBuffer, 0, minOf(remaining, shortBuffer.size.toLong()).toInt())
            if (read < 0) {
              interrupted = true
              _state.update { it.copy(error = "Microphone capture interrupted (code $read)") }
              break
            }
            if (read > 0) {
              var sumSq = 0.0
              byteBuf.clear()
              for (i in 0 until read) {
                val s = shortBuffer[i]
                val absSample = kotlin.math.abs(s.toInt())
                if (absSample > maxAbsSample) maxAbsSample = absSample
                if (absSample >= 32760) clippedSamples++
                byteBuf.putShort(s)
                val normalized = s / 32768.0
                sumSq += normalized * normalized
              }
              pcmBytes.write(byteBuf.array(), 0, read * 2)
              val rms = sqrt(sumSq / read).toFloat().coerceIn(0.0001f, 1f)
              val db = (20f * log10(rms)).coerceIn(-60f, 0f)
              val boosted = meterLevelFromDb(db)
              peakHold = maxOf(boosted, peakHold * 0.96f)

              _state.update { current ->
                current.copy(
                  elapsedMs = pcmBytes.size() * 500L / sampleRate,
                  currentAmplitude = boosted,
                  peakHoldAmplitude = peakHold,
                  currentDb = db,
                  waveformHistory = (current.waveformHistory.drop(1) + boosted),
                  clippedSampleCount = clippedSamples,
                  dbHistory = (current.dbHistory + db).takeLast(64),
                )
              }
            }
          }
        } catch (e: Exception) {
          interrupted = true
          _state.update { it.copy(error = e.message) }
        } finally {
          runCatching { recorder.stop() }
          runCatching { recorder.release() }
          audioRecord = null
          val outDir = File(context.filesDir, "recordings").apply { mkdirs() }
          val beatSuffix = beatId?.let { "_${it.takeLast(8)}" } ?: ""
          val outFile = File(outDir, "voice_${clipId}${beatSuffix}_${System.currentTimeMillis()}.wav")
          val raw = if (interrupted) ByteArray(0) else pcmBytes.toByteArray()
          if (raw.isNotEmpty() && maxAbsSample < 32) {
            android.util.Log.w(
              "VoiceRecorderEngine",
              "Discarded silent recording (${raw.size} bytes, maxAbsSample=$maxAbsSample) for clip=$clipId",
            )
            _state.update {
              it.copy(
                isRecording = false,
                isPaused = false,
                activeClipId = null,
                activeBeatId = null,
                isFinalizingTake = false,
                currentAmplitude = 0f,
                peakHoldAmplitude = 0f,
                currentDb = -60f,
                error = "Microphone captured silence — check microphone access or unmute mic and try again.",
              )
            }
          } else if (raw.isNotEmpty()) {
            val writeOutcome = runCatching {
              writeWavFileAtomic(outFile, raw, sampleRate, channels = 1, bitsPerSample = 16)
            }
            if (writeOutcome.isSuccess) {
              val pcmDurationMs = (raw.size.toLong() * 1_000L) / (sampleRate.toLong() * 2L)
              val take = RecordedTake(
                clipId = clipId,
                beatId = beatId,
                filePath = outFile.absolutePath,
                durationMs = pcmDurationMs,
              )
              _state.update {
                it.copy(
                  isRecording = false,
                  isPaused = false,
                  activeClipId = null,
                  activeBeatId = null,
                  isFinalizingTake = false,
                  currentAmplitude = 0f,
                  peakHoldAmplitude = 0f,
                  currentDb = -60f,
                  lastRecordedPath = outFile.absolutePath,
                  lastRecordedTake = take,
                )
              }
            } else {
              _state.update {
                it.copy(
                  isRecording = false,
                  isPaused = false,
                  activeClipId = null,
                  activeBeatId = null,
                  isFinalizingTake = false,
                  currentAmplitude = 0f,
                  peakHoldAmplitude = 0f,
                  currentDb = -60f,
                  error = writeOutcome.exceptionOrNull()?.message ?: "Failed saving recorded audio",
                )
              }
            }
          } else {
            _state.update {
              it.copy(
                isRecording = false,
                isPaused = false,
                activeClipId = null,
                activeBeatId = null,
                isFinalizingTake = false,
                currentAmplitude = 0f,
                peakHoldAmplitude = 0f,
                currentDb = -60f,
              )
            }
          }
        }
      }
    }
  }

  fun pauseRecording() {
    if (!_state.value.isRecording || _state.value.isPaused) return
    pausedFlag.set(true)
    _state.update { it.copy(isPaused = true) }
  }

  fun resumeRecording() {
    if (!_state.value.isRecording || !_state.value.isPaused) return
    pausedFlag.set(false)
    _state.update { it.copy(isPaused = false) }
  }

  fun stopRecording() {
    runBlocking(Dispatchers.IO) {
      stopRecordingAsync()
    }
  }

  suspend fun stopRecordingAsync(): RecordedTake? {
    val pendingJob = synchronized(recordLifecycleLock) {
      stopRequested.set(true)
      pausedFlag.set(false)
      val job = recordJob
      if (job != null && job.isActive) {
        _state.update { it.copy(isPaused = false, isFinalizingTake = true) }
      } else if (job == null) {
        _state.update {
          it.copy(
            isRecording = false,
            isPaused = false,
            isFinalizingTake = false,
            activeClipId = null,
            activeBeatId = null,
          )
        }
      }
      runCatching { audioRecord?.stop() }
      job
    }

    if (pendingJob != null) {
      withContext(Dispatchers.IO) {
        val finished = withTimeoutOrNull(STOP_BARRIER_TIMEOUT_MS) {
          pendingJob.join()
        } != null
        if (!finished) {
          pendingJob.cancel()
          runCatching { audioRecord?.stop() }
          runCatching { audioRecord?.release() }
          audioRecord = null
          _state.update {
            it.copy(
              isRecording = false,
              isPaused = false,
              isFinalizingTake = false,
              activeClipId = null,
              activeBeatId = null,
              error = it.error ?: "Timed out finalizing voice take",
            )
          }
        }
      }
    }

    synchronized(recordLifecycleLock) {
      if (recordJob === pendingJob) {
        recordJob = null
      }
    }
    return _state.value.lastRecordedTake
  }

  fun deleteAudioFile(path: String?) {
    if (path.isNullOrBlank()) return
    if (_state.value.playingPath == path) stopPreview()
    runCatching { File(path).delete() }
  }

  fun togglePreviewPlayback(path: String?) {
    if (path.isNullOrBlank()) return
    synchronized(playbackLock) {
      if (_state.value.isPlayingPreview && _state.value.playingPath == path) {
        stopPreviewLocked()
        return
      }
      stopPreviewLocked()
      val file = File(path)
      if (!file.exists()) {
        _state.update {
          it.copy(isPlayingPreview = false, playingPath = null, error = "Audio file not found on disk")
        }
        return
      }
      var createdPlayer: MediaPlayer? = null
      try {
        createdPlayer = MediaPlayer().apply {
          val self = this
          setDataSource(file.absolutePath)
          setOnCompletionListener {
            synchronized(playbackLock) {
              if (mediaPlayer === self) {
                stopPreviewLocked()
              }
            }
          }
          setOnErrorListener { _, what, extra ->
            synchronized(playbackLock) {
              if (mediaPlayer === self) {
                stopPreviewLocked()
                _state.update { it.copy(error = "Audio preview error ($what/$extra)") }
              }
            }
            true
          }
          prepare()
          start()
        }
        mediaPlayer = createdPlayer
        _state.update { it.copy(isPlayingPreview = true, playingPath = path, error = null) }
      } catch (e: Exception) {
        runCatching { createdPlayer?.release() }
        mediaPlayer = null
        _state.update {
          it.copy(isPlayingPreview = false, playingPath = null, error = e.message ?: "Preview playback failed")
        }
      }
    }
  }

  fun stopPreview() {
    synchronized(playbackLock) {
      stopPreviewLocked()
    }
  }

  private fun stopPreviewLocked() {
    val active = mediaPlayer
    mediaPlayer = null
    if (active != null) {
      runCatching { active.stop() }
      runCatching { active.release() }
    }
    _state.update { it.copy(isPlayingPreview = false, playingPath = null) }
  }

  private fun writeWavFileAtomic(
    outFile: File,
    pcmData: ByteArray,
    sampleRate: Int,
    channels: Int,
    bitsPerSample: Int,
  ) {
    val byteRate = sampleRate * channels * bitsPerSample / 8
    val blockAlign = channels * bitsPerSample / 8
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
      put("RIFF".toByteArray())
      putInt(36 + pcmData.size)
      put("WAVE".toByteArray())
      put("fmt ".toByteArray())
      putInt(16)
      putShort(1) // PCM
      putShort(channels.toShort())
      putInt(sampleRate)
      putInt(byteRate)
      putShort(blockAlign.toShort())
      putShort(bitsPerSample.toShort())
      put("data".toByteArray())
      putInt(pcmData.size)
    }
    val parent = outFile.parentFile?.apply { mkdirs() }
    val tempFile = File(parent, ".tmp_${outFile.name}")
    try {
      FileOutputStream(tempFile).use { out ->
        out.write(header.array())
        out.write(pcmData)
        out.fd.sync()
      }
      if (!tempFile.renameTo(outFile)) {
        tempFile.copyTo(outFile, overwrite = true)
        tempFile.delete()
      }
    } catch (t: Throwable) {
      runCatching { tempFile.delete() }
      throw t
    }
  }

  companion object {
    private const val STOP_BARRIER_TIMEOUT_MS = 3_000L
  }
}

@Singleton
class OnDeviceTtsEngine internal constructor(
  private val context: Context,
  private val initTimeoutMs: Long,
  private val synthTimeoutMs: Long,
) {
  @Inject
  constructor(@ApplicationContext context: Context) : this(
    context = context,
    initTimeoutMs = DEFAULT_INIT_TIMEOUT_MS,
    synthTimeoutMs = DEFAULT_SYNTH_TIMEOUT_MS,
  )

  private val initMutex = Mutex()
  private val operationMutex = Mutex()
  @Volatile
  private var tts: TextToSpeech? = null
  private val _isReady = MutableStateFlow(false)
  val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

  private val _isSpeaking = MutableStateFlow(false)
  val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

  private suspend fun ensureInitialized(): TextToSpeech? = initMutex.withLock {
    tts?.let { return@withLock it }
    val instanceRef = AtomicReference<TextToSpeech?>(null)
    val initialized = withTimeoutOrNull(initTimeoutMs) {
      withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<TextToSpeech?> { cont ->
          val syncStatus = AtomicReference<Int?>(null)

          fun handleStatus(engine: TextToSpeech, status: Int) {
            if (status == TextToSpeech.SUCCESS) {
              runCatching {
                engine.language = Locale.US
                engine.setSpeechRate(1.04f)
              }
              if (cont.isActive) {
                tts = engine
                _isReady.value = true
                cont.resume(engine)
              } else {
                _isReady.value = false
                runCatching { engine.shutdown() }
              }
            } else {
              _isReady.value = false
              runCatching { engine.shutdown() }
              if (cont.isActive) cont.resume(null)
            }
          }

          val created = runCatching {
            TextToSpeech(context) { status ->
              val engine = instanceRef.get()
              if (engine == null) {
                syncStatus.set(status)
              } else {
                handleStatus(engine, status)
              }
            }
          }.getOrNull()

          instanceRef.set(created)
          if (created == null) {
            _isReady.value = false
            if (cont.isActive) cont.resume(null)
          } else {
            syncStatus.getAndSet(null)?.let { status ->
              handleStatus(created, status)
            }
          }

          cont.invokeOnCancellation {
            if (tts == null) {
              runCatching { instanceRef.get()?.shutdown() }
            }
          }
        }
      }
    }
    if (initialized == null) {
      runCatching { instanceRef.get()?.shutdown() }
      _isReady.value = false
    }
    initialized
  }

  suspend fun speakPreview(script: String) {
    if (script.isBlank()) return
    operationMutex.withLock {
      val engine = ensureInitialized() ?: return
      val utteranceId = UUID.randomUUID().toString()
      engine.setOnUtteranceProgressListener(
        object : UtteranceProgressListener() {
          override fun onStart(id: String?) {
            _isSpeaking.value = true
          }

          override fun onDone(id: String?) {
            _isSpeaking.value = false
          }

          @Deprecated("Deprecated in Java")
          override fun onError(id: String?) {
            _isSpeaking.value = false
          }

          override fun onError(utteranceId: String?, errorCode: Int) {
            _isSpeaking.value = false
          }
        },
      )
      engine.speak(script, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }
  }

  fun stopSpeaking() {
    runCatching { tts?.stop() }
    _isSpeaking.value = false
  }

  suspend fun synthesizeScriptToWav(clipId: String, script: String, beatId: String? = null): Result<File> =
    withContext(Dispatchers.IO) {
      if (script.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("TTS script is blank"))
      }
      operationMutex.withLock {
      val engine = ensureInitialized()
        ?: return@withLock Result.failure(IllegalStateException("On-device TTS engine unavailable"))
      val dir = File(context.filesDir, "tts").apply { mkdirs() }
      val beatSuffix = beatId?.let { "_${it.takeLast(8)}" } ?: ""
      val outFile = File(dir, "tts_${clipId}${beatSuffix}_${System.currentTimeMillis()}.wav")
      val utteranceId = "synth_${UUID.randomUUID()}"

      val synthResult = withTimeoutOrNull(synthTimeoutMs) {
        suspendCancellableCoroutine<Result<File>> { cont ->
          engine.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
              override fun onStart(id: String?) = Unit
              override fun onDone(id: String?) {
                if (id == utteranceId && cont.isActive) {
                  cont.resume(Result.success(outFile))
                }
              }

              @Deprecated("Deprecated in Java")
              override fun onError(id: String?) {
                if (id == utteranceId && cont.isActive) {
                  cont.resume(Result.failure(IllegalStateException("TTS synthesis failed")))
                }
              }

              override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId && cont.isActive) {
                  cont.resume(Result.failure(IllegalStateException("TTS synthesis failed (code=$errorCode)")))
                }
              }
            },
          )
          cont.invokeOnCancellation {
            runCatching { engine.stop() }
          }
          val resultCode = engine.synthesizeToFile(script, null, outFile, utteranceId)
          if (resultCode != TextToSpeech.SUCCESS && cont.isActive) {
            cont.resume(Result.failure(IllegalStateException("Unable to enqueue TTS synthesis")))
          }
        }
      }

      if (synthResult == null) {
        runCatching { engine.stop() }
        runCatching { outFile.delete() }
        return@withLock Result.failure(
          IllegalStateException("TTS synthesis timed out after ${synthTimeoutMs}ms"),
        )
      }

      if (synthResult.isFailure) {
        runCatching { outFile.delete() }
        return@withLock synthResult
      }

      if (!outFile.isFile || outFile.length() <= WAV_HEADER_BYTES) {
        runCatching { outFile.delete() }
        return@withLock Result.failure(IllegalStateException("TTS produced empty WAV output"))
      }

      Result.success(outFile)
      }
    }

  fun shutdown() {
    runCatching { tts?.stop() }
    runCatching { tts?.shutdown() }
    tts = null
    _isReady.value = false
    _isSpeaking.value = false
  }

  companion object {
    private const val DEFAULT_INIT_TIMEOUT_MS = 5_000L
    private const val DEFAULT_SYNTH_TIMEOUT_MS = 30_000L
    private const val WAV_HEADER_BYTES = 44L
  }
}

/**
 * Meter position (0..1) for a level in dBFS. Speech at arm's length sits around -45..-20 dBFS, which
 * a linear amplitude scale squashes into the bottom of the meter, so the meter is laid out in
 * decibels: -55 dBFS is empty, -10 dBFS is full.
 */
internal fun meterLevelFromDb(db: Float): Float = ((db + 55f) / 45f).coerceIn(0f, 1f)
