pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Collector"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
include(":core:model", ":core:analytics", ":core:canvas", ":core:storage", ":core:imaging", ":segmentation:magic-touch", ":composeApp", ":androidApp")
