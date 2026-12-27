import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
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
        // Bêtas et version stable sont la même application : chacune remplace la précédente et garde ses données.
        // La stable (99) passe après toutes les bêtas du même numéro.
        val beta = providers.gradleProperty("minot.beta").orNull?.toInt()?.also { require(it in 1..98) }
        versionCode = 18 * 100 + (beta ?: 99)
        versionName = "0.14.0"
        if (beta != null) versionNameSuffix = "-beta.$beta"
        // Réservé aux essais Debug, installés à part.
        providers.gradleProperty("minot.suffix").orNull?.takeIf { it.isNotBlank() }?.let { applicationIdSuffix = it }
        manifestPlaceholders["label"] = providers.gradleProperty("minot.label").orNull?.takeIf { it.isNotBlank() } ?: "@string/app_name"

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
        isCoreLibraryDesugaringEnabled = true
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
            // Le DSP charge son code depuis un fichier : les bibliothèques doivent être extraites à l’installation.
            useLegacyPackaging = true
            // Uniquement les NPU des Snapdragon 8 Elite (V79) et 8 Elite Gen 5 (V81), sans les compilateurs.
            excludes += listOf(
                "**/libQnnHtpPrepare.so", "**/libQnnDsp*.so", "**/libQnnGpu*.so", "**/libQnnLpai*.so",
                "**/libLiteRtCompilerPlugin*.so",
            ) + listOf("V65", "V66", "V68", "V69", "V73", "V75", "V85").map { "**/libQnnHtp$it*.so" }
            keepDebugSymbols += "**/libQnnHtp*Skel.so"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxHeapSize = "2g" }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.nio)
    implementation(project(":long"))
    implementation(libs.jsoup)
    implementation(libs.okhttp)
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
    implementation(libs.coroutines.android)
    implementation(libs.litertlm.android)
    implementation(libs.npu.qualcomm)
    implementation(libs.qnn.runtime)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.mlkit.text)
    implementation(libs.pdfbox)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
}
