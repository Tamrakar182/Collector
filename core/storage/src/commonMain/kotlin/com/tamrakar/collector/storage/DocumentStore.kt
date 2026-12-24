package com.tamrakar.collector.storage

import com.tamrakar.collector.analytics.Analytics
import com.tamrakar.collector.analytics.Level
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.analytics.span
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.model.AddSource
import com.tamrakar.collector.model.CanvasElement
import com.tamrakar.collector.model.CanvasOperation
import com.tamrakar.collector.model.CollectorJson
import com.tamrakar.collector.model.DocumentAppearance
import com.tamrakar.collector.model.DocumentRenamed
import com.tamrakar.collector.model.DocumentState
import com.tamrakar.collector.model.ElementRegistry
import com.tamrakar.collector.model.ContentChanged
import com.tamrakar.collector.model.ElementsAdded
import com.tamrakar.collector.model.ElementsRemoved
import com.tamrakar.collector.model.ElementsReplaced
import com.tamrakar.collector.model.HistoryManager
import com.tamrakar.collector.model.OperationPayload
import com.tamrakar.collector.model.OperationReducer
import com.tamrakar.collector.model.OperationRole
import com.tamrakar.collector.model.Reduction
import com.tamrakar.collector.storage.db.CollectorDatabase
import com.tamrakar.collector.storage.db.Document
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

class OpenDocument(val state: DocumentState, val history: HistoryManager, val viewport: Viewport?)

@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.random().toString()

/**
 * Documents and their operation logs. All calls block; callers run them on one background
 * dispatcher, which also keeps appends in order.
 */
class DocumentStore(
    private val db: CollectorDatabase,
    private val registry: ElementRegistry,
    private val analytics: Analytics = Analytics.None,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val q = db.collectorQueries

    /** Identifies this installation's edits. Random, and unrelated to any account or device id. */
    val actorId: String by lazy {
        q.setting(ACTOR).executeAsOneOrNull() ?: newId().also { q.putSetting(ACTOR, it) }
    }

    fun summaries(): List<DocumentSummary> = q.documents().executeAsList().map { it.summary() }

    fun create(title: String, appearance: DocumentAppearance): String {
        val id = newId()
        val at = now()
        q.insertDocument(id, title, encode(DocumentAppearance.serializer(), appearance), at, at)
        // The empty starting point: replay has somewhere to begin even though creating is not an edit.
        writeCheckpoint(DocumentState(id, title, appearance), seq = 0)
        analytics.track("document.created", documentId = id)
        return id
    }

    fun open(id: String): OpenDocument? = analytics.span("document.open", id) {
        val row = q.document(id).executeAsOneOrNull() ?: return@span null
        val elements = q.elements(id).executeAsList().map { CollectorJson.decodeFromString(CanvasElement.serializer(), it) }
        val state = DocumentState(id, row.title, row.decodeAppearance(), elements.associateBy { it.id }, row.lamport)
        val from = q.recentStart(id, HISTORY_WINDOW).executeAsOne()
        OpenDocument(state, HistoryManager(operations(id, after = from - 1)), row.viewport())
    }

    /** Fills in identity and ordering for a new local edit. */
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
            // Undo needs what the old content used, so both sides are kept.
            is ContentChanged -> payload.changes.flatMap { c ->
                state.elements[c.id]?.let { listOf(it.copy(content = c.before), it.copy(content = c.after)) }.orEmpty()
            }
            else -> payload.elementIds.mapNotNull(state.elements::get)
        }.flatMapTo(LinkedHashSet(), registry::assetIds),
    )

    /**
     * Saves [op] and the document it produced together, or not at all. Appending an operation that
     * is already stored does nothing, so retries and future sync are safe.
     */
    fun append(op: CanvasOperation, result: Reduction) {
        try {
            analytics.span("operation.append", op.documentId, { token("kind", op.payload.kind) }) {
                db.transaction {
                    if (q.operationExists(op.id).executeAsOne() > 0) return@transaction
                    q.insertOperation(
                        op.id, op.documentId, op.actorId, op.lamport, op.timestamp,
                        op.version.toLong(), op.role.name, op.payload.kind, op.targetId,
                    )
                    val seq = q.lastRowId().executeAsOne()
                    encode(CanvasOperation.serializer(), op).chunked(PART).forEachIndexed { i, part ->
                        q.insertOperationPart(seq, i.toLong(), part)
                    }
                    op.assetIds.forEach { q.insertOperationAsset(seq, it) }

                    val state = result.state
                    result.removed.forEach { q.deleteElement(op.documentId, it) }
                    result.upserted.forEach { id ->
                        q.upsertElement(op.documentId, id, encode(CanvasElement.serializer(), state.elements.getValue(id)))
                    }
                    q.updateProjection(
                        state.title, encode(DocumentAppearance.serializer(), state.appearance),
                        state.lamport, state.elements.size.toLong(), op.timestamp, op.documentId,
                    )
                    val last = q.latestCheckpointSeq(op.documentId, Long.MAX_VALUE).executeAsOne().max ?: 0
                    if (q.operationCount(op.documentId, last).executeAsOne() >= CHECKPOINT_EVERY) writeCheckpoint(state, seq)
                }
            }
            analytics.track("operation.saved", documentId = op.documentId, operationId = op.id) {
                token("kind", op.payload.kind)
                "role" to op.role
                "elements" to op.payload.elementIds.size
            }
        } catch (e: Exception) {
            analytics.error("operation.lost", e, op.documentId)
            throw e
        }
    }

    /** Operations stored after [after], oldest first. Ones this build cannot read are skipped. */
    fun operations(id: String, after: Long = 0): List<CanvasOperation> {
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
        q.operationParts(id, after).executeAsList().forEach {
            if (it.seq != current) finish()
            current = it.seq
            text.append(it.data_)
        }
        finish()
        return out
    }

    /**
     * Rebuilds the document from the nearest checkpoint plus the log, ignoring the saved
     * projection. With [upTo] it answers "what did this look like then".
     */
    fun rebuild(id: String, upTo: Int = Int.MAX_VALUE): DocumentState? {
        if (upTo == Int.MAX_VALUE) {
            val seq = q.latestCheckpointSeq(id, Long.MAX_VALUE).executeAsOne().max ?: return null
            return OperationReducer.replay(readCheckpoint(id, seq) ?: return null, operations(id, after = seq))
        }
        return OperationReducer.replay(readCheckpoint(id, 0) ?: return null, operations(id).take(upTo))
    }

    fun operationCount(id: String): Long = q.operationCount(id, 0).executeAsOne()

    fun saveViewport(id: String, viewport: Viewport) = q.setCamera(viewport.x, viewport.y, viewport.zoom, id)

    /** Renames through the log, so version history and sync will see it. */
    fun rename(id: String, title: String) {
        val state = open(id)?.state ?: return
        if (state.title == title) return
        val op = operation(state, DocumentRenamed(state.title, title), OperationRole.META)
        append(op, OperationReducer.reduce(state, op))
    }

    /** A new document with the same contents and its own, fresh history. */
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

    /** Permanent: removes the document, its history and checkpoints. */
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

    private fun Document.decodeAppearance() = CollectorJson.decodeFromString(DocumentAppearance.serializer(), appearance)

    private fun Document.summary() = DocumentSummary(
        id, title, decodeAppearance(), element_count.toInt(), created_at, modified_at,
        favorite != 0L, archived_at != null, trashed_at != null, preview_version,
    )

    private fun <T> encode(serializer: kotlinx.serialization.KSerializer<T>, value: T) =
        CollectorJson.encodeToString(serializer, value)

    companion object {
        const val CHECKPOINT_EVERY = 200L

        /** Enough of the log to rebuild a full undo stack even after a lot of undoing. */
        const val HISTORY_WINDOW = 600L

        /** Characters per stored part; at most 600 KB even if every one takes three bytes. */
        const val PART = 200_000
        private const val ACTOR = "actor_id"
    }
}
