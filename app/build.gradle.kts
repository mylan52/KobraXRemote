
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fr.kobrax.remote"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.kobrax.remote"
        minSdk = 26
        targetSdk = 35
        versionCode = 37
        versionName = "1.5.2"
    }

    // Clé de signature de débogage stable pour permettre les mises à jour APK
    // successives depuis Codemagic sans désinstaller l'application.
    signingConfigs {
        getByName("debug") {
            storeFile = file("kxremote-debug.keystore")
            storeType = "JKS"
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            // Réutilise la clé stable existante afin de conserver la compatibilité
            // de mise à jour avec les APK précédemment installés.
            storeFile = file("kxremote-debug.keystore")
            storeType = "JKS"
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.upokecenter:cbor:4.5.6")
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.0.21")
}
