plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.freedomfighter.readerscalendar"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.freedomfighter.readerscalendar"
        minSdk = 26
        targetSdk = 36
        versionCode = 39
        versionName = "1.24.0"
    }

    buildTypes { release { isMinifyEnabled = false } }
    // Named here as well as in :speech: this is where the native libraries get stripped on packaging.
    ndkVersion = "27.1.12297006"
    // The calendar dictates an instruction and nothing else: the model that writes summaries and
    // the one that hears another speaker start stay out of the package.
    packaging { jniLibs { excludes += "**/libllama*.so" } }
    androidResources { ignoreAssetsPattern = "!pyannote-segmentation-3.0.bin:!pyannote-segmentation-3.0.bin.LICENSE" }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":speech"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
