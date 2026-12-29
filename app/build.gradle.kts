plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

android {
    namespace = "com.pronet.android"
    compileSdk = 36
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "com.pronet.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 20
        versionName = "1.0.0"
        // MVP targets physical ARM phones; x86 emulator images are not shipped.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    signingConfigs {
        create("release") {
            // Stable key outside repo/temp; env or keystore.properties. Never generated silently.
            val props = java.util.Properties().apply {
                val f = rootProject.file("keystore.properties")
                if (f.exists()) f.inputStream().use { load(it) }
            }
            storeFile = file(System.getenv("PRONET_KEYSTORE") ?: props.getProperty("storeFile") ?: "${System.getProperty("user.home")}/workspace/pronet-signing/pronet-release.keystore")
            storePassword = System.getenv("PRONET_STORE_PASSWORD") ?: props.getProperty("storePassword") ?: "android"
            keyAlias = System.getenv("PRONET_KEY_ALIAS") ?: props.getProperty("keyAlias") ?: "androiddebugkey"
            keyPassword = System.getenv("PRONET_KEY_PASSWORD") ?: props.getProperty("keyPassword") ?: "android"
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug { isMinifyEnabled = false }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    buildFeatures { compose = true }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Xray geo data files are large and unused by the MVP routing rules.
        // geoip.dat/geosite.dat MUST ship: routing rules reference geosite:
        // categories and core start fails without the files in filesDir.
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Real liquid glass (refraction + blur) for Compose, Apache-2.0.
    // https://github.com/Kyant0/AndroidLiquidGlass
    implementation("io.github.kyant0:backdrop:1.0.6")
    implementation("io.github.kyant0:shapes:1.2.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    // Xray-core Android wrapper (LGPL-3.0), pinned release v26.11.9.
    // Fetched by scripts/fetch-core.sh; not committed to the repository.
    implementation(files("libs/libv2ray.aar"))
    // Real camera QR scanning + QR generation.
    val cameraX = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraX")
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    // Real org.json for JVM unit tests (android.jar only has stubs).
    testImplementation("org.json:json:20240303")
}
