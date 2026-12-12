import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

internal val Project.libs: VersionCatalog
  get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal object ClipStudioSdk {
  const val COMPILE_SDK = 37
  const val COMPILE_SDK_MINOR = 2
  const val TARGET_SDK = 37
  const val MIN_SDK = 35
}
