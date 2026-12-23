plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.geopoints"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.geopoints.kln"
        minSdk = 29
        targetSdk = 34
        versionCode = 25
        versionName = "0.24.0"
    }
    signingConfigs {
        create("sideload") {
            storeFile = file("release.keystore")
            storePassword = "geopoints"
            keyAlias = "geopoints"
            keyPassword = "geopoints"
        }
    }
    buildTypes {
        // A release build runs faster than a debug one; signed with the debug key for sideloading.
        release { signingConfig = signingConfigs.getByName("sideload") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation("org.locationtech.proj4j:proj4j:1.3.0") }
