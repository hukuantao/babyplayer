import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 版本号唯一来源：仓库根目录的 version.properties。
// CI 发布时会传 -PappVersion=<tag>，本地打包用文件里的值；
// versionCode 一律由 versionName 推导（major*10000 + minor*100 + patch），
// 保证本地包和 CI 包互相可覆盖安装。
val versionProps = Properties().apply {
    val file = rootProject.file("version.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val appVersionName = (project.findProperty("appVersion") as String?)?.removePrefix("v")
    ?: versionProps.getProperty("versionName", "0.0.1")

fun versionCodeOf(version: String): Int {
    val parts = version.split('.', '-', '+', '_').mapNotNull { part ->
        part.takeWhile { it.isDigit() }.toIntOrNull()
    }
    val major = parts.getOrElse(0) { 0 }
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    return major * 10000 + minor * 100 + patch
}

val appVersionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull()
    ?: versionCodeOf(appVersionName).takeIf { it > 0 } ?: 1

// 发布签名：CI 通过环境变量提供固定 keystore（GitHub Secret 里的 base64 解码成文件）；
// 本地没配置时沿用本机 debug keystore（同一把钥匙），保证本地包和 CI 包可以互相覆盖安装，
// 也保证应用内更新能直接覆盖旧版本（签名不一致时 Android 会拒绝安装）。
val fixedKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val localDebugKeystore = File(System.getProperty("user.home"), ".android/debug.keystore")

android {
    namespace = "com.babyplayer.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.babyplayer.app"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        // CI 发布包只保留真机用到的 ARM 架构，安装包更小、下载更快；
        // 本地 debug 包仍然包含全部架构，方便在模拟器上调试。
        if ((project.findProperty("abiFilter") as String?)?.lowercase() == "arm") {
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
    }

    signingConfigs {
        create("release") {
            val keystore = fixedKeystorePath?.let { File(it) }?.takeIf { it.exists() }
                ?: localDebugKeystore
            storeFile = keystore
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: "android"
            keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "androiddebugkey"
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: "android"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // R8 压缩未混淆的 Compose / ML Kit 代码，安装包体积可减少一半以上
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        getByName("main") {
            // 局域网遥控的纯 Kotlin 代码与 Windows 桌面版共用
            java.srcDir("../shared/src/main/kotlin")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")

    // 距离保护：CameraX 前置摄像头 + ML Kit 人脸检测
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("com.google.mlkit:face-detection:16.1.7")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
