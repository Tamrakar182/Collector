package np.com.manjultamrakar.collector.portable

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import np.com.manjultamrakar.collector.model.AddSource
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementRegistry
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.OperationRole
import okio.Closeable
import okio.EOFException
import okio.FileSystem
import okio.HashingSink
import okio.Path
import okio.buffer
import okio.use

class PortableFile(val id: String, val path: Path, val width: Int, val height: Int, val mime: String)

class DecodedImage(val width: Int, val height: Int, val mime: String)

class PortableCollection internal constructor(
    val start: DocumentState,
    val files: List<PortableFile>,
    val elements: Int,
    val operations: Int,
    val hasHistory: Boolean,
    val forEach: ((CanvasOperation) -> Unit) -> Unit,
    private val zip: ZipReader,
) : Closeable {
    override fun close() = zip.close()
}

class PortableReader(
    private val files: FileSystem,
    private val registry: ElementRegistry,
    private val actorId: String,
    private val newId: () -> String,
    private val now: () -> Long,
    private val limits: PortableLimits = PortableLimits(),
    private val decodes: (Path) -> DecodedImage?,
) {
    private val rules = ContentRules(registry, limits)
    private val images = PortableImages(files)

    fun read(file: Path, work: Path, onProgress: (Float) -> Unit = {}): PortableCollection {
        val zip = files.openReadOnly(file).let { handle ->
            try {
                ZipReader(handle, limits)
            } catch (e: Throwable) {
                handle.close()
                throw e
            }
        }
        try {
            return read(zip, work, onProgress)
        } catch (e: Throwable) {
            zip.close()
            throw e
        }
    }

    private fun read(zip: ZipReader, work: Path, onProgress: (Float) -> Unit): PortableCollection {
        val manifest = readManifest(zip)
        val document = parse(PortableDocument.serializer(), text(zip, PortableFormat.DOCUMENT, limits.documentBytes))
        if (document.elements.size > limits.elements) fail(PortableProblem.TOO_LARGE, "elements")
        if (document.assets.size > limits.entries) fail(PortableProblem.TOO_LARGE, "assets")
        rules.checkTitle(document.title)
        rules.check(document.appearance)

        val declared = document.assets.associateBy { it.id }
        if (declared.size != document.assets.size || declared.keys.any { !PortableFormat.AssetId.matches(it) }) fail(PortableProblem.DAMAGED, "assets")
        val needed = LinkedHashSet<String>()
        fun need(assets: AssetReferences) {
            if (!declared.keys.containsAll(assets.required)) fail(PortableProblem.DAMAGED, "asset_reference")
            needed += assets.required
            needed += assets.optional.filter(declared::containsKey)
        }
        val at = now()
        val elements = document.elements.map { it.toElement(at) }
        val ids = NamedIds()
        for (e in elements) {
            need(rules.check(e))
            ids.add(e)
        }
        if (ids.elements.size != elements.size) fail(PortableProblem.DAMAGED, "element_id")

        val history = if (manifest.history) readHistory(zip, document, ids, ::need) else null
        val staged = stage(zip, needed.map(declared::getValue), work, onProgress)

        val kept = staged.associate { it.id to MovedAsset(it.id, it.width, it.height, isRedrawn = false) }
        val elementIds = Renumbering.fresh(ids.elements, newId)
        val groupIds = Renumbering.fresh(ids.groups, newId)
        val documentId = newId()
        fun renumbering() = Renumbering(elementIds, groupIds, kept, rules, hidesStrangers = false, rules::titled)

        if (history == null) {
            val start = DocumentState(documentId, rules.titled(document.title), document.appearance)
            val moved = renumbering().let { r -> elements.map(r::element) }
            val op = CanvasOperation(newId(), documentId, actorId, 1, at, ElementsAdded(moved, AddSource.IMPORT), OperationRole.META, assetIds = kept.keys)
            return PortableCollection(start, staged, elements.size, 0, false, { apply -> if (moved.isNotEmpty()) apply(op) }, zip)
        }
        val start = DocumentState(documentId, rules.titled(history.start.title), history.start.appearance)
        return PortableCollection(
            start, staged, elements.size, history.count, true,
            { apply ->
                val r = renumbering()
                val numbers = HashMap<String, String>()
                var number = 0L
                val replay = rules.Replay(DocumentState("", history.start.title, history.start.appearance))
                eachOperation(zip) { op ->
                    val assets = replay.apply(op).all.filterTo(LinkedHashSet()) { it in kept }
                    val id = newId()
                    numbers[op.id] = id
                    val target = op.targetId?.let { numbers[it] ?: fail(PortableProblem.DAMAGED, "operation_target") }
                    apply(r.operation(op, id, documentId, actorId, ++number, op.timestamp.coerceIn(0, at), target, assets))
                }
            },
            zip,
        )
    }

    private class History(val start: PortableStart, val count: Int)

    private fun readHistory(zip: ZipReader, document: PortableDocument, ids: NamedIds, need: (AssetReferences) -> Unit): History {
        val start = parse(PortableStart.serializer(), text(zip, PortableFormat.HISTORY_START, limits.manifestBytes))
        rules.checkTitle(start.title)
        rules.check(start.appearance)
        val replay = rules.Replay(DocumentState("", start.title, start.appearance))
        eachOperation(zip) { op ->
            ids.add(op.payload)
            need(replay.apply(op))
        }
        if (!document.describes(replay.state)) fail(PortableProblem.DAMAGED, "history_mismatch")
        return History(start, replay.count)
    }

    private fun eachOperation(zip: ZipReader, use: (CanvasOperation) -> Unit) {
        val entry = zip.entries[PortableFormat.HISTORY] ?: fail(PortableProblem.DAMAGED, "history")
        if (entry.size > limits.historyBytes) fail(PortableProblem.TOO_LARGE, "history")
        zip.source(entry).buffer().use { source ->
            while (!source.exhausted()) {
                val line = try {
                    source.readUtf8LineStrict(limits.operationBytes)
                } catch (e: EOFException) {
                    fail(PortableProblem.TOO_LARGE, "operation", e)
                }
                ContentRules.checkDepth(line, limits.jsonDepth)
                use(parse { CollectorJson.decodeFromString(CanvasOperation.serializer(), line) })
            }
        }
    }

    private fun readManifest(zip: ZipReader): PortableManifest {
        if (PortableFormat.MANIFEST !in zip.entries) fail(PortableProblem.NOT_COLLECTOR, "manifest")
        val text = text(zip, PortableFormat.MANIFEST, limits.manifestBytes)
        val head = parse { PortableFormat.Json.parseToJsonElement(text).jsonObject }
        val format = parse { head["format"]?.jsonPrimitive?.content }
        if (format != PortableFormat.NAME) fail(PortableProblem.NOT_COLLECTOR, "format")
        val version = parse { head["version"]?.jsonPrimitive?.intOrNull } ?: fail(PortableProblem.DAMAGED, "version")
        if (version > PortableFormat.VERSION) fail(PortableProblem.NEWER, "version")
        if (version < 1) fail(PortableProblem.DAMAGED, "version")
        return parse { PortableFormat.Json.decodeFromString(PortableManifest.serializer(), text) }
    }

    private fun stage(zip: ZipReader, assets: List<PortableAsset>, work: Path, onProgress: (Float) -> Unit): List<PortableFile> {
        files.createDirectories(work)
        val total = assets.sumOf { it.bytes }.coerceAtLeast(1)
        var done = 0L
        return assets.map { asset ->
            val entry = zip.entries[PortableFormat.ASSETS + asset.id] ?: fail(PortableProblem.DAMAGED, "asset_missing")
            if (entry.size != asset.bytes) fail(PortableProblem.DAMAGED, "asset_size")
            val path = work / asset.id
            val sink = HashingSink.sha256(files.sink(path))
            zip.source(entry).use { source -> sink.buffer().use { it.writeAll(source) } }
            if (sink.hash.hex() != asset.id) fail(PortableProblem.DAMAGED, "hash")
            val header = images.header(path) ?: fail(PortableProblem.UNSAFE, "image_type")
            if (!header.fits(limits)) fail(PortableProblem.TOO_LARGE, "image_size")
            if (header.mime != asset.mime || header.width != asset.width || header.height != asset.height) fail(PortableProblem.DAMAGED, "image_header")
            val image = decodes(path) ?: fail(PortableProblem.DAMAGED, "image")
            val isUpright = image.width == header.width && image.height == header.height
            if (!isUpright && (image.width != header.height || image.height != header.width)) fail(PortableProblem.UNSAFE, "image_size")
            done += asset.bytes
            onProgress(done.toFloat() / total)
            PortableFile(asset.id, path, image.width, image.height, header.mime)
        }
    }

    private fun text(zip: ZipReader, name: String, most: Long): String {
        val entry = zip.entries[name] ?: fail(PortableProblem.DAMAGED, "entry_missing")
        if (entry.size > most) fail(PortableProblem.TOO_LARGE, "json")
        return zip.source(entry).buffer().use { it.readUtf8() }.also { ContentRules.checkDepth(it, limits.jsonDepth) }
    }

    private fun <T> parse(serializer: KSerializer<T>, text: String): T = parse { PortableFormat.Json.decodeFromString(serializer, text) }

    private inline fun <T> parse(decode: () -> T): T = try {
        decode()
    } catch (e: SerializationException) {
        fail(PortableProblem.DAMAGED, "json", e)
    } catch (e: IllegalArgumentException) {
        fail(PortableProblem.DAMAGED, "json", e)
    }
}
