import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.tamrakar.collector.segmentation.magictouch"
    compileSdk { version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(projects.core.imaging)
    implementation(projects.core.analytics)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mediapipe.tasks.vision)
}

/** Model weights are not checked in. Both are published under Apache 2.0; see licenses/Models.txt. */
abstract class FetchModels : DefaultTask() {
    @get:Input abstract val models: MapProperty<String, String>
    @get:Internal abstract val nearby: DirectoryProperty
    @get:OutputDirectory abstract val into: DirectoryProperty

    @TaskAction fun fetch() = models.get().forEach { (name, spec) ->
        val (sha, address) = spec.split(' ')
        val target = into.file(name).get().asFile
        if (target.exists() && target.sha256() == sha) return@forEach
        val copy = nearby.file(name).get().asFile
        val part = File(temporaryDir, name)
        if (copy.exists() && copy.sha256() == sha) copy.copyTo(part, overwrite = true) else {
            logger.lifecycle("Fetching $name")
            URI(address).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
        }
        if (part.sha256() != sha) throw GradleException("$name is not the expected model; its checksum differs")
        part.copyTo(target, overwrite = true)
        part.delete()
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; digest.update(b, 0, n) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

val fetchModels = tasks.register<FetchModels>("fetchModels") {
    // The same files are used by CutOut; a copy beside this project saves downloading 43 MB.
    nearby = rootProject.layout.projectDirectory.dir("../CutOut/app/src/main/assets")
    models.put("segment.task", "38431bc66b883404e8397f74c3579404315b9b52b04a46c6346fe906a7309b03 https://huggingface.co/litert-community/MediaPipe-InteractiveSegmenter-MagicTouch/resolve/main/interactive_segmentation.task")
    models.put("detect.tflite", "5d4ebec1029bc9907aeadb9e7b4ac9cb1da6a19d01ad375210a9ae18ba173302 https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite2/float16/latest/efficientdet_lite2.tflite")
}

/** MediaPipe's notice for the native code inside it. Android builds leave it out, but its licences require it. */
abstract class ExtractNotice : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val library: ConfigurableFileCollection
    @get:OutputDirectory abstract val into: DirectoryProperty

    @TaskAction fun extract() = ZipFile(library.singleFile).use { zip ->
        val notice = zip.getEntry("META-INF/NOTICE") ?: throw GradleException("MediaPipe no longer has META-INF/NOTICE; find where it went")
        zip.getInputStream(notice).use { input -> into.file("mediapipe-notice.txt").get().asFile.outputStream().use { input.copyTo(it) } }
    }
}

val mediapipeLibrary = configurations.detachedConfiguration(
    dependencies.create("com.google.mediapipe:tasks-core:${libs.versions.mediapipe.get()}@aar"),
).apply { isTransitive = false }
val extractNotice = tasks.register<ExtractNotice>("extractNotice") { library.from(mediapipeLibrary) }

androidComponents.onVariants {
    it.sources.assets?.addGeneratedSourceDirectory(fetchModels, FetchModels::into)
    it.sources.assets?.addGeneratedSourceDirectory(extractNotice, ExtractNotice::into)
}
