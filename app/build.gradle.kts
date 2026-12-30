plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// 変換モデル nagamochi。APK に入れる
val zenz = rootProject.layout.projectDirectory.dir("native/zenz-bridge")

android {
    namespace = "app.kanae.ime"
    defaultConfig {
        applicationId = "app.kanae.ime"
        targetSdk = 35
        versionCode = 16
        versionName = "0.12.2"
        resValue("string", "app_name", "Kanae")
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        // 端末に入れるのはこちら。デバッグビルドは Compose の描画が遅く、速さを測っても当てにならない
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 手元で試すときの鍵。いつもの鍵での署名は CI の tools/sign-apk.sh が行う
            signingConfig = signingConfigs["debug"]
        }
    }
    buildFeatures { compose = true }
    androidResources { noCompress += "gguf" }
    lint { abortOnError = true }
    sourceSets["main"].apply {
        jniLibs.srcDir(zenz.dir("out"))
        assets.srcDir(zenz.dir("model"))
    }
}

val checkZenz by tasks.registering {
    val needed = listOf("out/arm64-v8a/libkanae_zenz.so", "out/arm64-v8a/libkanae_zenz_fast.so", "model/nagamochi.gguf").map { zenz.file(it).asFile }
    doLast {
        for (file in needed) check(file.exists()) { "$file がない。先に native/zenz-bridge の build.sh と fetch-model.sh を動かす" }
    }
}
tasks.named("preBuild") { dependsOn(checkZenz) }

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
