plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.kanae.ime"
    defaultConfig {
        applicationId = "app.kanae.ime"
        targetSdk = 35
        versionCode = 6
        versionName = "0.6.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true }
    lint { abortOnError = true }
}

dependencies {
    implementation(project(":core-ui"))
    implementation(project(":core-bridge"))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.savedstate)
    implementation(libs.autofill)
    testImplementation(libs.jna)
    testImplementation(libs.junit)
}
