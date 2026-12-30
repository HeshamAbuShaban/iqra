plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The record's build tag is "#<versionCode>" and the APK's identity is
// versionCode alone. A hardcoded 1 made every local install indistinguishable:
// no record on the device could say which build produced it, and the About
// screen's "0.1.0" was a literal that never changed.
//
// The commit count is a FLOOR, not the value. History rewriting - a squash, a
// rebase, or a fresh clone whose shallow boundary lands mid-history - makes
// `git rev-list --count HEAD` go DOWN while the APK already on a phone stays
// where it was, and Android then refuses the install with
// INSTALL_FAILED_VERSION_DOWNGRADE. That is exactly what happened when the
// count fell 430 -> 425. So the shipped value is `max(count, FLOOR)`, and the
// floor is the highest build known to have shipped: a normal commit above the
// floor is still its own count (the commit-count identity survives), and below
// the floor the install is simply never older than what is already installed.
val VERSION_CODE_FLOOR = 431

fun gitCommitCount(): Int = try {
    val proc = ProcessBuilder("git", "rev-list", "--count", "HEAD")
        .directory(rootProject.projectDir)
        .redirectErrorStream(true)
        .start()
    val out = proc.inputStream.bufferedReader().use { it.readText() }
    proc.waitFor()
    out.trim().toIntOrNull() ?: 1
} catch (_: Exception) {
    1
}

android {
    namespace = "com.iqra.quran"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.iqra.quran"
        minSdk = 24
        targetSdk = 36
        ndk {
            // arm64 only: the 32-bit phone is retired, and shipping a second
            // ABI costs ~26 MB of native libs on every download.
            //
            // -PemulatorAbi=true adds x86_64 for LOCAL testing on the x86_64 AVD,
            // which the arm64-only APK otherwise cannot install on. It is opt-in
            // and off by default, so the released artifact is unchanged.
            val emulatorAbi = providers.gradleProperty("emulatorAbi").orNull == "true"
            abiFilters += if (emulatorAbi) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")
        }
        versionCode = maxOf(gitCommitCount(), VERSION_CODE_FLOOR)
        versionName = "0.2.0"
    }
    signingConfigs {
        // A committed debug key so every CI build shares one signature.
        // Without it each run generates a fresh debug key, every update fails
        // with INSTALL_FAILED_UPDATE_INCOMPATIBLE, and the only remedy is an
        // uninstall - which wipes app data and the user's settings.
        // DEBUG ONLY: this says nothing about, and does not affect, release
        // signing.
        create("sharedDebug") {
            storeFile = rootProject.file("iqra-debug.keystore")
            storePassword = "iqradbg"
            keyAlias = "iqra"
            keyPassword = "iqradbg"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("sharedDebug") }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        // The About screen reads BuildConfig.VERSION_NAME / VERSION_CODE; a
        // hardcoded "0.1.0" there was the reason two installs looked identical.
        buildConfig = true
    }
    packaging {
        resources { excludes += setOf("/META-INF/*") }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2026.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8")

    // The alignment kernel is pure Kotlin and is tested on the JVM, so CI can
    // execute it. This is the only reason the kernel is split out of
    // PhonemeMapper: a numeric routine that CI cannot run is a numeric routine
    // that can be rewritten blind, and two such rewrites were proposed and
    // rejected in one week - both crashed on a negative array index.
    testImplementation("junit:junit:4.13.2")
}
