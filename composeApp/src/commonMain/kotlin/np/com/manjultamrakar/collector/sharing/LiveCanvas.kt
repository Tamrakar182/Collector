package np.com.manjultamrakar.collector.sharing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.app.IO
import np.com.manjultamrakar.collector.canvas.Vec
import np.com.manjultamrakar.collector.editor.EditorState
import np.com.manjultamrakar.collector.links.LinkException
import np.com.manjultamrakar.collector.links.LinkProblem
import np.com.manjultamrakar.collector.links.RoomClient
import np.com.manjultamrakar.collector.links.RoomDocument
import np.com.manjultamrakar.collector.links.RoomEdit
import np.com.manjultamrakar.collector.links.RoomObjects
import np.com.manjultamrakar.collector.links.RoomSnapshot
import np.com.manjultamrakar.collector.links.RoomState
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.portable.RoomPhotos
import np.com.manjultamrakar.collector.portable.RoomRules
import np.com.manjultamrakar.collector.storage.Asset
import np.com.manjultamrakar.collector.storage.Membership
import np.com.manjultamrakar.collector.storage.StagedAsset
import np.com.manjultamrakar.collector.storage.newId
import np.com.manjultamrakar.collector.sync.SharedDocument
import okio.Path

class Person(val number: Long, val actor: String, val name: String, val selection: Set<String>, val at: Vec?)

@Serializable
private class Presence(val actor: String, val name: String, val selection: List<String> = emptyList(), val x: Double? = null, val y: Double? = null)

class LiveCanvas(
    private val graph: AppGraph,
    private val editor: EditorState,
    private val shared: SharedDocument,
    val membership: Membership,
    editing: CoroutineScope,
) : RoomDocument {
    private val scope = CoroutineScope(graph.scope.coroutineContext + SupervisorJob(graph.scope.coroutineContext[Job]))
    private val files = graph.services.files
    private val address = checkNotNull(membership.address())
    private val desk = graph.services.root / "exports" / "live" / newId()
    private val rules = RoomRules(graph.registry)
    private val photos = RoomPhotos(files)
    private val objects = RoomObjects(membership.server, address, files)
    private val client = RoomClient(membership.server, address, this, files)
    private val encoded = HashMap<String, Pair<CanvasOperation, RoomEdit>>()
    private val fetches = Channel<Unit>(Channel.CONFLATED)
    private val unavailable = HashSet<String>()
    private var connection: Job? = null
    private var parting: Job? = null
    private var isClosed = false

    var state by mutableStateOf(RoomState.CONNECTING)
        private set
    var people by mutableStateOf<List<Person>>(emptyList())
        private set
    var unsent by mutableStateOf(shared.isWaiting)
        private set

    override val number get() = shared.number

    init {
        scope.launch { client.state.collect { state = it } }
        scope.launch { client.people.collect { here -> people = here.mapNotNull { (number, body) -> personIn(number, body) }.sortedBy { it.number } } }
        editing.launch { snapshotFlow { Triple(editor.selection, editor.pointer, graph.settings.value.name) }.collect { (selection, at, name) -> show(selection, at, name) } }
        scope.launch { for (change in fetches) fetchPhotos() }
        fetches.trySend(Unit)
        resume()
    }

    fun changed() {
        unsent = shared.isWaiting
        fetches.trySend(Unit)
        client.changed()
    }

    fun resume() {
        parting?.cancel()
        if (state == RoomState.ENDED) return
        if (connection?.isActive == true) return client.retry()
        connection = scope.launch(Dispatchers.Default) {
            try {
                client.run()
            } catch (e: LinkException) {
                graph.analytics.track("room.ended", Level.WARN, editor.document.id) { "problem" to e.problem }
                withContext(Dispatchers.Main) { state = RoomState.ENDED }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                graph.analytics.error("room.failed", e, editor.document.id)
                withContext(Dispatchers.Main) { state = RoomState.OFFLINE }
            }
        }
    }

    fun pause() {
        if (parting?.isActive == true) return
        parting = scope.launch {
            withTimeoutOrNull(LAST_CALL_MS) { snapshotFlow { unsent && state != RoomState.FULL && state != RoomState.ENDED }.first { !it } }
            disconnect()
        }
    }

    private suspend fun disconnect() {
        connection?.cancelAndJoin()
        connection = null
        if (state != RoomState.ENDED) state = RoomState.OFFLINE
    }

    fun close() {
        if (isClosed) return
        isClosed = true
        pause()
        val last = parting
        graph.scope.launch {
            last?.join()
            finish()
        }
    }

    suspend fun finish() {
        if (!isClosed) return
        scope.coroutineContext[Job]?.cancelAndJoin()
        withContext(NonCancellable + Dispatchers.IO) { files.deleteRecursively(desk) }
    }

    private suspend fun show(selection: Set<String>, at: Vec?, name: String) {
        val actor = withContext(graph.storage) { graph.documents.actorId }
        val presence = Presence(actor, name.ifBlank { UNNAMED }, selection.take(MOST_SELECTED), at?.x, at?.y)
        client.show(CollectorJson.encodeToString(Presence.serializer(), presence).encodeToByteArray())
    }

    private suspend fun personIn(number: Long, body: ByteArray): Person? {
        val presence = try {
            CollectorJson.decodeFromString(Presence.serializer(), body.decodeToString())
        } catch (_: SerializationException) {
            return null
        }
        if (presence.actor == withContext(graph.storage) { graph.documents.actorId }) return null
        val at = if (presence.x != null && presence.y != null) Vec(presence.x, presence.y).takeIf { it.x.isFinite() && it.y.isFinite() } else null
        return Person(number, presence.actor, rules.nameOf(presence.name), presence.selection.take(MOST_SELECTED).toSet(), at)
    }

    override suspend fun waiting(): List<RoomEdit> = withContext(Dispatchers.Main) {
        val sendable = shared.sendable
        encoded.keys.retainAll(sendable.mapTo(HashSet()) { it.id })
        sendable.map { op ->
            encoded[op.id]?.takeIf { it.first === op }?.second ?: RoomEdit(
                op.id, CollectorJson.encodeToString(CanvasOperation.serializer(), op).encodeToByteArray(), graph.registry.shownAssets(op, shared.shown),
            ).also { encoded[op.id] = op to it }
        }
    }

    override suspend fun receive(first: Long, edits: List<RoomEdit>) {
        val operations = edits.map { edit ->
            rules.readOperation(edit.body.decodeToString())?.copy(id = edit.id) ?: unreadable(edit.id)
        }
        withContext(Dispatchers.Main) {
            val agreement = shared.receive(first, operations, rules::allows)
            editor.follow(agreement.shown)
            changedByOthers()
            save { graph.documents.agree(agreement) }
        }
    }

    private fun unreadable(id: String): CanvasOperation {
        graph.analytics.track("room.unreadable_edit", Level.WARN, editor.document.id)
        return CanvasOperation(id, editor.document.id, "", 0, 0, ElementsAdded(emptyList()))
    }

    override suspend fun forget(id: String) = withContext(Dispatchers.Main) {
        val revised = shared.forget(id)
        val shown = shared.shown
        editor.follow(shown)
        changedByOthers()
        save { graph.documents.forget(shown.id, id, revised, shown) }
    }

    override suspend fun snapshot(): RoomSnapshot {
        val (number, agreed) = withContext(Dispatchers.Main) { shared.number to shared.agreed }
        return RoomSnapshot(number, CollectorJson.encodeToString(DocumentState.serializer(), agreed).encodeToByteArray())
    }

    override suspend fun restore(snapshot: RoomSnapshot) {
        val state = rules.readState(snapshot.body.decodeToString()) ?: throw LinkException(LinkProblem.UNEXPECTED)
        withContext(Dispatchers.Main) {
            shared.restore(state, snapshot.number)
            val (agreed, shown) = shared.agreed to shared.shown
            editor.follow(shown)
            changedByOthers()
            save { graph.documents.restore(agreed, snapshot.number, shown) }
            graph.analytics.track("room.restored", documentId = shown.id)
        }
    }

    override suspend fun photo(id: String): Path? = withContext(Dispatchers.IO) {
        files.createDirectories(desk)
        graph.sharedPhoto(id, desk / id, photos)
    }

    private fun changedByOthers() {
        unsent = shared.isWaiting
        fetches.trySend(Unit)
    }

    private suspend fun save(write: () -> Unit) {
        val saved = graph.scope.launch(graph.storage) {
            try {
                write()
            } catch (e: Exception) {
                graph.analytics.error("room.save_failed", e)
                graph.scope.launch { editor.failToSave() }
            }
        }
        saved.join()
    }

    private suspend fun fetchPhotos() {
        val wanted = editor.document.elements.values.flatMapTo(LinkedHashSet(), graph.registry::shownAssets) - unavailable
        val missing = withContext(Dispatchers.IO) { wanted.filterNot { files.exists(graph.assets.original(it)) } }
        val turns = Semaphore(PHOTOS_AT_ONCE)
        val arrived = coroutineScope {
            missing.map { id -> async { turns.withPermit { fetchOrPostpone(id) } } }.awaitAll()
        }
        if (false in arrived) client.state.collectUntilLive { fetches.trySend(Unit) }
    }

    private suspend fun fetchOrPostpone(id: String): Boolean {
        try {
            fetch(id)
        } catch (e: LinkException) {
            if (e.problem in Passing) return false
            unavailable += id
            graph.analytics.track("room.photo_missing", Level.WARN, editor.document.id) { "problem" to e.problem }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            graph.analytics.error("room.photo_failed", e, editor.document.id)
            return false
        }
        return true
    }

    private suspend fun fetch(id: String) {
        val file = desk / "got-${newId()}"
        try {
            withContext(Dispatchers.IO) { files.createDirectories(desk) }
            withContext(Dispatchers.Default) { objects.fetchPhoto(id, file) }
            val info = withContext(Dispatchers.IO) { if (photos.isSafe(file)) graph.services.codec.inspect(file) else null }
                ?: throw LinkException(LinkProblem.UNEXPECTED)
            withContext(NonCancellable + graph.storage) { graph.assets.adopt(listOf(StagedAsset(id, file, info))) { } }
            graph.images.renew(id)
            graph.scope.launch { graph.importer.prepare(listOf(Asset(id, info.width, info.height, isNew = true))) }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { files.delete(file, mustExist = false) }
        }
    }

    private suspend fun StateFlow<RoomState>.collectUntilLive(then: () -> Unit) {
        delay(PHOTO_AGAIN_MS)
        scope.launch {
            this@collectUntilLive.first { it == RoomState.LIVE || it == RoomState.FULL }
            then()
        }
    }

    private companion object {
        const val UNNAMED = "Someone"
        const val MOST_SELECTED = 50
        const val LAST_CALL_MS = 5_000L
        const val PHOTO_AGAIN_MS = 5_000L
        const val PHOTOS_AT_ONCE = 4
        val Passing = setOf(LinkProblem.OFFLINE, LinkProblem.BUSY)
    }
}
