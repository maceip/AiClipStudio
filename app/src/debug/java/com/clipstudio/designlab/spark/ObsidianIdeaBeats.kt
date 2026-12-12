package com.clipstudio.designlab.spark

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptBeat
import com.clipstudio.designlab.rememberIdeaBeatsDemoState

private val Bg = Color(0xFF0B0D0F)
private val Chart = Color(0xFFC4F82A)
private val Ink = Color(0xFFEFF2EE)
private val InkDim = Color(0xFF8D9386)
private val Hairline = Color(0xFFEFF2EE).copy(alpha = 0.14f)

private val rewriteTones = listOf("Punchier", "Calmer", "Shorter", "More formal")

/**
 * Direction A — idea to four beats, newsroom edition.
 * Hairline manuscript cards, mono timings, plain-text rewrite links, one green signal.
 */
@Composable
fun ObsidianIdeaBeatsScreen(
  idea: String,
  beats: List<ConceptBeat>,
  generating: Boolean,
  onIdeaChange: (String) -> Unit,
  onGenerate: () -> Unit,
  onRewrite: (Int, String) -> Unit,
  onContinue: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Spacer(Modifier.height(28.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text("SPARK", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 3.5.sp)
      Spacer(Modifier.weight(1f))
      Text("ONE LINE IN · FOUR BEATS OUT", color = InkDim, fontSize = 10.sp, letterSpacing = 2.sp)
    }

    Column(
      Modifier.fillMaxWidth().border(1.dp, Hairline, RoundedCornerShape(18.dp)).padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      OutlinedTextField(
        value = idea,
        onValueChange = onIdeaChange,
        modifier = Modifier.fillMaxWidth().testTag("obsidian_idea_input"),
        placeholder = { Text("One sentence. We shape the rest.", color = InkDim) },
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
          focusedBorderColor = Color.Transparent,
          unfocusedBorderColor = Color.Transparent,
          focusedTextColor = Ink,
          unfocusedTextColor = Ink,
          cursorColor = Chart,
        ),
        minLines = 2,
      )
      Button(
        onClick = onGenerate,
        enabled = idea.isNotBlank() && !generating,
        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("obsidian_generate"),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Chart, contentColor = Color(0xFF141F00)),
      ) {
        Text(
          if (generating) "Writing…" else "Generate",
          fontSize = 15.sp,
          fontWeight = FontWeight.SemiBold,
        )
      }
    }

    beats.forEach { beat ->
      ObsidianBeatCard(beat, onRewrite)
    }

    if (beats.size == 4 && !generating) {
      Button(
        onClick = onContinue,
        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("obsidian_continue"),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Chart, contentColor = Color(0xFF141F00)),
      ) { Text("Continue to Voice", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
    Spacer(Modifier.height(32.dp))
  }
}

@Composable
private fun ObsidianBeatCard(beat: ConceptBeat, onRewrite: (Int, String) -> Unit) {
  Column(
    Modifier.fillMaxWidth().border(1.dp, Hairline, RoundedCornerShape(18.dp)).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(
        "${beat.index + 1} · ${beat.role.uppercase()}",
        color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.4.sp,
      )
      Spacer(Modifier.weight(1f))
      Text(
        "%05.1f".format(beat.seconds),
        color = InkDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
      )
    }
    Row {
      Text(
        beat.script,
        color = Ink.copy(alpha = 0.92f),
        fontSize = 15.sp,
        lineHeight = 22.sp,
        modifier = Modifier.weight(1f),
      )
      if (beat.streaming) {
        val transition = rememberInfiniteTransition(label = "caret")
        val caretAlpha by transition.animateFloat(
          initialValue = 0f, targetValue = 1f,
          animationSpec = infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "caret-alpha",
        )
        Spacer(Modifier.width(4.dp))
        Box(
          Modifier.width(3.dp).height(18.dp).alpha(caretAlpha).background(Chart)
            .align(Alignment.Bottom),
        )
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
      rewriteTones.forEach { tone ->
        Text(
          tone,
          color = Chart.copy(alpha = 0.85f),
          fontSize = 12.sp,
          modifier = Modifier.clickable { onRewrite(beat.index, tone) }
            .testTag("obsidian_rewrite_${beat.index}_$tone"),
        )
      }
    }
  }
}

@Composable
fun ObsidianIdeaBeatsDemo() {
  val state = rememberIdeaBeatsDemoState()
  ObsidianIdeaBeatsScreen(
    idea = state.idea,
    beats = state.beats,
    generating = state.generating,
    onIdeaChange = { state.idea = it },
    onGenerate = state::generate,
    onRewrite = state::rewrite,
    onContinue = {},
  )
}
