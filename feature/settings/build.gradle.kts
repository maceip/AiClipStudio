plugins {
  alias(libs.plugins.clipstudio.android.feature)
}

android {
  namespace = "com.clipstudio.feature.settings"
}

dependencies {
  implementation(project(":core:ml"))
  implementation(project(":core:media"))

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.turbine)
}
