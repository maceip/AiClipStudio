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
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.SpeechEnginePreference
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
      applicationScope.launch {
        preloadStudioModelsOnStartup()
      }
    }
  }

  private suspend fun preloadStudioModelsOnStartup() {
    val startMs = System.currentTimeMillis()
    val settings = runCatching { settingsRepository.settings.first() }.getOrNull()
    val preferredBackend = settings?.preferredBackend ?: LlmBackend.GPU

    // 1. Preload the writing LLM immediately at app startup (respecting selected model if present on disk).
    if (!llmEngine.state.value.isReady && !llmEngine.state.value.isLoading) {
      val selectedModel = runCatching {
        modelRepository.observeModels().first().firstOrNull { it.isSelected }
      }.getOrNull()
      val selectedFile = selectedModel?.localPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
        ?: selectedModel?.fileName?.let { harnessRegistry.resolveSingleFileModel(it) }
      val llmResult = if (selectedModel != null && selectedFile != null) {
        llmEngine.loadModel(
          modelId = selectedModel.id,
          displayName = selectedModel.displayName,
          modelPath = selectedFile.absolutePath,
          backend = preferredBackend,
        )
      } else {
        llmEngine.autoLoadInstalledModel(preferredBackend)
      }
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
      val preferredVoiceBundle = settings?.selectedVoiceBundleId?.takeIf { it.isNotBlank() }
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
        val voiceResult = audioGenEngine.loadBundle(targetBundle, LlmBackend.GPU)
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
