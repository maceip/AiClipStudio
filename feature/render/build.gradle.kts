plugins {
  alias(libs.plugins.clipstudio.android.feature)
}

android {
  namespace = "com.clipstudio.feature.render"
}

dependencies {
  implementation(project(":core:media"))
}
