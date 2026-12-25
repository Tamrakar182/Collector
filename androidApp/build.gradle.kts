import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutlibraries)
}

/** From keystore.properties, which is not checked in, or from the environment in CI. See docs/RELEASING.md. */
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
    for (key in listOf("storeFile", "storePassword", "keyAlias", "keyPassword")) {
        System.getenv("COLLECTOR_$key")?.takeIf { it.isNotEmpty() }?.let { setProperty(key, it) }
    }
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
    signingConfigs {
        if (signing.containsKey("storeFile")) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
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
