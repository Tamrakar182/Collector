import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutlibraries)
}

// Release signing comes from keystore.properties, which is not checked in, or from the environment on GitHub.
// See docs/RELEASING.md.
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
fun signing(key: String, variable: String): String? = signing.getProperty(key) ?: System.getenv(variable)?.ifEmpty { null }
val keystore = signing("storeFile", "COLLECTOR_KEYSTORE")

android {
    namespace = "com.tamrakar.collector"
    compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.tamrakar.collector"
        manifestPlaceholders["label"] = "Collector"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.compileSdk.get().toInt()
        versionCode = 3
        versionName = "0.3.0"
        // The segmentation runtime is 17 MB per processor type; this one covers phones from about 2016 on.
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = rootProject.file(keystore)
            storePassword = signing("storePassword", "COLLECTOR_KEYSTORE_PASSWORD")
            keyAlias = signing("keyAlias", "COLLECTOR_KEY_ALIAS")
            keyPassword = signing("keyPassword", "COLLECTOR_KEY_PASSWORD")
        }
    }
    buildTypes {
        debug {
            // A separate app, so that development never touches the collections in the real one.
            applicationIdSuffix = ".debug"
            manifestPlaceholders["label"] = "Collector Debug"
        }
        release {
            // Without a release key, the debug key lets anyone build and profile it. The release workflow refuses that.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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

aboutLibraries { offlineMode = true }
