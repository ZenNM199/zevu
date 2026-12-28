import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("rust")
}

val tauriProperties = Properties().apply {
    val propFile = file("tauri.properties")
    if (propFile.exists()) {
        propFile.inputStream().use { load(it) }
    }
}

android {
    compileSdk = 35
    namespace = "id.zevu.app"
    defaultConfig {
        manifestPlaceholders["usesCleartextTraffic"] = "false"
        applicationId = "id.zevu.app"
        minSdk = 24
        targetSdk = 35
        versionCode = tauriProperties.getProperty("tauri.android.versionCode", "1").toInt()
        versionName = tauriProperties.getProperty("tauri.android.versionName", "1.0")
        // 0.2.0: bahasa pustaka hanya Indonesia+English, terjemahan
        // Cina/Jepang dll dari AndroidX tidak ikut masuk APK.
        androidResources { localeFilters += listOf("en", "in", "id") }
    }
    buildTypes {
        getByName("debug") {
            manifestPlaceholders["usesCleartextTraffic"] = "true"
            isDebuggable = true
            isJniDebuggable = true
            isMinifyEnabled = false
            packaging {
                jniLibs.keepDebugSymbols.add("*/arm64-v8a/*.so")
                jniLibs.keepDebugSymbols.add("*/armeabi-v7a/*.so")
                jniLibs.keepDebugSymbols.add("*/x86/*.so")
                jniLibs.keepDebugSymbols.add("*/x86_64/*.so")
            }
        }
        getByName("release") {
            isMinifyEnabled = false
            proguardFiles(
                *fileTree(".") {
                  include("**/*.pro")
                  exclude("build/**")
                }.files.toTypedArray()
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    buildFeatures {
        buildConfig = true
    }
    packaging {
        // 0.2.2: .so dikompresi di APK (legacy packaging = extractNativeLibs).
        // Android mengekstraknya saat instal, System.loadLibrary di Rust.kt
        // jalan seperti biasa; tukarannya instal sedikit lebih lama + ruang
        // ekstrak, rasa aplikasi sama. R8 SENGAJA mati: proguard-tauri.pro
        // bahkan menunjuk package lama id.zevu.app, dan @Command Tauri +
        // JavascriptInterface + metode JNI dipanggil lewat refleksi/nama —
        // keep rules belum terbukti aman, jangan judi demi dex.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            pickFirsts += "META-INF/androidx/annotation/annotation/LICENSE.txt"
            pickFirsts += "META-INF/LICENSE*"
            pickFirsts += "META-INF/NOTICE*"
            pickFirsts += "commonMain/**"
            pickFirsts += "nonJvmMain/**"
            pickFirsts += "jvmMain/**"
            pickFirsts += "androidMain/**"
            pickFirsts += "META-INF/kotlin-project-structure-metadata.json"
            pickFirsts += "META-INF/**"
            excludes += "META-INF/*.SF"
            excludes += "META-INF/*.DSA"
            excludes += "META-INF/*.RSA"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_1_8
    }
}

rust {
    rootDirRel = "../../../"
}

dependencies {
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-process:2.10.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.4")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.0")
}

apply(from = file("tauri.build.gradle.kts"))
