package com.clipstudio

import com.clipstudio.core.designsystem.theme.ChartreuseElectric
import com.clipstudio.core.designsystem.theme.ChartreuseTonalPalette
import com.clipstudio.core.designsystem.theme.ClipStudioDarkColorScheme
import com.clipstudio.core.ml.harness.ModelHarnessRegistry
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.SpeechEnginePreference
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest

/**
 * Permanent regression guardrails preventing recurrence of every production incident:
 * 1. Light/olive default theme regression (must default to the Obsidian canvas + chartreuse accent tokens).
 * 2. Signing keystore drift breaking in-place Direct App Updates.
 * 3. Missing Ming voice-cloning encoders in ModelHarnessRegistry / models-manifest.json.
 * 4. Legacy bloated UI widgets, chips/badges, or old Editor/Avatar/Settings sections re-entering screens.
 * 5. Google Drive URLs or Haze 2 dependencies sneaking back into the project.
 */
class RegressionGuardrailTest {

  private fun repoRoot(): File {
    var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
    repeat(4) {
      if (File(dir, "settings.gradle.kts").isFile) return dir
      dir = dir.parentFile ?: return dir
    }
    return dir
  }

  @Test
  fun defaultThemeIsObsidianDarkWithElectricChartreuse() {
    val defaults = StudioSettings()
    assertEquals("App must default to Dark mode", ThemeMode.DARK, defaults.themeMode)
    assertFalse("Dynamic color must default off to preserve Chartreuse palette", defaults.dynamicColorEnabled)
    assertEquals("Dark background must be the Obsidian canvas token", ChartreuseTonalPalette.Neutral4, ClipStudioDarkColorScheme.background)
    assertEquals("Dark primary must be the electric chartreuse accent token", ChartreuseElectric, ClipStudioDarkColorScheme.primary)
    assertEquals(SpeechEnginePreference.MING_3_0, defaults.speechEngine)
  }

  @Test
  fun sharedDebugKeystoreMatchesCloudSpacesSigningCertificate() {
    val keystoreFile = File(repoRoot(), "debug.keystore")
    assertTrue("Tracked shared debug.keystore must exist at repo root", keystoreFile.isFile)
    val ks = KeyStore.getInstance("JKS")
    keystoreFile.inputStream().use { ks.load(it, "android".toCharArray()) }
    val cert = requireNotNull(ks.getCertificate("androiddebugkey")) {
      "debug.keystore missing androiddebugkey alias"
    }
    val sha256 = MessageDigest.getInstance("SHA-256")
      .digest(cert.encoded)
      .joinToString("") { "%02x".format(it) }
    assertEquals(
      "debug.keystore cert SHA-256 must match DigitalOcean Spaces / cloud VM signing cert",
      "434e304ece34cf73e295d9f224be67c4ec6b0facde209d0d03896ff2725c9c53",
      sha256,
    )
  }

  @Test
  fun mingBundleAndManifestsIncludeVoiceCloningEncodersOnSpacesWithZeroGoogleDrive() {
    val ming = ModelHarnessRegistry.allBundles().first { it.id == ModelHarnessRegistry.BUNDLE_MING_TTS }
    val byPath = ming.files.associateBy { it.localRelPath }
    val encRef = requireNotNull(byPath["enc_ref_wfp16.tflite"]) { "Missing enc_ref_wfp16.tflite in BUNDLE_MING_TTS" }
    val spkWav = requireNotNull(byPath["spk_wav44k_fp32.tflite"]) { "Missing spk_wav44k_fp32.tflite in BUNDLE_MING_TTS" }
    assertTrue(encRef.url.startsWith("https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/"))
    assertTrue(spkWav.url.startsWith("https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/"))
    assertEquals(858_110_992L, encRef.sizeBytes)
    assertEquals(29_758_068L, spkWav.sizeBytes)

    val root = repoRoot()
    val appManifest = File(root, "core/ml/src/main/assets/models-manifest.json").readText()
    val pipelineManifest = File(root, "tools/model-pipeline/models-manifest.json").readText()
    assertEquals("Assets and pipeline models-manifest.json must stay in sync", appManifest, pipelineManifest)
    assertTrue(appManifest.contains("enc_ref_wfp16.tflite"))
    assertTrue(appManifest.contains("spk_wav44k_fp32.tflite"))
    assertFalse("Google Drive URLs are forbidden", appManifest.contains("drive.google.com", ignoreCase = true))
  }

  @Test
  fun uiScreensContainZeroBannedChipsBadgesOrRevertedLegacySections() {
    val root = repoRoot()
    val screenRoots = listOf(
      File(root, "app/src/main"),
      File(root, "feature"),
    )
    val ktFiles = screenRoots
      .flatMap { base -> base.walkTopDown().filter { it.isFile && it.extension == "kt" && "/src/main/" in it.path } }
      .toList()
    assertTrue("Expected production Compose screen files", ktFiles.size >= 12)

    val bannedTokens = listOf(
      "StatusPill(",
      "FilterChip(",
      "AssistChip(",
      "SuggestionChip(",
      "BeatRoleChip(",
      "ClipStatusBadge(",
      "ExpressiveSplitActionButton(",
      "HorizontalFloatingToolbar(",
      "\"Multi-Track Timeline\"",
      "\"Trim Handles\"",
      "\"Ripple Del\"",
      "\"Story Beats on Timeline\"",
      "\"+3f In\"",
      "\"Video Clone Studio\"",
      "\"Beat Audio Source (16 kHz HuBERT)\"",
      "\"Ditto 6-Subgraph Pipeline\"",
      "\"Material 3 Expressive Appearance\"",
      "\"MotionScheme Profile\"",
      "\"Bake Beat\"",
      "dev.chrisbanes.haze",
      "renderMouthRegionBitmap(",
      "synthesizeMelBands(",
      "createAnchorPortraitSample",
      "driveAudioWindow(",
      "Structured Studio Fallback",
      "acoustic viseme fallback",
    )

    val violations = mutableListOf<String>()
    ktFiles.forEach { file ->
      val content = file.readText()
      bannedTokens.forEach { token ->
        if (content.contains(token)) {
          violations += "${file.relativeTo(root).path} contains banned token $token"
        }
      }
    }
    // Zero synthetic sin() waves in TimelineTrimmerSection or StudioFrameCanvasGenerator, and zero fake anchor portraits in AvatarPreviewScreen
    val noSinFiles = listOf(
      "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/TimelineTrimmerSection.kt",
      "core/media/src/main/kotlin/com/clipstudio/core/media/transformer/StudioFrameCanvasGenerator.kt",
      "feature/editor/src/main/kotlin/com/clipstudio/feature/editor/AvatarPreviewScreen.kt",
    )
    noSinFiles.forEach { rel ->
      val txt = File(root, rel).readText()
      if (txt.contains("sin(") || txt.contains("createAnchorPortraitSample")) {
        violations += "$rel contains forbidden synthetic waveform/portrait helper"
      }
    }
    assertTrue(
      "UI guardrail violations found:\n${violations.joinToString("\n")}",
      violations.isEmpty(),
    )
  }

  @Test
  fun tensorG6AotModelsForceNpuBackend() {
    val resolved = com.clipstudio.core.ml.llm.LiteRtLlmEngine.sanitizeBackendForFile(
      fileName = "gemma-4-E2B-it-tensor-g6.litertlm",
      requested = LlmBackend.GPU,
    )
    assertEquals(LlmBackend.NPU, resolved)
  }
}
