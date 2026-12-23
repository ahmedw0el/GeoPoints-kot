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
        versionCode = 21
        versionName = "0.20.0"
    }
    buildTypes {
        // A release build runs faster than a debug one; signed with the debug key for sideloading.
        release { signingConfig = signingConfigs.getByName("debug") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation("org.locationtech.proj4j:proj4j:1.3.0") }
