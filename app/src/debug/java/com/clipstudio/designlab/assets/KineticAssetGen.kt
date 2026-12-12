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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptAsset
import com.clipstudio.designlab.rememberAssetGenDemoState

private val KBlack = Color(0xFF050505)
private val KWhite = Color(0xFFFAFAFA)
private val KOrange = Color(0xFFFF4D00)

/**
 * Direction B — asset generation as a loud print wall.
 * Full-bleed tiles, giant index numerals, progress as a thick orange bar.
 */
@Composable
fun KineticAssetGenScreen(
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
    modifier.fillMaxSize().background(KBlack).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
    verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    Spacer(Modifier.height(32.dp))
    Text(
      "MAKE THE\nMISSING SHOT.",
      color = KWhite, fontSize = 38.sp, fontWeight = FontWeight.Black,
      letterSpacing = (-1.5).sp, lineHeight = 36.sp,
    )

    // Tabs as loud plain words.
    Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
      assetTabTitles.forEachIndexed { i, title ->
        Text(
          title.uppercase(),
          color = if (tab == i) KOrange else KWhite.copy(alpha = 0.35f),
          fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
          modifier = Modifier.clickable { onSelectTab(i) }.testTag("kinetic_asset_tab_$i").padding(vertical = 4.dp),
        )
      }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      TextField(
        value = prompt,
        onValueChange = onPromptChange,
        modifier = Modifier.fillMaxWidth().testTag("kinetic_asset_prompt"),
        placeholder = { Text("Describe it in one line…", color = KWhite.copy(alpha = 0.35f)) },
        colors = TextFieldDefaults.colors(
          focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
          focusedTextColor = KWhite, unfocusedTextColor = KWhite, cursorColor = KOrange,
          focusedIndicatorColor = KWhite.copy(alpha = 0.7f), unfocusedIndicatorColor = KWhite.copy(alpha = 0.25f),
        ),
      )
      Button(
        onClick = onGenerate,
        enabled = prompt.isNotBlank() && !generating,
        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("kinetic_asset_generate"),
        shape = RoundedCornerShape(6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = KWhite, contentColor = KBlack),
      ) {
        Text(if (generating) "RENDERING" else "GENERATE →", fontWeight = FontWeight.Black, fontSize = 14.sp, letterSpacing = 2.5.sp)
      }
    }

    assets.forEachIndexed { i, asset ->
      KineticAssetTile(asset = asset, index = i, onAttach = { onAttach(asset.id) })
    }
    Spacer(Modifier.height(32.dp))
  }
}

@Composable
private fun KineticAssetTile(asset: ConceptAsset, index: Int, onAttach: () -> Unit) {
  Box(
    Modifier.fillMaxWidth().aspectRatio(16f / 10f)
      .background(assetArtBrush(asset.id), RoundedCornerShape(8.dp))
      .border(1.dp, KWhite.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
      .testTag("kinetic_asset_${asset.id}"),
  ) {
    Text(
      "%02d".format(index + 1),
      color = KWhite.copy(alpha = 0.28f),
      fontSize = 92.sp, fontWeight = FontWeight.Black, letterSpacing = (-4).sp,
      modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
    )
    Column(
      Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Text(
        asset.title.uppercase(),
        color = KWhite, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, maxLines = 1,
      )
      if (asset.progress != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(Modifier.weight(1f).height(5.dp).background(KWhite.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(asset.progress!!).height(5.dp).background(KOrange))
          }
          Spacer(Modifier.width(10.dp))
          Text(
            "${(asset.progress!! * 100).toInt()}%",
            color = KWhite, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
          )
        }
      } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text(
            if (asset.attachedToBeat != null) "ON BEAT ${asset.attachedToBeat!! + 1}" else "UNPINNED",
            color = if (asset.attachedToBeat != null) KOrange else KWhite.copy(alpha = 0.55f),
            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
          )
          Spacer(Modifier.weight(1f))
          Text(
            if (asset.attachedToBeat != null) "RE-PIN" else "PIN TO BEAT",
            color = KWhite, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
            modifier = Modifier.clickable(onClick = onAttach).testTag("kinetic_attach_${asset.id}").padding(4.dp),
          )
        }
      }
    }
  }
}

@Composable
fun KineticAssetGenDemo() {
  val demo = rememberAssetGenDemoState()
  val attached = demo.currentAssets.count { it.attachedToBeat != null }
  KineticAssetGenScreen(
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
