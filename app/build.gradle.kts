import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.clipstudio.android.application)
  alias(libs.plugins.clipstudio.android.compose)
  alias(libs.plugins.clipstudio.android.hilt)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.baselineprofile)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.clipstudio"

  defaultConfig {
    applicationId = "com.clipstudio"
    versionCode = 1
    versionName = "1.0.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    val gitShortSha = providers.gradleProperty("clipstudio.buildCommit")
      .orElse(
        providers.exec {
          commandLine("git", "rev-parse", "--short", "HEAD")
          isIgnoreExitValue = true
        }.standardOutput.asText.map { it.trim().ifEmpty { "dev" } },
      )
      .getOrElse("dev")
    manifestPlaceholders["buildCommitSha"] = "sha-$gitShortSha"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
      ndk {
        abiFilters += listOf("arm64-v8a")
      }
    }
  }

  buildFeatures {
    buildConfig = true
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
    }
  }

  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }

  packaging {
    jniLibs {
      // Extract NPU dispatch libraries (libLiteRtDispatch_MediaTek.so / libLiteRtDispatch_GoogleTensor.so)
      // to nativeLibraryDir on disk so LiteRT-LM Backend.NPU(nativeLibraryDir) and DispatchLibraryDir find them.
      useLegacyPackaging = true
      // Exclude on-device JIT compiler plugins so LiteRT-LM never JIT-recompiles CPU-only auxiliary
      // subgraphs inside AOT .litertlm containers at runtime.
      excludes += setOf("**/libLiteRtCompilerPlugin_*.so")
    }
  }

  assetPacks += setOf(
    ":ai_pack_text_qwen3",
    ":ai_pack_audio_ming_lm",
    ":ai_pack_audio_ming_vocoder",
    ":ai_pack_video_ditto",
  )
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

baselineProfile {
  automaticGenerationDuringBuild = false
  saveInSrc = true
}

dependencies {
  implementation(project(":core:model"))
  implementation(project(":core:designsystem"))
  implementation(project(":core:data"))
  implementation(project(":core:ml"))
  implementation(project(":core:media"))
  implementation(project(":feature:library"))
  implementation(project(":feature:spark"))
  implementation(project(":feature:editor"))
  implementation(project(":feature:render"))
  implementation(project(":feature:settings"))
  baselineProfile(project(":baselineprofile"))

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.material3.adaptive)
  implementation(libs.androidx.material3.adaptive.layout)
  implementation(libs.androidx.material3.adaptive.navigation)
  implementation(libs.androidx.material3.adaptive.navigation3)
  implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
  implementation(libs.kyant.backdrop)
  implementation(libs.kyant.shapes)

  implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
  implementation(libs.androidx.hilt.work)
  ksp(libs.androidx.hilt.compiler)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.profileinstaller)
  implementation(libs.androidx.appfunctions)
  ksp(libs.androidx.appfunctions.compiler)

  implementation(libs.androidx.datastore.preferences)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.core)

  testImplementation(libs.junit)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.androidx.core)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.turbine)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  androidTestImplementation(project(":core:model"))
  androidTestImplementation(project(":core:data"))
  androidTestImplementation(project(":core:ml"))
  androidTestImplementation(project(":core:media"))
  androidTestImplementation(libs.androidx.room3.runtime)
  androidTestImplementation(libs.androidx.work.runtime.ktx)
  androidTestImplementation(project(":feature:spark"))
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.junit)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.core)
  androidTestImplementation(libs.androidx.runner)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.kotlinx.coroutines.test)
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.uiautomator)
}
