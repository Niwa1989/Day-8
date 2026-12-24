import com.android.build.gradle.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.JavaVersion
class AndroidLibraryConventionPlugin : Plugin<Project> {
 override fun apply(target: Project) = with(target) {
  pluginManager.apply("com.android.library")
  pluginManager.apply("org.jetbrains.kotlin.android")
  extensions.configure(LibraryExtension::class.java) {
   namespace = "ru.finpulse." + path.trim(':').replace(':', '.')
   compileSdk = 35
   defaultConfig { minSdk = 26 }
   compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  }
  tasks.withType(org.jetbrains.kotlin.gradle.tasks.KotlinCompile::class.java).configureEach {
   compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
  }
 }
}
