plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.subtitler"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.subtitler"
        minSdk = 29
        targetSdk = 35
        // CI 以 -PversionName=1.2.3 -PversionCode=N 覆寫；本機預設值如下
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "1.0.0"
    }

    // 簽章：設定環境變數 KEYSTORE_FILE / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD 時，
    // debug 與 release 都用同一把金鑰，手機才能直接覆蓋更新；未設定時用預設 debug 金鑰（每台機器不同，無法覆蓋更新）。
    val envKeystore = System.getenv("KEYSTORE_FILE")?.takeIf { File(it).exists() }
    signingConfigs {
        if (envKeystore != null) create("app") {
            storeFile = File(envKeystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "subtitler"
            keyAlias = System.getenv("KEY_ALIAS") ?: "subtitler"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "subtitler"
        }
    }
    buildTypes {
        debug { signingConfigs.findByName("app")?.let { signingConfig = it } }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("app") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-common:$media3")

    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
