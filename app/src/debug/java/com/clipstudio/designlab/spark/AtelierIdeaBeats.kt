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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptBeat
import com.clipstudio.designlab.rememberIdeaBeatsDemoState

private val PaperBg = Color(0xFFF6F1E8)
private val InkMain = Color(0xFF191612)
private val InkSoft = Color(0xFF6E675C)
private val PressGreen = Color(0xFF33543D)

/**
 * Direction D — idea to four beats as a print galley.
 * Ruled input line, numbered sections in serif, small-caps inline corrections.
 */
@Composable
fun AtelierIdeaBeatsScreen(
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
    modifier.fillMaxSize().background(PaperBg).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
    verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    Spacer(Modifier.height(40.dp))
    Text(
      "From one line,\nfour beats.",
      color = InkMain,
      fontSize = 30.sp,
      fontFamily = FontFamily.Serif,
      fontStyle = FontStyle.Italic,
      lineHeight = 34.sp,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth(),
    )
    Text(
      "A GALLEY FOR THE TALKING PAGE",
      color = InkSoft,
      fontSize = 10.sp,
      letterSpacing = 3.sp,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth(),
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      TextField(
        value = idea,
        onValueChange = onIdeaChange,
        modifier = Modifier.fillMaxWidth().testTag("atelier_idea_input"),
        placeholder = {
          Text("Write the single sentence…", color = InkSoft, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic)
        },
        colors = TextFieldDefaults.colors(
          focusedContainerColor = Color.Transparent,
          unfocusedContainerColor = Color.Transparent,
          focusedTextColor = InkMain,
          unfocusedTextColor = InkMain,
          cursorColor = PressGreen,
          focusedIndicatorColor = InkMain,
          unfocusedIndicatorColor = InkMain.copy(alpha = 0.35f),
        ),
        textStyle = androidx.compose.ui.text.TextStyle(
          fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 25.sp,
        ),
      )
      Button(
        onClick = onGenerate,
        enabled = idea.isNotBlank() && !generating,
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("atelier_generate"),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(2.dp),
        colors = ButtonDefaults.buttonColors(containerColor = InkMain, contentColor = PaperBg),
      ) {
        Text(
          if (generating) "SETTING TYPE…" else "SET THE TYPE",
          fontSize = 12.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Medium,
        )
      }
    }

    beats.forEach { beat -> AtelierBeatSection(beat, onRewrite) }

    if (beats.size == 4 && !generating) {
      Spacer(Modifier.height(4.dp))
      Button(
        onClick = onContinue,
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("atelier_continue"),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(2.dp),
        colors = ButtonDefaults.buttonColors(containerColor = PressGreen, contentColor = PaperBg),
      ) {
        Text("CONTINUE TO VOICE", fontSize = 12.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Medium)
      }
    }
    Spacer(Modifier.height(36.dp))
  }
}

@Composable
private fun AtelierBeatSection(beat: ConceptBeat, onRewrite: (Int, String) -> Unit) {
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
      Text(
        "${beat.index + 1}. ${beat.role}",
        color = InkMain,
        fontSize = 17.sp,
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
      )
      Spacer(Modifier.weight(1f))
      Text("${beat.seconds} s", color = InkSoft, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(InkMain.copy(alpha = 0.5f)))
    Text(
      beat.script + if (beat.streaming) " ❧" else "",
      color = InkMain.copy(alpha = 0.9f),
      fontSize = 15.sp,
      fontFamily = FontFamily.Serif,
      lineHeight = 23.sp,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
      listOf("Punchier", "Calmer", "Shorter", "More formal").forEach { tone ->
        Text(
          tone.uppercase(),
          color = InkSoft,
          fontSize = 10.sp,
          letterSpacing = 1.8.sp,
          textDecoration = TextDecoration.Underline,
          modifier = Modifier.clickable { onRewrite(beat.index, tone) }
            .testTag("atelier_rewrite_${beat.index}_$tone"),
        )
      }
    }
    Spacer(Modifier.height(6.dp))
  }
}

@Composable
fun AtelierIdeaBeatsDemo() {
  val state = rememberIdeaBeatsDemoState()
  AtelierIdeaBeatsScreen(
    idea = state.idea,
    beats = state.beats,
    generating = state.generating,
    onIdeaChange = { state.idea = it },
    onGenerate = state::generate,
    onRewrite = state::rewrite,
    onContinue = {},
  )
}
