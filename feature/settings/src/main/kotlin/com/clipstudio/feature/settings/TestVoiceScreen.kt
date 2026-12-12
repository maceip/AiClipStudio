package com.clipstudio.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.SettingsRepository
import com.clipstudio.core.designsystem.components.StudioCompactAction
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.operation.OperationPlacement
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Everything the audition surface renders.
 */
data class TestVoiceUiState(
  val session: TestVoiceSession = TestVoiceSession(),
  /** The named return of the detour. */
  val returnLabel: String = "Return to Settings",
)

/** Every decision the audition surface can offer. */
sealed interface TestVoiceIntent {
  /** Plays the sample of the selected engine. */
  data object PlaySample : TestVoiceIntent
  /** The platform reports that the sample finished. */
  data object SampleFinished : TestVoiceIntent
  /** The platform reports that the sample failed. */
  data class SampleFailed(val reason: String) : TestVoiceIntent
  /** Saves the choice. It is the one choice Settings and AI Models share. */
  data object Commit : TestVoiceIntent
  /** Opens the model list. */
  data object ChooseModel : TestVoiceIntent
  data object Return : TestVoiceIntent
  data class Operation(val action: OperationAction) : TestVoiceIntent
}

/**
 * The audition surface, entry 083.
 *
 * The sample is heard before the choice is saved, and the sentence under the sample says which
 * voice is speaking. A different speaker is never substituted silently.
 */
@Composable
fun TestVoiceScreenContent(
  uiState: TestVoiceUiState,
  onIntent: (TestVoiceIntent) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  val session = uiState.session
  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20)
      .testTag("test_voice_screen"),
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
  ) {
    Text(
      text = "Test voice",
      style = StudioType.title,
      color = colors.ink,
      modifier = Modifier.testTag("test_voice_title"),
    )

    // The sample is the sentence that is read out loud.
    Text(
      text = session.sampleText,
      style = StudioType.script,
      color = colors.ink,
      modifier = Modifier.testTag("test_voice_sample"),
    )

    // Which voice speaks the sample. It is stated, never assumed.
    Text(
      text = session.voiceNotice,
      style = StudioType.helper,
      color = colors.muted,
      modifier = Modifier.testTag("test_voice_notice"),
    )

    // The voice that was heard is stated once. While the operation record carries the same
    // sentence, the record is the one that says it.
    val heardLine = session.heardVoiceSource?.let { heard ->
      "You heard the " + TestVoiceSession.voiceSourceLabel(heard) + "."
    }
    if (heardLine != null && session.operation?.message != heardLine) {
      Text(
        text = heardLine,
        style = StudioType.helper,
        color = colors.ink,
        modifier = Modifier.testTag("test_voice_heard"),
      )
    }

    StudioPrimaryAction(
      label = if (session.phase == TestVoicePhase.PLAYING) "Playing the sample…" else "Play sample",
      onClick = { onIntent(TestVoiceIntent.PlaySample) },
      enabled = session.phase != TestVoicePhase.PLAYING,
      unavailableReason = if (session.phase == TestVoicePhase.PLAYING) "The sample is still playing." else null,
      testTag = "test_voice_play",
    )

    if (session.canCommit) {
      StudioCompactAction(
        label = "Done",
        onClick = { onIntent(TestVoiceIntent.Commit) },
        testTag = "test_voice_commit",
      )
    }

    StudioTextAction(
      label = "Choose a model",
      onClick = { onIntent(TestVoiceIntent.ChooseModel) },
      testTag = "test_voice_choose_model",
    )

    session.operation?.let { record ->
      StudioOperationPresenter(
        record = record,
        onAction = { action -> onIntent(TestVoiceIntent.Operation(action)) },
        placement = OperationPlacement.BELOW_ACTION,
        testTag = "test_voice_operation",
      )
    }

    if (session.message != null && session.operation == null) {
      Text(
        text = session.message,
        style = StudioType.helper,
        color = colors.muted,
        modifier = Modifier.testTag("test_voice_message"),
      )
    }

    StudioReturnAction(
      returnLabel = uiState.returnLabel,
      onReturn = { onIntent(TestVoiceIntent.Return) },
      modifier = Modifier.fillMaxWidth(),
      testTag = "test_voice_return",
    )
  }
}

/**
 * The audition host.
 *
 * The synthesis engine is a platform boundary in this batch: the session records what the
 * platform reports, and [sampleFinished] is where the platform says the sample is over. The
 * screen never claims that a sample played on its own.
 */
@HiltViewModel
class TestVoiceViewModel @Inject constructor(
  private val settingsRepository: SettingsRepository,
  private val creatorCloneStore: CreatorCloneStore,
  private val audition: VoiceAudition,
) : ViewModel() {

  private val _session = MutableStateFlow(TestVoiceSession())
  val session: StateFlow<TestVoiceSession> = _session.asStateFlow()

  init {
    viewModelScope.launch {
      combine(settingsRepository.settings, creatorCloneStore.profile) { settings, profile ->
        SpeechChoice.of(settings) to profile.hasVoiceClone
      }.collect { (choice, hasVoice) ->
        _session.update { current ->
          if (current.choice == choice && current.savedVoiceAvailable == hasVoice) current
          else TestVoiceSession(choice = choice, savedVoiceAvailable = hasVoice)
        }
      }
    }
  }

  suspend fun play(request: TestVoiceSession) {
    try {
      val settings = settingsRepository.settings.first()
      check(SpeechChoice.of(settings) == request.choice) { "Voice changed. Try again." }
      val speaker = creatorCloneStore.profile.first().voiceSpeakerBinPath.takeIf { request.speaksWithSavedVoice }
      audition.play(request, settings.preferredBackend, speaker)
      _session.update { if (it === request) it.sampleFinished(request.choice.engine) else it }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      val reason = error.message.orEmpty()
      val message = when {
        reason.contains("missing", ignoreCase = true) -> "Download ${request.choice.engine.label} in AI Models, then try again."
        reason.isBlank() -> "Couldn’t play this sample."
        else -> reason
      }
      _session.update { if (it === request) it.sampleFailed(message) else it }
    }
  }

  fun onIntent(intent: TestVoiceIntent) {
    when (intent) {
      TestVoiceIntent.PlaySample -> _session.update { it.playSample() }
      TestVoiceIntent.SampleFinished -> _session.update { it.sampleFinished(it.choice.engine) }
      is TestVoiceIntent.SampleFailed -> _session.update { it.sampleFailed(intent.reason) }
      TestVoiceIntent.Commit -> _session.update { it.commit() }
      TestVoiceIntent.ChooseModel -> Unit
      TestVoiceIntent.Return -> Unit
      is TestVoiceIntent.Operation -> when (intent.action) {
        OperationAction.RETRY -> _session.update { it.playSample() }
        OperationAction.DISMISS -> _session.update { it.dismissOperation() }
        else -> Unit
      }
    }
  }
}

@Composable
fun TestVoiceScreen(
  onReturn: () -> Unit,
  onChooseModel: () -> Unit,
  viewModel: TestVoiceViewModel = hiltViewModel(),
) {
  val session by viewModel.session.collectAsStateWithLifecycle()
  LaunchedEffect(session) {
    if (session.phase == TestVoicePhase.PLAYING) viewModel.play(session)
  }
  androidx.compose.runtime.DisposableEffect(viewModel) {
    onDispose { viewModel.onIntent(TestVoiceIntent.Operation(OperationAction.DISMISS)) }
  }
  TestVoiceScreenContent(
    uiState = TestVoiceUiState(session = session),
    onIntent = { intent ->
      when (intent) {
        TestVoiceIntent.ChooseModel -> onChooseModel()
        TestVoiceIntent.Return, TestVoiceIntent.Commit -> onReturn()
        else -> viewModel.onIntent(intent)
      }
    },
  )
}
