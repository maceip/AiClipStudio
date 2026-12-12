package com.clipstudio.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ClipStatus(val label: String) {
  DRAFT("Draft"),
  SCRIPTED("Scripted"),
  VOICED("Voiced"),
  READY("Ready"),
  RENDERED("Rendered"),
}

@Serializable
enum class BeatRole(val displayTitle: String, val defaultDurationMs: Long) {
  HOOK("Hook", 5_000L),
  CONTEXT("Context", 8_000L),
  PROOF("Proof", 9_000L),
  TAKEAWAY("Takeaway", 6_000L),
}

@Serializable
enum class RewriteTone(val label: String, val instruction: String) {
  PUNCHIER("Punchier", "Make this news beat punchier, sharper, and urgent for a short-form broadcast hook in under 24 words."),
  CALMER("Calmer", "Rewrite in a steady, measured, reassuring broadcast tone with clear plain-spoken phrasing."),
  SHORTER("Shorter", "Tighten this beat to one crisp 12-word broadcast sentence without losing key facts."),
  MORE_FORMAL("More formal", "Rewrite in an authoritative, formal network anchor style with precise attribution."),
}

@Serializable
data class StoryBeat(
  val id: String,
  val clipId: String,
  val orderIndex: Int,
  val role: BeatRole,
  val headline: String,
  val narration: String,
  val visualCue: String,
  val durationMs: Long = role.defaultDurationMs,
  val voiceoverPath: String? = null,
)

@Serializable
data class TrimRange(
  val startMs: Long = 0L,
  val endMs: Long = 28_000L,
) {
  val durationMs: Long get() = (endMs - startMs).coerceAtLeast(500L)
}

@Serializable
enum class TrackType {
  VIDEO,
  BROLL,
  VOICE,
  OVERLAY,
}

@Serializable
data class TimelineSegment(
  val id: String,
  val track: TrackType,
  val label: String,
  val startMs: Long,
  val endMs: Long,
  val mediaUri: String? = null,
)

@Serializable
enum class OverlayKind(val label: String) {
  LOWER_THIRD("Lower Third"),
  TICKER("News Ticker"),
  STAT_CARD("Stat Overlay"),
  SOURCE_STAMP("Source Stamp"),
}

@Serializable
enum class BrollKind(val label: String) {
  CAMERA_CAPTURE("Camera"),
  MEDIA_PICKER("Photo/Video"),
  LOWER_THIRD("Lower Third"),
  TICKER("News Ticker"),
  STAT_CARD("Stat Overlay"),
  SOURCE_STAMP("Source Stamp");

  val isMediaCapture: Boolean
    get() = this == CAMERA_CAPTURE || this == MEDIA_PICKER

  val isOverlay: Boolean
    get() = !isMediaCapture

  fun toOverlayKind(): OverlayKind? = when (this) {
    CAMERA_CAPTURE, MEDIA_PICKER -> null
    LOWER_THIRD -> OverlayKind.LOWER_THIRD
    TICKER -> OverlayKind.TICKER
    STAT_CARD -> OverlayKind.STAT_CARD
    SOURCE_STAMP -> OverlayKind.SOURCE_STAMP
  }
}

fun OverlayKind.toBrollKind(): BrollKind = when (this) {
  OverlayKind.LOWER_THIRD -> BrollKind.LOWER_THIRD
  OverlayKind.TICKER -> BrollKind.TICKER
  OverlayKind.STAT_CARD -> BrollKind.STAT_CARD
  OverlayKind.SOURCE_STAMP -> BrollKind.SOURCE_STAMP
}

@Serializable
data class BrollAsset(
  val id: String,
  val title: String,
  val kind: BrollKind,
  val durationMs: Long,
  val mediaUri: String? = null,
  val subtitle: String = "",
  val accentColorHex: Long = 0xFFC4F82AL,
  val mimeType: String? = null,
) {
  val isImageMedia: Boolean
    get() = mimeType?.startsWith("image/", ignoreCase = true) == true
}

@Serializable
enum class AvatarStyle(val label: String, val studioPaletteHex: Long) {
  NEWSROOM_ANCHOR("Desk Anchor", 0xFF1A221B),
  FIELD_REPORTER("Field Live", 0xFF15202B),
  MINIMAL_BRIEF("Briefing Mono", 0xFF212124),
}

@Serializable
enum class AvatarAccelerator(val label: String) {
  GPU("GPU"),
  NPU("NPU"),
  CPU("CPU"),
}

@Serializable
data class AvatarFrameState(
  val mouthOpenness: Float = 0.08f,
  val jawDrop: Float = 0.05f,
  val smileWeight: Float = 0.2f,
  val browRaise: Float = 0.1f,
  val headYawDeg: Float = 0f,
  val headPitchDeg: Float = 0f,
  val blinkClosed: Boolean = false,
  val visemeLabel: String = "SIL",
  val inferenceTimeMs: Float = 0f,
  val usingLiteRtModel: Boolean = false,
  val activeAccelerator: AvatarAccelerator = AvatarAccelerator.GPU,
  val melEnergy: Float = 0f,
  val loadedModelName: String? = null,
  val fallbackReason: String? = "No .tflite lip-sync model loaded — using acoustic viseme fallback",
)

@Serializable
data class ClipProject(
  val id: String,
  val title: String,
  val ideaPrompt: String,
  val deskTag: String,
  val status: ClipStatus,
  val beats: List<StoryBeat> = emptyList(),
  val trimRange: TrimRange = TrimRange(),
  val sourceVideoUri: String? = null,
  val voiceoverPath: String? = null,
  val attachedOverlayIds: List<String> = emptyList(),
  val avatarStyle: AvatarStyle = AvatarStyle.NEWSROOM_ANCHOR,
  val accentSeed: Int = 0,
  val updatedAtEpochMs: Long = System.currentTimeMillis(),
  val playbackSpeed: Float = 1.0f,
  val avatarProfileId: String? = null,
) {
  val totalDurationMs: Long
    get() = beats.sumOf { it.durationMs }.coerceAtLeast(10_000L)

  val voicedBeatCount: Int
    get() = beats.count { !it.voiceoverPath.isNullOrBlank() }
}
