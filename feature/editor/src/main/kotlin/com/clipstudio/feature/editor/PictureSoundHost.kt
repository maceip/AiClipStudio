package com.clipstudio.feature.editor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.model.SessionCheckpoint
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject

/**
 * Copies a picked video into app storage, verifies that it decodes and measures its length.
 *
 * The original file is only read. Nothing in the app ever writes to the source.
 */
class FootageImporter @Inject constructor(
  @ApplicationContext private val context: Context,
) {

  data class Imported(val asset: SourceAsset, val displayName: String)

  suspend fun import(uri: Uri, displayName: String): Imported = withContext(Dispatchers.IO) {
    val directory = File(context.filesDir, "footage").apply { mkdirs() }
    val target = File(directory, displayName.replace('/', '_'))
    val digest = MessageDigest.getInstance("SHA-256")
    val copied = runCatching {
      context.contentResolver.openInputStream(uri).use { input ->
        requireNotNull(input) { "The picked file could not be opened." }
        target.outputStream().use { output ->
          val buffer = ByteArray(64 * 1024)
          while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
            output.write(buffer, 0, read)
          }
        }
      }
    }.isSuccess
    if (!copied) throw IllegalStateException("The file could not be copied.")

    val retriever = MediaMetadataRetriever()
    val measured = runCatching {
      retriever.setDataSource(target.absolutePath)
      retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    }.getOrDefault(0L)
    // Verify that a frame really decodes before the asset is saved.
    val decodes = runCatching { retriever.getFrameAtTime(0L) != null }.getOrDefault(false)
    runCatching { retriever.release() }

    if (!decodes || measured <= 0L) {
      target.delete()
      throw IllegalStateException("That video could not be decoded.")
    }
    Imported(
      asset = SourceAsset(
        id = displayName,
        durationUs = measured * Timebase.US_PER_MS,
        contentHash = "sha256:" + digest.digest().joinToString("") { byte -> "%02x".format(byte) },
        decoded = true,
      ),
      displayName = displayName,
    )
  }
}

/** Which surface the rebuilt editor is showing. */
enum class EditorSurface { SPEECH, PICTURE_SOUND, REVIEW }

data class ClipEditorUiState(
  val clipId: String = "",
  val surface: EditorSurface = EditorSurface.SPEECH,
  val picture: PictureSoundSession? = null,
  val speech: SpeechEditingSession? = null,
  val speechStep: SpeechEditingStep = SpeechEditingStep.EDITOR,
  val isLoaded: Boolean = false,
)

/**
 * Hosts the rebuilt editor: the speech editing surfaces of batch 2 with the picture and sound
 * tools on top of them.
 *
 * The engines are not wired here. Importing footage, copying it and measuring it are real; voice
 * synthesis, lip sync and video generation stay with the existing engines and are out of scope
 * for the UI batches.
 */
@HiltViewModel
class PictureSoundViewModel @Inject constructor(
  private val clipRepository: ClipRepository,
  private val importer: FootageImporter,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {

  private val _uiState = MutableStateFlow(ClipEditorUiState())
  val uiState: StateFlow<ClipEditorUiState> = _uiState.asStateFlow()

  private var boundClipId: String? = null

  init {
    savedStateHandle.get<String>(KEY_CLIP_ID)?.takeIf { it.isNotBlank() }?.let(::bind)
  }

  fun bind(clipId: String) {
    if (boundClipId == clipId) return
    boundClipId = clipId
    viewModelScope.launch {
      val clip = clipRepository.observeClip(clipId).first()
      _uiState.update {
        it.copy(
          clipId = clipId,
          picture = clip?.let(::buildPictureSession),
          isLoaded = true,
        )
      }
    }
  }

  private fun buildPictureSession(clip: ClipProject): PictureSoundSession {
    val sentences = mutableListOf<Pair<String, String>>()
    clip.beats.sortedBy { it.orderIndex }.forEach { beat ->
      splitIntoSentences(beat.narration).forEach { text ->
        sentences += ("sentence-" + (sentences.size + 1)) to text
      }
    }
    // A sentence only occupies time when its audio file really exists and was measured.
    var cursor = 0L
    val speech = sentences.mapNotNull { (id, _) ->
      val beat = clip.beats.firstOrNull { splitIntoSentences(it.narration).contains(sentences.first { pair -> pair.first == id }.second) }
      val audio = beat?.voiceoverPath?.let(::File)?.takeIf { it.isFile }
      val measured = audio?.let(WavDuration::measureMs) ?: 0L
      if (measured <= 0L) return@mapNotNull null
      val segment = SpeechSegment(id, id + "-take-1", cursor, cursor + measured * Timebase.US_PER_MS)
      cursor += measured * Timebase.US_PER_MS
      segment
    }
    return PictureSoundSession(
      projectId = clip.id,
      state = ProjectState(
        projectId = clip.id,
        revision = 1,
        speech = speech,
        assets = emptyList(),
        captionText = sentences.toMap(),
        captions = speech.map { segment ->
          CaptionCue(
            id = "cue-" + segment.sentenceId,
            sentenceId = segment.sentenceId,
            text = sentences.first { it.first == segment.sentenceId }.second,
            startUs = segment.startUs,
            endUs = segment.endUs,
          )
        },
      ),
    )
  }

  fun showSurface(surface: EditorSurface) {
    _uiState.update { it.copy(surface = surface) }
  }

  fun onPictureIntent(intent: PictureSoundIntent) {
    _uiState.update { state ->
      val session = state.picture ?: return@update state
      val next = when (intent) {
        is PictureSoundIntent.OpenStep -> session.open(intent.step)
        is PictureSoundIntent.SelectWords -> session.select(intent.sentenceId, intent.start, intent.end)
        PictureSoundIntent.BeginImport -> session.beginImport()
        PictureSoundIntent.ChooseVideo -> session.beginImport()
        PictureSoundIntent.ImportAndReturn -> session
        PictureSoundIntent.Cancel -> session.cancelImport()
        PictureSoundIntent.Record -> session.open(PictureSoundStep.CAPTURE)
        PictureSoundIntent.Generate -> session.open(PictureSoundStep.GENERATE)
        is PictureSoundIntent.ChooseSourceSeconds -> session.chooseSourceSeconds(intent.inUs, intent.outUs)
        PictureSoundIntent.PlaceInClip -> session.previewPlacement("place-" + session.revision + "-" + session.state.shots.size)
        PictureSoundIntent.SnapToSpeech -> session.snapToWords()
        PictureSoundIntent.UseOval -> session.chooseLayout(PresenterLayout.OVAL)
        PictureSoundIntent.HidePresenter -> session.hidePresenter()
        is PictureSoundIntent.ChooseLayout -> session.chooseLayout(intent.layout)
        is PictureSoundIntent.MovePresenter -> session.movePresenter(intent.x, intent.y, intent.scale)
        PictureSoundIntent.ResetPosition -> session.resetPresenterPosition()
        is PictureSoundIntent.SetGain -> session.setSourceGain(intent.gain)
        PictureSoundIntent.SaveCutaway -> session.open(PictureSoundStep.REVIEWCUT)
        is PictureSoundIntent.ChooseTransition -> session.chooseTransition(intent.transition)
        PictureSoundIntent.ReplayBothCuts -> session.seek(5_000_000L)
        is PictureSoundIntent.ChooseOutfit -> session.chooseOutfit(intent.outfitId, intent.scope)
        PictureSoundIntent.ApplyOutfit -> session.applyOutfit()
        PictureSoundIntent.CreateAlternateVersion -> session.applyOutfit()
        is PictureSoundIntent.WriteGraphic -> session.writeGraphic(intent.text, intent.secondLine)
        is PictureSoundIntent.WriteTicker -> session.writeTicker(intent.text)
        PictureSoundIntent.SetTiming -> session.open(PictureSoundStep.GTIME)
        PictureSoundIntent.KeepStyle -> session.open(PictureSoundStep.GRAPHIC)
        PictureSoundIntent.LinkToShot -> session.linkGraphic("graphic-lower-third", session.shot()?.id)
        PictureSoundIntent.KeepIndependent -> session.linkGraphic("graphic-lower-third", null)
        is PictureSoundIntent.WriteCaption -> session.writeCaption(intent.text)
        PictureSoundIntent.SaveCaption -> session.saveCaption("cue-sentence-4")
        is PictureSoundIntent.SetFraming -> session.setFraming(intent.framing)
        PictureSoundIntent.Apply -> session.apply()
        PictureSoundIntent.CancelProposal -> session.cancelProposal()
        PictureSoundIntent.Undo -> session.undo(session.ledger.transactions.lastOrNull()?.id.orEmpty())
        PictureSoundIntent.History ->
          if (session.historyOpen) session.closeHistory() else session.openHistory()
        PictureSoundIntent.NamedReturn, PictureSoundIntent.BackToEdit -> session
        is PictureSoundIntent.Operation -> when (intent.action) {
          OperationAction.UNDO -> session.undo(session.ledger.transactions.lastOrNull()?.id.orEmpty())
          OperationAction.DISMISS -> session.dismissOperation()
          OperationAction.CANCEL -> session.cancelProposal()
          else -> session
        }
      }
      state.copy(picture = next)
    }
  }

  /** The Android picker returned. The copy, the decode check and the measurement are real. */
  fun importPicked(uri: Uri, displayName: String) {
    val session = _uiState.value.picture ?: return
    _uiState.update { it.copy(picture = session.beginCopy(resumable = true)) }
    viewModelScope.launch {
      runCatching { importer.import(uri, displayName) }
        .onSuccess { imported ->
          _uiState.update { state ->
            val current = state.picture ?: return@update state
            state.copy(picture = current.completeImport(imported.asset, imported.displayName))
          }
        }
        .onFailure { failure ->
          _uiState.update { state ->
            val current = state.picture ?: return@update state
            state.copy(picture = current.failImport(failure.message ?: "The file could not be imported."))
          }
        }
    }
  }

  private companion object {
    const val KEY_CLIP_ID = "picture_sound_clip_id"
  }
}

/** Renders the picture and sound surface for a clip, with the Android picker wired to it. */
@Composable
fun PictureSoundHost(
  clipId: String,
  viewModel: PictureSoundViewModel = hiltViewModel(),
  onBackToEditor: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  LaunchedEffect(clipId) { viewModel.bind(clipId) }
  val session = state.picture ?: return

  val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
    if (uri != null) {
      viewModel.importPicked(uri, uri.lastPathSegment?.substringAfterLast('/') ?: "footage.mov")
    } else {
      viewModel.onPictureIntent(PictureSoundIntent.Cancel)
    }
  }

  PictureSoundScreenContent(
    uiState = PictureSoundUiState(step = session.step, session = session),
    modifier = modifier,
    onIntent = { intent ->
      when {
        intent == PictureSoundIntent.BackToEdit && onBackToEditor != null -> onBackToEditor()
        intent == PictureSoundIntent.ChooseVideo || intent == PictureSoundIntent.BeginImport ->
          picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        else -> viewModel.onPictureIntent(intent)
      }
    },
  )
}

/**
 * The rebuilt editor. A clip opens here: the batch 2 speech editing surface with the picture and
 * sound tools on top of it.
 *
 * Every destination the old timeline editor owned is still reachable from here, as plain text
 * actions: Voice, Avatar, B-roll and Export Video. Nothing is a chip, a pill or a badge.
 */
@Composable
fun ClipEditorHost(
  clipId: String,
  onNavigateBack: () -> Unit = {},
  onOpenVoice: (String) -> Unit = {},
  onOpenAvatar: (String) -> Unit = {},
  onOpenBroll: (String) -> Unit = {},
  onOpenSecondRender: (String) -> Unit = {},
  onOpenRenderQueue: () -> Unit = {},
  /** Reports the working state, so an interruption can rehydrate exactly this. */
  onCheckpoint: (SessionCheckpoint) -> Unit = {},
  pictureViewModel: PictureSoundViewModel = hiltViewModel(),
  speechViewModel: SpeechFlowViewModel = hiltViewModel(),
  exportViewModel: EditorViewModel = hiltViewModel(),
  exportReturnViewModel: ExportReturnViewModel = hiltViewModel(),
) {
  val colors = studioColors()
  val context = LocalContext.current
  val pictureState by pictureViewModel.uiState.collectAsStateWithLifecycle()
  val speechState by speechViewModel.uiState.collectAsStateWithLifecycle()
  val exportState by exportViewModel.uiState.collectAsStateWithLifecycle()
  val exportReturnState by exportReturnViewModel.uiState.collectAsStateWithLifecycle()
  var surface by rememberSaveable { mutableStateOf(EditorSurface.SPEECH) }
  val currentOnOpenRenderQueue by rememberUpdatedState(onOpenRenderQueue)

  val notificationPermission = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) {
    exportReturnViewModel.onIntent(ExportReturnIntent.StartExport)
  }

  LaunchedEffect(clipId) {
    pictureViewModel.bind(clipId)
    speechViewModel.bind(clipId)
    exportReturnViewModel.bind(clipId)
    exportViewModel.onIntent(EditorIntent.BindClip(clipId))
  }

  LaunchedEffect(exportViewModel) {
    exportViewModel.effects.collect { effect ->
      when (effect) {
        EditorEffect.NavigateToRenderQueue -> currentOnOpenRenderQueue()
        EditorEffect.NavigateBack -> Unit
      }
    }
  }

  // The checkpoint is saved from the state the person is actually looking at: the unsaved text,
  // the selection, the playhead, the revision and the sheet that is open.
  val speechSession = speechState.speech
  val selection = speechSession?.selection
  LaunchedEffect(
    clipId,
    speechSession?.revision,
    selection?.sentenceId,
    selection?.start,
    selection?.end,
    speechState.draftWording,
    speechState.playheadMs,
    exportState.showExportSheet,
    surface,
  ) {
    onCheckpoint(
      SessionCheckpoint(
        projectId = clipId,
        revision = speechSession?.revision ?: 0,
        unsavedText = speechState.draftWording,
        sentenceId = selection?.sentenceId,
        selectionStart = selection?.start,
        selectionEnd = selection?.end,
        playheadMs = speechState.playheadMs,
        activeSheet = if (exportState.showExportSheet) "export" else null,
        savedAtEpochMs = System.currentTimeMillis(),
      ),
    )
  }

  // The old timeline editor is not reachable from here or from anywhere else.
  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .testTag("rebuilt_editor"),
  ) {
    if (surface == EditorSurface.REVIEW) {
      ReviewHost(
        clipId = clipId,
        onBack = { surface = EditorSurface.SPEECH },
        modifier = Modifier
          .weight(1f)
          .consumeWindowInsets(WindowInsets.statusBars),
      )
    } else if (surface == EditorSurface.PICTURE_SOUND) {
      PictureSoundHost(
        clipId = clipId,
        viewModel = pictureViewModel,
        onBackToEditor = { surface = EditorSurface.SPEECH },
        modifier = Modifier
          .weight(1f)
          .consumeWindowInsets(WindowInsets.statusBars),
      )
    } else {
      ClipEditorTools(
        onBack = onNavigateBack,
        onSecondRender = { onOpenSecondRender(clipId) },
        onExport = {
          exportViewModel.onIntent(EditorIntent.SetExportSheetVisible(true))
          exportReturnViewModel.onIntent(
            ExportReturnIntent.OpenSheet(
              ExportConfig(
                versionId = exportReturnState.session.config.versionId,
                resolution = exportState.selectedResolution,
                frameRate = exportState.selectedFrameRate,
                captions = exportState.autoCaptionsEnabled,
                graphics = exportState.burnInLowerThird,
              ),
            ),
          )
        },
        onPictureSound = {
          applySpeechSelection(pictureViewModel, pictureState.picture, speechState.speech)
          surface = EditorSurface.PICTURE_SOUND
        },
        onVoice = { onOpenVoice(clipId) },
        onAvatar = { onOpenAvatar(clipId) },
        onBroll = { onOpenBroll(clipId) },
        onRenderQueue = { onOpenRenderQueue() },
        onCleanup = { surface = EditorSurface.REVIEW },
      )
      val speech = speechState.speech
      if (speech != null) {
        SpeechEditingScreenContent(
          uiState = SpeechEditingUiState(
            step = speechState.speechStep,
            session = speech,
            draftWording = speechState.draftWording,
            playheadMs = speechState.playheadMs,
            operation = speechState.operation,
            returnLabel = speechState.returnLabel,
          ),
          onIntent = speechViewModel::onSpeechIntent,
          modifier = Modifier
            .weight(1f)
            .consumeWindowInsets(WindowInsets.statusBars),
        )
      } else {
        Text(
          text = "Loading this clip…",
          style = StudioType.helper,
          color = colors.muted,
          modifier = Modifier
            .padding(StudioSpace.s20)
            .testTag("rebuilt_editor_loading"),
        )
      }
    }
  }

  if (exportState.showExportSheet) {
    EditorExportSheet(
      uiState = exportReturnState,
      onIntent = { intent ->
        when (intent) {
          ExportReturnIntent.StartExport -> {
            val granted = ContextCompat.checkSelfPermission(
              context,
              Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
              exportReturnViewModel.onIntent(ExportReturnIntent.StartExport)
            } else {
              notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            exportViewModel.onIntent(EditorIntent.SetExportSheetVisible(false))
          }
          ExportReturnIntent.Back -> exportViewModel.onIntent(EditorIntent.SetExportSheetVisible(false))
          else -> exportReturnViewModel.onIntent(intent)
        }
      },
      onDismiss = { exportViewModel.onIntent(EditorIntent.SetExportSheetVisible(false)) },
    )
  }
}

/**
 * The rebuilt editor's own tools: the way back, Export Video, and the picture and sound tools on
 * top of the batch 2 surfaces. Plain text actions only; nothing here is a chip, a pill or a badge.
 */
@Composable
fun ClipEditorTools(
  onBack: () -> Unit,
  onExport: () -> Unit,
  onSecondRender: () -> Unit = {},
  onPictureSound: () -> Unit,
  onVoice: () -> Unit,
  onAvatar: () -> Unit,
  onBroll: () -> Unit,
  onRenderQueue: () -> Unit = {},
  onCleanup: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = StudioSize.gutter),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Back",
        onClick = onBack,
        testTag = "editor_back_action",
      )
      StudioTextAction(
        label = "Export",
        onClick = onExport,
        testTag = "editor_export_button",
      )
    }
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = StudioSize.gutter),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Second render",
        onClick = onSecondRender,
        testTag = "editor_open_second_render",
      )
      StudioTextAction(
        label = "Clean up",
        onClick = onCleanup,
        testTag = "editor_open_cleanup",
      )
      StudioTextAction(
        label = "Picture and sound",
        onClick = onPictureSound,
        testTag = "editor_picture_and_sound",
      )
      StudioTextAction(
        label = "Voice",
        onClick = onVoice,
        testTag = "editor_open_voice",
      )
      StudioTextAction(
        label = "Avatar",
        onClick = onAvatar,
        testTag = "editor_open_avatar",
      )
      StudioTextAction(
        label = "B-roll",
        onClick = onBroll,
        testTag = "editor_open_broll",
      )
      // The Render queue is reachable from the editor again; it shows the export session's jobs.
      StudioTextAction(
        label = "Render queue",
        onClick = onRenderQueue,
        testTag = "editor_open_render_queue",
      )
    }
  }
}

/**
 * Carries the word selection of the speech editor into the picture and sound surface.
 *
 * Both selections are character offsets inside one sentence's caption, so the same range is used.
 * The sentence is matched by the words the active performance says, because the two surfaces build
 * their sentence ids independently.
 */
private fun applySpeechSelection(
  pictureViewModel: PictureSoundViewModel,
  picture: PictureSoundSession?,
  speech: SpeechEditingSession?,
) {
  val selection = speech?.selection ?: return
  if (selection.isEmpty) return
  val captions = picture?.state?.captionText ?: return
  val spoken = speech.activeCaption(selection.sentenceId)
  val sentenceId = captions.entries.firstOrNull { entry -> entry.value == spoken }?.key
    ?: captions.entries.firstOrNull { entry -> entry.key == selection.sentenceId }?.key
    ?: return
  pictureViewModel.onPictureIntent(
    PictureSoundIntent.SelectWords(sentenceId, selection.start, selection.end),
  )
}
