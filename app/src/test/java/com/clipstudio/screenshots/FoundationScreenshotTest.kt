package com.clipstudio.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.clipstudio.ClipStudioApplication
import com.clipstudio.MainActivity
import com.clipstudio.core.designsystem.components.StudioCompactAction
import com.clipstudio.core.designsystem.components.StudioDestructiveAction
import com.clipstudio.core.designsystem.components.StudioField
import com.clipstudio.core.designsystem.components.StudioInlineAction
import com.clipstudio.core.designsystem.components.StudioMicRecordButton
import com.clipstudio.core.designsystem.components.StudioPrimaryAction
import com.clipstudio.core.designsystem.components.StudioReturnAction
import com.clipstudio.core.designsystem.components.StudioSentenceSurface
import com.clipstudio.core.designsystem.components.StudioTextAction
import com.clipstudio.core.designsystem.components.StudioUnderlineTabs
import com.clipstudio.core.designsystem.icons.StudioGlyphs
import com.clipstudio.core.designsystem.icons.StudioIcon
import com.clipstudio.core.designsystem.operation.StudioOperationPresenter
import com.clipstudio.core.designsystem.theme.ClipStudioTheme
import com.clipstudio.core.designsystem.theme.StudioColors
import com.clipstudio.core.designsystem.theme.StudioSize
import com.clipstudio.core.designsystem.theme.StudioSpace
import com.clipstudio.core.designsystem.theme.StudioType
import com.clipstudio.core.designsystem.theme.studioColors
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.ThemeMode
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Roborazzi evidence for the UI foundation: the token sheets, the shared components, the six
 * operation phases, the 48 glyphs, and the real app shell.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class FoundationScreenshotTest {

  /** The v2 rule owns a test clock, so the 200 ms delay on the operation line can be driven. */
  @get:Rule
  val composeRule = createComposeRule()

  // ---- tokens ---------------------------------------------------------------------------

  @Test
  fun tokens_dark() {
    captureRoboImage("src/test/screenshots/foundation_tokens_dark.png") {
      ClipStudioTheme(themeMode = ThemeMode.DARK) { TokenSheet() }
    }
  }

  @Test
  fun tokens_light() {
    captureRoboImage("src/test/screenshots/foundation_tokens_light.png") {
      ClipStudioTheme(themeMode = ThemeMode.LIGHT) { TokenSheet() }
    }
  }

  @Composable
  private fun TokenSheet() {
    val colors = studioColors()
    Column(
      modifier = Modifier
        .fillMaxSize()
        .background(colors.canvas)
        .padding(StudioSpace.s20),
      verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
    ) {
      Text("Colour by purpose", style = StudioType.title, color = colors.ink)
      SwatchRow(colors)
      Text("Type in context", style = StudioType.title, color = colors.ink)
      Text("How can a train run on sunlight after dark?", style = StudioType.question, color = colors.ink)
      Text("At sunset, the train draws on stored energy.", style = StudioType.transcript, color = colors.ink)
      Text("Solar after dark", style = StudioType.title, color = colors.ink)
      Text("This train runs on sunshine.", style = StudioType.script, color = colors.ink)
      Text("Body text sits at 16 / 24.", style = StudioType.body, color = colors.ink)
      Text("Generate", style = StudioType.action, color = colors.ink)
      Text("Record or import a take first.", style = StudioType.helper, color = colors.muted)
      Text("0:13.2 / 0:24.5", style = StudioType.time, color = colors.muted)
    }
  }

  @Composable
  private fun SwatchRow(colors: StudioColors) {
    val entries = listOf(
      "canvas" to colors.canvas,
      "surface" to colors.surface,
      "raised" to colors.raised,
      "ink" to colors.ink,
      "muted" to colors.muted,
      "divider" to colors.divider,
      "outline" to colors.outline,
      "accent" to colors.accent,
      "pressed" to colors.pressed,
      "onAccent" to colors.onAccent,
      "success" to colors.success,
      "warning" to colors.warning,
      "error" to colors.error,
    )
    Column(verticalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
      entries.chunked(7).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s8)) {
          row.forEach { (name, color) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Box(
                modifier = Modifier
                  .size(40.dp)
                  .background(color),
              )
              Text(name, style = StudioType.time, color = colors.muted)
            }
          }
        }
      }
    }
  }

  // ---- the one action, every state ------------------------------------------------------

  @Test
  fun primary_action_states() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        val colors = studioColors()
        Column(
          modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .padding(StudioSpace.s20),
          verticalArrangement = Arrangement.spacedBy(StudioSpace.s16),
        ) {
          StudioPrimaryAction(label = "Generate", onClick = {}, testTag = "primary_default")
          StudioPrimaryAction(
            label = "Save Voice",
            onClick = {},
            unavailableReason = "Record or import a take first.",
          )
          StudioPrimaryAction(
            label = "Save Voice",
            onClick = {},
            operation = operation(OperationPhase.PENDING),
          )
          StudioPrimaryAction(
            label = "Save Voice",
            onClick = {},
            operation = operation(
              OperationPhase.CHECKPOINT,
              message = "Choice saved. Loading voice…",
              durable = true,
            ),
          )
          StudioPrimaryAction(
            label = "Save Voice",
            onClick = {},
            operation = operation(OperationPhase.READY, message = "Voice active."),
          )
          StudioPrimaryAction(
            label = "Save Voice",
            onClick = {},
            operation = operation(
              OperationPhase.FAILED,
              message = "Couldn’t load voice. Maya is still active.",
              actions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
            ),
          )
          StudioCompactAction(label = "Save Voice", onClick = {})
          Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s16)) {
            StudioTextAction(label = "Keep original", onClick = {})
            StudioDestructiveAction(label = "Delete project", onClick = {})
          }
        }
      }
    }
    // Past the 200 ms delay, so the Pending and Checkpoint lines are on screen.
    composeRule.mainClock.advanceTimeBy(300)
    composeRule.onRoot().captureRoboImage("src/test/screenshots/foundation_primary_action_states.png")
  }

  // ---- the six phases -------------------------------------------------------------------

  @Test
  fun operation_phases() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        val colors = studioColors()
        Column(
          modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .padding(StudioSpace.s20),
          verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
        ) {
          OperationPhase.entries.forEach { phase ->
            Text(phase.name, style = StudioType.helper, color = colors.muted)
            StudioOperationPresenter(
              record = operation(
                phase,
                message = when (phase) {
                  OperationPhase.READY -> "Voice active. Existing takes unchanged."
                  OperationPhase.FAILED -> "Couldn’t load voice. Maya is still active."
                  OperationPhase.CANCELED -> "Import canceled. Original kept."
                  OperationPhase.CHECKPOINT -> "Choice saved. Loading voice…"
                  else -> null
                },
                durable = phase == OperationPhase.CHECKPOINT,
                fraction = if (phase == OperationPhase.PENDING) 0.4f else null,
                actions = when (phase) {
                  OperationPhase.FAILED -> setOf(OperationAction.RETRY, OperationAction.DISMISS)
                  OperationPhase.PENDING, OperationPhase.CHECKPOINT -> setOf(OperationAction.CANCEL)
                  else -> emptySet()
                },
              ),
              onAction = {},
            )
          }
        }
      }
    }
    // 150 ms in: under the 200 ms delay, so a fast operation never flashes a line.
    composeRule.mainClock.advanceTimeBy(150)
    composeRule.onRoot().captureRoboImage(
      "src/test/screenshots/foundation_operation_before_delay.png",
    )
    // 300 ms in: the verb, the 2 dp line and the measured fraction are on screen.
    composeRule.mainClock.advanceTimeBy(150)
    composeRule.onRoot().captureRoboImage("src/test/screenshots/foundation_operation_phases.png")
  }

  @Test
  fun operation_reduced_motion() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      ClipStudioTheme(
        themeMode = ThemeMode.DARK,
        motionPreference = MotionPreference.REDUCED,
      ) {
        val colors = studioColors()
        Column(
          modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .padding(StudioSpace.s20),
          verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
        ) {
          Text("Reduced motion: a still line and the live verb.", style = StudioType.helper, color = colors.muted)
          StudioOperationPresenter(record = operation(OperationPhase.PENDING), onAction = {})
        }
      }
    }
    composeRule.mainClock.advanceTimeBy(300)
    composeRule.onRoot().captureRoboImage(
      "src/test/screenshots/foundation_operation_reduced_motion.png",
    )
  }

  // ---- the 48 glyphs --------------------------------------------------------------------

  @Test
  fun glyph_sheet() {
    captureRoboImage("src/test/screenshots/foundation_glyph_sheet.png") {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        val colors = studioColors()
        Column(
          modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .padding(StudioSpace.s20),
          verticalArrangement = Arrangement.spacedBy(StudioSpace.s12),
        ) {
          Text("48 editor glyphs · 24 dp · 2 dp round stroke", style = StudioType.title, color = colors.ink)
          StudioGlyphs.all.chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(StudioSpace.s12)) {
              row.forEach { glyph ->
                Column(
                  modifier = Modifier.width(64.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  StudioIcon(glyph = glyph, contentDescription = null)
                  Text(
                    text = glyph.name,
                    style = StudioType.time,
                    color = colors.muted,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  // ---- editing surfaces -----------------------------------------------------------------

  @Test
  fun editing_surfaces() {
    captureRoboImage("src/test/screenshots/foundation_editing_surfaces.png") {
      ClipStudioTheme(themeMode = ThemeMode.DARK) {
        val colors = studioColors()
        Column(
          modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .padding(StudioSpace.s20),
          verticalArrangement = Arrangement.spacedBy(StudioSpace.s24),
        ) {
          StudioUnderlineTabs(
            options = listOf("Voice", "Avatar"),
            selectedOption = "Voice",
            labelProvider = { it },
            onSelect = {},
          )
          StudioField(value = "Maya Chen", onValueChange = {}, placeholder = "Voice clone name")
          StudioMicRecordButton(capturing = true, onToggle = {}, level = 0.62f)
          StudioSentenceSurface(
            text = "At sunset, the train draws on stored energy.",
            selection = 0..13,
            timeLabel = "0:13.2 / 0:24.5",
            actions = listOf(
              StudioInlineAction("cut", "Cut 0.8 s"),
              StudioInlineAction("fix", "Fix words"),
              StudioInlineAction("takes", "Takes"),
            ),
          )
          StudioReturnAction(returnLabel = "Return to sentence 4", onReturn = {})
        }
      }
    }
  }

  // ---- the real shell -------------------------------------------------------------------

  @Test
  @Config(sdk = [35], application = ClipStudioApplication::class, qualifiers = "w412dp-h915dp-420dpi")
  fun shell_main_activity() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    try {
      val deadline = System.currentTimeMillis() + 5_000L
      while (System.currentTimeMillis() < deadline) {
        ShadowLooper.shadowMainLooper().idle()
        ShadowLooper.shadowMainLooper().idleFor(25L, TimeUnit.MILLISECONDS)
        if (System.currentTimeMillis() > deadline) break
      }
      controller.get().window.decorView.captureRoboImage(
        "src/test/screenshots/shell_main_activity.png",
      )
    } finally {
      runCatching { controller.pause().stop().destroy() }
      ShadowLooper.shadowMainLooper().idle()
    }
  }

  private fun operation(
    phase: OperationPhase,
    message: String? = null,
    durable: Boolean = false,
    fraction: Float? = null,
    actions: Set<OperationAction> = emptySet(),
  ) = OperationRecord(
    id = "op-${phase.name}",
    targetRevision = "rev-7",
    phase = phase,
    verb = when (phase) {
      OperationPhase.PENDING -> "Saving voice…"
      OperationPhase.CHECKPOINT -> "Loading voice…"
      else -> "Save voice"
    },
    measuredFraction = fraction,
    allowedActions = actions,
    message = message,
    checkpointDurable = durable,
  )

  @Composable
  private fun Hairline() {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(StudioSize.hairline)
        .background(Color.Unspecified),
    )
  }
}
