plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ahmed.island"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ahmed.island"
        minSdk = 31
        targetSdk = 35
        versionCode = 2
        versionName = "2.0"
    }

    // Fixed signing key so every new build installs over the old one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("island.keystore")
            storePassword = "island123"
            keyAlias = "island"
            keyPassword = "island123"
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
