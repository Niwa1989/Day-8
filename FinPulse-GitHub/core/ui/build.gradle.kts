plugins { id("finpulse.android.library"); alias(libs.plugins.kotlin.compose) }
android { buildFeatures { compose = true } }
dependencies { implementation(project(":core:model")); implementation(libs.coroutines); implementation(platform(libs.compose.bom)); implementation(libs.compose.ui); implementation(libs.compose.material); implementation(libs.compose.foundation); implementation(libs.lifecycle); implementation(libs.lifecycle.vm); implementation(libs.hilt.compose); implementation(libs.paging) }
