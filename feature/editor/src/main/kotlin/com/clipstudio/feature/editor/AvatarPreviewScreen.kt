package com.clipstudio.feature.editor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabBar
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.avatar.AvatarMedia3EffectFactory
import com.clipstudio.core.media.camera.CameraCaptureSession
import com.clipstudio.core.ml.avatar.AvatarLipSyncPipeline
import com.clipstudio.core.ml.avatar.DittoAvatarHarness
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadFrameFormat
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadRenderer
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadStage
import com.clipstudio.core.ml.avatar.PortraitCropResult
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.AvatarFrameState
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.VideoAvatarHarnessState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class AvatarPreviewUiState(
  val clip: ClipProject? = null,
  val frame: AvatarFrameState = AvatarFrameState(),
  val selectedAccelerator: AvatarAccelerator = AvatarAccelerator.GPU,
  val isRunningPipeline: Boolean = false,
  val isLoadingModel: Boolean = false,
  val portraitVideoUri: String? = null,
  val mouthPatchBitmap: Bitmap? = null,
  val activeWordIndex: Int = 0,
  val scriptWords: List<String> = emptyList(),
  val statusMessage: String? = null,
  val dittoState: VideoAvatarHarnessState = VideoAvatarHarnessState(),
  val dittoBundleStatus: BundleDiskStatus? = null,
  val activePhase: ActivePipelinePhase = ActivePipelinePhase.IDLE,
  val selectedPhotoUri: String? = null,
  val isCameraActive: Boolean = false,
  val isCapturingSelfie: Boolean = false,
  val enrolledCropBitmap: Bitmap? = null,
  val enrolledProfile: AvatarEnrollmentProfile? = null,
  val lastCropFaceDetected: Boolean? = null,
  val dittoDrivenBitmap: Bitmap? = null,
  val isDrivingDitto: Boolean = false,
  val selectedBeatId: String? = null,
  val dittoStatusMessage: String? = null,
  /**
   * The recovery of entry 089 for the avatar.
   *
   * The camera permission is rechecked when the screen comes back and the camera is restored
   * idle: nothing ever starts capturing on its own.
   */
  val permissionRecovery: PermissionRecoveryUiState = PermissionRecoveryUiState(
    session = PermissionRecoverySession(kind = RecoveryMediaKind.AVATAR_PHOTO),
  ),
  /**
   * The recovery of entry 090: no clear face was found.
   *
   * The previous enrollment stays usable and is never cleared by a failed enrollment.
   */
  val faceRecovery: FaceRecoveryUiState = FaceRecoveryUiState(),
)

@HiltViewModel
class AvatarPreviewViewModel @Inject constructor(
  @ApplicationContext private val appContext: Context,
  private val clipRepository: ClipRepository,
  private val creatorCloneStore: CreatorCloneStore,
  private val avatarPipeline: AvatarLipSyncPipeline,
  private val ttsEngine: OnDeviceTtsEngine,
  private val dittoHarness: DittoAvatarHarness,
  private val harnessRegistry: ModelHarnessRegistry,
  private val memoryOrchestrator: MemoryBudgetOrchestrator,
) : ViewModel() {

  private val _uiState = MutableStateFlow(AvatarPreviewUiState())
  val uiState: StateFlow<AvatarPreviewUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null
  private var cloneObserveJob: Job? = null
  private var inferenceLoopJob: Job? = null
  private var dittoDriveJob: Job? = null
  private var beatAudioPlayer: MediaPlayer? = null
  private var exoPlayer: ExoPlayer? = null

  @OptIn(UnstableApi::class)
  fun getOrCreatePortraitPlayer(): ExoPlayer {
    exoPlayer?.let { return it }
    return ExoPlayer.Builder(appContext).build().also { player ->
      exoPlayer = player
      player.repeatMode = Player.REPEAT_MODE_ONE
      player.volume = 0f
      player.setVideoEffects(
        AvatarMedia3EffectFactory.createPreviewEffects {
          avatarPipeline.latestMouthRegionBitmap()
        },
      )
      _uiState.value.portraitVideoUri?.let { uriStr ->
        player.setMediaItem(MediaItem.fromUri(Uri.parse(uriStr)))
        player.prepare()
      }
    }
  }

  fun bind(clipId: String) {
    if (boundClipId == clipId) return
    boundClipId = clipId
    refreshDittoSubgraphs()
    hydratePersistedEnrollment(clipId)
    cloneObserveJob?.cancel()
    cloneObserveJob = viewModelScope.launch {
      creatorCloneStore.profile.collect {
        hydratePersistedEnrollment(clipId, forceRefresh = true)
      }
    }
    viewModelScope.launch {
      combine(
        clipRepository.observeClip(clipId),
        avatarPipeline.frameState,
        avatarPipeline.selectedAccelerator,
        dittoHarness.state,
        memoryOrchestrator.phase,
      ) { clip, frame, accel, ditto, phase ->
        BoundSnapshot(clip, frame, accel, ditto, phase)
      }.collect { snapshot ->
        val clip = snapshot.clip
        val videoUri = clip?.sourceVideoUri ?: _uiState.value.portraitVideoUri
        _uiState.update { current ->
          val nextSelectedBeatId = current.selectedBeatId?.takeIf { id ->
            clip?.beats?.any { it.id == id } == true
          } ?: clip?.beats?.firstOrNull { !it.voiceoverPath.isNullOrBlank() }?.id
            ?: clip?.beats?.firstOrNull()?.id
          val activeBeat = clip?.beats?.firstOrNull { it.id == nextSelectedBeatId }
            ?: clip?.beats?.firstOrNull()
          val words = (activeBeat?.narration ?: clip?.beats?.joinToString(" ") { it.narration })
            ?.split(Regex("\\s+"))
            ?.filter { it.isNotBlank() }
            .orEmpty()
          current.copy(
            clip = clip,
            frame = snapshot.frame,
            selectedAccelerator = snapshot.accel,
            portraitVideoUri = videoUri,
            mouthPatchBitmap = avatarPipeline.latestMouthRegionBitmap(),
            scriptWords = words,
            dittoState = snapshot.ditto,
            activePhase = snapshot.phase,
            selectedBeatId = nextSelectedBeatId,
          )
        }
      }
    }
  }

  private fun hydratePersistedEnrollment(clipId: String, forceRefresh: Boolean = false) {
    viewModelScope.launch {
      val (profile, bitmap) = withContext(Dispatchers.IO) {
        val resolvedProfile = creatorCloneStore.resolveEffectiveAvatarProfile(clipId)
        val portraitFile = creatorCloneStore.resolveEffectiveAvatarPortraitFile(clipId)
        val decodedBmp = portraitFile?.let { file ->
          runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }
        resolvedProfile to decodedBmp
      }
      if (forceRefresh || profile != null || bitmap != null) {
        _uiState.update { current ->
          current.copy(
            enrolledProfile = if (forceRefresh) profile else (current.enrolledProfile ?: profile),
            enrolledCropBitmap = if (forceRefresh) bitmap else (current.enrolledCropBitmap ?: bitmap),
            lastCropFaceDetected = when {
              forceRefresh -> if (bitmap != null) true else null
              bitmap != null && current.lastCropFaceDetected == null -> true
              else -> current.lastCropFaceDetected
            },
          )
        }
      }
    }
  }

  fun refreshDittoSubgraphs() {
    viewModelScope.launch {
      val statuses = dittoHarness.inspectSubgraphs()
      val bundleStatus = withContext(Dispatchers.IO) {
        harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_DITTO_LITERT)
      }
      _uiState.update { current ->
        current.copy(
          dittoState = current.dittoState.copy(subgraphs = statuses),
          dittoBundleStatus = bundleStatus,
        )
      }
    }
  }

  fun setCameraActive(active: Boolean) {
    _uiState.update { it.copy(isCameraActive = active, isCapturingSelfie = false) }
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

  // ---- entry 090: keep the saved face ----------------------------------------------------------

  /** Applies one transition to the face recovery session. */
  fun updateFaceRecovery(transform: (FaceRecoverySession) -> FaceRecoverySession) {
    _uiState.update { current ->
      current.copy(
        faceRecovery = current.faceRecovery.copy(
          session = transform(current.faceRecovery.session),
        ),
      )
    }
  }

  fun setCapturingSelfie(capturing: Boolean) {
    _uiState.update { it.copy(isCapturingSelfie = capturing) }
  }

  fun onSelfieCaptured(file: File) {
    _uiState.update { it.copy(isCameraActive = false, isCapturingSelfie = false) }
    attachPortraitPhoto(Uri.fromFile(file))
  }

  fun reportCameraError(message: String) {
    _uiState.update { it.copy(isCameraActive = false, isCapturingSelfie = false, dittoStatusMessage = message) }
  }

  fun selectStyle(style: AvatarStyle) {
    val clipId = _uiState.value.clip?.id ?: return
    viewModelScope.launch {
      clipRepository.updateAvatarStyle(clipId, style)
    }
  }

  fun selectAccelerator(accelerator: AvatarAccelerator) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingModel = true, dittoStatusMessage = "Accelerator set to ${accelerator.label}") }
      avatarPipeline.setAccelerator(accelerator)
        .onSuccess {
          _uiState.update { it.copy(isLoadingModel = false) }
        }
        .onFailure {
          _uiState.update { it.copy(isLoadingModel = false) }
        }
    }
  }

  fun importLiteRtAvatarModel(uri: Uri) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingModel = true, statusMessage = "Compiling LiteRT .tflite model…") }
      avatarPipeline.importAndLoadAvatarModel(uri, _uiState.value.selectedAccelerator)
        .onSuccess { name ->
          _uiState.update {
            it.copy(
              isLoadingModel = false,
              statusMessage = "Loaded LiteRT CompiledModel: $name (${_uiState.value.selectedAccelerator.label})",
            )
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isLoadingModel = false,
              statusMessage = "LiteRT load failed: ${err.message}",
            )
          }
        }
    }
  }

  fun attachPortraitVideo(uri: Uri) {
    viewModelScope.launch {
      val persistedUri = if (uri.scheme.equals("content", ignoreCase = true)) {
        val copied = withContext(Dispatchers.IO) {
          runCatching {
            val destDir = File(appContext.filesDir, "broll").apply { mkdirs() }
            val destFile = File(destDir, "portrait_${UUID.randomUUID().toString().take(8)}.mp4")
            appContext.contentResolver.openInputStream(uri)?.use { input ->
              destFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Unable to open portrait video")
            Uri.fromFile(destFile)
          }
        }
        copied.getOrElse { err ->
          _uiState.update { it.copy(statusMessage = err.message ?: "Failed to copy portrait video") }
          return@launch
        }
      } else {
        uri
      }
      val uriStr = persistedUri.toString()
      _uiState.update { it.copy(portraitVideoUri = uriStr, statusMessage = "Base portrait video bound to ExoPlayer") }
      val player = getOrCreatePortraitPlayer()
      player.setMediaItem(MediaItem.fromUri(persistedUri))
      player.prepare()
      player.play()
      val clipId = _uiState.value.clip?.id
      if (clipId != null) {
        clipRepository.attachSourceVideo(clipId, uriStr)
      }
    }
  }

  fun attachPortraitPhoto(uri: Uri) {
    val uriStr = uri.toString()
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          selectedPhotoUri = uriStr,
          dittoStatusMessage = "Cropping photo to 256×256 with FaceDetector…",
        )
      }
      val cropResult = runCatching {
        withContext(Dispatchers.IO) {
          PortraitCropper.decodeAndCropPortrait256(appContext, uri)
        }
      }
      cropResult.onSuccess { res ->
        if (!res.faceDetected) {
          // No clear face was found. The previous enrollment stays usable: the crop that found
          // no face never replaces the portrait that is already enrolled.
          _uiState.update { current ->
            current.copy(
              lastCropFaceDetected = false,
              faceRecovery = current.faceRecovery.copy(
                session = FaceRecoverySession(
                  reason = FaceFailureReason.NO_FACE_FOUND,
                  previousPortraitPath = current.enrolledProfile?.portraitPngPath
                    ?: current.enrolledProfile?.fRefPath,
                  requestedInClipContext = current.clip != null,
                  clipId = current.clip?.id,
                ),
              ),
              dittoStatusMessage = null,
            )
          }
          return@onSuccess
        }
        _uiState.update {
          it.copy(
            enrolledCropBitmap = res.bitmap256,
            lastCropFaceDetected = res.faceDetected,
            enrolledProfile = null,
            dittoDrivenBitmap = null,
            dittoStatusMessage = null,
          )
        }
        enrollPortrait256()
      }.onFailure { err ->
        _uiState.update {
          it.copy(dittoStatusMessage = "Photo crop failed: ${err.message ?: "unable to decode photo"}")
        }
      }
    }
  }

  fun enrollPortrait256() {
    viewModelScope.launch {
      val style = _uiState.value.clip?.avatarStyle ?: AvatarStyle.NEWSROOM_ANCHOR
      val photoUri = _uiState.value.selectedPhotoUri
      val videoUri = _uiState.value.portraitVideoUri
      val existingCrop = _uiState.value.enrolledCropBitmap
      val profileId = com.clipstudio.core.model.CreatorCloneProfile.DEFAULT_PROFILE_ID
      val accel = _uiState.value.selectedAccelerator

      _uiState.update {
        it.copy(dittoStatusMessage = "Preparing 256×256 portrait & extracting f_ref / m_ref…")
      }

      val (bitmapToEnroll, faceDetected) = if (existingCrop != null && photoUri == null) {
        existingCrop to (_uiState.value.lastCropFaceDetected ?: true)
      } else {
        val cropOutcome = runCatching {
          withContext(Dispatchers.IO) {
            cropPortraitForEnrollment(photoUri, videoUri, style)
          }
        }
        val cropResult = cropOutcome.getOrElse { err ->
          _uiState.update {
            it.copy(dittoStatusMessage = "Portrait crop failed: ${err.message ?: "unknown error"}")
          }
          return@launch
        }
        cropResult.bitmap256 to cropResult.faceDetected
      }

      _uiState.update {
        it.copy(
          enrolledCropBitmap = bitmapToEnroll,
          lastCropFaceDetected = faceDetected,
        )
      }

      val result = dittoHarness.enrollPortrait(
        croppedPortraitRgba256 = bitmapToEnroll,
        profileId = profileId,
        accelerator = accel,
      )
      refreshDittoSubgraphs()
      result.onSuccess { profile ->
        // Also persist as reusable creator avatar if none set yet
        val portraitPng = profile.portraitPngPath
          ?: File(File(profile.fRefPath).parentFile, "cropped_256.png").absolutePath
        creatorCloneStore.saveAvatarClone(
          profileId = com.clipstudio.core.model.CreatorCloneProfile.DEFAULT_PROFILE_ID,
          portraitPngPath = portraitPng,
          fRefPath = profile.fRefPath,
          mRefPath = profile.mRefPath,
          cRefPath = profile.cRefPath,
          faceDetected = faceDetected,
        )
        val modeLabel = if (faceDetected) "Face locked" else "Center-upper framed"
        _uiState.update {
          it.copy(
            enrolledProfile = profile,
            dittoStatusMessage = "Enrolled Video Clone ($modeLabel) — ready to drive from beat audio!",
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            dittoStatusMessage = err.message ?: "Ditto enrollment failed",
          )
        }
      }
    }
  }

  fun loadDittoRuntime() {
    viewModelScope.launch {
      val accel = _uiState.value.selectedAccelerator
      _uiState.update {
        it.copy(dittoStatusMessage = "Loading Ditto runtime subgraphs (${accel.label})…")
      }
      val res = dittoHarness.loadRuntimeSubgraphs(accel)
      refreshDittoSubgraphs()
      res.onSuccess {
        _uiState.update {
          it.copy(dittoStatusMessage = "Ditto runtime ready (HuBERT CPU + LMDM/Warp/Decoder ${accel.label}).")
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(dittoStatusMessage = err.message ?: "Failed loading Ditto runtime subgraphs")
        }
      }
    }
  }

  fun selectBeatForDitto(beatId: String) {
    _uiState.update { current ->
      val activeBeat = current.clip?.beats?.firstOrNull { it.id == beatId }
      val words = activeBeat?.narration
        ?.split(Regex("\\s+"))
        ?.filter { it.isNotBlank() }
        ?: current.scriptWords
      current.copy(
        selectedBeatId = beatId,
        scriptWords = words,
        activeWordIndex = 0,
      )
    }
  }

  fun driveFromBeatAudio() {
    if (_uiState.value.isDrivingDitto) {
      stopDittoDriving()
      return
    }
    val current = _uiState.value
        val profile = current.enrolledProfile
    if (profile == null) {
      _uiState.update { it.copy(dittoStatusMessage = "Take a selfie or pick a portrait photo first.") }
      return
    }
    val clip = current.clip
    val activeBeat = clip?.beats?.firstOrNull { it.id == current.selectedBeatId }
      ?: clip?.beats?.firstOrNull { !it.voiceoverPath.isNullOrBlank() }
    val wavPath = activeBeat?.voiceoverPath ?: clip?.voiceoverPath
    val wavFile = wavPath?.let(::File)?.takeIf { it.isFile && it.length() > 44L }
    if (wavFile == null) {
      _uiState.update {
        it.copy(
          dittoStatusMessage = "No voice audio for this beat yet — generate speech in Voice Booth first.",
        )
      }
      return
    }

    dittoDriveJob?.cancel()
    releaseBeatAudioPlayer()
    val profileDir = File(profile.fRefPath).parentFile
    if (profileDir == null || !profileDir.isDirectory) {
      _uiState.update { it.copy(dittoStatusMessage = "Enrolled portrait files are missing. Pick a photo again.") }
      return
    }
    val beatKey = activeBeat?.let { "beat_${it.orderIndex}" } ?: "clip"
    val previewOutDir = File(appContext.cacheDir, "talkinghead_preview/${clip?.id ?: "clip"}/$beatKey")
    val metaFile = File(previewOutDir, "render.meta")
    val expectedSignature = "${wavFile.absolutePath}:${wavFile.length()}:${wavFile.lastModified()}:${File(profileDir, "f_ref.bin").lastModified()}"

    _uiState.update {
      it.copy(
        isDrivingDitto = true,
        activeWordIndex = 0,
        dittoStatusMessage = "Preparing talking-head preview…",
      )
    }

    dittoDriveJob = viewModelScope.launch {
      try {
        val cachedFrames = withContext(Dispatchers.IO) {
          if (metaFile.isFile && runCatching { metaFile.readText() }.getOrNull() == expectedSignature) {
            previewOutDir.listFiles { f -> f.isFile && (f.name.endsWith(".jpg") || f.name.endsWith(".png")) }
              ?.sortedBy { it.name }
              ?.takeIf { it.size >= 5 }
          } else {
            null
          }
        }

        val frameFiles: List<File>
        val fps: Int
        if (cachedFrames != null) {
          frameFiles = cachedFrames
          fps = 25
        } else {
          // Evict co-resident LLM & Voice models cleanly via MemoryBudgetOrchestrator before running 25 fps Ditto
          dittoHarness.unloadRuntime()
          memoryOrchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
          val renderer = TalkingHeadRenderer(appContext, harnessRegistry)
          val rendered = try {
            renderer.render(
              profileDir = profileDir,
              speechWav = wavFile,
              outDir = previewOutDir,
              samplingSteps = 20,
              frameFormat = TalkingHeadFrameFormat.JPEG,
              onStage = { stage ->
                val label = when (stage) {
                  TalkingHeadStage.READING_AUDIO -> "Reading beat audio…"
                  TalkingHeadStage.LOADING_PORTRAIT -> "Loading portrait…"
                  TalkingHeadStage.LISTENING -> "Analyzing speech…"
                  TalkingHeadStage.PLANNING_MOTION -> "Planning lip motion…"
                  TalkingHeadStage.DRAWING_FRAMES -> "Rendering talking-head frames…"
                }
                _uiState.update { it.copy(dittoStatusMessage = label) }
              },
              onProgress = { done, total ->
                if (total > 0) {
                  val pct = (done * 100 / total).coerceIn(0, 100)
                  val liveBmp = if (done >= 1) {
                    val latestFile = File(previewOutDir, String.format(java.util.Locale.US, "%05d.jpg", done - 1))
                    runCatching { BitmapFactory.decodeFile(latestFile.absolutePath) }.getOrNull()
                  } else {
                    null
                  }
                  _uiState.update {
                    it.copy(
                      dittoDrivenBitmap = liveBmp ?: it.dittoDrivenBitmap,
                      dittoStatusMessage = "Rendering face · $pct% ($done/$total)",
                    )
                  }
                }
              },
            )
          } finally {
            withContext(NonCancellable) {
              memoryOrchestrator.finishPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
            }
          }.getOrElse { err ->
            if (err is CancellationException) throw err
            _uiState.update {
              it.copy(
                isDrivingDitto = false,
                dittoStatusMessage = err.message ?: "Talking-head render failed",
              )
            }
            return@launch
          }
          withContext(Dispatchers.IO) { runCatching { metaFile.writeText(expectedSignature) } }
          frameFiles = rendered.frameFiles
          fps = rendered.fps.coerceAtLeast(1)
        }

        if (frameFiles.isEmpty()) {
          _uiState.update {
            it.copy(isDrivingDitto = false, dittoStatusMessage = "Talking-head render produced zero frames.")
          }
          return@launch
        }

        val player = runCatching {
          MediaPlayer().apply {
            setDataSource(wavFile.absolutePath)
            prepare()
            start()
          }
        }.getOrNull()
        beatAudioPlayer = player

        val wordCount = _uiState.value.scriptWords.size.coerceAtLeast(1)
        val framePeriodMs = 1_000L / fps
        val playStartNs = System.nanoTime()
        var lastShownIdx = -1
        while (isActive && _uiState.value.isDrivingDitto) {
          val elapsedMs = if (player != null && runCatching { player.isPlaying }.getOrDefault(false)) {
            player.currentPosition.toLong()
          } else {
            (System.nanoTime() - playStartNs) / 1_000_000L
          }
          val idx = (elapsedMs * fps / 1_000L).toInt()
          if (idx >= frameFiles.size) break
          if (idx != lastShownIdx) {
            lastShownIdx = idx
            val bmp = withContext(Dispatchers.IO) {
              BitmapFactory.decodeFile(frameFiles[idx].absolutePath)
            }
            if (bmp != null) {
              val wordIdx = ((idx.toFloat() / frameFiles.size) * wordCount).toInt().coerceIn(0, wordCount - 1)
              _uiState.update {
                it.copy(
                  dittoDrivenBitmap = bmp,
                  activeWordIndex = wordIdx,
                  dittoStatusMessage = null,
                )
              }
            }
          }
          delay((framePeriodMs / 2L).coerceAtLeast(10L))
        }
        _uiState.update { it.copy(isDrivingDitto = false) }
      } catch (c: CancellationException) {
        _uiState.update { it.copy(isDrivingDitto = false, dittoStatusMessage = null) }
        throw c
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            isDrivingDitto = false,
            dittoStatusMessage = t.message ?: "Avatar playback stopped",
          )
        }
      } finally {
        releaseBeatAudioPlayer()
      }
    }
  }

  private fun releaseBeatAudioPlayer() {
    beatAudioPlayer?.let { mp ->
      runCatching { if (mp.isPlaying) mp.stop() }
      runCatching { mp.release() }
    }
    beatAudioPlayer = null
  }

  fun stopDittoDriving() {
    dittoDriveJob?.cancel()
    dittoDriveJob = null
    releaseBeatAudioPlayer()
    _uiState.update { it.copy(isDrivingDitto = false, dittoStatusMessage = null) }
  }

  private fun cropPortraitForEnrollment(
    photoUriStr: String?,
    videoUriStr: String?,
    style: AvatarStyle,
  ): PortraitCropResult {
    if (!photoUriStr.isNullOrBlank()) {
      return PortraitCropper.decodeAndCropPortrait256(appContext, Uri.parse(photoUriStr))
    }
    if (!videoUriStr.isNullOrBlank()) {
      val frame0 = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
          retriever.setDataSource(appContext, Uri.parse(videoUriStr))
          retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
          retriever.release()
        }
      }.getOrNull()
      if (frame0 != null) {
        return try {
          PortraitCropper.cropPortraitWithMetadata(frame0)
        } finally {
          frame0.recycle()
        }
      }
    }
    error("Take a selfie or pick a portrait photo first.")
  }

  fun toggleLipSyncPreview() {
    driveFromBeatAudio()
  }

  private fun stopPreview() {
    inferenceLoopJob?.cancel()
    inferenceLoopJob = null
    ttsEngine.stopSpeaking()
    exoPlayer?.pause()
    _uiState.update { it.copy(isRunningPipeline = false) }
  }

  fun releasePlayer() {
    releaseBeatAudioPlayer()
    exoPlayer?.release()
    exoPlayer = null
  }

  override fun onCleared() {
    stopDittoDriving()
    stopPreview()
    releasePlayer()
    super.onCleared()
  }

  private data class BoundSnapshot(
    val clip: ClipProject?,
    val frame: AvatarFrameState,
    val accel: AvatarAccelerator,
    val ditto: VideoAvatarHarnessState,
    val phase: ActivePipelinePhase,
  )
}

@Composable
fun AvatarPreviewScreen(
  clipId: String,
  onBack: () -> Unit,
  onOpenCloneStudio: () -> Unit = {},
  onOpenEditor: (String) -> Unit = {},
  viewModel: AvatarPreviewViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val cameraSession = remember(context) { CameraCaptureSession(context) }

  LaunchedEffect(clipId) {
    viewModel.bind(clipId)
  }

  DisposableEffect(cameraSession) {
    onDispose {
      cameraSession.unbind()
      viewModel.stopDittoDriving()
      viewModel.releasePlayer()
    }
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

  val toggleCamera = {
    if (uiState.isCameraActive) {
      cameraSession.unbind()
      viewModel.setCameraActive(false)
    } else if (hasCameraPermission) {
      viewModel.setCameraActive(true)
    } else {
      cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
  }

  val modelPicker = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.importLiteRtAvatarModel(uri)
  }

  val portraitPicker = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) viewModel.attachPortraitVideo(uri)
  }

  val photoPicker = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) viewModel.attachPortraitPhoto(uri)
  }

  AvatarPreviewScreenContent(
    uiState = uiState,
    onBack = onBack,
    onOpenCloneStudio = onOpenCloneStudio,
    onSelectAccelerator = viewModel::selectAccelerator,
    onSelectStyle = viewModel::selectStyle,
    onSelectBeatForDitto = viewModel::selectBeatForDitto,
    onToggleCamera = toggleCamera,
    onCaptureSelfie = {
      viewModel.setCapturingSelfie(true)
      val outDir = File(context.filesDir, "enrollments/avatar/${clipId}")
      val outFile = File(outDir, "selfie_${System.currentTimeMillis()}.jpg")
      cameraSession.captureSelfiePhoto(outFile) { result ->
        result
          .onSuccess { captured ->
            cameraSession.unbind()
            viewModel.onSelfieCaptured(captured)
          }
          .onFailure { err ->
            viewModel.setCapturingSelfie(false)
            viewModel.reportCameraError(err.message ?: "Selfie capture failed")
          }
      }
    },
    onPickPhoto = {
      photoPicker.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
      )
    },
    onEnrollPortrait = viewModel::enrollPortrait256,
    onLoadDittoRuntime = viewModel::loadDittoRuntime,
    onDriveFromBeatAudio = viewModel::driveFromBeatAudio,
    onPickPortraitVideo = {
      portraitPicker.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
      )
    },
    onLoadTfliteModel = { modelPicker.launch(arrayOf("*/*")) },
    onToggleLipSyncPreview = viewModel::toggleLipSyncPreview,
    onOpenEditor = { onOpenEditor(clipId) },
    onPermissionRecoveryIntent = { intent ->
      when (intent) {
        PermissionRecoveryIntent.RequestPermission ->
          cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        PermissionRecoveryIntent.OpenSystemSettings ->
          openStudioAppSettings(context)
        PermissionRecoveryIntent.ChooseFile ->
          photoPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
          )
        PermissionRecoveryIntent.Cancel ->
          viewModel.updatePermissionRecovery { it.cancel() }
        PermissionRecoveryIntent.TapToResume ->
          viewModel.updatePermissionRecovery { it.tapToResume() }
        is PermissionRecoveryIntent.Operation -> when (intent.action) {
          OperationAction.CANCEL ->
            viewModel.updatePermissionRecovery { it.importCancelled() }
          OperationAction.RETRY ->
            photoPicker.launch(
              PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
          else -> Unit
        }
      }
    },
    onFaceRecoveryIntent = { intent ->
      when (intent) {
        FaceRecoveryIntent.PickAnother -> toggleCamera()
        FaceRecoveryIntent.ReturnToClip -> onBack()
        FaceRecoveryIntent.ReturnToClones -> onOpenCloneStudio()
      }
    },
    portraitPlayerViewContent = {
      AndroidView(
        factory = { ctx ->
          PlayerView(ctx).apply {
            useController = false
            player = viewModel.getOrCreatePortraitPlayer()
          }
        },
        modifier = Modifier
          .fillMaxSize()
          .testTag("avatar_exoplayer_view"),
      )
    },
    cameraPreviewContent = {
      var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
      DisposableEffect(uiState.isCameraActive, previewViewRef, lifecycleOwner) {
        val pv = previewViewRef
        if (uiState.isCameraActive && pv != null) {
          cameraSession.bindPhotoCaptureToLifecycle(
            lifecycleOwner = lifecycleOwner,
            previewView = pv,
            onError = viewModel::reportCameraError,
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
fun AvatarPreviewScreenContent(
  uiState: AvatarPreviewUiState,
  onBack: () -> Unit,
  onOpenCloneStudio: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onSelectAccelerator: (AvatarAccelerator) -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onSelectStyle: (AvatarStyle) -> Unit = {},
  onSelectBeatForDitto: (String) -> Unit = {},
  onToggleCamera: () -> Unit = {},
  onCaptureSelfie: () -> Unit = {},
  onPickPhoto: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onEnrollPortrait: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onLoadDittoRuntime: () -> Unit = {},
  onDriveFromBeatAudio: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onPickPortraitVideo: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onLoadTfliteModel: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onToggleLipSyncPreview: () -> Unit = {},
  showBeatTabsAndEditorAction: Boolean = false,
  onOpenEditor: () -> Unit = {},
  portraitPlayerViewContent: (@Composable () -> Unit)? = null,
  cameraPreviewContent: (@Composable () -> Unit)? = null,
  /** The recovery of entry 089 for the camera. */
  onPermissionRecoveryIntent: (PermissionRecoveryIntent) -> Unit = {},
  /** The recovery of entry 090 for the face that could not be enrolled. */
  onFaceRecoveryIntent: (FaceRecoveryIntent) -> Unit = {},
) {
  val ditto = uiState.dittoState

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
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.md),
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .windowInsetsPadding(WindowInsets.statusBars),
    ) {
      // Clean top bar matching 6_talker_after.png: Back + Avatar Preview
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close avatar preview")
          }
          Text(
            text = "Avatar Preview",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
          )
        }
      }

      // Clean Portrait Stage card matching 6_talker_after.png
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(276.dp)
              .padding(StudioSpacing.md),
            contentAlignment = Alignment.Center,
          ) {
            val drivenBmp = uiState.dittoDrivenBitmap
            val enrolledCrop = uiState.enrolledCropBitmap
            when {
              uiState.isCameraActive && cameraPreviewContent != null -> {
                Box(
                  modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp)),
                ) {
                  cameraPreviewContent()
                  Canvas(modifier = Modifier.fillMaxSize()) {
                    val ovalW = size.width * 0.46f
                    val ovalH = size.height * 0.72f
                    drawOval(
                      color = ChartreuseElectric.copy(alpha = 0.78f),
                      topLeft = Offset((size.width - ovalW) / 2f, (size.height - ovalH) / 2f),
                      size = Size(ovalW, ovalH),
                      style = Stroke(width = 2.5.dp.toPx()),
                    )
                  }
                }
              }
              drivenBmp != null -> {
                Image(
                  bitmap = drivenBmp.asImageBitmap(),
                  contentDescription = "Animated avatar frame",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier
                    .size(228.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.5.dp, ChartreuseElectric.copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                    .testTag("ditto_driven_bitmap"),
                )
              }
              !uiState.portraitVideoUri.isNullOrBlank() && portraitPlayerViewContent != null -> {
                Box(
                  modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp)),
                ) {
                  portraitPlayerViewContent()
                }
              }
              enrolledCrop != null -> {
                Box(
                  modifier = Modifier
                    .size(228.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF171E12))
                    .border(1.dp, ChartreuseElectric.copy(alpha = 0.45f), RoundedCornerShape(24.dp)),
                  contentAlignment = Alignment.Center,
                ) {
                  Image(
                    bitmap = enrolledCrop.asImageBitmap(),
                    contentDescription = "Enrolled portrait",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                      .size(164.dp)
                      .clip(CircleShape)
                      .border(1.5.dp, ChartreuseElectric, CircleShape),
                  )
                }
              }
              else -> {
                Box(
                  modifier = Modifier
                    .size(228.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF171E12))
                    .border(1.dp, ChartreuseElectric.copy(alpha = 0.4f), RoundedCornerShape(24.dp)),
                  contentAlignment = Alignment.Center,
                ) {
                  Box(
                    modifier = Modifier
                      .size(144.dp)
                      .clip(CircleShape)
                      .background(Color(0xFF212B14))
                      .border(1.2.dp, ChartreuseElectric.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center,
                  ) {
                    Text(
                      text = "Portrait Stage",
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.Bold,
                      color = ChartreuseElectric,
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Entry 089: the camera permission was declined. The person may change it in Android
      // settings or choose a photo instead.
      if (uiState.permissionRecovery.session.visible) {
        item {
          PermissionRecoveryScreenContent(
            uiState = uiState.permissionRecovery,
            onIntent = onPermissionRecoveryIntent,
          )
        }
      }

      // Entry 090: no clear face was found. The previous portrait is safe.
      if (uiState.faceRecovery.session.visible) {
        item {
          FaceRecoveryScreenContent(
            uiState = uiState.faceRecovery,
            onIntent = onFaceRecoveryIntent,
          )
        }
      }

      // Teleprompter card directly below Portrait Stage matching 6_talker_after.png
      if (showBeatTabsAndEditorAction && !uiState.clip?.beats.isNullOrEmpty()) {
        item {
          val beats = uiState.clip!!.beats
          val selectedBeat = beats.firstOrNull { it.id == uiState.selectedBeatId } ?: beats.first()
          StudioUnderlineTabBar(
            options = beats,
            selectedOption = selectedBeat,
            labelProvider = { beat -> "Beat ${beat.orderIndex + 1}" },
            onSelect = { beat -> onSelectBeatForDitto(beat.id) },
            testTagPrefix = "avatar_beat_tab",
          )
        }
      }

      if (uiState.scriptWords.isNotEmpty() && !uiState.isCameraActive) {
        item {
          val windowStart = (uiState.activeWordIndex - 3).coerceAtLeast(0)
          val visibleWords = uiState.scriptWords.drop(windowStart).take(14)
          val activeRelative = uiState.activeWordIndex - windowStart
          StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
            Text(
              text = buildAnnotatedString {
                visibleWords.forEachIndexed { idx, word ->
                  if (idx > 0) append(" ")
                  if (idx == activeRelative) {
                    withStyle(
                      SpanStyle(
                        color = ChartreuseElectric,
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline,
                      ),
                    ) {
                      append(word)
                    }
                  } else {
                    append(word)
                  }
                }
              },
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 3,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.md),
            )
          }
        }
      }

      // Per-clip Take Selfie | Pick Photo ONLY appears in legacy as-is mode;
      // in global-persona architecture (showBeatTabsAndEditorAction = true), Avatar Clone is configured once in Clones!
      if (!showBeatTabsAndEditorAction) {
        item {
          if (uiState.isCameraActive) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              StudioPrimaryAction(
                label = if (uiState.isCapturingSelfie) "Capturing…" else "Capture Selfie",
                enabled = !uiState.isCapturingSelfie,
                onClick = onCaptureSelfie,
                modifier = Modifier.weight(1f),
              )
              StudioTextAction(
                label = "Close",
                onClick = onToggleCamera,
                modifier = Modifier.weight(1f),
              )
            }
          } else {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              StudioTextAction(
                label = "Take Selfie",
                onClick = onToggleCamera,
                modifier = Modifier.weight(1f),
                testTag = "avatar_take_selfie_button",
              )
              StudioTextAction(
                label = "Pick Photo",
                onClick = onPickPhoto,
                modifier = Modifier.weight(1f),
                testTag = "ditto_pick_photo_button",
              )
            }
          }
        }
      }

      // Primary chartreuse CTA
      item {
        if (showBeatTabsAndEditorAction) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            StudioPrimaryAction(
              label = "Open in Timeline Editor",
              onClick = onOpenEditor,
              modifier = Modifier.fillMaxWidth(),
              testTag = "avatar_open_editor_button",
            )
            StudioTextAction(
              label = when {
                ditto.isLoading -> "Loading…"
                uiState.isDrivingDitto -> "Stop Preview"
                else -> "Play Beat Lip-Sync"
              },
              enabled = !ditto.isLoading,
              onClick = onDriveFromBeatAudio,
              modifier = Modifier.fillMaxWidth(),
              testTag = "ditto_drive_audio_button",
            )
            Text(
              text = "Edit global avatar in Clones",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier
                .clickable(onClick = onOpenCloneStudio)
                .padding(vertical = 6.dp, horizontal = 12.dp)
                .testTag("avatar_edit_global_persona_link"),
            )
          }
        } else {
          StudioPrimaryAction(
            label = when {
              ditto.isLoading -> "Loading…"
              uiState.isDrivingDitto -> "Stop"
              else -> "Animate Beat & Play Audio"
            },
            enabled = !ditto.isLoading,
            onClick = onDriveFromBeatAudio,
            modifier = Modifier.fillMaxWidth(),
            testTag = "ditto_drive_audio_button",
          )
        }
      }

      val statusOrError = uiState.dittoStatusMessage ?: ditto.lastError
      if (!statusOrError.isNullOrBlank()) {
        item {
          Text(
            text = statusOrError,
            style = MaterialTheme.typography.bodySmall,
            color = if (ditto.lastError != null && uiState.dittoStatusMessage == null) {
              MaterialTheme.colorScheme.error
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          )
        }
      }
    }
  }
}
