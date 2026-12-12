package com.clipstudio.feature.render

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.RenderQueueRepository
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.ExpressiveWavyProgressBar
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.theme.LocalStudioBottomBarClearance
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.media.export.ExportMediaActions
import com.clipstudio.core.media.worker.RenderScheduler
import com.clipstudio.core.media.worker.WorkRenderProgress
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

data class WorkRenderQueueUiState(
  val jobs: List<RenderJob> = emptyList(),
  val workProgressByJobId: Map<String, WorkRenderProgress> = emptyMap(),
  val latestClip: ClipProject? = null,
  val clipsById: Map<String, ClipProject> = emptyMap(),
  val avatarEnrolledClipIds: Set<String> = emptySet(),
  val outputFileBytesByJobId: Map<String, Long?> = emptyMap(),
  val burnInLowerThird: Boolean = true,
  val isAnimatedDittoReady: Boolean = false,
  val autoCaptionsEnabled: Boolean = true,
  val actionFeedback: String? = null,
)

@HiltViewModel
class WorkRenderQueueViewModel @Inject constructor(
  private val renderQueueRepository: RenderQueueRepository,
  private val clipRepository: ClipRepository,
  private val settingsRepository: SettingsRepository,
  private val renderScheduler: RenderScheduler,
) : ViewModel() {

  private val actionFeedbackFlow = MutableStateFlow<String?>(null)
  private val readinessRefreshTick = MutableStateFlow(0)
  private var isEnqueuingLatest = false

  private val clipsFlow = clipRepository.observeClips()
  private val jobsFlow = renderQueueRepository.observeJobs()

  // Decoupled from 1% WorkManager progress ticks so disk checks only run when clips or resume ticks change.
  private val readinessFlow: StateFlow<Pair<Set<String>, Boolean>> = combine(
    clipsFlow.map { clips -> clips.map { it.id } }.distinctUntilChanged(),
    readinessRefreshTick,
  ) { clipIds, _ ->
    withContext(Dispatchers.IO) {
      val enrolled = clipIds.filter { renderScheduler.isAvatarEnrolled(it) }.toSet()
      val dittoReady = renderScheduler.isAnimatedDittoReady()
      enrolled to dittoReady
    }
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptySet<String>() to false,
  )

  private val outputFileSizesFlow: StateFlow<Map<String, Long?>> = combine(
    jobsFlow.map { jobs ->
      jobs.filter { it.status == RenderStatus.COMPLETED }.map { it.id to it.outputPath }
    }.distinctUntilChanged(),
    readinessRefreshTick,
  ) { completedEntries, _ ->
    withContext(Dispatchers.IO) {
      completedEntries.associate { (id, path) ->
        val size = path?.let(::File)?.takeIf { it.isFile && it.length() > 0L }?.length()
        id to size
      }
    }
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptyMap(),
  )

  private data class QueueSnapshot(
    val jobs: List<RenderJob>,
    val workProgress: Map<String, WorkRenderProgress>,
    val clips: List<ClipProject>,
    val settings: com.clipstudio.core.model.StudioSettings,
  )

  val uiState: StateFlow<WorkRenderQueueUiState> = combine(
    combine(
      jobsFlow,
      renderScheduler.observeWorkProgressByJobId(),
      clipsFlow,
      settingsRepository.settings,
    ) { jobs, workProgress, clips, settings ->
      QueueSnapshot(jobs, workProgress, clips, settings)
    },
    readinessFlow,
    outputFileSizesFlow,
    actionFeedbackFlow,
  ) { snapshot, (enrolledIds, animatedDittoReady), fileSizes, feedback ->
    WorkRenderQueueUiState(
      jobs = snapshot.jobs,
      workProgressByJobId = snapshot.workProgress,
      latestClip = snapshot.clips.firstOrNull(),
      clipsById = snapshot.clips.associateBy { it.id },
      avatarEnrolledClipIds = enrolledIds,
      outputFileBytesByJobId = fileSizes,
      burnInLowerThird = snapshot.settings.burnInLowerThird,
      isAnimatedDittoReady = animatedDittoReady,
      autoCaptionsEnabled = snapshot.settings.autoCaptionsEnabled,
      actionFeedback = feedback,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = WorkRenderQueueUiState(),
  )

  fun refreshReadiness() {
    readinessRefreshTick.value += 1
  }

  fun enqueueLatestClip() {
    val clip = uiState.value.latestClip ?: return
    if (isEnqueuingLatest) return
    isEnqueuingLatest = true
    viewModelScope.launch {
      try {
        val settings = settingsRepository.settings.first()
        renderScheduler.enqueueRender(
          clipId = clip.id,
          clipTitle = clip.title,
          resolution = settings.defaultResolution,
          frameRate = settings.defaultFrameRate,
          burnInLowerThird = settings.burnInLowerThird,
          playbackSpeed = clip.playbackSpeed,
          autoCaptionsEnabled = settings.autoCaptionsEnabled,
        )
      } finally {
        isEnqueuingLatest = false
      }
    }
  }

  fun cancelJob(job: RenderJob) {
    viewModelScope.launch {
      renderScheduler.cancelRender(job)
    }
  }

  fun retryJob(job: RenderJob) {
    viewModelScope.launch {
      val settings = settingsRepository.settings.first()
      val clip = clipRepository.getClip(job.clipId)
      renderScheduler.enqueueRender(
        clipId = job.clipId,
        clipTitle = job.clipTitle,
        resolution = job.resolution,
        frameRate = job.frameRate,
        burnInLowerThird = settings.burnInLowerThird,
        playbackSpeed = clip?.playbackSpeed ?: job.playbackSpeed,
        autoCaptionsEnabled = settings.autoCaptionsEnabled,
      )
    }
  }

  fun deleteJob(jobId: String) {
    viewModelScope.launch {
      renderQueueRepository.deleteJob(jobId)
    }
  }

  fun watchExport(context: Context, job: RenderJob) {
    val path = job.outputPath
    if (path.isNullOrBlank()) {
      actionFeedbackFlow.value = "Export output file not available"
      return
    }
    val file = File(path)
    if (!file.isFile || file.length() <= 0L) {
      actionFeedbackFlow.value = "Rendered MP4 file missing on disk"
      return
    }
    ExportMediaActions.launchPlayExport(context, file)
      .onSuccess {
        actionFeedbackFlow.value = null
      }
      .onFailure { err ->
        actionFeedbackFlow.value = err.message ?: "Unable to open MP4 player"
      }
  }

  fun saveExportToGallery(context: Context, job: RenderJob) {
    val path = job.outputPath
    if (path.isNullOrBlank()) {
      actionFeedbackFlow.value = "Export output file not available"
      return
    }
    val file = File(path)
    viewModelScope.launch {
      ExportMediaActions.saveExportToGallery(context, file)
        .onSuccess {
          actionFeedbackFlow.value = "Saved ${file.name} to Movies/AiClipStudio"
        }
        .onFailure { err ->
          actionFeedbackFlow.value = err.message ?: "Unable to save MP4 to Gallery"
        }
    }
  }

  fun shareExport(context: Context, job: RenderJob) {
    val path = job.outputPath
    if (path.isNullOrBlank()) {
      actionFeedbackFlow.value = "Export output file not available"
      return
    }
    val file = File(path)
    if (!file.isFile || file.length() <= 0L) {
      actionFeedbackFlow.value = "Rendered MP4 file missing on disk"
      return
    }
    ExportMediaActions.launchShareExport(context, file)
      .onSuccess {
        actionFeedbackFlow.value = "Sharing ${file.name}"
      }
      .onFailure { err ->
        actionFeedbackFlow.value = err.message ?: "Unable to share MP4"
      }
  }

  fun clearActionFeedback() {
    actionFeedbackFlow.value = null
  }
}

@Composable
fun WorkRenderQueueScreen(
  onOpenClip: (String) -> Unit,
  onOpenSettings: () -> Unit = {},
  viewModel: WorkRenderQueueViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  var notificationsGranted by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED,
    )
  }

  DisposableEffect(lifecycleOwner, viewModel, context) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        notificationsGranted = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.refreshReadiness()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }
  var pendingEnqueueAfterPermission by remember { mutableStateOf(false) }

  val notifPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    notificationsGranted = granted
    if (pendingEnqueueAfterPermission) {
      pendingEnqueueAfterPermission = false
      viewModel.enqueueLatestClip()
    }
  }

  WorkRenderQueueScreenContent(
    uiState = uiState,
    notificationsGranted = notificationsGranted,
    compactHeaderAndActions = true,
    onOpenClip = onOpenClip,
    onOpenSettings = onOpenSettings,
    onRenderLatest = {
      if (notificationsGranted) {
        viewModel.enqueueLatestClip()
      } else {
        pendingEnqueueAfterPermission = true
        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    },
    onAllowNotifications = {
      pendingEnqueueAfterPermission = false
      notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    },
    onClearFeedback = viewModel::clearActionFeedback,
    onWatchJob = { job -> viewModel.watchExport(context, job) },
    onSaveJob = { job -> viewModel.saveExportToGallery(context, job) },
    onShareJob = { job -> viewModel.shareExport(context, job) },
    onCancelJob = viewModel::cancelJob,
    onRetryJob = viewModel::retryJob,
    onDeleteJob = viewModel::deleteJob,
  )
}

@Composable
fun WorkRenderQueueScreenContent(
  uiState: WorkRenderQueueUiState,
  notificationsGranted: Boolean = true,
  onOpenClip: (String) -> Unit = {},
  onOpenSettings: () -> Unit = {},
  onRenderLatest: () -> Unit = {},
  onAllowNotifications: () -> Unit = {},
  onClearFeedback: () -> Unit = {},
  onWatchJob: (RenderJob) -> Unit = {},
  onSaveJob: (RenderJob) -> Unit = {},
  onShareJob: (RenderJob) -> Unit = {},
  onCancelJob: (RenderJob) -> Unit = {},
  onRetryJob: (RenderJob) -> Unit = {},
  onDeleteJob: (String) -> Unit = {},
  compactHeaderAndActions: Boolean = false,
) {

  val bottomBarClearance = LocalStudioBottomBarClearance.current

  Scaffold(
    modifier = Modifier.testTag("render_queue_screen"),
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
        bottom = maxOf(bottomBarClearance + StudioSpacing.sm, 112.dp),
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
          Text(
            text = "Render Queue",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.weight(1f),
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (uiState.latestClip != null && !compactHeaderAndActions) {
              ExpressivePrimaryButton(
                text = "Render Latest",
                icon = Icons.Outlined.MovieCreation,
                onClick = onRenderLatest,
                modifier = Modifier.testTag("render_latest_button"),
              )
            }
            IconButton(
              onClick = onOpenSettings,
              modifier = Modifier.size(48.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = "Settings",
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }

      uiState.actionFeedback?.let { feedback ->
        item {
          StudioHairlineCard(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("render_action_feedback_banner"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = StudioSpacing.md, vertical = StudioSpacing.xs),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = feedback,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
              )
              IconButton(
                onClick = onClearFeedback,
                modifier = Modifier.size(48.dp),
              ) {
                Icon(
                  Icons.Outlined.Close,
                  contentDescription = "Dismiss feedback",
                )
              }
            }
          }
        }
      }

      uiState.latestClip?.takeIf { uiState.jobs.isEmpty() }?.let { latest ->
        item {
          val beatTotal = latest.beats.size.coerceAtLeast(1)
          val voiced = latest.voicedBeatCount
          val hasAvatar = latest.id in uiState.avatarEnrolledClipIds
          val hasVideo = !latest.sourceVideoUri.isNullOrBlank()
          StudioHairlineCard(
            onClick = { onOpenClip(latest.id) },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("render_latest_composition_card"),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = latest.title,
                  style = MaterialTheme.typography.titleSmall,
                  modifier = Modifier.weight(1f),
                )
                if (compactHeaderAndActions) {
                  Text(
                    text = "Export →",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onRenderLatest),
                  )
                } else {
                  Text(
                    text = if (hasVideo) "Video MP4" else "Studio Canvas MP4",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (hasVideo) StudioSuccess else StudioInfo,
                  )
                }
              }
              Text(
                text = buildString {
                  append("$voiced of $beatTotal beats spoken")
                  append(" · ")
                  append(formatPlaybackSpeed(latest.playbackSpeed))
                  append(" · ")
                  append(if (uiState.autoCaptionsEnabled) "Captions On" else "Captions Off")
                  append(" · ")
                  append(if (uiState.burnInLowerThird) "Lower-Third On" else "Lower-Third Off")
                  if (hasAvatar) {
                    append(
                      if (uiState.isAnimatedDittoReady) " · Animated Avatar"
                      else " · Still Portrait",
                    )
                  }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      if (!notificationsGranted && uiState.jobs.any { it.status == RenderStatus.RUNNING || it.status == RenderStatus.QUEUED }) {
        item {
          StudioHairlineCard(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("render_notif_permission_card"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              Icon(
                Icons.Outlined.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Column(modifier = Modifier.weight(1f)) {
                Text("Show export progress in notifications", style = MaterialTheme.typography.titleSmall)
                Text(
                  text = "Shows export progress and a Cancel button while a video is being made.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              ExpressiveOutlinedPillButton(
                text = "Allow",
                onClick = onAllowNotifications,
                modifier = Modifier.testTag("render_allow_notif_button"),
              )
            }
          }
        }
      }

      if (uiState.jobs.isEmpty()) {
        item {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.xl),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              Icon(
                Icons.Outlined.VideoFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(36.dp),
              )
              Text("No videos yet", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Export a clip and it will show up here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        items(uiState.jobs, key = { it.id }) { job ->
          val hasKnownFileSize = uiState.outputFileBytesByJobId.containsKey(job.id)
          RenderJobCard(
            job = job,
            clip = uiState.clipsById[job.clipId],
            hasAvatarEnrollment = job.clipId in uiState.avatarEnrolledClipIds,
            isAnimatedDittoReady = uiState.isAnimatedDittoReady,
            outputFileBytes = if (hasKnownFileSize) uiState.outputFileBytesByJobId[job.id] else -1L,
            liveProgress = uiState.workProgressByJobId[job.id],
            compactActionLabels = compactHeaderAndActions,
            onOpenClip = { onOpenClip(job.clipId) },
            onWatch = { onWatchJob(job) },
            onSaveToGallery = { onSaveJob(job) },
            onShare = { onShareJob(job) },
            onCancel = { onCancelJob(job) },
            onRetry = { onRetryJob(job) },
            onDelete = { onDeleteJob(job.id) },
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RenderJobCard(
  job: RenderJob,
  clip: ClipProject?,
  hasAvatarEnrollment: Boolean,
  isAnimatedDittoReady: Boolean,
  outputFileBytes: Long?,
  liveProgress: WorkRenderProgress?,
  compactActionLabels: Boolean = false,
  onOpenClip: () -> Unit,
  onWatch: () -> Unit,
  onSaveToGallery: () -> Unit,
  onShare: () -> Unit,
  onCancel: () -> Unit,
  onRetry: () -> Unit,
  onDelete: () -> Unit,
) {
  val effectivePercent = maxOf(job.progressPercent, liveProgress?.progressPercent ?: 0)
  val stageText = liveProgress?.stage
  val statusColor = when (job.status) {
    RenderStatus.QUEUED -> StudioWarning
    RenderStatus.RUNNING -> StudioInfo
    RenderStatus.COMPLETED -> StudioSuccess
    RenderStatus.FAILED -> StudioDanger
    RenderStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
  }

  StudioHairlineCard(
    onClick = onOpenClip,
    modifier = Modifier
      .fillMaxWidth()
      .testTag("render_job_${job.id}"),
  ) {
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
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        ) {
          Column {
            Text(text = job.clipTitle, style = MaterialTheme.typography.titleMedium)
            Text(
              text = "${job.resolution.label} · ${job.frameRate.label} · ${formatPlaybackSpeed(job.playbackSpeed)}" +
                if (job.status == RenderStatus.RUNNING && effectivePercent > 0) " · $effectivePercent% overall" else "",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            clip?.let { project ->
              Text(
                text = "${project.voicedBeatCount} of ${project.beats.size} beats spoken",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
        Text(
          text = job.status.label,
          style = MaterialTheme.typography.labelLarge,
          color = statusColor,
        )
      }

      if (job.status == RenderStatus.RUNNING || job.status == RenderStatus.QUEUED) {
        ExpressiveWavyProgressBar(
          progress = if (effectivePercent == 0) {
            null
          } else {
            (effectivePercent / 100f).coerceIn(0f, 1f)
          },
          modifier = Modifier.fillMaxWidth(),
        )
        if (!stageText.isNullOrBlank()) {
          Text(
            text = stageText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      val resolvedOutputSizeBytes: Long? = if (job.status == RenderStatus.COMPLETED) {
        if (outputFileBytes != null && outputFileBytes >= 0L) {
          outputFileBytes
        } else if (outputFileBytes == null) {
          null
        } else {
          // Direct ScreenContent preview/test without ViewModel map populated
          remember(job.outputPath) {
            job.outputPath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }?.length()
          }
        }
      } else {
        null
      }

      if (job.status == RenderStatus.COMPLETED) {
        if (resolvedOutputSizeBytes == null) {
          Text(
            text = "The video file is no longer on this phone. Export it again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("render_file_missing_${job.id}"),
          )
        } else {
          Text(
            text = "Video ready · ${String.format(Locale.US, "%.1f", resolvedOutputSizeBytes / 1_048_576.0)} MB",
            style = MaterialTheme.typography.labelMedium,
            color = StudioSuccess,
          )
        }
      }
      job.errorMessage?.let { err ->
        Text(
          text = err,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
          modifier = Modifier.testTag("render_error_${job.id}"),
        )
      }

      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
      ) {
        when (job.status) {
          RenderStatus.RUNNING, RenderStatus.QUEUED -> {
            ExpressiveOutlinedPillButton(
              text = "Cancel",
              icon = Icons.Outlined.Close,
              onClick = onCancel,
            )
          }
          RenderStatus.FAILED, RenderStatus.CANCELLED -> {
            ExpressiveOutlinedPillButton(
              text = "Retry",
              icon = Icons.Outlined.Refresh,
              onClick = onRetry,
            )
          }
          RenderStatus.COMPLETED -> {
            if (resolvedOutputSizeBytes == null) {
              ExpressiveOutlinedPillButton(
                text = "Export Again",
                icon = Icons.Outlined.Refresh,
                onClick = onRetry,
              )
            } else {
              ExpressivePrimaryButton(
                text = if (compactActionLabels) "Watch" else "Watch MP4",
                icon = Icons.Rounded.PlayArrow,
                onClick = onWatch,
                modifier = Modifier.testTag("render_play_mp4_${job.id}"),
              )
              ExpressiveOutlinedPillButton(
                text = if (compactActionLabels) "Save" else "Save to Gallery",
                icon = Icons.Outlined.SaveAlt,
                onClick = onSaveToGallery,
                modifier = Modifier.testTag("render_save_gallery_${job.id}"),
              )
              ExpressiveOutlinedPillButton(
                text = "Share",
                icon = Icons.Outlined.Share,
                onClick = onShare,
                modifier = Modifier.testTag("render_share_mp4_${job.id}"),
              )
            }
          }
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
          Icon(
            Icons.Outlined.DeleteOutline,
            contentDescription = "Remove from this list",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

private fun formatPlaybackSpeed(speed: Float): String = when {
  abs(speed - 1.0f) < 0.01f -> "1x"
  abs(speed - 1.25f) < 0.01f -> "1.25x"
  abs(speed - 1.5f) < 0.01f -> "1.5x"
  else -> "${String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')}x"
}
