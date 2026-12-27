package np.com.manjultamrakar.collector.storage

import kotlin.time.Clock
import np.com.manjultamrakar.collector.storage.db.CollectorDatabase

class SavedLink(
    val id: String,
    val documentId: String,
    val title: String,
    val server: String,
    val secret: String,
    val owner: String,
    val createdAt: Long,
    val expiresAt: Long,
    val edits: Boolean = false,
)

class LinkStore(db: CollectorDatabase, private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
    private val q = db.collectorQueries

    fun all(): List<SavedLink> {
        q.deleteExpiredLinks(now())
        return q.links(now()) { id, document, title, server, secret, owner, created, expires, edits ->
            SavedLink(id, document, title, server, secret, owner, created, expires, edits != 0L)
        }.executeAsList()
    }

    fun add(link: SavedLink) {
        q.insertLink(link.id, link.documentId, link.title, link.server, link.secret, link.owner, link.createdAt, link.expiresAt, if (link.edits) 1 else 0)
    }

    fun remove(id: String) {
        q.deleteLink(id)
    }
}
