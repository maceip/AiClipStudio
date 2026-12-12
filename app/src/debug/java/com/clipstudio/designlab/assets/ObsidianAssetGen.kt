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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptAsset
import com.clipstudio.designlab.rememberAssetGenDemoState

private val Bg = Color(0xFF0B0D0F)
private val Chart = Color(0xFFC4F82A)
private val Ink = Color(0xFFEFF2EE)
private val InkDim = Color(0xFF8D9386)
private val Hairline = Color(0xFFEFF2EE).copy(alpha = 0.14f)

/**
 * Direction A — asset generation desk.
 * Underline tabs, hairline prompt plate, 2-column hairline grid with mono indices.
 */
@Composable
fun ObsidianAssetGenScreen(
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
    modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Spacer(Modifier.height(26.dp))
    Text("GENERATE THE FRAME", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 3.sp)

    // Underline tabs — plain text.
    Row(Modifier.fillMaxWidth()) {
      assetTabTitles.forEachIndexed { i, title ->
        Column(
          Modifier.weight(1f).clickable { onSelectTab(i) }.testTag("obsidian_asset_tab_$i").padding(vertical = 6.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            title.uppercase(),
            color = if (tab == i) Chart else InkDim,
            fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.sp,
          )
          Spacer(Modifier.height(4.dp))
          Box(Modifier.fillMaxWidth(0.55f).height(2.dp).background(if (tab == i) Chart else Color.Transparent))
        }
      }
    }

    Column(
      Modifier.fillMaxWidth().border(1.dp, Hairline, RoundedCornerShape(16.dp)).padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      OutlinedTextField(
        value = prompt,
        onValueChange = onPromptChange,
        modifier = Modifier.fillMaxWidth().testTag("obsidian_asset_prompt"),
        placeholder = { Text("Describe the shot, overlay, or outfit…", color = InkDim, fontSize = 13.sp) },
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
          focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
          focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Chart,
        ),
      )
      Button(
        onClick = onGenerate,
        enabled = prompt.isNotBlank() && !generating,
        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("obsidian_asset_generate"),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Chart, contentColor = Color(0xFF141F00)),
      ) {
        Text(if (generating) "Rendering…" else "Generate", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
      }
    }

    // 2-column hairline grid.
    assets.chunked(2).forEachIndexed { rowIdx, pair ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        pair.forEachIndexed { colIdx, asset ->
          ObsidianAssetTile(
            asset = asset,
            index = rowIdx * 2 + colIdx,
            onAttach = { onAttach(asset.id) },
            modifier = Modifier.weight(1f),
          )
        }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
      }
    }
    Spacer(Modifier.height(30.dp))
  }
}

@Composable
private fun ObsidianAssetTile(asset: ConceptAsset, index: Int, onAttach: () -> Unit, modifier: Modifier = Modifier) {
  Column(
    modifier.border(1.dp, Hairline, RoundedCornerShape(14.dp)).testTag("obsidian_asset_${asset.id}"),
  ) {
    Box(
      Modifier.fillMaxWidth().aspectRatio(4f / 3f)
        .background(assetArtBrush(asset.id), RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)),
    ) {
      Text(
        "%02d".format(index + 1),
        color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, fontFamily = FontFamily.Monospace,
        modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
      )
      if (asset.progress != null) {
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(8.dp)) {
          Text(
            "${(asset.progress!! * 100).toInt()}%",
            color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
          )
          Spacer(Modifier.height(4.dp))
          Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(asset.progress!!).height(2.dp).background(Chart))
          }
        }
      }
    }
    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(asset.title, color = Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
      Text(
        asset.prompt,
        color = InkDim, fontSize = 10.5.sp, maxLines = 2, lineHeight = 14.sp,
      )
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          if (asset.attachedToBeat != null) "On beat ${asset.attachedToBeat!! + 1}" else "Unpinned",
          color = if (asset.attachedToBeat != null) Chart else InkDim,
          fontSize = 10.sp, fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.weight(1f))
        if (asset.progress == null) {
          Text(
            if (asset.attachedToBeat != null) "Re-pin" else "Pin to beat",
            color = Chart, fontSize = 11.sp,
            modifier = Modifier.clickable(onClick = onAttach).testTag("obsidian_attach_${asset.id}").padding(4.dp),
          )
        }
      }
    }
  }
}

@Composable
fun ObsidianAssetGenDemo() {
  val demo = rememberAssetGenDemoState()
  val attached = demo.currentAssets.count { it.attachedToBeat != null }
  ObsidianAssetGenScreen(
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
