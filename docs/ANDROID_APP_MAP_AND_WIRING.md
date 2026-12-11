# AiClipStudio — Android App Architecture Map, Sibling Repo Diagnostics, & 3-Team Wiring Guide

## 1. End-to-End Application Map

AiClipStudio is a 12-module Android 17 (API 37, `minSdk = 35`) Jetpack Compose + Navigation 3 + Hilt + Room 3 + Media3 + CameraX + LiteRT / LiteRT-LM studio organized around an idea-to-MP4 broadcast workflow:

```text
LibraryScreen (:feature:library)
  └─► SparkScreen (:feature:spark) + SparkLivePreviewPane (Nav3 SupportingPane >=840dp)
        ├─► LlmEngine / LiteRtLlmEngine (:core:ml) -> 4-beat streaming + async per-beat Rewriter queue
        └─► SaveAndRecordVoice / SaveAndOpenEditor -> Room 3 ClipProject + 4 StoryBeats
              ├─► VoiceRecordScreen (:feature:editor)
              │     ├─► VoiceRecorderEngine (44.1 kHz PCM mic WAV)
              │     └─► AudioGenEngine / LiteRtAudioGenHarness (Ming-3.0 44.1 kHz / Qwen3-TTS 24 kHz + 16 kHz HuBERT resampling)
              ├─► AvatarPreviewScreen (:feature:editor)
              │     ├─► DittoAvatarHarness / LiteRtDittoAvatarHarness (2-phase Enrollment -> Runtime)
              │     └─► AvatarLipSyncPipeline -> Media3 OverlayEffect + AvatarStudioGlEffect
              ├─► BrollLibraryScreen (:feature:editor) -> CameraX + Photo Picker + Broadcast overlays
              ├─► EditorScreen (:feature:editor) -> MultiTrackTimelineCard + Undo/Redo + Split + Ripple Delete
              └─► RenderQueueScreen (:feature:render) -> RenderClipWorker + ClipTransformerEngine -> MP4 Export
```

### Module Inventory

| Module | Key Files & Entrypoints | Status After Harness Wiring |
| --- | --- | --- |
| `:app` | `ClipStudioApplication`, `MainActivity`, `ClipStudioAppShell` (Nav3 `ListDetail` + `SupportingPane`), `ClipStudioAppFunctionService` | Complete Nav3 shell & AppFunctions |
| `:core:model` | `StudioNavKey`, `ClipModels`, `MlModels`, `RenderModels`, `ModelHarnessModels` | Multi-modality contracts added (`AudioGenEngineState`, `DittoSubgraphSlot`, `ModelBundleSpec`) |
| `:core:designsystem` | `ClipStudioTheme`, `StudioComponents`, Chartreuse `#C4F82A` tokens, `MotionScheme.expressive()` | Complete |
| `:core:data` | `ClipStudioDatabase` (Room 3), `ClipStudioDaos`, `StudioRepositories`, `StudioPreferencesDataStore`, `StudioSeedCatalog` | Updated `StudioSeedCatalog.defaultModels()` to ungated Apache-2.0 Qwen3-0.6B + Gemma 4 E2B `.litertlm` URLs with SHA-256 |
| `:core:ml` | `LiteRtLlmEngine`, `SparkScriptParser`, `ModelDownloadManager`, `ModelDownloadWorker`, `ModelHarnessRegistry`, `MemoryBudgetOrchestrator`, `PcmAudioResampler`, `LiteRtAudioGenHarness`, `LiteRtDittoAvatarHarness`, `LiteRtAvatarLipSyncPipeline` | **Wired** across Text LLM, Audio TTS, Video Avatar; per-request cancellation & autoload fixed |
| `:core:media` | `ClipPlayerController`, `FilmstripExtractor`, `VoiceRecorderEngine`, `OnDeviceTtsEngine`, `AvatarMouthOverlayEffect`, `ClipTransformerEngine`, `RenderClipWorker`, `CameraCaptureSession` | Voice & Media3 Transformer wired; Audio/Avatar tracks need full multi-track muxing for end-to-end MP4 demo |
| `:feature:library` | `LibraryScreen`, `LibraryViewModel` | Ready |
| `:feature:spark` | `SparkScreen`, `SparkViewModel`, `SparkDraftStore`, `SparkLivePreviewPane` | **Fixed** non-blocking `Channel` async rewriter queue, per-beat rollback & cancel, lazy LLM autoload |
| `:feature:editor` | `EditorScreen`, `EditorViewModel`, `TimelineTrimmerSection`, `VoiceRecordScreen`, `AvatarPreviewScreen`, `BrollLibraryScreen` | Timeline + CameraX + AudioRecord wired; needs UI binding to `AudioGenEngine` and `DittoAvatarHarness` |
| `:feature:render` | `RenderQueueScreen`, `RenderScheduler` | Ready |
| `:feature:settings` | `SettingsScreen`, `ModelManagerScreen` | Extended with multi-modality `Audio & Video LiteRT Harness` disk verification & WorkManager download cards |
| `:baselineprofile` | `BaselineProfileGenerator`, `StartupBenchmarks` | Ready for hardware profile capture |

---

## 2. Sibling Android Repo Diagnostics (`maceip`)

All public `maceip` Android & ML repos were searched for S3 buckets, LiteRT patterns, and hardware test harnesses:

1. **`maceip/Aircheck`** (most recent Android 17 / Pixel 11 Pro XL app):
   - **Dependencies**: Uses `litert:2.4.1`, `litertlm:0.20.0`, `media3:1.11.1`, `oboe:1.9.3`, `onnxruntime-android:1.32.0`.
   - **On-device Qwen3-TTS execution (`OnDeviceVoice.kt`)**: Ships `libomni_runner.so` uncompressed inside `app/src/main/jniLibs/arm64-v8a/` (`packaging.jniLibs.useLegacyPackaging = false`) and invokes `/system/bin/linker64 ${sourceDir}!/lib/arm64-v8a/libomni_runner.so --model_name=qwen3-tts ...`.
   - **LiteRT Runtime rules (`LiteRtCodecDecoder.kt`)**: Single-thread executor confinement, `Environment.create()`, `xnnPackFlags = 0x23`, versioned `xnnPackWeightCachePath` in `codeCacheDir`, `TensorBuffer` closed strictly before `CompiledModel.close()`, `TFL3` flatbuffer header check.
   - **Model Issuer**: `infra/rybbit/model-issuer/issuer.py` points at private DO Spaces `aircheck-models` via `https://logs.relay.stare.network/models` (host timed out from remote VM). Manifest confirms `gemma-4-E2B-it.litertlm` SHA-256 `181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c`.
   - **TTS Survey (`research/onphone-voice/tts_survey_2026-11-25.md`)**: Confirms `inclusionAI/Ming-3.0-tts-0.5B` (`litert-community/Ming-3.0-tts-0.5B`) and `Qwen/Qwen3-TTS-12Hz-0.6B-Base` (`litert-community/Qwen3-TTS-12Hz-0.6B-Base`) have verified LiteRT builds.
2. **`maceip/FM`**:
   - **S3 Bucket**: `s3://maceip-neural-models-095713295645` (`eu-central-1`, returns HTTP `403 Forbidden` to unauthenticated HTTP requests; requires AWS credentials).
   - **Pattern adopted here**: `model-manifest.json` + `scripts/download-models.sh` + `artifacts/models/<group>/` directory structure.
3. **`maceip/Outrider`**:
   - **S3 Bucket**: `s3://outrider-public-models` (`eu-central-1`, returns HTTP `403 AccessDenied` on bucket listing).
4. **Conclusion**: Every selected model is **ungated** (`Apache-2.0` / `MIT`) and fetched cleanly from Hugging Face LFS with exact SHA-256 verification.

---

## 3. Targeted Model Inventory (Stored Under `artifacts/models/`, Git-Ignored)

| Group ID | Team | Repo & License | Purpose |
| --- | --- | --- | --- |
| `text-llm` | Text Gen | `litert-community/Qwen3-0.6B` & `litert-community/gemma-4-E2B-it-litert-lm` (Apache-2.0) | `Qwen3-0.6B.litertlm` (585 MB) + `gemma-4-E2B-it.litertlm` (2.41 GB) for Spark-to-Beat & Async Rewriter |
| `audio-tts-ming` | Audio Gen | `litert-community/Ming-3.0-tts-0.5B` (MIT) | Pre-converted 4-graph `.tflite` + tokenizer/iSTFT weights for fast 44.1 kHz synthesis |
| `audio-tts-qwen3-0.6b` | Audio Gen | `litert-community/Qwen3-TTS-12Hz-0.6B-Base` (Apache-2.0) | Pre-packaged `qwen3_tts_int4_v2.litertlm` (2.08 GB) for immediate `omni_runner` voice demo |
| `audio-tts-qwen3-1.7b` | Audio Gen | `Qwen/Qwen3-TTS-12Hz-1.7B-Base` (Apache-2.0) | Full 1.7B PyTorch weights (`model.safetensors` + `speech_tokenizer`) for `export_qwen3_tts_litert.py` voice cloning |
| `video-avatar-ditto` | Video Gen | `digital-avatar/ditto-talkinghead` (Apache-2.0) | 6 Ditto PyTorch checkpoints + `hubert_streaming_fix_kv.onnx` + `v0.4_hubert_cfg_pytorch.pkl` + `face_landmarker.task` (InsightFace models excluded) |

---

## 4. What Still Needs Wiring for Full Real-Hardware Demo Readiness (3-Team Breakdown)

### Team 1 — Text Gen (Spark-to-Beat & Flawless Async Rewriter)
**Already wired in this change:**
- `LiteRtLlmEngine`: per-request `AtomicBoolean` cancellation tokens, mutex-protected fallback stream, `autoLoadInstalledModel`, `MemoryManagedEngine`, `SparkScriptParser` `<think>`/markdown/fence stripping + `cleanRewriteOutput`.
- `SparkViewModel`: non-blocking `Channel<QueuedRewriteRequest>` queue preserving rapid multi-beat rewrites, per-beat rollback on failure/cancel, lazy model autoload, isolated `CancelBeatRewrite`.
- `StudioSeedCatalog`: valid ungated `Qwen3-0.6B.litertlm` & `gemma-4-E2B-it.litertlm` download URLs + SHA-256s.

**Remaining wiring on hardware:**
- Push `Qwen3-0.6B.litertlm` / `gemma-4-E2B-it.litertlm` to device via `./scripts/download-models.sh --only text-llm --push-adb`.
- Add Android instrumentation test driving `SparkScreen` on GPU/CPU with real `.litertlm` weights:
  - Test Spark-to-4-beat generation latency & valid 4-beat `StoryBeat` parsing (zero `<think>` leaks).
  - Test tapping `Punchier` on Beat 1, `Shorter` on Beat 2, `Calmer` on Beat 3, `More formal` on Beat 4 within 500 ms and asserting all 4 complete cleanly with zero stuck spinners or corrupted narrations.

### Team 2 — Audio Gen (Neural TTS & Voice Cloning)
**Already wired in this change:**
- `AudioGenEngine` / `LiteRtAudioGenHarness`: Hilt binding, lifecycle `MemoryBudgetOrchestrator` integration, Ming 4-graph `.tflite` validation & compilation (`CompiledModel` with GPU `constantTensorSharing` strategy / XNNPACK `0x23`), `libomni_runner.so` invocation path for Qwen3-TTS, `enrollVoiceReference`, and `PcmAudioResampler` (44.1 kHz / 24 kHz -> 16 kHz `6400`-sample HuBERT chunks).

**Remaining wiring for demoable voice synthesis:**
1. **Ming-3.0 Frontend + Autoregressive Loop**: Port the Kotlin host text frontend, BPE tokenizer, and iSTFT (`CharClasses.kt`, `TextFrontend.kt`, `QwenTokenizer.kt`, `Istft.kt`, `MingEngine.kt` from `litert-community/Ming-3.0-tts-0.5B/android/`) into `:core:ml` so `LiteRtAudioGenHarness.synthesizeBeat` emits complete 44.1 kHz PCM WAVs directly from the downloaded `Ming-3.0-tts-0.5B` `.tflite` files with zero external binary needed.
2. **Qwen3-TTS 1.7B Export + `libomni_runner.so`**: Build `libomni_runner.so` from `google-ai-edge/LiteRT-LM` (`bazel build -c opt --config=android_arm64 //omni:omni_runner`) into `app/src/main/jniLibs/arm64-v8a/libomni_runner.so` (`useLegacyPackaging = false`), and export `Qwen/Qwen3-TTS-12Hz-1.7B-Base` via `tools/model-pipeline/export_qwen3_tts_litert.py` on an x86_64 Linux box with `litert-torch`.
3. **Voice Booth UI (`VoiceRecordScreen.kt`)**: Wire a `Neural Voice` selector (`System TTS` / `Ming-3.0 0.5B` / `Qwen3-TTS`) alongside `Bake Beat TTS` and a `Enroll Voice Reference` action feeding `AudioGenEngine`.

### Team 3 — Video Gen (Ditto TalkingHead + Full Media3 MP4 Export)
**Already wired in this change:**
- `tools/model-pipeline/grid_sample_3d_2d_slices.py`: `GridSample3DAs2DSlices` (pure-float 2D bilinear slice decomposition) + `Flattened4DWarpWrapper` (`[1, 512, 64, 64]`).
- `tools/model-pipeline/inspect_tflite.py`: Automated `>4D` tensor + `Flex*` op + `GPU_WARN_OPS` gate.
- `tools/model-pipeline/export_ditto_litert.py`: 6-subgraph export pipeline (`appearance_extractor`, `motion_extractor`, `hubert_streaming`, `lmdm_step`, `warp_network_2d_sliced`, `decoder_stitch`).
- `DittoAvatarHarness` / `LiteRtDittoAvatarHarness`: 2-phase enrollment (`f_ref/m_ref/c_ref` saved to `filesDir/enrollments/avatar/`, enrollment models closed immediately) -> runtime (`hubert_streaming` on CPU XNNPACK; `lmdm_step`, `warp_network_2d_sliced`, `decoder_stitch` on GPU).

**Remaining wiring for demoable talking-head video & MP4 export:**
1. **x86_64 LiteRT Export**: Run `tools/model-pipeline/export_ditto_litert.py` on an x86_64 conversion box with `litert-torch` + `antgroup/ditto-talkinghead` repo, verify every `.tflite` passes `inspect_tflite.py` with `0 >4D tensors` and `0 Flex ops`, and push to `/data/local/tmp/clipstudio/models/ditto-talkinghead-litert/`.
2. **ML Kit Portrait Cropper + `AvatarPreviewScreen`**: Add `com.google.mlkit:face-detection` (or CameraX face oval crop) to crop selfie/portrait to `256x256` -> `DittoAvatarHarness.enrollPortrait` -> stream synthesized `AudioGenEngine` WAV via `PcmAudioResampler.wavToHubertWindows` into `DittoAvatarHarness.driveAudioWindow` at 25+ FPS onto `AvatarMouthOverlayEffect` / `SurfaceTexture`.
3. **End-to-End Media3 MP4 Composition (`ClipTransformerEngine.kt` & `RenderClipWorker.kt`)**: Currently `RenderClipWorker` only exports MP4 when `clip.sourceVideoUri != null` (and falls back to `.studio.json` otherwise) and ignores `beat.voiceoverPath` / lower-third overlays! Wire `Composition` with sequential beat audio `EditedMediaItem`s + avatar/B-roll video + `OverlayEffect` (lower-thirds + avatar) so **every** ClipProject exports a real H.264/AAC `.mp4` even when starting purely from a 1-sentence Spark!

---

## 5. Crucial Tensor G6 (Pixel 11, 12 GB Unified RAM) Guardrails

1. **No JIT NPU compilation**: Custom `.tflite` subgraphs without Google Tensor SDK AOT compilation must target `Accelerator.GPU` (OpenCL/ML Drift) and CPU (`XNNPACK`, `xnnPackFlags = 0x23`); `hubert_streaming.tflite` stays on `Accelerator.CPU` to avoid GPU contention.
2. **Strict Lifecycle Memory Separation**: `MemoryBudgetOrchestrator` ensures Enrollment (~1.2 GB) never overlaps Runtime (~4.5–5.5 GB), and Video Avatar rendering yields heavy Text LLM weights before running.

---

## 6. Verification Snapshot (Post-Swarm Build, Model Export & Audit)

- **Downloaded & SHA-256 Verified Source Models (`./scripts/download-models.sh --verify-only`)**: **38 / 38 valid** (**13.32 GiB** total under `artifacts/models/`, git-ignored):
  - `text-llm`: `3.0G` (`Qwen3-0.6B.litertlm`, `gemma-4-E2B-it.litertlm`)
  - `audio-tts-ming`: `2.0G` (15 files: 4 `.tflite` graphs, tokenizer, embeddings, iSTFT/stop binaries, `contract.json`, `manifest.json`)
  - `audio-tts-qwen3-0.6b`: `2.1G` (`qwen3_tts_int4_v2.litertlm`)
  - `audio-tts-qwen3-1.7b`: `4.3G` (11 files: `model.safetensors`, `speech_tokenizer/model.safetensors`, tokenizer & configs)
  - `video-avatar-ditto`: `2.1G` (9 files: 6 PyTorch checkpoints, `hubert_streaming_fix_kv.onnx`, `v0.4_hubert_cfg_pytorch.pkl`, `face_landmarker.task`; zero InsightFace files)
- **Ditto 6-Subgraph x86_64 LiteRT Export & Audit (`.venv-export`, git-ignored under `artifacts/models/ditto-talkinghead-litert/`)**:
  - `grid_sample_3d_2d_slices.py`: Numerical parity PASS vs 5D `F.grid_sample` (`max_abs_diff = 4.768e-07 <= 1.0e-05`).
  - `inspect_tflite.py artifacts/models/ditto-talkinghead-litert`: Exit `0` across all 6 subgraphs (**0 `>4D` tensors**, **0 `Flex*` ops**):
    - `appearance_extractor.tflite` (`3.79 MiB`, 174 ops)
    - `motion_extractor.tflite` (`107.65 MiB`, 704 ops)
    - `hubert_streaming.tflite` (`1387.21 MiB`, 1395 ops)
    - `lmdm_step.tflite` (`183.95 MiB`, 2230 ops, 3 `SELECT` warns)
    - `warp_network_2d_sliced.tflite` (`183.34 MiB`, 915 ops, 2 `SELECT` warns)
    - `decoder_stitch.tflite` (`211.42 MiB`, 349 ops)
- **Swarm Code Additions & Packaging**:
  - **Wave 1**: Per-request cancellation & `<think>` stripping in `LiteRtLlmEngine`/`SparkViewModel` + `TextGenSparkLiveTest`; Ming-3.0 Kotlin frontend/Euler/iSTFT port (`core/ml/.../audio/ming/`), uncompressed `app/src/main/jniLibs/arm64-v8a/libomni_runner.so` (`45,997,952` bytes, `Stored` 0% deflate in APK), `VoiceRecordScreen` wiring, `MingAudioFrontendTest`, `AudioGenNeuralTtsLiveTest`; `PortraitCropper`, cached Ditto tensor bindings, `AvatarPreviewScreen` wiring, and `VideoAvatarDittoLiveTest`.
  - **Wave 2**: Media3 `ClipTransformerEngine.exportStudioComposition`, `LowerThirdBitmapOverlay`, `StudioFrameCanvasGenerator`, spark-only `.mp4` rendering in `RenderClipWorker`, `packaging.jniLibs.useLegacyPackaging = false`, and `StudioCompositionPlannerTest`.
  - **Wave 3**: `FullClipStudioHardwareE2ETest` covering Spark -> Neural TTS -> Ditto Avatar -> Media3 `.mp4` `MediaMetadataRetriever` verification.
- **Gradle Verification (`./gradlew testDebugUnitTest :app:verifyRoborazziDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:compileReleaseKotlin --console=plain --max-workers=2`)**:
  - **Unit Tests**: **49 / 49 passed, 0 failures, 0 errors, 0 skipped**:
    - `:app`: `14/14` (`Nav3BackStackTest`: 6, `ClipStudioScreenshotTest`: 8)
    - `:feature:spark`: `13/13` (`SparkViewModelTest`)
    - `:core:ml`: `9/9` (`MingAudioFrontendTest`: 4, `SparkScriptParserAndHarnessTest`: 5)
    - `:core:media`: `6/6` (`StudioCompositionPlannerTest`)
    - `:core:data`: `5/5` (`ClipStudioDaoTest`)
    - `:feature:library`: `2/2` (`LibraryViewModelTest`)
  - **Roborazzi & Compilation**: `:app:verifyRoborazziDebug` **PASS** (8 golden PNGs); `:app:compileReleaseKotlin` **PASS**.
  - **APKs**:
    - `app/build/outputs/apk/debug/app-debug.apk`: **214M** (`223,813,851` B; `libomni_runner.so` verified `Stored` 0%)
    - `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`: **3.7M** (`3,879,286` B)
- **Hardware Instrumentation Status (`adb devices -l`)**: `0` devices attached on remote VM (`connectedDebugAndroidTest` not executed here). Run on an attached device via:
  ```bash
  ./scripts/download-models.sh --only text-llm,audio-tts-ming,audio-tts-qwen3-0.6b --push-adb
  adb shell mkdir -p /data/local/tmp/clipstudio/models/ditto-talkinghead-litert
  adb push artifacts/models/ditto-talkinghead-litert/*.tflite /data/local/tmp/clipstudio/models/ditto-talkinghead-litert/
  ./gradlew :app:connectedDebugAndroidTest --console=plain
  ```

---

## 7. Google Play for On-Device AI — Fast-Follow AI Pack Delivery

To deliver all three AI modalities (Text Gen, Audio Gen, and Ditto TalkingHead Video Gen) automatically on phone right after Play Store installation—with zero workstation or `adb` required—AiClipStudio bundles four `com.android.ai-pack` modules configured with `deliveryType = "fast-follow"` and `com.google.android.play:ai-delivery:0.2.0-beta01`:

### AI Pack Topology & Size Budgets (Play Limits: <= 1.5 GB/pack compressed, <= 4.0 GB total `.aab`)

1. **HuBERT INT8 Weight-Only Quantization (`tools/model-pipeline/quantize_ditto_for_play.py`)**:
   - `hubert_streaming.tflite` quantized via `ai_edge_quantizer` `weight_only_wi8_afp32()`: **`1,454,599,728` B (`1387.21 MiB`) -> `512,074,304` B (`488.35 MiB`)**.
   - Passed `inspect_tflite.py` (`0` tensors with rank `> 4`, `0` Flex ops, `0` high-risk GPU fallback ops) and FP32 parity check (`shape=(19, 1024)`, `max_abs_diff=0.17741`, `cosine_sim=0.999249`).
2. **Ming-3.0 Split Across Two AI Packs & Merged Zero-Copy**:
   - Split cleanly under the 1.5 GB pack cap into `:ai_pack_audio_ming_lm` (10 files: `lm2_wfp16.tflite`, `embed_tokens_f16.bin`, tokenizers, configs) and `:ai_pack_audio_ming_vocoder` (5 files: `agg_r4b_wfp16.tflite`, `flow_r4b_s10_wfp16.tflite`, `dec_c16_wfp16.tflite`, `temb_epss10.bin`, `istft_window.bin`).
   - `PlayAiPackDeliveryManager.mergeSplitMingPacksIfReady()` links all 15 files into `filesDir/models/audio-tts-ming` via zero-copy `Os.symlink` (`Files.createSymbolicLink` fallback), automatically replacing dangling/rotated symlinks when Play updates pack directories.
3. **Verified `app/build/outputs/bundle/debug/app-debug.aab` Audit**:
   - **Total `.aab` on disk**: **`3,367,048,104` B (`3.367 GB`)** (< 4.0 GB limit).
   - `ai_pack_text_qwen3` (`Qwen3-0.6B.litertlm`, 1 asset): `613,723,233 B` raw / **`538,160,964 B` (`538.16 MB`)** compressed.
   - `ai_pack_audio_ming_lm` (Ming LM + embeddings + tokenizer, 10 assets): `1,003,842,093 B` raw / **`765,565,454 B` (`765.57 MB`)** compressed.
   - `ai_pack_audio_ming_vocoder` (Ming aggregator + flow + vocoder, 5 assets): `1,131,218,295 B` raw / **`871,010,562 B` (`871.01 MB`)** compressed.
   - `ai_pack_video_ditto` (6 Ditto `.tflite` subgraphs, 6 assets): `1,235,747,834 B` raw / **`1,114,538,373 B` (`1114.54 MB`)** compressed.
   - `base`: `223,819,061 B` raw / `77,586,043 B` (`77.59 MB`) compressed.

### Runtime Orchestration & Sideloaded Fallback

- **`MainActivity`** initializes `PlayAiPackDeliveryManager.startMonitoringAndFetchFastFollowPacks()` on startup, handles `Waiting for Wi-Fi` / `Requires User Confirmation` via `ActivityResultLauncher<IntentSenderRequest>`, and calls `llmEngine.autoLoadInstalledModel(...)` automatically when `ai_pack_text_qwen3` reaches `COMPLETED`.
- **`ModelHarnessRegistry`** resolves `PlayAiPackDeliveryManager` locations alongside `filesDir/models` (filtering out partial `.part` files) and `/data/local/tmp/clipstudio/models/`. Raw source bundles (`audio-tts-qwen3-1.7b`, `video-avatar-ditto`) carry `runnableOnDevice = false`.
- **`ModelManagerScreen`** renders per-pack Play AI Delivery statuses with `Sync Play Packs` / `Allow Download Now`, plus **`Direct HTTPS Demo`** (WorkManager + OkHttp Range + SHA-256 + `FOREGROUND_SERVICE_DATA_SYNC`) pulling Text (`Qwen3-0.6B.litertlm`) and Audio (`Ming-3.0-tts-0.5B`) directly from Hugging Face on sideloaded APKs.

### Post-Change Verification (Play Fast-Follow Integration)

- **Source & LiteRT Model Verification (`./scripts/download-models.sh --verify-only` + `--only ditto-talkinghead-litert --include-optional --verify-only`)**: **`38/38 valid`** + **`6/6 valid`**.
- **Unit Tests & Roborazzi (`./gradlew testDebugUnitTest :app:verifyRoborazziDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:compileReleaseKotlin --console=plain --max-workers=2`)**:
  - **Unit Tests**: **`52 / 52` passed (`0` failures, `0` errors, `0` skipped)**:
    - `:app`: `14/14` (`Nav3BackStackTest`: 6, `ClipStudioScreenshotTest`: 8)
    - `:core:data`: `5/5` (`ClipStudioDaoTest`)
    - `:core:media`: `6/6` (`StudioCompositionPlannerTest`)
    - `:core:ml`: `12/12` (`MingAudioFrontendTest`: 4, `PlayAiPackDeliveryTest`: 3, `SparkScriptParserAndHarnessTest`: 5)
    - `:feature:library`: `2/2` (`LibraryViewModelTest`)
    - `:feature:spark`: `13/13` (`SparkViewModelTest`)
  - **APKs**: `app-debug.apk` (`223,389,280` B / `213.0 MiB`, `libomni_runner.so` `45,997,952` B `Stored` uncompressed), `app-debug-androidTest.apk` (`3,782,093` B / `3.6 MiB`).

### Building `.aab` for Play Internal App Sharing / Play Console Release

```bash
# Stage packs via zero-copy hardlinks (assets stay git-ignored)
./scripts/stage-play-ai-packs.sh

# Build signed debug AAB for Play Internal App Sharing
./gradlew :app:bundleDebug --console=plain --max-workers=2

# Or build release AAB for Play Console Internal Testing (requires KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD)
./gradlew :app:bundleRelease --console=plain --max-workers=2

# Clean staged links from working tree before committing
./scripts/stage-play-ai-packs.sh --clean
```


