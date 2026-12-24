package com.tamrakar.collector.analytics

import kotlin.time.TimeSource

enum class Level { DEBUG, INFO, WARN, ERROR }

/**
 * One diagnostic record. It never leaves the device unless the user exports it, and it cannot hold
 * user content: attributes are numbers, flags or short lowercase tokens (see [Attributes]).
 */
class AnalyticsEvent(
    val name: String,
    val level: Level = Level.INFO,
    val attributes: Map<String, String> = emptyMap(),
    val durationMs: Double? = null,
    val documentId: String? = null,
    /** Links to the persistent canvas operation this event is about. */
    val operationId: String? = null,
    /** Exception class names and code locations only; messages may contain paths. */
    val stack: String? = null,
)

/** The only way to put values on an event; there is deliberately no overload for free text. */
class Attributes {
    internal val values = LinkedHashMap<String, String>()

    infix fun String.to(value: Number) { values[this] = value.toString() }
    infix fun String.to(value: Boolean) { values[this] = value.toString() }
    infix fun String.to(value: Enum<*>) { values[this] = value.name.lowercase() }

    /** For fixed identifiers written in code. Anything that is not token-shaped is dropped. */
    fun token(key: String, value: String) {
        values[key] = if (TOKEN.matches(value)) value else "invalid"
    }

    private companion object {
        val TOKEN = Regex("[a-z0-9_.-]{1,48}")
    }
}

interface Analytics {
    fun record(event: AnalyticsEvent)

    companion object {
        val None = object : Analytics {
            override fun record(event: AnalyticsEvent) = Unit
        }
    }
}

fun Analytics.track(
    name: String,
    level: Level = Level.INFO,
    documentId: String? = null,
    operationId: String? = null,
    durationMs: Double? = null,
    attributes: Attributes.() -> Unit = {},
) = record(AnalyticsEvent(name, level, Attributes().apply(attributes).values, durationMs, documentId, operationId))

fun Analytics.error(name: String, error: Throwable, documentId: String? = null, attributes: Attributes.() -> Unit = {}) =
    record(AnalyticsEvent(name, Level.ERROR, Attributes().apply(attributes).values, documentId = documentId, stack = error.safeStack()))

/** Times [block]. A failure is recorded as `<name>.failed` and rethrown. */
inline fun <T> Analytics.span(
    name: String,
    documentId: String? = null,
    noinline attributes: Attributes.() -> Unit = {},
    block: () -> T,
): T {
    val start = TimeSource.Monotonic.markNow()
    val result = try {
        block()
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Throwable) {
        error("$name.failed", e, documentId, attributes)
        throw e
    }
    track(name, Level.DEBUG, documentId, durationMs = start.elapsedNow().inWholeMicroseconds / 1000.0, attributes = attributes)
    return result
}

/** Class names and frames of the whole cause chain, with every message removed. */
fun Throwable.safeStack(): String = buildString {
    var current: Throwable? = this@safeStack
    var depth = 0
    while (current != null && depth < 4) {
        if (depth > 0) append("caused by ")
        appendLine(current::class.simpleName ?: "Throwable")
        current.stackTraceToString().lineSequence()
            .map { it.trim() }
            // JVM frames start with "at "; Kotlin/Native frames start with a frame number.
            .filter { it.startsWith("at ") || FRAME.containsMatchIn(it) }
            .take(16)
            .forEach { appendLine("  $it") }
        current = current.cause
        depth++
    }
}

private val FRAME = Regex("""^\d+\s+\S+\s+0x""")
