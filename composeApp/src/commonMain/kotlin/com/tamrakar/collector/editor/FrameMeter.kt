package com.tamrakar.collector.editor

import com.tamrakar.collector.analytics.Analytics
import com.tamrakar.collector.analytics.track
import kotlin.time.TimeSource

/** Times canvas frames. Raw numbers stay here; analytics gets one summary per interaction. */
class FrameMeter(private val analytics: Analytics, private val documentId: String) {
    private val clock = TimeSource.Monotonic
    private val origin = clock.markNow()
    private val intervals = FloatArray(MAX)
    private val draws = FloatArray(MAX)
    private var count = 0
    private var last = 0L
    private var active = false

    var lastIntervalMs = 0f
        private set
    var lastDrawMs = 0f
        private set
    var lastQueryMs = 0f
    var visible = 0
    var total = 0

    fun now() = origin.elapsedNow().inWholeMicroseconds

    fun begin() { active = true; count = 0; last = 0 }

    fun drawn(startedAt: Long) {
        lastDrawMs = (now() - startedAt) / 1000f
        if (last != 0L) lastIntervalMs = (startedAt - last) / 1000f
        if (active && last != 0L && count < MAX) {
            intervals[count] = lastIntervalMs
            draws[count] = lastDrawMs
            count++
        }
        last = startedAt
    }

    fun end(kind: String) {
        if (!active) return
        active = false
        if (count < 8) return
        val i = intervals.copyOf(count).apply { sort() }
        val d = draws.copyOf(count).apply { sort() }
        analytics.track("canvas.interaction", documentId = documentId) {
            token("kind", kind)
            "frames" to count
            "interval_p50" to i[count / 2]
            "interval_p95" to i[count * 95 / 100]
            "interval_max" to i[count - 1]
            "draw_p50" to d[count / 2]
            "draw_p95" to d[count * 95 / 100]
            "visible" to visible
            "total" to total
        }
    }

    private companion object { const val MAX = 1_200 }
}
