package com.clipstudio.core.designsystem.operation

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.theme.LocalStudioMotion
import com.clipstudio.core.designsystem.theme.StudioMotion
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import kotlinx.coroutines.delay

/**
 * Where the one operation line may sit. The style guide allows exactly three positions:
 * below the initiating action, under the affected sentence, or beneath the queued item.
 */
enum class OperationPlacement {
  BELOW_ACTION,
  UNDER_SENTENCE,
  BENEATH_QUEUE_ITEM,
}

/** True when the person asked for reduced motion. */
@Composable
fun isReducedMotion(): Boolean =
  LocalStudioMotion.current.preference == MotionPreference.REDUCED

/**
 * The single shared operation presenter.
 *
 * Every slow action in the app is presented by this composable; no feature implements its own
 * loading gesture. It renders:
 *
 * * the readable verb and the phase sentence,
 * * the thin 2 dp chartreuse line, which appears only after [StudioMotion.progressDelayMs] and only
 *   in Pending and Checkpoint,
 * * measured progress when [OperationRecord.measuredFraction] is reliable, and a moving line
 *   otherwise,
 * * a static line and the live verb when the person asked for reduced motion,
 * * the actions the record allows,
 * * one accessibility announcement per phase change, never one per progress tick,
 * * an error that stays until it is resolved or dismissed.
 */
@Composable
fun StudioOperationPresenter(
  record: OperationRecord?,
  onAction: (OperationAction) -> Unit,
  modifier: Modifier = Modifier,
  placement: OperationPlacement = OperationPlacement.BELOW_ACTION,
  testTag: String? = null,
) {
  if (record == null) return
  val colors = studioColors()
  val reducedMotion = isReducedMotion()

  // The line is delayed so a fast operation never flashes a progress indicator.
  var lineVisible by remember(record.id) { mutableStateOf(false) }
  LaunchedEffect(record.id, record.phase, placement) {
    lineVisible = false
    if (record.showsProgressLine) {
      delay(StudioMotion.progressDelayMs.toLong())
      lineVisible = true
    }
  }

  // An error stays until it is resolved or explicitly dismissed.
  var dismissedId by remember { mutableStateOf<String?>(null) }
  val dismissed = dismissedId == record.id && record.keepsErrorUntilDismissed

  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(
        top = when (placement) {
          // Under the affected sentence the line sits tight against the text it belongs to.
          OperationPlacement.UNDER_SENTENCE -> StudioSpace.s4
          OperationPlacement.BENEATH_QUEUE_ITEM -> StudioSpace.s8
          OperationPlacement.BELOW_ACTION -> StudioSpace.s8
        },
      )
      .let { base -> if (testTag != null) base.testTag(testTag) else base },
    verticalArrangement = Arrangement.spacedBy(StudioSpace.s8),
  ) {
    if (lineVisible && !dismissed) {
      StudioOperationLine(
        record = record,
        reducedMotion = reducedMotion,
        modifier = Modifier.testTag("operation_line"),
      )
    }

    // The live region sits on the phase sentence only, so TalkBack announces a phase change once
    // and never every progress tick.
    val sentence = operationSentence(record)
    if (sentence != null && !dismissed) {
      Text(
        text = sentence,
        style = StudioType.helper,
        color = when (record.phase) {
          OperationPhase.FAILED -> colors.error
          OperationPhase.READY -> colors.success
          else -> colors.muted
        },
        modifier = Modifier
          .testTag("operation_message")
          .semantics { liveRegion = LiveRegionMode.Polite },
      )
    }

    if (!dismissed && record.allowedActions.isNotEmpty()) {
      Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
        record.allowedActions.forEach { action ->
          Text(
            text = actionLabel(action),
            style = StudioType.action,
            color = when (action) {
              OperationAction.CANCEL, OperationAction.DISMISS -> colors.muted
              else -> colors.ink
            },
            modifier = Modifier
              .testTag("operation_action_${action.name.lowercase()}")
              .clickable {
                if (action == OperationAction.DISMISS) dismissedId = record.id
                onAction(action)
              }
              .padding(vertical = StudioSpace.s8),
          )
        }
      }
    }
  }
}

/** The readable sentence for the current phase, or null when the phase has nothing to say. */
fun operationSentence(record: OperationRecord): String? = when (record.phase) {
  OperationPhase.PRESS -> null
  OperationPhase.PENDING -> record.verb
  OperationPhase.CHECKPOINT ->
    if (record.mayLeave) "${record.message ?: record.verb} You can leave." else record.message ?: record.verb
  OperationPhase.READY -> record.message
  OperationPhase.FAILED -> record.message ?: "${record.verb} failed."
  OperationPhase.CANCELED -> record.message
}

/** The visible label for an allowed action. */
fun actionLabel(action: OperationAction): String = when (action) {
  OperationAction.RETRY -> "Retry"
  OperationAction.CANCEL -> "Cancel"
  OperationAction.DISMISS -> "Dismiss"
  OperationAction.LEAVE -> "Leave"
  OperationAction.UNDO -> "Undo"
  OperationAction.RETURN -> "Return"
}

@Composable
private fun StudioOperationLine(
  record: OperationRecord,
  reducedMotion: Boolean,
  modifier: Modifier = Modifier,
) {
  val colors = studioColors()
  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(StudioSize.progress)
      .background(colors.divider),
  ) {
    when {
      // Measured progress replaces the moving line, and only when the fraction is reliable.
      record.hasReliableFraction -> {
        Box(
          modifier = Modifier
            .fillMaxWidth(record.measuredFraction ?: 0f)
            .height(StudioSize.progress)
            .background(colors.accent),
        )
      }
      // Reduced motion keeps a still line and the live verb; nothing moves.
      reducedMotion -> {
        Box(
          modifier = Modifier
            .fillMaxWidth(STATIC_LINE_FRACTION)
            .height(StudioSize.progress)
            .background(colors.accent),
        )
      }
      else -> {
        val transition = rememberInfiniteTransition(label = "operation-line")
        val travel by transition.animateFloat(
          initialValue = 0f,
          targetValue = 1f,
          animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = StudioMotion.indeterminateMs),
            repeatMode = RepeatMode.Restart,
          ),
          label = "operation-line-travel",
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
          val segmentWidth = maxWidth * MOVING_SEGMENT_FRACTION
          Box(
            modifier = Modifier
              .offset(x = (maxWidth - segmentWidth) * travel)
              .width(segmentWidth)
              .height(StudioSize.progress)
              .background(colors.accent),
          )
        }
      }
    }
  }
}

private const val STATIC_LINE_FRACTION = 0.35f
private const val MOVING_SEGMENT_FRACTION = 0.3f
