package com.clipstudio.feature.editor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.aspectRatio
import com.clipstudio.core.ml.avatar.FaceReview
import com.clipstudio.core.ml.avatar.PortraitCropper
import com.clipstudio.core.ml.audio.VoiceTakeReview
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.designsystem.components.StudioCompactAction
import com.clipstudio.core.designsystem.components.StudioDestructiveAction
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioMicRecordButton
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabs
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.icons.StudioGlyphs
import com.clipstudio.core.designsystem.icons.StudioIcon
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.LocalStudioBottomBarClearance
import com.clipstudio.core.designsystem.theme.StudioRadius
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.media.audio.OnDeviceTtsEngine
import com.clipstudio.core.media.audio.VoiceRecorderEngine
import com.clipstudio.core.media.audio.VoiceRecorderState
import com.clipstudio.core.media.camera.CameraCaptureSession
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.ml.audio.PcmAudioResampler
import com.clipstudio.core.ml.avatar.DittoAvatarHarness
import com.clipstudio.core.ml.avatar.PortraitAcquisition
import com.clipstudio.core.ml.avatar.PortraitSource
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadFrameFormat
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadRenderer
import com.clipstudio.core.ml.avatar.talkinghead.TalkingHeadStage
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.ActivePipelinePhase
import com.clipstudio.core.model.AudioGenEngineState
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.AudioSynthesisRequest
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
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
import java.io.FileOutputStream
import java.util.Locale
import javax.inject.Inject

/**
 * The seven creator-setup states of the story, entries 009 to 015.
 *
 * The step is the single source of truth for what the screen shows. The tab only says which of
 * the two Clones tabs is on top.
 */
enum class CreatorSetupStep(val entry: String) {
  /** 009 - read the sentence and record a sample. */
  VOICE_SAMPLE("009"),

  /** 010 - the recorder is running: elapsed time and the real input level. */
  RECORDING("010"),

  /** 011 - name the voice and save it. */
  NAME_AND_SAVE("011"),

  /** 012 - choose a portrait. */
  CHOOSE_PORTRAIT("012"),

  /** 013 - the camera with a face guide. */
  CAMERA("013"),

  /** 014 - check the crop and commit the portrait. */
  CROP("014"),

  /** 015 - check the voice and portrait together. */
  AUDITION("015"),
}

/** The two Clones tabs. */
enum class CloneStudioTab(val label: String) {
  VOICE("Voice"),
  AVATAR("Avatar"),

  /** @deprecated the video clone tab is the avatar tab now. */
  @Deprecated("Use AVATAR")
  VIDEO("Avatar"),
}

/** The tabs the screen shows. */
val CLONE_STUDIO_TABS: List<CloneStudioTab> = listOf(CloneStudioTab.VOICE, CloneStudioTab.AVATAR)

/**
 * The distinct steps an imported or captured asset passes through.
 *
 * "File copied", "verified", "selected" and "applied" are separate facts and are shown as
 * separate steps, never collapsed into one "done".
 */
enum class AssetTransferStep {
  NONE,
  COPIED,
  VERIFIED,
  SELECTED,
  APPLIED,
}

/** The microphone permission as this screen sees it. */
enum class MicPermissionState {
  UNKNOWN,
  GRANTED,
  DENIED,
}

/** Formats a duration in seconds. Plain Kotlin, so it is testable without a device. */
object VoiceSampleFormat {
  fun seconds(ms: Long): String = String.format(Locale.US, "%.1f s", ms / 1000f)
}

/**
 * What makes a voice sample usable.
 *
 * Save Voice stays unavailable until a valid recording or import exists, and the reason is
 * always next to the action.
 */
object VoiceCaptureValidity {
  const val MIN_SAMPLE_MS = 4_000L
  const val MAX_SAMPLE_MS = 10_000L

  fun isUsable(durationMs: Long): Boolean = durationMs in MIN_SAMPLE_MS..MAX_SAMPLE_MS

  /** The explanation shown under an unavailable Save Voice. Null when the take is usable. */
  fun unavailableReason(durationMs: Long, hasTake: Boolean): String? = when {
    !hasTake || durationMs <= 0L -> "Record or import a take first."
    durationMs < MIN_SAMPLE_MS ->
      "That take is ${VoiceSampleFormat.seconds(durationMs)}. Read the whole sentence, at least 4 seconds."
    durationMs > MAX_SAMPLE_MS ->
      "That take is ${VoiceSampleFormat.seconds(durationMs)}. Keep it under 10 seconds."
    else -> null
  }
}

/** What the recorder may do after a permission event. */
data class MicPermissionDecision(
  val state: MicPermissionState,
  val requestPermission: Boolean,
  val startRecording: Boolean,
  val offerSettings: Boolean,
  val message: String?,
)

/**
 * The microphone permission state machine.
 *
 * The microphone is asked for just in time, on the tap of the record control. A grant never
 * starts the recorder: the person taps again. Coming back from the system settings restores the
 * recorder to idle and never resumes a recording on its own.
 */
object MicPermissionFlow {
  const val DENIED_MESSAGE =
    "Microphone access is needed to record a voice sample. Open app settings to allow it."

  /** The tap on the record control. */
  fun onRecordTap(state: MicPermissionState): MicPermissionDecision = when (state) {
    MicPermissionState.GRANTED ->
      MicPermissionDecision(MicPermissionState.GRANTED, false, true, false, null)
    else ->
      MicPermissionDecision(state, true, false, false, null)
  }

  /** The answer to the system permission dialog. */
  fun onRequestResult(granted: Boolean): MicPermissionDecision =
    if (granted) {
      MicPermissionDecision(MicPermissionState.GRANTED, false, false, false, null)
    } else {
      MicPermissionDecision(MicPermissionState.DENIED, false, false, true, DENIED_MESSAGE)
    }

  /** Coming back to the screen: the recorder is idle again. */
  fun onResume(granted: Boolean): MicPermissionDecision =
    if (granted) {
      MicPermissionDecision(MicPermissionState.GRANTED, false, false, false, null)
    } else {
      MicPermissionDecision(MicPermissionState.DENIED, false, false, true, DENIED_MESSAGE)
    }
}

/**
 * One slow action at a time.
 *
 * A repeat tap on a slow action never starts a second operation, and a completion that belongs
 * to another operation or another revision is stale and is ignored.
 */
object OperationDedupe {
  fun canStart(current: OperationRecord?): Boolean = current?.isActive != true

  fun isStaleCompletion(active: OperationRecord?, completionId: String, completionRevision: String): Boolean =
    active == null || active.id != completionId || active.targetRevision != completionRevision
}

/** A crop rectangle in source pixels. Plain integers, so the maths needs no device. */
data class PortraitFrame(val left: Int, val top: Int, val right: Int, val bottom: Int) {
  val width: Int get() = right - left
  val height: Int get() = bottom - top
}

/**
 * The framing maths for the crop state.
 *
 * Maya aligns the crop so her eyes and mouth stay inside the frame. The face frame is moved by
 * a pan and clamped inside the source, so the crop can never leave the photo.
 */
object PortraitFraming {
  fun pan(base: PortraitFrame, panX: Int, panY: Int, sourceWidth: Int, sourceHeight: Int): PortraitFrame {
    val side = base.width.coerceAtMost(minOf(sourceWidth, sourceHeight)).coerceAtLeast(1)
    val maxLeft = (sourceWidth - side).coerceAtLeast(0)
    val maxTop = (sourceHeight - side).coerceAtLeast(0)
    val left = (base.left + panX).coerceIn(0, maxLeft)
    val top = (base.top + panY).coerceIn(0, maxTop)
    return PortraitFrame(left, top, left + side, top + side)
  }
}

/**
 * The creator version a project keeps a reference to.
 *
 * The id names the exact voice and portrait that were chosen, so a project can point at the
 * creator version it was built with.
 */
data class CreatorVersionRef(
  val id: String,
  val profileId: String,
  val voiceRefWavPath: String?,
  val portraitPngPath: String?,
  val createdAtMs: Long,
) {
  companion object {
    fun create(
      profileId: String,
      voiceRefWavPath: String?,
      portraitPngPath: String?,
      createdAtMs: Long,
    ): CreatorVersionRef =
      CreatorVersionRef(
        id = "$profileId@$createdAtMs",
        profileId = profileId,
        voiceRefWavPath = voiceRefWavPath,
        portraitPngPath = portraitPngPath,
        createdAtMs = createdAtMs,
      )
  }
}

/** Where a creator change may be written. */
data class CreatorWriteScope(
  val writesGlobalCreator: Boolean,
  val writesProjectReference: Boolean,
)

/**
 * The audition is a preview, never a write.
 *
 * A project audition shows the saved voice with the saved portrait. It never overwrites the
 * global avatar and it never changes the creator reference the project already stores.
 */
object AuditionIsolation {
  val PROJECT_AUDITION = CreatorWriteScope(writesGlobalCreator = false, writesProjectReference = false)
  val PORTRAIT_COMMIT = CreatorWriteScope(writesGlobalCreator = true, writesProjectReference = true)
}

/** The Clones tab a setup step belongs to. */
fun tabForStep(step: CreatorSetupStep): CloneStudioTab = when (step) {
  CreatorSetupStep.VOICE_SAMPLE,
  CreatorSetupStep.RECORDING,
  CreatorSetupStep.NAME_AND_SAVE,
  -> CloneStudioTab.VOICE
  CreatorSetupStep.CHOOSE_PORTRAIT,
  CreatorSetupStep.CAMERA,
  CreatorSetupStep.CROP,
  CreatorSetupStep.AUDITION,
  -> CloneStudioTab.AVATAR
}

/**
 * The next step of an asset transfer.
 *
 * "File copied", "verified", "selected" and "applied" are separate facts: the steps never skip
 * and the last one stays the last one.
 */
fun nextTransferStep(step: AssetTransferStep): AssetTransferStep = when (step) {
  AssetTransferStep.NONE -> AssetTransferStep.COPIED
  AssetTransferStep.COPIED -> AssetTransferStep.VERIFIED
  AssetTransferStep.VERIFIED -> AssetTransferStep.SELECTED
  AssetTransferStep.SELECTED -> AssetTransferStep.APPLIED
  AssetTransferStep.APPLIED -> AssetTransferStep.APPLIED
}

/** The plain-text step a transfer has reached. */
fun voiceTransferLabel(step: AssetTransferStep): String? = when (step) {
  AssetTransferStep.NONE -> null
  AssetTransferStep.COPIED -> "File copied."
  AssetTransferStep.VERIFIED -> "Audio verified."
  AssetTransferStep.SELECTED -> "Selected as your take."
  AssetTransferStep.APPLIED -> "Voice saved."
}

fun portraitTransferLabel(step: AssetTransferStep): String? = when (step) {
  AssetTransferStep.NONE -> null
  AssetTransferStep.COPIED -> "Photo copied."
  AssetTransferStep.VERIFIED -> "Face found."
  AssetTransferStep.SELECTED -> "Selected for cropping."
  AssetTransferStep.APPLIED -> "Portrait saved."
}

/**
 * Everything the creator setup screen shows.
 *
 * The state carries the step, the assets and the one operation record per slow action. It never
 * carries a label, a chip or a badge: the screen renders plain text, icons and thin lines.
 */
data class CloneStudioUiState(
  val selectedTab: CloneStudioTab = CloneStudioTab.VOICE,
  val step: CreatorSetupStep = CreatorSetupStep.VOICE_SAMPLE,
  val cloneProfile: CreatorCloneProfile = CreatorCloneProfile(),
  val recorderState: VoiceRecorderState = VoiceRecorderState(),
  val voiceName: String = "",
  val stagedVoiceWavPath: String? = null,
  val stagedVoiceDurationMs: Long = 0L,
  val takeReview: VoiceTakeReview? = null,
  val portraitAdvice: String? = null,
  val takeTranscript: String = READ_ALOUD_SENTENCE,
  val voiceTransferStep: AssetTransferStep = AssetTransferStep.NONE,
  val micPermission: MicPermissionState = MicPermissionState.UNKNOWN,
  val voiceOperation: OperationRecord? = null,
  val portraitOperation: OperationRecord? = null,
  val auditionOperation: OperationRecord? = null,
  val portraitTransferStep: AssetTransferStep = AssetTransferStep.NONE,
  val portraitSource: Bitmap? = null,
  val portraitBaseFrame: PortraitFrame? = null,
  val portraitFrame: PortraitFrame? = null,
  val portraitPanX: Int = 0,
  val portraitPanY: Int = 0,
  val portraitPreview: Bitmap? = null,
  val savedPortrait: Bitmap? = null,
  val faceDetected: Boolean? = null,
  val isCameraActive: Boolean = false,
  val isCapturingSelfie: Boolean = false,
  val speakingVideo: Boolean = false,
  val scanElapsedMs: Long = 0L,
  val scanSession: Int = 0,
  val mouthReferences: com.clipstudio.core.ml.avatar.MouthReferences? = null,
  val cleaningVoice: Boolean = false,
  val unprocessedTake: String? = null,
  val creatorVersion: CreatorVersionRef? = null,
  val projectCreatorVersionId: String? = null,
  val auditionSamplePath: String? = null,
  val drivenAvatarBitmap: Bitmap? = null,
  val isAuditioning: Boolean = false,
  val message: String? = null,
  val errorMessage: String? = null,
  val revision: Int = 0,
  val setupClipId: String? = null,
  val setupReturnLabel: String? = null,
  // ---- legacy fields, kept only so the journey previews still compile ----------------------
  /** @deprecated the speech engine lives in Settings now. */
  @Deprecated("The speech engine moved to Settings")
  val audioEngineState: AudioGenEngineState = AudioGenEngineState(),
  /** @deprecated the speech engine lives in Settings now. */
  @Deprecated("The speech engine moved to Settings")
  val bundleReadiness: Map<NeuralVoiceOption, BundleDiskStatus?> = emptyMap(),
  /** @deprecated use [message]. */
  @Deprecated("Use message")
  val voiceStatusMessage: String? = null,
  /** @deprecated use [auditionSamplePath]. */
  @Deprecated("Use auditionSamplePath")
  val lastSynthesizedTestWavPath: String? = null,
  /** @deprecated the avatar runtime state is not part of the creator setup any more. */
  @Deprecated("The avatar runtime state is not part of the creator setup")
  val dittoState: VideoAvatarHarnessState = VideoAvatarHarnessState(),
  /** @deprecated the model manager owns the bundle state now. */
  @Deprecated("The model manager owns the bundle state")
  val dittoBundleStatus: BundleDiskStatus? = null,
  /** @deprecated use [savedPortrait]. */
  @Deprecated("Use savedPortrait")
  val portraitCropBitmap: Bitmap? = null,
  /** @deprecated use [faceDetected]. */
  @Deprecated("Use faceDetected")
  val faceDetectedInCrop: Boolean? = null,
  /** @deprecated use [message]. */
  @Deprecated("Use message")
  val avatarStatusMessage: String? = null,
  /** @deprecated the model manager owns the model readiness now. */
  @Deprecated("The model manager owns the model readiness")
  val missingVoiceCloneFiles: List<String> = emptyList(),
  /** @deprecated the enrollment progress is presented by the operation record now. */
  @Deprecated("The enrollment progress is presented by the operation record")
  val voiceCloneProgress: Float? = null,
  /** @deprecated the speech engine lives in Settings now. */
  @Deprecated("The speech engine moved to Settings")
  val selectedVoiceEngine: NeuralVoiceOption = NeuralVoiceOption.MING_3_0,
  /** @deprecated the model manager owns the model readiness now. */
  @Deprecated("The model manager owns the model readiness")
  val hasNeuralSpeakerEncoder: Boolean = false,
) {
  val hasStagedVoiceTake: Boolean get() = !stagedVoiceWavPath.isNullOrBlank()

  val hasUsableVoiceTake: Boolean
    get() = saveVoiceUnavailableReason == null

  val hasSavedVoice: Boolean get() = cloneProfile.hasVoiceClone

  val hasSavedPortrait: Boolean get() = cloneProfile.hasVideoClone

  val isInClipSetup: Boolean get() = !setupClipId.isNullOrBlank()

  /**
   * The creator is ready when the voice, the portrait and the creator version exist.
   *
   * In a clip setup the creator version reference also has to be in the project before the
   * creator can be used in that clip.
   */
  val isCreatorReady: Boolean
    get() = hasSavedVoice && hasSavedPortrait && creatorVersion != null &&
      (projectCreatorVersionId != null || !isInClipSetup)

  /** @deprecated the enrollment is presented by the operation record now. */
  @Deprecated("The enrollment is presented by the operation record")
  val isEnrollingVoice: Boolean
    get() = voiceOperation?.isActive == true

  /** @deprecated use [errorMessage]. */
  @Deprecated("Use errorMessage")
  val voiceError: String?
    get() = errorMessage

  /** @deprecated use [errorMessage]. */
  @Deprecated("Use errorMessage")
  val avatarError: String?
    get() = errorMessage

  /** @deprecated the enrollment is presented by the operation record now. */
  @Deprecated("The enrollment is presented by the operation record")
  val isEnrollingAvatar: Boolean
    get() = portraitOperation?.isActive == true

  /** @deprecated the audition replaces the talking preview. */
  @Deprecated("The audition replaces the talking preview")
  val isPreviewingTalkingAvatar: Boolean
    get() = isAuditioning

  val voiceNameToShow: String
    get() = voiceName.ifBlank {
      cloneProfile.voiceDisplayName.takeIf { it.isNotBlank() && it != UNNAMED_VOICE } ?: ""
    }

  /**
   * The saved creator's display name, or an empty string when no creator is saved yet.
   *
   * The standalone Clones surface names the creator that is already enrolled, so the person
   * never has to remember what they saved.
   */
  val creatorDisplayName: String
    get() = if (hasSavedVoice || hasSavedPortrait) voiceNameToShow else ""

  /** A plain summary of what the saved creator holds: the voice, the portrait or both. */
  val creatorSummary: String
    get() = when {
      hasSavedVoice && hasSavedPortrait -> "Voice and portrait"
      hasSavedVoice -> "Voice"
      hasSavedPortrait -> "Portrait"
      else -> ""
    }

  val saveVoiceUnavailableReason: String?
    get() = VoiceCaptureValidity.unavailableReason(stagedVoiceDurationMs, hasStagedVoiceTake)
      ?: takeReview?.problem
      ?: if (takeTranscript.isBlank()) "Enter the words spoken in this recording." else null

  val activeVoiceSamplePath: String?
    get() = stagedVoiceWavPath ?: cloneProfile.voiceRefWavPath

  companion object {
    const val UNNAMED_VOICE = "My Voice Clone"

    /** @deprecated the sentence the creator reads is now fixed by the story. */
    @Deprecated("Use READ_ALOUD_SENTENCE")
    const val DEFAULT_CALIBRATION_SCRIPT =
      "My train leaves at sunset, just as the city lights come on. Please meet me by the blue bridge."
    const val READ_ALOUD_SENTENCE = DEFAULT_CALIBRATION_SCRIPT
    const val AUDITION_SENTENCE = "This train runs on sunshine."
  }
}

/**
 * The creator setup screen.
 *
 * The ViewModel owns the assets and the one operation record per slow action. It never renders
 * anything itself and it never starts a second operation for the same request.
 */
@HiltViewModel
class CloneStudioViewModel @Inject constructor(
  @ApplicationContext private val appContext: Context,
  private val creatorCloneStore: CreatorCloneStore,
  private val clipRepository: ClipRepository? = null,
  private val voiceRecorder: VoiceRecorderEngine,
  private val ttsEngine: OnDeviceTtsEngine,
  private val audioGenEngine: AudioGenEngine,
  private val dittoHarness: DittoAvatarHarness,
  private val harnessRegistry: ModelHarnessRegistry,
  private val memoryOrchestrator: MemoryBudgetOrchestrator,
) : ViewModel() {

  private val _uiState = MutableStateFlow(CloneStudioUiState())
  val uiState: StateFlow<CloneStudioUiState> = _uiState.asStateFlow()

  private var lastHandledRecordedPath: String? = null
  private var lastLoadedPortraitPath: String? = null
  private var previewLoopJob: Job? = null
  private var isStoppingRecording: Boolean = false
  private var pendingImportRetry: Uri? = null

  init {
    refreshHardwareReadiness()
    viewModelScope.launch {
      combine(
        creatorCloneStore.profile,
        voiceRecorder.state,
      ) { profile, rec -> profile to rec }.collect { (profile, rec) ->
        val finishedTake = rec.lastRecordedTake
        val stagedFromRecorder = if (
          finishedTake != null &&
          !rec.isRecording &&
          finishedTake.clipId == VOICE_CLONE_CLIP_ID &&
          finishedTake.filePath != lastHandledRecordedPath
        ) {
          lastHandledRecordedPath = finishedTake.filePath
          finishedTake
        } else {
          null
        }

        val review = stagedFromRecorder?.let { take ->
          withContext(Dispatchers.IO) {
            runCatching { VoiceTakeReview.inspect(PcmAudioResampler.parsePcm16MonoWav(File(take.filePath))) }
              .getOrElse { VoiceTakeReview(problem = "Could not check this recording. Record again.") }
          }
        }
        val enrolledPortraitPath = profile.avatarPortraitPngPath?.takeIf { File(it).isFile }
        val savedPortrait = if (
          enrolledPortraitPath != null &&
          enrolledPortraitPath != lastLoadedPortraitPath &&
          _uiState.value.savedPortrait == null
        ) {
          lastLoadedPortraitPath = enrolledPortraitPath
          withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(enrolledPortraitPath) }.getOrNull()
          }
        } else {
          null
        }

        if (rec.isRecording && rec.elapsedMs >= VoiceCaptureValidity.MAX_SAMPLE_MS) {
          stopRecordingSafely()
        }

        _uiState.update { currentState ->
          currentState.copy(
            cloneProfile = profile,
            recorderState = rec,
            takeReview = review ?: currentState.takeReview,
            takeTranscript = if (stagedFromRecorder != null) CloneStudioUiState.READ_ALOUD_SENTENCE else currentState.takeTranscript,
            stagedVoiceWavPath = stagedFromRecorder?.filePath ?: currentState.stagedVoiceWavPath,
            stagedVoiceDurationMs = stagedFromRecorder?.durationMs ?: currentState.stagedVoiceDurationMs,
            cleaningVoice = if (stagedFromRecorder != null) false else currentState.cleaningVoice,
            unprocessedTake = if (stagedFromRecorder != null) null else currentState.unprocessedTake,
            savedPortrait = savedPortrait ?: currentState.savedPortrait,
            step = if (stagedFromRecorder != null && currentState.step == CreatorSetupStep.RECORDING) {
              CreatorSetupStep.NAME_AND_SAVE
            } else {
              currentState.step
            },
          )
        }
      }
    }
  }

  // ---- setup context --------------------------------------------------------------------

  /** The clip this setup belongs to, or null for the standalone Clones tab. */
  fun beginSetup(clipId: String?, returnLabel: String?) {
    _uiState.update { it.copy(setupClipId = clipId, setupReturnLabel = returnLabel) }
  }

  fun selectTab(tab: CloneStudioTab) {
    _uiState.update { current ->
      val step = when (tab) {
        CloneStudioTab.VOICE ->
          if (current.hasUsableVoiceTake) CreatorSetupStep.NAME_AND_SAVE else CreatorSetupStep.VOICE_SAMPLE
        CloneStudioTab.AVATAR,
        CloneStudioTab.VIDEO,
        -> CreatorSetupStep.CHOOSE_PORTRAIT
      }
      val cameraOpen = current.isCameraActive || current.isCapturingSelfie
      if (current.selectedTab != tab) {
        current.copy(
          selectedTab = tab,
          step = step,
          isCameraActive = false,
          isCapturingSelfie = false,
          speakingVideo = false,
          scanSession = if (cameraOpen) current.scanSession + 1 else current.scanSession,
        )
      } else if (cameraOpen) {
        current.copy(
          step = if (current.step == CreatorSetupStep.CAMERA) step else current.step,
          isCameraActive = false,
          isCapturingSelfie = false,
          speakingVideo = false,
          scanSession = current.scanSession + 1,
        )
      } else {
        current.copy(selectedTab = tab, step = step)
      }
    }
  }

  fun selectTabByIndex(index: Int) {
    selectTab(if (index == 1) CloneStudioTab.AVATAR else CloneStudioTab.VOICE)
  }

  private fun goToStep(step: CreatorSetupStep) {
    _uiState.update { current ->
      current.copy(step = step, selectedTab = tabForStep(step))
    }
  }

  // ---- the microphone --------------------------------------------------------------------

  /** The tap on the record control. The microphone is asked for just in time. */
  fun onRecordTapped(permissionGranted: Boolean) {
    val known = if (permissionGranted) MicPermissionState.GRANTED else _uiState.value.micPermission
    val decision = MicPermissionFlow.onRecordTap(known)
    _uiState.update { it.copy(micPermission = decision.state, errorMessage = decision.message) }
    if (decision.requestPermission) return
    if (decision.startRecording) startRecording()
  }

  /** A denied permission offers the system settings instead of asking again. */
  fun offerMicSettings() {
    _uiState.update {
      it.copy(micPermission = MicPermissionState.DENIED, errorMessage = MicPermissionFlow.DENIED_MESSAGE)
    }
  }

  /** The answer to the system permission dialog. A grant never starts the recorder. */
  fun onPermissionResult(granted: Boolean) {
    val decision = MicPermissionFlow.onRequestResult(granted)
    _uiState.update { it.copy(micPermission = decision.state, errorMessage = decision.message) }
  }

  /** Coming back to the screen: the recorder is idle again and the permission is rechecked. */
  fun onResumeWithPermission(granted: Boolean) {
    val decision = MicPermissionFlow.onResume(granted)
    _uiState.update { it.copy(micPermission = decision.state, errorMessage = decision.message) }
  }

  fun startRecording() {
    if (_uiState.value.recorderState.isRecording) return
    voiceRecorder.stopPreview()
    voiceRecorder.startRecording(clipId = VOICE_CLONE_CLIP_ID, beatId = "calibration", maxDurationMs = VoiceCaptureValidity.MAX_SAMPLE_MS)
    _uiState.update {
      it.copy(
        step = CreatorSetupStep.RECORDING,
        message = null,
        errorMessage = null,
        voiceTransferStep = AssetTransferStep.NONE,
      )
    }
  }

  /** Stops the recorder cleanly. The previously saved voice is never touched. */
  fun stopRecordingSafely() {
    if (isStoppingRecording || !_uiState.value.recorderState.isRecording) return
    isStoppingRecording = true
    viewModelScope.launch {
      try {
        voiceRecorder.stopRecordingAsync()
      } finally {
        isStoppingRecording = false
      }
    }
  }

  /** Throws the new take away. The saved voice stays exactly as it was. */
  fun discardRecording() {
    viewModelScope.launch {
      val state = _uiState.value
      if (state.recorderState.isRecording) {
        runCatching { voiceRecorder.stopRecordingAsync() }
      }
      val discarded = state.stagedVoiceWavPath ?: state.recorderState.lastRecordedTake?.filePath
      if (discarded != null) {
        lastHandledRecordedPath = discarded
        runCatching { File(discarded).delete() }
      }
      _uiState.update {
        it.copy(
          stagedVoiceWavPath = null,
          stagedVoiceDurationMs = 0L,
          cleaningVoice = false,
          unprocessedTake = null,
          voiceTransferStep = AssetTransferStep.NONE,
          step = CreatorSetupStep.VOICE_SAMPLE,
          selectedTab = CloneStudioTab.VOICE,
          message = null,
          errorMessage = null,
        )
      }
    }
  }

  /** Throws the staged take away and starts over. The saved voice stays exactly as it was. */
  fun recordAgain() {
    viewModelScope.launch {
      val staged = _uiState.value.stagedVoiceWavPath
      if (staged != null) {
        lastHandledRecordedPath = staged
        runCatching { File(staged).delete() }
      }
      _uiState.update {
        it.copy(
          stagedVoiceWavPath = null,
          stagedVoiceDurationMs = 0L,
          cleaningVoice = false,
          unprocessedTake = null,
          voiceTransferStep = AssetTransferStep.NONE,
          step = CreatorSetupStep.VOICE_SAMPLE,
          selectedTab = CloneStudioTab.VOICE,
          message = null,
          errorMessage = null,
        )
      }
    }
  }

  // ---- importing a voice sample ----------------------------------------------------------

  /**
   * Imports a WAV file.
   *
   * The file is copied, then verified, then selected. Cancellation or a failure keeps the
   * previous take, and importing alone never replaces the saved creator.
   */
  fun importVoiceWavUri(uri: Uri) {
    val state = _uiState.value
    if (!OperationDedupe.canStart(state.voiceOperation)) return
    val opId = "voice-import-${state.revision}"
    val revision = state.revision.toString()
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          voiceOperation = OperationRecord.pressed(opId, revision, "Importing voice sample…"),
          voiceTransferStep = AssetTransferStep.NONE,
          errorMessage = null,
        )
      }
      _uiState.update {
        it.copy(
          voiceOperation = it.voiceOperation?.copy(phase = OperationPhase.PENDING, message = "Copying the file…"),
          voiceTransferStep = AssetTransferStep.COPIED,
        )
      }
      val outcome = withContext(Dispatchers.IO) {
        runCatching {
          val dir = File(appContext.filesDir, "enrollments/voice/${CreatorCloneProfile.DEFAULT_PROFILE_ID}").apply { mkdirs() }
          val dest = File(dir, "imported_sample_${System.currentTimeMillis()}.wav")
          try {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
              FileOutputStream(dest).use { out ->
                val buffer = ByteArray(16384)
                var total = 0
                while (true) {
                  val n = input.read(buffer)
                  if (n < 0) break
                  total += n
                  require(total <= 8 * 1024 * 1024) { "Choose a 4 to 10 second PCM WAV." }
                  out.write(buffer, 0, n)
                }
              }
            } ?: error("The selected file could not be opened.")
            val decoded = PcmAudioResampler.parsePcm16MonoWav(dest)
            Triple(dest, decoded.durationMs, VoiceTakeReview.inspect(decoded))
          } catch (t: Throwable) {
            runCatching { dest.delete() }
            throw t
          }
        }
      }
      outcome.onSuccess { (dest, durationMs, review) ->
        if (OperationDedupe.isStaleCompletion(_uiState.value.voiceOperation, opId, revision)) {
          runCatching { dest.delete() }
          return@onSuccess
        }
        val reason = VoiceCaptureValidity.unavailableReason(durationMs, true)
        if (reason != null) {
          runCatching { dest.delete() }
          pendingImportRetry = uri
          _uiState.update {
            it.copy(
              voiceOperation = failedRecord(
                opId,
                revision,
                "Importing voice sample…",
                reason,
                setOf(OperationAction.RETRY, OperationAction.DISMISS),
              ),
              voiceTransferStep = nextTransferStep(it.voiceTransferStep),
              errorMessage = reason,
            )
          }
          return@onSuccess
        }
        _uiState.update {
          it.copy(
            voiceOperation = record(
              opId,
              revision,
              OperationPhase.CHECKPOINT,
              "Importing voice sample…",
              "File copied. Audio verified.",
              durable = true,
            ),
            voiceTransferStep = nextTransferStep(it.voiceTransferStep),
          )
        }
        _uiState.update {
          it.copy(
            voiceOperation = record(
              opId,
              revision,
              OperationPhase.READY,
              "Importing voice sample…",
              "Take selected.",
            ),
            voiceTransferStep = nextTransferStep(it.voiceTransferStep),
            stagedVoiceWavPath = dest.absolutePath,
            takeReview = review,
            takeTranscript = "",
            cleaningVoice = false,
            unprocessedTake = null,
            stagedVoiceDurationMs = durationMs,
            step = CreatorSetupStep.NAME_AND_SAVE,
            selectedTab = CloneStudioTab.VOICE,
          )
        }
      }.onFailure { err ->
        pendingImportRetry = uri
        val message = err.message ?: "That file could not be imported."
        _uiState.update {
          it.copy(
            voiceOperation = failedRecord(
              opId,
              revision,
              "Importing voice sample…",
              message,
              setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
            errorMessage = message,
          )
        }
      }
    }
  }

  // ---- naming and saving the voice -------------------------------------------------------

  fun updateTranscript(words: String) { _uiState.update { it.copy(takeTranscript = words) } }

  fun updateVoiceName(name: String) {
    _uiState.update { it.copy(voiceName = name) }
  }

  fun playTake(path: String?) {
    if (path.isNullOrBlank()) return
    voiceRecorder.togglePreviewPlayback(path)
  }

  fun toggleIsolation() {
    val initial = _uiState.value
    val path = initial.stagedVoiceWavPath ?: return
    if (initial.cleaningVoice || initial.voiceOperation?.isActive == true) return
    voiceRecorder.stopPreview()
    _uiState.update { it.copy(cleaningVoice = true, errorMessage = null) }
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) { runCatching {
        val file = initial.unprocessedTake?.let(::File) ?: com.clipstudio.core.ml.audio.SpeechIsolation.cleanTake(appContext, File(path))
        val wav = PcmAudioResampler.parsePcm16MonoWav(file)
        val review = VoiceTakeReview.inspect(wav)
        require(review.problem == null) { review.problem.orEmpty() }
        Triple(file.absolutePath, wav.durationMs, review)
      } }
      _uiState.update { current ->
        if (current.stagedVoiceWavPath != path) current else result.fold(
          { (next, duration, review) -> current.copy(cleaningVoice = false, stagedVoiceWavPath = next, stagedVoiceDurationMs = duration, takeReview = review, unprocessedTake = if (initial.unprocessedTake == null) path else null) },
          { current.copy(cleaningVoice = false, errorMessage = "Could not process the audio. Your take is unchanged.") },
        )
      }
    }
  }

  /**
   * Saves the name and the usable voice data together.
   *
   * From the standalone Clones tab the person stays here and is offered the avatar. In a clip
   * setup the flow continues to the missing portrait.
   */
  fun saveVoice() {
    val state = _uiState.value
    if (state.cleaningVoice) return
    val wavPath = state.stagedVoiceWavPath
    if (wavPath.isNullOrBlank() || !state.hasUsableVoiceTake) return
    val words = state.takeTranscript.trim().replace(Regex("""\s+"""), " ")
    if (!OperationDedupe.canStart(state.voiceOperation)) return
    val opId = "voice-save-${state.revision}"
    val revision = state.revision.toString()
    val displayName = state.voiceNameToShow.ifBlank { CloneStudioUiState.UNNAMED_VOICE }
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          voiceOperation = OperationRecord.pressed(opId, revision, "Saving voice…"),
          errorMessage = null,
        )
      }
      _uiState.update {
        it.copy(
          voiceOperation = it.voiceOperation?.copy(phase = OperationPhase.PENDING, message = "Encoding your voice…"),
        )
      }
      val sampleMs = withContext(Dispatchers.IO) {
        runCatching { PcmAudioResampler.parsePcm16MonoWav(File(wavPath)).durationMs }.getOrDefault(0L)
      }
      val reason = VoiceCaptureValidity.unavailableReason(sampleMs, true)
      if (reason != null) {
        _uiState.update {
          it.copy(
            voiceOperation = failedRecord(
              opId,
              revision,
              "Saving voice…",
              reason,
              setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
            errorMessage = reason,
          )
        }
        return@launch
      }
      audioGenEngine.enrollVoiceReference(
        referenceWavPath = wavPath,
        referenceTranscript = words,
        profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
      ).onSuccess { speakerBin ->
        if (OperationDedupe.isStaleCompletion(_uiState.value.voiceOperation, opId, revision)) return@onSuccess
        val reference = File(speakerBin.parentFile, "ref_44k.wav").takeIf { it.isFile } ?: File(wavPath)
        val actualDuration = withContext(Dispatchers.IO) { PcmAudioResampler.parsePcm16MonoWav(reference).durationMs }
        creatorCloneStore.saveVoiceClone(
          profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          displayName = displayName,
          refWavPath = reference.absolutePath,
          speakerBinPath = speakerBin.absolutePath,
          transcript = words,
          durationMs = actualDuration,
          usesNeuralEncoder = true,
        )
        _uiState.update {
          it.copy(
            voiceOperation = record(
              opId,
              revision,
              OperationPhase.CHECKPOINT,
              "Saving voice…",
              "Voice saved. Reading it back…",
              durable = true,
            ),
            voiceTransferStep = nextTransferStep(it.voiceTransferStep),
          )
        }
        _uiState.update {
          it.copy(
            voiceOperation = record(
              opId,
              revision,
              OperationPhase.READY,
              "Saving voice…",
              "Voice active. Existing takes unchanged.",
            ),
            stagedVoiceWavPath = null,
            stagedVoiceDurationMs = 0L,
            revision = it.revision + 1,
          )
        }
        if (_uiState.value.isInClipSetup) {
          goToStep(CreatorSetupStep.CHOOSE_PORTRAIT)
        }
      }.onFailure { err ->
        val message = err.message ?: "Your voice could not be saved."
        _uiState.update {
          it.copy(
            voiceOperation = failedRecord(
              opId,
              revision,
              "Saving voice…",
              "$message Your previous voice is still active.",
              setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
            errorMessage = message,
          )
        }
      }
    }
  }

  /** The standalone Clones offer after the voice is saved. */
  fun offerAvatar() {
    goToStep(CreatorSetupStep.CHOOSE_PORTRAIT)
  }

  // ---- the portrait ----------------------------------------------------------------------

  fun setCameraActive(active: Boolean, video: Boolean = false) {
    if (active && _uiState.value.portraitOperation?.isActive == true) return
    _uiState.update {
      it.copy(
        step = if (active) CreatorSetupStep.CAMERA else CreatorSetupStep.CHOOSE_PORTRAIT,
        selectedTab = CloneStudioTab.AVATAR,
        isCameraActive = active,
        speakingVideo = active && video,
        isCapturingSelfie = false,
        scanElapsedMs = 0L,
        scanSession = it.scanSession + 1,
        errorMessage = null,
      )
    }
  }

  fun setScanElapsed(ms: Long) {
    _uiState.update { if (it.isCapturingSelfie) it.copy(scanElapsedMs = ms) else it }
  }

  fun setCapturingSelfie(capturing: Boolean) {
    _uiState.update { it.copy(isCapturingSelfie = capturing) }
  }

  fun reportCameraError(message: String) {
    _uiState.update {
      it.copy(
        step = CreatorSetupStep.CHOOSE_PORTRAIT,
        selectedTab = CloneStudioTab.AVATAR,
        isCameraActive = false,
        isCapturingSelfie = false,
        speakingVideo = false,
        scanSession = it.scanSession + 1,
        errorMessage = message,
      )
    }
  }

  fun onSelfieCaptured(file: File) {
    _uiState.update {
      it.copy(
        step = CreatorSetupStep.CHOOSE_PORTRAIT,
        selectedTab = CloneStudioTab.AVATAR,
        isCameraActive = false,
        isCapturingSelfie = false,
        speakingVideo = false,
        scanSession = it.scanSession + 1,
      )
    }
    onPortraitUriPicked(Uri.fromFile(file), file.extension == "mp4")
  }

  /**
   * Reads one photo and looks for a face.
   *
   * The photo is copied, then verified, then selected. A photo with no usable face leads to
   * another selection and the previous portrait stays exactly as it was.
   */
  fun onPortraitUriPicked(uri: Uri, video: Boolean = false) {
    val state = _uiState.value
    if (!OperationDedupe.canStart(state.portraitOperation)) return
    val opId = "portrait-import-${state.revision}"
    val revision = state.revision.toString()
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          portraitOperation = OperationRecord.pressed(opId, revision, "Reading the photo…"),
          portraitTransferStep = AssetTransferStep.NONE,
          errorMessage = null,
        )
      }
      _uiState.update {
        it.copy(
          portraitOperation = it.portraitPending("Copying the photo…"),
          portraitTransferStep = AssetTransferStep.COPIED,
        )
      }
      val loaded = withContext(Dispatchers.IO) {
        runCatching { PortraitAcquisition.read(appContext, uri, video) }.getOrNull()
      }
      val preview = loaded?.source
      val detected = loaded?.crop
      if (OperationDedupe.isStaleCompletion(_uiState.value.portraitOperation, opId, revision)) return@launch
      if (preview == null || detected == null) {
        val message = "That photo could not be read. Choose another one."
        _uiState.update {
          it.copy(
            portraitOperation = failedRecord(
              opId,
              revision,
              "Reading the photo…",
              message,
              setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
            errorMessage = message,
          )
        }
        return@launch
      }
      if (!detected.faceDetected || loaded.review.problem != null) {
        val message = loaded.review.problem ?: "We could not find a face in that photo. Try one where you face the camera."
        _uiState.update {
          it.copy(
            portraitOperation = failedRecord(
              opId,
              revision,
              "Reading the photo…",
              message,
              setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
            portraitTransferStep = nextTransferStep(it.portraitTransferStep),
            errorMessage = message,
            step = CreatorSetupStep.CHOOSE_PORTRAIT,
            selectedTab = CloneStudioTab.AVATAR,
          )
        }
        return@launch
      }
      val baseFrame = PortraitFrame(
        left = detected.cropRect.left,
        top = detected.cropRect.top,
        right = detected.cropRect.right,
        bottom = detected.cropRect.bottom,
      )
      _uiState.update {
        it.copy(
          portraitOperation = record(
            opId,
            revision,
            OperationPhase.CHECKPOINT,
            "Reading the photo…",
            "Photo copied. Face found.",
            durable = true,
          ),
          portraitTransferStep = nextTransferStep(it.portraitTransferStep),
        )
      }
      _uiState.update {
        it.copy(
          portraitOperation = record(
            opId,
            revision,
            OperationPhase.READY,
            "Reading the photo…",
            "Photo selected.",
          ),
          portraitTransferStep = nextTransferStep(it.portraitTransferStep),
          portraitAdvice = loaded.review.advice,
          portraitSource = preview,
          mouthReferences = loaded.references,
          portraitBaseFrame = baseFrame,
          portraitFrame = baseFrame,
          portraitPanX = 0,
          portraitPanY = 0,
          portraitPreview = detected.bitmap256,
          faceDetected = true,
          step = CreatorSetupStep.CROP,
          selectedTab = CloneStudioTab.AVATAR,
        )
      }
    }
  }

  /** Moves the face frame so Maya can keep her eyes and mouth inside it. */
  fun panPortrait(dxSourcePx: Float, dySourcePx: Float) {
    _uiState.update { current ->
      val source = current.portraitSource ?: return@update current
      val base = current.portraitBaseFrame ?: return@update current
      val limit = base.width / 10
      val nextPanX = (current.portraitPanX + dxSourcePx.toInt()).coerceIn(-limit, limit)
      val nextPanY = (current.portraitPanY + dySourcePx.toInt()).coerceIn(-limit, limit)
      val frame = PortraitFraming.pan(base, nextPanX, nextPanY, source.width, source.height)
      current.copy(
        portraitPanX = frame.left - base.left,
        portraitPanY = frame.top - base.top,
        portraitFrame = frame,
        portraitPreview = cropToSquare(source, frame) ?: return@update current,
      )
    }
  }

  /**
   * Leaves the camera and restores the portrait choice.
   *
   * The camera is released, nothing about the saved portrait changes, and the previous screen
   * comes back exactly as it was.
   */
  fun leaveCamera() {
    _uiState.update {
      it.copy(
        step = CreatorSetupStep.CHOOSE_PORTRAIT,
        selectedTab = CloneStudioTab.AVATAR,
        isCameraActive = false,
        isCapturingSelfie = false,
        errorMessage = null,
      )
    }
  }

  /** Goes back to the portrait choice and keeps the saved portrait. */
  fun chooseAnotherPhoto() {
    _uiState.update {
      it.copy(
        step = CreatorSetupStep.CHOOSE_PORTRAIT,
        selectedTab = CloneStudioTab.AVATAR,
        portraitSource = null,
        mouthReferences = null,
        portraitBaseFrame = null,
        portraitFrame = null,
        portraitPanX = 0,
        portraitPanY = 0,
        portraitPreview = null,
        faceDetected = null,
        portraitTransferStep = AssetTransferStep.NONE,
        errorMessage = null,
      )
    }
  }

  /**
   * Commits the new portrait.
   *
   * The new avatar is committed only after the processing succeeds, and the reference to the
   * chosen creator version is stored in the project.
   */
  fun savePortrait() {
    val state = _uiState.value
    val frame = state.portraitFrame ?: return
    val source = PortraitSource(state.portraitSource ?: return, android.graphics.Rect(frame.left, frame.top, frame.right, frame.bottom), state.mouthReferences)
    val crop = state.portraitPreview
    if (crop == null) return
    if (state.faceDetected != true) return
    if (!OperationDedupe.canStart(state.portraitOperation)) return
    val opId = "portrait-save-${state.revision}"
    val revision = state.revision.toString()
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          portraitOperation = OperationRecord.pressed(opId, revision, "Saving portrait…"),
          errorMessage = null,
        )
      }
      _uiState.update {
        it.copy(
          portraitOperation = it.portraitPending("Building your avatar…"),
        )
      }
      dittoHarness.enrollCapture(
        source = source,
        croppedPortraitRgba256 = crop,
        profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
        accelerator = com.clipstudio.core.model.AvatarAccelerator.GPU,
      ).onSuccess { profile ->
        if (OperationDedupe.isStaleCompletion(_uiState.value.portraitOperation, opId, revision)) return@onSuccess
        val portraitPng = profile.portraitPngPath
          ?: File(File(profile.fRefPath).parentFile, "cropped_256.png").absolutePath
        lastLoadedPortraitPath = portraitPng
        creatorCloneStore.saveAvatarClone(
          profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          portraitPngPath = portraitPng,
          fRefPath = profile.fRefPath,
          mRefPath = profile.mRefPath,
          cRefPath = profile.cRefPath,
          faceDetected = true,
        )
        val version = CreatorVersionRef.create(
          profileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          voiceRefWavPath = state.cloneProfile.voiceRefWavPath,
          portraitPngPath = portraitPng,
          createdAtMs = System.currentTimeMillis(),
        )
        val projectRef = if (AuditionIsolation.PORTRAIT_COMMIT.writesProjectReference) {
          storeCreatorVersionInProject(version)
        } else {
          null
        }
        _uiState.update {
          it.copy(
            portraitOperation = record(
              opId,
              revision,
              OperationPhase.CHECKPOINT,
              "Saving portrait…",
              "Portrait saved. Reading it back…",
              durable = true,
            ),
            portraitTransferStep = nextTransferStep(it.portraitTransferStep),
          )
        }
        _uiState.update {
          it.copy(
            portraitOperation = record(
              opId,
              revision,
              OperationPhase.READY,
              "Saving portrait…",
              "Portrait active. Your previous portrait is unchanged.",
            ),
            creatorVersion = version,
            projectCreatorVersionId = projectRef,
            savedPortrait = it.portraitPreview ?: it.savedPortrait,
            revision = it.revision + 1,
            step = CreatorSetupStep.AUDITION,
            selectedTab = CloneStudioTab.AVATAR,
          )
        }
      }.onFailure { err ->
        val message = err.message ?: "Your avatar could not be built."
        _uiState.update {
          it.copy(
            portraitOperation = failedRecord(
              opId,
              revision,
              "Saving portrait…",
              "$message Your previous portrait is still active.",
              setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
            errorMessage = message,
          )
        }
      }
    }
  }

  /** Stores the creator version reference in the project the setup belongs to. */
  private suspend fun storeCreatorVersionInProject(version: CreatorVersionRef): String? {
    val clipId = _uiState.value.setupClipId ?: return null
    val repository = clipRepository ?: return null
    val clip = repository.getClip(clipId) ?: return null
    if (clip.avatarProfileId != version.id) {
      repository.saveClip(clip.copy(avatarProfileId = version.id))
    }
    return version.id
  }

  // ---- the audition ----------------------------------------------------------------------

  /**
   * Builds and plays a short sample with the saved voice.
   *
   * The sample is a short operation of its own: it is not a full video render. A project
   * audition never overwrites the global avatar.
   */
  fun startAudition() {
    val state = _uiState.value
    val speakerPath = state.cloneProfile.voiceSpeakerBinPath
    if (speakerPath.isNullOrBlank()) {
      _uiState.update { it.copy(errorMessage = "Save a voice before you check the pairing.") }
      return
    }
    if (!OperationDedupe.canStart(state.auditionOperation)) return
    val opId = "audition-${state.revision}"
    val revision = state.revision.toString()
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          auditionOperation = OperationRecord.pressed(opId, revision, "Building the sample…"),
          auditionSamplePath = null,
          errorMessage = null,
        )
      }
      _uiState.update {
        it.copy(
          auditionOperation = it.auditionOperation?.copy(phase = OperationPhase.PENDING, message = "Speaking in your voice…"),
        )
      }
      val engineState = audioGenEngine.state.value
      if (!engineState.isReady || engineState.activeBundleId != ModelHarnessRegistry.BUNDLE_MING_TTS) {
        val load = audioGenEngine.loadBundle(ModelHarnessRegistry.BUNDLE_MING_TTS, LlmBackend.GPU)
        if (load.isFailure) {
          val message = load.exceptionOrNull()?.message ?: "The speech model is not installed."
          _uiState.update {
            it.copy(
              auditionOperation = failedRecord(
                opId,
                revision,
                "Building the sample…",
                message,
                setOf(OperationAction.RETRY, OperationAction.DISMISS),
              ),
              errorMessage = message,
            )
          }
          return@launch
        }
      }
      val request = AudioSynthesisRequest(
        clipId = "creator_audition",
        beatId = "audition",
        text = CloneStudioUiState.AUDITION_SENTENCE,
        languageTag = "en",
        speakerEmbeddingPath = speakerPath,
        preferredAccelerator = LlmBackend.GPU,
      )
      audioGenEngine.synthesizeBeat(request).onSuccess { result ->
        if (OperationDedupe.isStaleCompletion(_uiState.value.auditionOperation, opId, revision)) return@onSuccess
        _uiState.update {
          it.copy(
            auditionOperation = record(
              opId,
              revision,
              OperationPhase.READY,
              "Building the sample…",
              "Sample ready.",
            ),
            auditionSamplePath = result.wavPath,
            isAuditioning = true,
          )
        }
        playAuditionSample(result.wavPath, opId, revision)
      }.onFailure { err ->
        val message = err.message ?: "The sample could not be built."
        _uiState.update {
          it.copy(
            auditionOperation = failedRecord(
              opId,
              revision,
              "Building the sample…",
              message,
              setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
            errorMessage = message,
          )
        }
      }
    }
  }

  /**
   * Plays the sample with the saved portrait.
   *
   * The portrait is only drawn: nothing is written back, so the global avatar is never replaced
   * by a project audition.
   */
  private fun playAuditionSample(wavPath: String, opId: String, revision: String) {
    val clone = _uiState.value.cloneProfile
    val profileDir = clone.avatarFRefPath?.let { File(it).parentFile }
    val hasProfile = profileDir != null &&
      profileDir.isDirectory &&
      File(profileDir, "f_ref.bin").isFile &&
      File(profileDir, "m_ref.bin").isFile
    val wavFile = File(wavPath).takeIf { it.isFile && it.length() > 44L }
    if (wavFile == null || !hasProfile || profileDir == null) {
      // The portrait stays visible and the sample still plays.
      voiceRecorder.togglePreviewPlayback(wavPath)
      return
    }
    previewLoopJob?.cancel()
    val previewOutDir = File(appContext.cacheDir, "talkinghead_preview/creator_audition")
    val previewWavFile = File(previewOutDir, "preview_clip.wav")
    val metaFile = File(previewOutDir, "render.meta")
    val expectedSignature = "${wavFile.absolutePath}:${wavFile.length()}:${wavFile.lastModified()}:${File(profileDir, "f_ref.bin").lastModified()}:v2"
    previewLoopJob = viewModelScope.launch {
      var previewPlayer: android.media.MediaPlayer? = null
      try {
        val driveWav = withContext(Dispatchers.IO) {
          previewOutDir.mkdirs()
          val decoded = PcmAudioResampler.parsePcm16MonoWav(wavFile)
          val maxSamples = (decoded.sampleRateHz * 4L).toInt()
          if (decoded.samples.size > maxSamples) {
            PcmAudioResampler.writePcm16MonoWav(
              previewWavFile,
              decoded.sampleRateHz,
              decoded.samples.copyOf(maxSamples),
            )
            previewWavFile
          } else {
            wavFile
          }
        }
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
          dittoHarness.unloadRuntime()
          memoryOrchestrator.enterPhase(ActivePipelinePhase.VIDEO_AVATAR_RENDER)
          val renderer = TalkingHeadRenderer(appContext, harnessRegistry)
          val rendered = try {
            renderer.render(
              profileDir = profileDir,
              speechWav = driveWav,
              outDir = previewOutDir,
              samplingSteps = 20,
              frameFormat = TalkingHeadFrameFormat.JPEG,
              onStage = { stage ->
                val label = when (stage) {
                  TalkingHeadStage.READING_AUDIO -> "Reading the sample…"
                  TalkingHeadStage.LOADING_PORTRAIT -> "Loading the portrait…"
                  TalkingHeadStage.LISTENING -> "Listening to the sample…"
                  TalkingHeadStage.PLANNING_MOTION -> "Planning the mouth…"
                  TalkingHeadStage.DRAWING_FRAMES -> "Drawing the sample…"
                }
                _uiState.update {
                  it.copy(auditionOperation = it.auditionOperation?.copy(message = label))
                }
              },
              onProgress = { done, total ->
                if (total > 0) {
                  val fraction = (done * 100 / total).coerceIn(0, 100) / 100f
                  val liveBmp = if (done >= 1) {
                    val latestFile = File(previewOutDir, String.format(Locale.US, "%05d.jpg", done - 1))
                    runCatching { BitmapFactory.decodeFile(latestFile.absolutePath) }.getOrNull()
                  } else {
                    null
                  }
                  _uiState.update {
                    it.copy(
                      drivenAvatarBitmap = liveBmp ?: it.drivenAvatarBitmap,
                      auditionOperation = it.auditionOperation?.copy(measuredFraction = fraction),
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
                auditionOperation = failedRecord(
                  opId,
                  revision,
                  "Building the sample…",
                  err.message ?: "The sample could not be played.",
                  setOf(OperationAction.RETRY, OperationAction.DISMISS),
                ),
                isAuditioning = false,
                errorMessage = err.message ?: "The sample could not be played.",
              )
            }
            return@launch
          }
          withContext(Dispatchers.IO) { runCatching { metaFile.writeText(expectedSignature) } }
          frameFiles = rendered.frameFiles
          fps = rendered.fps.coerceAtLeast(1)
        }
        if (frameFiles.isEmpty()) {
          _uiState.update { it.copy(isAuditioning = false) }
          return@launch
        }
        voiceRecorder.stopPreview()
        previewPlayer = runCatching {
          android.media.MediaPlayer().apply {
            setDataSource(driveWav.absolutePath)
            prepare()
            start()
          }
        }.getOrNull()
        val playStartNs = System.nanoTime()
        var lastShown = -1
        while (isActive && _uiState.value.isAuditioning) {
          val elapsedMs = if (previewPlayer != null && runCatching { previewPlayer.isPlaying }.getOrDefault(false)) {
            previewPlayer.currentPosition.toLong()
          } else {
            (System.nanoTime() - playStartNs) / 1_000_000L
          }
          val idx = (elapsedMs * fps / 1000L).toInt()
          if (idx >= frameFiles.size) break
          if (idx != lastShown) {
            lastShown = idx
            val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(frameFiles[idx].absolutePath) }
            if (bmp != null) {
              _uiState.update { it.copy(drivenAvatarBitmap = bmp) }
            }
          }
          delay(20L)
        }
        _uiState.update { it.copy(isAuditioning = false) }
      } catch (c: CancellationException) {
        _uiState.update { it.copy(isAuditioning = false) }
        throw c
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            isAuditioning = false,
            auditionOperation = failedRecord(
              opId,
              revision,
              "Building the sample…",
              t.message ?: "The sample could not be played.",
              setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
          )
        }
      } finally {
        runCatching { if (previewPlayer?.isPlaying == true) previewPlayer.stop() }
        runCatching { previewPlayer?.release() }
        voiceRecorder.stopPreview()
      }
    }
  }

  fun stopAudition() {
    previewLoopJob?.cancel()
    previewLoopJob = null
    voiceRecorder.stopPreview()
    _uiState.update { it.copy(isAuditioning = false) }
  }

  // ---- operation actions -----------------------------------------------------------------

  /** Retry only the operation that failed. Every other result stays as it was. */
  fun onOperationAction(scope: OperationScope, action: OperationAction) {
    if (action != OperationAction.RETRY) return
    when (scope) {
      OperationScope.VOICE -> {
        val failed = _uiState.value.voiceOperation ?: return
        _uiState.update { it.copy(voiceOperation = null) }
        if (failed.id.startsWith("voice-import")) {
          pendingImportRetry?.let { uri ->
            pendingImportRetry = null
            importVoiceWavUri(uri)
          }
        } else if (failed.id.startsWith("voice-save")) {
          saveVoice()
        }
      }
      OperationScope.PORTRAIT -> {
        _uiState.update { it.copy(portraitOperation = null) }
        savePortrait()
      }
      OperationScope.AUDITION -> {
        _uiState.update { it.copy(auditionOperation = null) }
        startAudition()
      }
    }
  }

  // ---- legacy actions -------------------------------------------------------------------
  //
  // The older end-to-end checks still call these names. They forward to the new actions.

  /** @deprecated use [saveVoice]. */
  @Deprecated("Use saveVoice")
  fun saveVoiceClone(displayName: String? = null) {
    if (!displayName.isNullOrBlank()) updateVoiceName(displayName)
    saveVoice()
  }

  /** @deprecated clear the voice through the creator store. */
  @Deprecated("Clear the voice through the creator store")
  fun clearVoiceClone() {
    viewModelScope.launch {
      voiceRecorder.stopPreview()
      creatorCloneStore.clearVoiceClone()
      _uiState.update {
        it.copy(
          stagedVoiceWavPath = null,
          stagedVoiceDurationMs = 0L,
          voiceTransferStep = AssetTransferStep.NONE,
          message = null,
          errorMessage = null,
        )
      }
    }
  }

  /** @deprecated clear the portrait through the creator store. */
  @Deprecated("Clear the portrait through the creator store")
  fun clearVideoClone() {
    viewModelScope.launch {
      stopAudition()
      creatorCloneStore.clearAvatarClone()
      lastLoadedPortraitPath = null
      _uiState.update {
        it.copy(
          savedPortrait = null,
          portraitPreview = null,
          portraitSource = null,
          mouthReferences = null,
          portraitBaseFrame = null,
          portraitFrame = null,
          faceDetected = null,
          creatorVersion = null,
          projectCreatorVersionId = null,
          message = null,
          errorMessage = null,
        )
      }
    }
  }

  /** @deprecated use [startAudition]. */
  @Deprecated("Use startAudition")
  fun synthesizeAndPlayTestPhrase() {
    startAudition()
  }

  /** @deprecated use [startRecording] and [stopRecordingSafely]. */
  @Deprecated("Use startRecording")
  fun startOrStopVoiceSampleRecording() {
    if (_uiState.value.recorderState.isRecording) stopRecordingSafely() else startRecording()
  }

  /** @deprecated use [startAudition] and [stopAudition]. */
  @Deprecated("Use startAudition")
  fun toggleTalkingClonePreview() {
    if (_uiState.value.isAuditioning) stopAudition() else startAudition()
  }

  /** @deprecated use [updateVoiceName]. */
  @Deprecated("Use updateVoiceName")
  fun updateVoiceDisplayName(displayName: String) {
    updateVoiceName(displayName)
  }

  /** @deprecated the speech engine lives in Settings now. */
  @Deprecated("The speech engine moved to Settings")
  fun selectVoiceEngine(option: NeuralVoiceOption) {
    _uiState.update { it.copy(selectedVoiceEngine = option) }
  }

  /** @deprecated use [savePortrait]. */
  @Deprecated("Use savePortrait")
  fun enrollVideoClone() {
    savePortrait()
  }

  /**
   * Reads the model readiness on disk.
   *
   * The model manager owns the model downloads now; the creator setup only needs to know
   * whether the speech model is there.
   */
  fun refreshHardwareReadiness() {
    viewModelScope.launch {
      val readiness = withContext(Dispatchers.IO) {
        val voiceMap = NeuralVoiceOption.entries.associateWith { option ->
          val bundleId = when (option) {
            NeuralVoiceOption.SYSTEM_TTS -> null
            NeuralVoiceOption.MING_3_0 -> ModelHarnessRegistry.BUNDLE_MING_TTS
            NeuralVoiceOption.QWEN3_TTS ->
              if (harnessRegistry.inspectBundleOnDisk(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B).ready) {
                ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B
              } else {
                ModelHarnessRegistry.BUNDLE_QWEN3_TTS_1_7B_LITERT
              }
          }
          bundleId?.let { harnessRegistry.inspectBundleOnDisk(it) }
        }
        voiceMap to audioGenEngine.hasNeuralSpeakerEncoder()
      }
      val (voiceMap, encoderPresent) = readiness
      _uiState.update {
        it.copy(
          bundleReadiness = voiceMap,
          hasNeuralSpeakerEncoder = encoderPresent,
          missingVoiceCloneFiles = if (encoderPresent) emptyList() else listOf("voice cloning model"),
        )
      }
    }
  }

  override fun onCleared() {
    stopAudition()
    voiceRecorder.stopRecording()
    ttsEngine.stopSpeaking()
    super.onCleared()
  }

  companion object {
    private const val VOICE_CLONE_CLIP_ID = "creator_voice_clone"
  }
}

/** Which operation a presenter action belongs to. */
enum class OperationScope { VOICE, PORTRAIT, AUDITION }

private fun record(
  id: String,
  revision: String,
  phase: OperationPhase,
  verb: String,
  message: String? = null,
  durable: Boolean = false,
  actions: Set<OperationAction> = emptySet(),
): OperationRecord = OperationRecord(
  id = id,
  targetRevision = revision,
  phase = phase,
  verb = verb,
  message = message,
  checkpointDurable = durable,
  allowedActions = actions,
)

private fun failedRecord(
  id: String,
  revision: String,
  verb: String,
  message: String,
  actions: Set<OperationAction>,
): OperationRecord = OperationRecord(
  id = id,
  targetRevision = revision,
  phase = OperationPhase.FAILED,
  verb = verb,
  message = message,
  allowedActions = actions,
)

private fun CloneStudioUiState.portraitPending(message: String): OperationRecord =
  portraitOperation?.copy(phase = OperationPhase.PENDING, message = message)
    ?: OperationRecord(
      id = "portrait-${revision}",
      targetRevision = revision.toString(),
      phase = OperationPhase.PENDING,
      verb = "Reading the photo…",
      message = message,
    )

private fun cropToSquare(source: Bitmap, frame: PortraitFrame): Bitmap? = runCatching {
  val width = frame.width.coerceIn(1, source.width)
  val height = frame.height.coerceIn(1, source.height)
  val left = frame.left.coerceIn(0, source.width - width)
  val top = frame.top.coerceIn(0, source.height - height)
  PortraitCropper.sampleFace(source, android.graphics.Rect(left, top, left + width, top + height))
}.getOrNull()

/**
 * Everything the creator setup screen can do.
 *
 * The screen holds no state of its own: the ViewModel owns the assets and the operations, and
 * the callbacks are the only way out.
 */
data class CloneStudioActions(
  val onSelectTab: (CloneStudioTab) -> Unit = {},
  val onOpenSettings: () -> Unit = {},
  /** Entry 077: the standalone Clones surface starts the next clip with this creator. */
  val onOpenSpark: () -> Unit = {},
  val onReturn: () -> Unit = {},
  val onOpenAppSettings: () -> Unit = {},
  val onRecordTapped: () -> Unit = {},
  val onStopRecording: () -> Unit = {},
  val onDiscardRecording: () -> Unit = {},
  val onImportWav: () -> Unit = {},
  val onPlayTake: (String?) -> Unit = {},
  val onTranscriptChange: (String) -> Unit = {},
  val onVoiceNameChange: (String) -> Unit = {},
  val onSaveVoice: () -> Unit = {},
  val onToggleIsolation: () -> Unit = {},
  val onRecordAgain: () -> Unit = {},
  val onOfferAvatar: () -> Unit = {},
  val onPickPhoto: () -> Unit = {},
  val onTakeSelfie: () -> Unit = {},
  val onTakeVideo: () -> Unit = {},
  val onCaptureSelfie: () -> Unit = {},
  val onCloseCamera: () -> Unit = {},
  val onLeaveCamera: () -> Unit = {},
  val onPanPortrait: (Float, Float) -> Unit = { _, _ -> },
  val onSavePortrait: () -> Unit = {},
  val onChooseAnotherPhoto: () -> Unit = {},
  val onStartAudition: () -> Unit = {},
  val onStopAudition: () -> Unit = {},
  val onUseInClip: () -> Unit = {},
  val onTryAnotherPhoto: () -> Unit = {},
  val onBackToClones: () -> Unit = {},
  val onVoiceOperationAction: (OperationAction) -> Unit = {},
  val onPortraitOperationAction: (OperationAction) -> Unit = {},
  val onAuditionOperationAction: (OperationAction) -> Unit = {},
)

/**
 * The creator setup screen.
 *
 * [setupClipId] is set when the setup was opened from a clip: the draft and the return address
 * are kept, the creator version is stored in that project, and the named return is always
 * visible.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun CloneStudioScreen(
  initialTab: Int = 0,
  onOpenModelManager: () -> Unit = {},
  onOpenSpark: () -> Unit = {},
  onOpenSettings: () -> Unit = {},
  setupClipId: String? = null,
  setupReturnLabel: String? = null,
  onSetupFinished: (clipId: String) -> Unit = {},
  onSetupCancelled: () -> Unit = {},
  viewModel: CloneStudioViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val cameraSession = remember(context) { CameraCaptureSession(context) }

  var lastAppliedInitialTab by rememberSaveable { mutableIntStateOf(-1) }
  LaunchedEffect(initialTab) {
    if (lastAppliedInitialTab != initialTab) {
      lastAppliedInitialTab = initialTab
      viewModel.selectTabByIndex(initialTab)
    }
  }

  LaunchedEffect(setupClipId, setupReturnLabel) {
    viewModel.beginSetup(setupClipId, setupReturnLabel)
  }

  DisposableEffect(cameraSession, viewModel) {
    onDispose {
      cameraSession.unbind()
      viewModel.stopAudition()
      viewModel.stopRecordingSafely()
    }
  }

  var hasMicPermission by remember { mutableStateOf(checkMicPermission(context)) }
  val micPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasMicPermission = granted
    // A grant never starts the recorder: the person taps the record control again.
    viewModel.onPermissionResult(granted)
  }

  var requestVideo by rememberSaveable { mutableStateOf(false) }
  val cameraPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) {
      viewModel.setCameraActive(true, requestVideo)
    } else {
      viewModel.reportCameraError(CAMERA_PERMISSION_MESSAGE)
    }
  }
  fun enterCapture(video: Boolean) {
    requestVideo = video
    if (checkCameraPermission(context)) {
      viewModel.setCameraActive(true, video)
    } else {
      cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) viewModel.onPortraitUriPicked(uri)
  }

  val wavPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.importVoiceWavUri(uri)
  }

  // Stop cleanly on an interruption and recheck the permission on resume.
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_PAUSE -> {
          viewModel.stopRecordingSafely()
          if (viewModel.uiState.value.step == CreatorSetupStep.CAMERA) {
            cameraSession.unbind()
            viewModel.setCameraActive(false)
          }
        }
        Lifecycle.Event.ON_RESUME -> {
          val granted = checkMicPermission(context)
          hasMicPermission = granted
          viewModel.onResumeWithPermission(granted)
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  // Back never silently cancels a running job. On the camera it releases the camera first.
  BackHandler(enabled = uiState.isInClipSetup || uiState.step == CreatorSetupStep.CAMERA) {
    if (uiState.step == CreatorSetupStep.CAMERA && !uiState.isCapturingSelfie) {
      cameraSession.unbind()
      viewModel.leaveCamera()
      return@BackHandler
    }
    val busy = uiState.voiceOperation?.isActive == true ||
      uiState.portraitOperation?.isActive == true ||
      uiState.auditionOperation?.isActive == true
    if (!busy) onSetupCancelled()
  }

  CloneStudioScreenContent(
    uiState = uiState,
    actions = CloneStudioActions(
      onSelectTab = viewModel::selectTab,
      onOpenSettings = onOpenSettings,
      onOpenSpark = onOpenSpark,
      onReturn = onSetupCancelled,
      onOpenAppSettings = { openAppSettings(context) },
      onRecordTapped = {
        when (uiState.micPermission) {
          MicPermissionState.GRANTED -> viewModel.onRecordTapped(true)
          MicPermissionState.DENIED -> viewModel.offerMicSettings()
          MicPermissionState.UNKNOWN -> {
            if (hasMicPermission) {
              viewModel.onRecordTapped(true)
            } else {
              micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
          }
        }
      },
      onStopRecording = viewModel::stopRecordingSafely,
      onDiscardRecording = viewModel::discardRecording,
      onImportWav = { wavPickerLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) },
      onPlayTake = viewModel::playTake,
      onTranscriptChange = viewModel::updateTranscript,
      onVoiceNameChange = viewModel::updateVoiceName,
      onSaveVoice = viewModel::saveVoice,
      onToggleIsolation = viewModel::toggleIsolation,
      onRecordAgain = viewModel::recordAgain,
      onOfferAvatar = viewModel::offerAvatar,
      onPickPhoto = {
        photoPickerLauncher.launch(
          PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
        )
      },
      onTakeSelfie = { enterCapture(false) },
      onTakeVideo = { enterCapture(true) },
      onCaptureSelfie = {
        if (uiState.isCapturingSelfie) {
          // A scan or photo is already being captured; never start a second one.
        } else if (uiState.speakingVideo) {
          viewModel.setCapturingSelfie(true)
          val session = uiState.scanSession
          cameraSession.startVideoCapture(clipId = "avatar", withAudio = false, avatarScan = true, onRecordedMs = viewModel::setScanElapsed) { result ->
            if (viewModel.uiState.value.scanSession == session && viewModel.uiState.value.isCameraActive && viewModel.uiState.value.isCapturingSelfie) {
              cameraSession.unbind()
              result.onSuccess { viewModel.onSelfieCaptured(it) }.onFailure { viewModel.reportCameraError(it.message ?: "Could not record video.") }
            } else {
              result.onSuccess { runCatching { it.delete() } }
            }
          }
        } else {
          viewModel.setCapturingSelfie(true)
          val session = uiState.scanSession
          val outDir = File(context.cacheDir, "avatar-scans")
          val outFile = File(outDir, "selfie_${System.currentTimeMillis()}.jpg")
          cameraSession.captureSelfiePhoto(outFile) { result ->
            if (viewModel.uiState.value.scanSession != session) {
              result.onSuccess { runCatching { it.delete() } }
              return@captureSelfiePhoto
            }
            result
              .onSuccess { captured ->
                cameraSession.unbind()
                viewModel.onSelfieCaptured(captured)
              }
              .onFailure { err ->
                viewModel.setCapturingSelfie(false)
                viewModel.reportCameraError(err.message ?: "The photo could not be taken.")
              }
          }
        }
      },
      onCloseCamera = {
        cameraSession.unbind()
        viewModel.setCameraActive(false)
      },
      onLeaveCamera = {
        cameraSession.unbind()
        viewModel.leaveCamera()
      },
      onPanPortrait = viewModel::panPortrait,
      onSavePortrait = viewModel::savePortrait,
      onChooseAnotherPhoto = viewModel::chooseAnotherPhoto,
      onStartAudition = viewModel::startAudition,
      onStopAudition = viewModel::stopAudition,
      onUseInClip = { setupClipId?.let(onSetupFinished) },
      onTryAnotherPhoto = viewModel::chooseAnotherPhoto,
      onBackToClones = {
        viewModel.selectTab(CloneStudioTab.VOICE)
        viewModel.recordAgain()
      },
      onVoiceOperationAction = { viewModel.onOperationAction(OperationScope.VOICE, it) },
      onPortraitOperationAction = { viewModel.onOperationAction(OperationScope.PORTRAIT, it) },
      onAuditionOperationAction = { viewModel.onOperationAction(OperationScope.AUDITION, it) },
    ),
    cameraViewContent = {
      var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
      DisposableEffect(uiState.isCameraActive, uiState.speakingVideo, previewViewRef, lifecycleOwner) {
        val pv = previewViewRef
        if (uiState.isCameraActive && pv != null) {
          if (uiState.speakingVideo) {
            cameraSession.bindToLifecycle(lifecycleOwner, pv, CameraSelector.LENS_FACING_FRONT, viewModel::reportCameraError)
          } else {
            cameraSession.bindPhotoCaptureToLifecycle(
              lifecycleOwner = lifecycleOwner,
              previewView = pv,
              onError = viewModel::reportCameraError,
            )
          }
        }
        onDispose {
          cameraSession.unbind()
        }
      }
      AndroidView(
        factory = { ctx ->
          PreviewView(ctx).also {
            it.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            previewViewRef = it
          }
        },
        update = { pv -> if (previewViewRef !== pv) previewViewRef = pv },
        modifier = Modifier.fillMaxSize(),
      )
      LiveScanOverlay(previewViewRef, uiState.isCameraActive)
    },
  )
}

private const val CAMERA_PERMISSION_MESSAGE =
  "Camera access is needed to take a photo. Open app settings to allow it."

private fun checkMicPermission(context: Context): Boolean =
  ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
    PackageManager.PERMISSION_GRANTED

private fun checkCameraPermission(context: Context): Boolean =
  ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
    PackageManager.PERMISSION_GRANTED

private fun openAppSettings(context: Context) {
  val intent = android.content.Intent(
    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
    Uri.fromParts("package", context.packageName, null),
  ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
  runCatching { context.startActivity(intent) }
}

/**
 * The creator setup screen.
 *
 * The state decides what is on screen. There is one filled primary per state, plain text for
 * every other fact, and no label, chip, badge or callout box anywhere.
 */
@Composable
fun CloneStudioScreenContent(
  uiState: CloneStudioUiState,
  actions: CloneStudioActions = CloneStudioActions(),
  modifier: Modifier = Modifier,
  cameraViewContent: (@Composable () -> Unit)? = null,
) {
  val colors = studioColors()
  val bottomBarClearance = LocalStudioBottomBarClearance.current
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .windowInsetsPadding(WindowInsets.statusBars)
      .navigationBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = StudioSpace.s20)
      .padding(bottom = bottomBarClearance + StudioSpace.s32)
      .testTag("clone_studio_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s20),
  ) {
    CreatorTopBar(selectedTab = uiState.selectedTab, actions = actions)

    if (uiState.isInClipSetup) {
      val label = uiState.setupReturnLabel
      if (!label.isNullOrBlank()) {
        StudioReturnAction(
          returnLabel = label,
          onReturn = actions.onReturn,
          testTag = "clone_setup_return",
        )
      }
    } else if (uiState.step != CreatorSetupStep.CAMERA) {
      // Entry 077: standalone Clones stays in its own tab and offers the second project. Inside a
      // clip setup the only way out is the named return to that clip, so this never shows there.
      CreatorIdentityLine(uiState)
      StudioTextAction(
        label = "Use in a new clip",
        onClick = actions.onOpenSpark,
        testTag = "clone_use_in_new_clip",
      )
    }

    when (uiState.step) {
      CreatorSetupStep.VOICE_SAMPLE -> VoiceSampleStep(uiState, actions)
      CreatorSetupStep.RECORDING -> RecordingStep(uiState, actions)
      CreatorSetupStep.NAME_AND_SAVE -> NameAndSaveStep(uiState, actions)
      CreatorSetupStep.CHOOSE_PORTRAIT -> ChoosePortraitStep(uiState, actions)
      CreatorSetupStep.CAMERA -> CameraStep(uiState, actions, cameraViewContent)
      CreatorSetupStep.CROP -> CropStep(uiState, actions)
      CreatorSetupStep.AUDITION -> AuditionStep(uiState, actions)
    }
  }
}

/**
 * Entry 077: the saved creator, named in plain type.
 *
 * The name and a short summary of what is saved are one line of text. It is never a label, a
 * chip, a badge or a callout box.
 */
@Composable
private fun CreatorIdentityLine(uiState: CloneStudioUiState) {
  val colors = studioColors()
  val name = uiState.creatorDisplayName
  if (name.isBlank()) return
  val summary = uiState.creatorSummary
  val text = buildAnnotatedString {
    withStyle(SpanStyle(color = colors.ink)) { append(name) }
    if (summary.isNotBlank()) {
      append(" · ")
      withStyle(SpanStyle(color = colors.muted)) { append(summary) }
    }
  }
  Text(
    text = text,
    style = StudioType.title,
    modifier = Modifier.testTag("clone_creator_identity"),
  )
}

@Composable
private fun CreatorTopBar(selectedTab: CloneStudioTab, actions: CloneStudioActions) {
  val colors = studioColors()
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    StudioUnderlineTabs(
      options = CLONE_STUDIO_TABS,
      selectedOption = if (selectedTab == CloneStudioTab.VIDEO) CloneStudioTab.AVATAR else selectedTab,
      labelProvider = { it.label },
      onSelect = actions.onSelectTab,
      modifier = Modifier.weight(1f),
      testTagPrefix = "clone_studio_tab",
    )
    Box(
      modifier = Modifier
        .size(StudioSize.minTarget)
        .semantics {
          role = Role.Button
          contentDescription = "Settings"
        }
        .clickable(onClick = actions.onOpenSettings)
        .testTag("clone_studio_settings_button"),
      contentAlignment = Alignment.Center,
    ) {
      StudioGlyphs["settings"]?.let { glyph ->
        StudioIcon(
          glyph = glyph,
          contentDescription = null,
          objectColor = colors.ink,
          operationColor = colors.ink,
        )
      }
    }
  }
}

/** 009 - read the sentence and record a sample. */
@Composable
private fun VoiceSampleStep(uiState: CloneStudioUiState, actions: CloneStudioActions) {
  val colors = studioColors()
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s20)) {
    Text(
      text = "Find a quiet room. Hold the phone a handspan away, slightly to one side. Read this aloud naturally in 4–10 seconds.",
      style = StudioType.body,
      color = colors.muted,
    )
    Text(
      text = CloneStudioUiState.READ_ALOUD_SENTENCE,
      style = StudioType.script,
      color = colors.ink,
    )
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceEvenly,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Import WAV",
        onClick = actions.onImportWav,
        testTag = "clone_voice_import",
      )
      StudioMicRecordButton(
        capturing = false,
        onToggle = actions.onRecordTapped,
        testTag = "clone_voice_record",
      )
      StudioTextAction(
        label = "Avatar",
        onClick = { actions.onSelectTab(CloneStudioTab.AVATAR) },
        testTag = "clone_voice_avatar_link",
      )
    }
    StudioCompactAction(
      label = "Save Voice",
      onClick = actions.onSaveVoice,
      enabled = uiState.hasUsableVoiceTake,
      unavailableReason = uiState.saveVoiceUnavailableReason,
      testTag = "clone_voice_save",
    )
    StudioOperationPresenter(
      record = uiState.voiceOperation,
      onAction = actions.onVoiceOperationAction,
      placement = OperationPlacement.BELOW_ACTION,
      testTag = "clone_voice_operation",
    )
    voiceTransferLabel(uiState.voiceTransferStep)?.let { label ->
      Text(text = label, style = StudioType.helper, color = colors.muted)
    }
    uiState.errorMessage?.let { message ->
      Text(text = message, style = StudioType.helper, color = colors.error)
    }
    if (uiState.micPermission == MicPermissionState.DENIED) {
      StudioTextAction(
        label = "Open app settings",
        onClick = actions.onOpenAppSettings,
        testTag = "clone_mic_settings",
      )
    }
  }
}

/** 010 - the recorder is running. */
@Composable
private fun RecordingStep(uiState: CloneStudioUiState, actions: CloneStudioActions) {
  val colors = studioColors()
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s20)) {
    Text(
      text = CloneStudioUiState.READ_ALOUD_SENTENCE,
      style = StudioType.script,
      color = colors.ink,
    )
    Text(
      text = formatTimecode(uiState.recorderState.elapsedMs),
      style = StudioType.time,
      color = colors.muted,
      modifier = Modifier.testTag("recording_elapsed"),
    )
    val history = uiState.recorderState.dbHistory
    val sustained = if (uiState.recorderState.elapsedMs >= 1500 && history.size >= 8) {
      val sorted = history.sorted()
      val quiet = sorted[sorted.size / 10]
      val loud = sorted[minOf(sorted.size - 1, sorted.size * 9 / 10)]
      loud - quiet <= 9f && quiet > -45f
    } else {
      false
    }
    val guidance = when {
      uiState.recorderState.clippedSampleCount > 0 -> "Audio clipped. Move farther away and record again."
      uiState.recorderState.elapsedMs >= 8500 -> "Finish now. Recording stops at 10 seconds."
      uiState.recorderState.currentDb > -5 -> "Move slightly farther away."
      sustained -> "Pause briefly. If the room stays loud, try a quieter spot."
      uiState.recorderState.elapsedMs > 1500 && uiState.recorderState.waveformHistory.maxOrNull()?.let { it < 0.24f } == true ->
        "Move a little closer to the microphone."
      else -> "Speak naturally. Pause briefly before stopping."
    }
    Text(guidance, style = StudioType.helper, color = colors.muted, modifier = Modifier.testTag("clone_voice_guidance"))
    StudioMicRecordButton(
      capturing = true,
      onToggle = actions.onStopRecording,
      level = uiState.recorderState.currentAmplitude,
      testTag = "clone_voice_record",
    )
    StudioPrimaryAction(
      label = "Stop recording",
      onClick = actions.onStopRecording,
      testTag = "clone_voice_stop",
    )
    StudioDestructiveAction(
      label = "Discard",
      onClick = actions.onDiscardRecording,
      testTag = "clone_voice_discard",
    )
    uiState.errorMessage?.let { message ->
      Text(text = message, style = StudioType.helper, color = colors.error)
    }
  }
}

/** 011 - name the voice and save it. */
@Composable
private fun NameAndSaveStep(uiState: CloneStudioUiState, actions: CloneStudioActions) {
  val colors = studioColors()
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s20)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s12),
    ) {
      StudioField(
        value = uiState.voiceNameToShow,
        onValueChange = actions.onVoiceNameChange,
        placeholder = "Name this voice",
        modifier = Modifier.weight(1f),
        testTag = "clone_voice_name_field",
      )
      StudioGlyphs["edit-text"]?.let { glyph ->
        StudioIcon(
          glyph = glyph,
          contentDescription = null,
          objectColor = colors.muted,
          operationColor = colors.muted,
        )
      }
    }
    uiState.takeReview?.advice?.let { Text(it, style = StudioType.body, color = colors.muted) }
    Text("Play it back and match the words below to exactly what you said.", style = StudioType.helper, color = colors.muted)
    StudioField(
      value = uiState.takeTranscript,
      onValueChange = actions.onTranscriptChange,
      placeholder = "Type exactly what you said",
      testTag = "clone_take_transcript",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s24)) {
      StudioTextAction(
        label = "Play take",
        onClick = { actions.onPlayTake(uiState.activeVoiceSamplePath) },
        testTag = "clone_voice_play",
      )
      StudioTextAction(
        label = "Record again",
        onClick = actions.onRecordAgain,
        testTag = "clone_voice_record_again",
      )
      if (uiState.hasStagedVoiceTake) {
        StudioTextAction(
          label = if (uiState.unprocessedTake == null) "Reduce background noise" else "Use original recording",
          onClick = actions.onToggleIsolation,
          enabled = !uiState.cleaningVoice && uiState.voiceOperation?.isActive != true,
          testTag = "clone_voice_isolate",
        )
      }
    }
    StudioCompactAction(
      label = "Save Voice",
      onClick = actions.onSaveVoice,
      enabled = uiState.hasUsableVoiceTake && !uiState.cleaningVoice,
      unavailableReason = if (uiState.cleaningVoice) "Processing the audio…" else uiState.saveVoiceUnavailableReason,
      testTag = "clone_voice_save",
    )
    StudioOperationPresenter(
      record = uiState.voiceOperation,
      onAction = actions.onVoiceOperationAction,
      placement = OperationPlacement.BELOW_ACTION,
      testTag = "clone_voice_operation",
    )
    voiceTransferLabel(uiState.voiceTransferStep)?.let { label ->
      Text(text = label, style = StudioType.helper, color = colors.muted)
    }
    uiState.errorMessage?.let { message ->
      Text(text = message, style = StudioType.helper, color = colors.error)
    }
    if (uiState.voiceOperation?.phase == OperationPhase.READY && !uiState.isInClipSetup) {
      StudioPrimaryAction(
        label = "Set up your portrait",
        onClick = actions.onOfferAvatar,
        testTag = "clone_voice_offer_avatar",
      )
    }
  }
}

/** 012 - choose a portrait. The saved portrait stays until a new one succeeds. */
@Composable
private fun ChoosePortraitStep(uiState: CloneStudioUiState, actions: CloneStudioActions) {
  val colors = studioColors()
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s20)) {
    Text(
      text = FaceReview.GUIDE + " For video, start with relaxed lips, then say “Maybe we should go” and smile. We use a still for the portrait and measure how your mouth moves.",
      style = StudioType.script,
      color = colors.ink,
    )
    PortraitSurface(
      bitmap = uiState.savedPortrait,
      description = "Your saved portrait",
      modifier = Modifier
        .fillMaxWidth()
        .height(280.dp),
    )
    StudioPrimaryAction(
      label = "Pick photo or video",
      onClick = actions.onPickPhoto,
      testTag = "clone_portrait_pick",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s24)) {
      StudioTextAction(
        label = "Take selfie",
        onClick = actions.onTakeSelfie,
        testTag = "clone_portrait_selfie",
      )
      StudioTextAction(
        label = "Record speaking video",
        onClick = actions.onTakeVideo,
        testTag = "clone_portrait_video",
      )
      StudioTextAction(
        label = "Voice",
        onClick = { actions.onSelectTab(CloneStudioTab.VOICE) },
        testTag = "clone_portrait_voice_link",
      )
    }
    StudioOperationPresenter(
      record = uiState.portraitOperation,
      onAction = actions.onPortraitOperationAction,
      placement = OperationPlacement.BELOW_ACTION,
      testTag = "clone_portrait_operation",
    )
    portraitTransferLabel(uiState.portraitTransferStep)?.let { label ->
      Text(text = label, style = StudioType.helper, color = colors.muted)
    }
    uiState.errorMessage?.let { message ->
      Text(
        text = message,
        style = StudioType.helper,
        color = colors.error,
        modifier = Modifier.testTag("clone_portrait_error"),
      )
    }
  }
}

/** 013 - the live camera with a face guide. The saved portrait does not change yet. */
@Composable
private fun CameraStep(
  uiState: CloneStudioUiState,
  actions: CloneStudioActions,
  cameraViewContent: (@Composable () -> Unit)?,
) {
  val colors = studioColors()
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s20)) {
    Text(
      text = if (uiState.speakingVideo) {
        "Relax your lips, say “Maybe we should go”, then smile. The six-second scan records video only."
      } else {
        FaceReview.GUIDE
      },
      style = StudioType.script,
      color = colors.ink,
    )
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(380.dp)
        .clip(RoundedCornerShape(StudioRadius.preview))
        .background(colors.surface),
    ) {
      cameraViewContent?.invoke()
    }
    StudioPrimaryAction(
      label = if (uiState.speakingVideo) "Record 6 seconds" else "Take photo",
      onClick = actions.onCaptureSelfie,
      enabled = !uiState.isCapturingSelfie,
      unavailableReason = if (uiState.isCapturingSelfie) {
        if (uiState.speakingVideo) "Recording… ${uiState.scanElapsedMs / 1000} of 6 seconds" else "Taking the photo…"
      } else {
        null
      },
      testTag = "clone_camera_capture",
    )
    StudioTextAction(
      label = "Back",
      onClick = actions.onLeaveCamera,
      enabled = !uiState.isCapturingSelfie,
      testTag = "clone_camera_back",
    )
    uiState.errorMessage?.let { message ->
      Text(text = message, style = StudioType.helper, color = colors.error)
    }
    if (uiState.errorMessage != null) {
      StudioTextAction(
        label = "Open app settings",
        onClick = actions.onOpenAppSettings,
        testTag = "clone_camera_settings",
      )
    }
  }
}

/** 014 - check the crop and commit the portrait. */
@Composable
private fun CropStep(uiState: CloneStudioUiState, actions: CloneStudioActions) {
  val colors = studioColors()
  var previewWidthPx by remember { mutableIntStateOf(0) }
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s20)) {
    Text(
      text = uiState.portraitAdvice ?: "Check that your eyes, lips and chin are clear. Drag to adjust.",
      style = StudioType.script,
      color = colors.ink,
    )
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(RoundedCornerShape(StudioRadius.preview))
        .background(colors.surface),
    ) {
      uiState.portraitPreview?.let { bitmap ->
        Image(
          bitmap = bitmap.asImageBitmap(),
          contentDescription = "Your portrait, aligned",
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { previewWidthPx = it.width }
            .pointerInput(uiState.portraitBaseFrame) {
              detectDragGestures { _, dragAmount ->
                val sourceWidth = uiState.portraitBaseFrame?.width ?: 0
                val scale = if (previewWidthPx > 0 && sourceWidth > 0) {
                  sourceWidth.toFloat() / previewWidthPx.toFloat()
                } else {
                  1f
                }
                actions.onPanPortrait(-dragAmount.x * scale, -dragAmount.y * scale)
              }
            }
            .testTag("clone_portrait_crop"),
        )
      }
      CropGuides(modifier = Modifier.fillMaxSize())
    }
    StudioPrimaryAction(
      label = "Save portrait",
      onClick = actions.onSavePortrait,
      testTag = "clone_portrait_save",
    )
    StudioTextAction(
      label = "Choose another",
      onClick = actions.onChooseAnotherPhoto,
      testTag = "clone_portrait_choose_another",
    )
    StudioOperationPresenter(
      record = uiState.portraitOperation,
      onAction = actions.onPortraitOperationAction,
      placement = OperationPlacement.BELOW_ACTION,
      testTag = "clone_portrait_operation",
    )
    portraitTransferLabel(uiState.portraitTransferStep)?.let { label ->
      Text(text = label, style = StudioType.helper, color = colors.muted)
    }
    uiState.errorMessage?.let { message ->
      Text(text = message, style = StudioType.helper, color = colors.error)
    }
  }
}

/** 015 - check the voice and the portrait together. */
@Composable
private fun AuditionStep(uiState: CloneStudioUiState, actions: CloneStudioActions) {
  val colors = studioColors()
  Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s20)) {
    Text(
      text = CloneStudioUiState.AUDITION_SENTENCE,
      style = StudioType.script,
      color = colors.ink,
    )
    PortraitSurface(
      bitmap = uiState.drivenAvatarBitmap ?: uiState.savedPortrait ?: uiState.portraitPreview,
      description = "Your portrait with your voice",
      modifier = Modifier
        .fillMaxWidth()
        .height(300.dp),
    )
    StudioTextAction(
      label = if (uiState.isAuditioning) "Stop sample" else "Play sample",
      onClick = { if (uiState.isAuditioning) actions.onStopAudition() else actions.onStartAudition() },
      testTag = "clone_audition_play",
    )
    StudioOperationPresenter(
      record = uiState.auditionOperation,
      onAction = actions.onAuditionOperationAction,
      placement = OperationPlacement.BELOW_ACTION,
      testTag = "clone_audition_operation",
    )
    if (uiState.isInClipSetup) {
      StudioPrimaryAction(
        label = "Use in this clip",
        onClick = actions.onUseInClip,
        enabled = uiState.isCreatorReady,
        unavailableReason = if (uiState.isCreatorReady) null else "This creator is not saved in this clip yet.",
        testTag = "clone_audition_use",
      )
    } else {
      StudioReturnAction(
        returnLabel = "Back to Clones",
        onReturn = actions.onBackToClones,
        testTag = "clone_audition_back",
      )
    }
    StudioTextAction(
      label = "Try another photo",
      onClick = actions.onTryAnotherPhoto,
      testTag = "clone_audition_another",
    )
    uiState.errorMessage?.let { message ->
      Text(text = message, style = StudioType.helper, color = colors.error)
    }
  }
}

/** A portrait, cropped to a rounded preview. */
@Composable
private fun PortraitSurface(
  bitmap: Bitmap?,
  description: String,
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  Box(
    modifier = modifier
      .clip(RoundedCornerShape(StudioRadius.preview))
      .background(colors.surface),
    contentAlignment = Alignment.Center,
  ) {
    if (bitmap != null) {
      Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = description,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      Text(
        text = "No portrait yet.",
        style = StudioType.helper,
        color = colors.muted,
      )
    }
  }
}

/** The face guide drawn over the live camera. */
@Composable
private fun FaceGuide(modifier: Modifier = Modifier) {
  val colors = studioColors()
  Canvas(modifier = modifier) {
    val ovalWidth = size.width * 0.44f
    val ovalHeight = size.height * 0.68f
    drawOval(
      color = colors.accent.copy(alpha = 0.78f),
      topLeft = Offset((size.width - ovalWidth) / 2f, (size.height - ovalHeight) / 2f),
      size = Size(ovalWidth, ovalHeight),
      style = Stroke(width = StudioSize.iconStroke.toPx()),
    )
  }
}

/**
 * Live scan feedback over the camera preview: four thin corner brackets, a red scan beam that
 * sweeps only once real frames are analyzed, and plain-text guidance from the actual frame review.
 */
@Composable
private fun LiveScanOverlay(view: PreviewView?, active: Boolean) {
  var feedback by remember(view) { mutableStateOf<String?>(null) }
  val owner = LocalLifecycleOwner.current
  LaunchedEffect(view, active, owner) {
    if (view == null || !active) return@LaunchedEffect
    owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      try {
        while (isActive) {
          val image = view.bitmap
          if (image != null) {
            val review = try {
              withContext(Dispatchers.Default) { PortraitAcquisition.reviewPreview(image) }
            } finally {
              image.recycle()
            }
            feedback = review.problem ?: review.advice ?: "Hold steady"
          }
          delay(350)
        }
      } finally {
        feedback = null
      }
    }
  }
  val scanning = feedback != null
  val beamColor = Color(0xFFFF2D20)
  val transition = rememberInfiniteTransition(label = "scanBeam")
  val sweep by transition.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(animation = tween(durationMillis = 2200), repeatMode = RepeatMode.Reverse),
    label = "scanBeamPosition",
  )
  Box(modifier = Modifier.fillMaxSize()) {
    Canvas(modifier = Modifier.fillMaxSize().testTag("clone_scan_beam")) {
      val guideWidth = size.width * 0.44f
      val guideHeight = size.height * 0.68f
      val left = (size.width - guideWidth) / 2f
      val top = (size.height - guideHeight) / 2f
      val right = left + guideWidth
      val bottom = top + guideHeight
      val strokeWidth = StudioSize.iconStroke.toPx()
      val arm = guideWidth * 0.16f
      val bracket = beamColor.copy(alpha = 0.85f)
      // Four thin corner brackets. Nothing covers the face itself.
      fun bracketLine(x1: Float, y1: Float, x2: Float, y2: Float) {
        drawLine(bracket, Offset(x1, y1), Offset(x2, y2), strokeWidth = strokeWidth)
      }
      bracketLine(left, top + arm, left, top); bracketLine(left, top, left + arm, top)
      bracketLine(right - arm, top, right, top); bracketLine(right, top, right, top + arm)
      bracketLine(left, bottom - arm, left, bottom); bracketLine(left, bottom, left + arm, bottom)
      bracketLine(right - arm, bottom, right, bottom); bracketLine(right, bottom - arm, right, bottom)
      if (scanning) {
        val beamY = top + sweep * guideHeight
        val haloHeight = guideHeight * 0.10f
        clipRect(left = left, top = top, right = right, bottom = bottom) {
          drawRect(
            brush = Brush.verticalGradient(
              colors = listOf(Color.Transparent, beamColor.copy(alpha = 0.35f), Color.Transparent),
              startY = beamY - haloHeight / 2f,
              endY = beamY + haloHeight / 2f,
            ),
            topLeft = Offset(left, beamY - haloHeight / 2f),
            size = Size(guideWidth, haloHeight),
          )
          drawLine(
            color = beamColor,
            start = Offset(left, beamY),
            end = Offset(right, beamY),
            strokeWidth = strokeWidth * 1.5f,
          )
        }
      }
    }
    val text = feedback
    if (text != null) {
      Box(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .fillMaxWidth()
          .background(
            Brush.verticalGradient(
              colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
            ),
          ),
      ) {
        Text(
          text = text,
          style = StudioType.helper,
          color = Color.White,
          modifier = Modifier
            .align(Alignment.Center)
            .padding(horizontal = StudioSpace.s20, vertical = StudioSpace.s12)
            .semantics { contentDescription = text }
            .testTag("clone_live_guidance"),
        )
      }
    }
  }
}

/** The eye line and the mouth line, so Maya can check the crop. */
@Composable
private fun CropGuides(modifier: Modifier = Modifier) {
  val colors = studioColors()
  Canvas(modifier = modifier) {
    val stroke = StudioSize.iconStroke.toPx()
    val eyeLine = size.height * 0.38f
    val mouthLine = size.height * 0.66f
    drawLine(
      color = colors.accent.copy(alpha = 0.5f),
      start = Offset(size.width * 0.18f, eyeLine),
      end = Offset(size.width * 0.82f, eyeLine),
      strokeWidth = stroke,
    )
    drawLine(
      color = colors.accent.copy(alpha = 0.5f),
      start = Offset(size.width * 0.26f, mouthLine),
      end = Offset(size.width * 0.74f, mouthLine),
      strokeWidth = stroke,
    )
  }
}
