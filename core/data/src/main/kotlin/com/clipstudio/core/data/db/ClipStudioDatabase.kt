package com.clipstudio.core.data.db

import androidx.room3.Database
import androidx.room3.RoomDatabase
import com.clipstudio.core.model.AvatarStyle
import com.clipstudio.core.model.BeatRole
import com.clipstudio.core.model.BrollAsset
import com.clipstudio.core.model.BrollKind
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.LlmModelSpec
import com.clipstudio.core.model.LlmModelStatus
import com.clipstudio.core.model.StoryBeat
import com.clipstudio.core.model.TrimRange

@Database(
  entities = [
    ClipProjectEntity::class,
    StoryBeatEntity::class,
    BrollAssetEntity::class,
    RenderJobEntity::class,
    LlmModelEntity::class,
  ],
  version = 3,
  exportSchema = false,
)
abstract class ClipStudioDatabase : RoomDatabase() {
  abstract fun clipProjectDao(): ClipProjectDao
  abstract fun brollAssetDao(): BrollAssetDao
  abstract fun renderJobDao(): RenderJobDao
  abstract fun llmModelDao(): LlmModelDao
}

object StudioSeedCatalog {
  fun defaultModels(): List<LlmModelSpec> = listOf(
    LlmModelSpec(
      id = "gemma-3-1b-it-litertlm",
      displayName = "Gemma 3 1B IT (Newsroom Fast)",
      repoId = "litert-community/Gemma3-1B-IT",
      fileName = "Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.litertlm",
      sizeBytes = 584L * 1024L * 1024L,
      contextLength = 2048,
      quantization = "INT4 · 584 MB",
      supportedBackends = listOf(LlmBackend.GPU, LlmBackend.NPU, LlmBackend.CPU),
      downloadUrl = "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.litertlm",
      status = LlmModelStatus.NOT_DOWNLOADED,
      isSelected = true,
    ),
    LlmModelSpec(
      id = "gemma-3n-e2b-it-litertlm",
      displayName = "Gemma 3n E2B IT (Multimodal Edge)",
      repoId = "litert-community/gemma-3n-E2B-it-litert-lm",
      fileName = "gemma-3n-E2B-it-int4.litertlm",
      sizeBytes = 1_920L * 1024L * 1024L,
      contextLength = 4096,
      quantization = "INT4 · 1.9 GB",
      supportedBackends = listOf(LlmBackend.GPU, LlmBackend.NPU, LlmBackend.CPU),
      downloadUrl = "https://huggingface.co/litert-community/gemma-3n-E2B-it-litert-lm/resolve/main/gemma-3n-E2B-it-int4.litertlm",
      status = LlmModelStatus.NOT_DOWNLOADED,
      isSelected = false,
    ),
    LlmModelSpec(
      id = "gemma-4-e2b-it-litertlm",
      displayName = "Gemma 4 E2B IT (Studio Pro)",
      repoId = "litert-community/gemma-4-E2B-it-litert-lm",
      fileName = "gemma-4-E2B-it.litertlm",
      sizeBytes = 2_650L * 1024L * 1024L,
      contextLength = 8192,
      quantization = "INT4 · 2.6 GB",
      supportedBackends = listOf(LlmBackend.GPU, LlmBackend.NPU, LlmBackend.CPU),
      downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
      status = LlmModelStatus.NOT_DOWNLOADED,
      isSelected = false,
    ),
    LlmModelSpec(
      id = "qwen3-0.6b-litertlm",
      displayName = "Qwen3 0.6B (Ultra-Compact Rewriter)",
      repoId = "litert-community/Qwen3-0.6B",
      fileName = "Qwen3-0.6B.litertlm",
      sizeBytes = 640L * 1024L * 1024L,
      contextLength = 4096,
      quantization = "INT4 · 640 MB",
      supportedBackends = listOf(LlmBackend.GPU, LlmBackend.CPU),
      downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
      status = LlmModelStatus.NOT_DOWNLOADED,
      isSelected = false,
    ),
  )

  fun defaultBrollAssets(): List<BrollAsset> = listOf(
    BrollAsset(
      id = "overlay-lower-third-breaking",
      title = "Chartreuse News Lower Third",
      kind = BrollKind.LOWER_THIRD,
      durationMs = 8_000L,
      subtitle = "Desk tag + two-line live chyron",
      accentColorHex = 0xFFC4F82AL,
    ),
    BrollAsset(
      id = "overlay-ticker-metro",
      title = "Scrolling Wire Ticker",
      kind = BrollKind.TICKER,
      durationMs = 15_000L,
      subtitle = "Bottom editorial crawl bar",
      accentColorHex = 0xFF009CEBL,
    ),
    BrollAsset(
      id = "overlay-stat-callout",
      title = "Data Proof Callout Card",
      kind = BrollKind.STAT_CARD,
      durationMs = 6_000L,
      subtitle = "Big metric + source attribution pill",
      accentColorHex = 0xFF1AA174L,
    ),
    BrollAsset(
      id = "overlay-source-stamp",
      title = "Verified Source Corner Stamp",
      kind = BrollKind.LOWER_THIRD,
      durationMs = 10_000L,
      subtitle = "Top-left timestamp & location badge",
      accentColorHex = 0xFFF09D00L,
    ),
  )

  fun starterClips(): List<ClipProject> {
    val now = System.currentTimeMillis()
    return listOf(
      ClipProject(
        id = "clip-metro-solar",
        title = "City Rail Shifts to 100% Solar Storage",
        ideaPrompt = "Transit agency switches evening rush hour trains onto battery-backed municipal solar arrays.",
        deskTag = "CLIMATE DESK",
        status = ClipStatus.READY,
        trimRange = TrimRange(startMs = 0L, endMs = 28_000L),
        attachedOverlayIds = listOf("overlay-lower-third-breaking", "overlay-stat-callout"),
        avatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
        accentSeed = 0,
        updatedAtEpochMs = now - 1_200_000L,
        beats = listOf(
          StoryBeat(
            id = "beat-solar-1",
            clipId = "clip-metro-solar",
            orderIndex = 0,
            role = BeatRole.HOOK,
            headline = "Evening commute goes zero-carbon",
            narration = "Starting tonight, every downtown express train runs entirely on stored daytime solar power.",
            visualCue = "Wide tracking shot of rail viaduct at dusk with chartreuse lower-third.",
            durationMs = 5_000L,
          ),
          StoryBeat(
            id = "beat-solar-2",
            clipId = "clip-metro-solar",
            orderIndex = 1,
            role = BeatRole.CONTEXT,
            headline = "Three depot megabatteries come online",
            narration = "After eighteen months of grid upgrades, three rail yards now bank surplus midday electricity for the five-to-eight rush.",
            visualCue = "B-roll cut of battery enclosures + animated depot map callout.",
            durationMs = 8_000L,
          ),
          StoryBeat(
            id = "beat-solar-3",
            clipId = "clip-metro-solar",
            orderIndex = 2,
            role = BeatRole.PROOF,
            headline = "42% drop in peak utility bills",
            narration = "Transit auditors report forty-two percent lower peak power costs during the first thirty days of load testing.",
            visualCue = "Data proof card: -42% peak spend / 180 MWh daily buffer.",
            durationMs = 9_000L,
          ),
          StoryBeat(
            id = "beat-solar-4",
            clipId = "clip-metro-solar",
            orderIndex = 3,
            role = BeatRole.TAKEAWAY,
            headline = "Two regional lines join next quarter",
            narration = "If winter reliability holds, two commuter rail corridors will switch onto the same solar storage network by spring.",
            visualCue = "Anchor close-up with closing wire ticker.",
            durationMs = 6_000L,
          ),
        ),
      ),
      ClipProject(
        id = "clip-ondevice-ai",
        title = "Offline AI Translators Hit Emergency Dispatch",
        ideaPrompt = "County emergency centers adopt on-device neural translation tablets that work without cell towers.",
        deskTag = "TECH BRIEF",
        status = ClipStatus.SCRIPTED,
        trimRange = TrimRange(startMs = 0L, endMs = 26_000L),
        attachedOverlayIds = listOf("overlay-ticker-metro"),
        avatarStyle = AvatarStyle.FIELD_REPORTER,
        accentSeed = 1,
        updatedAtEpochMs = now - 5_400_000L,
        beats = listOf(
          StoryBeat(
            id = "beat-ai-1",
            clipId = "clip-ondevice-ai",
            orderIndex = 0,
            role = BeatRole.HOOK,
            headline = "Instant triage with zero signal",
            narration = "First responders now translate twelve languages in real time even when storms knock out every cell tower.",
            visualCue = "Field tablet close-up with live caption waveform.",
            durationMs = 5_000L,
          ),
          StoryBeat(
            id = "beat-ai-2",
            clipId = "clip-ondevice-ai",
            orderIndex = 1,
            role = BeatRole.CONTEXT,
            headline = "Quantized models run on local NPU",
            narration = "Compact two-billion-parameter language models run completely offline on rugged Android tablets with sub-second latency.",
            visualCue = "Split-screen device chip diagram and dispatch desk B-roll.",
            durationMs = 8_000L,
          ),
          StoryBeat(
            id = "beat-ai-3",
            clipId = "clip-ondevice-ai",
            orderIndex = 2,
            role = BeatRole.PROOF,
            headline = "90 seconds faster intake in drills",
            narration = "County field exercises logged ninety seconds shaved off non-English emergency intake with zero cloud data leaving the scene.",
            visualCue = "Stat overlay: 90s faster triage · 100% local privacy.",
            durationMs = 7_000L,
          ),
          StoryBeat(
            id = "beat-ai-4",
            clipId = "clip-ondevice-ai",
            orderIndex = 3,
            role = BeatRole.TAKEAWAY,
            headline = "Rollout expands to 140 ambulances",
            narration = "State grants will put the offline translation kits into one hundred forty paramedic units before hurricane season.",
            visualCue = "Avatar anchor wrap with source stamp.",
            durationMs = 6_000L,
          ),
        ),
      ),
      ClipProject(
        id = "clip-night-markets",
        title = "Neighborhood Night Markets Reopen Main Street",
        ideaPrompt = "Small food vendors turn vacant downtown parking lots into weekend evening street markets.",
        deskTag = "LOCAL ECONOMY",
        status = ClipStatus.VOICED,
        trimRange = TrimRange(startMs = 0L, endMs = 24_000L),
        attachedOverlayIds = listOf("overlay-lower-third-breaking"),
        avatarStyle = AvatarStyle.MINIMAL_BRIEF,
        accentSeed = 3,
        updatedAtEpochMs = now - 9_600_000L,
        beats = listOf(
          StoryBeat(
            id = "beat-mkt-1",
            clipId = "clip-night-markets",
            orderIndex = 0,
            role = BeatRole.HOOK,
            headline = "Empty lots turn into Friday kitchens",
            narration = "Four blocks of empty commuter asphalt just became the busiest dining stretch in the city.",
            visualCue = "Warm dusk street-market B-roll with neon signage.",
            durationMs = 5_000L,
          ),
          StoryBeat(
            id = "beat-mkt-2",
            clipId = "clip-night-markets",
            orderIndex = 1,
            role = BeatRole.CONTEXT,
            headline = "Zero-lease pop-up permits for locals",
            narration = "A new neighborhood permit waives upfront booth rent for first-time cooks operating within five miles.",
            visualCue = "Vendor prep close-up + lower-third title.",
            durationMs = 7_000L,
          ),
          StoryBeat(
            id = "beat-mkt-3",
            clipId = "clip-night-markets",
            orderIndex = 2,
            role = BeatRole.PROOF,
            headline = "38 vendors sold out opening weekend",
            narration = "Thirty-eight independent stalls drew nine thousand walkers and lifted neighboring storefront sales by a third.",
            visualCue = "Data callout: 38 local booths · +33% nearby foot traffic.",
            durationMs = 7_000L,
          ),
          StoryBeat(
            id = "beat-mkt-4",
            clipId = "clip-night-markets",
            orderIndex = 3,
            role = BeatRole.TAKEAWAY,
            headline = "Permits extended through autumn",
            narration = "City council voted unanimously to keep the Friday night market open every weekend through October.",
            visualCue = "Closing headline slate.",
            durationMs = 5_000L,
          ),
        ),
      ),
    )
  }
}
