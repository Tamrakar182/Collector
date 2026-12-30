package np.com.manjultamrakar.collector.portable

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.JsonObject
import np.com.manjultamrakar.collector.model.*
import np.com.manjultamrakar.collector.storage.AssetStore
import np.com.manjultamrakar.collector.storage.DatabaseFactory
import np.com.manjultamrakar.collector.storage.DocumentStore
import np.com.manjultamrakar.collector.storage.ImageInfo
import np.com.manjultamrakar.collector.storage.StagedAsset
import np.com.manjultamrakar.collector.storage.newId
import okio.Buffer
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath

class Library(name: String) {
    private val dir = Files.createTempDirectory(name).toFile()
    val root = dir.toOkioPath()
    val registry = ElementRegistry(BuiltInTypes)
    private val db = DatabaseFactory(dir.path).collector()
    val documents = DocumentStore(db, registry)
    val assets = AssetStore(db, FileSystem.SYSTEM, root / "assets")

    fun keep(bytes: ByteArray) = assets.import(Buffer().write(bytes)) { inspect(it) ?: ImageInfo(4, 2, "image/heic") }!!.id

    fun apply(id: String, payload: OperationPayload, role: OperationRole = OperationRole.EDIT, target: String? = null): CanvasOperation {
        val state = documents.open(id)!!.state
        val op = documents.operation(state, payload, role, target)
        documents.append(op, OperationReducer.reduce(state, op))
        return op
    }

    fun undo(id: String) {
        val (op, payload) = documents.open(id)!!.history.nextUndo()!!
        apply(id, payload, OperationRole.UNDO, op.id)
    }

    fun share(id: String, originals: Boolean = false, history: Boolean = false, limits: PortableLimits = PortableLimits()): Path {
        val to = root / "${newId()}.collector"
        val log = if (!history) null else PortableHistory(documents.rebuild(id, 0)!!) { use ->
            documents.forEachOperation(id) { use(CollectorJson.decodeFromString(CanvasOperation.serializer(), it)) }
        }
        val source = PortableSource(
            documents.open(id)!!.state, "test", asset = { assets.original(it).takeIf(FileSystem.SYSTEM::exists) },
            redraw = { jpeg(10, 5) }, includeOriginals = originals, history = log,
        )
        PortableWriter(FileSystem.SYSTEM, registry, limits).write(source, to, root / "work-${newId()}")
        return to
    }

    fun receive(file: Path, limits: PortableLimits = PortableLimits(), work: Path = root / "work-${newId()}"): DocumentState {
        val reader = PortableReader(FileSystem.SYSTEM, registry, documents.actorId, ::newId, { 5_000_000_000_000 }, limits) { path ->
            inspect(path)?.let { DecodedImage(it.width, it.height, it.mime) }
        }
        try {
            return reader.read(file, work).use { found ->
                assets.adopt(found.files.map { StagedAsset(it.id, it.path, ImageInfo(it.width, it.height, it.mime)) }) { documents.receive(found.start, found.forEach) }
            }
        } finally {
            FileSystem.SYSTEM.deleteRecursively(work)
        }
    }

    fun refuses(file: Path, problem: PortableProblem, detail: String? = null, limits: PortableLimits = PortableLimits()) {
        val before = contents()
        val e = assertFailsWith<PortableException> { receive(file, limits) }
        assertEquals(problem, e.problem, e.detail)
        if (detail != null) assertEquals(detail, e.detail)
        assertEquals(before, contents())
    }

    private fun contents() = documents.summaries().map { it.id } to
        FileSystem.SYSTEM.listRecursively(root).filter { it.name.length == 64 || "work" in it.name || "incoming" in it.toString() }.toSet() + db.collectorQueries.assetBytes().executeAsOne().toString()

    fun delete() { dir.deleteRecursively() }

    companion object {
        fun inspect(path: Path): ImageInfo? = ImageIO.read(path.toFile())?.let { ImageInfo(it.width, it.height, "image/any") }

        private fun picture(width: Int, height: Int, type: Int) = BufferedImage(width, height, type).apply {
            for (x in 0 until width) for (y in 0 until height) setRGB(x, y, Color(x * 7 % 255, y * 5 % 255, 90).rgb)
        }

        fun jpeg(width: Int, height: Int) = ByteArrayOutputStream().also { ImageIO.write(picture(width, height, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        fun png(width: Int, height: Int) = ByteArrayOutputStream().also { ImageIO.write(picture(width, height, BufferedImage.TYPE_INT_ARGB), "png", it) }.toByteArray()
    }
}

fun sha(bytes: ByteArray) = bytes.toByteString().sha256().hex()

fun unzip(file: Path): LinkedHashMap<String, ByteArray> = ZipFile(file.toFile()).use { zip ->
    zip.entries().asSequence().associateTo(LinkedHashMap()) { it.name to zip.getInputStream(it).readBytes() }
}

fun rezip(entries: Map<String, ByteArray>, to: Path): Path {
    ZipOutputStream(to.toFile().outputStream()).use { zip ->
        for ((name, bytes) in entries) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
    }
    return to
}

fun Path.edited(change: (LinkedHashMap<String, ByteArray>) -> Unit): Path = rezip(unzip(this).also(change), parent!! / "${newId()}.collector")

fun Path.edited(name: String, change: (String) -> String): Path = edited { it[name] = change(it.getValue(name).decodeToString()).encodeToByteArray() }

fun element(id: String, type: ElementType<*>, content: JsonObject, z: Double = 1.0, group: String? = null, visible: Boolean = true) = CanvasElement(
    id, type.name, type.version, ElementTransform(1e9 + .125, -3.5, 100.0, 50.0, 33.3, 1.7), z, content, opacity = .35f, visible = visible,
    createdAt = 7, modifiedAt = 7, groupId = group, contributorId = "someone", metadata = mapOf("place" to "home"),
)

fun creative(id: String, content: ElementContent, z: Double = 1.0, group: String? = null) =
    encodeCreative(content)!!.let { element(id, it.type, it.json, z, group).copy(schemaVersion = it.version) }
