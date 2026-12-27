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
        fun tool(address: String, layout: String, group: String, module: String) = ivy(address) {
            patternLayout { artifact(layout) }
            metadataSources { artifact() }
            content { includeModule(group, module) }
        }
        tool("https://nodejs.org/dist/", "v[revision]/[artifact](-v[revision]-[classifier]).[ext]", "org.nodejs", "node")
        tool("https://github.com/yarnpkg/yarn/releases/download/", "v[revision]/[artifact](-v[revision]).[ext]", "com.yarnpkg", "yarn")
        tool("https://github.com/WebAssembly/binaryen/releases/download/", "version_[revision]/[module]-version_[revision]-[classifier].[ext]", "com.github.webassembly", "binaryen")
    }
}
rootProject.name = "Collector"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
include(":core:model", ":core:analytics", ":core:canvas", ":core:storage", ":core:imaging", ":core:portable", ":core:links", ":core:sync", ":core:web", ":segmentation:magic-touch", ":composeApp", ":androidApp")
