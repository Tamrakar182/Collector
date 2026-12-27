package np.com.manjultamrakar.collector.storage

import np.com.manjultamrakar.collector.analytics.Analytics
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.span
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.model.AddSource
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.model.DocumentAppearance
import np.com.manjultamrakar.collector.model.DocumentRenamed
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementRegistry
import np.com.manjultamrakar.collector.model.ContentChanged
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.ElementsRemoved
import np.com.manjultamrakar.collector.model.ElementsReplaced
import np.com.manjultamrakar.collector.model.HistoryManager
import np.com.manjultamrakar.collector.model.OperationPayload
import np.com.manjultamrakar.collector.model.OperationReducer
import np.com.manjultamrakar.collector.model.OperationRole
import np.com.manjultamrakar.collector.model.Reduction
import np.com.manjultamrakar.collector.storage.db.CollectorDatabase
import np.com.manjultamrakar.collector.storage.db.Document
import np.com.manjultamrakar.collector.sync.Agreement
import np.com.manjultamrakar.collector.sync.SharedDocument
import np.com.manjultamrakar.collector.sync.settledOn
import kotlinx.serialization.SerializationException
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class Viewport(val x: Double, val y: Double, val zoom: Double)

data class DocumentSummary(
    val id: String,
    val title: String,
    val appearance: DocumentAppearance,
    val elementCount: Int,
    val createdAt: Long,
    val modifiedAt: Long,
    val favorite: Boolean,
    val archived: Boolean,
    val trashed: Boolean,
    val previewVersion: Long,
)

class Membership(val id: String, val server: String, val secret: String)

class OpenDocument(val state: DocumentState, val history: HistoryManager, val viewport: Viewport?, val shared: SharedDocument? = null, val membership: Membership? = null)

@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.random().toString()

class DocumentStore(
    private val db: CollectorDatabase,
    private val registry: ElementRegistry,
    private val analytics: Analytics = Analytics.None,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val q = db.collectorQueries

    val actorId: String by lazy {
        q.setting(ACTOR).executeAsOneOrNull() ?: newId().also { q.putSetting(ACTOR, it) }
    }

    fun summaries(): List<DocumentSummary> = q.documents().executeAsList().map { it.summary() }

    fun create(title: String, appearance: DocumentAppearance): String {
        val id = newId()
        val at = now()
        q.insertDocument(id, title, encode(DocumentAppearance.serializer(), appearance), at, at)
        writeCheckpoint(DocumentState(id, title, appearance), seq = 0)
        analytics.track("document.created", documentId = id)
        return id
    }

    fun open(id: String): OpenDocument? = analytics.span("document.open", id) {
        val row = q.document(id).executeAsOneOrNull() ?: return@span null
        val elements = q.elements(id).executeAsList().map { CollectorJson.decodeFromString(CanvasElement.serializer(), it) }
        val from = q.recentStart(id, HISTORY_WINDOW).executeAsOne()
        val recent = operations(id, after = from - 1)
        val room = q.room(id).executeAsOneOrNull()
        if (room == null) {
            val state = DocumentState(id, row.title, row.decodeAppearance(), elements.associateBy { it.id }, row.lamport)
            return@span OpenDocument(state, HistoryManager(recent), row.viewport())
        }
        val agreed = DocumentState(id, room.title, decodeAppearance(room.appearance), elements.associateBy { it.id }, room.lamport)
        val waiting = operations(id, waiting = true)
        val history = HistoryManager(recent + waiting, actorId)
        val shared = SharedDocument(agreed, room.number, waiting, history)
        OpenDocument(shared.shown, history, row.viewport(), shared, membership(id))
    }

    fun operation(
        state: DocumentState,
        payload: OperationPayload,
        role: OperationRole = OperationRole.EDIT,
        targetId: String? = null,
    ) = CanvasOperation(
        id = newId(),
        documentId = state.id,
        actorId = actorId,
        lamport = state.lamport + 1,
        timestamp = now(),
        payload = payload,
        role = role,
        targetId = targetId,
        assetIds = when (payload) {
            is ElementsAdded -> payload.elements
            is ElementsRemoved -> payload.elements
            is ElementsReplaced -> payload.before + payload.after
            is ContentChanged -> payload.changes.flatMap { c ->
                state.elements[c.id]?.let { listOf(it.copy(content = c.before), it.copy(content = c.after)) }.orEmpty()
            }
            else -> payload.elementIds.mapNotNull(state.elements::get)
        }.flatMapTo(LinkedHashSet(), registry::assetIds),
    )

    fun append(op: CanvasOperation, result: Reduction) {
        try {
            analytics.span("operation.append", op.documentId, { token("kind", op.payload.kind) }) {
                db.transaction {
                    if (q.operationExists(op.id).executeAsOne() > 0) return@transaction
                    check(q.room(op.documentId).executeAsOneOrNull() == null) { "Shared documents only log agreed operations" }
                    val seq = log(op)
                    val state = result.state
                    result.removed.forEach { q.deleteElement(op.documentId, it) }
                    result.upserted.forEach { id ->
                        q.upsertElement(op.documentId, id, encode(CanvasElement.serializer(), state.elements.getValue(id)))
                    }
                    project(state, op.timestamp)
                    checkpointIfDue(state, seq)
                }
            }
            trackSaved(op)
        } catch (e: Exception) {
            analytics.error("operation.lost", e, op.documentId)
            throw e
        }
    }

    private fun membership(id: String) = q.membership(id) { _, room, server, secret -> Membership(room, server, secret) }.executeAsOneOrNull()

    fun memberOf(room: String): String? = q.memberOf(room).executeAsList().firstOrNull()

    fun share(id: String, membership: Membership, number: Long = 0) = db.transaction {
        val state = checkNotNull(open(id)).also { check(it.shared == null) { "Already shared" } }.state
        q.putRoom(id, number, state.title, encode(DocumentAppearance.serializer(), state.appearance), state.lamport)
        q.insertMembership(id, membership.id, membership.server, membership.secret)
    }

    fun leave(id: String) {
        db.transaction {
            var state = checkNotNull(open(id)?.shared) { "Not shared" }.agreed
            var seq = 0L
            for (op in operations(id, waiting = true)) {
                val settled = op.settledOn(state)
                val result = OperationReducer.reduce(state, settled)
                state = result.state
                q.deleteWaiting(op.id)
                seq = log(settled)
                result.removed.forEach { q.deleteElement(id, it) }
                result.upserted.forEach { q.upsertElement(id, it, encode(CanvasElement.serializer(), state.elements.getValue(it))) }
            }
            project(state, now())
            q.deleteRoom(id)
            q.deleteMembership(id)
            if (seq > 0) checkpointIfDue(state, seq)
        }
        analytics.track("document.left", documentId = id)
    }

    fun wait(op: CanvasOperation, shown: DocumentState) {
        try {
            db.transaction {
                if (q.operationExists(op.id).executeAsOne() > 0) return@transaction
                checkNotNull(q.room(op.documentId).executeAsOneOrNull()) { "Not shared" }
                log(op, waiting = true)
                project(shown, op.timestamp)
            }
            trackSaved(op)
        } catch (e: Exception) {
            analytics.error("operation.lost", e, op.documentId)
            throw e
        }
    }

    fun agree(agreement: Agreement) {
        val agreed = agreement.agreed
        db.transaction {
            val saved = checkNotNull(q.room(agreed.id).executeAsOneOrNull()) { "Not shared" }.number
            if (agreement.number <= saved) return@transaction
            check(agreement.number - agreement.settled.size == saved) { "Agreements must be saved in order" }
            var seq = 0L
            for (op in agreement.settled) {
                q.deleteWaiting(op.id)
                seq = log(op)
            }
            for (id in agreement.touched) {
                val element = agreed.elements[id]
                if (element == null) q.deleteElement(agreed.id, id)
                else q.upsertElement(agreed.id, id, encode(CanvasElement.serializer(), element))
            }
            agreement.revised?.let(::rewrite)
            q.putRoom(agreed.id, agreement.number, agreed.title, encode(DocumentAppearance.serializer(), agreed.appearance), agreed.lamport)
            project(agreement.shown, now())
            checkpointIfDue(agreed, seq)
        }
    }

    fun join(state: DocumentState, number: Long, membership: Membership): String = db.transactionWithResult {
        val id = newId()
        val at = now()
        q.insertDocument(id, state.title, encode(DocumentAppearance.serializer(), state.appearance), at, at)
        val agreed = state.copy(id = id)
        restore(agreed, number, shown = agreed)
        q.insertMembership(id, membership.id, membership.server, membership.secret)
        id
    }.also { analytics.track("document.joined", documentId = it) { "elements" to state.elements.size } }

    fun restore(agreed: DocumentState, number: Long, shown: DocumentState) = db.transaction {
        q.deleteAgreed(agreed.id)
        q.deleteElements(agreed.id)
        q.deleteCheckpoints(agreed.id)
        val empty = agreed.copy(elements = emptyMap(), lamport = 0)
        writeCheckpoint(empty, seq = 0)
        val everything = operation(empty, ElementsAdded(agreed.drawOrder(), AddSource.RESTORE), OperationRole.META).copy(lamport = agreed.lamport)
        log(everything)
        for ((id, element) in agreed.elements) q.upsertElement(agreed.id, id, encode(CanvasElement.serializer(), element))
        q.putRoom(agreed.id, number, agreed.title, encode(DocumentAppearance.serializer(), agreed.appearance), agreed.lamport)
        project(shown, now())
    }

    fun forget(id: String, operation: String, revised: CanvasOperation?, shown: DocumentState) = db.transaction {
        q.deleteWaiting(operation)
        revised?.let(::rewrite)
        project(shown, now())
    }

    private fun rewrite(op: CanvasOperation) {
        val seq = q.waitingSeq(op.id).executeAsOne()
        q.deleteOperationParts(seq)
        writeParts(seq, op)
    }

    private fun project(state: DocumentState, at: Long) = q.updateProjection(
        state.title, encode(DocumentAppearance.serializer(), state.appearance), state.lamport, state.elements.size.toLong(), at, state.id,
    )

    private fun checkpointIfDue(state: DocumentState, seq: Long) {
        val last = q.latestCheckpointSeq(state.id, Long.MAX_VALUE).executeAsOne().max ?: 0
        if (q.operationCount(state.id, last).executeAsOne() >= CHECKPOINT_EVERY) writeCheckpoint(state, seq)
    }

    private fun trackSaved(op: CanvasOperation) = analytics.track("operation.saved", documentId = op.documentId, operationId = op.id) {
        token("kind", op.payload.kind)
        "role" to op.role
        "elements" to op.payload.elementIds.size
    }

    private fun writeParts(seq: Long, op: CanvasOperation) =
        encode(CanvasOperation.serializer(), op).chunked(PART).forEachIndexed { i, part -> q.insertOperationPart(seq, i.toLong(), part) }

    private fun log(op: CanvasOperation, waiting: Boolean = false): Long {
        q.insertOperation(
            op.id, op.documentId, op.actorId, op.lamport, op.timestamp,
            op.version.toLong(), op.role.name, op.payload.kind, op.targetId, if (waiting) 1 else 0,
        )
        val seq = q.lastRowId().executeAsOne()
        writeParts(seq, op)
        op.assetIds.forEach { q.insertOperationAsset(seq, it) }
        return seq
    }

    fun receive(start: DocumentState, forEach: ((CanvasOperation) -> Unit) -> Unit): DocumentState {
        val (state, count) = db.transactionWithResult {
            val at = now()
            q.insertDocument(start.id, start.title, encode(DocumentAppearance.serializer(), start.appearance), at, at)
            writeCheckpoint(start, seq = 0)
            var state = start
            var count = 0
            var seq = 0L
            forEach { op ->
                seq = log(op)
                state = OperationReducer.reduce(state, op).state
                count++
            }
            for ((id, element) in state.elements) q.upsertElement(state.id, id, encode(CanvasElement.serializer(), element))
            project(state, at)
            if (count >= CHECKPOINT_EVERY) writeCheckpoint(state, seq)
            state to count
        }
        analytics.track("document.received", documentId = state.id) { "elements" to state.elements.size; "operations" to count }
        return state
    }

    fun forEachOperation(id: String, use: (String) -> Unit) {
        for (seq in q.operationSeqs(id).executeAsList()) use(q.operationData(seq).executeAsList().joinToString(""))
        var state = open(id)?.shared?.agreed ?: return
        for (op in operations(id, waiting = true)) {
            val settled = op.settledOn(state)
            state = OperationReducer.reduce(state, settled).state
            use(encode(CanvasOperation.serializer(), settled))
        }
    }

    fun operations(id: String, after: Long = 0, waiting: Boolean = false): List<CanvasOperation> {
        val out = ArrayList<CanvasOperation>()
        val text = StringBuilder()
        var current = -1L
        fun finish() {
            if (text.isEmpty()) return
            try {
                out += CollectorJson.decodeFromString(CanvasOperation.serializer(), text.toString())
            } catch (e: SerializationException) {
                analytics.error("operation.unreadable", e, id)
            }
            text.clear()
        }
        q.operationParts(id, after, if (waiting) 1 else 0).executeAsList().forEach {
            if (it.seq != current) finish()
            current = it.seq
            text.append(it.data_)
        }
        finish()
        return out
    }

    fun rebuild(id: String, upTo: Int = Int.MAX_VALUE): DocumentState? {
        if (upTo == Int.MAX_VALUE) {
            val seq = q.latestCheckpointSeq(id, Long.MAX_VALUE).executeAsOne().max ?: return null
            return OperationReducer.replay(readCheckpoint(id, seq) ?: return null, operations(id, after = seq))
        }
        return OperationReducer.replay(readCheckpoint(id, 0) ?: return null, operations(id).take(upTo))
    }

    fun operationCount(id: String): Long = q.operationCount(id, 0).executeAsOne()

    fun saveViewport(id: String, viewport: Viewport) = q.setCamera(viewport.x, viewport.y, viewport.zoom, id)

    fun rename(id: String, title: String) {
        val opened = open(id) ?: return
        val state = opened.state
        if (state.title == title) return
        val op = operation(state, DocumentRenamed(state.title, title), OperationRole.META)
        if (opened.shared == null) append(op, OperationReducer.reduce(state, op)) else wait(op, opened.shared.edit(op).state)
    }

    fun duplicate(id: String, title: String): String? {
        val source = open(id) ?: return null
        val copy = create(title, source.state.appearance)
        if (source.state.elements.isNotEmpty()) {
            val base = DocumentState(copy, title, source.state.appearance)
            val elements = source.state.drawOrder().map { it.copy(id = newId()) }
            val op = operation(base, ElementsAdded(elements, AddSource.DUPLICATE), OperationRole.META)
            append(op, OperationReducer.reduce(base, op))
        }
        source.viewport?.let { saveViewport(copy, it) }
        return copy
    }

    fun setFavorite(id: String, on: Boolean) = library("favorite", id, on) { q.setFavorite(if (on) 1 else 0, id) }
    fun setArchived(id: String, on: Boolean) = library("archive", id, on) { q.setArchived(if (on) now() else null, id) }
    fun setTrashed(id: String, on: Boolean) = library("trash", id, on) { q.setTrashed(if (on) now() else null, id) }

    fun delete(id: String) {
        db.transaction { q.deleteDocument(id) }
        analytics.track("document.deleted", documentId = id)
    }

    fun previewSaved(id: String) = q.bumpPreview(id)

    fun setting(key: String): String? = q.setting(key).executeAsOneOrNull()
    fun putSetting(key: String, value: String) = q.putSetting(key, value)

    private fun library(action: String, id: String, on: Boolean, write: () -> Unit) {
        write()
        analytics.track("document.$action", documentId = id) { "on" to on }
    }

    private fun writeCheckpoint(state: DocumentState, seq: Long) {
        val parts = encode(DocumentState.serializer(), state).chunked(PART)
        parts.forEachIndexed { i, part -> q.insertCheckpoint(state.id, seq, i.toLong(), part) }
        analytics.track("checkpoint.written", Level.DEBUG, state.id) {
            "elements" to state.elements.size
            "parts" to parts.size
        }
    }

    private fun readCheckpoint(id: String, seq: Long): DocumentState? {
        val parts = q.checkpointParts(id, seq).executeAsList()
        if (parts.isEmpty()) return null
        return CollectorJson.decodeFromString(DocumentState.serializer(), parts.joinToString(""))
    }

    private fun Document.viewport(): Viewport? {
        return Viewport(camera_x ?: return null, camera_y ?: return null, camera_zoom ?: return null)
    }

    private fun Document.decodeAppearance() = decodeAppearance(appearance)

    private fun decodeAppearance(json: String) = CollectorJson.decodeFromString(DocumentAppearance.serializer(), json)

    private fun Document.summary() = DocumentSummary(
        id, title, decodeAppearance(), element_count.toInt(), created_at, modified_at,
        favorite != 0L, archived_at != null, trashed_at != null, preview_version,
    )

    private fun <T> encode(serializer: kotlinx.serialization.KSerializer<T>, value: T) =
        CollectorJson.encodeToString(serializer, value)

    companion object {
        const val CHECKPOINT_EVERY = 200L

        const val HISTORY_WINDOW = 600L

        const val PART = 200_000
        private const val ACTOR = "actor_id"
    }
}
