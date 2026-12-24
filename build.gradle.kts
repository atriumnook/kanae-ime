import com.android.build.gradle.BaseExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val cargoTargetDebug = rootDir.resolve("rust/target/debug")

subprojects {
    plugins.withId("org.jetbrains.kotlin.android") {
        extensions.configure<BaseExtension> {
            compileSdkVersion(36)
            ndkVersion = "27.3.13750724"
            defaultConfig { minSdk = 31 }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
        }
        tasks.withType<KotlinJvmCompile>().configureEach { compilerOptions.jvmTarget = JvmTarget.JVM_17 }
    }
    // 単体テストは端末ではなく手元の JVM で動くので、手元向けにビルドした Rust を読ませる
    tasks.withType<Test>().configureEach {
        systemProperty("jna.library.path", cargoTargetDebug.path)
    }
}
