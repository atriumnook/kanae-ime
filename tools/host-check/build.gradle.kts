// Android SDK なしで、画面と接続部分を Linux 上で動かして確かめるための独立したビルド。
// 本体と同じソースを Compose Desktop でコンパイルする。APK には一切入らない。
//
//   cd rust && cargo build -p kanae-core && cd ..
//   LC_ALL=C.UTF-8 gradle -p tools/host-check test
//
// 画面の画像は build/screenshots/ に出る。
plugins { kotlin("jvm") version "1.9.24" }

val root = rootDir.resolve("../..").canonicalFile
val compose = "1.5.11"
val bindings = layout.buildDirectory.dir("generated/uniffi")

dependencies {
    kotlinCompilerPluginClasspath("org.jetbrains.compose.compiler:compiler:1.5.14")
    implementation("org.jetbrains.compose.material3:material3-desktop:$compose")
    implementation("org.jetbrains.compose.foundation:foundation-desktop:$compose")
    implementation("org.jetbrains.compose.ui:ui-desktop:$compose")
    implementation("net.java.dev.jna:jna:5.19.1")
    testImplementation("org.jetbrains.compose.ui:ui-test-junit4-desktop:$compose")
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("org.jetbrains.skiko:skiko-awt-runtime-linux-x64:0.7.85.4")
}

val generateBindings by tasks.registering(Exec::class) {
    workingDir = root.resolve("rust")
    inputs.files(root.resolve("rust/kanae-core/src/kanae.udl"), root.resolve("rust/kanae-core/uniffi.toml"))
    outputs.dir(bindings)
    commandLine(
        "cargo", "run", "-q", "-p", "uniffi-bindgen", "--", "generate", "kanae-core/src/kanae.udl",
        "--language", "kotlin", "--no-format", "--out-dir", bindings.get().asFile.path,
    )
}

kotlin.sourceSets {
    main {
        kotlin.srcDir(generateBindings)
        kotlin.srcDirs(root.resolve("core-bridge/src/main/kotlin"), root.resolve("core-ui/src/main/kotlin"))
        // Android に依存しないファイルだけを取り込む
        kotlin.srcDir(root.resolve("app/src/main/kotlin"))
        kotlin.exclude("app/kanae/ime/android/**")
    }
    test {
        kotlin.srcDirs(
            root.resolve("core-bridge/src/test/kotlin"),
            root.resolve("core-ui/src/test/kotlin"),
            root.resolve("app/src/test/kotlin"),
        )
    }
}

tasks.test {
    systemProperty("jna.library.path", root.resolve("rust/target/debug").path)
    systemProperty("screenshots", layout.buildDirectory.dir("screenshots").get().asFile.path)
    systemProperty("core-ui", root.resolve("core-ui/src/main/kotlin").path)
    systemProperty("fonts", root.resolve("app/src/main/res/font").path)
    systemProperty("java.awt.headless", "true")
    testLogging { events("failed"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// 本体で使う新しい Compose では試験的な扱いの外れた部品が、この版ではまだ試験的
kotlin.compilerOptions { optIn.add("androidx.compose.material3.ExperimentalMaterial3Api") }
