package com.clipstudio.feature.editor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.studioDangerAccent
import com.clipstudio.core.designsystem.theme.studioSuccessAccent
import com.clipstudio.core.media.camera.CameraCaptureSession
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.OperationAction
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class BrollLibraryUiState(
  val clip: ClipProject? = null,
  val assets: List<BrollAsset> = emptyList(),
  val cameraActive: Boolean = false,
  val isCapturingVideo: Boolean = false,
  val statusMessage: String? = null,
  val isError: Boolean = false,
  /**
   * The recovery of entry 089 for the B-roll camera.
   *
   * The camera permission is rechecked when the screen comes back and the camera is restored
   * idle: nothing ever starts capturing on its own.
   */
  val permissionRecovery: PermissionRecoveryUiState = PermissionRecoveryUiState(
    session = PermissionRecoverySession(kind = RecoveryMediaKind.BROLL_VIDEO),
  ),
  /**
   * The recovery of entry 091: the source of the clip went missing.
   *
   * The clip keeps its voice and its sentences, and a replacement may be connected in place.
   */
  val missingSource: MissingSourceUiState = MissingSourceUiState(),
)

@HiltViewModel
class BrollLibraryViewModel : ViewModel {
  private val clipRepository: ClipRepository
  private val appContext: Context?

  @Inject
  constructor(
    clipRepository: ClipRepository,
    @ApplicationContext appContext: Context,
  ) : super() {
    this.clipRepository = clipRepository
    this.appContext = appContext
  }

  constructor(clipRepository: ClipRepository) : super() {
    this.clipRepository = clipRepository
    this.appContext = null
  }

  private val _uiState = MutableStateFlow(BrollLibraryUiState())
  val uiState: StateFlow<BrollLibraryUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null

  fun bind(clipId: String) {
    if (boundClipId == clipId) return
    boundClipId = clipId
    viewModelScope.launch {
      combine(
        clipRepository.observeClip(clipId),
        clipRepository.observeBrollAssets(),
      ) { clip, assets -> Pair(clip, assets) }.collect { (clip, assets) ->
        _uiState.update { it.copy(clip = clip, assets = assets) }
        val current = clip ?: return@collect
        val detected = detectMissingSource(current)
        // The missing-media state is only set from real data. A detection never clears a state
        // the person is in the middle of repairing.
        _uiState.update { state ->
          if (detected.missingUri == state.missingSource.session.missingUri) return@update state
          state.copy(missingSource = state.missingSource.copy(session = detected))
        }
      }
    }
  }

  /**
   * Finds out whether the source of the clip is really gone.
   *
   * A source URI that no longer resolves to a file is a missing source. The clip keeps its voice
   * and its sentences, and the person may reconnect a replacement in place.
   */
  private suspend fun detectMissingSource(clip: ClipProject): MissingSourceSession {
    val uri = clip.sourceVideoUri?.takeIf { it.isNotBlank() } ?: return MissingSourceSession()
    val exists = withContext(Dispatchers.IO) { mediaExists(uri) }
    if (exists) return MissingSourceSession()
    return MissingSourceSession(
      stage = MissingSourceStage.MISSING,
      missingUri = uri,
      sourceTrim = SourceTrim(clip.trimRange.startMs, clip.trimRange.endMs),
    )
  }

  /**
   * True when the URI still resolves to something on disk.
   *
   * A content URI is never reported as missing: the app has no business guessing that a provider
   * dropped it.
   */
  private fun mediaExists(uri: String): Boolean {
    val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return true
    if (!parsed.scheme.equals("file", ignoreCase = true)) return true
    val path = parsed.path ?: return true
    return File(path).exists()
  }

  // ---- entry 089: recover from a denial --------------------------------------------------------

  /**
   * Android answered the camera request.
   *
   * A granted permission does not start the camera: the work starts on a new tap only.
   */
  fun onPermissionResult(granted: Boolean, canAskAgain: Boolean) {
    updatePermissionRecovery { it.onPermissionResult(granted, canAskAgain) }
  }

  /**
   * The screen came back and the permission was checked again.
   *
   * The camera is restored idle, so nothing starts without a new tap.
   */
  fun onPermissionRechecked(granted: Boolean, canAskAgain: Boolean) {
    updatePermissionRecovery { it.recheckOnResume(granted, canAskAgain) }
  }

  /** Applies one transition to the permission recovery session. */
  fun updatePermissionRecovery(transform: (PermissionRecoverySession) -> PermissionRecoverySession) {
    _uiState.update { current ->
      current.copy(
        permissionRecovery = current.permissionRecovery.copy(
          session = transform(current.permissionRecovery.session),
        ),
      )
    }
  }

  // ---- entry 091: reconnect the source ---------------------------------------------------------

  /** Applies one transition to the missing source session. */
  fun updateMissingSource(transform: (MissingSourceSession) -> MissingSourceSession) {
    _uiState.update { current ->
      current.copy(
        missingSource = current.missingSource.copy(
          session = transform(current.missingSource.session),
        ),
      )
    }
  }

  fun toggleOverlay(overlayId: String) {
    val asset = _uiState.value.assets.firstOrNull { it.id == overlayId }
    if (asset != null) {
      toggleAsset(asset)
      return
    }
    val clipId = _uiState.value.clip?.id ?: return
    viewModelScope.launch {
      withContext(NonCancellable) {
        clipRepository.toggleOverlay(clipId, overlayId)
      }
    }
  }

  fun toggleAsset(asset: BrollAsset) {
    val clipId = _uiState.value.clip?.id ?: return
    viewModelScope.launch {
      if (!asset.kind.isMediaCapture) {
        withContext(NonCancellable) {
          clipRepository.toggleOverlay(clipId, asset.id)
        }
        return@launch
      }

      val currentClip = clipRepository.getClip(clipId) ?: return@launch
      val mediaCaptureIds = _uiState.value.assets
        .filter { it.kind.isMediaCapture }
        .map { it.id }
        .toSet()
      val isAttached = asset.id in currentClip.attachedOverlayIds ||
        (!asset.mediaUri.isNullOrBlank() && currentClip.sourceVideoUri == asset.mediaUri)

      val updatedClip = if (isAttached) {
        val nextSourceUri = if (currentClip.sourceVideoUri == asset.mediaUri) null else currentClip.sourceVideoUri
        val hasVoice = !currentClip.voiceoverPath.isNullOrBlank() ||
          currentClip.beats.any { !it.voiceoverPath.isNullOrBlank() }
        val nextStatus = when {
          currentClip.status == ClipStatus.RENDERED -> ClipStatus.RENDERED
          nextSourceUri != null -> ClipStatus.READY
          hasVoice -> ClipStatus.VOICED
          else -> ClipStatus.SCRIPTED
        }
        currentClip.copy(
          sourceVideoUri = nextSourceUri,
          attachedOverlayIds = currentClip.attachedOverlayIds - asset.id,
          status = nextStatus,
        )
      } else {
        val preservedOverlays = currentClip.attachedOverlayIds.filterNot { it in mediaCaptureIds }
        val nextSourceUri = asset.mediaUri ?: currentClip.sourceVideoUri
        val nextStatus = when {
          currentClip.status == ClipStatus.RENDERED -> ClipStatus.RENDERED
          nextSourceUri != null -> ClipStatus.READY
          else -> currentClip.status
        }
        currentClip.copy(
          sourceVideoUri = nextSourceUri,
          attachedOverlayIds = preservedOverlays + asset.id,
          status = nextStatus,
        )
      }

      withContext(NonCancellable) {
        clipRepository.saveClip(updatedClip)
      }
      _uiState.update {
        it.copy(
          statusMessage = if (isAttached) "Detached ${asset.title} from timeline" else "Attached ${asset.title} to timeline",
          isError = false,
        )
      }
    }
  }

  fun setCameraActive(active: Boolean) {
    _uiState.update { it.copy(cameraActive = active, isCapturingVideo = false) }
  }

  fun setCapturingVideo(capturing: Boolean) {
    _uiState.update { it.copy(isCapturingVideo = capturing) }
  }

  fun attachPickedMedia(uri: Uri, mimeType: String? = null) {
    val clipId = _uiState.value.clip?.id ?: return
    viewModelScope.launch {
      val id = "media_${UUID.randomUUID().toString().take(8)}"
      val rawUriStr = uri.toString()
      val isImage = mimeType?.startsWith("image/", ignoreCase = true) == true ||
        rawUriStr.lowercase().let {
          it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") || it.endsWith(".webp") || it.endsWith(".heic")
        }
      val persistedUriStr = if (uri.scheme.equals("content", ignoreCase = true) && appContext != null) {
        val ext = mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
          ?.takeIf { it.isNotBlank() }
          ?: if (isImage) "jpg" else "mp4"
        val copied = withContext(Dispatchers.IO) {
          runCatching {
            val destDir = File(appContext.filesDir, "broll").apply { mkdirs() }
            val destFile = File(destDir, "${id}.$ext")
            appContext.contentResolver.openInputStream(uri)?.use { input ->
              destFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Unable to open selected media")
            destFile
          }
        }
        val file = copied.getOrElse { err ->
          reportError(err.message ?: "Failed to copy selected media into Clip Studio storage.")
          return@launch
        }
        Uri.fromFile(file).toString()
      } else {
        rawUriStr
      }
      val asset = BrollAsset(
        id = id,
        title = if (isImage) "Imported Photo Plate" else "Imported Media Clip",
        kind = BrollKind.MEDIA_PICKER,
        durationMs = if (isImage) 5_000L else 10_000L,
        mediaUri = persistedUriStr,
        subtitle = "Selected via Android Photo Picker",
        mimeType = mimeType,
      )
      withContext(NonCancellable) {
        clipRepository.addBrollAsset(asset)
        val currentClip = clipRepository.getClip(clipId)
        if (currentClip != null) {
          val mediaIds = _uiState.value.assets.filter { it.kind.isMediaCapture }.map { it.id }.toSet()
          val nextOverlays = currentClip.attachedOverlayIds.filterNot { it in mediaIds } + asset.id
          clipRepository.saveClip(
            currentClip.copy(
              sourceVideoUri = persistedUriStr,
              attachedOverlayIds = nextOverlays,
              status = if (currentClip.status == ClipStatus.RENDERED) ClipStatus.RENDERED else ClipStatus.READY,
            ),
          )
        } else {
          clipRepository.attachSourceVideo(clipId, persistedUriStr)
        }
      }
      _uiState.update {
        it.copy(
          statusMessage = "Attached picked media to timeline video track",
          isError = false,
        )
      }
    }
  }

  fun attachCapturedFile(file: File) {
    val clipId = _uiState.value.clip?.id ?: return
    viewModelScope.launch {
      val id = "cam_${UUID.randomUUID().toString().take(8)}"
      val uriStr = Uri.fromFile(file).toString()
      val asset = BrollAsset(
        id = id,
        title = "CameraX Capture (${file.name.takeLast(10)})",
        kind = BrollKind.CAMERA_CAPTURE,
        durationMs = 10_000L,
        mediaUri = uriStr,
        subtitle = "Captured live on device",
        mimeType = "video/mp4",
      )
      withContext(NonCancellable) {
        clipRepository.addBrollAsset(asset)
        val currentClip = clipRepository.getClip(clipId)
        if (currentClip != null) {
          val mediaIds = _uiState.value.assets.filter { it.kind.isMediaCapture }.map { it.id }.toSet()
          val nextOverlays = currentClip.attachedOverlayIds.filterNot { it in mediaIds } + asset.id
          clipRepository.saveClip(
            currentClip.copy(
              sourceVideoUri = uriStr,
              attachedOverlayIds = nextOverlays,
              status = if (currentClip.status == ClipStatus.RENDERED) ClipStatus.RENDERED else ClipStatus.READY,
            ),
          )
        } else {
          clipRepository.attachSourceVideo(clipId, uriStr)
        }
      }
      _uiState.update {
        it.copy(
          cameraActive = false,
          isCapturingVideo = false,
          statusMessage = "CameraX clip attached to timeline",
          isError = false,
        )
      }
    }
  }

  fun reportError(message: String) {
    _uiState.update {
      it.copy(
        cameraActive = false,
        isCapturingVideo = false,
        statusMessage = message,
        isError = true,
      )
    }
  }

  fun clearStatusMessage() {
    _uiState.update { it.copy(statusMessage = null, isError = false) }
  }
}

@Composable
fun BrollLibraryScreen(
  clipId: String,
  onBack: () -> Unit,
  viewModel: BrollLibraryViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  val cameraSession = remember(context) { CameraCaptureSession(context) }
  DisposableEffect(cameraSession) {
    onDispose { cameraSession.unbind() }
  }

  BackHandler(enabled = uiState.cameraActive) {
    cameraSession.unbind()
    viewModel.setCameraActive(false)
  }

  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  val cameraPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasCameraPermission = granted
    // The permission is a precondition, not a trigger. The camera stays closed and waits for a
    // new tap, so a granted permission never opens the camera on its own.
    viewModel.onPermissionResult(
      granted = granted,
      canAskAgain = context.canAskForPermissionAgain(Manifest.permission.CAMERA),
    )
  }

  // The permission is rechecked when the screen comes back, and the camera is restored idle.
  DisposableEffect(lifecycleOwner, context) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        val granted = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        hasCameraPermission = granted
        viewModel.onPermissionRechecked(
          granted = granted,
          canAskAgain = context.canAskForPermissionAgain(Manifest.permission.CAMERA),
        )
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  // Zero-permission Android Photo Picker per Google Play policy
  val photoPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) {
      val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
      // A replacement of a missing source is previewed before it changes anything.
      val recovering = uiState.missingSource.session.stage == MissingSourceStage.PICKING_REPLACEMENT
      if (recovering) {
        viewModel.updateMissingSource { it.replacementChosen(uri.toString()) }
      } else {
        viewModel.attachPickedMedia(uri, mimeType)
      }
    } else if (uiState.missingSource.session.stage == MissingSourceStage.PICKING_REPLACEMENT) {
      viewModel.updateMissingSource { it.copy(stage = MissingSourceStage.MISSING) }
    }
  }

  LaunchedEffect(clipId) {
    viewModel.bind(clipId)
  }

  BrollLibraryScreenContent(
    uiState = uiState,
    onBack = onBack,
    onToggleCamera = {
      if (uiState.cameraActive) {
        cameraSession.unbind()
        viewModel.setCameraActive(false)
      } else if (hasCameraPermission) {
        viewModel.setCameraActive(true)
      } else {
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
      }
    },
    onPickMedia = {
      photoPickerLauncher.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
      )
    },
    onToggleCapture = {
      if (uiState.isCapturingVideo) {
        cameraSession.stopVideoCapture()
        viewModel.setCapturingVideo(false)
      } else {
        val hasAudio = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.setCapturingVideo(true)
        cameraSession.startVideoCapture(
          clipId = clipId,
          withAudio = hasAudio,
        ) { result ->
          result
            .onSuccess { viewModel.attachCapturedFile(it) }
            .onFailure { viewModel.reportError(it.message ?: "Capture failed") }
        }
      }
    },
    onClearStatus = viewModel::clearStatusMessage,
    onToggleAsset = viewModel::toggleAsset,
    onPermissionRecoveryIntent = { intent ->
      when (intent) {
        PermissionRecoveryIntent.RequestPermission ->
          cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        PermissionRecoveryIntent.OpenSystemSettings ->
          openStudioAppSettings(context)
        PermissionRecoveryIntent.ChooseFile ->
          photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
          )
        PermissionRecoveryIntent.Cancel ->
          viewModel.updatePermissionRecovery { it.cancel() }
        PermissionRecoveryIntent.TapToResume ->
          viewModel.updatePermissionRecovery { it.tapToResume() }
        is PermissionRecoveryIntent.Operation -> when (intent.action) {
          OperationAction.CANCEL ->
            viewModel.updatePermissionRecovery { it.importCancelled() }
          OperationAction.RETRY ->
            photoPickerLauncher.launch(
              PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
            )
          else -> Unit
        }
      }
    },
    onMissingSourceIntent = { intent ->
      when (intent) {
        MissingSourceIntent.ChooseReplacement -> {
          viewModel.updateMissingSource { it.startPicking() }
          photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
          )
        }
        MissingSourceIntent.AcceptReplacement -> {
          // The replacement is applied only after it was previewed.
          val replacement = uiState.missingSource.session.replacementUri
          if (replacement != null) {
            runCatching { Uri.parse(replacement) }.getOrNull()?.let { picked ->
              viewModel.attachPickedMedia(picked)
            }
          }
          viewModel.updateMissingSource { it.acceptPreview() }
        }
        MissingSourceIntent.KeepEditing ->
          viewModel.updateMissingSource { it.keepEditing() }
        MissingSourceIntent.RemoveSource ->
          viewModel.updateMissingSource { it.removeSource() }
      }
    },
    cameraPreviewContent = {
      var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
      DisposableEffect(uiState.cameraActive, previewViewRef, lifecycleOwner) {
        val pv = previewViewRef
        if (uiState.cameraActive && pv != null) {
          cameraSession.bindToLifecycle(
            lifecycleOwner = lifecycleOwner,
            previewView = pv,
            onError = { viewModel.reportError(it) },
          )
        }
        onDispose {
          cameraSession.unbind()
        }
      }
      AndroidView(
        factory = { ctx -> PreviewView(ctx).also { previewViewRef = it } },
        update = { pv -> if (previewViewRef !== pv) previewViewRef = pv },
        modifier = Modifier.fillMaxSize(),
      )
    },
  )
}

@Composable
fun BrollLibraryScreenContent(
  uiState: BrollLibraryUiState,
  onBack: () -> Unit,
  onToggleCamera: () -> Unit = {},
  onPickMedia: () -> Unit = {},
  onToggleCapture: () -> Unit = {},
  onClearStatus: () -> Unit = {},
  onToggleAsset: (BrollAsset) -> Unit = {},
  showReturnToTimelineCta: Boolean = false,
  cameraPreviewContent: (@Composable () -> Unit)? = null,
  /** The recovery of entry 089 for the camera. */
  onPermissionRecoveryIntent: (PermissionRecoveryIntent) -> Unit = {},
  /** The recovery of entry 091 for the missing source. */
  onMissingSourceIntent: (MissingSourceIntent) -> Unit = {},
) {
  val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = StudioSpacing.md,
        end = StudioSpacing.md,
        top = StudioSpacing.xs,
        bottom = navBarBottom + 28.dp,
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
        ) {
          IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close B-roll library")
          }
          Column(modifier = Modifier.weight(1f)) {
            Text("B-Roll & Overlays", style = MaterialTheme.typography.titleLarge)
            Text(
              text = "Record or pick a video for this clip",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // Entry 089: the camera permission was declined. The person may change it in Android
      // settings or choose a video instead.
      if (uiState.permissionRecovery.session.visible) {
        item {
          PermissionRecoveryScreenContent(
            uiState = uiState.permissionRecovery,
            onIntent = onPermissionRecoveryIntent,
          )
        }
      }

      // Entry 091: the source of the clip went missing and may be reconnected in place.
      if (uiState.missingSource.session.missingMediaVisible) {
        item {
          MissingSourceScreenContent(
            uiState = uiState.missingSource,
            onIntent = onMissingSourceIntent,
          )
        }
      }

      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        ) {
          StudioPrimaryAction(
            label = if (uiState.cameraActive) "Close Camera" else "CameraX Capture",
            onClick = onToggleCamera,
            modifier = Modifier.weight(1f),
            testTag = "broll_camerax_button",
          )
          StudioTextAction(
            label = "Pick Media",
            onClick = onPickMedia,
            modifier = Modifier.weight(1f),
            testTag = "broll_photo_picker_button",
          )
        }
      }

      item {
        AnimatedVisibility(visible = uiState.cameraActive) {
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier.padding(StudioSpacing.sm),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(240.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(Color.Black),
              ) {
                cameraPreviewContent?.invoke()
              }
              StudioPrimaryAction(
                label = if (uiState.isCapturingVideo) "Stop & Attach B-Roll" else "Record B-Roll Video",
                onClick = onToggleCapture,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
      }

      // A message is plain text with an icon. There is no callout box around it.
      uiState.statusMessage?.let { message ->
        item {
          val isErr = uiState.isError
          val textColor = if (isErr) studioDangerAccent() else studioSuccessAccent()
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = StudioSpacing.sm, vertical = StudioSpacing.xs)
              .testTag(if (isErr) "broll_error_banner" else "broll_status_banner"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          ) {
            Icon(
              imageVector = if (isErr) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
              contentDescription = if (isErr) "Error" else "Success",
              tint = textColor,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = message,
              style = MaterialTheme.typography.bodySmall,
              color = textColor,
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = onClearStatus,
              modifier = Modifier.size(48.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Dismiss",
                tint = textColor,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }

      // Only the creator's own media is listed: the old overlay catalogue had switches that
      // changed nothing in the exported video.
      val ownMedia = uiState.assets.filter { it.mediaUri != null }
      if (ownMedia.isNotEmpty()) {
        item {
          Text("Your media", style = MaterialTheme.typography.titleMedium)
        }
      }

      items(ownMedia, key = { it.id }) { asset ->
        val attached = uiState.clip?.attachedOverlayIds?.contains(asset.id) == true ||
          (!asset.mediaUri.isNullOrBlank() && uiState.clip?.sourceVideoUri == asset.mediaUri)
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Box(
              modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(asset.accentColorHex).copy(alpha = 0.22f)),
              contentAlignment = Alignment.Center,
            ) {
              Box(
                modifier = Modifier
                  .size(14.dp)
                  .clip(RoundedCornerShape(4.dp))
                  .background(if (asset.kind == BrollKind.CAMERA_CAPTURE) StudioDanger else Color(asset.accentColorHex)),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(text = asset.title, style = MaterialTheme.typography.titleSmall)
              Text(
                text = "${asset.kind.label} · ${asset.subtitle}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = attached,
              onCheckedChange = { onToggleAsset(asset) },
            )
          }
        }
      }

      if (showReturnToTimelineCta && ownMedia.isNotEmpty()) {
        item {
          StudioPrimaryAction(
            label = "Done · Return to Timeline",
            onClick = onBack,
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = StudioSpacing.xs),
            testTag = "broll_done_return_timeline",
          )
        }
      }
    }
  }
}
