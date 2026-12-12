package com.clipstudio.designlab.spark

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptBeat
import com.clipstudio.designlab.rememberIdeaBeatsDemoState

private val DeepInk = Color(0xFF070A12)
private val Cyan = Color(0xFF67E8F9)
private val Violet = Color(0xFFA78BFA)
private val Teal = Color(0xFF2DD4BF)
private val GlassText = Color(0xFFEAF2FF)

private val auroraBrush = Brush.linearGradient(listOf(Cyan, Violet, Teal))

/**
 * Direction C — idea to four beats inside aurora glass.
 * The generation stream is visible (shape-of-ai "prompt details"): one quiet line
 * says exactly which beat is being written while glass cards condense below.
 */
@Composable
fun AuroraIdeaBeatsScreen(
  idea: String,
  beats: List<ConceptBeat>,
  generating: Boolean,
  onIdeaChange: (String) -> Unit,
  onGenerate: () -> Unit,
  onRewrite: (Int, String) -> Unit,
  onContinue: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(modifier.fillMaxSize().background(DeepInk)) {
    AuroraBackdrop()
    Column(
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Spacer(Modifier.height(30.dp))
      Text(
        "Spark a clip",
        color = GlassText,
        fontSize = 26.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Light,
        letterSpacing = 0.4.sp,
      )

      Column(
        Modifier.fillMaxWidth()
          .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
          .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(24.dp))
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedTextField(
          value = idea,
          onValueChange = onIdeaChange,
          modifier = Modifier.fillMaxWidth().testTag("aurora_idea_input"),
          placeholder = { Text("Describe the moment in one sentence…", color = GlassText.copy(alpha = 0.4f)) },
          colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            focusedTextColor = GlassText,
            unfocusedTextColor = GlassText,
            cursorColor = Cyan,
          ),
          minLines = 2,
        )
        Button(
          onClick = onGenerate,
          enabled = idea.isNotBlank() && !generating,
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("aurora_generate"),
          shape = RoundedCornerShape(26.dp),
          colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
          contentPadding = androidx.compose.foundation.layout.PaddingValues(),
        ) {
          Box(
            Modifier.fillMaxSize().background(auroraBrush, RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              if (generating) "Composing…" else "Generate",
              color = DeepInk,
              fontSize = 15.sp,
              fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            )
          }
        }
      }

      // Visible generation stream — plain inline text, no status chrome.
      if (generating || beats.isNotEmpty()) {
        val currentBeatNum = beats.size.coerceIn(1, 4)
        Text(
          when {
            generating -> "Drafting beat $currentBeatNum of 4 — ${beats.lastOrNull()?.role ?: "warming up"}"
            else -> "Four beats composed · rewrite any line inline"
          },
          color = Cyan.copy(alpha = 0.75f),
          fontSize = 12.sp,
          letterSpacing = 0.4.sp,
        )
      }

      beats.forEach { beat -> AuroraBeatCard(beat, onRewrite) }

      if (beats.size == 4 && !generating) {
        Spacer(Modifier.height(2.dp))
        Box(
          Modifier.fillMaxWidth().height(52.dp)
            .border(1.dp, Cyan.copy(alpha = 0.5f), RoundedCornerShape(26.dp))
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(26.dp))
            .clickable(onClick = onContinue)
            .testTag("aurora_continue"),
          contentAlignment = Alignment.Center,
        ) {
          Text("Continue to Voice →", color = GlassText, fontSize = 15.sp)
        }
      }
      Spacer(Modifier.height(32.dp))
    }
  }
}

@Composable
private fun AuroraBackdrop() {
  Canvas(Modifier.fillMaxSize()) {
    if (size.minDimension <= 0f) return@Canvas
    val cyanRadius = (size.minDimension * 0.8f).coerceAtLeast(1f)
    val cyanCenter = Offset(size.width * 0.15f, size.height * 0.2f)
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(Cyan.copy(alpha = 0.16f), Color.Transparent),
        center = cyanCenter,
        radius = cyanRadius,
      ),
      radius = cyanRadius,
      center = cyanCenter,
    )
    val violetRadius = (size.minDimension * 0.7f).coerceAtLeast(1f)
    val violetCenter = Offset(size.width * 0.9f, size.height * 0.75f)
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(Violet.copy(alpha = 0.14f), Color.Transparent),
        center = violetCenter,
        radius = violetRadius,
      ),
      radius = violetRadius,
      center = violetCenter,
    )
  }
}

@Composable
private fun AuroraBeatCard(beat: ConceptBeat, onRewrite: (Int, String) -> Unit) {
  Row(
    Modifier.fillMaxWidth()
      .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
      .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(20.dp))
      .padding(2.dp),
  ) {
    // Gradient edge light — role is carried by typography, not a chip.
    Box(Modifier.width(3.dp).height(84.dp).background(auroraBrush, RoundedCornerShape(3.dp)).align(Alignment.CenterVertically))
    Column(
      Modifier.weight(1f).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(Modifier.fillMaxWidth()) {
        Text("${beat.index + 1} — ${beat.role}", color = GlassText, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text("${beat.seconds}s", color = GlassText.copy(alpha = 0.45f), fontSize = 12.sp)
      }
      Text(
        beat.script + if (beat.streaming) " ✦" else "",
        color = GlassText.copy(alpha = 0.88f),
        fontSize = 14.sp,
        lineHeight = 21.sp,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        listOf("Punchier", "Calmer", "Shorter", "More formal").forEach { tone ->
          Text(
            tone,
            color = Cyan.copy(alpha = 0.8f),
            fontSize = 12.sp,
            modifier = Modifier.clickable { onRewrite(beat.index, tone) }
              .testTag("aurora_rewrite_${beat.index}_$tone"),
          )
        }
      }
    }
  }
}

@Composable
fun AuroraIdeaBeatsDemo() {
  val state = rememberIdeaBeatsDemoState()
  AuroraIdeaBeatsScreen(
    idea = state.idea,
    beats = state.beats,
    generating = state.generating,
    onIdeaChange = { state.idea = it },
    onGenerate = state::generate,
    onRewrite = state::rewrite,
    onContinue = {},
  )
}
