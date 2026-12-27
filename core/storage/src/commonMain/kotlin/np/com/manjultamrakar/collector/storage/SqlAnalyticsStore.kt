package np.com.manjultamrakar.collector.storage

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import np.com.manjultamrakar.collector.analytics.AnalyticsEvent
import np.com.manjultamrakar.collector.analytics.AnalyticsStore
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.StoredEvent
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.storage.analyticsdb.AnalyticsDatabase
import np.com.manjultamrakar.collector.storage.analyticsdb.Event
import okio.BufferedSink

class SqlAnalyticsStore(private val db: AnalyticsDatabase) : AnalyticsStore {
    private val q = db.eventsQueries
    private val attributes = MapSerializer(String.serializer(), String.serializer())

    override fun insert(sessionId: String, events: List<Pair<Long, AnalyticsEvent>>) = db.transaction {
        for ((at, e) in events) {
            q.insert(
                at, sessionId, e.name, e.level.ordinal.toLong(), e.durationMs, e.documentId, e.operationId,
                CollectorJson.encodeToString(attributes, e.attributes), e.stack,
            )
        }
    }

    override fun trim(maxEvents: Long, olderThan: Long) = db.transaction {
        q.trimAge(olderThan)
        q.trimCount(maxEvents)
    }

    fun recent(minLevel: Level, limit: Long): List<StoredEvent> =
        q.recent(minLevel.ordinal.toLong(), limit).executeAsList().map { it.stored() }

    fun count(): Long = q.count().executeAsOne()
    fun clear() { q.clear() }

    fun export(sink: BufferedSink) {
        var after = 0L
        while (true) {
            val page = q.page(after, 500).executeAsList()
            if (page.isEmpty()) break
            for (e in page) {
                val line = buildJsonObject {
                    put("at", e.timestamp)
                    put("session", e.session_id)
                    put("name", e.name)
                    put("level", Level.entries[e.level.toInt()].name)
                    e.duration_ms?.let { put("ms", it) }
                    e.document_id?.let { put("document", it) }
                    e.operation_id?.let { put("operation", it) }
                    put("attributes", CollectorJson.parseToJsonElement(e.attributes))
                    e.stack?.let { put("stack", it) }
                }
                sink.writeUtf8(line.toString()).writeByte('\n'.code)
            }
            after = page.last().seq
        }
    }

    private fun Event.stored() = StoredEvent(
        seq, timestamp, session_id,
        AnalyticsEvent(
            name, Level.entries[level.toInt()], CollectorJson.decodeFromString(this@SqlAnalyticsStore.attributes, attributes),
            duration_ms, document_id, operation_id, stack,
        ),
    )
}
