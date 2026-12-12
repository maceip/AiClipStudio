package com.clipstudio.previews

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import com.clipstudio.core.data.db.StudioSeedCatalog
import com.clipstudio.core.designsystem.components.StudioLiquidGlassDock
import com.clipstudio.core.designsystem.components.StudioNavDestinationItem
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.media.audio.VoiceRecorderState
import com.clipstudio.core.media.player.ClipPlayerState
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.ml.update.AppUpdateReleaseInfo
import com.clipstudio.core.ml.update.AppUpdateState
import com.clipstudio.core.model.AudioGenEngineState
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.BundleDiskStatus
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.DittoSubgraphSlot
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportJobRecord
import com.clipstudio.core.model.ExportJobStatus
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmEngineMode
import com.clipstudio.core.model.LlmEngineState
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StorageQuotaInfo
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import com.clipstudio.core.model.TrimRange
import com.clipstudio.core.model.VideoAvatarHarnessState
import com.clipstudio.feature.editor.AvatarPreviewScreenContent
import com.clipstudio.feature.editor.AvatarPreviewUiState
import com.clipstudio.feature.editor.BrollLibraryScreenContent
import com.clipstudio.feature.editor.BrollLibraryUiState
import com.clipstudio.feature.editor.CloneStudioActions
import com.clipstudio.feature.editor.CloneStudioScreenContent
import com.clipstudio.feature.editor.CloneStudioTab
import com.clipstudio.feature.editor.CloneStudioUiState
import com.clipstudio.feature.editor.ClipEditorTools
import com.clipstudio.feature.editor.EditorExportSheet
import com.clipstudio.feature.editor.ExportReturnUiState
import com.clipstudio.feature.editor.ExportSession
import com.clipstudio.feature.editor.SpeechEditingScreenContent
import com.clipstudio.feature.editor.SpeechEditingSession
import com.clipstudio.feature.editor.SpeechEditingStep
import com.clipstudio.feature.editor.SpeechEditingUiState
import com.clipstudio.feature.editor.SpeechSentence
import com.clipstudio.feature.editor.SpeechTake
import com.clipstudio.feature.editor.TakeOrigin
import com.clipstudio.feature.editor.TakeStatus
import com.clipstudio.feature.editor.NeuralVoiceOption
import com.clipstudio.feature.editor.R as EditorR
import com.clipstudio.feature.editor.VoiceRecordScreenContent
import com.clipstudio.feature.editor.VoiceRecordUiState
import com.clipstudio.feature.library.LibraryScreenContent
import com.clipstudio.feature.library.LibraryUiState
import com.clipstudio.feature.render.RenderQueueScreenContent
import com.clipstudio.feature.render.RenderQueueSession
import com.clipstudio.feature.render.RenderQueueStep
import com.clipstudio.feature.settings.ModelManagerScreenContent
import com.clipstudio.feature.settings.ModelManagerUiState
import com.clipstudio.feature.settings.SettingsScreenContent
import com.clipstudio.feature.spark.SparkScreenContent
import com.clipstudio.feature.spark.SparkUiState
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.io.File

private const val JOURNEY_TYPED_PROMPT =
  "Evening commuter trains now run strictly on banked midday solar power."

private data class JourneyDiskArtifacts(
  val voiceRefWav: File,
  val mingVoiceBin: File,
  val beatWavs: List<File>,
  val renderedMp4: File,
)

private object JourneyPreviewDisk {
  val files: JourneyDiskArtifacts by lazy {
    val root = File(System.getProperty("java.io.tmpdir"), "aiclipstudio_journey_preview_cache").apply {
      mkdirs()
    }
    val voiceDir = File(root, "voice").apply { mkdirs() }
    val voiceRefWav = File(voiceDir, "ref_44k.wav").apply {
      if (!isFile || length() < 128L) writeBytes(ByteArray(512) { (it % 97).toByte() })
    }
    val mingVoiceBin = File(voiceDir, "ming_voice.bin").apply {
      if (!isFile || length() < 64L) writeBytes(ByteArray(256) { 1 })
    }
    File(voiceDir, "ming_voice.txt").apply {
      if (!isFile) writeText(CloneStudioUiState.DEFAULT_CALIBRATION_SCRIPT)
    }
    val beatWavs = (1..4).map { idx ->
      File(root, "beat_$idx.wav").apply {
        if (!isFile || length() < 128L) writeBytes(ByteArray(1024) { (idx + it).toByte() })
      }
    }
    val renderedMp4 = File(root, "evening_solar_trains_1080p.mp4").apply {
      if (!isFile || length() < 1_048_576L) {
        writeBytes(ByteArray(4_400_000) { (it % 251).toByte() })
      }
    }
    JourneyDiskArtifacts(
      voiceRefWav = voiceRefWav,
      mingVoiceBin = mingVoiceBin,
      beatWavs = beatWavs,
      renderedMp4 = renderedMp4,
    )
  }
}

@Composable
private fun JourneyThemeShell(
  showDockTab: String? = null,
  content: @Composable () -> Unit,
) {
  ClipStudioTheme(
    themeMode = ThemeMode.DARK,
    dynamicColor = false,
    motionPreference = MotionPreference.EXPRESSIVE,
  ) {
    if (showDockTab == null) {
      content()
    } else {
      val backdrop = rememberLayerBackdrop()
      val destinations = remember {
        listOf(
          StudioNavDestinationItem(
            id = "SPARK",
            label = "Spark",
            selectedIcon = Icons.Filled.AutoAwesome,
            unselectedIcon = Icons.Outlined.AutoAwesome,
            testTag = "nav_tab_spark",
          ),
          StudioNavDestinationItem(
            id = "CLONES",
            label = "Clones",
            selectedIcon = Icons.Filled.FaceRetouchingNatural,
            unselectedIcon = Icons.Outlined.FaceRetouchingNatural,
            testTag = "nav_tab_clones",
          ),
          StudioNavDestinationItem(
            id = "RENDER",
            label = "Render",
            selectedIcon = Icons.Filled.MovieCreation,
            unselectedIcon = Icons.Outlined.MovieCreation,
            testTag = "nav_tab_render",
          ),
        )
      }
      Box(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().layerBackdrop(backdrop)) {
          content()
        }
        StudioLiquidGlassDock(
          destinations = destinations,
          selectedId = showDockTab,
          onSelect = {},
          backdrop = backdrop,
          modifier = Modifier.align(Alignment.BottomCenter),
        )
      }
    }
  }
}

@Composable
private fun rememberJourneyPortraitBitmap(): Bitmap {
  val context = LocalContext.current
  return remember(context) {
    BitmapFactory.decodeResource(context.resources, EditorR.drawable.ditto_preview_portrait)
      ?: Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
  }
}

private fun journeyReadyLlmState(): LlmEngineState = LlmEngineState(
  activeModelId = ModelHarnessRegistry.BUNDLE_QWEN3_0_6B,
  activeModelName = "Qwen3 0.6B",
  backend = LlmBackend.GPU,
  mode = LlmEngineMode.LITERT_ON_DEVICE,
  isReady = true,
  tokensPerSecond = 46.8f,
)

private fun journeyBundleStatus(bundleId: String, files: Int, bytes: Long = 1_450_000_000L): BundleDiskStatus =
  BundleDiskStatus(
    bundleId = bundleId,
    rootPath = "/data/user/0/com.clipstudio/files/models/$bundleId",
    ready = true,
    presentFiles = files,
    totalFiles = files,
    missingFiles = emptyList(),
    presentBytes = bytes,
    totalBytes = bytes,
  )

private fun journeyBeats(voiced: Boolean): List<StoryBeat> {
  val disk = JourneyPreviewDisk.files
  val clipId = "journey-solar-trains"
  return listOf(
    StoryBeat(
      id = "j-beat-1",
      clipId = clipId,
      orderIndex = 0,
      role = BeatRole.HOOK,
      headline = "Night trains now run strictly on banked midday sun",
      narration = "Starting tonight, every evening commuter train runs strictly on daytime solar power stored at the rail yards.",
      visualCue = "Wide dusk tracking shot of solar rail canopy",
      durationMs = 5_500L,
      voiceoverPath = if (voiced) disk.beatWavs[0].absolutePath else null,
    ),
    StoryBeat(
      id = "j-beat-2",
      clipId = clipId,
      orderIndex = 1,
      role = BeatRole.CONTEXT,
      headline = "Three depot megabatteries shift noon surplus to rush hour",
      narration = "Three corridor battery depots soak up peak midday sunshine and feed traction substations after sunset.",
      visualCue = "Depot battery inverters feeding overhead catenary",
      durationMs = 7_500L,
      voiceoverPath = if (voiced) disk.beatWavs[1].absolutePath else null,
    ),
    StoryBeat(
      id = "j-beat-3",
      clipId = clipId,
      orderIndex = 2,
      role = BeatRole.PROOF,
      headline = "Diesel peaker draw drops 42% across 21 evening peaks",
      narration = "Grid telemetry confirms backup diesel generators stayed completely offline across nineteen of the last twenty-one rush hours.",
      visualCue = "Substation load curve dropping at 6 PM peak",
      durationMs = 8_000L,
      voiceoverPath = if (voiced) disk.beatWavs[2].absolutePath else null,
    ),
    StoryBeat(
      id = "j-beat-4",
      clipId = clipId,
      orderIndex = 3,
      role = BeatRole.TAKEAWAY,
      headline = "Zero-emission night commute with no fare increase",
      narration = "Two more solar storage yards break ground this fall, expanding clean night service across the entire metro line.",
      visualCue = "Creator talking-head sign-off on station platform",
      durationMs = 6_000L,
      voiceoverPath = if (voiced) disk.beatWavs[3].absolutePath else null,
    ),
  )
}

private fun journeyClip(voiced: Boolean, status: ClipStatus = if (voiced) ClipStatus.VOICED else ClipStatus.SCRIPTED): ClipProject {
  val beats = journeyBeats(voiced = voiced)
  return ClipProject(
    id = "journey-solar-trains",
    title = "Evening Trains Run on Banked Midday Solar",
    ideaPrompt = JOURNEY_TYPED_PROMPT,
    deskTag = "CLIMATE",
    status = status,
    beats = beats,
    trimRange = TrimRange(startMs = 0L, endMs = 27_000L),
    avatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
    accentSeed = 1,
  )
}

private fun journeyCloneProfile(voiceCloned: Boolean = true, avatarCloned: Boolean = true): CreatorCloneProfile {
  val disk = JourneyPreviewDisk.files
  return CreatorCloneProfile(
    voiceDisplayName = "Ryan Studio Voice",
    voiceRefWavPath = if (voiceCloned) disk.voiceRefWav.absolutePath else null,
    voiceSpeakerBinPath = if (voiceCloned) disk.mingVoiceBin.absolutePath else null,
    voiceRefTranscript = CloneStudioUiState.DEFAULT_CALIBRATION_SCRIPT,
    voiceRefDurationMs = if (voiceCloned) 7_800L else 0L,
    voiceUsesNeuralEncoder = voiceCloned,
    avatarPortraitPngPath = if (avatarCloned) "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/cropped_256.png" else null,
    avatarFRefPath = if (avatarCloned) "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/f_ref.bin" else null,
    avatarMRefPath = if (avatarCloned) "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/m_ref.bin" else null,
    avatarCRefPath = if (avatarCloned) "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/c_ref.bin" else null,
    avatarFaceDetected = avatarCloned,
  )
}

// ============================================================================
// STEP 1: FIRST LOAD — Creator opens app & types story sentence on Home
// ============================================================================

@Preview(
  name = "01 · First Load — Type Story Prompt (Current)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey01FirstLoadHomePreview() {
  JourneyThemeShell(showDockTab = "SPARK") {
    LibraryScreenContent(
      uiState = LibraryUiState(
        clips = StudioSeedCatalog.starterClips().take(2),
        llmEngineState = journeyReadyLlmState(),
        isLoading = false,
      ),
      initialSparkPrompt = JOURNEY_TYPED_PROMPT,
      showPersonaAndWatchActions = false,
      onOpenClip = {},
      onNewSpark = {},
      onOpenModelManager = {},
      onSearchChange = {},
      onStatusFilterSelect = {},
      onDeleteClip = {},
    )
  }
}

@Preview(
  name = "01 · First Load — Proposed (Auto-Applied Persona Note & Direct Watch/Share)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed01FirstLoadHomePreview() {
  JourneyThemeShell(showDockTab = "SPARK") {
    LibraryScreenContent(
      uiState = LibraryUiState(
        clips = StudioSeedCatalog.starterClips().take(2),
        llmEngineState = journeyReadyLlmState(),
        isLoading = false,
      ),
      initialSparkPrompt = JOURNEY_TYPED_PROMPT,
      showPersonaAndWatchActions = true,
      onOpenClip = {},
      onNewSpark = {},
      onOpenModelManager = {},
      onSearchChange = {},
      onStatusFilterSelect = {},
      onDeleteClip = {},
    )
  }
}

// ============================================================================
// STEP 2: SPARK — Expand typed sentence into 4 editable story beats
// ============================================================================

@Preview(
  name = "02 · Spark Story — Expand Into 4 Beats (Current)",
  widthDp = 412,
  heightDp = 1380,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey02SparkFourBeatsPreview() {
  JourneyThemeShell {
    val clip = journeyClip(voiced = false)
    SparkScreenContent(
      uiState = SparkUiState(
        draftClipId = clip.id,
        ideaInput = JOURNEY_TYPED_PROMPT,
        deskTag = clip.deskTag,
        clipTitle = clip.title,
        beats = clip.beats,
        engineState = journeyReadyLlmState(),
      ),
      onIntent = {},
      onOpenModelManager = {},
      onOpenPreview = {},
      onBack = {},
      unifiedContinueFooter = false,
    )
  }
}

@Preview(
  name = "02 · Spark Story — Suggested Fix (Unified Voice & Avatar CTA)",
  widthDp = 412,
  heightDp = 1380,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed02SparkUnifiedContinuePreview() {
  JourneyThemeShell {
    val clip = journeyClip(voiced = false)
    SparkScreenContent(
      uiState = SparkUiState(
        draftClipId = clip.id,
        ideaInput = JOURNEY_TYPED_PROMPT,
        deskTag = clip.deskTag,
        clipTitle = clip.title,
        beats = clip.beats,
        engineState = journeyReadyLlmState(),
      ),
      onIntent = {},
      onOpenModelManager = {},
      onOpenPreview = {},
      onBack = {},
      unifiedContinueFooter = true,
    )
  }
}

// ============================================================================
// STEP 3: CLONE VOICE — Record & enroll creator voice clone
// ============================================================================

@Composable
private fun CloneVoicePreviewBody(showNextStepActions: Boolean) {
  val disk = JourneyPreviewDisk.files
  JourneyThemeShell(showDockTab = "CLONES") {
    CloneStudioScreenContent(
      uiState = CloneStudioUiState(
        selectedTab = CloneStudioTab.VOICE,
        cloneProfile = journeyCloneProfile(voiceCloned = true, avatarCloned = false),
        recorderState = VoiceRecorderState(
          elapsedMs = 7_800L,
          currentAmplitude = 0.44f,
          peakHoldAmplitude = 0.71f,
          currentDb = -11.8f,
          waveformHistory = List(48) { idx ->
            when (idx % 4) {
              0 -> 0.62f
              1 -> 0.36f
              2 -> 0.51f
              else -> 0.22f
            }
          },
        ),
        audioEngineState = AudioGenEngineState(
          isReady = true,
          activeBundleId = ModelHarnessRegistry.BUNDLE_MING_TTS,
          backend = LlmBackend.GPU,
          sampleRateHz = 44_100,
        ),
        bundleReadiness = mapOf(
          NeuralVoiceOption.MING_3_0 to journeyBundleStatus(ModelHarnessRegistry.BUNDLE_MING_TTS, 17),
          NeuralVoiceOption.QWEN3_TTS to journeyBundleStatus(ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B, 1),
        ),
        stagedVoiceWavPath = disk.voiceRefWav.absolutePath,
        voiceStatusMessage = "Voice clone saved (7.8s · Ming-3.0 speaker embedding ready)",
      ),
      actions = CloneStudioActions(),
    )
  }
}

@Preview(
  name = "03 · Clone Voice — Capture & Save Voice (Current)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey03CloneVoicePreview() {
  CloneVoicePreviewBody(showNextStepActions = false)
}

@Preview(
  name = "03 · Clone Voice — Suggested Fix (Direct Next: Create Avatar CTA)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed03CloneVoiceNextStepPreview() {
  CloneVoicePreviewBody(showNextStepActions = true)
}

// ============================================================================
// STEP 4: CREATE AVATAR — Capture portrait & enroll Ditto TalkingHead avatar
// ============================================================================

@Composable
private fun CloneAvatarPreviewBody(showNextStepActions: Boolean) {
  val portrait = rememberJourneyPortraitBitmap()
  val disk = JourneyPreviewDisk.files
  JourneyThemeShell(showDockTab = "CLONES") {
    CloneStudioScreenContent(
      uiState = CloneStudioUiState(
        selectedTab = CloneStudioTab.VIDEO,
        cloneProfile = journeyCloneProfile(voiceCloned = true, avatarCloned = true),
        lastSynthesizedTestWavPath = disk.voiceRefWav.absolutePath,
        dittoState = VideoAvatarHarnessState(
          isRuntimeLoaded = true,
          activeProfileId = CreatorCloneProfile.DEFAULT_PROFILE_ID,
          subgraphs = DittoSubgraphSlot.entries.map {
            DittoSubgraphStatus(slot = it, presentOnDisk = true, loaded = true)
          },
        ),
        dittoBundleStatus = journeyBundleStatus(ModelHarnessRegistry.BUNDLE_DITTO_LITERT, 6),
        portraitCropBitmap = portrait,
        faceDetectedInCrop = true,
        avatarStatusMessage = "Avatar enrolled (256×256 portrait locked for Ditto TalkingHead)",
      ),
      actions = CloneStudioActions(),
    )
  }
}

@Preview(
  name = "04 · Create Avatar — Enroll Portrait Clone (Current)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey04CreateAvatarPreview() {
  CloneAvatarPreviewBody(showNextStepActions = false)
}

@Preview(
  name = "04 · Create Avatar — Suggested Fix (Single Primary Use-in-Clip CTA)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed04CloneAvatarSingleCtaPreview() {
  CloneAvatarPreviewBody(showNextStepActions = true)
}

// ============================================================================
// STEP 5: SPEAK 4 BEATS — Synthesize typed script in creator's cloned voice
// ============================================================================

@Composable
private fun VoiceBoothSpokenPreviewBody(showAvatarStepAction: Boolean) {
  val clip = journeyClip(voiced = true, status = ClipStatus.VOICED)
  JourneyThemeShell {
    VoiceRecordScreenContent(
      uiState = VoiceRecordUiState(
        clip = clip,
        selectedBeatId = clip.beats.first().id,
        selectedVoice = NeuralVoiceOption.MING_3_0,
        audioEngineState = AudioGenEngineState(
          isReady = true,
          activeBundleId = ModelHarnessRegistry.BUNDLE_MING_TTS,
          backend = LlmBackend.GPU,
          sampleRateHz = 44_100,
        ),
        bundleReadiness = mapOf(
          NeuralVoiceOption.MING_3_0 to journeyBundleStatus(ModelHarnessRegistry.BUNDLE_MING_TTS, 17),
        ),
        creatorCloneProfile = journeyCloneProfile(voiceCloned = true, avatarCloned = true),
        hasNeuralSpeakerEncoder = true,
      ),
      onBack = {},
      showAvatarStepAction = showAvatarStepAction,
    )
  }
}

@Preview(
  name = "05 · Voice Booth — All 4 Beats Spoken in Cloned Voice (Current)",
  widthDp = 412,
  heightDp = 1020,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey05VoiceBoothSpokenPreview() {
  VoiceBoothSpokenPreviewBody(showAvatarStepAction = false)
}

@Preview(
  name = "05 · Voice Booth — Suggested Fix (Direct Animate Talking Avatar Step)",
  widthDp = 412,
  heightDp = 1020,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed05VoiceBoothAvatarStepPreview() {
  VoiceBoothSpokenPreviewBody(showAvatarStepAction = true)
}

// ============================================================================
// STEP 6: TALKING AVATAR — Lip-sync avatar speaking the creator's typed script
// ============================================================================

@Composable
private fun AvatarTalkingPreviewBody(showBeatTabsAndEditorAction: Boolean) {
  val clip = journeyClip(voiced = true, status = ClipStatus.VOICED)
  val portrait = rememberJourneyPortraitBitmap()
  val words = clip.beats.first().narration.split(" ")
  JourneyThemeShell {
    AvatarPreviewScreenContent(
      uiState = AvatarPreviewUiState(
        clip = clip,
        selectedAccelerator = AvatarAccelerator.GPU,
        enrolledCropBitmap = portrait,
        dittoDrivenBitmap = portrait,
        enrolledProfile = AvatarEnrollmentProfile(
          profileId = clip.id,
          fRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/f_ref.bin",
          mRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/m_ref.bin",
          cRefPath = "/data/user/0/com.clipstudio/files/enrollments/avatar/creator_default/c_ref.bin",
        ),
        lastCropFaceDetected = true,
        selectedBeatId = clip.beats.first().id,
        scriptWords = words,
        activeWordIndex = 6,
        dittoState = VideoAvatarHarnessState(
          isRuntimeLoaded = true,
          lastFrameTimeMs = 28.4f,
          subgraphs = DittoSubgraphSlot.entries.map {
            DittoSubgraphStatus(slot = it, presentOnDisk = true, loaded = true)
          },
        ),
        dittoBundleStatus = journeyBundleStatus(ModelHarnessRegistry.BUNDLE_DITTO_LITERT, 6),
        dittoStatusMessage = "25 fps talking-head lip-sync locked to cloned Ming-3.0 beat audio",
      ),
      onBack = {},
      showBeatTabsAndEditorAction = showBeatTabsAndEditorAction,
    )
  }
}

@Preview(
  name = "06 · Avatar Stage — Speaking Typed Script (Current)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey06AvatarTalkingPreview() {
  AvatarTalkingPreviewBody(showBeatTabsAndEditorAction = false)
}

@Preview(
  name = "06 · Avatar Stage — Suggested Fix (4-Beat Selector + Open Timeline CTA)",
  widthDp = 412,
  heightDp = 1040,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed06AvatarBeatTabsEditorCtaPreview() {
  AvatarTalkingPreviewBody(showBeatTabsAndEditorAction = true)
}

// ============================================================================
// STEP 7: TIMELINE EDITOR — Talking avatar + voiced beats + multi-track timeline
// ============================================================================

@Composable
private fun EditorJourneyPreviewBody(
  showExportSheet: Boolean,
  singleExportPlacement: Boolean,
  showSheetCaptionSwitch: Boolean = false,
) {
  val clip = journeyClip(voiced = true, status = ClipStatus.READY)
  val portrait = rememberJourneyPortraitBitmap()
  val attachedBroll = listOf(
    BrollAsset(
      id = "j-broll-1",
      title = "Solar Depot Canopy Sweep",
      kind = BrollKind.MEDIA_PICKER,
      durationMs = 7_500L,
      mediaUri = "file:///storage/emulated/0/Movies/solar_depot_drone.mp4",
      subtitle = "1080p cutaway · Beat 2",
    ),
  )
  val peaks = remember {
    List(72) { idx ->
      when (idx % 6) {
        0 -> 0.82f
        1 -> 0.54f
        2 -> 0.68f
        3 -> 0.38f
        4 -> 0.74f
        else -> 0.29f
      }
    }
  }
  JourneyThemeShell {
    // The old timeline editor is gone. This journey step now shows the rebuilt editor: the tools
    // on top of the speech editing surface, and the Export Video sheet over it when it is open.
    Column(modifier = Modifier.fillMaxSize()) {
      ClipEditorTools(
        onBack = {},
        onExport = {},
        onSecondRender = {},
        onPictureSound = {},
        onVoice = {},
        onAvatar = {},
        onBroll = {},
      )
      SpeechEditingScreenContent(
        uiState = SpeechEditingUiState(
          step = SpeechEditingStep.EDITOR,
          session = journeySpeechSession(clip),
        ),
        onIntent = {},
        modifier = Modifier.weight(1f),
      )
    }
    if (showExportSheet) {
      EditorExportSheet(
        uiState = ExportReturnUiState(
          clipTitle = clip.title,
          session = ExportSession(projectId = clip.id),
        ),
        onIntent = {},
        onDismiss = {},
      )
    }
  }
}

/** One speech session for the journey clip, with a measured take per beat. */
private fun journeySpeechSession(clip: ClipProject): SpeechEditingSession {
  val beats = clip.beats.sortedBy { it.orderIndex }
  val sentences = beats.mapIndexed { index, beat ->
    SpeechSentence(
      id = "sentence-" + (index + 1),
      beatId = beat.id,
      orderIndex = index,
      captionText = beat.narration,
    )
  }
  val takes = beats.mapIndexed { index, beat ->
    SpeechTake(
      id = "sentence-" + (index + 1) + "-take-1",
      sentenceId = "sentence-" + (index + 1),
      number = 1,
      captionText = beat.narration,
      audioDurationMs = beat.durationMs.coerceAtLeast(1L),
      origin = TakeOrigin.SYNTHESIZED,
      status = TakeStatus.READY,
      requestId = "render1-sentence-" + (index + 1),
      baseRevision = 1,
    )
  }
  val active = takes.associate { it.sentenceId to it.id }
  return SpeechEditingSession(
    projectId = clip.id,
    revision = 1,
    sentences = sentences,
    takes = takes,
    activeTakeIds = active,
    firstRenderTakeIds = active,
  )
}

@Preview(
  name = "07 · Timeline Editor — Assemble Speaking Clip (Current)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey07TimelineEditorPreview() {
  EditorJourneyPreviewBody(showExportSheet = false, singleExportPlacement = false)
}

@Preview(
  name = "07 · Timeline Editor — Suggested Fix (Decluttered Single-Export Header)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed07EditorSingleExportHeaderPreview() {
  EditorJourneyPreviewBody(showExportSheet = false, singleExportPlacement = true)
}

// ============================================================================
// STEP 8: B-ROLL & CUTAWAYS — Attach optional video cutaway to beat timeline
// ============================================================================

@Composable
private fun BrollLibraryPreviewBody(showReturnToTimelineCta: Boolean) {
  val clip = journeyClip(voiced = true, status = ClipStatus.READY).copy(
    attachedOverlayIds = listOf("j-broll-1"),
    sourceVideoUri = "file:///storage/emulated/0/Movies/solar_depot_drone.mp4",
  )
  val assets = listOf(
    BrollAsset(
      id = "j-broll-1",
      title = "Solar Depot Canopy Sweep",
      kind = BrollKind.MEDIA_PICKER,
      durationMs = 7_500L,
      mediaUri = "file:///storage/emulated/0/Movies/solar_depot_drone.mp4",
      subtitle = "1080p MP4 · Selected via Photo Picker",
    ),
    BrollAsset(
      id = "j-broll-2",
      title = "Evening Platform Arrival",
      kind = BrollKind.CAMERA_CAPTURE,
      durationMs = 6_000L,
      mediaUri = "file:///storage/emulated/0/Movies/platform_capture.mp4",
      subtitle = "Captured live on device",
    ),
  )
  JourneyThemeShell {
    BrollLibraryScreenContent(
      uiState = BrollLibraryUiState(
        clip = clip,
        assets = assets,
        statusMessage = "Attached Solar Depot Canopy Sweep to timeline",
      ),
      onBack = {},
      showReturnToTimelineCta = showReturnToTimelineCta,
    )
  }
}

@Preview(
  name = "08 · B-Roll Library — Attach Local Cutaways (Current)",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey08BrollLibraryPreview() {
  BrollLibraryPreviewBody(showReturnToTimelineCta = false)
}

@Preview(
  name = "08 · B-Roll Library — Proposed (Direct Done · Return to Timeline CTA)",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed08BrollLibraryPreview() {
  BrollLibraryPreviewBody(showReturnToTimelineCta = true)
}

// ============================================================================
// STEP 9: EXPORT SHEET — Configure 9:16 1080p MP4 render
// ============================================================================

@Preview(
  name = "09 · Export Video Sheet — Configure 9:16 MP4 (Current)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey09ExportSheetPreview() {
  EditorJourneyPreviewBody(showExportSheet = true, singleExportPlacement = false, showSheetCaptionSwitch = false)
}

@Preview(
  name = "09 · Export Video Sheet — Proposed (Interactive Burn-In Caption Switch)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed09ExportSheetPreview() {
  EditorJourneyPreviewBody(showExportSheet = true, singleExportPlacement = true, showSheetCaptionSwitch = true)
}

// ============================================================================
// STEP 10: RENDER QUEUE — the durable export records of the export session
// ============================================================================

@Composable
private fun RenderQueuePreviewBody(step: RenderQueueStep) {
  val disk = JourneyPreviewDisk.files
  val clip = journeyClip(voiced = true, status = ClipStatus.RENDERED)
  val completedRecord = ExportJobRecord(
    id = "job-solar-done",
    projectId = clip.id,
    projectTitle = clip.title,
    versionId = "version-solar-done",
    versionLabel = "1080p vertical",
    revision = 3,
    status = ExportJobStatus.COMPLETED,
    resolution = ExportResolution.HD_1080_VERTICAL,
    frameRate = ExportFrameRate.FPS_30,
    outputPath = disk.renderedMp4.absolutePath,
    completedSentenceIds = listOf("sentence-1", "sentence-2", "sentence-3"),
    createdAtEpochMs = 1_000L,
    updatedAtEpochMs = 9_000L,
  )
  val activeRecord = ExportJobRecord(
    id = "job-solar-square",
    projectId = clip.id,
    projectTitle = "${clip.title} (Square Cut)",
    versionId = "version-solar-square",
    versionLabel = "1080p square",
    revision = 1,
    status = ExportJobStatus.RUNNING,
    resolution = ExportResolution.SQUARE_1080,
    frameRate = ExportFrameRate.FPS_30,
    completedSentenceIds = listOf("sentence-1", "sentence-2"),
    createdAtEpochMs = 2_000L,
    updatedAtEpochMs = 5_000L,
  )
  val session = RenderQueueSession(
    step = step,
    jobs = listOf(completedRecord, activeRecord),
    selectedJobId = if (step == RenderQueueStep.JOB) completedRecord.id else null,
  )
  JourneyThemeShell(showDockTab = "RENDER") {
    RenderQueueScreenContent(uiState = session.uiState())
  }
}

@Preview(
  name = "10 · Render Queue — Active Export & Finished Video (Current)",
  widthDp = 412,
  heightDp = 980,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey10RenderQueuePreview() {
  RenderQueuePreviewBody(step = RenderQueueStep.QUEUE)
}

@Preview(
  name = "10 · Render Queue — Proposed (The Exact Job That Finished)",
  widthDp = 412,
  heightDp = 980,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed10RenderQueuePreview() {
  RenderQueuePreviewBody(step = RenderQueueStep.JOB)
}

// ============================================================================
// STEP 11: SETTINGS — App updates, AI Models link, Speech Engine, Aspect
// ============================================================================

@Composable
private fun SettingsPreviewBody(showSpeechTestAction: Boolean) {
  JourneyThemeShell {
    SettingsScreenContent(
      settings = StudioSettings(
        themeMode = ThemeMode.DARK,
        speechEngine = SpeechEnginePreference.MING_3_0,
        defaultResolution = ExportResolution.HD_1080_VERTICAL,
      ),
      updateState = AppUpdateState.UpToDate(
        installedCommit = "sha-59be56e",
        release = AppUpdateReleaseInfo(
          versionName = "1.0.0",
          commitSha = "sha-59be56e",
          publishedAtIso = "2026-12-11T17:35:00Z",
          title = "AiClipStudio 1.0.0",
          notes = "On-device Qwen3 + Ming-3.0 + Ditto TalkingHead",
          assetName = "app-debug.apk",
          downloadUrl = "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/releases/app-debug.apk",
          sizeBytes = 223_389_280L,
          sha256 = "434e304ece34cf73e295d9f224be67c4ec6b0facde209d0d03896ff2725c9c53",
          versionCode = 1L,
        ),
      ),
      onBack = {},
      showSpeechTestAction = showSpeechTestAction,
    )
  }
}

@Preview(
  name = "11 · Studio Settings — Speech Engine & Export Defaults (Current)",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey11SettingsPreview() {
  SettingsPreviewBody(showSpeechTestAction = false)
}

@Preview(
  name = "11 · Studio Settings — Proposed (Inline Audition Test Voice Action)",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed11SettingsPreview() {
  SettingsPreviewBody(showSpeechTestAction = true)
}

// ============================================================================
// STEP 12: AI MODELS — On-device Script, Voice, and Avatar model switcher
// ============================================================================

@Composable
private fun ModelManagerPreviewBody(cleanFriendlyLabels: Boolean) {
  val seededModels = StudioSeedCatalog.defaultModels().take(2).mapIndexed { index, spec ->
    spec.copy(
      status = if (index == 0) LlmModelStatus.LOADED else LlmModelStatus.INSTALLED,
      isSelected = index == 0,
    )
  }
  val bundles = ModelHarnessRegistry.allBundles()
    .filter { it.runnableOnDevice && it.id in setOf(
      ModelHarnessRegistry.BUNDLE_MING_TTS,
      ModelHarnessRegistry.BUNDLE_QWEN3_TTS_0_6B,
      ModelHarnessRegistry.BUNDLE_DITTO_LITERT,
    ) }
    .map { spec ->
      spec to journeyBundleStatus(spec.id, spec.files.size, spec.defaultTotalBytes)
    }
  JourneyThemeShell {
    ModelManagerScreenContent(
      uiState = ModelManagerUiState(
        models = seededModels,
        selectedBackend = LlmBackend.GPU,
        selectedVoiceBundleId = ModelHarnessRegistry.BUNDLE_MING_TTS,
        engineState = journeyReadyLlmState(),
        storageQuota = StorageQuotaInfo(
          availableBytes = 46_400L * 1024L * 1024L,
          modelsUsedBytes = 4_920L * 1024L * 1024L,
        ),
        modalityBundles = bundles,
      ),
      onBack = {},
      cleanFriendlyLabels = cleanFriendlyLabels,
    )
  }
}

@Preview(
  name = "12 · AI Models — On-Device Script, Voice & Avatar Switcher (Current)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Journey12ModelManagerPreview() {
  ModelManagerPreviewBody(cleanFriendlyLabels = false)
}

@Preview(
  name = "12 · AI Models — Proposed (Clean Human Model Titles & GB Storage Footer)",
  widthDp = 412,
  heightDp = 960,
  showBackground = true,
  backgroundColor = 0xFF0B0D0F,
)
@Composable
fun Proposed12ModelManagerPreview() {
  ModelManagerPreviewBody(cleanFriendlyLabels = true)
}
