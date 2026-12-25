plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// 変換モデル Zenz を入れた、試作のアプリにする。ふつうの Kanae と並べて入れて比べられる
val withZenz = providers.gradleProperty("withZenz").isPresent
val zenz = rootProject.layout.projectDirectory.dir("native/zenz-bridge")

android {
    namespace = "app.kanae.ime"
    defaultConfig {
        applicationId = if (withZenz) "app.kanae.ime.zenz" else "app.kanae.ime"
        targetSdk = 35
        versionCode = 8
        versionName = "0.8.0"
        resValue("string", "app_name", if (withZenz) "Kanae Zenz" else "Kanae")
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true }
    androidResources { noCompress += "gguf" }
    lint { abortOnError = true }
    if (withZenz) sourceSets["main"].apply {
        jniLibs.srcDir(zenz.dir("out"))
        assets.srcDirs(zenz.dir("model"), zenz.dir("assets"))
    }
}

val checkZenz by tasks.registering {
    val needed = listOf("out/arm64-v8a/libkanae_zenz.so", "out/arm64-v8a/libkanae_zenz_fast.so", "model/zenz.gguf").map { zenz.file(it).asFile }
    doLast {
        for (file in needed) check(file.exists()) { "$file がない。先に native/zenz-bridge の build.sh と fetch-model.sh を動かす" }
    }
}
if (withZenz) tasks.named("preBuild") { dependsOn(checkZenz) }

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
