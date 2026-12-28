import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ldjx.accountmanager.session"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

// sing-box dibuang dari build HP (18 Des 2026): biner pihak ketiga itu cuma
// dipakai proxy-pool langganan yang sudah tidak ada UI-nya; tunnel VPS Zevu
// jalan lewat JSch (VpsTunnel.kt) dan tidak menyentuhnya. Kalau kode pool
// lama kepanggil, engine_api() gagal memuat .so dengan error biasa.

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation(project(":tauri-android"))
    implementation(files("libs/jsch-0.2.21.jar")) // vendored: Maven SSL gagal di VM ini
}
