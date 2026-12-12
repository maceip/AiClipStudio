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
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.StudioUnderlineTabBar
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.avatar.AvatarMedia3EffectFactory
import com.clipstudio.core.media.camera.CameraCaptureSession
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.AvatarLipSyncPipeline
import com.clipstudio.core.ml.avatar.DittoAvatarHarness
import com.clipstudio.core.ml.avatar.LiteRtAvatarLipSyncPipeline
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
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.ModelLifecycleStage
import com.clipstudio.core.model.VideoAvatarHarnessState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.sin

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
        val words = clip?.beats?.joinToString(" ") { it.narration }
          ?.split(Regex("\\s+"))
          ?.filter { it.isNotBlank() }
          .orEmpty()
        val videoUri = clip?.sourceVideoUri ?: _uiState.value.portraitVideoUri
        _uiState.update { current ->
          val nextSelectedBeatId = current.selectedBeatId?.takeIf { id ->
            clip?.beats?.any { it.id == id } == true
          } ?: clip?.beats?.firstOrNull { !it.voiceoverPath.isNullOrBlank() }?.id
            ?: clip?.beats?.firstOrNull()?.id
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

  private fun hydratePersistedEnrollment(clipId: String) {
    viewModelScope.launch {
      val (profile, bitmap) = withContext(Dispatchers.IO) {
        val resolvedProfile = creatorCloneStore.resolveEffectiveAvatarProfile(clipId)
        val portraitFile = creatorCloneStore.resolveEffectiveAvatarPortraitFile(clipId)
        val decodedBmp = portraitFile?.let { file ->
          runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }
        resolvedProfile to decodedBmp
      }
      if (profile != null || bitmap != null) {
        _uiState.update { current ->
          current.copy(
            enrolledProfile = current.enrolledProfile ?: profile,
            enrolledCropBitmap = current.enrolledCropBitmap ?: bitmap,
            lastCropFaceDetected = if (bitmap != null && current.lastCropFaceDetected == null) true else current.lastCropFaceDetected,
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
    val uriStr = uri.toString()
    _uiState.update { it.copy(portraitVideoUri = uriStr, statusMessage = "Base portrait video bound to ExoPlayer") }
    val player = getOrCreatePortraitPlayer()
    player.setMediaItem(MediaItem.fromUri(uri))
    player.prepare()
    player.play()
    val clipId = _uiState.value.clip?.id
    if (clipId != null) {
      viewModelScope.launch { clipRepository.attachSourceVideo(clipId, uriStr) }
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
      val profileId = _uiState.value.clip?.id ?: com.clipstudio.core.model.CreatorCloneProfile.DEFAULT_PROFILE_ID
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
    _uiState.update { it.copy(selectedBeatId = beatId) }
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
    _uiState.update {
      it.copy(
        isDrivingDitto = true,
        activeWordIndex = 0,
        dittoStatusMessage = if (!current.dittoState.isRuntimeLoaded) "Loading avatar model…" else null,
      )
    }

    dittoDriveJob = viewModelScope.launch {
      try {
        if (!dittoHarness.state.value.isRuntimeLoaded) {
          val loadRes = dittoHarness.loadRuntimeSubgraphs(_uiState.value.selectedAccelerator)
          refreshDittoSubgraphs()
          if (loadRes.isFailure) {
            _uiState.update {
              it.copy(
                isDrivingDitto = false,
                dittoStatusMessage = loadRes.exceptionOrNull()?.message ?: "Failed loading avatar model",
              )
            }
            return@launch
          }
        }

        val windows = withContext(Dispatchers.IO) {
          PcmAudioResampler.wavToHubertWindows(wavFile)
        }
        if (windows.isEmpty()) {
          _uiState.update {
            it.copy(
              isDrivingDitto = false,
              dittoStatusMessage = "Beat audio is empty: ${wavFile.name}",
            )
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
        for ((idx, window) in windows.withIndex()) {
          if (!isActive || !_uiState.value.isDrivingDitto) break
          val frameResult = dittoHarness.driveAudioWindow(window, profile)
          if (frameResult.isFailure) {
            val err = frameResult.exceptionOrNull()
            _uiState.update {
              it.copy(
                isDrivingDitto = false,
                dittoStatusMessage = err?.message ?: "Avatar animation failed",
              )
            }
            return@launch
          }
          val bitmap = frameResult.getOrThrow()
          val latencyMs = dittoHarness.state.value.lastFrameTimeMs
          val wordIdx = ((idx.toFloat() / windows.size.coerceAtLeast(1)) * wordCount).toInt().coerceIn(0, wordCount - 1)
          _uiState.update {
            it.copy(
              dittoDrivenBitmap = bitmap,
              activeWordIndex = wordIdx,
              dittoStatusMessage = null,
            )
          }
          val waitMs = (40L - latencyMs.toLong()).coerceAtLeast(0L)
          if (waitMs > 0L) delay(waitMs)
        }
        _uiState.update { it.copy(isDrivingDitto = false) }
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

  private fun stopDittoDriving() {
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
    val anchor = PortraitCropper.createAnchorPortraitSample(style)
    return try {
      PortraitCropper.cropPortraitWithMetadata(anchor)
    } finally {
      anchor.recycle()
    }
  }

  fun toggleLipSyncPreview() {
    if (_uiState.value.isRunningPipeline) {
      stopPreview()
    } else {
      startPreview()
    }
  }

  private fun startPreview() {
    val clip = _uiState.value.clip
    val script = clip?.beats?.joinToString(" ") { it.narration }.orEmpty()
    val words = _uiState.value.scriptWords
    if (words.isEmpty()) return

    _uiState.update { it.copy(isRunningPipeline = true, activeWordIndex = 0) }
    exoPlayer?.play()
    viewModelScope.launch { ttsEngine.speakPreview(script) }

    inferenceLoopJob?.cancel()
    inferenceLoopJob = viewModelScope.launch {
      val wavEnvelope = clip?.voiceoverPath?.let { path ->
        avatarPipeline.extractMelEnvelopeFromWav(path, targetFrames = 240)
      } ?: FloatArray(0)

      var frameIdx = 0
      var elapsed = 0f
      while (isActive && _uiState.value.isRunningPipeline) {
        val wordIdx = ((elapsed * 2.8f).toInt()) % words.size
        val word = words[wordIdx]
        val charIdx = ((elapsed * 14f).toInt()) % word.length.coerceAtLeast(1)
        val phoneme = word.getOrElse(charIdx) { 'a' }
        val rms = if (wavEnvelope.isNotEmpty()) {
          wavEnvelope[frameIdx % wavEnvelope.size]
        } else {
          (0.32f + 0.56f * abs(sin(elapsed * 7.5f))).coerceIn(0.1f, 0.95f)
        }
        val melBands = LiteRtAvatarLipSyncPipeline.synthesizeMelBands(rms, elapsed, phoneme)
        avatarPipeline.inferFrame(
          melBands = melBands,
          audioRms = rms,
          timeSeconds = elapsed,
          phonemeHint = phoneme,
        )
        _uiState.update {
          it.copy(
            activeWordIndex = wordIdx,
            mouthPatchBitmap = avatarPipeline.latestMouthRegionBitmap(),
          )
        }
        frameIdx++
        elapsed += 0.033f
        delay(33L)
      }
    }
  }

  private fun stopPreview() {
    inferenceLoopJob?.cancel()
    inferenceLoopJob = null
    ttsEngine.stopSpeaking()
    exoPlayer?.pause()
    _uiState.update { it.copy(isRunningPipeline = false) }
    viewModelScope.launch {
      avatarPipeline.inferFrame(
        melBands = FloatArray(16),
        audioRms = 0f,
        timeSeconds = 0f,
        phonemeHint = ' ',
      )
    }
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
    if (granted) viewModel.setCameraActive(true)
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
    onToggleCamera = {
      if (uiState.isCameraActive) {
        cameraSession.unbind()
        viewModel.setCameraActive(false)
      } else if (hasCameraPermission) {
        viewModel.setCameraActive(true)
      } else {
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
      }
    },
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
      AndroidView(
        factory = { ctx ->
          PreviewView(ctx).also { preview ->
            cameraSession.bindPhotoCaptureToLifecycle(
              lifecycleOwner = lifecycleOwner,
              previewView = preview,
              onError = viewModel::reportCameraError,
            )
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    },
  )
}

@Composable
fun AvatarPreviewScreenContent(
  uiState: AvatarPreviewUiState,
  onBack: () -> Unit,
  @Suppress("UNUSED_PARAMETER") onOpenCloneStudio: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onSelectAccelerator: (AvatarAccelerator) -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onSelectStyle: (AvatarStyle) -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onSelectBeatForDitto: (String) -> Unit = {},
  onToggleCamera: () -> Unit = {},
  onCaptureSelfie: () -> Unit = {},
  onPickPhoto: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onEnrollPortrait: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onLoadDittoRuntime: () -> Unit = {},
  onDriveFromBeatAudio: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onPickPortraitVideo: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onLoadTfliteModel: () -> Unit = {},
  @Suppress("UNUSED_PARAMETER") onToggleLipSyncPreview: () -> Unit = {},
  portraitPlayerViewContent: (@Composable () -> Unit)? = null,
  cameraPreviewContent: (@Composable () -> Unit)? = null,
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

      // Teleprompter card directly below Portrait Stage matching 6_talker_after.png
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

      // Take Selfie | Pick Photo side-by-side matching 6_talker_after.png
      item {
        if (uiState.isCameraActive) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            ExpressivePrimaryButton(
              text = if (uiState.isCapturingSelfie) "Capturing…" else "Capture Selfie",
              enabled = !uiState.isCapturingSelfie,
              onClick = onCaptureSelfie,
              modifier = Modifier.weight(1f),
            )
            ExpressiveOutlinedPillButton(
              text = "Close",
              onClick = onToggleCamera,
              modifier = Modifier.weight(1f),
            )
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            ExpressiveOutlinedPillButton(
              text = "Take Selfie",
              onClick = onToggleCamera,
              modifier = Modifier
                .weight(1f)
                .testTag("avatar_take_selfie_button"),
            )
            ExpressiveOutlinedPillButton(
              text = "Pick Photo",
              onClick = onPickPhoto,
              modifier = Modifier
                .weight(1f)
                .testTag("ditto_pick_photo_button"),
            )
          }
        }
      }

      // Primary chartreuse CTA matching 6_talker_after.png
      item {
        ExpressivePrimaryButton(
          text = when {
            ditto.isLoading -> "Loading…"
            uiState.isDrivingDitto -> "Stop"
            else -> "Animate Beat & Play Audio"
          },
          enabled = !ditto.isLoading,
          onClick = onDriveFromBeatAudio,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("ditto_drive_audio_button"),
        )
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
