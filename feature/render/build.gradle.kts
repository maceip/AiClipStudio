plugins {
  alias(libs.plugins.clipstudio.android.feature)
}

android {
  namespace = "com.clipstudio.feature.render"

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
    }
  }
}

dependencies {
  implementation(project(":core:media"))
  implementation(project(":core:ml"))
  // The durable export job store the queue reads.
  implementation(project(":core:data"))
  // The queue consumes the export session's jobs and its one job-resolution rule.
  implementation(project(":feature:editor"))

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.turbine)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}
