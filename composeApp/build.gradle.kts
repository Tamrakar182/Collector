plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.aboutlibraries)
}

kotlin {
    android {
        namespace = "np.com.manjultamrakar.collector.shared"
        compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() } }
        minSdk = libs.versions.minSdk.get().toInt()
        androidResources { enable = true }
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser { commonWebpackConfig { outputFileName = "collector.js" } }
        binaries.executable()
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
        )
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(projects.core.canvas)
            api(projects.core.storage)
            api(projects.core.analytics)
            api(projects.core.imaging)
            api(projects.core.portable)
            api(projects.core.links)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.resources)
            implementation(libs.compose.material3)
            implementation(libs.compose.material.icons)
            implementation(libs.graphics.shapes)
            implementation(libs.material.kolor)
            implementation(libs.qrose.encoder)
        }
        wasmJsMain.dependencies {
            implementation(projects.core.web)
            implementation(libs.kotlinx.browser)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.kotlinx.coroutines.android)
        }
    }
}

configurations.matching { it.name.startsWith("wasmJs") }.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("org.jetbrains.androidx.graphics:graphics-shapes")).using(module("androidx.graphics:graphics-shapes:${libs.versions.graphicsShapesWeb.get()}"))
    }
}

compose.resources { packageOfResClass = "np.com.manjultamrakar.collector.resources" }

aboutLibraries { offlineMode = true }

tasks.named<Copy>("wasmJsProcessResources") {
    val version = providers.gradleProperty("versionName")
    inputs.property("version", version)
    filesMatching("index.html") { filter { it.replace("@version@", version.get()) } }
}
