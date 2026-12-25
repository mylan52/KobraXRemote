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
        versionCode = 89
        versionName = "1.7.34-alpha"
    }

    // Debug keeps the historical key for local/debug continuity only.
    signingConfigs {
        getByName("debug") {
            storeFile = file("kxremote-debug.keystore")
            storeType = "JKS"
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            // Dedicated production key supplied only through Codemagic secrets.
            // Never commit the keystore or its passwords to the repository.
            storeFile = file("anyremote-release.keystore")
            storeType = "JKS"
            storePassword = System.getenv("ANYREMOTE_STORE_PASSWORD") ?: ""
            keyAlias = System.getenv("ANYREMOTE_KEY_ALIAS") ?: ""
            keyPassword = System.getenv("ANYREMOTE_KEY_PASSWORD") ?: ""
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        buildConfig = true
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
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.core:core:1.15.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.upokecenter:cbor:4.5.6")
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.0.21")
}
