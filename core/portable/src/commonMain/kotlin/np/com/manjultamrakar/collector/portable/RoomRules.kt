package np.com.manjultamrakar.collector.portable

import kotlinx.serialization.SerializationException
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementRegistry
import okio.FileSystem
import okio.Path

class RoomRules(registry: ElementRegistry, private val limits: PortableLimits = PortableLimits()) {
    private val rules = ContentRules(registry, limits)

    fun allows(state: DocumentState, operation: CanvasOperation): Boolean = holds {
        rules.check(operation, state)
        if (state.elements.size + operation.payload.elementIds.size > limits.elements) fail(PortableProblem.TOO_LARGE, "elements")
    }

    fun readOperation(json: String): CanvasOperation? = read(json) { CollectorJson.decodeFromString(CanvasOperation.serializer(), json) }

    fun readState(json: String): DocumentState? = read(json) { CollectorJson.decodeFromString(DocumentState.serializer(), json) }?.takeIf { state ->
        holds {
            rules.checkTitle(state.title)
            rules.check(state.appearance)
            if (state.elements.size > limits.elements) fail(PortableProblem.TOO_LARGE, "elements")
            for ((id, element) in state.elements) {
                if (id != element.id) fail(PortableProblem.DAMAGED, "id")
                rules.check(element)
            }
        }
    }

    fun nameOf(text: String) = rules.titled(text).take(MAX_NAME)

    private fun <T> read(json: String, decode: () -> T): T? = try {
        ContentRules.checkDepth(json, limits.jsonDepth)
        decode()
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: PortableException) {
        null
    }

    private fun holds(check: () -> Unit) = try {
        check()
        true
    } catch (_: PortableException) {
        false
    }

    private companion object { const val MAX_NAME = 24 }
}

class RoomPhotos(private val files: FileSystem, private val limits: PortableLimits = PortableLimits()) {
    private val images = PortableImages(files)

    fun clean(from: Path, to: Path): Boolean = images.withoutMetadata(from, to) && isSafe(to)

    fun isSafe(path: Path): Boolean = images.header(path)?.fits(limits) == true
}
