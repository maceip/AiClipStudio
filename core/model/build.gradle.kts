plugins {
  alias(libs.plugins.clipstudio.android.library)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.clipstudio.core.model"
}

dependencies {
  api(libs.androidx.navigation3.runtime)
  api(libs.kotlinx.serialization.core)
  api(libs.kotlinx.serialization.json)

  testImplementation(libs.junit)
}
