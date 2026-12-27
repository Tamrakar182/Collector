plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
}

kotlin {
    jvm()
    android {
        namespace = "np.com.manjultamrakar.collector.core.storage"
        compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() } }
        minSdk = libs.versions.minSdk.get().toInt()
    }
    iosArm64()
    iosSimulatorArm64()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(projects.core.sync)
            api(projects.core.analytics)
            api(libs.okio)
            implementation(libs.sqldelight.runtime)
        }
        androidMain.dependencies { implementation(libs.sqldelight.android) }
        iosMain.dependencies { implementation(libs.sqldelight.native) }
        jvmMain.dependencies { implementation(libs.sqldelight.jvm) }
        wasmJsMain.dependencies {
            implementation(projects.core.web)
            npm("@sqlite.org/sqlite-wasm", libs.versions.sqliteWasm.get())
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

sqldelight {
    databases {
        create("CollectorDatabase") {
            packageName.set("np.com.manjultamrakar.collector.storage.db")
            srcDirs.setFrom("src/commonMain/sqldelight/collector")
            schemaOutputDirectory.set(file("src/commonMain/sqldelight/collector/schemas"))
            verifyMigrations.set(true)
        }
        create("AnalyticsDatabase") {
            packageName.set("np.com.manjultamrakar.collector.storage.analyticsdb")
            srcDirs.setFrom("src/commonMain/sqldelight/analytics")
        }
    }
}

tasks.withType<Test>().configureEach { jvmArgs("--enable-native-access=ALL-UNNAMED") }
