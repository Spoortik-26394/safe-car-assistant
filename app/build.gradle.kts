plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "carassistant.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "carassistant.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation(project(":core")) }
