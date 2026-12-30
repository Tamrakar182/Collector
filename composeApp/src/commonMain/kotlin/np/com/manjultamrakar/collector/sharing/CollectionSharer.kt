package np.com.manjultamrakar.collector.sharing

import kotlin.math.max
import kotlin.time.Clock
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import np.com.manjultamrakar.collector.app.IO
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.app.PickedFile
import np.com.manjultamrakar.collector.imaging.isSolid
import np.com.manjultamrakar.collector.links.LinkAddress
import np.com.manjultamrakar.collector.links.LinkException
import np.com.manjultamrakar.collector.links.LinkProblem
import np.com.manjultamrakar.collector.links.LinkService
import np.com.manjultamrakar.collector.links.RoomAddress
import np.com.manjultamrakar.collector.links.RoomObjects
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.PhotoContent
import np.com.manjultamrakar.collector.model.ShapeContent
import np.com.manjultamrakar.collector.model.StickerContent
import np.com.manjultamrakar.collector.portable.DecodedImage
import np.com.manjultamrakar.collector.portable.PortableException
import np.com.manjultamrakar.collector.portable.PortableFormat
import np.com.manjultamrakar.collector.portable.PortableHistory
import np.com.manjultamrakar.collector.portable.PortableLimits
import np.com.manjultamrakar.collector.portable.PortablePicture
import np.com.manjultamrakar.collector.portable.PortableProblem
import np.com.manjultamrakar.collector.portable.PortableReader
import np.com.manjultamrakar.collector.portable.PortableSource
import np.com.manjultamrakar.collector.portable.PortableView
import np.com.manjultamrakar.collector.portable.PortableWriter
import np.com.manjultamrakar.collector.portable.RoomPhotos
import np.com.manjultamrakar.collector.portable.RoomRules
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.PathFillType
import np.com.manjultamrakar.collector.model.ScrapContent
import np.com.manjultamrakar.collector.portable.PortableLayer
import np.com.manjultamrakar.collector.portable.PortableScrap
import np.com.manjultamrakar.collector.rendering.ScrapArt
import np.com.manjultamrakar.collector.rendering.drawScrap
import np.com.manjultamrakar.collector.rendering.outline
import np.com.manjultamrakar.collector.rendering.shapeOutline
import np.com.manjultamrakar.collector.storage.Asset
import np.com.manjultamrakar.collector.storage.ImageInfo
import np.com.manjultamrakar.collector.storage.Membership
import np.com.manjultamrakar.collector.storage.SavedLink
import np.com.manjultamrakar.collector.storage.StagedAsset
import np.com.manjultamrakar.collector.storage.newId
import okio.Buffer
import okio.BufferedSink
import okio.Path
import okio.buffer
import okio.use

class ShareOffer(val id: String, val title: String, val pieces: Int, val hidden: Int, val stickers: Int, val shared: Boolean)

class ReceivedCollection(val id: String, val title: String, val isNew: Boolean = true)

class CollectionSharer(private val graph: AppGraph) {
    private val files = graph.services.files
    private val exports = graph.services.root / "exports"
    private val outbox = exports / "collections"
    private val desk = exports / "work"
    private val limits = PortableLimits()

    init {
        files.deleteRecursively(desk)
        files.deleteRecursively(exports / "live")
    }

    suspend fun offer(id: String): ShareOffer? = withContext(graph.storage) {
        val opened = graph.documents.open(id) ?: return@withContext null
        val state = opened.state
        val (shown, hidden) = state.elements.values.partition { it.visible }
        ShareOffer(id, state.title, shown.size, hidden.size, shown.count { graph.registry.decode(it) is StickerContent }, opened.shared != null)
    }

    suspend fun export(id: String, originals: Boolean, history: Boolean, onProgress: (Float) -> Unit): Path = write(id, originals, history, forLink = false, onProgress)

    suspend fun publish(id: String, days: Int, onProgress: (Float) -> Unit): SavedLink {
        val tools = checkNotNull(graph.services.links)
        val started = TimeSource.Monotonic.markNow()
        val file = write(id, originals = false, history = false, forLink = true) { onProgress(it * PREPARING) }
        try {
            val service = LinkService(tools.server, files)
            val made = service.publish(file, days) { onProgress(PREPARING + it * (1 - PREPARING)) }
            val link = withContext(NonCancellable + graph.storage) {
                val title = graph.documents.open(id)?.state?.title.orEmpty()
                SavedLink(made.address.id, id, title, tools.server, made.address.secret.base64Url(), made.owner, Clock.System.now().toEpochMilliseconds(), made.expires)
                    .also(graph.links::add)
            }
            graph.analytics.track("link.created", documentId = id, durationMs = started.elapsedNow().inWholeMilliseconds.toDouble()) {
                "bytes" to made.bytes
                "days" to days
            }
            return link
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { file.parent?.let(files::deleteRecursively) }
        }
    }

    suspend fun invite(id: String, days: Int, onProgress: (Float) -> Unit): SavedLink = atDesk { work ->
        val tools = checkNotNull(graph.services.links)
        val started = TimeSource.Monotonic.markNow()
        val state = withContext(graph.storage) { checkNotNull(graph.documents.open(id)).also { check(it.shared == null) }.state }
        val photos = state.elements.values.flatMapTo(LinkedHashSet(), graph.registry::shownAssets).toList()
        val file = work / "state"
        withContext(Dispatchers.IO) { files.write(file) { writeUtf8(CollectorJson.encodeToString(DocumentState.serializer(), state)) } }
        val service = LinkService(tools.server, files)
        val room = withContext(Dispatchers.Default) { service.openRoom(file, days) }
        try {
            val objects = RoomObjects(tools.server, room.address, files)
            val cleaner = RoomPhotos(files)
            photos.forEachIndexed { i, photo ->
                withContext(Dispatchers.IO) {
                    graph.sharedPhoto(photo, work / photo, cleaner)?.let { objects.storePhoto(photo, it); files.delete(it) }
                }
                onProgress((i + 1f) / (photos.size + 1))
            }
            val secret = room.address.secret.base64Url()
            val link = SavedLink(room.address.id, id, state.title, tools.server, secret, room.owner, Clock.System.now().toEpochMilliseconds(), room.expires, edits = true)
            withContext(NonCancellable + graph.storage) {
                check(graph.documents.open(id)?.state == state) { "Changed while it was shared" }
                graph.links.add(link)
                graph.documents.share(id, Membership(link.id, tools.server, secret))
            }
            graph.analytics.track("room.opened", documentId = id, durationMs = started.elapsedNow().inWholeMilliseconds.toDouble()) {
                "photos" to photos.size
                "pieces" to state.elements.size
                "days" to days
            }
            link
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                withTimeoutOrNull(CLEANUP_MS) { try { service.revoke(room.address.id, room.owner) } catch (_: LinkException) { } }
                withContext(graph.storage) { graph.links.remove(room.address.id) }
            }
            throw e
        }
    }

    suspend fun join(address: RoomAddress): ReceivedCollection {
        val server = checkNotNull(graph.services.links).server
        val known = withContext(graph.storage) { graph.documents.memberOf(address.id)?.let(graph.documents::open) }
        if (known != null) return ReceivedCollection(known.state.id, known.state.title)
        val snapshot = withContext(Dispatchers.Default) { RoomObjects(server, address, files).newestSnapshot() }
        val state = withContext(Dispatchers.Default) { RoomRules(graph.registry).readState(snapshot.body.decodeToString()) } ?: throw LinkException(LinkProblem.UNEXPECTED)
        val id = withContext(NonCancellable + graph.storage) {
            graph.documents.join(state, snapshot.number, Membership(address.id, server, address.secret.base64Url()))
        }
        return ReceivedCollection(id, state.title)
    }

    suspend fun leave(id: String) = withContext(NonCancellable + graph.storage) { graph.documents.leave(id) }

    suspend fun revoke(link: SavedLink) {
        LinkService(link.server, files).revoke(link.id, link.owner)
        withContext(NonCancellable + graph.storage) { graph.links.remove(link.id) }
        graph.analytics.track("link.revoked")
    }

    suspend fun isMember(address: RoomAddress) = withContext(graph.storage) { graph.documents.memberOf(address.id) != null }

    suspend fun receive(address: LinkAddress, onProgress: (Float) -> Unit): ReceivedCollection {
        val known = withContext(graph.storage) { graph.links.copyFrom(address.id) } ?: return download(address, onProgress)
        graph.analytics.track("link.reopened", documentId = known.documentId)
        return ReceivedCollection(known.documentId, known.title, isNew = false)
    }

    private suspend fun download(address: LinkAddress, onProgress: (Float) -> Unit): ReceivedCollection = atDesk { work ->
        val file = work / "download"
        LinkService(checkNotNull(graph.services.links).server, files).download(address, file) { onProgress(it * DOWNLOADING) }
        graph.analytics.track("link.received") { "bytes" to (files.metadata(file).size ?: 0) }
        val received = import(PickedFile { files.source(file) }) { onProgress(DOWNLOADING + it * (1 - DOWNLOADING)) }
        withContext(NonCancellable + graph.storage) { graph.links.rememberCopy(address.id, received.id) }
        received
    }

    private suspend fun write(id: String, originals: Boolean, history: Boolean, forLink: Boolean, onProgress: (Float) -> Unit): Path = atDesk { work ->
        val started = TimeSource.Monotonic.markNow()
        val log = work / "log"
        val cover = work / "cover"
        val (state, past) = withContext(graph.storage) {
            val state = checkNotNull(graph.documents.open(id)).state
            graph.covers.delete(id)
            graph.covers.save(state)
            graph.covers.path(id).takeIf(files::exists)?.let { files.copy(it, cover) }
            state to if (history) checkNotNull(graph.documents.rebuild(id, 0)).also { spool(id, log) } else null
        }
        withContext(Dispatchers.IO) {
            removeOld()
            val folder = outbox / newId().take(8)
            files.createDirectories(folder)
            val to = folder / "${fileName(state.title)}.${PortableFormat.EXTENSION}"
            val scope = this
            val source = PortableSource(
                state, graph.services.version,
                asset = { asset -> graph.assets.original(asset).takeIf(files::exists) },
                redraw = ::redraw,
                preview = cover,
                includeOriginals = originals,
                history = past?.let { start -> PortableHistory(start) { use -> scope.replay(log, use) } },
                smaller = if (forLink) smallerPhotos(state, work / "smaller") else emptyMap(),
                view = if (forLink) viewOf(state) else null,
            )
            val summary = try {
                PortableWriter(files, graph.registry, limits).write(source, to, work / "assets") { ensureActive(); onProgress(it) }
            } catch (e: Throwable) {
                files.deleteRecursively(folder)
                throw e
            }
            if (!forLink) graph.analytics.track("collection.exported", documentId = id, durationMs = started.elapsedNow().inWholeMilliseconds.toDouble()) {
                "pieces" to summary.elements
                "assets" to summary.assets
                "operations" to summary.operations
                "bytes" to summary.bytes
                "originals" to originals
                "history" to history
            }
            to
        }
    }

    suspend fun import(file: PickedFile, onProgress: (Float) -> Unit): ReceivedCollection = atDesk { work ->
        val started = TimeSource.Monotonic.markNow()
        val archive = work / "archive"
        val actor = withContext(graph.storage) { graph.documents.actorId }
        val received = withContext(Dispatchers.IO) {
            val source = file.open() ?: throw PortableException(PortableProblem.MISSING_FILE, "source")
            source.use { from -> files.write(archive) { copyAll(from, this) } }
            val reader = PortableReader(files, graph.registry, actor, ::newId, { Clock.System.now().toEpochMilliseconds() }, limits) { path ->
                graph.services.codec.inspect(path)?.let { DecodedImage(it.width, it.height, it.mime) }
            }
            reader.read(archive, work / "assets") { ensureActive(); onProgress(it) }.use { found ->
                val staged = found.files.map { StagedAsset(it.id, it.path, ImageInfo(it.width, it.height, it.mime)) }
                val state = withContext(NonCancellable + graph.storage) { graph.assets.adopt(staged) { graph.documents.receive(found.start, found.forEach) } }
                graph.analytics.track("collection.imported", documentId = state.id, durationMs = started.elapsedNow().inWholeMilliseconds.toDouble()) {
                    "pieces" to found.elements
                    "assets" to found.files.size
                    "operations" to found.operations
                    "bytes" to (files.metadata(archive).size ?: 0)
                    "history" to found.hasHistory
                }
                state to found.files.map { Asset(it.id, it.width, it.height, isNew = true) }
            }
        }
        val (state, assets) = received
        withContext(NonCancellable) {
            val pictures = state.elements.values.mapNotNullTo(HashSet()) { graph.registry.decode(it)?.previewAssetId }
            graph.importer.prepare(assets.filter { it.id in pictures })
            withContext(graph.storage) { graph.covers.save(state) }
        }
        ReceivedCollection(state.id, state.title)
    }

    private suspend fun <T> atDesk(use: suspend (Path) -> T): T {
        val work = desk / newId()
        withContext(Dispatchers.IO) { files.createDirectories(work) }
        try {
            return use(work)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { files.deleteRecursively(work) }
        }
    }

    private fun spool(id: String, to: Path) = files.write(to) {
        graph.documents.forEachOperation(id) { writeUtf8(it).writeByte('\n'.code) }
    }

    private fun CoroutineScope.replay(log: Path, use: (CanvasOperation) -> Unit) = files.source(log).buffer().use { source ->
        while (true) {
            ensureActive()
            use(CollectorJson.decodeFromString(CanvasOperation.serializer(), source.readUtf8Line() ?: break))
        }
    }

    private fun CoroutineScope.copyAll(from: okio.Source, to: BufferedSink) {
        val chunk = Buffer()
        var total = 0L
        while (true) {
            ensureActive()
            val n = from.read(chunk, COPY_STEP)
            if (n == -1L) break
            total += n
            if (total > limits.archiveBytes) throw PortableException(PortableProblem.TOO_LARGE, "archive")
            to.write(chunk, n)
        }
    }

    private suspend fun viewOf(state: DocumentState): PortableView {
        val shown = state.elements.values.filter { it.visible }.map { it.id to graph.registry.decode(it) }
        val pictures = shown.mapNotNull { (id, content) ->
            if (content !is StickerContent || content.style.isPlain) return@mapNotNull null
            val insets = content.style.insets
            graph.pictures.file(content.pictureId)?.let { id to PortablePicture(it, listOf(insets.left, insets.top, insets.right, insets.bottom)) }
        }
        val kinds = shown.mapNotNullTo(HashSet()) { (_, content) -> (content as? ShapeContent)?.kind }
        val scraps = shown.mapNotNullTo(LinkedHashSet()) { (_, content) -> content as? ScrapContent }.associate { "${it.kind}/${it.color}" to drawScrap(it.kind, Color(it.color)).portable() }
        return PortableView(pictures.toMap(), kinds.mapNotNull { kind -> shapeOutline(kind)?.let { kind.name to it } }.toMap(), scraps)
    }

    private fun ScrapArt.portable() = PortableScrap(width, height, layers.map { PortableLayer(it.path.outline(), it.color.toArgb().toLong() and 0xFFFFFFFF, it.stroke, it.path.fillType == PathFillType.EvenOdd) })

    private fun CoroutineScope.smallerPhotos(state: DocumentState, folder: Path): Map<String, Path> {
        files.createDirectories(folder)
        val photos = state.elements.values.filter { it.visible }.mapNotNullTo(LinkedHashSet()) { (graph.registry.decode(it) as? PhotoContent)?.assetId }
        val smaller = HashMap<String, Path>()
        for (id in photos) {
            ensureActive()
            val original = graph.assets.original(id)
            val info = graph.services.codec.inspect(original) ?: continue
            if (max(info.width, info.height) <= LINK_SIDE) continue
            val image = graph.services.codec.decode(original, LINK_SIDE, drawable = true) ?: continue
            val bytes = graph.services.codec.portable(image, transparent = !image.isSolid()).bytes
            if (bytes.size < (files.metadata(original).size ?: 0)) smaller[id] = (folder / id).also { files.write(it) { write(bytes) } }
        }
        return smaller
    }

    private fun redraw(path: Path): ByteArray? {
        val image = graph.services.codec.decode(path, REDRAWN_SIDE, drawable = true) ?: return null
        return graph.services.codec.portable(image, transparent = !image.isSolid()).bytes
    }

    private fun removeOld() {
        val limit = Clock.System.now().toEpochMilliseconds() - KEEP_MS
        for (folder in files.listOrNull(outbox).orEmpty()) {
            if ((files.metadataOrNull(folder)?.lastModifiedAtMillis ?: 0) < limit) files.deleteRecursively(folder)
        }
    }

    private fun fileName(title: String) = title.map { if (it.isLetterOrDigit() || it in " -_") it else ' ' }.joinToString("")
        .split(' ').filter { it.isNotEmpty() }.joinToString(" ").take(NAME_LENGTH).trim().ifEmpty { "Collection" }

    private companion object {
        const val CLEANUP_MS = 5_000L
        const val REDRAWN_SIDE = 4096
        const val LINK_SIDE = 2048
        const val PREPARING = .3f
        const val DOWNLOADING = .8f
        const val NAME_LENGTH = 50
        const val COPY_STEP = 64L * 1024
        const val KEEP_MS = 60L * 60 * 1000
    }
}
