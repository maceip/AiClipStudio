package com.clipstudio.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.feature.editor.DetourDemoIntent
import com.clipstudio.feature.editor.DetourDemoScreenContent
import com.clipstudio.feature.editor.DetourDemoSession
import com.clipstudio.feature.editor.DetourDemoUiState
import com.clipstudio.feature.editor.ModelPickerDetour
import com.clipstudio.feature.editor.SpeechEditingSession
import com.clipstudio.feature.editor.SpeechSentence
import com.clipstudio.feature.editor.SpeechTake
import com.clipstudio.feature.editor.TakeOrigin
import com.clipstudio.feature.editor.TakeStatus
import com.clipstudio.feature.editor.VoiceChoice

/**
 * Entry 094: the detour demo.
 *
 * This is the live simulation the super story asks for. The sentence, the playhead and the working
 * text are on screen the whole time, so it is visible that they survive a detour, a cancellation
 * and a forced failure. Back never cancels a running activation.
 *
 * The boundary is deliberate and it is stated here rather than implied: no voice model is really
 * activated, no video is really imported and no preference is really saved. Every action below
 * moves the rule model of the detour and nothing else. The screen therefore never claims that an
 * import finished or that a preference was written.
 */
@Composable
fun DetourDemoHost(
  /** The clip the detour returns to, when it was opened from inside one. */
  clipId: String?,
  /** The visible named return. A detour always names where it returns to. */
  returnLabel: String,
  onReturn: () -> Unit,
  onBack: () -> Unit,
) {
  val colors = studioColors()
  var detour by remember(clipId, returnLabel) { mutableStateOf(demoSession(clipId, returnLabel)) }
  // The import and the preference are simulated operations. They never touch a file or a setting.
  var simulated by remember { mutableStateOf<OperationRecord?>(null) }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(colors.canvas)
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = StudioSize.gutter, vertical = StudioSpace.s20),
  ) {
    DetourDemoScreenContent(
      uiState = DetourDemoUiState(
        session = detour,
        timeLabel = formatPlayhead(detour.playheadMs),
        operation = simulated,
      ),
      onIntent = { intent ->
        when (intent) {
          is DetourDemoIntent.RequestVoiceModel -> {
            // The demo always asks for a different voice, because the point is to watch a change.
            simulated = null
            detour = detour.copy(
              choice = detour.choice.request(ALTERNATIVE_VOICE_ID, ALTERNATIVE_VOICE_LABEL, newRequestId()),
            )
          }
          DetourDemoIntent.ImportVideo -> {
            detour = detour.copy(choice = detour.choice.copy(pending = null, message = null))
            simulated = simulatedOperation("Importing a video\u2026", "video-import")
          }
          DetourDemoIntent.SavePreference -> {
            detour = detour.copy(choice = detour.choice.copy(pending = null, message = null))
            simulated = simulatedOperation("Saving the preference\u2026", "preference-save")
          }
          DetourDemoIntent.ForceFailure -> {
            val pending = detour.choice.pending
            if (pending != null) {
              // A failed activation keeps the working voice and offers a retry in context.
              detour = detour.complete(pending.requestId, success = false).session
            } else {
              simulated = simulated?.copy(
                phase = OperationPhase.FAILED,
                message = "The operation failed. Nothing was changed.",
                allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
              )
            }
          }
          DetourDemoIntent.ReturnToEditor -> onReturn()
          DetourDemoIntent.Back -> {
            // Back leaves the detour alone: a running activation is never cancelled by a gesture.
            detour = detour.back()
            onBack()
          }
          is DetourDemoIntent.Operation -> when (intent.action) {
            OperationAction.RETRY -> {
              val pending = detour.choice.pending
              if (pending != null) {
                detour = detour.copy(choice = detour.choice.request(pending.voiceId, ALTERNATIVE_VOICE_LABEL, newRequestId()))
              } else {
                simulated = simulated?.copy(
                  phase = OperationPhase.PENDING,
                  message = null,
                  allowedActions = setOf(OperationAction.CANCEL, OperationAction.LEAVE),
                )
              }
            }
            OperationAction.CANCEL -> {
              val pending = detour.choice.pending
              if (pending != null) {
                // Cancelling drops the pending choice only. The voice that works stays active.
                detour = detour.copy(
                  choice = detour.choice.copy(
                    pending = null,
                    message = "Cancelled. " + detour.choice.activeVoiceLabel + " is still active.",
                  ),
                )
              } else {
                simulated = simulated?.copy(
                  phase = OperationPhase.CANCELED,
                  message = "Cancelled. Nothing was changed.",
                  allowedActions = setOf(OperationAction.DISMISS),
                )
              }
            }
            OperationAction.LEAVE -> {
              // Leaving keeps the work running.
              detour = detour.leave()
              onBack()
            }
            OperationAction.DISMISS -> {
              if (detour.choice.pending == null && simulated == null) {
                detour = detour.copy(choice = detour.choice.copy(message = null))
              } else {
                simulated = null
              }
            }
            else -> Unit
          }
        }
      },
    )
  }
}

private const val ALTERNATIVE_VOICE_ID = "voice-maya-2"
private const val ALTERNATIVE_VOICE_LABEL = "Maya 2"
private const val DEMO_SENTENCE_ID = "sentence-3"
private const val DEMO_SENTENCE_TEXT = "At sunset, the train draws on stored energy."

/** A request ID that is unique per tap, so a late result for an older choice can be dropped. */
private fun newRequestId(): String = "detour-demo-" + System.currentTimeMillis()

/** One simulated slow action. It owns exactly one operation record. */
private fun simulatedOperation(verb: String, id: String): OperationRecord = OperationRecord(
  id = id + "-" + System.currentTimeMillis(),
  targetRevision = DEMO_SENTENCE_ID,
  phase = OperationPhase.PENDING,
  verb = verb,
  message = "This is a simulation. Nothing is imported and nothing is saved.",
  allowedActions = setOf(OperationAction.CANCEL, OperationAction.LEAVE),
)

/**
 * The demo detour.
 *
 * The working text, the caret and the playhead are the checkpoint that was taken before the
 * detour opened, so the sentence the person returns to is the sentence they left.
 */
private fun demoSession(clipId: String?, returnLabel: String): DetourDemoSession {
  val projectId = clipId ?: "detour-demo"
  val session = SpeechEditingSession(
    projectId = projectId,
    revision = 16,
    sentences = listOf(
      SpeechSentence(
        id = DEMO_SENTENCE_ID,
        beatId = "beat-3",
        orderIndex = 2,
        captionText = DEMO_SENTENCE_TEXT,
      ),
    ),
    takes = listOf(
      SpeechTake(
        id = "take-3",
        sentenceId = DEMO_SENTENCE_ID,
        number = 1,
        captionText = DEMO_SENTENCE_TEXT,
        audioDurationMs = 4_000L,
        origin = TakeOrigin.MANUAL,
        status = TakeStatus.READY,
        requestId = "render-" + projectId,
        baseRevision = 16,
      ),
    ),
    activeTakeIds = mapOf(DEMO_SENTENCE_ID to "take-3"),
    firstRenderTakeIds = mapOf(DEMO_SENTENCE_ID to "take-3"),
  )
  val requestId = newRequestId()
  return DetourDemoSession(
    requestId = requestId,
    originRoute = clipId?.let { "editor/" + it } ?: "models",
    returnLabel = returnLabel,
    session = session,
    checkpoint = ModelPickerDetour.checkpoint(
      session = session,
      sentenceId = DEMO_SENTENCE_ID,
      text = DEMO_SENTENCE_TEXT,
      caretStart = 10,
      caretEnd = 19,
      playheadMs = 12_000L,
      requestId = requestId,
    ),
    choice = VoiceChoice(
      projectId = projectId,
      revision = 16,
      activeVoiceId = "voice-maya",
      activeVoiceLabel = "Maya",
      savedCloneVoiceId = "voice-maya",
      savedCloneLabel = "Maya",
    ),
  )
}
