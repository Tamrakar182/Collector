import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.sqldelight) apply false
    alias(libs.plugins.aboutlibraries) apply false
}

// Otherwise the bytecode version follows whichever JDK happens to run Gradle.
subprojects {
    tasks.withType<KotlinJvmCompile>().configureEach { compilerOptions.jvmTarget = JvmTarget.JVM_17 }
}

apply(from = "gradle/licences.gradle.kts")
