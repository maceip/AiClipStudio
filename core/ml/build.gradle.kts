plugins {
  alias(libs.plugins.clipstudio.android.library)
  alias(libs.plugins.clipstudio.android.hilt)
}

android {
  namespace = "com.clipstudio.core.ml"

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

  implementation(libs.litertlm.android)
  implementation(libs.litert)
  implementation(libs.litert.gpu)
  implementation(libs.litert.npu.runtime.google.tensor)
  implementation(libs.litert.npu.runtime.mediatek)
  implementation(libs.okhttp)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.hilt.work)
  ksp(libs.androidx.hilt.compiler)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  api(libs.play.ai.delivery)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
}
