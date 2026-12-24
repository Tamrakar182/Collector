package com.tamrakar.collector.analytics

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.time.Clock

class StoredEvent(val sequence: Long, val timestamp: Long, val sessionId: String, val event: AnalyticsEvent)

/** Where events are kept. Calls are blocking and come from one background dispatcher. */
interface AnalyticsStore {
    fun insert(sessionId: String, events: List<Pair<Long, AnalyticsEvent>>)
    fun trim(maxEvents: Long, olderThan: Long)
}

/**
 * Buffers events so that [record] is cheap enough to call from gestures, then writes in batches.
 * Under a flood, events are dropped and counted rather than slowing the app down.
 */
class AnalyticsRecorder(
    private val store: AnalyticsStore,
    val sessionId: String,
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : Analytics {

    private sealed interface Item
    private class Record(val at: Long, val event: AnalyticsEvent) : Item
    private class Flush(val done: CompletableDeferred<Unit>) : Item

    private val queue = Channel<Item>(CAPACITY)

    @Volatile
    private var dropped = 0

    @Volatile
    var enabled = true

    init {
        scope.launch(dispatcher) {
            var written = 0
            guarded { store.trim(MAX_EVENTS, now() - MAX_AGE_MS) }
            for (first in queue) {
                val batch = ArrayList<Pair<Long, AnalyticsEvent>>()
                val flushes = ArrayList<CompletableDeferred<Unit>>()
                fun take(item: Item) {
                    when (item) {
                        is Record -> batch += item.at to item.event
                        is Flush -> flushes += item.done
                    }
                }
                take(first)
                if (flushes.isEmpty()) delay(BATCH_MS)
                while (batch.size < CAPACITY) take(queue.tryReceive().getOrNull() ?: break)
                if (dropped > 0) {
                    batch += now() to AnalyticsEvent("analytics.dropped", Level.WARN, mapOf("count" to "$dropped"))
                    dropped = 0
                }
                guarded { store.insert(sessionId, batch) }
                written += batch.size
                if (written >= TRIM_EVERY) {
                    written = 0
                    guarded { store.trim(MAX_EVENTS, now() - MAX_AGE_MS) }
                }
                flushes.forEach { it.complete(Unit) }
            }
        }
    }

    override fun record(event: AnalyticsEvent) {
        if (!enabled) return
        if (queue.trySend(Record(now(), event)).isFailure) dropped++
    }

    /** Returns once everything recorded before this call is stored. */
    suspend fun flush() {
        val done = CompletableDeferred<Unit>()
        queue.send(Flush(done))
        done.await()
    }

    /** For a crashing process: writes on the calling thread, bypassing the queue. */
    fun recordNow(event: AnalyticsEvent) {
        if (!enabled) return
        val pending = generateSequence { queue.tryReceive().getOrNull() }
            .filterIsInstance<Record>().map { it.at to it.event }.toList()
        guarded { store.insert(sessionId, pending + (now() to event)) }
    }

    /** Diagnostics must never be the reason the app fails. */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val CAPACITY = 2_048
        const val BATCH_MS = 750L
        const val MAX_EVENTS = 20_000L
        const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
        const val TRIM_EVERY = 1_000
    }
}
