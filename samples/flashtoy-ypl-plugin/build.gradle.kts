plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "app.openthermalprint.flashtoyyplplugin"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.openthermalprint.flashtoyyplplugin"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0-test"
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
    implementation(project(":sdk:plugin-api"))
    testImplementation(libs.junit)
}
