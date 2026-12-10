package com.clipstudio.core.ml.llm

import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmSamplerConfig
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface LlmEngine {
  val state: StateFlow<LlmEngineState>

  suspend fun loadModel(
    modelId: String,
    displayName: String,
    modelPath: String,
    backend: LlmBackend,
  ): Result<Unit>

  fun streamCompletion(
    prompt: String,
    systemInstruction: String,
    samplerConfig: LlmSamplerConfig = LlmSamplerConfig(),
  ): Flow<LlmTokenEvent>

  fun streamSparkBeats(idea: String): Flow<LlmTokenEvent>

  fun streamBeatRewrite(
    beat: StoryBeat,
    tone: RewriteTone,
    clipTitle: String,
  ): Flow<LlmTokenEvent>

  suspend fun autoLoadInstalledModel(preferredBackend: LlmBackend = LlmBackend.GPU): Result<Unit> =
    Result.failure(UnsupportedOperationException("autoLoadInstalledModel not implemented"))

  fun cancelGeneration()

  suspend fun unload()
}
