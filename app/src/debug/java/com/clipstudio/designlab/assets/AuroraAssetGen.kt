package com.clipstudio.designlab.assets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipstudio.designlab.ConceptAsset
import com.clipstudio.designlab.rememberAssetGenDemoState

private val DeepInk = Color(0xFF070A12)
private val Cyan = Color(0xFF67E8F9)
private val Violet = Color(0xFFA78BFA)
private val Teal = Color(0xFF2DD4BF)
private val GlassText = Color(0xFFEAF2FF)

/**
 * Direction C — asset generation as an aurora dressing room.
 * Glass prompt plate, variations rolling on a horizontal carousel,
 * progress as a thin glowing ring segment.
 */
@Composable
fun AuroraAssetGenScreen(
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
  Box(modifier.fillMaxSize().background(DeepInk)) {
    Canvas(Modifier.fillMaxSize()) {
      if (size.minDimension <= 0f) return@Canvas
      val tealRadius = (size.minDimension * 0.7f).coerceAtLeast(1f)
      val tealCenter = Offset(size.width * 0.85f, size.height * 0.2f)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(Teal.copy(alpha = 0.13f), Color.Transparent),
          center = tealCenter,
          radius = tealRadius,
        ),
        radius = tealRadius,
        center = tealCenter,
      )
      val violetRadius = (size.minDimension * 0.65f).coerceAtLeast(1f)
      val violetCenter = Offset(size.width * 0.1f, size.height * 0.85f)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(Violet.copy(alpha = 0.12f), Color.Transparent),
          center = violetCenter,
          radius = violetRadius,
        ),
        radius = violetRadius,
        center = violetCenter,
      )
    }

    Column(
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
      verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
      Spacer(Modifier.height(30.dp))
      Text("Dress the frame", color = GlassText, fontSize = 24.sp, fontWeight = FontWeight.Light)

      // Tabs — glowing nodes + plain words.
      Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        assetTabTitles.forEachIndexed { i, title ->
          Row(
            Modifier.clickable { onSelectTab(i) }.testTag("aurora_asset_tab_$i").padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              Modifier.height(6.dp).width(6.dp).background(
                if (tab == i) Cyan else Color.White.copy(alpha = 0.25f), RoundedCornerShape(3.dp),
              ),
            )
            Spacer(Modifier.width(7.dp))
            Text(title, color = if (tab == i) GlassText else GlassText.copy(alpha = 0.4f), fontSize = 13.sp)
          }
        }
      }

      Column(
        Modifier.fillMaxWidth()
          .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
          .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(22.dp))
          .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = prompt,
          onValueChange = onPromptChange,
          modifier = Modifier.fillMaxWidth().testTag("aurora_asset_prompt"),
          placeholder = { Text("Describe the shot, overlay, or outfit…", color = GlassText.copy(alpha = 0.4f), fontSize = 13.sp) },
          colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
            focusedTextColor = GlassText, unfocusedTextColor = GlassText, cursorColor = Cyan,
          ),
        )
        Button(
          onClick = onGenerate,
          enabled = prompt.isNotBlank() && !generating,
          modifier = Modifier.fillMaxWidth().height(48.dp).testTag("aurora_asset_generate"),
          shape = RoundedCornerShape(24.dp),
          colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
          contentPadding = PaddingValues(),
        ) {
          Box(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Cyan, Violet, Teal)), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              if (generating) "Rendering…" else "Generate",
              color = DeepInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }

      // Variations carousel.
      LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(assets, key = { it.id }) { asset ->
          AuroraAssetTile(asset = asset, onAttach = { onAttach(asset.id) })
        }
      }

      if (assets.isEmpty()) {
        Text(
          "Nothing generated yet — write one line above.",
          color = GlassText.copy(alpha = 0.5f), fontSize = 13.sp,
        )
      }
      Spacer(Modifier.height(28.dp))
    }
  }
}

@Composable
private fun AuroraAssetTile(asset: ConceptAsset, onAttach: () -> Unit) {
  Column(
    Modifier.width(190.dp)
      .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
      .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(20.dp))
      .testTag("aurora_asset_${asset.id}"),
  ) {
    Box(
      Modifier.fillMaxWidth().aspectRatio(4f / 3f)
        .background(assetArtBrush(asset.id), RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
    ) {
      if (asset.progress != null) {
        // Thin glowing ring segment as progress.
        Canvas(Modifier.align(Alignment.Center).height(44.dp).width(44.dp)) {
          drawCircle(Color.White.copy(alpha = 0.2f), style = Stroke(width = 2.dp.toPx()))
          drawArc(
            color = Cyan,
            startAngle = -90f,
            sweepAngle = 360f * asset.progress!!,
            useCenter = false,
            style = Stroke(width = 2.5.dp.toPx()),
          )
        }
      }
    }
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(asset.title, color = GlassText, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
      Text(asset.prompt, color = GlassText.copy(alpha = 0.5f), fontSize = 11.sp, maxLines = 2, lineHeight = 15.sp)
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          if (asset.attachedToBeat != null) "On beat ${asset.attachedToBeat!! + 1}" else if (asset.progress != null) "Rendering" else "Unpinned",
          color = if (asset.attachedToBeat != null) Cyan else GlassText.copy(alpha = 0.45f),
          fontSize = 11.sp,
        )
        Spacer(Modifier.weight(1f))
        if (asset.progress == null) {
          Text(
            if (asset.attachedToBeat != null) "Re-pin" else "Pin",
            color = Cyan, fontSize = 12.sp,
            modifier = Modifier.clickable(onClick = onAttach).testTag("aurora_attach_${asset.id}").padding(4.dp),
          )
        }
      }
    }
  }
}

@Composable
fun AuroraAssetGenDemo() {
  val demo = rememberAssetGenDemoState()
  AuroraAssetGenScreen(
    tab = demo.tab,
    prompt = demo.prompt,
    assets = demo.currentAssets,
    generating = demo.generating,
    onSelectTab = demo::selectTab,
    onPromptChange = { demo.prompt = it },
    onGenerate = demo::generate,
    onAttach = demo::cycleAttach,
  )
}
