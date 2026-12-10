plugins {
  alias(libs.plugins.clipstudio.android.library)
  alias(libs.plugins.clipstudio.android.compose)
}

android {
  namespace = "com.clipstudio.core.designsystem"
}

dependencies {
  implementation(project(":core:model"))
  implementation(libs.androidx.core.ktx)
  api(libs.androidx.compose.material3.adaptive.navigation.suite)
}
