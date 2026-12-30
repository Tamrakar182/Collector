package np.com.manjultamrakar.collector.portable

import kotlin.math.abs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import np.com.manjultamrakar.collector.model.AppearanceChanged
import np.com.manjultamrakar.collector.model.AttributesChanged
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.ContentChanged
import np.com.manjultamrakar.collector.model.DocumentAppearance
import np.com.manjultamrakar.collector.model.DocumentRenamed
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementContent
import np.com.manjultamrakar.collector.model.ElementRegistry
import np.com.manjultamrakar.collector.model.ElementTransform
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.ElementsRemoved
import np.com.manjultamrakar.collector.model.ElementsReplaced
import np.com.manjultamrakar.collector.model.ElementsTransformed
import np.com.manjultamrakar.collector.model.GroupsChanged
import np.com.manjultamrakar.collector.model.LayersChanged
import np.com.manjultamrakar.collector.model.LineContent
import np.com.manjultamrakar.collector.model.LinkContent
import np.com.manjultamrakar.collector.model.NoteContent
import np.com.manjultamrakar.collector.model.OperationReducer
import np.com.manjultamrakar.collector.model.OperationRole
import np.com.manjultamrakar.collector.model.PhotoContent
import np.com.manjultamrakar.collector.model.ScrapContent
import np.com.manjultamrakar.collector.model.ShapeContent
import np.com.manjultamrakar.collector.model.StickerContent
import np.com.manjultamrakar.collector.model.StrokeContent
import np.com.manjultamrakar.collector.model.TapeContent
import np.com.manjultamrakar.collector.model.TextContent

internal class AssetReferences(val required: Set<String>, val optional: Set<String>) {
    val all get() = required + optional
}

internal class ContentRules(private val registry: ElementRegistry, private val limits: PortableLimits) {
    fun knows(type: String, version: Int) = registry[type]?.let { version <= it.version } == true

    private fun assetsIn(type: String, version: Int, content: JsonObject): AssetReferences {
        if (!knows(type, version)) return AssetReferences(emptySet(), referencesIn(content).filterTo(LinkedHashSet(), PortableFormat.AssetId::matches))
        val decoded = registry[type]!!.decode(content, version) ?: fail(PortableProblem.DAMAGED, "content")
        if (!isSane(decoded)) fail(PortableProblem.UNSAFE, "content")
        return AssetReferences(decoded.assetIds, emptySet())
    }

    fun check(element: CanvasElement): AssetReferences {
        checkId(element.id)
        element.groupId?.let(::checkId)
        checkToken(element.type)
        if (element.schemaVersion < 1) fail(PortableProblem.DAMAGED, "version")
        check(element.transform)
        if (element.transform.width > MAX_TEXT_WIDTH && element.type in Written) fail(PortableProblem.UNSAFE, "transform")
        checkLayer(element.z)
        checkOpacity(element.opacity)
        return assetsIn(element.type, element.schemaVersion, element.content)
    }

    fun check(appearance: DocumentAppearance) = checkToken(appearance.theme)

    fun titled(title: String) = title.filterNot { it.isISOControl() || it in Invisible }.trim().take(SHOWN_TITLE).ifEmpty { "Untitled" }

    fun checkTitle(title: String) {
        if (title.length > MAX_TITLE) fail(PortableProblem.UNSAFE, "title")
    }

    private fun checkId(id: String) {
        if (id.length !in 1..MAX_TOKEN) fail(PortableProblem.UNSAFE, "id")
    }

    private fun checkToken(text: String) {
        if (text.length !in 1..MAX_TOKEN) fail(PortableProblem.UNSAFE, "name")
    }

    private fun checkLayer(z: Double) {
        if (!isWithin(z, MAX_LAYER)) fail(PortableProblem.UNSAFE, "layer")
    }

    private fun checkOpacity(opacity: Float) {
        if (opacity.isNaN() || opacity !in 0f..1f) fail(PortableProblem.UNSAFE, "opacity")
    }

    private fun check(t: ElementTransform) {
        val fine = isWithin(t.x, MAX_PLACE) && isWithin(t.y, MAX_PLACE) && isWithin(t.rotation, MAX_ROTATION) &&
            listOf(t.width, t.height, t.scale, t.scaledWidth, t.scaledHeight).all { it > MIN_SIZE && it <= MAX_PLACE }
        if (!fine) fail(PortableProblem.UNSAFE, "transform")
    }

    private fun isWithin(value: Double, most: Double) = value.isFinite() && abs(value) <= most

    private fun isColor(color: Long?) = color == null || color in 0..0xFFFFFFFF

    private fun isWidth(width: Float) = width.isFinite() && width in 0f..MAX_STROKE

    private fun isWriting(text: String, size: Float) = text.length <= MAX_TEXT && size.isFinite() && size in 1f..MAX_FONT

    private fun isSane(content: ElementContent): Boolean = when (content) {
        is PhotoContent -> content.pixelWidth in 1..MAX_PIXELS && content.pixelHeight in 1..MAX_PIXELS
        is StickerContent -> {
            val c = content.crop
            listOf(content.cutWidth, content.cutHeight, content.sourceWidth, content.sourceHeight).all { it in 1..MAX_PIXELS } &&
                listOf(c.left, c.top, c.right, c.bottom).all { it.isFinite() && it in -1.0..2.0 } && c.width > MIN_CROP && c.height > MIN_CROP &&
                isColor(content.style.color) && content.style.width in 0f..1f && content.style.shadow in 0f..1f
        }
        is TextContent -> isWriting(content.text, content.size) && content.weight in 1..1000 && isColor(content.color) && isColor(content.background)
        is NoteContent -> isWriting(content.text, content.size) && isColor(content.color)
        is ShapeContent -> isColor(content.color) && isWidth(content.strokeWidth)
        is LineContent -> isColor(content.color) && isWidth(content.width) && content.width > 0 && content.bend in -MAX_BEND..MAX_BEND
        is TapeContent -> isColor(content.color)
        is ScrapContent -> isColor(content.color)
        is StrokeContent -> isColor(content.color) && isWidth(content.width) && content.points.size in 2..MAX_POINTS && content.points.size % 2 == 0 &&
            content.points.all { it.isFinite() && abs(it) <= MAX_POINT }
        is LinkContent -> content.title.length <= MAX_TEXT && isColor(content.color) && LinkContent.addressOf(content.url) == content.url
        else -> true
    }

    inner class Replay(start: DocumentState) {
        var state = start
            private set
        var count = 0
            private set
        private var steps = 0L
        private val seen = HashSet<String>()

        fun apply(op: CanvasOperation): AssetReferences {
            if (op.version > CanvasOperation.CURRENT_VERSION) fail(PortableProblem.NEWER, "operation")
            if (++count > limits.operations) fail(PortableProblem.TOO_LARGE, "operations")
            steps += state.elements.size + op.payload.elementIds.size
            if (steps > limits.replaySteps) fail(PortableProblem.TOO_LARGE, "replay")
            checkId(op.id)
            if (!seen.add(op.id)) fail(PortableProblem.DAMAGED, "operation_id")
            val needsTarget = op.role == OperationRole.UNDO || op.role == OperationRole.REDO
            if (op.targetId.let { if (it == null) needsTarget else it !in seen }) fail(PortableProblem.DAMAGED, "operation_target")
            val assets = check(op, state)
            state = OperationReducer.reduce(state, op).state
            if (state.elements.size > limits.elements) fail(PortableProblem.TOO_LARGE, "elements")
            return assets
        }
    }

    fun check(op: CanvasOperation, state: DocumentState): AssetReferences {
        fun existing(id: String) = state.elements[id] ?: fail(PortableProblem.DAMAGED, "element_reference")
        val required = LinkedHashSet<String>()
        val optional = LinkedHashSet<String>()
        fun look(element: CanvasElement) = check(element).let { required += it.required; optional += it.optional }
        when (val p = op.payload) {
            is ElementsAdded -> p.elements.forEach(::look)
            is ElementsRemoved -> p.elements.forEach(::look)
            is ElementsReplaced -> (p.before + p.after).forEach(::look)
            is ContentChanged -> for (c in p.changes) {
                val element = existing(c.id)
                for (content in listOf(c.before, c.after)) look(element.copy(content = content))
            }
            is ElementsTransformed -> {
                for (c in p.changes) { existing(c.id); check(c.before); check(c.after) }
                val path = p.path
                val moves = path == null || (isWithin(path.pivotX, MAX_PLACE) && isWithin(path.pivotY, MAX_PLACE) && path.samples.all {
                    isWithin(it.dx, MAX_PLACE) && isWithin(it.dy, MAX_PLACE) && isWithin(it.rotation, MAX_ROTATION) && it.scale > MIN_SIZE && it.scale <= MAX_PLACE
                })
                if (!moves) fail(PortableProblem.UNSAFE, "path_samples")
            }
            is AttributesChanged -> for (c in p.changes) { existing(c.id); checkOpacity(c.before.opacity); checkOpacity(c.after.opacity) }
            is LayersChanged -> for (c in p.changes) { existing(c.id); checkLayer(c.before); checkLayer(c.after) }
            is GroupsChanged -> for (c in p.changes) { existing(c.id); c.before?.let(::checkId); c.after?.let(::checkId) }
            is AppearanceChanged -> { check(p.before); check(p.after) }
            is DocumentRenamed -> { checkTitle(p.before); checkTitle(p.after) }
        }
        return AssetReferences(required, optional)
    }

    companion object {
        private const val MAX_TITLE = 500
        private const val SHOWN_TITLE = 80
        private val Invisible = ('\u202A'..'\u202E') + ('\u2066'..'\u2069')
        private const val MAX_TOKEN = 100
        private const val MAX_TEXT = 20_000
        private const val MAX_FONT = 1_000f
        private const val MAX_TEXT_WIDTH = 20_000.0
        private const val MAX_STROKE = 10_000f
        private const val MAX_BEND = 100f
        private const val MAX_POINTS = 400_000
        private const val MAX_POINT = 1e8f
        private const val MAX_PIXELS = 100_000
        private const val MIN_CROP = 1e-6
        private const val MIN_SIZE = 1e-12
        private const val MAX_PLACE = 1e13
        private const val MAX_LAYER = 1e15
        private const val MAX_ROTATION = 1e9
        private val Written = setOf("text", "note", "link")

        fun isReference(key: String) = key.endsWith("Id")
        fun isReferenceList(key: String) = key.endsWith("Ids")

        fun referencesIn(content: JsonElement, into: MutableSet<String> = LinkedHashSet()): Set<String> {
            when (content) {
                is JsonObject -> for ((key, value) in content) when {
                    isReference(key) && value is JsonPrimitive && value.isString -> into += value.content
                    isReferenceList(key) && value is JsonArray -> value.forEach { if (it is JsonPrimitive && it.isString) into += it.content }
                    else -> referencesIn(value, into)
                }
                is JsonArray -> content.forEach { referencesIn(it, into) }
                is JsonPrimitive -> Unit
            }
            return into
        }

        fun checkDepth(json: String, most: Int) {
            var depth = 0
            var quoted = false
            var i = 0
            while (i < json.length) {
                when (json[i]) {
                    '\\' -> if (quoted) i++
                    '"' -> quoted = !quoted
                    '{', '[' -> if (!quoted && ++depth > most) fail(PortableProblem.UNSAFE, "depth")
                    '}', ']' -> if (!quoted) depth--
                }
                i++
            }
        }
    }
}
