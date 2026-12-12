package com.clipstudio.feature.settings

import android.media.MediaPlayer
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.SpeechEnginePreference
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A successful audition means the selected engine produced the requested voice and playback ended. */
class VoiceAudition @Inject constructor(
  private val system: OnDeviceTtsEngine,
  private val neural: AudioGenEngine,
) {
  suspend fun play(request: TestVoiceSession, backend: LlmBackend, speaker: String?) {
    val choice = request.choice
    val path = withContext(Dispatchers.IO) {
      if (choice.engine == SpeechEnginePreference.SYSTEM_TTS) {
        system.synthesizeScriptToWav("voice-preview", request.sampleText, "sample").getOrThrow().absolutePath
      } else {
        val state = neural.state.value
        check(!state.isSynthesizing && !state.isLoading) { "Voice engine busy. Try again when it finishes." }
        if (!state.isReady || state.activeBundleId != choice.bundleId) {
          neural.loadBundle(choice.bundleId, backend).getOrThrow()
        }
        val sample = neural.synthesizeBeat(
          AudioSynthesisRequest(
            clipId = "voice-preview",
            beatId = "sample",
            text = request.sampleText,
            languageTag = "en",
            speakerEmbeddingPath = speaker,
            preferredAccelerator = backend,
          ),
        ).getOrThrow()
        check(sample.modelBundleId == choice.bundleId && sample.usedClonedSpeaker == request.speaksWithSavedVoice) {
          "The selected voice wasn’t available. Check AI Models and try again."
        }
        sample.wavPath
      }
    }
    val player = MediaPlayer()
    try {
      player.setDataSource(path)
      val completed = withTimeoutOrNull(30_000L) {
        suspendCancellableCoroutine<Boolean> { pending ->
          player.setOnCompletionListener { pending.resumeWith(Result.success(true)) }
          player.setOnErrorListener { _, _, _ ->
            pending.resumeWith(Result.success(false))
            true
          }
          player.setOnPreparedListener { if (pending.isActive) it.start() }
          player.prepareAsync()
        }
      }
      check(completed == true) { "Couldn’t play this sample. Try again." }
    } finally {
      player.release()
    }
  }
}
