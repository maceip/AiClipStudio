package com.clipstudio.designlab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.assets.AtelierAssetGenDemo
import com.clipstudio.designlab.cutaway.AtelierCutawayDemo
import com.clipstudio.designlab.cutaway.AuroraCutawayDemo
import com.clipstudio.designlab.cutaway.KineticCutawayDemo
import com.clipstudio.designlab.cutaway.ObsidianCutawayDemo
import com.clipstudio.designlab.assets.AuroraAssetGenDemo
import com.clipstudio.designlab.assets.KineticAssetGenDemo
import com.clipstudio.designlab.assets.ObsidianAssetGenDemo
import com.clipstudio.designlab.editor.AtelierEditorDemo
import com.clipstudio.designlab.editor.AuroraEditorDemo
import com.clipstudio.designlab.editor.KineticEditorDemo
import com.clipstudio.designlab.editor.ObsidianEditorDemo
import com.clipstudio.designlab.loader.AtelierLoaderDemo
import com.clipstudio.designlab.loader.AuroraLoaderDemo
import com.clipstudio.designlab.loader.KineticLoaderDemo
import com.clipstudio.designlab.loader.ObsidianLoaderDemo
import com.clipstudio.designlab.spark.AtelierIdeaBeatsDemo
import com.clipstudio.designlab.spark.AuroraIdeaBeatsDemo
import com.clipstudio.designlab.spark.KineticIdeaBeatsDemo
import com.clipstudio.designlab.spark.ObsidianIdeaBeatsDemo

/**
 * Design-lab gallery: all sixteen concept variants (4 directions × 4 concepts) in
 * one launchable debug activity. Everything here is interactive prototype wiring —
 * component state is real, but no engines are connected. Plain text index, zero chips.
 */
class DesignLabActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContent { DesignLabGallery() }
  }
}

@Composable
fun DesignLabGallery() {
  var open by remember { mutableStateOf<Pair<ConceptDirection, ConceptKind>?>(null) }
  BackHandler(enabled = open != null) { open = null }

  val current = open
  if (current == null) {
    DesignLabIndex(onOpen = { open = it })
  } else {
    Column(Modifier.fillMaxSize().background(Color(0xFF0B0D0F))) {
      Text(
        "← Index",
        color = Color.White.copy(alpha = 0.65f),
        fontSize = 13.sp,
        modifier = Modifier
          .statusBarsPadding()
          .clickable { open = null }
          .testTag("designlab_back")
          .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
      )
      Box(Modifier.weight(1f)) {
        ConceptContent(current.first, current.second)
      }
    }
  }
}

@Composable
private fun ConceptContent(direction: ConceptDirection, kind: ConceptKind) {
  when (direction) {
    ConceptDirection.OBSIDIAN -> when (kind) {
      ConceptKind.LOADER -> ObsidianLoaderDemo()
      ConceptKind.IDEA_BEATS -> ObsidianIdeaBeatsDemo()
      ConceptKind.EDITOR -> ObsidianEditorDemo()
      ConceptKind.ASSETS -> ObsidianAssetGenDemo()
      ConceptKind.CUTAWAY -> ObsidianCutawayDemo()
    }
    ConceptDirection.KINETIC -> when (kind) {
      ConceptKind.LOADER -> KineticLoaderDemo()
      ConceptKind.IDEA_BEATS -> KineticIdeaBeatsDemo()
      ConceptKind.EDITOR -> KineticEditorDemo()
      ConceptKind.ASSETS -> KineticAssetGenDemo()
      ConceptKind.CUTAWAY -> KineticCutawayDemo()
    }
    ConceptDirection.AURORA -> when (kind) {
      ConceptKind.LOADER -> AuroraLoaderDemo()
      ConceptKind.IDEA_BEATS -> AuroraIdeaBeatsDemo()
      ConceptKind.EDITOR -> AuroraEditorDemo()
      ConceptKind.ASSETS -> AuroraAssetGenDemo()
      ConceptKind.CUTAWAY -> AuroraCutawayDemo()
    }
    ConceptDirection.ATELIER -> when (kind) {
      ConceptKind.LOADER -> AtelierLoaderDemo()
      ConceptKind.IDEA_BEATS -> AtelierIdeaBeatsDemo()
      ConceptKind.EDITOR -> AtelierEditorDemo()
      ConceptKind.ASSETS -> AtelierAssetGenDemo()
      ConceptKind.CUTAWAY -> AtelierCutawayDemo()
    }
  }
}

@Composable
fun DesignLabIndex(onOpen: (Pair<ConceptDirection, ConceptKind>) -> Unit) {
  Column(
    Modifier.fillMaxSize().background(Color(0xFF0B0D0F))
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 22.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Spacer(Modifier.height(26.dp))
    Text("Design Lab", color = Color(0xFFEFF2EE), fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
    Text(
      "4 directions × 4 concepts · prototypes with real component state, engines not wired",
      color = Color(0xFF8D9386), fontSize = 12.sp, lineHeight = 17.sp,
    )
    Spacer(Modifier.height(18.dp))

    ConceptDirection.entries.forEach { direction ->
      Text(
        direction.title.uppercase(),
        color = Color(0xFFC4F82A),
        fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.6.sp,
      )
      Text(direction.summary, color = Color(0xFF8D9386), fontSize = 11.5.sp, lineHeight = 16.sp)
      Spacer(Modifier.height(4.dp))
      ConceptKind.entries.forEach { kind ->
        Column(
          Modifier.fillMaxWidth()
            .clickable { onOpen(direction to kind) }
            .testTag("designlab_open_${direction.name}_${kind.name}"),
        ) {
          Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Text(kind.title, color = Color(0xFFEFF2EE), fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            Text("→", color = Color(0xFF8D9386), fontSize = 15.sp)
          }
          Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFEFF2EE).copy(alpha = 0.10f)))
        }
      }
      Spacer(Modifier.height(22.dp))
    }
  }
}
