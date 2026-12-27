package np.com.manjultamrakar.collector.portable

import kotlinx.serialization.json.JsonObject
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.model.CropRect
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementRegistry
import np.com.manjultamrakar.collector.model.StickerContent
import np.com.manjultamrakar.collector.model.StickerType
import okio.BufferedSource
import okio.FileSystem
import okio.HashingSink
import okio.Path
import okio.blackholeSink
import okio.buffer
import okio.use

class PortableHistory(val start: DocumentState, val forEach: ((CanvasOperation) -> Unit) -> Unit)

class PortablePicture(val path: Path, val insets: List<Float>)

class PortableView(val pictures: Map<String, PortablePicture>, val outlines: Map<String, List<Float>>)

class PortableSource(
    val state: DocumentState,
    val app: String,
    val asset: (id: String) -> Path?,
    val redraw: (Path) -> ByteArray?,
    val preview: Path? = null,
    val includeOriginals: Boolean = false,
    val history: PortableHistory? = null,
    val smaller: Map<String, Path> = emptyMap(),
    val view: PortableView? = null,
)

class PortableSummary(val elements: Int, val assets: Int, val operations: Int, val bytes: Long)

class PortableWriter(private val files: FileSystem, registry: ElementRegistry, private val limits: PortableLimits = PortableLimits()) {
    private val rules = ContentRules(registry, limits)
    private val images = PortableImages(files)

    private class Shipped(val path: Path, val header: ImageHeader, val moved: MovedAsset, val bytes: Long)

    fun write(source: PortableSource, to: Path, work: Path, onProgress: (Float) -> Unit = {}): PortableSummary {
        val withOriginals = source.includeOriginals || source.history != null
        val shown = source.state.elements.values.filter { source.history != null || it.visible }.map { if (withOriginals) it else withoutOriginal(it) }
        if (shown.size > limits.elements) fail(PortableProblem.TOO_LARGE, "elements")
        rules.checkTitle(source.state.title)
        rules.check(source.state.appearance)

        val ids = NamedIds()
        val needed = LinkedHashSet<String>()
        fun need(assets: AssetReferences) {
            needed += assets.required
            if (withOriginals) needed += assets.optional.filter { source.asset(it) != null }
        }
        for (e in shown) {
            ids.add(e)
            need(rules.check(e))
        }
        var operations = 0
        source.history?.let { history ->
            rules.checkTitle(history.start.title)
            rules.check(history.start.appearance)
            val replay = rules.Replay(history.start)
            history.forEach { op ->
                ids.add(op.payload)
                need(replay.apply(op))
            }
            val end = replay.state
            if (end.elements != source.state.elements || end.title != source.state.title || end.appearance != source.state.appearance) fail(PortableProblem.BROKEN_HISTORY, "replay")
            operations = replay.count
        }

        val total = needed.sumOf { source.asset(it)?.let(files::metadataOrNull)?.size ?: 0 }.coerceAtLeast(1)
        var done = 0L
        files.createDirectories(work)
        val shipped = LinkedHashMap<String, Shipped>()
        for (id in needed) {
            val path = (source.smaller[id] ?: source.asset(id))?.takeIf(files::exists) ?: fail(PortableProblem.MISSING_FILE, "asset")
            shipped[id] = ship(id, path, work, source.redraw, isSmaller = id in source.smaller)
            done += files.metadata(path).size ?: 0
            onProgress(done * .5f / total)
        }
        val assets = shipped.values.distinctBy { it.moved.id }
        if (assets.sumOf { it.bytes } > limits.archiveBytes || assets.size > limits.entries - 10) fail(PortableProblem.TOO_LARGE, "assets")

        val moved = shipped.mapValues { it.value.moved }
        val elementIds = Renumbering.numbered(ids.elements, "e")
        val groupIds = Renumbering.numbered(ids.groups, "g")
        val renumbering = Renumbering(elementIds, groupIds, moved, rules, hidesStrangers = true)
        val document = PortableDocument(
            source.state.title, source.state.appearance,
            shown.map { PortableElement.of(renumbering.element(it)) }.sortedBy { it.id },
            assets.map { PortableAsset(it.moved.id, it.header.mime, it.header.width, it.header.height, it.bytes) },
        )
        val manifest = PortableManifest(PortableFormat.NAME, PortableFormat.VERSION, source.app, shown.size, assets.size, operations, withOriginals, source.history != null)

        done = 0
        val bytes = ZipWriter(files.openReadWrite(to, mustCreate = true)).use { zip ->
            zip.entry(PortableFormat.MANIFEST, compress = false) { it.writeUtf8(PortableFormat.Json.encodeToString(PortableManifest.serializer(), manifest)) }
            val written = zip.entry(PortableFormat.DOCUMENT, compress = true) { it.writeUtf8(PortableFormat.Json.encodeToString(PortableDocument.serializer(), document)) }
            if (written > limits.documentBytes) fail(PortableProblem.TOO_LARGE, "document")
            source.preview?.takeIf(files::exists)?.let { preview ->
                zip.entry(PortableFormat.PREVIEW, compress = false) { sink -> files.source(preview).use { sink.writeAll(it) } }
            }
            source.history?.let { writeHistory(zip, it, renumbering, elementIds, groupIds, moved) }
            for (asset in assets) {
                zip.entry(PortableFormat.ASSETS + asset.moved.id, compress = false) { sink -> files.source(asset.path).use { sink.writeAll(it) } }
                done += asset.bytes
                onProgress(.5f + done * .5f / total)
            }
            source.view?.let { writeView(zip, it, elementIds) }
            zip.finish()
        }
        if (bytes > limits.archiveBytes) fail(PortableProblem.TOO_LARGE, "archive")
        return PortableSummary(shown.size, assets.size, operations, bytes)
    }

    private fun writeView(zip: ZipWriter, view: PortableView, elements: Map<String, String>) {
        val pictures = view.pictures.filterKeys { it in elements }.entries.groupBy { it.value.path }.entries.withIndex().flatMap { (i, group) ->
            val file = "${PortableFormat.VIEW}$i"
            zip.entry(file, compress = false) { sink -> files.source(group.key).use { sink.writeAll(it) } }
            group.value.map { (id, picture) -> elements.getValue(id) to ViewPicture(file, picture.insets) }
        }
        zip.entry(PortableFormat.VIEW_INDEX, compress = true) {
            it.writeUtf8(PortableFormat.Json.encodeToString(ViewIndex.serializer(), ViewIndex(pictures.toMap(), view.outlines)))
        }
    }

    private fun writeHistory(zip: ZipWriter, history: PortableHistory, renumbering: Renumbering, elements: Map<String, String>, groups: Map<String, String>, assets: Map<String, MovedAsset>) {
        zip.entry(PortableFormat.HISTORY_START, compress = true) {
            it.writeUtf8(PortableFormat.Json.encodeToString(PortableStart.serializer(), PortableStart(history.start.title, history.start.appearance)))
        }
        val written = zip.entry(PortableFormat.HISTORY, compress = true) { sink ->
            val numbers = HashMap<String, String>()
            history.forEach { op ->
                val number = numbers.size + 1L
                val id = "o$number"
                numbers[op.id] = id
                val line = CollectorJson.encodeToString(
                    CanvasOperation.serializer(),
                    renumbering.operation(op, id, "d", "a", number, op.timestamp, op.targetId?.let(numbers::getValue), emptySet()),
                )
                if (line.length > limits.operationBytes / 3) fail(PortableProblem.TOO_LARGE, "operation")
                sink.writeUtf8(line).writeByte('\n'.code)
            }
        }
        if (written > limits.historyBytes) fail(PortableProblem.TOO_LARGE, "history")
    }

    private fun withoutOriginal(e: CanvasElement): CanvasElement {
        if (e.type != StickerType.name || !rules.knows(e.type, e.schemaVersion)) return e
        val sticker = StickerType.decode(e.content, e.schemaVersion) ?: fail(PortableProblem.DAMAGED, "content")
        return e.copy(schemaVersion = StickerType.version, content = severed(sticker))
    }

    private fun severed(sticker: StickerContent): JsonObject = StickerType.encode(
        sticker.copy(
            sourceId = sticker.cutId, sourceWidth = sticker.cutWidth, sourceHeight = sticker.cutHeight,
            maskId = sticker.cutId, crop = CropRect(0.0, 0.0, 1.0, 1.0), refined = false,
        ),
    )

    private fun ship(id: String, path: Path, work: Path, redraw: (Path) -> ByteArray?, isSmaller: Boolean): Shipped {
        val clean = work / id
        var header = if (images.withoutMetadata(path, clean)) images.header(clean)?.takeIf { it.fits(limits) } else null
        val isRedrawn = header == null
        if (isRedrawn) {
            val bytes = redraw(path) ?: fail(PortableProblem.MISSING_FILE, "unreadable")
            files.write(clean) { write(bytes) }
            header = images.header(clean)?.takeIf { it.fits(limits) }
        }
        if (header == null) fail(PortableProblem.MISSING_FILE, "unreadable")
        val hash = files.source(clean).buffer().use(::sha256)
        val bytes = files.metadata(clean).size ?: 0
        if (bytes > limits.entryBytes) fail(PortableProblem.TOO_LARGE, "asset")
        if (hash == id) files.delete(clean)
        return Shipped(if (hash == id) path else clean, header, MovedAsset(hash, header.width, header.height, isRedrawn || isSmaller), bytes)
    }

    private fun sha256(source: BufferedSource): String {
        val sink = HashingSink.sha256(blackholeSink())
        source.readAll(sink)
        return sink.hash.hex()
    }
}
