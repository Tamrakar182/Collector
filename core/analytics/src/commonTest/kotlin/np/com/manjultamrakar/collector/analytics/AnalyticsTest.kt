package np.com.manjultamrakar.collector.analytics

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsTest {
    private class MemoryStore : AnalyticsStore {
        val events = ArrayList<AnalyticsEvent>()
        override fun insert(sessionId: String, events: List<Pair<Long, AnalyticsEvent>>) { this.events += events.map { it.second } }
        override fun trim(maxEvents: Long, olderThan: Long) = Unit
    }

    private class Capture : Analytics {
        val events = ArrayList<AnalyticsEvent>()
        override fun record(event: AnalyticsEvent) { events += event }
    }

    @Test fun flushStoresInOrder() = runTest {
        val store = MemoryStore()
        val recorder = AnalyticsRecorder(store, "s", backgroundScope, StandardTestDispatcher(testScheduler), now = { 0 })
        repeat(5) { i -> recorder.track("e$i") }
        recorder.flush()
        assertEquals((0 until 5).map { "e$it" }, store.events.map { it.name })
    }

    @Test fun floodIsDroppedAndCounted() = runTest {
        val store = MemoryStore()
        val recorder = AnalyticsRecorder(store, "s", backgroundScope, StandardTestDispatcher(testScheduler), now = { 0 })
        repeat(AnalyticsRecorder.CAPACITY + 10) { recorder.track("e") }
        recorder.flush()
        val dropped = store.events.single { it.name == "analytics.dropped" }
        assertEquals("10", dropped.attributes["count"])
    }

    @Test fun disabledRecordsNothing() = runTest {
        val store = MemoryStore()
        val recorder = AnalyticsRecorder(store, "s", backgroundScope, StandardTestDispatcher(testScheduler), now = { 0 })
        recorder.enabled = false
        recorder.track("e")
        recorder.flush()
        assertTrue(store.events.isEmpty())
    }

    @Test fun freeTextCannotGetIn() {
        val capture = Capture()
        capture.track("x") { token("source", "/Users/someone/My Photo.jpg") }
        assertEquals("invalid", capture.events.single().attributes["source"])
    }

    @Test fun failedSpanRecordsStackWithoutMessage() {
        val capture = Capture()
        assertFailsWith<IllegalStateException> { capture.span("work") { error("secret/path.jpg") } }
        val event = capture.events.single()
        assertEquals("work.failed", event.name)
        assertTrue("IllegalStateException" in event.stack!!)
        assertFalse("secret" in event.stack)
    }
}
