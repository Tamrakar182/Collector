plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
}

kotlin {
    jvm()
    android {
        namespace = "com.tamrakar.collector.core.storage"
        compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 } }
        minSdk = libs.versions.minSdk.get().toInt()
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(projects.core.analytics)
            api(libs.okio)
            implementation(libs.sqldelight.runtime)
        }
        androidMain.dependencies { implementation(libs.sqldelight.android) }
        iosMain.dependencies { implementation(libs.sqldelight.native) }
        jvmMain.dependencies { implementation(libs.sqldelight.jvm) }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

sqldelight {
    databases {
        create("CollectorDatabase") {
            packageName.set("com.tamrakar.collector.storage.db")
            srcDirs.setFrom("src/commonMain/sqldelight/collector")
            schemaOutputDirectory.set(file("src/commonMain/sqldelight/collector/schemas"))
            verifyMigrations.set(true)
        }
        // Separate file, so clearing diagnostics can never touch a canvas.
        create("AnalyticsDatabase") {
            packageName.set("com.tamrakar.collector.storage.analyticsdb")
            srcDirs.setFrom("src/commonMain/sqldelight/analytics")
        }
    }
}
