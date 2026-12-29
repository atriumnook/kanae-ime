plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// native/mozc-bridge/build.sh が作る。Bazel で10分以上かかるので、Gradle からは作らない
val mozcLibs = rootProject.layout.projectDirectory.dir("native/mozc-bridge/out")

android {
    namespace = "app.kanae.bridge"
    sourceSets["main"].jniLibs.srcDir(mozcLibs)
}

val checkMozc by tasks.registering {
    val library = mozcLibs.file("arm64-v8a/libkanae_mozc.so").asFile
    doLast {
        check(library.exists()) { "$library がない。先に native/mozc-bridge/build.sh を動かす" }
    }
}
tasks.named("preBuild") { dependsOn(checkMozc) }

/** cargo を呼び、出力をディレクトリ1つに置く。 */
abstract class CargoTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val rustDir: DirectoryProperty
    @get:Input abstract val arguments: ListProperty<String>
    @get:Input @get:Optional abstract val ndk: Property<String>
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun run() {
        output.get().asFile.deleteRecursively()
        output.get().asFile.mkdirs()
        exec.exec {
            workingDir(rustDir)
            ndk.orNull?.let { environment("ANDROID_NDK_HOME", it) }
            commandLine(listOf("cargo") + arguments.get().map { it.replace("{out}", output.get().asFile.path) })
        }
    }
}

val rust = rootProject.layout.projectDirectory.dir("rust")
val rustSources = fileTree(rust) { exclude("target/**") }

val generateBindings by tasks.registering(CargoTask::class) {
    description = "kanae.udl から Kotlin のバインディングを作る"
    sources.from(rustSources)
    rustDir = rust
    arguments = listOf(
        "run", "-q", "-p", "uniffi-bindgen", "--", "generate", "kanae-core/src/kanae.udl",
        "--language", "kotlin", "--no-format", "--out-dir", "{out}",
    )
}

val buildRustAndroid by tasks.registering(CargoTask::class) {
    description = "kanae-core を arm64-v8a 向けにビルドする"
    sources.from(rustSources)
    rustDir = rust
    ndk = androidComponents.sdkComponents.ndkDirectory.map { it.asFile.path }
    arguments = listOf("ndk", "-t", "arm64-v8a", "-P", "31", "-o", "{out}", "build", "--release", "-p", "kanae-core")
}

val buildRustHost by tasks.registering(Exec::class) {
    description = "単体テスト用に、手元の JVM が読める kanae-core をビルドする"
    workingDir(rust)
    commandLine("cargo", "build", "-p", "kanae-core")
}

androidComponents.onVariants { variant ->
    variant.sources.java?.addGeneratedSourceDirectory(generateBindings, CargoTask::output)
    variant.sources.jniLibs?.addGeneratedSourceDirectory(buildRustAndroid, CargoTask::output)
}
rootProject.subprojects { tasks.withType<Test>().configureEach { dependsOn(buildRustHost) } }

dependencies {
    implementation(variantOf(libs.jna) { artifactType("aar") })
    // 端末用の aar には PC 用のネイティブ部分が入っていない
    testImplementation(libs.jna)
    testImplementation(libs.junit)
}
