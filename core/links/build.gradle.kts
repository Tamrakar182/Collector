plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvm()
    android {
        namespace = "np.com.manjultamrakar.collector.core.links"
        compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() } }
        minSdk = libs.versions.minSdk.get().toInt()
    }
    iosArm64()
    iosSimulatorArm64()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    applyDefaultHierarchyTemplate()

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            api(libs.okio)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        val javaMain by creating { dependsOn(commonMain.get()) }
        jvmMain.get().dependsOn(javaMain)
        androidMain.get().dependsOn(javaMain)
        jvmMain.dependencies { implementation(libs.okhttp) }
        androidMain.dependencies { implementation(libs.okhttp) }
        iosMain.dependencies { implementation(libs.cryptography.cryptokit) }
        wasmJsMain.dependencies {
            implementation(projects.core.web)
            npm("@noble/ciphers", libs.versions.nobleCiphers.get())
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(libs.okio.fakefilesystem)
            implementation(projects.core.sync)
        }
    }
}
