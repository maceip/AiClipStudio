package com.clipstudio.feature.render

import androidx.compose.runtime.rememberCoroutineScope
import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.RenderQueueRepository
import com.clipstudio.core.data.repository.SettingsRepository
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
import com.clipstudio.core.media.worker.RenderScheduler
import com.clipstudio.core.media.worker.WorkRenderProgress
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.RenderJob
import com.clipstudio.core.model.RenderStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject

data class RenderQueueUiState(
  val jobs: List<RenderJob> = emptyList(),
  val workProgressByJobId: Map<String, WorkRenderProgress> = emptyMap(),
  val latestClip: ClipProject? = null,
  val clipsById: Map<String, ClipProject> = emptyMap(),
  val avatarEnrolledClipIds: Set<String> = emptySet(),
  val burnInLowerThird: Boolean = true,
)

@HiltViewModel
class RenderQueueViewModel @Inject constructor(
  private val renderQueueRepository: RenderQueueRepository,
  private val clipRepository: ClipRepository,
  private val settingsRepository: SettingsRepository,
  private val renderScheduler: RenderScheduler,
) : ViewModel() {

  val uiState: StateFlow<RenderQueueUiState> = combine(
    renderQueueRepository.observeJobs(),
    renderScheduler.observeWorkProgressByJobId(),
    clipRepository.observeClips(),
    settingsRepository.settings,
  ) { jobs, workProgress, clips, settings ->
    val enrolledIds = withContext(Dispatchers.IO) {
      clips.filter { renderScheduler.isAvatarEnrolled(it.id) }.map { it.id }.toSet()
    }
    RenderQueueUiState(
      jobs = jobs,
      workProgressByJobId = workProgress,
      latestClip = clips.firstOrNull(),
      clipsById = clips.associateBy { it.id },
      avatarEnrolledClipIds = enrolledIds,
      burnInLowerThird = settings.burnInLowerThird,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = RenderQueueUiState(),
  )

  fun enqueueLatestClip() {
    val clip = uiState.value.latestClip ?: return
    viewModelScope.launch {
      val settings = settingsRepository.settings.first()
      renderScheduler.enqueueRender(
        clipId = clip.id,
        clipTitle = clip.title,
        resolution = settings.defaultResolution,
        frameRate = settings.defaultFrameRate,
        burnInLowerThird = settings.burnInLowerThird,
      )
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
      renderScheduler.enqueueRender(
        clipId = job.clipId,
        clipTitle = job.clipTitle,
        resolution = job.resolution,
        frameRate = job.frameRate,
        burnInLowerThird = settings.burnInLowerThird,
      )
    }
  }

  fun deleteJob(jobId: String) {
    viewModelScope.launch {
      renderQueueRepository.deleteJob(jobId)
    }
  }
}

@Composable
fun RenderQueueScreen(
  onOpenClip: (String) -> Unit,
  viewModel: RenderQueueViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  var notificationsGranted by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED,
    )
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

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.sm,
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
          Column(modifier = Modifier.weight(1f)) {
            Text("Render Queue", style = MaterialTheme.typography.headlineMedium)
            Text(
              text = "Media3 Transformer · WorkManager mediaProcessing foreground service",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (uiState.latestClip != null) {
            ExpressivePrimaryButton(
              text = "Render Latest",
              icon = Icons.Outlined.MovieCreation,
              onClick = {
                if (notificationsGranted) {
                  viewModel.enqueueLatestClip()
                } else {
                  pendingEnqueueAfterPermission = true
                  notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
              },
              modifier = Modifier.testTag("render_latest_button"),
            )
          }
        }
      }

      uiState.latestClip?.let { latest ->
        item {
          val hasVideo = !latest.sourceVideoUri.isNullOrBlank()
          val beatTotal = latest.beats.size.coerceAtLeast(1)
          val voiced = latest.voicedBeatCount
          val hasAvatar = latest.id in uiState.avatarEnrolledClipIds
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
                  text = "Ready to Export: ${latest.title}",
                  style = MaterialTheme.typography.titleSmall,
                  modifier = Modifier.weight(1f),
                )
                StatusPill(
                  text = if (hasVideo) "Video MP4" else "Studio Canvas MP4",
                  accentColor = if (hasVideo) StudioSuccess else StudioInfo,
                )
              }
              Text(
                text = buildString {
                  append("Audio: ")
                  if (voiced > 0) {
                    append("$voiced/$beatTotal beat WAVs + silence sync")
                  } else if (!latest.voiceoverPath.isNullOrBlank()) {
                    append("Clip WAV + silence sync")
                  } else {
                    append("$beatTotal silence-synced AAC tracks")
                  }
                  append(" · ")
                  append(if (uiState.burnInLowerThird) "Lower-Third On" else "Lower-Third Off")
                  if (hasAvatar) append(" · Ditto Avatar Enrolled")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      if (!notificationsGranted) {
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
                Text("Enable render notifications", style = MaterialTheme.typography.titleSmall)
                Text(
                  text = "Shows live Media3 export progress and a Cancel Render action while exporting in the foreground.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              ExpressiveOutlinedPillButton(
                text = "Allow",
                onClick = {
                  pendingEnqueueAfterPermission = false
                  notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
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
              Text("No exports queued yet", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Tap Export inside the Timeline Editor or render your latest clip right here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        items(uiState.jobs, key = { it.id }) { job ->
          RenderJobCard(
            job = job,
            clip = uiState.clipsById[job.clipId],
            hasAvatarEnrollment = job.clipId in uiState.avatarEnrolledClipIds,
            liveProgress = uiState.workProgressByJobId[job.id],
            onOpenClip = { onOpenClip(job.clipId) },
            onCancel = { viewModel.cancelJob(job) },
            onRetry = { viewModel.retryJob(job) },
            onDelete = { viewModel.deleteJob(job.id) },
          )
        }
      }
    }
  }
}

@Composable
private fun RenderJobCard(
  job: RenderJob,
  clip: ClipProject?,
  hasAvatarEnrollment: Boolean,
  liveProgress: WorkRenderProgress?,
  onOpenClip: () -> Unit,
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
          if (job.status == RenderStatus.RUNNING) {
            ExpressiveLoadingBadge(contained = false)
          }
          Column {
            Text(text = job.clipTitle, style = MaterialTheme.typography.titleMedium)
            Text(
              text = "${job.resolution.label} · ${job.frameRate.label}" +
                if (job.status == RenderStatus.RUNNING) " · $effectivePercent%" else "",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            clip?.let { project ->
              val videoKind = if (!project.sourceVideoUri.isNullOrBlank()) "Source Video" else "Studio Canvas"
              val beatCount = project.beats.size.coerceAtLeast(1)
              val voiced = project.voicedBeatCount
              val audioKind = when {
                voiced > 0 -> "$voiced/$beatCount beat WAVs"
                !project.voiceoverPath.isNullOrBlank() -> "Clip WAV"
                else -> "$beatCount silence-synced"
              }
              val avatarLabel = if (hasAvatarEnrollment) "Ditto Enrolled" else project.avatarStyle.label
              Text(
                text = "$videoKind · $audioKind · $avatarLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
        StatusPill(text = job.status.label, accentColor = statusColor)
      }

      if (job.status == RenderStatus.RUNNING || job.status == RenderStatus.QUEUED) {
        ExpressiveWavyProgressBar(
          progress = if (job.status == RenderStatus.QUEUED && effectivePercent == 0) {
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

      if (job.status == RenderStatus.COMPLETED) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val file = remember(job.outputPath) { job.outputPath?.let { File(it) }?.takeIf { it.isFile && it.length() > 0L } }
        var actionResult by remember(job.id) { mutableStateOf<String?>(null) }
        var actionFailed by remember(job.id) { mutableStateOf(false) }
        if (file == null) {
          Text(
            text = "The video file is no longer on this phone. Export it again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("render_file_missing_${job.id}"),
          )
        } else {
          Text(
            text = "Video ready · ${String.format(Locale.US, "%.1f", file.length() / 1_048_576.0)} MB",
            style = MaterialTheme.typography.labelMedium,
            color = StudioSuccess,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            fun attempt(block: () -> Unit) {
              runCatching(block).onFailure {
                actionFailed = true
                actionResult = "No app on this phone could open the video."
              }
            }
            ExpressiveOutlinedPillButton(
              text = "Play",
              onClick = { attempt { ExportActions.play(context, file) } },
              modifier = Modifier.testTag("render_play_${job.id}"),
            )
            ExpressiveOutlinedPillButton(
              text = "Share",
              onClick = { attempt { ExportActions.share(context, file) } },
              modifier = Modifier.testTag("render_share_${job.id}"),
            )
            ExpressiveOutlinedPillButton(
              text = "Save",
              onClick = {
                scope.launch {
                  val res = ExportActions.saveToGallery(context, file)
                  actionFailed = res.isFailure
                  actionResult = res.fold({ "Saved to your gallery: $it" }, { "Could not save: ${it.message}" })
                }
              },
              modifier = Modifier.testTag("render_save_${job.id}"),
            )
          }
          actionResult?.let {
            Text(
              text = it,
              style = MaterialTheme.typography.bodySmall,
              color = if (actionFailed) MaterialTheme.colorScheme.error else StudioSuccess,
              modifier = Modifier.testTag("render_action_result_${job.id}"),
            )
          }
        }
      }
      job.errorMessage?.let { err ->
        Text(
          text = err,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (job.status == RenderStatus.RUNNING || job.status == RenderStatus.QUEUED) {
          ExpressiveOutlinedPillButton(
            text = "Cancel",
            icon = Icons.Outlined.Close,
            onClick = onCancel,
          )
        } else if (job.status == RenderStatus.FAILED || job.status == RenderStatus.CANCELLED) {
          ExpressiveOutlinedPillButton(
            text = "Retry",
            icon = Icons.Outlined.Refresh,
            onClick = onRetry,
          )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
          Icon(
            Icons.Outlined.DeleteOutline,
            contentDescription = "Remove render job",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

