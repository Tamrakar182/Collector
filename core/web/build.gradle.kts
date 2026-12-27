plugins { alias(libs.plugins.kotlin.multiplatform) }

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    sourceSets {
        wasmJsMain.dependencies {
            api(libs.kotlinx.browser)
            api(libs.kotlinx.coroutines.core)
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
