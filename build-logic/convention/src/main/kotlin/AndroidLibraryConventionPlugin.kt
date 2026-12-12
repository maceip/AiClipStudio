import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

class AndroidLibraryConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("com.android.library")

      extensions.configure<LibraryExtension> {
        compileSdk = ClipStudioSdk.COMPILE_SDK
        compileSdkMinor = ClipStudioSdk.COMPILE_SDK_MINOR

        defaultConfig {
          minSdk = ClipStudioSdk.MIN_SDK
        }

        compileOptions {
          sourceCompatibility = JavaVersion.VERSION_11
          targetCompatibility = JavaVersion.VERSION_11
        }

        lint {
          abortOnError = true
          checkReleaseBuilds = false
          explainIssues = true
          disable += setOf(
            "GradleDependency",
            "AndroidGradlePluginVersion",
            "NewerVersionAvailable",
          )
        }
      }

      tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
          jvmTarget.set(JvmTarget.JVM_11)
        }
      }
    }
  }
}
