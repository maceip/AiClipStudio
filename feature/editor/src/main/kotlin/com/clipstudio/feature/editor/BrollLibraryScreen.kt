package com.clipstudio.feature.editor

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.StudioDanger
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.media.camera.CameraCaptureSession
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.ClipProject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class BrollLibraryUiState(
  val clip: ClipProject? = null,
  val assets: List<BrollAsset> = emptyList(),
  val cameraActive: Boolean = false,
  val isCapturingVideo: Boolean = false,
  val statusMessage: String? = null,
)

@HiltViewModel
class BrollLibraryViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
) : ViewModel() {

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
      }
    }
  }

  fun toggleOverlay(overlayId: String) {
    val clipId = _uiState.value.clip?.id ?: return
    viewModelScope.launch {
      clipRepository.toggleOverlay(clipId, overlayId)
    }
  }

  fun setCameraActive(active: Boolean) {
    _uiState.update { it.copy(cameraActive = active, isCapturingVideo = false) }
  }

  fun setCapturingVideo(capturing: Boolean) {
    _uiState.update { it.copy(isCapturingVideo = capturing) }
  }

  fun attachPickedMedia(uri: Uri) {
    val clipId = _uiState.value.clip?.id ?: return
    viewModelScope.launch {
      val id = "media_${UUID.randomUUID().toString().take(8)}"
      val asset = BrollAsset(
        id = id,
        title = "Imported Media Clip",
        kind = BrollKind.MEDIA_PICKER,
        durationMs = 10_000L,
        mediaUri = uri.toString(),
        subtitle = "Selected via Android Photo Picker",
      )
      clipRepository.addBrollAsset(asset)
      clipRepository.attachSourceVideo(clipId, uri.toString())
      _uiState.update { it.copy(statusMessage = "Attached picked media to timeline video track") }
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
      )
      clipRepository.addBrollAsset(asset)
      clipRepository.attachSourceVideo(clipId, uriStr)
      _uiState.update {
        it.copy(
          cameraActive = false,
          isCapturingVideo = false,
          statusMessage = "CameraX clip attached to timeline",
        )
      }
    }
  }

  fun reportError(message: String) {
    _uiState.update { it.copy(statusMessage = message, isCapturingVideo = false) }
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
    if (granted) viewModel.setCameraActive(true)
  }

  // Zero-permission Android Photo Picker per Google Play policy
  val photoPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) {
      viewModel.attachPickedMedia(uri)
    }
  }

  LaunchedEffect(clipId) {
    viewModel.bind(clipId)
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

      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
        ) {
          ExpressivePrimaryButton(
            text = if (uiState.cameraActive) "Close Camera" else "CameraX Capture",
            icon = Icons.Outlined.Videocam,
            onClick = {
              if (uiState.cameraActive) {
                cameraSession.unbind()
                viewModel.setCameraActive(false)
              } else if (hasCameraPermission) {
                viewModel.setCameraActive(true)
              } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
              }
            },
            modifier = Modifier
              .weight(1f)
              .testTag("broll_camerax_button"),
          )
          ExpressiveOutlinedPillButton(
            text = "Pick Media",
            icon = Icons.Outlined.PhotoLibrary,
            onClick = {
              photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
              )
            },
            modifier = Modifier
              .weight(1f)
              .testTag("broll_photo_picker_button"),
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
                AndroidView(
                  factory = { ctx ->
                    PreviewView(ctx).also { previewView ->
                      cameraSession.bindToLifecycle(
                        lifecycleOwner = lifecycleOwner,
                        previewView = previewView,
                        onError = { viewModel.reportError(it) },
                      )
                    }
                  },
                  modifier = Modifier.fillMaxSize(),
                )
              }
              ExpressivePrimaryButton(
                text = if (uiState.isCapturingVideo) "Stop & Attach B-Roll" else "Record B-Roll Video",
                icon = if (uiState.isCapturingVideo) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                onClick = {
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
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
      }

      uiState.statusMessage?.let { message ->
        item {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(StudioSpacing.sm),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
              Text(text = message, style = MaterialTheme.typography.bodySmall)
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
          (asset.mediaUri != null && uiState.clip?.sourceVideoUri == asset.mediaUri)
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
              onCheckedChange = { viewModel.toggleOverlay(asset.id) },
            )
          }
        }
      }
    }
  }
}
