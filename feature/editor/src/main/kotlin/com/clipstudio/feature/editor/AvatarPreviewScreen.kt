package com.clipstudio.feature.editor

import android.content.Context
import android.graphics.Bitmap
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
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.avatar.AvatarMedia3EffectFactory
import com.clipstudio.core.ml.avatar.AvatarLipSyncPipeline
import com.clipstudio.core.ml.avatar.LiteRtAvatarLipSyncPipeline
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarFrameState
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.ClipProject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
)

@HiltViewModel
class AvatarPreviewViewModel @Inject constructor(
  @ApplicationContext private val appContext: Context,
  private val clipRepository: ClipRepository,
  private val avatarPipeline: AvatarLipSyncPipeline,
  private val ttsEngine: OnDeviceTtsEngine,
) : ViewModel() {

  private val _uiState = MutableStateFlow(AvatarPreviewUiState())
  val uiState: StateFlow<AvatarPreviewUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null
  private var inferenceLoopJob: Job? = null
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
    viewModelScope.launch {
      combine(
        clipRepository.observeClip(clipId),
        avatarPipeline.frameState,
        avatarPipeline.selectedAccelerator,
      ) { clip, frame, accel ->
        Triple(clip, frame, accel)
      }.collect { (clip, frame, accel) ->
        val words = clip?.beats?.joinToString(" ") { it.narration }
          ?.split(Regex("\\s+"))
          ?.filter { it.isNotBlank() }
          .orEmpty()
        val videoUri = clip?.sourceVideoUri ?: _uiState.value.portraitVideoUri
        _uiState.update {
          it.copy(
            clip = clip,
            frame = frame,
            selectedAccelerator = accel,
            portraitVideoUri = videoUri,
            mouthPatchBitmap = avatarPipeline.latestMouthRegionBitmap(),
            scriptWords = words,
          )
        }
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
    stopPreview()
    releasePlayer()
    super.onCleared()
  }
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

  val style = uiState.clip?.avatarStyle ?: AvatarStyle.NEWSROOM_ANCHOR
  val frame = uiState.frame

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
              text = "LiteRT CompiledModel -> Media3 OverlayEffect + GlShaderProgram",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusPill(
            text = if (frame.usingLiteRtModel) {
              "LiteRT ${frame.activeAccelerator.label}"
            } else {
              "Fallback Mode"
            },
            accentColor = if (frame.usingLiteRtModel) StudioSuccess else StudioWarning,
          )
        }
      }

      // Explicit fallback indicator banner when no .tflite model is loaded
      if (!frame.usingLiteRtModel) {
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
                  ?: "Fallback Mode: Acoustic viseme mouth patch active. Load a .tflite lip-sync model to run LiteRT GPU/NPU inference.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }

      // Real-time ExoPlayer + Media3 OverlayEffect/GlEffect stage
      item {
        StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.fillMaxWidth()) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(312.dp)
                .background(Color(style.studioPaletteHex)),
            ) {
              if (!uiState.portraitVideoUri.isNullOrBlank()) {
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
              } else {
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
                    text = "Pick a portrait video to composite this mouth patch via Media3 ExoPlayer GL",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(top = StudioSpacing.sm),
                  )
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
                  Text(
                    text = "VISEME ${frame.visemeLabel} · MEL ${String.format(Locale.US, "%.2f", frame.melEnergy)} · ${String.format(Locale.US, "%.2f", frame.inferenceTimeMs)} ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = ChartreuseElectric,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  )
                }
                if (uiState.isLoadingModel) {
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
    }
  }
}
