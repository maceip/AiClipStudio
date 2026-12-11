pluginManagement {
  includeBuild("build-logic")
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "ClipStudio"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":core:model")
include(":core:designsystem")
include(":core:data")
include(":core:ml")
include(":core:media")
include(":feature:library")
include(":feature:spark")
include(":feature:editor")
include(":feature:render")
include(":feature:settings")
include(":baselineprofile")
include(":ai_pack_text_qwen3")
include(":ai_pack_audio_ming_lm")
include(":ai_pack_audio_ming_vocoder")
include(":ai_pack_video_ditto")

