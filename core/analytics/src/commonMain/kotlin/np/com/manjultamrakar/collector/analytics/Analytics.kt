package np.com.manjultamrakar.collector.analytics

import kotlin.time.TimeSource

enum class Level { DEBUG, INFO, WARN, ERROR }

class AnalyticsEvent(
    val name: String,
    val level: Level = Level.INFO,
    val attributes: Map<String, String> = emptyMap(),
    val durationMs: Double? = null,
    val documentId: String? = null,
    val operationId: String? = null,
    val stack: String? = null,
)

class Attributes {
    internal val values = LinkedHashMap<String, String>()

    infix fun String.to(value: Number) { values[this] = value.toString() }
    infix fun String.to(value: Boolean) { values[this] = value.toString() }
    infix fun String.to(value: Enum<*>) { values[this] = value.name.lowercase() }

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

fun Throwable.safeStack(): String = buildString {
    var current: Throwable? = this@safeStack
    var depth = 0
    while (current != null && depth < 4) {
        if (depth > 0) append("caused by ")
        appendLine(current::class.simpleName ?: "Throwable")
        current.stackTraceToString().lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("at ") || FRAME.containsMatchIn(it) }
            .take(16)
            .forEach { appendLine("  $it") }
        current = current.cause
        depth++
    }
}

private val FRAME = Regex("""^\d+\s+\S+\s+0x""")
