package com.clipstudio.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import kotlin.math.abs

private enum class TimelineDragTarget {
  START_HANDLE,
  END_HANDLE,
  PLAYHEAD,
}

@Composable
internal fun MultiTrackTimelineCard(
  beats: List<StoryBeat>,
  attachedAssets: List<BrollAsset>,
  @Suppress("UNUSED_PARAMETER") filmstripFrames: List<Bitmap>,
  totalDurationMs: Long,
  trimRange: TrimRange,
  playheadMs: Long,
  frameStepMs: Long,
  @Suppress("UNUSED_PARAMETER") zoomScale: Float,
  @Suppress("UNUSED_PARAMETER") isTrimHandleActive: Boolean,
  @Suppress("UNUSED_PARAMETER") selectedBeatId: String?,
  hasClipVoiceover: Boolean,
  hasUnsavedTrim: Boolean,
  canUndo: Boolean,
  canRedo: Boolean,
  onTrimChange: (Long, Long, Boolean) -> Unit,
  @Suppress("UNUSED_PARAMETER") onSetTrimMode: (Boolean) -> Unit,
  onSeek: (Long) -> Unit,
  @Suppress("UNUSED_PARAMETER") onZoomChange: (Float) -> Unit,
  onSplitAtPlayhead: () -> Unit,
  onRippleDeleteSelected: () -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onCommitTrim: () -> Unit,
  onOpenBroll: () -> Unit = {},
  waveformPeaks: List<Float> = emptyList(),
  showTimelineEditIcons: Boolean = false,
) {
  val safeTotal = totalDurationMs.coerceAtLeast(1_000L)
  val primaryColor = MaterialTheme.colorScheme.primary
  val outlineColor = MaterialTheme.colorScheme.outlineVariant
  val haptic = LocalHapticFeedback.current

  var activeTarget by remember { mutableStateOf<TimelineDragTarget?>(null) }
  var lastHapticFrameTick by remember { mutableLongStateOf(-1L) }
  val latestTrimRange by rememberUpdatedState(trimRange)
  val latestOnTrimChange by rememberUpdatedState(onTrimChange)
  val latestOnSeek by rememberUpdatedState(onSeek)

  val brollAssets = remember(attachedAssets) {
    attachedAssets.filter { it.kind == BrollKind.CAMERA_CAPTURE || it.kind == BrollKind.MEDIA_PICKER }
  }
  val hasAnyVoice = remember(beats, hasClipVoiceover) {
    hasClipVoiceover || beats.any { !it.voiceoverPath.isNullOrBlank() }
  }

  StudioHairlineCard(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("editor_timeline_card"),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(StudioSpacing.md),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.md),
    ) {
      // Clean header matching 7_editor_after.png: Timeline + Save Trim
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Timeline",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          if (showTimelineEditIcons) {
            IconButton(
              onClick = onUndo,
              enabled = canUndo,
              modifier = Modifier.size(36.dp).testTag("editor_timeline_undo"),
            ) {
              Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo", modifier = Modifier.size(18.dp))
            }
            IconButton(
              onClick = onRedo,
              enabled = canRedo,
              modifier = Modifier.size(36.dp).testTag("editor_timeline_redo"),
            ) {
              Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo", modifier = Modifier.size(18.dp))
            }
            IconButton(
              onClick = onSplitAtPlayhead,
              modifier = Modifier.size(36.dp).testTag("editor_timeline_split"),
            ) {
              Icon(Icons.Outlined.ContentCut, contentDescription = "Split beat at playhead", modifier = Modifier.size(18.dp))
            }
            IconButton(
              onClick = onRippleDeleteSelected,
              enabled = beats.size > 1,
              modifier = Modifier.size(36.dp).testTag("editor_timeline_delete"),
            ) {
              Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete beat", modifier = Modifier.size(18.dp))
            }
          }
          Text(
            text = "Save Trim",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (hasUnsavedTrim) primaryColor else primaryColor.copy(alpha = 0.72f),
            modifier = Modifier
              .clip(RoundedCornerShape(8.dp))
              .clickable(onClick = onCommitTrim)
              .padding(horizontal = 6.dp, vertical = 4.dp)
              .testTag("editor_save_trim_button"),
          )
        }
      }

      // Clean chartreuse waveform scrubber & trim bar matching 7_editor_after.png
      Canvas(
        modifier = Modifier
          .fillMaxWidth()
          .height(64.dp)
          .pointerInput(safeTotal) {
            detectTapGestures { offset ->
              val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
              latestOnSeek((fraction * safeTotal).toLong())
            }
          }
          .pointerInput(safeTotal, frameStepMs) {
            detectHorizontalDragGestures(
              onDragStart = { offset ->
                val currentTrim = latestTrimRange
                val w = size.width.toFloat().coerceAtLeast(1f)
                val startX = (currentTrim.startMs.toFloat() / safeTotal.toFloat()) * w
                val endX = (currentTrim.endMs.toFloat() / safeTotal.toFloat()) * w
                val hitSlop = 32.dp.toPx()
                val target = when {
                  abs(offset.x - startX) <= hitSlop -> TimelineDragTarget.START_HANDLE
                  abs(offset.x - endX) <= hitSlop -> TimelineDragTarget.END_HANDLE
                  else -> TimelineDragTarget.PLAYHEAD
                }
                activeTarget = target
                if (target == TimelineDragTarget.START_HANDLE || target == TimelineDragTarget.END_HANDLE) {
                  // Snapshot pre-drag state once for Undo before mutating trim bounds
                  latestOnTrimChange(currentTrim.startMs, currentTrim.endMs, true)
                }
                lastHapticFrameTick = -1L
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              },
              onDragEnd = {
                activeTarget = null
              },
              onDragCancel = { activeTarget = null },
              onHorizontalDrag = { change, _ ->
                change.consume()
                val currentTrim = latestTrimRange
                val w = size.width.toFloat().coerceAtLeast(1f)
                val frac = (change.position.x / w).coerceIn(0f, 1f)
                val rawMs = (frac * safeTotal).toLong()
                val step = frameStepMs.coerceAtLeast(16L)
                val snappedMs = ((rawMs / step) * step).coerceIn(0L, safeTotal)
                val tick = snappedMs / 250L
                if (tick != lastHapticFrameTick) {
                  lastHapticFrameTick = tick
                  haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                when (activeTarget) {
                  TimelineDragTarget.START_HANDLE -> {
                    val newStart = snappedMs.coerceIn(0L, (currentTrim.endMs - 1_000L).coerceAtLeast(0L))
                    latestOnTrimChange(newStart, currentTrim.endMs, false)
                  }
                  TimelineDragTarget.END_HANDLE -> {
                    val newEnd = snappedMs.coerceIn((currentTrim.startMs + 1_000L).coerceAtMost(safeTotal), safeTotal)
                    latestOnTrimChange(currentTrim.startMs, newEnd, false)
                  }
                  TimelineDragTarget.PLAYHEAD, null -> {
                    latestOnSeek(snappedMs)
                  }
                }
              },
            )
          }
          .testTag("timeline_scrub_canvas"),
      ) {
        val barCount = if (waveformPeaks.isNotEmpty()) waveformPeaks.size else 16
        val slotW = size.width / barCount
        val barW = (slotW * 0.56f).coerceIn(8.dp.toPx(), 16.dp.toPx())
        val maxH = size.height * 0.88f
        val minH = size.height * 0.14f
        val startFrac = (trimRange.startMs.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
        val endFrac = (trimRange.endMs.toFloat() / safeTotal.toFloat()).coerceIn(startFrac, 1f)
        val playFrac = (playheadMs.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)

        if (waveformPeaks.isEmpty()) {
          // No recorded/synthesized WAV audio yet — draw a clean flat timeline track line (zero synthetic waves)
          val trackH = 4.dp.toPx()
          val y = (size.height - trackH) / 2f
          drawRoundRect(
            color = outlineColor.copy(alpha = 0.35f),
            topLeft = Offset(0f, y),
            size = Size(size.width, trackH),
            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
          )
          drawRoundRect(
            color = ChartreuseElectric.copy(alpha = 0.8f),
            topLeft = Offset(startFrac * size.width, y),
            size = Size(((endFrac - startFrac) * size.width).coerceAtLeast(2.dp.toPx()), trackH),
            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
          )
        } else {
          for (i in 0 until barCount) {
            val centerFrac = (i + 0.5f) / barCount
            val inTrim = centerFrac in startFrac..endFrac
            val amp = waveformPeaks[i].coerceIn(0f, 1f)
            val barH = (minH + (maxH - minH) * amp).coerceIn(minH, maxH)
            val x = i * slotW + (slotW - barW) / 2f
            val y = (size.height - barH) / 2f
            drawRoundRect(
              color = when {
                !inTrim -> outlineColor.copy(alpha = 0.28f)
                centerFrac <= playFrac -> ChartreuseElectric
                else -> ChartreuseElectric.copy(alpha = 0.88f)
              },
              topLeft = Offset(x, y),
              size = Size(barW, barH),
              cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
          }
        }

        // Subtle trim boundary indicators when trimmed inward
        if (startFrac > 0.01f) {
          val sx = startFrac * size.width
          drawLine(
            color = Color.White.copy(alpha = 0.85f),
            start = Offset(sx, 2.dp.toPx()),
            end = Offset(sx, size.height - 2.dp.toPx()),
            strokeWidth = 2.5.dp.toPx(),
          )
        }
        if (endFrac < 0.99f) {
          val ex = endFrac * size.width
          drawLine(
            color = Color.White.copy(alpha = 0.85f),
            start = Offset(ex, 2.dp.toPx()),
            end = Offset(ex, size.height - 2.dp.toPx()),
            strokeWidth = 2.5.dp.toPx(),
          )
        }

        // Crisp playhead hairline when scrubbed > 0
        if (playheadMs > 0L) {
          val px = playFrac * size.width
          drawLine(
            color = Color.White,
            start = Offset(px, 0f),
            end = Offset(px, size.height),
            strokeWidth = 2.dp.toPx(),
          )
        }
      }

      // Dashed B-Roll attachment slot matching 7_editor_after.png
      val brollBorderColor = outlineColor.copy(alpha = 0.55f)
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.4f))
          .drawBehind {
            drawRoundRect(
              color = brollBorderColor,
              style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
              ),
              cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
            )
          }
          .clickable(onClick = onOpenBroll)
          .padding(horizontal = StudioSpacing.md, vertical = 14.dp)
          .testTag("timeline_broll_slot"),
      ) {
        val label = if (brollAssets.isEmpty()) {
          "No B-Roll clip attached"
        } else if (brollAssets.size == 1) {
          "B-Roll attached · ${brollAssets.first().title}"
        } else {
          "${brollAssets.size} B-Roll clips attached"
        }
        Text(
          text = label,
          style = MaterialTheme.typography.bodyMedium,
          color = if (brollAssets.isEmpty()) {
            MaterialTheme.colorScheme.onSurfaceVariant
          } else {
            MaterialTheme.colorScheme.onSurface
          },
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
