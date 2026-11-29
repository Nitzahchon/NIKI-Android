plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.niki.app"
    compileSdk = 35

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.niki.app"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
 implementation("com.google.mlkit:face-detection:16.1.7")
 implementation(platform("androidx.compose:compose-bom:2024.10.00")) 

    implementation("androidx.activity:activity-compose:1.9.3") 
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6") 
    implementation("com.google.mlkit:pose-detection:18.0.0-beta5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // NIKI Video and Audio Processing
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
