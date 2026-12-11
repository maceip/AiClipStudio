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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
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
)

@Singleton
class VoiceRecorderEngine @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var recordJob: Job? = null
  private var audioRecord: AudioRecord? = null
  private var mediaPlayer: MediaPlayer? = null
  private val pausedFlag = AtomicBoolean(false)
  private val stopRequested = AtomicBoolean(false)

  private val _state = MutableStateFlow(VoiceRecorderState())
  val state: StateFlow<VoiceRecorderState> = _state.asStateFlow()

  @SuppressLint("MissingPermission")
  fun startRecording(clipId: String, beatId: String? = null) {
    if (_state.value.isRecording) return
    stopPreview()
    pausedFlag.set(false)
    stopRequested.set(false)

    val sampleRate = 44_100
    val channelConfig = AudioFormat.CHANNEL_IN_MONO
    val audioFormat = AudioFormat.ENCODING_PCM_16BIT
    val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
      .coerceAtLeast(4096)

    val recorder = try {
      AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION,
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
      recorder.release()
      _state.update { it.copy(error = "Microphone hardware unavailable on this device") }
      return
    }

    audioRecord = recorder
    _state.update {
      it.copy(
        isRecording = true,
        isPaused = false,
        activeBeatId = beatId,
        elapsedMs = 0L,
        currentAmplitude = 0f,
        peakHoldAmplitude = 0f,
        currentDb = -60f,
        waveformHistory = List(48) { 0f },
        error = null,
      )
    }

    recordJob = scope.launch {
      val pcmBytes = ByteArrayOutputStream()
      val shortBuffer = ShortArray(minBuffer / 2)
      var accumulatedActiveMs = 0L
      var lastTickMs = System.currentTimeMillis()
      var peakHold = 0f

      try {
        recorder.startRecording()
        while (isActive && !stopRequested.get()) {
          val now = System.currentTimeMillis()
          if (pausedFlag.get()) {
            // Drain mic buffer while paused so hardware stays warm without recording audio
            recorder.read(shortBuffer, 0, shortBuffer.size)
            lastTickMs = now
            peakHold = peakHold * 0.92f
            _state.update { current ->
              current.copy(
                currentAmplitude = 0.04f,
                peakHoldAmplitude = peakHold,
                currentDb = -60f,
              )
            }
            delay(35L)
            continue
          }

          val read = recorder.read(shortBuffer, 0, shortBuffer.size)
          val deltaMs = (now - lastTickMs).coerceIn(0L, 250L)
          lastTickMs = now
          accumulatedActiveMs += deltaMs

          if (read > 0) {
            var sumSq = 0.0
            val byteBuf = ByteBuffer.allocate(read * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until read) {
              val s = shortBuffer[i]
              byteBuf.putShort(s)
              val normalized = s / 32768.0
              sumSq += normalized * normalized
            }
            pcmBytes.write(byteBuf.array())
            val rms = sqrt(sumSq / read).toFloat().coerceIn(0.0001f, 1f)
            val db = (20f * log10(rms)).coerceIn(-60f, 0f)
            val boosted = meterLevelFromDb(db)
            peakHold = maxOf(boosted, peakHold * 0.96f)

            _state.update { current ->
              current.copy(
                elapsedMs = accumulatedActiveMs,
                currentAmplitude = boosted,
                peakHoldAmplitude = peakHold,
                currentDb = db,
                waveformHistory = (current.waveformHistory.drop(1) + boosted),
              )
            }
          }
        }
      } catch (e: Exception) {
        _state.update { it.copy(error = e.message) }
      } finally {
        runCatching { recorder.stop() }
        runCatching { recorder.release() }
        audioRecord = null
        val outDir = File(context.filesDir, "recordings").apply { mkdirs() }
        val beatSuffix = beatId?.let { "_${it.takeLast(8)}" } ?: ""
        val outFile = File(outDir, "voice_${clipId}${beatSuffix}_${System.currentTimeMillis()}.wav")
        val raw = pcmBytes.toByteArray()
        if (raw.isNotEmpty()) {
          writeWavFile(outFile, raw, sampleRate, channels = 1, bitsPerSample = 16)
          val take = RecordedTake(
            clipId = clipId,
            beatId = beatId,
            filePath = outFile.absolutePath,
            durationMs = accumulatedActiveMs.coerceAtLeast(200L),
          )
          _state.update {
            it.copy(
              isRecording = false,
              isPaused = false,
              activeBeatId = null,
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
              activeBeatId = null,
              currentAmplitude = 0f,
              peakHoldAmplitude = 0f,
              currentDb = -60f,
            )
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
    stopRequested.set(true)
    pausedFlag.set(false)
    _state.update { it.copy(isRecording = false, isPaused = false) }
  }

  fun deleteAudioFile(path: String?) {
    if (path.isNullOrBlank()) return
    if (_state.value.playingPath == path) stopPreview()
    runCatching { File(path).delete() }
  }

  fun togglePreviewPlayback(path: String?) {
    if (path.isNullOrBlank()) return
    if (_state.value.isPlayingPreview && _state.value.playingPath == path) {
      stopPreview()
      return
    }
    stopPreview()
    val file = File(path)
    if (!file.exists()) {
      _state.update { it.copy(error = "Audio file not found on disk") }
      return
    }
    try {
      mediaPlayer = MediaPlayer().apply {
        setDataSource(file.absolutePath)
        setOnCompletionListener {
          stopPreview()
        }
        prepare()
        start()
      }
      _state.update { it.copy(isPlayingPreview = true, playingPath = path, error = null) }
    } catch (e: Exception) {
      _state.update { it.copy(isPlayingPreview = false, playingPath = null, error = e.message) }
    }
  }

  fun stopPreview() {
    runCatching { mediaPlayer?.stop() }
    runCatching { mediaPlayer?.release() }
    mediaPlayer = null
    _state.update { it.copy(isPlayingPreview = false, playingPath = null) }
  }

  private fun writeWavFile(
    file: File,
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
    FileOutputStream(file).use { out ->
      out.write(header.array())
      out.write(pcmData)
    }
  }
}

@Singleton
class OnDeviceTtsEngine @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private var tts: TextToSpeech? = null
  private val _isReady = MutableStateFlow(false)
  val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

  private val _isSpeaking = MutableStateFlow(false)
  val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

  private suspend fun ensureInitialized(): TextToSpeech? = withContext(Dispatchers.Main) {
    tts?.let { return@withContext it }
    suspendCancellableCoroutine<TextToSpeech?> { cont ->
      var instance: TextToSpeech? = null
      instance = TextToSpeech(context) { status ->
        val ready = status == TextToSpeech.SUCCESS
        if (ready) {
          instance?.language = Locale.US
          instance?.setSpeechRate(1.04f)
          tts = instance
          _isReady.value = true
          if (cont.isActive) cont.resume(instance)
        } else {
          _isReady.value = false
          if (cont.isActive) cont.resume(null)
        }
      }
    }
  }

  suspend fun speakPreview(script: String) {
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
      },
    )
    engine.speak(script, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
  }

  fun stopSpeaking() {
    tts?.stop()
    _isSpeaking.value = false
  }

  suspend fun synthesizeScriptToWav(clipId: String, script: String, beatId: String? = null): Result<File> =
    withContext(Dispatchers.IO) {
      val engine = ensureInitialized()
        ?: return@withContext Result.failure(IllegalStateException("On-device TTS engine unavailable"))
      val dir = File(context.filesDir, "tts").apply { mkdirs() }
      val beatSuffix = beatId?.let { "_${it.takeLast(8)}" } ?: ""
      val outFile = File(dir, "tts_${clipId}${beatSuffix}_${System.currentTimeMillis()}.wav")
      val utteranceId = "synth_${UUID.randomUUID()}"

      suspendCancellableCoroutine { cont ->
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
          },
        )
        val resultCode = engine.synthesizeToFile(script, null, outFile, utteranceId)
        if (resultCode != TextToSpeech.SUCCESS && cont.isActive) {
          cont.resume(Result.failure(IllegalStateException("Unable to enqueue TTS synthesis")))
        }
      }
    }
}

/**
 * Meter position (0..1) for a level in dBFS. Speech at arm's length sits around -45..-20 dBFS, which
 * a linear amplitude scale squashes into the bottom of the meter, so the meter is laid out in
 * decibels: -55 dBFS is empty, -10 dBFS is full.
 */
internal fun meterLevelFromDb(db: Float): Float = ((db + 55f) / 45f).coerceIn(0f, 1f)
