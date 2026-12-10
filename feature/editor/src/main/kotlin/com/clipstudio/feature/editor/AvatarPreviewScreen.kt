package com.clipstudio.feature.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.designsystem.components.ExpressiveButtonGroupSelector
import com.clipstudio.core.designsystem.components.ExpressiveLoadingBadge
import com.clipstudio.core.designsystem.components.ExpressiveOutlinedPillButton
import com.clipstudio.core.designsystem.components.ExpressivePrimaryButton
import com.clipstudio.core.designsystem.components.StatusPill
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.avatar.AvatarMedia3EffectFactory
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
  private var exoPlayer: ExoPlayer? = null

  @OptIn(UnstableApi::class)
  fun getOrCreatePortraitPlayer(): ExoPlayer {
    exoPlayer?.let { return it }
    return ExoPlayer.Builder(appContext).build().also { player ->
      exoPlayer = player
      player.repeatMode = Player.REPEAT_MODE_ONE
      player.volume = 0f
      // Attach real Media3 OverlayEffect (LiteRT mouth patch) + custom AvatarStudioGlEffect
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

  fun selectStyle(style: AvatarStyle) {
    val clipId = _uiState.value.clip?.id ?: return
    viewModelScope.launch {
      clipRepository.updateAvatarStyle(clipId, style)
    }
  }

  fun selectAccelerator(accelerator: AvatarAccelerator) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingModel = true, statusMessage = "Switching LiteRT delegate to ${accelerator.label}…") }
      avatarPipeline.setAccelerator(accelerator)
        .onSuccess {
          _uiState.update { it.copy(isLoadingModel = false, statusMessage = "Accelerator set to ${accelerator.label}") }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isLoadingModel = false,
              statusMessage = err.message ?: "Delegate switch failed — fallback active",
            )
          }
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
              statusMessage = "LiteRT load failed: ${err.message} (fallback active)",
            )
          }
        }
    }
  }

  fun attachPortraitVideo(uri: Uri) {
    val uriStr = uri.toString()
    _uiState.update { it.copy(portraitVideoUri = uriStr, statusMessage = "Base portrait bound to Media3 ExoPlayer GL pipeline") }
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
          dittoStatusMessage = "Cropping chosen photo to 256x256 with FaceDetector…",
        )
      }
      val cropResult = runCatching {
        withContext(Dispatchers.IO) {
          PortraitCropper.decodeAndCropPortrait256(appContext, uri)
        }
      }
      cropResult.onSuccess { res ->
        val modeLabel = if (res.faceDetected) "FaceDetector locked" else "center-upper framing"
        _uiState.update {
          it.copy(
            enrolledCropBitmap = res.bitmap256,
            lastCropFaceDetected = res.faceDetected,
            enrolledProfile = null,
            dittoStatusMessage = "Prepared 256x256 portrait ($modeLabel). Tap Enroll 256x256 Portrait.",
          )
        }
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
      val profileId = _uiState.value.clip?.id ?: "anchor_default"
      val accel = _uiState.value.selectedAccelerator

      _uiState.update {
        it.copy(dittoStatusMessage = "Cropping 256x256 portrait and enrolling f_ref / m_ref…")
      }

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

      _uiState.update {
        it.copy(
          enrolledCropBitmap = cropResult.bitmap256,
          lastCropFaceDetected = cropResult.faceDetected,
        )
      }

      val result = dittoHarness.enrollPortrait(
        croppedPortraitRgba256 = cropResult.bitmap256,
        profileId = profileId,
        accelerator = accel,
      )
      refreshDittoSubgraphs()
      result.onSuccess { profile ->
        val modeLabel = if (cropResult.faceDetected) "FaceDetector" else "center-upper fallback"
        _uiState.update {
          it.copy(
            enrolledProfile = profile,
            dittoStatusMessage = "Enrolled $profileId ($modeLabel); f_ref & m_ref saved; enrollment graphs closed.",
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
        it.copy(dittoStatusMessage = "Loading 4 Ditto runtime subgraphs (HuBERT CPU + LMDM/Warp/Decoder ${accel.label})…")
      }
      val res = dittoHarness.loadRuntimeSubgraphs(accel)
      refreshDittoSubgraphs()
      res.onSuccess {
        _uiState.update {
          it.copy(dittoStatusMessage = "Ditto runtime loaded (HuBERT XNNPACK CPU; LMDM/Warp/Decoder ${accel.label} with fallback).")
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
      _uiState.update { it.copy(dittoStatusMessage = "Tap Enroll 256x256 Portrait first to extract f_ref / m_ref.") }
      return
    }
    if (!current.dittoState.isRuntimeLoaded) {
      _uiState.update { it.copy(dittoStatusMessage = "Tap Load Ditto Runtime before driving from beat audio.") }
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
          dittoStatusMessage = "Active beat has no recorded/baked WAV yet — record or bake TTS in Voice Booth first.",
        )
      }
      return
    }

    dittoDriveJob?.cancel()
    _uiState.update {
      it.copy(
        isDrivingDitto = true,
        dittoStatusMessage = "Resampling ${wavFile.name} via PcmAudioResampler -> 16 kHz HuBERT windows…",
      )
    }

    dittoDriveJob = viewModelScope.launch {
      try {
        val windows = withContext(Dispatchers.IO) {
          PcmAudioResampler.wavToHubertWindows(wavFile)
        }
        if (windows.isEmpty()) {
          _uiState.update {
            it.copy(
              isDrivingDitto = false,
              dittoStatusMessage = "WAV file produced zero 16 kHz HuBERT windows: ${wavFile.name}",
            )
          }
          return@launch
        }

        for ((idx, window) in windows.withIndex()) {
          if (!isActive || !_uiState.value.isDrivingDitto) break
          val frameResult = dittoHarness.driveAudioWindow(window, profile)
          if (frameResult.isFailure) {
            val err = frameResult.exceptionOrNull()
            _uiState.update {
              it.copy(
                isDrivingDitto = false,
                dittoStatusMessage = "Ditto drive failed on window ${idx + 1}: ${err?.message ?: "unknown error"}",
              )
            }
            return@launch
          }
          val bitmap = frameResult.getOrThrow()
          val latencyMs = dittoHarness.state.value.lastFrameTimeMs
          _uiState.update {
            it.copy(
              dittoDrivenBitmap = bitmap,
              dittoStatusMessage = "Ditto driven frame ${idx + 1}/${windows.size} · ${String.format(Locale.US, "%.1f", latencyMs)} ms",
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
            dittoStatusMessage = "Ditto beat audio drive error: ${t.message ?: "unknown error"}",
          )
        }
      }
    }
  }

  private fun stopDittoDriving() {
    dittoDriveJob?.cancel()
    dittoDriveJob = null
    _uiState.update { it.copy(isDrivingDitto = false, dittoStatusMessage = "Stopped Ditto beat audio drive.") }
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
  viewModel: AvatarPreviewViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  LaunchedEffect(clipId) {
    viewModel.bind(clipId)
  }

  DisposableEffect(Unit) {
    onDispose { viewModel.releasePlayer() }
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

  val style = uiState.clip?.avatarStyle ?: AvatarStyle.NEWSROOM_ANCHOR
  val frame = uiState.frame
  val ditto = uiState.dittoState
  val subgraphStatuses = if (ditto.subgraphs.size == DittoSubgraphSlot.entries.size) {
    ditto.subgraphs
  } else {
    DittoSubgraphSlot.entries.map { slot ->
      DittoSubgraphStatus(
        slot = slot,
        presentOnDisk = false,
        loaded = false,
        activeAccelerator = slot.defaultAccelerator,
      )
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
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close avatar preview")
          }
          Column(modifier = Modifier.weight(1f)) {
            Text("Avatar Lip-Sync", style = MaterialTheme.typography.titleLarge)
            Text(
              text = "Ditto 6-Subgraph LiteRT -> Media3 OverlayEffect + GlShaderProgram",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusPill(
            text = when {
              ditto.isRuntimeLoaded -> "Ditto Runtime"
              frame.usingLiteRtModel -> "LiteRT ${frame.activeAccelerator.label}"
              else -> "Fallback Mode"
            },
            accentColor = if (ditto.isRuntimeLoaded || frame.usingLiteRtModel) StudioSuccess else StudioWarning,
          )
        }
      }

      // Explicit fallback indicator banner when neither Ditto runtime nor custom lip-sync .tflite is loaded
      if (!frame.usingLiteRtModel && !ditto.isRuntimeLoaded) {
        item {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = StudioWarning.copy(alpha = 0.14f),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("avatar_fallback_banner"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(StudioSpacing.sm),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              Icon(
                Icons.Outlined.Info,
                contentDescription = null,
                tint = StudioWarning,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = frame.fallbackReason
                  ?: "Fallback Mode: Acoustic viseme mouth patch active. Enroll & load Ditto 6-subgraph runtime or a .tflite model for neural GPU/CPU rendering.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }

      // Real-time ExoPlayer + Media3 OverlayEffect/GlEffect or Ditto Driven Bitmap stage
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.fillMaxWidth()) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(312.dp)
                .background(Color(style.studioPaletteHex)),
            ) {
              val drivenBmp = uiState.dittoDrivenBitmap
              val enrolledCrop = uiState.enrolledCropBitmap
              when {
                drivenBmp != null -> {
                  Image(
                    bitmap = drivenBmp.asImageBitmap(),
                    contentDescription = "Ditto TalkingHead driven 256x256 frame",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                      .fillMaxSize()
                      .padding(StudioSpacing.md)
                      .testTag("ditto_driven_bitmap"),
                  )
                }
                !uiState.portraitVideoUri.isNullOrBlank() -> {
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
                }
                enrolledCrop != null -> {
                  Column(
                    modifier = Modifier
                      .fillMaxSize()
                      .padding(StudioSpacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                  ) {
                    Image(
                      bitmap = enrolledCrop.asImageBitmap(),
                      contentDescription = "Cropped 256x256 portrait for Ditto enrollment",
                      contentScale = ContentScale.Crop,
                      modifier = Modifier
                        .size(192.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .border(2.dp, ChartreuseElectric, RoundedCornerShape(20.dp)),
                    )
                    Text(
                      text = if (uiState.enrolledProfile != null) {
                        "Enrolled 256x256 portrait ready — Load Ditto Runtime & Drive From Beat Audio"
                      } else {
                        "256x256 crop ready — tap Enroll 256x256 Portrait"
                      },
                      style = MaterialTheme.typography.bodySmall,
                      color = Color.White.copy(alpha = 0.85f),
                      modifier = Modifier.padding(top = StudioSpacing.sm),
                    )
                  }
                }
                else -> {
                  // Base studio backdrop + live synthesized LiteRT mouth-region Bitmap patch preview
                  Column(
                    modifier = Modifier
                      .fillMaxSize()
                      .padding(StudioSpacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                  ) {
                    val patch = uiState.mouthPatchBitmap
                    if (patch != null) {
                      Image(
                        bitmap = patch.asImageBitmap(),
                        contentDescription = "Synthesized LiteRT mouth-region frame",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                          .size(width = 168.dp, height = 112.dp)
                          .clip(RoundedCornerShape(20.dp))
                          .border(2.dp, ChartreuseElectric, RoundedCornerShape(20.dp)),
                      )
                    }
                    Text(
                      text = "Pick a portrait photo/video or enroll the anchor portrait below",
                      style = MaterialTheme.typography.bodySmall,
                      color = Color.White.copy(alpha = 0.85f),
                      modifier = Modifier.padding(top = StudioSpacing.sm),
                    )
                  }
                }
              }

              // Top telemetry HUD
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .align(Alignment.TopStart)
                  .padding(StudioSpacing.sm),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = Color.Black.copy(alpha = 0.62f),
                ) {
                  val hudText = if (drivenBmp != null || ditto.lastFrameTimeMs > 0f) {
                    "DITTO ${String.format(Locale.US, "%.1f", ditto.lastFrameTimeMs)} ms · ${uiState.activePhase.name}"
                  } else {
                    "VISEME ${frame.visemeLabel} · MEL ${String.format(Locale.US, "%.2f", frame.melEnergy)} · ${String.format(Locale.US, "%.2f", frame.inferenceTimeMs)} ms"
                  }
                  Text(
                    text = hudText,
                    style = MaterialTheme.typography.labelSmall,
                    color = ChartreuseElectric,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  )
                }
                if (uiState.isLoadingModel || ditto.isLoading) {
                  ExpressiveLoadingBadge(contained = true)
                }
              }

              // Live teleprompter caption strip
              val currentSnippet = uiState.scriptWords
                .drop((uiState.activeWordIndex - 3).coerceAtLeast(0))
                .take(8)
                .joinToString(" ")
              if (currentSnippet.isNotBlank()) {
                Box(
                  modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(StudioSpacing.sm)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                  Text(
                    text = currentSnippet,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                  )
                }
              }
            }

            Column(
              modifier = Modifier.padding(StudioSpacing.md),
              verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
            ) {
              Text("LiteRT CompiledModel Accelerator", style = MaterialTheme.typography.labelLarge)
              ExpressiveButtonGroupSelector(
                options = AvatarAccelerator.entries,
                selectedOption = uiState.selectedAccelerator,
                labelProvider = { it.label },
                onSelect = viewModel::selectAccelerator,
                testTagPrefix = "avatar_accel",
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              ) {
                AvatarStyle.entries.forEach { option ->
                  FilterChip(
                    selected = style == option,
                    onClick = { viewModel.selectStyle(option) },
                    label = { Text(option.label) },
                  )
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              ) {
                ExpressiveOutlinedPillButton(
                  text = "Portrait Video",
                  icon = Icons.Outlined.VideoLibrary,
                  onClick = {
                    portraitPicker.launch(
                      PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                    )
                  },
                  modifier = Modifier
                    .weight(1f)
                    .testTag("avatar_pick_portrait_button"),
                )
                ExpressiveOutlinedPillButton(
                  text = "Load .tflite",
                  icon = Icons.Outlined.FolderOpen,
                  onClick = { modelPicker.launch(arrayOf("*/*")) },
                  modifier = Modifier
                    .weight(1f)
                    .testTag("avatar_load_tflite_button"),
                )
              }

              uiState.statusMessage?.let { msg ->
                Text(
                  text = msg,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }

              ExpressivePrimaryButton(
                text = if (uiState.isRunningPipeline) "Stop Lip-Sync Pipeline" else "Run Live Lip-Sync",
                icon = if (uiState.isRunningPipeline) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                onClick = { viewModel.toggleLipSyncPreview() },
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("avatar_lipsync_toggle_button"),
              )
            }
          }
        }
      }

      // Ditto TalkingHead 6-Subgraph Enrollment & Audio-Driven Runtime Card
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(StudioSpacing.md),
            verticalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Ditto TalkingHead 6-Subgraph", style = MaterialTheme.typography.titleMedium)
                Text(
                  text = "Phase: ${uiState.activePhase.name} · ${uiState.dittoBundleStatus?.presentFiles ?: 0}/6 on disk",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              StatusPill(
                text = when {
                  ditto.isLoading -> "Loading…"
                  ditto.isRuntimeLoaded -> "Runtime Loaded"
                  uiState.enrolledProfile != null -> "Enrolled"
                  else -> "Idle"
                },
                accentColor = when {
                  ditto.isRuntimeLoaded -> StudioSuccess
                  uiState.enrolledProfile != null -> StudioInfo
                  else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
              )
            }

            // 6-Subgraph Readiness Pills (3 rows x 2 columns)
            subgraphStatuses.chunked(2).forEach { pair ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
              ) {
                pair.forEach { status ->
                  val shortName = status.slot.fileName.removeSuffix(".tflite")
                  val stageTag = if (status.slot.stage == ModelLifecycleStage.ENROLLMENT) "Enroll" else "Run"
                  val stateText = when {
                    status.loaded -> "LIVE"
                    status.presentOnDisk -> "READY"
                    else -> "MISSING"
                  }
                  val accent = when {
                    status.loaded -> StudioSuccess
                    status.presentOnDisk -> StudioInfo
                    else -> StudioWarning
                  }
                  StatusPill(
                    text = "$shortName · $stageTag/${status.activeAccelerator.label} · $stateText",
                    accentColor = accent,
                    modifier = Modifier
                      .weight(1f)
                      .testTag("ditto_subgraph_pill_$shortName"),
                  )
                }
              }
            }

            // Beat WAV selector for PcmAudioResampler.wavToHubertWindows
            val beats = uiState.clip?.beats.orEmpty()
            if (beats.isNotEmpty()) {
              Text("Beat Audio Source (16 kHz HuBERT)", style = MaterialTheme.typography.labelMedium)
              beats.chunked(2).forEach { beatPair ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
                ) {
                  beatPair.forEach { beat ->
                    val hasWav = !beat.voiceoverPath.isNullOrBlank() && File(beat.voiceoverPath!!).isFile
                    FilterChip(
                      selected = uiState.selectedBeatId == beat.id,
                      onClick = { viewModel.selectBeatForDitto(beat.id) },
                      label = {
                        Text(
                          text = "B${beat.orderIndex + 1} ${beat.role.displayTitle} ${if (hasWav) "(WAV)" else ""}",
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                      },
                      modifier = Modifier.weight(1f),
                    )
                  }
                }
              }
            }

            if (uiState.enrolledCropBitmap != null || uiState.dittoDrivenBitmap != null) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                uiState.enrolledCropBitmap?.let { bmp ->
                  Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                      bitmap = bmp.asImageBitmap(),
                      contentDescription = "Enrolled 256x256 portrait",
                      contentScale = ContentScale.Crop,
                      modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                    )
                    Text(
                      text = if (uiState.lastCropFaceDetected == true) "Face 256px" else "Center-Upper 256px",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
                uiState.dittoDrivenBitmap?.let { bmp ->
                  Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                      bitmap = bmp.asImageBitmap(),
                      contentDescription = "Ditto audio-driven frame",
                      contentScale = ContentScale.Crop,
                      modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, ChartreuseElectric, RoundedCornerShape(12.dp)),
                    )
                    Text(
                      text = "${String.format(Locale.US, "%.1f", ditto.lastFrameTimeMs)} ms/frame",
                      style = MaterialTheme.typography.labelSmall,
                      color = ChartreuseElectric,
                    )
                  }
                }
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressiveOutlinedPillButton(
                text = "Pick Photo",
                icon = Icons.Outlined.PhotoLibrary,
                onClick = {
                  photoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                  )
                },
                modifier = Modifier
                  .weight(1f)
                  .testTag("ditto_pick_photo_button"),
              )
              ExpressiveOutlinedPillButton(
                text = "Enroll 256x256 Portrait",
                icon = Icons.Outlined.Face,
                enabled = !ditto.isLoading,
                onClick = { viewModel.enrollPortrait256() },
                modifier = Modifier
                  .weight(1.4f)
                  .testTag("ditto_enroll_portrait_button"),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
            ) {
              ExpressiveOutlinedPillButton(
                text = "Load Ditto Runtime",
                icon = Icons.Outlined.Memory,
                enabled = !ditto.isLoading,
                onClick = { viewModel.loadDittoRuntime() },
                modifier = Modifier
                  .weight(1f)
                  .testTag("ditto_load_runtime_button"),
              )
              ExpressivePrimaryButton(
                text = if (uiState.isDrivingDitto) "Stop Beat Drive" else "Drive From Beat Audio",
                icon = if (uiState.isDrivingDitto) Icons.Rounded.Stop else Icons.Outlined.GraphicEq,
                onClick = { viewModel.driveFromBeatAudio() },
                modifier = Modifier
                  .weight(1f)
                  .testTag("ditto_drive_audio_button"),
              )
            }

            (uiState.dittoStatusMessage ?: ditto.lastError)?.let { msg ->
              Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = if (ditto.lastError != null && uiState.dittoStatusMessage == null) {
                  MaterialTheme.colorScheme.error
                } else {
                  MaterialTheme.colorScheme.primary
                },
              )
            }
          }
        }
      }
    }
  }
}
