# Ready-to-Paste `/swarm` Hardware Implementation & E2E Test Prompt

Copy and paste the block below to launch a `/swarm` session targeting real Android hardware (Pixel 11 / Tensor G6 or connected `adb` device):

```text
/swarm Complete the runnable, demoable end-to-end Android 17 implementation and real-hardware verification for AiClipStudio across Text Gen, Audio Gen, Video Avatar Gen, and Media3 MP4 Export.

Read these repo files FIRST before spawning workers:
1. docs/ANDROID_APP_MAP_AND_WIRING.md
2. tools/model-pipeline/models-manifest.json
3. tools/model-pipeline/grid_sample_3d_2d_slices.py
4. tools/model-pipeline/inspect_tflite.py
5. core/ml/src/main/kotlin/com/clipstudio/core/ml/harness/ModelHarnessRegistry.kt
6. core/ml/src/main/kotlin/com/clipstudio/core/ml/harness/MemoryBudgetOrchestrator.kt
7. core/ml/src/main/kotlin/com/clipstudio/core/ml/llm/LiteRtLlmEngine.kt
8. core/ml/src/main/kotlin/com/clipstudio/core/ml/audio/LiteRtAudioGenHarness.kt
9. core/ml/src/main/kotlin/com/clipstudio/core/ml/avatar/LiteRtDittoAvatarHarness.kt
10. feature/spark/src/main/kotlin/com/clipstudio/feature/spark/SparkViewModel.kt

## Preconditions & Model Staging (Run First on Host with `artifacts/models/` & `adb`)
- Verify downloaded weights: `./scripts/download-models.sh --verify-only`
- On an x86_64 Linux conversion host with `litert-torch` + `ai-edge-litert`:
  1. Export Ditto 6 subgraphs via `python3 tools/model-pipeline/export_ditto_litert.py --ditto-repo <ditto-checkout> --checkpoints artifacts/models/video-avatar-ditto --output-dir artifacts/models/ditto-talkinghead-litert` and verify every `.tflite` exits 0 on `python3 tools/model-pipeline/inspect_tflite.py <model.tflite>` (`0 tensors with rank > 4`, `0 Flex ops`, `0 EQUAL/SELECT_V2` GPU fallback ops).
  2. Optionally export `Qwen/Qwen3-TTS-12Hz-1.7B-Base` via `python3 tools/model-pipeline/export_qwen3_tts_litert.py --model-dir artifacts/models/audio-tts-qwen3-1.7b --output-dir artifacts/models/qwen3-tts-1.7b-litert`.
- Push verified LiteRT weights to device via `./scripts/download-models.sh --push-adb <DEVICE_SERIAL>` (or `adb push` into `/data/local/tmp/clipstudio/models/`).

## Swarm Topology & Exclusive File Ownership (Zero Collisions)
- **Wave 1 (3 Parallel Team Workers, `workspace: "share"`)**:
  1. `text-gen`:
     - **Owns**: `core/ml/src/main/kotlin/com/clipstudio/core/ml/llm/**`, `feature/spark/src/main/kotlin/com/clipstudio/feature/spark/**`, `feature/spark/src/test/**`, `app/src/androidTest/java/com/clipstudio/TextGenSparkLiveTest.kt`
     - **Mission**: Verify `LiteRtLlmEngine` auto-loads `Qwen3-0.6B.litertlm` / `gemma-4-E2B-it.litertlm` on GPU/CPU, Spark-to-4-beat streams cleanly with zero `<think>`/markdown leaks, and rapid back-to-back async Rewriter button taps across all 4 beats (`Punchier`, `Calmer`, `Shorter`, `More formal`) + mid-stream per-beat cancellation complete without dropping beats or corrupting text. Add real-device `androidTest` verifying live `.litertlm` inference & multi-beat async rewrite stress test.
  2. `audio-gen`:
     - **Owns**: `core/ml/src/main/kotlin/com/clipstudio/core/ml/audio/**`, `feature/editor/src/main/kotlin/com/clipstudio/feature/editor/VoiceRecordScreen.kt`, `app/src/main/jniLibs/arm64-v8a/**`, `app/src/androidTest/java/com/clipstudio/AudioGenNeuralTtsLiveTest.kt`
     - **Mission**: Port `Ming-3.0-tts-0.5B` Kotlin text frontend, Qwen BPE tokenizer, Euler flow loop, and iSTFT decoder into `core/ml/.../audio/` (`MingEngine`) so `LiteRtAudioGenHarness.synthesizeBeat` emits real 44.1 kHz mono WAVs using `CompiledModel` (GPU/CPU fallback); wire `libomni_runner.so` (`useLegacyPackaging = false`) for `Qwen3-TTS` 0.6B/1.7B voice cloning; expose `Bake Neural TTS` + `Enroll Voice Reference` in `VoiceRecordScreen.kt`; verify WAV headers, duration, RMS > 0, RTF, and 16 kHz HuBERT resampling on real hardware.
  3. `video-gen`:
     - **Owns**: `tools/model-pipeline/**`, `core/ml/src/main/kotlin/com/clipstudio/core/ml/avatar/**`, `feature/editor/src/main/kotlin/com/clipstudio/feature/editor/AvatarPreviewScreen.kt`, `app/src/androidTest/java/com/clipstudio/VideoAvatarDittoLiveTest.kt`
     - **Mission**: Finalize all 6 Ditto `.tflite` exports (`appearance_extractor`, `motion_extractor`, `hubert_streaming`, `lmdm_step`, `warp_network_2d_sliced`, `decoder_stitch`) passing `inspect_tflite.py` (0 `>4D` tensors, 0 `Flex*` ops), add 256x256 portrait face-oval / ML Kit cropper in `AvatarPreviewScreen.kt`, wire `DittoAvatarHarness.enrollPortrait` (caching `f_ref/m_ref/c_ref` then closing enrollment graphs) -> `loadRuntimeSubgraphs` (HuBERT on CPU XNNPACK `0x23`; LMDM/Warp/Decoder on GPU) -> 25+ FPS `driveAudioWindow` rendered into `AvatarMouthOverlayEffect` / `SurfaceTexture`. Verify Tensor G6 peak PSS stays well under 12 GB budget (`dumpsys meminfo`).

- **Wave 2 (Media Integration after Wave 1 merges, `workspace: "share"`)**:
  4. `media-integrator`:
     - **Owns**: `core/media/**`, `feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorViewModel.kt`, `feature/editor/src/main/kotlin/com/clipstudio/feature/editor/EditorScreen.kt`, `feature/render/**`, `app/build.gradle.kts`
     - **Mission**: Upgrade `ClipTransformerEngine` & `RenderClipWorker` so even spark-only / avatar-backed clips (when `sourceVideoUri` is blank) render a real H.264/AAC MP4 combining per-beat neural TTS WAV tracks, Ditto avatar/B-roll video frames, and Chartreuse lower-third `OverlayEffect`s. Ensure `packaging.jniLibs.useLegacyPackaging = false` and `16 KB` page alignment in `app/build.gradle.kts`.

- **Wave 3 (Real Hardware End-to-End Verifier, `workspace: "inherit"`)**:
  5. `hw-verifier`:
     - **Owns**: `app/src/androidTest/java/com/clipstudio/FullClipStudioHardwareE2ETest.kt`
     - **Mission**:
       1. Run `./gradlew testDebugUnitTest :app:verifyRoborazziDebug :app:assembleDebug :app:assembleRelease`.
       2. Push models to connected real Android hardware (`adb devices`) and run `connectedDebugAndroidTest` covering:
          - Text Gen: `Spark` -> 4 beats + 4-beat rapid async rewrite stress test.
          - Audio Gen: Neural TTS WAV generation for all 4 beats + 16 kHz HuBERT window resampling.
          - Video Gen: Portrait enrollment -> enrollment memory release (`MemoryBudgetOrchestrator`) -> 25 FPS Ditto lip-sync frames.
          - End-to-End Export: `RenderClipWorker` produces playable `.mp4` verified via `MediaMetadataRetriever` (`HAS_VIDEO == "yes"`, `HAS_AUDIO == "yes"`, duration > 0) + capture screenshots & `adb shell dumpsys meminfo com.clipstudio` peak RSS report.
       3. Commit & push passing changes cleanly to `origin/main` per Global Constitution.

## Hard Rules
- Never run on unverified fake/silent audio or hardcoded FPS/metrics — every gate must execute real LiteRT / LiteRT-LM models on device.
- Enforce `MemoryBudgetOrchestrator` lifecycle separation: Enrollment and Runtime graphs must NEVER remain open simultaneously.
- Keep default idle layouts in `LibraryScreen`, `SparkScreen`, and `EditorScreen` consistent with Roborazzi golden screenshots (or update golden PNGs intentionally via `recordRoborazziDebug` only if UX requires it).
- Commit and push to `origin` after every wave merges.
```
