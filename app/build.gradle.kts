import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Credenciales de firma fuera del repositorio: keystore.properties (ignorado por Git) o variables
// de entorno. Si no existen, el APK de release se genera sin firmar.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val releaseKeystore = keystoreProperties.getProperty("storeFile")?.let { rootProject.file(it) }
    ?: rootProject.file("keystore/ridersense-release.jks")
val releaseStorePassword = keystoreProperties.getProperty("storePassword")
    ?: System.getenv("RIDERSENSE_STORE_PASSWORD")
val releaseKeyAlias = keystoreProperties.getProperty("keyAlias")
    ?: System.getenv("RIDERSENSE_KEY_ALIAS") ?: "androiddebugkey"
val releaseKeyPassword = keystoreProperties.getProperty("keyPassword")
    ?: System.getenv("RIDERSENSE_KEY_PASSWORD")
val canSignRelease = releaseKeystore.exists() && releaseStorePassword != null && releaseKeyPassword != null

android {
    namespace = "com.ridersense.luky"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ridersense.luky"
        minSdk = 30
        targetSdk = 35
        versionCode = 11
        versionName = "1.10"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (canSignRelease) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
}
