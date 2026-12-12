package com.clipstudio.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.clipstudio.core.designsystem.components.StudioHairlineCard
import com.clipstudio.core.designsystem.components.formatTimecode
import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.StudioInfo
import com.clipstudio.core.designsystem.theme.StudioSpacing
import com.clipstudio.core.designsystem.theme.StudioSuccess
import com.clipstudio.core.designsystem.theme.StudioWarning
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class TimelineDragTarget {
  START_HANDLE,
  END_HANDLE,
  PLAYHEAD,
}

@Composable
internal fun MultiTrackTimelineCard(
  beats: List<StoryBeat>,
  attachedAssets: List<BrollAsset>,
  filmstripFrames: List<Bitmap>,
  totalDurationMs: Long,
  trimRange: TrimRange,
  playheadMs: Long,
  frameStepMs: Long,
  zoomScale: Float,
  isTrimHandleActive: Boolean,
  selectedBeatId: String?,
  hasClipVoiceover: Boolean,
  hasUnsavedTrim: Boolean,
  canUndo: Boolean,
  canRedo: Boolean,
  onTrimChange: (Long, Long, Boolean) -> Unit,
  onSetTrimMode: (Boolean) -> Unit,
  onSeek: (Long) -> Unit,
  onZoomChange: (Float) -> Unit,
  onSplitAtPlayhead: () -> Unit,
  onRippleDeleteSelected: () -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onCommitTrim: () -> Unit,
) {
  val safeTotal = totalDurationMs.coerceAtLeast(1_000L)
  val primaryColor = MaterialTheme.colorScheme.primary
  val surfaceTrack = MaterialTheme.colorScheme.surfaceContainerHigh
  val outlineColor = MaterialTheme.colorScheme.outlineVariant
  val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
  val haptic = LocalHapticFeedback.current
  val scrollState = rememberScrollState()

  var activeTarget by remember { mutableStateOf<TimelineDragTarget?>(null) }
  var lastHapticFrameTick by remember { mutableLongStateOf(-1L) }

  val imageBitmaps = remember(filmstripFrames) {
    filmstripFrames.map { it.asImageBitmap() }
  }
  val brollAssets = remember(attachedAssets) {
    attachedAssets.filter { it.kind == BrollKind.CAMERA_CAPTURE || it.kind == BrollKind.MEDIA_PICKER }
  }
  val overlayAssets = remember(attachedAssets) {
    attachedAssets.filter { it.kind != BrollKind.CAMERA_CAPTURE && it.kind != BrollKind.MEDIA_PICKER }
  }

  StudioHairlineCard(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(StudioSpacing.md),
      verticalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
    ) {
      // Header + Undo / Redo + Save Trim
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(StudioSpacing.xs),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            Icons.Outlined.ContentCut,
            contentDescription = null,
            tint = primaryColor,
            modifier = Modifier.size(18.dp),
          )
          Text("Multi-Track Timeline", style = MaterialTheme.typography.titleMedium)
          Text(
            text = "${String.format(Locale.US, "%.1f", zoomScale)}x",
            style = MaterialTheme.typography.labelMedium,
            color = primaryColor,
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onUndo()
            },
            enabled = canUndo,
            modifier = Modifier
              .size(48.dp)
              .testTag("timeline_undo_button"),
          ) {
            Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo timeline edit")
          }
          IconButton(
            onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onRedo()
            },
            enabled = canRedo,
            modifier = Modifier
              .size(48.dp)
              .testTag("timeline_redo_button"),
          ) {
            Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo timeline edit")
          }
        }
      }

      // Precision editing controls: Trim Mode, Split, Ripple Delete, Zoom, Save (zero chips/pills)
      LazyRow(
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        item {
          TimelineInlineAction(
            icon = Icons.Outlined.ContentCut,
            label = if (isTrimHandleActive) "Trimming" else "Trim Handles",
            tint = if (isTrimHandleActive) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
            onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onSetTrimMode(!isTrimHandleActive)
            },
            modifier = Modifier.testTag("timeline_trim_mode_chip"),
          )
        }
        item {
          TimelineInlineAction(
            icon = Icons.Outlined.ContentCut,
            label = "Split",
            tint = MaterialTheme.colorScheme.onSurface,
            onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              onSplitAtPlayhead()
            },
            modifier = Modifier.testTag("timeline_split_button"),
          )
        }
        item {
          val canDelete = selectedBeatId != null && beats.size > 1
          TimelineInlineAction(
            icon = Icons.Outlined.DeleteSweep,
            label = "Ripple Del",
            enabled = canDelete,
            tint = if (canDelete) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              onRippleDeleteSelected()
            },
            modifier = Modifier.testTag("timeline_ripple_delete_button"),
          )
        }
        item {
          TimelineInlineAction(
            icon = Icons.Outlined.ZoomOut,
            label = "−",
            enabled = zoomScale > 1.05f,
            tint = if (zoomScale > 1.05f) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            onClick = { onZoomChange((zoomScale - 0.5f).coerceAtLeast(1f)) },
          )
        }
        item {
          TimelineInlineAction(
            icon = Icons.Outlined.ZoomIn,
            label = "+",
            enabled = zoomScale < 3.95f,
            tint = if (zoomScale < 3.95f) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            onClick = { onZoomChange((zoomScale + 0.5f).coerceAtMost(4f)) },
          )
        }
        if (hasUnsavedTrim) {
          item {
            TimelineInlineAction(
              icon = Icons.Outlined.Check,
              label = "Save Trim",
              tint = StudioSuccess,
              onClick = onCommitTrim,
              modifier = Modifier.testTag("editor_save_trim_button"),
            )
          }
        }
      }

      // Frame-accurate In / Duration / Out readout
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "IN ${formatTimecode(trimRange.startMs)}",
          style = MaterialTheme.typography.labelMedium,
          color = primaryColor,
        )
        Text(
          text = "CLIP ${formatTimecode(trimRange.durationMs)} · ${frameStepMs}ms/f",
          style = MaterialTheme.typography.labelMedium,
        )
        Text(
          text = "OUT ${formatTimecode(trimRange.endMs)}",
          style = MaterialTheme.typography.labelMedium,
          color = primaryColor,
        )
      }

      // Track legend strip
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(StudioSpacing.sm),
      ) {
        TrackLegendDot("V1 Video", ChartreuseElectric)
        TrackLegendDot("A1 Voice", StudioWarning)
        TrackLegendDot("V2 B-Roll", StudioSuccess)
        TrackLegendDot("FX Overlay", StudioInfo)
      }

      // Pinch-to-zoom horizontally scrollable 4-track timeline with filmstrip & haptic trim handles
      BoxWithConstraints(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(14.dp))
          .background(surfaceTrack)
          .pointerInput(zoomScale) {
            detectTransformGestures { _, _, zoom, _ ->
              if (zoom != 1f) {
                onZoomChange((zoomScale * zoom).coerceIn(1f, 4f))
              }
            }
          },
      ) {
        val viewportWidth = if (maxWidth.value.isFinite() && maxWidth > 0.dp) maxWidth else 320.dp
        val timelineWidth = (viewportWidth * zoomScale).coerceAtLeast(viewportWidth)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState),
        ) {
          Canvas(
            modifier = Modifier
              .width(timelineWidth)
              .height(164.dp)
            .pointerInput(safeTotal, trimRange) {
              detectTapGestures { offset ->
                val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                onSeek((fraction * safeTotal).toLong())
              }
            }
            .pointerInput(safeTotal, trimRange, frameStepMs) {
              detectHorizontalDragGestures(
                onDragStart = { startOffset ->
                  val w = size.width.toFloat().coerceAtLeast(1f)
                  val startX = (trimRange.startMs.toFloat() / safeTotal) * w
                  val endX = (trimRange.endMs.toFloat() / safeTotal) * w
                  val distStart = abs(startOffset.x - startX)
                  val distEnd = abs(startOffset.x - endX)
                  activeTarget = when {
                    distStart < 56f && distStart <= distEnd -> {
                      onSetTrimMode(true)
                      onTrimChange(trimRange.startMs, trimRange.endMs, true)
                      haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                      TimelineDragTarget.START_HANDLE
                    }
                    distEnd < 56f -> {
                      onSetTrimMode(true)
                      onTrimChange(trimRange.startMs, trimRange.endMs, true)
                      haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                      TimelineDragTarget.END_HANDLE
                    }
                    else -> TimelineDragTarget.PLAYHEAD
                  }
                },
                onDragEnd = {
                  activeTarget = null
                  lastHapticFrameTick = -1L
                },
                onDragCancel = {
                  activeTarget = null
                  lastHapticFrameTick = -1L
                },
                onHorizontalDrag = { change, _ ->
                  change.consume()
                  val w = size.width.toFloat().coerceAtLeast(1f)
                  val msAtPointer = ((change.position.x / w).coerceIn(0f, 1f) * safeTotal).toLong()
                  val frameTick = msAtPointer / (frameStepMs * 4L).coerceAtLeast(60L)
                  if (frameTick != lastHapticFrameTick && activeTarget != TimelineDragTarget.PLAYHEAD) {
                    lastHapticFrameTick = frameTick
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  }
                  when (activeTarget) {
                    TimelineDragTarget.START_HANDLE -> {
                      onTrimChange(msAtPointer, trimRange.endMs, false)
                      onSeek(msAtPointer)
                    }
                    TimelineDragTarget.END_HANDLE -> {
                      onTrimChange(trimRange.startMs, msAtPointer, false)
                      onSeek(msAtPointer)
                    }
                    TimelineDragTarget.PLAYHEAD -> onSeek(msAtPointer)
                    null -> Unit
                  }
                },
              )
            }
            .testTag("timeline_trimmer_canvas"),
        ) {
          val w = size.width
          val h = size.height
          if (w <= 1f || h <= 1f) return@Canvas
          val pad = 8.dp.toPx()

          // Timecode ruler ticks
          val tickCount = (8 * zoomScale).roundToInt().coerceAtLeast(6)
          val tickStep = w / tickCount
          for (i in 0..tickCount) {
            val tx = i * tickStep
            val tickH = if (i % 2 == 0) 8.dp.toPx() else 4.dp.toPx()
            drawLine(
              color = outlineColor,
              start = Offset(tx, 0f),
              end = Offset(tx, tickH),
              strokeWidth = 1.dp.toPx(),
            )
          }

          // TRACK 1: VIDEO FILMSTRIP + BEAT SEGMENTS
          val track1Y = 12.dp.toPx()
          val track1H = 44.dp.toPx()
          if (imageBitmaps.isNotEmpty()) {
            val frameW = (w / imageBitmaps.size).roundToInt().coerceAtLeast(1)
            imageBitmaps.forEachIndexed { idx, img ->
              drawImage(
                image = img,
                dstOffset = IntOffset(idx * frameW, track1Y.roundToInt()),
                dstSize = IntSize(frameW, track1H.roundToInt()),
              )
            }
          }
          var cursorMs = 0L
          val beatColors = listOf(
            Color(0xFF4C6C00),
            Color(0xFF0077B6),
            Color(0xFF1AA174),
            Color(0xFF7A5600),
          )
          beats.forEachIndexed { idx, beat ->
            val bx = (cursorMs.toFloat() / safeTotal) * w
            val bw = ((beat.durationMs.toFloat() / safeTotal) * w - 2.dp.toPx()).coerceAtLeast(8f)
            val isSelected = beat.id == selectedBeatId
            val alpha = if (imageBitmaps.isNotEmpty()) 0.35f else 0.85f
            drawRoundRect(
              color = beatColors[idx % beatColors.size].copy(alpha = alpha),
              topLeft = Offset(bx, track1Y),
              size = Size(bw, track1H),
              cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
            if (isSelected) {
              drawRect(
                color = ChartreuseElectric,
                topLeft = Offset(bx, track1Y),
                size = Size(bw, 3.dp.toPx()),
              )
            }
            cursorMs += beat.durationMs
          }

          // TRACK 2: VOICE TRACK (per-beat audio takes + waveform)
          val track2Y = track1Y + track1H + 7.dp.toPx()
          val track2H = 28.dp.toPx()
          var voiceCursor = 0L
          beats.forEach { beat ->
            val vx = (voiceCursor.toFloat() / safeTotal) * w
            val vw = ((beat.durationMs.toFloat() / safeTotal) * w - 2.dp.toPx()).coerceAtLeast(8f)
            val hasBeatAudio = hasClipVoiceover || !beat.voiceoverPath.isNullOrBlank()
            val vColor = if (hasBeatAudio) StudioWarning else outlineColor
            drawRoundRect(
              color = vColor.copy(alpha = if (hasBeatAudio) 0.30f else 0.14f),
              topLeft = Offset(vx, track2Y),
              size = Size(vw, track2H),
              cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
            )
            val bars = ((vw / 6.dp.toPx()).toInt()).coerceIn(4, 32)
            val step = vw / bars
            for (b in 0 until bars) {
              val amp = (0.22f + 0.68f * abs(sin((b + beat.orderIndex * 7) * 0.65f)))
              val bh = (track2H - 6.dp.toPx()) * amp
              drawLine(
                color = vColor,
                start = Offset(vx + b * step + step / 2f, track2Y + track2H / 2f - bh / 2f),
                end = Offset(vx + b * step + step / 2f, track2Y + track2H / 2f + bh / 2f),
                strokeWidth = 1.8.dp.toPx(),
              )
            }
            voiceCursor += beat.durationMs
          }

          // TRACK 3: B-ROLL CUTAWAYS
          val track3Y = track2Y + track2H + 7.dp.toPx()
          val track3H = 22.dp.toPx()
          if (brollAssets.isEmpty()) {
            drawRoundRect(
              color = StudioSuccess.copy(alpha = 0.18f),
              topLeft = Offset(w * 0.18f, track3Y),
              size = Size(w * 0.28f, track3H),
              cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
            )
            drawRoundRect(
              color = StudioSuccess.copy(alpha = 0.18f),
              topLeft = Offset(w * 0.54f, track3Y),
              size = Size(w * 0.24f, track3H),
              cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
            )
          } else {
            val segW = (w / brollAssets.size.coerceAtLeast(1)) * 0.85f
            brollAssets.forEachIndexed { idx, _ ->
              val sx = idx * (w / brollAssets.size) + 4.dp.toPx()
              drawRoundRect(
                color = StudioSuccess.copy(alpha = 0.45f),
                topLeft = Offset(sx, track3Y),
                size = Size(segW.coerceAtLeast(24f), track3H),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
              )
            }
          }

          // TRACK 4: OVERLAYS (LOWER THIRDS / TICKERS / STAT CARDS)
          val track4Y = track3Y + track3H + 7.dp.toPx()
          val track4H = 20.dp.toPx()
          val overlayColor = if (overlayAssets.isNotEmpty()) StudioInfo else outlineColor
          val overlayCount = overlayAssets.size.coerceAtLeast(1)
          val overlaySpan = (w * 0.84f) / overlayCount
          for (idx in 0 until overlayCount) {
            drawRoundRect(
              color = overlayColor.copy(alpha = if (overlayAssets.isNotEmpty()) 0.42f else 0.16f),
              topLeft = Offset(w * 0.06f + idx * overlaySpan, track4Y),
              size = Size((overlaySpan - 4.dp.toPx()).coerceAtLeast(24f), track4H),
              cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
            )
          }

          // TRIM MASK + CHARTREUSE HANDLES
          val startX = (trimRange.startMs.toFloat() / safeTotal) * w
          val endX = (trimRange.endMs.toFloat() / safeTotal) * w
          if (startX > 0f) {
            drawRect(color = Color.Black.copy(alpha = 0.50f), topLeft = Offset.Zero, size = Size(startX, h))
          }
          if (endX < w) {
            drawRect(color = Color.Black.copy(alpha = 0.50f), topLeft = Offset(endX, 0f), size = Size(w - endX, h))
          }

          val handleW = (if (isTrimHandleActive) 18.dp.toPx() else 13.dp.toPx()).coerceAtMost(w / 2f)
          val maxHandleX = (w - handleW).coerceAtLeast(0f)
          val borderH = if (isTrimHandleActive) 4.dp.toPx() else 2.5.dp.toPx()
          drawRect(
            color = ChartreuseElectric,
            topLeft = Offset(startX, 0f),
            size = Size((endX - startX).coerceAtLeast(1f), borderH),
          )
          drawRect(
            color = ChartreuseElectric,
            topLeft = Offset(startX, h - borderH),
            size = Size((endX - startX).coerceAtLeast(1f), borderH),
          )
          drawRoundRect(
            color = ChartreuseElectric,
            topLeft = Offset((startX - handleW / 2f).coerceIn(0f, maxHandleX), 0f),
            size = Size(handleW, h),
            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
          )
          drawRoundRect(
            color = ChartreuseElectric,
            topLeft = Offset((endX - handleW / 2f).coerceIn(0f, maxHandleX), 0f),
            size = Size(handleW, h),
            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
          )

          // PLAYHEAD SYNCED TO EXOPLAYER
          val playheadX = (playheadMs.toFloat() / safeTotal).coerceIn(0f, 1f) * w
          drawLine(
            color = Color.White,
            start = Offset(playheadX, 0f),
            end = Offset(playheadX, h),
            strokeWidth = 2.5.dp.toPx(),
          )
          drawCircle(
            color = onPrimaryColor,
            radius = 5.dp.toPx(),
            center = Offset(playheadX, pad),
          )
        }
        }
      }

      // Frame-accurate nudge actions (zero chips)
      LazyRow(horizontalArrangement = Arrangement.spacedBy(StudioSpacing.md)) {
        item {
          Text(
            text = "+3f In",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
              .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onTrimChange(trimRange.startMs + frameStepMs * 3L, trimRange.endMs, true)
              }
              .padding(vertical = 6.dp, horizontal = 4.dp),
          )
        }
        item {
          Text(
            text = "−3f Out",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
              .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onTrimChange(trimRange.startMs, trimRange.endMs - frameStepMs * 3L, true)
              }
              .padding(vertical = 6.dp, horizontal = 4.dp),
          )
        }
        item {
          Text(
            text = "Reset Trim",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
              .clickable { onTrimChange(0L, safeTotal, true) }
              .padding(vertical = 6.dp, horizontal = 4.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun TimelineInlineAction(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  tint: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(8.dp))
      .clickable(enabled = enabled, onClick = onClick)
      .padding(horizontal = 6.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = label,
      tint = tint,
      modifier = Modifier.size(16.dp),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = tint,
    )
  }
}

@Composable
private fun TrackLegendDot(label: String, color: Color) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Canvas(modifier = Modifier.size(8.dp)) {
      drawCircle(color = color)
    }
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
