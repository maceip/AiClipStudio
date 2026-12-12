#!/usr/bin/env python3
"""AiClipStudio Live Compose Preview User Journey + Google Antigravity SDK Server.

Serves `docs/design-review/index.html` with:
1. Real Jetpack Compose `@Preview` PNGs + `--component-tree` bounds rendered by the
   Android Compose Preview sidecar (`~/.android/cli/sidecars/compose-preview.json`)
   with automatic Roborazzi fallback.
2. Live Server-Sent Events (`/api/events`) pushing `preview_updated`, `render_status`,
   and real-time Google Antigravity SDK (`google.antigravity`) agent activity
   (`thought`, `tool_call`, `tool_result`, `text`, `turn_done`, `turn_error`) so
   Compose Previews and Antigravity responses update live without page refresh.
3. Persistent vector arrow + on-view text annotations and comment threads stored in
   `tools/journey-review/state/review_state.json`.
"""

from __future__ import annotations

import asyncio
import base64
import contextlib
import json
import logging
import os
import shutil
import subprocess
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path
from typing import Any, AsyncIterator

from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import FileResponse, JSONResponse, StreamingResponse
from pydantic import BaseModel, Field

from google.antigravity import Agent, Image, LiteRTAgentConfig, LocalAgentConfig, types
from google.antigravity.hooks import policy

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(name)s: %(message)s")
logger = logging.getLogger("journey_review")

REPO_ROOT = Path(__file__).resolve().parents[2]
REVIEW_DIR = REPO_ROOT / "docs" / "design-review"
COMPOSE_PREVIEWS_DIR = REVIEW_DIR / "compose-previews"
ROBORAZZI_DIR = REVIEW_DIR / "roborazzi"
SCREENS_MIRROR_DIR = REVIEW_DIR / "screens"
STATE_DIR = REPO_ROOT / "tools" / "journey-review" / "state"
SNAPSHOTS_DIR = STATE_DIR / "snapshots"
STATE_FILE = STATE_DIR / "review_state.json"

SIDECAR_CONVERSATION_ID = os.environ.get(
    "AGY_CONVERSATION_ID",
    "954f52d3-7b8d-4232-838b-5df082f8c1f9",
)

JOURNEY_STEPS: list[dict[str, Any]] = [
    {
        "id": "01_first_load",
        "step": 1,
        "shortTitle": "First Load",
        "title": "First Load — Type Story Idea",
        "narrative": "Creator opens Clip Studio on first load, types their story sentence into the top prompt card, and taps Generate.",
        "sourceFile": "feature/library/src/main/kotlin/com/clipstudio/feature/library/LibraryScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey01FirstLoadHomePreview",
        "roborazziCurrent": "01_first_load_home.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed01FirstLoadHomePreview",
        "roborazziProposed": "01_first_load_home_proposed.png",
        "changes": [
            "Surfaces subtle inline readiness note under Generate confirming saved global Voice & Avatar Clones auto-apply to new stories.",
            "Adds direct inline Watch and Share actions on completed clips so creators play finished MP4s right from Home without detouring into Render.",
            "Preserves Unified Home layout (Spark prompt top + Search & Past Clips below) with top-right ⚙ gear and detached 3-tab Liquid Glass dock.",
        ],
        "suggestedFix": {
            "id": "fix_home_persona_watch",
            "title": "Show global Voice & Avatar auto-apply note + direct Watch/Share on completed clips",
            "summary": "Confirms saved global Clones apply automatically to new Spark stories and exposes inline Watch/Share actions on rendered clips.",
            "prompt": (
                "In feature/library/src/main/kotlin/com/clipstudio/feature/library/LibraryScreen.kt, set "
                "`showPersonaAndWatchActions: Boolean = true` by default on `LibraryScreenContent`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey01FirstLoadHomePreview` "
                "to pass `showPersonaAndWatchActions = true`."
            ),
        },
    },
    {
        "id": "02_four_beats",
        "step": 2,
        "shortTitle": "4 Beats",
        "title": "Spark Story — Expand Into 4 Editable Beats",
        "narrative": "On-device Qwen3 expands the typed sentence into 4 structured beats with inline tone rewrites and zero clutter.",
        "sourceFile": "feature/spark/src/main/kotlin/com/clipstudio/feature/spark/SparkScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey02SparkFourBeatsPreview",
        "roborazziCurrent": "02_spark_four_beats.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed02SparkUnifiedContinuePreview",
        "roborazziProposed": "02_spark_four_beats_proposed.png",
        "changes": [
            "Replaces split competing Voice / Avatar / Open Timeline footer buttons with a single primary Continue with My Voice & Avatar CTA.",
            "Auto-applies saved global Voice & Avatar Clones across all 4 beats so creators move straight from 4-beat script to voiced timeline.",
            "Keeps clean ordinal 1–4 beat cards with voiceover script + inline Punchier / Shorter / Add Fact rewrites and zero chips or lower-third fields.",
        ],
        "suggestedFix": {
            "id": "fix_spark_unified_cta",
            "title": "Auto-apply global Voice & Avatar Clones + single full-width Continue CTA",
            "summary": "Applies global Voice & Avatar Clones automatically across all 4 beats with a single primary Continue CTA and quiet Edit Clones / Open Timeline text actions.",
            "prompt": (
                "In feature/spark/src/main/kotlin/com/clipstudio/feature/spark/SparkScreen.kt, change the default of "
                "`unifiedContinueFooter: Boolean = false` on `SparkScreenContent` to `unifiedContinueFooter: Boolean = true`, "
                "and in app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey02SparkFourBeatsPreview` "
                "to pass `unifiedContinueFooter = true`."
            ),
        },
    },
    {
        "id": "03_clone_voice",
        "step": 3,
        "shortTitle": "Clone Voice",
        "title": "Clones — Record & Save Global Creator Voice",
        "narrative": "Creator records a 7.8-second voice calibration take once in Clones and saves their reusable Ming-3.0 speaker embedding.",
        "sourceFile": "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/CloneStudioScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey03CloneVoicePreview",
        "roborazziCurrent": "03_clone_voice.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed03CloneVoiceNextStepPreview",
        "roborazziProposed": "03_clone_voice_proposed.png",
        "changes": [
            "Surfaces a direct Next: Create Avatar forward action immediately after saving the voice clone instead of stranding the user at the bottom.",
            "Keeps inline editable voice clone title, large circular round Mic Record button, and compact Save Voice active only after capture.",
            "Speech Engine selection stays cleanly relocated in Settings (⚙) rather than crowding Voice calibration.",
        ],
        "suggestedFix": {
            "id": "fix_voice_next_avatar",
            "title": "Surface direct Next: Create Avatar button after voice clone saves",
            "summary": "Once hasVoiceClone is true, displays a direct forward action that switches straight to the Avatar tab without scrolling back up.",
            "prompt": (
                "In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/CloneStudioScreen.kt, change the default of "
                "`showNextStepActions: Boolean = false` on `CloneStudioScreenContent` to `true`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey03CloneVoicePreview` "
                "to pass `showNextStepActions = true`."
            ),
        },
    },
    {
        "id": "04_create_avatar",
        "step": 4,
        "shortTitle": "Create Avatar",
        "title": "Clones — Capture & Enroll Global Talking Avatar",
        "narrative": "Creator captures or picks a portrait photo once in Clones, locks a 256×256 face crop, and enrolls their global Ditto TalkingHead persona.",
        "sourceFile": "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/CloneStudioScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey04CreateAvatarPreview",
        "roborazziCurrent": "04_create_avatar.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed04CloneAvatarSingleCtaPreview",
        "roborazziProposed": "04_create_avatar_proposed.png",
        "changes": [
            "Eliminates competing dual bright-lime primary buttons by hiding Save Avatar Clone once enrolled and demoting Preview Talking to outlined secondary.",
            "Adds a single unmistakable primary CTA: Use Voice & Avatar in Clip to apply the global persona directly to the active 4-beat story.",
            "Zero GPU/NPU/CPU hardware toggles and zero status pills.",
        ],
        "suggestedFix": {
            "id": "fix_avatar_single_cta",
            "title": "Eliminate stacked duplicate primary buttons & add Use Voice & Avatar in Clip",
            "summary": "Hides redundant Save Avatar Clone once enrolled, makes Preview Talking secondary, and provides a single primary Use Voice & Avatar in Clip button.",
            "prompt": (
                "In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/CloneStudioScreen.kt, ensure "
                "`showNextStepActions: Boolean = true` by default on `CloneStudioScreenContent`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey04CreateAvatarPreview` "
                "to pass `showNextStepActions = true`."
            ),
        },
    },
    {
        "id": "05_speak_beats",
        "step": 5,
        "shortTitle": "Speak Beats",
        "title": "Voice Booth — Speak All 4 Beats in Cloned Voice",
        "narrative": "Creator synthesizes all 4 beats of their typed solar-train script in their cloned Ming-3.0 voice while preserving beat WAV paths.",
        "sourceFile": "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/VoiceBoothContent.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey05VoiceBoothSpokenPreview",
        "roborazziCurrent": "05_voice_booth_spoken.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed05VoiceBoothAvatarStepPreview",
        "roborazziProposed": "05_voice_booth_spoken_proposed.png",
        "changes": [
            "Prevents FP-24/FP-25 audio-wipe dead end by providing a direct forward CTA out of Voice Booth with all 4 beat WAVs preserved.",
            "Routes completed 4/4 voiced beats directly into Next: Animate Talking Avatar (with a clean Skip to timeline link underneath).",
            "Maintains per-beat Play and Re-synthesize / Redo controls across all 4 beats.",
        ],
        "suggestedFix": {
            "id": "fix_voice_to_avatar_step",
            "title": "Route completed Voice Booth directly into Animate Talking Avatar",
            "summary": "Updates the 4/4 voiced completion card primary CTA to Next: Animate Talking Avatar with a compact Skip to timeline link.",
            "prompt": (
                "In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/VoiceBoothContent.kt, set "
                "`showAvatarStepAction: Boolean = true` by default on `VoiceRecordScreenContent`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey05VoiceBoothSpokenPreview` "
                "to pass `showAvatarStepAction = true`."
            ),
        },
    },
    {
        "id": "06_talking_avatar",
        "step": 6,
        "shortTitle": "Talking Avatar",
        "title": "Avatar Preview — Global Persona Lip-Sync Across Beats 1–4",
        "narrative": "Global enrolled avatar automatically speaks each beat at 25 fps with live word-highlighted teleprompter—zero per-clip selfie setup.",
        "sourceFile": "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/AvatarPreviewScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey06AvatarTalkingPreview",
        "roborazziCurrent": "06_avatar_talking.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed06AvatarBeatTabsEditorCtaPreview",
        "roborazziProposed": "06_avatar_talking_proposed.png",
        "changes": [
            "Fixes the core Persona-vs-Clip flaw missed by Story 2: completely removes Take Selfie and Pick Photo from per-clip AvatarPreviewScreen.",
            "Automatically uses the global Avatar Clone enrolled in Clones, adding Beat 1–4 underline tabs to audition any beat's lip-sync.",
            "Replaces dead-end navigation with primary Open in Timeline Editor CTA, secondary Play Beat Lip-Sync, and subtle Edit global avatar in Clones link.",
        ],
        "suggestedFix": {
            "id": "fix_avatar_beat_tabs",
            "title": "Strip per-clip Take Selfie / Pick Photo; use Global Persona Clone + Beat 1–4 tabs",
            "summary": "Removes per-clip selfie capture from AvatarPreviewScreen, applies the global Clones avatar across Beat 1–4 tabs, and adds Open in Timeline Editor.",
            "prompt": (
                "In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/AvatarPreviewScreen.kt, set "
                "`showBeatTabsAndEditorAction: Boolean = true` by default on `AvatarPreviewScreenContent` (removing per-clip "
                "Take Selfie / Pick Photo), and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey06AvatarTalkingPreview` "
                "to pass `showBeatTabsAndEditorAction = true` and `heightDp = 1040`."
            ),
        },
    },
    {
        "id": "07_timeline_editor",
        "step": 7,
        "shortTitle": "Timeline",
        "title": "Timeline Editor — Expanded Preview & Multi-Track Timeline",
        "narrative": "Expanded avatar video preview sits directly above clean 2-row transport, real WAV waveform track, and trimmed single-Export action bar.",
        "sourceFile": "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey07TimelineEditorPreview",
        "roborazziCurrent": "07_timeline_editor.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed07EditorSingleExportHeaderPreview",
        "roborazziProposed": "07_timeline_editor_proposed.png",
        "changes": [
            "Removes duplicate top-right Export button so the full clip title breathes cleanly while keeping a single primary Export CTA at bottom-right.",
            "Preserves expanded talking-avatar stage, real sampled WAV waveform bars, 2-row transport, and zero stacked chip rows or floating bottom pill bar.",
            "Eliminates all status pills (CLIMATE DESK, Ready, CONTEXT, 1.5x) and Export dropdown chevrons.",
        ],
        "suggestedFix": {
            "id": "fix_editor_single_export",
            "title": "Remove duplicate top-right Export button so full clip title fits cleanly",
            "summary": "Keeps Export anchored once in the bottom action bar instead of duplicating Export in both the top app bar and bottom bar.",
            "prompt": (
                "In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt, set "
                "`singleExportPlacement: Boolean = true` by default on `EditorScreenContent`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey07TimelineEditorPreview` "
                "to pass `singleExportPlacement = true`."
            ),
        },
    },
    {
        "id": "08_broll",
        "step": 8,
        "shortTitle": "B-Roll",
        "title": "B-Roll & Overlays — Attach Cutaway Footage",
        "narrative": "Creator optionally captures CameraX video or picks local B-Roll footage to cut over Beat 2 while their cloned voice continues.",
        "sourceFile": "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/BrollLibraryScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey08BrollLibraryPreview",
        "roborazziCurrent": "08_broll_library.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed08BrollLibraryPreview",
        "roborazziProposed": "08_broll_library_proposed.png",
        "changes": [
            "Adds a clear primary Done · Return to Timeline CTA once cutaway footage is attached so users don't rely solely on the top back arrow.",
            "Clearly shows attached cutaway duration and beat placement without fake green timeline blocks when zero B-Roll is selected.",
        ],
        "suggestedFix": {
            "id": "fix_broll_return_cta",
            "title": "Add primary Done · Return to Timeline CTA when B-Roll is attached",
            "summary": "Surfaces a direct primary button returning straight to the multi-track Timeline Editor after attaching B-Roll.",
            "prompt": (
                "In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/BrollLibraryScreen.kt, set "
                "`showReturnToTimelineCta: Boolean = true` by default on `BrollLibraryScreenContent`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey08BrollLibraryPreview` "
                "to pass `showReturnToTimelineCta = true`."
            ),
        },
    },
    {
        "id": "09_export_sheet",
        "step": 9,
        "shortTitle": "Export",
        "title": "Export Video Sheet — Select 9:16, Frame Rate & Captions",
        "narrative": "True Material 3 ModalBottomSheet confirms Animated Avatar + 4 voiced beat WAV tracks, 9:16 vertical aspect, 30 fps, and Start Render.",
        "sourceFile": "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey09ExportSheetPreview",
        "roborazziCurrent": "09_export_sheet.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed09ExportSheetPreview",
        "roborazziProposed": "09_export_sheet_proposed.png",
        "changes": [
            "Adds an explicit Burn-In Word Captions toggle inside the Material 3 ModalBottomSheet wired to real persisted autoCaptionsEnabled.",
            "Removes the duplicate background top-bar Export button behind the sheet scrim and respects navigationBarsPadding() with zero dock overlap.",
        ],
        "suggestedFix": {
            "id": "fix_export_caption_switch",
            "title": "Expose interactive Burn-In Word Captions switch inside Export ModalBottomSheet",
            "summary": "Lets creators toggle burned-in word captions right before tapping Start Render in the Material 3 ModalBottomSheet.",
            "prompt": (
                "In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt, set "
                "`showSheetCaptionSwitch: Boolean = true` and `singleExportPlacement: Boolean = true` by default on `EditorScreenContent`, "
                "and in app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey09ExportSheetPreview` "
                "to pass `singleExportPlacement = true, showSheetCaptionSwitch = true`."
            ),
        },
    },
    {
        "id": "10_render_queue",
        "step": 10,
        "shortTitle": "Render MP4",
        "title": "Render Queue — Muxing & Completed Speaking Clip",
        "narrative": "Media3 Transformer muxes 25 fps Ditto talking-head frames with cloned Ming-3.0 audio into a ready-to-watch 1080×1920 MP4.",
        "sourceFile": "feature/render/src/main/kotlin/com/clipstudio/feature/render/RenderQueueScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey10RenderQueuePreview",
        "roborazziCurrent": "10_render_queue.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed10RenderQueuePreview",
        "roborazziProposed": "10_render_queue_proposed.png",
        "changes": [
            "Puts completed renders right at the top with a single clean action row: primary Watch MP4 plus outlined Save and Share buttons (fixing FP-33).",
            "Strips verbose header subtitle clutter and keeps thin hairline progress + honest stage readout on active Media3 mux jobs.",
        ],
        "suggestedFix": {
            "id": "fix_render_watch_save_share",
            "title": "Streamline Render header & surface single-row Watch MP4 / Save / Share actions",
            "summary": "Makes finished MP4s immediately playable, saveable to Gallery, and shareable in one clean horizontal row.",
            "prompt": (
                "In feature/render/src/main/kotlin/com/clipstudio/feature/render/RenderQueueScreen.kt, set "
                "`compactHeaderAndActions: Boolean = true` by default on `RenderQueueScreenContent`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey10RenderQueuePreview` "
                "to pass `compactHeaderAndActions = true`."
            ),
        },
    },
    {
        "id": "11_settings",
        "step": 11,
        "shortTitle": "Settings",
        "title": "Settings — Updates, Speech Engine & Export Aspect",
        "narrative": "Direct in-place App Updates, AI Models switcher link, persisted Speech Engine (Ming 3.0 / Qwen3 / System), and default aspect.",
        "sourceFile": "feature/settings/src/main/kotlin/com/clipstudio/feature/settings/SettingsScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey11SettingsPreview",
        "roborazziCurrent": "11_settings.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed11SettingsPreview",
        "roborazziProposed": "11_settings_proposed.png",
        "changes": [
            "Adds an inline Audition Selected Speech Engine button right beneath the Ming 3.0 / Qwen3 / System selector so changes can be heard immediately.",
            "Preserves one-tap DigitalOcean Spaces APK update check, AI Models switcher row, and default export aspect ratio.",
        ],
        "suggestedFix": {
            "id": "fix_settings_audition_speech",
            "title": "Add inline Audition Selected Voice Engine button under Speech Engine",
            "summary": "Lets creators hear their selected Speech Engine (Ming 3.0 / Qwen3 / System) immediately inside Settings.",
            "prompt": (
                "In feature/settings/src/main/kotlin/com/clipstudio/feature/settings/SettingsScreen.kt, set "
                "`showSpeechTestAction: Boolean = true` by default on `SettingsScreenContent`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey11SettingsPreview` "
                "to pass `showSpeechTestAction = true`."
            ),
        },
    },
    {
        "id": "12_models",
        "step": 12,
        "shortTitle": "AI Models",
        "title": "AI Models — On-Device Script, Voice & Avatar Switcher",
        "narrative": "Clean radio switcher across auto-downloaded Script (Qwen3 0.6B), Voice (Ming-3.0 TTS), and Avatar (Ditto TalkingHead LiteRT) bundles.",
        "sourceFile": "feature/settings/src/main/kotlin/com/clipstudio/feature/settings/ModelManagerScreen.kt",
        "previewFile": "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt",
        "currentFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey12ModelManagerPreview",
        "roborazziCurrent": "12_model_manager.png",
        "proposedFqn": "com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed12ModelManagerPreview",
        "roborazziProposed": "12_model_manager_proposed.png",
        "changes": [
            "Replaces raw technical bundle identifiers and file counts with clean human model titles + concise single-line GB storage summary.",
            "Strictly zero GPU | NPU | CPU backend toggles, zero duplicate catalogs, and silent DigitalOcean Spaces auto-download.",
        ],
        "suggestedFix": {
            "id": "fix_models_clean_titles",
            "title": "Use clean human-readable model titles & compact GB storage footer",
            "summary": "Formats Script, Voice, and Avatar model rows with crisp titles and a single quiet GB storage line.",
            "prompt": (
                "In feature/settings/src/main/kotlin/com/clipstudio/feature/settings/ModelManagerScreen.kt, set "
                "`cleanFriendlyLabels: Boolean = true` by default on `ModelManagerScreenContent`, and in "
                "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update `Journey12ModelManagerPreview` "
                "to pass `cleanFriendlyLabels = true`."
            ),
        },
    },
]

ALL_FQNS: list[str] = []
for _step in JOURNEY_STEPS:
    ALL_FQNS.append(_step["currentFqn"])
    if _step.get("proposedFqn"):
        ALL_FQNS.append(_step["proposedFqn"])


# ============================================================================
# SSE Event Bus
# ============================================================================

class EventBus:
    def __init__(self) -> None:
        self._subscribers: set[asyncio.Queue[dict[str, Any]]] = set()

    def subscribe(self) -> asyncio.Queue[dict[str, Any]]:
        q: asyncio.Queue[dict[str, Any]] = asyncio.Queue(maxsize=512)
        self._subscribers.add(q)
        return q

    def unsubscribe(self, q: asyncio.Queue[dict[str, Any]]) -> None:
        self._subscribers.discard(q)

    async def publish(self, event_type: str, payload: dict[str, Any]) -> None:
        msg = {"type": event_type, "ts": time.time(), **payload}
        stale: list[asyncio.Queue[dict[str, Any]]] = []
        for q in list(self._subscribers):
            try:
                q.put_nowait(msg)
            except asyncio.QueueFull:
                stale.append(q)
        for q in stale:
            self._subscribers.discard(q)


event_bus = EventBus()


# ============================================================================
# Persistent State (Annotations, Comments, Agent Turn Logs)
# ============================================================================

def ensure_dirs() -> None:
    STATE_DIR.mkdir(parents=True, exist_ok=True)
    SNAPSHOTS_DIR.mkdir(parents=True, exist_ok=True)
    COMPOSE_PREVIEWS_DIR.mkdir(parents=True, exist_ok=True)
    SCREENS_MIRROR_DIR.mkdir(parents=True, exist_ok=True)


def load_persisted_state() -> dict[str, Any]:
    ensure_dirs()
    if STATE_FILE.is_file():
        try:
            return json.loads(STATE_FILE.read_text(encoding="utf-8"))
        except Exception as exc:
            logger.warning("Failed reading %s: %s", STATE_FILE, exc)
    return {"annotations": {}, "comments": {}, "appliedFixes": []}


def save_persisted_state(data: dict[str, Any]) -> None:
    ensure_dirs()
    tmp = STATE_FILE.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, indent=2), encoding="utf-8")
    tmp.replace(STATE_FILE)


review_store: dict[str, Any] = load_persisted_state()


# ============================================================================
# Compose Preview Sidecar + Roborazzi Orchestrator
# ============================================================================

def discover_compose_preview_sidecar_url() -> str | None:
    android_home = os.environ.get("ANDROID_USER_HOME") or os.path.expanduser("~/.android")
    info_path = Path(android_home) / "cli" / "sidecars" / "compose-preview.json"
    if not info_path.is_file():
        return None
    try:
        info = json.loads(info_path.read_text(encoding="utf-8"))
        url = info.get("url")
        if not url:
            return None
        req = urllib.request.Request(f"{url}/api/status", method="GET")
        with urllib.request.urlopen(req, timeout=2.5) as resp:
            status = json.loads(resp.read().decode("utf-8"))
            if status.get("status") == "ok":
                return url
    except Exception:
        return None
    return None


def resolve_preview_png_path(fqn: str, roborazzi_fallback: str | None = None) -> Path | None:
    fqn_dir = COMPOSE_PREVIEWS_DIR / fqn
    if fqn_dir.is_dir():
        pngs = sorted(fqn_dir.glob("*.png"))
        if pngs:
            return pngs[0]
    if roborazzi_fallback:
        robo_path = ROBORAZZI_DIR / roborazzi_fallback
        if robo_path.is_file():
            return robo_path
    return None


def resolve_preview_bounds_path(fqn: str) -> Path | None:
    fqn_dir = COMPOSE_PREVIEWS_DIR / fqn
    if fqn_dir.is_dir():
        jsons = sorted(fqn_dir.glob("*.json"))
        if jsons:
            return jsons[0]
    return None


def mirror_static_screens() -> None:
    """Keeps static PNG filenames in docs/design-review/screens/ synced with latest Compose renders."""
    ensure_dirs()
    for step in JOURNEY_STEPS:
        cur = resolve_preview_png_path(step["currentFqn"], step.get("roborazziCurrent"))
        if cur and cur.is_file():
            shutil.copy2(cur, SCREENS_MIRROR_DIR / f"{step['id']}_current.png")
        prop_fqn = step.get("proposedFqn")
        if prop_fqn:
            prop = resolve_preview_png_path(prop_fqn, step.get("roborazziProposed"))
            if prop and prop.is_file():
                shutil.copy2(prop, SCREENS_MIRROR_DIR / f"{step['id']}_proposed.png")


def collect_preview_versions() -> dict[str, int]:
    versions: dict[str, int] = {}
    for step in JOURNEY_STEPS:
        for key, robo_key in (("currentFqn", "roborazziCurrent"), ("proposedFqn", "roborazziProposed")):
            fqn = step.get(key)
            if not fqn:
                continue
            p = resolve_preview_png_path(fqn, step.get(robo_key))
            versions[fqn] = p.stat().st_mtime_ns if (p and p.is_file()) else 0
    return versions


class ComposePreviewOrchestrator:
    def __init__(self) -> None:
        self._lock = asyncio.Lock()
        self.is_rendering = False
        self.last_render_ts: float | None = None
        self.last_error: str | None = None
        self.last_engine: str = "compose-preview-sidecar"

    def _sidecar_post_sync(self, url: str, path: str, payload: dict[str, Any]) -> dict[str, Any]:
        body = json.dumps(payload).encode("utf-8")
        req = urllib.request.Request(
            f"{url}{path}",
            data=body,
            headers={
                "Content-Type": "application/json",
                "X-Sidecar-Conversation": SIDECAR_CONVERSATION_ID,
            },
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=300) as resp:
            return json.loads(resp.read().decode("utf-8"))

    def _sidecar_get_sync(self, url: str, path: str) -> dict[str, Any]:
        req = urllib.request.Request(
            f"{url}{path}",
            headers={"X-Sidecar-Conversation": SIDECAR_CONVERSATION_ID},
            method="GET",
        )
        with urllib.request.urlopen(req, timeout=15) as resp:
            return json.loads(resp.read().decode("utf-8"))

    async def render_all(self, reason: str = "manual") -> dict[str, Any]:
        async with self._lock:
            self.is_rendering = True
            await event_bus.publish("render_status", {"status": "running", "reason": reason})
            try:
                sidecar_url = await asyncio.to_thread(discover_compose_preview_sidecar_url)
                if sidecar_url:
                    self.last_engine = "compose-preview-sidecar"
                    state = await asyncio.to_thread(self._sidecar_get_sync, sidecar_url, "/api/state")
                    session = state.get("session") or {}
                    same_session = (
                        session.get("project_dir") == str(REPO_ROOT)
                        and session.get("output_dir") == str(COMPOSE_PREVIEWS_DIR)
                        and session.get("fqns") == ALL_FQNS
                    )
                    if same_session:
                        job = await asyncio.to_thread(
                            self._sidecar_post_sync,
                            sidecar_url,
                            "/api/render",
                            {"wait": True},
                        )
                    else:
                        res = await asyncio.to_thread(
                            self._sidecar_post_sync,
                            sidecar_url,
                            "/api/session",
                            {
                                "project_dir": str(REPO_ROOT),
                                "reference": "gradle://.?:app@debug",
                                "output_dir": str(COMPOSE_PREVIEWS_DIR),
                                "fqns": ALL_FQNS,
                                "render": True,
                                "wait": True,
                            },
                        )
                        job = res.get("job") or res
                    status = job.get("status", "unknown")
                    err = job.get("error")
                    output_tail = (job.get("output") or [])[-20:]
                    if status != "completed":
                        self.last_error = err or "Compose Preview render failed"
                        await event_bus.publish(
                            "render_status",
                            {
                                "status": "failed",
                                "reason": reason,
                                "engine": self.last_engine,
                                "error": self.last_error,
                                "output": output_tail,
                            },
                        )
                        return {"ok": False, "engine": self.last_engine, "error": self.last_error, "output": output_tail}
                else:
                    self.last_engine = "roborazzi"
                    proc = await asyncio.create_subprocess_exec(
                        "./gradlew",
                        ":app:testDebugUnitTest",
                        "--tests",
                        "com.clipstudio.screenshots.JourneyComposePreviewRenderTest",
                        "-Proborazzi.test.record=true",
                        "--console=plain",
                        "--max-workers=2",
                        cwd=str(REPO_ROOT),
                        stdout=asyncio.subprocess.PIPE,
                        stderr=asyncio.subprocess.STDOUT,
                    )
                    stdout_bytes, _ = await proc.communicate()
                    lines = stdout_bytes.decode("utf-8", errors="replace").splitlines()[-25:]
                    if proc.returncode != 0:
                        self.last_error = f"Roborazzi exited with code {proc.returncode}"
                        await event_bus.publish(
                            "render_status",
                            {"status": "failed", "reason": reason, "engine": self.last_engine, "error": self.last_error, "output": lines},
                        )
                        return {"ok": False, "engine": self.last_engine, "error": self.last_error, "output": lines}

                await asyncio.to_thread(mirror_static_screens)
                versions = await asyncio.to_thread(collect_preview_versions)
                self.last_render_ts = time.time()
                self.last_error = None
                await event_bus.publish(
                    "render_status",
                    {"status": "completed", "reason": reason, "engine": self.last_engine, "versions": versions},
                )
                await event_bus.publish(
                    "preview_updated",
                    {"reason": reason, "engine": self.last_engine, "versions": versions},
                )
                return {"ok": True, "engine": self.last_engine, "versions": versions}
            finally:
                self.is_rendering = False


preview_orchestrator = ComposePreviewOrchestrator()


# ============================================================================
# Component Tree Hit-Testing (Resolves Compose Composable Under Arrow Tip)
# ============================================================================

def lookup_composable_at_percent(fqn: str, x_pct: float, y_pct: float) -> str | None:
    bounds_file = resolve_preview_bounds_path(fqn)
    if not bounds_file or not bounds_file.is_file():
        return None
    try:
        tree = json.loads(bounds_file.read_text(encoding="utf-8"))
        width = float(tree.get("width") or 0)
        height = float(tree.get("height") or 0)
        if width <= 0 or height <= 0:
            return None
        px = (x_pct / 100.0) * width
        py = (y_pct / 100.0) * height

        best: tuple[float, str] | None = None

        def walk(nodes: list[dict[str, Any]]) -> None:
            nonlocal best
            for node in nodes:
                b = node.get("bounds") or {}
                left, top, right, bottom = (
                    float(b.get("left", 0)),
                    float(b.get("top", 0)),
                    float(b.get("right", 0)),
                    float(b.get("bottom", 0)),
                )
                if left <= px <= right and top <= py <= bottom:
                    area = max(1.0, (right - left) * (bottom - top))
                    name = node.get("name") or "Composable"
                    src = node.get("sourceLocation") or {}
                    fname = src.get("fileName")
                    line = src.get("lineNumber")
                    sem = node.get("semantics") or {}
                    label_bits = [name]
                    if fname and line:
                        label_bits.append(f"{fname}:{line}")
                    if isinstance(sem, dict):
                        txt = sem.get("text") or sem.get("testTag") or sem.get("contentDescription")
                        if txt:
                            label_bits.append(f"semantics={txt}")
                    desc = " · ".join(str(x) for x in label_bits)
                    if fname or best is None or area <= best[0]:
                        best = (area, desc)
                children = node.get("children") or []
                if children:
                    walk(children)

        walk(tree.get("components") or [])
        return best[1] if best else None
    except Exception:
        return None


# ============================================================================
# Google Antigravity SDK Agent Engine
# ============================================================================

def detect_gcp_project() -> str | None:
    for env_key in ("GOOGLE_CLOUD_PROJECT", "GCP_PROJECT", "GCLOUD_PROJECT"):
        val = os.environ.get(env_key)
        if val:
            return val
    try:
        out = subprocess.check_output(
            ["gcloud", "config", "get-value", "project"],
            stderr=subprocess.DEVNULL,
            text=True,
            timeout=3,
        ).strip()
        if out and out != "(unset)":
            return out
    except Exception:
        pass
    return None


SYSTEM_INSTRUCTIONS = """You are the embedded Google Antigravity SDK UI & Runtime Engineer inside AiClipStudio's Live 2-Up Compose Preview Review Web App.

ARCHITECTURAL & SWARM AUDIT KNOWLEDGE (from `ux_storybook.html` v3/v4 and all 12 swarm docs `01_PROJECT.md`–`12_TEST_INFRA.md` vs live `HEAD`):
1. GLOBAL PERSONA CLONES vs PER-CLIP FLOW (`00_PREAMBLE.md` §2):
   - Voice Clone and Avatar Clone are global reusable persona presets configured ONCE in top-level `Clones` (`CreatorCloneStore`, `CreatorCloneProfile.DEFAULT_PROFILE_ID`).
   - Every new 4-beat Spark story should auto-apply the saved Voice & Avatar Clones (`Spark -> Voiced & Avatar-Synced Timeline -> Export`).
   - Per-clip `AvatarPreviewScreen` must NEVER show per-clip `Take Selfie` / `Pick Photo` or overwrite global `CreatorCloneStore` from `enrollments/avatar/$clipId` (`FP-28`).
2. ZERO DEAD CONTROLS (Constitutional Law 2):
   - Every UI toggle, tab, and button must drive real persisted backend/ViewModel state. For example, `StudioSettings.speechEngine` (`SYSTEM_TTS | MING_3_0 | QWEN3_TTS`) in `SettingsScreen` must be honored by `VoiceRecordViewModel.synthesizeTargetBeats()` in `VoiceRecordScreen.kt`.
3. ALREADY LANDED IN `HEAD` (Do not regress):
   - Room 3 `@Upsert` + `updateClipScriptPreservingMedia` preserving beat WAVs across edits (`P0-1`, `FP-24`); `MemoryBudgetOrchestrator` reentrant-safe phase transitions + co-resident Qwen3 + Ming startup preload (`P0-2`); single-vendor NPU dispatch isolation (`NpuDispatchDirectoryResolver.kt`); sequenced beat WAV `MediaPlayer` + `SpeedParameters` export + real PCM16 `waveformPeaks` (`FP-29`, `FP-30`); 25 fps `TalkingHeadFrameTrackRenderer` + `ExportMediaActions` Watch/Save/Share (`FP-27`, `FP-32`, `FP-33`).
4. STRICT UI CONSTITUTION (NON-NEGOTIABLE):
   - NEVER add `StatusPill`, `FilterChip`, `AssistChip`, `SuggestionChip`, `BeatRoleChip`, `ClipStatusBadge`, `ExpressiveSplitActionButton`, `HorizontalFloatingToolbar`, status pills, badge chips, tag chips, callout boxes, or numbered pins.
   - Communicate strictly through typography, icons, color/opacity contrast (`#0B0D0F` obsidian, `#C4F82A` chartreuse), `StudioUnderlineTabBar`, `ExpressivePrimaryButton`, `ExpressiveOutlinedPillButton`, `StudioHairlineCard`, and direct controls.
   - Use `Kyant0/AndroidLiquidGlass` (`backdrop:2.0.2` + `shapes:1.2.1`) only (never Haze 2), and DigitalOcean Spaces (`tensor.sfo3.digitaloceanspaces.com/aiclipstudio/`) only (never Google Drive).

EXECUTION WORKFLOW:
1. Stream concise, direct progress about what you are inspecting and editing.
2. Read target Kotlin file(s) in `/Users/mac/AiClipStudio` using `view_file` before editing with `edit_file`.
3. Update both the production screen/ViewModel AND its `@Preview` in `app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt` when visual defaults change.
4. Call `rerender_compose_previews` right after saving Kotlin edits so the Compose Preview sidecar rebuilds and hot-swaps the browser view live without page reload.
5. End with a crisp 2-3 sentence summary of the exact files and changes made.
"""


class AntigravityReviewEngine:
    def __init__(self) -> None:
        self._turn_lock = asyncio.Lock()
        self._agent_cm: Agent | None = None
        self._agent: Agent | None = None
        self.active_response: types.ChatResponse | None = None
        self.active_step_id: str | None = None
        self.auth_mode: str = "uninitialized"

    def _build_config(self) -> LocalAgentConfig | LiteRTAgentConfig:
        async def rerender_compose_previews(reason: str = "agent_edit") -> str:
            """Re-renders all Jetpack Compose @Preview views via the Android Compose Preview sidecar and live-pushes updated PNGs to the web app.

            Args:
                reason: Short description of the UI edit that was just saved.
            """
            res = await preview_orchestrator.render_all(reason=reason)
            if res.get("ok"):
                return f"Compose Previews re-rendered cleanly via {res.get('engine')} and pushed live to browser."
            out_lines = "\n".join(res.get("output") or [])
            return f"Compose Preview render FAILED: {res.get('error')}\n{out_lines}"

        app_data = str(STATE_DIR / "agy_brain")
        Path(app_data).mkdir(parents=True, exist_ok=True)

        litert_model = os.environ.get("AGY_LITERT_MODEL_PATH")
        if litert_model and Path(os.path.expanduser(litert_model)).is_file():
            self.auth_mode = f"LiteRT ({Path(litert_model).name})"
            return LiteRTAgentConfig(
                model_path=os.path.expanduser(litert_model),
                system_instructions=SYSTEM_INSTRUCTIONS,
                workspaces=[str(REPO_ROOT)],
                tools=[rerender_compose_previews],
                policies=[policy.allow_all()],
                app_data_dir=app_data,
            )

        api_key = os.environ.get("GEMINI_API_KEY") or os.environ.get("GOOGLE_API_KEY")
        if api_key:
            self.auth_mode = "Gemini API Key"
            return LocalAgentConfig(
                api_key=api_key,
                system_instructions=SYSTEM_INSTRUCTIONS,
                capabilities=types.CapabilitiesConfig(),
                workspaces=[str(REPO_ROOT)],
                tools=[rerender_compose_previews],
                policies=[policy.allow_all()],
                app_data_dir=app_data,
            )

        project = detect_gcp_project()
        location = os.environ.get("GOOGLE_CLOUD_LOCATION", "global")
        if project:
            self.auth_mode = f"Vertex ADC ({project} · {location})"
            return LocalAgentConfig(
                vertex=True,
                project=project,
                location=location,
                system_instructions=SYSTEM_INSTRUCTIONS,
                capabilities=types.CapabilitiesConfig(),
                workspaces=[str(REPO_ROOT)],
                tools=[rerender_compose_previews],
                policies=[policy.allow_all()],
                app_data_dir=app_data,
            )

        self.auth_mode = "Missing GEMINI_API_KEY / ADC"
        return LocalAgentConfig(
            system_instructions=SYSTEM_INSTRUCTIONS,
            capabilities=types.CapabilitiesConfig(),
            workspaces=[str(REPO_ROOT)],
            tools=[rerender_compose_previews],
            policies=[policy.allow_all()],
            app_data_dir=app_data,
        )

    async def ensure_agent(self) -> Agent:
        if self._agent is not None:
            return self._agent
        cfg = self._build_config()
        cm = Agent(config=cfg)
        self._agent = await cm.__aenter__()
        self._agent_cm = cm
        logger.info("Google Antigravity SDK Agent initialized (%s)", self.auth_mode)
        return self._agent

    async def shutdown(self) -> None:
        if self._agent_cm is not None:
            with contextlib.suppress(Exception):
                await self._agent_cm.__aexit__(None, None, None)
            self._agent_cm = None
            self._agent = None

    async def cancel_active_turn(self) -> bool:
        resp = self.active_response
        if resp is not None:
            await resp.cancel()
            return True
        return False

    async def run_comment_turn(
        self,
        *,
        step: dict[str, Any],
        comment_record: dict[str, Any],
        snapshot_path: Path | None,
    ) -> None:
        step_id = step["id"]
        comment_id = comment_record["id"]

        async with self._turn_lock:
            self.active_step_id = step_id
            kt_mtime_before = latest_kotlin_mtime_ns()
            await event_bus.publish(
                "agent_event",
                {
                    "kind": "turn_start",
                    "stepId": step_id,
                    "commentId": comment_id,
                    "authMode": self.auth_mode,
                },
            )

            try:
                agent = await self.ensure_agent()
            except Exception as exc:
                err_msg = (
                    f"Antigravity SDK initialization failed ({exc}). "
                    "Set GEMINI_API_KEY (https://aistudio.google.com/app/api-keys) or run `gcloud auth application-default login`."
                )
                self._finalize_comment(step_id, comment_id, status="error", error=err_msg)
                await event_bus.publish(
                    "agent_event",
                    {"kind": "turn_error", "stepId": step_id, "commentId": comment_id, "error": err_msg},
                )
                self.active_step_id = None
                return

            prompt_lines = [
                f"Screen: Step {step['step']} — {step['title']} (`{step_id}`)",
                f"Target view variant: {comment_record.get('side', 'current')}",
                f"Primary screen Kotlin file: `{step['sourceFile']}`",
                f"Compose @Preview Kotlin file: `{step['previewFile']}` (FQN `{step['currentFqn']}`)",
            ]
            annotations = comment_record.get("annotations") or []
            if annotations:
                prompt_lines.append("\nUser on-screen annotations (arrows & text overlays drawn on this rendered Compose view):")
                target_fqn = (
                    step["proposedFqn"]
                    if comment_record.get("side") == "proposed" and step.get("proposedFqn")
                    else step["currentFqn"]
                )
                for idx, ann in enumerate(annotations, start=1):
                    if ann.get("kind") == "arrow":
                        hit = lookup_composable_at_percent(target_fqn, float(ann.get("x2", 50)), float(ann.get("y2", 50)))
                        hit_note = f" -> points at `{hit}`" if hit else ""
                        label_note = f' labeled "{ann["text"]}"' if ann.get("text") else ""
                        prompt_lines.append(
                            f"  {idx}. Arrow from ({ann.get('x1'):.1f}%, {ann.get('y1'):.1f}%) "
                            f"to ({ann.get('x2'):.1f}%, {ann.get('y2'):.1f}%){label_note}{hit_note}"
                        )
                    elif ann.get("kind") == "text":
                        hit = lookup_composable_at_percent(target_fqn, float(ann.get("x", 50)), float(ann.get("y", 50)))
                        hit_note = f" (over `{hit}`)" if hit else ""
                        prompt_lines.append(
                            f'  {idx}. Text overlay at ({ann.get("x"):.1f}%, {ann.get("y"):.1f}%): "{ann.get("text", "")}"{hit_note}'
                        )

            prompt_lines.append(f"\nUser instruction / comment:\n{comment_record['text']}")

            prompt_content: Any
            if snapshot_path and snapshot_path.is_file():
                prompt_content = ["\n".join(prompt_lines), Image.from_file(str(snapshot_path))]
            else:
                prompt_content = "\n".join(prompt_lines)

            thoughts_buf: list[str] = []
            text_buf: list[str] = []
            tool_events: list[dict[str, Any]] = []
            rerender_called = False

            try:
                response = await agent.chat(prompt_content)
                self.active_response = response
                async for chunk in response.chunks:
                    if isinstance(chunk, types.Thought):
                        thoughts_buf.append(chunk.text)
                        await event_bus.publish(
                            "agent_event",
                            {
                                "kind": "thought",
                                "stepId": step_id,
                                "commentId": comment_id,
                                "delta": chunk.text,
                            },
                        )
                    elif isinstance(chunk, types.ToolCall):
                        t_name = str(chunk.name.value if hasattr(chunk.name, "value") else chunk.name)
                        if t_name == "rerender_compose_previews":
                            rerender_called = True
                        compact_args = _summarize_tool_args(chunk.args or {})
                        ev = {"id": chunk.id or uuid.uuid4().hex[:8], "tool": t_name, "args": compact_args, "status": "running"}
                        tool_events.append(ev)
                        await event_bus.publish(
                            "agent_event",
                            {
                                "kind": "tool_call",
                                "stepId": step_id,
                                "commentId": comment_id,
                                "toolId": ev["id"],
                                "tool": t_name,
                                "args": compact_args,
                            },
                        )
                    elif isinstance(chunk, types.ToolResult):
                        t_name = str(chunk.name.value if hasattr(chunk.name, "value") else chunk.name)
                        summary = _summarize_tool_result(chunk.error if chunk.error else chunk.result)
                        for ev in reversed(tool_events):
                            if ev["tool"] == t_name and ev["status"] == "running":
                                ev["status"] = "error" if chunk.error else "done"
                                ev["result"] = summary
                                break
                        await event_bus.publish(
                            "agent_event",
                            {
                                "kind": "tool_result",
                                "stepId": step_id,
                                "commentId": comment_id,
                                "tool": t_name,
                                "isError": bool(chunk.error),
                                "summary": summary,
                            },
                        )
                    elif isinstance(chunk, types.Text):
                        text_buf.append(chunk.text)
                        await event_bus.publish(
                            "agent_event",
                            {
                                "kind": "text",
                                "stepId": step_id,
                                "commentId": comment_id,
                                "delta": chunk.text,
                            },
                        )

                # If Kotlin files changed during the turn and the agent didn't already run rerender_compose_previews, render now!
                kt_mtime_after = latest_kotlin_mtime_ns()
                if kt_mtime_after > kt_mtime_before and not rerender_called:
                    await event_bus.publish(
                        "agent_event",
                        {
                            "kind": "tool_call",
                            "stepId": step_id,
                            "commentId": comment_id,
                            "toolId": "auto_rerender",
                            "tool": "rerender_compose_previews",
                            "args": "Kotlin source updated — refreshing live Compose Previews",
                        },
                    )
                    render_res = await preview_orchestrator.render_all(reason=f"agent_turn:{step_id}")
                    await event_bus.publish(
                        "agent_event",
                        {
                            "kind": "tool_result",
                            "stepId": step_id,
                            "commentId": comment_id,
                            "tool": "rerender_compose_previews",
                            "isError": not render_res.get("ok"),
                            "summary": (
                                f"Live Compose Previews refreshed via {render_res.get('engine')}"
                                if render_res.get("ok")
                                else str(render_res.get("error"))
                            ),
                        },
                    )

                usage_dict = None
                if response.usage_metadata is not None:
                    u = response.usage_metadata
                    usage_dict = {
                        "promptTokens": getattr(u, "prompt_token_count", 0),
                        "outputTokens": getattr(u, "candidates_token_count", 0),
                        "thoughtTokens": getattr(u, "thoughts_token_count", 0),
                        "totalTokens": getattr(u, "total_token_count", 0),
                    }

                reply_text = "".join(text_buf).strip()
                thoughts_text = "".join(thoughts_buf).strip()
                self._finalize_comment(
                    step_id,
                    comment_id,
                    status="completed",
                    thoughts=thoughts_text,
                    tools=tool_events,
                    reply=reply_text,
                    usage=usage_dict,
                )
                await event_bus.publish(
                    "agent_event",
                    {
                        "kind": "turn_done",
                        "stepId": step_id,
                        "commentId": comment_id,
                        "reply": reply_text,
                        "thoughts": thoughts_text,
                        "tools": tool_events,
                        "usage": usage_dict,
                    },
                )
            except asyncio.CancelledError:
                self._finalize_comment(
                    step_id,
                    comment_id,
                    status="cancelled",
                    thoughts="".join(thoughts_buf).strip(),
                    tools=tool_events,
                    reply="".join(text_buf).strip(),
                    error="Cancelled by user",
                )
                await event_bus.publish(
                    "agent_event",
                    {"kind": "turn_error", "stepId": step_id, "commentId": comment_id, "error": "Cancelled by user"},
                )
            except Exception as exc:
                logger.exception("Antigravity turn error")
                err_str = f"{type(exc).__name__}: {exc}"
                self._finalize_comment(
                    step_id,
                    comment_id,
                    status="error",
                    thoughts="".join(thoughts_buf).strip(),
                    tools=tool_events,
                    reply="".join(text_buf).strip(),
                    error=err_str,
                )
                await event_bus.publish(
                    "agent_event",
                    {"kind": "turn_error", "stepId": step_id, "commentId": comment_id, "error": err_str},
                )
            finally:
                self.active_response = None
                self.active_step_id = None

    def _finalize_comment(
        self,
        step_id: str,
        comment_id: str,
        *,
        status: str,
        thoughts: str = "",
        tools: list[dict[str, Any]] | None = None,
        reply: str = "",
        error: str | None = None,
        usage: dict[str, Any] | None = None,
    ) -> None:
        comments_for_step = review_store.setdefault("comments", {}).setdefault(step_id, [])
        for item in comments_for_step:
            if item.get("id") == comment_id:
                item["agentStatus"] = status
                item["agentThoughts"] = thoughts
                item["agentTools"] = tools or []
                item["agentReply"] = reply
                item["agentError"] = error
                item["agentUsage"] = usage
                item["completedAt"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
                break
        save_persisted_state(review_store)


def _summarize_tool_args(args: dict[str, Any]) -> str:
    parts: list[str] = []
    for k, v in args.items():
        if k in ("Target", "Replacement", "Content") and isinstance(v, str) and len(v) > 90:
            parts.append(f"{k}=<{len(v)} chars>")
        else:
            s = str(v)
            if len(s) > 110:
                s = s[:107] + "..."
            parts.append(f"{k}={s}")
    return ", ".join(parts)


def _summarize_tool_result(res: Any) -> str:
    if res is None:
        return "ok"
    s = str(res).strip().replace("\n", " ")
    return s[:220] + ("..." if len(s) > 220 else "")


def latest_kotlin_mtime_ns() -> int:
    latest = 0
    for sub in ("app/src/main", "feature", "core/designsystem/src/main"):
        base = REPO_ROOT / sub
        if not base.exists():
            continue
        for kt in base.rglob("*.kt"):
            if "/build/" in str(kt):
                continue
            with contextlib.suppress(OSError):
                m = kt.stat().st_mtime_ns
                if m > latest:
                    latest = m
    return latest


agy_engine = AntigravityReviewEngine()
# Pre-compute auth mode string without blocking startup
agy_engine._build_config()


# ============================================================================
# Background File Watcher for Live Hot-Reload Without Page Refresh
# ============================================================================

async def background_live_watcher() -> None:
    last_kt_mtime = latest_kotlin_mtime_ns()
    last_png_versions = collect_preview_versions()
    pending_kt_change_since: float | None = None

    while True:
        await asyncio.sleep(1.2)
        try:
            # 1. Immediate PNG change broadcast (e.g. external compose-preview sidecar render finished)
            cur_versions = await asyncio.to_thread(collect_preview_versions)
            if cur_versions != last_png_versions:
                last_png_versions = cur_versions
                await asyncio.to_thread(mirror_static_screens)
                await event_bus.publish(
                    "preview_updated",
                    {"reason": "compose_preview_file_change", "versions": cur_versions},
                )

            # 2. Automatic Kotlin source edit watcher -> triggers live Compose Preview re-render
            cur_kt_mtime = await asyncio.to_thread(latest_kotlin_mtime_ns)
            if cur_kt_mtime > last_kt_mtime:
                last_kt_mtime = cur_kt_mtime
                pending_kt_change_since = time.time()

            if (
                pending_kt_change_since is not None
                and (time.time() - pending_kt_change_since) >= 1.2
                and not preview_orchestrator.is_rendering
                and agy_engine.active_step_id is None
            ):
                pending_kt_change_since = None
                res = await preview_orchestrator.render_all(reason="kotlin_file_watch")
                if res.get("ok"):
                    last_png_versions = res.get("versions") or last_png_versions
        except asyncio.CancelledError:
            break
        except Exception as exc:
            logger.warning("Watcher loop warning: %s", exc)


# ============================================================================
# FastAPI Routes
# ============================================================================

app = FastAPI(title="AiClipStudio Compose Preview Journey & Antigravity Review")
_watcher_task: asyncio.Task[None] | None = None


@app.on_event("startup")
async def _on_startup() -> None:
    global _watcher_task
    ensure_dirs()
    await asyncio.to_thread(mirror_static_screens)
    _watcher_task = asyncio.create_task(background_live_watcher())


@app.on_event("shutdown")
async def _on_shutdown() -> None:
    if _watcher_task is not None:
        _watcher_task.cancel()
    await agy_engine.shutdown()


class AnnotationSetPayload(BaseModel):
    stepId: str
    side: str = "current"
    items: list[dict[str, Any]] = Field(default_factory=list)


class CommentSubmitPayload(BaseModel):
    text: str
    side: str = "current"
    annotations: list[dict[str, Any]] = Field(default_factory=list)
    annotatedImageDataUrl: str | None = None
    runAntigravity: bool = True
    suggestedFixId: str | None = None


@app.get("/")
async def serve_index() -> FileResponse:
    return FileResponse(REVIEW_DIR / "index.html", media_type="text/html; charset=utf-8")


@app.get("/screens/{filename}")
async def serve_static_screen(filename: str) -> FileResponse:
    target = SCREENS_MIRROR_DIR / filename
    if not target.is_file():
        raise HTTPException(status_code=404, detail="Screen image not found")
    return FileResponse(target, media_type="image/png", headers={"Cache-Control": "no-cache"})


@app.get("/api/preview-image/{fqn}")
async def serve_preview_image(fqn: str) -> FileResponse:
    robo_fallback = None
    for s in JOURNEY_STEPS:
        if s["currentFqn"] == fqn:
            robo_fallback = s.get("roborazziCurrent")
            break
        if s.get("proposedFqn") == fqn:
            robo_fallback = s.get("roborazziProposed")
            break
    path = resolve_preview_png_path(fqn, robo_fallback)
    if not path or not path.is_file():
        raise HTTPException(status_code=404, detail=f"Preview PNG not rendered yet for {fqn}")
    return FileResponse(path, media_type="image/png", headers={"Cache-Control": "no-store"})


@app.get("/api/bounds/{fqn}")
async def serve_preview_bounds(fqn: str) -> JSONResponse:
    path = resolve_preview_bounds_path(fqn)
    if not path or not path.is_file():
        return JSONResponse({"fqn": fqn, "components": []})
    data = json.loads(path.read_text(encoding="utf-8"))
    return JSONResponse(data)


@app.get("/api/journey")
async def get_journey_state() -> JSONResponse:
    sidecar_url = await asyncio.to_thread(discover_compose_preview_sidecar_url)
    versions = await asyncio.to_thread(collect_preview_versions)
    return JSONResponse(
        {
            "liveServer": True,
            "sidecarConnected": bool(sidecar_url),
            "sidecarUrl": sidecar_url,
            "antigravityAuth": agy_engine.auth_mode,
            "activeStepId": agy_engine.active_step_id,
            "isRendering": preview_orchestrator.is_rendering,
            "versions": versions,
            "steps": JOURNEY_STEPS,
            "annotations": review_store.get("annotations", {}),
            "comments": review_store.get("comments", {}),
            "appliedFixes": review_store.get("appliedFixes", []),
        }
    )


@app.put("/api/annotations")
async def save_annotations(payload: AnnotationSetPayload) -> JSONResponse:
    key = f"{payload.stepId}:{payload.side}"
    review_store.setdefault("annotations", {})[key] = payload.items
    save_persisted_state(review_store)
    await event_bus.publish(
        "annotations_updated",
        {"stepId": payload.stepId, "side": payload.side, "items": payload.items},
    )
    return JSONResponse({"ok": True, "key": key, "count": len(payload.items)})


@app.delete("/api/annotations")
async def clear_all_review_data() -> JSONResponse:
    review_store["annotations"] = {}
    review_store["comments"] = {}
    save_persisted_state(review_store)
    await event_bus.publish("state_cleared", {})
    return JSONResponse({"ok": True})


@app.post("/api/screens/{step_id}/comments")
async def post_comment_and_run_antigravity(step_id: str, payload: CommentSubmitPayload) -> JSONResponse:
    step = next((s for s in JOURNEY_STEPS if s["id"] == step_id), None)
    if step is None:
        raise HTTPException(status_code=404, detail=f"Unknown journey step {step_id}")
    text = payload.text.strip()
    if not text:
        raise HTTPException(status_code=400, detail="Comment text cannot be empty")

    comment_id = f"c_{uuid.uuid4().hex[:10]}"
    snapshot_path: Path | None = None
    if payload.annotatedImageDataUrl and payload.annotatedImageDataUrl.startswith("data:image/png;base64,"):
        raw_b64 = payload.annotatedImageDataUrl.split(",", 1)[1]
        snapshot_path = SNAPSHOTS_DIR / f"{comment_id}.png"
        snapshot_path.write_bytes(base64.b64decode(raw_b64))

    record: dict[str, Any] = {
        "id": comment_id,
        "stepId": step_id,
        "side": payload.side,
        "text": text,
        "annotations": payload.annotations,
        "suggestedFixId": payload.suggestedFixId,
        "hasSnapshot": snapshot_path is not None,
        "createdAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "agentStatus": "queued" if payload.runAntigravity else "note_only",
        "agentThoughts": "",
        "agentTools": [],
        "agentReply": "",
        "agentError": None,
    }
    review_store.setdefault("comments", {}).setdefault(step_id, []).append(record)
    if payload.suggestedFixId and payload.suggestedFixId not in review_store.setdefault("appliedFixes", []):
        review_store["appliedFixes"].append(payload.suggestedFixId)
    save_persisted_state(review_store)

    if payload.runAntigravity:
        asyncio.create_task(
            agy_engine.run_comment_turn(
                step=step,
                comment_record=record,
                snapshot_path=snapshot_path,
            )
        )

    return JSONResponse({"ok": True, "comment": record})


@app.delete("/api/screens/{step_id}/comments/{comment_id}")
async def delete_comment(step_id: str, comment_id: str) -> JSONResponse:
    items = review_store.setdefault("comments", {}).get(step_id, [])
    review_store["comments"][step_id] = [c for c in items if c.get("id") != comment_id]
    save_persisted_state(review_store)
    return JSONResponse({"ok": True})


@app.post("/api/render")
async def trigger_manual_render() -> JSONResponse:
    res = await preview_orchestrator.render_all(reason="manual_button")
    return JSONResponse(res)


@app.post("/api/agent/cancel")
async def cancel_agent_turn() -> JSONResponse:
    cancelled = await agy_engine.cancel_active_turn()
    return JSONResponse({"ok": True, "cancelled": cancelled})


@app.get("/api/events")
async def sse_events(request: Request) -> StreamingResponse:
    q = event_bus.subscribe()

    async def stream() -> AsyncIterator[str]:
        try:
            versions = await asyncio.to_thread(collect_preview_versions)
            hello = json.dumps(
                {
                    "type": "connected",
                    "antigravityAuth": agy_engine.auth_mode,
                    "isRendering": preview_orchestrator.is_rendering,
                    "activeStepId": agy_engine.active_step_id,
                    "versions": versions,
                }
            )
            yield f"data: {hello}\n\n"
            while True:
                if await request.is_disconnected():
                    break
                try:
                    msg = await asyncio.wait_for(q.get(), timeout=15.0)
                    yield f"data: {json.dumps(msg)}\n\n"
                except asyncio.TimeoutError:
                    yield ": keepalive\n\n"
        finally:
            event_bus.unsubscribe(q)

    return StreamingResponse(
        stream(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
        },
    )


if __name__ == "__main__":
    import uvicorn

    port = int(os.environ.get("PORT", "8787"))
    uvicorn.run(app, host="127.0.0.1", port=port, log_level="info")
