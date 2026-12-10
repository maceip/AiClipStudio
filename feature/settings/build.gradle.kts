plugins {
  alias(libs.plugins.clipstudio.android.feature)
}

android {
  namespace = "com.clipstudio.feature.settings"
}

dependencies {
  implementation(project(":core:ml"))
}
