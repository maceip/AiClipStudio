plugins {
  alias(libs.plugins.clipstudio.android.library)
  alias(libs.plugins.clipstudio.android.hilt)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.clipstudio.core.data"

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
  }
}

dependencies {
  api(project(":core:model"))
  implementation(libs.androidx.room3.runtime)
  implementation(libs.androidx.sqlite.bundled)
  ksp(libs.androidx.room3.compiler)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.turbine)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
}
