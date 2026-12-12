plugins {
  alias(libs.plugins.clipstudio.android.library)
  alias(libs.plugins.clipstudio.android.compose)
}

android {
  namespace = "com.clipstudio.core.designsystem"

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
    }
  }
}

dependencies {
  api(project(":core:model"))
  implementation(libs.androidx.core.ktx)
  api(libs.kyant.backdrop)
  implementation(libs.kyant.shapes)
  api(libs.androidx.compose.material3.adaptive.navigation.suite)

  testImplementation(libs.junit)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.androidx.core)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}
