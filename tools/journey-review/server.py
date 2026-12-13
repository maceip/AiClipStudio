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

import argparse
import asyncio
import base64
import collections
import contextlib
import json
import logging
import os
import re
import shutil
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any, AsyncIterator

import websockets
from fastapi import FastAPI, HTTPException, Request, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse, Response, StreamingResponse
from pydantic import BaseModel, Field

from google.antigravity import Agent, Image, LiteRTAgentConfig, LocalAgentConfig, types
from google.antigravity.hooks import policy

logging.basicConfig(
    level=logging.INFO,
    stream=sys.stderr,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
)
logger = logging.getLogger("journey_review")

REPO_ROOT = Path(__file__).resolve().parents[2]
REVIEW_DIR = REPO_ROOT / "docs" / "design-review"
COMPOSE_PREVIEWS_DIR = REVIEW_DIR / "compose-previews"
ROBORAZZI_DIR = REVIEW_DIR / "roborazzi"
SCREENS_MIRROR_DIR = REVIEW_DIR / "screens"
STATE_DIR = REPO_ROOT / "tools" / "journey-review" / "state"
SNAPSHOTS_DIR = STATE_DIR / "snapshots"
STATE_FILE = STATE_DIR / "review_state.json"
VENDOR_DIR = REVIEW_DIR / "vendor"
PLUGIN_RUNTIME_FILE = Path(
    os.path.expanduser("~/.gemini/config/plugins/human-review-panel/runtime.json")
)
SERVER_LISTEN_PORT: int = int(
    os.environ.get("ANTIGRAVITY_SIDECAR_WEB_PORT") or os.environ.get("PORT") or "8787"
)
IS_SIDECAR_MODE: bool = bool(os.environ.get("ANTIGRAVITY_SIDECAR_WEB_PORT"))

SIDECAR_CONVERSATION_ID = os.environ.get(
    "AGY_CONVERSATION_ID",
    "954f52d3-7b8d-4232-838b-5df082f8c1f9",
)
BRAIN_ROOT_DIR = Path(
    os.environ.get("AGY_BRAIN_ROOT", os.path.expanduser("~/.gemini/antigravity/brain"))
)
ACTIVE_PROJECT_DIR: Path = Path(
    os.environ.get("ANDROID_PROJECT_DIR", str(REPO_ROOT))
).expanduser().resolve()
ACTIVE_GRADLE_REFERENCE: str = "gradle://.?:app@debug"

JOURNEY_STEPS: list[dict[str, Any]] = [{'id': '01_first_load',
  'step': 1,
  'shortTitle': 'First Load',
  'title': 'First Load — Unified Home & Story Prompt',
  'narrative': 'Creator opens Clip Studio on first load, types their story sentence into the top prompt card, and '
               'taps Generate.',
  'sourceFile': 'feature/library/src/main/kotlin/com/clipstudio/feature/library/LibraryScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey01FirstLoadHomePreview',
  'roborazziCurrent': '01_first_load_home.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed01FirstLoadHomePreview',
  'roborazziProposed': '01_first_load_home_proposed.png',
  'verifiedInHead': 'Legacy fake starter clips purged on boot (StudioRepositories.kt:53, FP-02); co-resident Qwen3 '
                    '+ Ming preload at startup (ClipStudioApplication.kt:62); Kyant0 Liquid Glass 3-tab dock.',
  'unfinishedGaps': ['Tapping Spark on the floating dock calls switchTopLevel -> backStack.clear() '
                     '(ClipStudioAppShell.kt:249), wiping an active Spark draft (FP-23).',
                     'showPersonaAndWatchActions defaults to false in LibraryScreen.kt:110, hiding global Voice & '
                     'Avatar readiness and direct Watch / Share on rendered cards.',
                     'ClipStudioAppShell.kt:384 does not yet provide LocalStudioBottomBarClearance '
                     '(LiquidGlassTokens.kt:17) or Modifier.studioBackdropSource.'],
  'changes': ['Surfaces inline readiness note under Generate confirming saved global Voice & Avatar Clones '
              'auto-apply to new stories.',
              'Adds direct inline Watch and Share actions on completed clips so creators play or share finished '
              'MP4s right from Home.',
              'Preserves Unified Home layout (Spark prompt top + Search & Past Clips below) with top-right ⚙ gear '
              'and detached 3-tab Liquid Glass dock.'],
  'suggestedFix': {'id': 'fix_home_persona_watch',
                   'title': 'Promote global persona auto-apply note, direct Watch/Share, & non-destructive Spark '
                            'dock switching',
                   'summary': 'Enables persona readiness + Watch/Share on Home cards and prevents the Spark dock '
                              'tab from clearing an active Spark draft (FP-23).',
                   'prompt': '1) In '
                             'feature/library/src/main/kotlin/com/clipstudio/feature/library/LibraryScreen.kt, set '
                             '`showPersonaAndWatchActions: Boolean = true` by default on `LibraryScreenContent` '
                             'and add `.imePadding()`. 2) In '
                             'app/src/main/java/com/clipstudio/navigation/ClipStudioAppShell.kt, preserve an '
                             'active `StudioNavKey.Spark` entry when tapping the Spark dock tab (FP-23). 3) In '
                             'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt, update '
                             '`Journey01FirstLoadHomePreview` to pass `showPersonaAndWatchActions = true`.'}},
 {'id': '02_four_beats',
  'step': 2,
  'shortTitle': '4 Beats',
  'title': 'Spark Story — Expand Into 4 Auto-Persona Beats',
  'narrative': 'On-device Qwen3 expands the typed sentence into 4 structured beats with inline tone rewrites and '
               'automatic global Voice & Avatar assignment.',
  'sourceFile': 'feature/spark/src/main/kotlin/com/clipstudio/feature/spark/SparkScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey02SparkFourBeatsPreview',
  'roborazziCurrent': '02_spark_four_beats.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed02SparkUnifiedContinuePreview',
  'roborazziProposed': '02_spark_four_beats_proposed.png',
  'verifiedInHead': 'Fake STRUCTURED_FALLBACK script generator deleted (LiteRtLlmEngine.kt:315, FP-20/21); Room '
                    '@Upsert + updateClipScriptPreservingMedia preserves beat WAVs across script edits '
                    '(StudioRepositories.kt:86, P0-1/FP-24).',
  'unfinishedGaps': ['Core Persona Gap (00_PREAMBLE.md §2): Generating 4 beats in SparkScreen.kt:371 leaves all 4 '
                     'beats unvoiced (voiceoverPath = null) instead of auto-synthesizing when global '
                     'CreatorCloneProfile.hasVoiceClone is already saved.',
                     'unifiedContinueFooter defaults to false in SparkScreen.kt:145, showing split competing '
                     'footer buttons instead of one primary Continue with My Voice & Avatar flow.'],
  'changes': ['Replaces split competing Voice / Avatar / Open Timeline footer buttons with a single primary '
              'Continue with My Voice & Avatar CTA.',
              'Auto-applies saved global Voice & Avatar Clones across all 4 beats so returning creators flow '
              'straight from 4-beat script to voiced timeline.',
              'Keeps clean ordinal 1–4 beat cards with voiceover script + inline Punchier / Shorter / Add Fact '
              'rewrites and zero chips or lower-third inputs.'],
  'suggestedFix': {'id': 'fix_spark_unified_cta',
                   'title': 'Auto-apply global Voice & Avatar Clones on Spark save + promote unified Continue CTA',
                   'summary': 'Enables unifiedContinueFooter by default and auto-triggers 4-beat synthesis when '
                              'global Voice Clone is already enrolled.',
                   'prompt': '1) In feature/spark/src/main/kotlin/com/clipstudio/feature/spark/SparkScreen.kt, set '
                             '`unifiedContinueFooter: Boolean = true` by default on `SparkScreenContent` and add '
                             '`.imePadding()`. 2) When `CreatorCloneProfile.hasVoiceClone` is true, route primary '
                             'Continue into automatic 4-beat voice synthesis + global avatar attachment so the '
                             'creator lands in a voiced timeline without manual setup detours. 3) Update '
                             '`Journey02SparkFourBeatsPreview` in `StudioJourneyPreviews.kt` to pass '
                             '`unifiedContinueFooter = true`.'}},
 {'id': '03_clone_voice',
  'step': 3,
  'shortTitle': 'Clone Voice',
  'title': 'Clones (One-Time Persona) — Record & Save Creator Voice',
  'narrative': 'Configured once in top-level Clones: creator records a 7.8-second calibration take and saves their '
               'reusable Ming-3.0 speaker embedding.',
  'sourceFile': 'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/CloneStudioScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey03CloneVoicePreview',
  'roborazziCurrent': '03_clone_voice.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed03CloneVoiceNextStepPreview',
  'roborazziProposed': '03_clone_voice_proposed.png',
  'verifiedInHead': 'Real Ming voice encoders (enc_ref_wfp16.tflite + spk_wav44k_fp32.tflite) write atomic '
                    'ming_voice.bin + ming_voice.txt (LiteRtAudioGenHarness.kt:290, P0-5); 3s stopRecordingAsync '
                    'finalization barrier (VoiceAndTtsEngines.kt:311, P0-6).',
  'unfinishedGaps': ['Pushing StudioNavKey.CloneStudio mid-flow from Voice Booth or Editor leaves the 3-tab dock '
                     'visible without a Back arrow (ClipStudioAppShell.kt:335, CloneStudioScreen has no onBack).',
                     'showNextStepActions defaults to false in CloneStudioScreen.kt:1052, hiding Next: Create '
                     'Avatar after saving voice calibration.',
                     'Missing BackHandler when voiceRecorder.isRecording is active (P1-10).'],
  'changes': ['Surfaces a direct Next: Create Avatar forward action immediately after saving the voice clone '
              'instead of stranding the user at the bottom.',
              'Keeps inline editable voice clone title, large circular round Mic Record button, and compact Save '
              'Voice active only after capture.',
              'Speech Engine selection stays relocated in Settings (⚙).'],
  'suggestedFix': {'id': 'fix_voice_next_avatar',
                   'title': 'Promote Next: Create Avatar action + mid-flow Back navigation & recording BackHandler',
                   'summary': 'Enables showNextStepActions by default, adds optional mid-flow onBack arrow when '
                              'pushed onto a clip stack, and guards active mic recording.',
                   'prompt': '1) In '
                             'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/CloneStudioScreen.kt, '
                             'set `showNextStepActions: Boolean = true` by default on `CloneStudioScreenContent`, '
                             'add optional `onBack: (() -> Unit)? = null` for mid-flow pushes, and add '
                             '`BackHandler(enabled = uiState.recorderState.isRecording)`. 2) In '
                             'ClipStudioAppShell.kt, hide the 3-tab dock and pass `onBack = { '
                             'navController.popBack() }` when `CloneStudio` is pushed above a clip route. 3) '
                             'Update `Journey03CloneVoicePreview` in `StudioJourneyPreviews.kt` to pass '
                             '`showNextStepActions = true`.'}},
 {'id': '04_create_avatar',
  'step': 4,
  'shortTitle': 'Create Avatar',
  'title': 'Clones (One-Time Persona) — Capture & Enroll Talking Avatar',
  'narrative': 'Configured once in top-level Clones: creator captures or picks a portrait photo, locks a 256×256 '
               'face crop, and enrolls their global Ditto TalkingHead persona.',
  'sourceFile': 'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/CloneStudioScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey04CreateAvatarPreview',
  'roborazziCurrent': '04_create_avatar.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed04CloneAvatarSingleCtaPreview',
  'roborazziProposed': '04_create_avatar_proposed.png',
  'verifiedInHead': 'All 6 Ditto TalkingHead LiteRT subgraphs hosted on DigitalOcean Spaces '
                    '(ModelHarnessRegistry.kt:506); progressive 25 fps preview caching via render.meta '
                    '(CloneStudioScreen.kt:754); single-vendor NPU dispatch isolation '
                    '(NpuDispatchDirectoryResolver.kt).',
  'unfinishedGaps': ['showNextStepActions defaults to false in CloneStudioScreen.kt:1052, stacking two competing '
                     'primary buttons instead of a single Use Voice & Avatar in Clip CTA.',
                     'Missing BackHandler(enabled = uiState.isCameraActive) to unbind CameraX cleanly on system '
                     'Back (P1-10).'],
  'changes': ['Eliminates competing dual bright-lime primary buttons by hiding Save Avatar Clone once enrolled and '
              'demoting Preview Talking to outlined secondary.',
              'Adds a single unmistakable primary CTA: Use Voice & Avatar in Clip.',
              'Zero GPU/NPU/CPU hardware toggles and zero status pills.'],
  'suggestedFix': {'id': 'fix_avatar_single_cta',
                   'title': 'Promote single Use Voice & Avatar in Clip CTA + CameraX BackHandler',
                   'summary': 'Hides redundant Save Avatar Clone once enrolled, demotes Preview Talking to '
                              'secondary, and adds CameraX BackHandler cleanup.',
                   'prompt': '1) In '
                             'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/CloneStudioScreen.kt, '
                             'set `showNextStepActions: Boolean = true` by default on `CloneStudioScreenContent` '
                             'and add `BackHandler(enabled = uiState.isCameraActive)` to close CameraX cleanly. 2) '
                             'Update `Journey04CreateAvatarPreview` in `StudioJourneyPreviews.kt` to pass '
                             '`showNextStepActions = true`.'}},
 {'id': '05_speak_beats',
  'step': 5,
  'shortTitle': 'Speak Beats',
  'title': 'Voice Booth — Per-Beat Speech Engine & Mic Retakes',
  'narrative': "Synthesizes all 4 beats using the creator's selected Speech Engine & voice clone (or live mic "
               'retake) while preserving every beat WAV path.',
  'sourceFile': 'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/VoiceBoothContent.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey05VoiceBoothSpokenPreview',
  'roborazziCurrent': '05_voice_booth_spoken.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed05VoiceBoothAvatarStepPreview',
  'roborazziProposed': '05_voice_booth_spoken_proposed.png',
  'verifiedInHead': 'Editing a single beat clears stale voiceoverPath ONLY on that modified beat '
                    '(VoiceBoothContent.kt:233, StudioRepositories.kt:189, BeatEditingUiFlowTest.kt); '
                    'OnDeviceTtsEngine 5s/30s timeouts (P0-6).',
  'unfinishedGaps': ['Dead-Control Bug (Law 2): VoiceRecordViewModel.synthesizeTargetBeats() '
                     '(VoiceRecordScreen.kt:409-505) completely ignores Settings.speechEngine, hardcodes '
                     'BUNDLE_MING_TTS, and aborts unless ming_voice.bin exists — making System TTS & Qwen3 TTS '
                     'dead controls!',
                     'Production VoiceBoothContent (showAvatarStepAction = false) hides per-beat manual Mic '
                     'recording (VoiceRecordScreen.kt:290), stranding cold-start users while 3 GB Ming downloads.'],
  'changes': ['Displays active Speech Engine & clone subtitle in header and restores per-beat Mic Record icon '
              'button alongside Play and Redo.',
              'Prevents FP-24/FP-25 audio-wipe dead end with direct forward Next: Animate Talking Avatar and Skip '
              'to timeline actions.'],
  'suggestedFix': {'id': 'fix_voice_to_avatar_step',
                   'title': 'Wire StudioSettings.speechEngine (Ming 3.0 / Qwen3 / System TTS) + promote per-beat '
                            'Mic & forward CTA',
                   'summary': 'Fixes the dead-control bug by branching synthesizeTargetBeats() on '
                              'StudioSettings.speechEngine and enabling per-beat Mic + forward navigation.',
                   'prompt': '1) In '
                             'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/VoiceRecordScreen.kt, '
                             'update `synthesizeTargetBeats()` (lines 409-505) to read '
                             '`settingsRepository.settings` and branch on `speechEngine`: `MING_3_0` -> Ming '
                             'cloned/default voice, `QWEN3_TTS` -> `BUNDLE_QWEN3_TTS_0_6B`, `SYSTEM_TTS` -> '
                             '`ttsEngine.synthesizeToWav(...)` without requiring `ming_voice.bin`. 2) In '
                             '`VoiceBoothContent.kt`, set `showAvatarStepAction: Boolean = true` by default so '
                             'active engine readout, per-beat Mic record, and forward navigation are active in '
                             'production. 3) Update `Journey05VoiceBoothSpokenPreview` in '
                             '`StudioJourneyPreviews.kt` to pass `showAvatarStepAction = true`.'}},
 {'id': '06_talking_avatar',
  'step': 6,
  'shortTitle': 'Talking Avatar',
  'title': 'Avatar Preview — Global Persona Lip-Sync Across Beats 1–4',
  'narrative': 'Optional per-beat audition stage: global enrolled avatar speaks Beats 1–4 at 25 fps with '
               'word-highlighted teleprompter—zero per-clip selfie setup.',
  'sourceFile': 'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/AvatarPreviewScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey06AvatarTalkingPreview',
  'roborazziCurrent': '06_avatar_talking.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed06AvatarBeatTabsEditorCtaPreview',
  'roborazziProposed': '06_avatar_talking_proposed.png',
  'verifiedInHead': 'Real 25 fps progressive TalkingHeadRenderer streaming + MediaPlayer audio sync + '
                    'activeWordIndex teleprompter highlighting (AvatarPreviewScreen.kt:546-676, FP-27).',
  'unfinishedGaps': ['Core Architecture Bug Missed by Swarm Story 2: showBeatTabsAndEditorAction defaults to false '
                     '(AvatarPreviewScreen.kt:906), rendering per-clip Take Selfie / Pick Photo on every clip.',
                     'FP-28 Persona Overwrite Bug: AvatarPreviewScreen.kt:452-459 writes '
                     'enrollments/avatar/$clipId and overwrites global CreatorCloneStore (DEFAULT_PROFILE_ID)!'],
  'changes': ['Completely removes Take Selfie and Pick Photo from per-clip AvatarPreviewScreen — Avatar Clone is '
              'configured once in Clones.',
              'Reads global CreatorCloneProfile.DEFAULT_PROFILE_ID across Beat 1–4 underline tabs without '
              'overwriting global persona storage.',
              'Replaces dead-end navigation with primary Open in Timeline Editor CTA, secondary Play Beat '
              'Lip-Sync, and subtle Edit global avatar in Clones link.'],
  'suggestedFix': {'id': 'fix_avatar_beat_tabs',
                   'title': 'Eliminate per-clip Take Selfie / Pick Photo & stop overwriting global '
                            'CreatorCloneStore (FP-28)',
                   'summary': 'Enables Beat 1–4 global persona audition + Open in Timeline Editor by default and '
                              'binds strictly to CreatorCloneProfile.DEFAULT_PROFILE_ID.',
                   'prompt': '1) In '
                             'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/AvatarPreviewScreen.kt, '
                             'set `showBeatTabsAndEditorAction: Boolean = true` by default on '
                             '`AvatarPreviewScreenContent` and bind `AvatarPreviewViewModel` strictly to global '
                             '`CreatorCloneProfile.DEFAULT_PROFILE_ID` without overwriting global '
                             '`CreatorCloneStore` from per-clip paths (lines 452-459, FP-28). 2) Update '
                             '`Journey06AvatarTalkingPreview` in `StudioJourneyPreviews.kt` to pass '
                             '`showBeatTabsAndEditorAction = true` and `heightDp = 1040`.'}},
 {'id': '07_timeline_editor',
  'step': 7,
  'shortTitle': 'Timeline',
  'title': 'Timeline Editor — Expanded Preview & Multi-Track Timeline',
  'narrative': 'Expanded avatar video preview sits directly above clean 2-row transport, real WAV waveform track, '
               'Undo/Redo/Split/Delete tools, and single Export CTA.',
  'sourceFile': 'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey07TimelineEditorPreview',
  'roborazziCurrent': '07_timeline_editor.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed07EditorSingleExportHeaderPreview',
  'roborazziProposed': '07_timeline_editor_proposed.png',
  'verifiedInHead': 'Sequenced beat WAV playback with PlaybackParams speed (ClipPlayerController.kt:258, FP-29); '
                    'real PCM16 RMS waveformPeaks (EditorViewModel.kt:856, FP-30); CommitTrimAndExit save-race '
                    'fixed (EditorScreen.kt:623); zero floating bottom pill toolbar (FP-31).',
  'unfinishedGaps': ['EditorScreen.kt:391-394 runs synchronous BitmapFactory.decodeFile(...) inside composition on '
                     'every 25 fps playback tick instead of Dispatchers.IO + LRU cache.',
                     'singleExportPlacement defaults to false in EditorScreen.kt:145, duplicating Export in '
                     'top-right and hiding the Timeline Undo / Redo / Split / Delete icon actions.'],
  'changes': ['Removes duplicate top-right Export button so the full clip title fits cleanly while keeping a '
              'single primary Export CTA at bottom-right.',
              'Exposes clean icon-only Undo, Redo, Split, and Delete actions in the Timeline header wired to real '
              'EditorViewModel intents.',
              'Colors error status messages with error red rather than StudioSuccess green.'],
  'suggestedFix': {'id': 'fix_editor_single_export',
                   'title': 'Promote single-Export header, Timeline Undo/Redo/Split/Delete icons, & IO-thread '
                            'frame decode',
                   'summary': 'Enables singleExportPlacement (with Timeline edit icons) by default and moves 25 '
                              'fps preview JPEG decoding off the main thread.',
                   'prompt': '1) In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt, '
                             'set `singleExportPlacement: Boolean = true` by default on `EditorScreenContent`, and '
                             'replace synchronous `BitmapFactory.decodeFile` in composition (lines 391-394) with '
                             '`produceState` on `Dispatchers.IO` + a small LRU bitmap cache. 2) Update '
                             '`Journey07TimelineEditorPreview` in `StudioJourneyPreviews.kt` to pass '
                             '`singleExportPlacement = true`.'}},
 {'id': '08_broll',
  'step': 8,
  'shortTitle': 'B-Roll',
  'title': 'B-Roll & Overlays — Attach Cutaway Footage',
  'narrative': 'Creator optionally captures CameraX video or picks local B-Roll footage to cut over Beat 2 while '
               'their cloned voice and PiP avatar continue.',
  'sourceFile': 'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/BrollLibraryScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey08BrollLibraryPreview',
  'roborazziCurrent': '08_broll_library.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed08BrollLibraryPreview',
  'roborazziProposed': '08_broll_library_proposed.png',
  'verifiedInHead': 'Photo B-Roll MIME inference + setImageDurationMs + AnimatedAvatarFrameBitmapOverlay PiP over '
                    'B-Roll landed (ClipTransformerEngine.kt:201, 281, FP-06/30); unbacked decorative switches '
                    'hidden (BrollLibraryScreen.kt:575).',
  'unfinishedGaps': ['showReturnToTimelineCta defaults to false in BrollLibraryScreen.kt:429, forcing users to '
                     'reach for the top-left back arrow after attaching footage.',
                     'Missing BackHandler(enabled = uiState.cameraActive || uiState.isCapturingVideo) to stop '
                     'video capture & unbind CameraX cleanly on system Back (P1-10).'],
  'changes': ['Adds a clear primary Done · Return to Timeline CTA once cutaway footage is attached.',
              'Shows real attached cutaway duration without fake green timeline blocks when zero B-Roll is '
              'selected.'],
  'suggestedFix': {'id': 'fix_broll_return_cta',
                   'title': 'Promote Done · Return to Timeline CTA + CameraX video capture BackHandler',
                   'summary': 'Enables showReturnToTimelineCta by default and adds BackHandler cleanup when '
                              'CameraX capture is active.',
                   'prompt': '1) In '
                             'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/BrollLibraryScreen.kt, '
                             'set `showReturnToTimelineCta: Boolean = true` by default on '
                             '`BrollLibraryScreenContent` and add `BackHandler(enabled = uiState.cameraActive || '
                             'uiState.isCapturingVideo)` to stop capture cleanly. 2) Update '
                             '`Journey08BrollLibraryPreview` in `StudioJourneyPreviews.kt` to pass '
                             '`showReturnToTimelineCta = true`.'}},
 {'id': '09_export_sheet',
  'step': 9,
  'shortTitle': 'Export',
  'title': 'Export Video Sheet — Select 9:16, Frame Rate & Captions',
  'narrative': 'True Material 3 ModalBottomSheet confirms Animated Avatar + 4 voiced beat WAV tracks, 9:16 '
               'vertical aspect, 30 fps, caption switches, and Start Render.',
  'sourceFile': 'feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey09ExportSheetPreview',
  'roborazziCurrent': '09_export_sheet.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed09ExportSheetPreview',
  'roborazziProposed': '09_export_sheet_proposed.png',
  'verifiedInHead': 'True Material 3 ModalBottomSheet with skipPartiallyExpanded = true & navigationBarsPadding(); '
                    'SpeedParameters persisted into Media3 export (ClipTransformerEngine.kt:395, FP-29); '
                    'LowerThirdBitmapOverlay honors autoCaptionsEnabled (FP-06).',
  'unfinishedGaps': ['showSheetCaptionSwitch defaults to false in EditorScreen.kt:146, hiding interactive Burn-in '
                     'lower-third and Word-synced auto captions toggles before Start Render.',
                     'Sheet column (EditorScreen.kt:757) needs verticalScroll(rememberScrollState()) for landscape '
                     '/ compact heights.'],
  'changes': ['Exposes both Burn-in lower-third captions and Word-synced auto captions switches inside the '
              'Material 3 ModalBottomSheet wired to real persisted settings.',
              'Displays honest Animated Avatar vs Avatar Portrait summary (FP-32) and removes duplicate background '
              'top-bar Export button.'],
  'suggestedFix': {'id': 'fix_export_caption_switch',
                   'title': 'Promote interactive Lower-Third & Word-Synced Auto Captions switches in Export '
                            'ModalBottomSheet',
                   'summary': 'Enables showSheetCaptionSwitch and singleExportPlacement by default with scrollable '
                              'sheet content.',
                   'prompt': '1) In feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt, '
                             'set `showSheetCaptionSwitch: Boolean = true` and `singleExportPlacement: Boolean = '
                             'true` by default on `EditorScreenContent`, and add '
                             "`.verticalScroll(rememberScrollState())` to `EditorExportModalSheet`'s Column. 2) "
                             'Update `Journey09ExportSheetPreview` in `StudioJourneyPreviews.kt` to pass '
                             '`singleExportPlacement = true, showSheetCaptionSwitch = true`.'}},
 {'id': '10_render_queue',
  'step': 10,
  'shortTitle': 'Render MP4',
  'title': 'Render Queue — Muxing & Completed Speaking Clip',
  'narrative': 'Media3 Transformer muxes 25 fps Ditto talking-head frames with cloned Ming-3.0 audio into a '
               'ready-to-watch 1080×1920 MP4.',
  'sourceFile': 'feature/render/src/main/kotlin/com/clipstudio/feature/render/RenderQueueScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey10RenderQueuePreview',
  'roborazziCurrent': '10_render_queue.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed10RenderQueuePreview',
  'roborazziProposed': '10_render_queue_proposed.png',
  'verifiedInHead': 'Real 25 fps TalkingHeadFrameTrackRenderer + RenderClipWorker MP4 muxing (FP-32); FileProvider '
                    'Watch/Share + MediaStore Movies/AiClipStudio Save to Gallery (ExportMediaActions.kt:17, '
                    'FP-33); foregroundServiceType=dataSync (P0-3).',
  'unfinishedGaps': ['compactHeaderAndActions defaults to false in RenderQueueScreen.kt:329, leaving a redundant '
                     'top Render Clip button and verbose header copy above completed MP4 jobs.'],
  'changes': ['Puts completed renders right at the top with a single clean horizontal action row: primary Watch '
              'MP4 plus outlined Save and Share buttons (FP-33).',
              'Strips duplicate header Render Clip CTA and keeps thin hairline progress + honest stage readout on '
              'active Media3 mux jobs.'],
  'suggestedFix': {'id': 'fix_render_watch_save_share',
                   'title': 'Promote streamlined Render header & single-row Watch MP4 / Save / Share actions',
                   'summary': 'Enables compactHeaderAndActions by default on RenderQueueScreenContent.',
                   'prompt': 'In '
                             'feature/render/src/main/kotlin/com/clipstudio/feature/render/RenderQueueScreen.kt, '
                             'set `compactHeaderAndActions: Boolean = true` by default on '
                             '`RenderQueueScreenContent`, and in '
                             'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update '
                             '`Journey10RenderQueuePreview` to pass `compactHeaderAndActions = true`.'}},
 {'id': '11_settings',
  'step': 11,
  'shortTitle': 'Settings',
  'title': 'Settings — Updates, Speech Engine, Captions & Aspect',
  'narrative': 'Direct in-place DigitalOcean Spaces App Updates, AI Models switcher link, persisted Speech Engine '
               'audition, auto-captions toggle, and default aspect.',
  'sourceFile': 'feature/settings/src/main/kotlin/com/clipstudio/feature/settings/SettingsScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey11SettingsPreview',
  'roborazziCurrent': '11_settings.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed11SettingsPreview',
  'roborazziProposed': '11_settings_proposed.png',
  'verifiedInHead': 'Monotonic AppUpdateManager with HTTP Range .part resume & APK signing-cert SHA-256 check '
                    '(AppUpdateManager.kt:191, 399, FP-04/05); rememberSaveable installer guard + '
                    'cancelUpdateDownload wired in SettingsScreen.kt.',
  'unfinishedGaps': ['showSpeechTestAction defaults to false in SettingsScreen.kt:225, hiding the live Test Voice '
                     'audition button and Word-synced auto captions switch (FP-06) in production.',
                     'Settings.speechEngine selection must also be honored by '
                     'VoiceRecordViewModel.synthesizeTargetBeats() (see Step 5).'],
  'changes': ['Adds live Test Voice audition button beneath Speech Engine (System TTS / Ming 3.0 / Qwen3 TTS) '
              'wired to real audio playback.',
              'Restores persisted Word-synced auto captions switch (FP-06) alongside Default Export Aspect and '
              'DigitalOcean Spaces APK updates.'],
  'suggestedFix': {'id': 'fix_settings_audition_speech',
                   'title': 'Promote live Test Voice audition & Word-synced auto captions controls in Settings',
                   'summary': 'Enables showSpeechTestAction by default on SettingsScreenContent so Test Voice and '
                              'Word-synced auto captions are live.',
                   'prompt': 'In '
                             'feature/settings/src/main/kotlin/com/clipstudio/feature/settings/SettingsScreen.kt, '
                             'set `showSpeechTestAction: Boolean = true` by default on `SettingsScreenContent`, '
                             'and in app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt update '
                             '`Journey11SettingsPreview` to pass `showSpeechTestAction = true`.'}},
 {'id': '12_models',
  'step': 12,
  'shortTitle': 'AI Models',
  'title': 'AI Models — On-Device Script, Voice & Avatar Switcher',
  'narrative': 'Clean radio switcher across auto-downloaded Script (Qwen3 0.6B), Voice (System TTS / Ming-3.0 / '
               'Qwen3 TTS), and Avatar (Ditto TalkingHead LiteRT) bundles.',
  'sourceFile': 'feature/settings/src/main/kotlin/com/clipstudio/feature/settings/ModelManagerScreen.kt',
  'previewFile': 'app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt',
  'currentFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Journey12ModelManagerPreview',
  'roborazziCurrent': '12_model_manager.png',
  'proposedFqn': 'com.clipstudio.previews.StudioJourneyPreviewsKt.Proposed12ModelManagerPreview',
  'roborazziProposed': '12_model_manager_proposed.png',
  'verifiedInHead': 'Silent launch auto-download + aggregate storage preflight + .litertlm magic-header check '
                    '(ModelDownloadManager.kt:135, 546, P0-5/FP-09/FP-12); zero GPU/NPU/CPU toggle; single-vendor '
                    'NPU dispatch dir isolation (NpuDispatchDirectoryResolver.kt).',
  'unfinishedGaps': ['AGENTS.md Lock #8: Qwen3-0.6B.litertlm, gemma-4-E2B-it*.litertlm, '
                     "qwen3_tts_int4_v2.litertlm, and Ming's 4 base .tflite files in "
                     'ModelHarnessRegistry.kt:443-505 still use huggingface.co URLs instead of DigitalOcean '
                     'Spaces.',
                     'Completed .litertlm downloads wait for a manual second tap instead of auto-loading into '
                     'LlmEngine (ModelManagerScreen.kt:383, FP-11), and active modality bundle downloads lack a '
                     'Cancel action (FP-08).',
                     'cleanFriendlyLabels defaults to false in ModelManagerScreen.kt:553, hiding System TTS from '
                     'the Voice switcher and showing raw file counts.'],
  'changes': ['Adds System TTS (zero-download instant fallback) to the Voice Model radio switcher alongside '
              'Ming-3.0 and Qwen3-TTS.',
              'Replaces raw bundle IDs and file counts with clean human model titles + concise single-line GB '
              'storage summary.',
              'Strictly zero GPU | NPU | CPU backend toggles, zero duplicate catalogs, and error-red coloring for '
              'download failures.'],
  'suggestedFix': {'id': 'fix_models_clean_titles',
                   'title': 'Promote System TTS option, clean model titles, auto-load on download complete '
                            '(FP-11), & bundle Cancel (FP-08)',
                   'summary': 'Enables cleanFriendlyLabels by default, auto-loads newly verified .litertlm weights '
                              'into LlmEngine, and wires bundle download cancellation.',
                   'prompt': '1) In '
                             'feature/settings/src/main/kotlin/com/clipstudio/feature/settings/ModelManagerScreen.kt, '
                             'set `cleanFriendlyLabels: Boolean = true` by default on `ModelManagerScreenContent`, '
                             'auto-call `loadModel(spec)` upon `ModelDownloadState.Completed` (FP-11), and add a '
                             'trailing `Cancel` action for active modality bundle downloads (FP-08). 2) Update '
                             '`Journey12ModelManagerPreview` in `StudioJourneyPreviews.kt` to pass '
                             '`cleanFriendlyLabels = true`.'}}]

ALL_FQNS: list[str] = []


def rebuild_all_fqns() -> None:
    ALL_FQNS.clear()
    for _step in JOURNEY_STEPS:
        if _step.get("currentFqn"):
            ALL_FQNS.append(_step["currentFqn"])
        if _step.get("proposedFqn"):
            ALL_FQNS.append(_step["proposedFqn"])


DEFAULT_AICLIPSTUDIO_STEPS: list[dict[str, Any]] = list(JOURNEY_STEPS)
rebuild_all_fqns()


def detect_gradle_preview_reference(project_dir: Path) -> str:
    for settings_name in ("settings.gradle.kts", "settings.gradle"):
        sf = project_dir / settings_name
        if not sf.is_file():
            continue
        txt = sf.read_text(encoding="utf-8", errors="replace")
        mods = re.findall(r'include\s*\(\s*["\'](:[^"\']+)["\']', txt)
        if not mods:
            mods = re.findall(r'include\s+["\'](:[^"\']+)["\']', txt)
        if ":app" in mods or (project_dir / "app").is_dir():
            return "gradle://.?:app@debug"
        if mods:
            return f"gradle://.?{mods[0]}@debug"
    return "gradle://.?:app@debug"


def _humanize_preview_name(fn_name: str) -> str:
    clean = re.sub(r"(Preview|Current|Proposed|Before|After)$", "", fn_name)
    clean = re.sub(r"^(Journey\d+|Proposed\d+|Step\d+)", "", clean)
    words = re.sub(r"([a-z0-9])([A-Z])", r"\1 \2", clean).strip()
    return words or fn_name


def discover_android_project_steps(project_dir: Path) -> list[dict[str, Any]]:
    """Discovers @Preview composables for ANY Android repository on disk."""
    manifest_file = project_dir / "human-review.json"
    if manifest_file.is_file():
        try:
            data = json.loads(manifest_file.read_text(encoding="utf-8"))
            if isinstance(data.get("steps"), list) and data["steps"]:
                return data["steps"]
        except Exception as exc:
            logger.warning("Failed reading %s: %s", manifest_file, exc)

    if (project_dir / "app/src/main/java/com/clipstudio/previews/StudioJourneyPreviews.kt").is_file():
        return [dict(s) for s in DEFAULT_AICLIPSTUDIO_STEPS]

    discovered: list[dict[str, Any]] = []
    preview_re = re.compile(
        r"@Preview(?:\s*\([^)]*\))?(?:\s*@[A-Za-z0-9_]+(?:\([^)]*\))?)*\s+fun\s+([A-Za-z0-9_]+)\s*\(",
        re.MULTILINE | re.DOTALL,
    )
    pkg_re = re.compile(r"^\s*package\s+([A-Za-z0-9_.]+)", re.MULTILINE)

    raw_entries: list[dict[str, str]] = []
    for kt_file in sorted(project_dir.rglob("*.kt")):
        rel = str(kt_file.relative_to(project_dir))
        if "/build/" in f"/{rel}" or "/test/" in f"/{rel}" or "/androidTest/" in f"/{rel}":
            continue
        if "/src/main/" not in f"/{rel}" and "/src/debug/" not in f"/{rel}":
            continue
        try:
            src = kt_file.read_text(encoding="utf-8", errors="replace")
        except OSError:
            continue
        if "@Preview" not in src:
            continue
        pkg_m = pkg_re.search(src)
        pkg = pkg_m.group(1) if pkg_m else ""
        file_cls = f"{kt_file.stem}Kt"
        for m in preview_re.finditer(src):
            fn = m.group(1)
            fqn = f"{pkg}.{file_cls}.{fn}" if pkg else f"{file_cls}.{fn}"
            raw_entries.append({"fn": fn, "fqn": fqn, "rel": rel})

    # Pair Current/Before with Proposed/After when present; otherwise emit standalone steps
    by_stem: dict[str, dict[str, dict[str, str]]] = {}
    ordered_stems: list[str] = []
    for entry in raw_entries:
        fn = entry["fn"]
        lower = fn.lower()
        role = "current"
        stem = fn
        for tag, target_role in (
            ("proposed", "proposed"),
            ("after", "proposed"),
            ("current", "current"),
            ("before", "current"),
        ):
            idx = lower.find(tag)
            if idx >= 0:
                role = target_role
                stem = (fn[:idx] + fn[idx + len(tag):]).strip("_")
                break
        key = stem.lower() or fn.lower()
        if key not in by_stem:
            by_stem[key] = {}
            ordered_stems.append(key)
        by_stem[key][role] = entry

    for i, key in enumerate(ordered_stems, start=1):
        pair = by_stem[key]
        cur = pair.get("current") or pair.get("proposed")
        prop = pair.get("proposed") if "current" in pair else None
        if not cur:
            continue
        human = _humanize_preview_name(cur["fn"])
        step_id = f"{i:02d}_{re.sub(r'[^a-z0-9]+', '_', human.lower()).strip('_') or 'view'}"
        discovered.append(
            {
                "id": step_id,
                "step": i,
                "shortTitle": human[:22],
                "title": human,
                "narrative": f"Compose @Preview in {cur['rel']}",
                "sourceFile": cur["rel"],
                "previewFile": cur["rel"],
                "currentFqn": cur["fqn"],
                "roborazziCurrent": None,
                "proposedFqn": prop["fqn"] if prop else None,
                "roborazziProposed": None,
                "changes": [f"Proposed variant `{prop['fn']}` paired automatically."] if prop else [],
                "suggestedFix": (
                    {
                        "id": f"fix_{step_id}",
                        "title": f"Promote {prop['fn']} into {Path(cur['rel']).name}",
                        "summary": f"Applies the proposed Compose changes from {prop['fn']}.",
                        "prompt": f"In `{cur['rel']}`, promote the proposed UI improvements from `{prop['fn']}` into `{cur['fn']}` and call `rerender_compose_previews`.",
                    }
                    if prop
                    else None
                ),
            }
        )
    return discovered


def configure_active_project(project_dir: Path) -> dict[str, Any]:
    global ACTIVE_PROJECT_DIR, ACTIVE_GRADLE_REFERENCE
    resolved = project_dir.expanduser().resolve()
    if not resolved.is_dir():
        raise ValueError(f"Project directory does not exist: {resolved}")
    ACTIVE_PROJECT_DIR = resolved
    ACTIVE_GRADLE_REFERENCE = detect_gradle_preview_reference(resolved)
    steps = discover_android_project_steps(resolved)
    JOURNEY_STEPS.clear()
    JOURNEY_STEPS.extend(steps)
    rebuild_all_fqns()
    return {
        "projectDir": str(ACTIVE_PROJECT_DIR),
        "projectName": ACTIVE_PROJECT_DIR.name,
        "gradleReference": ACTIVE_GRADLE_REFERENCE,
        "stepCount": len(JOURNEY_STEPS),
        "previewCount": len(ALL_FQNS),
    }


# ============================================================================
# SSE Event Bus
# ============================================================================

class EventBus:
    def __init__(self) -> None:
        self._subscribers: set[asyncio.Queue[dict[str, Any]]] = set()
        self._seq: int = 0
        self._history: collections.deque[tuple[int, dict[str, Any]]] = collections.deque(maxlen=400)

    @property
    def current_seq(self) -> int:
        return self._seq

    def events_since(self, since_seq: int) -> tuple[int, list[dict[str, Any]]]:
        items = [msg for seq, msg in self._history if seq > since_seq]
        return self._seq, items

    def subscribe(self) -> asyncio.Queue[dict[str, Any]]:
        q: asyncio.Queue[dict[str, Any]] = asyncio.Queue(maxsize=512)
        self._subscribers.add(q)
        return q

    def unsubscribe(self, q: asyncio.Queue[dict[str, Any]]) -> None:
        self._subscribers.discard(q)

    async def publish(self, event_type: str, payload: dict[str, Any]) -> None:
        self._seq += 1
        msg = {"type": event_type, "seq": self._seq, "ts": time.time(), **payload}
        self._history.append((self._seq, msg))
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
                        session.get("project_dir") == str(ACTIVE_PROJECT_DIR)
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
                                "project_dir": str(ACTIVE_PROJECT_DIR),
                                "reference": ACTIVE_GRADLE_REFERENCE,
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

        best: tuple[bool, float, str] | None = None
        framework_files = {
            "LazyLayout.kt",
            "LazyDsl.kt",
            "Box.kt",
            "Column.kt",
            "Row.kt",
            "Scaffold.kt",
            "Surface.kt",
            "SubcomposeLayout.kt",
        }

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
                    is_project_loc = bool(fname and line and fname not in framework_files)
                    if (
                        best is None
                        or (is_project_loc and not best[0])
                        or (is_project_loc == best[0] and area <= best[1])
                    ):
                        best = (is_project_loc, area, desc)
                children = node.get("children") or []
                if children:
                    walk(children)

        walk(tree.get("components") or [])
        return best[2] if best else None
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


UNIVERSAL_SYSTEM_INSTRUCTIONS = """You are the embedded Google Antigravity SDK UI & Runtime Engineer inside the Universal Android Compose Preview Human Review Panel.

EXECUTION WORKFLOW:
1. If the user is asking a question or explicitly says not to edit files, inspect the attached annotated screenshot and hit-tested composable metadata directly (doing at most 1 targeted `view_file` only if needed) and reply immediately in 1–2 concise sentences.
2. When the user requests a UI or code fix:
   - Read target Kotlin file(s) in the active Android workspace using `view_file` before editing with `edit_file`.
   - Ensure zero dead/mocked UI controls: every interactive button, toggle, or tab must drive real state/callbacks.
   - Update both the production Composable/ViewModel AND its `@Preview` function if preview parameters changed.
   - Call `rerender_compose_previews` immediately after saving Kotlin edits so the Compose Preview sidecar rebuilds and hot-swaps the browser view live without page reload.
3. End with a crisp 1–3 sentence summary.
"""

AICLIPSTUDIO_DOMAIN_INSTRUCTIONS = """
AICLIPSTUDIO ARCHITECTURAL & SWARM AUDIT RULES (`ux_storybook.html` v3/v4 + `01_PROJECT.md`–`12_TEST_INFRA.md` vs `HEAD`):
1. GLOBAL PERSONA CLONES vs PER-CLIP FLOW (`00_PREAMBLE.md` §2):
   - Voice Clone and Avatar Clone are global reusable persona presets configured ONCE in top-level `Clones` (`CreatorCloneStore`, `CreatorCloneProfile.DEFAULT_PROFILE_ID`).
   - Every new 4-beat Spark story auto-applies saved Voice & Avatar Clones (`Spark -> Voiced & Avatar-Synced Timeline -> Export`).
   - Per-clip `AvatarPreviewScreen` must NEVER show per-clip `Take Selfie` / `Pick Photo` or overwrite global `CreatorCloneStore` from `enrollments/avatar/$clipId` (`FP-28`).
2. ALREADY LANDED IN `HEAD` (Do not regress):
   - Room 3 `@Upsert` + `updateClipScriptPreservingMedia` preserving beat WAVs (`P0-1`, `FP-24`); `MemoryBudgetOrchestrator` co-resident Qwen3 + Ming startup preload (`P0-2`); single-vendor NPU dispatch isolation (`NpuDispatchDirectoryResolver.kt`); sequenced beat WAV `MediaPlayer` + `SpeedParameters` export + real PCM16 `waveformPeaks` (`FP-29`, `FP-30`); 25 fps `TalkingHeadFrameTrackRenderer` + `ExportMediaActions` Watch/Save/Share (`FP-27`, `FP-32`, `FP-33`).
3. STRICT UI CONSTITUTION (NON-NEGOTIABLE):
   - NEVER add `StatusPill`, `FilterChip`, `AssistChip`, `SuggestionChip`, `BeatRoleChip`, `ClipStatusBadge`, `ExpressiveSplitActionButton`, `HorizontalFloatingToolbar`, status pills, badge chips, tag chips, callout boxes, vertical left-border highlight bars, or numbered pins.
   - Use `Kyant0/AndroidLiquidGlass` (`backdrop:2.0.2` + `shapes:1.2.1`) only (never Haze 2), and DigitalOcean Spaces (`tensor.sfo3.digitaloceanspaces.com/aiclipstudio/`) only.
"""


class AntigravityReviewEngine:
    def __init__(self) -> None:
        self._turn_lock = asyncio.Lock()
        self._agent_cm: Agent | None = None
        self._agent: Agent | None = None
        self._active_task: asyncio.Task[Any] | None = None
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
        ws_list = [str(ACTIVE_PROJECT_DIR)]
        sys_instructions = UNIVERSAL_SYSTEM_INSTRUCTIONS
        if ACTIVE_PROJECT_DIR == REPO_ROOT:
            sys_instructions += "\n" + AICLIPSTUDIO_DOMAIN_INSTRUCTIONS
        else:
            for rule_doc in ("AGENTS.md", "GEMINI.md"):
                rp = ACTIVE_PROJECT_DIR / rule_doc
                if rp.is_file():
                    with contextlib.suppress(OSError):
                        sys_instructions += f"\n\nPROJECT RULES ({rp.name}):\n" + rp.read_text(encoding="utf-8")[:4000]

        litert_model = os.environ.get("AGY_LITERT_MODEL_PATH")
        if litert_model and Path(os.path.expanduser(litert_model)).is_file():
            self.auth_mode = f"LiteRT ({Path(litert_model).name})"
            return LiteRTAgentConfig(
                model_path=os.path.expanduser(litert_model),
                system_instructions=sys_instructions,
                workspaces=ws_list,
                tools=[rerender_compose_previews],
                policies=[policy.allow_all()],
                app_data_dir=app_data,
            )

        api_key = os.environ.get("GEMINI_API_KEY") or os.environ.get("GOOGLE_API_KEY")
        if api_key:
            self.auth_mode = "Gemini API Key"
            return LocalAgentConfig(
                api_key=api_key,
                system_instructions=sys_instructions,
                capabilities=types.CapabilitiesConfig(),
                workspaces=ws_list,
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
                system_instructions=sys_instructions,
                capabilities=types.CapabilitiesConfig(),
                workspaces=ws_list,
                tools=[rerender_compose_previews],
                policies=[policy.allow_all()],
                app_data_dir=app_data,
            )

        self.auth_mode = "Missing GEMINI_API_KEY / ADC"
        return LocalAgentConfig(
            system_instructions=sys_instructions,
            capabilities=types.CapabilitiesConfig(),
            workspaces=ws_list,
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
        cancelled = False
        resp = self.active_response
        if resp is not None:
            with contextlib.suppress(Exception):
                await resp.cancel()
            cancelled = True
        task = self._active_task
        if task is not None and not task.done():
            task.cancel()
            cancelled = True
        self.active_response = None
        self.active_step_id = None
        return cancelled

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
            self._active_task = asyncio.current_task()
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
                f"Active Android Project: `{ACTIVE_PROJECT_DIR.name}` (`{ACTIVE_PROJECT_DIR}`)",
                f"Screen: Step {step['step']} — {step['title']} (`{step_id}`)",
                f"Target view variant: {comment_record.get('side', 'current')}",
                f"Primary screen Kotlin file: `{step['sourceFile']}`",
                f"Compose @Preview Kotlin file: `{step['previewFile']}` (Current FQN `{step['currentFqn']}`, Proposed FQN `{step.get('proposedFqn')}`)",
            ]
            live_ctx = cognizance_tracker.format_for_agent_prompt()
            if live_ctx:
                prompt_lines.append(live_ctx)
            if step.get("verifiedInHead"):
                prompt_lines.append(f"Verified already landed in HEAD: {step['verifiedInHead']}")
            if step.get("unfinishedGaps"):
                prompt_lines.append("Audited unfinished swarm/runtime gaps on this screen:")
                for gap in step["unfinishedGaps"]:
                    prompt_lines.append(f"  - {gap}")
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
                async with asyncio.timeout(120.0):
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
                await self.shutdown()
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
                self._active_task = None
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
    for kt in ACTIVE_PROJECT_DIR.rglob("*.kt"):
        s = str(kt)
        if "/build/" in s or "/.gradle/" in s or "/test/" in s or "/androidTest/" in s:
            continue
        with contextlib.suppress(OSError):
            m = kt.stat().st_mtime_ns
            if m > latest:
                latest = m
    return latest


def match_file_to_step(file_path: str) -> dict[str, Any] | None:
    if not file_path:
        return None
    norm = file_path.replace("\\", "/")
    fname = Path(norm).name
    for s in JOURNEY_STEPS:
        src = (s.get("sourceFile") or "").replace("\\", "/")
        prev = (s.get("previewFile") or "").replace("\\", "/")
        if (src and norm.endswith(src)) or (src and Path(src).name == fname):
            return {"stepId": s["id"], "step": s["step"], "shortTitle": s["shortTitle"]}
        if prev and Path(prev).name == fname and len(JOURNEY_STEPS) == 1:
            return {"stepId": s["id"], "step": s["step"], "shortTitle": s["shortTitle"]}
    return None


class CognizanceTracker:
    """Watches live Antigravity chat transcripts, sibling agents, git commits, and file edits."""

    def __init__(self) -> None:
        self._events: collections.deque[dict[str, Any]] = collections.deque(maxlen=40)
        self._seen_keys: set[str] = set()
        self._transcript_offsets: dict[str, int] = {}
        self._relevant_brains: dict[str, bool] = {}
        self._last_git_head: str | None = None
        self._file_mtimes: dict[str, int] = {}
        self._initialized_files = False

    def recent_events(self, limit: int = 18) -> list[dict[str, Any]]:
        return list(self._events)[-limit:]

    def format_for_agent_prompt(self, limit: int = 8) -> str:
        items = self.recent_events(limit=limit)
        if not items:
            return ""
        lines = ["\nLive Cross-Agent & User Chat Context (stay cognizant of ongoing chat & touched files):"]
        for ev in items:
            step_tag = f" [Step {ev['step']}: {ev['stepTitle']}]" if ev.get("stepTitle") else ""
            lines.append(f"  - ({ev['kind']} · {ev['actor']}){step_tag} {ev['summary']}")
        return "\n".join(lines)

    def _record(
        self,
        *,
        dedupe_key: str,
        kind: str,
        actor: str,
        summary: str,
        file_path: str | None = None,
        created_at: str | None = None,
    ) -> dict[str, Any] | None:
        if dedupe_key in self._seen_keys:
            return None
        self._seen_keys.add(dedupe_key)
        clean = " ".join(summary.strip().split())
        if not clean:
            return None
        if len(clean) > 190:
            clean = clean[:187] + "…"
        matched = match_file_to_step(file_path or "")
        ev: dict[str, Any] = {
            "id": f"ev_{uuid.uuid4().hex[:8]}",
            "kind": kind,
            "actor": actor,
            "summary": clean,
            "file": file_path,
            "stepId": matched["stepId"] if matched else None,
            "step": matched["step"] if matched else None,
            "stepTitle": matched["shortTitle"] if matched else None,
            "ts": created_at or time.strftime("%H:%M:%S"),
        }
        self._events.append(ev)
        return ev

    def _extract_user_request(self, raw: str) -> str:
        m = re.search(r"<USER_REQUEST>\s*(.*?)\s*</USER_REQUEST>", raw, flags=re.DOTALL)
        if m:
            return m.group(1).strip()
        if "<SYSTEM_MESSAGE>" in raw or "<CONTEXT_SUMMARY>" in raw:
            return ""
        return raw.strip()

    def _parse_transcript_line(self, conv_id: str, line: str) -> list[dict[str, Any]]:
        added: list[dict[str, Any]] = []
        try:
            obj = json.loads(line)
        except Exception:
            return added
        step_idx = obj.get("step_index", 0)
        t_type = obj.get("type")
        is_primary_chat = conv_id == SIDECAR_CONVERSATION_ID
        actor = "Chat" if is_primary_chat else f"Agent {conv_id[:6]}"
        ts_raw = str(obj.get("created_at") or "")
        hhmm = ts_raw[11:19] if len(ts_raw) >= 19 else time.strftime("%H:%M:%S")
        proj_prefix = str(ACTIVE_PROJECT_DIR) + "/"

        if t_type == "USER_INPUT" and is_primary_chat:
            txt = self._extract_user_request(str(obj.get("content") or ""))
            if txt:
                ev = self._record(
                    dedupe_key=f"{conv_id}:{step_idx}:user",
                    kind="chat",
                    actor="You",
                    summary=txt,
                    created_at=hhmm,
                )
                if ev:
                    added.append(ev)
        elif t_type == "PLANNER_RESPONSE":
            touched_this_project = False
            for tc_i, tc in enumerate(obj.get("tool_calls") or []):
                if not isinstance(tc, dict):
                    continue
                name = str(tc.get("name") or "")
                args = tc.get("args") or {}
                if not isinstance(args, dict):
                    continue
                if name == "update_focus" and is_primary_chat:
                    foc = str(args.get("focus") or "").strip('" ')
                    if foc:
                        ev = self._record(
                            dedupe_key=f"{conv_id}:{step_idx}:focus:{tc_i}",
                            kind="focus",
                            actor=actor,
                            summary=foc,
                            created_at=hhmm,
                        )
                        if ev:
                            added.append(ev)
                elif name in ("edit_file", "write_file"):
                    raw_p = str(args.get("Path") or args.get("AbsolutePath") or "").strip('" ')
                    is_in_proj = bool(
                        raw_p
                        and (
                            raw_p.startswith(proj_prefix)
                            or (is_primary_chat and not raw_p.startswith("/"))
                        )
                    )
                    if is_in_proj:
                        touched_this_project = True
                        short_p = raw_p.replace(proj_prefix, "")
                        ev = self._record(
                            dedupe_key=f"{conv_id}:{step_idx}:edit:{tc_i}:{short_p}",
                            kind="edit",
                            actor=actor,
                            summary=f"Edited {Path(short_p).name} ({short_p})",
                            file_path=short_p,
                            created_at=hhmm,
                        )
                        if ev:
                            added.append(ev)
                elif not is_primary_chat and name in ("read_file", "view_file"):
                    raw_p = str(args.get("Path") or args.get("AbsolutePath") or "").strip('" ')
                    if raw_p.startswith(proj_prefix):
                        short_p = raw_p.replace(proj_prefix, "")
                        if match_file_to_step(short_p) is not None:
                            ev = self._record(
                                dedupe_key=f"{conv_id}:{step_idx}:read:{tc_i}:{short_p}",
                                kind="inspect",
                                actor=actor,
                                summary=f"Inspecting {Path(short_p).name}",
                                file_path=short_p,
                                created_at=hhmm,
                            )
                            if ev:
                                added.append(ev)
            reply = str(obj.get("content") or "").strip()
            if reply and (is_primary_chat or touched_this_project):
                first_line = reply.splitlines()[0].strip()
                ev = self._record(
                    dedupe_key=f"{conv_id}:{step_idx}:reply",
                    kind="reply",
                    actor="Antigravity" if is_primary_chat else actor,
                    summary=first_line,
                    created_at=hhmm,
                )
                if ev:
                    added.append(ev)
        return added

    def poll_sync(self) -> list[dict[str, Any]]:
        new_events: list[dict[str, Any]] = []
        now = time.time()

        # 1. Scan active Antigravity transcripts (this conversation + any sibling agent touching ACTIVE_PROJECT_DIR)
        if BRAIN_ROOT_DIR.is_dir():
            candidates: list[Path] = []
            primary = BRAIN_ROOT_DIR / SIDECAR_CONVERSATION_ID / ".system_generated" / "logs" / "transcript.jsonl"
            if primary.is_file():
                candidates.append(primary)
            with contextlib.suppress(OSError):
                for child in BRAIN_ROOT_DIR.iterdir():
                    if child.name == SIDECAR_CONVERSATION_ID or not child.is_dir():
                        continue
                    tp = child / ".system_generated" / "logs" / "transcript.jsonl"
                    if not tp.is_file():
                        continue
                    if (now - tp.stat().st_mtime) > 21_600:
                        continue
                    candidates.append(tp)

            proj_str = str(ACTIVE_PROJECT_DIR)
            for tp in candidates:
                conv_id = tp.parents[2].name
                try:
                    size = tp.stat().st_size
                except OSError:
                    continue
                if conv_id != SIDECAR_CONVERSATION_ID:
                    is_rel = self._relevant_brains.get(conv_id)
                    if is_rel is None or (not is_rel and size != self._transcript_offsets.get(conv_id, -1)):
                        with contextlib.suppress(OSError):
                            with tp.open("rb") as fh:
                                if size > 262_144:
                                    fh.seek(size - 262_144)
                                tail_sample = fh.read().decode("utf-8", errors="replace")
                            is_rel = proj_str in tail_sample
                            self._relevant_brains[conv_id] = is_rel
                    if not is_rel:
                        self._transcript_offsets[conv_id] = size
                        continue

                prev_off = self._transcript_offsets.get(conv_id)
                if prev_off is None:
                    # First boot: read last ~256 KB for primary chat (covers large checkpoints) and ~96 KB for sibling agents
                    boot_window = 262_144 if conv_id == SIDECAR_CONVERSATION_ID else 98_304
                    start_off = max(0, size - boot_window)
                elif size < prev_off:
                    start_off = 0
                elif size == prev_off:
                    continue
                else:
                    start_off = prev_off

                try:
                    with tp.open("rb") as fh:
                        fh.seek(start_off)
                        chunk = fh.read().decode("utf-8", errors="replace")
                    self._transcript_offsets[conv_id] = size
                    lines = chunk.splitlines()
                    if start_off > 0 and prev_off is None and lines:
                        lines = lines[1:]
                    for ln in lines:
                        if ln.strip():
                            new_events.extend(self._parse_transcript_line(conv_id, ln))
                except OSError:
                    pass

        # 2. Check latest git commit on ACTIVE_PROJECT_DIR (catches Devin / CLI / other agents committing)
        try:
            git_out = subprocess.check_output(
                ["git", "log", "-1", "--format=%h|%an|%s"],
                cwd=str(ACTIVE_PROJECT_DIR),
                stderr=subprocess.DEVNULL,
                text=True,
                timeout=2.5,
            ).strip()
            if git_out:
                sha, author, subj = (git_out.split("|", 2) + ["", ""])[:3]
                if self._last_git_head is None:
                    self._last_git_head = sha
                    self._record(
                        dedupe_key=f"git:{sha}",
                        kind="git",
                        actor=author or "git",
                        summary=f"{sha} · {subj}",
                    )
                elif sha != self._last_git_head:
                    self._last_git_head = sha
                    ev = self._record(
                        dedupe_key=f"git:{sha}",
                        kind="git",
                        actor=author or "git",
                        summary=f"{sha} · {subj}",
                    )
                    if ev:
                        new_events.append(ev)
        except Exception:
            pass

        # 3. Watch workspace source file touches (.kt, .xml, .html) across any agent
        current_mtimes: dict[str, int] = {}
        for ext in ("*.kt", "*.html"):
            for fp in ACTIVE_PROJECT_DIR.rglob(ext):
                s = str(fp)
                if "/build/" in s or "/.gradle/" in s or "/.venv" in s or "/state/" in s:
                    continue
                with contextlib.suppress(OSError):
                    st = fp.stat().st_mtime_ns
                    rel = str(fp.relative_to(ACTIVE_PROJECT_DIR))
                    current_mtimes[rel] = st
                    if self._initialized_files:
                        old = self._file_mtimes.get(rel)
                        if old is not None and st > old:
                            ev = self._record(
                                dedupe_key=f"file:{rel}:{st // 1_000_000_000}",
                                kind="file",
                                actor="Workspace",
                                summary=f"Updated {fp.name}",
                                file_path=rel,
                            )
                            if ev:
                                new_events.append(ev)
        self._file_mtimes = current_mtimes
        self._initialized_files = True
        return new_events


cognizance_tracker = CognizanceTracker()


def _finalize_comment_in_store(
    step_id: str,
    comment_id: str,
    *,
    status: str,
    thoughts: str = "",
    tools: list[dict[str, Any]] | None = None,
    reply: str = "",
    error: str | None = None,
    usage: dict[str, Any] | None = None,
    backend: str | None = None,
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
            if backend:
                item["agentBackend"] = backend
            item["completedAt"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
            break
    save_persisted_state(review_store)


if str(REPO_ROOT / "tools" / "journey-review") not in sys.path:
    sys.path.insert(0, str(REPO_ROOT / "tools" / "journey-review"))

from agent_backends import MultiSdkReviewEngine  # noqa: E402
from mcp_app_server import build_self_contained_mcp_html, create_human_review_mcp_server  # noqa: E402

agy_engine = MultiSdkReviewEngine(
    repo_root=REPO_ROOT,
    state_dir=STATE_DIR,
    get_active_project_dir=lambda: ACTIVE_PROJECT_DIR,
    detect_gcp_project=detect_gcp_project,
    universal_instructions=UNIVERSAL_SYSTEM_INSTRUCTIONS,
    aiclipstudio_instructions=AICLIPSTUDIO_DOMAIN_INSTRUCTIONS,
    rerender_fn=lambda reason: preview_orchestrator.render_all(reason=reason),
    publish_event=event_bus.publish,
    lookup_composable_fn=lookup_composable_at_percent,
    format_cognizance_fn=cognizance_tracker.format_for_agent_prompt,
    latest_kotlin_mtime_fn=latest_kotlin_mtime_ns,
    finalize_comment_fn=_finalize_comment_in_store,
)
# Pre-compute auth mode string without blocking startup
agy_engine._build_config()


# ============================================================================
# Background File Watcher for Live Hot-Reload Without Page Refresh
# ============================================================================

AGY_USER_CONFIG_PATH = Path(os.path.expanduser("~/.gemini/config/config.json"))


async def background_live_watcher() -> None:
    await asyncio.to_thread(cognizance_tracker.poll_sync)
    last_kt_mtime = await asyncio.to_thread(latest_kotlin_mtime_ns)
    last_png_versions = await asyncio.to_thread(collect_preview_versions)
    last_agy_cfg_mtime = AGY_USER_CONFIG_PATH.stat().st_mtime_ns if AGY_USER_CONFIG_PATH.is_file() else 0
    index_html_path = REVIEW_DIR / "index.html"
    last_index_html_mtime = index_html_path.stat().st_mtime_ns if index_html_path.is_file() else 0
    pending_kt_change_since: float | None = None

    while True:
        await asyncio.sleep(1.2)
        try:
            # 0a. Watch index.html for live UI updates so open sidecar panels hot-reload automatically
            if index_html_path.is_file():
                with contextlib.suppress(OSError):
                    html_mtime = index_html_path.stat().st_mtime_ns
                    if html_mtime > last_index_html_mtime:
                        last_index_html_mtime = html_mtime
                        await event_bus.publish("ui_html_updated", {"mtimeNs": html_mtime})

            # 0b. Watch ~/.gemini/config/config.json for live Antigravity theme switches (read-only)
            if AGY_USER_CONFIG_PATH.is_file():
                with contextlib.suppress(OSError):
                    cfg_mtime = AGY_USER_CONFIG_PATH.stat().st_mtime_ns
                    if cfg_mtime > last_agy_cfg_mtime:
                        last_agy_cfg_mtime = cfg_mtime
                        theme_payload = await asyncio.to_thread(read_antigravity_ide_theme_fallback, True)
                        await event_bus.publish("theme_updated", theme_payload)

            # 0b. Poll live Antigravity chat & sibling agent file/git cognizance
            cog_events = await asyncio.to_thread(cognizance_tracker.poll_sync)
            for cev in cog_events:
                await event_bus.publish("cognizance_event", {"event": cev})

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
# Antigravity Theme Sync + USB Physical ADB Mirror + LimRun Cloud Android API
# ============================================================================

def _load_env_key_from_files(var_name: str) -> str:
    val = os.environ.get(var_name, "").strip()
    if val:
        return val
    for candidate in (Path(os.path.expanduser("~/trap/.env")), REPO_ROOT / ".env"):
        if not candidate.is_file():
            continue
        with contextlib.suppress(OSError):
            for raw in candidate.read_text(encoding="utf-8").splitlines():
                line = raw.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                k, v = line.split("=", 1)
                if k.strip() == var_name:
                    cleaned = v.strip().strip('"').strip("'")
                    if cleaned:
                        return cleaned
    return ""


def _seed_to_css_vars(seed: dict[str, Any]) -> dict[str, str]:
    out: dict[str, str] = {}
    if isinstance(seed.get("background"), str) and seed["background"]:
        out["--background"] = seed["background"]
    if isinstance(seed.get("foregroundOverride"), str) and seed["foregroundOverride"]:
        out["--foreground"] = seed["foregroundOverride"]
    if isinstance(seed.get("primary"), str) and seed["primary"]:
        out["--primary"] = seed["primary"]
    if isinstance(seed.get("primaryForegroundOverride"), str) and seed["primaryForegroundOverride"]:
        out["--primary-foreground"] = seed["primaryForegroundOverride"]
    if isinstance(seed.get("codeForegroundOverride"), str) and seed["codeForegroundOverride"]:
        out["--link"] = seed["codeForegroundOverride"]
    return out


def read_antigravity_ide_theme_fallback(prefer_disk_config: bool = False) -> dict[str, Any]:
    """Dynamically reads live Antigravity theme colors from host postMessage sync or ~/.gemini/config/config.json (read-only)."""
    cfg_mtime_s = 0.0
    disk_theme: dict[str, Any] | None = None
    if AGY_USER_CONFIG_PATH.is_file():
        with contextlib.suppress(Exception):
            cfg_mtime_s = AGY_USER_CONFIG_PATH.stat().st_mtime
            raw_cfg = json.loads(AGY_USER_CONFIG_PATH.read_text(encoding="utf-8"))
            us = raw_cfg.get("userSettings") or {}
            mode_raw = str(us.get("themeMode") or "THEME_MODE_DARK").upper()
            dark_vars = _seed_to_css_vars(us.get("customThemeSeedsDark") or {})
            light_vars = _seed_to_css_vars(us.get("customThemeSeedsLight") or {})
            if "LIGHT" in mode_raw:
                disk_theme = {
                    "theme": "light",
                    "themeMode": "light",
                    "source": "antigravity_config_json",
                    "cssVariables": light_vars,
                    "darkVariables": dark_vars,
                    "lightVariables": light_vars,
                }
            elif "SYSTEM" in mode_raw or "AUTO" in mode_raw:
                disk_theme = {
                    "theme": "dark",
                    "themeMode": "system",
                    "source": "antigravity_config_json",
                    "cssVariables": dark_vars,
                    "darkVariables": dark_vars,
                    "lightVariables": light_vars,
                }
            else:
                disk_theme = {
                    "theme": "dark",
                    "themeMode": "dark",
                    "source": "antigravity_config_json",
                    "cssVariables": dark_vars,
                    "darkVariables": dark_vars,
                    "lightVariables": light_vars,
                }

    saved = review_store.get("hostTheme")
    if (
        not prefer_disk_config
        and isinstance(saved, dict)
        and saved.get("cssVariables")
        and float(saved.get("updatedEpoch") or 0.0) >= cfg_mtime_s
    ):
        return saved
    if disk_theme is not None:
        return disk_theme
    if isinstance(saved, dict) and saved.get("cssVariables"):
        return saved
    return {"theme": "dark", "themeMode": "dark", "source": "default", "cssVariables": {}}


def list_physical_adb_devices() -> list[dict[str, Any]]:
    """Lists real physical USB / Wi-Fi ADB Android devices (strictly excluding local emulators per Law 4)."""
    adb_bin = shutil.which("adb") or "/opt/homebrew/bin/adb"
    if not Path(adb_bin).is_file():
        return []
    try:
        out = subprocess.check_output(
            [adb_bin, "devices", "-l"],
            stderr=subprocess.DEVNULL,
            text=True,
            timeout=3.5,
        )
    except Exception:
        return []
    devices: list[dict[str, Any]] = []
    for raw in out.splitlines()[1:]:
        line = raw.strip()
        if not line:
            continue
        parts = line.split()
        if len(parts) < 2:
            continue
        serial, state = parts[0], parts[1]
        if serial.startswith("emulator-"):
            continue
        meta: dict[str, str] = {}
        for tok in parts[2:]:
            if ":" in tok:
                k, v = tok.split(":", 1)
                meta[k] = v
        model = meta.get("model", serial).replace("_", " ")
        devices.append(
            {
                "kind": "usb",
                "serial": serial,
                "state": state,
                "online": state == "device",
                "model": model,
                "product": meta.get("product", ""),
                "transport": "usb" if "usb" in meta else "wifi",
            }
        )
    return devices


class DeviceHubMirrorBridge:
    """Connects to or launches `android sidecar run device-hub` on loopback for 60 FPS WebCodecs USB mirroring."""

    def __init__(self) -> None:
        self._lock = asyncio.Lock()
        self._proc: subprocess.Popen[str] | None = None
        self._port: int | None = None

    def _probe_port(self, port: int) -> bool:
        try:
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/api/status", timeout=1.2) as resp:
                if resp.status == 200:
                    data = json.loads(resp.read().decode("utf-8"))
                    return data.get("status") == "ok"
        except Exception:
            return False
        return False

    def _discover_existing_port(self) -> int | None:
        if self._port and self._probe_port(self._port):
            return self._port
        log_path = Path(
            os.path.expanduser("~/.gemini/jetski/sidecar_data/android-cli/device-hub/logs/sidecar.log")
        )
        if log_path.is_file():
            with contextlib.suppress(OSError):
                tail = log_path.read_text(encoding="utf-8", errors="replace")[-8192:]
                matches = re.findall(r"Device Hub listening on http://localhost:(\d+)", tail)
                if matches:
                    p = int(matches[-1])
                    if self._probe_port(p):
                        self._port = p
                        return p
        return None

    def _find_android_cli(self) -> str | None:
        found = shutil.which("android")
        if found:
            return found
        fallback = Path(os.path.expanduser("~/.local/bin/android"))
        return str(fallback) if fallback.is_file() else None

    async def ensure_port(self) -> int:
        existing = await asyncio.to_thread(self._discover_existing_port)
        if existing:
            return existing
        async with self._lock:
            existing = await asyncio.to_thread(self._discover_existing_port)
            if existing:
                return existing
            android_bin = self._find_android_cli()
            if not android_bin:
                raise RuntimeError("Android CLI (`~/.local/bin/android`) is not installed for 60 FPS USB mirroring.")
            with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
                s.bind(("127.0.0.1", 0))
                port = int(s.getsockname()[1])
            env = os.environ.copy()
            env["ANTIGRAVITY_SIDECAR_WEB_PORT"] = str(port)
            self._proc = subprocess.Popen(
                [android_bin, "sidecar", "run", "device-hub"],
                env=env,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                text=True,
            )
            deadline = time.time() + 10.0
            while time.time() < deadline:
                if await asyncio.to_thread(self._probe_port, port):
                    self._port = port
                    return port
                await asyncio.sleep(0.25)
            raise RuntimeError("Timed out starting Android Device Hub mirror sidecar.")

    def shutdown(self) -> None:
        if self._proc is not None:
            with contextlib.suppress(Exception):
                self._proc.terminate()
                self._proc.wait(timeout=3)
            self._proc = None
            self._port = None


device_hub_bridge = DeviceHubMirrorBridge()


class LimrunCloudManager:
    """Manages remote cloud Android instances via LimRun CLI/API without ever exposing LIM_API_KEY or admin token."""

    def find_lim_cli(self) -> str | None:
        found = shutil.which("lim")
        if found:
            return found
        nvm_root = Path(os.path.expanduser("~/.nvm/versions/node"))
        if nvm_root.is_dir():
            candidates = sorted(nvm_root.glob("*/bin/lim"), reverse=True)
            if candidates:
                return str(candidates[0])
        return None

    def api_key(self) -> str:
        return _load_env_key_from_files("LIM_API_KEY")

    def is_configured(self) -> bool:
        if not self.find_lim_cli():
            return False
        if self.api_key():
            return True
        cfg = Path(os.path.expanduser("~/.config/lim/config.json"))
        return cfg.is_file()

    def _env(self) -> dict[str, str]:
        env = os.environ.copy()
        key = self.api_key()
        if key:
            env["LIM_API_KEY"] = key
        lim_bin = self.find_lim_cli()
        if lim_bin:
            bin_dir = str(Path(lim_bin).parent)
            env["PATH"] = f"{bin_dir}:{env.get('PATH', '')}"
        return env

    def _sanitize_instance(self, inst: dict[str, Any]) -> dict[str, Any]:
        meta = inst.get("metadata") or {}
        spec = inst.get("spec") or {}
        status = inst.get("status") or {}
        inst_id = meta.get("id") or inst.get("id") or ""
        api_url = status.get("apiUrl") or ""
        ws_url = status.get("endpointWebSocketUrl") or ""
        if not ws_url and api_url:
            ws_url = re.sub(r"^http", "ws", api_url.rstrip("/")) + "/ws"
        # Use restricted streamToken for browser WebRTC streaming; fall back to token only if streamToken omitted
        stream_tok = status.get("streamToken") or status.get("token") or ""
        return {
            "kind": "limrun",
            "id": inst_id,
            "displayName": meta.get("displayName") or f"LimRun Android ({inst_id[-6:]})",
            "state": status.get("state") or inst.get("state") or "unknown",
            "region": spec.get("region") or "",
            "endpointWebSocketUrl": ws_url,
            "streamToken": stream_tok,
            "signedStreamUrl": status.get("signedStreamUrl") or "",
        }

    def list_instances_sync(self) -> list[dict[str, Any]]:
        lim_bin = self.find_lim_cli()
        if not lim_bin or not self.is_configured():
            return []
        try:
            out = subprocess.check_output(
                [lim_bin, "android", "list", "--json", "--quiet"],
                env=self._env(),
                stderr=subprocess.DEVNULL,
                text=True,
                timeout=8.0,
            ).strip()
            if not out:
                return []
            raw_list = json.loads(out)
            if not isinstance(raw_list, list):
                return []
            results: list[dict[str, Any]] = []
            for item in raw_list:
                if not isinstance(item, dict):
                    continue
                san = self._sanitize_instance(item)
                if san["state"] in ("terminating", "terminated"):
                    continue
                # Fetch full get --json if list omitted streamToken/endpointWebSocketUrl
                if san["id"] and (not san["endpointWebSocketUrl"] or not san["streamToken"]):
                    full = self.get_instance_sync(san["id"])
                    if full:
                        san = full
                results.append(san)
            return results
        except Exception as exc:
            logger.warning("LimRun list failed: %s", exc)
            return []

    def get_instance_sync(self, instance_id: str) -> dict[str, Any] | None:
        lim_bin = self.find_lim_cli()
        if not lim_bin:
            return None
        try:
            out = subprocess.check_output(
                [lim_bin, "android", "get", instance_id, "--json", "--quiet", "--no-create"],
                env=self._env(),
                stderr=subprocess.DEVNULL,
                text=True,
                timeout=8.0,
            ).strip()
            return self._sanitize_instance(json.loads(out)) if out else None
        except Exception:
            return None

    def create_instance_sync(self, os_version: str = "15", model: str = "phone") -> dict[str, Any]:
        lim_bin = self.find_lim_cli()
        if not lim_bin:
            raise RuntimeError("`lim` CLI not found on this machine.")
        if not self.is_configured():
            raise RuntimeError("LIM_API_KEY is not configured in ~/trap/.env or environment.")
        cmd = [
            lim_bin,
            "android",
            "create",
            "--no-open",
            "--no-connect",
            "--os-version",
            os_version if os_version in ("14", "15") else "15",
            "--model",
            model if model in ("phone", "tablet") else "phone",
            "--inactivity-timeout",
            "15m",
            "--display-name",
            f"Human Review ({ACTIVE_PROJECT_DIR.name})",
            "--label",
            "app=human-review-panel",
            "--reuse-if-exists",
            "--json",
            "--quiet",
        ]
        proc = subprocess.run(
            cmd,
            env=self._env(),
            capture_output=True,
            text=True,
            timeout=90.0,
        )
        if proc.returncode != 0:
            err = (proc.stderr or proc.stdout or "lim android create failed").strip()
            raise RuntimeError(err)
        raw = json.loads(proc.stdout.strip())
        return self._sanitize_instance(raw)

    def delete_instance_sync(self, instance_id: str) -> None:
        lim_bin = self.find_lim_cli()
        if not lim_bin:
            return
        subprocess.run(
            [lim_bin, "android", "delete", instance_id, "--quiet"],
            env=self._env(),
            capture_output=True,
            text=True,
            timeout=15.0,
        )


limrun_manager = LimrunCloudManager()


# ============================================================================
# FastAPI Routes
# ============================================================================

_watcher_task: asyncio.Task[None] | None = None
_shutting_down: bool = False


def _write_plugin_runtime_info() -> None:
    if not IS_SIDECAR_MODE:
        return
    with contextlib.suppress(OSError):
        PLUGIN_RUNTIME_FILE.parent.mkdir(parents=True, exist_ok=True)
        PLUGIN_RUNTIME_FILE.write_text(
            json.dumps(
                {
                    "name": "human-review-panel",
                    "url": f"http://127.0.0.1:{SERVER_LISTEN_PORT}",
                    "port": SERVER_LISTEN_PORT,
                    "pid": os.getpid(),
                    "sidecar": IS_SIDECAR_MODE,
                    "started_at": int(time.time() * 1000),
                }
            ),
            encoding="utf-8",
        )


mcp_server, mcp_starlette_app = create_human_review_mcp_server(
    {
        "review_dir": REVIEW_DIR,
        "snapshots_dir": SNAPSHOTS_DIR,
        "review_store": review_store,
        "save_persisted_state": save_persisted_state,
        "event_bus": event_bus,
        "review_engine": agy_engine,
        "preview_orchestrator": preview_orchestrator,
        "cognizance_tracker": cognizance_tracker,
        "limrun_manager": limrun_manager,
        "get_active_project_dir": lambda: ACTIVE_PROJECT_DIR,
        "get_active_gradle_ref": lambda: ACTIVE_GRADLE_REFERENCE,
        "get_journey_steps": lambda: JOURNEY_STEPS,
        "get_server_port": lambda: SERVER_LISTEN_PORT,
        "configure_active_project": configure_active_project,
        "collect_preview_versions": collect_preview_versions,
        "discover_sidecar_url": discover_compose_preview_sidecar_url,
        "resolve_preview_png_path": resolve_preview_png_path,
        "resolve_preview_bounds_path": resolve_preview_bounds_path,
        "lookup_composable": lookup_composable_at_percent,
        "list_physical_adb_devices": list_physical_adb_devices,
        "read_ide_theme": read_antigravity_ide_theme_fallback,
    }
)


@asynccontextmanager
async def _app_lifespan(_fapp: FastAPI) -> AsyncIterator[None]:
    global _watcher_task, _shutting_down
    _shutting_down = False
    ensure_dirs()
    configure_active_project(ACTIVE_PROJECT_DIR)
    _write_plugin_runtime_info()
    await asyncio.to_thread(mirror_static_screens)
    _watcher_task = asyncio.create_task(background_live_watcher())
    try:
        async with mcp_starlette_app.router.lifespan_context(mcp_starlette_app):
            yield
    finally:
        _shutting_down = True
        if _watcher_task is not None:
            _watcher_task.cancel()
        device_hub_bridge.shutdown()
        await agy_engine.shutdown()


app = FastAPI(title="Universal Android Human Review Panel, Sidecar & MCP App", lifespan=_app_lifespan)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
    expose_headers=["mcp-session-id"],
)


@app.middleware("http")
async def _mcp_bearer_auth_guard(request: Request, call_next: Any) -> Any:
    required_token = os.environ.get("MCP_AUTH_TOKEN", "").strip()
    if required_token and request.url.path.startswith("/mcp"):
        auth_hdr = request.headers.get("authorization", "")
        query_tok = request.query_params.get("token", "")
        if auth_hdr != f"Bearer {required_token}" and query_tok != required_token:
            return JSONResponse({"error": "Unauthorized MCP client"}, status_code=401)
    return await call_next(request)


for _mcp_route in mcp_starlette_app.routes:
    app.router.routes.append(_mcp_route)


class AnnotationSetPayload(BaseModel):
    stepId: str
    side: str = "current"
    items: list[dict[str, Any]] = Field(default_factory=list)


class DrawCanvasPayload(BaseModel):
    items: list[dict[str, Any]] = Field(default_factory=list)


class ProjectSwitchPayload(BaseModel):
    projectDir: str


class HostThemeSyncPayload(BaseModel):
    theme: str = "dark"
    cssVariables: dict[str, str] = Field(default_factory=dict)


class UsbAdbInputPayload(BaseModel):
    kind: str  # "tap" | "swipe" | "key" | "text"
    x1: int = 0
    y1: int = 0
    x2: int = 0
    y2: int = 0
    durationMs: int = 180
    keyCode: int | str = 4
    text: str = ""


class LimrunCreatePayload(BaseModel):
    osVersion: str = "15"
    model: str = "phone"


class AgentBackendSelectPayload(BaseModel):
    backend: str = "auto"
    hostClient: str | None = None


class CommentSubmitPayload(BaseModel):
    text: str
    side: str = "current"
    annotations: list[dict[str, Any]] = Field(default_factory=list)
    annotatedImageDataUrl: str | None = None
    runAntigravity: bool = True
    suggestedFixId: str | None = None
    agentBackend: str | None = None
    hostClient: str | None = None
    hostSupportsChat: bool = False


@app.get("/mcp-app.html")
async def serve_mcp_app_bundle_html() -> Response:
    return Response(
        content=build_self_contained_mcp_html(REVIEW_DIR),
        media_type="text/html; charset=utf-8",
        headers={"Cache-Control": "no-store"},
    )


@app.get("/")
async def serve_index() -> FileResponse:
    return FileResponse(
        REVIEW_DIR / "index.html",
        media_type="text/html; charset=utf-8",
        headers={"Cache-Control": "no-store"},
    )


@app.get("/screens/{filename}")
async def serve_static_screen(filename: str) -> FileResponse:
    target = SCREENS_MIRROR_DIR / filename
    if not target.is_file():
        raise HTTPException(status_code=404, detail="Screen image not found")
    return FileResponse(target, media_type="image/png", headers={"Cache-Control": "no-cache"})


@app.get("/preload.js")
async def serve_antigravity_sidecar_preload(request: Request) -> Response:
    """Serves Antigravity's official sidecar_sdk/preload.js when running inside an Antigravity sidecar/frame."""
    sec_dest = request.headers.get("sec-fetch-dest", "").lower()
    if IS_SIDECAR_MODE or sec_dest in ("iframe", "embed", "webview"):
        app_data = os.environ.get("ANTIGRAVITY_APP_DATA_DIR") or os.path.expanduser("~/.gemini/antigravity")
        preload_path = Path(app_data) / "lib" / "node_modules" / "sidecar_sdk" / "preload.js"
        if preload_path.is_file():
            return Response(
                content=preload_path.read_text(encoding="utf-8"),
                media_type="application/javascript; charset=utf-8",
                headers={"Cache-Control": "no-store"},
            )
    return Response(
        content="/* standalone browser mode: sidecar_sdk preload not active */\n",
        media_type="application/javascript; charset=utf-8",
    )


@app.post("/_sidecar/{action}")
async def handle_antigravity_sidecar_agentapi(action: str, request: Request) -> JSONResponse:
    """Implements official sidecar_sdk /_sidecar/* endpoints via ANTIGRAVITY_AGENTAPI_EXE."""
    ui_tok = os.environ.get("ANTIGRAVITY_SIDECAR_UI_TOKEN")
    if ui_tok:
        provided = request.headers.get("x-sidecar-token") or request.query_params.get("token")
        if provided != ui_tok:
            raise HTTPException(status_code=401, detail="unauthorized")
    body = await request.json() if await request.body() else {}
    exe = os.environ.get("ANTIGRAVITY_AGENTAPI_EXE") or "agentapi"
    prefix = ["agentapi"] if os.environ.get("ANTIGRAVITY_AGENTAPI_EXE") else []
    env = os.environ.copy()
    if body.get("projectId"):
        env["ANTIGRAVITY_PROJECT_ID"] = str(body["projectId"])
    if action == "send-message":
        args = [*prefix, "send-message"]
        if body.get("title"):
            args.extend(["--title", str(body["title"])])
        args.extend([str(body.get("conversationId") or ""), str(body.get("message") or "")])
    elif action == "new-conversation":
        args = [*prefix, "new-conversation", "--model", str(body.get("model") or "flash"), str(body.get("message") or "")]
    elif action == "get-conversation-metadata":
        args = [*prefix, "get-conversation-metadata", str(body.get("conversationId") or "")]
    else:
        raise HTTPException(status_code=404, detail=f"Unknown sidecar action {action}")
    try:
        out = await asyncio.to_thread(
            subprocess.check_output,
            [exe, *args],
            env=env,
            text=True,
            timeout=15.0,
        )
        return JSONResponse(json.loads(out.strip()) if out.strip() else {})
    except Exception as exc:
        return JSONResponse({"error": str(exc)}, status_code=502)


@app.get("/vendor/{filename}")
async def serve_vendor_module(filename: str) -> FileResponse:
    if "/" in filename or ".." in filename:
        raise HTTPException(status_code=400, detail="Invalid filename")
    target = VENDOR_DIR / filename
    if not target.is_file():
        raise HTTPException(status_code=404, detail="Vendor asset not found")
    return FileResponse(
        target,
        media_type="application/javascript; charset=utf-8",
        headers={"Cache-Control": "no-store"},
    )


@app.get("/api/status")
async def get_sidecar_status() -> JSONResponse:
    return JSONResponse(
        {
            "status": "ok",
            "port": SERVER_LISTEN_PORT,
            "isSidecar": IS_SIDECAR_MODE,
            "projectDir": str(ACTIVE_PROJECT_DIR),
            "projectName": ACTIVE_PROJECT_DIR.name,
        }
    )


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


def detect_embedded_browser_from_request(request: Request) -> str:
    if IS_SIDECAR_MODE:
        return "antigravity"
    ua = request.headers.get("user-agent", "")
    sec_dest = request.headers.get("sec-fetch-dest", "").lower()
    sec_ch_ua = request.headers.get("sec-ch-ua", "")
    if sec_dest in ("iframe", "embed", "webview") or re.search(
        r"\b(Antigravity|Electron|VSCode)\b", ua, flags=re.IGNORECASE
    ):
        return "antigravity"
    if (
        "HeadlessChrome" not in ua
        and "Chromium" in sec_ch_ua
        and not any(
            brand in sec_ch_ua
            for brand in ("Google Chrome", "Microsoft Edge", "Brave", "Opera", "Vivaldi")
        )
    ):
        return "antigravity_chromium"
    return "external"


@app.get("/api/journey")
async def get_journey_state(request: Request) -> JSONResponse:
    sidecar_url = await asyncio.to_thread(discover_compose_preview_sidecar_url)
    versions = await asyncio.to_thread(collect_preview_versions)
    return JSONResponse(
        {
            "liveServer": True,
            "serverPort": SERVER_LISTEN_PORT,
            "isSidecar": IS_SIDECAR_MODE,
            "detectedHostHint": detect_embedded_browser_from_request(request),
            "syncedTheme": read_antigravity_ide_theme_fallback(),
            "projectDir": str(ACTIVE_PROJECT_DIR),
            "projectName": ACTIVE_PROJECT_DIR.name,
            "gradleReference": ACTIVE_GRADLE_REFERENCE,
            "sidecarConnected": bool(sidecar_url),
            "sidecarUrl": sidecar_url,
            "antigravityAuth": agy_engine.auth_mode,
            "agentBackends": agy_engine.get_backends_catalog(),
            "activeStepId": agy_engine.active_step_id,
            "isRendering": preview_orchestrator.is_rendering,
            "eventSeq": event_bus.current_seq,
            "versions": versions,
            "steps": JOURNEY_STEPS,
            "annotations": review_store.get("annotations", {}),
            "comments": review_store.get("comments", {}),
            "appliedFixes": review_store.get("appliedFixes", []),
            "drawCanvas": review_store.get("drawCanvas", []),
            "cognizance": cognizance_tracker.recent_events(limit=18),
        }
    )


@app.get("/api/cognizance")
async def get_cognizance() -> JSONResponse:
    await asyncio.to_thread(cognizance_tracker.poll_sync)
    return JSONResponse(
        {
            "projectDir": str(ACTIVE_PROJECT_DIR),
            "projectName": ACTIVE_PROJECT_DIR.name,
            "events": cognizance_tracker.recent_events(limit=24),
        }
    )


@app.get("/api/project")
async def get_active_project() -> JSONResponse:
    return JSONResponse(
        {
            "projectDir": str(ACTIVE_PROJECT_DIR),
            "projectName": ACTIVE_PROJECT_DIR.name,
            "gradleReference": ACTIVE_GRADLE_REFERENCE,
            "stepCount": len(JOURNEY_STEPS),
        }
    )


@app.post("/api/project")
async def switch_active_project(payload: ProjectSwitchPayload) -> JSONResponse:
    try:
        info = await asyncio.to_thread(configure_active_project, Path(payload.projectDir))
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    await agy_engine.shutdown()
    agy_engine._build_config()
    await event_bus.publish("project_changed", {**info, "steps": JOURNEY_STEPS})
    if ALL_FQNS and not preview_orchestrator.is_rendering:
        asyncio.create_task(preview_orchestrator.render_all(reason="project_switched"))
    return JSONResponse({"ok": True, **info, "steps": JOURNEY_STEPS})


@app.get("/api/draw")
async def get_draw_canvas() -> JSONResponse:
    return JSONResponse({"items": review_store.get("drawCanvas", [])})


@app.put("/api/draw")
async def save_draw_canvas(payload: DrawCanvasPayload) -> JSONResponse:
    review_store["drawCanvas"] = payload.items
    save_persisted_state(review_store)
    await event_bus.publish("draw_updated", {"count": len(payload.items)})
    return JSONResponse({"ok": True, "count": len(payload.items)})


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
    if step_id == "_draw":
        step = {
            "id": "_draw",
            "step": 0,
            "shortTitle": "DRAW",
            "title": "Freeform DRAW Canvas Sketch",
            "sourceFile": str(ACTIVE_PROJECT_DIR),
            "previewFile": str(ACTIVE_PROJECT_DIR),
            "currentFqn": "",
            "proposedFqn": None,
        }
    else:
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

    eff_backend, eff_reason = agy_engine.resolve_effective_backend(
        requested=payload.agentBackend,
        host_client=payload.hostClient,
        host_supports_chat=payload.hostSupportsChat,
    )
    record: dict[str, Any] = {
        "id": comment_id,
        "stepId": step_id,
        "side": payload.side,
        "text": text,
        "annotations": payload.annotations,
        "suggestedFixId": payload.suggestedFixId,
        "hasSnapshot": snapshot_path is not None,
        "createdAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "agentBackend": eff_backend,
        "agentBackendReason": eff_reason,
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

    host_delegate_prompt: str | None = None
    if payload.runAntigravity and eff_backend == "host_chat":
        snap_note = f"\nAnnotated frame saved at: `{snapshot_path}`" if snapshot_path else ""
        host_delegate_prompt = (
            f"[Human Review Panel Feedback]\n{agy_engine.build_turn_prompt(step, record)}{snap_note}\n\n"
            "After making any Kotlin UI changes, call `rerender_compose_previews` so the Human Review Panel refreshes live."
        )

    if payload.runAntigravity:
        asyncio.create_task(
            agy_engine.run_comment_turn(
                step=step,
                comment_record=record,
                snapshot_path=snapshot_path,
                requested_backend=payload.agentBackend,
                host_client=payload.hostClient,
                host_supports_chat=payload.hostSupportsChat,
            )
        )

    return JSONResponse(
        {
            "ok": True,
            "comment": record,
            "effectiveBackend": eff_backend,
            "resolutionReason": eff_reason,
            "hostDelegatePrompt": host_delegate_prompt,
        }
    )


@app.get("/api/agent/backends")
async def get_agent_backends(host_client: str = "") -> JSONResponse:
    return JSONResponse(agy_engine.get_backends_catalog(host_client or None))


@app.put("/api/agent/backends")
async def set_agent_backend(payload: AgentBackendSelectPayload) -> JSONResponse:
    try:
        cat = agy_engine.set_selected_backend(payload.backend, payload.hostClient)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    await event_bus.publish("agent_backend_changed", cat)
    return JSONResponse({"ok": True, "agentBackends": cat, "antigravityAuth": agy_engine.auth_mode})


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


@app.get("/api/theme")
async def get_synced_theme() -> JSONResponse:
    return JSONResponse(read_antigravity_ide_theme_fallback())


@app.put("/api/theme")
async def save_synced_theme(payload: HostThemeSyncPayload) -> JSONResponse:
    clean_vars = {
        k: v
        for k, v in (payload.cssVariables or {}).items()
        if isinstance(k, str) and k.startswith("--") and isinstance(v, str) and len(v) <= 240
    }
    record = {
        "theme": "light" if payload.theme == "light" else "dark",
        "source": "host_postmessage",
        "cssVariables": clean_vars,
        "updatedEpoch": time.time(),
        "updatedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
    }
    review_store["hostTheme"] = record
    save_persisted_state(review_store)
    await event_bus.publish("theme_updated", record)
    return JSONResponse({"ok": True, "count": len(clean_vars), "theme": record["theme"]})


@app.get("/api/remote/devices")
async def get_remote_devices() -> JSONResponse:
    usb_task = asyncio.to_thread(list_physical_adb_devices)
    lim_task = asyncio.to_thread(limrun_manager.list_instances_sync)
    usb_devices, lim_instances = await asyncio.gather(usb_task, lim_task)
    return JSONResponse(
        {
            "usbDevices": usb_devices,
            "limrunInstances": lim_instances,
            "limrunConfigured": limrun_manager.is_configured(),
        }
    )


@app.post("/api/remote/limrun/create")
async def create_limrun_android_instance(payload: LimrunCreatePayload) -> JSONResponse:
    try:
        inst = await asyncio.to_thread(
            limrun_manager.create_instance_sync,
            payload.osVersion,
            payload.model,
        )
    except Exception as exc:
        raise HTTPException(status_code=500, detail=str(exc)) from exc
    await event_bus.publish("remote_devices_changed", {"created": inst["id"]})
    return JSONResponse({"ok": True, "instance": inst})


@app.delete("/api/remote/limrun/{instance_id}")
async def delete_limrun_android_instance(instance_id: str) -> JSONResponse:
    if not re.match(r"^[A-Za-z0-9_-]+$", instance_id):
        raise HTTPException(status_code=400, detail="Invalid instance ID")
    await asyncio.to_thread(limrun_manager.delete_instance_sync, instance_id)
    await event_bus.publish("remote_devices_changed", {"deleted": instance_id})
    return JSONResponse({"ok": True, "deleted": instance_id})


@app.get("/api/remote/usb-screenshot/{serial}")
async def capture_usb_device_screenshot(serial: str) -> Response:
    if serial.startswith("emulator-") or not re.match(r"^[A-Za-z0-9._:-]+$", serial):
        raise HTTPException(status_code=400, detail="Only physical ADB devices are permitted (Law 4)")
    adb_bin = shutil.which("adb") or "/opt/homebrew/bin/adb"
    try:
        png_bytes = await asyncio.to_thread(
            subprocess.check_output,
            [adb_bin, "-s", serial, "exec-out", "screencap", "-p"],
            timeout=6.0,
        )
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"ADB screencap failed: {exc}") from exc
    return Response(content=png_bytes, media_type="image/png", headers={"Cache-Control": "no-store"})


@app.post("/api/remote/usb-input/{serial}")
async def send_usb_adb_input(serial: str, payload: UsbAdbInputPayload) -> JSONResponse:
    if serial.startswith("emulator-") or not re.match(r"^[A-Za-z0-9._:-]+$", serial):
        raise HTTPException(status_code=400, detail="Only physical ADB devices are permitted (Law 4)")
    adb_bin = shutil.which("adb") or "/opt/homebrew/bin/adb"
    if payload.kind == "tap":
        cmd = [adb_bin, "-s", serial, "shell", "input", "tap", str(payload.x1), str(payload.y1)]
    elif payload.kind == "swipe":
        cmd = [
            adb_bin,
            "-s",
            serial,
            "shell",
            "input",
            "swipe",
            str(payload.x1),
            str(payload.y1),
            str(payload.x2),
            str(payload.y2),
            str(max(40, payload.durationMs)),
        ]
    elif payload.kind == "key":
        cmd = [adb_bin, "-s", serial, "shell", "input", "keyevent", str(payload.keyCode)]
    elif payload.kind == "text":
        escaped = payload.text.replace(" ", "%s").replace("'", "")
        cmd = [adb_bin, "-s", serial, "shell", "input", "text", escaped]
    else:
        raise HTTPException(status_code=400, detail=f"Unsupported input kind {payload.kind}")
    await asyncio.to_thread(subprocess.run, cmd, capture_output=True, timeout=5.0)
    return JSONResponse({"ok": True})


@app.websocket("/api/remote/usb-ws")
async def proxy_usb_device_mirror_ws(client_ws: WebSocket) -> None:
    """Proxies 60 FPS WebCodecs H.264/AVC packets + touch/key control between browser and Android Device Hub."""
    await client_ws.accept()
    try:
        dh_port = await device_hub_bridge.ensure_port()
    except Exception as exc:
        await client_ws.send_text(json.dumps({"type": "error", "message": str(exc)}))
        await client_ws.close()
        return

    upstream_url = f"ws://127.0.0.1:{dh_port}/mirror/ws"
    try:
        async with websockets.connect(upstream_url, max_size=16 * 1024 * 1024) as upstream_ws:
            async def client_to_upstream() -> None:
                while True:
                    msg = await client_ws.receive()
                    if msg.get("type") == "websocket.disconnect":
                        break
                    if msg.get("text") is not None:
                        # Enforce Constitutional Law 4: reject any attempt to connect to a local emulator-* serial
                        with contextlib.suppress(Exception):
                            parsed = json.loads(msg["text"])
                            if parsed.get("type") == "connect" and str(parsed.get("serial", "")).startswith("emulator-"):
                                await client_ws.send_text(
                                    json.dumps({"type": "error", "message": "Local emulators are prohibited (Law 4)."})
                                )
                                continue
                        await upstream_ws.send(msg["text"])
                    elif msg.get("bytes") is not None:
                        await upstream_ws.send(msg["bytes"])

            async def upstream_to_client() -> None:
                async for packet in upstream_ws:
                    if isinstance(packet, bytes):
                        await client_ws.send_bytes(packet)
                    else:
                        await client_ws.send_text(packet)

            t1 = asyncio.create_task(client_to_upstream())
            t2 = asyncio.create_task(upstream_to_client())
            done, pending = await asyncio.wait({t1, t2}, return_when=asyncio.FIRST_COMPLETED)
            for p in pending:
                p.cancel()
    except WebSocketDisconnect:
        pass
    except Exception as exc:
        with contextlib.suppress(Exception):
            await client_ws.send_text(json.dumps({"type": "error", "message": f"USB mirror disconnected: {exc}"}))
    finally:
        with contextlib.suppress(Exception):
            await client_ws.close()


@app.get("/api/events")
async def sse_events(request: Request) -> StreamingResponse:
    q = event_bus.subscribe()

    async def stream() -> AsyncIterator[str]:
        try:
            versions = await asyncio.to_thread(collect_preview_versions)
            hello = json.dumps(
                {
                    "type": "connected",
                    "projectName": ACTIVE_PROJECT_DIR.name,
                    "projectDir": str(ACTIVE_PROJECT_DIR),
                    "antigravityAuth": agy_engine.auth_mode,
                    "agentBackends": agy_engine.get_backends_catalog(),
                    "isRendering": preview_orchestrator.is_rendering,
                    "activeStepId": agy_engine.active_step_id,
                    "eventSeq": event_bus.current_seq,
                    "versions": versions,
                    "cognizance": cognizance_tracker.recent_events(limit=18),
                }
            )
            yield f"data: {hello}\n\n"
            while not _shutting_down:
                if await request.is_disconnected():
                    break
                try:
                    msg = await asyncio.wait_for(q.get(), timeout=2.0)
                    yield f"data: {json.dumps(msg)}\n\n"
                except asyncio.TimeoutError:
                    if _shutting_down:
                        break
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


async def _run_mcp_stdio_mode(project_dir: Path) -> None:
    """Runs the Human Review Panel as a local `stdio` MCP App server (Claude Desktop / `.mcpb` / Antigravity MCP)."""
    global _watcher_task, _shutting_down, SERVER_LISTEN_PORT
    _shutting_down = False
    ensure_dirs()
    configure_active_project(project_dir)
    await asyncio.to_thread(mirror_static_screens)
    # Also spin up a lightweight local loopback HTTP/WebSocket companion on an ephemeral port
    # so local Claude Desktop iframes permitted by connectDomains get 60 FPS WebCodecs USB streaming!
    import uvicorn

    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    sock.bind(("127.0.0.1", 0))
    SERVER_LISTEN_PORT = int(sock.getsockname()[1])
    sock.close()
    uv_cfg = uvicorn.Config(app, host="127.0.0.1", port=SERVER_LISTEN_PORT, log_level="warning")
    uv_srv = uvicorn.Server(uv_cfg)
    bg_http = asyncio.create_task(uv_srv.serve())
    _watcher_task = asyncio.create_task(background_live_watcher())
    try:
        await mcp_server.run_stdio_async()
    finally:
        _shutting_down = True
        uv_srv.should_exit = True
        if _watcher_task is not None:
            _watcher_task.cancel()
        bg_http.cancel()
        device_hub_bridge.shutdown()
        await agy_engine.shutdown()


if __name__ == "__main__":
    import uvicorn

    parser = argparse.ArgumentParser(description="Universal Android Compose Preview Human Review Panel & MCP App")
    parser.add_argument("--project-dir", default=os.environ.get("ANDROID_PROJECT_DIR", str(REPO_ROOT)))
    parser.add_argument("--host", default=os.environ.get("HOST", "127.0.0.1"))
    parser.add_argument(
        "--port",
        type=int,
        default=int(os.environ.get("ANTIGRAVITY_SIDECAR_WEB_PORT") or os.environ.get("PORT") or "8787"),
    )
    parser.add_argument("--sidecar", action="store_true", help="Run as an Antigravity IDE side-pane UI sidecar")
    parser.add_argument("--mcp-stdio", action="store_true", help="Run as an MCP App stdio server (Claude Desktop / .mcpb)")
    cli_args = parser.parse_args()
    if cli_args.mcp_stdio:
        asyncio.run(_run_mcp_stdio_mode(Path(cli_args.project_dir)))
        raise SystemExit(0)
    SERVER_LISTEN_PORT = cli_args.port
    if cli_args.sidecar or os.environ.get("ANTIGRAVITY_SIDECAR_WEB_PORT"):
        IS_SIDECAR_MODE = True
    configure_active_project(Path(cli_args.project_dir))
    uvicorn.run(
        app,
        host=cli_args.host,
        port=cli_args.port,
        log_level="info",
        timeout_graceful_shutdown=2,
    )
