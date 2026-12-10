# Clip Studio

On-device AI idea-to-video news clip studio built with Kotlin, Jetpack Compose, Navigation 3, Material 3 Expressive, LiteRT / LiteRT-LM, Media3, CameraX, Room 3, and Hilt.

## Target & Minimum Device
- **Minimum / Target Device**: **Android 17 (API 37)** (`compileSdk = 37`, `targetSdk = 37`; build config supports `minSdk = 35` for back-compat emulators, with Android 17 large-screen resizability, no-recreate config handling, predictive back, and AppFunctions enabled).
- **Toolchain**: AGP 9.x, Kotlin 2.x (K2 + Compose Compiler plugin), KSP, Gradle Version Catalog (`gradle/libs.versions.toml`), convention plugins (`build-logic/`).

## Module Map
| Module | Responsibility |
| --- | --- |
| `:app` | Entrypoint, `MainActivity`, Navigation 3 shell (`NavDisplay`, `ListDetailSceneStrategy`, `SupportingPaneSceneStrategy`), shared element transitions, Android 17 `AppFunctionService`, R8 rules, Roborazzi tests |
| `:core:model` | `@Serializable` `StudioNavKey` routes, domain models (`ClipProject`, `StoryBeat`, `RewriteTone`, `LlmModelSpec`) |
| `:core:designsystem` | Material 3 Expressive theme (Chartreuse seed, `MotionScheme.expressive()`), dynamic color, reusable expressive components |
| `:core:data` | Room 3 (`BundledSQLiteDriver`), DAOs, DataStore preferences, repositories |
| `:core:ml` | `LiteRtLlmEngine` (`com.google.ai.edge.litertlm`), resumable `ModelDownloadWorker` (OkHttp Range + SHA-256), `LiteRtAvatarLipSyncPipeline` (`com.google.ai.edge.litert.CompiledModel`) |
| `:core:media` | Media3 `ExoPlayer`, `Transformer` + `RenderClipWorker` (`mediaProcessing` FGS), `FilmstripExtractor`, `AvatarMouthOverlayEffect`, `AudioRecord` voice recorder & TTS |
| `:feature:library` | Home clip grid, shared-element cards, filters |
| `:feature:spark` | One-sentence → 4-beat streaming expansion, inline Rewrite chips, drag-and-drop reorder, `SparkLivePreviewPane` |
| `:feature:editor` | Multi-track timeline & frame-accurate trimmer (Undo/Redo, split, ripple delete, pinch-to-zoom), per-beat Voice recorder, Avatar lip-sync preview, B-roll/overlay library |
| `:feature:render` | Foreground render queue & live progress monitor |
| `:feature:settings` | Model Manager (`.litertlm` catalog & download/switch), theme/dynamic color/motion/accelerator settings |
| `:baselineprofile` | Macrobenchmark & ART Baseline Profile generator targeting `app/src/main/baseline-prof.txt` |

## Commands
```bash
# Unit & DAO tests
./gradlew :core:data:testDebugUnitTest :feature:spark:testDebugUnitTest :feature:library:testDebugUnitTest :app:testDebugUnitTest

# Roborazzi screenshots (verify / record)
./gradlew :app:verifyRoborazziDebug
./gradlew :app:recordRoborazziDebug

# Lint & R8 full-mode release APK
./gradlew lint
KEYSTORE_PATH=/path/to/upload.jks STORE_PASSWORD=... KEY_PASSWORD=... ./gradlew :app:assembleRelease

# ART Baseline Profile (requires rooted/userdebug Android 17 device or managed device)
./gradlew :app:generateBaselineProfile
```

## Dropping In On-Device Models
- **LLM (`.litertlm`)**: Open **Settings → Model Manager** to download Gemma `.litertlm` weights with resumable Range downloads + SHA-256 verification, or sideload directly to app storage:
  ```bash
  adb push gemma.litertlm /data/data/com.clipstudio/files/models/
  ```
  Then select the model and preferred delegate (**NPU / GPU / CPU**) in Model Manager.
- **Lip-Sync Avatar (`.tflite`)**: Open any clip → **Avatar Preview** → tap **Import `.tflite`** (Android system document picker) to copy into `files/avatar_models/` and compile with `LiteRT CompiledModel` (NPU/GPU/CPU), or push via `adb`:
  ```bash
  adb push lipsync_mouth_96x64.tflite /data/data/com.clipstudio/files/avatar_models/
  ```
  Without a `.tflite` loaded, Avatar Preview runs the clearly labeled procedural viseme fallback composited via Media3 `OverlayEffect`.
