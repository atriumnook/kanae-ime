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
        versionCode = 2
        versionName = "0.2.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    // どこでビルドしても同じ鍵で署名する。鍵が変わると上書きで更新できず、学習も消える
    signingConfigs {
        getByName("debug") {
            storeFile = file("signing/kanae.keystore")
            storePassword = "removed"
            keyAlias = "kanae"
            keyPassword = "removed"
        }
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
    testImplementation(libs.jna)
    testImplementation(libs.junit)
}
