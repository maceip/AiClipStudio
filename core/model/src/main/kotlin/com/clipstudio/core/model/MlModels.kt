package com.clipstudio.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class LlmBackend(val label: String, val detail: String) {
  GPU("GPU (OpenCL)", "Fastest token throughput on Adreno/Mali GPUs"),
  NPU("NPU Delegate", "Low-power hardware accelerator where SoC supports it"),
  CPU("CPU (XNNPACK)", "Universal compatibility across all Android 15+ devices"),
}

@Serializable
enum class LlmModelStatus {
  NOT_DOWNLOADED,
  DOWNLOADING,
  VERIFYING,
  INSTALLED,
  LOADED,
  ERROR,
}

@Serializable
data class LlmModelSpec(
  val id: String,
  val displayName: String,
  val repoId: String,
  val fileName: String,
  val sizeBytes: Long,
  val contextLength: Int,
  val quantization: String,
  val supportedBackends: List<LlmBackend>,
  val downloadUrl: String,
  val expectedSha256: String? = null,
  val verifiedSha256: String? = null,
  val localPath: String? = null,
  val status: LlmModelStatus = LlmModelStatus.NOT_DOWNLOADED,
  val downloadedBytes: Long = 0L,
  val isSelected: Boolean = false,
) {
  val sizeMb: Int get() = (sizeBytes / (1024L * 1024L)).toInt()
  val downloadProgress: Float
    get() = if (sizeBytes > 0L) (downloadedBytes.toFloat() / sizeBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class StorageQuotaInfo(
  val availableBytes: Long = 0L,
  val modelsUsedBytes: Long = 0L,
  val minHeadroomBytes: Long = 256L * 1024L * 1024L,
) {
  val availableMb: Long get() = availableBytes / (1024L * 1024L)
  val modelsUsedMb: Long get() = modelsUsedBytes / (1024L * 1024L)
  fun hasSpaceFor(requiredBytes: Long): Boolean = availableBytes >= (requiredBytes + minHeadroomBytes)
}

@Serializable
enum class LlmEngineMode {
  UNINITIALIZED,
  LITERT_ON_DEVICE,
  STRUCTURED_FALLBACK,
}

data class LlmEngineState(
  val isReady: Boolean = false,
  val isLoading: Boolean = false,
  val isGenerating: Boolean = false,
  val activeModelId: String? = null,
  val activeModelName: String = "No weights loaded (Structured Studio Fallback)",
  val backend: LlmBackend = LlmBackend.GPU,
  val mode: LlmEngineMode = LlmEngineMode.STRUCTURED_FALLBACK,
  val tokensPerSecond: Float = 0f,
  val lastError: String? = null,
)

@Serializable
data class LlmSamplerConfig(
  val topK: Int = 40,
  val topP: Double = 0.92,
  val temperature: Double = 0.72,
)

sealed interface LlmTokenEvent {
  data class Delta(val text: String, val tokensPerSecond: Float = 0f) : LlmTokenEvent
  data class Completed(val fullText: String, val totalTokens: Int, val mode: LlmEngineMode) : LlmTokenEvent
  data class Failed(val message: String) : LlmTokenEvent
}

sealed interface ModelDownloadState {
  data object Idle : ModelDownloadState
  data class Progress(
    val modelId: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val resumedFromBytes: Long = 0L,
    val stage: String = "Downloading",
  ) : ModelDownloadState {
    val fraction: Float
      get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
  }
  data class Completed(val modelId: String, val localPath: String, val sha256: String) : ModelDownloadState
  data class Error(val modelId: String, val message: String) : ModelDownloadState
  data class Cancelled(val modelId: String) : ModelDownloadState
}
