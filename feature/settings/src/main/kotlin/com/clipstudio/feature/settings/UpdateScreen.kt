package com.clipstudio.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.ml.update.AppUpdateManager
import com.clipstudio.core.ml.update.AppUpdateReleaseInfo
import com.clipstudio.core.ml.update.AppUpdateState
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Everything the update surface renders.
 */
data class UpdateUiState(
  val session: UpdateSession = UpdateSession(),
  /** The named return of the detour. */
  val returnLabel: String = "Back to Settings",
)

/** Every decision the update surface can offer. */
sealed interface UpdateIntent {
  /** Asks the project's direct update channel for a newer build. */
  data object Check : UpdateIntent
  /** Downloads the build the channel found. */
  data object Download : UpdateIntent
  /** Asks Android for the installation permission. The draft is saved first. */
  data object RequestInstall : UpdateIntent
  /** Android answered the installation permission of this request. */
  data class PermissionResolved(val requestId: String, val granted: Boolean) : UpdateIntent
  /** Reopens the saved checkpoint after the system restarted the app. */
  data object ResumeAfterRestart : UpdateIntent
  data object Return : UpdateIntent
  data class Operation(val action: OperationAction) : UpdateIntent
}

/**
 * The update surface, entry 085.
 *
 * The draft is saved before the installation is asked for, the Android permission is resolved
 * back to the request that asked for it, and the saved checkpoint is reopened after a restart.
 */
@Composable
fun UpdateScreenContent(
  uiState: UpdateUiState,
  onIntent: (UpdateIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
      .testTag("update_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "App update",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("update_title"),
    )

    // The promise of the flow: the draft is saved before the installation.
    Text(
      text = "Your draft is saved before installation.",
      style = StudioType.body,
      color = colors.ink,
      modifier = Modifier.testTag("update_draft_line"),
    )

    Text(
      text = session.statusLine,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("update_status"),
    )

    // The download is a thin line, never a labelled bar.
    session.downloadProgress?.let { fraction ->
      val total = fraction.coerceIn(0f, 1f)
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(StudioSize.progress)
          .background(colors.divider)
          .testTag("update_progress_track"),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(total)
            .height(StudioSize.progress)
            .background(colors.accent)
            .testTag("update_progress_fill"),
        )
      }
    }

    if (session.resumedAfterRestart) {
      Text(
        text = "Your draft is saved. Continue where you left off.",
        style = StudioType.helper,
        color = colors.ink,
        modifier = Modifier.testTag("update_resumed"),
      )
    }

    StudioPrimaryAction(
      label = updateActionLabel(session.phase),
      onClick = {
        when (session.phase) {
          UpdatePhase.AVAILABLE -> onIntent(UpdateIntent.Download)
          UpdatePhase.PERMISSION_REQUIRED -> onIntent(UpdateIntent.RequestInstall)
          UpdatePhase.INSTALL_REQUESTED -> onIntent(UpdateIntent.ResumeAfterRestart)
          else -> onIntent(UpdateIntent.Check)
        }
      },
      enabled = session.phase != UpdatePhase.CHECKING && session.phase != UpdatePhase.DOWNLOADING,
      unavailableReason = when (session.phase) {
        UpdatePhase.CHECKING -> "The update channel is being asked."
        UpdatePhase.DOWNLOADING -> "The build is being downloaded."
        else -> null
      },
      testTag = "update_action",
    )

    if (session.phase == UpdatePhase.INSTALL_REQUESTED) {
      StudioTextAction(
        label = "Resume after restart",
        onClick = { onIntent(UpdateIntent.ResumeAfterRestart) },
        testTag = "update_resume_after_restart",
      )
    }

    session.operation?.let { record ->
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(UpdateIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "update_operation",
      )
    }

    if (session.message != null && session.operation == null) {
      Text(
        text = session.message,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("update_message"),
      )
    }

    StudioReturnAction(
      returnLabel = uiState.returnLabel,
      onReturn = { onIntent(UpdateIntent.Return) },
      modifier = Modifier.fillMaxWidth(),
      testTag = "update_return",
    )
  }
}

/** The label of the one action of the update surface. */
private fun updateActionLabel(phase: UpdatePhase): String = when (phase) {
  UpdatePhase.IDLE -> "Check for updates"
  UpdatePhase.CHECKING -> "Checking…"
  UpdatePhase.UP_TO_DATE -> "Check again"
  UpdatePhase.AVAILABLE -> "Download update"
  UpdatePhase.DOWNLOADING -> "Downloading…"
  UpdatePhase.PERMISSION_REQUIRED -> "Allow installs"
  UpdatePhase.READY_TO_INSTALL -> "Install"
  UpdatePhase.INSTALL_REQUESTED -> "Resume after restart"
  UpdatePhase.FAILED -> "Try again"
}

/**
 * Folds the state of the channel into the session.
 *
 * The channel is the project's own direct update channel. The session keeps the checkpoint, the
 * permission request and the restart state, so the channel never overwrites them.
 */
private fun UpdateSession.withChannelState(state: AppUpdateState): UpdateSession = when (state) {
  AppUpdateState.Idle -> copy(phase = UpdatePhase.IDLE, operation = null)
  AppUpdateState.Checking -> copy(phase = UpdatePhase.CHECKING)
  is AppUpdateState.UpToDate -> copy(
    phase = UpdatePhase.UP_TO_DATE,
    releaseVersion = state.release.versionName,
    operation = null,
  )
  is AppUpdateState.DevAhead -> copy(
    phase = UpdatePhase.UP_TO_DATE,
    releaseVersion = state.release.versionName,
    operation = null,
  )
  is AppUpdateState.UpdateAvailable -> copy(
    phase = UpdatePhase.AVAILABLE,
    releaseVersion = state.release.versionName,
    operation = null,
  )
  is AppUpdateState.Downloading -> copy(
    phase = UpdatePhase.DOWNLOADING,
    downloadProgress = state.progressPercent.coerceIn(0, 100) / 100f,
    operation = OperationRecord(
      id = "update-download",
      // A download in progress carries no release of its own, so the version already known
      // names it. Nothing is invented.
      targetRevision = releaseVersion ?: "update-download",
      phase = OperationPhase.PENDING,
      verb = "Downloading the update…",
      measuredFraction = state.progressPercent.coerceIn(0, 100) / 100f,
      allowedActions = emptySet(),
    ),
  )
  is AppUpdateState.ReadyToInstall -> copy(
    phase = UpdatePhase.READY_TO_INSTALL,
    releaseVersion = state.release.versionName,
    operation = null,
  )
  is AppUpdateState.PermissionRequired -> copy(
    phase = UpdatePhase.PERMISSION_REQUIRED,
    releaseVersion = state.release.versionName,
    // The permission belongs to this request, so Android's answer comes back to it.
    permissionRequestId = UpdateSession.PERMISSION_REQUEST_ID,
    permissionGranted = null,
    operation = null,
  )
  is AppUpdateState.Error -> failed(state.message)
}

/**
 * The update host.
 *
 * The channel is the project's own direct update channel. The Android package installer is a
 * platform boundary in this batch: the screen asks for it through [onRequestInstall] and never
 * claims that an install finished.
 */
@HiltViewModel
class UpdateViewModel @Inject constructor(
  private val appUpdateManager: AppUpdateManager,
) : ViewModel() {

  private val _session = MutableStateFlow(UpdateSession(installedVersion = appUpdateManager.installedVersionName()))
  val session: StateFlow<UpdateSession> = _session.asStateFlow()

  /** The clip the update was opened from. The draft carries it. */
  private var draftProjectId: String? = null
  private var draftRevisionId: String? = null

  /** The clip the update was opened from. The draft carries it. */
  fun setDraftContext(projectId: String?, revisionId: String?) {
    draftProjectId = projectId
    draftRevisionId = revisionId
  }

  /** The build that was downloaded and is ready to install. */
  var readyApk: File? = null
    private set

  /** The release the channel reported. */
  var release: AppUpdateReleaseInfo? = null
    private set

  init {
    viewModelScope.launch {
      appUpdateManager.state.collect { state ->
        if (state is AppUpdateState.UpdateAvailable) {
          release = state.release
        }
        if (state is AppUpdateState.ReadyToInstall) {
          readyApk = state.apkFile
          release = state.release
        }
        _session.update { current -> current.withChannelState(state) }
      }
    }
  }

  fun checkForUpdates() {
    _session.update { it.checkStarted() }
    viewModelScope.launch { appUpdateManager.checkForUpdates() }
  }

  fun cancelDownload() {
    appUpdateManager.cancelDownload()
  }

  fun canInstallPackages(): Boolean = appUpdateManager.canInstallPackages()

  fun buildUnknownSourcesSettingsIntent() = appUpdateManager.buildUnknownSourcesSettingsIntent()

  fun onIntent(intent: UpdateIntent) {
    when (intent) {
      UpdateIntent.Check -> checkForUpdates()
      UpdateIntent.Download -> {
        val info = release
        if (info == null) {
          _session.update { it.failed("There is no build to download yet.") }
        } else {
          _session.update { it.downloadStarted() }
          viewModelScope.launch { appUpdateManager.downloadAndPrepareInstall(info) }
        }
      }
      UpdateIntent.RequestInstall -> _session.update {
        it.requestInstallPermission(
          projectId = draftProjectId,
          revisionId = draftRevisionId,
          savedAtMs = System.currentTimeMillis(),
        )
      }
      is UpdateIntent.PermissionResolved ->
        _session.update { it.permissionResolved(intent.requestId, intent.granted) }
      UpdateIntent.ResumeAfterRestart -> _session.update { it.restartDetected() }
      UpdateIntent.Return -> Unit
      is UpdateIntent.Operation -> when (intent.action) {
        OperationAction.RETRY -> _session.update { it.retryDownload() }
        OperationAction.DISMISS -> _session.update { it.dismissOperation() }
        else -> Unit
      }
    }
  }
}

/**
 * The update screen of the app.
 *
 * [onRequestInstall] is where the Android package installer is started. The screen never claims
 * that the installation finished: the system installer owns that.
 */
@Composable
fun UpdateScreen(
  onReturn: () -> Unit = {},
  onRequestInstall: (File) -> Unit = {},
  projectId: String? = null,
  revisionId: String? = null,
  viewModel: UpdateViewModel = hiltViewModel(),
) {
  val session by viewModel.session.collectAsStateWithLifecycle()

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) {
    // The answer of Android comes back to the request that asked for it.
    viewModel.onIntent(
      UpdateIntent.PermissionResolved(
        requestId = UpdateSession.PERMISSION_REQUEST_ID,
        granted = viewModel.canInstallPackages(),
      ),
    )
  }

  // The clip the update belongs to is known before the draft is saved.
  LaunchedEffect(projectId, revisionId) {
    viewModel.setDraftContext(projectId, revisionId)
  }

  // The draft is saved before the installer is asked for.
  LaunchedEffect(session.phase, session.draftSaved) {
    if (session.phase == UpdatePhase.PERMISSION_REQUIRED && !session.draftSaved) {
      viewModel.onIntent(UpdateIntent.RequestInstall)
    }
  }

  // The system installer takes over from here. It is a platform boundary in this batch.
  LaunchedEffect(session.phase) {
    if (session.phase == UpdatePhase.READY_TO_INSTALL) {
      val apk = viewModel.readyApk
      if (apk != null) {
        onRequestInstall(apk)
      }
    }
  }

  UpdateScreenContent(
    uiState = UpdateUiState(session = session),
    onIntent = { intent ->
      when (intent) {
        UpdateIntent.RequestInstall -> {
          viewModel.onIntent(UpdateIntent.RequestInstall)
          permissionLauncher.launch(viewModel.buildUnknownSourcesSettingsIntent())
        }
        UpdateIntent.Return -> onReturn()
        else -> viewModel.onIntent(intent)
      }
    },
  )
}
