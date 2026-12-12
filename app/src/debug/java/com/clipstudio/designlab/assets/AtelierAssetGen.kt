package com.clipstudio.designlab.assets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.clipstudio.designlab.ConceptAsset
import com.clipstudio.designlab.rememberAssetGenDemoState

private val PaperBg = Color(0xFFF6F1E8)
private val InkMain = Color(0xFF191612)
private val InkSoft = Color(0xFF6E675C)
private val PressGreen = Color(0xFF33543D)

/**
 * Direction D — asset generation as a contact-sheet darkroom.
 * Serif captions under ruled frames, progress as an ink measure, small-caps pinning.
 */
@Composable
fun AtelierAssetGenScreen(
  tab: Int,
  prompt: String,
  assets: List<ConceptAsset>,
  generating: Boolean,
  onSelectTab: (Int) -> Unit,
  onPromptChange: (String) -> Unit,
  onGenerate: () -> Unit,
  onAttach: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier.fillMaxSize().background(PaperBg).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp),
    verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    Spacer(Modifier.height(36.dp))
    Text(
      "The darkroom",
      color = InkMain, fontSize = 26.sp, fontFamily = FontFamily.Serif,
      fontStyle = FontStyle.Italic, textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth(),
    )

    // Centered small-caps tab line.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
      assetTabTitles.forEachIndexed { i, title ->
        Text(
          title.uppercase(),
          color = if (tab == i) InkMain else InkSoft.copy(alpha = 0.6f),
          fontSize = 10.5.sp,
          fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal,
          letterSpacing = 2.2.sp,
          textDecoration = if (tab == i) TextDecoration.Underline else TextDecoration.None,
          modifier = Modifier.clickable { onSelectTab(i) }.testTag("atelier_asset_tab_$i").padding(vertical = 4.dp),
        )
        if (i < assetTabTitles.size - 1) Text("  ·  ", color = InkSoft, fontSize = 10.5.sp)
      }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      TextField(
        value = prompt,
        onValueChange = onPromptChange,
        modifier = Modifier.fillMaxWidth().testTag("atelier_asset_prompt"),
        placeholder = {
          Text("Describe the shot, overlay, or outfit…", color = InkSoft, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic)
        },
        colors = TextFieldDefaults.colors(
          focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
          focusedTextColor = InkMain, unfocusedTextColor = InkMain, cursorColor = PressGreen,
          focusedIndicatorColor = InkMain, unfocusedIndicatorColor = InkMain.copy(alpha = 0.35f),
        ),
        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Serif, fontSize = 15.sp, lineHeight = 22.sp),
      )
      Button(
        onClick = onGenerate,
        enabled = prompt.isNotBlank() && !generating,
        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("atelier_asset_generate"),
        shape = RoundedCornerShape(2.dp),
        colors = ButtonDefaults.buttonColors(containerColor = InkMain, contentColor = PaperBg),
      ) {
        Text(
          if (generating) "DEVELOPING…" else "DEVELOP",
          fontSize = 11.5.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Medium,
        )
      }
    }

    assets.chunked(2).forEach { pair ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        pair.forEach { asset ->
          AtelierAssetTile(asset = asset, onAttach = { onAttach(asset.id) }, modifier = Modifier.weight(1f))
        }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
      }
    }
    Spacer(Modifier.height(32.dp))
  }
}

@Composable
private fun AtelierAssetTile(asset: ConceptAsset, onAttach: () -> Unit, modifier: Modifier = Modifier) {
  Column(
    modifier.border(1.dp, InkMain.copy(alpha = 0.5f)).background(Color(0xFFFCFAF5))
      .testTag("atelier_asset_${asset.id}"),
  ) {
    Box(
      Modifier.fillMaxWidth().aspectRatio(1f)
        .background(assetArtBrush(asset.id)),
    ) {
      if (asset.progress != null) {
        // Ink measure across the foot of the frame.
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(8.dp)) {
          Text(
            "${(asset.progress!! * 100).toInt()} of 100",
            color = Color.White, fontSize = 9.sp, fontFamily = FontFamily.Monospace,
          )
          Spacer(Modifier.height(3.dp))
          Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.35f))) {
            Box(Modifier.fillMaxWidth(asset.progress!!).height(2.dp).background(Color.White))
          }
        }
      }
    }
    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text(
        asset.title,
        color = InkMain, fontSize = 13.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 1,
      )
      Text(
        asset.prompt,
        color = InkSoft, fontSize = 10.5.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
        maxLines = 2, lineHeight = 14.sp,
      )
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          if (asset.attachedToBeat != null) "PLATE ${asset.attachedToBeat!! + 1}" else if (asset.progress != null) "IN THE BATH" else "UNMOUNTED",
          color = if (asset.attachedToBeat != null) PressGreen else InkSoft,
          fontSize = 9.sp, letterSpacing = 1.6.sp, fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.weight(1f))
        if (asset.progress == null) {
          Text(
            if (asset.attachedToBeat != null) "REMOUNT" else "MOUNT",
            color = InkMain, fontSize = 9.5.sp, letterSpacing = 1.8.sp, textDecoration = TextDecoration.Underline,
            modifier = Modifier.clickable(onClick = onAttach).testTag("atelier_attach_${asset.id}").padding(4.dp),
          )
        }
      }
    }
  }
}

@Composable
fun AtelierAssetGenDemo() {
  val demo = rememberAssetGenDemoState()
  val attached = demo.currentAssets.count { it.attachedToBeat != null }
  AtelierAssetGenScreen(
    tab = demo.tab,
    prompt = demo.prompt,
    assets = demo.currentAssets,
    generating = demo.generating,
    onSelectTab = demo::selectTab,
    onPromptChange = { demo.prompt = it },
    onGenerate = demo::generate,
    onAttach = { id -> demo.attach(id, attached % 4) },
  )
}
