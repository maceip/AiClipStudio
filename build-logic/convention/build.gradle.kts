import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  `kotlin-dsl`
}

group = "com.clipstudio.buildlogic"

java {
  sourceCompatibility = JavaVersion.VERSION_17
  targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
  compilerOptions {
    jvmTarget = JvmTarget.JVM_17
  }
}

dependencies {
  compileOnly(libs.android.gradlePlugin)
  compileOnly(libs.kotlin.gradlePlugin)
  compileOnly(libs.compose.gradlePlugin)
  compileOnly(libs.ksp.gradlePlugin)
  compileOnly(libs.hilt.gradlePlugin)
}

gradlePlugin {
  plugins {
    register("androidApplication") {
      id = "clipstudio.android.application"
      implementationClass = "AndroidApplicationConventionPlugin"
    }
    register("androidLibrary") {
      id = "clipstudio.android.library"
      implementationClass = "AndroidLibraryConventionPlugin"
    }
    register("androidCompose") {
      id = "clipstudio.android.compose"
      implementationClass = "AndroidComposeConventionPlugin"
    }
    register("androidHilt") {
      id = "clipstudio.android.hilt"
      implementationClass = "AndroidHiltConventionPlugin"
    }
    register("androidFeature") {
      id = "clipstudio.android.feature"
      implementationClass = "AndroidFeatureConventionPlugin"
    }
  }
}
