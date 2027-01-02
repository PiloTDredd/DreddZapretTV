import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ключ подписи релиза: keystore.properties (локально, не в git) или переменные окружения (GitHub Actions).
// ВАЖНО: все версии подписываются ОДНИМ ключом, иначе обновление не встанет поверх.
val signProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signValue(key: String, env: String): String? = signProps.getProperty(key) ?: System.getenv(env)

android {
    namespace = "com.pilotdredd.dreddzapret"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.pilotdredd.dreddzapret"
        minSdk = 24
        targetSdk = 37
        versionCode = 19
        versionName = "2.5.2"
    }

    signingConfigs {
        create("release") {
            val store = signValue("storeFile", "DZ_KEYSTORE_FILE")
            if (store != null) {
                storeFile = rootProject.file(store)
                storePassword = signValue("storePassword", "DZ_KEYSTORE_PASSWORD")
                keyAlias = signValue("keyAlias", "DZ_KEY_ALIAS")
                keyPassword = signValue("keyPassword", "DZ_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signValue("storeFile", "DZ_KEYSTORE_FILE") != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Журнал Android в обычных тестах — заглушка
    testOptions { unitTests.isReturnDefaultValues = true }
    packaging {
        // byedpi запускается как отдельный процесс из nativeLibraryDir
        jniLibs { useLegacyPackaging = true }
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(bom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
    // QR-код с адресом лога (только кодирование, без камеры)
    implementation("com.google.zxing:core:3.5.3")
}
