import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

class AndroidApplicationConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("com.android.application")

      extensions.configure<ApplicationExtension> {
        compileSdk = ClipStudioSdk.COMPILE_SDK
        compileSdkMinor = ClipStudioSdk.COMPILE_SDK_MINOR

        defaultConfig {
          minSdk = ClipStudioSdk.MIN_SDK
          targetSdk = ClipStudioSdk.TARGET_SDK
        }

        compileOptions {
          sourceCompatibility = JavaVersion.VERSION_11
          targetCompatibility = JavaVersion.VERSION_11
        }

        lint {
          abortOnError = true
          checkDependencies = true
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
