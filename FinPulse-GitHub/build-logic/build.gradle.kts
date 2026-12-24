plugins { `kotlin-dsl` }
repositories { google(); mavenCentral(); gradlePluginPortal() }
dependencies { implementation("com.android.tools.build:gradle:8.9.1"); implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.1.20") }
gradlePlugin { plugins { register("androidLibrary") { id = "finpulse.android.library"; implementationClass = "AndroidLibraryConventionPlugin" } } }
