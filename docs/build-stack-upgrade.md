# Build stack upgrade (Step 1 of the UI overhaul)

Date: 2026-12-12. Scope: Gradle build review + library/tooling bumps only.
No screens, copy or runtime behaviour were changed. Nothing was pushed or merged.

## What changed

| Component | From | To |
|---|---|---|
| Gradle wrapper | 9.3.1 | 9.9.4 |
| Android Gradle Plugin | 9.1.1 | 9.5.3 |
| Kotlin (KGP + Compose compiler plugin) | 2.4.21 | 2.5.0 |
| KSP | 2.3.14 | 2.3.15 |
| Hilt (runtime + gradle plugin) | 2.60.1 | 2.61 |
| androidx.hilt | 1.3.0 | 1.4.0 |
| androidx.core:core-ktx | 1.18.0 | 1.19.1 |
| Compose BOM | 2026.11.01 | 2026.12.00 |
| LiteRT-LM | 0.18.0 | 0.20.1 |
| LiteRT (compiled model + GPU/NPU runtimes) | 2.3.0 | 2.4.2 |
| Roborazzi | 1.80.0 | 1.81.0 |
| Robolectric | 4.16.1 | 4.18.1 |
| androidx.test:core | 1.6.1 | 1.7.0 |
| androidx.test:runner | 1.6.2 | 1.7.0 |
| androidx.test.uiautomator | 2.4.0 | 2.4.1 |
| google-services plugin | 4.5.0 | 4.6.0 |
| compileSdk | 37.0 | 37.2 (`compileSdkMinor = 2`) |

`compileSdkMinor = 2` lives in `build-logic` (`ProjectExtensions.kt`, applied by the
application/library convention plugins) and is repeated in `baselineprofile/build.gradle.kts`.
targetSdk stays at 37 and minSdk at 35, so no runtime behaviour changed.

AGP 9.5.3 enforces the "compile against a new enough API level" check that AGP 9.1.1 only
warned about: Compose 1.13.1 needs 37.1+, and the locked Liquid Glass backdrop 2.0.2 needs
37.2. The build downloads Android SDK Platform 37.2 automatically on first run.

## Commands run

```
./gradlew :app:assembleDebug      # BUILD SUCCESSFUL
./gradlew testDebugUnitTest       # 323 tests, 20 failures (all pre-existing), 2 skipped
```

The 20 failures are all in `:app:testDebugUnitTest` and are identical before and after the
upgrade (verified by stashing the change and re-running). They are stale UI-contract tests
(for example `t1_f02_topLevelDestinationsExposeFiveCanonicalTabsAndStrings` still expects the
old five-tab Library/Clones/Spark/Render/Settings navigation) and belong to the Step 2 UI
overhaul, not to this build upgrade. The same task also ends with a pre-existing SIGABRT
(Gradle Test Executor exit 134) after the tests report.

## Notes for the Step 2 UI overhaul

- **Compose 1.13.1** (BOM 2026.12.00). `createComposeRule()` is deprecated in favour of
  `androidx.compose.ui.test.junit4.v2.createComposeRule`; the v2 API uses
  `StandardTestDispatcher` instead of `UnconfinedTestDispatcher`, so tests that rely on
  immediate execution need explicit synchronisation.
- `currentWindowAdaptiveInfo()` is deprecated; use the V2 overload for L/XL width classes.
  This warning already exists in `ClipStudioAppShell.kt` and the screenshot tests.
- Design tokens, the 48 editor glyph SVGs, the 12 proposed previews and the editing rules
  already exist in-repo under `docs/super-story/system/` (`tokens.json`, `icons/`,
  `previews/`, `editing-rules.json`). There is **no** build-time codegen for
  `tokens.json` and **no** SVG-to-Compose/VectorDrawable conversion step today; Step 2 has
  to add one or hand-port them.
- Screenshot infrastructure already exists: Roborazzi plugin + libs on `:app`, with
  `app/src/test/java/com/clipstudio/screenshots/` (`ClipStudioScreenshotTest`,
  `EditorComposePreviewRenderTest`, `JourneyComposePreviewRenderTest`).
- Device evidence infrastructure already exists: `app/src/androidTest/java/com/clipstudio/`
  with UiAutomator, Espresso and Compose UI test dependencies, plus the `:baselineprofile`
  module. The editing contract requires real-device or instrumented-test evidence.
- No font assets are required: the style guide specifies system fonts only.
