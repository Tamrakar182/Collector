import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutlibraries)
}

val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
fun signing(key: String, variable: String): String? = signing.getProperty(key) ?: System.getenv(variable)?.ifEmpty { null }
val keystore = signing("storeFile", "COLLECTOR_KEYSTORE")

val server = providers.gradleProperty("collector.server").getOrElse("").trim()
val serverAddress = uri(server.ifEmpty { "https://localhost" })

android {
    namespace = "np.com.manjultamrakar.collector"
    compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() } }
    defaultConfig {
        applicationId = "np.com.manjultamrakar.collector"
        manifestPlaceholders["label"] = "Collector"
        manifestPlaceholders["linkScheme"] = serverAddress.scheme
        manifestPlaceholders["linkHost"] = serverAddress.host
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = providers.gradleProperty("versionCode").get().toInt()
        versionName = providers.gradleProperty("versionName").get()
        val statement = """[{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"web","site":"$server"}}]"""
        if (server.isNotEmpty()) resValue("string", "asset_statements", statement.replace("\"", "\\\""))
        buildConfigField("String", "SERVER", "\"$server\"")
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
            applicationIdSuffix = ".debug"
            manifestPlaceholders["label"] = "Collector Debug"
        }
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
    androidResources { noCompress += listOf("tflite", "task") }
    buildFeatures { compose = true; buildConfig = true; resValues = true }
}

androidComponents {
    onVariants { it.sources.manifests.addStaticManifestFile(if (server.isEmpty()) "src/offline/AndroidManifest.xml" else "src/online/AndroidManifest.xml") }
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
