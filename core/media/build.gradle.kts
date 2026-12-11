plugins {
  alias(libs.plugins.clipstudio.android.library)
  alias(libs.plugins.clipstudio.android.hilt)
}

android {
  namespace = "com.clipstudio.core.media"

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
    }
  }
}

dependencies {
  api(project(":core:model"))
  implementation(project(":core:data"))
  implementation(project(":core:ml"))

  api(libs.androidx.media3.exoplayer)
  api(libs.androidx.media3.ui)
  api(libs.androidx.media3.transformer)
  api(libs.androidx.media3.effect)
  api(libs.androidx.media3.common)
  api(libs.androidx.media3.inspector)

  api(libs.androidx.camera.core)
  api(libs.androidx.camera.camera2)
  api(libs.androidx.camera.lifecycle)
  api(libs.androidx.camera.video)
  api(libs.androidx.camera.view)

  api(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.hilt.work)
  ksp(libs.androidx.hilt.compiler)
  implementation(libs.androidx.core.ktx)
  implementation(libs.kotlinx.coroutines.android)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.turbine)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
}
