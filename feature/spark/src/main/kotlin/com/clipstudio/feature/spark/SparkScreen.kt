package com.clipstudio.feature.spark

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipstudio.core.designsystem.components.StudioDivider
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioMicRecordButton
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.icons.StudioGlyphs
import com.clipstudio.core.designsystem.icons.StudioIcon
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioRadius
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.RewriteTone
import com.clipstudio.core.model.StoryBeat

/**
 * The Spark surface: one question, four beats, and the inline edits that belong to them.
 *
 * The same surface is used standalone and embedded in Home, so the create card and the beats always
 * behave identically. Every slow action is presented by the shared operation presenter.
 */
@Composable
fun SparkScreen(
  initialIdea: String,
  onOpenEditor: (String) -> Unit,
  onOpenVoice: (String) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenPreview: (() -> Unit)? = null,
  onBack: (() -> Unit)? = null,
  onOpenCreatorSetup: (String) -> Unit = {},
  embedded: Boolean = false,
  /**
   * 076 · Make the next clip.
   *
   * True opens the "What should I explain next?" entry. The entry replaces the script surface
   * while it is open and never clears the draft behind it.
   */
  openNextClip: Boolean = false,
  /**
   * 080 · Start from an Android request.
   *
   * The project an external request saved. The entry opens that exact project and never starts
   * recording, export or sharing.
   */
  openAppFunctionClipId: String? = null,
  /**
   * The one repair a missing dependency needs.
   *
   * The shell opens only that repair with the request's named return, so the person comes back
   * to this project.
   */
  onOpenRepair: (SparkRepair, String) -> Unit = { _, _ -> },
  /** The exact project an external request saved, asked for review. */
  onOpenAppFunctionProject: (String) -> Unit = {},
  /** Find the exact project an external request saved, in Spark. */
  onFindInSpark: (String) -> Unit = {},
  /** The prepared draft to resume. */
  onOpenPreparedDraft: (String) -> Unit = {},
  viewModel: SparkViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val currentOnOpenEditor by rememberUpdatedState(onOpenEditor)
  val currentOnOpenVoice by rememberUpdatedState(onOpenVoice)
  val currentOnOpenCreatorSetup by rememberUpdatedState(onOpenCreatorSetup)
  val currentOnOpenRepair by rememberUpdatedState(onOpenRepair)
  val currentOnOpenAppFunctionProject by rememberUpdatedState(onOpenAppFunctionProject)
  val currentOnFindInSpark by rememberUpdatedState(onFindInSpark)
  val currentOnOpenPreparedDraft by rememberUpdatedState(onOpenPreparedDraft)

  LaunchedEffect(initialIdea) {
    if (initialIdea.isNotBlank()) {
      viewModel.onIntent(SparkIntent.SetInitialIdea(initialIdea))
    }
  }

  // The entry points open the surface; they never reset the draft behind it.
  LaunchedEffect(openNextClip) {
    if (openNextClip) {
      viewModel.onIntent(SparkIntent.OpenNextClip)
    }
  }

  LaunchedEffect(openAppFunctionClipId) {
    openAppFunctionClipId?.let { clipId ->
      viewModel.onIntent(SparkIntent.OpenAppFunctionEntry(clipId))
    }
  }

  LaunchedEffect(viewModel) {
    viewModel.effects.collect { effect ->
      when (effect) {
        is SparkEffect.NavigateToEditor -> currentOnOpenEditor(effect.clipId)
        is SparkEffect.NavigateToVoice -> currentOnOpenVoice(effect.clipId)
        is SparkEffect.OpenCreatorSetup -> currentOnOpenCreatorSetup(effect.clipId)
      }
    }
  }

  // The entry points own their own outcomes, so the script flow keeps its effects untouched.
  LaunchedEffect(viewModel) {
    viewModel.entryEffects.collect { effect ->
      when (effect) {
        is SparkEntryEffect.OpenRepair -> currentOnOpenRepair(effect.repair, effect.projectId)
        is SparkEntryEffect.OpenAppFunctionProject -> currentOnOpenAppFunctionProject(effect.clipId)
        is SparkEntryEffect.FindInSpark -> currentOnFindInSpark(effect.clipId)
        is SparkEntryEffect.OpenPreparedDraft -> currentOnOpenPreparedDraft(effect.clipId)
      }
    }
  }

  SparkDictationHost(
    onIntent = viewModel::onIntent,
    capturing = uiState.dictation.capturing,
  ) { requestDictation ->
    SparkScreenContent(
      uiState = uiState,
      onIntent = viewModel::onIntent,
      onOpenModelManager = onOpenModelManager,
      onOpenPreview = onOpenPreview,
      onBack = onBack,
      embedded = embedded,
      onRequestDictation = requestDictation,
    )
  }
}

/**
 * Owns the microphone permission and the speech recognizer.
 *
 * The permission is requested only on the tap of the microphone control, the transcript is only
 * ever a draft the person reviews, and nothing is submitted or recorded automatically.
 */
@Composable
private fun SparkDictationHost(
  capturing: Boolean,
  onIntent: (SparkIntent) -> Unit,
  content: @Composable (requestDictation: () -> Unit) -> Unit,
) {
  val context = androidx.compose.ui.platform.LocalContext.current
  val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
  var recognizer by remember { mutableStateOf<android.speech.SpeechRecognizer?>(null) }

  fun stopRecognizer() {
    recognizer?.destroy()
    recognizer = null
  }

  LaunchedEffect(capturing) { if (!capturing) stopRecognizer() }

  fun startRecognizer() {
    if (!android.speech.SpeechRecognizer.isRecognitionAvailable(context)) {
      onIntent(SparkIntent.DictationFailed("Dictation is not available on this device. Type instead."))
      return
    }
    stopRecognizer()
    onIntent(SparkIntent.StartDictation)
    val created = android.speech.SpeechRecognizer.createSpeechRecognizer(context)
    created.setRecognitionListener(object : android.speech.RecognitionListener {
      override fun onPartialResults(partialResults: android.os.Bundle?) {
        val text = partialResults
          ?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
          ?.firstOrNull()
          .orEmpty()
        if (text.isNotBlank()) onIntent(SparkIntent.DictationPartial(text))
      }

      override fun onResults(results: android.os.Bundle?) {
        val text = results
          ?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
          ?.firstOrNull()
          .orEmpty()
        onIntent(SparkIntent.DictationFinished(text))
        stopRecognizer()
      }

      override fun onError(error: Int) {
        onIntent(SparkIntent.DictationFailed("Couldn’t hear that. Type instead, or try again."))
        stopRecognizer()
      }

      override fun onReadyForSpeech(params: android.os.Bundle?) = Unit
      override fun onBeginningOfSpeech() = Unit
      override fun onRmsChanged(rmsdB: Float) = Unit
      override fun onBufferReceived(buffer: ByteArray?) = Unit
      override fun onEndOfSpeech() = Unit
      override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit
    })
    recognizer = created
    val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
    }
    created.startListening(intent)
  }

  androidx.compose.runtime.DisposableEffect(Unit) {
    onDispose { stopRecognizer() }
  }

  val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) {
      startRecognizer()
    } else {
      onIntent(SparkIntent.DictationPermissionDenied)
    }
  }

  androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
      if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && recognizer != null) {
        stopRecognizer()
        onIntent(SparkIntent.DiscardDictation)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  content {
    val granted = androidx.core.content.ContextCompat.checkSelfPermission(
      context,
      android.Manifest.permission.RECORD_AUDIO,
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    if (granted) {
      startRecognizer()
    } else {
      permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
    }
  }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun SparkScreenContent(
  uiState: SparkUiState,
  onIntent: (SparkIntent) -> Unit,
  onOpenModelManager: () -> Unit,
  onOpenPreview: (() -> Unit)? = null,
  onBack: (() -> Unit)? = null,
  unifiedContinueFooter: Boolean = false,
  embedded: Boolean = false,
  onRequestDictation: () -> Unit = {},
) {
  val focusManager = LocalFocusManager.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val colors = studioColors()

  // The scroll position survives leaving the Spark tab: it is restored when the surface comes
  // back and saved when it goes away.
  val scrollState = remember { ScrollState(uiState.scrollOffsetPx) }
  DisposableEffect(scrollState) {
    onDispose { onIntent(SparkIntent.UpdateScrollOffset(scrollState.value)) }
  }

  LaunchedEffect(uiState.isGeneratingBeats) {
    if (uiState.isGeneratingBeats) {
      focusManager.clearFocus(force = true)
      keyboardController?.hide()
    }
  }

  // The body is a plain column: embedded in Home it scrolls with the clip list, and standalone it
  // scrolls on its own. A lazy list cannot be nested inside the Home grid.
  val body: @Composable () -> Unit = {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
    ) {
      when {
        uiState.appFunctionEntry != null ->
          SparkAppFunctionEntryContent(entry = uiState.appFunctionEntry, onIntent = onIntent)
        uiState.nextClipVisible ->
          SparkNextClipEntryContent(uiState = uiState, onIntent = onIntent)
        else ->
          SparkScriptBody(
            uiState = uiState,
            onIntent = onIntent,
            unifiedContinueFooter = unifiedContinueFooter,
            onRequestDictation = onRequestDictation,
            onOpenModelManager = onOpenModelManager,
          )
      }
    }
  }

  if (embedded) {
    body()
  } else {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.statusBars)
        .verticalScroll(scrollState)
        .padding(
          start = StudioSpace.s20,
          end = StudioSpace.s20,
          top = StudioSpace.s12,
          bottom = StudioSpace.s48,
        ),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        if (onBack != null) {
          StudioTextAction(label = "Back", onClick = onBack, testTag = "spark_back_button")
        } else {
          Spacer(Modifier.size(StudioSize.minTarget))
        }
        Text(text = "Spark", style = StudioType.title, color = colors.ink)
        if (onOpenPreview != null) {
          StudioTextAction(
            label = "Live preview",
            onClick = onOpenPreview,
            testTag = "spark_open_preview_button",
          )
        } else {
          Spacer(Modifier.size(StudioSize.minTarget))
        }
      }
      body()
    }
  }
}


/**
 * The script surface of Spark: the create card, the inline edits and the four beats.
 *
 * The next-clip and app-function entries replace it while they are open, so the words of the
 * previous project never stand next to the question of the next one.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SparkScriptBody(
  onOpenModelManager: () -> Unit,
  uiState: SparkUiState,
  onIntent: (SparkIntent) -> Unit,
  unifiedContinueFooter: Boolean,
  onRequestDictation: () -> Unit,
) {
  val haptic = LocalHapticFeedback.current
  val focusManager = LocalFocusManager.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val colors = studioColors()
  var draggingIndex by remember { mutableIntStateOf(-1) }
  var dragOffsetY by remember { mutableFloatStateOf(0f) }
  var confirmDiscard by remember { mutableStateOf(false) }
  // A move shows its undo until the person acknowledges it; a later move shows it again.
  var moveNoticeDismissed by remember(uiState.moveHistory.size) { mutableStateOf(false) }

  val ideaFocus = remember { androidx.compose.ui.focus.FocusRequester() }
  val estimatedTotalMs = uiState.beats.sumOf { it.durationMs }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    // ---- 001 Start with the story ----------------------------------------------------
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .testTag("spark_create_card"),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
    ) {
      StudioField(
        modifier = Modifier.focusRequester(ideaFocus),
        value = uiState.ideaInput,
        onValueChange = { onIntent(SparkIntent.UpdateIdea(it)) },
        placeholder = "What do you want to explain?",
        textStyle = StudioType.question,
        minLines = 2,
        maxLines = 4,
        testTag = "spark_idea_input",
      )

      if (uiState.error != null && uiState.generateOperation == null) {
        Text(text = uiState.error, style = StudioType.helper, color = colors.error)
      }

      if (uiState.beats.isEmpty()) {
        StudioPrimaryAction(
          label = "Generate",
          onClick = {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            onIntent(SparkIntent.GenerateBeats)
          },
          operation = uiState.generateOperation,
          onOperationAction = { action ->
            when (action) {
              OperationAction.CANCEL -> onIntent(SparkIntent.CancelGeneration)
              OperationAction.RETRY -> onIntent(SparkIntent.GenerateBeats)
              OperationAction.DISMISS -> onIntent(SparkIntent.DismissError)
              else -> Unit
            }
          },
          testTag = "spark_generate_button",
        )
      } else if (confirmDiscard) {
        Text(
          text = "Discard this draft and start a new story?",
          style = StudioType.helper,
          color = colors.muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
          StudioTextAction(
            label = "Keep this draft",
            onClick = { confirmDiscard = false },
            testTag = "spark_keep_draft_button",
          )
          StudioTextAction(
            label = "Discard",
            onClick = {
              confirmDiscard = false
              onIntent(SparkIntent.StartNewStory)
            },
            testTag = "spark_discard_draft_button",
          )
        }
      } else {
        if (uiState.generateOperation != null) {
        // Regenerating over existing beats keeps the one operation presenter on screen.
        StudioOperationPresenter(
          record = uiState.generateOperation,
          onAction = { action ->
            when (action) {
              OperationAction.CANCEL -> onIntent(SparkIntent.CancelGeneration)
              OperationAction.RETRY -> onIntent(SparkIntent.GenerateBeats)
              OperationAction.DISMISS -> onIntent(SparkIntent.DismissError)
              else -> Unit
            }
          },
          testTag = "spark_generate_operation",
        )
      }
      Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
          StudioTextAction(
            label = "New story",
            onClick = { confirmDiscard = true },
            testTag = "spark_new_story_button",
          )
          if (uiState.anglesSourceIdea.isNotBlank() && uiState.anglesSourceIdea != uiState.ideaInput) {
            StudioTextAction(
              label = "Restore my original",
              onClick = { onIntent(SparkIntent.RestoreOriginalIdea) },
              testTag = "spark_restore_idea_button",
            )
          }
        }
      }

      if (uiState.generateOperation?.phase == com.clipstudio.core.model.OperationPhase.FAILED) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
          StudioTextAction(label = "Open AI Models", onClick = onOpenModelManager, testTag = "spark_models")
          StudioTextAction(
            label = "Write it myself",
            onClick = { onIntent(SparkIntent.WriteManually) },
            testTag = "spark_manual",
          )
        }
      } else if (uiState.beats.isEmpty() && !uiState.isGeneratingBeats) {
        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
          verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
        ) {
          StudioTextAction(
            label = "Explore angles",
            onClick = { onIntent(SparkIntent.OpenAngles) },
            testTag = "spark_angles_button",
          )
          StudioTextAction(
            label = "Use the microphone",
            onClick = onRequestDictation,
            enabled = !uiState.dictation.capturing,
            testTag = "spark_dictate_button",
          )
        }
      }
    }

    // ---- 002 Speak the idea ----------------------------------------------------------
    if (uiState.dictation.capturing || uiState.dictation.ready || uiState.dictation.unavailableReason != null) {
      DictationPanel(dictation = uiState.dictation, onIntent = onIntent) {
        onIntent(SparkIntent.DiscardDictation)
        ideaFocus.requestFocus()
        keyboardController?.show()
      }
    }

    // ---- 003 Choose an opening -------------------------------------------------------
    if (uiState.anglesVisible) {
      AnglesPanel(uiState = uiState, onIntent = onIntent)
    }

    // ---- 004 Read all four beats -----------------------------------------------------
    if (uiState.beats.isNotEmpty()) {
      Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s4)) {
        Text(
          text = if (uiState.beats.any { it.narration.isBlank() }) "Write your four beats" else "A " + (estimatedTotalMs / 1_000L) + "-second draft",
          style = StudioType.title,
          color = colors.ink,
        )
        Text(
          text = if (uiState.beats.any { it.narration.isBlank() }) "Write each line as you’d say it." else "Durations are estimates until you hear it.",
          style = StudioType.helper,
          color = colors.muted,
        )
      }

      uiState.beats.forEachIndexed { index, beat ->
        if (beat.id.startsWith("manual-")) {
          Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s4)) {
            Text("${index + 1}  ${beat.role.displayTitle}", style = StudioType.helper, color = colors.muted)
            StudioField(
              value = beat.narration,
              onValueChange = { onIntent(SparkIntent.EditBeatNarration(beat.id, it)) },
              placeholder = when (index) {
                0 -> "What will make them stop?"
                1 -> "Why does it matter?"
                2 -> "Give one concrete example."
                else -> "What should they remember?"
              },
              textStyle = StudioType.script,
              maxLines = 8,
              testTag = "beat_narration_$index",
            )
          }
          return@forEachIndexed
        }
        val isDragging = draggingIndex == index
        BeatCard(
          beat = beat,
          index = index,
          totalCount = uiState.beats.size,
          uiState = uiState,
          isDragging = isDragging,
          dragTranslationY = if (isDragging) dragOffsetY else 0f,
          onIntent = onIntent,
          onMoveUp = {
            if (index > 0) {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onIntent(SparkIntent.MoveBeat(index, index - 1))
            }
          },
          onMoveDown = {
            if (index < uiState.beats.lastIndex) {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onIntent(SparkIntent.MoveBeat(index, index + 1))
            }
          },
          onDragStart = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            draggingIndex = index
            dragOffsetY = 0f
          },
          onDragDelta = { deltaY ->
            dragOffsetY += deltaY
            val swapThresholdPx = 180f
            if (dragOffsetY > swapThresholdPx && draggingIndex in 0 until uiState.beats.lastIndex) {
              val target = draggingIndex + 1
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onIntent(SparkIntent.MoveBeat(draggingIndex, target))
              draggingIndex = target
              dragOffsetY -= swapThresholdPx
            } else if (dragOffsetY < -swapThresholdPx && draggingIndex > 0) {
              val target = draggingIndex - 1
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onIntent(SparkIntent.MoveBeat(draggingIndex, target))
              draggingIndex = target
              dragOffsetY += swapThresholdPx
            }
          },
          onDragEnd = {
            draggingIndex = -1
            dragOffsetY = 0f
          },
          modifier = Modifier.zIndex(if (isDragging) 2f else 0f),
        )
      }

      // ---- 005 Move a beat: an accessible alternative to drag ------------------------
      if (uiState.moveHistory.isNotEmpty() && !moveNoticeDismissed) {
        Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
          StudioTextAction(
            label = "Undo move",
            onClick = { onIntent(SparkIntent.UndoMove) },
            testTag = "spark_undo_move_button",
          )
          StudioTextAction(
            label = "Done",
            onClick = { moveNoticeDismissed = true },
            testTag = "spark_move_done_button",
          )
        }
      }

      // ---- 008 Bring your own voice --------------------------------------------------
      // While the creator question is open it owns the one primary action on the screen.
      if (uiState.identityPromptVisible) {
        IdentityPanel(uiState = uiState, onIntent = onIntent)
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
          val missing = uiState.beats.firstOrNull { it.narration.isBlank() }
          StudioPrimaryAction(
            label = "Make my clip",
            enabled = missing == null,
            unavailableReason = missing?.let { "Write the ${it.role.displayTitle.lowercase()} before continuing." },
            onClick = { onIntent(SparkIntent.MakeMyClip) },
            operation = uiState.saveOperation,
            testTag = "spark_to_voice_button",
          )
          StudioTextAction(
            label = if (unifiedContinueFooter) "Skip straight to timeline" else "Skip to the timeline",
            onClick = { onIntent(SparkIntent.SaveAndOpenEditor) },
            enabled = uiState.saveOperation == null && missing == null,
            testTag = "spark_to_editor_button",
          )
        }
      }
    }
  }
}

@Composable
private fun DictationPanel(
  dictation: DictationState,
  onIntent: (SparkIntent) -> Unit,
  onType: () -> Unit,
) {
  val colors = studioColors()
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("spark_dictation_panel"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    StudioDivider()
    when {
      dictation.capturing -> {
        Text(text = "Listening…", style = StudioType.helper, color = colors.muted)
        StudioMicRecordButton(
          capturing = true,
          onToggle = { onIntent(SparkIntent.DictationFailed("Dictation stopped.")) },
          testTag = "spark_dictation_stop",
        )
      }
      dictation.ready -> {
        Text(text = "Check the words before you use them.", style = StudioType.helper, color = colors.muted)
        StudioField(
          value = dictation.draft,
          onValueChange = { onIntent(SparkIntent.UpdateDictationDraft(it)) },
          minLines = 2,
          maxLines = 4,
          testTag = "spark_dictation_draft",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
          StudioTextAction(
            label = "Use these words",
            onClick = { onIntent(SparkIntent.UseDictatedWords) },
            testTag = "spark_dictation_use",
          )
          StudioTextAction(
            label = "Type instead",
            onClick = onType,
            testTag = "spark_dictation_discard",
          )
        }
      }
      else -> {
        Text(
          text = dictation.unavailableReason.orEmpty(),
          style = StudioType.helper,
          color = colors.error,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
          StudioTextAction(
            label = "Type instead",
            onClick = onType,
            testTag = "spark_dictation_discard",
          )
        }
      }
    }
  }
}

@Composable
private fun AnglesPanel(
  uiState: SparkUiState,
  onIntent: (SparkIntent) -> Unit,
) {
  val colors = studioColors()
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("spark_angles_panel"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    StudioDivider()
    Text(text = "Choose an opening", style = StudioType.title, color = colors.ink)
    Text(
      text = "Your idea stays as it is unless you use one of these.",
      style = StudioType.helper,
      color = colors.muted,
    )
    StudioOperationPresenter(
      record = uiState.anglesOperation,
      onAction = { action ->
        if (action == OperationAction.CANCEL) onIntent(SparkIntent.CloseAngles)
      },
      testTag = "spark_angles_operation",
    )
    // Nothing starts selected: a proposal changes the project only when it is used.
    uiState.angleProposals.forEachIndexed { index, proposal ->
      Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s4)) {
        Text(text = proposal, style = StudioType.script, color = colors.ink)
        StudioTextAction(
          label = if (index == 0) "Use the first angle" else "Use this angle",
          onClick = { onIntent(SparkIntent.UseAngle(index)) },
          testTag = "spark_angle_use_$index",
        )
      }
    }
    StudioTextAction(
      label = "Keep my original",
      onClick = { onIntent(SparkIntent.CloseAngles) },
      testTag = "spark_angles_keep_original",
    )
  }
}

@Composable
private fun IdentityPanel(
  uiState: SparkUiState,
  onIntent: (SparkIntent) -> Unit,
) {
  val colors = studioColors()
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("spark_identity_panel"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    StudioDivider()
    Text(
      text = "Use your own voice and portrait in this clip.",
      style = StudioType.transcript,
      color = colors.ink,
    )
    StudioPrimaryAction(
      label = "Set up my voice",
      onClick = { onIntent(SparkIntent.SetUpMyVoice) },
      testTag = "spark_setup_voice_button",
    )
    StudioTextAction(
      label = "Use saved creator",
      onClick = { onIntent(SparkIntent.UseSavedCreator) },
      enabled = uiState.hasSavedCreator,
      testTag = "spark_use_saved_creator_button",
    )
    if (!uiState.hasSavedCreator) {
      Text(
        text = "No saved creator yet. Set up your voice first.",
        style = StudioType.helper,
        color = colors.muted,
      )
    }
    StudioTextAction(
      label = "Back to script",
      onClick = { onIntent(SparkIntent.BackToScript) },
      testTag = "spark_back_to_script_button",
    )
  }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun BeatCard(
  beat: StoryBeat,
  index: Int,
  totalCount: Int,
  uiState: SparkUiState,
  isDragging: Boolean,
  dragTranslationY: Float,
  onIntent: (SparkIntent) -> Unit,
  onMoveUp: () -> Unit,
  onMoveDown: () -> Unit,
  onDragStart: () -> Unit,
  onDragDelta: (Float) -> Unit,
  onDragEnd: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val latestOnDragStart by rememberUpdatedState(onDragStart)
  val latestOnDragDelta by rememberUpdatedState(onDragDelta)
  val latestOnDragEnd by rememberUpdatedState(onDragEnd)
  val sentences = remember(beat.narration) { splitSentences(beat.narration) }
  val generated = uiState.originalNarrations[beat.id]
  val proposal = uiState.rewriteProposals[beat.id]
  val editing = uiState.sentenceEdit?.takeIf { it.beatId == beat.id }
  val history = uiState.narrationHistory[beat.id].orEmpty()

  Column(
    modifier = modifier
      .fillMaxWidth()
      .graphicsLayer {
        translationY = dragTranslationY
        val scale = if (isDragging) 1.02f else 1f
        scaleX = scale
        scaleY = scale
      }
      .background(colors.surface, RoundedCornerShape(StudioRadius.preview))
      .padding(StudioSpace.s16)
      .testTag("spark_beat_card_$index"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        // The drag handle is a full 48 dp target, not a 24 dp glyph.
        Box(
          modifier = Modifier
            .size(StudioSize.minTarget)
            .pointerInput(beat.id) {
              detectVerticalDragGestures(
                onDragStart = { latestOnDragStart() },
                onDragEnd = { latestOnDragEnd() },
                onDragCancel = { latestOnDragEnd() },
                onVerticalDrag = { change, dragAmount ->
                  change.consume()
                  latestOnDragDelta(dragAmount)
                },
              )
            }
            .testTag("spark_beat_drag_handle_$index"),
          contentAlignment = Alignment.Center,
        ) {
          StudioGlyphs["move"]?.let { glyph ->
            StudioIcon(glyph = glyph, contentDescription = "Drag beat ${index + 1} to reorder")
          }
        }
        Text(text = "${index + 1}  ${beat.role.displayTitle}", style = StudioType.helper, color = colors.muted)
      }
    }
    // The accessible moves sit on their own line, so a large text size can never squeeze them.
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StudioTextAction(
        label = "Move up",
        onClick = onMoveUp,
        enabled = index > 0,
        testTag = "spark_beat_move_up_$index",
      )
      StudioTextAction(
        label = "Move down",
        onClick = onMoveDown,
        enabled = index < totalCount - 1,
        testTag = "spark_beat_move_down_$index",
      )
    }

    // ---- 006 Make it speakable: tap a sentence to type, only changed words are marked ----
    sentences.forEachIndexed { sentenceIndex, span ->
      val isEditingThis = editing?.sentenceIndex == sentenceIndex
      if (isEditingThis) {
        Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
          StudioField(
            value = span.text,
            onValueChange = { onIntent(SparkIntent.EditSentence(beat.id, sentenceIndex, it)) },
            textStyle = StudioType.transcript,
            minLines = 2,
            maxLines = 8,
            testTag = "beat_sentence_${index}_$sentenceIndex",
          )
          if (editing != null && editing.baseline.isNotBlank() && editing.baseline.trim() != span.text.trim()) {
            // Only the words that differ from the sentence as it was are marked.
            Text(
              text = highlightChangedWords(
                text = editing.baseline,
                ranges = changedWordRanges(span.text, editing.baseline),
                colors = colors,
              ),
              style = StudioType.helper,
              color = colors.muted,
              modifier = Modifier.testTag("beat_sentence_before_${index}_$sentenceIndex"),
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
            StudioTextAction(
              label = "Keep changes",
              onClick = { onIntent(SparkIntent.EndSentenceEdit) },
              testTag = "beat_sentence_done_${index}_$sentenceIndex",
            )
            if (isLongBreathGroup(span.text)) {
              StudioTextAction(
                label = "Split here",
                onClick = { onIntent(SparkIntent.SplitSentenceHere(beat.id, sentenceIndex)) },
                testTag = "beat_sentence_split_${index}_$sentenceIndex",
              )
            }
          }
        }
      } else {
        Text(
          text = highlightChangedWords(
            text = span.text,
            ranges = if (generated != null) {
              changedWordRanges(
                splitSentences(generated).getOrNull(sentenceIndex)?.text ?: span.text,
                span.text,
              )
            } else {
              emptyList()
            },
            colors = colors,
          ),
          style = StudioType.transcript,
          color = colors.ink,
          modifier = Modifier
            .fillMaxWidth()
            .clickable { onIntent(SparkIntent.BeginSentenceEdit(beat.id, sentenceIndex)) }
            .padding(vertical = StudioSpace.s8)
            .testTag("beat_narration_${index}_$sentenceIndex"),
        )
      }
    }

    if (sentences.isEmpty()) {
      StudioField(
        value = beat.narration,
        placeholder = beat.role.displayTitle,
        onValueChange = { onIntent(SparkIntent.EditBeatNarration(beat.id, it)) },
        textStyle = StudioType.transcript,
        minLines = 2,
        testTag = "beat_narration_$index",
      )
    }

    // ---- 007 Accept a rewrite: the proposal is shown in context and stays inert ----------
    if (proposal != null) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .testTag("spark_rewrite_proposal_$index"),
        verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
      ) {
        StudioDivider()
        Text(
          text = "Proposed ${proposal.tone.label.lowercase()} wording",
          style = StudioType.helper,
          color = colors.muted,
        )
        Text(
          text = highlightChangedWords(
            text = proposal.proposed.ifBlank { proposal.original },
            ranges = changedWordRanges(proposal.original, proposal.proposed),
            colors = colors,
          ),
          style = StudioType.transcript,
          color = colors.ink,
        )
        StudioOperationPresenter(
          record = uiState.rewriteOperations[beat.id],
          onAction = { action ->
            if (action == OperationAction.CANCEL) onIntent(SparkIntent.CancelBeatRewrite(beat.id))
          },
          placement = OperationPlacement.UNDER_SENTENCE,
          testTag = "spark_rewrite_operation_$index",
        )
        if (!proposal.streaming) {
          Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
            StudioTextAction(
              label = "Use rewrite",
              onClick = { onIntent(SparkIntent.AcceptRewrite(beat.id)) },
              testTag = "spark_rewrite_accept_$index",
            )
            StudioTextAction(
              label = "Keep original",
              onClick = { onIntent(SparkIntent.RejectRewrite(beat.id)) },
              testTag = "spark_rewrite_reject_$index",
            )
          }
        }
      }
    }

    val rewriteOperation = uiState.rewriteOperations[beat.id]
    if (rewriteOperation != null && rewriteOperation.phase.name == "FAILED") {
      StudioOperationPresenter(
        record = rewriteOperation,
        onAction = { action ->
          when (action) {
            OperationAction.RETRY -> onIntent(SparkIntent.RewriteBeat(beat.id, RewriteTone.PUNCHIER))
            else -> onIntent(SparkIntent.RejectRewrite(beat.id))
          }
        },
        placement = OperationPlacement.UNDER_SENTENCE,
        testTag = "spark_rewrite_failed_$index",
      )
    }

    if (uiState.beatErrors[beat.id] != null) {
      Text(text = uiState.beatErrors[beat.id]!!, style = StudioType.helper, color = colors.error)
    }

    // Inline rewrites: they wrap instead of clipping at large text sizes.
    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
    ) {
      RewriteTone.entries.forEach { tone ->
        StudioTextAction(
          label = tone.label,
          onClick = { onIntent(SparkIntent.RewriteBeat(beat.id, tone)) },
          enabled = beat.id !in uiState.rewritingBeatIds && beat.id !in uiState.queuedRewriteBeatIds,
          testTag = "rewrite_beat_${index}_${tone.name.lowercase()}",
        )
      }
    }

    if (beat.id in uiState.rewritingBeatIds || beat.id in uiState.queuedRewriteBeatIds) {
      StudioTextAction(
        label = if (beat.id in uiState.rewritingBeatIds) "Stop rewrite" else "Cancel queued rewrite",
        onClick = { onIntent(SparkIntent.CancelBeatRewrite(beat.id)) },
        testTag = "cancel_rewrite_beat_$index",
      )
    }

    if (history.isNotEmpty()) {
      StudioTextAction(
        label = "Previous version",
        onClick = { onIntent(SparkIntent.RestorePreviousVersion(beat.id)) },
        testTag = "spark_previous_version_$index",
      )
    }
  }
}

@Composable
private fun highlightChangedWords(
  text: String,
  ranges: List<IntRange>,
  colors: com.clipstudio.core.designsystem.theme.StudioColors,
) = buildAnnotatedString {
  if (ranges.isEmpty()) {
    append(text)
    return@buildAnnotatedString
  }
  var cursor = 0
  ranges.sortedBy { it.first }.forEach { range ->
    val start = range.first.coerceIn(0, text.length)
    val end = (range.last + 1).coerceIn(start, text.length)
    if (start > cursor) append(text.substring(cursor, start))
    withStyle(SpanStyle(background = colors.accent.copy(alpha = 0.28f))) {
      append(text.substring(start, end))
    }
    cursor = end
  }
  if (cursor < text.length) append(text.substring(cursor))
}
