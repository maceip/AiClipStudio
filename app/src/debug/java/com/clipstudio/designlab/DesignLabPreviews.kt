package com.clipstudio.designlab

import com.clipstudio.designlab.cutaway.AtelierCutawayDemo
import com.clipstudio.designlab.cutaway.AuroraCutawayDemo
import com.clipstudio.designlab.cutaway.KineticCutawayDemo
import com.clipstudio.designlab.cutaway.ObsidianCutawayDemo
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.clipstudio.designlab.assets.AtelierAssetGenDemo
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

@Preview(name = "A1 · Obsidian Loader", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF0B0D0F, showBackground = true)
@Composable fun ConceptA1ObsidianLoaderPreview() = ObsidianLoaderDemo()

@Preview(name = "A2 · Obsidian Idea Beats", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF0B0D0F, showBackground = true)
@Composable fun ConceptA2ObsidianIdeaBeatsPreview() = ObsidianIdeaBeatsDemo()

@Preview(name = "A3 · Obsidian Editor", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF0B0D0F, showBackground = true)
@Composable fun ConceptA3ObsidianEditorPreview() = ObsidianEditorDemo()

@Preview(name = "A4 · Obsidian Assets", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF0B0D0F, showBackground = true)
@Composable fun ConceptA4ObsidianAssetsPreview() = ObsidianAssetGenDemo()

@Preview(name = "B1 · Kinetic Loader", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF050505, showBackground = true)
@Composable fun ConceptB1KineticLoaderPreview() = KineticLoaderDemo()

@Preview(name = "B2 · Kinetic Idea Beats", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF050505, showBackground = true)
@Composable fun ConceptB2KineticIdeaBeatsPreview() = KineticIdeaBeatsDemo()

@Preview(name = "B3 · Kinetic Editor", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF050505, showBackground = true)
@Composable fun ConceptB3KineticEditorPreview() = KineticEditorDemo()

@Preview(name = "B4 · Kinetic Assets", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF050505, showBackground = true)
@Composable fun ConceptB4KineticAssetsPreview() = KineticAssetGenDemo()

@Preview(name = "C1 · Aurora Loader", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF070A12, showBackground = true)
@Composable fun ConceptC1AuroraLoaderPreview() = AuroraLoaderDemo()

@Preview(name = "C2 · Aurora Idea Beats", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF070A12, showBackground = true)
@Composable fun ConceptC2AuroraIdeaBeatsPreview() = AuroraIdeaBeatsDemo()

@Preview(name = "C3 · Aurora Editor", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF070A12, showBackground = true)
@Composable fun ConceptC3AuroraEditorPreview() = AuroraEditorDemo()

@Preview(name = "C4 · Aurora Assets", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFF070A12, showBackground = true)
@Composable fun ConceptC4AuroraAssetsPreview() = AuroraAssetGenDemo()

@Preview(name = "D1 · Atelier Loader", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFFF6F1E8, showBackground = true)
@Composable fun ConceptD1AtelierLoaderPreview() = AtelierLoaderDemo()

@Preview(name = "D2 · Atelier Idea Beats", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFFF6F1E8, showBackground = true)
@Composable fun ConceptD2AtelierIdeaBeatsPreview() = AtelierIdeaBeatsDemo()

@Preview(name = "D3 · Atelier Editor", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFFF6F1E8, showBackground = true)
@Composable fun ConceptD3AtelierEditorPreview() = AtelierEditorDemo()

@Preview(name = "D4 · Atelier Assets", device = "spec:width=412dp,height=892dp,dpi=420", backgroundColor = 0xFFF6F1E8, showBackground = true)
@Composable fun ConceptD4AtelierAssetsPreview() = AtelierAssetGenDemo()

@Preview(name = "A5 · Obsidian Cutaway", showBackground = true, backgroundColor = 0xFF0B0D0F, widthDp = 412, heightDp = 915)
@Composable fun ConceptA5ObsidianCutawayPreview() = ObsidianCutawayDemo()

@Preview(name = "B5 · Kinetic Cutaway", showBackground = true, backgroundColor = 0xFF0A0A0A, widthDp = 412, heightDp = 915)
@Composable fun ConceptB5KineticCutawayPreview() = KineticCutawayDemo()

@Preview(name = "C5 · Aurora Cutaway", showBackground = true, backgroundColor = 0xFF070B12, widthDp = 412, heightDp = 915)
@Composable fun ConceptC5AuroraCutawayPreview() = AuroraCutawayDemo()

@Preview(name = "D5 · Atelier Cutaway", showBackground = true, backgroundColor = 0xFFF4EEE2, widthDp = 412, heightDp = 915)
@Composable fun ConceptD5AtelierCutawayPreview() = AtelierCutawayDemo()
