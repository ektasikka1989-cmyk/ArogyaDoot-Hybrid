import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// BuildHybridAI 2026: Firebase values from local.properties (kept out of Git).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { stream -> load(stream) }
}


// LiteRT-LM requires newer coroutines.
// Force a single compatible version across all dependencies.
configurations.all {
    resolutionStrategy {
        force(
            "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0",
            "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0",
            "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.11.0",
            // sherpa-onnx 1.13.4 Android JNI is built against ORT 1.27.0.
            // Force the exact same native runtime so Gradle cannot select 1.29.x.
            "com.microsoft.onnxruntime:onnxruntime-android:1.27.0"
        )
    }
}

android {
    namespace = "com.example.arfas"

    // AROGYADOOT: same NDK as the :whisper module. r27 ships a 16 KB-aligned libc++_shared.so.
    ndkVersion = "27.0.12077973"
    // The Meta Llama (llama.cpp) bridge in src/main/cpp is no longer built: Gemma 3n (LiteRT-LM)
    // is the offline engine, and libpramaan_llama.so was 4 KB aligned (Android 15+ 16 KB warning).

    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        // BuildHybridAI 2026 competition copy: own app id so it installs beside the original ArogyaDoot.
        applicationId = "com.arogyadoot.hybrid"

        minSdk = 26 // firebase-ai-ondevice (Gemini Nano) needs API 26
        targetSdk = 36

        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner =
            "androidx.test.runner.AndroidJUnitRunner"

        // Current target device is arm64.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        // Firebase project values (not secrets, but kept out of Git): set them in local.properties.
        //   firebase.apiKey=...   firebase.appId=...   firebase.projectId=...   gemini.cloudModel=gemini-3.5-flash
        fun prop(k: String, d: String = "") = "\"" + (localProps.getProperty(k) ?: d) + "\""
        buildConfigField("String", "FIREBASE_API_KEY", prop("firebase.apiKey"))
        buildConfigField("String", "FIREBASE_APP_ID", prop("firebase.appId"))
        buildConfigField("String", "FIREBASE_PROJECT_ID", prop("firebase.projectId"))
        buildConfigField("String", "GEMINI_CLOUD_MODEL", prop("gemini.cloudModel", "gemini-3.5-flash"))
    }

    buildTypes {
        release {
            isMinifyEnabled = false

            proguardFiles(
                getDefaultProguardFile(
                    "proguard-android-optimize.txt"
                ),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,LICENSE,NOTICE}"
        }

        jniLibs {
            // Required for native LiteRT-LM / Sherpa ONNX libraries.
            useLegacyPackaging = true

            pickFirsts += "**/libc++_shared.so" // AROGYADOOT: shipped by :whisper (NDK r27, 16 KB aligned)

            // ONNX Runtime can be supplied by more than one dependency.
            // Package only one copy when duplicates exist.
            pickFirsts += "**/libonnxruntime.so"

            // Sherpa ONNX native libraries.
            pickFirsts += "**/libsherpa-onnx-jni.so"
            pickFirsts += "**/libsherpa-onnx-c-api.so"
            pickFirsts += "**/libsherpa-onnx-cxx-api.so"
        }
    }
}

// Match LiteRT-LM's JVM-default configuration.
tasks
    .withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>()
    .configureEach {

        compilerOptions {
            jvmTarget.set(
                org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
            )

            freeCompilerArgs.add("-Xjvm-default=all")
        }
    }

dependencies {

    // AROGYADOOT: Hindi / Devanagari text on medicine strips, MCP cards and registers (offline)
    implementation("com.google.mlkit:text-recognition-devanagari:16.0.1")

    // -------------------------------------------------------------------------
    // Coroutines
    // -------------------------------------------------------------------------
	implementation(project(":whisper"))

    // -------------------------------------------------------------------------
    // Firebase AI Logic hybrid inference (BuildHybridAI 2026): Gemini Nano on the phone + Gemini in the cloud.
    // Versions from firebase.google.com/docs/ai-logic/hybrid/android/get-started (28 Nov 2026).
    // -------------------------------------------------------------------------
    implementation("com.google.firebase:firebase-ai:18.2.0")
    implementation("com.google.firebase:firebase-ai-ondevice:16.0.0-beta08")
    implementation("com.google.firebase:firebase-appcheck-debug:20.1.0")

    implementation(
        "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0"
    )

    implementation(
        "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0"
    )


    // -------------------------------------------------------------------------
    // LiteRT-LM — Local LLM
    // -------------------------------------------------------------------------

    implementation(
        "com.google.ai.edge.litertlm:litertlm-android:0.16.1"
    )


    // -------------------------------------------------------------------------
    // ONNX Runtime
    // -------------------------------------------------------------------------

    implementation(
        "com.microsoft.onnxruntime:onnxruntime-android:1.27.0"
    )


    // -------------------------------------------------------------------------
    // Sherpa-ONNX — Offline TTS
    // -------------------------------------------------------------------------

    implementation(
        "com.github.k2-fsa:sherpa-onnx:1.13.4"
    )


    // -------------------------------------------------------------------------
    // ML Kit
    // -------------------------------------------------------------------------

    implementation(
        "com.google.mlkit:text-recognition:16.0.1"
    )

    implementation(
        "com.google.mlkit:object-detection:17.0.2"
    )

    implementation(
        "com.google.mlkit:barcode-scanning:17.3.0"
    )


    // -------------------------------------------------------------------------
    // AR + Networking
    // -------------------------------------------------------------------------

    implementation(libs.okhttp)
    implementation(libs.arcore)
    implementation(libs.sceneview)


    // -------------------------------------------------------------------------
    // AndroidX
    // -------------------------------------------------------------------------

    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)


    // -------------------------------------------------------------------------
    // Jetpack Compose
    // -------------------------------------------------------------------------

    implementation(
        platform(libs.androidx.compose.bom)
    )

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material.icons.extended)


    // -------------------------------------------------------------------------
    // Tests
    // -------------------------------------------------------------------------

    testImplementation(libs.junit)

    androidTestImplementation(
        platform(libs.androidx.compose.bom)
    )

    androidTestImplementation(
        libs.androidx.compose.ui.test.junit4
    )

    androidTestImplementation(
        libs.androidx.espresso.core
    )

    androidTestImplementation(
        libs.androidx.junit
    )

    debugImplementation(
        libs.androidx.compose.ui.test.manifest
    )

    debugImplementation(
        libs.androidx.compose.ui.tooling
    )
}