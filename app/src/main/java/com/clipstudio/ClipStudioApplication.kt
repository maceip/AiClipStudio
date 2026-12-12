package com.clipstudio

import android.app.Application
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.ModelDownloadManager
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.SpeechEnginePreference
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltAndroidApp
class ClipStudioApplication : Application(), Configuration.Provider {

  @Inject
  lateinit var workerFactory: HiltWorkerFactory

  @Inject
  lateinit var modelDownloadManager: ModelDownloadManager

  @Inject
  lateinit var llmEngine: LlmEngine

  @Inject
  lateinit var audioGenEngine: AudioGenEngine

  @Inject
  lateinit var harnessRegistry: ModelHarnessRegistry

  @Inject
  lateinit var memoryOrchestrator: MemoryBudgetOrchestrator

  @Inject
  lateinit var settingsRepository: SettingsRepository

  @Inject
  lateinit var modelRepository: ModelRepository

  private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override val workManagerConfiguration: Configuration
    get() = Configuration.Builder()
      .setWorkerFactory(workerFactory)
      .build()

  override fun onCreate() {
    super.onCreate()
    if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
      applicationScope.launch {
        runCatching { modelDownloadManager.enqueueRequiredDeviceModelsOnLaunch() }
      }
      // Instrumented hardware-proof runs render/synthesize inside this process while the
      // startup preload would otherwise spike multi-GB GPU allocations on top of them,
      // tripping lmkd on memory-tight devices. Tests drop a marker file to opt out.
      val preloadSuppressed = java.io.File(filesDir, ".suppress_startup_preload").exists()
      if (!preloadSuppressed) {
        applicationScope.launch {
          preloadStudioModelsOnStartup()
        }
        applicationScope.launch {
          rewarmWritingModelWhenPipelineIdle()
        }
      }
    }
  }

  /**
   * The memory orchestrator evicts the writing LLM whenever voice/avatar phases need the RAM.
   * Without a re-warm the next rewrite tap pays a cold engine init + GPU shader compile; reload it
   * in the background once the pipeline returns to IDLE (and stay out of the way while it isn't).
   */
  private suspend fun rewarmWritingModelWhenPipelineIdle() {
    var sawEvictingPhase = false
    memoryOrchestrator.phase.collectLatest { phase ->
      if (phase != ActivePipelinePhase.IDLE) {
        if (phase != ActivePipelinePhase.TEXT_GEN) {
          sawEvictingPhase = true
        }
        return@collectLatest
      }
      if (!sawEvictingPhase) return@collectLatest
      // Debounce: let the finishing engine fully release before probing state.
      kotlinx.coroutines.delay(1_500)
      if (memoryOrchestrator.phase.value != ActivePipelinePhase.IDLE) return@collectLatest
      sawEvictingPhase = false
      val s = llmEngine.state.value
      if (s.isReady || s.isLoading || s.isGenerating) return@collectLatest
      val backend = runCatching { settingsRepository.settings.first() }
        .getOrNull()?.preferredBackend ?: LlmBackend.GPU
      val result = runCatching { loadSelectedOrAutoLlm(backend) }
      Log.i(
        TAG,
        "Idle writing-LLM re-warm ${if (result.isSuccess && result.getOrNull()?.isSuccess == true) "ready" else "skipped/failed: ${result.exceptionOrNull()?.message ?: result.getOrNull()?.exceptionOrNull()?.message}"}",
      )
    }
  }

  private suspend fun loadSelectedOrAutoLlm(preferredBackend: LlmBackend): Result<Unit> {
    val selectedModel = runCatching {
      modelRepository.observeModels().first().firstOrNull { it.isSelected }
    }.getOrNull()
    val selectedFile = selectedModel?.localPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
      ?: selectedModel?.fileName?.let { harnessRegistry.resolveSingleFileModel(it) }
    return if (selectedModel != null && selectedFile != null) {
      llmEngine.loadModel(
        modelId = selectedModel.id,
        displayName = selectedModel.displayName,
        modelPath = selectedFile.absolutePath,
        backend = preferredBackend,
      )
    } else {
      llmEngine.autoLoadInstalledModel(preferredBackend)
    }
  }

  private suspend fun preloadStudioModelsOnStartup() {
    val startMs = System.currentTimeMillis()
    runCatching { modelRepository.ensureSeeded() }
    runCatching { modelDownloadManager.syncInstalledSingleModelsFromDisk() }
    val settings = runCatching { settingsRepository.settings.first() }.getOrNull()
    val preferredBackend = settings?.preferredBackend ?: LlmBackend.GPU

    // 1. Preload the writing LLM immediately at app startup (respecting selected model if present on disk).
    if (!llmEngine.state.value.isReady && !llmEngine.state.value.isLoading) {
      val llmResult = loadSelectedOrAutoLlm(preferredBackend)
      Log.i(
        TAG,
        "Startup writing LLM preload ${if (llmResult.isSuccess) "ready" else "failed: ${llmResult.exceptionOrNull()?.message}"} in ${System.currentTimeMillis() - startMs}ms",
      )
    }

    // 2. On >=12 GB devices where LLM + Voice co-reside safely in RAM, immediately warm the Voice TTS model
    // right behind the LLM so switching to Voice is instant too.
    if (memoryOrchestrator.allowCoResidentTextAndVoice &&
      settings?.speechEngine != SpeechEnginePreference.SYSTEM_TTS &&
      !audioGenEngine.state.value.isReady &&
      !audioGenEngine.state.value.isLoading
    ) {
      val preferredVoiceBundle = settings?.selectedVoiceBundleId
        ?.takeIf { it.isNotBlank() && it != ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B }
        ?: ModelHarnessRegistry.BUNDLE_MING_TTS
      val targetBundle = if (harnessRegistry.inspectBundleOnDisk(preferredVoiceBundle).ready) {
        preferredVoiceBundle
      } else if (harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_MING_TTS).ready) {
        ModelHarnessRegistry.BUNDLE_MING_TTS
      } else {
        null
      }
      if (targetBundle != null) {
        val voiceStartMs = System.currentTimeMillis()
        val voiceResult = audioGenEngine.preloadBundleIfUnloaded(targetBundle, preferredBackend)
        Log.i(
          TAG,
          "Startup voice model ($targetBundle) preload ${if (voiceResult.isSuccess) "ready" else "failed: ${voiceResult.exceptionOrNull()?.message}"} in ${System.currentTimeMillis() - voiceStartMs}ms",
        )
      }
    }
  }

  private companion object {
    const val TAG = "ClipStudioStartup"
  }
}
