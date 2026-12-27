import groovy.json.JsonOutput
import groovy.json.JsonSlurper

class Entry(val id: String, val name: String, val by: String, val url: String, val text: String)

val app = Entry("app:collector", "Collector", "Tamrakar182", "https://github.com/Tamrakar182/Collector", "LICENSE")
val font = Entry("bundled:google-sans-flex", "Google Sans Flex (font)", "The Google Sans Flex Authors", "https://github.com/googlefonts/googlesans-flex", "licenses/GoogleSansFlex-OFL.txt")
val models = listOf(
    Entry("bundled:magic-touch", "Magic Touch v2 (model)", "Google", "https://huggingface.co/litert-community/MediaPipe-InteractiveSegmenter-MagicTouch", "licenses/Apache-2.0.txt"),
    Entry("bundled:efficientdet-lite2", "EfficientDet-Lite2 (model)", "Google", "https://huggingface.co/litert-community/MediaPipe-ObjectDetector-EfficientDet-Lite2", "licenses/Apache-2.0.txt"),
)
val skia = Entry("bundled:skia", "Skia", "Google", "https://skia.org", "licenses/Skia-BSD.txt")
val insideSkia = Entry("bundled:skia-third-party", "Inside Skia", "Libraries compiled into Skia", "", "licenses/Skia-third-party.txt")

val web = listOf(
    Entry("npm:sqlite-wasm", "SQLite Wasm", "The SQLite authors, Thomas Steiner", "https://github.com/sqlite/sqlite-wasm", "licenses/Apache-2.0.txt"),
    Entry("npm:noble-ciphers", "noble-ciphers", "Paul Miller", "https://github.com/paulmillr/noble-ciphers", "licenses/noble-ciphers-MIT.txt"),
    Entry("npm:fflate", "fflate", "Arjun Barrett", "https://github.com/101arrowz/fflate", "licenses/fflate-MIT.txt"),
)

val ownTexts = mapOf(
    "com.github.ajalt.colormath:colormath" to "licenses/colormath-MIT.txt",
    "com.materialkolor:material-kolor" to "licenses/MaterialKolor-MIT.txt",
    "com.materialkolor:material-color-utilities" to "licenses/MaterialKolor-MIT.txt",
    "com.google.protobuf:protobuf-javalite" to "licenses/protobuf-BSD.txt",
    "io.github.alexzhirkevich:qrose-encoder-core" to "licenses/qrose-MIT.txt",
    "io.github.alexzhirkevich:qrose-encoder-matrix" to "licenses/qrose-MIT.txt",
    "org.checkerframework:checker-compat-qual" to "licenses/checker-qual-MIT.txt",
    "org.codehaus.mojo:animal-sniffer-annotations" to "licenses/animal-sniffer-MIT.txt",
)

val notOnIos = Regex(
    "androidx\\.(activity|arch|autofill|concurrent|core|customview|emoji2|interpolator|profileinstaller|startup|tracing|versionedparcelable|window)[.:].*" +
        "|.*[:-]android(-driver)?|com\\.google\\.guava:.*|androidx\\.sqlite:.*|.*:kotlinx-browser|.*-wasm-js",
)

val notOnWeb = Regex(notOnIos.pattern.removeSuffix("|.*:kotlinx-browser|.*-wasm-js") + "|.*:ui-uikit|dev\\.whyoleg\\..*|com\\.squareup\\.okhttp3:.*|.*sqliter.*|.*:native-driver.*")

fun titleOf(text: String) = when {
    "includes the libraries below" in text -> "Various"
    "Apache License" in text -> "Apache License 2.0"
    "SIL OPEN FONT LICENSE" in text -> "SIL Open Font License 1.1"
    "Redistribution and use" in text -> "BSD 3-Clause License"
    "Permission is hereby granted, free of charge" in text -> "MIT License"
    else -> throw GradleException("Unknown licence text: ${text.take(80)}")
}

@Suppress("UNCHECKED_CAST")
fun write(from: File, to: File, extras: List<Entry>, skip: Regex?) {
    val found = (JsonSlurper().parse(from) as Map<String, Any?>)["libraries"] as List<Map<String, Any?>>
    val libraries = found.filterNot { skip?.matches(it["uniqueId"] as String) == true }.map {
        val id = it["uniqueId"] as String
        val licences = it["licenses"] as List<String>
        val text = ownTexts[id] ?: if (licences == listOf("Apache-2.0")) "licenses/Apache-2.0.txt" else
            throw GradleException("$id is under $licences. Add its licence text to licenses/ and to ownTexts in gradle/licences.gradle.kts.")
        val by = (it["developers"] as? List<Map<String, String?>>).orEmpty().mapNotNull { d -> d["name"] }.joinToString()
        val name = (it["name"] as? String)?.takeIf { n -> n.isNotBlank() && "\${" !in n } ?: id.substringAfter(':')
        mapOf("id" to id, "name" to name, "version" to it["artifactVersion"], "by" to by, "url" to (it["website"] ?: ""), "licence" to text)
    }.sortedBy { it["id"] as String }
    if (libraries.size < 20) throw GradleException("Only ${libraries.size} libraries found in $from")
    val all = extras.map { mapOf("id" to it.id, "name" to it.name, "version" to "", "by" to it.by, "url" to it.url, "licence" to it.text) } + libraries
    val texts = all.map { it["licence"] as String }.distinct().sorted().associateWith {
        val text = rootProject.file(it).readText().replace("\r\n", "\n").trim('\n')
        mapOf("name" to titleOf(text), "text" to text)
    }
    to.parentFile.mkdirs()
    to.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(mapOf("libraries" to all, "licences" to texts))) + "\n")
    logger.lifecycle("${to.relativeTo(rootDir)}: ${all.size} entries")
}

tasks.register("updateLicences") {
    group = "documentation"
    description = "Rewrites the lists shown in Settings > Licences."
    dependsOn(":androidApp:exportLibraryDefinitionsRelease", ":composeApp:exportLibraryDefinitions")
    doLast {
        fun found(module: String) = file("$module/build/generated/aboutLibraries/aboutlibraries.json")
        fun list(platform: String) = file("composeApp/src/${platform}Main/composeResources/files/libraries.json")
        write(found("androidApp"), list("android"), listOf(app, font) + models, null)
        write(found("composeApp"), list("ios"), listOf(app, font, skia, insideSkia), notOnIos)
        write(found("composeApp"), list("wasmJs"), listOf(app, font, skia, insideSkia) + web, notOnWeb)
    }
}
