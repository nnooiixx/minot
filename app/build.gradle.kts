import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "fr.minot"
    compileSdk = 37
    compileSdkMinor = 2
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "fr.minot"
        minSdk = 24
        targetSdk = 37
        versionCode = 3
        versionName = "0.3.0"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                abiFilters += listOf("arm64-v8a", "x86_64")
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
}

val rustOutputDir = layout.buildDirectory.dir("rust-jniLibs")
val ndkHome = providers.environmentVariable("ANDROID_NDK_HOME")
    .orElse(androidComponents.sdkComponents.ndkDirectory.map { it.asFile.absolutePath })
    .get()

android.sourceSets.getByName("main").jniLibs.directories.add(rustOutputDir.get().asFile.absolutePath)

val buildRust = tasks.register<Exec>("buildRust") {
    group = "build"
    description = "Compile le cœur Rust pour les ABI Android 64 bits"
    workingDir = rootProject.file("core-rust")
    inputs.files(
        fileTree(rootProject.file("core-rust")) {
            include("Cargo.toml", "Cargo.lock", "src/**/*.rs")
        },
        rootProject.file(".cargo/config.toml"),
    )
    outputs.dir(rustOutputDir)
    environment("ANDROID_NDK_HOME", ndkHome)
    commandLine(
        "cargo",
        "ndk",
        "--target",
        "arm64-v8a",
        "--target",
        "x86_64",
        "--platform",
        "24",
        "--output-dir",
        rustOutputDir.get().asFile.absolutePath,
        "--manifest-path",
        rootProject.file("core-rust/Cargo.toml").absolutePath,
        "build",
        "--release",
    )
}

val testRust = tasks.register<Exec>("testRust") {
    group = "verification"
    description = "Exécute les tests du cœur Rust"
    workingDir = rootProject.file("core-rust")
    commandLine(
        "cargo",
        "test",
        "--manifest-path",
        rootProject.file("core-rust/Cargo.toml").absolutePath,
    )
}

tasks.named("preBuild") {
    dependsOn(buildRust)
}

tasks.named("check") {
    dependsOn(testRust)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.litertlm.android)
    ksp(libs.room.compiler)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
