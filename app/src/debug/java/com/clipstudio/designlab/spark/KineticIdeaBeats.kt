package com.clipstudio.designlab.spark

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptBeat
import com.clipstudio.designlab.rememberIdeaBeatsDemoState

private val KBlack = Color(0xFF050505)
private val KWhite = Color(0xFFFAFAFA)
private val KOrange = Color(0xFFFF4D00)

private val tones = listOf("Punchier", "Calmer", "Shorter", "More formal")

/**
 * Direction B — idea to four beats as kinetic type.
 * The beat number is the artwork; everything else stays out of the way.
 */
@Composable
fun KineticIdeaBeatsScreen(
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
    modifier.fillMaxSize().background(KBlack).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
    verticalArrangement = Arrangement.spacedBy(22.dp),
  ) {
    Spacer(Modifier.height(36.dp))
    Text(
      "ONE LINE.\nFOUR BEATS.",
      color = KWhite,
      fontSize = 44.sp,
      fontWeight = FontWeight.Black,
      letterSpacing = (-1.5).sp,
      lineHeight = 42.sp,
    )

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      TextField(
        value = idea,
        onValueChange = onIdeaChange,
        modifier = Modifier.fillMaxWidth().testTag("kinetic_idea_input"),
        placeholder = { Text("Type the one true thing…", color = KWhite.copy(alpha = 0.35f), fontSize = 18.sp) },
        colors = TextFieldDefaults.colors(
          focusedContainerColor = Color.Transparent,
          unfocusedContainerColor = Color.Transparent,
          focusedTextColor = KWhite,
          unfocusedTextColor = KWhite,
          cursorColor = KOrange,
          focusedIndicatorColor = KWhite.copy(alpha = 0.7f),
          unfocusedIndicatorColor = KWhite.copy(alpha = 0.25f),
        ),
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
      )
      Button(
        onClick = onGenerate,
        enabled = idea.isNotBlank() && !generating,
        modifier = Modifier.fillMaxWidth().height(56.dp).testTag("kinetic_generate"),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = KWhite, contentColor = KBlack),
      ) {
        Text(
          if (generating) "WRITING" else "GENERATE →",
          fontWeight = FontWeight.Black, fontSize = 15.sp, letterSpacing = 2.5.sp,
        )
      }
    }

    beats.forEachIndexed { i, beat ->
      // Offset rhythm: each card indents right a little more than the last without clipping.
      Column(Modifier.padding(start = (i * 6).dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth()) {
          Text(
            "0${beat.index + 1}",
            color = KWhite.copy(alpha = 0.10f),
            fontSize = 96.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-4).sp,
            modifier = Modifier.align(Alignment.CenterEnd).offset(y = (-18).dp),
          )
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              beat.role.uppercase(),
              color = KOrange,
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold,
              letterSpacing = 5.sp,
            )
            Text(
              beat.script + if (beat.streaming) " ▌" else "",
              color = KWhite,
              fontSize = 17.sp,
              lineHeight = 25.sp,
              fontWeight = FontWeight.Medium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
              tones.forEach { tone ->
                Text(
                  tone.uppercase(),
                  color = KWhite.copy(alpha = 0.55f),
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  letterSpacing = 2.5.sp,
                  modifier = Modifier.clickable { onRewrite(beat.index, tone) }
                    .testTag("kinetic_rewrite_${beat.index}_$tone"),
                )
              }
            }
          }
        }
      }
    }

    if (beats.size == 4 && !generating) {
      Text(
        "CONTINUE TO VOICE →",
        color = KOrange,
        fontSize = 22.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 1.sp,
        modifier = Modifier.clickable(onClick = onContinue).testTag("kinetic_continue")
          .padding(vertical = 8.dp),
      )
    }
    Spacer(Modifier.height(40.dp))
  }
}

@Composable
fun KineticIdeaBeatsDemo() {
  val state = rememberIdeaBeatsDemoState()
  KineticIdeaBeatsScreen(
    idea = state.idea,
    beats = state.beats,
    generating = state.generating,
    onIdeaChange = { state.idea = it },
    onGenerate = state::generate,
    onRewrite = state::rewrite,
    onContinue = {},
  )
}
