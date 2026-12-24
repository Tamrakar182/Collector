plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.tamrakar.collector"
    compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.tamrakar.collector"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.compileSdk.get().toInt()
        versionCode = 2
        versionName = "0.2.0"
        // The segmentation runtime is 17 MB per processor type; this one covers phones from about 2016 on.
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        release {
            // Signed with the debug key until a release key exists, so it can be profiled locally.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Models are memory-mapped, which needs them uncompressed.
    androidResources { noCompress += listOf("tflite", "task") }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(projects.composeApp)
    implementation(projects.segmentation.magicTouch)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.okio)
    implementation(libs.kotlinx.serialization.json)
}
