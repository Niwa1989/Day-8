plugins { alias(libs.plugins.android.application); alias(libs.plugins.kotlin.android); alias(libs.plugins.kotlin.compose); alias(libs.plugins.kotlin.serialization); alias(libs.plugins.hilt); alias(libs.plugins.ksp) }
android {
 namespace = "ru.finpulse.app"; compileSdk = 35
 defaultConfig { applicationId = "ru.finpulse.app"; minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "1.0" }
 buildFeatures { compose = true }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { jvmToolchain((findProperty("finpulseJdk") ?: "21").toString().toInt()); compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
dependencies {
 implementation(project(":core:model")); implementation(project(":core:database")); implementation(project(":core:network")); implementation(project(":core:ui"))
 implementation(project(":feature:dashboard")); implementation(project(":feature:transactions")); implementation(project(":feature:budgets")); implementation(project(":feature:analytics")); implementation(project(":feature:settings"))
 implementation(libs.activity); implementation(libs.fragment); implementation(libs.biometric); implementation(libs.navigation); implementation(libs.serialization); implementation(libs.work); implementation(libs.hilt.work)
 implementation(libs.hilt); ksp(libs.hilt.compiler)
 implementation(platform(libs.compose.bom)); implementation(libs.compose.ui); implementation(libs.compose.material); implementation(libs.compose.foundation); implementation(libs.lifecycle); implementation(libs.lifecycle.vm); implementation(libs.hilt.compose); implementation(libs.paging)
}
