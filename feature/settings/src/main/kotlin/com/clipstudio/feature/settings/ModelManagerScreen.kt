package com.clipstudio.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ModelRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StatusPill
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.ModelDownloadManager
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmModelSpec
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.ModelBundleSpec
import com.clipstudio.core.model.ModelDownloadState
import com.clipstudio.core.model.ModelModality
import com.clipstudio.core.model.StorageQuotaInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ModelManagerUiState(
  val models: List<LlmModelSpec> = emptyList(),
  val selectedBackend: LlmBackend = LlmBackend.GPU,
  val engineState: LlmEngineState = LlmEngineState(),
  val storageQuota: StorageQuotaInfo = StorageQuotaInfo(0L, 0L),
  val downloadStages: Map<String, String> = emptyMap(),
  val modalityBundles: List<Pair<ModelBundleSpec, BundleDiskStatus>> = emptyList(),
  val message: String? = null,
)

@HiltViewModel
class ModelManagerViewModel @Inject constructor(
  private val modelRepository: ModelRepository,
  private val settingsRepository: SettingsRepository,
  private val downloadManager: ModelDownloadManager,
  private val llmEngine: LlmEngine,
  private val harnessRegistry: ModelHarnessRegistry,
) : ViewModel() {

  private val messageFlow = MutableStateFlow<String?>(null)
  private val quotaFlow = MutableStateFlow(downloadManager.getStorageQuota())
  private val stageMapFlow = MutableStateFlow<Map<String, String>>(emptyMap())
  private val bundlesFlow = MutableStateFlow<List<Pair<ModelBundleSpec, BundleDiskStatus>>>(emptyList())

  val uiState: StateFlow<ModelManagerUiState> = combine(
    modelRepository.observeModels(),
    settingsRepository.settings,
    llmEngine.state,
    quotaFlow,
    combine(stageMapFlow, messageFlow, bundlesFlow) { stages, msg, bundles -> Triple(stages, msg, bundles) },
  ) { models, settings, engineState, quota, (stages, message, bundles) ->
    ModelManagerUiState(
      models = models,
      selectedBackend = settings.preferredBackend,
      engineState = engineState,
      storageQuota = quota,
      downloadStages = stages,
      modalityBundles = bundles,
      message = message ?: engineState.lastError,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = ModelManagerUiState(storageQuota = downloadManager.getStorageQuota()),
  )

  init {
    viewModelScope.launch {
      modelRepository.ensureSeeded()
      refreshStorageQuota()
      refreshBundleStatuses()
    }
  }

  private fun refreshStorageQuota() {
    quotaFlow.value = downloadManager.getStorageQuota()
  }

  fun refreshBundleStatuses() {
    bundlesFlow.value = harnessRegistry.bundles()
      .filter { it.modality != ModelModality.TEXT_LLM }
      .map { spec -> spec to harnessRegistry.inspectBundleOnDisk(spec.id) }
  }

  fun downloadBundle(spec: ModelBundleSpec) {
    viewModelScope.launch {
      messageFlow.value = "Enqueuing ${spec.displayName} via LiteRT WorkManager downloader…"
      downloadManager.enqueueBundleDownload(spec).collect { states ->
        val completedCount = states.values.count { it is ModelDownloadState.Completed }
        val error = states.values.filterIsInstance<ModelDownloadState.Error>().firstOrNull()
        if (error != null) {
          stageMapFlow.value = stageMapFlow.value - spec.id
          messageFlow.value = error.message
        } else if (states.isNotEmpty()) {
          stageMapFlow.value = stageMapFlow.value + (spec.id to "$completedCount/${states.size} verified")
          if (completedCount == states.size) {
            messageFlow.value = "Verified ${spec.displayName} ($completedCount files)"
          }
        }
        refreshBundleStatuses()
        refreshStorageQuota()
      }
    }
  }

  fun selectBackend(backend: LlmBackend) {
    viewModelScope.launch {
      settingsRepository.setPreferredBackend(backend)
      messageFlow.value = "Preferred LiteRT-LM accelerator set to ${backend.label}"
    }
  }

  fun startDownload(spec: LlmModelSpec) {
    viewModelScope.launch {
      messageFlow.value = "Starting resumable WorkManager download for ${spec.displayName}…"
      downloadManager.enqueueResumableDownload(spec).collect { state ->
        when (state) {
          is ModelDownloadState.Progress -> {
            val resumeNote = if (state.resumedFromBytes > 0L) {
              " (resumed at ${state.resumedFromBytes / (1024L * 1024L)} MB)"
            } else {
              ""
            }
            stageMapFlow.value = stageMapFlow.value + (spec.id to "${state.stage}$resumeNote")
          }
          is ModelDownloadState.Completed -> {
            stageMapFlow.value = stageMapFlow.value - spec.id
            refreshStorageQuota()
            val shaPreview = state.sha256.take(12)
            messageFlow.value = "Verified ${spec.fileName} (SHA-256: $shaPreview…). Tap Load to initialize."
          }
          is ModelDownloadState.Error -> {
            stageMapFlow.value = stageMapFlow.value - spec.id
            refreshStorageQuota()
            messageFlow.value = state.message
          }
          is ModelDownloadState.Cancelled -> {
            stageMapFlow.value = stageMapFlow.value - spec.id
            refreshStorageQuota()
            messageFlow.value = "Download paused/cancelled (.part file retained for resume)"
          }
          ModelDownloadState.Idle -> Unit
        }
      }
    }
  }

  fun cancelDownload(modelId: String) {
    downloadManager.cancelDownload(modelId)
  }

  fun loadModel(spec: LlmModelSpec) {
    val path = spec.localPath ?: return
    viewModelScope.launch {
      modelRepository.selectModel(spec.id)
      messageFlow.value = "Initializing ${spec.displayName} on ${uiState.value.selectedBackend.label}…"
      llmEngine.loadModel(
        modelId = spec.id,
        displayName = spec.displayName,
        modelPath = path,
        backend = uiState.value.selectedBackend,
      ).onSuccess {
        modelRepository.updateModelDownload(
          modelId = spec.id,
          status = LlmModelStatus.LOADED,
          downloadedBytes = spec.sizeBytes,
          localPath = path,
          verifiedSha256 = spec.verifiedSha256,
        )
        messageFlow.value = "LiteRT-LM ready on ${llmEngine.state.value.backend.label}"
      }.onFailure { err ->
        messageFlow.value = err.message ?: "Failed to load model"
      }
    }
  }

  fun unloadEngine() {
    viewModelScope.launch {
      llmEngine.unload()
      messageFlow.value = "Model unloaded from accelerator memory"
    }
  }

  fun deleteModel(spec: LlmModelSpec) {
    viewModelScope.launch {
      if (uiState.value.engineState.activeModelId == spec.id) {
        llmEngine.unload()
      }
      downloadManager.deleteModelFile(spec)
      refreshStorageQuota()
      messageFlow.value = "Removed ${spec.fileName} from device storage"
    }
  }

  fun importLocalWeights(uri: Uri) {
    viewModelScope.launch {
      val fileName = "local_${UUID.randomUUID().toString().take(6)}.litertlm"
      messageFlow.value = "Importing & computing SHA-256 for local .litertlm weights…"
      downloadManager.importLocalModel(uri, fileName)
        .onSuccess { (file, sha256) ->
          val spec = LlmModelSpec(
            id = "custom_${file.nameWithoutExtension}",
            displayName = "Imported (${file.name})",
            repoId = "local/device",
            fileName = file.name,
            sizeBytes = file.length().coerceAtLeast(1L),
            contextLength = 4096,
            quantization = "Local .litertlm",
            supportedBackends = listOf(LlmBackend.GPU, LlmBackend.NPU, LlmBackend.CPU),
            downloadUrl = "",
            localPath = file.absolutePath,
            verifiedSha256 = sha256,
            status = LlmModelStatus.INSTALLED,
            downloadedBytes = file.length(),
            isSelected = true,
          )
          modelRepository.upsertCustomModel(spec)
          refreshStorageQuota()
          messageFlow.value = "Imported ${file.name} (${file.length() / (1024 * 1024)} MB · SHA-256 ${sha256.take(10)}…)"
        }
        .onFailure { err ->
          messageFlow.value = err.message ?: "Unable to import selected file"
        }
    }
  }
}

@Composable
fun ModelManagerScreen(
  onBack: (() -> Unit)? = null,
  viewModel: ModelManagerViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  val openDocLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.importLocalWeights(uri)
  }

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.xs,
        bottom = 96.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            if (onBack != null) {
              IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to settings")
              }
            }
            Column {
              Text("On-Device Model Manager", style = MaterialTheme.typography.titleLarge)
              Text(
                text = "Hugging Face litert-community · Resumable Range + SHA-256",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          IconButton(
            onClick = { openDocLauncher.launch(arrayOf("*/*")) },
            modifier = Modifier
              .size(48.dp)
              .testTag("import_litertlm_button"),
          ) {
            Icon(Icons.Outlined.FolderOpen, contentDescription = "Import local .litertlm file")
          }
        }
      }

      // Storage Quota & Safety Headroom Card
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Icon(
              Icons.Outlined.Storage,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
              Text("Device Model Storage", style = MaterialTheme.typography.titleSmall)
              Text(
                text = "${uiState.storageQuota.availableMb} MB free · ${uiState.storageQuota.modelsUsedMb} MB used by weights · 256 MB safety headroom",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      // Runtime Status & Material 3 Expressive ButtonGroup Backend Selector
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              ) {
                if (uiState.engineState.isLoading) {
                  ExpressiveLoadingBadge(contained = false)
                } else {
                  Icon(Icons.Outlined.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Text("LiteRT-LM Engine", style = MaterialTheme.typography.titleMedium)
              }
              StatusPill(
                text = when {
                  uiState.engineState.isLoading -> "Initializing…"
                  uiState.engineState.mode == LlmEngineMode.LITERT_ON_DEVICE -> "Loaded · ${uiState.engineState.backend.name}"
                  else -> "Fallback Active"
                },
                accentColor = if (uiState.engineState.mode == LlmEngineMode.LITERT_ON_DEVICE) StudioSuccess else StudioInfo,
              )
            }

            Text(
              text = uiState.engineState.activeModelName,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Hardware Accelerator Backend", style = MaterialTheme.typography.labelLarge)
            ExpressiveButtonGroupSelector(
              options = LlmBackend.entries,
              selectedOption = uiState.selectedBackend,
              labelProvider = { it.name },
              onSelect = viewModel::selectBackend,
              testTagPrefix = "backend_selector",
            )
            Text(
              text = uiState.selectedBackend.detail,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            uiState.message?.let { msg ->
              Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }

            if (uiState.engineState.isReady) {
              ExpressiveOutlinedPillButton(
                text = "Unload Model",
                icon = Icons.Outlined.Close,
                onClick = { viewModel.unloadEngine() },
              )
            }
          }
        }
      }

      item {
        Text("Curated litert-community Gemma & Qwen Catalog", style = MaterialTheme.typography.titleMedium)
      }

      items(uiState.models, key = { it.id }) { model ->
        val isLoaded = uiState.engineState.activeModelId == model.id && uiState.engineState.isReady
        val canFit = uiState.storageQuota.hasSpaceFor((model.sizeBytes - model.downloadedBytes).coerceAtLeast(0L))
        ModelCatalogCard(
          spec = model,
          isLoaded = isLoaded,
          isBusy = uiState.engineState.isLoading,
          canFitInStorage = canFit,
          stageLabel = uiState.downloadStages[model.id],
          onDownload = { viewModel.startDownload(model) },
          onCancelDownload = { viewModel.cancelDownload(model.id) },
          onLoad = { viewModel.loadModel(model) },
          onDelete = { viewModel.deleteModel(model) },
        )
      }

      if (uiState.modalityBundles.isNotEmpty()) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Audio & Video LiteRT Harness", style = MaterialTheme.typography.titleMedium)
            ExpressiveOutlinedPillButton(
              text = "Verify Disk",
              onClick = { viewModel.refreshBundleStatuses() },
            )
          }
        }
        items(uiState.modalityBundles, key = { (spec, _) -> spec.id }) { (spec, status) ->
          val stageLabel = uiState.downloadStages[spec.id]
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(text = spec.displayName, style = MaterialTheme.typography.titleSmall)
                  Text(
                    text = "${spec.modality.label} · ${spec.license} · ${spec.repoId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                StatusPill(
                  text = if (status.ready) {
                    "Ready (${status.presentFiles}/${status.totalFiles})"
                  } else {
                    "${status.presentFiles}/${status.totalFiles} files"
                  },
                  accentColor = if (status.ready) StudioSuccess else StudioWarning,
                )
              }
              if (!stageLabel.isNullOrBlank()) {
                Text(
                  text = stageLabel,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              if (!status.ready && spec.files.any { it.url.startsWith("https://") }) {
                ExpressiveOutlinedPillButton(
                  text = "Download Bundle (${spec.defaultTotalBytes / (1024L * 1024L)} MB)",
                  icon = Icons.Outlined.Download,
                  onClick = { viewModel.downloadBundle(spec) },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ModelCatalogCard(
  spec: LlmModelSpec,
  isLoaded: Boolean,
  isBusy: Boolean,
  canFitInStorage: Boolean,
  stageLabel: String?,
  onDownload: () -> Unit,
  onCancelDownload: () -> Unit,
  onLoad: () -> Unit,
  onDelete: () -> Unit,
) {
  StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(StudioSpacing.md),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(text = spec.displayName, style = MaterialTheme.typography.titleMedium)
          Text(
            text = "${spec.quantization} · ${spec.contextLength} ctx · ${spec.repoId}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        val pillText = when {
          isLoaded -> "Loaded"
          spec.status == LlmModelStatus.VERIFYING -> "Verifying"
          spec.status == LlmModelStatus.INSTALLED -> "Installed"
          spec.status == LlmModelStatus.DOWNLOADING -> "${(spec.downloadProgress * 100).toInt()}%"
          spec.status == LlmModelStatus.ERROR -> "Retry"
          else -> "${spec.sizeMb} MB"
        }
        val pillColor = when {
          isLoaded -> StudioSuccess
          spec.status == LlmModelStatus.VERIFYING -> StudioWarning
          spec.status == LlmModelStatus.INSTALLED -> StudioInfo
          spec.status == LlmModelStatus.ERROR -> StudioDanger
          else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        StatusPill(text = pillText, accentColor = pillColor)
      }

      if (spec.verifiedSha256 != null) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xxs),
        ) {
          Icon(
            Icons.Outlined.VerifiedUser,
            contentDescription = null,
            tint = StudioSuccess,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = "SHA-256 verified · ${spec.verifiedSha256!!.take(16)}…",
            style = MaterialTheme.typography.labelSmall,
            color = StudioSuccess,
          )
        }
      }

      if (spec.status == LlmModelStatus.DOWNLOADING || spec.status == LlmModelStatus.VERIFYING) {
        ExpressiveWavyProgressBar(
          progress = if (spec.status == LlmModelStatus.VERIFYING) null else spec.downloadProgress,
          modifier = Modifier.fillMaxWidth(),
        )
        if (!stageLabel.isNullOrBlank()) {
          Text(
            text = stageLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      if (!canFitInStorage && spec.status == LlmModelStatus.NOT_DOWNLOADED) {
        Text(
          text = "Insufficient free storage for ${spec.sizeMb} MB + 256 MB safety headroom",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.error,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        when (spec.status) {
          LlmModelStatus.DOWNLOADING, LlmModelStatus.VERIFYING -> {
            ExpressiveOutlinedPillButton(
              text = "Pause / Cancel",
              icon = Icons.Outlined.Close,
              onClick = onCancelDownload,
            )
          }
          LlmModelStatus.INSTALLED, LlmModelStatus.LOADED -> {
            ExpressivePrimaryButton(
              text = if (isLoaded) "Active in RAM" else "Switch & Load",
              icon = Icons.Outlined.PlayCircleOutline,
              enabled = !isLoaded && !isBusy,
              onClick = onLoad,
              modifier = Modifier
                .weight(1f)
                .testTag("load_model_${spec.id}"),
            )
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
              Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete model weights")
            }
          }
          else -> {
            val hasPartial = spec.downloadedBytes > 0L
            ExpressivePrimaryButton(
              text = if (hasPartial) {
                "Resume (${spec.downloadedBytes / (1024L * 1024L)}/${spec.sizeMb} MB)"
              } else {
                "Download (${spec.sizeMb} MB)"
              },
              icon = Icons.Outlined.Download,
              enabled = canFitInStorage,
              onClick = onDownload,
              modifier = Modifier
                .weight(1f)
                .testTag("download_model_${spec.id}"),
            )
          }
        }
      }
    }
  }
}
