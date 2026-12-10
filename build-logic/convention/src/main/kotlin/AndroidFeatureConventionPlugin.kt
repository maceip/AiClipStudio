import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

class AndroidFeatureConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("clipstudio.android.library")
      pluginManager.apply("clipstudio.android.compose")
      pluginManager.apply("clipstudio.android.hilt")
      pluginManager.apply("org.jetbrains.kotlin.plugin.serialization")

      dependencies {
        add("implementation", project(":core:model"))
        add("implementation", project(":core:designsystem"))
        add("implementation", project(":core:data"))

        add("implementation", libs.findLibrary("androidx-activity-compose").get())
        add("implementation", libs.findLibrary("androidx-lifecycle-runtime-compose").get())
        add("implementation", libs.findLibrary("androidx-lifecycle-viewmodel-compose").get())
        add("implementation", libs.findLibrary("androidx-hilt-lifecycle-viewmodel-compose").get())
        add("implementation", libs.findLibrary("androidx-navigation3-runtime").get())
        add("implementation", libs.findLibrary("androidx-navigation3-ui").get())
        add("implementation", libs.findLibrary("androidx-material3-adaptive").get())
        add("implementation", libs.findLibrary("androidx-material3-adaptive-layout").get())
        add("implementation", libs.findLibrary("androidx-material3-adaptive-navigation3").get())
        add("implementation", libs.findLibrary("kotlinx-coroutines-android").get())
        add("implementation", libs.findLibrary("kotlinx-serialization-core").get())
      }
    }
  }
}
