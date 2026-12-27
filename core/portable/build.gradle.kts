plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvm()
    android {
        namespace = "np.com.manjultamrakar.collector.core.portable"
        compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() } }
        minSdk = libs.versions.minSdk.get().toInt()
    }
    iosArm64()
    iosSimulatorArm64()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(libs.okio)
        }
        val zlibMain = create("zlibMain") { dependsOn(commonMain.get()) }
        jvmMain.get().dependsOn(zlibMain)
        androidMain.get().dependsOn(zlibMain)
        iosMain.get().dependsOn(zlibMain)
        wasmJsMain.dependencies {
            implementation(projects.core.web)
            npm("fflate", libs.versions.fflate.get())
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(projects.core.storage)
        }
    }
}

tasks.withType<Test>().configureEach { jvmArgs("--enable-native-access=ALL-UNNAMED") }
